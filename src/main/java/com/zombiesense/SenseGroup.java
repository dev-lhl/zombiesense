package com.zombiesense;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import it.unimi.dsi.fastutil.longs.LongSet;

import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.phys.Vec3;

/**
 * 一个“群”：由一片相邻的实体可 tick 区块组成，群内所有僵尸共享 {@link #impressions}。
 *
 * <p>成员列表每次刷新重建（{@link SenseManager#rebuildMembers()}），不跨 tick 强引用僵尸对象。</p>
 */
final class SenseGroup {

    /** 调试用的自增 id，仅在本维度生命周期内有效。 */
    final int id;

    /** 本群覆盖的区块（打包后的 ChunkPos）。 */
    LongSet chunks;

    /** 当前在群里的僵尸，每次刷新重建。 */
    final List<Zombie> members = new ArrayList<>();

    /** 目标 UUID -> 索敌印象。 */
    final Map<UUID, Impression> impressions = new LinkedHashMap<>();

    SenseGroup(int id, LongSet chunks) {
        this.id = id;
        this.chunks = chunks;
    }

    /** 距离给定位置最近的印象点；活跃和不活跃都参与（需求：丢失视野后无论活跃不活跃都朝印象点走）。 */
    Impression nearestImpression(Vec3 pos) {
        Impression best = null;
        double bestDistanceSqr = Double.MAX_VALUE;
        for (Impression impression : this.impressions.values()) {
            double distanceSqr = impression.pos.distanceToSqr(pos);
            if (distanceSqr < bestDistanceSqr) {
                bestDistanceSqr = distanceSqr;
                best = impression;
            }
        }
        return best;
    }

    /** 把另一个群的印象并进来（区块连成一片后群合并）；同一目标保留最近一次脱离索敌的那枚。 */
    void absorb(SenseGroup other) {
        if (other == this) {
            return;
        }
        for (Map.Entry<UUID, Impression> entry : other.impressions.entrySet()) {
            Impression existing = this.impressions.get(entry.getKey());
            if (existing == null || existing.lostTick < entry.getValue().lostTick) {
                this.impressions.put(entry.getKey(), entry.getValue());
            }
        }
        other.impressions.clear();
    }

    /** 收下一枚单独的印象（群分裂后按位置归队）；同一目标保留最近一次脱离索敌的那枚。 */
    void absorbImpression(Impression impression) {
        Impression existing = this.impressions.get(impression.targetId);
        if (existing == null || existing.lostTick < impression.lostTick) {
            this.impressions.put(impression.targetId, impression);
        }
    }
}
