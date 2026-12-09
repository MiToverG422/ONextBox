# OxygenOS 15 包名对照

2026-12-09 在一加 13s（CPH2723，固件 `CPH2723_11.A.55_0550_202508261950`）核对。第二列取自 ONextBox 的 ColorOS 目标，第三列是这台手机当前用户安装的包。最后一列记录核对当日模块的默认作用域。Hook 兼容性需按应用版本另行验证。

| 功能 | 项目中的 ColorOS 包名 | 13s 实机包名 | 13s 包名已列入默认作用域 |
| --- | --- | --- | --- |
| 手机管家 | `com.coloros.phonemanager` | `com.oplus.phonemanager` | 是 |
| 安全支付 | `com.coloros.securepay` | `com.oplus.securepay` | 是 |
| 互传 | `com.coloros.oshare` | `com.oneplus.oshare` | 否 |
| 相册 | `com.coloros.gallery3d` | `com.oneplus.gallery` | 否 |
| 文件管理 | `com.coloros.filemanager` | `com.oneplus.filemanager` | 否 |
| 天气 | `com.coloros.weather2` | `net.oneplus.weather` | 是 |
| 全局搜索 | `com.heytap.quicksearchbox` | `com.oppo.quicksearchbox` | 否 |
| Android 系统权限控制器 | `com.android.permissioncontroller` | `com.google.android.permissioncontroller` | 否 |
| Android 系统安装器 | `com.android.packageinstaller` | `com.google.android.packageinstaller` | 否 |
| 系统照片选择器 | `com.android.photopicker` | `com.google.android.photopicker` | 否 |
| 主题商店 | `com.heytap.themestore` | `com.oplus.themestore` | 是 |
| eSIM 管理 | `com.oplus.euicc` | `com.google.android.euicc` | 是 |
| 厂商应用安装组件 | `com.oplus.appdetail` | `com.oplus.stdsp` | 是 |

系统安装器和照片选择器的 Google 包名已在区域包名表中登记，后续适配时还需核对默认作用域。权限控制器一行指 Android 系统组件；13s 上另有厂商权限管理 `com.oplus.securitypermission`。

[默认作用域](../app/src/main/resources/META-INF/xposed/scope.list) · [区域包名表](../app/src/main/java/com/mi/onextbox/lsp/RegionalAppPackages.kt)
