package com.zombiesense;

import java.util.List;

import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * v5：存档级（{@code ModConfig.Type.SYNCED}）配置，也就是局内配置页里的“局内选项 / 高级选项”。
 *
 * <p>文件位置 {@code saves/<存档>/serverconfig/zombiesense-synced.toml}，随存档保存并同步到客户端。
 * 主页配置页只能改 {@link SenseConfig#ENABLED}（全局开关）；这里的项只有进入存档后才能改，
 * 这样每张地图可以有不同的难度设定。</p>
 *
 * <p>生效前提：全局开关 {@code enabled=true} 且本存档 {@code worldEnabled=true}，见 {@link #active()}。</p>
 *
 * <p><b>预设与自定义（beta.2，用户提议 5）</b>：每个存档级选项有两个值——“自定义存的值”（配置文件里的字面值，
 * 由“自定义选项”分类与命令修改）和“当前生效值”（由 {@link #DIFFICULTY_PRESET} 决定）。选中【标准】或【彻底疯狂】时，
 * 行为读 {@link DifficultyPreset} 的常量，预设没点名的项读 mod 默认值；选【自定义】时读文件里的值。
 * <b>服务端所有读取都必须走 {@code effective*()} 入口</b>，不要直接 {@code XXX.get()}。</p>
 */
public final class WorldConfig {

    private static final ModConfigSpec.Builder BUILDER = new ModConfigSpec.Builder();

    public static final ModConfigSpec.EnumValue<DifficultyPreset> DIFFICULTY_PRESET = BUILDER
            .comment("难度预设（配置页“基础选项”里三选一，随存档保存）：STANDARD = 标准；INSANE = 彻底疯狂；CUSTOM = 自定义。",
                    "选中 STANDARD / INSANE 时，insane / breakPath / buildPath / alwaysArmored / noBabies / affectedZombies 读内置预设，",
                    "预设没点名的项读默认值；下面各项里存的值原样保留，切回 CUSTOM 后恢复使用。")
            .defineEnum("difficultyPreset", DifficultyPreset.CUSTOM);

    public static final ModConfigSpec.BooleanValue WORLD_ENABLED = BUILDER
            .comment("本存档启用。全局开关（zombiesense-local.toml 的 enabled）关闭时一切按原版；",
                    "全局开启后由本项决定本存档是否启用僵尸感知的全部行为。")
            .define("worldEnabled", true);

    public static final ModConfigSpec.BooleanValue INSANE = BUILDER
            .comment("彻底疯狂（insane）：所有新刷新的僵尸（自然生成、刷怪蛋、/summon、增援；不含区块加载进来的）",
                    "都带 canBreakDoors，即全部成为“会拆僵尸”，并必然能捡、拾取范围和玩家一样大。",
                    "只影响设置之后新刷新的僵尸。v4 的 forceAllBreakers 迁移到这一项。")
            .define("insane", false);

    public static final ModConfigSpec.BooleanValue BREAK_PATH = BUILDER
            .comment("寻路含破坏：会拆僵尸把硬度不超过 breakableMaxHardness 的实心方块视为可寻路、可拆除；",
                    "关闭后不会拆墙、不会含破坏寻路，也不会去拆光源（原版困难下拆木门的能力仍由原版决定）。")
            .define("breakPath", true);

    public static final ModConfigSpec.BooleanValue BUILD_PATH = BUILDER
            .comment("寻路含搭建：手里有正常方块的僵尸能用它搭路（横向搭桥、45° 斜坡、垂直搭柱），每格消耗 1 个方块。")
            .define("buildPath", true);

    public static final ModConfigSpec.BooleanValue ALWAYS_ARMORED = BUILDER
            .comment("僵尸必然披甲：原版“是否披甲”的概率判定默认通过（必定披甲）；材质、件数、附魔仍按原版随机。",
                    "只对走到原版披甲判定的生成流程生效（溺尸、僵尸猪灵等重写了该流程的不受影响）。")
            .define("alwaysArmored", false);

    public static final ModConfigSpec.BooleanValue NO_BABIES = BUILDER
            .comment("不生成小僵尸：新刷新的僵尸一律成年（小僵尸骑士也会变成成年并从鸡上下来）。区块加载的不算。")
            .define("noBabies", false);

    public static final ModConfigSpec.ConfigValue<List<? extends String>> AFFECTED_ZOMBIES = BUILDER
            .comment("对哪些僵尸生效：实体类型 id 列表。配置页里是按钮阵列，每种原版僵尸一个按钮。",
                    "默认四种原版僵尸变种；僵尸猪灵是中立生物，默认不纳入。允许全部关闭（= 对所有僵尸不生效）。")
            .defineListAllowEmpty("affectedZombies",
                    () -> List.of("minecraft:zombie", "minecraft:husk", "minecraft:drowned", "minecraft:zombie_villager"),
                    entry -> entry instanceof String);

    // ------------------------------------------------------------------
    // 高级选项
    // ------------------------------------------------------------------

    public static final ModConfigSpec.IntValue UNSEEN_MEMORY_TICKS = BUILDER
            .comment("高级：僵尸“看不见仍索敌时长”（tick，20 = 1 秒）。原版 60；本 mod 默认 200（约 10 秒）。")
            .defineInRange("unseenMemoryTicks", 200, 20, 1200);

    public static final ModConfigSpec.IntValue HEAVY_PATH_CHUNK_COOLDOWN_TICKS = BUILDER
            .comment("高级：一个区块启动一次重型寻路后的冷却（tick）。冷却期内同区块的申请按顺位排队：",
                    "又能拆又能搭 > 只能拆 > 只能搭；同顺位按血量 / 护甲权重挑状态最好的一只。0 = 不冷却。")
            .defineInRange("heavyPathChunkCooldownTicks", 10, 0, 1200);

    public static final ModConfigSpec.IntValue HEAVY_PATH_SUCCESS_COOLDOWN_TICKS = BUILDER
            .comment("高级：每只僵尸启用重型寻路的基础时间——一次重型寻路成功（采纳了路径）后，",
                    "这只僵尸至少隔多少 tick 才会再次申请。失败后的 200 tick 冷却是内置常量。")
            .defineInRange("heavyPathSuccessCooldownTicks", 20, 0, 1200);

    public static final ModConfigSpec.IntValue HEAVY_PATH_HEALTH_WEIGHT = BUILDER
            .comment("高级：同顺位挑选时“当前血量比例”的权重（0 = 不看血量）。状态越好的僵尸越优先。")
            .defineInRange("heavyPathHealthWeight", 1, 0, 5);

    public static final ModConfigSpec.IntValue HEAVY_PATH_ARMOR_WEIGHT = BUILDER
            .comment("高级：同顺位挑选时“护甲值 / 20”的权重（0 = 不看护甲）。状态越好的僵尸越优先。")
            .defineInRange("heavyPathArmorWeight", 1, 0, 5);

    public static final ModConfigSpec SPEC = BUILDER.build();

    /** 预设没点名时各项的 mod 默认值（与上面的 define 保持一致）。 */
    private static final boolean DEFAULT_INSANE = false;
    private static final boolean DEFAULT_ALWAYS_ARMORED = false;
    private static final boolean DEFAULT_NO_BABIES = false;
    private static final int DEFAULT_UNSEEN_MEMORY_TICKS = 200;
    private static final int DEFAULT_CHUNK_COOLDOWN_TICKS = 10;
    private static final int DEFAULT_SUCCESS_COOLDOWN_TICKS = 20;
    private static final int DEFAULT_WEIGHT = 1;

    private WorldConfig() {
    }

    /**
     * 本存档是否启用：全局开关开着，且本存档启用。所有服务端行为的第一道门。
     * 存档级配置只在进入存档后加载（主页 / 同步前 {@link #SPEC} 未加载），此时一律视为未启用。
     */
    public static boolean active() {
        return SenseConfig.ENABLED.get() && SPEC.isLoaded() && WORLD_ENABLED.get();
    }

    // ------------------------------------------------------------------
    // 预设与生效值（beta.2）
    // ------------------------------------------------------------------

    /** 当前选中的预设；配置未加载时按自定义处理。 */
    public static DifficultyPreset preset() {
        return SPEC.isLoaded() ? DIFFICULTY_PRESET.get() : DifficultyPreset.CUSTOM;
    }

    /** 选中一个预设并保存（配置页 / 命令用）。 */
    public static boolean setPreset(DifficultyPreset preset) {
        DIFFICULTY_PRESET.set(preset);
        return save();
    }

    /** 以下全是“当前生效值”：预设未点名的项取默认，点名项取预设，CUSTOM 取文件里的值。 */
    public static boolean effectiveInsane() {
        DifficultyPreset preset = preset();
        return preset.usesCustomValues() ? INSANE.get() : preset.insane();
    }

    public static boolean effectiveBreakPath() {
        DifficultyPreset preset = preset();
        return preset.usesCustomValues() ? BREAK_PATH.get() : preset.breakPath();
    }

    public static boolean effectiveBuildPath() {
        DifficultyPreset preset = preset();
        return preset.usesCustomValues() ? BUILD_PATH.get() : preset.buildPath();
    }

    public static boolean effectiveAlwaysArmored() {
        DifficultyPreset preset = preset();
        return preset.usesCustomValues() ? ALWAYS_ARMORED.get() : preset.alwaysArmored();
    }

    public static boolean effectiveNoBabies() {
        DifficultyPreset preset = preset();
        return preset.usesCustomValues() ? NO_BABIES.get() : preset.noBabies();
    }

    /** 当前生效的“对哪些僵尸生效”列表；预设时为内置的四种。 */
    public static List<? extends String> effectiveAffectedZombies() {
        DifficultyPreset preset = preset();
        return preset.usesCustomValues() ? AFFECTED_ZOMBIES.get() : DifficultyPreset.PRESET_AFFECTED;
    }

    /** 预设没点名的数值项：预设时取默认值。 */
    public static int effectiveUnseenMemoryTicks() {
        return preset().usesCustomValues() ? UNSEEN_MEMORY_TICKS.get() : DEFAULT_UNSEEN_MEMORY_TICKS;
    }

    public static int effectiveChunkCooldownTicks() {
        return preset().usesCustomValues() ? HEAVY_PATH_CHUNK_COOLDOWN_TICKS.get() : DEFAULT_CHUNK_COOLDOWN_TICKS;
    }

    public static int effectiveSuccessCooldownTicks() {
        return preset().usesCustomValues() ? HEAVY_PATH_SUCCESS_COOLDOWN_TICKS.get() : DEFAULT_SUCCESS_COOLDOWN_TICKS;
    }

    public static int effectiveHealthWeight() {
        return preset().usesCustomValues() ? HEAVY_PATH_HEALTH_WEIGHT.get() : DEFAULT_WEIGHT;
    }

    public static int effectiveArmorWeight() {
        return preset().usesCustomValues() ? HEAVY_PATH_ARMOR_WEIGHT.get() : DEFAULT_WEIGHT;
    }

    /** 改写并保存一项存档级配置（局内命令 / 配置页用）。写文件失败时返回 false，本局仍生效。 */
    public static boolean save() {
        try {
            SPEC.save();
            return true;
        } catch (RuntimeException e) {
            ZombieSenseMod.LOGGER.warn("[僵尸感知] 写入存档级配置失败；本局仍生效，重新进存档后不会保留。", e);
            return false;
        }
    }

    /** 还原本存档的全部局内选项（不含全局开关）。 */
    public static void restoreDefaults() {
        DIFFICULTY_PRESET.set(DifficultyPreset.CUSTOM);
        WORLD_ENABLED.set(true);
        INSANE.set(DEFAULT_INSANE);
        BREAK_PATH.set(true);
        BUILD_PATH.set(true);
        ALWAYS_ARMORED.set(DEFAULT_ALWAYS_ARMORED);
        NO_BABIES.set(DEFAULT_NO_BABIES);
        // 列表值不能 set 为不可变 List 之外的对象；这里直接给默认列表。
        AFFECTED_ZOMBIES.set(DifficultyPreset.PRESET_AFFECTED);
        UNSEEN_MEMORY_TICKS.set(DEFAULT_UNSEEN_MEMORY_TICKS);
        HEAVY_PATH_CHUNK_COOLDOWN_TICKS.set(DEFAULT_CHUNK_COOLDOWN_TICKS);
        HEAVY_PATH_SUCCESS_COOLDOWN_TICKS.set(DEFAULT_SUCCESS_COOLDOWN_TICKS);
        HEAVY_PATH_HEALTH_WEIGHT.set(DEFAULT_WEIGHT);
        HEAVY_PATH_ARMOR_WEIGHT.set(DEFAULT_WEIGHT);
    }
}
