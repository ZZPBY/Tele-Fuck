[![build](https://github.com/ZZPBY/Tele-Fuck/actions/workflows/build.yml/badge.svg)](https://github.com/ZZPBY/Tele-Fuck/actions/workflows/build.yml)

# Tele-Fuck

一个 Telegram Android 增强模块（LSPosed），提供：

- **43 项可单独开关的功能**
- **登录页二维码登录**：不用输手机号和验证码，另一台已登录的手机扫一下就能登进去
- **扫码时可以选相册里的图片**，不方便对着屏幕扫也能用
- **自带日志**：模块把关键记录写进自己的文件，需要时导出即可

适用于 **Telegram 13.2.1 – 13.4.4** 的**无混淆**构建，框架需要 LSPosed（API 102，Vector 2.2 上验证过）。

---

## 二维码登录

官方 Android 客户端只能用手机号登录。这个模块在登录页右上角 `⋮` 菜单里加了 **QR 登录**：

1. 点「QR 登录」，屏幕上出现二维码；
2. 用另一台已登录的 Telegram：**设置 → 设备 → 扫描二维码**，对着扫（也可以从相册选图）；
3. 那台手机会提示确认，确认后登录端就直接进主界面了；
4. 如果你的账号开了两步验证，登录端会自动切到 Telegram 自带的「输入两步验证密码」页面，输完即可。

细节上做过几处专门处理，保证和官方行为一致：扫码确认后二维码会自动刷新、相册扫码也能正常提交、两步验证走的是 App 自己的密码页而不是另做一套。

> 登录进不去的时候也能导出日志：登录页右上角 `⋮` → 「导出日志」，不需要先进设置。

---

## 功能

所有功能都在 **Telegram → 设置 → Tele-Fuck** 里，按分组折叠，逐项开关，改完立刻生效：

| 分组 | 数量 | 一些例子 |
|---|---|---|
| 解锁与媒体 | 10 | 本地会员展示、禁用安全窗口、解除复制与保存限制、发送更大的图片 |
| 消息与隐私 | 8 | 禁止分享手机号、禁止检查更新、同时删除对方消息、防撤回 |
| 时间与资料 | 8 | 时间精确到秒、频道加入时间、资料页显示 ID、完整简介 |
| 界面 | 8 | 高亮管理员头衔、显示消息 ID、始终显示下载按钮、禁用振动 |
| 发送与输入 | 9 | 各类「发送前确认」、默认静音、禁用链接预览 |

完整清单见 [docs/FEATURES.md](docs/FEATURES.md)。

---

## 安装

1. 安装 APK，在 LSPosed / Vector 里启用模块；
2. 作用域勾选 Telegram 主版或 web 版：主版 / 华为版同为 `org.telegram.messenger`，web 版为 `org.telegram.messenger.web`（共三个客户端、两个包名）；
3. 强制停止 Telegram 再打开；
4. Telegram → 设置 → Tele-Fuck → 按需打开功能。

---

## 日志

- 模块按「平台 + 账号」分文件记录（主版/web 版、账号 1/账号 2 互不混淆）；
- **Telegram 里**：设置 → Tele-Fuck → 导出日志；登录页 `⋮` 里也有，没登录时用这个；
- **模块 App 里**：点「导出日志」，会把日志合并成一个文件，文件名自动填好，位置自己选。

---

## 兼容性

| 项 | 说明 |
|---|---|
| Telegram | 13.2.1 – 13.4.4；更低版本部分功能会自动跳过 |
| 框架 | LSPosed / Vector，libxposed API 102 |
| 构建 | 需要无混淆的 Telegram（R8 关闭），混淆版类名会被改写、功能失效 |

---

## 构建

仓库自带 GitHub Actions：推送到 `main` 会自动构建 APK 并上传到 Actions 产物；打 `v*` 标签会创建 Release 并附上 APK。

本地构建需要 JDK 17 和 Android SDK（build-tools 36、platform android-36）：

```powershell
powershell -ExecutionPolicy Bypass -File .\build.ps1
powershell -ExecutionPolicy Bypass -File .\test\run-tests.ps1
```

产物在 `out/Tele-Fuck-<版本>.apk`。版本号在 `version.properties` 里，
`CHANGELOG.md` 会在构建时打进 App，右上角「更新日志」可以直接看。

### 签名

仓库**不包含**签名密钥。首次运行 `build.ps1` 时会在 `keys/` 下自动生成一个自签名密钥
（路径、别名、密码都在脚本顶部或 `keys/signing.properties` 里，`keys/` 已在 `.gitignore` 中）。
自己发布请换成你自己的密钥，换密钥后用户需要卸载重装。

本仓库构建出的 APK 用下面这把密钥签名（方便核对是不是同一来源）：

```
SHA-256: 8C:34:9F:A4:CC:42:11:84:17:2F:FA:F2:18:EC:0B:3F:90:C5:F9:4B:6A:EB:A4:45:F2:82:2B:63:64:39:01:28
```

---

## 已知限制

- 「本地会员」只改客户端展示，服务器校验的能力（上传上限、云端翻译等）仍会被拒绝；
- 防撤回能保住本机已有的消息，被撤回的消息会淡化显示并在右下角标红「已删除」；服务器已删的内容重新登录后仍找不回；
- 设置面板是自绘界面，外观和 Telegram 原生页面不完全一样。

## 更新日志

见 [CHANGELOG.md](CHANGELOG.md)。
