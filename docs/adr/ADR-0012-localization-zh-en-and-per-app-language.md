# ADR-0012：多语言策略（MVP 中英双语精修）与 GPL-3.0 翻译贡献者署名方案

- **状态**：已采纳并修订（2026-12-20，回应外部审查 #11）
- **决策者**：项目负责人（Kryxion）

## 背景

代码审计发现上游多语言资产质量参差：
- 基准英文 `values/strings.xml` 344 条，20 个有效翻译目录均残缺（简体中文 214 条），12 个 0 词条空壳目录，1 个缺 `strings.xml` 的 `values-ru-rRU`，且应用内语言切换器存在多处映射 Bug。
- 外部审查关注“直接删光残缺语种是否影响 GPL-3.0 翻译贡献者署名”。经实查仓库文件与 Git 提交史：
  1. 本仓所有 `app/src/main/res/values-*/strings.xml` 及 `activity_about.xml` **均不包含独立译者姓名或版权头注释**；
  2. `git log -- app/src/main/res/values-*/strings.xml` 共 6 名提交作者（`Matteo Carrara`、`VR-25`、`nialone`、`noobww`、`ph03nix-x`、`XiaoRealLee`，其余由维护者合入 Crowdin 翻译）；
  3. GPL-3.0 第 4、5 条要求保留完整版权声明与修改通知，**并不要求把重写后已废弃的残缺 XML 文件复制到工作树目录归档**——完整 Git 历史与保持未动的上游 `develop` 分支已永久保存所有原始翻译文件与作者记录。

## 决策

1. **MVP 阶段聚焦中英双语精修（不在工作树堆砌废旧 XML 归档）**：
   - 在 `app/src/main/res/` 仅保留并精修 **英文（`values/strings.xml`，默认回退）** 与 **简体中文（`values-zh-rCN/strings.xml`）** 两套 100% 对齐文案；
   - 清理上游残缺与空壳 `values-*` 目录以及废弃的 `crowdin.yml`，不将其复制为无实际复用价值的静态归档目录。
2. **显式保留上游与翻译贡献者署名（严格满足 GPL-3.0）**：
   - 绝不 squash 或篡改上游 Git 历史，并保持 `develop` 分支与上游 `MatteCarra/AccA` 一致作为永久对照；
   - 在 `README.md`、根目录 `NOTICE`（或归属致谢节）及应用“关于”页中，完整保留上游版权声明（`Copyright 2019-2021, MatteCarra, Squabbi, VR25`）并**显式署名致谢上游 `MatteCarra/AccA` 贡献者与 Crowdin 社区翻译者**。
3. **现代化语言切换机制与后续扩展**：
   - 采用 AndroidX Per-App Language API（`AppCompatDelegate.setApplicationLocales` + `localeConfig`），原生接入 Android 13+ 系统单应用语言设置并向下兼容至 `minSdk 26`；
   - 待 v1.0 正式版文案定型后，再开放社区 PR / Weblate 接回其他语种。

## 理由

- 既用清晰的法律与仓库事实避免工作树堆积无用的废弃 XML，又通过 Git 完整历史 + `README.md`/`NOTICE`/关于页署名致谢彻底落实 GPL-3.0 归属要求。

## 后果

- **正面**：工作树干净无历史死文件、文案零混语、GPL 署名合规无死角。
- **代价/约束**：v1.0 初期非中/英语母语用户默认看到英文界面，需待 v1.0 后社区重新贡献匹配新版文案的翻译。
