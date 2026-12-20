# ADR-0006：Android SDK 版本（minSdk 26 / targetSdk 36）与自洽工具链锁定矩阵

- **状态**：已采纳并修订（2026-12-20，回应外部审查 #1、#2）
- **决策者**：项目负责人（Kryxion）

## 背景

上游 AccA 停留在 `minSdk 16`、`compileSdk/targetSdk 31`、Gradle `7.1.1`、AGP `7.0.3`、Kotlin `1.5.31` 与 `kapt`。
初稿方案曾将 AGP 8 线末版误记为 `8.12.x` 且搭配 Kotlin `2.2.x` + KSP，且对 `compileSdk/targetSdk` 写得含糊（“35，可至 36”）。经核对官方兼容性矩阵：
- AGP 8 线最终稳定版为 **`8.13.2`**（默认配 Gradle **`8.13`**，内置 R8 `8.13.19` 原生支持 Kotlin `2.3.x`，最高支持 API **`36.1`**）；
- 当前最新主线已进入 AGP `9.5.x`（强制 Gradle `9.6.0` + built-in Kotlin 构建范式切换），阶段 1 直接跨步至 AGP 9 会叠加过多构建迁移变量；
- Android 16（API `36`）的行为变更主要包括强制 Edge-to-Edge（禁用 `windowOptOutEdgeToEdgeEnforcement`）、默认开启预测性返回与大屏尺寸自适应。

## 决策

1. **明确锁定 SDK 版本（不再含糊区间）**：
   - **`minSdk = 26`**（Android 8.0 Oreo）：淘汰 MultiDex、`legacy-support-v4` 与低版本兼容分支，同时覆盖现役绝大多数 Root 设备（含小米 10 Ultra 各类 Android 10–16 ROM）。
   - **`compileSdk = 36`、`targetSdk = 36`**（Android 16）：尽管首发渠道（GitHub Releases / IzzyOnDroid / F-Droid）不受 Google Play 2026-08-31 的 API 36 硬期限限制，但本项目是全新 Jetpack Compose + Material 3 界面，天生适配 Edge-to-Edge（`enableEdgeToEdge()` + `Scaffold` Insets）、`OnBackPressedDispatcher` 预测性返回与响应式大屏布局；一步锁定 API 36 可避免 2026–2027 二次行为迁移，也消除 Android 16 设备上的“旧版目标 SDK”警告。
2. **锁定自洽的阶段 1 构建工具链矩阵**：
   - **JDK**：`17+`（`jvmTarget = 17`；本机 JDK 21，阶段 1 实测确认）
   - **Gradle Wrapper**：**`8.13`**（AGP 8.13.2 官方默认；兼容 `8.14.x`）
   - **Android Gradle Plugin**：**`8.13.2`**（AGP 8 最终稳定版；**AGP 9.x 列为后续独立升级项**，不在阶段 1 一步跨越）
   - **Kotlin Gradle Plugin**：**`2.3.20`**（配套官方编译器插件 `org.jetbrains.kotlin.plugin.compose` 与 `org.jetbrains.kotlin.plugin.serialization`）
   - **注解处理器**：结合 [ADR-0015](ADR-0015-datastore-json-storage-and-dual-config-backup.md) 放弃 Room 后，**全项目零 `kapt`、零 KSP**（若未来确需引入 KSP，AGP `8.13.2` + Kotlin `2.3.20` 亦与独立版本号 KSP `2.3.15+` 完全兼容）
   - **Jetpack Compose BOM**：阶段 1 锁定当时最新稳定版，不引入 alpha
   - **Root 库**：`com.github.topjohnwu.libsu:core:6.0.0`

## 理由

- 工具链每一项均经过官方兼容矩阵交叉核对，无隐式版本冲突；
- 剥离 Room/KSP 后构建链路极简，编译速度快且无插件锁步包袱；
- 明确锁定 `compileSdk = targetSdk = 36`，配合全新 Compose UI 一次性对齐最新平台规范。

## 后果

- **正面**：构建矩阵完全自洽可复现、一步适配 Android 16 现役设备、告别 `kapt`/KSP 兼容债。
- **代价/约束**：不再支持 Android 7.1 及更早设备；阶段 3 UI 开发时必须原生正确处理系统栏 Insets（Edge-to-Edge）与导航返回拦截，不得依赖已失效的 opt-out 开关。
