# 功能明细（47 项 = 44 个可见开关 + 3 个隐藏能力）

每项一行：**锚点**是 Telegram 13.4.4 / 13.4.6 上实际 Hook 的位置（`类#方法`），
**条数**是安装的锚点数量。可开关的 Hook 内部都用 `hooks.on(id)` 实时判断开关，关掉即等价原生行为；
强制开启的隐藏能力除外。

> 版本：模块 13.4.6-2，支持 Telegram **13.2.1 – 13.4.6**（无混淆构建）。
> 锚点存在性逐版本核对见 [`VERSION-SUPPORT.md`](VERSION-SUPPORT.md)。

## 1. 解锁与媒体（`GROUP_UNLOCK`）

| 功能 | id | 默认 | 锚点 | 条数 |
|---|---|---|---|---|
| 本地会员 | `localTelegramPremium` | 开 | `UserConfig#isPremium` / `#getCurrentUser` / `#setCurrentUser` / `#checkPremiumSelf` / `#hasPremiumOnAccounts`、`MessagesController#premiumFeaturesBlocked` / `#premiumPurchaseBlocked` / `#isSponsoredDisabled` / `#isPremiumUser` / `#putUser(2,3)`、`StoriesController#isPremium(long)` | 12 |
| 隐藏「新闻」底栏 | `hideNewsTab` | 关 | `MessagesController#newsFeedAllowed`（恒 false）；切换开关后重发 `NotificationCenter#currentUserPremiumStatusChanged`，让已打开的主页立即重算底栏（13.4.0+，更早版本自动跳过） | 1 |
| 禁用安全窗口 | `disableSecurityWindows` | 开 | `Window#setFlags`、`Window#setAttributes`、`WindowManagerImpl#addView` / `#updateViewLayout`、`SurfaceView#setSecure` | 5 |
| 禁用动态保存限制 | `disableStoriesSaveRestriction` | 开 | `PeerStoriesView#updatePosition`（after：`unsupported=false`、`allowShare=true`） | 1 |
| 禁用打开对话限制 | `disableOpenDialogRestriction` | 开 | `MessagesController#getRestrictionReason`（恒 null，主机制）、`#checkCanOpenChat`、`#showCantOpenAlert`；`ChatActivity#onDialogDismiss`、`#didReceivedNotification` | 5 |
| 解除复制和保存限制 | `disableCopyAndSaveRestriction` | 开 | `MessageObject#canForwardMessage`、`ChatActivity#hasSelectedNoforwardsMessage`、`SharedMediaLayout#hasNoforwardsMessage`、`MessagesController#isChatNoForwards`（全部重载）/ `#isPeerNoForwards` / `#isUserNoForwards`（全部重载）、`PhotoViewer#setIsAboutToSwitchToIndex`、`MessageObject` 构造器 | 8 |
| 发送更大的图片 | `sendLargerImages` | 开 | `MediaController$MediaEditState#isHighQuality` → true、`SendMessagesHelper#generatePhotoSizes` 强制高质量 | 2 |
| 始终显示私密媒体按钮 | `alwaysShowSecretMediaTimerButton` | 开 | `PhotoViewer#onPhotoShow(9 参)`（after：`captionEdit` 与 `topCaptionEdit` 都 `setTimerVisible(true,false)`） | 1 |
| 自定义私密媒体删除时间 | `addSecretMediaCustomTimeOption` | 关 | `CaptionPhotoViewer` 构造器（after：重设 `timerButton` 监听，自建 1–60 秒输入） | 1 |

**风险/边界**
- 安全窗口：全局取消截图/录屏保护（Passcode、支付页也会放开），这是功能本意。
- 打开对话限制：服务器封禁的内容仍打不开；`getRestrictionReason → null` 是主机制，因此没有重写
  `openChatOrProfileWith`，避免二次导航。
- 解除复制/保存：比参考实现多补了私聊（`isPeerNoForwards`/`isUserNoForwards`）与消息级
  （`messageOwner.noforwards`）共 3 条，否则 13.4.4 的直接读字段路径会漏。**转发仍由服务器判定**。
- 更大的图片：刻意没 Hook `AndroidUtilities#getPhotoSize(boolean)`（会连带 135 处缩略图按 2560 加载），
  上限就是官方高质量档 2560px / JPEG99。
- 私密媒体按钮：限定私聊（含密聊/机器人/收藏夹），群/频道保持原生。
- 隐藏「新闻」底栏：只改 `newsFeedAllowed()` 的返回值，底栏、News 频道入口、通话页会一起按「没有新闻」处理（与未开本地会员时一致）；13.4.0 起才有 `news_feed`，更低版本该功能自动跳过。

## 2. 消息与隐私（`GROUP_MESSAGE`）

| 功能 | id | 默认 | 锚点 | 条数 |
|---|---|---|---|---|
| 禁止分享我的手机号码 | `disableAddContactShareMyPhoneNumber` | 开 | `ContactAddActivity#fillItems`（before：`checkShare=false`） | 1 |
| 禁止 Telegram 检查更新 | `disableTelegramToCheckForUpdate` | 开 | `LaunchActivity#checkAppUpdate`、`SharedConfig#setNewAppVersionAvailable` / `#loadConfig`、`MainTabsActivity#updateLayout` / `#didReceivedNotification` | 5 |
| 禁止双击表情回应 | `disableDoubleTapSelectReaction` | 开 | `ChatActivity#selectReaction`（`fromDoubleTap==true`）、`MessageObject#selectReaction` | 2 |
| 同时删除对方消息 | `deleteMessagesOptionAlso` | 关 | `AlertsCreator#createDeleteMessagesAlert` + `AlertDialog$Builder#setView`（作用域内勾选复选框并置位） | 2 |
| 隐藏代理赞助商 | `hideProxySponsor` | 开 | `MessagesController(int)` 构造器、`#checkPromoInfoInternal`、`#addDialogToItsFolder` | 3 |
| 禁止跳转到下一个频道 | `disableJumpingToNextChannel` | 开 | `ChatActivity#animateToNextChat`、匿名 `GridLayoutManagerFixed#scrollVerticallyBy`（运行时枚举内部类，不写死 `$N`） | 2 |
| 最近贴纸数量 | `customRecentStickersNumber` | 开 | `MessagesController(int)` 构造器、`#updateConfig`、`MediaDataController#getRecentStickers` | 3 |
| 防撤回消息 | `blockRecallMessage` | 开 | `MessagesController#processUpdateArray`、`#deleteMessagesByPush`、`#checkDeletingTask`、`#processLoadedDeleteTask`、`ChatMessageCell#measureTime`、`#onDraw` | 6 |

**风险/边界**
- 检查更新：release 构建里 `checkAppUpdate` 本来就早退，收益主要在 beta/standalone。
- 同时删除对方消息：改的是删除确认框里复选框的**默认勾选**；`View.mListenerInfo` 读不到监听器时
  退回 `performClick()`，两路都失败则保持未勾选（宁可不生效也不误导）。
- 防撤回：**最小可用版**——拦下 3 类删除更新 + 推送删除 + 自己的删除任务循环，消息在本地列表
  不再消失；视觉上在**原生时间行**标红「已撤回」，并沿宿主 `currentBackgroundDrawable.makePath()`
  得到的**气泡 Path** 画一圈主题红色细边（边缘/圆角/尾巴都紧贴气泡，不是矩形蒙层）。这两个标记只看
  `BLOCKED` 记录、**不受开关影响**：关掉开关后已拦下的旧消息仍会标记，新撤回则恢复原生删除。
  （消息本体留在本地库里，重启不丢；记录清单也按账号落盘到 `TeleFuckData/blockrecall-a<账号>.tsv`）；
  无规则引擎、无记录页；`TL_updateDeleteScheduledMessages`
  （删已排期消息）未拦；媒体清理任务（media=1）照常执行。
- 最近贴纸数量：数量是类内常量 `COUNT=100`，显示与存储上限一起放开（默认硬上限是 20）。

## 3. 时间与资料（`GROUP_TIME`）

| 功能 | id | 默认 | 锚点 | 条数 |
|---|---|---|---|---|
| 其他用户订阅加入频道时间精确到秒 | `customFormatDateJoined` | 开 | `LocaleController#formatJoined(long)` | 1 |
| 在对话中显示时间精确到秒 | `addSecondsToTime` | 开 | `ChatMessageCell#timeString(...)`（**13.2.1+**） | 1 |
| 在浮动日期后附上具体时间 | `setCustomDateAndTime` | 开 | `ChatActionCell#setCustomDate(int,boolean,boolean)`（before：写 `customDate`/`customText` 后跳过原方法） | 1 |
| 点击消息时间显示详细信息 | `showTimeHint` | 关 | `ChatMessageCell#checkDateMotionEvent(MotionEvent)`（开启时让非导入消息的时间可点，抬起后弹出宿主 `HintView2`：精确到秒的原始发送时间 / 编辑时间 / 转发来源时间；导入的转发保持原生提示） | 1 |
| 受限时间精确到秒 | `customFormatDateBan` | 开 | `LocaleController#formatDateForBan(long)` | 1 |
| 最后上线时间精确到秒 | `customFormatDateOnline` | 开 | `LocaleController#formatDateOnline(long,boolean[])`（不动 `madeShorter` 出参） | 1 |
| 在资料页显示 ID | `showIdInProfile` | 开 | `ProfileActivity#createView` / `#updateProfileData` / `#needLayout` | 3 |
| 显示完整的个人简介以及信息 | `showFullBio` | 开 | `AboutLinkCell#checkTextLayout(int,boolean)`（强制展开，替换参考实现被 13.4.4 覆盖的写法） | 1 |
| 显示用户名而非手机号码 | `showUsernameInsteadOfPhone` | 开 | `SettingsActivity#setInfo(TLRPC.User)`（设置页头部换 `@username`） | 1 |

**风险/边界**
- 5 个秒级功能各挂**互不相同**的出口，复用宿主自带的 `getFormatterDay()` / `getFormatterDayWithSeconds()`，
  不自造 formatter；注入前先判「是否已带秒」，幂等。
- 点击消息时间：原生的 `checkDateMotionEvent` 只对导入转发响应；开启本功能后非导入消息也会
  进入同一套坐标判定，但抬起时弹自己的 `HintView2`（不调用宿主 `didPressTime`，避免误弹
  「导入」提示）。文本复用宿主 `LocaleController#formatPmSentDate` / `#formatPmEditedDate` /
  `#formatPmFwdDate`（13.2.1 起都有），再用同包 `TimeTexts.injectSeconds` 把时分换成时分秒；
  只在 `ChatActivity` 的默认 / 置顶 / 收藏模式生效，
  其它模式或拿不到 `HintView2` 时退回 Toast / 不拦截。编辑时间隐藏（`edit_hide`）的消息仍会
  显示 `edit_date`，与 Nagram 一致。
- 时间文本来自别的时间源（编辑时间、转发原始时间对不上）时**不改**，原样返回。
- `formatDateForBan` 修正了参考实现复用「加入频道」模板的 bug。
- 资料页 ID：只显示 `ID: <id>`，位置/透明度跟随 `onlineTextView` 实时计算；折叠进操作栏或搜索态时隐藏。

## 4. 界面（`GROUP_UI`）

| 功能 | id | 默认 | 锚点 | 条数 |
|---|---|---|---|---|
| 高亮显示管理员头衔 | `highLightAdminLabel` | 开 | `ChatMessageCell#drawNamesLayout(Canvas,float)`（before：按名字取色重建 `adminLayout`） | 1 |
| 显示消息 ID | `showMessageId` | 开 | `ChatMessageCell#measureTime(MessageObject)`（after：追加到 `currentTimeString` 并补宽） | 1 |
| 始终显示下载按钮 | `forceShowDownloadsButton` | 开 | `DialogsActivity#checkUi_itemDownloadsVisibility`（before：`downloadsItemVisible=true`） | 1 |
| 禁止群组人数四舍五入 | `disableShortNumberFormat` | 开 | `LocaleController#formatShortNumber(int,int[])`（返回完整千分位并写回 `rounded[0]`） | 1 |
| 禁用滑动回复时的震动反馈 | `plusDisableSwipeToReplyVibration` | 开 | `View#performHapticFeedback(int,int)`（命中 `(3,2)` 且接收者是聊天/会话列表时返回 false） | 1 |
| 操作中禁用振动 | `disableActionsVibrations` | 关 | `View#performHapticFeedback(int,int)`（只拦 `(3,2)` 点击反馈） | 1 |
| 禁用即时相机 | `hideInstantCamera` | 开 | `ChatAttachAlertPhotoLayout` 5 参构造器（`needCamera=false`） | 1 |
| 禁用 录音/拍摄 按钮 | `disableAudioVideoButton` | 关 | `ChatActivityEnterView` 5 参构造器（after：容器 alpha=0、吞触摸，**不动 visibility/尺寸**）、`#checkSendButton(boolean)` / `#updateRecordButton(Chat,UserFull)` / `#onResume`（after：重新同步）、`#getSendButton`（返回真实 `sendButton`） | 5 |
| 去除「所有」长按菜单的「显示未读」 | `removeShowUnreadOption` | 关 | `DialogsActivity#findDefaultDialogFilter`（开启时返回 null，长按「所有」标签的菜单不再加入「显示未读」；13.4.0+，更早版本自动跳过） | 1 |

**风险/边界**
- 两条震动功能各自独立 hook id，共存不互斥；「滑动回复震动」覆盖聊天内左滑回复与会话列表下拉归档，
  键盘点击/投票等其它 `(3,2)` 不动。
- 禁用录音/拍摄按钮**不能**把容器 `setVisibility(GONE)`：`checkSendButton` 用
  `audioVideoButtonContainer.getVisibility() == VISIBLE` 当作「有文字时显示发送按钮」的门槛，
  容器提前 GONE 会让发送按钮一起空白、点了没反应。现在保持容器的可见性/尺寸交给宿主，
  只把 `alpha` 置 0、挂一个返回 true 的 `OnTouchListener` 吞掉录音触摸；
  发送按钮 z 序在上，可见时不受影响。也不要 `removeView`：宿主有两处
  `audioVideoButtonContainer.getParent().requestDisallowInterceptTouchEvent(true)`，会 NPE。
- 禁止人数舍入：`1.2K` 全部变完整数字（阅读量/回复/投票也一起变），可能换行。
- 去除「所有」长按菜单的「显示未读」：只影响长按「所有」标签的菜单（`findDefaultDialogFilter`
  在宿主里只被这一处调用），其它文件夹标签的同类选项保持原生；若开启前已处于只看未读，
  菜单里的「显示全部聊天」也会一并隐藏，可用标签下方的横幅退出该模式。

## 5. 发送与输入（`GROUP_INPUT`）

| 功能 | id | 默认 | 锚点 | 条数 |
|---|---|---|---|---|
| 加入聊天前确认 | `confirmBeforeJoinChat` | 关 | `MessagesController#addUserToChat(...)`（只对自己的加入请求弹窗，取消后回滚进度圈） | 1 |
| 向下翻页前确认 | `confirmBeforeScrollDown` | 关 | `ChatActivity#onPageDownClicked()` | 1 |
| 发送 GIF 或贴图前确认 | `confirmBeforeSendingGif` | 关 | `ChatActivityEnterView#onStickerSelected`、`#createEmojiView`（after 取 `emojiView.delegate` 再钩 `onGifSelected(7 参)`） | 2 |
| 发送消息前确认 | `confirmBeforeSendingMessage` | 关 | `ChatActivityEnterView#sendMessageInternal(...,allowConfirm)`（只拦顶层发送） | 1 |
| 发送 Bot 指令前确认 | `confirmBeforeSendingBotCommand` | 关 | `ChatActivityEnterView#setCommand(...)`（仅超级群、非长按） | 1 |
| 发送语音/录像前确认 | `confirmBeforeSendingVoiceOrVideo` | 关 | `MediaController#stopRecording`（语音）、`InstantCameraView2#send`（录像，参考实现锚点在 13.4.4 已失效） | 2 |
| 默认禁用链接预览 | `disableLinkPreviewByDefault` | 关 | `SendMessagesHelper#sendMessage(SendMessageParams)`（清 `searchLinks`/`webPage`/`mediaWebPage`）、`ChatActivityEnterView#setWebPage` | 2 |
| 静音发送消息 | `silentSendMessage` | 关 | `ChatActivityEnterView#updateScheduleButton`（after：按会话显示静音按钮）+ `SendMessagesHelper#sendMessage`（`notify=false`） | 2 |
| 默认静音发送消息 | `defaultSilentSendMessage` | 关 | `SendMessagesHelper#sendMessage(SendMessageParams)`（`notify=false`） | 1 |

**风险/边界**
- 确认弹窗统一走「before 拦下 → 弹 `AlertDialog.Builder` → 点确定后 `Invoker.Type.ORIGIN` 重放」；
  弹窗失败（窗口 token 失效等）直接放行走原生，**绝不阻塞发送**。
- 文案全用中文常量，不依赖宿主资源名（参考实现用的 `PageDown`/`SendCommand` 等资源名宿主里不存在）。
- 「加入聊天」只覆盖 `addUserToChat`（底部 Join 按钮、资料页/共享媒体入口）；邀请链接走
  `JoinGroupAlert` 原生确认页，不经此方法。
- 贴纸在定时模式下放行（选完时间再确认）；录像与「发送消息前确认」同时开时，消息确认让位给录像确认。
- 静音发送的状态存模块自己的 `Prefs`（`tf.silent.<dialogId>`），不写 Telegram 的 `silent_` pref
  （EnterView 每次发送都会覆写它）。

---

## 6. 隐藏能力（3 项，默认开启、不在设置页显示）

隐藏能力都用 `Feature.hidden = true` 登记：仍然安装 Hook、也有偏好键与默认值，只是不占设置面板的一行。

### 6.1 禁止 Telegram 上传日志（1 项，强制开启）

| 功能 | id | 默认 | 锚点 | 条数 |
|---|---|---|---|---|
| 禁止 Telegram 上传日志 | `disableTelegramUploadLogs` | 强制开（隐藏） | `ApplicationLoader#appCenterLog(Throwable)`、`AndroidUtilities#appCenterLog(Throwable)`、`ApplicationLoader#startAppCenter(Activity)`；类存在时另钩 `FirebaseCrashlytics#setCrashlyticsCollectionEnabled(boolean)`（强制改为 false）/ `#recordException(Throwable)` / `#log(String)`、`CrashlyticsCore#logException(Throwable)`、`Crashes#trackError(...)` 全部重载 | 3 + 可选 |

- 对应参考实现 TAuxiliary 13.4.6.5 的 `DisableTelegramUploadCrashes`（`C1487`）：`hidden`、默认开启、从设置列表隐藏。
  本模块更进一步：Hook 内不读取偏好，无法通过偏好关闭。
- 只覆盖自动崩溃 / 异常上报；用户手动触发的「发送日志 / Share logs」是导出压缩包后交给系统分享，不在拦截范围。
- 前 3 条是宿主锚点，已在 13.2.1 – 13.4.6 源码核对；Firebase / App Center 属于 Telegram 打包的第三方库，
  类不存在时自动跳过，不计入宿主锚点统计（见 [`VERSION-SUPPORT.md`](VERSION-SUPPORT.md)）。

### 6.2 二维码（2 项，默认开启）

| 功能 | id | 默认 | 锚点 | 条数 |
|---|---|---|---|---|
| 登录界面 QR 登录 | `qrLoginInLoginScreen` | 开（隐藏） | `LoginActivity#createView(Context)` / `#setPage(int,boolean,Bundle,boolean)` / `#onResume` / `#onPause` / `#onFragmentDestroy`、`ApplicationLoader#processUpdate(int,TLRPC$Update)`（收到 `TL_updateLoginToken` 时重新 export）、`MessagesController#processUpdateArray(...)`（备用更新入口）、`Application#onCreate()`（启动时注入应用 Context）、`ConnectionsManager#sendRequest(TLObject,RequestDelegate,int)`（export probe 诊断）、`AndroidUtilities#getCertificateSHA256Fingerprint()`（替换为官方签名指纹，修复 `API_ID_PUBLISHED_FLOOD`）；另有 1 条**运行时**锚点：宿主的 `ActionBarMenuOnItemClick#onItemClick(int)` | 10 + 1 |
| 扫码支持本地文件 | `qrScanFromLocalFile` | 开（隐藏） | `CameraScanActivity#createView(Context)`（before：`needGalleryButton=true`）、`CameraScanActivity#tryReadQr(byte[],Size,int,int,int,Bitmap)`（after：补回宿主在开启相册按钮后跳过的 `tg://login?token=` 校验） | 2 |

**入口与弹窗（2026-12-06 对齐参考实现）**：登录页右上角 ⋮ 菜单里放「代理设置」「QR 登录」「导出日志」。
13.4.4 的 `LoginActivity` 在 `createView` 里 `actionBar.setAddToContainer(false)` 且从不把它挂进布局，
宿主登录页上**没有可见的 ActionBar**，所以模块先补挂一条透明/不可点击/无阴影的 ActionBar
（避免挡住页面自己的返回箭头），再 `createMenu() → addItem(⋮) → addSubItem(...)`；
点击由 `ActionBarMenuOnItemClick` 派发，id 用 `0x7F6A00xx` 避开宿主的 `done_button = 1`。
弹窗是自绘圆角卡片：标题「QR 登录」+ 两行灰色说明（`使用其他设备扫描二维码即可登录` /
`（设置 → 设备 → 添加设备）`）+ **居中带 Telegram 应用图标 logo 的二维码**
（`TelegramQRCodeWriter#setCenterDrawable`，hints 与 Telegram 自己的 `QRCodeBottomSheet` 相同）
+ 底部「到期时间 m:ss」每秒刷新。

**QR 登录的完整链路**（面板之外，纯运行时）：

1. 登录页右上角 ⋮ →「QR 登录」 → `auth.exportLoginToken`（`api_id`/`api_hash` 取 `BuildVars`；
   `except_ids` 填本机已登录账号；flags=27 与参考实现一致）；
2. 拿到 `token` + `expires` → `tg://login?token=<base64url>` →
   `TelegramQRCodeWriter.encode(768)` 生成二维码 → 自建 Dialog 显示；到期时间用宿主服务器时间
   换算成 `elapsedRealtime` 倒计时；
3. 服务器推 `updateLoginToken`（`ApplicationLoader#processUpdate` / `MessagesController#processUpdateArray`
   两个入口都监听）→ 重新 export，拿到带 `authorization` 的成功响应；
4. export/import 返回 `dc_id`（迁移）→ `setDefaultDatacenterId` 后重发 `auth.importLoginToken`（只试一次）；
5. 成功 → 反射调宿主 `LoginActivity#onAuthSuccess(...)`，由宿主自己走「存 user → 建会话 → 主界面」；
6. 开了两步验证（`SESSION_PASSWORD_NEEDED`）→ 自己发 `account.getPassword`，把序列化结果塞进 Bundle，
   调宿主 `setPage(VIEW_PASSWORD, …)`，之后的 SRP / 密码输入 / 成功页都由宿主处理；
7. token 到期 → 自动重新 export 刷新二维码（两次 export 至少间隔 20 秒，flood 冷却 120 秒）；
   `onPause` / `onFragmentDestroy` / 对话框关闭都会停定时器；所有异常只影响自己的 UI。

**API_ID_PUBLISHED_FLOOD（2026-12-19 定位）**：`auth.exportLoginToken` 用宿主内置的 `BuildVars.APP_ID=4`。
服务端除了 `api_id`/`api_hash`，还会看 `ConnectionsManager` 初始化时放进 `initConnection.params.data`
的 `AndroidUtilities#getCertificateSHA256Fingerprint()`。开源构建 / 第三方重签名 APK 的证书指纹对不上，
就会被回 `API_ID_PUBLISHED_FLOOD: This API id was published somewhere, you can't use it now.`。
参考插件 TAuxiliary 把该指纹固定替换成官方 Telegram 签名证书的 SHA-256（`49C152…38E1`），所以参考版
用内置 api_id 也能出码；本模块做同样处理（`QrLogin` 第 10 条锚点，`install()` 阶段即装好，早于
`ConnectionsManager` 构造）。手填自定义 API 凭据与 `QrBuiltIn` 内置凭据已于 2026-12-19 移除，
`API_ID_PUBLISHED_FLOOD` 现在只做 120 秒冷却并提示稍后再试。

**导出请求诊断（`export probe`）**：模块 hook `ConnectionsManager#sendRequest(TLObject,
RequestDelegate, int)`，对 `TL_auth_exportLoginToken` 记一行
`export probe: api_id=… hash=<api_hash 的 SHA-256 前 8 位>/len… except=… flags=…`。
只留指纹、不写 api_hash 原文；因为挂在 sendRequest 上，**其它模块发出的 export 请求也会被记录**——
和参考插件对比时，在同一个客户端里分别点两边的「QR 登录」，看两行参数是否一致即可。

**频率控制（2026-12-13）**：二维码有效期用宿主的 `ConnectionsManager#getCurrentTime()`（服务器时间）
和 `SystemClock.elapsedRealtime()` 计算，不用设备墙钟——设备时间不准时，服务端返回的 `expires`
会算成负数，旧逻辑会按 5 秒兜底并每 5 秒重发一次 `exportLoginToken`，制造大量无效 export 请求。同时：
自动重发 export 至少间隔 20 秒；命中 `API_ID_PUBLISHED_FLOOD` 后进入 120 秒冷却，
冷却期内不再自动重发，提示「稍后再试」。

**本地文件扫码**：宿主 `CameraScanActivity` 本来就有「选相册图片 → zxing 解码」的完整实现
（`galleryButton` → `PhotoAlbumPickerActivity` → `tryReadQr`），只是 `needGalleryButton` 由调用方
传参、扫码登录场景传的是 `false`。模块把它打开，并补回宿主因同一开关而跳过的 login token 校验。

## 7. 安装与开关

47 个功能在 `features/GroupXxx.create()` 里登记；`Features.all()` 汇总后：
- `TeleFuckModule` 逐个安装 Hook（每条独立 `try/catch`）；
- 设置面板按 `group` 分 5 组自动生成开关（跳过 `hidden` 的项），无需为每个功能写 UI；
- 分组标题可折叠/展开，数量显示在标题后。
- 设置入口由 `SettingsEntry` 在 `SettingsActivity#fillItems` 后插入：复用宿主 `SettingCell.Factory.of(...)` 生成与原生选项一致的「图标 + 名称 + 简介」行，固定在资料卡后的第一位；`SettingCell.Factory#bindView` 后再把图标替换为模块 App 图标（通过模块 `ApplicationInfo` 的资源读取），点击仍经 `SettingsActivity#onClick` 打开面板。

加一个新功能的步骤：在对应 `impl/<组>/` 下写一个 `Feature` 子类 → 在 `GroupXxx.create()` 里 `new` 一行
（不想让它出现在设置页就传 `hidden = true`）。

---

## 8. 首次加载免责声明（独立门禁，不计入功能数）

`core/DisclaimerGate` 在安装阶段钩住 `LaunchActivity#onCreate(Bundle)` 与 `#onDestroy()`；首次进入
Telegram 且宿主偏好里没有 `tf.disclaimer.accepted` 时，弹出自绘全屏声明页。用户必须手动输入
`DisclaimerText.CONFIRM_PHRASE`（可复制后粘贴，比对时忽略空白、常见中英文标点和大小写），
「同意并继续」才启用；弹窗不可取消，点「不同意并退出」会 `finishAffinity()`。确认后写入宿主
`telefuck` 偏好，之后不再弹出；清除 Telegram 应用数据会重新要求确认。

该门禁不进入 `Features` 列表，也没有设置开关；原文与归一化逻辑在 `core/DisclaimerText`，
JVM 测试覆盖确认语匹配、功能清单数量与强制日志拦截。
