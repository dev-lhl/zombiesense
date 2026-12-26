package com.zombiesense;

/**
 * 寻路失败后的重试间隔。纯计算，不读取游戏状态，便于单独验证。
 *
 * <p>每次失败按指数拉长间隔并封顶；成功或实际前进会由调用点重置失败次数。再叠加按实体固定的抖动，
 * 避免一群僵尸在同一 tick 一起重试。</p>
 */
final class RetryBackoff {

    static final long HEAVY_FAILURE_BASE_TICKS = 200L;
    static final long HEAVY_FAILURE_MAX_TICKS = 6000L;
    static final long HEAVY_SUCCESS_BASE_TICKS = 20L;
    static final long SEEK_FAILURE_BASE_TICKS = 100L;
    static final long SEEK_FAILURE_MAX_TICKS = 1200L;
    static final int HEAVY_JITTER_TICKS = 15;
    static final int SEEK_JITTER_TICKS = 20;

    private RetryBackoff() {
    }

    /** 重型兜底连续失败后的等待：200、400、800、1600、3200、6000… tick；抖动另行叠加。 */
    static long heavyFailureDelay(int failures) {
        int steps = Math.max(0, Math.min(5, failures - 1));
        return Math.min(HEAVY_FAILURE_MAX_TICKS, HEAVY_FAILURE_BASE_TICKS << steps);
    }

    /** 一次成功的兜底之后也要隔一会儿再试，避免同一只僵尸连续占用每 tick 额度。 */
    static long heavySuccessDelay() {
        return HEAVY_SUCCESS_BASE_TICKS;
    }

    /** 朝印象点连续无进展三次后开始退避：100、200、400、800、1200… tick。 */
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
