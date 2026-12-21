# AccDeck

<p align="center">
  <img src="fastlane/metadata/android/zh-CN/images/icon.png" alt="AccDeck Icon" width="96" />
</p>

> **Unofficial Fork Statement / 非官方分支声明**  
> AccDeck 是 [MatteCarra/AccA](https://github.com/MatteCarra/AccA) 的**非官方开源分支**（GPL-3.0），使用独立应用包名 `io.github.kryxion.accdeck`（可与原版 AccA 共存，互不覆盖）。  
> 本项目定位为 [VR-25/acc](https://github.com/VR-25/acc)（Advanced Charging Controller）的**纯图形前端**：不内置、不代刷、不修改 ACC 守护进程本体，亦绝不绕过 ACC 直接写入 `/sys/class/power_supply/*` 内核节点。

面向 Root 用户的现代化、通用型 ACC Android 图形前端，基于 Jetpack Compose + Material 3 全面重构，解决原版 AccA 在新版 ACC 与现代 Android / Root 生态上的兼容与体验问题。

---

## 核心功能（v0.1.0 Alpha）

- **Root 与 ACC 环境探测引导**
  - 基于 `libsu 6.0.0`（`FLAG_MOUNT_MASTER`），兼容 **Magisk / KernelSU / APatch / FolkPatch**，支持白名单管理器免杀进程动态重检。
  - 自动定位已安装的官方 ACC 入口，对未授权 Root、未安装 ACC 或 ACC 版本过低给出清晰引导。
- **实时仪表盘与时间制真旁路（Idle Bypass）判定**
  - 大号等宽电量与液面视觉反馈，支持 6 态语义胶囊（充电中 / 稳定检测中 / 停充旁路 · Idle / 放电中 / 旁路失效 · 异常 / `accd` 已停止）。
  - 前台 2 秒轮询 + 时间制稳态观察窗口（默认 30 秒）+ 通用多供电口在线判定，轻点状态胶囊可展开透明的**电源状态判定依据**抽屉。
  - 实时电流、电压（自动识别单/双电芯 1S/2S）与温度读数；`accd` 守护进程启停控制；单次充至目标电量（`80%` / `90%` / `100%` / 自定义，支持即时取消恢复）；首页模块显隐整理。
- **版本自适应策略配置**
  - 按已安装 ACC 能力动态呈现 7 大板块：电量阈值（`pc`/`rc`/`sc`/`pbim`）、充电开关（单/多选、独立 `--` 锁定、自定义备注与长按拖拽排序）、功率限制（`mcc`/`mcv`）、温度控制（自动兼容旧版 `max_temp_pause` 与新版 `resume_temp`）、周期冷却（`cc`/`cch`/`cp`）、重置电池统计及白名单开机/插电规则。
  - **差量同步事务写入**：写前自动双落点备份 → 单次同步 `acc -s` 仅提交变更项 → 读回校验 → 失败自动从主备份回滚。
  - **五重门禁单开关安全测试（`acc -t`）**：强制外接已插电 + 电量 ≥ 50% + 用户在场二次确认 + 写前自动双备份 + 仅测单条开关，超时（90s）或取消时自动经 ACC 官方命令（`acc -e` / 重启 `accd`）安全复原。
- **双落点配置备份与快照还原**
  - 同步保存至应用私有目录 `filesDir/config_backups/`（抗 ACC 卸载清空）与 `/data/adb/vr25/acc-data/accdeck-backups/`（抗重装 App 丢失），滚动保留最近 5 份，支持一键还原（还原前自动生成安全快照）与双端同步删除。
- **前台实时日志流**
  - 独立受控 Root Shell 实时监听 `accd` 日志，支持按级别筛选、暂停/继续、逐条长按复制与脱敏日志分享导出；切离页面或退回后台自动终止远端进程，避免孤儿进程泄漏。
- **柔和配色主题与中英双语**
  - 内置 3 套浅色柔和配色（蜜桃奶油 / 樱花奶冻 / 焦糖奶茶）+ Android 12+ 动态取色 + 4 色自定义色板。
  - 支持应用内即时切换**简体中文 / English**（AndroidX Per-App Language），100% FOSS，无闭源 SDK、无广告、无遥测。

> **规划路线**：Profiles 情景管理、组合开关可视化构建器、一键脱敏诊断包导出等完整功能将在 **v0.2 Beta** 补齐；快捷磁贴、桌面小组件与 SAF 导入导出规划在 v1.1+。  
> **明确不做**：不修改 ACC 本体、不直写 sysfs、不内置 ACC/DJS、彻底移除 DJS 定时任务与任意 Root 脚本执行器。

---

## 界面截图

| 首页仪表盘（Idle 稳态） | 策略配置 | 实时日志 | 设置与主题 |
| :---: | :---: | :---: | :---: |
| <img src="fastlane/metadata/android/zh-CN/images/phoneScreenshots/image1.png" alt="首页仪表盘" width="210" /> | <img src="fastlane/metadata/android/zh-CN/images/phoneScreenshots/image2.png" alt="策略配置" width="210" /> | <img src="fastlane/metadata/android/zh-CN/images/phoneScreenshots/image3.png" alt="实时日志" width="210" /> | <img src="fastlane/metadata/android/zh-CN/images/phoneScreenshots/image4.png" alt="设置与主题" width="210" /> |

---

## ACC 兼容版本

| ACC 版本范围 | 支持等级 | 输出与配置适配说明 | 当前验证状态 |
| :--- | :--- | :--- | :--- |
| **`v2023.10.x`** | 一等支持 | 完整支持大写 `KEY=VALUE` 输出、`max_temp_pause`、`acc -s` 同步写入 | 已在小米 10 Ultra（`cas` · `v2023.10.16` · FolkPatch）完成全量真机验收 |
| **`v2024.4+` / `v2025+`** | 一等支持 | 自适应解析小写 `key=value` 与空格分隔 `key value`、`resume_temp`、`working-switches.log`（`[i]`/`[d]`） | 离线三代夹具单测全覆盖；多机型真机覆盖待 Beta 阶段补齐 |
| **`v2021.08 ~ v2023.09`** | 基础兼容 | 兼容核心电量、温控、开关与基础配置项，缺失新版字段时自动降级隐藏 | 离线解析单测覆盖；建议升级至较新 ACC |
| **`< v2021.08`** | 不支持 | 缺少同步配置写入与现代遥测字段，启动时将引导升级 ACC | 明确拦截并引导升级 |

---

## 安装说明

### 使用前提
1. **Android 8.0（API 26）及以上**已获取 Root 权限的设备（支持 Magisk、KernelSU、APatch、FolkPatch）。
2. 已通过 Root 管理器刷入官方 **[VR-25/acc](https://github.com/VR-25/acc/releases)** 模块并完成一次重启。

### 安装步骤
1. 前往 [GitHub Releases](https://github.com/Kryxion/AccDeck/releases) 下载对应版本的 `AccDeck-vX.Y.Z.apk`（建议核对随附的 `SHA-256` 校验值）。
2. 安装 APK（包名 `io.github.kryxion.accdeck`，可与原版 `AccA` 并存）。
3. **授予 Root 权限**：
   - **Magisk**：打开 AccDeck，在弹出的超级用户请求中点击允许。
   - **KernelSU / APatch / FolkPatch**（白名单模式）：先在 Root 管理器中手动为 **AccDeck** 开启超级用户授权，再回到 AccDeck 点击「已授权，重新检测」即可自动进入主界面。
4. 首次修改充电策略时，AccDeck 会自动在应用私有目录与 ACC 数据目录同步创建配置备份；如遇异常可随时在「设置 → 还原」中一键回滚。

---

## 从源码构建

本项目要求 **JDK 17+**（推荐 JDK 21）与 **Android SDK 36**，所有依赖均来自 Google Maven、Maven Central 与限定包名的 JitPack（仅 `libsu`），无需私钥即可直接构建与运行全部离线测试：

```bash
# 构建 Debug APK、运行全部离线单元测试与 Android Lint
./gradlew assembleDebug testDebugUnitTest lintDebug
```

如需本地构建正式签名 Release APK，请在项目根目录创建被 `.gitignore` 忽略的 `keystore.properties`（配置 `storeFile`、`storePassword`、`keyAlias`、`keyPassword`），然后执行：

```bash
./gradlew assembleRelease
```

---

## 架构文档与更新日志

- 架构决策记录：[`docs/adr/`](docs/adr/)
- 版本更新日志：[`CHANGELOG.md`](CHANGELOG.md)

---

## 开源协议与署名（License & Attribution）

AccDeck 基于 **GNU General Public License v3.0 or later（GPL-3.0）** 开源发布，详见 [LICENSE](LICENSE) 与 [NOTICE](NOTICE)。

- 上游项目：[MatteCarra/AccA](https://github.com/MatteCarra/AccA)（`Copyright 2019-2021, MatteCarra, Squabbi, VR25`）
- 充电后端：[VR-25/acc](https://github.com/VR-25/acc)（Author: VR-25）
- 诚挚感谢上游 `MatteCarra/AccA` 所有代码贡献者及 Crowdin 社区译者；本仓库完整保留上游 Git 提交历史及未改动的 `develop` 对照分支。
