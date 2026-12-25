package com.zombiesense;

import java.util.EnumSet;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;

/**
 * 没有自身目标的僵尸朝最近的“索敌印象”移动。
 *
 * <p>实现只用原版 {@link net.minecraft.world.entity.ai.navigation.PathNavigation#createPath} +
 * {@link net.minecraft.world.entity.ai.navigation.PathNavigation#moveTo(Path, double)}：
 * 印象点很远时，原版 A* 会返回一条“走到搜索半径内最近可达点”的部分路径，僵尸走完后本 Goal 再从新位置继续寻路，
 * 一段一段接近，不修改原版寻路器。到达印象点附近后放弃本次目标，交给原版游荡 / 攻击行为。</p>
 *
 * <p>优先级：本 Goal 只在 {@code getTarget() == null} 时工作；一旦被共享到目标，
 * 原版 {@code ZombieAttackGoal}（优先级更高）会接管，本 Goal 自动让位。</p>
 *
 * <p>运行期间登记“正在走向印象点”（{@link BreakerZombies#setSeeking}）：会拆僵尸只有在追逐目标或走向印象点时
 * 才允许含破坏的寻路，原版随机游荡不受影响。</p>
 *
 * <p>v0.4.5：把“接受了一条路”与“实际有前进”分开。原版对远处目标也会返回部分路径，{@code moveTo}
 * 对部分路径同样可能成功；只有僵尸确实向目标靠近了一小段才清零失败计数。路径走完仍没靠近就记一次失败，
 * 连续失败后指数退避，避免一直重算却原地不动。</p>
 */
public final class SeekImpressionGoal extends Goal {

    /** 原版僵尸 goal 优先级：3 = 近战，6 = 穿村，7 = 游荡；插在 5。 */
    public static final int PRIORITY = 5;

    private final Zombie zombie;

    private Impression impression;

    /** 已经走到过的印象点位置：同一个位置不重复去，避免站在那顶着不走。 */
    private Vec3 lastArrivedPos;

    private long blockedUntilTick;

    private int failedAttempts;

    private int repathCooldown;

    private boolean arrived;

    /** 本轮实际进展的参照：目标移动时重新起算，避免拿新旧位置比较。 */
    private Vec3 progressTargetPos;

    /** 本轮离 progressTargetPos 最近到过多少格。 */
    private double bestDistance;

    /** 已接受一条路，正在等它带来实际进展；走完仍没前进就记失败。 */
    private boolean awaitingProgress;

    private static final double PROGRESS_DISTANCE = 0.25D;

    public SeekImpressionGoal(Zombie zombie) {
        this.zombie = zombie;
        this.setFlags(EnumSet.of(Flag.MOVE));
    }

    @Override
    public boolean canUse() {
        if (!SenseConfig.ENABLED.get() || !SenseConfig.SEEK_IMPRESSIONS.get()) {
            return false;
        }
        if (this.zombie.isRemoved() || this.zombie.isNoAi() || this.zombie.isPassenger()) {
            return false;
        }
        if (this.zombie.isInWater() || this.zombie.isInLava()) {
            return false;
        }
        if (this.zombie.getTarget() != null) {
            return false;
        }
        if (!(this.zombie.level() instanceof ServerLevel level)) {
            return false;
        }
        if (level.getGameTime() < this.blockedUntilTick) {
            return false;
        }
        SenseManager manager = SenseManager.peek(level);
        if (manager == null) {
            return false;
        }
        SenseGroup group = manager.groupOf(this.zombie);
        if (group == null) {
            return false;
        }
        Impression candidate = group.nearestImpression(this.zombie.position());
        if (candidate == null) {
            return false;
        }
        if (this.lastArrivedPos != null && this.lastArrivedPos.distanceToSqr(candidate.pos) <= 4.0D) {
            return false;
        }
        this.impression = candidate;
        return true;
    }

    @Override
    public boolean canContinueToUse() {
        if (this.arrived || this.impression == null) {
            return false;
        }
        if (!SenseConfig.ENABLED.get() || !SenseConfig.SEEK_IMPRESSIONS.get()) {
            return false;
        }
        if (this.zombie.getTarget() != null) {
            return false;
        }
        if (!(this.zombie.level() instanceof ServerLevel level)) {
            return false;
        }
        SenseManager manager = SenseManager.peek(level);
        if (manager == null) {
            return false;
        }
        SenseGroup group = manager.groupOf(this.zombie);
        return group != null && group.impressions.get(this.impression.targetId) == this.impression;
    }

    @Override
    public void start() {
        BreakerZombies.setSeeking(this.zombie, true);
        this.arrived = false;
        // 每个新 Goal 运行都从干净的无进展计数开始；否则上一个印象留下的失败次数会连累新目标。
        this.failedAttempts = 0;
        this.repathCooldown = 0;
        this.progressTargetPos = null;
        this.bestDistance = Double.POSITIVE_INFINITY;
        this.awaitingProgress = false;
    }

    @Override
    public void stop() {
        BreakerZombies.setSeeking(this.zombie, false);
        this.impression = null;
        this.arrived = false;
        this.zombie.getNavigation().stop();
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return false;
    }

    @Override
    public void tick() {
        if (this.impression == null) {
            return;
        }
        ServerLevel level = (ServerLevel) this.zombie.level();
        long now = level.getGameTime();
        double distance = this.zombie.position().distanceTo(this.impression.pos);
        double arriveRadius = SenseConfig.SEEK_ARRIVE_RADIUS.get();
        if (distance <= arriveRadius) {
            this.markArrived();
            return;
        }
        if (this.progressTargetPos == null || this.progressTargetPos.distanceToSqr(this.impression.pos) > 1.0E-6D) {
            // 活跃印象会跟着目标移动。换了参照点不算失败，也不把旧位置上的进展算到新位置头上。
            this.progressTargetPos = this.impression.pos;
            this.bestDistance = distance;
            this.awaitingProgress = false;
        } else if (distance + PROGRESS_DISTANCE < this.bestDistance) {
            // 至少靠近四分之一格才叫进展；只接受了一条路不算。
            this.bestDistance = distance;
            this.failedAttempts = 0;
            this.awaitingProgress = false;
        }
        // 上一段路还没走完，等它走完再续下一段。
        if (!this.zombie.getNavigation().isDone()) {
            return;
        }
        if (this.repathCooldown > 0) {
            this.repathCooldown--;
            return;
        }
        if (this.awaitingProgress) {
            // 路走完了却没靠近到进展阈值：不能因为 moveTo 成功就清零失败计数。
            this.awaitingProgress = false;
            this.recordFailure(now);
            if (this.arrived) {
                return;
            }
        }
        this.repathCooldown = SenseConfig.SEEK_REPATH_TICKS.get();
        BlockPos targetPos = BlockPos.containing(this.impression.pos);
        int maxPathLength = SenseConfig.SEEK_PATH_LENGTH.get();
        Path path = this.zombie.getNavigation().createPath(targetPos, 1, maxPathLength);
        if (path != null && this.zombie.getNavigation().moveTo(path, SenseConfig.SEEK_SPEED.get())) {
            this.awaitingProgress = true;
            return;
        }
        this.recordFailure(now);
    }

    private void recordFailure(long now) {
        this.failedAttempts = Math.min(30, this.failedAttempts + 1);
        long delay = RetryBackoff.seekFailureDelay(this.failedAttempts);
        if (delay <= 0L) {
            return;
        }
        int seed = this.zombie.getUUID().hashCode() ^ this.zombie.getId();
        this.blockedUntilTick = now + delay + RetryBackoff.jitter(seed, RetryBackoff.SEEK_JITTER_TICKS);
        this.markArrived();
    }

    private void markArrived() {
        if (this.impression != null) {
            this.lastArrivedPos = this.impression.pos;
        }
        this.arrived = true;
    }
}
