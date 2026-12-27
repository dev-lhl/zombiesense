package com.zombiesense;

import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;

import javax.annotation.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.CommonHooks;

/**
 * 没事可做的僵尸去拆附近的“光源”（默认火把）：把照明拆掉，让刷怪更多。
 *
 * <p>优先级 6：低于追击（3）和走向路径点（5），高于游荡（7）——所以只有既没目标、又没有路径点可去的僵尸才会做，
 * 一旦有更高优先级的事它就放下火把。</p>
 *
 * <p>做法：每 {@code lightSourceScanIntervalTicks} 在身边 {@code lightSourceScanRadius} 格内（上下各 2～3 格）
 * 确定性地找最近的一枚光源方块（标签 {@code zombiesense:light_sources}，硬度在 [0, lightSourceMaxHardness]），
 * 用原版导航走过去；够得着（见 {@link #withinReach}）就按硬度计时拆掉（火把硬度 0 → 立刻），
 * 拆除前照例问 {@code CommonHooks.canEntityDestroy}，尊重 mobGriefing 与保护类 mod。
 * 连续 {@link #GIVE_UP_TICKS} 够不着就放弃，并把这一格拉黑一会儿，避免围着够不着的光原打转。</p>
 *
 * <p><b>v0.4.3 修复“走到火把旁却不拆”</b>：原版 {@code PathFinder} 的 {@code reachRange=1} 是“节点到目标方块的
 * 曼哈顿距离 ≤ 1 就算到达”，所以寻路的终点常常是火把的<b>相邻格</b>（例如火把在 {@code (1,0)}，僵尸停在
 * {@code (1,1)} 的格中心）。旧版 {@code withinReach} 只认“到方块格角水平 ≤1.5 格”，站在相邻格中心是
 * √(0.5²+1.5²)=1.58 格，判够不着 → 卡 10 秒后放弃；从北/西侧来时停的相邻格又正好够得着，所以表现“时好时坏”。
 * 现在：寻路**确认可达**（{@code Path#canReach()}）且已走到终点时，再按原版 {@code BreakDoorGoal} 的持续判定
 * “到方块中心水平 &lt; 2.0 格”认够得着；没确认可达时仍只用旧的 1.5 格格角判定，避免隔墙够火把。</p>
 *
 * <p>只有“会拆”僵尸会做（会拆就是会拆，不会拆的什么都不拆），扫描按实体 id 错开；
 * 可用 {@code /zombiesense lights} 临时开关。掉落与拆墙共用 {@link BreakerZombies#dropsEnabled()}。</p>
 */
public final class BreakLightSourceGoal extends Goal {

    public static final int PRIORITY = 6;

    private static final double REACH_SQR = 2.25D;

    /** 寻路确认可达、走到终点后用的“到方块中心”判定（原版 BreakDoorGoal 的持续判定是 2.0 格）。 */
    private static final double CENTER_REACH_SQR = 4.0D;

    /** 够不着这么久就放弃（200 tick = 10 秒）。 */
    private static final int GIVE_UP_TICKS = 200;

    /** 放弃后这一格拉黑多久（tick）。 */
    private static final long AVOID_TICKS = 600L;

    private final Zombie zombie;

    /** 认定要拆的光源；null = 当前没有目标。 */
    private BlockPos lightPos;

    private int breakTime;

    private int totalBreakTime;

    private int lastProgress = -1;

    private int outOfReachTicks;

    private int repathCooldown;

    /** 本次寻路是否确认能走到目标方块（{@code Path#canReach()}）；只有这种路径的终点才会落在目标旁。 */
    private boolean pathReached;

    private boolean finished;

    /** 放弃过的光源位置 -> 可以再考虑的游戏时间。 */
    private final Map<BlockPos, Long> avoid = new HashMap<>();

    public BreakLightSourceGoal(Zombie zombie) {
        this.zombie = zombie;
        this.setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        if (this.lightPos != null || !BreakerZombies.lightBreakingEnabled() || !SenseConfig.ENABLED.get()
                || !BreakerZombies.isBreaker(this.zombie)) {
            return false;
        }
        if (this.zombie.getTarget() != null || this.zombie.isNoAi() || this.zombie.isPassenger()
                || this.zombie.isInWater() || this.zombie.isInLava()) {
            return false;
        }
        if (!(this.zombie.level() instanceof ServerLevel level)) {
            return false;
        }
        int interval = Math.max(1, SenseConfig.LIGHT_SCAN_INTERVAL_TICKS.get());
        if ((this.zombie.tickCount + this.zombie.getId()) % interval != 0) {
            return false;
        }
        BlockPos found = this.findNearestLight(level);
        if (found == null) {
            return false;
        }
        this.lightPos = found;
        return true;
    }

    @Override
    public boolean canContinueToUse() {
        if (this.finished || this.lightPos == null || !SenseConfig.ENABLED.get()
                || !BreakerZombies.lightBreakingEnabled()
                || !BreakerZombies.isBreaker(this.zombie)) {
            return false;
        }
        if (this.zombie.getTarget() != null) {
            return false;
        }
        if (!(this.zombie.level() instanceof ServerLevel level) || !isLightSource(level, this.lightPos)) {
            return false;
        }
        if (this.withinReach(this.lightPos)) {
            this.outOfReachTicks = 0;
            return true;
        }
        this.outOfReachTicks++;
        return this.outOfReachTicks <= GIVE_UP_TICKS;
    }

    @Override
    public void start() {
        this.breakTime = 0;
        this.lastProgress = -1;
        this.outOfReachTicks = 0;
        this.repathCooldown = 0;
        this.pathReached = false;
        this.finished = false;
        if (this.lightPos != null && this.zombie.level() instanceof ServerLevel level) {
            this.totalBreakTime = BreakerZombies.breakTicks(level, this.lightPos);
        }
    }

    @Override
    public void stop() {
        if (this.lightPos != null && this.zombie.level() instanceof ServerLevel level) {
            level.destroyBlockProgress(this.zombie.getId(), this.lightPos, -1);
        }
        if (!this.finished && this.lightPos != null) {
            this.avoid.put(this.lightPos, this.zombie.level().getGameTime() + AVOID_TICKS);
        }
        this.lightPos = null;
        this.finished = false;
        this.pathReached = false;
        this.zombie.getNavigation().stop();
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void tick() {
        BlockPos pos = this.lightPos;
        if (pos == null || !(this.zombie.level() instanceof ServerLevel level)) {
            return;
        }
        if (!this.withinReach(pos)) {
            // 够不着：交给原版导航带路，路走完再续一段。
            if (!this.zombie.getNavigation().isDone() || this.repathCooldown > 0) {
                if (this.repathCooldown > 0) {
                    this.repathCooldown--;
                }
                return;
            }
            this.repathCooldown = 10;
            // 记住这条路径是否“确认可达”（终点是距目标方块曼哈顿 ≤1 的节点）。
            Path path = this.zombie.getNavigation().createPath(pos.getX() + 0.5D, pos.getY(), pos.getZ() + 0.5D, 1);
            this.pathReached = path != null && path.canReach();
            if (path != null) {
                this.zombie.getNavigation().moveTo(path, 1.0D);
            }
            return;
        }

        this.zombie.getLookControl().setLookAt(Vec3.atCenterOf(pos));
        if (this.zombie.getRandom().nextInt(20) == 0) {
            level.playSound(null, pos, level.getBlockState(pos).getSoundType(level, pos, this.zombie).getHitSound(),
                    SoundSource.HOSTILE, 0.6F, 1.0F);
            if (!this.zombie.isSwinging()) {
                this.zombie.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT);
            }
        }

        this.breakTime++;
        if (this.totalBreakTime > 1) {
            int progress = (int) ((float) this.breakTime / this.totalBreakTime * 10.0F);
            if (progress != this.lastProgress) {
                level.destroyBlockProgress(this.zombie.getId(), pos, progress);
                this.lastProgress = progress;
            }
        }

        if (this.breakTime >= this.totalBreakTime) {
            this.finished = true;
            if (CommonHooks.canEntityDestroy(level, pos, this.zombie)) {
                BlockState broken = level.getBlockState(pos);
                level.destroyBlock(pos, BreakerZombies.dropsEnabled(), this.zombie, 0);
                if (SenseConfig.LOG_VERBOSE.get()) {
                    ZombieSenseMod.LOGGER.info("[僵尸感知] 僵尸拆掉了光源 {} {}", broken.getBlock(), pos);
                }
            }
        }
    }

    /** 身边扫描范围内最近的一枚可拆光源；被拉黑的跳过。 */
    private @Nullable BlockPos findNearestLight(ServerLevel level) {
        int radius = Math.max(1, SenseConfig.LIGHT_SCAN_RADIUS.get());
        BlockPos origin = this.zombie.blockPosition();
        long now = level.getGameTime();
        BlockPos best = null;
        double bestDistanceSqr = Double.MAX_VALUE;
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                for (int dy = -2; dy <= 3; dy++) {
                    cursor.setWithOffset(origin, dx, dy, dz);
                    if (!isLightSource(level, cursor)) {
                        continue;
                    }
                    Long until = this.avoid.get(cursor);
                    if (until != null && now < until) {
                        continue;
                    }
                    double distanceSqr = this.zombie.distanceToSqr(cursor.getX() + 0.5D, cursor.getY() + 0.5D, cursor.getZ() + 0.5D);
                    if (distanceSqr < bestDistanceSqr) {
                        bestDistanceSqr = distanceSqr;
                        best = cursor.immutable();
                    }
                }
            }
        }
        // 选定之后再问一次保护类 mod / mobGriefing，不让僵尸朝着拆不了的东西跑。
        return best != null && CommonHooks.canEntityDestroy(level, best, this.zombie) ? best : null;
    }

    /** 标签内且硬度在闭区间内（火把硬度 0；以后往标签里加灯笼等方块也不用改代码）。 */
    static boolean isLightSource(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (!state.is(SenseTags.LIGHT_SOURCES)) {
            return false;
        }
        float hardness = state.getDestroySpeed(level, pos);
        return hardness >= 0.0F && hardness <= SenseConfig.LIGHT_SOURCE_MAX_HARDNESS.get();
    }

    /**
     * 够得着吗？
     *
     * <ul>
     *     <li>旧判定（与 {@link BreakBlocksGoal} 相同）：忽略 Y，到方块<b>格角</b>的水平距离 ≤ 1.5 格；</li>
     *     <li>v0.4.3：本次寻路确认可达、并且已经走到路径终点时，再认原版 {@code BreakDoorGoal} 的持续判定——
     *         忽略 Y，到方块<b>中心</b>的水平距离 &lt; 2.0 格。寻路的 {@code reachRange=1} 会在距目标方块
     *         曼哈顿 1 的相邻节点就结束，站在那个节点中心时到格角是 1.58 格、到中心只有 1.0 格；
     *         不算这一条就会“到了火把旁边却判够不着”。只有确认可达的路径才放宽，避免隔着墙/栅栏够火把。</li>
     * </ul>
     */
    private boolean withinReach(BlockPos pos) {
        double dx = pos.getX() - this.zombie.getX();
        double dz = pos.getZ() - this.zombie.getZ();
        if (dx * dx + dz * dz <= REACH_SQR) {
            return true;
        }
        if (!this.pathReached || !this.zombie.getNavigation().isDone()) {
            return false;
        }
        double cx = pos.getX() + 0.5D - this.zombie.getX();
        double cz = pos.getZ() + 0.5D - this.zombie.getZ();
        return cx * cx + cz * cz < CENTER_REACH_SQR;
    }
}
