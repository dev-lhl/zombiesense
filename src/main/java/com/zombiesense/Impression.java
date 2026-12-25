package com.zombiesense;

import java.util.UUID;

import net.minecraft.world.phys.Vec3;
import javax.annotation.Nullable;

/**
 * 一枚“索敌印象”（非实体的路径点）。
 *
 * <p>僵尸被直接索敌时<b>不会</b>产生任何印象（有目标的僵尸走原版追击，路径点优先级更低、活跃点又跟着目标走，
 * 起不到加强作用）。印象只在<b>脱离索敌</b>那一刻诞生：</p>
 * <ul>
 *     <li>群内任意僵尸失去某个仍活着的目标 → 建 / 重置该目标的印象，进入<b>活跃跟踪</b>；</li>
 *     <li>活跃跟踪期间每个刷新周期（默认 1 秒）按目标<b>实时确切位置</b>刷新一次，共 {@code lostRefreshes}（默认 5）次
 *         ——这就是“僵尸变聪明了，能预判目标消失后大概往哪走”的那段记忆；</li>
 *     <li>刷新次数用尽 → 转<b>不活跃</b>，位置冻结，满 {@code inactiveLifetimeTicks}（默认 1200 = 60 秒）后销毁；</li>
 *     <li>目标<b>再次被直接索敌</b>（不论活跃与否，含群内共享）→ 印象立刻销毁（{@link SenseManager#forgetImpression}），
 *         之后再脱离索敌再从零开始一段新的活跃跟踪；</li>
 *     <li>所在群分裂时按自身位置归入新群（{@link SenseManager}），不活跃期间不会无故丢失。</li>
 * </ul>
 *
 * <p>目标死亡 / 被移除时由 {@link SenseManager} 每 tick 检查并直接删除这枚印象。</p>
 */
final class Impression {

    /** 依附的目标实体。 */
    final UUID targetId;

    /** 最后一次已知位置。活跃跟踪时每周期取目标实时位置；不活跃后冻结。 */
    Vec3 pos;

    ImpressionState state = ImpressionState.ACTIVE;

    /** 本段活跃跟踪里已经完成的刷新次数。 */
    int trailRefreshes;

    /** 最近一次“脱离索敌”的游戏时间：活跃跟踪从这一刻起算。 */
    long lostTick;

    /** 转为不活跃的时间；不活跃寿命从这里开始算。 */
    long inactiveSinceTick;

    Impression(UUID targetId, Vec3 pos, long now) {
        this.targetId = targetId;
        this.beginTrail(pos, now);
    }

    /** 目标脱离索敌：位置更新、回到活跃跟踪、刷新计数与寿命全部重置。 */
    void beginTrail(Vec3 pos, long now) {
        this.pos = pos;
        this.state = ImpressionState.ACTIVE;
        this.trailRefreshes = 0;
        this.lostTick = now;
        this.inactiveSinceTick = 0L;
    }

    /**
     * 推进这枚印象的生命周期。由 {@link SenseManager} 每 tick 调用，所以跟踪节奏以脱离索敌的那一刻为基准，
     * 不受管理器刷新周期相位影响。
     *
     * @param livePos                目标当前确切位置；目标不可解析（实体卸载等）时为 null，只计数不更新位置
     * @param refreshTicks           活跃跟踪的刷新周期（tick）
     * @param maxTrailRefreshes      活跃跟踪一共刷新几次，之后转不活跃
     * @param inactiveLifetimeTicks  不活跃寿命
     * @return true 表示这枚不活跃印象已经到期，应删除
     */
    boolean tick(@Nullable Vec3 livePos, long now, int refreshTicks, int maxTrailRefreshes, int inactiveLifetimeTicks) {
        if (this.state == ImpressionState.INACTIVE) {
            return now - this.inactiveSinceTick >= inactiveLifetimeTicks;
        }

        long period = Math.max(1L, refreshTicks);
        long elapsed = now - this.lostTick;
        int due = (int) Math.min(maxTrailRefreshes, elapsed / period);
        if (due > this.trailRefreshes) {
            if (livePos != null) {
                this.pos = livePos;
            }

            this.trailRefreshes = due;
        }

        if (this.trailRefreshes >= maxTrailRefreshes && elapsed >= period * maxTrailRefreshes) {
            this.state = ImpressionState.INACTIVE;
            this.inactiveSinceTick = now;
        }

        return false;
    }

    boolean isActive() {
        return this.state == ImpressionState.ACTIVE;
    }
}
