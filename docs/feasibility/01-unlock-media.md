# G1「解锁与媒体」可行性分析（8 项）

- **本项目**：`tele-fuck/Tele-fuck/`（libxposed API 102，当前 8 条 Hook 只做「本地会员」；无设置界面）
- **参考实现**：TAuxiliary 13.4.1.4 反编译 + 已解密字符串（`tele-fuck/.Tool/out/TAuxiliary_dec/`）
- **目标宿主**：Telegram 13.4.4 / 7407（`telegram/Telegram-Android/TMessagesProj/src/main/java/`）
- 本文只写分析与建议，不改任何源码。所有行号均来自上述两个代码库的实际读取。

---

## 0. 读法校正与前提

### 0.1 钩子语义校正（简报 §3 已同步勘误，此处再记录一次）

早期共享简报把 `b1` 的 `mo26` / `mo32` 写反了，实际代码是：

```java
// tele-fuck/.Tool/out/TAuxiliary_dec/defpackage/b1.java:24-45
public final void afterHookedMethod(MethodHookParam p) { mo32(p); }   // after
public final void beforeHookedMethod(MethodHookParam p) { mo26(p); }  // before
```

所以：**`mo26` = before（可改参数 / `setResult` 提前返回），`mo32` = after**。
这直接影响本组的判读，例如 `C1824`（禁用动态保存限制）、`C1895`（始终高质量）、
`C1652`（私密媒体按钮）、`C0874`（自定义删除时间）覆盖的都是 `mo32`，即 **after 钩子**，
`C1461`、`C1440` 系列才是 before。下文一律按真实语义描述。

另外两个返回型钩子的语义（决定本组「拦截动作」的措辞）：

```java
// c1.java（继承 b1）：mo26（before）里 setResult(mo763(param)) —— 跳过原方法、用 mo763 的返回值替换
// d1.java（继承 c1）：mo763 直接返回构造时给的常量
//   因此 new d1(Boolean.TRUE) / d1(2560) = 「跳过原方法，直接返回该常量」
```

本组里用 `d1` 常量替换的是：`C1989` 的 4 条（isPremium / hasPremiumOnAccounts /
premiumFeaturesBlocked / premiumPurchaseBlocked）、`C1400` 的 4 条（canForwardMessage /
hasSelectedNoforwardsMessage / hasNoforwardsMessage / isChatNoForwards）、`C1895` 的
getPhotoSize；剩下用自写 `mo26`（before）里改参数或 `setResult` 的是：`C1989.C1990/C1991`、
`C1440` 系列、`C1461` 系列。`C1400.C1401`（PhotoViewer#setIsAboutToSwitchToIndex）和
`C1824/C1652/C0874/C1896` 是 after。下面的锚点表按此区分：**「常量替换」= 跳过原方法，
「before 拦截」= 执行原方法前改写/提前返回，「after」= 原方法执行完再改结果/字段**。

### 0.2 参考实现在 13.4.4 上的适配成本

| 事实 | 影响 |
|---|---|
| TAuxiliary 是 13.4.1.4，且它把类注入到 Telegram（`org.telegram.inject.*`），有自己的设置框架 | 本组多数 Hook 目标类名/方法名在 13.4.4 仍存在，可移植；但它的 UI 辅助类不能照抄 |
| 本项目是单文件模块、无设置 UI、无 SharedPreferences | 需要开关的功能都要先搭「设置界面 + 偏好存储」一次性基础设施 |
| libxposed API 102 的 `Chain` 没有 `setArg`，改参数必须 `chain.proceed(Object[])`；`getInvoker(Method)` 可调私有方法 | 下文每个功能的写法建议按此给出 |
| 13.4.4 新增了 `PhotoViewer.topCaptionEdit`（第二个 `CaptionPhotoViewer`） | 涉及私密媒体计时按钮的两项（7、8）必须同时处理两个实例 |

### 0.3 本组功能的注册与中文名（核对用）

- 功能键 → 处理类：`defpackage/h1.java:26-30`（disableSecurityWindows / disableCopyAndSaveRestriction / localTelegramPremium / disableStoriesSaveRestriction / disableOpenDialogRestriction）、`:71-72`、`:111`（alwaysSentHighQuality）。
- 中文标题/说明与功能键的绑定：`defpackage/i8.java:259-263`（私密媒体两项）、`:321-327`（安全窗口/本地会员/动态保存/打开对话）。
- `addSecretMediaCustomTimeOption` 在 `h1.java:216-223` 有特殊默认逻辑（非 Plus 构建时强制关），移植时注意它是「附加项」而不是主功能。

---

## 1. 汇总表

| 功能 | 参考实现锚点（类#方法 → 拦截动作） | Telegram 13.4.4 核对 | 结论 | 说明 |
|---|---|---|---|---|
| 禁用安全窗口 | `Window#setFlags(int,int)`→清 `0x2000`；`WindowManagerImpl#addView/updateViewLayout`→清 LayoutParams.flags 的 `0x2000`；`SurfaceView#setSecure(boolean)`→强制 false | 存在（锚点是 Android framework，不在 Telegram 源码内）；13.4.4 调用点：`FlagSecureReason.java:68/71`、`PhotoViewer.java:17588/17597`、`SecretMediaViewer.java:968/1569`、`StoryViewer.java:2883/2891/2894` | ✅ | 4 条 Hook 都是「改参数再放行」，无 UI。坑：`WindowManagerImpl` 是 hidden API，且会全局取消截图/录屏保护（本意即如此，但 Passcode、支付页也一起放开） |
| 本地会员 | `UserConfig#isPremium`→true、`UserConfig#hasPremiumOnAccounts`→true、`MessagesController#premiumFeaturesBlocked`→false、`premiumPurchaseBlocked`→false、`isPremiumUser(User)`→自己 true、`StoriesController#isPremium(long)`→自己 true | 全部存在：`UserConfig.java:575/116`、`MessagesController.java:584/587/763`、`StoriesController.java:4309` | ✅ | 本项目已实现 `isPremium`/`premiumFeaturesBlocked`/`isSponsoredDisabled` + 字段强制；只差 4 个锚点（`hasPremiumOnAccounts`/`premiumPurchaseBlocked`/`isPremiumUser`/`StoriesController#isPremium`） |
| 禁用动态保存限制 | `PeerStoriesView#updatePosition(boolean)`（after）→ `unsupported=false`、`allowShare=true` | 存在：`PeerStoriesView.java:4953`（private），字段 `allowShare`:378、`unsupported`:387；菜单门禁在 `:2072-2074` | ✅ | 一条 after 钩子 + 两个字段写；依赖的「本地会员」本项目已默认开启。坑：after 时机在方法体之后，只能影响「之后才构建」的菜单，影响不了同一方法里已经设置好的按钮可见性 |
| 禁用打开对话限制 | `checkCanOpenChat(Bundle,BaseFragment,MessageObject,Browser.Progress)`（before）→ 无 restriction_reason 时直接 true；`showCantOpenAlert(BaseFragment,String)`（before）→ 换成自建 Open/OpenProfile 对话框；`openChatOrProfileWith(User,Chat,BaseFragment,int,boolean)`（before）→ 绕开 reason 分支直接 presentFragment；`ChatActivity#onDialogDismiss(Dialog)`（before）→ 不删对话；`ChatActivity#didReceivedNotification(int,int,Object[])`（before）→ 拦截 `chatInfoCantLoad` 弹自建框 | 全部存在：`MessagesController.java:21035/21009/21147`；`ChatActivity.java:29070/21788/24021`，字段 `closeChatDialog`:448、`showCloseChatDialogLater`:449 | 🟡 | 5 个锚点 + 需要自建 AlertDialog（或简化成功效打折的 2 个锚点）；打开行为是客户端门禁，服务器仍可能拒绝内容 |
| 解除复制和保存限制 | `MessageObject#canForwardMessage()`→true；`ChatActivity#hasSelectedNoforwardsMessage()`→false；`SharedMediaLayout#hasNoforwardsMessage()`→false；`MessagesController#isChatNoForwards(Chat/long)`→false；`PhotoViewer#setIsAboutToSwitchToIndex(int,bool,bool,bool)`（after）→ galleryButton/galleryGap 可见 | 全部存在：`MessageObject.java:11990`、`ChatActivity.java:12861/48560`、`SharedMediaLayout.java:3706`、`MessagesController.java:4575/4588`、`PhotoViewer.java:14627`，字段 `galleryButton`:907、`galleryGap`:908、`isEmbedVideo`:1884 | 🟡 | 13.4.4 的复制/保存还有直接读 `messageOwner.noforwards`（`ChatActivity.java:47222`）和 `isUserNoForwards`（`:4596/4600`，参考实现没 Hook）的路径，只做参考实现那 5 条会**漏**；转发仍由服务器判定 |
| 发送更大的图片 | 无对应功能键。相近参考 `alwaysSentHighQuality`（C1895）：`AndroidUtilities#getPhotoSize(boolean)`→常量 2560；`SendMessagesHelper$SendingMediaInfo` 构造后 `highQuality=true` | 存在：`AndroidUtilities.java:3153-3169`（13.4.4 原生就有 1280/2560 两档）、`SendMessagesHelper.java:632-662/657`、`generatePhotoSizes` `:9404-9418`、`ChatActivity.java:13316-13348` | 🟡 | 官方高质量档 = 2560px + JPEG 99，客户端可强制；「比 2560 更大」没有官方档位，服务器会重编码，超出部分不可控 |
| 始终显示私密媒体按钮 | `PhotoViewer#onPhotoShow(9 参数)`（after）→ 条件满足时 `captionEdit.setTimerVisible(true,false)` | 存在：`PhotoViewer.java:14010`；字段 `captionEdit`:993、`topCaptionEdit`:994、`playerAutoStarted`:1085、`parentChatActivity`:1865、`ownImagesArrLocals`:2097；`CaptionPhotoViewer.java:334` | ✅ | 一条 after 钩子 + 反射读字段/调方法；13.4.4 必须同时处理 `topCaptionEdit`。被绕过的正是 `:14574-14586` 对「密聊/机器人/收藏夹」的排除逻辑 |
| 自定义私密媒体删除时间 | `CaptionPhotoViewer` 构造（after）→ 替换 `timerButton` 点击监听：自建菜单（∞/3/10/30/0/自定义）→ 自定义用 NumberPicker 取 1–60 秒 → 调 `changeTimer(int)` | 存在：`CaptionPhotoViewer.java:44/46/51/52-53/70/152-179/334/367` | 🟡 | 一条构造钩子即可拿到入口，但要把 Telegram 的 timer 弹窗用自建 UI 复刻（菜单 + NumberPicker 对话框），`changeTimer` 私有需 `getInvoker` 调用；约百余行 UI 代码 |

---

## 2. 逐条细节

### 2.1 禁用安全窗口（`disableSecurityWindows` / C1461）

**参考实现（13.4.1.4）**

`defpackage/C1461.java:58-67` 装了 4 条 before 钩子（`mo26`）：

| # | 锚点 | 拦截动作 |
|---|---|---|
| 1 | `Window#setFlags(int,int)` | `args[0] &= ~0x2000`（清 `FLAG_SECURE`，`FLAG_SECURE = 0x2000 = 8192`，`-8193` 即 `~0x2000`） |
| 2 | `WindowManagerImpl#addView(View, ViewGroup.LayoutParams)` | 若 `args[1]` 是 `WindowManager.LayoutParams`，清其 `flags` 的 `0x2000` |
| 3 | `WindowManagerImpl#updateViewLayout(View, ViewGroup.LayoutParams)` | 同上 |
| 4 | `SurfaceView#setSecure(boolean)` | `args[0] = FALSE` |

**Telegram 13.4.4 核对**

锚点全部是 Android framework 类，**不在 Telegram 源码里**，所以只能核对「Telegram 13.4.4 哪些地方会设置安全窗口/安全视图」：

```java
// org/telegram/messenger/FlagSecureReason.java:62-73  （活动窗口，走 addFlags/clearFlags → 内部即 setFlags）
private static void updateWindowSecure(Window window) {
    if (isSecuredNow(window)) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE);
    else                      window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
}
```

```java
// org/telegram/ui/PhotoViewer.java:17582-17597  （自定义弹窗，直接构 LayoutParams 后 addView）
if (chatActivity != null && chatActivity.getCurrentEncryptedChat() != null || ... ) {
    windowLayoutParams.flags |= WindowManager.LayoutParams.FLAG_SECURE;   // :17588
} else {
    windowLayoutParams.flags &= ~WindowManager.LayoutParams.FLAG_SECURE;
}
...
wm.addView(windowView, windowLayoutParams);                               // :17597
```

其余调用点（均已在 13.4.4 核对到）：

- `SecretMediaViewer.java:968` 置 `FLAG_SECURE`，`:1569` `wm.addView(windowView, windowLayoutParams)`（私密媒体查看器窗口）；
- `StoryViewer.java:2883/2886` `surfaceView.setSecure(...)`，`:2891/2894` 活动窗口 `clearFlags/addFlags`，`:2900/2903` 自定义窗口 flags（故事防截屏）；
- `LivePlayerView.java:465-468` 内部转调 `surfaceView.setSecure`；
- `FlagSecureReason` 使用者：`ChatActivity.java:8864`、`ChatMessageCell.java:10634`、`ProfileActivity.java:2545`、`LaunchActivity.java:453`；
- 直接 `setFlags(FLAG_SECURE, FLAG_SECURE)`：`PaymentFormActivity.java:579`、`BubbleActivity.java:72`、`ExternalActionActivity.java:82`、`PasscodeViewDialog.java:85`（`params.flags |=`）、`GroupCallActivity.java:9991`、`SecretVoicePlayer.java:243`、`TranslateAlert2.java:1045`。

**差异与坑**

1. 13.4.4 与 13.4.1.4 的框架层没有变化；`Window#setFlags` 是 `addFlags`/`clearFlags` 的共同落点（AOSP `Window.addFlags(flags) { setFlags(flags, flags); }`），所以参考实现只 Hook `setFlags` 就能覆盖 `FlagSecureReason` 的 addFlags 路径。
2. `PhotoViewer`/`SecretMediaViewer` 的弹窗不经过 `Window`，必须靠 `WindowManagerImpl#addView`（钩子 2/3）才能清掉 `LayoutParams.flags`；只有 `SurfaceView#setSecure` 则故事视频仍防截屏。四个钩子是一套，缺一不可。
3. `android.view.WindowManagerImpl` 是 hidden API（未在 Telegram 源码内，无法给 framework 行号；本次**未实机核对** Android 各版本）。若 13.4.4 的 LSPosed 环境里 `Class.forName("android.view.WindowManagerImpl")` 被 hidden API 拦截，可退回 `android.view.WindowManagerGlobal#addView(View, ViewGroup.LayoutParams, Display, Window, int)`（同样 hidden）；LSPosed 默认带 hidden API bypass，成功率高但需实测。
4. 副作用即功能本身：所有 Telegram 界面（含 Passcode 界面、支付页、私密聊天）都可被截屏/录屏，也会让 `StoryViewer`、`SecretMediaViewer` 的防截屏失效。

**libxposed API 102 写法建议**

```java
// 1) Window#setFlags：Chain 无 setArg，必须 proceed(改过的数组)
Method setFlags = Window.class.getDeclaredMethod("setFlags", int.class, int.class);
hook(setFlags).setId("tf.disableSecureWindow.setFlags")
    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
    .intercept(chain -> {
        Object[] a = chain.getArgs().toArray();
        a[0] = ((Integer) a[0]) & ~WindowManager.LayoutParams.FLAG_SECURE;
        return chain.proceed(a);
    });

// 2/3) WindowManagerImpl#addView / updateViewLayout 同一套逻辑：
//     Class<?> wmi = Class.forName("android.view.WindowManagerImpl", false, cl);
//     Method m = wmi.getDeclaredMethod("addView", View.class, ViewGroup.LayoutParams.class);
//     a[1] 是 WindowManager.LayoutParams 时 flags &= ~FLAG_SECURE，然后 chain.proceed(a)

// 4) SurfaceView#setSecure(boolean)：直接把参数改成 false 再放行
Method setSecure = SurfaceView.class.getDeclaredMethod("setSecure", boolean.class);
hook(setSecure).intercept(chain -> chain.proceed(new Object[]{Boolean.FALSE}));
```

**结论：✅ 直接可做。** 锚点稳定（公开 API + 2 个 hidden）、逻辑独立、无 UI、无偏好依赖；成本主要是「framework 类名在目标 Android 版本上的可用性」需实机验证，以及 hidden API 放行。

---

### 2.2 本地会员（`localTelegramPremium` / C1989）

**参考实现（13.4.1.4）**

`C1989.java:43-57` 一共 6 条：

| 锚点 | 拦截动作 |
|---|---|
| `UserConfig#isPremium()` | 常量替换：跳过原方法直接返回 true（`d1(TRUE)`） |
| `UserConfig#hasPremiumOnAccounts()`（static） | 常量替换：直接返回 true（`d1(TRUE)`） |
| `MessagesController#premiumFeaturesBlocked()` | 常量替换：直接返回 false（`d1(FALSE)`） |
| `MessagesController#premiumPurchaseBlocked()` | 常量替换：直接返回 false（`d1(FALSE)`） |
| `MessagesController#isPremiumUser(User)`（before 拦截，`C1990`） | 命中「自己」时 `setResult(true)` 跳过原方法；否则放行原方法（`wa.m2035` 读 `currentAccount`，`rh.m1890` = `getClientUserId()`） |
| `StoriesController#isPremium(long)`（before 拦截，`C1991`） | 命中「自己」时 `setResult(true)`，否则放行 |

**Telegram 13.4.4 核对**

```java
// UserConfig.java:575-581
public boolean isPremium() {
    TLRPC.User user = currentUser;
    if (user == null) return false;
    return user.premium;
}
// UserConfig.java:116-123
public static boolean hasPremiumOnAccounts() {
    for (int a = 0; a < MAX_ACCOUNT_COUNT; a++) {
        if (...isClientActivated() && ...getUserConfig().isPremium()) return true;
    }
    return false;
}
```

```java
// MessagesController.java:584-589
public boolean premiumFeaturesBlocked() { return config.premiumLocked.get() && !getUserConfig().isPremium(); }
public boolean premiumPurchaseBlocked() { return config.premiumLocked.get(); }

// MessagesController.java:763-765
public boolean isPremiumUser(TLRPC.User currentUser) {
    return currentUser != null && currentUser.premium && !isSupportUser(currentUser);
}

// StoriesController.java:4309-4315（private，实例方法）
private boolean isPremium(long uid) {
    TLRPC.User user = MessagesController.getInstance(currentAccount).getUser(uid);
    if (user == null) return false;
    return user.premium;
}
```

使用面（说明这些锚点并不冗余）：`hasPremiumOnAccounts()` 决定账号上限（`UserConfig.java:125-127` 3→5）、图标（`AppIconsSelectorCell.java:114`）、Lite 模式开关（`LiteMode.java:196-202`）；`premiumPurchaseBlocked()` 决定 Premium/礼物入口（`SettingsActivity.java:832`、`ProfileActivity.java:11089` 等）；`StoriesController#isPremium(uid)` 决定故事排序（`StoriesController.java:4285-4286`）。

**本项目的现状**

`TeleFuckModule.java:145-152` 已有：`isPremium`、`getCurrentUser`、`setCurrentUser`、`checkPremiumSelf`、`premiumFeaturesBlocked`、`isSponsoredDisabled`、两个 `putUser`。与参考实现相比**缺 4 条**：`hasPremiumOnAccounts`、`premiumPurchaseBlocked`、`isPremiumUser(User)`、`StoriesController#isPremium(long)`。`isSponsoredDisabled` 是参考实现没有、本项目多出来的（`MessagesController.java:22658`，13.4.4 存在）。

**差异与坑**

- `hasPremiumOnAccounts()` 是 **static**，`findAndHookMethod` 可直接 Hook（libxposed 的 `hook(Method)` 也支持静态方法）。
- `StoriesController#isPremium(long)` 是 private；Hook 之前需要 `setAccessible(true)` 或直接 `getDeclaredMethod`（libxposed 的 `hook` 接受任意 Executable，不必 `setAccessible`，但取方法本身需要）。
- 本项目的字段强制（`forcePremium`）已覆盖 `user.premium`，因此 `isPremiumUser`/`StoriesController#isPremium` 即使不 Hook 也大概率返回 true；但「自己」判断依赖 `clientUserId`，登录早期可能为 0，保留参考实现的自判断更稳。
- 这两个 before 钩子是「仅对当前账号返回 true」，不要写成全局 `isPremiumUser`→true，否则会把别人也显示成会员。

**libxposed API 102 写法建议**

```java
// 静态
hook(UserConfig.class.getDeclaredMethod("hasPremiumOnAccounts")).intercept(c -> Boolean.TRUE);
hook(UserConfig.class.getDeclaredMethod("premiumPurchaseBlocked")).intercept(c -> Boolean.FALSE);
// 仅自己（沿用参考实现语义）
hook(MessagesController.class.getDeclaredMethod("isPremiumUser", User.class)).intercept(c -> {
    Object u = c.getArg(0);
    return u != null && getUserId(u) == getClientUserId() ? Boolean.TRUE : c.proceed();
});
// StoriesController#isPremium(long)：uid == clientUserId 才 true
```

**结论：✅ 直接可做（且已实现大半）。** 只差 4 条同构 Hook，机械改写成本低；没有新 UI 需求。建议本次直接补齐，作为「本地会员」完整度对齐。

---

### 2.3 禁用动态保存限制（`disableStoriesSaveRestriction` / C1824）

**参考实现（13.4.1.4）**

`C1824.java:10-30`：**一条 after 钩子**（`mo32`）：

```
PeerStoriesView#updatePosition(boolean)  [after]
  → g1.m972(thisObject, "unsupported", false)
  → g1.m972(thisObject, "allowShare", true)
```

**Telegram 13.4.4 核对**

```java
// PeerStoriesView.java:378, 387
private boolean allowShare, allowRepost, allowShareLink;
public boolean unsupported;

// PeerStoriesView.java:4953   （private；public 无参 updatePosition() 在 :4948 转调）
private void updatePosition(boolean preload) {
    ...
    unsupported = false;                       // :4964
    ...
    if (storyItem.media instanceof TLRPC.TL_messageMediaUnsupported) {
        unsupported = true;                    // :5037
    }
    ...
    allowShare = allowShareLink = !unsupported && currentStory.storyItem != null && ... ;  // :5095
    if (allowShare) allowShare = currentStory.allowScreenshots() && currentStory.storyItem.isPublic; // :5097
    if (allowShare) allowShare = currentStory.storyItem.pinned || !StoriesUtilities.isExpired(...);  // :5100
```

保存入口（菜单在用户点「⋯」时现建，因此 after 钩子的字段值能生效）：

```java
// PeerStoriesView.java:2072-2074（CustomPopupMenu.onCreate 内，:1532）
if (!unsupported && allowShare && !currentStory.isLive) {
    if (UserConfig.getInstance(currentAccount).isPremium()) {
        ActionBarMenuItem.addItem(popupLayout, R.drawable.msg_gallery, getString(R.string.SaveToGallery), ...)
```

`saveToGallery()` 在 `:3738-3754`，本身没有额外限制（下载到本地相册）。

**差异与坑**

1. **after 时机问题**：`updatePosition(boolean)` 方法体在 `:5385` 已根据 `unsupported` 显示「不支持」容器，在 `:5525` 已根据 `allowShare` 设置分享按钮可见性；after 钩子改字段发生在这些之后，所以它**只能影响之后才构建的菜单**（`:2072` 的 SaveToGallery 项能显示），**不能**把已经隐藏的分享按钮变出来。参考实现在 13.4.1.4 上大概率也是这个效果，与功能名「保存限制」吻合。
2. 依赖「本地会员」：`:2073` 还要求 `UserConfig.isPremium()`。本项目已强制 `isPremium()=true`，所以无额外依赖；这也解释了 TAuxiliary 该功能说明里写「请先开启本地会员」。
3. `allowShare=true` 也会让 `:2072` 分支之外的下游代码（如 `checkAllowScreenshots`、分享相关路径）看到放宽后的值，属于预期副作用；`unsupported=false` 无法撤销已经显示的「不支持」容器，是本次移植可以删掉的半无效动作（或保留但别指望它生效）。
4. 服务器侧：故事保存 = 本地下载，不涉及服务器判定；没有任何协议风险。

**libxposed API 102 写法建议**

```java
Method m = PeerStoriesView.class.getDeclaredMethod("updatePosition", boolean.class);
Field unsupported = PeerStoriesView.class.getDeclaredField("unsupported");
Field allowShare = PeerStoriesView.class.getDeclaredField("allowShare");
unsupported.setAccessible(true); allowShare.setAccessible(true);
hook(m).setId("tf.storiesSaveRestriction")
    .intercept(chain -> {
        Object r = chain.proceed();          // 先让原逻辑跑完（after 语义）
        Object self = chain.getThisObject();
        try { unsupported.setBoolean(self, false); allowShare.setBoolean(self, true); } catch (Throwable ignored) {}
        return r;
    });
```

**结论：✅ 直接可做。** 一条钩子 + 两个字段写，13.4.4 锚点完全一致、无 UI、无服务器风险；唯一要接受的是「只放宽之后构建的菜单」这一 after 语义。

---

### 2.4 禁用打开对话限制（`disableOpenDialogRestriction` / C1440）

**参考实现（13.4.1.4）**

`C1440.java:312-324` 装了 5 条 **before** 钩子（`mo26`）：

| # | 锚点 | 拦截动作 |
|---|---|---|
| 1 | `MessagesController#checkCanOpenChat(Bundle, BaseFragment, MessageObject, Browser.Progress)`（`C1441`，before 拦截） | 读 bundle 的 `user_id`/`chat_id`，取 User/Chat 的 `restriction_reason`；`getRestrictionReason(...)` 为 null 时 `setResult(TRUE)`，**跳过原方法**后续所有拒绝分支 |
| 2 | `MessagesController#showCantOpenAlert(BaseFragment, String)`（`C1442`，before 拦截） | 从 `fragment` 重建 Bundle，弹**自建**对话框（OK / Open / OpenProfile）；`C1440.m2813(...)` 返回 true（已弹框）时 `setResult(null)`，**跳过原方法**、吞掉原「不可用」弹窗 |
| 3 | `MessagesController#openChatOrProfileWith(User, Chat, BaseFragment, int, boolean)`（`C1443`，before 旁路） | 在 before 里按参数自己判断分支并 `presentFragment(new ChatActivity(args))` / `ProfileActivity`（`AbstractC0939.m2337/2338/2339`）直接导航；**注意它没有 `setResult`，原方法仍会继续执行**（13.4.4 照抄会二次导航/二次弹框） |
| 4 | `ChatActivity#onDialogDismiss(Dialog)`（`C1444`，before 拦截） | 若 dismiss 的是 `closeChatDialog`，`setResult(null)` **跳过原方法** → 不执行 `deleteDialog` |
| 5 | `ChatActivity#didReceivedNotification(int,int,Object[])`（`C1445`，before 拦截） | 命中 `NotificationCenter.chatInfoCantLoad`（`w1.m1981()` 解密值）时用自建对话框代替原「Close only」弹窗（Open → `presentFragment(new ChatActivity(bundle))`，OpenProfile → `presentFragment(new ProfileActivity(bundle))`），最后 `setResult(null)` **跳过原通知处理**（`C1440.java:280`） |

**Telegram 13.4.4 核对**

```java
// MessagesController.java:21025-21035（3 个重载，参考实现挂的是 4 参）
public boolean checkCanOpenChat(Bundle bundle, BaseFragment fragment) {...}
public boolean checkCanOpenChat(Bundle bundle, BaseFragment fragment, MessageObject originalMessage) {...}
public boolean checkCanOpenChat(Bundle bundle, BaseFragment fragment, MessageObject originalMessage, Browser.Progress progress) {
    ...
    String reason = chat != null ? getRestrictionReason(chat.restriction_reason) : getRestrictionReason(user.restriction_reason); // :21057-21060
    if (reason != null) { showCantOpenAlert(fragment, reason); return false; }   // :21061-21064
    ... // 后面还有 access_hash==0 的异步加载等分支
}
```

```java
// MessagesController.java:21009  （static）
public static void showCantOpenAlert(BaseFragment fragment, String reason) {
    ... builder.setMessage(reason); fragment.showDialog(builder.create());
}
// MessagesController.java:21147-21170
public void openChatOrProfileWith(TLRPC.User user, TLRPC.Chat chat, BaseFragment fragment, int type, boolean closeLast) {
    ...
    if (reason != null) showCantOpenAlert(fragment, reason);   // 参考实现正是要绕开这里
```

```java
// ChatActivity.java:29070-29072
protected void onDialogDismiss(Dialog dialog) {
    if (closeChatDialog != null && dialog == closeChatDialog) {
        getMessagesController().deleteDialog(dialog_id, 0);
// ChatActivity.java:21788
public void didReceivedNotification(int id, int account, final Object... args)
// ChatActivity.java:24021-24055  （NotificationCenter.chatInfoCantLoad 的原始弹窗，仅 Close）
} else if (id == NotificationCenter.chatInfoCantLoad) {
    ...
    if (reason == 0) { ... ChannelCantOpenBannedByAdmin / ChannelPrivate ... }
    builder.setPositiveButton(LocaleController.getString(R.string.Close), null);
    if (showDialog(closeChatDialog = builder.create()) == null) showCloseChatDialogLater = true;
```

字段 `closeChatDialog`/`showCloseChatDialogLater` 在 `ChatActivity.java:448-449`；`Browser.Progress` 内嵌类在 `Browser.java:242`。**5 个锚点在 13.4.4 全部存在，签名也一致**（`didReceivedNotification` 的 varargs 在字节码里就是 `Object[]`）。

**差异与坑**

1. 5 条钩子中 1、2、4 很轻，3 和 5 是「重写原方法 + 自建对话框」。参考实现用 `C1557`（对 `org.telegram.ui.ActionBar.AlertDialog` 的反射包装，`C1557.java:8-11`）造对话框；本项目要自己用 `android.app.AlertDialog` 或反射 Telegram 的 `AlertDialog`，UI 保真度会下降，但功能可达。
2. `openChatOrProfileWith` 在 13.4.4 里除了 presentFragment 还有 `doNotCloseLast`、`TopicsFragment`（论坛）、`user.bot → type=1`、`closeLast && !doNotCloseLast` 等逻辑（`:21147-21193`）。参考实现的 C1443 是 13.4.1.4 的复制品，直接照抄会丢掉论坛/机器人分支；且它**没有 `setResult`**，原方法会继续执行（二次导航/二次弹框）。移植时不要整段重写，应改成「命中 `reason != null` 分支时替换为该走的分支」并显式 `setResult(null)` 跳过原方法（或用 after 钩子只补做导航）。
3. 服务器侧：`restriction_reason` 是客户端合规门禁（如「含成人内容被限制」），绕过客户端通常能看到内容；但 `TL_channelForbidden`（被封频道、`reason==0` 的 banned 分支）由服务器拒绝，打开后仍会 `chatInfoCantLoad`/空列表。因此本项「部分有效」，需要降级说明。
4. 第 5 条钩子会与 `closeChatDialog`、`showCloseChatDialogLater` 状态机耦合；若自建对话框替换了原弹窗，必须同步维护这两个字段，否则退出/重进可能状态错乱。

**libxposed API 102 写法建议**

最小可用版（省掉 3/5 的重写，风险最低）：

```java
// 1) checkCanOpenChat(4 参)：有 peer 且无 restriction_reason 时直接放行
hook(MessagesController.class.getDeclaredMethod("checkCanOpenChat", Bundle.class,
        BaseFragment.class, MessageObject.class, Browser.Progress.class))
  .intercept(chain -> {
      // 读 bundle → 拿 user/chat → getRestrictionReason(...)：为空则 Boolean.TRUE，否则 chain.proceed()
  });

// 2) showCantOpenAlert：不再弹「不可用」，改为静默（或弹自建 Open 框）
hook(MessagesController.class.getDeclaredMethod("showCantOpenAlert", BaseFragment.class, String.class))
  .intercept(chain -> null);

// 4) onDialogDismiss：命中原 closeChatDialog 时直接返回，避免删对话
hook(ChatActivity.class.getDeclaredMethod("onDialogDismiss", Dialog.class))
  .intercept(chain -> {
      if (chain.getArg(0) == getField(chain.getThisObject(), "closeChatDialog")) return null;
      return chain.proceed();
  });
```

若要做完整版：`openChatOrProfileWith` 用 before 钩子「把 reason 检查短路」比整段重写安全——例如把 `summary` 换成 `reason == null` 的等价分支；第 5 条同理改成「命中 chatInfoCantLoad 时忽略通知」，而不是接管 UI。

**结论：🟡 可做，有成本。** 5 个锚点齐全，但 3、5 两条需要自建对话框/重写方法；只做 1、2、4 的简化版成本低但效果打折（服务器拒绝的内容仍打不开）。建议排在本组后段，先做简化版验证效果再决定是否补齐 UI。

---

### 2.5 解除复制和保存限制（`disableCopyAndSaveRestriction` / C1400）

**参考实现（13.4.1.4）**

`C1400.java:33-49`：

| # | 锚点 | 拦截动作 |
|---|---|---|
| 1 | `MessageObject#canForwardMessage()` | 常量替换：跳过原方法直接返回 true（`d1(TRUE)`） |
| 2 | `ChatActivity#hasSelectedNoforwardsMessage()` | 常量替换：直接返回 false（`d1(FALSE)`） |
| 3 | `SharedMediaLayout#hasNoforwardsMessage()` | 常量替换：直接返回 false（`d1(FALSE)`） |
| 4 | `MessagesController#isChatNoForwards(...)`（`m1004` = hookAllMethods，所有重载） | 常量替换：所有重载直接返回 false（`d1(FALSE)`） |
| 5 | `PhotoViewer#setIsAboutToSwitchToIndex(int, boolean, boolean, boolean)`（after，`C1401`） | 若 `!isEmbedVideo`，把 `galleryButton`、`galleryGap` 设为 `VISIBLE`（恢复「保存到相册」入口） |

**Telegram 13.4.4 核对**

```java
// MessageObject.java:11990-11993
public boolean canForwardMessage() {
    ...
    return !(messageOwner instanceof TLRPC.TL_message_secret) && !needDrawBluredPreview() && ...
           && !isSponsored() && !messageOwner.noforwards;
}
```

```java
// ChatActivity.java:12861（private）
private boolean hasSelectedNoforwardsMessage() { ... msg.messageOwner.noforwards ... }
// ChatActivity.java:48560-48564
public boolean isPeerNoForwards() {
    return currentChat != null ? getMessagesController().isChatNoForwards(currentChat)
                               : getMessagesController().isUserNoForwards(userInfo);
}
// MessagesController.java:4575/4588
public boolean isChatNoForwards(TLRPC.Chat chat) {...}
public boolean isChatNoForwards(long chatId) {...}
// MessagesController.java:4592-4606（参考实现没 Hook 的）
public boolean isPeerNoForwards(long dialogId) {...}
public boolean isUserNoForwards(long userId) {...}
public boolean isUserNoForwards(TLRPC.UserFull userFull) { return userFull.noforwards_peer_enabled || userFull.noforwards_my_enabled; }
// SharedMediaLayout.java:3706（private）
private boolean hasNoforwardsMessage() {...}
// PhotoViewer.java:14627（4 参重载），字段 907/908/1884
private void setIsAboutToSwitchToIndex(int index, boolean init, boolean animated, boolean force) {
    ...
    if (isEmbedVideo || ... || noforwards) {           // :14912
        allowShare = false;
        galleryButton.setVisibility(View.GONE);        // :14914
        galleryGap.setVisibility(View.GONE);           // :14915
        menuItem.hideSubItem(gallery_menu_share);      // :14916
    } else { ... galleryButton VISIBLE ... }
```

**差异与坑（本组最重要的「锚点够不够」问题）**

13.4.4 的复制/保存门禁并不只经过参考实现的 5 个点：

- 单条消息的上下文菜单：`ChatActivity.java:47222` `boolean noforwards = isPeerNoForwards() || message.messageOwner.noforwards || ...`，直接读字段，`canForwardMessage()` 不参与；
- 多选模式：`:20419` `boolean noforwards = isPeerNoForwards() || hasSelectedNoforwardsMessage();`，`:20466` 用 `noforwards` 隐藏 copy；
- `canSaveSelectedMessage`（`:12857-12859`）同样直接读 `isPeerNoForwards()` + `messageOwner.noforwards`；
- 私聊的 noforwards 走 `isUserNoForwards(userInfo)`（`:4596/4600`），参考实现只 Hook 了 `isChatNoForwards`，**私聊漏掉**。

所以按参考实现原样 1:1 移植，13.4.4 上**只能部分解除**：群/频道的 noforwards 部分被 `isChatNoForwards=false` 覆盖，但消息级 `messageOwner.noforwards` 与私聊的 `isUserNoForwards` 仍会挡住复制/保存。

更稳的做法（建议在参考实现基础上加 2 个锚点）：

1. `hookAllConstructors(MessageObject.class)`（after）→ 把 `messageOwner.noforwards` 置 false；或
2. `MessagesController#isPeerNoForwards(long)`、`isUserNoForwards(long)`、`isUserNoForwards(UserFull)` 全部强制 false。

另外：**转发**（不是复制/保存）仍由服务器判定，客户端 Hook `canForwardMessage` 只改按钮，服务器会以 `CHAT_FORWARDS_RESTRICTED` 拒绝，不能承诺「转发解禁」。

**libxposed API 102 写法建议**

```java
// 常量替换（libxposed 的 intercept 直接 return 即跳过原方法）
hook(MessageObject.class.getDeclaredMethod("canForwardMessage")).intercept(c -> Boolean.TRUE);
hook(ChatActivity.class.getDeclaredMethod("hasSelectedNoforwardsMessage")).intercept(c -> Boolean.FALSE);
hook(SharedMediaLayout.class.getDeclaredMethod("hasNoforwardsMessage")).intercept(c -> Boolean.FALSE);
// 所有重载
for (Method m : MessagesController.class.getDeclaredMethods())
    if (m.getName().equals("isChatNoForwards")) hook(m).intercept(c -> Boolean.FALSE);
// 建议补充：消息级字段清零（构造后）
hook(MessageObject.class.getConstructor(TLRPC.Message.class, boolean.class, boolean.class, boolean.class))
  .intercept(chain -> { Object r = chain.proceed(); clearNoforwards(chain.getThisObject()); return r; });
// PhotoViewer#setIsAboutToSwitchToIndex(int,boolean,boolean,boolean)：after 恢复保存按钮
```

**结论：🟡 可做，有成本。** 参考实现的 5 个锚点全部存在且可机械移植，但 13.4.4 多出「直接读字段」的路径，需要额外 1–2 个锚点才能达到「能复制/能保存」的产品级效果；转发仍服务器拒绝，必须在功能说明里写清。

---

### 2.6 发送更大的图片（无功能键，参考 `alwaysSentHighQuality` / C1895）

> 用户原文「发送更大的图片」**没有对应的 TAuxiliary 功能键**。最接近的是 `alwaysSentHighQuality`（`C1895`，注册于 `C0982.java:583`，默认关 `k8.java:593`），它的中文名是「始终发送高质量图片」（`strings.xml:33`），**不等于**「更大」。下面按「先还原参考实现，再反推能不能更大」分析。

**参考实现（13.4.1.4）**

`C1895.java:27-33`：

```
AndroidUtilities#getPhotoSize(boolean)        → 常量替换：跳过原方法直接返回 2560（d1(2560)）
SendMessagesHelper$SendingMediaInfo#<init>(...) [after 钩子，C1896] → 构造完成后把字段 highQuality 置 true
```

**Telegram 13.4.4 核对（发送路径完整链条）**

```java
// AndroidUtilities.java:3153-3169 —— 13.4.4 本来就区分两档
public static int getPhotoSize() { return getPhotoSize(false); }
public static int getPhotoSize(boolean highQuality) {
    if (highQuality) { if (highQualityPhotoSize == null) highQualityPhotoSize = 2560; return highQualityPhotoSize; }
    else             { if (photoSize == null) photoSize = 1280; return photoSize; }
}
```

```java
// SendMessagesHelper.java:632-662（普通 static 类，无显式构造器 → 编译器会生成 <init>()）
public static class SendingMediaInfo {
    ...
    public boolean highQuality;      // :657
    public MediaController.PhotoEntry originalPhotoEntry;   // :658
}

// SendMessagesHelper.java:9404-9418
public TLRPC.TL_photo generatePhotoSizes(TLRPC.TL_photo photo, String path, Uri imageUri, boolean highQuality) {
    Bitmap bitmap = ImageLoader.loadBitmap(path, imageUri,
            AndroidUtilities.getPhotoSize(highQuality), AndroidUtilities.getPhotoSize(highQuality), true);  // :9405
    ...
    if (highQuality) size = ImageLoader.scaleAndSaveImage(null, bitmap, JPEG, true,
            AndroidUtilities.getPhotoSize(highQuality), AndroidUtilities.getPhotoSize(highQuality), 99, ...); // :9415
    else             size = ImageLoader.scaleAndSaveImage(bitmap, ...getPhotoSize(highQuality), ... 80, ...);  // :9417
}
```

```java
// SendMessagesHelper.java:10969-10976（成组发送；单张走 :11600 之后的等价分支）
if (info.originalPhotoEntry != null && info.highQuality) {
    info.originalPhotoEntry.rebuildPhoto(true);      // → MediaController.getPhotoSize(true)=2560, JPEG 99
    if (info.originalPhotoEntry.imagePath != null) info.path = info.originalPhotoEntry.imagePath;
}
...
worker.photo = generatePhotoSizes(null, info.path, info.uri, info.highQuality);   // :11041
```

高质量档在 UI 侧的开关链：

```java
// MediaController.java:520-526
public Boolean highQuality;
public boolean isHighQuality() { return highQuality == null ? SharedConfig.photoHighQualityDefault : highQuality; }

// SharedConfig.java:328,682
public static boolean photoHighQualityDefault;           // 默认 false
photoHighQualityDefault = preferences.getBoolean("photoHighQualityDefault", false);

// ChatActivity.java:13326,13348（发送时组装 SendingMediaInfo）
if (!isStickerMode && photoEntry.isHighQuality()) info.originalPhotoEntry = photoEntry.clone();   // 只有 HQ 才有原图备份
info.highQuality = !isStickerMode && photoEntry.isHighQuality();
// 其他组装点：ChatActivity.java:21079、ChatActivityEnterView.java:17084、LaunchActivity.java:6725
// 选项开关：ChatAttachAlertPhotoLayout.java:3660-3683（写 photoEntry.highQuality）
// 查看器切换：PhotoViewer.java:7752-7756
```

**结论推导（能不能「更大」）**

1. **可确定可做**：强制 `SendingMediaInfo.highQuality = true`（所有组装点都走构造器，一条 after 钩子即可）→ 走 JPEG 99、2560px 的 `generatePhotoSizes`，文件明显变大。
2. **要真正到 2560**：还必须让 `PhotoEntry.isHighQuality()` 返回 true，否则 `ChatActivity.java:13326` 不会克隆 `originalPhotoEntry`，发出去的是 1280 的临时图（只把 JPEG 提到 99，分辨率不变）。办法二选一：
   - Hook `MediaController.PhotoEntry#isHighQuality()` → true；或
   - 直接置静态字段 `SharedConfig.photoHighQualityDefault = true`（Telegram 的偏好键就是 `photoHighQualityDefault`，等价于用户手动打开「高质量」）。
3. **参考实现的 `getPhotoSize(boolean)`→2560 在 13.4.4 是半冗余**：13.4.4 对 `highQuality=true` 本来就返回 2560；把 `false` 分支也变成 2560 只会让**缩略图/浏览加载**也按 2560 选图（`FileLoader.java:1237/1249`、`ChatMessageCell.java`、`SharedPhotoVideoCell2.java:327` 等 135 处调用），增加流量/内存，并不会让发送端更大。**建议本项目不要照抄这条**，只 Hook `SendingMediaInfo.highQuality` + `isHighQuality()`。
4. **>2560 不可控**：官方客户端只提供 2560 高质量档（`getPhotoSize(true)` 硬编码），再大要靠改 `ImageLoader.scaleAndSaveImage`/`loadBitmap` 上限，但 `TL_photo` 最终由服务器重编码；服务器上限未公开、本次无法验证，**不能承诺 4K/原图**。若要「原图」，正确路径是 `forceDocument=true`（按文件发送，不走压缩），但那已经不是「图片」而是文件。

**libxposed API 102 写法建议**

```java
// A) 所有发送都按高质量档
hook(SendMessagesHelper.SendingMediaInfo.class.getDeclaredConstructor())
  .intercept(chain -> { Object r = chain.proceed(); setBoolean(chain.getThisObject(), "highQuality", true); return r; });

// B) 让选图/编辑阶段就保留原图（否则 A 只能得到 1280 重编码）
hook(MediaController.PhotoEntry.class.getDeclaredMethod("isHighQuality")).intercept(c -> Boolean.TRUE);
// 或一次性：Class.forName("org.telegram.messenger.SharedConfig").getField("photoHighQualityDefault").setBoolean(null, true);

// 注意：不要 Hook getPhotoSize(boolean)（副作用大且对发送端无增益）
```

如果产品上要「原始分辨率」，另做「以文件发送」开关：Hook `PhotoViewer`/`ChatActivity` 的 `forceDocument` 参数或筛选 `SendMessagesHelper#prepareSendingMedia` 的 `forceDocument`，那是另一功能（不属于「更大的图片」）。

**结论：🟡 可做，有成本。** 高质量档（2560 / JPEG 99）可以稳定强制，是实现「更大」的现实上限；再往上受服务器限制，不建议承诺。开销在「需要额外让 `PhotoEntry.isHighQuality()` 为真」和「功能说明要写清 2560 上限」。

---

### 2.7 始终显示私密媒体按钮（`alwaysShowSecretMediaTimerButton` / C1652）

**参考实现（13.4.1.4）**

`C1652.java:29-33`：`hookAllMethods(PhotoViewer#onPhotoShow, after)`：

```java
if (g1.m990(thisObject, "playerAutoStarted")) return;                       // 不是视频自动播放
if (((ArrayList) g1.m995(thisObject, "ownImagesArrLocals")).isEmpty()) return;  // 有本地待发图片
Object parent = g1.m995(thisObject, "parentChatActivity");
if (parent == null || C1063.m2453(parent) == null) return;                   // parentChatActivity.currentUser != null
g1.m975(g1.m995(thisObject, "captionEdit"), "setTimerVisible", TRUE, FALSE);  // captionEdit.setTimerVisible(true,false)
```

**Telegram 13.4.4 核对**

```java
// PhotoViewer.java:14010
private void onPhotoShow(final MessageObject messageObject, ..., final List<Object> photos,
                         int index, final PlaceProviderObject object) {
    ...
    ownImagesArrLocals.clear();                         // :14057
    captionEdit.setTimerVisible(false, false);          // :14162
    topCaptionEdit.setTimerVisible(false, false);       // :14164
    ...
    if (currentMessageObject != null && currentMessageObject.isVideo() || ...) {
        playerAutoStarted = true;                       // :14569
        onActionClick(false);
    } else if (!imagesArrLocals.isEmpty()) {
        final TLRPC.User user = parentChatActivity != null ? parentChatActivity.getCurrentUser() : null;
        boolean allowTimeItem = !isDocumentsPicker && (
            (parentChatActivity != null && !parentChatActivity.isSecretChat() && !parentChatActivity.isInScheduleMode()
                && user != null && !user.bot && !UserObject.isUserSelf(user) && !parentChatActivity.isEditingMessageMedia())
            || (parentChatActivity == null && placeProvider != null && placeProvider.canSetTimer())
        );                                              // :14574-14577
        ...
        captionEdit.setTimerVisible(allowTimeItem, true);       // :14586
        topCaptionEdit.setTimerVisible(allowTimeItem, true);    // :14587
    }
```

字段：`captionEdit`:993、`topCaptionEdit`:994、`playerAutoStarted`:1085、`parentChatActivity`:1865、`ownImagesArrLocals`:2097；`CaptionPhotoViewer#setTimerVisible(boolean,boolean)` 在 `CaptionPhotoViewer.java:334`。

**差异与坑**

1. **13.4.4 多了一个 `topCaptionEdit`**（`PhotoViewer.java:994`，`onCreate` 里 `:7066` 创建），参考实现只处理 `captionEdit`；移植必须同时调用两个，否则「字幕在顶部」的布局下按钮仍不显示。
2. 参考实现的 after 钩子条件里用 `parentChatActivity.currentUser != null` 判断「私聊」，而 13.4.4 的 `allowTimeItem` 额外排除了 `isSecretChat()`、`user.bot`、`isUserSelf`、`isEditingMessageMedia`、`isInScheduleMode`。after 强制 `true` 会**同时**打开密聊、机器人、收藏夹的计时按钮——这是功能名「始终显示」的本意，但注意：密聊里发送时 `SendMessagesHelper.java:5163-5166` 是 `ttl != 0 ? ttl : encryptedChat.ttl`，即自定义 TTL 会生效，属于额外能力。
3. `onPhotoShow` 的 after 时机没问题：`:14586/14587` 是最后一次设置可见性，after 钩子在其后执行。
4. 依赖字段都是 private，需要反射读；`ownImagesArrLocals` 在 13.4.4 是 `private final ArrayList<Object>`（`:2097`），取字段即可。

**libxposed API 102 写法建议**

```java
// 用方法名遍历取 onPhotoShow（参数 9 个，直接按签名取亦可）
Method onPhotoShow = null;
for (Method m : PhotoViewer.class.getDeclaredMethods())
    if (m.getName().equals("onPhotoShow") && m.getParameterCount() == 9) onPhotoShow = m;
hook(onPhotoShow).setId("tf.secretTimerButton")
  .intercept(chain -> {
      Object r = chain.proceed();                     // after 语义
      Object self = chain.getThisObject();
      try {
          if (getBool(self, "playerAutoStarted")) return r;
          List<?> locals = (List<?>) getField(self, "ownImagesArrLocals");
          Object parent = getField(self, "parentChatActivity");
          if (locals == null || locals.isEmpty() || parent == null) return r;
          if (getField(parent, "currentUser") == null) return r;   // 和参考实现一致
          for (String name : new String[]{"captionEdit", "topCaptionEdit"}) {
              Object editor = getField(self, name);                // 13.4.4 两个实例都要处理
              if (editor != null) getInvoker(editor.getClass().getMethod("setTimerVisible", boolean.class, boolean.class))
                      .invoke(editor, true, false);
          }
      } catch (Throwable ignored) {}
      return r;
  });
```

> 也可反向 Hook `CaptionPhotoViewer#setTimerVisible`（before，arg0 强制 true），但那会在「非发送场景」也显示计时按钮，条件不如 `onPhotoShow` 精确，不推荐。

**结论：✅ 直接可做。** 一条 after 钩子 + 反射即可，无新 UI、无偏好依赖；13.4.4 的适配点只有「多处理一个 `topCaptionEdit`」，被绕过的正是 `:14574-14585` 的排除条件。

---

### 2.8 自定义私密媒体删除时间（`addSecretMediaCustomTimeOption` / C0874）

**参考实现（13.4.1.4）**

`C0874.java:154-158`：`hookAllConstructors(CaptionPhotoViewer, after)`，`C0875.mo32` 只做一件事：

```java
C1057.m2447(thisObject).setOnClickListener(new ViewOnClickListenerC0876(param));  // timerButton.setOnClickListener(自定义)
```

自定义点击逻辑（`C0874.java:87-138`）：
- 弹 `ItemOptions` 风格菜单：`MAX_VALUE`（∞/查看一次）、3、10、30、0（不删除）秒，最后一项「自定义」；
- 「自定义」再弹 `AlertDialog` + `NumberPicker`，范围 **1–60 秒**，标题 `AutoDeleteAfteTitle`，格式 `%ds`；
- 选中后通过 `C1057.m2444(value, thisObject)` → 反射调用 `changeTimer(int)`。

`C1057.java` 的字段/方法映射：`timerButton`:37、`timer`:32、`hint`:25、`timerPopup`:44、`changeTimer`:17。

**Telegram 13.4.4 核对**

```java
// CaptionPhotoViewer.java:44-53
private final ImageView timerButton;
private ItemOptions timerPopup;
private int timer = 0;
private final int SHOW_ONCE = 0x7FFFFFFF;
private final int[] values = new int[] { SHOW_ONCE, 3, 10, 30, 0 };

// CaptionPhotoViewer.java:70-78（构造器，7 参数）
public CaptionPhotoViewer(Context context, FrameLayout rootView, SizeNotifierFrameLayout sizeNotifierFrameLayout,
                          FrameLayout containerView, Theme.ResourcesProvider resourcesProvider,
                          BlurringShader.BlurManager blurManager, Runnable applyCaption) { ... }

// CaptionPhotoViewer.java:152-179（构造器内自带的 timerButton 点击 → ItemOptions 弹窗）
timerButton.setOnClickListener(e -> {
    ...
    timerPopup = ItemOptions.makeOptions(rootView, new DarkThemeResourceProvider(), timerButton);
    timerPopup.addText(getString(R.string.TimerPeriodHint), 13, dp(200));
    for (int value : values) { ... timerPopup.add(0, text, () -> changeTimer(value)); ... }
    timerPopup.show();
});

// CaptionPhotoViewer.java:334 / 367
public void setTimerVisible(boolean visible, boolean animated) {...}
private void changeTimer(int value) { ... }
```

**差异与坑**

1. 13.4.4 的默认菜单已在构造器里了（`:152-179`），after 钩子在构造完成后覆盖 `timerButton` 的 listener 完全可行；`timerButton` 是 `private final ImageView`（`:44`），反射可读。
2. 参考实现的弹窗用的是 Telegram 的 `ItemOptions`（`C1883`）与 `AlertDialog`（`C1557`）；本项目没有编译期依赖，只能用反射调 Telegram 的 `org.telegram.ui.ActionBar.AlertDialog` 与 `ItemOptions`（类名/方法签名 13.4.4 均在），或**降级用平台 `android.app.AlertDialog` + `NumberPicker`**（外观不同、行为一致，代码量更小、风险更低）。推荐后者。
3. `changeTimer(int)` 是 private（`:367`），13.4.4 可用 libxposed 的 `getInvoker(method).invoke(thisObject, value)` 调用（也可以直接 `setAccessible` + `Method.invoke`）。
4. 自定义秒数 1–60 与 `CaptionPhotoViewer` 内置的 `SHOW_ONCE/3/10/30/0` 兼容（`changeTimer` 对 `>0` 走 `TimerPeriodPhotoSetSeconds`，`0` 是「不删除」，`0x7FFFFFFF` 是「查看一次」）——1–60 落在合法区间。
5. 该功能在 TAuxiliary 里是**默认开启**（`i8.java:261-263` `m791(Boolean.TRUE,...)`），但 `h1.java:216-223` 对非 Plus 构建强制关；移植时建议做成独立开关、默认关，避免和「始终显示私密媒体按钮」互相干扰。

**libxposed API 102 写法建议**

```java
hookAllConstructors(CaptionPhotoViewer) → 用 hook(ctor)（libxposed 支持 Executable，构造器同样可 Hook）
  .intercept(chain -> {
      Object r = chain.proceed();
      Object self = chain.getThisObject();
      ImageView timerButton = (ImageView) getField(self, "timerButton");
      timerButton.setOnClickListener(v -> showCustomTimerDialog(self));
      return r;
  });

void showCustomTimerDialog(Object viewer) {
    // 平台 AlertDialog：items = {∞, 3s, 10s, 30s, 不删除, 自定义…}
    // 自定义 → NumberPicker(1..60) → invokeChangeTimer(viewer, value)
}
void invokeChangeTimer(Object viewer, int value) {
    Method m = viewer.getClass().getDeclaredMethod("changeTimer", int.class);
    getInvoker(m).invoke(viewer, value);          // libxposed API 102
}
```

> 若追求与 Telegram 原生一致的样式：反射构造 `ItemOptions.makeOptions(rootView, new DarkThemeResourceProvider(), timerButton)`，`add(...)` 后 `show()`，并用 `org.telegram.ui.ActionBar.AlertDialog` 承载 NumberPicker；两条路都可行，平台 AlertDialog 版本更省事。

**结论：🟡 可做，有成本。** 锚点（构造器、`timerButton`、`changeTimer`）在 13.4.4 全部存在，但「自定义 1–60 秒」这一项本质是**新 UI**（菜单 + 数字选择器），需要自己写约 100 行反射 UI 代码，并处理 `ItemOptions`/`AlertDialog` 两个 Telegram 内部类的兼容。

---

## 3. 本组小结

### 3.1 结论分布

| 结论 | 数量 | 功能 |
|---|---|---|
| ✅ 直接可做 | 4 | 禁用安全窗口、本地会员（补 4 个锚点）、禁用动态保存限制、始终显示私密媒体按钮 |
| 🟡 可做，有成本 | 4 | 禁用打开对话限制、解除复制和保存限制、发送更大的图片、自定义私密媒体删除时间 |
| ⚠️ 有副作用/风险 | 0 | —（本组风险点已在各条 🟡 的说明里写清） |
| ❌ 不可行 | 0 | — |

### 3.2 建议的实施顺序

1. **第一批（0 UI，直接进 `TeleFuckModule`）**：
   - 禁用安全窗口（4 条参数改写钩子）；
   - 始终显示私密媒体按钮（1 条 after + 反射，记得两个 `CaptionPhotoViewer`）；
   - 禁用动态保存限制（1 条 after + 2 个字段）；
   - 本地会员补齐 4 个锚点（`hasPremiumOnAccounts`、`premiumPurchaseBlocked`、`isPremiumUser`、`StoriesController#isPremium`）。
2. **第二批（要先搭设置基础设施，或要写 UI）**：
   - 发送更大的图片：先只做「强制高质量」两条；想给用户开关就必须有设置界面 + `SharedPreferences`；
   - 自定义私密媒体删除时间：需要「菜单 + NumberPicker」自建 UI；
   - 禁用打开对话限制：建议先上「checkCanOpenChat + showCantOpenAlert + onDialogDismiss」简化版，验证有没有实际效果，再决定是否补 `openChatOrProfileWith`/`chatInfoCantLoad` 的完整 UI。
3. **第三批（需要额外锚点 + 明确风险声明）**：
   - 解除复制和保存限制：在参考实现 5 条之外补消息级 `noforwards` 清零或 `isPeerNoForwards`/`isUserNoForwards` 强制 false；功能说明中必须写明「转发仍由服务器拒绝」。

### 3.3 一次性基础设施（影响 4 个功能的成本）

- **设置界面**：TAuxiliary 有完整设置框架（`i8.java`），本项目 `MainActivity` 只是说明页。4 个 🟡 里「发送更大的图片」「自定义私密媒体删除时间」在体验上都需要开关；另外 3 个 ✅ 也建议有开关（默认关，避免误伤）。建议统一做一次：一个列表页 + `SharedPreferences`。
- **`getRemotePreferences` 也可用**：libxposed API 102 提供 `getRemotePreferences(name)`，模块进程与宿主进程可共享偏好；比自建 `SharedPreferences` 更贴合 libxposed（但本项目目前没用，属于可选方案）。
- **锚点缺失策略**：所有 Hook 必须单条 try/catch（现有代码已如此），并保留 `onPackageLoaded` / `onPackageReady` 兜底。

### 3.4 必须写进用户文档的限制

1. 「更大的图片」上限是 **2560 px / JPEG 99**（官方高质量档），不是原图；原图要用「以文件发送」。
2. 「解除复制和保存」只对**客户端显示/保存**有效；**转发**仍会被服务器拒绝。
3. 「禁用打开对话限制」对**服务器拒绝的内容**（被封频道等）无效，只是去掉客户端的「不可用」弹窗。
4. 「禁用安全窗口」是全局放开截图/录屏，包括 Passcode、支付、私密聊天——这正是功能本意，但要在说明里讲清。

### 3.5 未核对 / 无法核对项（如实记录）

- `android.view.Window`、`android.view.WindowManagerImpl`、`android.view.SurfaceView#setSecure` 是 Android framework 类，**不在 Telegram 源码库内**，本文只核对了 13.4.4 的调用点，未给出 framework 源码行号；`WindowManagerImpl` 是 hidden API，不同 Android/OEM 版本是否可反射未实机核对。
- `TL_photo` 的服务器端重编码上限（是否接受 >2560）未核对，未做真机上传测试。
- `noforwards` 消息的服务器转发行为（`CHAT_FORWARDS_RESTRICTED`）基于协议常识，未在 13.4.4 客户端代码内核对（客户端只负责按钮）。
- TAuxiliary 为 13.4.1.4，本文所有「参考实现」行号均来自其反编译产物；若 13.4.1.4 与 13.4.4 的方法体差异导致行为不同，以本文的 13.4.4 源码核对为准。
