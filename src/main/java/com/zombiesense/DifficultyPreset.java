package com.zombiesense;

import java.util.List;

/**
 * 难度预设（v5.0.0-beta.2，用户提议 5）：配置页“基础选项 → 难度预设”里的三个互斥按钮。
 *
 * <p>预设只点名它要改的项；<b>没提到的项一律取 mod 默认值</b>。选中预设时行为读这里的常量，
 * “自定义选项”里用户存的值原样保留不被改写；切回 {@link #CUSTOM} 后恢复使用自定义值。</p>
 *
 * <p>纯逻辑，不依赖 Minecraft 类，便于 {@code PolicySelfTest} 离线核对。</p>
 */
public enum DifficultyPreset {
    /** 标准：四种僵尸全选；寻路含搭建、含破坏；其余默认。 */
    STANDARD(false, true, true, false, false),
    /** 彻底疯狂：四种僵尸全选；搭建、破坏开；新刷新的全都会拆、全都披甲；不生成小僵尸。 */
    INSANE(true, true, true, true, true),
    /** 自定义：使用“自定义选项”分类里用户自己调的那套值。 */
    CUSTOM(false, true, true, false, false);

    /** 预设里的“对哪些僵尸生效”：两个内置预设都把原版四种僵尸变种全部选中。 */
    public static final List<String> PRESET_AFFECTED = List.of(
            "minecraft:zombie", "minecraft:husk", "minecraft:drowned", "minecraft:zombie_villager");

    private final boolean insane;
    private final boolean breakPath;
    private final boolean buildPath;
    private final boolean alwaysArmored;
    private final boolean noBabies;

    DifficultyPreset(boolean insane, boolean breakPath, boolean buildPath, boolean alwaysArmored, boolean noBabies) {
        this.insane = insane;
        this.breakPath = breakPath;
        this.buildPath = buildPath;
        this.alwaysArmored = alwaysArmored;
        this.noBabies = noBabies;
    }

    /** 从存档配置字符串解析；不认识的一律回到 {@link #CUSTOM}（升级自 beta.1 的存档没有这一键）。 */
    public static DifficultyPreset parse(String value) {
        if (value != null) {
            for (DifficultyPreset preset : values()) {
                if (preset.name().equalsIgnoreCase(value)) {
                    return preset;
                }
            }
        }
        return CUSTOM;
    }

    /** 当前是否走“自定义选项”里存的值。 */
    public boolean usesCustomValues() {
        return this == CUSTOM;
    }

    /** 预设生效时“彻底疯狂”（新刷新的僵尸都会拆）是否开启。 */
    public boolean insane() {
        return this.insane;
    }

    public boolean breakPath() {
        return this.breakPath;
    }

    public boolean buildPath() {
        return this.buildPath;
    }

    public boolean alwaysArmored() {
        return this.alwaysArmored;
    }

    public boolean noBabies() {
        return this.noBabies;
    }
}
