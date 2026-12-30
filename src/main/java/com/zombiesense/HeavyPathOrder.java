package com.zombiesense;

/**
 * v5 重型寻路分配顺位的纯计算：不引用任何 Minecraft 类型，供策略自检直接调用。
 *
 * <p>排序规则：顺位（又能拆又能搭 &gt; 只能拆 &gt; 只能搭）&gt; 状态分（血量 / 护甲权重）&gt; 先申请先得。</p>
 */
public final class HeavyPathOrder {

    /** 原版满护甲值（钻石胸甲 + 护腿 + 靴子等合计上限），用于把护甲值归一化到 0..1。 */
    public static final double MAX_ARMOR = 20.0D;

    private HeavyPathOrder() {
    }

    /**
     * 队列排序：顺位高者优先；同顺位评分高者优先；再相同则先申请（tick 小）者优先。
     * 返回负数表示 a 排在 b 前面。
     */
    public static int compare(int tierA, double scoreA, long tickA, int tierB, double scoreB, long tickB) {
        if (tierA != tierB) {
            return tierA > tierB ? -1 : 1;
        }
        if (scoreA != scoreB) {
            return scoreA > scoreB ? -1 : 1;
        }
        return Long.compare(tickA, tickB);
    }

    /**
     * 同顺位的“状态分”：当前血量比例 × 血量权重 + 护甲值 / 20 × 护甲权重。权重为 0 的项不计；
     * 两个权重都为 0 时所有僵尸同为 0 分，退化为先申请先得。
     */
    public static double score(double healthRatio, double armor, int healthWeight, int armorWeight) {
        double health = clamp01(healthRatio);
        double armorRatio = clamp01(armor / MAX_ARMOR);
        return health * healthWeight + armorRatio * armorWeight;
    }

    private static double clamp01(double value) {
        if (value <= 0.0D || Double.isNaN(value)) {
            return 0.0D;
        }
        return Math.min(1.0D, value);
    }
}
