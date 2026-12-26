# 时间胶囊 IdeaCapsule

[![License](https://img.shields.io/badge/license-Apache--2.0-blue.svg)](LICENSE)

时间胶囊是一款 Android 本地记录应用。开启悬浮手柄后，可在使用其他普通应用时直接新建、查看和编辑胶囊。应用完全离线运行，不申请 `INTERNET` 权限。

> IdeaCapsule is a local-first Android quick-notes app inspired by Smartisan's "Flash Capsule". A floating handle and an overlay panel let you create, view and edit notes while using other apps. It also supports reminders, categories, local backup, and on-device speech. The app requests no INTERNET permission.

项目因锤子停止更新、老用户仍需要类似功能而开发，现以 Apache-2.0 协议开源。欢迎报 Bug、提建议、提交 PR，或在一加 ColorOS 真机上帮忙验证。

## 界面预览

![主界面](docs/images/main.png)

## 下载与安装

1. 在 [Releases](https://github.com/younglamb93/time-capsule/releases/latest) 下载最新版本的 APK（Android 11 及以上）。用文件管理器安装时，按系统提示允许该安装来源。
2. 打开时间胶囊，点「开启悬浮手柄」，在系统设置中找到时间胶囊并允许显示在其他应用上层。返回应用后会启动手柄。
3. 切到其他普通应用后，点手柄或朝屏幕内滑动呼出记录面板，历史记录靠边全屏显示、只显示标题并可上下滑动。侧边手柄闲置几秒后会自动隐藏，在原位置点击或朝屏幕内滑动即可再次呼出。点「写一条」输入内容并保存；在「悬浮手柄与外观」开启「保存后继续写（不关闭面板）」后，保存不再关闭面板并清空输入，可连续新增。点面板外空白区域或朝屏幕边缘滑动可收起。
4. 面板中点击一条记录，它会在原位置展开成卡片（列表仍保留），标题和正文可直接修改并自动保存，复制、分享、分类、置顶、待办、归档、移入回收站等操作在「更多」里；再点其他记录可切换展开，按返回键收起卡片。悬浮面板中长按记录可拖动排序。
5. 在「设置和管理 → 悬浮手柄与外观 → 呼出方式」可在侧边栏和下拉控制中心按钮间切换：侧边栏可长按拖动位置和换边；控制中心按钮是下拉控制中心里的「时间胶囊」磁贴，需在系统快捷设置里添加。同一处可修改手柄尺寸、颜色、不透明度及应用外观。
6. 点胶囊查看全文和附件，通过记录菜单编辑、复制、分享、置顶、完成待办、归档或移到回收站。主应用及悬浮面板都能恢复胶囊，回收站中也能彻底删除单条胶囊；主应用的回收站可一键清空。主应用设置中的分类管理可新建、编辑或删除分类。
7. 在编辑器内可设置或清除提醒。要接收通知，请在「权限与 ColorOS」开启通知。对时间敏感的提醒可同时开启精确提醒，首次保存带提醒的胶囊时应用会提示一次。
8. 从其他应用分享文字、链接、图片或文件时，在系统分享面板选「时间胶囊」并确认保存。
9. 在「备份与恢复」使用系统文件选择器导出 JSON 完整备份或 Markdown 文本。恢复选择 JSON，应用会合并新记录并保留本机的同 ID 记录。

语音入口会打开可见的录入窗口。设备提供中文设备端识别时，可以实时转写。可用性取决于系统和中文模型，设备不支持时可录制本地 M4A 附件，或用键盘继续输入。应用没有联网权限。输入法和系统文件选择器中用户自行选用的外部服务由对应提供方管理。

悬浮启停也可通过前台服务通知操作。未授权悬浮窗时，主应用的记录、搜索、提醒和备份仍可使用。ColorOS 配置路径见 [一加 ColorOS 设置](docs/ColorOS.md)。

## 构建

使用 JDK 17、Android SDK Platform 36 和 Build Tools 36.0.0。工程使用 Java 17、AGP 8.13.2、Gradle Wrapper 8.14.1、compileSdk 36、targetSdk 35、minSdk 30。使用支持 AGP 8.13 的 Android Studio 打开根目录。Android Studio 可自动设置 SDK 路径，也可以创建本机的 `local.properties` 并填写 `sdk.dir`。该文件仅用于当前机器。

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
```

Debug APK 位于 `app/build/outputs/apk/debug/app-debug.apk`。签名发布构建需由发布方配置 `IDEACAPSULE_RELEASE_KEYSTORE`、`IDEACAPSULE_RELEASE_STORE_PASSWORD`、`IDEACAPSULE_RELEASE_KEY_ALIAS` 和 `IDEACAPSULE_RELEASE_KEY_PASSWORD`，然后执行 `.\gradlew.bat :app:assembleRelease`。这些变量和签名文件均无需写入工程。

## 直接依赖

| 依赖 | 版本 | 来源和用途 |
| --- | --- | --- |
| Android Gradle Plugin | 8.13.2 | Google Maven，Android 构建与 Lint |
| AndroidX AppCompat | 1.7.1 | Google Maven，兼容组件、应用外观与对话框 |
| AndroidX Core | 1.15.0 | Google Maven，窗口 Insets、兼容广播、文件授权和通知 |
| AndroidX RecyclerView | 1.4.0 | Google Maven，列表与拖动 |
| Material Components | 1.13.0 | Google Maven，XML 控件与 Material 3 主题 |
| AndroidX Room Runtime / Compiler | 2.7.2 | Google Maven，SQLite 访问、查询验证与 schema 输出 |
| JUnit | 4.13.2 | Maven Central，仅用于 JVM 测试 |

Gradle 自动解析传递依赖。可运行 `.\gradlew.bat :app:dependencies --configuration debugRuntimeClasspath` 查看完整运行时依赖树。

构建版本的 SDK 和 JDK 兼容范围见 [AGP 8.13 发布说明](https://developer.android.com/build/releases/agp-8-13-0-release-notes)。

## 参与贡献

欢迎任何形式的贡献：报 Bug、提功能建议、补充文档、提交代码、在真机上测试并反馈结果。

- 提交 Issue 前请先阅读 [贡献指南](CONTRIBUTING.md)。
- Bug 反馈请使用 [Bug 模板](https://github.com/younglamb93/time-capsule/issues/new?template=bug_report.yml)，并尽量提供机型、系统版本、应用版本与复现步骤。
- 提交代码前请确认 `.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug` 通过。
- 保持应用离线（不申请 `INTERNET` 权限）是项目的核心原则，涉及联网或新增权限的方案请先在 Issue 中讨论。
- 后续优化方向见 [已知问题及后续计划](docs/已知问题.md) 与仓库 Issues 标签 `good first issue`、`help wanted`。

## 第三方组件

本项目使用以下开源组件，均为 Apache License 2.0 协议（JUnit 仅用于测试，EPL-1.0）：

- [AndroidX AppCompat / Core / RecyclerView](https://developer.android.com/jetpack/androidx)
- [Material Components for Android](https://github.com/material-components/material-components-android)
- [AndroidX Room](https://developer.android.com/jetpack/androidx/releases/room)

## 设计与验证

- [数据库设计](docs/数据库设计.md)
- [一加 ColorOS 权限设置](docs/ColorOS.md)
- [测试报告](docs/测试报告.md)
- [已知问题及后续计划](docs/已知问题.md)
- [贡献指南](CONTRIBUTING.md)
- [变更记录](CHANGELOG.md)

## 许可证

本项目以 [Apache License 2.0](LICENSE) 开源。

## 免责声明

时间胶囊（IdeaCapsule）是独立开发的开源项目，灵感来自锤子科技的「闪念胶囊」功能。本项目与锤子科技及其关联公司没有任何关系，也不包含其任何代码、素材或商标。

本项目按现状提供，不对数据丢失或系统兼容性问题承担责任。重要数据请使用应用内的「备份与恢复」功能定期导出。
