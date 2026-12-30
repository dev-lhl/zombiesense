package com.zombiesense;

import java.util.List;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;

import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.phys.Vec3;

/**
 * {@code /zombiesense} 调试命令：查看群与路径点、开关粒子、开关 insane 模式、开关“拆光源”、开关“拆除掉落”、
 * 开关“用主手方块搭路”、生成一小群僵尸、清空路径点。
 *
 * <p>全部输出都是服务端计算、发给命令执行者；不影响游戏规则。</p>
 */
public final class SenseCommands {

    private SenseCommands() {
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("zombiesense")
                .requires(source -> source.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER))
                .then(Commands.literal("status").executes(SenseCommands::status))
                .then(Commands.literal("impressions").executes(SenseCommands::impressions))
                .then(Commands.literal("clearmemory").executes(SenseCommands::clearMemory))
                .then(Commands.literal("particles")
                        .executes(SenseCommands::toggleParticles)
                        .then(Commands.argument("enabled", BoolArgumentType.bool())
                                .executes(SenseCommands::particles)))
                .then(Commands.literal("insane")
                        .executes(SenseCommands::toggleInsane)
                        .then(Commands.argument("enabled", BoolArgumentType.bool())
                                .executes(SenseCommands::insane)))
                .then(Commands.literal("lights")
                        .executes(SenseCommands::toggleLights)
                        .then(Commands.argument("enabled", BoolArgumentType.bool())
                                .executes(SenseCommands::lights)))
                .then(Commands.literal("drops")
                        .executes(SenseCommands::toggleDrops)
                        .then(Commands.argument("enabled", BoolArgumentType.bool())
                                .executes(SenseCommands::drops)))
                .then(Commands.literal("build")
                        .executes(SenseCommands::toggleBuild)
                        .then(Commands.argument("enabled", BoolArgumentType.bool())
                                .executes(SenseCommands::build)))
                .then(Commands.literal("break")
                        .executes(SenseCommands::toggleBreak)
                        .then(Commands.argument("enabled", BoolArgumentType.bool())
                                .executes(SenseCommands::breakPath)))
                .then(Commands.literal("babies")
                        .executes(SenseCommands::toggleBabies)
                        .then(Commands.argument("enabled", BoolArgumentType.bool())
                                .executes(SenseCommands::babies)))
                .then(Commands.literal("armor")
                        .executes(SenseCommands::toggleArmor)
                        .then(Commands.argument("enabled", BoolArgumentType.bool())
                                .executes(SenseCommands::armor)))
                .then(Commands.literal("preset")
                        .then(Commands.argument("preset", StringArgumentType.word())
                                .suggests((context, builder) -> SharedSuggestionProvider.suggest(
                                        new String[]{"standard", "insane", "custom"}, builder))
                                .executes(SenseCommands::preset)))
                .then(Commands.literal("restore").executes(SenseCommands::restoreDefaults))
                .then(Commands.literal("pathstats")
                        .executes(SenseCommands::pathStats)
                        .then(Commands.literal("reset").executes(SenseCommands::resetPathStats)))
                .then(Commands.literal("spawnpack")
                        .then(Commands.argument("count", IntegerArgumentType.integer(1, 64))
                                .executes(SenseCommands::spawnPack))));
    }

    private static int status(CommandContext<CommandSourceStack> context) {
        ServerLevel level = context.getSource().getLevel();
        SenseManager manager = SenseManager.peek(level);
        if (manager == null) {
            context.getSource().sendFailure(Component.literal("僵尸感知：本维度还没有初始化（enabled=false 或还没 tick）。"));
            return 0;
        }
        List<SenseGroup> groups = manager.snapshot();
        int members = 0;
        int impressions = 0;
        for (int i = 0; i < groups.size(); i++) {
            members += groups.get(i).members.size();
            impressions += groups.get(i).impressions.size();
        }
        final int groupCount = groups.size();
        final int memberCount = members;
        final int impressionCount = impressions;
        context.getSource().sendSuccess(() -> Component.literal(String.format(
                        "僵尸感知：%d 个群，%d 只僵尸，%d 个路径点", groupCount, memberCount, impressionCount))
                .withStyle(ChatFormatting.GOLD), false);
        final boolean insane = BreakerZombies.forceAllSpawns();
        context.getSource().sendSuccess(() -> Component.literal(
                "  insane：" + (insane ? "开启" : "关闭")
                        + "（新刷新的僵尸全部会拆、必然拾取；/zombiesense insane 改自定义值，/zombiesense preset 切换预设）")
                .withStyle(ChatFormatting.GRAY), false);
        DifficultyPreset preset = WorldConfig.preset();
        context.getSource().sendSuccess(() -> Component.literal(
                "  难度预设：" + presetName(preset) + (preset.usesCustomValues()
                        ? "（使用自定义选项里存的值）"
                        : "（预设生效：下面显示的是生效值；/zombiesense break|build|babies|armor|insane 只改自定义值，切回 custom 后生效）")
                        + "（/zombiesense preset standard|insane|custom）")
                .withStyle(ChatFormatting.GRAY), false);
        context.getSource().sendSuccess(() -> Component.literal(
                "  本存档启用：" + onOff(WorldConfig.WORLD_ENABLED.get())
                        + "；寻路含破坏：" + onOff(WorldConfig.effectiveBreakPath()) + "（/zombiesense break）"
                        + "；寻路含搭建：" + onOff(WorldConfig.effectiveBuildPath()) + "（/zombiesense build）")
                .withStyle(ChatFormatting.GRAY), false);
        context.getSource().sendSuccess(() -> Component.literal(
                "  僵尸必然披甲：" + onOff(WorldConfig.effectiveAlwaysArmored()) + "（/zombiesense armor）"
                        + "；不生成小僵尸：" + onOff(WorldConfig.effectiveNoBabies()) + "（/zombiesense babies）"
                        + "；对哪些僵尸生效：" + String.join(", ", WorldConfig.effectiveAffectedZombies())
                        + "（/zombiesense restore 还原本存档局内选项）")
                .withStyle(ChatFormatting.GRAY), false);
        final boolean lights = BreakerZombies.lightBreakingEnabled();
        context.getSource().sendSuccess(() -> Component.literal(
                "  主动拆光源：" + (lights ? "开启" : "关闭") + "（/zombiesense lights 切换；寻路含破坏关闭时一律不拆）")
                .withStyle(ChatFormatting.GRAY), false);
        final boolean drops = BreakerZombies.dropsEnabled();
        context.getSource().sendSuccess(() -> Component.literal(
                "  会拆僵尸拆除掉落：" + (drops ? "开启" : "关闭") + "（/zombiesense drops 切换）")
                .withStyle(ChatFormatting.GRAY), false);
        final boolean vanillaFirst = SenseConfig.VANILLA_FIRST_PATHFINDING.get();
        final String pathLine = String.format(
                "  寻路策略：%s；每区块冷却 %d tick、成功后每僵尸 %d tick；同顺位权重 血量 %d / 护甲 %d；最多 %d 节点 / %.0f 格",
                vanillaFirst ? "原版优先 + 局部兜底" : "旧策略：每次直接重型寻路",
                WorldConfig.effectiveChunkCooldownTicks(),
                WorldConfig.effectiveSuccessCooldownTicks(),
                WorldConfig.effectiveHealthWeight(),
                WorldConfig.effectiveArmorWeight(),
                SenseConfig.HEAVY_PATH_MAX_VISITED_NODES.get(),
                SenseConfig.HEAVY_PATH_MAX_LENGTH.get());
        context.getSource().sendSuccess(() -> Component.literal(pathLine).withStyle(ChatFormatting.GRAY), false);
        final long now = level.getGameTime();
        context.getSource().sendSuccess(() -> Component.literal(
                        "  看不见仍索敌：" + WorldConfig.effectiveUnseenMemoryTicks() + " tick；区块冷却中："
                                + HeavyPathScheduler.cooldowns(level, now))
                .withStyle(ChatFormatting.GRAY), false);
        context.getSource().sendSuccess(() -> Component.literal(
                        "  玩家距离：≤35 格允许重型拆／搭寻路；>35 格仅原版寻路；>70 格忽略玩家、不接受共享目标")
                .withStyle(ChatFormatting.GRAY), false);
        for (int i = 0; i < groups.size(); i++) {
            SenseGroup group = groups.get(i);
            Vec3 center = centerOf(group);
            final int id = group.id;
            final int chunks = group.chunks.size();
            final int size = group.members.size();
            final int count = group.impressions.size();
            final String centerPos = center == null ? "-" : String.format("%.0f, %.0f, %.0f", center.x, center.y, center.z);
            context.getSource().sendSuccess(() -> Component.literal(String.format(
                            "  群 #%d：%d 个强加载区块 / %d 只 / %d 路径点 @ %s", id, chunks, size, count, centerPos))
                    .withStyle(ChatFormatting.YELLOW), false);
        }
        return groupCount;
    }

    private static int impressions(CommandContext<CommandSourceStack> context) {
        ServerLevel level = context.getSource().getLevel();
        SenseManager manager = SenseManager.peek(level);
        if (manager == null) {
            context.getSource().sendFailure(Component.literal("僵尸感知：本维度还没有初始化。"));
            return 0;
        }
        long now = level.getGameTime();
        int total = 0;
        List<SenseGroup> groups = manager.snapshot();
        for (int i = 0; i < groups.size(); i++) {
            SenseGroup group = groups.get(i);
            if (group.impressions.isEmpty()) {
                continue;
            }
            final int groupId = group.id;
            context.getSource().sendSuccess(() -> Component.literal("群 #" + groupId + "：")
                    .withStyle(ChatFormatting.GOLD), false);
            for (Impression impression : group.impressions.values()) {
                total++;
                Entity entity = level.getEntity(impression.targetId);
                String name = entity != null ? entity.getName().getString() : impression.targetId.toString().substring(0, 8);
                long ageTicks = Math.max(0L, now - impression.createdTick);
                long remainingTicks = Math.max(0L, impression.expiresAtTick - now);
                final String line = String.format(
                        "  %s @ %.1f, %.1f, %.1f  [静态路径点] 已保留 %d 秒 / 剩余 %d 秒（%d tick）",
                        name, impression.pos.x, impression.pos.y, impression.pos.z,
                        ageTicks / 20L, remainingTicks / 20L, remainingTicks);
                context.getSource().sendSuccess(() -> Component.literal(line).withStyle(ChatFormatting.GRAY), false);
            }
        }
        final int result = total;
        context.getSource().sendSuccess(() -> Component.literal("共 " + result + " 个路径点").withStyle(ChatFormatting.GOLD), false);
        return result;
    }

    private static int toggleParticles(CommandContext<CommandSourceStack> context) {
        boolean enabled = !SenseManager.debugParticlesEnabled();
        SenseManager.setDebugParticles(enabled);
        context.getSource().sendSuccess(() -> Component.literal(
                "僵尸感知：路径点粒子已" + (enabled ? "开启" : "关闭")
                        + "（大颗蓝色 dust；存活数秒，每 10 tick 补一次）。"), true);
        return enabled ? 1 : 0;
    }

    private static int particles(CommandContext<CommandSourceStack> context) {
        boolean enabled = BoolArgumentType.getBool(context, "enabled");
        SenseManager.setDebugParticles(enabled);
        context.getSource().sendSuccess(() -> Component.literal(
                "僵尸感知：路径点粒子已" + (enabled ? "开启" : "关闭")
                        + "（大颗蓝色 dust；存活数秒，每 10 tick 补一次）。"), true);
        return enabled ? 1 : 0;
    }

    private static int clearMemory(CommandContext<CommandSourceStack> context) {
        ServerLevel level = context.getSource().getLevel();
        SenseManager manager = SenseManager.peek(level);
        if (manager == null) {
            context.getSource().sendFailure(Component.literal("僵尸感知：本维度还没有初始化。"));
            return 0;
        }
        int cleared = manager.clearImpressions();
        context.getSource().sendSuccess(() -> Component.literal("僵尸感知：已清空 " + cleared + " 个路径点。"), true);
        return cleared;
    }

    /** 开关 insane 模式（v5：写存档级 insane，随存档保存）。 */
    private static int toggleInsane(CommandContext<CommandSourceStack> context) {
        return setInsane(context, !WorldConfig.INSANE.get());
    }

    private static int insane(CommandContext<CommandSourceStack> context) {
        return setInsane(context, BoolArgumentType.getBool(context, "enabled"));
    }

    private static int setInsane(CommandContext<CommandSourceStack> context, boolean enabled) {
        boolean saved = BreakerZombies.setForceAllSpawns(enabled);
        final String message = "僵尸感知：insane 模式已" + (enabled ? "开启" : "关闭")
                + presetSuffix()
                + (enabled
                        ? "。之后刷出的僵尸（不含区块加载的）都带拆门属性：硬度 ≤ "
                                + SenseConfig.BREAKABLE_MAX_HARDNESS.get() + " 的实心方块视为可寻路、可拆除；"
                                + "必然能拾取且拾取范围同玩家。披甲由“僵尸必然披甲”单独控制（/zombiesense armor）。"
                                + "已存在的僵尸不会因此改变。"
                        : "。")
                + (saved
                        ? "已写入存档配置 insane（serverconfig/zombiesense-synced.toml），随存档保存。"
                        : "但写入配置文件失败：本局有效，重新进存档后不会保留（详情见日志）。");
        context.getSource().sendSuccess(() -> Component.literal(message), true);
        return enabled ? 1 : 0;
    }

    /** 开关“没事可做的会拆僵尸主动拆光源”（全局、运行期有效，重启后恢复配置值）。 */
    private static int toggleLights(CommandContext<CommandSourceStack> context) {
        return setLights(context, !BreakerZombies.lightBreakingEnabled());
    }

    private static int lights(CommandContext<CommandSourceStack> context) {
        return setLights(context, BoolArgumentType.getBool(context, "enabled"));
    }

    private static int setLights(CommandContext<CommandSourceStack> context, boolean enabled) {
        BreakerZombies.setLightOverride(enabled);
        context.getSource().sendSuccess(() -> Component.literal(
                "僵尸感知：主动拆光源已" + (enabled ? "开启" : "关闭")
                        + "。没有目标也没有路径点可去的会拆僵尸会去拆 " + SenseConfig.LIGHT_SCAN_RADIUS.get()
                        + " 格内硬度 ≤ " + SenseConfig.LIGHT_SOURCE_MAX_HARDNESS.get()
                        + " 的光源（标签 zombiesense:light_sources，默认火把）。"), true);
        return enabled ? 1 : 0;
    }

    /** 开关“会拆僵尸拆除掉落”（拆墙与拆光源共用；全局、运行期有效，重启后恢复配置值）。 */
    private static int toggleDrops(CommandContext<CommandSourceStack> context) {
        return setDrops(context, !BreakerZombies.dropsEnabled());
    }

    private static int drops(CommandContext<CommandSourceStack> context) {
        return setDrops(context, BoolArgumentType.getBool(context, "enabled"));
    }

    private static int setDrops(CommandContext<CommandSourceStack> context, boolean enabled) {
        BreakerZombies.setDropsOverride(enabled);
        context.getSource().sendSuccess(() -> Component.literal(
                "僵尸感知：会拆僵尸拆除掉落已" + (enabled ? "开启" : "关闭")
                        + "。拆墙与拆光源一律" + (enabled ? "按原版掉落物品" : "直接消失") + "。"), true);
        return enabled ? 1 : 0;
    }

    /** 开关“寻路含搭建”（存档级，随存档保存）。 */
    private static int toggleBuild(CommandContext<CommandSourceStack> context) {
        return setBuild(context, !WorldConfig.BUILD_PATH.get());
    }

    private static int build(CommandContext<CommandSourceStack> context) {
        return setBuild(context, BoolArgumentType.getBool(context, "enabled"));
    }

    private static int setBuild(CommandContext<CommandSourceStack> context, boolean enabled) {
        WorldConfig.BUILD_PATH.set(enabled);
        boolean saved = WorldConfig.save();
        context.getSource().sendSuccess(() -> Component.literal(
                "僵尸感知：寻路含搭建已" + (enabled ? "开启" : "关闭")
                + presetSuffix()
                        + "。" + (enabled
                                ? "手里有正常方块的受管僵尸在追人或走向路径点、原版寻路卡住时，会横向搭桥、搭 45° 斜坡、原地垂直搭柱，每格消耗 1 个方块（优先用副手）。"
                                : "手里有方块的僵尸也不会再搭路。") + savedSuffix(saved)), true);
        return enabled ? 1 : 0;
    }

    /** 开关“寻路含破坏”（存档级；关闭后不拆墙、不拆光源）。 */
    private static int toggleBreak(CommandContext<CommandSourceStack> context) {
        return setBreak(context, !WorldConfig.BREAK_PATH.get());
    }

    private static int breakPath(CommandContext<CommandSourceStack> context) {
        return setBreak(context, BoolArgumentType.getBool(context, "enabled"));
    }

    private static int setBreak(CommandContext<CommandSourceStack> context, boolean enabled) {
        WorldConfig.BREAK_PATH.set(enabled);
        boolean saved = WorldConfig.save();
        context.getSource().sendSuccess(() -> Component.literal(
                "僵尸感知：寻路含破坏已" + (enabled ? "开启" : "关闭")
                + presetSuffix()
                        + "。" + (enabled
                                ? "会拆僵尸把硬度 ≤ " + SenseConfig.BREAKABLE_MAX_HARDNESS.get() + " 的实心方块视为可寻路、可拆除。"
                                : "会拆僵尸不再含破坏寻路、不拆墙、也不拆光源；原版困难下拆木门仍由原版决定。")
                        + savedSuffix(saved)), true);
        return enabled ? 1 : 0;
    }

    /** 开关“不生成小僵尸”（存档级）。 */
    private static int toggleBabies(CommandContext<CommandSourceStack> context) {
        return setBabies(context, !WorldConfig.NO_BABIES.get());
    }

    private static int babies(CommandContext<CommandSourceStack> context) {
        return setBabies(context, BoolArgumentType.getBool(context, "enabled"));
    }

    private static int setBabies(CommandContext<CommandSourceStack> context, boolean enabled) {
        WorldConfig.NO_BABIES.set(enabled);
        boolean saved = WorldConfig.save();
        context.getSource().sendSuccess(() -> Component.literal(
                "僵尸感知：不生成小僵尸已" + (enabled ? "开启" : "关闭")
                + presetSuffix()
                        + "。" + (enabled ? "之后新刷新的小僵尸一律成年（小僵尸骑士会从鸡上下来）；已存在的不变。" : "。")
                        + savedSuffix(saved)), true);
        return enabled ? 1 : 0;
    }

    /** 开关“僵尸必然披甲”（存档级，与 insane 独立）。 */
    private static int toggleArmor(CommandContext<CommandSourceStack> context) {
        return setArmor(context, !WorldConfig.ALWAYS_ARMORED.get());
    }

    private static int armor(CommandContext<CommandSourceStack> context) {
        return setArmor(context, BoolArgumentType.getBool(context, "enabled"));
    }

    private static int setArmor(CommandContext<CommandSourceStack> context, boolean enabled) {
        WorldConfig.ALWAYS_ARMORED.set(enabled);
        boolean saved = WorldConfig.save();
        context.getSource().sendSuccess(() -> Component.literal(
                "僵尸感知：僵尸必然披甲已" + (enabled ? "开启" : "关闭")
                + presetSuffix()
                        + "。" + (enabled
                                ? "之后新刷新的受管僵尸，原版“是否披甲”的判定默认通过（材质 / 件数 / 附魔仍按原版随机）。"
                                : "披甲回到原版概率。") + savedSuffix(saved)), true);
        return enabled ? 1 : 0;
    }

    /** 还原本存档的全部局内选项（不动全局开关）。 */
    private static int restoreDefaults(CommandContext<CommandSourceStack> context) {
        WorldConfig.restoreDefaults();
        boolean saved = WorldConfig.save();
        context.getSource().sendSuccess(() -> Component.literal(
                "僵尸感知：本存档的局内选项已还原默认（预设回“自定义”；本存档启用、寻路含搭建 / 破坏 开；insane、必然披甲、不生成小僵尸 关；"
                        + "对僵尸 / 尸壳 / 溺尸 / 僵尸村民生效；高级数值回默认）。" + savedSuffix(saved)), true);
        return 1;
    }

    private static String savedSuffix(boolean saved) {
        return saved ? "已写入存档配置。" : "但写入配置文件失败：本局有效，重新进存档后不会保留（详情见日志）。";
    }

    /** 切换难度预设（随存档保存）。预设生效时行为读内置常量，自定义值原样保留。 */
    private static int preset(CommandContext<CommandSourceStack> context) {
        String word = StringArgumentType.getString(context, "preset");
        DifficultyPreset target = DifficultyPreset.parse(word);
        if (target == DifficultyPreset.CUSTOM && !"custom".equalsIgnoreCase(word)) {
            context.getSource().sendFailure(Component.literal(
                    "僵尸感知：未知的预设 \"" + word + "\"，可用：standard（标准）/ insane（彻底疯狂）/ custom（自定义）。"));
            return 0;
        }
        boolean saved = WorldConfig.setPreset(target);
        final String name = presetName(target);
        context.getSource().sendSuccess(() -> Component.literal(
                "僵尸感知：难度预设已切换为“" + name + "”。"
                        + (target.usesCustomValues()
                                ? "现在使用自定义选项里存的值。"
                                : "预设生效中：预设没点名的项按默认；/zombiesense break|build|babies|armor|insane 改的仍是自定义值，切回 custom 后生效。")
                        + savedSuffix(saved)), true);
        return 1;
    }

    private static String presetName(DifficultyPreset preset) {
        return switch (preset) {
            case STANDARD -> "标准";
            case INSANE -> "彻底疯狂";
            case CUSTOM -> "自定义";
        };
    }

    /** 预设生效时，改自定义值的命令都要提示“暂不生效”。 */
    private static String presetSuffix() {
        DifficultyPreset preset = WorldConfig.preset();
        return preset.usesCustomValues() ? "" : "（已写入自定义值；当前预设“" + presetName(preset) + "”生效中，切回 custom 后才生效）";
    }

    private static String onOff(boolean enabled) {
        return enabled ? "开" : "关";
    }

    private static int pathStats(CommandContext<CommandSourceStack> context) {
        context.getSource().sendSuccess(() -> Component.literal(
                "僵尸感知：本次运行的原版优先兜底统计（/zombiesense pathstats reset 清零）：")
                .withStyle(ChatFormatting.GOLD), false);
        for (String line : PathFallback.statsLines()) {
            context.getSource().sendSuccess(() -> Component.literal(line).withStyle(ChatFormatting.GRAY), false);
        }
        return 1;
    }

    private static int resetPathStats(CommandContext<CommandSourceStack> context) {
        PathFallback.resetStats();
        context.getSource().sendSuccess(() -> Component.literal("僵尸感知：兜底寻路统计已清零。"), true);
        return 1;
    }

    private static int spawnPack(CommandContext<CommandSourceStack> context) {
        ServerLevel level = context.getSource().getLevel();
        Vec3 origin = context.getSource().getPosition();
        int count = IntegerArgumentType.getInteger(context, "count");
        int spawned = 0;
        for (int i = 0; i < count; i++) {
            Zombie zombie = EntityTypes.ZOMBIE.create(level, EntitySpawnReason.COMMAND);
            if (zombie == null) {
                continue;
            }
            double angle = Math.PI * 2.0D * i / Math.max(1, count) + level.getRandom().nextDouble() * 0.4D;
            double distance = 2.0D + level.getRandom().nextDouble() * 3.0D;
            zombie.setPos(origin.x + Math.cos(angle) * distance, origin.y, origin.z + Math.sin(angle) * distance);
            zombie.setPersistenceRequired();
            if (level.addFreshEntity(zombie)) {
                spawned++;
            }
        }
        final int result = spawned;
        context.getSource().sendSuccess(() -> Component.literal("僵尸感知：已在附近生成 " + result + " 只僵尸。"), true);
        return result;
    }

    /** 群成员重心，仅用于调试显示。 */
    private static Vec3 centerOf(SenseGroup group) {
        if (group.members.isEmpty()) {
            return null;
        }
        double x = 0.0D;
        double y = 0.0D;
        double z = 0.0D;
        for (int i = 0; i < group.members.size(); i++) {
            Zombie zombie = group.members.get(i);
            x += zombie.getX();
            y += zombie.getY();
            z += zombie.getZ();
        }
        int size = group.members.size();
        return new Vec3(x / size, y / size, z / size);
    }
}
