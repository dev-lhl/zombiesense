package com.zombiesense;

import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * 全部可调参数。文件位置：{@code config/zombiesense-common.toml}
 *
 * <p>默认值即需求里写死的数字：1 秒刷新、丢失后刷新 5 次、失活 1 分钟后销毁。</p>
 */
public final class SenseConfig {

    private static final ModConfigSpec.Builder BUILDER = new ModConfigSpec.Builder();

    public static final ModConfigSpec.BooleanValue ENABLED = BUILDER
            .comment("总开关。false 时本 mod 不接管僵尸：不建群、不建印象、不共享目标、不添加 Goal。")
            .define("enabled", true);

    public static final ModConfigSpec.IntValue REFRESH_INTERVAL_TICKS = BUILDER
            .comment("印象刷新周期（tick）。20 = 1 秒，与需求一致。")
            .defineInRange("refreshIntervalTicks", 20, 2, 1200);

    public static final ModConfigSpec.IntValue LOST_REFRESHES = BUILDER
            .comment("目标脱离索敌后印象点进入“活跃跟踪”：每个刷新周期按目标的实时确切位置刷新一次（“预判”记忆），",
                    "一共刷新这么多次之后转不活跃、位置冻结。需求为 5。0 = 脱离索敌后立刻不活跃。")
            .defineInRange("lostRefreshes", 5, 0, 1200);

    public static final ModConfigSpec.IntValue INACTIVE_LIFETIME_TICKS = BUILDER
            .comment("不活跃的印象点存活多久后销毁（从转不活跃那一刻开始算）。1200 = 1 分钟，与需求一致。")
            .defineInRange("inactiveLifetimeTicks", 1200, 20, 24000);

    public static final ModConfigSpec.IntValue MAX_IMPRESSIONS_PER_GROUP = BUILDER
            .comment("每群最多同时保留多少枚印象点。超出时优先丢弃最旧的“不活跃”印象；全是活跃则忽略新发现的目标。")
            .defineInRange("maxImpressionsPerGroup", 64, 1, 256);

    public static final ModConfigSpec.DoubleValue SHARE_RANGE = BUILDER
            .comment("目标共享半径（格）。群内一只僵尸索敌到敌人后，这个半径内的同群僵尸会被直接设成同一个目标；",
                    "半径外的同群僵尸没有目标，会朝印象点走，靠近后再被共享到。0 = 只建印象点、不共享目标。",
                    "默认 35 格，与原版僵尸的 follow_range 对齐；旧配置文件里的值不会被自动改写。")
            .defineInRange("shareRange", 35.0D, 0.0D, 256.0D);

    public static final ModConfigSpec.DoubleValue SHARED_PATH_LENGTH = BUILDER
            .comment("旧策略（vanillaFirstPathfinding=false）下共享目标时允许的原版寻路长度（格）。",
                    "v0.4.5 默认 0 = 不覆盖原版 requiredPathLength，按 follow_range 的普通预算寻路。",
                    "vanillaFirstPathfinding=true 时本项不生效，兜底预算由 heavyPathMaxLength / heavyPathMaxVisitedNodes 决定。")
            .defineInRange("sharedPathLength", 0.0D, 0.0D, 256.0D);

    public static final ModConfigSpec.BooleanValue VANILLA_FIRST_PATHFINDING = BUILDER
            .comment("v0.4.5 寻路策略。true = 普通追击先完整走原版寻路，只有原版失败／不完整时才启动带拆、搭的局部兜底；",
                    "false = 旧行为，breaker 在追目标／找印象点时每次寻路都直接带拆、搭规则。",
                    "旧行为仅用于对照与回滚；注意旧行为下 sharedPathLength 可能覆盖原版预算。")
            .define("vanillaFirstPathfinding", true);

    public static final ModConfigSpec.DoubleValue HEAVY_PATH_MAX_LENGTH = BUILDER
            .comment("v0.4.5 重型兜底搜索自己的最大路径长度（格）。实际取它与本次原版请求长度的较小值，",
                    "只在原版已经失败／不完整后生效；默认 35，与原版僵尸的 follow_range 对齐。")
            .defineInRange("heavyPathMaxLength", 35.0D, 8.0D, 256.0D);

    public static final ModConfigSpec.IntValue HEAVY_PATH_MAX_VISITED_NODES = BUILDER
            .comment("v0.4.5 每次重型兜底最多访问多少节点。实际还受这次原版请求的节点上限约束，只能更小不能更大；",
                    "默认 560，与原版 follow_range=35 时约 35×16 的访问上限一致。降低可限制最坏单次耗时，但复杂缺口可能搜不到。")
            .defineInRange("heavyPathMaxVisitedNodes", 560, 32, 4096);

    public static final ModConfigSpec.IntValue HEAVY_PATH_SEARCHES_PER_TICK = BUILDER
            .comment("每个维度每 tick 最多启动几次重型兜底搜索；0 = 不兜底，只保留原版寻路。",
                    "拿不到额度的请求不记失败，下次导航重试再申请；避免一群僵尸在同一 tick 一起跑重型 A*。")
            .defineInRange("heavyPathSearchesPerTick", 1, 0, 32);

    public static final ModConfigSpec.IntValue HEAVY_PATH_MIN_START_INTERVAL_TICKS = BUILDER
            .comment("两次获准启动重型兜底之间至少间隔多少 tick。默认 2，与 heavyPathSearchesPerTick=1 配合，",
                    "每个维度最多每 2 tick 启动一次。若每 tick 次数大于 1，则在获准的同一 tick 最多启动该次数，",
                    "之后仍须等待这个间隔；设为 1 恢复旧的每 tick 独立额度。")
            .defineInRange("heavyPathMinStartIntervalTicks", 2, 1, 1200);

    public static final ModConfigSpec.BooleanValue SEEK_IMPRESSIONS = BUILDER
            .comment("没有自身目标的僵尸，是否朝最近的印象点（活跃或不活跃都算）移动。")
            .define("seekImpressions", true);

    public static final ModConfigSpec.DoubleValue SEEK_SPEED = BUILDER
            .comment("朝印象点移动时的速度倍率（原版僵尸约 1.0）。")
            .defineInRange("seekSpeed", 1.0D, 0.5D, 2.0D);

    public static final ModConfigSpec.IntValue SEEK_PATH_LENGTH = BUILDER
            .comment("朝印象点寻路时原版 A* 的搜索半径（格）。原版寻路对够不到的目标会返回一条“走到最近可达点”的",
                    "部分路径，所以僵尸会一段一段接近印象点；这个值越大单段走得越远、寻路越贵。")
            .defineInRange("seekPathLength", 35, 8, 256);

    public static final ModConfigSpec.IntValue SEEK_REPATH_TICKS = BUILDER
            .comment("朝印象点移动时两段路之间的间隔（tick）。")
            .defineInRange("seekRepathTicks", 10, 2, 200);

    public static final ModConfigSpec.DoubleValue SEEK_ARRIVE_RADIUS = BUILDER
            .comment("离印象点多近算“到达”（格）。到达后不再原地顶着印象点，交给原版游荡/攻击行为。")
            .defineInRange("seekArriveRadius", 2.5D, 0.5D, 8.0D);

    public static final ModConfigSpec.BooleanValue DEBUG_PARTICLES = BUILDER
            .comment("在印象点位置显示大颗、存活数秒的调试粒子（活跃 = 橙红 dust，不活跃 = 蓝色 dust）。",
                    "默认关闭；局内可用 /zombiesense particles 临时开关，不必改配置。")
            .define("debugParticles", false);

    public static final ModConfigSpec.BooleanValue LOG_VERBOSE = BUILDER
            .comment("输出群 / 印象点创建、丢失、销毁的详细日志。")
            .define("logVerbose", false);

    public static final ModConfigSpec.BooleanValue BREAK_BLOCKS = BUILDER
            .comment("“会拆僵尸”（原版带 canBreakDoors 属性、困难下会拆木门的僵尸）是否把硬度不超过 breakableMaxHardness",
                    "的实心方块视为可寻路、可拆除。拆除仍尊重 mobGriefing 与保护类 mod。")
            .define("breakBlocks", true);

    public static final ModConfigSpec.BooleanValue FORCE_ALL_BREAKERS = BUILDER
            .comment("难度开关：true = 所有新刷新的僵尸（自然生成、刷怪蛋、/summon、增援、spawnpack；不含区块加载进来的）",
                    "都带 canBreakDoors，也就是全部成为“会拆僵尸”（会拆、必然能捡、拾取范围和玩家一样大）。",
                    "局内 /zombiesense breakers [true|false] 会同时改写并保存这一项，重启后保持；直接改这个文件也生效。",
                    "只影响设置之后新刷新的僵尸，已经存在的僵尸不会变。默认 false。")
            .define("forceAllBreakers", false);

    public static final ModConfigSpec.BooleanValue BREAKER_SENSE_THROUGH_WALLS = BUILDER
            .comment("会拆僵尸是否隔着“它能拆的方块”索敌（不是无条件透视）：只在挡住视线的碰撞方块全部满足 isBreakable",
                    "（有碰撞、非流体、硬度在 [0, breakableMaxHardness] 内）时，才在 follow_range（默认 35 格）内锁定目标；",
                    "连线上只要有一块不可拆方块（铁块、黑曜石等）就仍按原版看不见。完全被围住的目标原版拿不到目标，",
                    "就不会启动含破坏寻路和拆除。false = 只用原版视线。只影响会拆僵尸，普通僵尸始终按原版。")
            .define("breakerSenseThroughWalls", true);

    public static final ModConfigSpec.DoubleValue BREAKABLE_MAX_HARDNESS = BUILDER
            .comment("会拆僵尸可以寻路 / 拆除的方块硬度上限（闭区间 [0, 该值]）。原版常见：泥土 0.5、石头 1.5、",
                    "木板 / 圆石 / 栅栏 2、木门 3、铁门 / 铁块 5、黑曜石 50。")
            .defineInRange("breakableMaxHardness", 3.0D, 0.0D, 50.0D);

    public static final ModConfigSpec.IntValue BREAK_TICKS_PER_HARDNESS = BUILDER
            .comment("会拆僵尸拆除一个方块的耗时 = 方块硬度 × 该值（tick）。80 时木门（硬度 3）= 240 tick = 12 秒，",
                    "与原版拆门耗时一致。")
            .defineInRange("breakTicksPerHardness", 80, 1, 1200);

    public static final ModConfigSpec.DoubleValue BREAK_PATH_COST_PER_BLOCK = BUILDER
            .comment("含破坏寻路：A* 里每拆一个方块要额外付出的“格”数代价（按节点加在 costMalus 上，与 26.3 的",
                    "g = g + 距离 + costMalus 一起生效；搜索预算 maxVisitedNodes 不变）。两格高的通道每个节点要拆脚 + 头两块。")
            .defineInRange("breakPathCostPerBlock", 2.0D, 0.0D, 64.0D);

    public static final ModConfigSpec.DoubleValue BREAK_PATH_COST_PER_HARDNESS = BUILDER
            .comment("含破坏寻路：每点方块硬度的额外代价（格）。与 breakPathCostPerBlock 一起决定“同预算下拆最薄的墙”：",
                    "泥土 0.5、石头 1.5、木板 / 圆石 2、木门 3。0 = 只按方块数量算。")
            .defineInRange("breakPathCostPerHardness", 2.0D, 0.0D, 64.0D);

    public static final ModConfigSpec.BooleanValue BREAK_LIGHT_SOURCES = BUILDER
            .comment("没事可做的僵尸（没有目标、也没有印象点可去）是否主动去拆附近的“光源”，让刷怪更多。",
                    "光源由方块标签 zombiesense:light_sources 决定（默认火把），只有“会拆”僵尸会做。",
                    "拆除仍尊重 mobGriefing 与保护类 mod。局内可用 /zombiesense lights 临时开关。")
            .define("breakLightSources", true);

    public static final ModConfigSpec.DoubleValue LIGHT_SOURCE_MAX_HARDNESS = BUILDER
            .comment("可拆光源的硬度上限（闭区间 [0, 该值]）。火把为 0。")
            .defineInRange("lightSourceMaxHardness", 3.0D, 0.0D, 50.0D);

    public static final ModConfigSpec.IntValue LIGHT_SCAN_RADIUS = BUILDER
            .comment("找光源时向四周扫多远（格，水平；竖直固定向下 2、向上 3）。越大越贵。")
            .defineInRange("lightSourceScanRadius", 6, 1, 16);

    public static final ModConfigSpec.IntValue LIGHT_SCAN_INTERVAL_TICKS = BUILDER
            .comment("多久扫一次光源（tick）；按实体 id 错开，不是所有僵尸同 tick 扫。")
            .defineInRange("lightSourceScanIntervalTicks", 20, 5, 200);

    public static final ModConfigSpec.BooleanValue STACK_PICKUP = BUILDER
            .comment("僵尸主手已经拿着方块物品时，地上的同类方块（同物品、同组件）继续并进主手那一组（最多到一组上限）。",
                    "原版只捡一次：主手不空就不会再捡同类方块。只影响方块物品，其它物品的拾取规则不变。")
            .define("stackPickup", true);

    public static final ModConfigSpec.BooleanValue BUILD_PATH = BUILDER
            .comment("会拆僵尸在追逐目标或走向印象点时，能否用主手里的方块搭路：横向搭桥（含跨水 / 岩浆）、45° 斜坡、",
                    "原地垂直向上搭柱。每搭一格消耗主手 1 个方块；没路可走或绕路更便宜时才搭。",
                    "放置尊重 mobGriefing 与保护类 mod。局内可用 /zombiesense build 临时开关。")
            .define("buildPath", true);

    public static final ModConfigSpec.DoubleValue BUILD_PATH_COST = BUILDER
            .comment("搭路寻路：A* 里每搭一格要额外付出的“格”数代价（与拆方块的破坏代价同一算法）。越大越倾向绕路，",
                    "0 = 只要能搭就走直线。")
            .defineInRange("buildPathCost", 4.0D, 0.0D, 64.0D);

    public static final ModConfigSpec.IntValue BUILD_PLACE_TICKS = BUILDER
            .comment("僵尸站定后到方块真正放下之间的时间（tick），6 = 0.3 秒，用来让挥臂动作看得见。垂直搭柱会再加一次起跳。")
            .defineInRange("buildPlaceTicks", 6, 1, 100);

    public static final ModConfigSpec.BooleanValue BREAK_DROPS = BUILDER
            .comment("会拆僵尸拆掉的方块（拆墙、拆光源一律相同）是否作为物品掉落。",
                    "局内可用 /zombiesense drops 临时开关。容器里的物品不受此项影响。")
            .define("breakDrops", true);

    public static final ModConfigSpec SPEC = BUILDER.build();

    private SenseConfig() {
    }
}
