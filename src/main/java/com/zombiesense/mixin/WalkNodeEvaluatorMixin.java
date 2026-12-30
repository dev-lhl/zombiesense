package com.zombiesense.mixin;

import com.zombiesense.BreakPathfinding;
import com.zombiesense.BreakPathfinding.Session;
import com.zombiesense.BreakerZombies;
import com.zombiesense.HeavyPathCapability;
import com.zombiesense.BuildPathfinding;
import com.zombiesense.PathFallback;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;

import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.PathNavigationRegion;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.level.pathfinder.PathfindingContext;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 让“会拆僵尸”在追逐目标 / 走向路径点且玩家不超过 35 格时按 {@link BreakPathfinding} 的规则寻路。五个注入点：
 * <ol>
 *     <li>{@code getPathType(PathfindingContext, int, int, int)}：逐格类型判定入口，可拆方块改判为可走；</li>
 *     <li>{@code getPathTypeOfMob}：别让原版的 {@code OPEN} 压缩把“头顶压着可拆方块”误判成可以直接掉下去；</li>
 *     <li>{@code getNodeAndUpdateCostToMax}：原版给节点定类型 / 代价的地方，追加该节点脚 + 头的破坏代价；</li>
 *     <li>{@code getNeighbors}：原版邻居生成之后，去掉要拆墙的斜向邻居、追加 45° 上 / 45° 下 / 垂直下；</li>
 *     <li>{@code prepare}：每次搜索开始时清空“已加价节点”集合，防止同一节点被反复加价。</li>
 * </ol>
 *
 * <p>当前生物、节点缓存、当前上下文都通过 {@link NodeEvaluatorAccessor} 从父类取，所有计算都在
 * {@link BreakPathfinding} 里用公开方法完成，不需要 shadow 任何成员。本 mod 不新增 PathType；
 * 破坏代价是按节点加在 {@code costMalus} 上的，与 26.3 的 {@code g = g + distance + costMalus} 一起生效。</p>
 *
 * <p>v0.4.5：默认只有 {@link PathFallback} 为一次原版失败的搜索加装“本次允许重型规则”的线程内标记时，
 * 这些注入才真正改判、加代价、扩邻居；普通原版寻路即使来自 breaker 也保持原样。旧策略仍可由配置切回。</p>
 */
@Mixin(WalkNodeEvaluator.class)
public abstract class WalkNodeEvaluatorMixin {

    /** 本次搜索里已经加过破坏代价的节点（打包坐标）。同一节点会被多个邻居反复生成，只加一次。 */
    @Unique
    private final LongSet zombiesense$penalized = new LongOpenHashSet();

    /** 本次搜索内复用的会话；每次 prepare 清空，避免每个节点都新建 Session（一次搜索上千个短命对象）。 */
    @Unique
    private Session zombiesense$cachedSession;

    /** 本次搜索内可以用来搭路的方块（v0.4.0）；null = 这只僵尸这次搜索不搭路。随会话一起在 prepare 时清空。 */
    @Unique
    private Block zombiesense$buildBlock;

    @Unique
    private static Mob zombiesense$breaker(Object evaluator) {
        Mob mob = ((NodeEvaluatorAccessor) evaluator).zombiesense$mob();
        return mob != null && BreakerZombies.capabilityOf(mob) != HeavyPathCapability.NONE ? mob : null;
    }

    /** 含破坏／搭建寻路的会话（v5：携带本次能力）；默认只在原版失败后的兜底搜索里返回非 null。 */
    @Unique
    private BreakPathfinding.Session zombiesense$session() {
        Mob mob = zombiesense$breaker(this);
        if (mob == null) {
            return null;
        }
        Session cached = this.zombiesense$cachedSession;
        if (cached != null && cached.mob == mob) {
            return cached;
        }
        NodeEvaluatorAccessor accessor = (NodeEvaluatorAccessor) this;
        HeavyPathCapability capability = BreakerZombies.capabilityOf(mob);
        Session session = new BreakPathfinding.Session(mob, accessor.zombiesense$context(), capability,
                accessor.zombiesense$nodes(), this.zombiesense$penalized);
        this.zombiesense$cachedSession = session;
        // v5：只有带搭建预算的会话才追加搭建节点；手里有方块但不会拆的僵尸只拿到这一半。
        this.zombiesense$buildBlock = capability.canBuild() ? BuildPathfinding.buildBlockFor(mob) : null;
        return session;
    }

    @Inject(method = "prepare(Lnet/minecraft/world/level/PathNavigationRegion;Lnet/minecraft/world/entity/Mob;)V", at = @At("RETURN"))
    private void zombiesense$resetPenalties(PathNavigationRegion level, Mob entity, CallbackInfo ci) {
        this.zombiesense$penalized.clear();
        this.zombiesense$cachedSession = null;
        this.zombiesense$buildBlock = null;
    }

    @Inject(
            method = "getPathType(Lnet/minecraft/world/level/pathfinder/PathfindingContext;III)Lnet/minecraft/world/level/pathfinder/PathType;",
            at = @At("HEAD"),
            cancellable = true
    )
    private void zombiesense$pathThroughBreakables(PathfindingContext context, int x, int y, int z, CallbackInfoReturnable<PathType> cir) {
        Mob mob = zombiesense$breaker(this);
        if (mob == null) {
            return;
        }
        PathType type = BreakPathfinding.breakPathType(mob, context, x, y, z);
        if (type != null) {
            cir.setReturnValue(type);
        }
    }

    /**
     * 修 {@code getPathTypeOfMob} 的 {@code OPEN} 压缩：脚格空、头顶是可拆实心方块时，原版合并规则会因为
     * “最高 malus 仍是 0”而整列返回 {@code OPEN}，把“要先拆开头顶那块才能通过”误当成“可以直接掉下去”。
     * 碰撞箱里只要有被 {@link BreakPathfinding#breakPathType} 改判的格子，就不接受这个压缩，返回 {@code WALKABLE}。
     */
    @Inject(
            method = "getPathTypeOfMob(Lnet/minecraft/world/level/pathfinder/PathfindingContext;IIILnet/minecraft/world/entity/Mob;)Lnet/minecraft/world/level/pathfinder/PathType;",
            at = @At("RETURN"),
            cancellable = true
    )
    private void zombiesense$keepBreakableCeiling(
            PathfindingContext context, int x, int y, int z, Mob mob, CallbackInfoReturnable<PathType> cir) {
        if (cir.getReturnValue() != PathType.OPEN || zombiesense$breaker(this) == null) {
            return;
        }
        if (BreakPathfinding.boxContainsConvertedBlock(mob, context, x, y, z)) {
            cir.setReturnValue(PathType.WALKABLE);
        }
    }

    @Inject(
            method = "getNodeAndUpdateCostToMax(IIILnet/minecraft/world/level/pathfinder/PathType;F)Lnet/minecraft/world/level/pathfinder/Node;",
            at = @At("RETURN")
    )
    private void zombiesense$chargeBreak(int x, int y, int z, PathType pathType, float cost, CallbackInfoReturnable<Node> cir) {
        Session session = this.zombiesense$session();
        if (session == null || !session.canBreak()) {
            return;
        }
        session.addPenalty(cir.getReturnValue(), BreakPathfinding.nodePenalty(session.context, x, y, z));
    }

    @Inject(
            method = "getNeighbors([Lnet/minecraft/world/level/pathfinder/Node;Lnet/minecraft/world/level/pathfinder/Node;)I",
            at = @At("RETURN"),
            cancellable = true
    )
    private void zombiesense$breakMoves(Node[] neighbors, Node pos, CallbackInfoReturnable<Integer> cir) {
        Session session = this.zombiesense$session();
        if (session == null) {
            return;
        }
        int count = cir.getReturnValueI();
        if (session.canBreak()) {
            count = BreakPathfinding.dropDiagonalBreaks(neighbors, pos, count, session.context);
            count = BreakPathfinding.addVerticalBreakMoves(neighbors, pos, count, session);
        }
        // 搭路（v0.4.0；v5 起不要求会拆）：手里有方块时再追加横桥 / 45° 斜坡 / 垂直搭柱三类节点。
        if (session.capability.canBuild()) {
            count = BuildPathfinding.addBuildMoves(neighbors, pos, count, session, this.zombiesense$buildBlock);
        }
        if (count != cir.getReturnValueI()) {
            cir.setReturnValue(count);
        }
    }
}
