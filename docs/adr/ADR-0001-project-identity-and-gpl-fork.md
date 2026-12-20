# ADR-0001：项目命名、包名隔离、GPL-3.0 合规与纯前端边界

- **状态**：已采纳（2026-12-20）
- **决策者**：项目负责人（Kryxion）

## 背景

AccDeck 基于停更于 v1.0.35（2021-08-31）的开源项目 `MatteCarra/AccA`（GPL-3.0）进行二开，原包名为 `mattecarra.accapp`。项目定位为面向所有 Root 用户的通用版并计划公开发布。

## 决策

1. **项目命名与包名**：
   - 应用名定为 **AccDeck**，仓库为 `https://github.com/Kryxion/AccDeck`。
   - Android `applicationId` 与代码命名空间改为 `io.github.kryxion.accdeck`（FileProvider authority 等同步迁至新包名，消除一切硬编码 `mattecarra.accapp` 路径）。
2. **GPL-3.0 合规与归属声明**：
   - 保留完整 GPL-3.0 `LICENSE` 与上游版权归属（`MatteCarra`、`Squabbi`、`VR25`）。
   - `README.md` 首行及应用“关于”页明确声明：本项目为非官方 fork，基于 `MatteCarra/AccA`，后端为 `VR-25/acc`。
3. **前后端硬边界**：
   - AccDeck 仅作为 ACC 的图形前端，**不修改、不分支维护 ACC 守护进程本体**，也不绕过 ACC 直接写内核 sysfs 节点。

## 理由

- 独立包名可与原版 AccA 共存，避免签名冲突与用户误覆盖，也避免冒充上游官方包。
- 严格遵循 GPL-3.0 传染性条款和署名要求，为后续 GitHub / F-Droid 公开发布扫清法务障碍。
- 聚焦前端把职责边界划清：所有底层电源控制安全机制（如 `write.log` 黑名单、多机型节点映射）均委托给成熟的 ACC 后端。

## 后果

- **正面**：无包名冲突、法律合规清晰、系统职责单一、维护负担可控。
- **代价/约束**：无法通过覆盖安装直接继承原版 AccA 的私有 Room 数据库（如需迁移，后续只能通过导入原版导出的 Profile JSON 实现）；AccDeck 所有受控能力上限受限于用户已安装的 ACC 版本接口。
