package com.zombiesense.mixin;

import it.unimi.dsi.fastutil.ints.Int2ObjectMap;

import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.NodeEvaluator;
import net.minecraft.world.level.pathfinder.PathfindingContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * 暴露 {@link NodeEvaluator} 的 protected 成员，供 {@link WalkNodeEvaluatorMixin} 使用。
 *
 * <p>26.2 的 {@code WalkNodeEvaluator} 自身不再声明 {@code mob}，字段在父类 {@link NodeEvaluator}，
 * 而 {@code @Shadow} 只在 Mixin 的直接目标类里按名字找字段，不沿继承链向上，直接 shadow 会在应用 Mixin 时失败
 * （{@code @Shadow field mob was not located in the target class}）。原版也没有公开 getter，所以用访问器接口按名取。</p>
 *
 * <p>v0.3.0 增加 {@code nodes}（节点缓存）与 {@code currentContext}：含破坏寻路要自己取 / 建节点并读取世界类型。</p>
 */
@Mixin(NodeEvaluator.class)
public interface NodeEvaluatorAccessor {

    @Accessor("mob")
    Mob zombiesense$mob();

    @Accessor("currentContext")
    PathfindingContext zombiesense$context();

    @Accessor("nodes")
    Int2ObjectMap<Node> zombiesense$nodes();
}
