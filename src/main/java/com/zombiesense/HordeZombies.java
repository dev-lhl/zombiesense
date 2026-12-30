package com.zombiesense;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.monster.zombie.Zombie;

/**
 * 哪些僵尸受本 mod 影响（v5 起由存档级配置 {@code affectedZombies} 决定）。
 *
 * <p>配置里是实体类型 id 列表（默认 {@code minecraft:zombie / husk / drowned / zombie_villager}），
 * 配置页里做成按钮阵列，每种原版僵尸变种一个按钮。僵尸猪灵是中立生物，默认不在列表里；
 * 其它 mod 注册的僵尸类默认也不受影响，需要时把 id 加进列表即可。</p>
 *
 * <p>所有判定都以 {@link WorldConfig#active()} 为前提：全局开关或本存档任一关闭，
 * 这里一律返回 false，本 mod 对任何僵尸都不接管。</p>
 */
public final class HordeZombies {

    /** 原版僵尸变种的实体类型 id，配置页按钮阵列按此顺序渲染。 */
    public static final List<String> VANILLA_ZOMBIE_TYPES =
            List.of("minecraft:zombie", "minecraft:husk", "minecraft:drowned", "minecraft:zombie_villager");

    /** 上一次解析过的配置列表（按引用比较，列表被 set 替换后自动重算）。 */
    private static List<? extends String> cachedList;
    private static Set<String> cachedSet = Set.of();

    private HordeZombies() {
    }

    /** 这只僵尸是否在“对哪些僵尸生效”的列表里（含启用前提）。 */
    public static boolean isHordeZombie(Zombie zombie) {
        return isAffectedType(zombie.getType());
    }

    /** 这个实体类型是否在列表里（含启用前提）。 */
    public static boolean isAffectedType(EntityType<?> type) {
        if (!WorldConfig.active()) {
            return false;
        }
        Identifier id = EntityType.getKey(type);
        return id != null && affectedTypeIds().contains(id.toString());
    }

    /** 配置页“自定义选项”用：这个类型 id 在<b>自定义存的列表</b>里是否勾选（预设生效时也照常显示、可改）。 */
    public static boolean isAffectedTypeId(String id) {
        return customAffectedTypeIds().contains(id);
    }

    /** 配置页“自定义选项”用：勾选 / 取消一个类型，只改自定义存的列表。 */
    public static void setAffectedTypeId(String id, boolean affected) {
        Set<String> next = new HashSet<>(customAffectedTypeIds());
        if (affected) {
            next.add(id);
        } else {
            next.remove(id);
        }
        WorldConfig.AFFECTED_ZOMBIES.set(List.copyOf(next));
    }

    /** 自定义存的列表（文件里的字面值）；配置未加载时为空。 */
    private static List<? extends String> customAffectedTypeIds() {
        return WorldConfig.SPEC.isLoaded() ? WorldConfig.AFFECTED_ZOMBIES.get() : List.of();
    }

    /** 当前生效的类型 id 集合（预设时为内置四种，自定义时为文件里的列表）；配置未加载时为空。 */
    public static Set<String> affectedTypeIds() {
        List<? extends String> list = WorldConfig.SPEC.isLoaded() ? WorldConfig.effectiveAffectedZombies() : List.of();
        if (list != cachedList) {
            cachedList = list;
            cachedSet = new HashSet<>(list);
        }
        return cachedSet;
    }

    /** 调试用：某个类型 id 是否是注册表里真实存在的实体类型。 */
    public static boolean isKnownTypeId(String id) {
        return BuiltInRegistries.ENTITY_TYPE.containsKey(Identifier.parse(id));
    }
}
