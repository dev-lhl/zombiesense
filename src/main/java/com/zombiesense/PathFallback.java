package com.zombiesense;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.PathNavigationRegion;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.level.pathfinder.PathFinder;
import net.minecraft.world.phys.Vec3;

/**
 * 原版优先的含拆／搭寻路兜底。
 *
 * <p>普通寻路仍由 26.3 的 {@link PathFinder} 完整跑一次；只有它<b>没有得到完整路径且确认卡住</b>，而且这只僵尸
 * 有拆 / 搭预算（{@link BreakerZombies#heavyCandidate}：会拆、或手里有正常方块）、正在 35 格内追玩家／走向玩家路径点
 * （或其他目标）时，才在当前障碍附近再跑一次带拆、搭规则的搜索。兜底搜索沿用原来的目标和代价，
 * 但受独立长度与访问节点上限约束；它不会改写原版结果之外的普通寻路。</p>
 *
 * <p><b>v5 的额度</b>：不再按维度每 2 tick 一次，而是由 {@link HeavyPathScheduler} 按区块冷却（默认 10 tick）
 * 并在冷却期内按顺位排队；排队中的申请由调度器发“票据”并让它重新寻路，这里见到票据就直接启动。</p>
 *
 * <p>{@link #afterVanilla} 由 {@code PathFinderMixin} 在原版 {@code findPath} 返回时调用。兜底期间在同一个
 * 服务端线程上设置 {@link #ARMED}（僵尸 + 本次能力），让 {@code WalkNodeEvaluatorMixin} 只给这次搜索启用拆、搭邻居。
 * 原版 {@code findPath} 会递归再次进入 Mixin，见 ARMED 就直接返回，不再套娃。</p>
 *
 * <p>所有运行期状态只在服务端主线程读写；一次搜索里的世界读取仍是同步的，没有工作线程。</p>
 */
public final class PathFallback {

    /** 当前线程正在执行一次重型兜底：僵尸 + 本次启用的能力。普通原版寻路时为 null。 */
    private static final ThreadLocal<Armed> ARMED = new ThreadLocal<>();

    /** 每只僵尸最近一次兜底尝试；弱引用，实体卸载后可回收。 */
    private static final Map<Mob, AttemptState> ATTEMPTS = new WeakHashMap<>();

    private static final PathStats STATS = new PathStats();

    /** 原版连续两次失败／不完整、且期间实际位移不到 0.75 格，才认为它可能真的被挡住。 */
    private static final int STALL_CHECKS_BEFORE_FALLBACK = 2;
    private static final double STALL_MOVE_SQR = 0.75D * 0.75D;

    private PathFallback() {
    }

    private record Armed(Mob mob, HeavyPathCapability capability) {
    }

    /** 这次兜底搜索启用的能力；不是这只僵尸的兜底（或没有兜底）时返回 null。 */
    public static HeavyPathCapability armedCapability(Mob mob) {
        Armed armed = ARMED.get();
        return armed != null && armed.mob() == mob ? armed.capability() : null;
    }

    /**
     * 在原版搜索结束后决定是否兜底。返回 {@code normal} 表示不改动；返回另一条 Path 时由 Mixin 用它替换原结果。
     *
     * @param finderCap 原版这次搜索前 {@code PathFinder.maxVisitedNodes} 的值，兜底后要恢复
     */
    public static Path afterVanilla(
            PathFinder finder,
            PathNavigationRegion region,
            Mob mob,
            Set<BlockPos> targets,
            float maxPathLength,
            int reachRange,
            float maxVisitedNodesMultiplier,
            Path normal,
            int finderCap) {
        // 已经在这只僵尸的一次兜底调用里：递归返回的 Path 直接交回外层，不再启动第二次搜索。
        if (ARMED.get() != null) {
            return normal;
        }
        if (!SenseConfig.ENABLED.get() || !SenseConfig.VANILLA_FIRST_PATHFINDING.get()
                || !(mob.level() instanceof ServerLevel level) || targets.isEmpty()) {
            return normal;
        }
        HeavyPathCapability capability = BreakerZombies.heavyCandidate(mob);
        if (capability == HeavyPathCapability.NONE) {
            return normal;
        }
        if (normal != null && normal.canReach()) {
            ATTEMPTS.remove(mob);
            return normal;
        }

        long now = level.getGameTime();
        int seed = mob.getUUID().hashCode() ^ mob.getId();
        AttemptState state = ATTEMPTS.get(mob);
        if (state == null) {
            state = new AttemptState(mob.position());
            ATTEMPTS.put(mob, state);
        } else if (mob.position().distanceToSqr(state.progressAnchor) >= STALL_MOVE_SQR) {
            // 原版的部分路径只要确实把僵尸带离了上一个卡点，就继续让它走，不急着上重型规则。
            state.progressAnchor = mob.position();
            state.stalledChecks = 0;
        }
        state.stalledChecks++;

        // 不按目标坐标重置状态：目标每走一格就清退避，会让永远够不到的重型搜索反复重启。
        // 失败次数只由真正的移动、采纳后的成功或原版完整路径来清零。
        if (state.stalledChecks < STALL_CHECKS_BEFORE_FALLBACK) {
            STATS.stallGated++;
            return normal;
        }

        STATS.normalFailed++;
        if (now < state.nextAttemptTick) {
            STATS.coolingDown++;
            return normal;
        }

        int normalCap = Math.max(0, (int) (finderCap * maxVisitedNodesMultiplier));
        int requestedCap = SenseConfig.HEAVY_PATH_MAX_VISITED_NODES.get();
        int fallbackCap = Math.min(normalCap, requestedCap);
        if (fallbackCap <= 0) {
            STATS.invalidBudget++;
            return normal;
        }
        float fallbackLength = Math.min(maxPathLength, (float) SenseConfig.HEAVY_PATH_MAX_LENGTH.get().doubleValue());
        if (fallbackLength <= 0.0F) {
            STATS.invalidBudget++;
            return normal;
        }

        // v5：先看有没有调度器发的票据；没有就向本区块申请，冷却中则排队、这次先不启动。
        if (!HeavyPathScheduler.consumeTicket(mob, now)
                && HeavyPathScheduler.request(level, mob, capability, now) == HeavyPathScheduler.DEFERRED) {
            return normal;
        }

        Path heavy = null;
        RuntimeException error = null;
        long started = System.nanoTime();
        try {
            ARMED.set(new Armed(mob, capability));
            finder.setMaxVisitedNodes(fallbackCap);
            // multiplier 传 1：上限已由 finder 上的临时值直接限制。
            heavy = finder.findPath(region, mob, targets, fallbackLength, reachRange, 1.0F);
        } catch (RuntimeException e) {
            error = e;
        } finally {
            finder.setMaxVisitedNodes(finderCap);
            ARMED.remove();
            long elapsed = System.nanoTime() - started;
            STATS.started++;
            STATS.totalNanos += elapsed;
            STATS.maxNanos = Math.max(STATS.maxNanos, elapsed);
            // 无论成败，这次搜索已经花掉本区块的一次重型预算。
            HeavyPathScheduler.onStarted(level, mob, now);
        }

        if (error != null) {
            STATS.errors++;
            state.recordFailure(now, seed);
            ZombieSenseMod.LOGGER.warn("[僵尸感知] 高速兜底寻路异常（实体 {}，本次已退回原版结果）"
                    + "；连续失败会退避。", mob.getId(), error);
            return normal;
        }

        if (isBetter(heavy, normal, targets)) {
            STATS.accepted++;
            STATS.acceptedPathNodes += heavy.getNodeCount();
            state.progressAnchor = mob.position();
            state.stalledChecks = 0;
            state.recordSuccess(now, seed);
            return heavy;
        }

        if (heavy == null) {
            STATS.noPath++;
        } else {
            STATS.notBetter++;
            STATS.rejectedPathNodes += heavy.getNodeCount();
        }
        state.recordFailure(now, seed);
        return normal;
    }

    /**
     * 兜底路线必须真的更好才替换原版：到目标、原版到不了，或两条都不完整时离目标更近。
     * 多个候选目标时统一取终点到最近目标的曼哈顿距离来比较，避免各自挑不同目标导致无法比较。
     */
    private static boolean isBetter(Path heavy, Path normal, Set<BlockPos> targets) {
        if (heavy == null || heavy.getNodeCount() == 0) {
            return false;
        }
        if (heavy.canReach()) {
            return normal == null || !normal.canReach();
        }
        if (normal == null) {
            // 原版连部分路径都没有时也不能无条件采纳：至少要比起点更接近目标，不能把原地不动的路当成功。
            return endDistance(heavy, targets) + 0.5D < startDistance(heavy, targets);
        }
        if (normal.canReach()) {
            return false;
        }
        return endDistance(heavy, targets) + 0.5D < endDistance(normal, targets);
    }

    private static double endDistance(Path path, Set<BlockPos> targets) {
        Node end = path.getEndNode();
        if (end == null) {
            return Double.MAX_VALUE;
        }
        double best = Double.MAX_VALUE;
        for (BlockPos target : targets) {
            double dx = Math.abs(end.x - target.getX());
            double dy = Math.abs(end.y - target.getY());
            double dz = Math.abs(end.z - target.getZ());
            best = Math.min(best, dx + dy + dz);
        }
        return best;
    }

    private static double startDistance(Path path, Set<BlockPos> targets) {
        Node start = path.getNode(0);
        double best = Double.MAX_VALUE;
        for (BlockPos target : targets) {
            double dx = Math.abs(start.x - target.getX());
            double dy = Math.abs(start.y - target.getY());
            double dz = Math.abs(start.z - target.getZ());
            best = Math.min(best, dx + dy + dz);
        }
        return best;
    }

    /** 世界卸载时丢掉该维度的额度和僵尸重试状态，重新加载后不会继承旧世界的 tick。 */
    public static void onLevelUnload(ServerLevel level) {
        HeavyPathScheduler.onLevelUnload(level);
        ATTEMPTS.keySet().removeIf(mob -> mob.level() == level);
    }

    /** 服务器停止时清空全部运行期状态；统计由命令单独清零。 */
    public static void clearRuntime() {
        HeavyPathScheduler.clearRuntime();
        ATTEMPTS.clear();
        ARMED.remove();
    }

    public static void resetStats() {
        STATS.reset();
        HeavyPathScheduler.resetStats();
    }

    /** 供调试命令显示；不包含路径搜索内部的方块访问数，只报告兜底调用本身的可观测结果。 */
    public static List<String> statsLines() {
        List<String> lines = new ArrayList<>();
        lines.add(String.format(Locale.ROOT,
                "  原版不完整：%d；无位移门槛未到：%d；重型启动：%d；退避跳过：%d；无效上限跳过：%d",
                STATS.normalFailed + STATS.stallGated, STATS.stallGated, STATS.started,
                STATS.coolingDown, STATS.invalidBudget));
        lines.add(String.format(Locale.ROOT,
                "  采纳：%d（返回节点共 %d）；未找到路：%d；结果不如原版：%d（返回节点共 %d）；异常：%d",
                STATS.accepted, STATS.acceptedPathNodes, STATS.noPath, STATS.notBetter,
                STATS.rejectedPathNodes, STATS.errors));
        lines.add(String.format(Locale.ROOT,
                "  重型搜索耗时：总计 %.1f ms，最大 %.2f ms",
                STATS.totalNanos / 1_000_000.0D, STATS.maxNanos / 1_000_000.0D));
        lines.addAll(HeavyPathScheduler.statsLines());
        return lines;
    }

    private static final class AttemptState {
        Vec3 progressAnchor;
        int stalledChecks;
        long nextAttemptTick;

        AttemptState(Vec3 progressAnchor) {
            this.progressAnchor = progressAnchor;
        }

        void recordFailure(long now, int seed) {
            long delay = RetryBackoff.heavyFailureDelay()
                    + RetryBackoff.jitter(seed, RetryBackoff.HEAVY_JITTER_TICKS);
            this.nextAttemptTick = now + delay;
        }

        void recordSuccess(long now, int seed) {
            long delay = RetryBackoff.heavySuccessDelay(WorldConfig.effectiveSuccessCooldownTicks())
                    + RetryBackoff.jitter(seed, RetryBackoff.HEAVY_JITTER_TICKS);
            this.nextAttemptTick = now + delay;
        }
    }

    private static final class PathStats {
        long normalFailed;
        long stallGated;
        long invalidBudget;
        long started;
        long coolingDown;
        long accepted;
        long noPath;
        long notBetter;
        long errors;
        long acceptedPathNodes;
        long rejectedPathNodes;
        long totalNanos;
        long maxNanos;

        void reset() {
            this.normalFailed = 0;
            this.stallGated = 0;
            this.invalidBudget = 0;
            this.started = 0;
            this.coolingDown = 0;
            this.accepted = 0;
            this.noPath = 0;
            this.notBetter = 0;
            this.errors = 0;
            this.acceptedPathNodes = 0;
            this.rejectedPathNodes = 0;
            this.totalNanos = 0;
            this.maxNanos = 0;
        }
    }
}
