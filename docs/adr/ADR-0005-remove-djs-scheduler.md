# ADR-0005：MVP 彻底移除 DJS 定时任务模块

- **状态**：已采纳（2026-12-20）
- **决策者**：项目负责人（Kryxion）

## 背景

上游 AccA 集成了 VR-25 的另一独立模块 DJS（Daily Job Scheduler，内置于 `res/raw/djs_bundle`，版本 `2021.8.26`）以提供 Schedules 定时切换配置功能。只读代码审计发现：
1. **核心 UI Bug**：`ScheduleDialogExt.kt:79` 在弹窗初始化时捕获 `selectedItemId` 常量，导致用户切换“单次 / 开机执行”无效，只能创建循环任务。
2. **配置破坏与注入风险**：`DjsHandler.kt:36,40` 使用未转义的 `djsc --append '$line'` 与 `sed -i 's#...#$newLine#'`，配置中含特殊字符即损坏 DJS 配置文件。
3. **生态过时**：内置 2021 年 DJS 不适配 KernelSU/APatch BusyBox 路径；UI 缺少 DJS 守护状态与日志；且上游 `VR-25/acc` 新版已原生提供轻量的 `at HH:MM` 定时指令。

## 决策

- **MVP 彻底砍掉 DJS 模块**：
  - 移除 `res/raw/djs_bundle`、`djs/` 后端代码、`SchedulesFragment` / `ScheduleDialogExt` / `SchedulesViewModel`、底部导航 Schedules 页签、设置页 DJS 开关及 `schedules_table`。
- **后续替代路线（非 MVP）**：
  - 若未来版本有定时切换策略需求，优先评估接入新版 ACC 原生 `at HH:MM` 调度能力，或提供受控的自动化联动入口（如 Tasker / MacroDroid），不再重新引入独立 DJS 守护进程。

## 理由

- 聚焦 ACC 主战场，避免把大量精力消耗在修复一套停更且脆弱的副守护进程上；显著降低 MVP 复杂度与出错面。

## 后果

- **正面**：代码量、权限与 Root 兼容风险大幅缩减，底部导航更清爽，MVP 交付更聚焦。
- **代价/约束**：依赖旧版 AccA + DJS 定时任务的极少数用户无法直接迁移定时任务，需通过后续版本替代方案或外部自动化工具实现。
