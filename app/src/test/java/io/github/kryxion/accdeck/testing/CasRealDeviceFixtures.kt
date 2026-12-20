package io.github.kryxion.accdeck.testing

/**
 * 小米 10 Ultra（cas）实机脱敏测试夹具。
 *
 * 采集来源：
 * - 设备代号：cas（Xiaomi 10 Ultra，双电芯串联 BATT_2S_MODE=1，已脱敏无设备序列号）
 * - ACC 版本：v2023.10.16（versionCode = 202310160）
 * - 命中入口：/dev/.vr25/acc/acc
 * - 采集时间：阶段 2B 只读冒烟（USB 连电脑、达到 60% 停充上限处于 Idle 态）
 */
object CasRealDeviceFixtures {

    /**
     * 来源：cas / ACC v2023.10.16，执行 `/dev/.vr25/acc/acc -i` 原始输出（已核查不含序列号或个人隐私信息）。
     * 关键实机特征：
     * 1. 首段输出 Android `Battery Service`（含 `AC powered: true` 及 MIUI 扩展字段）；
     * 2. 次段输出 `Uevent` 大写 `KEY=VALUE`（原始 `CURRENT_NOW=-15000` uA、`VOLTAGE_NOW=7890000` uV）；
     * 3. 末尾格式化输出使用英文复数单位 `Amps` / `Volts` / `Watts`（而非 `A` / `V` / `W`）；
     * 4. 无 `<supply>/online` 尾段，外接供电状态体现于 `Battery Service` 的 `AC powered: true` 与 `CHARGE_TYPE=BBC`。
     */
    const val ACC_I_CAS_V2023_10_16 = """
Battery Service

  AC powered: true
  USB powered: false
  Wireless powered: false
  Dock powered: false
  Max charging current: 1500000
 Time when the latest updated value of the Max charging current was sent via battery changed broadcast: +25s57ms
  Max charging voltage: 5000000
  Charge counter: 1568000
  status: 3
  health: 2
  present: true
  level: 60
  scale: 100
  voltage: 7986
 Time when the latest updated value of the voltage was sent via battery changed broadcast: +4h1m43s433ms
 The last voltage value sent via the battery changed broadcast: 7980
  temperature: 314
  technology: Li-poly
  Charging state: 0
  Charging policy: 0
  Capacity level: 3
MiuiBatteryService first usage time:
  mSetBatteryUsageTimeCount=0
  mNtpTime=-1
  mParseNtpTime=

Uevent

  AUTHENTIC=1
  BATTERY_CHARGING_ENABLED=1
  BATT_2S_MODE=1
  CAPACITY=60
  CAPACITY_LEVEL=Normal
  CAPACITY_RAW=5676
  CHARGER_TEMP=363
  CHARGER_TEMP_MAX=800
  CHARGE_CONTROL_LIMIT=0
  CHARGE_CONTROL_LIMIT_MAX=16
  CHARGE_COUNTER=1568000
  CHARGE_DONE=0
  CHARGE_FULL=1568000
  CHARGE_FULL_DESIGN=4500000
  CHARGE_TERM_CURRENT=200
  CHIP_OK=1
  COLD_THERMAL_LEVEL=0
  CONSTANT_CHARGE_CURRENT=4800000
  CONSTANT_CHARGE_CURRENT_MAX=0
  CONSTANT_CHARGE_CURRENT_MAX=12000000
  CURRENT_MAX=12000000
  CURRENT_NOW=-15000
  CURRENT_QNOVO=-22
  CYCLE_COUNT=1945
  DC_THERMAL_LEVELS=0
  DIE_HEALTH=Cool
  DP_DM=0
  DP_DM_BQ=0
  FASTCHARGE_MODE=0
  FCC_STEPPER_ENABLE=0
  FFC_TERMINATION_CURRENT=484
  FORCE_RECHARGE=0
  HEALTH=Good
  INPUT_CURRENT_LIMITED=0
  INPUT_SUSPEND=0
  MODEL_NAME=bq28z610
  PARALLEL_DISABLE=0
  PRESENT=1
  RECHARGE_SOC=-22
  RECHARGE_VBAT=8800
  RERUN_AICL=0
  RESISTANCE=0
  RESISTANCE_ID=100000
  SET_SHIP_MODE=0
  SHUTDOWN_DELAY=0
  SMB_EN_ALLOWED=0
  SOC_DECIMAL=76
  SOC_DECIMAL_RATE=33
  SOH=61
  STATUS=Idle
  STEP_CHARGING_ENABLED=1
  STEP_VFLOAT_INDEX=0
  SW_JEITA_ENABLED=1
  TECHNOLOGY=Li-poly
  TEMP=314
  TERMINATION_CURRENT=200
  TIME_TO_FULL_AVG=1124
  TIME_TO_FULL_NOW=1124
  TYPE_RECHECK=6
  UPDATE_NOW=0
  VOLTAGE_CELL1=3987
  VOLTAGE_CELL2=3986
  VOLTAGE_MAX=8900000
  VOLTAGE_MAX=8960000
  VOLTAGE_NOW=7890000
  VOLTAGE_QNOVO=-22
  WARM_FAKE_CHARGING=0

  CURRENT_NOW=-0.01 Amps
  VOLTAGE_NOW=7.89 Volts
  POWER_NOW=-0.08 Watts

  CHARGE_TYPE=BBC
"""

    /**
     * 来源：cas / ACC v2023.10.16，执行 `/dev/.vr25/acc/acc -sp` 原始输出（已核查不含序列号或个人隐私信息）。
     * 关键实机特征：
     * - 停充 60% / 恢复 50% / 关机 5%；
     * - `charging_switch=bbc/charging_enabled 1 0 --`（末尾 `--` 锁定，无包裹引号）；
     * - `max_temp=60` 同时打印了 `resume_temp=90` 与 `max_temp_pause=90`（v2023.10.16 将旧秒数同步输出）。
     */
    const val ACC_SP_CAS_V2023_10_16 = """
allow_idle_above_pcap=true
amp_factor=
batt_status_workaround=true

capacity_mask=false
capacity_sync=false

cooldown_capacity=101
cooldown_charge=
cooldown_current=
cooldown_pause=
cooldown_temp=40

current_workaround=false
discharge_polarity=+
force_off=false
idle_threshold=40
lang=en

max_temp=60
resume_temp=90
max_temp_pause=90

off_mid=true
pause_capacity=60
prioritize_batt_idle_mode=true
reboot_resume=false

reset_batt_stats_on_pause=false
reset_batt_stats_on_plug=false
reset_batt_stats_on_unplug=false

resume_capacity=50
shutdown_capacity=5
shutdown_temp=65
temp_level=0
volt_factor=

apply_on_boot=

apply_on_plug=

batt_status_override=

charging_switch=bbc/charging_enabled 1 0 --

cooldown_custom=

max_charging_current=

max_charging_voltage=

run_cmd_on_pause=

loop_cmd=
"""

    /**
     * 来源：cas / ACC v2023.10.16，检查 `/data/adb/vr25/acc-data/logs/working-switches.log`。
     * 实机确认：该版本 ACC 未生成 `working-switches.log`（`acc-data/logs/` 仅包含
     * `init.log`、`install-tarball.sh.log`、`install.log`、`write.log`），故夹具为 `null`。
     */
    val WORKING_SWITCHES_LOG_CAS_V2023_10_16: String? = null
}
