package com.zombiesense.mixin;

import java.util.Set;

import com.zombiesense.PathFallback;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.PathNavigationRegion;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.level.pathfinder.PathFinder;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * v0.4.5：只在原版 {@link PathFinder#findPath} 真正跑完一次搜索后，才有资格启动含拆／搭的兜底。
 *
 * <p>拦截 {@code PathNavigation.createPath} 会碰到“同目标旧路未走完时直接返回缓存、根本没有搜索”的短路；
 * 这里在搜索返回处判断，只处理真实结果。原版返回完整路径时原样放行；失败或不完整时交给
 * {@link PathFallback} 判断是否额外出一次受预算约束的重型搜索。</p>
 */
@Mixin(PathFinder.class)
public abstract class PathFinderMixin {

    /**
     * 原版 {@code PathNavigation} 按路径长度算出的节点上限。兜底会临时换成自己的更小上限，结束后按
     * {@code maxVisitedNodes} 恢复，不能永久改动原版导航的状态。
     */
    @Shadow
    private int maxVisitedNodes;

    @Inject(
            method = "findPath(Lnet/minecraft/world/level/PathNavigationRegion;Lnet/minecraft/world/entity/Mob;Ljava/util/Set;FIF)Lnet/minecraft/world/level/pathfinder/Path;",
            at = @At("RETURN"),
            cancellable = true
    )
    private void zombiesense$fallbackAfterVanilla(
            PathNavigationRegion region,
            Mob entity,
            Set<BlockPos> targets,
            float maxPathLength,
            int reachRange,
            float maxVisitedNodesMultiplier,
            CallbackInfoReturnable<Path> cir) {
        Path normal = cir.getReturnValue();
        Path result = PathFallback.afterVanilla(
                (PathFinder) (Object) this,
                region,
                entity,
                targets,
                maxPathLength,
                reachRange,
                maxVisitedNodesMultiplier,
                normal,
                this.maxVisitedNodes);
        if (result != normal) {
            cir.setReturnValue(result);
        }
    }
}
