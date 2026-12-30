package com.zombiesense;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.ChunkPos;

/**
 * v5：重型寻路的按区块分配，取代 v4 “每维度每 2 tick 一次”的全服额度。
 *
 * <p>每个区块一个 {@link Slot}：启动一次重型寻路后冷却 {@code heavyPathChunkCooldownTicks}（默认 10 tick）。
 * 冷却已过且没人在排队时，先到先得、立即获准；冷却期内同区块的申请进入队列，冷却一结束由 {@link #tick}
 * 按<b>顺位</b>挑一只：又能拆又能搭 &gt; 只能拆 &gt; 只能搭；同顺位按<b>血量 / 护甲权重</b>挑状态最好的；
 * 再相同则先申请的先得。</p>
 *
 * <p>获准方式是“票据”：把这只僵尸记入 {@link #TICKETS}，再调 {@code PathNavigation.recomputePath()} 让它
 * 重新走一次原版寻路；原版失败后 {@link PathFallback} 看到票据就直接启动重型搜索（不再查区块冷却），
 * 票据随之作废。若原版这次给出了完整路径，票据白拿，不启动搜索。</p>
 *
 * <p>所有状态只在服务端主线程读写。排序比较 {@link #compare} 与评分 {@link #score} 是纯计算，供策略自检覆盖。</p>
 */
public final class HeavyPathScheduler {

    /** {@link #request} 的结果：区块空闲、可以立即启动。 */
    public static final int GRANT_NOW = 0;
    /** {@link #request} 的结果：已进入本区块队列，等冷却结束后按顺位分配。 */
    public static final int DEFERRED = 1;

    /** 排队超过这么久还没轮到就作废（僵尸多半已经不卡了；下次申请会重新排队）。 */
    static final int PENDING_TIMEOUT_TICKS = 200;
    /** 票据发出后这么久还没被任何一次寻路用掉就作废。 */
    static final int TICKET_TIMEOUT_TICKS = 100;

    private static final Map<ServerLevel, Map<Long, Slot>> LEVELS = new WeakHashMap<>();

    /** 已获准、等这只僵尸下一次寻路来兑现的票据 -> 过期 tick。按实体身份键控。 */
    private static final Map<Mob, Long> TICKETS = new IdentityHashMap<>();

    private static final Stats STATS = new Stats();

    private HeavyPathScheduler() {
    }

    /** 一个区块的冷却与队列。 */
    private static final class Slot {
        /** 下一次允许启动的 tick；Long.MIN_VALUE = 从未启动过 / 不冷却。 */
        long readyTick = Long.MIN_VALUE;
        /** 冷却期内的申请，按僵尸键控（同一只重复申请只更新，不重复排队）。 */
        final Map<Mob, Pending> pending = new IdentityHashMap<>();
    }

    private record Pending(Mob mob, HeavyPathCapability capability, double score, long tick) {
    }

    // ------------------------------------------------------------------
    // 申请 / 兑现
    // ------------------------------------------------------------------

    /**
     * 这只僵尸要为当前这次原版失败的寻路启动重型搜索。返回 {@link #GRANT_NOW} 或 {@link #DEFERRED}。
     * 调用方拿到 GRANT_NOW 后应立即执行搜索，并在真正启动后调用 {@link #onStarted}。
     */
    public static int request(ServerLevel level, Mob mob, HeavyPathCapability capability, long now) {
        Slot slot = slotFor(level, mob);
        int cooldown = WorldConfig.effectiveChunkCooldownTicks();
        if (cooldown <= 0 || (now >= slot.readyTick && slot.pending.isEmpty())) {
            slot.pending.remove(mob);
            STATS.grantedNow++;
            return GRANT_NOW;
        }
        slot.pending.put(mob, new Pending(mob, capability, scoreOf(mob), now));
        STATS.deferred++;
        return DEFERRED;
    }

    /** 真正启动了一次重型搜索：本区块进入冷却。 */
    public static void onStarted(ServerLevel level, Mob mob, long now) {
        Slot slot = slotFor(level, mob);
        int cooldown = WorldConfig.effectiveChunkCooldownTicks();
        slot.readyTick = cooldown <= 0 ? Long.MIN_VALUE : now + cooldown;
    }

    /**
     * 这只僵尸是否持有票据；持有则消耗掉并返回 true。由 {@link PathFallback} 在每次原版失败的搜索前调用。
     */
    public static boolean consumeTicket(Mob mob, long now) {
        Long until = TICKETS.remove(mob);
        if (until == null) {
            return false;
        }
        if (now > until) {
            STATS.ticketsExpired++;
            return false;
        }
        STATS.ticketsConsumed++;
        return true;
    }

    /** 每个服务端 tick 末尾调用：把冷却结束的区块的队列按顺位分配。 */
    public static void tick(ServerLevel level, long now) {
        if (!TICKETS.isEmpty()) {
            TICKETS.values().removeIf(until -> now > until);
        }
        Map<Long, Slot> slots = LEVELS.get(level);
        if (slots == null) {
            return;
        }
        int cooldown = WorldConfig.effectiveChunkCooldownTicks();
        for (Slot slot : slots.values()) {
            if (slot.pending.isEmpty()) {
                continue;
            }
            prune(slot.pending, level, now);
            while (!slot.pending.isEmpty() && now >= slot.readyTick) {
                Pending best = pickBest(slot.pending);
                slot.pending.remove(best.mob());
                // 排队期间情况可能变了（方块用完、拆墙被关、目标丢失）：没资格就丢掉，再看队列里其余的。
                if (BreakerZombies.heavyCapability(best.mob()) == HeavyPathCapability.NONE
                        || !BreakerZombies.isEngaged(best.mob())) {
                    STATS.stale++;
                    continue;
                }
                slot.readyTick = cooldown <= 0 ? Long.MIN_VALUE : now + cooldown;
                TICKETS.put(best.mob(), now + TICKET_TIMEOUT_TICKS);
                STATS.granted++;
                // 让它立刻重走一次原版寻路：原版仍失败就会拿着票据启动重型搜索。
                best.mob().getNavigation().recomputePath();
                break;
            }
        }
    }

    /** 丢掉过期、死亡、已卸载的排队申请。 */
    private static void prune(Map<Mob, Pending> pending, ServerLevel level, long now) {
        Iterator<Map.Entry<Mob, Pending>> iterator = pending.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<Mob, Pending> entry = iterator.next();
            Mob mob = entry.getKey();
            if (now - entry.getValue().tick() > PENDING_TIMEOUT_TICKS
                    || mob.isRemoved() || !mob.isAlive() || mob.level() != level) {
                iterator.remove();
                STATS.expired++;
            }
        }
    }

    private static Pending pickBest(Map<Mob, Pending> pending) {
        Pending best = null;
        for (Pending candidate : pending.values()) {
            if (best == null || HeavyPathOrder.compare(candidate.capability().tier(), candidate.score(), candidate.tick(),
                    best.capability().tier(), best.score(), best.tick()) < 0) {
                best = candidate;
            }
        }
        return best;
    }

    private static Slot slotFor(ServerLevel level, Mob mob) {
        return LEVELS.computeIfAbsent(level, ignored -> new HashMap<>())
                .computeIfAbsent(mob.chunkPosition().pack(), ignored -> new Slot());
    }

    /** 取僵尸当前的状态分（规则见 {@link HeavyPathOrder}）。 */
    static double scoreOf(Mob mob) {
        double maxHealth = mob.getAttributeValue(Attributes.MAX_HEALTH);
        double healthRatio = maxHealth > 0.0D ? mob.getHealth() / maxHealth : 0.0D;
        return HeavyPathOrder.score(healthRatio, mob.getArmorValue(),
                WorldConfig.effectiveHealthWeight(), WorldConfig.effectiveArmorWeight());
    }

    // ------------------------------------------------------------------
    // 生命周期 / 统计
    // ------------------------------------------------------------------

    public static void onLevelUnload(ServerLevel level) {
        LEVELS.remove(level);
        TICKETS.keySet().removeIf(mob -> mob.level() == level);
    }

    public static void clearRuntime() {
        LEVELS.clear();
        TICKETS.clear();
    }

    public static void resetStats() {
        STATS.reset();
    }

    public static List<String> statsLines() {
        List<String> lines = new ArrayList<>();
        lines.add(String.format(Locale.ROOT,
                "  区块分配：立即获准 %d；冷却期排队 %d；排队后获准 %d；排队过期 %d；排队时已无资格 %d",
                STATS.grantedNow, STATS.deferred, STATS.granted, STATS.expired, STATS.stale));
        lines.add(String.format(Locale.ROOT,
                "  票据：兑现 %d；过期作废 %d；当前排队 %d",
                STATS.ticketsConsumed, STATS.ticketsExpired, pendingCount()));
        return lines;
    }

    private static int pendingCount() {
        int count = 0;
        for (Map<Long, Slot> slots : LEVELS.values()) {
            for (Slot slot : slots.values()) {
                count += slot.pending.size();
            }
        }
        return count;
    }

    /** 调试：本维度还有哪些区块在冷却（区块坐标：剩余 tick）。 */
    public static String cooldowns(ServerLevel level, long now) {
        Map<Long, Slot> slots = LEVELS.get(level);
        if (slots == null || slots.isEmpty()) {
            return "无";
        }
        StringBuilder builder = new StringBuilder();
        for (Map.Entry<Long, Slot> entry : slots.entrySet()) {
            long remaining = entry.getValue().readyTick - now;
            if (entry.getValue().readyTick == Long.MIN_VALUE || remaining <= 0L) {
                continue;
            }
            if (!builder.isEmpty()) {
                builder.append("；");
            }
            builder.append('(').append(ChunkPos.getX(entry.getKey())).append(',').append(ChunkPos.getZ(entry.getKey()))
                    .append(")：").append(remaining).append("t，排队 ").append(entry.getValue().pending.size());
        }
        return builder.isEmpty() ? "无" : builder.toString();
    }

    private static final class Stats {
        long grantedNow;
        long deferred;
        long granted;
        long expired;
        long stale;
        long ticketsConsumed;
        long ticketsExpired;

        void reset() {
            this.grantedNow = 0;
            this.deferred = 0;
            this.granted = 0;
            this.expired = 0;
            this.stale = 0;
            this.ticketsConsumed = 0;
            this.ticketsExpired = 0;
        }
    }
}
