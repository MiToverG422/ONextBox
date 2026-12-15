# 清理 ONextBox 旧版系统属性

## 应用内自动清理

覆盖更新后首次进入主界面，应用会在后台复用已授权的 Root 会话，运行 APK 内置的同一份脚本。脚本会先检查磁盘和运行时属性。没有匹配项时直接结束，有匹配项时仅收集属性名、按名单删除并复查。应用内不备份原值，也不会创建备份目录。整个过程不会额外请求 Root、弹窗、发送通知或重启手机。

应用按安装包的最后更新时间记录完成状态。相同版本覆盖安装也会重新检查。只有检查结果为空或清理成功才写入完成记录。未授权时会暂缓执行，清理失败时会在下次冷启动重试。清理后可在方便时正常重启手机。

## 手动复查或清理

首次全新安装不触发更新清理。已卸载、卸载后重装或需要手动复查的设备可使用以下命令。请先更新或卸载旧版，避免旧版重新写入属性。

### 预览

在项目根目录执行以下命令，手机需要 root 权限和支持 `-P`、`-p --delete` 的 `resetprop`。

```sh
adb push scripts/cleanup-onextbox-props.sh /data/local/tmp/cleanup-onextbox-props.sh
adb shell
su
sh /data/local/tmp/cleanup-onextbox-props.sh
```

不带参数或加 `--dry-run` 时只列出待清理的属性名。脚本分别读取 `getprop` 和 `resetprop -P` 的结果。相同的键只显示一次，空值和只留在磁盘上的键也会被识别。

### 手动备份并清理

确认预览结果后，在手机的 root shell 内执行以下命令。

```sh
sh /data/local/tmp/cleanup-onextbox-props.sh --apply
```

脚本把匹配项的原值分别写入 `/data/adb/onextbox-props.XXXXXX/` 下的 `disk.txt` 和 `live.txt`。目录名带随机后缀，实际路径会打印在终端中。每次清理时会新建目录，文件仅供 root 查阅。备份写入或读回失败时会在删除前退出。避免将备份作为脚本执行或整批写回。

清理名单包括两部分。

- 旧版源码中的 188 个配置名，加上在 17.0.0.21 导航条测试包中确认的 `navigation_handle_color`，共 189 个，匹配 `persist.sys.oost.<配置名>` 和 `oost.<配置名>`。
- 从设备残留报告补充的 7 个配置名，仅匹配 `persist.sys.oost.` 前缀下的 `global_athena_policy`、`launcher_region_mode`、`notification_sinking`、`notification_sinking_dp`、`status_mobile_type`、`status_mobile_type_hide_data_off` 和 `status_mobile_type_hide_wifi`。

未识别的键只报告一次，保留原值且不写入备份。脚本不会修改 Android 全局设置、应用偏好、开关文件或其他模块的配置文件。

- 持久属性使用 `resetprop -p --delete`，同时请求删除内存和磁盘记录。临时属性使用 `resetprop --delete`。
- 删除后会重新读取两份列表。有残留或命令失败时返回非零，已完成的删除不会自动回滚。可以在解决报错后重新运行。
- 清理完成后请手动重启，再用预览命令复查。运行时删除不会保证立即回收原属性区的全部空间。脚本不会自动重启或强制压缩属性区。
- 部分 KernelSU 版本要求属性在运行时也存在才会删除磁盘记录。若只剩磁盘记录，重启后再次预览并清理即可重试。若读取持久属性失败，请检查 root 与工具版本，切勿直接删除系统的 `/data/property` 文件。

相关实现可查阅 [Magisk 的 resetprop 说明](https://topjohnwu.github.io/Magisk/details.html#resetprop) 和 [KernelSU 属性库的 delete 实现](https://github.com/Kernel-SU/ksu_props/blob/main/crates/prop-rs-android/src/resetprop.rs)。
