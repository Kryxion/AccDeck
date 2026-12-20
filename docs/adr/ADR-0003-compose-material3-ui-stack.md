# ADR-0003：UI 层采用 Jetpack Compose + Material 3（克制的 Expressive 风格）

- **状态**：已采纳（2026-12-20）
- **决策者**：项目负责人（Kryxion）

## 背景

上游 AccA 的 UI 层基于 2021 年 XML Views（29 个布局、`material 1.4.0`），存在大量技术债：
- `build.gradle` 开启了 `dataBinding` 但全仓 0 个 `<layout>`；
- `ViewBinding` 与 `findViewById` 混用；
- 强依赖已停更或依赖 jcenter 的 UI 库（`com.afollestad.material-dialogs`、`com.dinuscxj:circleprogressbar`、`android-target-tooltip`）；
- 所有 `RecyclerView.Adapter` 均未用 `DiffUtil`，且 ViewModel 仍混用已废弃的 `ViewModelProviders` 与手动 `Job()` 协程管理。

同时，项目希望界面现代化：以 Material 3 为基础，选择性采用 Material 3 Expressive 的动效与排版强调，拒绝为了新而堆砌异形组件。

## 决策

1. **全面转向 Jetpack Compose + Material 3** 作为新 UI 层技术栈（配合 Navigation Compose、Lifecycle `StateFlow` / `collectAsStateWithLifecycle`），逐步或整页替换旧 XML Activity/Fragment。
2. **彻底移除过时第三方 UI 依赖**：不再保留 `material-dialogs`、`circleprogressbar`、`android-target-tooltip`、`circleimageview`、旧 Java `ColorPickerView`，改用 Material 3 原生组件与轻量的 Compose 自定义绘制。
3. **克制的 Material 3 Expressive 视觉原则**：
   - 采用清晰的大字号排版层级（核心电量/功率/状态数字强调）、Android 12+ 动态取色（低版本回落品牌种子色）、自然流畅的弹簧动效与卡片分组；
   - 保持实用工具的信息密度与操作直觉，**不堆砌花哨异形按钮或牺牲可读性的实验装饰**。

## 理由

- 本项目体量精简（原 UI 仅 29 个布局、无复杂地图/视频流/富文本编辑器），重写 UI 层的成本显著低于在旧 XML 债台上修补并硬凑 M3 Expressive。
- Compose 是 Android 官方唯一一等 UI 栈，Material 3 Compose 库对 M3 Expressive 动效、动态色、响应式布局与预览的支持远优于 XML MDC。
- 状态驱动 UI 天然契合 ACC 实时轮询状态与异步 Root 命令反馈，减少泄漏与视图复用错乱 Bug。

## 后果

- **正面**：一次性清理 5 年 UI 技术债与 jcenter UI 依赖；UI 状态一致性高；便于后续出高保真原型与组件化维护。
- **代价/约束**：需要升级至 Kotlin 2.x + Compose Compiler Gradle 插件；现有 XML 布局无法直接复用，仅复用业务语义与已验证的领域逻辑。
