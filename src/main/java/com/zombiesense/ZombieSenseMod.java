package com.zombiesense;

import com.mojang.logging.LogUtils;

import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.NeoForge;

import org.slf4j.Logger;

/**
 * 僵尸感知（Zombie Sense）。
 *
 * <p>这是一个新的、干净的实现，只保留一套“共享索敌”机制：</p>
 * <ul>
 *     <li>同一片“实体可 tick 的完整加载区块”（玩家模拟距离内的区块 + {@code /forceload} 区块）里
 *         所有僵尸属于同一群，共享发现的敌人；不相邻的两片区域完全不相干。</li>
 *     <li>本 mod 所管僵尸的普通目标保留为 200 tick（约 10 秒）；mod 直接共享的目标也有同样的最后可见时间兜底。</li>
 *     <li>目标<b>整群脱离索敌</b>后留下一枚<b>非实体</b>的静态路径点，创建后位置冻结，经过
 *         {@code pathpointLifetimeTicks}（默认 1000 tick = 50 秒）销毁；目标死亡或本群重新索敌时立刻消失。</li>
 *     <li>玩家距离分档：35 格内允许重型拆／搭寻路；超过 35 格仅原版寻路；超过 70 格忽略玩家及其共享目标。</li>
 *     <li>没有自身目标的僵尸会朝最近且仍允许前往的路径点移动；有目标时仍走原版近战/追击。</li>
 *     <li>“会拆僵尸”（原版带拆门属性的僵尸）在<b>追逐目标或走向路径点且玩家不超过 35 格</b>时把硬度 ≤ {@code breakableMaxHardness}（默认 3）的
 *         实心方块视为可寻路（按硬度加破坏代价，同预算下拆最薄的墙）、可拆除：两格高的平通道、45° 上 / 下台阶、垂直下挖；
 *         认定后坚持拆完；{@code /zombiesense insane} 可让新刷新的僵尸进入 insane 模式。</li>
 *     <li>没事可做的僵尸会去拆附近的光源（默认火把，标签 {@code zombiesense:light_sources}），让刷怪更多；
 *         {@code /zombiesense lights} 临时开关。</li>
 * </ul>
 *
 * <p>本版<b>不</b>修改僵尸的属性、视野范围、跳跃、碰撞，也不生成任何实体；只延长目标记忆并按玩家距离限制
 * 拆／搭寻路。寻路与目标记忆的 Mixin 入口见 {@code zombiesense.mixins.json}。</p>
 */
@Mod(ZombieSenseMod.MODID)
public final class ZombieSenseMod {

    public static final String MODID = "zombiesense";

    public static final Logger LOGGER = LogUtils.getLogger();

    public ZombieSenseMod(IEventBus modEventBus, ModContainer modContainer) {
        // loader 12（26.3）起没有 COMMON：不随世界 / 不同步到客户端的配置改名为 LOCAL。
        modContainer.registerConfig(ModConfig.Type.LOCAL, SenseConfig.SPEC);
        // 只使用游戏事件总线：本 mod 不注册任何注册表对象。
        NeoForge.EVENT_BUS.register(ZombieSenseEvents.INSTANCE);
        LOGGER.info("[僵尸感知] 已加载（v0.4.9）：目标保留约 10 秒、整群丢失后的 50 秒静态路径点、玩家距离 35/70 分档与 insane 开关；不强化僵尸本体。");
    }
}
