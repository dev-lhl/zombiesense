package com.zombiesense;

import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.CommonHooks;

/**
 * “会拆僵尸”拆掉挡路方块：含破坏的寻路（{@link BreakPathfinding}）把硬度 ≤ 3 的实心方块当成可走，
 * 僵尸走到跟前会被挡住，本 Goal 接手把它拆掉。
 *
 * <p>只在<b>追逐目标或走向路径点</b>且玩家距离不超过 35 格时工作（与寻路条件一致，见 {@link BreakerZombies#canBreakNow}）。
 * 做法照搬原版 {@code BreakDoorGoal}：看当前路径接下来的几个节点，节点上（脚 / 头两格）有可拆方块且在够得着的
 * 范围内就开始拆，期间占用 MOVE + LOOK，原版追击 / 游荡 / 路径点 Goal 自动让位；原版寻路器不中断，
 * 僵尸会一边顶着方块一边拆，拆完自动继续走。</p>
 *
 * <p>两格高的僵尸配合三类竖直移动：路径下一节点比当前高（45° 上）时，先拆<b>头顶上方</b>那格作为跳起的净空；
 * 下一节点是斜下或正下方时，拆下一列 / 脚下的方块然后掉下去。两格高的平通道则依次拆脚前和头顶前（头那格）的方块。</p>
 *
 * <p><b>坚持拆完</b>：一旦认定了某个方块，只要它还是可拆方块就不再换目标（哪怕路径重算、索敌对象变化），
 * 只有连续 {@link #GIVE_UP_TICKS} 够不着它（被击退、卡住）才放弃。</p>
 *
 * <p><b>v5 团队化</b>：认定方块后登记到 {@link TeamBreaking}；同一区块内够得着的其他会拆僵尸会顺手帮忙，
 * 每多一个帮手进度每 tick 多走一格（帮手挥臂、出敲击声，但不负责最终拆除）。</p>
 *
 * <p>优先级 1：与原版 {@code BreakDoorGoal} 同级但排在它之后（困难难度下木门仍由原版先拆），高于投矛（2）/ 近战（3）。</p>
 */
public final class BreakBlocksGoal extends Goal {

    public static final int PRIORITY = 1;

    /** 与原版 DoorInteractGoal 一致：到方块所在格的水平距离 ≤ 1.5 格。 */
    private static final double REACH_SQR = 2.25D;

    /** 往前看几个路径节点（原版拆门看 next + 2）。 */
    private static final int LOOKAHEAD_NODES = 2;

    /** 认定的方块连续这么久够不着才放弃（100 tick = 5 秒）。 */
    private static final int GIVE_UP_TICKS = 100;

    /**
     * 正在拆方块的僵尸：拆的时候要保住刚拿到的含拆路径。
     *
     * <p>原版 {@code MeleeAttackGoal.stop()} 会调用 {@code navigation.stop()}；{@code PathNavigation} 也会在
     * 约 100 tick 没有位移时判定卡住并清掉路径。拆木头默认要 160 tick，所以不保护的话，拆一块的工夫路径就没了：
     * 拆完只能从当前位置重新做普通寻路，往往得到一条通往“离目标最近的可达点”的部分路径，看起来就是挖一块就走掉。
     * 这里只记录“当前正在拆”的弱引用，供 {@code MeleeAttackGoalMixin} / {@code PathNavigationMixin} 放行。</p>
     */
    private static final Set<Zombie> NAVIGATION_HOLDERS = Collections.newSetFromMap(new WeakHashMap<>());

    private final Zombie zombie;

    /** 认定要拆的方块；null = 当前没有在拆。 */
    private BlockPos breakPos;

    private int breakTime;

    /** 拆完需要的总 tick，start 时按硬度算好，之后不变。 */
    private int totalBreakTime;

    private int lastProgress = -1;

    private int outOfReachTicks;

    /** 本次拆除已经完成（或被保护类 mod 拒绝），等 stop() 收尾。 */
    private boolean finished;

    public BreakBlocksGoal(Zombie zombie) {
        this.zombie = zombie;
        this.setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    /** 这只生物是否正在拆方块、需要保住手上的导航路径。 */
    public static boolean keepsNavigation(Mob mob) {
        return mob instanceof Zombie zombie && NAVIGATION_HOLDERS.contains(zombie);
    }

    @Override
    public boolean canUse() {
        if (this.breakPos != null || !BreakerZombies.canBreakNow(this.zombie)) {
            return false;
        }
        if (this.zombie.isNoAi() || this.zombie.isPassenger() || this.zombie.isInWater() || this.zombie.isInLava()) {
            return false;
        }
        if (!(this.zombie.level() instanceof ServerLevel level)) {
            return false;
        }
        Path path = this.zombie.getNavigation().getPath();
        if (path == null || path.isDone()) {
            return false;
        }
        // 要往上跳（45° 上）：先把头顶上方的净空挖出来，否则会原地顶着天花板跳。
        int next = path.getNextNodeIndex();
        if (next < path.getNodeCount()) {
            BlockPos feet = this.zombie.blockPosition();
            if (path.getNodePos(next).getY() > feet.getY() && this.tryCommit(level, feet.above(2))) {
                return true;
            }
        }
        // 从“刚经过的那个节点”看到 next + 2：僵尸常常站在门前那个节点上，挡路的方块在下一个节点里。
        int start = Math.max(0, next - 1);
        int end = Math.min(next + LOOKAHEAD_NODES, path.getNodeCount());
        for (int i = start; i < end; i++) {
            BlockPos feet = path.getNodePos(i);
            BlockPos head = feet.above();
            if (this.tryCommit(level, feet) || this.tryCommit(level, head)) {
                return true;
            }
        }
        return false;
    }

    /** 这个位置有可拆、够得着、允许拆的方块就认定它。 */
    private boolean tryCommit(ServerLevel level, BlockPos pos) {
        if (pos.equals(this.zombie.blockPosition()) || !BreakerZombies.isBreakable(level, pos)) {
            return false;
        }
        if (!this.withinReach(pos)) {
            return false;
        }
        if (!CommonHooks.canEntityDestroy(level, pos, this.zombie)) {
            return false;
        }
        this.breakPos = pos;
        // 在 canUse 返回 true 之前登记：GoalSelector 先停掉抢走 MOVE/LOOK 的旧 Goal，再启动本 Goal，
        // 旧 Goal 的 stop() 必须已经能看到这个标记，才能不把刚拿到的路径清掉。
        NAVIGATION_HOLDERS.add(this.zombie);
        return true;
    }

    /** 与原版 DoorInteractGoal 相同的量法：忽略 Y，从僵尸脚底位置到方块格原点的距离。 */
    private boolean withinReach(BlockPos pos) {
        double dx = pos.getX() - this.zombie.getX();
        double dz = pos.getZ() - this.zombie.getZ();
        return dx * dx + dz * dz <= REACH_SQR;
    }

    @Override
    public boolean canContinueToUse() {
        if (this.finished || this.breakPos == null) {
            return false;
        }
        if (!BreakerZombies.canBreakNow(this.zombie)) {
            return false;
        }
        if (!(this.zombie.level() instanceof ServerLevel level) || !BreakerZombies.isBreakable(level, this.breakPos)) {
            return false;
        }
        // 坚持拆完：够不着只是暂时不推进进度，连续 GIVE_UP_TICKS 够不着才放弃。
        if (this.withinReach(this.breakPos)) {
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
        this.finished = false;
        if (this.breakPos != null && this.zombie.level() instanceof ServerLevel level) {
            this.totalBreakTime = BreakerZombies.breakTicks(level, this.breakPos);
            TeamBreaking.register(this.zombie, this.breakPos);
        }
    }

    @Override
    public void stop() {
        if (this.breakPos != null && this.zombie.level() instanceof ServerLevel level) {
            level.destroyBlockProgress(this.zombie.getId(), this.breakPos, -1);
            TeamBreaking.unregister(this.zombie, this.breakPos);
        }
        this.breakPos = null;
        this.finished = false;
        NAVIGATION_HOLDERS.remove(this.zombie);
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void tick() {
        BlockPos pos = this.breakPos;
        if (pos == null || !(this.zombie.level() instanceof ServerLevel level)) {
            return;
        }
        if (!this.withinReach(pos)) {
            // 够不着：不推进进度（canContinueToUse 负责计时放弃）。原版寻路会继续把僵尸往这边带。
            return;
        }
        this.zombie.getLookControl().setLookAt(Vec3.atCenterOf(pos));
        boolean sound = this.zombie.getRandom().nextInt(20) == 0;
        this.swingAt(level, pos, this.zombie, sound);

        // v5 团队化：同区块够得着的其他会拆僵尸顺手施加裂痕，每个帮手让进度每 tick 多走一格。
        List<Zombie> helpers = TeamBreaking.helpers(level, this.zombie, pos);
        for (int i = 0; i < helpers.size(); i++) {
            Zombie helper = helpers.get(i);
            helper.getLookControl().setLookAt(Vec3.atCenterOf(pos));
            this.swingAt(level, pos, helper, sound && i == 0);
        }

        this.breakTime += 1 + helpers.size();
        int progress = (int) ((float) this.breakTime / this.totalBreakTime * 10.0F);
        if (progress != this.lastProgress) {
            level.destroyBlockProgress(this.zombie.getId(), pos, progress);
            this.lastProgress = progress;
        }

        if (this.breakTime >= this.totalBreakTime) {
            this.finished = true;
            // 再问一次（与原版拆门一致）：尊重 mobGriefing 与保护类 mod。
            if (CommonHooks.canEntityDestroy(level, pos, this.zombie)) {
                level.destroyBlock(pos, BreakerZombies.dropsEnabled(), this.zombie, 0);
            }
        }
    }

    /** 挥臂与敲击声：认定者每 tick 都看，帮手也照同样概率挥；声音每 tick 最多出一次。 */
    private void swingAt(ServerLevel level, BlockPos pos, Zombie zombie, boolean sound) {
        if (sound) {
            level.playSound(null, pos, level.getBlockState(pos).getSoundType(level, pos, zombie).getHitSound(),
                    SoundSource.HOSTILE, 0.6F, 1.0F);
        }
        if (zombie.getRandom().nextInt(20) == 0 && !zombie.isSwinging()) {
            zombie.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT);
        }
    }
}
