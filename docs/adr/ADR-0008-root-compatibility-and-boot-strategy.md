# ADR-0008：通用 Root 方案兼容、Root Shell 防注入规范与开机自启策略

- **状态**：已采纳并修订（2026-12-20，回应外部审查 #5）
- **决策者**：项目负责人（Kryxion）

## 背景

Android Root 生态已演进为 Magisk、KernelSU（含 Next / SukiSU 等分支）、APatch 与 FolkPatch（`LyraVoid/FolkPatch`，支持 APM `/data/adb/modules` 与标准 `su`）并存。上游 AccA 存在 `libsu 3.0.2` 过时、缺少 `FLAG_MOUNT_MASTER`、关闭全局 Shell、裸命令混用以及 `AccBootReceiver` 未注册等问题。
同时，面向 Root Shell 拼接用户输入（如充电开关路径、组合开关三元组、`apply_on_boot`、`apply_on_plug`、`batt_status_override` 等）若无严格校验与转义，极易引发 **Root 级命令注入** 或损坏 `config.txt`（上游 `DjsHandler` 即存在此类缺陷）。

## 决策

1. **Root 抽象层与多方案兼容**：
   - 升级至 **`libsu 6.0.0`**，在 `Shell.Builder` 启用 `FLAG_MOUNT_MASTER`；严禁任何界面关闭全局共享 Shell（实时日志使用独立受控 Shell 实例并在页面销毁时仅关闭该独立实例）。
   - 不绑定特定 Root 品牌路径；当未获得 Root 授权时，引导页明确提示：“若使用 KernelSU / APatch / FolkPatch，请在对应管理器中手动为 AccDeck 开启超级用户权限后重试”。
   - 统一由 `AccLocator` 按顺序探测 ACC 可执行入口（`/dev/.vr25/acc/acc` → `/data/adb/vr25/acc/acc.sh` → `command -v acc`），不写死旧包名路径或裸命令。
2. **Root Shell 命令注入防护硬规范（所有 Root 调用强制执行）**：
   - **构造命令前严格白名单校验（`AccInputValidator`）**：
     - 控制节点路径（开关/`apply_on_boot`/`apply_on_plug`）：仅匹配 `^[A-Za-z0-9_./-]+$`，显式拒绝 `..` 路径穿越、首尾空白、换行/控制字符及所有 shell 元字符（`` ; | & $ ` ( ) < > \ " ' ``）；
     - 开关 ON/OFF 值与节点值：仅匹配 `^[A-Za-z0-9_.:+-]+$`（兼容 `0`/`1`/`enable`/`disable`/`3600mV` 及 `::` 语法）；
     - 数值参数（容量/温度/电流/电压/单次充电上限）：严格通过强类型 `Int` 范围校验后格式化；
     - `apply_on_boot` / `apply_on_plug`：按 `<path>::<val>[::<default>]` 结构化拆解后逐段通过白名单校验，禁止自由粘贴任意 shell 语句；
     - `batt_status_override`：MVP UI **仅允许白名单枚举**（空 / `Idle` / `Discharging`），**不开放自由 shell 表达式输入框**，直接关闭任意代码执行入口；
     - Profile 名称与备注仅存于本地 DataStore JSON，**绝不拼入任何 Root Shell 命令**。
   - **参数层统一安全转义（`ShellEscaper`）**：
     - 所有传入 Shell 的参数必须经过统一 POSIX 单引号转义（`'` 替换为 `'\''`），并拒绝包含 `\u0000` / `\n` / `\r` 的任何输入；
     - 严禁在业务代码或 ViewModel 中散落手拼 `su` 命令字符串，所有命令须经 `AccCommandBuilder` 集中构造与审计。
   - **测试门禁**：阶段 2 必须包含专门的防注入单元测试集（覆盖 `; rm -rf`、`$(id)`、反引号、管道、换行符、单双引号、`../` 路径穿越）。
3. **开机自启策略**：
   - **默认依赖 ACC 模块自身 `service.sh` 开机自启**，避免与模块竞态或要求用户在国产 ROM 折腾应用自启白名单；
   - 设置页提供**默认关闭**的“开机兜底检测 `accd`”开关（正确注册 `BOOT_COMPLETED` 接收器，仅在 `accd` 未运行时才拉起），照顾非模块方式安装 ACC 的少数场景。

## 理由

- 标准 `su` + `AccLocator` 天然覆盖全部主流及新兴 Root 方案；
- 将输入白名单与统一 POSIX 转义前置为架构级硬约束，从根源消灭 Root Shell 注入风险。

## 后果

- **正面**：跨 Root 方案兼容面广、Root 调用攻击面最小化且可单测验证、开机行为干净无竞态。
- **代价/约束**：极少数希望在 `batt_status_override` 或 `run_cmd_on_pause` 中写复杂自定义 Shell 脚本的极客用户需继续在终端编辑 `config.txt`（AccDeck 读取配置时会原样只读保留未知/脚本型字段而不破坏它们）。
