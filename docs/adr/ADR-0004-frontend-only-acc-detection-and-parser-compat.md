# ADR-0004：纯前端 ACC 探测模式与新旧多格式解析器兼容策略

- **状态**：已采纳（2026-12-20）
- **决策者**：项目负责人（Kryxion）

## 背景

代码审计与 `VR-25/acc` 上游源码核对发现两大痛点：
1. **内置旧包适得其反**：原版 AccA 将 2021 年的 `acc_v2021.8.31` 打包在 `res/raw/acc_bundle` 中，安装脚本硬编码 `/data/data/mattecarra.accapp/files` 且不识别 KernelSU/APatch 的 BusyBox 路径。现代 Root 用户普遍通过 Magisk / KernelSU / APatch 管理器直接安装和维护官方 ACC 模块。
2. **输出格式跨代断裂**：
   - `v2021.08 ~ v2023.10`：`acc -i` 输出大写 `KEY=VALUE`（`CAPACITY=80`、`TEMP=320` 十分之一度、`CURRENT_NOW=1.23A`，含 `uevent` 的 `HEALTH` 等字段）；`print-config` 含 `max_temp_pause`。
   - `v2024.4.26-rc` 起：`acc -i` 改为小写 `key=value`。
   - `v2025.5.18-dev` 起：`acc -i` 改为小写空格分隔 `key value`（`level 80%`、`temp 32℃` 已除以 10 且带符号、不再输出 `HEALTH`）；`print-config` 删除 `max_temp_pause` 并改为 `resume_temp`，新增 `allow_idle_above_pcap`、`idle_apps`、`batt_status_override`、`off_mid` 等字段。
   - 原版 AccA 在 `Acc.kt` 中维护了 8 套 2019–2021 年的历史 Handler，其中 `v202107280` 强制用 `!!` 解析 `max_temp_pause`，在新版 ACC 上直接 NPE 崩溃。

## 决策

1. **纯前端模式（移除内置 ACC 安装包）**：
   - 删除 `res/raw/acc_bundle`、`res/raw/install` 及 App 内下载/解压刷入 ACC 的逻辑。
   - 启动时按探测链自动定位已安装的 ACC 可执行入口（如 `/dev/.vr25/acc/acc`、`/dev/.vr25/acc/acca`、`/data/adb/vr25/acc`、`which acc` 等，具体路径与 Root 适配见第 2 轮细化）。
   - 未检测到 ACC 时展示清晰的引导页面（说明如何通过 Root 管理器安装官方 `VR-25/acc` 并提供重新检测按钮）；检测到版本低于 `202108000` 时提示不支持并引导升级。
2. **分层格式自适应解析器（而非 8 套版本硬分叉）**：
   - 放弃 2019–2020 的 6 套远古 Handler。
   - 一等支持 **`v2023.10.x`** 与 **`v2024.4+ / v2025+`**，基础兼容 **`v2021.08 ~ v2023.09`**。
   - 解析器不再依赖脆性的“按 versionCode 猜输出格式 + `!!` 强解包”，而是采用 **特征自识别 + 能力矩阵（Capability）**：
     - **`BatteryInfoParser`**：逐行自适应解析 `KEY=VALUE`、`key=value`、`key value`（大小写无关），统一标准化字段别名（`capacity` / `level`、`temp` 的十分之一整数 vs 带 `℃` 浮点数、`current_now` / `voltage_now` / `power_now` 去单位并基于 `Locale.US` 安全解析），缺失字段一律优雅降级为 `null`（如 2025 版无 `health` 时隐藏或回退 Android `BatteryManager` 补充，绝不崩溃）。
     - **`AccConfigParser`**：宽容解析 `key=value`（去首尾引号），自动识别旧字段 `max_temp_pause` 与新字段 `resume_temp`，记录版本能力集（Capabilities），UI 仅展示当前 ACC 版本真实支持的配置项，未知字段原样保留不丢失。
   - 配套建设基于真实 `v2023.10.16` / `v2024.4.26-rc` / `v2025.5.18-dev` 输出快照的离线 JUnit 单元测试集。

## 理由

- 避免与各 Root 模块管理器争抢 `/data/adb/modules/acc` 控制权，消除 BusyBox 兼容和包体积膨胀问题。
- 特征自识别解析器天然抗未来 ACC 小版本微调（例如 VR-25 调整空格、单位或新增字段），从根源消灭 NPE 崩溃。

## 后果

- **正面**：包体积更小、无需维护跨 Root 安装脚本、一套干净的解析层同时通吃 2021–2025+ ACC，并支持完备的离线单元测试。
- **代价/约束**：用户需自行在 Magisk/KSU/APatch 中安装 ACC 模块（对 Root 目标用户已是常规操作）；不支持 2021.08 之前的远古 ACC 版本。

## 修订记录（2026-12-21 · 阶段 3B 真机实证演进）

1. **轻量入口 `acca` 优先与降级**：`AccLocator` 在命中 `acc` 后同步探测同目录轻量入口 `acca`；`daemonStatus` / `daemonStart` / `daemonStop` / `daemonRestart` 优先调用 `acca`（缺失时优雅回退 `acc`），同步配置写入保持走 `acc -s` 并升级为**差量 Patch**（仅下发变更字段，同值保存回退单字段保底走完事务与读回校验链）。
2. **独立超时 Shell 与 POSIX 子进程树精准回收**：`accd` 启停与单次充至（`acc -f` / `acca -D restart`）均走带超时的独立 Shell（非阻塞 `job.submit` + 超时按 `/proc/[0-9]*/stat` PPID 链精准回收本次命令子进程树），避免 `acc.lock` PID 失配导致 `release-lock.sh` 阻塞 `flock 0` 拖死全局共享 Shell；`stop` 额外兼容 ACC 官方退出码 `9`（`print_not_running`）。实时日志流（`acc -T` / `tail -F`）在切离、暂停或退后台时同样按流 PID 递归清理子进程树，零孤儿进程泄漏。
