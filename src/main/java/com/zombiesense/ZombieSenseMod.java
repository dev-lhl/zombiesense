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
 *     <li>僵尸被直接索敌时什么都不记（有目标的僵尸走原版追击，路径点没有意义）；目标<b>脱离索敌</b>时才留下一枚
 *         <b>非实体</b>的“索敌印象”，进入活跃跟踪：
 *         每 {@code refreshIntervalTicks}（默认 20 tick = 1 秒）按目标实时位置刷新一次，共 {@code lostRefreshes}（默认 5）次，
 *         随后转为不活跃，再过 {@code inactiveLifetimeTicks}（默认 1200 tick = 1 分钟）销毁；目标死亡或再次被直接索敌时印象立刻消失（v0.3.0）。</li>
 *     <li>没有自身目标的僵尸会朝最近的印象点移动（活跃、不活跃都算）；有目标时仍走原版近战/追击。</li>
 *     <li>“会拆僵尸”（原版带拆门属性的僵尸）在<b>追逐目标或走向印象点</b>时把硬度 ≤ {@code breakableMaxHardness}（默认 3）的
 *         实心方块视为可寻路（按硬度加破坏代价，同预算下拆最薄的墙）、可拆除：两格高的平通道、45° 上 / 下台阶、垂直下挖；
 *         认定后坚持拆完；{@code /zombiesense breakers} 可让新刷新的僵尸全部成为会拆僵尸。</li>
 *     <li>没事可做的僵尸会去拆附近的光源（默认火把，标签 {@code zombiesense:light_sources}），让刷怪更多；
 *         {@code /zombiesense lights} 临时开关。</li>
 * </ul>
 *
 * <p>本版<b>不</b>修改僵尸的属性、视野、跳跃、碰撞，也不生成任何实体。
 * 寻路方面只有一个注入 Mixin（{@code WalkNodeEvaluatorMixin}）加一个 {@code @Accessor} 接口，
 * 见 {@link BreakPathfinding}。</p>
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
        LOGGER.info("[僵尸感知] 已加载（v0.4.5）：原版优先寻路 + 局部拆／搭兜底与额度；强加载区块分组 + 脱离索敌后的共享印象 + 拆光源 + 主手吸方块与搭路 + breaker 必披甲；不强化僵尸本体。");
    }
}
