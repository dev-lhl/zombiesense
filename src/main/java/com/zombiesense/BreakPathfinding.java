package com.zombiesense;

import java.util.Arrays;
import java.util.EnumSet;

import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.longs.LongSet;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.level.pathfinder.PathfindingContext;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;
import org.jspecify.annotations.Nullable;

/**
 * 含破坏的寻路：给“会拆僵尸”的 A* 补上原版没有的三件事。
 *
 * <p>26.2 的 {@code WalkNodeEvaluator} 有两个与需求直接相关的事实（依据本地
 * {@code minecraft-patched-26.2.0.95-sources.jar}）：</p>
 * <ul>
 *     <li>节点类型按僵尸碰撞箱取“脚 + 头”两格的类型集合，所以只把单个方块改判为 {@code WALKABLE} 就能得到
 *         <b>两格高的平通道</b>；</li>
 *     <li>{@code findAcceptedNode} 只在同层节点不可走时才 {@code tryJumpOn}，而实心地下每个位置都被改判成可走，
 *         所以原版邻居生成<b>永远不会</b>在地下产生向上 / 向下的移动。</li>
 * </ul>
 *
 * <p>因此本类做：</p>
 * <ol>
 *     <li>{@link #breakPathType}：可拆方块改判为可走（保留原版对岩浆 / 火等邻居的危险代价）；</li>
 *     <li>{@link #nodePenalty}：站到一个节点要拆的方块（脚 + 头）按 {@code breakPathCostPerBlock + 硬度 ×
 *         breakPathCostPerHardness} 加进节点的 {@code costMalus}。26.2 的 A* 用 {@code g = g + 距离 + costMalus}，
 *         代价是加法，访问节点预算不变——同预算下 A* 自然偏好最薄、最少的墙；</li>
 *     <li>{@link #dropDiagonalBreaks}：需要拆墙的斜向移动一律去掉。原版的斜向只要求两个正交列“可走”，
 *         在地下它们都是待拆实心，斜穿会卡在墙角；改成只沿正交方向挖；</li>
 *     <li>{@link #addVerticalBreakMoves}：追加三类含破坏的竖直移动——45° 上（拆头顶净空 + 下一列脚 / 头）、
 *         45° 下（拆下一列脚 / 头）、垂直下（拆脚下）。只追加<b>需要拆</b>的移动，不拆的情况原版已经覆盖。</li>
 * </ol>
 *
 * <p>竖直上只做 45°：僵尸没有支撑不能直上，A* 会用来回折返的台阶逼近正上方目标。</p>
 */
public final class BreakPathfinding {

    /**
     * 一次搜索里 Mixin 手上的原版内部状态：当前生物、上下文、节点缓存和“已加价节点”集合。
     * 全部通过 {@code NodeEvaluatorAccessor} 取得，只用公开 / 原版已有的方法操作。
     */
    public static final class Session {
        public final Mob mob;
        public final PathfindingContext context;
        /** 本次搜索启用的能力（v5）：只有带拆预算时才把可拆方块改判为可走、追加含破坏的移动。 */
        public final HeavyPathCapability capability;
        private final Int2ObjectMap<Node> nodes;
        private final LongSet penalized;

        public Session(Mob mob, PathfindingContext context, HeavyPathCapability capability,
                Int2ObjectMap<Node> nodes, LongSet penalized) {
            this.mob = mob;
            this.context = context;
            this.capability = capability;
            this.nodes = nodes;
            this.penalized = penalized;
        }

        /** 破坏代价只加一次：同一节点会被多个邻居反复生成。 */
        public void addPenalty(Node node, float penalty) {
            if (this.capability.canBreak() && node != null && penalty > 0.0F
                    && this.penalized.add(BlockPos.asLong(node.x, node.y, node.z))) {
                node.costMalus += penalty;
            }
        }

        /** 本次搜索是否允许把可拆方块改判为可走（搭建预算的会话不允许）。 */
        public boolean canBreak() {
            return this.capability.canBreak();
        }

        /** 这个位置对应的节点是否已经出队（closed）。 */
        public boolean closed(int x, int y, int z) {
            Node node = this.nodes.get(Node.createHash(x, y, z));
            return node != null && node.closed;
        }

        /**
         * 把一个需要拆的竖直移动加入邻居表；<b>已出队（closed）的节点跳过</b>，与原版 {@code isNeighborValid} 一致。
         *
         * <p>原因（26.2 {@code PathFinder}）：只要邻居“不在开放集”就无条件写 {@code neighbor.cameFrom = current}，
         * 原版靠排除 closed 节点保证 {@code cameFrom} 不成环。若不排除，A 垂直下到 B、B 再 45° 上回已 closed 的 A，
         * 两者互相指回，搜索结束后的 {@code reconstructPath} 沿 {@code cameFrom} 无限循环，服务端线程卡死。</p>
         */
        public int offer(Node[] neighbors, int count, int x, int y, int z, float penalty) {
            if (this.closed(x, y, z)) {
                return count;
            }
            neighbors[count] = this.walkableNode(x, y, z, penalty);
            return count + 1;
        }

        /** 取 / 建节点（与原版同一张缓存表），类型定为可走、代价取原版与已记录的较大值，再加破坏代价。 */
        public Node walkableNode(int x, int y, int z, float penalty) {
            Node node = this.nodes.computeIfAbsent(Node.createHash(x, y, z), key -> new Node(x, y, z));
            node.type = PathType.WALKABLE;
            node.costMalus = Math.max(node.costMalus, this.mob.getPathfindingMalus(PathType.WALKABLE));
            this.addPenalty(node, penalty);
            return node;
        }
    }

    /** 与原版 {@code WalkNodeEvaluator#getMobJumpHeight()} 一致。 */
    private static final double MIN_JUMP_HEIGHT = 1.125;

    private BreakPathfinding() {
    }

    // ------------------------------------------------------------------
    // 代价
    // ------------------------------------------------------------------

    /** 拆一个硬度为 hardness 的方块的寻路代价（以“格”计）。 */
    public static float penalty(float hardness) {
        return (float) (SenseConfig.BREAK_PATH_COST_PER_BLOCK.get() + hardness * SenseConfig.BREAK_PATH_COST_PER_HARDNESS.get());
    }

    /**
     * 单格方块的通过代价：-1 = 不能穿（危险类、不可拆实心、门等交给原版的类型）；0 = 本来就能通过；>0 = 需要拆，值为代价。
     */
    public static float passCost(PathfindingContext context, int x, int y, int z) {
        PathType raw = context.getPathTypeFromState(x, y, z);
        if (raw == PathType.OPEN) {
            return 0.0F;
        }
        if (raw != PathType.BLOCKED && raw != PathType.FENCE && raw != PathType.LEAVES) {
            return -1.0F;
        }
        BlockPos pos = new BlockPos(x, y, z);
        if (!BreakerZombies.isBreakable(context.level(), pos)) {
            return -1.0F;
        }
        return penalty(context.level().getBlockState(pos).getDestroySpeed(context.level(), pos));
    }

    /** 站到这个节点（脚 + 头）要拆的方块代价之和；不涉及拆则为 0。 */
    public static float nodePenalty(PathfindingContext context, int x, int y, int z) {
        return Math.max(0.0F, passCost(context, x, y, z)) + Math.max(0.0F, passCost(context, x, y + 1, z));
    }

    // ------------------------------------------------------------------
    // 节点类型改判
    // ------------------------------------------------------------------

    /**
     * 寻路阶段：这个位置的可拆方块是否改判为可走。返回 null = 保持原版判定。
     *
     * <p>只接管原版判定为不可走且属于“实心障碍”的三种类型（{@code BLOCKED / FENCE / LEAVES}）；
     * 岩浆、细雪、仙人掌等有负面含义的类型不碰。木门（{@code DOOR_WOOD_CLOSED}）也不碰，原版自己会转成
     * {@code WALKABLE_DOOR}。能跳上去的单格方块同样保持原版判定。</p>
     *
     * <p>改判结果仍走原版 {@code checkNeighbourBlocks}：紧挨着岩浆 / 火 / 水的可拆方块会得到原版的危险代价
     * （{@code FIRE_IN_NEIGHBOR} 等），而不是被当成普通可走格。</p>
     */
    public static @Nullable PathType breakPathType(Mob mob, PathfindingContext context, int x, int y, int z) {
        if (!BreakerZombies.capabilityOf(mob).canBreak()) {
            return null;
        }
        BlockPos pos = new BlockPos(x, y, z);
        PathType vanilla = WalkNodeEvaluator.getPathTypeStatic(context, pos.mutable());
        if (vanilla != PathType.BLOCKED && vanilla != PathType.FENCE && vanilla != PathType.LEAVES) {
            return null;
        }
        if (!BreakerZombies.isBreakable(context.level(), pos) || BreakerZombies.isSteppableCube(context.level(), pos)) {
            return null;
        }
        return WalkNodeEvaluator.checkNeighbourBlocks(context, x, y, z, PathType.WALKABLE);
    }

    /**
     * 这个“生物碰撞箱所在的一列格”里，有没有被 {@link #breakPathType} 改判过的方块
     * （原版是实心障碍、我们把它当成可拆的可走格）。
     *
     * <p>26.2 {@code WalkNodeEvaluator#getPathTypeOfMob} 的合并规则最后有一句：脚格类型是 {@code OPEN}、碰撞箱里
     * 其他格子的最大 malus 还是 0 时，把整列压回 {@code OPEN}。原版这么写没问题（实心方块 malus 是 -1，会被提前挡掉）；
     * 但我们把可拆的实心方块改成了 {@code WALKABLE}（malus 0），于是“脚格是空的、头顶却压着一块可拆木板”的
     * 矮洞会被压成 {@code OPEN}——A* 的 {@code findAcceptedNode} 随即走 {@code tryFindFirstGroundNodeBelow}，
     * 直接给出下一层的落点，却没有把头顶那块真挡路的方块算进要拆的格子里。僵尸会照着这条“假路”去顶墙，
     * {@link BreakBlocksGoal} 又只看路径节点本身（那里是空气），找不到可拆目标，于是一起卡住。
     * 返回 true 时 Mixin 不再接受 {@code OPEN} 压缩，改用 {@code WALKABLE}（该节点脚 + 头的破坏代价照常由
     * {@link #nodePenalty} 记在节点上）。</p>
     */
    public static boolean boxContainsConvertedBlock(Mob mob, PathfindingContext context, int x, int y, int z) {
        if (!BreakerZombies.capabilityOf(mob).canBreak()) {
            return false;
        }
        int width = Mth.floor(mob.getBbWidth() + 1.0F);
        int height = Mth.floor(mob.getBbHeight() + 1.0F);
        int depth = Mth.floor(mob.getBbWidth() + 1.0F);
        for (int dx = 0; dx < width; dx++) {
            for (int dy = 0; dy < height; dy++) {
                for (int dz = 0; dz < depth; dz++) {
                    if (breakPathType(mob, context, x + dx, y + dy, z + dz) != null) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    // ------------------------------------------------------------------
    // 邻居修正
    // ------------------------------------------------------------------

    /**
     * 去掉需要拆墙的斜向邻居：斜列自己或两侧正交列任一需要拆就丢掉。
     * 原地压缩数组，返回新的邻居数。
     */
    public static int dropDiagonalBreaks(Node[] neighbors, Node pos, int count, PathfindingContext context) {
        int write = 0;
        for (int i = 0; i < count; i++) {
            Node node = neighbors[i];
            boolean drop = false;
            if (node.x != pos.x && node.z != pos.z) {
                drop = nodePenalty(context, node.x, node.y, node.z) > 0.0F;
                for (int j = 0; j < count && !drop; j++) {
                    Node other = neighbors[j];
                    if ((other.x == node.x && other.z == pos.z) || (other.x == pos.x && other.z == node.z)) {
                        drop = nodePenalty(context, other.x, other.y, other.z) > 0.0F;
                    }
                }
            }
            if (!drop) {
                neighbors[write++] = node;
            }
        }
        if (write < count) {
            Arrays.fill(neighbors, write, count, null);
        }
        return write;
    }

    /**
     * 追加含破坏的竖直移动（见类注释）。只追加需要拆的移动；目的地还必须是原版意义上的可走节点（{@code WALKABLE}
     * 且代价非负），并且脚下是实心可站立的方块。已出队（closed）的节点不再追加，见 {@link Session#offer}。
     *
     * <p>目的地类型用 {@link #typeAfterBreaking} 而不是原版 {@code getPathTypeOfMob}：竖直拆墙移动的落点格常常正是
     * “能跳上去”的台阶形方块（下方实心、上方是空的）。{@link #breakPathType} 为保留原版跳台阶把它留给
     * {@code tryJumpOn}，但原版 {@code tryJumpOn} 只对“落点上方是空”的台阶成功；落点格本身可拆时（例如楼梯顶端那一列
     * 木板上还压着“挡住楼梯的一格”）原版拿不到可走类型，于是这些移动会永远生成不出来，僵尸只会平着挖、不会爬台阶。
     * 所以这里按“把可拆方块全部拆开之后”的类型来判定落点。</p>
     */
    public static int addVerticalBreakMoves(Node[] neighbors, Node pos, int count, Session session) {
        PathfindingContext context = session.context;
        Mob mob = session.mob;
        int minY = context.level().getMinY();
        double jumpHeight = Math.max(MIN_JUMP_HEIGHT, mob.maxUpStep());
        double floorHere = WalkNodeEvaluator.getFloorLevel(context.level(), pos.asBlockPos());

        // 跳起时头顶的净空：当前列头上方那格必须能通过（必要时拆掉）。
        float aboveHead = passCost(context, pos.x, pos.y + 2, pos.z);
        boolean canJump = aboveHead >= 0.0F && passCost(context, pos.x, pos.y + 1, pos.z) >= 0.0F;

        for (Direction direction : Direction.Plane.HORIZONTAL) {
            int x = pos.x + direction.getStepX();
            int z = pos.z + direction.getStepZ();

            // 45° 上：下一列脚 (y+1)、头 (y+2)，加上当前列头顶净空 (y+2)。
            if (canJump) {
                float feet = passCost(context, x, pos.y + 1, z);
                float head = passCost(context, x, pos.y + 2, z);
                float cost = feet + head + aboveHead;
                if (feet >= 0.0F && head >= 0.0F && cost > 0.0F
                        && standableFloor(context, x, pos.y, z)
                        && WalkNodeEvaluator.getFloorLevel(context.level(), new BlockPos(x, pos.y + 1, z)) - floorHere <= jumpHeight
                        && acceptable(typeAfterBreaking(mob, context, x, pos.y + 1, z), mob)) {
                    count = session.offer(neighbors, count, x, pos.y + 1, z, cost);
                }
            }

            // 45° 下：下一列脚 (y-1)、头 (y)。
            if (pos.y - 2 >= minY) {
                float feet = passCost(context, x, pos.y - 1, z);
                float head = passCost(context, x, pos.y, z);
                float cost = feet + head;
                if (feet >= 0.0F && head >= 0.0F && cost > 0.0F
                        && standableFloor(context, x, pos.y - 2, z)
                        && acceptable(typeAfterBreaking(mob, context, x, pos.y - 1, z), mob)) {
                    count = session.offer(neighbors, count, x, pos.y - 1, z, cost);
                }
            }
        }

        // 垂直下：只拆脚下那一格，掉下去后头所在格就是原来脚的位置。
        if (pos.y - 2 >= minY) {
            float under = passCost(context, pos.x, pos.y - 1, pos.z);
            if (under > 0.0F && standableFloor(context, pos.x, pos.y - 2, pos.z)
                    && acceptable(typeAfterBreaking(mob, context, pos.x, pos.y - 1, pos.z), mob)) {
                count = session.offer(neighbors, count, pos.x, pos.y - 1, pos.z, under);
            }
        }

        return count;
    }

    /** 实心、可站立、没有负面含义的地面：原版逐格类型为 {@code BLOCKED}（完整实心方块，含玻璃等）。 */
    private static boolean standableFloor(PathfindingContext context, int x, int y, int z) {
        return context.getPathTypeFromState(x, y, z) == PathType.BLOCKED;
    }

    private static boolean acceptable(PathType type, Mob mob) {
        return type == PathType.WALKABLE && mob.getPathfindingMalus(type) >= 0.0F;
    }

    /**
     * 把“能跳上去的单格方块”也视作可拆时，僵尸站在 (x, y, z) 的节点类型：与 26.2 {@code WalkNodeEvaluator.getPathTypeOfMob}
     * 相同的合并规则（按碰撞箱逐格取类型再合并），只是逐格改用 {@link #cellTypeAfterBreaking}。
     *
     * <p>只用于判定“拆开之后的落点能不能站”：{@link #breakPathType} 把普通台阶留给原版 {@code tryJumpOn}，但台阶顶上
     * 那一格（例如楼梯顶端那列木板上压着的方块）同样满足“下方实心、上方空”的形状，会被一并留给原版；而原版
     * {@code tryJumpOn} 只对“落点上方是空”的台阶成功，落点格本身可拆时它拿不到可走类型。这里不设这个例外。</p>
     */
    private static PathType typeAfterBreaking(Mob mob, PathfindingContext context, int x, int y, int z) {
        int width = Mth.floor(mob.getBbWidth() + 1.0F);
        int height = Mth.floor(mob.getBbHeight() + 1.0F);
        int depth = Mth.floor(mob.getBbWidth() + 1.0F);
        EnumSet<PathType> types = EnumSet.noneOf(PathType.class);
        for (int dx = 0; dx < width; dx++) {
            for (int dy = 0; dy < height; dy++) {
                for (int dz = 0; dz < depth; dz++) {
                    types.add(cellTypeAfterBreaking(context, x + dx, y + dy, z + dz));
                }
            }
        }
        if (types.size() == 1) {
            return types.iterator().next();
        }
        if (types.contains(PathType.FENCE)) {
            return PathType.FENCE;
        }
        if (types.contains(PathType.UNPASSABLE_RAIL)) {
            return PathType.UNPASSABLE_RAIL;
        }
        PathType highest = PathType.BLOCKED;
        float highestMalus = mob.getPathfindingMalus(highest);
        for (PathType type : types) {
            float malus = mob.getPathfindingMalus(type);
            if (malus < 0.0F) {
                return type;
            }
            if (malus >= highestMalus) {
                highestMalus = malus;
                highest = type;
            }
        }
        PathType feetType = cellTypeAfterBreaking(context, x, y, z);
        if (feetType == PathType.OPEN && highest != PathType.OPEN && highestMalus == 0.0F) {
            return PathType.OPEN;
        }
        return highest;
    }

    /** 单格：可拆方块（含“能跳上去”的台阶形方块）改判为 {@code WALKABLE}，其余按原版 {@code getPathTypeStatic}；危险邻块照旧。 */
    private static PathType cellTypeAfterBreaking(PathfindingContext context, int x, int y, int z) {
        BlockPos pos = new BlockPos(x, y, z);
        PathType vanilla = WalkNodeEvaluator.getPathTypeStatic(context, pos.mutable());
        if (vanilla == PathType.BLOCKED || vanilla == PathType.FENCE || vanilla == PathType.LEAVES) {
            if (BreakerZombies.isBreakable(context.level(), pos)) {
                return WalkNodeEvaluator.checkNeighbourBlocks(context, x, y, z, PathType.WALKABLE);
            }
        }
        return vanilla;
    }
}
