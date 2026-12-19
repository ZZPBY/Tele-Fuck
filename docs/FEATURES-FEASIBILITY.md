# Tele-Fuck 期望功能可行性报告（41 项）

- **日期**：2026-12-06
- **问题**：`功能开发.txt` 里的 41 项期望功能，在 Tele-Fuck（LSPosed / libxposed API 102）里哪些能做、怎么做、代价多大。
- **参考实现**：本文基于 `TAuxiliary 13.4.1.4`（`TAuxiliary-13.4.1.4_a0eb9357.apk`）反编译并**解密全部字符串**，行号均以 13.4.1.4 产物为准。
  2026-12-19 起 `.Tool/参考apk/` 已更新为 **TAuxiliary 13.4.6.5**（`TAuxiliary-13.4.6.5_5b27e743.apk`）；新反编译/解密产物在 `.Tool/out/TAuxiliary-13465/{src,_dec,_res}`（13.4.6.2 的 `TAuxiliary-13462*`、13.4.1.4 的 `TAuxiliary*` 均保留，不要混用）；`.Tool/out/TAuxiliary_dec/` 仍是 13.4.1.4 的解密产物。
- **核对基准**：Telegram 13.4.4 / 7407 官方源码（`telegram/Telegram-Android/TMessagesProj/src/main/java/`）。
- **分组明细**：[G1 解锁与媒体](feasibility/01-unlock-media.md) · [G2 发送确认](feasibility/02-confirm-send.md) · [G3 时间与资料](feasibility/03-time-profile.md) · [G4 消息与隐私](feasibility/04-message-privacy.md) · [G5 界面与输入](feasibility/05-ui-input.md)
- **原始清单**：[`FEATURES-REQUESTED.md`](FEATURES-REQUESTED.md)（41 项逐条 + 结论，本文的「序号」= 该清单行号）

---

## 0. 结论速览

> **2026-12-06 更新：41 项已全部实装**（模块 `13.4.4-4`，支持 Telegram 13.2.1 – 13.4.4）。
> 每项一个开关，入口在 Telegram 设置里的「Tele-Fuck」一行。
> 实现明细见 [`FEATURES.md`](FEATURES.md)，版本范围见 [`VERSION-SUPPORT.md`](VERSION-SUPPORT.md)。
> 下表保留可行性分析阶段的结论，作为「为什么这么实现」的依据。
>
> **2026-12-19 追加（不在 41 项清单内）**：首次进入 Telegram 的免责声明门禁（`core/DisclaimerGate`，
> 参考 TAuxiliary 的 `AppDisclaimer` 但改为必须手动输入确认语）与强制开启的「禁止 Telegram 上传日志」
> （`disableTelegramUploadLogs`，参考 TAuxiliary 13.4.6.5 的 `C1487 DisableTelegramUploadCrashes`）。
> 明细见 [`FEATURES.md`](FEATURES.md) §6.1 与 §8。

| 结论 | 数量 | 含义 |
|---|---|---|
| ✅ 直接可做 | **21** | 锚点存在、逻辑独立；多数是一条 Hook + 改一个值/返回值 |
| 🟡 可做，有成本 | **18** | 要自建 UI、要多个锚点联动、或参考锚点在 13.4.4 已漂移需换锚点 |
| ⚠️ 可做，有副作用 | **2** | 能实现，但会连带影响其它功能，建议默认关闭 |
| ❌ 不可行 | **0** | —— |

**一句话**：41 项**全部**落在 Telegram 客户端可改范围，没有一项必须依赖服务器放行；其中 21 项是「小改动、可立即排期」，18 项是「中等工程、需要设计与测试」，2 项建议做成可选开关，1 项（防撤回）本身就是一个独立子项目。

需要提前接受的两个前提：

1. **只支持无混淆构建**（现状未变）。所有锚点都是类名/方法名，官方商店包开 R8 后全部失效。
2. **版本范围要重新声明**。现有 10.12.0 – 13.4.4 是对**当前 8 个 Hook** 逐版本核对过的；再加 30 多个锚点后，同一声明不再成立。建议先把「已验证」收缩到 13.4.4，其余版本靠逐条 try/catch 降级，再逐步往上补验。

---

## 1. 判断方法与证据来源

| 步骤 | 做法 |
|---|---|
| 参考实现怎么读 | TAuxiliary 把类名/方法名/偏好键全部藏在 `C1128.m2592(b64, b64)`（base64 + 循环 XOR）里。写了 [`decrypt-auxiliary.ps1`](../../.Tool/tools/decrypt-auxiliary.ps1) 全量解密 **11084 条字符串、0 失败**，产出可读的 `tele-fuck/.Tool/out/TAuxiliary_dec/`（原反编译目录保留不动） |
| 功能怎么定位 | `defpackage/h1.java` 是「功能键 → 处理类」注册表（113 项）；`defpackage/i8.java` 是设置界面注册表，把中文标题与功能键绑定 —— 41 项里 33 项能在这两张表里直接对上，5 项是「无独立处理类、行为写在聚合 Hook 里」，3 项（含「发送更大的图片」）参考实现根本没有或只有近似项 |
| 锚点怎么核对 | 逐条到 Telegram 13.4.4 源码里找对应类/方法/字段，本文与各组文档里所有 `Xxx.java:行号` 都是实际读到的位置 |
| 现状基线 | `test/run-tests.ps1` 复跑：**passed=27 failed=0**，现有 8 个 Hook 正常 |

参考实现是 **13.4.1.4**、我们是 **13.4.4**，凡是锚点漂移的地方各组文档都单独标了出来（见 §3.4）。

---

## 2. 41 项总表

> 「核心锚点」是 13.4.4 已核对过的落点（缩写：`MC`=MessagesController、`CA`=ChatActivity、`CMC`=ChatMessageCell、`CAEV`=ChatActivityEnterView、`LC`=LocaleController、`SMH`=SendMessagesHelper）。
> **序号 = [`FEATURES-REQUESTED.md`](FEATURES-REQUESTED.md) 的行号**（按结论分组排列，不按原顺序）。
> 详细证据（参考实现装了什么、源码片段、移植写法）看各组文档。

### 2.1 ✅ 直接可做（21 项）

| # | 功能 | 核心锚点（13.4.4） | 成本 / 备注 |
|---|---|---|---|
| 1 | 禁用安全窗口 | `Window#setFlags`、`WindowManagerImpl#addView/updateViewLayout`、`SurfaceView#setSecure` → 清 `FLAG_SECURE(0x2000)` | 4 条 Hook，全是改参放行，无 UI。锚点是 Android framework（不在 Telegram 源码内）；**副作用**：截图/录屏保护全局失效，Passcode、支付页也一起放开 |
| 2 | 本地会员 | `UserConfig#isPremium:575`、`hasPremiumOnAccounts:116`、`MC#premiumFeaturesBlocked:584`、`premiumPurchaseBlocked:587`、`isPremiumUser:763`、`StoriesController#isPremium:4309` | **已实现 3 个**（`isPremium` / `premiumFeaturesBlocked` / `isSponsoredDisabled` + 字段强制），补齐剩下 4 个即可完整 |
| 3 | 禁用动态保存限制 | `PeerStoriesView#updatePosition:4953`（after）→ `allowShare=true`、`unsupported=false` | 1 条 after 钩子 + 写 2 个字段。坑：after 只能影响「之后构建」的菜单，改不了同方法内已设好的分享按钮 |
| 38 | 始终显示私密媒体按钮 | `PhotoViewer#onPhotoShow:14010`（after）→ `captionEdit.setTimerVisible(true,false)` | 1 条 after + 反射字段；13.4.4 新增 `topCaptionEdit:994`，**两个实例都要处理** |
| 6 | 向下翻页前确认 | `CA#onPageDownClicked:11298` | 单锚点、public、无参；取消=不 proceed，确认=ORIGIN 重放。全表最干净的一项之一 |
| 31 | 默认禁用链接预览 | `SMH#sendMessage(SendMessageParams):4441` → `searchLinks=false`、`mediaWebPage=null` | 一条锚点覆盖全部发送路径，比参考实现那套「3 处 Hook + TextWatcher」干净 |
| 32 | 发送消息前确认 | `CAEV#sendMessageInternal:11780`（`args[4]`=`allowConfirm`） | 参数表与参考完全一致；必须照抄 `allowConfirm` 判据，否则付费消息会二次弹窗 |
| 33 | 发送 Bot 指令前确认 | `CAEV#setCommand:14394`（13.4.4 是 4 参，`args[0..2]` 索引仍对应） | 需复刻「仅超级群」判据，私聊/机器人界面不弹，正合预期 |
| 37 | 默认静音发送消息 | `SMH#sendMessage(SendMessageParams):4441` → `notify=false` → `newMsg.silent` | 1 条 before + 1 个开关；服务器接受 `silent` 标志，无被拒风险 |
| 8 | 加入频道时间精确到秒 | `LC#formatJoined:2926` | 单静态方法出口；13.4.4 已自带 `getFormatterDayWithSeconds():102`，换时间片段即可，**别照抄参考实现整串重写**（会丢「今天/昨天」本地化） |
| 22 | 对话内时间精确到秒 | `CMC#timeString:15667`（比参考的 `measureTime:15696` 更稳） | 参考实现在 `measureTime` 后手工补宽度，13.4.4 改挂 `timeString` 后宿主自己量宽度，省掉脆弱逻辑 |
| 28 | 受限时间精确到秒 | `LC#formatDateForBan:2847` | 只换时间片段。参考实现此处**复用了「加入频道」文案**（复制粘贴 bug），移植别照抄 |
| 41 | 最后上线时间精确到秒 | `LC#formatDateOnline:2634` | 注意 `madeShorter` 是出参，别乱改；能否显示仍取决于对方是否公开上线状态 |
| 7 | 禁止分享我的手机号码 | `ContactAddActivity#fillItems:531` → `checkShare=false` | 1 条 before 置 false；用户仍可手动勾选（与「默认不分享」语义一致） |
| 11 | 禁止双击表情回应 | `CA#selectReaction:34460`（第 8 参 `fromDoubleTap`）、`MessageObject#selectReaction:12759`（第 3 参） | 双击路径全传 true（`:2029/2042`），长按传 false（`:33802`）→ 只杀双击 |
| 15 | 隐藏代理赞助商 | `MC` 构造器 `:1601` + `checkPromoInfoInternal:8923` + `addDialogToItsFolder:20839` | 3 条 Hook，只动本地字段/列表，无上行请求 |
| 29 | 最近贴纸数量 | `MC` 构造器 `:1634` / `updateConfig:3558` / `MediaDataController#getRecentStickers:915-925` | 纯本地。显示上限硬编码 20 在 `:920`；必须处理 `updateConfig` 用服务器值覆盖（`:3558`） |
| 13 | 高亮显示管理员头衔 | `CMC#drawNamesLayout:19469` + `adminLayout:1634` + `Theme.chat_adminPaint:2133` | 1 条 before + 复刻取色分支；参考实现**每帧**重建 StaticLayout，建议改挂 `measureTime` 只重建一次 |
| 16 | 始终显示下载按钮 | `DialogsActivity#checkUi_itemDownloadsVisibility:14063` | 1 条 before + 写 1 个 boolean（`downloadsItemVisible:508`） |
| 17 | 禁止群组人数四舍五入 | `LC#formatShortNumber:2892` | 全表最干净：3 行代码；官方自己的无障碍分支就是这么写的（`ChatAvatarContainer:1340`）。副作用是「1.2K」全部变长，可能换行 |
| 21 | 禁用即时相机 | `ChatAttachAlertPhotoLayout` 构造器 `:760` → `args[3]=false` | 参数位 1:1 对上（`args[3]`=`needCamera`），13.4.4 只有一个构造器 |

### 2.2 🟡 可做，有成本（18 项）

| # | 功能 | 核心锚点（13.4.4） | 成本 / 备注 |
|---|---|---|---|
| 4 | 禁用打开对话限制 | `MC#checkCanOpenChat:21035` / `showCantOpenAlert:21009` / `openChatOrProfileWith:21147` + `CA#onDialogDismiss:29070` / `didReceivedNotification:21788` | 5 锚点 + 自建 AlertDialog；打开是客户端门禁，服务器仍可能拒绝内容。**注意**参考实现的 `openChatOrProfileWith` 钩子没有 `setResult`，照抄会二次导航 |
| 10 | 解除复制和保存限制 | `MessageObject#canForwardMessage:11990`、`CA#hasSelectedNoforwardsMessage:12861`、`SharedMediaLayout#hasNoforwardsMessage:3706`、`MC#isChatNoForwards:4575/4588`、`PhotoViewer#setIsAboutToSwitchToIndex:14627` | 参考的 5 条**会漏**：13.4.4 还有直读 `noforwards`（`CA:47222`）和 `isUserNoForwards`（`:4596/4600`）的路径；转发本身仍由服务器判定 |
| 30 | 发送更大的图片 | `AndroidUtilities#getPhotoSize:3153`（原生 1280/2560 两档）、`SMH:632-662/9404-9418` | 2560px + JPEG99 是客户端能强制到的上限；**再大由服务器重编码**，不可控。参考实现只有「始终高质量」，没有「更大」这个档 |
| 39 | 自定义私密媒体删除时间 | `CaptionPhotoViewer` 构造 `:44` + `changeTimer:152-179`（私有，用 `getInvoker`） | 一条构造钩子拿到入口，但要把 timer 弹窗用自建 UI 复刻（菜单 + NumberPicker），约百余行 |
| 5 | 加入聊天前确认 | `CA#createView:3630` / `updateBottomOverlay:29158` + `TopicsFragment:404/2534` | 参考用「把按钮文字换成标记串 + 包 listener」的绕法，会改掉用户可见文案；更稳的是改锚 `MC#addUserToChat`，但要顺带回滚进度圈 |
| 24 | 发送 GIF 或贴图前确认 | `CAEV#onStickerSelected:17369` + 运行时取 `EmojiView.delegate` 再 hook `onGifSelected(9 参):17022` | 贴纸一条就够；GIF 的锚点类名不可预知，必须运行时拿匿名 delegate 类；13.4.4 有 7 参/9 参两个重载，**只能 hook 9 参**，否则一次点击弹两次 |
| 35 | 发送语音/录像前确认 | 语音：`MediaController#stopRecording:5512`；录像：`InstantCameraView2#send:497` | 语音一锚点即可；**录像的参考锚点在 13.4.4 已不存在**（委托接口搬到 `CAEV:290`，`:328` 是抽象方法无法 hook），必须换锚点 |
| 36 | 静音发送消息 | `CAEV` 构造 `:3941` + `updateScheduleButton:15788` + `SMH#sendMessage:4441` | 要把「按会话静音」按钮从「仅频道管理员可见」放开到所有会话；坑在 EnterView 每次发送都会覆写 `silent_<dialog_id>`（`:11794`），粘性静音必须在发送参数层覆盖 |
| 23 | 浮动日期后附上具体时间 | `ChatActionCell#setCustomDate:586` + `updateTextInternal:609` | 要反射 3 个私有字段 + 调私有方法；`scheduled=true` 时原分支的 `MessageScheduledOn` 前缀会被吞掉，得自己补。**不建议**改全局 `formatDateChat`（影响 28 处） |
| 26 | 在资料页显示 ID | `ProfileActivity:2550/11680/8696/9130/9197`（5 钩联动） | 锚点不缺，成本全在「手工布局 + 动画对位」：13.4.4 头部动画重写过，参考实现的位移公式照抄会错位 |
| 27 | 显示完整的个人简介 | `AboutLinkCell#checkTextLayout:716` | 折叠不是 TextView 的 maxLines，而是自绘 `StaticLayout`；参考实现用的 `setMoreButtonDisabled` 在 13.4.4 会被 `:722` 覆盖 → 必须换锚点 |
| 25 | 显示用户名而非手机号码 | `SettingsActivity#setInfo:524-539` / `ProfileActivity:13822` | **参考实现根本没做这一项**（`ShowUsernameInMenu` 是死字符串，无任何代码引用）；最接近的是 `hideMobile`（设置头部换 @用户名）和 `hidePhoneNumber`（整行删掉）。要用户先定「改哪个界面」 |
| 9 | 禁止 Telegram 检查更新 | `LaunchActivity#checkAppUpdate:6137` + `SharedConfig:511/776/791` + `MainTabsActivity:298/1037` | 拦更新检查很便宜；但 13.4.4 隐藏「更新条」的字段链断了（改成 `updateLayoutWrapper:151`），要另找锚点。另外 release 构建里 `checkAppUpdate` 本来就早退，收益只在 beta/standalone |
| 12 | 同时删除对方消息 | `AlertsCreator:8044-8048/8095` + `CheckBoxCell:72/504` | 改的是「删除对话框里那个复选框」的**默认勾选**，不是可见性。参考实现依赖全局 `View#setOnClickListener` + 本地化文本含 `%`，中文语言包大概率没有 `%` → 建议改挂 `AlertDialog$Builder#setView` |
| 18 | 禁止跳转到下一个频道 | `CA:6665` 匿名 `GridLayoutManagerFixed`，`scrollVerticallyBy:6804-6875`（累积在 `:6862`），触发在 `:5267-5319` | **不能靠固定 `$24`**（13.4.4 中 6665 行前已有 25 个匿名类）；要运行时枚举 `getDeclaredClasses()` 找父类匹配者。完整复刻 70 行滚动逻辑不划算，after 里把 `pullingDownOffset` 归零即可 |
| 40 | 防撤回消息 | `MC#checkDeletingTask:6332` / `processLoadedDeleteTask:6381` / `deleteMessagesByPush:15716` / `processUpdateArray:16554` | 锚点 4/4 全在。但功能 = 4 Hook + 自建 `helper.db` 两张表 + 规则引擎 + 消息存档 + 注入 UI + 记录页 ≈ **1050–1600 行**（只做拦截约 600 行）。无上行请求，但会与 pts 序列、`currentDeletingTaskMids` 生命周期冲突；**定时消息删除（`:17001`）参考实现没拦**，仍会消失。**建议单独立项** |
| 14 | 显示消息 ID | `CMC#measureTime:15696`（after）→ 追加到 `currentTimeString` | 机制成立，但 `backgroundWidth` 在同一方法里已算完，after 只补时间宽度 → 长 ID 会贴边/溢出，需要额外补宽或触发重排 |
| 19 | 禁用滑动回复时的震动反馈 | `View#performHapticFeedback(int,int)` 的 `(3,2)`；真实调用点 `CA:5197` | **参考实现名不副实**：它的门控是 `this$0 instanceof DialogsActivity`，实际只拦了「会话列表下拉归档」（`DialogsActivity:4251`），**聊天内左滑回复拦不到**。要满足字面语义必须改门控为 `ChatActivity` |

### 2.3 ⚠️ 可做，有副作用（2 项）

| # | 功能 | 核心锚点 | 风险 |
|---|---|---|---|
| 20 | 操作中禁用振动 | ① `View#performHapticFeedback(int,int)` 全拦（100+ 调用点）；② 建议改写成「动态 hook `AndroidUtilities.getVibrator():4681` 的运行时类」 | 全拦 = 键盘/表情/投票等**所有**反馈一起没（字面即如此，但用户多半只想关一类）；`SystemVibrator` 是隐藏类，直接 hook 依赖具体 ROM，且 `setResult(null)` 会让应用内振动全部静音。**建议做成可选 + 默认只关 (3,2)** |
| 34 | 禁用 录音/拍摄 按钮 | `CAEV` 构造 `:3941` + `audioVideoButtonContainer:615` | 参考用的 `removeView` 会让 `getParent()` 变 null，而 `:1195`、`:10174` 写着 `audioVideoButtonContainer.getParent().requestDisallowInterceptTouchEvent(true)` → **语音/听写路径会 NPE**。必须改成「宽高置 0、保留 parent」 |

---

## 3. 跨功能的共同工程问题

这 5 件事决定了「能不能快」，比单个功能更值得先定。

### 3.1 老 Xposed API → libxposed API 102 是机械移植，但有 4 个已知坑

参考实现用 `de.robv.android.xposed`，我们用 `io.github.libxposed.api`。已用 javap 核实 API 102 的实际能力：

| 参考实现 | API 102 写法 |
|---|---|
| `findAndHookMethod` | `hook(method).intercept(chain -> ...)` |
| `XposedBridge.hookAllMethods` / `hookAllConstructors` | **API 102 没有**，要自己遍历 `getDeclaredMethods()/getDeclaredConstructors()` |
| 改参数 | `Chain` 没有 `setArg`，必须 `chain.proceed(newArgs)` |
| 「先拦、弹窗、再放行」 | `chain` 不能跨 intercept 保存 → 用 `getInvoker(m).setType(Invoker.Type.ORIGIN).invoke(thisObj, args)` 在原方法外重放 |
| `setResult(x)` | `return x`（void 方法 `return null`） |

现有模块的 `hook(...).setId(...).setExceptionMode(PROTECTIVE).intercept(...)` 结构和「每条 Hook 独立 try/catch」可以直接复用，新增功能按同样模板加即可。

### 3.2 开关与设置：API 102 自带官方通道

这是本次核对里最有用的一条：`XposedInterface#getRemotePreferences(String)` **存在于 API 102**（javap 实测 + 源码注释「read-only in hooked apps」）。

因此不必学 TAuxiliary 那套「把设置界面注入宿主进程」的重型方案：

| 方案 | 做法 | 评价 |
|---|---|---|
| **A（推荐）** | 模块 APK 自己的 `MainActivity` 写成设置页，写 `SharedPreferences(group)`；宿主进程用 `getRemotePreferences(group)` 读 | 官方支持、改动最小；现有 `MainActivity` 正好是说明页，换成设置页即可 |
| B | 学 TAuxiliary：`MainHook extends IXposedHookLoadPackage` + 把 Activity/AndroidX 整套注入 Telegram，偏好存 Telegram 自己的 prefs（`telegram_helper_setting`） | 能力最强（可复用宿主主题），但要注入 AndroidX、`SharedPreferencesImpl` 等整套依赖——它就是为此复制了 `xrg.app.SharedPreferencesImpl`。**不建议** |
| C | 无 UI，全部硬编码开启 | 0 成本，适合先验证功能；但「最近贴纸数量」「私密媒体删除时间」这类需要数值的功能体验差 |

**建议**：阶段 0 用 A 搭好通道，所有功能都从「开关 + 默认值」读配置，避免以后返工。真正需要数值的只有 4 项（最近贴纸数、私密媒体删除时间、发送图片尺寸档、消息 ID 显示）。

### 3.3 「确认类」功能共用一个对话框骨架

6 项「…前确认」（加入聊天 / 向下翻页 / GIF 贴图 / 发送消息 / Bot 指令 / 语音录像）都是同一套路：
**before 拦下 → 弹 AlertDialog → 点 OK 后用 ORIGIN 重放原方法**。把这条链路封装成
`confirmThenRun(...)` 一次，6 项都能复用（其中「加入聊天前确认」还要额外解决「怎么拿到原点击行为」，见 §2.2 第 5 项）。

两条可用路线，选一条即可：
- **路线 1**：反射构造 `AlertDialog(Context, int, Theme.ResourcesProvider)`（`:358`）+ 反射填 `title/message/positiveButtonText/positiveButtonListener` 字段（`:137/140/217/218/219` 仍在）+ `show()`；按钮监听器必须用 `java.lang.reflect.Proxy` 实现 `AlertDialog$OnButtonClickListener`（`:231-233`）。
- **路线 2**：反射 `AlertDialog.Builder`（`setTitle/setMessage/setPositiveButton/create`），再 `BaseFragment#showDialog(Dialog):973`。更贴近官方写法。

**文案来源要分清**：`LocaleController.getString(key)` 用的是宿主资源名（`SendSticker`/`SendingGif`/`SendMessage`/`OK`/`Cancel`/`AreYouSure` 在 13.4.4 里都在）；`PageDown`/`SendCommand`/`SendVoiceMessage`/`SendVideoMessage`/`BlockedJoinRequest` 是**模块自带资源**，宿主里根本没有 → 移植时直接写自己的中文串，不要按名字 `getIdentifier`。

### 3.4 13.4.1.4 → 13.4.4 的锚点漂移清单

参考实现不是全都能照抄。逐条核出的失效/变更点：

| 参考锚点 | 13.4.4 现状 | 影响 |
|---|---|---|
| `LocaleController#formatDateLong` | **不存在**（只在 `org.telegram.plus` 包有） | 「加入频道时间」的第 2 条 Hook 不要移植 |
| `ChatActivity$ChatActivityEnterViewDelegate#needStartRecordVideo` | 接口搬到 `CAEV:290`，`:328` 是**抽象方法** | 「录像前确认」必须换锚 `InstantCameraView2#send:497` |
| `ChatActivity$24#scrollVerticallyBy` | 匿名类序号必然不同 | 「禁止跳频道」必须运行时枚举内部类 |
| `MainTabsActivity` 更新条字段 | 变成 `IUpdateLayout` / `updateLayoutWrapper:151` | 「禁止检查更新」的隐藏逻辑要换链 |
| `AboutLinkCell#setMoreButtonDisabled` | 会在 `checkTextLayout:722` 被覆盖 | 「完整简介」要改挂 `checkTextLayout` |
| `ProfileActivity` 头部动画 | 13.4.4 重写（`:8513-8520`、`:9130`、`:16050`） | 「资料页显示 ID」的位移公式要重算 |
| `ChatMessageCell` 时间串 | 新增 `timeString():15667` 可用 | 「对话内秒」有更优锚点 |
| `PhotoViewer` 字幕编辑 | 新增第二个实例 `topCaptionEdit:994` | 私密媒体两项都要处理两个实例 |

**结论**：参考实现给的是「思路 + 可用的锚点候选」，不是可直接复制的代码。每一项落地前都要在 13.4.4 源码里二次确认（各组文档已给出确认过的位置）。

### 3.5 版本支持范围要重新声明

现状 `10.12.0 – 13.4.4` 是对 8 个锚点逐版本核对的结果。加到 40+ 个锚点后：

- 建议 README 先改成「**13.4.4 已验证**；10.12.0+ 尽力而为（逐条 try/catch，失败只记日志）」；
- 关键锚点带版本守卫：例如 `isSponsoredDisabled` 从 10.12.0 起才有、`formatDateForBan`/`formatDateTime` 用 `getDeclaredMethod` + 缺失即跳过；
- 想恢复「全版本支持」的口径，就用 `.Tool/out/tg-history` 的 blobless 克隆逐版本核对锚点（这是现有 8 个 Hook 的支持范围能写死的办法）。

---

## 4. 建议的落地顺序

按「先拿到能用的 21 项，再逐个啃 🟡」排：

### 阶段 0 · 基础设施（一次性，其余全部依赖它）
1. 设置通道：`MainActivity` 设置页 + `getRemotePreferences` 读取（§3.2 方案 A）；
2. 工具方法：`hookAllMethods` / `hookAllConstructors` 的等价遍历、`ORIGIN` 重放封装、`getDeclaredField` 沿继承链查找（现有 `findField` 已有雏形）；
3. 每功能一个 `Feature` 抽象（id / 默认值 / 安装 / 失败日志），沿用「单条失败不影响其它」；
4. 对话框骨架（§3.3 路线 2）。

### 阶段 1 · 16 项「改一个值就生效」（无 UI、无副作用）
`禁用安全窗口`、`本地会员补 4 锚点`、`禁用动态保存限制`、`始终显示私密媒体按钮`、`加入频道/受限/最后上线/对话内 四个秒级时间`、`禁止分享手机号`、`禁止双击表情回应`、`隐藏代理赞助商`、`最近贴纸数量`、`高亮管理员头衔`、`始终显示下载按钮`、`禁止人数舍入`、`禁用即时相机`。

> 做完这批，模块从「只有会员」变成「有一批实用开关」，且风险最低。

### 阶段 2 · 5 项确认类（用阶段 0 的对话框骨架）
`向下翻页`、`发送消息前`、`Bot 指令前`、`默认静音`、`默认禁用链接预览`。

### 阶段 3 · 12 项中等成本，按用户价值排序逐个做
`解除复制保存` → `同时删除对方消息` → `在资料页显示 ID` → `完整简介` → `解除打开对话限制` → `禁用录音/拍摄按钮（0 尺寸版）` → `禁止检查更新` → `禁用滑动回复震动（改门控）` → `浮动日期附时间` → `显示消息 ID` → `禁止跳频道` → `静音发送消息`。

### 阶段 4 · 两个独立项目
- `防撤回消息`：单独立项（~600 行做拦截 + UI/DB ~500 行），先只做「本地保留 + 记录」，不做规则引擎；
- `自定义私密媒体删除时间`：自建 NumberPicker UI，可延后。

### 阶段 5 · 两个 ⚠️ 可选开关
`操作中禁用振动`（默认只关 `(3,2)`，全拦需二次确认）、`禁用录音/拍摄按钮`（必须用 0 尺寸方案，不能用 `removeView`）。

### 暂不建议
`发送更大的图片` —— 官方最高档就是 2560px + JPEG99，再往上由服务器重编码；可以做成「强制高质量」，但别宣传成「更大的图片」。

---

## 5. 风险清单

| 风险 | 说明 | 应对 |
|---|---|---|
| 混淆构建直接失效 | 所有锚点都是名字 | 维持现状：日志提示 + 跳过，不崩 |
| 版本漂移 | 参考实现 13.4.1.4，我们 13.4.4；上游每版都会动 | 每锚点独立 try/catch；ID 化日志（现有 `tf.xxx` 风格）方便定位 |
| 反射改私有字段/调私有方法 | `ChatMessageCell`、`PhotoViewer`、`CaptionPhotoViewer` 大量使用 | 字段缺失即跳过；`setAccessible` 失败不抛给宿主（`PROTECTIVE` 已保证） |
| 全局 Hook 的连带影响 | `View#performHapticFeedback`、`View#setOnClickListener`、`Window#setFlags` 是全局 | 尽量收窄门控；能改 Telegram 内部方法就别改 Android 框架方法（如 §2.2 #38 改门控） |
| 协议一致性 | 防撤回会与 pts / 删除任务生命周期冲突；`silent` 无风险 | 防撤回单独立项 + 灰度；`silent` 可放心做 |
| 既有测试会挂 | 现在 27 项断言基于「只有 8 个 Hook」 | 阶段 0 就把测试改成「按功能 id 断言存在性」，新增功能补对应断言 |
| 版本声明失信 | README 写着 10.12.0–13.4.4 | 按 §3.5 先收缩口径，再逐步补验 |

---

## 6. 附录：证据索引

| 内容 | 位置 |
|---|---|
| 解密脚本（可复现） | [`tele-fuck/.Tool/tools/decrypt-auxiliary.ps1`](../../.Tool/tools/decrypt-auxiliary.ps1) |
| 可读的参考实现 | `tele-fuck/.Tool/out/TAuxiliary_dec/`（1176 个文件已重写，11084 条字符串已解密） |
| 参考实现资源（中文功能名） | `tele-fuck/.Tool/out/TAuxiliary_res/res/values/strings.xml` |
| 功能键注册表 | `TAuxiliary_dec/defpackage/h1.java` |
| 设置界面注册表 | `TAuxiliary_dec/defpackage/i8.java` |
| 分析口径说明 | [`tele-fuck/.Tool/out/ANALYSIS-BRIEF.md`](../../.Tool/out/ANALYSIS-BRIEF.md) |
| 分组明细 | `tele-fuck/Tele-fuck/docs/feasibility/0{1..5}-*.md` |
| 现有 Hook 明细 | [`docs/HOOKS.md`](HOOKS.md) |

> 本文与各组文档里的所有行号都是实际读到的位置；参考实现是 13.4.1.4、宿主基准是 13.4.4，凡对不上的地方都已如实标注，没有推测。
