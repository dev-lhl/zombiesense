package com.zombiesense;

/**
 * 纯策略自检：不启动 Minecraft、不建世界，只验证启动额度、保留／退避数值、玩家距离分档和路径点寿命。
 * 通过 {@code gradlew.bat policyTest} 运行；不能替代游戏内寻路验收。
 */
public final class PolicySelfTest {

    private static int checks;

    private PolicySelfTest() {
    }

    public static void main(String[] args) {
        quotaIsPerTickAndRespectsLimit();
        quotaEnforcesMinimumStartInterval();
        quotaAllowsBurstPerAllowedTickThenWaits();
        quotaRefusesDisabledLimit();
        heavyFailureCooldownIsFixed();
        seekFailureBackoffStartsOnlyAfterThreeMisses();
        jitterIsDeterministicAndBounded();
        ordinaryTargetMemoryIsTenSeconds();
        playerDistanceTiersRespectBoundaries();
        pathpointLifetimeIsFixedFromCreation();
        System.out.println("PolicySelfTest: " + checks + " checks passed");
    }

    private static void quotaIsPerTickAndRespectsLimit() {
        PerTickQuota quota = new PerTickQuota();
        check(quota.tryAcquire(100L, 2, 1), "first start in a tick should be allowed");
        check(quota.tryAcquire(100L, 2, 1), "second start in a tick should be allowed");
        check(!quota.tryAcquire(100L, 2, 1), "third start in the same tick should be deferred");
        check(quota.tryAcquire(101L, 2, 1), "next tick should get a fresh quota");
        check(!quota.tryAcquire(101L, 0, 1), "a limit of zero should refuse even after reset");
        check(quota.tryAcquire(102L, 1, 1), "a later tick with limit one should be allowed");
    }

    private static void quotaEnforcesMinimumStartInterval() {
        PerTickQuota quota = new PerTickQuota();
        check(quota.tryAcquire(100L, 1, 2), "first start should be allowed");
        check(!quota.tryAcquire(100L, 1, 2), "second start in the same tick should be deferred");
        check(!quota.tryAcquire(101L, 1, 2), "a start one tick later should be deferred");
        check(quota.tryAcquire(102L, 1, 2), "a start two ticks later should be allowed");
    }

    private static void quotaAllowsBurstPerAllowedTickThenWaits() {
        PerTickQuota quota = new PerTickQuota();
        check(quota.tryAcquire(200L, 2, 2), "first start in an allowed tick should be allowed");
        check(quota.tryAcquire(200L, 2, 2), "second start in an allowed tick should be allowed");
        check(!quota.tryAcquire(200L, 2, 2), "burst above the per-tick limit should be deferred");
        check(!quota.tryAcquire(201L, 2, 2), "the tick inside the minimum interval should be deferred");
        check(quota.tryAcquire(202L, 2, 2), "the next allowed tick should grant a fresh burst");
        check(quota.tryAcquire(202L, 2, 2), "the next allowed tick should grant its second start");
    }

    private static void quotaRefusesDisabledLimit() {
        PerTickQuota quota = new PerTickQuota();
        check(!quota.tryAcquire(7L, 0, 1), "limit zero should never grant");
        check(!quota.tryAcquire(8L, 1, 0), "zero interval should never grant");
        check(!quota.tryAcquire(9L, 1, -1), "negative interval should never grant");
    }

    private static void heavyFailureCooldownIsFixed() {
        for (int attempt = 1; attempt <= 10; attempt++) {
            equal(200L, RetryBackoff.heavyFailureDelay(),
                    "heavy failure cooldown must stay fixed at attempt " + attempt);
        }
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

    private static void ordinaryTargetMemoryIsTenSeconds() {
        equal(200L, TargetPolicyRules.ORDINARY_UNSEEN_MEMORY_TICKS,
                "ordinary targeting memory should be 200 ticks");
    }

    private static void playerDistanceTiersRespectBoundaries() {
        double heavyLimit = 35.0D * 35.0D;
        check(TargetPolicyRules.withinHeavyPathRangeSqr(heavyLimit), "exactly 35 blocks should allow heavy paths");
        check(!TargetPolicyRules.withinHeavyPathRangeSqr(Math.nextUp(heavyLimit)),
                "anything beyond 35 blocks should use vanilla paths only");
        double ignoreLimit = 70.0D * 70.0D;
        check(TargetPolicyRules.canUsePlayerSqr(ignoreLimit), "exactly 70 blocks should still be followed");
        check(!TargetPolicyRules.canUsePlayerSqr(Math.nextUp(ignoreLimit)),
                "anything beyond 70 blocks should ignore the player");
    }

    private static void pathpointLifetimeIsFixedFromCreation() {
        long expiresAt = PathPointLifetime.expiresAt(50L, 1000);
        equal(1050L, expiresAt, "pathpoint should expire 1000 ticks after creation");
        check(!PathPointLifetime.isExpired(1049L, expiresAt),
                "pathpoint must survive before its 1000-tick lifetime ends");
        check(PathPointLifetime.isExpired(1050L, expiresAt),
                "pathpoint must expire exactly 1000 ticks after creation");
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
