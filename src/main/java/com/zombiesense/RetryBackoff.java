package com.zombiesense;

/**
 * 寻路失败后的重试间隔。纯计算，不读取游戏状态，便于单独验证。
 *
 * <p>重型兜底失败后使用固定冷却（200 tick）；成功后的“每僵尸基础时间”由 v5 存档级配置给出
 * （{@link WorldConfig#HEAVY_PATH_SUCCESS_COOLDOWN_TICKS}，经参数传入）。路径点寻路连续无进展时仍按指数拉长间隔并封顶。
 * 再叠加按实体固定的抖动，避免一群僵尸在同一 tick 一起重试。</p>
 */
final class RetryBackoff {

    static final long HEAVY_FAILURE_COOLDOWN_TICKS = 200L;
    static final long SEEK_FAILURE_BASE_TICKS = 100L;
    static final long SEEK_FAILURE_MAX_TICKS = 1200L;
    static final int HEAVY_JITTER_TICKS = 15;
    static final int SEEK_JITTER_TICKS = 20;

    private RetryBackoff() {
    }

    /** 重型兜底失败后的固定等待：200 tick（10 秒）；不随失败次数增长，抖动另行叠加。 */
    static long heavyFailureDelay() {
        return HEAVY_FAILURE_COOLDOWN_TICKS;
    }

    /** 一次成功的兜底之后也要隔一会儿再试（v5：基础时间来自存档级配置），避免同一只僵尸连续申请。 */
    static long heavySuccessDelay(int baseTicks) {
        return Math.max(0L, baseTicks);
    }

    /** 朝路径点连续无进展三次后开始退避：100、200、400、800、1200… tick。 */
    static long seekFailureDelay(int failures) {
        if (failures < 3) {
            return 0L;
        }
        int steps = Math.max(0, Math.min(4, failures - 3));
        return Math.min(SEEK_FAILURE_MAX_TICKS, SEEK_FAILURE_BASE_TICKS << steps);
    }

    /** 对同一个种子和跨度总是返回同一个 0..inclusiveMax 的值。 */
    static int jitter(int seed, int inclusiveMax) {
        if (inclusiveMax <= 0) {
            return 0;
        }
        return Math.floorMod(seed * 1103515245 + 12345, inclusiveMax + 1);
    }
}
