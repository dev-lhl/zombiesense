package com.zombiesense.mixin;

import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.target.TargetGoal;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * 暴露 {@link TargetGoal} 的 protected 字段 {@code mob} 与 {@code unseenMemoryTicks}：
 * 前者供 {@link NearestAttackableTargetGoalMixin} 使用；后者的 setter 供 v5 在局内改了“看不见仍索敌时长”后
 * 把新值刷到已存在的 Goal 上（{@link SenseManager}）。
 *
 * <p>26.2 里 {@code mob} 声明在 {@code TargetGoal}，而注入目标是子类 {@code NearestAttackableTargetGoal}；
 * 直接 {@code @Shadow} 不沿继承链找父类字段（原因同 {@link NodeEvaluatorAccessor}），所以用访问器接口。</p>
 */
@Mixin(TargetGoal.class)
public interface TargetGoalAccessor {

    @Accessor("mob")
    Mob zombiesense$mob();

    @Accessor("unseenMemoryTicks")
    void zombiesense$setUnseenMemoryTicks(int ticks);
}
