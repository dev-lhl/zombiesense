package com.zombiesense;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * 会拆僵尸的“隔障索敌”判定：只允许隔着<b>它能拆的方块</b>感知目标，不是无条件透视。
 *
 * <p>原版 {@code LivingEntity.hasLineOfSight} 用 {@code ClipContext.Block.COLLIDER} 做眼睛到眼睛的射线检测。
 * 这里在普通视线被挡住时，沿同一条射线逐格（{@code BlockGetter.traverseBlocks}，与原版剪裁相同的体素遍历）
 * 检查实际挡路的碰撞方块：全部满足 {@link BreakerZombies#isBreakable}（有碰撞、非流体、硬度在
 * {@code [0, breakableMaxHardness]} 闭区间内）→ 视为“隔着能拆的墙看得到”；中途只要有一块不可拆的方块
 * （例如铁块 / 黑曜石 / 硬度超过上限的模组方块）→ 仍然看不见。</p>
 *
 * <p>判定标准与拆墙完全是同一套（同一个 {@link BreakerZombies#isBreakable}、同一个硬度上限配置），
 * 所以不会出现“能透视却拆不动”或“只能拆木板却透视石头”的错位。非会拆僵尸不调用本类。</p>
 */
public final class BreakerSensing {

    private BreakerSensing() {
    }

    /** 这只会拆僵尸此刻能不能“感知”到目标：正常视线，或视线上的所有碰撞方块都能拆。 */
    public static boolean canSense(Mob mob, LivingEntity target) {
        // 正常能看到的目标交给原版思路：有直接视线就是看得见。
        if (mob.hasLineOfSight(target)) {
            return true;
        }
        if (!(mob.level() instanceof ServerLevel level)) {
            return false;
        }
        Vec3 from = new Vec3(mob.getX(), mob.getEyeY(), mob.getZ());
        Vec3 to = new Vec3(target.getX(), target.getEyeY(), target.getZ());
        Boolean allBreakable = BlockGetter.traverseBlocks(from, to, Boolean.TRUE,
                (unused, pos) -> {
                    BlockState state = level.getBlockState(pos);
                    // 与 hasLineOfSight 的 ClipContext.Block.COLLIDER 一致：只算真的被这条线碰到的碰撞形状。
                    if (state.getCollisionShape(level, pos).clip(from, to, pos) == null) {
                        return null;
                    }
                    return BreakerZombies.isBreakable(level, pos) ? null : Boolean.FALSE;
                },
                unused -> Boolean.TRUE);
        return Boolean.TRUE.equals(allBreakable);
    }
}
