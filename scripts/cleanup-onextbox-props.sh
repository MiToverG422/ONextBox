#!/system/bin/sh
# ONextBox / OOSToolBox 旧版系统属性清理。默认只读。
set -f
set -o pipefail || exit 1
umask 077
export LC_ALL=C

fail() {
    printf '%s\n' "$*" >&2
    exit 1
}

usage() {
    printf '%s\n' \
        '用法  sh cleanup-onextbox-props.sh [--dry-run | --apply]' \
        '默认仅列出已知属性名。请先更新到修复版或卸载旧版。' \
        '指定 --apply 后会备份并删除这些属性。' \
        '应用内使用 --apply-no-backup 直接清理，不保存原值。清理后请手动重启。'
}

[ "$#" -le 1 ] || { usage >&2; exit 2; }
mode=--dry-run
if [ "$#" -eq 1 ]; then mode=$1; fi
case "$mode" in
    --dry-run|--apply|--apply-no-backup) ;;
    --help|-h) usage; exit 0 ;;
    *) usage >&2; exit 2 ;;
esac

# 扫描与删除均按完整属性名校验。
known_key() {
    case "$1" in
        # 来自设备残留报告，仅匹配实际出现过的持久属性。
        persist.sys.oost.global_athena_policy|persist.sys.oost.launcher_region_mode) return 0 ;;
        persist.sys.oost.notification_sinking|persist.sys.oost.notification_sinking_dp) return 0 ;;
        persist.sys.oost.status_mobile_type|persist.sys.oost.status_mobile_type_hide_data_off) return 0 ;;
        persist.sys.oost.status_mobile_type_hide_wifi) return 0 ;;
        persist.sys.oost.*) suffix=${1#persist.sys.oost.} ;;
        oost.*) suffix=${1#oost.} ;;
        *) return 1 ;;
    esac

    # 0025e46 及之前的源码，以及 17.0.0.21 测试包中确认的双前缀配置。
    case "$suffix" in
        aod_enhance|aod_init_bright_brightness|aod_init_dark_brightness|aod_panoramic_support) return 0 ;;
        aod_running_brightness_multiplier|aod_settings_switch|aod_single_click_block) return 0 ;;
        app_market_hide_detail_recommendations|app_market_hide_search_home_recommendations) return 0 ;;
        app_market_hide_search_result_recommendations|app_market_region_restriction_bypass) return 0 ;;
        app_market_remove_mine_recommendations|app_market_remove_splash_recommendations) return 0 ;;
        app_market_remove_update_download_recommendations) return 0 ;;
        assistant_gesture_circle|assistant_gesture_circle_c17|assistant_international_power_chord) return 0 ;;
        assistant_native_circle|assistant_native_power|assistant_power_mode) return 0 ;;
        athena_c17_vpn_protection) return 0 ;;
        block_battery_optimization_whitelist_restore) return 0 ;;
        esim_confirmation_code_prompt|esim_profile_limit_bypass|esim_region_restriction_bypass) return 0 ;;
        esim_region_restriction_override) return 0 ;;
        express_no_mini_program) return 0 ;;
        extreme_refresh_165) return 0 ;;
        file_manager_hide_secure_access_tip|file_manager_native_picker) return 0 ;;
        gms_region_restriction_bypass) return 0 ;;
        immersive_navigation) return 0 ;;
        installer_enabled|installer_fix_permissions|installer_follow_uninstall) return 0 ;;
        installer_intercept_session_install|installer_intercept_system) return 0 ;;
        installer_intercept_uninstall|installer_remove_default_app_policy) return 0 ;;
        keyboard_bottom_lift_fix|keyboard_flag_emoji|keyboard_hide_dismiss) return 0 ;;
        keyboard_material_unlock) return 0 ;;
        keyguard_aod_screenshot|keyguard_block_password_highlight|keyguard_face_auth_capsule) return 0 ;;
        keyguard_face_tap_animation|keyguard_face_tap_unlock|keyguard_gesture_handle) return 0 ;;
        keyguard_hide_password_emergency|keyguard_screen_off_recording|keyguard_shuffle_pin_keys) return 0 ;;
        keyguard_swipe_pin_input) return 0 ;;
        launcher_all_number_badge|launcher_block_folder_indicator_touch) return 0 ;;
        launcher_colorful_notification_dot|launcher_disable_previous_task_auto_focus|launcher_dock) return 0 ;;
        launcher_dock_blur|launcher_folder_follow_icon_corners|launcher_folder_return_home) return 0 ;;
        launcher_force_blur|launcher_free_folder|launcher_hide_clear_button) return 0 ;;
        launcher_hide_clone_badge|launcher_hide_folder_background|launcher_hide_folder_indicator) return 0 ;;
        launcher_hide_shortcut_badge|launcher_hide_update_dot|launcher_hide_widget_labels) return 0 ;;
        launcher_hide_work_badge|launcher_notification_dot_shadow|launcher_old_clear_button) return 0 ;;
        launcher_recent_icon_app_details|launcher_recent_memory|launcher_rightmost_categories) return 0 ;;
        launcher_search_compatibility|launcher_taskbar_search_box|launcher_unlimited_folder_input) return 0 ;;
        mobile_network_force_carrier_options|mobile_network_hide_ai_link_boost) return 0 ;;
        mobile_network_hide_high_data_sim_card|mobile_network_hide_phone_number) return 0 ;;
        mobile_network_hide_roaming_service|mobile_network_hide_smart_cloud_acceleration) return 0 ;;
        native_notification_bubbles|native_notify_icon) return 0 ;;
        navigation_handle_auto_hide|navigation_handle_color|navigation_handle_custom_length) return 0 ;;
        navigation_handle_length_dp|navigation_handle_opacity) return 0 ;;
        notify_remove_charging|notify_remove_consumption|notify_remove_developer|notify_remove_dnd) return 0 ;;
        notify_remove_extreme_refresh_rate|notify_remove_flashlight|notify_remove_gt) return 0 ;;
        notify_remove_hotspot|notify_remove_mute|notify_remove_overlay|notify_remove_performance) return 0 ;;
        notify_remove_vpn) return 0 ;;
        ok_google_hotword_compatibility) return 0 ;;
        oos_localizer|oos_localizer_config_mode|oos_localizer_locale|oos_localizer_model) return 0 ;;
        oos_localizer_region) return 0 ;;
        permission_always_allow_app_start|permission_auto_unlock_restricted_settings) return 0 ;;
        permission_disable_malicious_app_intercept|permission_export_pages) return 0 ;;
        permission_export_toolbar_fix|permission_native_dialogs|permission_old_app_start_dialog) return 0 ;;
        recent_task_radius|recent_task_radius_dp) return 0 ;;
        remove_battery_restrict_plugin) return 0 ;;
        restore_default_battery_optimization_whitelist) return 0 ;;
        settings_app_info_card|settings_c15_about_layout|settings_disable_adaptive_refresh_rate) return 0 ;;
        settings_force_app_auto_start|settings_force_global_extreme_refresh_rate) return 0 ;;
        settings_force_google_entry|settings_international|settings_international_wallet) return 0 ;;
        settings_restore_app_open_button|settings_restore_domestic_about_device) return 0 ;;
        settings_restore_domestic_auxiliary_functions|settings_restore_smart_lock) return 0 ;;
        settings_skip_special_permission_risk_confirm|settings_title_collapsed) return 0 ;;
        settings_unlock_refresh_rate) return 0 ;;
        show_battery_calculated_health|show_battery_cycle_count|show_battery_full_charge_capacity) return 0 ;;
        show_battery_health_status|show_battery_rated_capacity|show_battery_typical_capacity) return 0 ;;
        small_window_compact_caption|small_window_hide_recents|small_window_keep_running) return 0 ;;
        small_window_landscape_ratio|small_window_larger_size|small_window_mute_stashed) return 0 ;;
        small_window_safe_edge_inset|small_window_unlimited_count) return 0 ;;
        small_window_unlimited_frame_rate|small_window_white_bar) return 0 ;;
        system_root_detection_blocked) return 0 ;;
        systemui_aosp_back_panel|systemui_double_tap_scroll_to_top|systemui_fluid_cloud_battery) return 0 ;;
        systemui_fluid_cloud_unified_material|systemui_force_native_clipboard_overlay) return 0 ;;
        systemui_force_tonal_spot|systemui_hide_disconnected_bluetooth) return 0 ;;
        systemui_hide_mobile_roaming_indicator|systemui_hide_network_activity_indicator) return 0 ;;
        systemui_hide_qs_edit|systemui_hide_qs_more|systemui_hide_qs_settings) return 0 ;;
        systemui_hide_qs_top_carrier|systemui_international_network_display) return 0 ;;
        systemui_international_notification_style|systemui_monet_color_spec_mode) return 0 ;;
        systemui_native_power_menu|systemui_network_speed_custom_font_size) return 0 ;;
        systemui_network_speed_follow_font_weight|systemui_network_speed_hide_low_speed) return 0 ;;
        systemui_network_speed_hide_per_second|systemui_network_speed_hide_units) return 0 ;;
        systemui_network_speed_refresh_second|systemui_network_speed_single_line) return 0 ;;
        systemui_permanent_clock_seconds|systemui_restore_c16_network_icon_order) return 0 ;;
        systemui_round_notification_clear_button|systemui_scroll_to_top_whitelist_bypass) return 0 ;;
        traffic_block_cloud_network_rules|traffic_google_network_control) return 0 ;;
        traffic_ota_network_control|traffic_remove_default_limit|traffic_roaming_background_mode) return 0 ;;
        traffic_show_hidden_controls|traffic_show_preinstalled_apps) return 0 ;;
        wallpapers_red_one_entry) return 0 ;;
        *) return 1 ;;
    esac
}

[ "$(id -u)" = 0 ] || fail '请在 root shell 中执行。'
rp=$(command -v resetprop)
if [ ! -x "$rp" ]; then
    for candidate in /data/adb/ksu/bin/resetprop /data/adb/ap/bin/resetprop /data/adb/magisk/resetprop; do
        if [ -x "$candidate" ]; then
            rp=$candidate
            break
        fi
    done
fi
[ -x "$rp" ] || fail '找不到 resetprop，未执行清理。'

# 仅保留目标键。分别读取磁盘和运行时，避免同名值互相覆盖。
# 部分 resetprop 版本在无法读盘时仍返回 0，要求列表中有有效记录。
scan() {
    source_kind=$1
    shift
    "$@" | (
        valid=0
        while IFS= read -r row; do
            case "$row" in
                '['*']: ['*']') ;;
                *) continue ;;
            esac
            prop=${row#?}
            key=${prop%%\]*}
            case "$source_kind/$key" in
                live/ro.build.version.sdk|disk/persist.*) valid=1 ;;
                disk/ro.build.version.sdk) exit 1 ;;
            esac
            case "$key" in
                persist.sys.oost.*|oost.*) ;;
                *) continue ;;
            esac
            if ! known_key "$key"; then
                # 未知项仅传递名称，合并两份列表后再报告。
                printf '?%s\n' "$key" || exit 1
                continue
            fi
            if [ "$mode" != --apply ]; then
                printf '%s\n' "$key" || exit 1
                continue
            fi
            value=${row#*']: ['}
            printf '%s=%s\n' "$key" "${value%?}" || exit 1
        done
        [ "$valid" = 1 ]
    )
}

snapshot() {
    disk_rows=$(scan disk "$rp" -P) || fail '无法取得持久属性列表。请确认 resetprop 支持 -P 并检查 root 权限。'
    live_rows=$(scan live getprop) || fail '无法取得运行时属性列表。'
    unknown=$(printf '%s\n%s\n' "$disk_rows" "$live_rows" | sed -n 's/^[?]//p' | sort -u) || fail '整理未知属性失败。'
    disk=$(printf '%s\n' "$disk_rows" | sed '/^[?]/d') || fail '整理持久属性失败。'
    live=$(printf '%s\n' "$live_rows" | sed '/^[?]/d') || fail '整理运行时属性失败。'
    keys=$(printf '%s\n%s\n' "$disk" "$live" | sed '/^$/d; s/=.*//' | sort -u) || fail '整理属性清单失败。'
}

backup() {
    printf '%s\n' "$2" > "$1" || fail '备份写入失败，未执行删除。'
    saved=$(cat "$1") || fail '备份读取失败，未执行删除。'
    [ "$saved" = "$2" ] || fail '备份不完整，未执行删除。'
}

snapshot
if [ -n "$unknown" ]; then
    printf '%s\n' "$unknown" | while IFS= read -r key; do
        printf '保留未识别的键 %s\n' "$key" >&2
    done
fi
if [ -z "$keys" ]; then
    if [ -n "$unknown" ]; then
        printf '%s\n' '仅发现未识别的属性，已全部保留。'
    else
        printf '%s\n' '未发现名单内的 ONextBox 旧属性。'
    fi
    exit 0
fi
printf '匹配的旧属性共 %s 项\n' "$(printf '%s\n' "$keys" | wc -l)"
printf '%s\n' "$keys"
if [ "$mode" = --dry-run ]; then
    printf '%s\n' '仅预览。确认后可加 --apply 清理。'
    exit 0
fi

if [ "$mode" = --apply ]; then
    dir=$(mktemp -d /data/adb/onextbox-props.XXXXXX) || fail '创建备份目录失败，未执行删除。'
    backup "$dir/disk.txt" "$disk"
    backup "$dir/live.txt" "$live"
    sync || fail '备份写盘失败，未执行删除。'
    printf '备份已保存到 %s\n' "$dir"
fi

failed=0
for name in $keys; do
    known_key "$name" || fail '遇到未识别的配置项，已停止。'
    case "$name" in
        persist.sys.oost.*) "$rp" -p --delete "$name" ;;
        oost.*) "$rp" --delete "$name" ;;
        *) fail '遇到清单范围外的键，已停止。' ;;
    esac || {
        printf '删除命令未成功 %s\n' "$name" >&2
        failed=1
    }
done

snapshot
if [ -n "$keys" ]; then
    printf '%s\n' '仍有以下属性' "$keys" >&2
    fail '请检查旧版是否仍在写入。若只剩磁盘记录，请重启后重新预览并清理。'
fi
[ "$failed" = 0 ] || fail '复查已无匹配键，但有删除命令失败。请重启后再次预览。'
printf '%s\n' '名单内的旧属性已清除。请手动重启以重建属性区，随后再次预览确认。'
