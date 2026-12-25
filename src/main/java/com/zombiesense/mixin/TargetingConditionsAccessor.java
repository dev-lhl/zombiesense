package com.zombiesense.mixin;

import net.minecraft.world.entity.ai.targeting.TargetingConditions;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * 读取 {@link TargetingConditions} 的 private 字段 {@code selector}。
 *
 * <p>{@link NearestAttackableTargetGoalMixin} 要在原版索敌条件上叠加“只能隔着可拆方块感知”的过滤；
 * 原版 goal 可能本就带 selector（例如海龟的 {@code BABY_ON_LAND_SELECTOR}），所以必须取出原来的 selector
 * 一起调用，不能直接覆盖丢掉了。</p>
 */
@Mixin(TargetingConditions.class)
public interface TargetingConditionsAccessor {

    @Accessor("selector")
    TargetingConditions.Selector zombiesense$selector();
}
