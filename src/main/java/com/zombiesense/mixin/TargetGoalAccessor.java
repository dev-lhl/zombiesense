package com.zombiesense.mixin;

import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.target.TargetGoal;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * 暴露 {@link TargetGoal} 的 protected 字段 {@code mob}，供 {@link NearestAttackableTargetGoalMixin} 使用。
 *
 * <p>26.2 里 {@code mob} 声明在 {@code TargetGoal}，而注入目标是子类 {@code NearestAttackableTargetGoal}；
 * 直接 {@code @Shadow} 不沿继承链找父类字段（原因同 {@link NodeEvaluatorAccessor}），所以用访问器接口。</p>
 */
@Mixin(TargetGoal.class)
public interface TargetGoalAccessor {

    @Accessor("mob")
    Mob zombiesense$mob();
}
