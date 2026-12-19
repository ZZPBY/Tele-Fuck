# 版本适配范围（逐版本锚点核对）

- **结论**：模块支持 **Telegram 13.2.1 – 13.4.6**（无混淆构建）。
- **日期**：2026-12-12（2026-12-19 新增签名指纹锚点，在 HEAD 复核；同日新增
  `DialogsActivity#findDefaultDialogFilter` 锚点，已按源码核对 13.4.0 – 13.4.6；
  另新增 `ChatMessageCell#checkDateMotionEvent` 锚点，已按源码核对 13.2.1 与 13.4.4 – 13.4.6；
  同日新增免责声明门禁的 `LaunchActivity#onCreate(Bundle)` / `#onDestroy()`，以及强制日志拦截的
  `ApplicationLoader#appCenterLog(Throwable)` / `#startAppCenter(Activity)`、
  `AndroidUtilities#appCenterLog(Throwable)`，5 条新锚点已按源码核对 13.2.1 – 13.4.6）
- **判据**：47 项功能（含 2 项隐藏二维码 + 1 项强制日志拦截）与免责声明门禁共用到
  **130 个 Hook 锚点、涉及 46 个宿主类**（类 + 方法/字段）。
  13.2.1 – 13.4.4 逐版本核对过锚点存在性；13.4.6 用官方源码 HEAD（`4a0740d`，update to 13.4.6 (7421)）
  逐锚点核对，**0 缺失**。2026-12-19 新增的 `AndroidUtilities#getCertificateSHA256Fingerprint`
  只复核了 HEAD；它是 Telegram Android 多年的既有方法，更老版本未逐版本重跑。Firebase Crashlytics /
  App Center 的可选锚点属于 Telegram 打包的第三方库，类不存在时自动跳过，不计入这 130 个宿主锚点。

## 1. 为什么下限是 13.2.1

按「功能优先」定下限，而不是为了兼容老版本去砍功能或写脆弱的降级：

- 当前 130 个锚点在 **13.2.1 及以后全部存在**（本轮新增的
  `ChatMessageCell#checkDateMotionEvent` 已核对 13.2.1 与 13.4.4 – 13.4.6）；
- 13.1.1 及更早**只差 1 个锚点**：`org.telegram.ui.Cells.ChatMessageCell#timeString`，
  它是「在对话中显示时间精确到秒」用的锚点（13.2.1 起才有）。
  老版本只有 `measureTime`，要自己在 `after` 里手工补 `timeTextWidth/timeWidth`
  ——参考实现 TAuxiliary 就是这么干的，但那条路在气泡宽度已经算完之后才补，长文本会贴边。

**取舍**：与其为 13.0/13.1 保留一条易碎路径，不如把下限抬到 13.2.1，让声明范围内的功能
都是「一条正经锚点」。老版本上的这个功能也不会崩：它带 `minVersion = 130201`，
低于该版本时只记一条 `skip` 日志；其它声明了更高 `minVersion` 的功能同样跳过，其余功能照常安装。

## 2. 逐版本核对结果

核对方式（可复现，见 [`check-anchors.ps1`](../../.Tool/tools/check-anchors.ps1)）：

1. 从模块源码里抽取所有 `hooks.method/anyMethod/hookAllMethods/hookAllConstructors/cls/field`
   调用（含文件内 `static final String` 常量解析），得到 130 个唯一锚点、涉及 46 个类；
2. 对每个版本跑一次 `git grep` 扫全树，取回每个锚点成员出现的行；
3. 按「锚点所在类 → 源文件 → 该成员的匹配行」判定存在性。

仓库：`telegram/Telegram-Android`（官方浅克隆，当前 HEAD `4a0740d` = 13.4.6 / 7421）。
2026-12-12 上游同步后，原来带 14 个 tag 的 `telegram/Telegram` 浅克隆已删除；
13.2.1 – 13.4.4 的历史核对结果保留在下表和 [`anchor-matrix.tsv`](../../.Tool/out/anchor-matrix.tsv)，
13.4.6 的结果见 [`anchor-matrix-13.4.6.tsv`](../../.Tool/out/anchor-matrix-13.4.6.tsv)。

| Telegram 版本 | 缺失锚点 |
|---|---|
| v12.10.6 | 2（`ChatMessageCell#timeString`、`TelegramQRCodeWriter#setCenterDrawable`） |
| v13.0.0 (7158) | 1（同上） |
| v13.0.2 / v13.0.2 (7175) / v13.0.3 (7183) | 1（同上） |
| v13.1.0 (7229) / v13.1.1 (7237) | 1（同上） |
| **v13.2.1 (7291)** | **0** |
| v13.2.2 (7303) | 0 |
| v13.3.0 (7341) / v13.3.1 (7346) | 0 |
| v13.4.2 (7394) / v13.4.3 (7403) | 0 |
| **v13.4.4 (7407)** | **0** |
| **v13.4.6 (7421)** | **0** |

## 3. 核对的精度与边界

| 项 | 结论 |
|---|---|
| 锚点**存在性** | 13.2.1 – 13.4.6 全部逐版本核对（上表） |
| 锚点**签名（重载参数）** | 在 **13.4.4 / 13.4.6** 逐条核对；13.2.1 – 13.4.3 只核对「类里存在同名成员」 |
| 运行时行为 | 13.4.6 + Android 14 实机验证（Redmi 25102RKBEC，Telegram web）：模块加载、**47/47 功能安装**、`disclaimer gate installed (2 anchors)`、`disableTelegramUploadLogs (3 anchors)`；首次启动免责声明（复制/粘贴确认语、同意、强停重开不再弹出、不同意并退出）实测通过。本轮未在真机构造真实崩溃上传，日志拦截各入口由 JVM 用例覆盖。更早版本未逐项实机验证。每条锚点独立 `try/catch`，缺失只影响该功能 |
| 混淆构建 | 全部锚点失效，模块设计上只支持无混淆构建 |
| 13.4.6 以上 | 未验证，运行时会尝试安装并记 warning |

**为什么不把签名也逐版本对**：130 个锚点 × 十几个版本 ≈ 1500 组签名比对，其中绝大多数是
`hooks.anyMethod(类, 名字, 参数个数)` 这种按个数匹配的写法，本身对重载不敏感；
真正按精确签名写的锚点集中在 13.4.4 / 13.4.6，已经逐条对过。如果以后要放宽到 13.2.x
全量支持，再按需补签名级核对。

## 4. 代码里怎么体现

- `core/Version.java`：`MIN_SUPPORTED = 130201`、`MAX_TESTED = 130406`；
- `core/Feature.java`：每个功能可声明 `minVersion`，宿主不满足时跳过并记日志；
- 目前只有「在对话中显示时间精确到秒」声明了 `minVersion = 130201`（原因见 §1）；
  「隐藏「新闻」底栏」与「去除「所有」长按菜单的「显示未读」」声明了 `minVersion = 130400`
  （`newsFeedAllowed` 与长按标签菜单的「显示未读」都从 13.4.0 起才有，13.2.1 – 13.3.x 只记 skip）；
- 版本日志：`Telegram 13.4.6 (module supports 13.2.1+)`，超出范围会打 warning 但仍尝试安装。

## 5. 复现方式

```powershell
# 默认仓库 telegram\Telegram-Android 的 HEAD（当前 = 13.4.6 / 7421）
powershell -ExecutionPolicy Bypass -File .\.Tool\tools\check-anchors.ps1

# 指定提交 / tag（浅克隆里没有 tag 时用提交号）
powershell -ExecutionPolicy Bypass -File .\.Tool\tools\check-anchors.ps1 -Tags 4a0740d
```

输出在 `.Tool/out/anchor-matrix.tsv`（可用 `-OutFile` 改名），每行一个版本，`detail` 列写明缺失的
`类#成员(原因)@来源文件`。
