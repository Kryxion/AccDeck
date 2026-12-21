# ADR-0015：移除 Room 与 KSP（改用 DataStore + JSON）及 config.txt 双落点备份策略

- **状态**：已采纳（2026-12-20，回应外部审查 #9、#10）
- **决策者**：项目负责人（Kryxion）

## 背景

1. **本地持久化评估（Room vs DataStore + JSON）**：
   - 在砍掉 DJS（`schedules_table`）和 Scripts（`scripts_table`）后，AccDeck 本地仅需存储 **Profiles 情景列表**（典型用户 2–15 条轻量结构）与基础用户偏好，不存在复杂 SQL 关系联表、大规模分页或全文检索需求；
   - 继续引入 Room 会强制引入 KSP 注解处理器插件、Schema 迁移维护以及多余的编译开销。
2. **ACC `config.txt` 备份落点评估（源码实证）**：
   - 外部审查建议将主备份放在 `/data/adb/vr25/acc-data/accdeck-backups/`，理由是卸载重装 AccDeck 不丢且 ACC 安装脚本只清理 `acc-data/backup`。
   - 经实查 `VR-25/acc` 源码：
     - [v2025.5.18-dev/install.sh](https://raw.githubusercontent.com/VR-25/acc/v2025.5.18-dev/install.sh) 第 160–163 行：升级覆盖安装时确实只执行 `rm -rf $data_dir/backup`，不动其他子目录；
     - **但是！** [v2025.5.18-dev/install/uninstall.sh](https://raw.githubusercontent.com/VR-25/acc/v2025.5.18-dev/install/uninstall.sh) 第 54 行与 [v2023.10.16/install/uninstall.sh](https://raw.githubusercontent.com/VR-25/acc/v2023.10.16/install/uninstall.sh) 第 65 行均执行：
       `[ "${1:-}" = install ] || rm -rf ... /data/adb/$domain/${id}-data`
       即**一旦用户卸载 ACC（或先卸载旧版 `v2023.10` 再刷入新版 `v2025+`），整个 `/data/adb/vr25/acc-data/` 目录会被彻底删除！** 若仅以 `acc-data` 为唯一主备份，用户重装 ACC 时会丢失全部历史备份；
     - 反之，若仅保存在 App 私有 `filesDir`，则用户卸载重装 AccDeck 时会丢失备份。

## 决策

### 1. 本地存储全面采用 Jetpack DataStore + `kotlinx-serialization-json`（彻底移除 Room 与 KSP）
- **用户偏好**：使用 `androidx.datastore:datastore-preferences`（单位、主题、Idle 阈值与稳态时长、开机兜底开关、当前选中 Profile ID）。
- **Profiles 情景存储（v0.2）**：使用强类型 **`DataStore<ProfilesStore>`** + 自定义 `kotlinx.serialization` `Serializer`（带 `schemaVersion = 1`、协程互斥安全、原子写替换与损坏回退处理器）；数据模型直接复用于 v1.1 的 SAF Profile JSON 导入/导出。
- 彻底移除 `androidx.room:*`、旧版 `app/schemas/` 与 `kapt`/KSP 依赖。

### 2. `config.txt` 备份采用「双落点（主 + 镜像）滚动保留 10 份」
- **主备份目录**：App 私有目录 `filesDir/config_backups/`（免 Root 快速读写、**卸载重装 ACC 模块绝不丢失**，滚动保留最近 10 份）。
- **次级镜像目录**：`/data/adb/vr25/acc-data/accdeck-backups/`（经 Root 同步镜像写入，**卸载重装 AccDeck 或覆盖升级 ACC 均不丢失**，滚动保留最近 10 份；若因 ACC 卸载被清空或写入失败不阻断主备份，仅记录告警）。
- **恢复与导出**：恢复列表合并展示两处备份（按时间戳去重）；另支持用户通过 SAF 手动导出单份 `config.txt` 至外部存储。

## 理由

- 去除 Room 后同步消除了全仓最后一个 KSP 依赖，极大简化工具链与构建速度；
- 双落点备份同时吸收了“重装 App 不丢”与“重装 ACC 不丢”两个真实场景，避免单点失效。

## 后果

- **正面**：零 KSP/kapt、编译更快、APK 更小、Profiles 天然 JSON 化、配置备份具备双保险容灾。
- **代价/约束**：不适合存储海量结构化日志或数万条历史曲线（若未来 v2.x 计划引入充放电历史采样图表，可届时再按需评估引入轻量 SQLite/Room）。

## 修订记录（2026-12-21 · 阶段 3B 实机演进）

1. **双落点滚动上限收紧为 5 份与单条删除**：结合真机交互精简需求，主备份目录与次级镜像目录默认滚动保留上限由 10 份收紧为 **5 份**（`ConfigBackupManager.DEFAULT_MAX_BACKUPS = 5`）；还原弹窗支持按条手动删除（同步清理主/镜像对应快照），并在列表条目中展示来源语义标签（手动备份 / 保存前备份 / 测试前备份 / 还原前快照）及单行省略文件名。
2. **偏好项扩展**：`PreferencesRepository` 补充持久化主题 ID、4 色自定义色板、首页模块显隐、温控关闭态原值缓存（默认 `ct=40°C / mt=45°C / rt=40°C / mtp=90s / st=65°C`）以及充电开关备注与排序。
