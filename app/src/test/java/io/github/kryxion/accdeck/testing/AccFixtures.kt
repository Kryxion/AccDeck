package io.github.kryxion.accdeck.testing

/**
 * 三代 ACC 真实格式离线测试夹具：
 * 严格依据 `VR-25/acc` 官方源码与上游 `MatteCarra/AccA` `v202107280/AccHandler.kt` 构造，
 * 每份夹具均注明来源版本与脚本出处；真机小米 10 Ultra 脱敏样本待阶段 2B 实采后另行补充。
 */
object AccFixtures {

    /**
     * 来源：VR-25/acc v2023.10.16 (`install/batt-info.sh`) + 上游 AccA `v202107280/AccHandler.kt`
     * 特征：大写 KEY=VALUE；verbose 模式下先输出原始内核 uA/uV，末尾输出换算后的 CURRENT_NOW / VOLTAGE_NOW / POWER_NOW；
     * 无 `<supply>/online` 尾段，外接供电在线由 `CHARGE_TYPE` 体现；温度为十分之一摄氏度（320 = 32.0℃）。
     */
    const val BATT_INFO_V2023_10_16_CHARGING = """
CAPACITY=78
CHARGER_TEMP=345
CHARGE_DONE=0
CURRENT_NOW=1420000
CYCLE_COUNT=182
HEALTH=Good
PRESENT=1
STATUS=Charging
TECHNOLOGY=Li-poly
TEMP=320
VOLTAGE_NOW=4180000

CURRENT_NOW=1.42A
VOLTAGE_NOW=4.18V
POWER_NOW=5.94W

CHARGE_TYPE=USB_PD
POWER_SUPPLY_AMPS=1.80
POWER_SUPPLY_VOLTS=5.00
POWER_SUPPLY_WATTS=9.00
CONSUMED_WATTS=3.06
"""

    /**
     * 来源：VR-25/acc v2023.10.16 (`install/batt-info.sh`) 拔线放电态（无 CHARGE_TYPE、无 `<supply>/online`）。
     */
    const val BATT_INFO_V2023_10_16_DISCHARGING = """
CAPACITY=64
CURRENT_NOW=-350000
HEALTH=Good
STATUS=Discharging
TECHNOLOGY=Li-poly
TEMP=295
VOLTAGE_NOW=3920000

CURRENT_NOW=-0.35A
VOLTAGE_NOW=3.92V
POWER_NOW=-1.37W
"""

    /**
     * 来源：VR-25/acc v2024.4.26-rc (`install/batt-info.sh`)
     * 特征：小写 key=value；末尾追加 `grep . <supply>/online` 冒号分隔行（如 `usb/online:1`、`wireless/online:0`）。
     */
    const val BATT_INFO_V2024_4_26_RC_IDLE = """
capacity=80
health=Good
status=Idle
technology=Li-poly
temp=310
current_now=8000
voltage_now=4120000

current_now=0.01A
voltage_now=4.12V
power_now=0.04W

charge_type=USB_PD

ac/online:0
bms/online:1
usb/online:1
wireless/online:0
"""

    /**
     * 来源：VR-25/acc v2025.5.18-dev (`install/batt-info.sh`)
     * 特征：小写空格分隔 `key value`；`level 80%`、`temp 32℃`（已除以 10 并带 ℃）；不再输出 `health`；
     * 末尾输出 `grep . <supply>/online` 经 `sed` 转换的空格分隔行（如 `wireless/online 1`）。
     */
    const val BATT_INFO_V2025_5_18_DEV_WIRELESS_IDLE = """
level 80%
status Idle
temp 32℃

current_now 0.01A
voltage_now 4.12V
power_now 0.04W

charge_type Wireless

ac/online 0
dc/online 0
usb/online 0
wireless/online 1
"""

    /**
     * 来源：上游 `MatteCarra/AccA` (`develop` 分支 `v202107280/AccHandler.kt` 所需配置字段)
     * 特征：仅有 `max_temp_pause` 而无 `resume_temp`、无引号。
     */
    const val CONFIG_V2021_08_LEGACY = """
shutdown_capacity=5
cooldown_capacity=60
resume_capacity=70
pause_capacity=80
cooldown_temp=40
max_temp=45
max_temp_pause=90
cooldown_charge=50
cooldown_pause=10
max_charging_current=2000
max_charging_voltage=4200
reset_batt_stats_on_unplug=true
reset_batt_stats_on_pause=false
apply_on_boot=wireless/voltage_max::9000000
apply_on_plug=
charging_switch=battery/charging_enabled 1 0 --
prioritize_batt_idle_mode=true
"""

    /**
     * 来源：VR-25/acc v2023.10.16 (`install/print-config.sh`)
     * 特征：无引号值；同时打印 `resume_temp` 与 `max_temp_pause`；含 `capacity_sync`、`discharge_polarity`、`loop_cmd=`。
     */
    const val CONFIG_V2023_10_16 = """
allow_idle_above_pcap=true
amp_factor=
batt_status_workaround=true

capacity_mask=false
capacity_sync=false

cooldown_capacity=60
cooldown_charge=50
cooldown_current=
cooldown_pause=10
cooldown_temp=40

current_workaround=false
discharge_polarity=
force_off=false
idle_threshold=10
lang=en

max_temp=45
resume_temp=40
max_temp_pause=40

off_mid=true
pause_capacity=80
prioritize_batt_idle_mode=true
reboot_resume=false

reset_batt_stats_on_pause=false
reset_batt_stats_on_plug=false
reset_batt_stats_on_unplug=true

resume_capacity=70
shutdown_capacity=5
shutdown_temp=55
temp_level=0
volt_factor=

apply_on_boot=usb/input_current_limit::2000000 --exit

apply_on_plug=

batt_status_override=

charging_switch=battery/input_suspend 0 1

cooldown_custom=

max_charging_current=2500

max_charging_voltage=4200

run_cmd_on_pause=

loop_cmd=
"""

    /**
     * 来源：VR-25/acc v2024.4.26-rc (`install/print-config.sh`)
     * 特征：字符串字段加双引号；保留 `max_temp_pause=60` 兼容行与 `idle_apps`、`resume_temp`。
     */
    const val CONFIG_V2024_4_26_RC = """
allow_idle_above_pcap=true
amp_factor=1000000
batt_status_workaround=true

capacity_mask=false
capacity_sync=false

cooldown_capacity=101
cooldown_charge=
cooldown_current=
cooldown_pause=
cooldown_temp=45

current_workaround=false
discharge_polarity=
force_off=false
idle_threshold=10
lang=en

max_charging_current=
max_charging_voltage=

max_temp=50
resume_temp=42

off_mid=true
pause_capacity=80
prioritize_batt_idle_mode=true
reboot_resume=false

reset_batt_stats_on_pause=false
reset_batt_stats_on_plug=true
reset_batt_stats_on_unplug=false

resume_capacity=70
shutdown_capacity=5
shutdown_temp=55
temp_level=0
volt_factor=1000000

apply_on_boot="wireless/voltage_max::9000000::5000000"

apply_on_plug="battery/constant_charge_current_max::2000000"

batt_status_override="Idle"

charging_switch="battery/input_suspend 0 1 usb/input_suspend 0 1 --"

idle_apps="com.example.game,com.example.nav"

run_cmd_on_pause=""

loop_cmd=:
max_temp_pause=60
"""

    /**
     * 来源：VR-25/acc v2025.5.18-dev (`install/print-config.sh`)
     * 特征：首行 `acc_version=202505180`；彻底删除 `max_temp_pause`、`capacity_sync`、`loop_cmd`；
     * 支持 `prioritize_batt_idle_mode=no`、组合开关、`idle_apps`、末尾 `:` 自定义脚本行。
     */
    const val CONFIG_V2025_5_18_DEV = """
acc_version=202505180

allow_idle_above_pcap=false
amp_factor=
batt_status_workaround=true
capacity_mask=true

cooldown_capacity=101
cooldown_charge=
cooldown_current=
cooldown_pause=
cooldown_temp=45

current_workaround=false
force_off=true
lang=zh-rCN

max_charging_current=2000
max_charging_voltage=4250

max_temp=48
resume_temp=40

off_mid=true
pause_capacity=80
prioritize_batt_idle_mode=no
reboot_resume=true

reset_batt_stats_on_pause=true
reset_batt_stats_on_plug=false
reset_batt_stats_on_unplug=false

resume_capacity=75
shutdown_capacity=5
shutdown_temp=55
temp_level=20
volt_factor=

apply_on_boot="wireless/voltage_max::9000000::5000000 --exit"

apply_on_plug="battery/charge_control_limit::1::0"

batt_status_override="Discharging"

charging_switch="battery/input_suspend 0 1 main/cool_mode 0 1 --"

idle_apps="com.miHoYo.Yuanshen com.android.chrome"

run_cmd_on_pause="echo paused"

: custom_rule; at 22:30 acc -n night
"""

    /**
     * 来源：VR-25/acc v2025.5.18-dev (`install/batt-interface.sh` 行 46-55 写入 `working-switches.log`)
     */
    const val WORKING_SWITCHES_LOG_V2025 = """
[i] battery/input_suspend 0 1
[i] battery/input_suspend 0 1 usb/input_suspend 0 1
[d] battery/charging_enabled 1 0
[i] battery/constant_charge_current_max 3000000 0 {mcc}
[d] battery/siop_level 100 0 {tl}
[i] battery/voltage_max 4400000 3600mV {mcv}
"""

    /**
     * 来源：VR-25/acc v2025.5.18-dev (`acc -s s:` 输出 `$TMPDIR/ch-switches`)
     */
    const val CANDIDATE_SWITCHES_V2025 = """
battery/charging_enabled 1 0
battery/input_suspend 0 1
battery/input_suspend 0 1 usb/input_suspend 0 1
main/cool_mode 0 1
"""
}
