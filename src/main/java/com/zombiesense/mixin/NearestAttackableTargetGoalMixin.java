package com.zombiesense.mixin;

import com.zombiesense.BreakerSensing;
import com.zombiesense.BreakerZombies;
import com.zombiesense.SenseConfig;

import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.ai.targeting.TargetingConditions;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * “会拆僵尸”只隔着<b>它能拆的方块</b>索敌（不是全透视）。
 *
 * <p>26.2 的 {@code NearestAttackableTargetGoal}（僵尸的玩家 / 村民 / 铁傀儡 / 海龟索敌都在用它）在
 * {@code findTarget} 里通过 {@link TargetingConditions#test} 判定候选：{@code checkLineOfSight} 默认为 true，
 * 目标被木板完全围住、僵尸眼睛与目标眼睛之间被挡住时，没有一只僵尸能拿到这个目标。而本 mod 的含破坏寻路和
 * {@code BreakBlocksGoal} 都只在“有目标或正在走向路径点”时启用，没有目标就什么都不会拆，也谈不上留下路径点
 * （只有在已经索敌又丢失后才会产生）。</p>
 *
 * <p>修复方式：会拆僵尸索敌时不再要求原版那条裸视线，但也不是无条件透视——把原版条件是
 * {@code copy().ignoreLineOfSight()} 之后，再用 selector 叠上 {@link BreakerSensing#canSense}：
 * 目标要么有正常视线，要么<b>视线上的所有碰撞方块都是它能拆的</b>（{@link BreakerZombies#isBreakable}，
 * 硬度在 {@code [0, breakableMaxHardness]} 内）。线上有一块不可拆方块（铁块、黑曜石…）就仍看不见。
 * 原来的 selector（如海龟的 {@code BABY_ON_LAND_SELECTOR}）会先取出并照常一起参与判断。</p>
 *
 * <p>原版的范围（{@code follow_range}，默认 35 格）、随机间隔、目标类型、隐身 / 创造 / 队友等过滤全部照旧。
 * 非会拆僵尸完全不受影响；配置 {@code breakerSenseThroughWalls=false} 可整体关掉这项能力。</p>
 *
 * <p>26.2 的 {@code TargetingConditions.test} 先跑 selector、后查 range；而候选来自按 follow_range
 * 膨胀的立方体 AABB，角落里的目标可能远超过 follow_range。这里先用同一个范围做一次距离前置过滤，
 * 避免对这些注定会被 range 拒绝的目标做 {@link BreakerSensing#canSense} 的完整射线遍历。前置过滤取
 * {@code max(follow_range, 2)}（原版距离判定有 2 格下限，且可见度系数不会把范围放大），不改变最终结果。</p>
 */
@Mixin(NearestAttackableTargetGoal.class)
public abstract class NearestAttackableTargetGoalMixin {

    @Inject(
            method = "getTargetConditions()Lnet/minecraft/world/entity/ai/targeting/TargetingConditions;",
            at = @At("RETURN"),
            cancellable = true
    )
    private void zombiesense$breakerSensesThroughBreakables(CallbackInfoReturnable<TargetingConditions> cir) {
        Mob mob = ((TargetGoalAccessor) (Object) this).zombiesense$mob();
        if (!BreakerZombies.isBreaker(mob) || !SenseConfig.BREAKER_SENSE_THROUGH_WALLS.get()) {
            return;
        }
        TargetingConditions original = cir.getReturnValue();
        TargetingConditions.Selector previous = ((TargetingConditionsAccessor) original).zombiesense$selector();
        double followRange = mob.getAttributeValue(Attributes.FOLLOW_RANGE);
        // 原版 range <= 0 表示不做范围限制；有范围时允许的最远距离是 max(range * 可见度, 2)，可见度 <= 1。
        double rangeLimit = Math.max(2.0D, followRange);
        double maxDistanceSqr = followRange <= 0.0D ? Double.POSITIVE_INFINITY : rangeLimit * rangeLimit;
        TargetingConditions filtered = original.copy().ignoreLineOfSight();
        filtered.selector((target, level) ->
                mob.distanceToSqr(target) <= maxDistanceSqr
                        && (previous == null || previous.test(target, level))
                        && BreakerSensing.canSense(mob, target));
        cir.setReturnValue(filtered);
    }
}
