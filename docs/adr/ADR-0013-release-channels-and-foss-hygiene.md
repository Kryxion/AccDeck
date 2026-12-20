# ADR-0013：发布渠道规划（GitHub Releases 首发，FOSS 洁净铺路 IzzyOnDroid / F-Droid）

- **状态**：已采纳（2026-12-20）
- **决策者**：项目负责人（Kryxion）

## 背景

项目定位为开源通用版（GPL-3.0）。Root Android 社区主要通过 GitHub Releases（配合 Obtainium 自动跟踪更新）、IzzyOnDroid 仓库与官方 F-Droid 获取开源应用。官方 F-Droid 要求 100% 开源依赖且默认由 F-Droid 密钥重签（除非配置 Reproducible Builds），审核与构建容器接入周期较长；IzzyOnDroid 则直接分发开发者签名的 GitHub Release APK。

## 决策

1. **首发与主渠道**：以 **GitHub Releases** 作为 Alpha、公开 Beta 与 v1.0 正式版的主发布渠道（同步遵循规范语义化版本号与 Release Notes，天然支持 Obtainium 追踪）。
2. **第一天即保持 100% FOSS 合规**：
   - 严禁引入闭源 SDK（无 Google Play Services、Firebase、Crashlytics 或任何遥测库）；
   - 所有依赖限定在 Google Maven、Maven Central 与可追溯源码的开源仓库（如 `libsu` 所在 JitPack），清除所有 `jcenter()` 与不明二进制包；
   - 持续维护 `fastlane/metadata/android/` 元数据（中/英文简介、更新日志与截图）。
3. **v1.0 后的分步扩展**：
   - v1.0 稳定后优先申请接入 **IzzyOnDroid**（直接复用本项目签名，不产生签名分裂）；
   - 视社区需求再提交 **F-Droid 官方源**，并评估配置 Reproducible Builds 与 APK 签名块剥离（`dependenciesInfo { includeInApk = false }`），尽量避免 GitHub 与 F-Droid 双签名冲突。

## 理由

- 避免在产品尚处 Alpha/Beta 快速迭代期被 F-Droid 漫长审核拖慢节奏，同时从工程第一天保住 F-Droid/IzzyOnDroid 的准入资格，不留后期返工债务。

## 后果

- **正面**：发布敏捷、签名统一、兼容 Obtainium、随时具备进驻开源商店条件。
- **代价/约束**：选型依赖时需持续把关开源许可证与 Maven 来源洁净度，并在 Gradle 中关闭闭源 `dependenciesInfo` 签名块写入。
