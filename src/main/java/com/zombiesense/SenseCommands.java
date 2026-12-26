package com.zombiesense;

import java.util.List;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.context.CommandContext;

import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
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
 * {@code /zombiesense} 调试命令：查看群与印象点、开关粒子、开关“新刷僵尸全会拆”、开关“拆光源”、开关“拆除掉落”、
 * 开关“用主手方块搭路”、生成一小群僵尸、清空印象。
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
                .then(Commands.literal("breakers")
                        .executes(SenseCommands::toggleBreakers)
                        .then(Commands.argument("enabled", BoolArgumentType.bool())
                                .executes(SenseCommands::breakers)))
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
                        "僵尸感知：%d 个群，%d 只僵尸，%d 枚印象点", groupCount, memberCount, impressionCount))
                .withStyle(ChatFormatting.GOLD), false);
        final boolean forceBreakers = BreakerZombies.forceAllSpawns();
        context.getSource().sendSuccess(() -> Component.literal(
                "  新刷新的僵尸全部会拆：" + (forceBreakers ? "开启" : "关闭")
                        + "；必定披甲：" + (forceBreakers ? "开启" : "关闭")
                        + "（/zombiesense breakers 切换，写入配置、重启后保持）")
                .withStyle(ChatFormatting.GRAY), false);
        final boolean lights = BreakerZombies.lightBreakingEnabled();
        context.getSource().sendSuccess(() -> Component.literal(
                "  主动拆光源：" + (lights ? "开启" : "关闭") + "（/zombiesense lights 切换）")
                .withStyle(ChatFormatting.GRAY), false);
        final boolean drops = BreakerZombies.dropsEnabled();
        context.getSource().sendSuccess(() -> Component.literal(
                "  会拆僵尸拆除掉落：" + (drops ? "开启" : "关闭") + "（/zombiesense drops 切换）")
                .withStyle(ChatFormatting.GRAY), false);
        final boolean build = BreakerZombies.buildPathEnabled();
        context.getSource().sendSuccess(() -> Component.literal(
                "  用主手方块搭路：" + (build ? "开启" : "关闭") + "（/zombiesense build 切换）")
                .withStyle(ChatFormatting.GRAY), false);
        final boolean vanillaFirst = SenseConfig.VANILLA_FIRST_PATHFINDING.get();
        final String pathLine = String.format(
                "  寻路策略：%s；重型兜底每维度每 tick 最多 %d 次、最小间隔 %d tick、最多 %d 节点 / %.0f 格",
                vanillaFirst ? "原版优先 + 局部兜底" : "旧策略：每次直接重型寻路",
                SenseConfig.HEAVY_PATH_SEARCHES_PER_TICK.get(),
                SenseConfig.HEAVY_PATH_MIN_START_INTERVAL_TICKS.get(),
                SenseConfig.HEAVY_PATH_MAX_VISITED_NODES.get(),
                SenseConfig.HEAVY_PATH_MAX_LENGTH.get());
        context.getSource().sendSuccess(() -> Component.literal(pathLine).withStyle(ChatFormatting.GRAY), false);
        for (int i = 0; i < groups.size(); i++) {
            SenseGroup group = groups.get(i);
            Vec3 center = centerOf(group);
            final int id = group.id;
            final int chunks = group.chunks.size();
            final int size = group.members.size();
            final int count = group.impressions.size();
            final String centerPos = center == null ? "-" : String.format("%.0f, %.0f, %.0f", center.x, center.y, center.z);
            context.getSource().sendSuccess(() -> Component.literal(String.format(
                            "  群 #%d：%d 个强加载区块 / %d 只 / %d 印象 @ %s", id, chunks, size, count, centerPos))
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
        int inactiveLifetime = SenseConfig.INACTIVE_LIFETIME_TICKS.get();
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
                String state = impression.isActive() ? "活跃跟踪" : "不活跃";
                String timing;
                if (impression.isActive()) {
                    timing = String.format("脱离索敌已 %d 秒 / 实时跟踪 %d/%d 次，跟完转不活跃",
                            (now - impression.lostTick) / 20L,
                            impression.trailRefreshes, SenseConfig.LOST_REFRESHES.get());
                } else {
                    long inactiveTicks = Math.max(0L, now - impression.inactiveSinceTick);
                    long remainingTicks = Math.max(0L, inactiveLifetime - inactiveTicks);
                    timing = String.format("不活跃已 %d 秒 / 剩余 %d 秒", inactiveTicks / 20L, remainingTicks / 20L);
                }
                final String line = String.format(
                        "  %s @ %.1f, %.1f, %.1f  [%s] %s",
                        name, impression.pos.x, impression.pos.y, impression.pos.z, state, timing);
                context.getSource().sendSuccess(() -> Component.literal(line).withStyle(ChatFormatting.GRAY), false);
            }
        }
        final int result = total;
        context.getSource().sendSuccess(() -> Component.literal("共 " + result + " 枚印象点").withStyle(ChatFormatting.GOLD), false);
        return result;
    }

    private static int toggleParticles(CommandContext<CommandSourceStack> context) {
        boolean enabled = !SenseManager.debugParticlesEnabled();
        SenseManager.setDebugParticles(enabled);
        context.getSource().sendSuccess(() -> Component.literal(
                "僵尸感知：印象点粒子已" + (enabled ? "开启" : "关闭")
                        + "（大颗 dust，活跃=橙红，不活跃=蓝；存活数秒，每 10 tick 补一次）。"), true);
        return enabled ? 1 : 0;
    }

    private static int particles(CommandContext<CommandSourceStack> context) {
        boolean enabled = BoolArgumentType.getBool(context, "enabled");
        SenseManager.setDebugParticles(enabled);
        context.getSource().sendSuccess(() -> Component.literal(
                "僵尸感知：印象点粒子已" + (enabled ? "开启" : "关闭")
                        + "（大颗 dust，活跃=橙红，不活跃=蓝；存活数秒，每 10 tick 补一次）。"), true);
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
        context.getSource().sendSuccess(() -> Component.literal("僵尸感知：已清空 " + cleared + " 枚印象点。"), true);
        return cleared;
    }

    /** 开关“新刷新的僵尸全部是会拆僵尸”（难度开关，v0.4.2 起写入配置 forceAllBreakers，重启后保持）。 */
    private static int toggleBreakers(CommandContext<CommandSourceStack> context) {
        return setBreakers(context, !BreakerZombies.forceAllSpawns());
    }

    private static int breakers(CommandContext<CommandSourceStack> context) {
        return setBreakers(context, BoolArgumentType.getBool(context, "enabled"));
    }

    private static int setBreakers(CommandContext<CommandSourceStack> context, boolean enabled) {
        boolean saved = BreakerZombies.setForceAllSpawns(enabled);
        final String message = "僵尸感知：新刷新的僵尸全部会拆已" + (enabled ? "开启" : "关闭")
                + (enabled
                        ? "。之后刷出的僵尸（不含区块加载的）都带拆门属性：硬度 ≤ "
                                + SenseConfig.BREAKABLE_MAX_HARDNESS.get() + " 的实心方块视为可寻路、可拆除；"
                                + "原版“是否披甲”的判定默认通过（必定披甲，v0.4.3，材质 / 件数 / 附魔仍按原版随机）。"
                        : "。")
                + (saved
                        ? "已写入配置 forceAllBreakers（config/zombiesense-local.toml），重启后保持。"
                        : "但写入配置文件失败：本局有效，重启后不会保留（详情见日志）。");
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
                        + "。没有目标也没有印象点可去的会拆僵尸会去拆 " + SenseConfig.LIGHT_SCAN_RADIUS.get()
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

    /** 开关“会拆僵尸用主手方块搭路”（全局、运行期有效，重启后恢复配置值）。 */
    private static int toggleBuild(CommandContext<CommandSourceStack> context) {
        return setBuild(context, !BreakerZombies.buildPathEnabled());
    }

    private static int build(CommandContext<CommandSourceStack> context) {
        return setBuild(context, BoolArgumentType.getBool(context, "enabled"));
    }

    private static int setBuild(CommandContext<CommandSourceStack> context, boolean enabled) {
        BreakerZombies.setBuildOverride(enabled);
        context.getSource().sendSuccess(() -> Component.literal(
                "僵尸感知：主手方块搭路已" + (enabled ? "开启" : "关闭")
                        + "。" + (enabled
                                ? "手里拿着方块的会拆僵尸在追人或走向印象点时，会横向搭桥、搭 45° 斜坡、原地垂直搭柱，每格消耗 1 个方块。"
                                : "手里有方块的僵尸也不会再搭路。")), true);
        return enabled ? 1 : 0;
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
