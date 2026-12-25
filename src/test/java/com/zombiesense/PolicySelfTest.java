package com.zombiesense;

/**
 * v0.4.5 的纯策略自检：不启动 Minecraft、不建世界，只验证额度归零与退避数值。
 * 通过 {@code gradlew.bat policyTest} 运行；不能替代游戏内寻路验收。
 */
public final class PolicySelfTest {

    private static int checks;

    private PolicySelfTest() {
    }

    public static void main(String[] args) {
        quotaIsPerTickAndRespectsLimit();
        quotaRefusesDisabledLimit();
        heavyFailureBackoffGrowsAndCaps();
        seekFailureBackoffStartsOnlyAfterThreeMisses();
        jitterIsDeterministicAndBounded();
        System.out.println("PolicySelfTest: " + checks + " checks passed");
    }

    private static void quotaIsPerTickAndRespectsLimit() {
        PerTickQuota quota = new PerTickQuota();
        check(quota.tryAcquire(100L, 2), "first start in a tick should be allowed");
        check(quota.tryAcquire(100L, 2), "second start in a tick should be allowed");
        check(!quota.tryAcquire(100L, 2), "third start in the same tick should be deferred");
        check(quota.tryAcquire(101L, 2), "next tick should get a fresh quota");
        check(!quota.tryAcquire(101L, 0), "a limit of zero should refuse even after reset");
        check(quota.tryAcquire(102L, 1), "a later tick with limit one should be allowed");
    }

    private static void quotaRefusesDisabledLimit() {
        PerTickQuota quota = new PerTickQuota();
        check(!quota.tryAcquire(7L, 0), "limit zero should never grant");
    }

    private static void heavyFailureBackoffGrowsAndCaps() {
        long[] expected = {40L, 80L, 160L, 320L, 640L, 1200L, 1200L, 1200L};
        for (int failures = 1; failures <= expected.length; failures++) {
            equal(expected[failures - 1], RetryBackoff.heavyFailureDelay(failures),
                    "heavy failure backoff at failure " + failures);
        }
        equal(1200L, RetryBackoff.heavyFailureDelay(30), "heavy failure cap");
        equal(20L, RetryBackoff.heavySuccessDelay(), "heavy success retry delay");
    }

    private static void seekFailureBackoffStartsOnlyAfterThreeMisses() {
        long[] expected = {0L, 0L, 100L, 200L, 400L, 800L, 1200L, 1200L};
        for (int failures = 1; failures <= expected.length; failures++) {
            equal(expected[failures - 1], RetryBackoff.seekFailureDelay(failures),
                    "seek failure backoff at failure " + failures);
        }
        equal(1200L, RetryBackoff.seekFailureDelay(30), "seek failure cap");
    }

    private static void jitterIsDeterministicAndBounded() {
        for (int seed = -100; seed <= 100; seed++) {
            int first = RetryBackoff.jitter(seed, 15);
            equal(first, RetryBackoff.jitter(seed, 15), "same seed must give same jitter");
            check(first >= 0 && first <= 15, "jitter must stay within 0..15");
        }
        equal(0, RetryBackoff.jitter(123, 0), "zero range must have zero jitter");
        equal(0, RetryBackoff.jitter(123, -1), "negative range must have zero jitter");
    }

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    private static void equal(long expected, long actual, String message) {
        checks++;
        if (expected != actual) {
            throw new AssertionError(message + ": expected " + expected + " but was " + actual);
        }
    }
}
