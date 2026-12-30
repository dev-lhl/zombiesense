package com.zombiesense;

import com.mojang.logging.LogUtils;

import java.util.function.Supplier;

import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
import net.neoforged.neoforge.common.NeoForge;

import org.slf4j.Logger;

/**
 * 僵尸感知（Zombie Sense）。
 *
 * <p>这是一个新的、干净的实现，只保留一套“共享索敌”机制，v5 起行为门控分为三层：</p>
 * <ul>
 *     <li><b>全局开关</b>（LOCAL 配置 {@code config/zombiesense-local.toml} 的 {@code enabled}）：关闭后一切按原版；
 *         主页与局内的配置页都能改它。</li>
 *     <li><b>局内选项 / 高级选项</b>（SYNCED 存档级配置 {@code saves/<存档>/serverconfig/zombiesense-synced.toml}）：
 *         本存档启用、彻底疯狂、寻路含搭建、寻路含破坏、僵尸必然披甲、不生成小僵尸、对哪些僵尸生效，以及
 *         看不见仍索敌时长、每区块冷却、每僵尸基础时间、血量 / 护甲权重。只有进入存档后才能改。</li>
 *     <li><b>“对哪些僵尸生效”</b>：实体类型列表，默认四种原版僵尸变种。</li>
 * </ul>
 *
 * <p>机制要点：同一片“实体可 tick 的完整加载区块”里所有受管僵尸属于同一群，共享发现的敌人；目标整群脱离索敌后
 * 留下一枚静态路径点；玩家距离分档 35 / 70 格；“会拆僵尸”或“手里有正常方块的僵尸”在原版寻路卡住时申请重型
 * 拆／搭寻路，由 {@link HeavyPathScheduler} 按区块冷却、按顺位分配；受管僵尸双持，只捡正常方块与工具，
 * 副手存方块用来搭路；同区块的会拆僵尸会一起拆同一块方块。</p>
 *
 * <p>本版<b>不</b>修改僵尸的力量、速度、跳跃、碰撞，也不生成任何实体；只延长目标记忆并按玩家距离限制
 * 拆／搭寻路。寻路与目标记忆的 Mixin 入口见 {@code zombiesense.mixins.json}。</p>
 */
@Mod(ZombieSenseMod.MODID)
public final class ZombieSenseMod {

    public static final String MODID = "zombiesense";

    /** 当前模组版本，与 gradle.properties 的 mod_version 保持一致（日志用）。 */
    public static final String VERSION = "5.0.0-beta.1";

    public static final Logger LOGGER = LogUtils.getLogger();

    public ZombieSenseMod(IEventBus modEventBus, ModContainer modContainer) {
        // loader 12（26.3）起 COMMON 改名 LOCAL：不随世界、不同步到客户端的配置。
        modContainer.registerConfig(ModConfig.Type.LOCAL, SenseConfig.SPEC);
        // v5：存档级（原 SERVER，26.3 叫 SYNCED）：随存档保存并同步到客户端，每张地图可以不同。
        modContainer.registerConfig(ModConfig.Type.SYNCED, WorldConfig.SPEC);
        // 模组列表里的“配置”按钮。客户端类只在 lambda 里被引用，专用服务器不会加载它（NeoForge 官方写法）。
        // 显式声明为 Supplier 以避开 (Class, T) 与 (Class, Supplier<T>) 两个重载的歧义。
        Supplier<IConfigScreenFactory> configScreen = () -> (container, parent) ->
                new com.zombiesense.client.ZombieSenseConfigScreen(parent);
        modContainer.registerExtensionPoint(IConfigScreenFactory.class, configScreen);
        // 只使用游戏事件总线：本 mod 不注册任何注册表对象。
        NeoForge.EVENT_BUS.register(ZombieSenseEvents.INSTANCE);
        LOGGER.info("[僵尸感知] 已加载（v{}）：全局开关 + 存档级局内选项；每区块冷却与顺位分配的重型拆／搭寻路；双持；团队拆方块；不强化僵尸本体。",
                VERSION);
    }
}
