# 贡献指南

感谢你愿意帮助改进时间胶囊（IdeaCapsule）。无论是报 Bug、补充文档、提交代码还是帮忙在真机上测试，都非常欢迎。

## 反馈问题

- 提交 Issue 前先搜索是否已有相同问题。
- 使用 [Bug 反馈模板](https://github.com/younglamb93/time-capsule/issues/new?template=bug_report.yml)，尽量写清楚机型、系统版本、应用版本、涉及功能和复现步骤。
- 涉及悬浮窗、无障碍、ColorOS 保活等系统行为时，请说明是否已按 [ColorOS 设置说明](docs/ColorOS.md) 配置。
- 请勿在 Issue 中粘贴个人笔记内容、录音、备份文件或任何密钥。

## 提交代码（Pull Request）

1. 先开一个 Issue 说明你要解决的问题或方案，确认方向后再动手，避免大改动被拒。
2. Fork 本仓库，从 `main` 创建你的分支。
3. 完成修改并本地验证通过。
4. 提交 PR，说明变更内容、关联 Issue、测试方式与结果。

### 开发环境

- JDK 17
- Android SDK Platform 36、Build Tools 36.0.0
- Gradle Wrapper 8.14.1（不要修改 wrapper 版本）
- 工程使用 Java 17、AGP 8.13.2、compileSdk 36、targetSdk 35、minSdk 30

### 本地验证命令

提交 PR 前请确保以下命令全部通过：

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
```

单元测试位于 `app/src/test/java/com/ideacapsule/app/`。

### 设计要求

- **保持离线**：应用不申请 `INTERNET` 权限，这是本项目的核心隐私承诺。如新功能确需联网（例如后续 WebDAV 同步），必须先在 Issue 中讨论，并默认由用户显式开启。
- **权限最小化**：新增 Android 权限必须说明用途，并同步更新 `docs/ColorOS.md` 或相关文档。
- **数据库变更**：修改 Room 实体或表结构时，必须提升数据库版本号、提供迁移逻辑、提交新的 `app/schemas/com.ideacapsule.app.data.IdeaDatabase/<版本>.json`，并补充单元测试。
- **代码风格**：保持简单（KISS）和复用（DRY），不要引入重复逻辑；新增依赖前确认许可证兼容（Apache-2.0、MIT、BSD 等宽松协议优先）。
- **测试**：新行为补充单元测试；无法自动测试的手势、悬浮窗、通知等系统行为，请在 PR 中写明实机验证的机型和结果。
- **不要提交**：`local.properties`、`*.jks`、`*.keystore`、`build/`、APK/AAB、个人配置或任何密钥、密码、token。

### 提交信息

建议使用 `feat:`、`fix:`、`docs:`、`refactor:`、`test:`、`chore:` 等前缀，中英文均可。

```text
feat: 悬浮面板支持按分类筛选
fix: 修正深色模式下列表分割线颜色
docs: 补充 Android 11 语音入口说明
```

## 文档贡献

`docs/` 下的文档、README、CHANGELOG 的错别字修正和补充同样受欢迎，无需先开 Issue。

## 行为准则

请保持友善和尊重。讨论对事不对人，恶意攻击、骚扰或与项目无关的推广内容会被删除。

## 许可

向本仓库提交贡献即表示你同意以 [Apache License 2.0](LICENSE) 发布你的贡献，并确认你有权提交这些内容。
