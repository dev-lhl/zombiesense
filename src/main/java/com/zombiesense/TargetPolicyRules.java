package com.zombiesense;

/**
 * 目标政策里的纯数值规则。刻意不引用任何 Minecraft 类型，供不启动游戏的策略自检直接调用。
 */
public final class TargetPolicyRules {

    /** 普通索敌的视线保留。原版 TargetGoal 会按 Goal 节奏减半计数，所以实际略高于 200 tick。 */
    public static final int ORDINARY_UNSEEN_MEMORY_TICKS = 200;

    public static final double HEAVY_PATH_RANGE = 35.0D;
    public static final double IGNORE_PLAYER_RANGE = 70.0D;

    private TargetPolicyRules() {
    }

    static boolean withinHeavyPathRangeSqr(double distanceSqr) {
        return distanceSqr <= HEAVY_PATH_RANGE * HEAVY_PATH_RANGE;
    }

    static boolean canUsePlayerSqr(double distanceSqr) {
        return distanceSqr <= IGNORE_PLAYER_RANGE * IGNORE_PLAYER_RANGE;
    }
}
