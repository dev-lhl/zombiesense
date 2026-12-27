package com.zombiesense;

import java.util.UUID;

import net.minecraft.world.phys.Vec3;

/**
 * 一枚群共享的路径点（非实体）。
 *
 * <p>v0.4.9 起只有一种路径点：位置在创建时冻结，经过 {@code pathpointLifetimeTicks}（默认 1000 = 50 秒）后销毁。
 * 当群内最后一只仍把某目标当作目标的僵尸也脱离索敌时创建；该群任意成员重新索敌到同一目标时删除本群的这枚点。
 * 点按自身位置在群分裂后归入新群，不再记录活跃／不活跃状态，也不会随目标移动刷新。</p>
 *
 * <p>目标死亡 / 被移除时由 {@link SenseManager} 每 tick 检查并直接删除这枚路径点。</p>
 */
final class Impression {

    /** 依附的目标实体。 */
    final UUID targetId;

    /** 创建时冻结的位置；不再随目标移动更新。 */
    final Vec3 pos;

    /** 创建时目标是不是玩家；只在没有实时玩家实体时用来决定能否启用重型寻路。 */
    final boolean playerTarget;

    /** 创建时间与到期时间，二者都使用服务端游戏时间。 */
    final long createdTick;

    final long expiresAtTick;

    Impression(UUID targetId, boolean playerTarget, Vec3 pos, long now, int lifetimeTicks) {
        this.targetId = targetId;
        this.playerTarget = playerTarget;
        this.pos = pos;
        this.createdTick = now;
        this.expiresAtTick = PathPointLifetime.expiresAt(now, lifetimeTicks);
    }

    boolean isExpired(long now) {
        return PathPointLifetime.isExpired(now, this.expiresAtTick);
    }
}
