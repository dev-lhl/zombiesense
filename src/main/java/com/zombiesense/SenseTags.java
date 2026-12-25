package com.zombiesense;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;

/**
 * 本 mod 用到的方块标签（数据驱动，可在数据包里覆盖 / 追加）。
 */
public final class SenseTags {

    /** 僵尸会主动拆掉的“光源”：默认只有火把（含壁挂 / 灵魂火把），见 data/zombiesense/tags/block/light_sources.json。 */
    public static final TagKey<Block> LIGHT_SOURCES =
            TagKey.create(Registries.BLOCK, Identifier.fromNamespaceAndPath(ZombieSenseMod.MODID, "light_sources"));

    private SenseTags() {
    }
}
