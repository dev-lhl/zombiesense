package com.zombiesense.mixin;

import com.zombiesense.BreakBlocksGoal;

import net.minecraft.core.Vec3i;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.phys.Vec3;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 拆方块期间别让原版路径导航的“卡住检测”把路径清掉。
 *
 * <p>{@code PathNavigation.tick()} 每 tick 都会跑 {@code doStuckDetection}：超过 100 tick 位移不足就判卡住并
 * {@code stop()}；同一节点无进展超过估计时间三倍也会 {@code timeoutPath()}。拆方块时僵尸是有意站着不动
 * （木头默认拆 160 tick，超过 100 tick 的卡住检查），这些判定会把 {@code BreakBlocksGoal} 正在执行的含拆路径
 * 删掉。路径没了，拆完只能重新寻路，就可能被普通 A* 的“最近可达点”部分路径带去隧道外侧。</p>
 *
 * <p>拆方块 Goal 存续期间，把导航自己的卡住 / 超时计时器持续刷新；拆完或放弃后不再刷新，恢复原版判定。
 * 这里只动 {@code PathNavigation} 自己的计时字段，不改路径本身，也不影响普通移动时的卡住退避。</p>
 */
@Mixin(PathNavigation.class)
public abstract class PathNavigationMixin {

    @Shadow
    @Final
    protected Mob mob;

    @Shadow
    protected int tick;

    @Shadow
    protected int lastStuckCheck;

    @Shadow
    protected Vec3 lastStuckCheckPos;

    @Shadow
    protected Vec3i timeoutCachedNode;

    @Shadow
    protected long timeoutTimer;

    @Shadow
    protected double timeoutLimit;

    @Inject(method = "tick()V", at = @At("HEAD"))
    private void zombiesense$holdBreakPath(CallbackInfo ci) {
        if (!BreakBlocksGoal.keepsNavigation(this.mob)) {
            return;
        }
        // 拆方块是有意停住；把卡住与节点超时判定都从当前 tick / 位置重新起算。
        this.lastStuckCheck = this.tick;
        this.lastStuckCheckPos = this.mob.position();
        this.timeoutCachedNode = Vec3i.ZERO;
        this.timeoutTimer = 0L;
        this.timeoutLimit = 0.0D;
    }
}
