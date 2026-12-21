# Changelog

All notable changes to AccDeck will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [0.1.0] - 2026-12-21

First Alpha release of **AccDeck**, a modernized, frontend-only Android UI for [VR-25/acc](https://github.com/VR-25/acc) (unofficial fork of [MatteCarra/AccA](https://github.com/MatteCarra/AccA)).

### Added
- **Modernized Android & Compose Architecture**: Rebuilt from scratch with Jetpack Compose, Material 3, Gradle 8.13, AGP 8.13.2, Kotlin 2.3.20, `minSdk 26`, `compileSdk / targetSdk 36`, Jetpack DataStore, and `libsu 6.0.0` (`FLAG_MOUNT_MASTER`), with zero `jcenter()`, Room, KSP, or proprietary SDKs.
- **Root & ACC Environment Onboarding**: Guided checks for Root access (Magisk, KernelSU, APatch, FolkPatch), installed ACC detection (`AccLocator`), and minimum ACC version (`v2021.08+`) without bundling or modifying ACC itself.
- **Cross-Generation ACC Parsers**: Adaptive line parsers supporting `v2021.08–v2023.10` (`KEY=VALUE`), `v2024.4` (`key=value`), and `v2025.5+` (`key value`) formats with `Locale.US` safe number parsing.
- **Live Dashboard & Time-Based Idle Bypass Detection**:
  - Real-time battery percentage, 6-state semantic status badge (Charging, Settling, Idle Bypass, Discharging, Bypass Anomaly, `accd` Stopped), and transparent evidence sheet.
  - Time-based steady-state window (default 30s) with universal external supply online detection and anti-jitter handling.
  - Live current, voltage (1S/2S cell hint), and temperature readout; `accd` start/stop control; one-time charge-to-target (`acc -f`) presets (`80%`, `90%`, `100%`, custom) with immediate cancel recovery.
  - Home block visibility organize mode persisted in DataStore.
- **Version-Adaptive Charging Policy Editor**:
  - 7 structured sections covering capacity limits (`pc`/`rc`/`sc`/`pbim`), charging switch selection (single/multi-select, custom remarks, drag reorder, lock `--`), power limits (`mcc`/`mcv`), temperature control (`ct`/`mt`/`mtp`/`rt` adaptive to ACC capabilities), cooldown cycle (`cc`/`cch`/`cp`), battery stats reset flags, and allowlisted boot/plug rules.
  - Diff-only synchronous `acc -s` transactional writes with read-back verification and automatic rollback on failure.
  - Guarded single-switch `acc -t` safe test (requires external power + battery ≥ 50% + explicit user presence confirmation + pre-test backup + 90s timeout/cancel recovery via `acc -e`).
- **Dual-Location Config Backups & Restore**: Rolling 5-snapshot backup management across app-private `filesDir/config_backups/` and `/data/adb/vr25/acc-data/accdeck-backups/`, with one-tap restore (auto pre-restore safety snapshot) and synchronized delete.
- **Live Log Streaming**: Foreground-only isolated Root Shell log stream (`acc -T` / `tail -F`) with level filters, pause/resume, long-press entry copy, sanitized text share/export, and automatic background/tab-switch process cleanup.
- **Themes, Bilingual Localization & FOSS Hygiene**:
  - 3 built-in soft palettes (Peach Cream, Sakura Pudding, Caramel Milk Tea), Android 12+ Dynamic Color, and 4-color custom palette picker.
  - Simplified Chinese and English localization with AndroidX Per-App Language switching.
  - Disabled `dependenciesInfo` signing block and preserved full GPL-3.0 upstream & translator attributions.

### Removed
- Removed bundled `acc_bundle` / `djs_bundle`, legacy DJS scheduler, arbitrary Root Shell script runner, and deprecated XML/Widget/QS Tile code from upstream AccA.
