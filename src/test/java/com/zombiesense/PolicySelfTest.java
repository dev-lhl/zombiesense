package com.zombiesense;

/**
 * 纯策略自检：不启动 Minecraft、不建世界，只验证 v5 重型寻路的分配顺位 / 评分、能力枚举、
 * 保留／退避数值、玩家距离分档和路径点寿命。通过 {@code gradlew policyTest} 运行；不能替代游戏内寻路验收。
 */
public final class PolicySelfTest {

    private static int checks;

    private PolicySelfTest() {
    }

    public static void main(String[] args) {
        heavyOrderPrefersTierThenScoreThenEarliest();
        heavyScoreWeighsHealthAndArmor();
        heavyCapabilityTiers();
        heavyFailureCooldownIsFixed();
        seekFailureBackoffStartsOnlyAfterThreeMisses();
        jitterIsDeterministicAndBounded();
        ordinaryTargetMemoryIsTenSeconds();
        playerDistanceTiersRespectBoundaries();
        pathpointLifetimeIsFixedFromCreation();
        difficultyPresetsOnlyOverrideNamedOptions();
        difficultyPresetParsingFallsBackToCustom();
        System.out.println("PolicySelfTest: " + checks + " checks passed");
    }

    /** 用户提议 5：【标准】= 四种全选 + 搭建 / 破坏开；【彻底疯狂】再加全拆、全甲、无小僵尸；其余默认关。 */
    private static void difficultyPresetsOnlyOverrideNamedOptions() {
        check(DifficultyPreset.STANDARD.breakPath() && DifficultyPreset.STANDARD.buildPath(),
                "STANDARD must allow pathfinding to break and build");
        check(!DifficultyPreset.STANDARD.insane() && !DifficultyPreset.STANDARD.alwaysArmored()
                        && !DifficultyPreset.STANDARD.noBabies(),
                "STANDARD must leave unnamed options at mod defaults (all off)");
        check(DifficultyPreset.INSANE.breakPath() && DifficultyPreset.INSANE.buildPath()
                        && DifficultyPreset.INSANE.insane() && DifficultyPreset.INSANE.alwaysArmored()
                        && DifficultyPreset.INSANE.noBabies(),
                "INSANE must enable break, build, all-breakers, armor and no-babies");
        check(DifficultyPreset.CUSTOM.usesCustomValues(), "CUSTOM reads the stored custom values");
        check(!DifficultyPreset.STANDARD.usesCustomValues() && !DifficultyPreset.INSANE.usesCustomValues(),
                "built-in presets ignore the stored custom values");
        equal(4L, DifficultyPreset.PRESET_AFFECTED.size(), "both presets select exactly the four vanilla zombie types");
        check(DifficultyPreset.PRESET_AFFECTED.containsAll(java.util.List.of(
                        "minecraft:zombie", "minecraft:husk", "minecraft:drowned", "minecraft:zombie_villager")),
                "preset affected list must be the vanilla zombie types");
    }

    private static void difficultyPresetParsingFallsBackToCustom() {
        check(DifficultyPreset.parse("STANDARD") == DifficultyPreset.STANDARD, "parse is case-sensitive name match");
        check(DifficultyPreset.parse("insane") == DifficultyPreset.INSANE, "parse accepts lower case");
        check(DifficultyPreset.parse("custom") == DifficultyPreset.CUSTOM, "parse accepts custom");
        check(DifficultyPreset.parse("bogus") == DifficultyPreset.CUSTOM, "unknown values fall back to CUSTOM");
        check(DifficultyPreset.parse(null) == DifficultyPreset.CUSTOM, "null (pre-beta.2 save) falls back to CUSTOM");
    }

    private static void heavyOrderPrefersTierThenScoreThenEarliest() {
        int both = HeavyPathCapability.BOTH.tier();
        int breakOnly = HeavyPathCapability.BREAK.tier();
        int buildOnly = HeavyPathCapability.BUILD.tier();
        check(HeavyPathOrder.compare(both, 0.0D, 100L, breakOnly, 5.0D, 50L) < 0,
                "又能拆又能搭 must outrank 只能拆 even with a lower score");
        check(HeavyPathOrder.compare(breakOnly, 0.0D, 100L, buildOnly, 5.0D, 50L) < 0,
                "只能拆 must outrank 只能搭 even with a lower score");
        check(HeavyPathOrder.compare(both, 0.7D, 100L, both, 0.3D, 50L) < 0,
                "same tier: higher health/armor score must go first");
        check(HeavyPathOrder.compare(both, 0.5D, 40L, both, 0.5D, 90L) < 0,
                "same tier and score: the earlier request must go first");
        equal(0L, HeavyPathOrder.compare(both, 0.5D, 40L, both, 0.5D, 40L), "identical requests compare equal");
    }

    private static void heavyScoreWeighsHealthAndArmor() {
        equal(2.0D, HeavyPathOrder.score(1.0D, 20.0D, 1, 1), "full health and full armor with weight 1/1 score 2");
        equal(0.0D, HeavyPathOrder.score(1.0D, 20.0D, 0, 0), "both weights zero disables the score");
        equal(0.5D, HeavyPathOrder.score(0.5D, 0.0D, 1, 1), "half health, no armor scores 0.5");
        equal(0.25D, HeavyPathOrder.score(0.0D, 5.0D, 1, 1), "5 armor points are a quarter of the armor range");
        equal(2.0D, HeavyPathOrder.score(3.0D, 99.0D, 1, 1), "health and armor ratios are clamped to 0..1 (both saturate)");
        check(HeavyPathOrder.score(0.9D, 0.0D, 1, 0) > HeavyPathOrder.score(0.4D, 20.0D, 1, 0),
                "with armor weight zero, only health matters");
    }

    private static void heavyCapabilityTiers() {
        check(HeavyPathCapability.of(true, true) == HeavyPathCapability.BOTH, "break + build = BOTH");
        check(HeavyPathCapability.of(true, false) == HeavyPathCapability.BREAK, "break only = BREAK");
        check(HeavyPathCapability.of(false, true) == HeavyPathCapability.BUILD, "build only = BUILD");
        check(HeavyPathCapability.of(false, false) == HeavyPathCapability.NONE, "nothing = NONE");
        check(HeavyPathCapability.BUILD.canBuild() && !HeavyPathCapability.BUILD.canBreak(),
                "a build-only session must not get break budget");
        check(HeavyPathCapability.BREAK.canBreak() && !HeavyPathCapability.BREAK.canBuild(),
                "a break-only session must not get build budget");
        check(HeavyPathCapability.BOTH.tier() > HeavyPathCapability.BREAK.tier()
                        && HeavyPathCapability.BREAK.tier() > HeavyPathCapability.BUILD.tier()
                        && HeavyPathCapability.BUILD.tier() > HeavyPathCapability.NONE.tier(),
                "tier order: BOTH > BREAK > BUILD > NONE");
    }

    private static void heavyFailureCooldownIsFixed() {
        for (int attempt = 1; attempt <= 10; attempt++) {
            equal(200L, RetryBackoff.heavyFailureDelay(),
                    "heavy failure cooldown must stay fixed at attempt " + attempt);
        }
        equal(20L, RetryBackoff.heavySuccessDelay(20), "heavy success retry delay comes from the configured base");
        equal(0L, RetryBackoff.heavySuccessDelay(-5), "a negative configured base is clamped to zero");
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

    private static void equal(double expected, double actual, String message) {
        checks++;
        if (Math.abs(expected - actual) > 1.0E-9D) {
            throw new AssertionError(message + ": expected " + expected + " but was " + actual);
        }
    }
}
