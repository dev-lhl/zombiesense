package com.zombiesense;

import com.zombiesense.BreakPathfinding.Session;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.CollisionGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.level.pathfinder.PathfindingContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import net.neoforged.neoforge.event.EventHooks;
import org.jspecify.annotations.Nullable;

/**
 * 搭路寻路：给“手里拿着正常方块的受管僵尸”的 A* 补上原版没有的三类移动。每一步都要先放一块手里的方块
 * （v5 起优先用副手，主手是方块时也可以），所以每个搭建节点都带 {@code buildPathCost} 的代价，绕路更便宜时 A* 不会选它。
 *
 * <ul>
 *     <li><b>横向搭桥</b>：同层相邻格是空气、它的正下方是空的（空气 / 水 / 岩浆）→ 在下方放一块；</li>
 *     <li><b>45° 斜坡</b>：相邻列高一格是空气、相邻列脚下那格是空的 → 在那格放一块，然后跳上去；</li>
 *     <li><b>垂直搭柱</b>：本列头顶两格是空的 → 跳起，在自己脚下那格放一块，落在新方块上。</li>
 * </ul>
 *
 * <p>26.3 的 {@code WalkNodeEvaluator#findAcceptedNode} 对空气格只会 {@code tryFindFirstGroundNodeBelow}（掉下去）或
 * 返回不可走，永远不会“在空中补一块地板”。这里在同一张邻居表的末尾追加搭建节点（类型 {@code WALKABLE}、代价 = 搭建代价），
 * 原版的掉落节点照旧保留：缺口不深、能直接跳下去时掉落更便宜，A* 自然不搭。</p>
 *
 * <p>A* 不记录“手里还剩几块”，所以代价与剩余数量无关；方块用完后 {@link #heldBuildBlock} 返回 null，
 * 下一次寻路就不再出现搭建节点，走到一半的僵尸会在缺口前停下、改走别的路。</p>
 *
 * <p>只沿四个正交方向搭，不搭斜向桥；放置条件见 {@link #canPlaceSupportInSnapshot}。</p>
 */
public final class BuildPathfinding {

    /** 每个节点最多追加的搭建邻居数：4 个方向各一个横桥 + 一个斜坡，再加一个垂直搭柱。 */
    private static final int MAX_BUILD_MOVES = 9;

    /** 落点周围每格岩浆 / 火的额外加价。 */
    private static final float HAZARD_COST = 2.0F;

    private BuildPathfinding() {
    }

    /**
     * 手里可以用来搭路的方块及其所在槽位。
     */
    public record HeldBlock(Block block, EquipmentSlot slot) {
    }

    /**
     * 这只生物现在能不能用手里的方块搭路。返回要放的方块，null = 不能（功能关着、受管前提不满足、手里没有
     * 正常方块、mobGriefing 不允许）。每次寻路调用一次，结果在同一搜索内复用。
     */
    public static @Nullable Block buildBlockFor(Mob mob) {
        HeldBlock held = heldBuildBlock(mob);
        return held != null && BreakerZombies.canBuild(mob) ? held.block() : null;
    }

    /**
     * 手里的正常方块：v5 起<b>副手优先</b>（副手只存方块），副手没有再看主手；都没有则 null。
     * “正常方块”见 {@link DualWield#isNormalBlockItem}。
     */
    public static @Nullable HeldBlock heldBuildBlock(Mob mob) {
        ItemStack offhand = mob.getOffhandItem();
        if (DualWield.isNormalBlockItem(offhand) && offhand.getItem() instanceof BlockItem offhandItem) {
            return new HeldBlock(offhandItem.getBlock(), EquipmentSlot.OFFHAND);
        }
        ItemStack main = mob.getMainHandItem();
        if (DualWield.isNormalBlockItem(main) && main.getItem() instanceof BlockItem mainItem) {
            return new HeldBlock(mainItem.getBlock(), EquipmentSlot.MAINHAND);
        }
        return null;
    }

    /**
     * 这个位置能不能放成一块支撑方块（寻路用的轻量版，只看得到的世界快照）：原来是可替换的（空气 / 水 / 岩浆 / 草等）、
     * 新方块放下后是完整一格、这格里没有其它生物（{@code source} 自己不算：垂直搭柱时方块就放在自己脚下）。
     * {@code canSurvive} 要完整的 {@code LevelReader}，寻路快照 {@code PathNavigationRegion} 不是，所以放到真正
     * 放置前的 {@link #canPlaceSupport(ServerLevel, Mob, Block, BlockPos)} 里再查。
     */
    public static <L extends BlockGetter & CollisionGetter> boolean canPlaceSupportInSnapshot(
            L level, Mob source, Block block, BlockPos pos) {
        if (!level.getBlockState(pos).canBeReplaced()) {
            return false;
        }
        BlockState state = block.defaultBlockState();
        if (!isFullSupport(state, level, pos)) {
            return false;
        }
        return level.noCollision(source, new AABB(pos));
    }

    /** 真正放置前的完整检查：轻量版 + 新方块在这里能存活。 */
    public static boolean canPlaceSupport(ServerLevel level, Mob source, Block block, BlockPos pos) {
        return canPlaceSupportInSnapshot(level, source, block, pos) && block.defaultBlockState().canSurvive(level, pos);
    }

    /** 真正放下：先问保护类 mod（{@code BlockEvent.EntityPlaceEvent}），再 {@code setBlockAndUpdate}。 */
    public static boolean place(ServerLevel level, Mob placer, Block block, BlockPos pos) {
        if (!canPlaceSupport(level, placer, block, pos)) {
            return false;
        }
        if (EventHooks.onBlockPlace(placer, BlockSnapshot.create(level.dimension(), level, pos), Direction.UP)) {
            return false;
        }
        return level.setBlockAndUpdate(pos, block.defaultBlockState());
    }

    /** 这个节点脚下有没有能站的完整方块（与寻路里的 {@link #isSupportSlot} 相反）。 */
    public static boolean hasSupport(BlockGetter level, BlockPos node) {
        BlockPos below = node.below();
        return isFullSupport(level.getBlockState(below), level, below);
    }

    private static boolean isFullSupport(BlockState state, BlockGetter level, BlockPos pos) {
        VoxelShape shape = state.getCollisionShape(level, pos);
        return !shape.isEmpty() && shape.max(Direction.Axis.Y) >= 1.0D;
    }

    // ------------------------------------------------------------------
    // 邻居追加
    // ------------------------------------------------------------------

    /**
     * 在原版（和含破坏）邻居之后追加搭建移动，返回新的邻居数。已出队（closed）的节点由 {@link Session#offer} 跳过。
     *
     * <p>每种移动都要求落点的脚格、头格（按需要再加头顶净空）是空气（原版类型 {@code OPEN}），要放方块的那格是
     * “可以填”的（{@link #isSupportSlot}）。落点周围的岩浆 / 火按格数加价，让 A* 尽量不贴着岩浆搭。</p>
     */
    public static int addBuildMoves(Node[] neighbors, Node pos, int count, Session session, @Nullable Block block) {
        if (block == null || count + MAX_BUILD_MOVES > neighbors.length) {
            return count;
        }
        PathfindingContext context = session.context;
        int y = pos.y;

        // 向上跳需要当前列头顶净空；自己的脚格、头格当然是空气（正站在这里）。
        boolean canJumpUp = context.getPathTypeFromState(pos.x, y + 1, pos.z) == PathType.OPEN
                && context.getPathTypeFromState(pos.x, y + 2, pos.z) == PathType.OPEN;

        for (Direction direction : Direction.Plane.HORIZONTAL) {
            int x = pos.x + direction.getStepX();
            int z = pos.z + direction.getStepZ();

            // 横向搭桥：相邻格脚、头是空气，脚下那格可以填。
            if (isOpen(context, x, y, z) && isOpen(context, x, y + 1, z) && isSupportSlot(context, x, y - 1, z)
                    && placeable(session, block, x, y - 1, z)) {
                count = session.offer(neighbors, count, x, y, z, buildCost(context, x, y, z));
            }

            // 45° 斜坡：相邻列高一格是空气，相邻列脚下那格可以填，本列头顶有净空。
            if (canJumpUp && isOpen(context, x, y + 1, z) && isOpen(context, x, y + 2, z) && isSupportSlot(context, x, y, z)
                    && placeable(session, block, x, y, z)) {
                count = session.offer(neighbors, count, x, y + 1, z, buildCost(context, x, y + 1, z));
            }
        }

        // 垂直搭柱：本列三格（脚、头、头顶净空）是空气，在脚那格放一块。脚下必须真是站在完整方块上，而不是台阶 / 栅栏顶。
        if (canJumpUp && isOpen(context, pos.x, y, pos.z) && hasSupport(context.level(), pos.asBlockPos())
                && placeable(session, block, pos.x, y, pos.z)) {
            count = session.offer(neighbors, count, pos.x, y + 1, pos.z, buildCost(context, pos.x, y + 1, pos.z));
        }

        return count;
    }

    private static boolean isOpen(PathfindingContext context, int x, int y, int z) {
        return context.getPathTypeFromState(x, y, z) == PathType.OPEN;
    }

    /** 可以填进方块的格：空气、水或岩浆（放下方块时原版会直接替换流体）。 */
    private static boolean isSupportSlot(PathfindingContext context, int x, int y, int z) {
        PathType type = context.getPathTypeFromState(x, y, z);
        return type == PathType.OPEN || type == PathType.WATER || type == PathType.LAVA;
    }

    private static boolean placeable(Session session, Block block, int x, int y, int z) {
        return canPlaceSupportInSnapshot(session.context.level(), session.mob, block, new BlockPos(x, y, z));
    }

    /** 搭建代价 + 落点周围 3×3×3 里每格岩浆 / 火的额外加价。 */
    private static float buildCost(PathfindingContext context, int x, int y, int z) {
        float cost = (float) (double) SenseConfig.BUILD_PATH_COST.get();
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                for (int dz = -1; dz <= 1; dz++) {
                    PathType type = context.getPathTypeFromState(x + dx, y + dy, z + dz);
                    if (type == PathType.LAVA || type == PathType.FIRE) {
                        cost += HAZARD_COST;
                    }
                }
            }
        }
        return cost;
    }
}
