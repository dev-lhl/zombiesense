# 变更记录

> 2026-12-30 起，原根目录 README 的完整说明迁至 [开发与验收手册](docs/manual.zh-CN.md)；历史条目中提到的“README 第 4 节”等均指该手册。

## v5.0.0 — 2026-12-30

首个正式版。功能与用户实际试玩的 `5.0.0-beta.9` 相同；本版更新版本号、面向玩家的首页 README 与发布文档。

### 发布内容

- **存档级配置与配置页**：基础 / 自定义两栏，标准 / 彻底疯狂 / 自定义三档预设，数字输入框与按存档保存（beta.1–beta.9）。
- **共享索敌**：相邻强加载区块连成群，同群僵尸共享目标；追丢后保留记忆，整群丢失后留下静态路径点（v0.4.9 起）。
- **重型拆／搭寻路**：原版优先，失败后含破坏 / 搭建的兜底；每区块冷却、顺位排队、团队拆方块（v0.4.5–v5.0.0-beta.1）。
- **双持与护甲**：主手工具 / 方块、副手方块；护甲槽按原版比较换装（beta.5）。
- **玩法选项**：受管僵尸类型、不生成小僵尸、必然披甲独立、可见 / 不可见记忆与调试命令。

### 验证

- 针对 5.0.0 重新执行 `policyTest build`：`PolicySelfTest: 463 checks passed`、`BUILD SUCCESSFUL`。
- 产物 `build/libs/zombiesense-5.0.0.jar`：154614 字节、80 条目，SHA256 `8FFB328E5C49C44EBF2B51B3D9B98AD8DE1097081A2C741B3E6FB1C940CFD569`。
- 与 beta.9 逐条目对比：68 个文件仅 `META-INF/neoforge.mods.toml` 的版本号不同，其余条目 SHA256 一致。
- 用户实际试玩：2026-12-30 用户反馈，在一段时间的实际试玩中 `5.0.0-beta.9` 符合预期、性能占用正常；当时实例内的 beta.9 与构建产物 SHA256 相同
  （`BFF53218AED3A9A4A062F317BBDF7047C14238F79D0286E84A007AAE0A63A137`）。5.0.0 与 beta.9 的功能代码相同，仅版本元数据与文档不同。
- README 改为面向玩家的简明首页；完整说明迁至 `docs/manual.zh-CN.md`。历史 beta 的验证记录保留在下方各节，第 4 节第 26–28 步仍作为逐项复核清单。

## v5.0.0-beta.9 — 2026-12-29

地狱岩按钮质感与原版石头按钮统一（用户两条意见：悬停应是一圈边框高亮而非整体发亮；要有左 / 上高光、右 / 下阴影的立体感）。

### 变更

- **`NetherrackButton` 边缘重画**：从客户端 jar 抽出 `widget/button.png` / `button_highlighted.png` / `button_disabled.png`
  逐像素分析（200×20 九宫格，边框 3px）：原版 = 外轮廓 1px（普通黑、悬停白）、高光上 1px + 左 1px、阴影下 2px + 右 1px、
  悬停内部仅提亮 5%、disabled 平面无斜面。地狱岩按钮照此几何重画：轮廓 `000000` / 悬停 `FFFFFF`；高光 `0xA0B44646`、
  阴影 `0x48000000`（按原版亮度比例从地狱岩平均色推导，半透明叠加保留纹理）；悬停叠 `0x0CFFFFFF`；选中压暗 `0x80000000` 无斜面。
  删除原来的“四周 1px 深红边 + 悬停整体叠 19% 白”。

### 验证

- 发布前重新执行 `policyTest` / `build`：`PolicySelfTest: 463 checks passed`、`BUILD SUCCESSFUL`；产物 154619 字节、80 条目。
- **用户实际试玩**：2026-12-30 用户反馈，在一段时间的实际试玩中本版符合预期、性能占用正常；当时实例中的 beta.9 与发布产物
  SHA256 相同（`BFF53218AED3A9A4A062F317BBDF7047C14238F79D0286E84A007AAE0A63A137`）。
- 用 Pillow 按同样几何与叠加色离线渲染地狱岩按钮三态，与原版九宫格贴图并排对比（非游戏内）；第 4 节第 28 步保留为逐项复核清单。

## v5.0.0-beta.8 — 2026-12-28

配置页小修（用户实测后的五条意见），只动客户端配置页与文案。

### 修复（beta.6 / beta.7 的启动、崩溃与渲染问题）

- **地狱岩按钮画成整张图集碎片、盖住列表顶部**（beta.7 用户截图复现）：beta.7 直接调
  `GuiGraphicsExtractor#blit(GpuTextureView, GpuSampler, …)` 塞方块图集的贴图视图并手动算 UV，实际渲染错误。
  beta.8 改走原版同款路径 `blitSprite(RenderPipelines.GUI_TEXTURED, sprite, x, y, 16, 16)`（按 `atlasLocation`
  从 `TextureManager` 取贴图），边缘不足 16px 的部分用 `enableScissor` 裁掉，不再手动裁 UV。
- **打开配置页即崩溃**（`IllegalArgumentException: Invalid atlas id: minecraft:textures/atlas/blocks.png`）：
  `NetherrackButton` 用了 `TextureAtlas.LOCATION_BLOCKS`（贴图路径）去 `AtlasManager.getAtlasOrThrow`，而它按图集 id
  （`AtlasIds.BLOCKS`，即 `atlases/blocks.json`）索引。改为 `AtlasIds.BLOCKS`；并把贴图绘制包进 `extractNetherrack`，
  图集 / 贴图拿不到时退回原版按钮外观，配置页不再可能因它崩溃。
- 上一版 beta.6 首包的 `neoforge.mods.toml` 解析失败（介绍里的 `\n`），见下文“模组介绍重写”。

### 变更

- **模组介绍重写**：`neoforge.mods.toml` 的 `description` 改为“在尊重原版僵尸能力的前提下，大幅强化僵尸的寻路与破坏行为”等三行短句。
  （首个 beta.6 包把换行写成 `\n`，`generateModMetadata` 会把它转成真实换行塞进单行字符串，导致 NeoForge 报
  “is not a valid mod file”；已改为 TOML 多行字符串 `"""…"""`，并用 nightconfig 3.9.0 解析验证。）
- **选中按钮的悬停光标**：选中的分类 / 预设按钮保持置灰，但悬停光标改为小手（新增 `HandCursorButton` 覆写 `handleCursor`；
  原版对“悬停且 inactive”会显示禁止符号）。
- **预设提示文本**：【标准】【彻底疯狂】一行一条、每条前带“●”；【自定义】只一句“使用‘自定义选项’里保存的配置”。
- **彻底疯狂按钮地狱岩贴图**：新增 `NetherrackButton`，从方块图集取 `block/netherrack` 16×16 平铺，悬停 / 选中用半透明叠加；文字改白色。
- **高级数值改数字输入框**：五个滑条换成 `NumberField`（`EditBox`，最多 4 位、只接受范围内的非负整数、失焦回写、远程只读）；
  行布局 `NumberRow`（名称 / 数字框 / 单位）。删除 `slider` / `addSliderRow` / `applyUnsavedChanges`。

### 验证

- `compileJava`、`build` 成功；`policyTest` **463 项检查通过**。
- 用 `javap` 核对了 26.3.0.119 的 `AtlasManager#getAtlasOrThrow`、`TextureAtlas#getSprite`、
  `GuiGraphicsExtractor#blit(GpuTextureView, GpuSampler, …)`（内部用 `RenderPipelines.GUI_TEXTURED`）以及
  `AbstractButton#extractWidgetRenderState` 对 `handleCursor` 的调用。
- 产物：`build/libs/zombiesense-5.0.0-beta.8.jar`（80 条目）。
- **尚未经游戏内复核**：地狱岩贴图的实际观感、数字框输入体验、光标与提示需按 README 第 4 节第 28 步验收。

## v5.0.0-beta.5 — 2026-12-28

修复 v5 双持的另一个回归：手部拾取白名单把护甲槽也一起挡掉，已披甲的受管僵尸不会捡 / 换下界合金护甲。

### 修复

- **护甲在扫描阶段就被过滤掉**：`Mob#aiStep` 的拾取循环要求 `wantsToPickUp` 为 true，而 `Mob.wantsToPickUp` 调
  `canHoldItem`；`MobMixin` 把 `canHoldItem` 整体替换成 `DualWield.isAllowedItem`（只认正常方块 / 工具），护甲永远返回 false。
  即使绕过扫描，`equipItemIfPossible` 还会再查一次 `canHoldItem`，护甲比较根本走不到。
- **手部白名单只管手**：`DualWield.restrictHolds` 对正常方块 / 工具放行不变，另对“能装进护甲槽且该生物装得上”的装备
  （`DualWield.isArmorForSlot`，按原版 `getEquipmentSlotForItem` + `isEquippableInSlot` 判定）放行，交给原版
  `equipItemIfPossible` 走护甲槽比较（护甲值 → 韧性 → 附魔数量 → 耐久 → 自定义名称）。
- **不让护甲退入空主手**：`MobMixin` 在 `equipItemIfPossible` 开头注入：受管僵尸的护甲槽装不下（当前护甲更好、绑定诅咒等）时
  直接返回空，不再走原版“护甲槽不行就试主手”的回退；本身属于手部白名单的混合装备（既是护甲槽装备又是工具 / 方块）不拦。

### 验证

- `compileJava`、`build` 成功；`policyTest` **463 项检查通过**（本次未新增纯策略检查：拾取 / 换装依赖 `Mob` 实例与注册表，未纳入纯逻辑自检）。
- 用 `javap` 核对了 26.3.0.119 的 `Mob#equipItemIfPossible(ServerLevel, ItemStack)`、`canReplaceCurrentItem` 等注入 / shadow 目标签名。
- 产物：`build/libs/zombiesense-5.0.0-beta.5.jar`。
- **尚未经游戏内复核**：需要用户按 README 第 4 节第 27 步在副本验证护甲换装与双持回归。

## v5.0.0-beta.4 — 2026-12-28

修复会拆僵尸在基岩通道里“挖一块就走、绕到村民附近再回来”的寻路问题（只改拆方块期间的导航保护，不改普通寻路规则）。

### 修复

- **接手拆方块时路径被原版追击 Goal 清掉**：`BreakBlocksGoal` 与 `ZombieAttackGoal`（`MeleeAttackGoal`）共用 MOVE + LOOK，
  前者接手时 `GoalSelector` 会先停止后者，而 `MeleeAttackGoal.stop()` 会调用 `navigation.stop()`，把刚拿到的含拆路径清空。
  新增 `MeleeAttackGoalMixin`：仅在 `BreakBlocksGoal` 正在拆时跳过这次 `navigation.stop()`；拆完 `createPath` 会直接沿用
  同目标、未走完的旧路径。
- **拆到一半被导航“卡住检测”清掉**：木头默认拆 160 tick，而 `PathNavigation` 约 100 tick 无位移就判卡住并清路径，
  同节点超时也会清。新增 `PathNavigationMixin`：拆方块期间刷新卡住 / 节点超时计时，拆完恢复原版判定。
- **路径丢失后的表现**：普通 A* 只能给出到“离目标最近的可达点”的部分路径；测试里的基岩通道很短，尽头外侧比入口沿隧道
  更接近村民，于是僵尸先绕到尽头外侧，等重型兜底重新给出含拆路径后再回入口继续挖。保住原路径后不再每拆一块就重寻路。

### 验证

- `compileJava`、`build` 成功；`policyTest` **463 项检查通过**（未改纯策略部分）。
- 产物：`build/libs/zombiesense-5.0.0-beta.4.jar`。
- **尚未经游戏内复核**：已对照 26.3 的 `MeleeAttackGoal` / `PathNavigation` 源码，并按测试存档的通道结构核对；需要用户按
  README 第 26 步在副本复测。

## v5.0.0-beta.3 — 2026-12-28

修复 beta.2 配置页在游戏内暴露的两处 UI 问题（只改客户端配置页与侧栏宽度，服务端逻辑未动）。

### 修复

- **按钮名称念两遍**（“僵尸： 僵尸： 开”“寻路含破坏： 寻路含破坏： 开”）：26.3 的 `CycleButton` 默认
  `DisplayState.NAME_AND_VALUE` 会把名称与 `toString` 的返回值拼成“名称：值”，而 beta.2 的 `toString` 里又调用了
  `Options.genericValueLabel(caption, …)`。现改为只返回“值”（`开 / 关 / 启用 / 禁用`），与原生 `BOOLEAN_TO_STRING` 一致。
  滑条不变（`OptionInstanceSliderButton` 不走 `CycleButton`，仍自带名称）。
- **右列按钮被裁**：右列实际压在滚动条下面。基类把滚动条画在 `getRowRight() + scrollbarWidth() + 2`（宽 6），
  beta.2 的 `placeWidgets()` 从 `rowLeft + 10` 起排却按整行宽算列宽，右列超出 `getRowRight()` 10px。
  现按“行宽去掉两侧留白”的可用宽度算列宽，并让 `getRowWidth()` 扣除滚动条与间隔（`SCROLLBAR_RESERVE = 8`）。
- **侧栏收窄**：`SIDEBAR_WIDTH` 140 → 100、`SIDEBAR_GAP` 12 → 10，给右侧列表让出空间；GUI 缩放 4 下两列按钮由 139 变宽到 145。

### 验证

- `compileJava`、`build` 成功；`policyTest` **463 项检查通过**（与 beta.2 相同，本次未改服务端逻辑）。
- 产物：`build/libs/zombiesense-5.0.0-beta.3.jar`。
- **尚未经游戏内复核**：beta.2 已由用户截图实测；beta.3 的两处修复只经对照 26.3 源码与坐标推算。

## v5.0.0-beta.2 — 2026-12-28

按用户提议 5 重做配置页并新增难度预设。

### 配置页（客户端）

- 去掉顶部大标题；左上角为侧栏标题“僵尸感知 配置”，下方“基础选项 / 自定义选项”两个固定不滚动的分类按钮（选中的置灰）。
- 右侧参考原版视频设置：一行两个按钮、滚轮上下滑动、小标题居中带下划线。
- 修复 beta.1 的侧栏遮挡：不再使用 `OptionsList`（行以屏幕中心定位）并覆盖 `repositionElements`，
  改为自绘定位的 `ContainerObjectSelectionList`，列表摆到侧栏右侧。
- 按钮文案改为“名称：状态”（“僵尸：开”“寻路含破坏：关”），不再另加左侧标签；“全局状态：启用 / 禁用”“当前世界：启用 / 禁用”占一行。
- 基础选项：启用选项（全局状态 / 当前世界）+ 难度预设（三选一互斥，选中的“被按掉”，【彻底疯狂】红字）。
- 自定义选项：对哪些僵尸生效（2×2）、寻路含破坏 / 含搭建、僵尸必然披甲 / 不生成小僵尸、高级数值五个滑条。
  原来的“彻底疯狂”开关不再出现在配置页（命令仍可用）。

### 难度预设（服务端）

- 新增存档级键 `difficultyPreset`（`STANDARD` / `INSANE` / `CUSTOM`，默认 `CUSTOM`）与纯枚举 `DifficultyPreset`。
  - 【标准】四种僵尸全部生效；寻路含搭建、含破坏。
  - 【彻底疯狂】四种僵尸全部生效；搭建、破坏开；新刷新的全都会拆、全都披甲；不生成小僵尸。
  - 预设没点名的项一律按 mod 默认值；自定义值原样保留。
- `WorldConfig` 新增 `effective*()` 生效值入口；服务端所有读取（`BreakerZombies`、`HordeZombies`、`HeavyPathScheduler`、
  `PathFallback`、`SenseManager`、`TargetGoalMixin`、`ZombieSenseEvents`、`SenseCommands`）改走生效值。
- 预设生效时，自定义选项照常可改，改的是自定义值，切回【自定义】后生效。
- 命令：新增 `/zombiesense preset standard|insane|custom`；`/zombiesense status` 显示预设与生效值；
  改自定义值的命令在预设生效时提示“切回 custom 后才生效”；`/zombiesense restore` 把预设还原为“自定义”。

### 验证

- `compileJava`、`build` 成功；`policyTest` **463 项检查通过**（新增预设内容 / 解析回退 12 项）。
- 产物：`build/libs/zombiesense-5.0.0-beta.2.jar`。
- **尚未启动游戏，也尚未经过用户游戏内验证**；配置页布局只经对照 26.3 源码的离线检查，请按 README 第 4 节第 26 步核对。

## v5.0.0-beta.1 — 2026-12-28

### 配置与门控

- 新增存档级配置（`ModConfig.Type.SYNCED`，`saves/<存档>/serverconfig/zombiesense-synced.toml`）：
  `worldEnabled`、`insane`、`breakPath`、`buildPath`、`alwaysArmored`、`noBabies`、`affectedZombies`、
  `unseenMemoryTicks`、`heavyPathChunkCooldownTicks`、`heavyPathSuccessCooldownTicks`、`heavyPathHealthWeight`、
  `heavyPathArmorWeight`。每张地图可以不同，并自动同步到客户端。
- 三层门控：全局开关 `enabled`（LOCAL）→ 本存档 `worldEnabled` → “对哪些僵尸生效” `affectedZombies`
  （默认僵尸 / 尸壳 / 溺尸 / 僵尸村民；僵尸猪灵仍默认不纳入）。
- LOCAL 配置删除 `forceAllBreakers`、`breakBlocks`、`buildPath`、`heavyPathSearchesPerTick`、
  `heavyPathMinStartIntervalTicks`；旧文件里的这些键由 NeoForge 自动清理，`insane` 改为在存档里重新打开。
- “僵尸必然披甲”从 `insane` 拆分为独立的 `alwaysArmored`；“寻路含破坏”关闭时拆光源一并关闭。
- “看不见仍索敌时长”改为存档级可调（默认仍 200 tick），局内改值后刷新到已有 `TargetGoal` 上；
  原版受击反击显式设置的 300 tick 不动。

### 配置页（客户端）

- 新增 `ZombieSenseConfigScreen`（原版 `OptionsSubScreen` + `OptionsList` + `OptionInstance`，不依赖第三方界面库），
  通过 `IConfigScreenFactory` 挂到模组列表的“配置”按钮。
- 主页只有“全局开关”；进入存档后左侧“局内选项 / 高级选项”两个分类，右侧分组选项与滑条；
  “对哪些僵尸生效”为 4 个按钮。
- 页脚“还原默认配置 / 关闭 / 保存并关闭”：还原只还原本存档局内选项、不动全局开关；关闭丢弃改动；保存把
  LOCAL 与 SYNCED 两份配置写盘。连接专用服务器时只读并提示需在服务端修改，页脚只有“关闭”。
- 新增 `assets/zombiesense/lang/zh_cn.json` 与 `en_us.json`。

### 重型寻路分配（取代 v4 的每维度每 tick 额度）

- 新增 `HeavyPathScheduler`：每维度每区块一个槽位，启动后冷却 `heavyPathChunkCooldownTicks`（默认 10 tick）；
  空闲时先到先得，冷却期内的申请排队，冷却结束按顺位挑一只发“票据”并让它重新寻路。
- 顺位：又能拆又能搭 > 只能拆 > 只能搭；同顺位按血量 / 护甲权重评分（`HeavyPathOrder`，纯计算）；
  再相同先申请先得。排队 200 tick 未轮到作废；票据 100 tick 未兑现作废。
- 手里有正常方块的受管僵尸即使不会拆，也能申请只有搭建预算的重型寻路；`WalkNodeEvaluatorMixin` /
  `BreakPathfinding` / `BuildPathfinding` 的会话携带本次能力（只拆的会话不改判可拆方块）。
- 成功后的“每僵尸基础时间”改由 `heavyPathSuccessCooldownTicks` 控制（默认 20 tick）；失败固定 200 tick 冷却不变。
- 删除 `PerTickQuota.java`；`RetryBackoff.heavySuccessDelay` 改为接受配置值。
- `/zombiesense pathstats` 追加区块分配与票据统计。

### 双持

- 新增 `DualWield`：受管僵尸只捡“正常方块”（`BlockItem`，非 `FallingBlock`、非方块实体，且复用原版刷怪的
  `isCollisionShapeFullBlock()` 判定）与“工具”（带 `tool` / `weapon` 组件），杂物一律不捡。
- 主手 / 副手都可存方块，副手只存正常方块；原版捡完后剩余的正常方块并进副手（同类合并到一组上限）。
  主手方块 + 地上工具时先把主手方块挪到副手，再让原版把工具装进主手。
- `StackPickup` 改为双手同类合并；`BuildPathfinding` 新增 `HeldBlock(block, slot)`（副手优先、主手其次）；
  `BuildPathGoal` 按槽位取方块、消耗并挥对应手。

### 团队拆方块

- 新增 `TeamBreaking`：一只会拆僵尸认定方块后，同一区块内、1.5 格内够得着的其他会拆僵尸也来加速
  （每多一个帮手进度每 tick 多走一格；帮手挥臂、出敲击声，不负责最终拆除）；普通僵尸不参与。

### 其他

- 新增“不生成小僵尸” `noBabies`：新刷新的小僵尸一律成年（小僵尸骑士会从鸡上下来）；区块加载的不算。
- `Zombie` 之外仍只处理 `zombiesense` 的受管类型列表；`Drowned` 重写 `populateDefaultEquipmentSlots` 且不调 super，
  因此“必然披甲”对溺尸无效（原版行为）。
- 命令：新增 `/zombiesense break|babies|armor` 与 `/zombiesense restore`；`build` / `insane` 改为写存档配置并保存；
  `status` 更新为存档级项目并显示冷却中的区块与排队数。
- 版本号 `5.0.0-beta.1`；`neoforge.mods.toml` 描述改为精简占位（`displayURL` / `issueTrackerURL` 留空，待用户提供）。
- 新增开发期文档 `docs/僵尸行为表.html`（按优先级列出 26.3 原版 Goal 与本 mod 插入的 Goal，mod 行高亮）。

### 验证

- `compileJava`、`build` 成功；`policyTest` 的 **451 项检查通过**（重型寻路顺位 / 评分 / 能力枚举、退避、距离阈值与路径点寿命）。
- 产物：`build/libs/zombiesense-5.0.0-beta.1.jar`；已核对 jar 内 `neoforge.mods.toml` 版本 / 许可证、
  语言文件、配置页与新增类。
- **尚未启动游戏，也尚未经过用户游戏内验证**；请按 README 第 4 节第 26 步在副本存档逐项核对。

## v0.4.9 — 2026-12-27

### 目标记忆与路径点

- 本 mod 所管僵尸的普通 `TargetGoal` 构造时把 `unseenMemoryTicks` 延长为 200 tick（约 10 秒）；
  原版受击反击显式设置的 300 tick 保留。mod 直接共享、没有原版 Goal 计时的目标由 mod 按刷新周期检查视线并清空，
  避免它们永远不进入脱锁状态。
- 路径点删除活跃／不活跃两段状态和 5 次实时刷新，改为群共享的固定位置路径点：整群都已无人索敌该目标后创建，
  默认保留 1000 tick（50 秒），同群后续丢失不续期；本群任意成员重新索敌、目标死亡或移除时删除。
- 路径点改为按群删除，不再让一个群重新索敌时清掉别群仍在使用的记忆。
- 新增 `pathpointLifetimeTicks=1000`；删除 `lostRefreshes`、`inactiveLifetimeTicks`。旧配置键不再生效，其他值不改写。

### 玩家距离分档

- 35 格内才允许会拆僵尸在卡住后启用重型拆／搭兜底；超过 35 格只走原版寻路，并停止拆除／搭建推进。
- 超过 70 格不再接受或保持玩家目标，群内共享也不会赋给该僵尸；玩家走远后在下一 tick 清掉目标，
  该僵尸也不会走向仍指向这个玩家的路径点。整群都在 70 格外时不创建该玩家路径点。
- 玩家与僵尸距离使用 3D 坐标；35 和 70 两个边界都包含在允许侧。直接索敌的 `follow_range` 仍是原版 35 格。

### 命令

- `/zombiesense breakers` 更名为 `/zombiesense insane`，覆盖新刷新僵尸的会拆、必定披甲、必然拾取和玩家范围拾取；
  旧命令名不再注册。配置键仍保留为 `forceAllBreakers`，既有配置继续有效。

### 验证

- `gradlew.bat build` 成功；纯策略自检 `policyTest` 的 451 项检查通过。
- **尚未启动游戏验证 v0.4.9**；整群丢失时机、共享目标的抽样计时、35／70 格分档和新的 `insane` 命令需按 README 第 4 节第 25 步在副本核对。

## v0.4.8 — 2026-12-26

### 调整固定失败冷却

- 重型兜底失败后的固定基础等待由 100 tick 调整为 200 tick（10 自然秒）；仍叠加 0–15 tick 稳定抖动，
  实际间隔为 200–215 tick。
- 成功冷却、印象点寻路失败退避、启动间隔和原版寻路不变。

### 验证

- `gradlew.bat build` 成功；纯策略自检 `policyTest` 的 443 项检查通过。
- **尚未启动游戏验证 v0.4.8**。

## v0.4.7 — 2026-12-26

### 固定失败冷却

- 重型兜底失败后的等待由逐次增长的 `200 → 400 → … → 6000` tick 改为固定 `100` tick（5 秒），
  不再随失败次数增长；每次仍叠加 0–15 tick 的稳定抖动，实际等待为 100–115 tick。
- 成功后的 20 tick 冷却、印象点寻路的指数失败退避、每维度每 2 tick 的启动间隔和原版寻路均不变。

### 验证

- `gradlew.bat build` 成功；纯策略自检 `policyTest` 的 443 项检查通过。
- **尚未启动游戏验证 v0.4.7**。

## v0.4.6 — 2026-12-26

### 重型寻路限流

- 新增 `heavyPathMinStartIntervalTicks`（默认 `2`），与 `heavyPathSearchesPerTick=1` 配合：每个维度最多
  每 2 tick 启动一次重型兜底，启动上限从最多 20 次/秒降到 10 次/秒；设为 `1` 可恢复旧的每 tick 额度。
- 重型兜底连续失败后的退避从 `40 → 80 → … → 1200` tick 调整为 `200 → 400 → … → 6000` tick，即各失败
  档位与封顶均为原来的 5 倍；抖动仍为 0–15 tick，成功冷却仍为 20 tick。
- 不改视野判定、原版寻路次数、印象点寻路退避或成功冷却，也不保证卡顿一定缓解。
- 已有配置文件不会被改写；首次运行 v0.4.6 会补上 `heavyPathMinStartIntervalTicks = 2`。

### 验证

- `gradlew.bat build` 成功；纯策略自检 `policyTest` 的 442 项检查通过。
- **尚未启动游戏验证 v0.4.6**；启动额度与退避在真实存档中的效果仍需按 README 第 4 节第 24 步在副本核对。

## v0.4.5 — 2026-12-25

首个纳入 Git/GitHub 版本管理、可与源码标签对应的版本。此前的版本没有完整的源码历史，不能把本提交当作它们的
可重建源码。

### 寻路与性能

- 默认共享目标半径、朝印象点寻路长度回到 35 格，`sharedPathLength` 默认 0；新策略不再为所有 breaker 调大原版
  `requiredPathLength`。已有配置文件不会被自动改写。
- 普通追击先完整走原版寻路。只有 breaker 追目标／寻印象、原版连续失败或不完整且实际位移不到 0.75 格时，才启动
  带拆／搭规则的局部兜底。
- 兜底搜索受独立长度（默认 35）、访问节点上限（默认 560，且不超过本次原版请求）和每维度每 tick 启动额度
  （默认 1）约束；失败按 40 → 80 → … → 1200 tick 退避并抖动，成功后也冷却一段时间。
- 只有兜底路线到达目标、或比原版部分路径更接近目标时才替换原版结果。拆墙、搭桥的安全事件、代价与 Goal 沿用旧实现。
- 朝印象点寻路按真实靠近至少 0.25 格判断进展，不再因 `moveTo` 接受部分路径就清零失败；Goal 重新开始时清空旧印象
  留下的失败计数。
- 总开关 `enabled=false` 现在同时停用已有拆／搭／拆光源／寻印象任务，并阻止自定义索敌、披甲、拾取范围与堆叠接管。

### 配置与调试

- 新增 `vanillaFirstPathfinding`（默认 `true`）、`heavyPathMaxLength`、`heavyPathMaxVisitedNodes`、
  `heavyPathSearchesPerTick`。
- 新增 `/zombiesense pathstats` 与 `/zombiesense pathstats reset`；统计兜底请求、启动、额度延后、退避、结果与耗时。

### 验证

- `gradlew.bat clean build` 成功；纯策略自检 `policyTest` 的 430 项检查通过。
- 已对照 26.3 `PathFinder` / `PathNavigation` / `Path` 源码核对搜索返回点、缓存短路、节点上限和 `canReach`。
- **未启动游戏，尚未经过游戏内验证。** TPS、拆墙／搭桥通过率、额度和退避的最终取值仍需用户按 README 第 4 节
  在存档副本中验证。

### 旧版本归档

- v0.4.3 的 jar 有独立归档与 SHA-256，见 [legacy-artifacts](legacy-artifacts/README.md)；没有对应的源码提交。
- 0.1.1–0.4.2 的完整产物当前不可恢复，未补造历史。
