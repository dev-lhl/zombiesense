# 旧版本构建归档

这里只保存 **v0.4.5 之前、没有找到对应源码快照** 的构建产物，供回滚与核对，不代表当前源码。

## v0.4.3

- 文件：`v0.4.3/zombiesense-0.4.3.jar`
- SHA-256：`b2950eee9d93f85dfe88a2addb29020546c5cde333864b33db96a4aad05b8b46`
- 来源：2026-12-25 本机已有的 `build/libs/zombiesense-0.4.3.jar`，在 v0.4.5 首次建立版本提交前归档。
- 边界：**没有对应的、可核对的 v0.4.3 源码提交或标签**。这个 jar 不能由本仓库当前源码复现，也不应用于声称
  v0.4.5 的算法改动已经包含在 v0.4.3 中。
- v0.4.3 的说明可参见项目 [开发与验收手册](../docs/manual.zh-CN.md) 中保留的历史章节（1.11 等）。按 2026-12-25 的记录，它尚未完成
  游戏内验证。

校验命令（在 PowerShell 中）：

```powershell
Get-FileHash .\v0.4.3\zombiesense-0.4.3.jar -Algorithm SHA256
Get-Content .\v0.4.3\SHA256SUMS.txt
```

0.1.1–0.4.2 的 jar 曾在构建目录出现，但在首次整理版本前已被 `clean` 清除；当前工作区与 Gradle 缓存里没有找到
这些 jar 的完整副本，因此没有在这里伪造或补写它们的版本历史。从 v0.4.5 起，源码提交、标签与 GitHub Release 一一对应。
