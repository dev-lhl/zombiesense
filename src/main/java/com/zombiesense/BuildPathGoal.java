package com.zombiesense;

import java.util.EnumSet;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * 用手里的方块搭路（v5 起副手优先，见 {@link BuildPathfinding#heldBuildBlock}）：含搭建的寻路（{@link BuildPathfinding}）在缺口上给出了节点，僵尸走到跟前会被本 Goal 接住，
 * 先放下方块再让它继续走。做法与 {@link BreakBlocksGoal} 一致：看路径的下一个节点，占用 MOVE + LOOK 让原版追击 /
 * 路径点 Goal 让位，放完就停，由它们重新寻路继续走。
 *
 * <p>下一个节点脚下没有能站的完整方块、且在够得着的范围内时开始：</p>
 * <ul>
 *     <li><b>横向搭桥</b>：下一节点与脚同层 → 在它的正下方放一块；</li>
 *     <li><b>45° 斜坡</b>：下一节点高一格且在相邻列 → 在它的正下方（也就是本层相邻那格）放一块，之后原版自己会跳上去；</li>
 *     <li><b>垂直搭柱</b>：下一节点在本列正上方 → 原地跳起，在脚下那格放一块，再把自己抬到新方块顶上。</li>
 * </ul>
 *
 * <p>每次启动只放<b>一块</b>：放完本 Goal 停止，原版追击 / 路径点 Goal 重新寻路（这时新方块已经是普通地面），
 * 需要继续搭就在下一个缺口再次触发。这样路径始终由原版寻路器给出，不需要自己驱动移动。</p>
 *
 * <p>优先级 1：与 {@link BreakBlocksGoal} 相同，但登记在它之前。两者条件互斥（一个要脚下缺方块，一个要节点里有可拆方块），
 * 用同样的 MOVE + LOOK 标志互斥运行。</p>
 */
public final class BuildPathGoal extends Goal {

    public static final int PRIORITY = 1;

    /** 站定后离放方块那格中心的水平距离上限（1.3 格）：再远就先让原版导航把它带过来。 */
    private static final double REACH_SQR = 1.69D;

    /** 跳起后最多等这么多 tick 放方块；超时（被顶住、跳不起来）就放弃。 */
    private static final int PILLAR_TIMEOUT_TICKS = 60;

    /** 放失败的位置（保护类 mod 拒绝、方块放不下）这么多 tick 内不再尝试，避免原地反复触发。 */
    private static final int FAILED_COOLDOWN_TICKS = 60;

    private final Zombie zombie;

    private @Nullable BlockPos failedPos;

    private long failedUntilTick;

    /** 本次要放方块的位置；null = 当前没有在搭。 */
    private @Nullable BlockPos placePos;

    /** 要放的方块，start 时记下；对应槽位换了东西就放弃。 */
    private @Nullable Block block;

    /** 方块所在槽位（v5：副手优先，其次主手）。 */
    private EquipmentSlot slot = EquipmentSlot.MAINHAND;

    /** 垂直搭柱：方块放在自己脚下，需要先跳起来。 */
    private boolean pillar;

    /** 开始时脚所在的整数 Y，用来发现“没放成、掉下去了”。 */
    private int startFeetY;

    private int windup;

    /** 本次已经放完（或被拒绝），等 stop() 收尾。 */
    private boolean finished;

    public BuildPathGoal(Zombie zombie) {
        this.zombie = zombie;
        this.setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        if (this.placePos != null || !BreakerZombies.canBuildNow(this.zombie)) {
            return false;
        }
        if (this.zombie.isNoAi() || this.zombie.isPassenger() || this.zombie.isInWater() || this.zombie.isInLava()
                || !this.zombie.onGround()) {
            return false;
        }
        BuildPathfinding.HeldBlock held = BuildPathfinding.heldBuildBlock(this.zombie);
        if (held == null || !(this.zombie.level() instanceof ServerLevel level)) {
            return false;
        }
        Block heldBlock = held.block();
        Path path = this.zombie.getNavigation().getPath();
        if (path == null || path.isDone()) {
            return false;
        }
        int next = path.getNextNodeIndex();
        if (next >= path.getNodeCount()) {
            return false;
        }
        BlockPos node = path.getNodePos(next);
        BlockPos feet = this.zombie.blockPosition();

        BlockPos place;
        boolean vertical = node.getY() > feet.getY();
        if (vertical) {
            this.pillar = node.getX() == feet.getX() && node.getZ() == feet.getZ();
            place = this.pillar ? feet : node.below();
        } else if (node.getY() == feet.getY()) {
            this.pillar = false;
            place = node.below();
        } else {
            return false;
        }
        // 脚下已经有完整方块 = 不是搭建节点（原版自己能走 / 能跳），不插手。
        if (BuildPathfinding.hasSupport(level, node)) {
            return false;
        }
        if (!BuildPathfinding.canPlaceSupport(level, this.zombie, heldBlock, place)) {
            return false;
        }
        if (place.equals(this.failedPos) && level.getGameTime() < this.failedUntilTick) {
            return false;
        }
        if (!this.pillar) {
            double dx = place.getX() + 0.5D - this.zombie.getX();
            double dz = place.getZ() + 0.5D - this.zombie.getZ();
            if (dx * dx + dz * dz > REACH_SQR) {
                return false;
            }
        }
        this.placePos = place;
        this.block = heldBlock;
        this.slot = held.slot();
        return true;
    }

    @Override
    public boolean canContinueToUse() {
        if (this.finished || this.placePos == null || this.block == null) {
            return false;
        }
        if (!BreakerZombies.canBuildNow(this.zombie)) {
            return false;
        }
        ItemStack held = this.zombie.getItemBySlot(this.slot);
        if (held.isEmpty() || held.getItem() != this.block.asItem()) {
            return false;
        }
        if (!this.pillar && this.zombie.getY() < this.startFeetY - 0.5D) {
            // 没站住、掉下去了：路径已经不对，重新来。
            return false;
        }
        return this.windup < PILLAR_TIMEOUT_TICKS;
    }

    @Override
    public void start() {
        this.windup = 0;
        this.finished = false;
        this.startFeetY = this.zombie.getBlockY();
        this.swing();
    }

    @Override
    public void stop() {
        this.placePos = null;
        this.block = null;
        this.slot = EquipmentSlot.MAINHAND;
        this.finished = false;
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void tick() {
        BlockPos pos = this.placePos;
        Block block = this.block;
        if (pos == null || block == null || !(this.zombie.level() instanceof ServerLevel level)) {
            return;
        }
        this.windup++;
        this.zombie.getLookControl().setLookAt(Vec3.atCenterOf(pos));

        if (!this.pillar) {
            // 横桥 / 斜坡：站定别再往前走（前面就是缺口）。
            this.zombie.getMoveControl().setWait();
            this.zombie.setXxa(0.0F);
            this.zombie.setZza(0.0F);
            if (this.windup < SenseConfig.BUILD_PLACE_TICKS.get()) {
                return;
            }
        } else {
            // 垂直搭柱：先跳，人到位（脚高过待放方块的上表面）再放。
            if (this.windup >= SenseConfig.BUILD_PLACE_TICKS.get()) {
                if (this.zombie.getY() >= pos.getY() + 0.95D) {
                    this.placePillar(level, pos, block);
                    return;
                }
                this.zombie.getJumpControl().jump();
            }
            return;
        }

        this.finished = true;
        if (BuildPathfinding.place(level, this.zombie, block, pos)) {
            this.consume(level, pos, block);
        } else {
            this.markFailed(pos, level);
        }
    }

    private void placePillar(ServerLevel level, BlockPos pos, Block block) {
        this.finished = true;
        if (!BuildPathfinding.place(level, this.zombie, block, pos)) {
            this.markFailed(pos, level);
            return;
        }
        this.consume(level, pos, block);
        // 方块已经占了脚下那格：把自己放到新方块顶上并对齐到格子中心，避免卡在方块里或半悬在边上。
        double top = pos.getY() + 1.0D;
        this.zombie.setDeltaMovement(Vec3.ZERO);
        this.zombie.setPos(pos.getX() + 0.5D, Math.max(this.zombie.getY(), top), pos.getZ() + 0.5D);
        this.zombie.setOnGround(true);
    }

    private void markFailed(BlockPos pos, ServerLevel level) {
        this.failedPos = pos;
        this.failedUntilTick = level.getGameTime() + FAILED_COOLDOWN_TICKS;
    }

    private void consume(ServerLevel level, BlockPos pos, Block block) {
        this.zombie.getItemBySlot(this.slot).shrink(1);
        BlockState state = level.getBlockState(pos);
        // 26.3 起无参 getSoundType() 已过时，用带世界 / 位置的重载。
        level.playSound(null, pos, state.getSoundType(level, pos, null).getPlaceSound(), SoundSource.HOSTILE, 1.0F, 0.8F);
    }

    private void swing() {
        this.zombie.swing(this.slot == EquipmentSlot.OFFHAND ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND,
                SwingAnimation.DEFAULT);
    }
}
