# 变更记录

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
