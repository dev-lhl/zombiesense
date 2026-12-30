# 僵尸感知 · Zombie Sense

[![Minecraft 26.3](https://img.shields.io/badge/Minecraft-26.3-3C8527?logo=minecraft&logoColor=white)](#环境要求)
[![NeoForge 26.3.0.119](https://img.shields.io/badge/NeoForge-26.3.0.119-E0782A)](#环境要求)
[![Java 25](https://img.shields.io/badge/Java-25-ED8B00?logo=openjdk&logoColor=white)](#环境要求)
[![License MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)

**让僵尸成为一支会协作的队伍。**

Zombie Sense 是一个面向 **Minecraft 26.3 / NeoForge** 的玩法强化模组：它不靠堆数值，而是让僵尸共享目标、追丢后继续搜索、拆开挡路的方块，并用手里的方块搭桥前进。

> 当前版本：**5.0.0** · 适用于 Minecraft 26.3 与 NeoForge 26.3.0.119

## 特性

- **共享目标**：一只僵尸发现目标后，默认 35 格内的同群僵尸会立刻获得同一个目标；同一片强加载区块内的僵尸为一群，互不相邻的区域互不影响。
- **不会立刻遗忘**：普通目标失去视线后仍会保留约 10 秒；整群都丢失目标后，还会留下一枚位置固定的路径点，让附近僵尸继续搜寻约 50 秒。
- **能拆，也能搭**：会拆墙、拆光源；手里有正常方块的僵尸可以搭横桥、45° 斜坡和垂直搭柱。默认先走原版寻路，失败后才启用含破坏／搭建的重型搜索。
- **团队拆方块**：同一区块内、够得着的其他会拆僵尸会一起加深同一块方块的裂痕，而不是各拆各的。
- **双持与护甲**：主手拿工具和方块，副手可存方块用于搭路；会拆僵尸必定拾取。受管僵尸的手部只捡正常方块／工具，护甲仍按原版规则比较换装。
- **难度由你调**：【标准】【彻底疯狂】【自定义】三档预设；目标记忆、重型寻路冷却等常用数值可在配置页调整，更多参数在配置文件中。
- **按存档生效**：全局开关、本存档开关、受管僵尸类型（僵尸／尸壳／溺尸／僵尸村民）彼此独立；每张地图可以有自己的设置。

## 快速开始

1. 安装 **Minecraft 26.3** 与 **NeoForge 26.3.0.119**（使用 Java 25）。
2. 从 [Releases](https://github.com/dev-lhl/zombiesense/releases) 下载最新版 `zombiesense-5.0.0.jar`。
3. 将 jar 放入游戏实例的 `mods/` 目录（不要同时保留两个版本的 Zombie Sense）。
4. 启动游戏。在 **Mods → Zombie Sense → Config** 打开配置页；单人存档进入世界后调整的设置会随存档保存。
5. 联机时把同一个 jar 安装到服务端和客户端；专用服务器上的选项由服务端保存并同步给客户端。

> 升级前建议备份存档。5.0.0 与旧版 `0.4.x` 的配置键有变化，详见[开发与验收手册](docs/manual.zh-CN.md)。

## 环境要求

| 项目 | 要求 |
| --- | --- |
| Minecraft | Java Edition 26.3 |
| Mod 加载器 | NeoForge 26.3.0.119 |
| Java | 25 |
| 安装位置 | 客户端与服务端共用同一 jar |
| 许可证 | MIT |

## 配置与命令

- 配置页按存档保存设置；配置写入 `saves/<存档>/serverconfig/zombiesense-synced.toml`，全局开关与底层调校在 `config/zombiesense-local.toml`。
- 难度预设：标准（内置均衡方案）、彻底疯狂（新刷新的受管僵尸全会拆、全员披甲，且不生成小僵尸）、自定义。
- 调试命令以 `/zombiesense` 开头，需要 OP 权限等级 2；例如 `/zombiesense status`、`/zombiesense preset standard|insane|custom`、`/zombiesense restore`。完整列表与每一项含义见手册。

## 文档

- [开发与验收手册](docs/manual.zh-CN.md) — 完整机制、全部配置键、命令、逐项验收步骤与已知边界（原完整 README）。
- [僵尸行为表](docs/僵尸行为表.html) — 26.3 原版 Goal 与本模组插入的 Goal 对照。
- [变更记录](CHANGELOG.md) — 从 v0.4.5 到 5.0.0 的变更与验证记录。
- [问题反馈](https://github.com/dev-lhl/zombiesense/issues) — 欢迎附上复现步骤、`latest.log` 与相关配置。

## 从源码构建

需要 JDK 25。在仓库根目录运行：

```bash
./gradlew build
```

Windows 使用 `gradlew.bat build`。`build` 会同时运行 `policyTest` 纯策略自检，产物位于 `build/libs/zombiesense-5.0.0.jar`。更完整的构建与验证说明见手册第 5 节。

## 许可证

以 [MIT License](LICENSE) 发布，可自由使用、修改与分发，请保留版权与许可声明。

Zombie Sense 是非官方模组，与 Mojang Studios 或 Microsoft 无关。Minecraft 是 Mojang Studios 的商标。
