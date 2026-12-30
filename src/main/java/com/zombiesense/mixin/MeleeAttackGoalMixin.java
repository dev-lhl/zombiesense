package com.zombiesense.mixin;

import com.zombiesense.BreakBlocksGoal;

import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.ai.navigation.PathNavigation;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * 拆方块时保住原版追击 Goal 的导航路径。
 *
 * <p>{@code BreakBlocksGoal} 与原版 {@code ZombieAttackGoal} 共用 MOVE + LOOK：拆方块 Goal 优先级更高，
 * 接手时 {@code GoalSelector} 会先调用 {@code MeleeAttackGoal.stop()}，而它会把 {@code navigation.stop()}
 * 一起调用，清掉刚拿到的含拆路径。路径丢了以后拆完只能重新做普通寻路，通常只会得到一条“离目标最近的可达点”
 * 的部分路径，于是出现“挖一块就走掉、走到目标附近再回来”的现象。</p>
 *
 * <p>这里在 {@code BreakBlocksGoal} 正在拆时跳过这一句 {@code navigation.stop()}；拆完后追击 Goal
 * 重新启动，{@code createPath} 会看到导航里仍是同目标、未走完的那条路径，直接沿用，不需要重新寻路。
 * 其它时候（包括拆方块 Goal 没在运行的普通攻击 Goal 停止）保持原版行为。</p>
 */
@Mixin(MeleeAttackGoal.class)
public abstract class MeleeAttackGoalMixin {

    @Shadow
    @Final
    protected PathfinderMob mob;

    @Redirect(
            method = "stop()V",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/entity/ai/navigation/PathNavigation;stop()V"
            )
    )
    private void zombiesense$keepBreakPath(PathNavigation navigation) {
        if (!BreakBlocksGoal.keepsNavigation(this.mob)) {
            navigation.stop();
        }
    }
}
