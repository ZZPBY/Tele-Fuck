# G2 · 发送前确认与发送行为（9 项）可行性分析

- 分析对象：`tele-fuck/Tele-fuck`（libxposed API 102，目前只有「本地会员」8 条 Hook）
- 参考实现：TAuxiliary 13.4.1.4 反编译（`tele-fuck/.Tool/out/TAuxiliary_dec/`，已解密）
- 锚点核对基准：`telegram/Telegram-Android/TMessagesProj/src/main/java/`（Telegram 13.4.4 / 7407）
- 只写这一个文件，未改动任何源码。

---

## 0. 本组共用结论（后面的逐条分析都基于这一节）

### 0.1 `b1` / `c1` / `d1` 的真实语义（与本文件写作时独立核出的一致，简报 §3 勘误已同步）

初版简报曾把 `mo26`/`mo32` 写反，`ANALYSIS-BRIEF.md` §3「勘误」已改为：

```java
// TAuxiliary_dec/defpackage/b1.java:24-26
public final void afterHookedMethod(MethodHookParam p) { try { mo32(p); } ... }   // after → mo32
// TAuxiliary_dec/defpackage/b1.java:43-45
public final void beforeHookedMethod(MethodHookParam p) { try { mo26(p); } ... }  // before → mo26
```

即 **`mo26` = before、`mo32` = after**。旁证：`C1165.C1166` 在 `mo32` 里读 `createView` 之后才存在的
`bottomOverlayChatText`（`C1165.java:69-76`），只有 after 才成立。

`c1`（`c1.java:34-46`）继承 `b1` 并**重写 `mo26`（before）**：`setResult(mo763(param))`，
即「拦下原方法、用 `mo763` 的返回值替换」；`mo763` 返回 `null` = 跳过原方法并返回 null。
`d1` 继承 `c1`，`mo763` 直接返回构造时的常量（`new d1(Boolean.TRUE)` = 强制返回 true）。

本文件所有「类型」列都已按此语义书写：**before（mo26）= 拦下/改参后才跑原方法；after（mo32）= 原方法跑完后改现场或结果**。
9 项里 `createView` / `updateBottomOverlay` / `createEmojiView` / `ChatActivityEnterView` 构造器 / `updateScheduleButton`
用的是 after（读原方法建好的视图/字段），其余确认与静音判定全用 before。

### 0.2 参考实现的「确认对话框」套路（9 项里 7 项共用）

1. **先取消原操作**：before 钩子里不调原方法 / `setResult(null)`（void）或 `setResult(false)`（boolean）。
2. **再弹窗**：统一用 `C1557.DialogInterfaceOnShowListenerC1558`，它做的是
   - 反射 `newInstance(AlertDialog, context, 0, resourcesProvider)`（`C1557.java:33-39`，对应 13.4.4 的
     `AlertDialog(Context,int,Theme.ResourcesProvider)`，`AlertDialog.java:358`）；
   - 反射写 `title` / `message` / `positiveButtonText` / `positiveButtonListener` / `negativeButtonText` 字段
     （`C1557.java:103-153`；这些字段 13.4.4 仍在：`AlertDialog.java:137/140/217/218/219`）；
   - `show()`（`C1557.java:196-199`）。
   - 按钮监听器用 `java.lang.reflect.Proxy` 实现 `AlertDialog$OnButtonClickListener`（`C1557.java:453-498`；
     13.4.4 接口在 `AlertDialog.java:231-233`：`void onClick(AlertDialog dialog, int which)`）。
3. **文字来源（两条路，别混）**：
   - **宿主本地化**：`m2896`/`m2884`/`m2887`/`m2892`（String 版）→ `C1994.m3391(key)` =
     `LocaleController.getString(String)`（`C1994.java:76-78`；13.4.4 实现在 `LocaleController.java:1500`，
     key 就是资源名）。这个组用了 `SendSticker`/`SendingGif`/`SendMessage`（标题）和 `AreYouSure`/`Cancel`/`OK`，
     这 6 个在 Telegram 13.4.4 `res/values/strings.xml` 里都在（2211 / 3737 / 364 / 4005 / 3783 / 3810 行）→ 版本稳定，照抄没问题。
   - **模块自带资源**：`m2894(int)`/`m2895(...)` → `C1922.m3330(resId)` = `XModuleResources.getString(resId)`
     （`j1.java:36-40`）。这个组用了 `PageDown`/`SendCommand`/`SendVoiceMessage`/`SendVideoMessage`/`BlockedJoinRequest`，
     这 5 个名字 **在 Telegram 13.4.4 的 `res/` 里根本不存在**，但都在
     `TAuxiliary_res/res/values/strings.xml:646/719/735/734/91`（public.xml 里也可查到 id）。
     → 我们移植时这 5 个标题直接写自己的中文串，不要按名字去宿主 `getIdentifier`，否则返回 0。
4. **确认后「续跑」原方法**：`mj.m1320(param)`（`mj.java:23-25`）
   = `XposedBridge.invokeOriginalMethod(param.method, param.thisObject, param.args)`。
   这是整套「先拦、再问、再放」的核心。
5. **线程**：录像/录音场景用 `AndroidUtilities.runOnUIThread`（`C0839.m2206`，`C0839.java:139`；
   见 `C1190.java:71/139`）把弹窗挪到主线程。

### 0.3 移植到 libxposed API 102 的三件套

模块现在只有反射 + `hook(method).setId(...).setExceptionMode(PROTECTIVE).intercept(chain -> ...)`
（`TeleFuckModule.java:179-213`），模块 APK 不含任何 Telegram 类，所以全部走反射。

| 需要的能力 | API 102 写法（已从 `libs/libxposed-api-102.jar` 用类文件方法表核实） |
|---|---|
| 取消原操作 | `intercept(chain -> { if (hit) return null; /* boolean 方法返回 Boolean.FALSE */ return chain.proceed(); })` |
| 改参后继续 | `chain.proceed(newArgs)`（`Chain#proceed(Object[])`） |
| **稍后**补跑原方法（确认框点 OK） | `getInvoker(method).setType(XposedInterface.Invoker.Type.ORIGIN).invoke(thisObj, args)` |

`Invoker` 实测签名（解析 `XposedInterface$Invoker.class`）：
`setType(Type)` → `Invoker`、`invoke(Object, Object[])`、`invokeSpecial(Object, Object[])`；
`Type.ORIGIN` 是单例（绕过 hook 链）、`Type.Chain(maxPriority)` 是「走到指定优先级为止」。
**注意**：`chain` 只在本次 `intercept` 调用内有效，不能存起来以后再 `proceed()`——所以「确认后再发」
只能走 `Invoker.Type.ORIGIN`，这正是参考实现 `invokeOriginalMethod` 的等价物。

弹窗两种写法（都不需要编译期依赖 Telegram）：

```java
// A. 用 Telegram 的 AlertDialog.Builder（推荐，主题/夜间模式自动正确）
Class<?> b = Class.forName("org.telegram.ui.ActionBar.AlertDialog$Builder", false, cl);
Object builder = b.getConstructor(Context.class, Class.forName("org.telegram.ui.ActionBar.Theme$ResourcesProvider", false, cl))
                  .newInstance(activity, resourcesProvider /* 可传 null，仅自定义主题有差异 */);
b.getMethod("setTitle", CharSequence.class).invoke(builder, title);
b.getMethod("setMessage", CharSequence.class).invoke(builder, msg);
b.getMethod("setPositiveButton", CharSequence.class, onBtnListenerClass)  // 2086 行
 .invoke(builder, "OK", Proxy.newProxyInstance(cl, new Class[]{onBtnListenerClass}, handler));
Object dialog = b.getMethod("create").invoke(builder);   // 2124 行
activity.getClass().getMethod("showDialog", Dialog.class).invoke(activity, dialog); // BaseFragment#showDialog(Dialog) 973 行
```
> 若嫌工程量大，也可照抄参考的「`new AlertDialog(context, 0, provider)` + 反射填字段 + `show()`」，
> 字段名在 13.4.4 全部还在（见 0.2 第 2 点），但设置按钮监听器必须写 Proxy，不能传 `DialogInterface.OnClickListener`。

> 所有 UI 类都在 `classes.dex`，`onPackageLoaded` 阶段 `Class.forName` 即可；沿用现有「每条 Hook 独立 try/catch」
> 结构，装不上只记日志。

---

## 1. 汇总表

| # | 功能 | 参考实现锚点 | Telegram 13.4.4 核对 | 结论 | 说明 |
|---|---|---|---|---|---|
| 1 | 加入聊天前确认 | `ChatActivity#createView(Context)`、`ChatActivity#updateBottomOverlay(Z)`、`TopicsFragment#createView(Context)`、`TopicsFragment#updateChatInfo(Z)` → 包住底部按钮的 OnClickListener；把按钮文字换成模块标记串，点击命中标记时弹 AreYouSure，OK 后反射回调原 listener | 存在：`ChatActivity.java:3630`、`:29158`、`TopicsFragment.java:404`、`:2534`；但「加入」逻辑内联在 `ChatActivity.java:8741-8798` 的点击 lambda 里，没有独立方法 | 🟡 | 参考用的是「改按钮文字当标记 + 包 listener」的绕法，要碰 3 个私有字段（`bottomOverlayChatText`/`textLayout`/tag），而 `setText` 会直接改掉用户可见文案（该按钮是自定义 View `UnreadCounterTextView`，`ChatActivity.java:492`）。更稳的是改锚到 `MessagesController#addUserToChat(...)`，但要顺带回滚进度圈，成本在多锚点。 |
| 2 | 向下翻页前确认 | `ChatActivity#onPageDownClicked()` → c1 取消（`setResult(null)`），弹 PageDown 确认，OK 后 `invokeOriginalMethod` | 存在：`ChatActivity.java:11298`（`public void`，无参） | ✅ | 单锚点、public、无参、纯 UI 行为；取消 = 不 proceed，确认 = ORIGIN 重放，改动面最小。 |
| 3 | 发送 GIF 或贴图前确认 | `ChatActivityEnterView#onStickerSelected`（hookAllMethods）→ 取消并弹 SendSticker；另在 `createEmojiView` 的 after 钩子里取 `emojiView.delegate` 的类，hook 其 `onGifSelected(View,Object,String,Object,Z,I,I)` → 取消并弹 SendingGif | 存在：`ChatActivityEnterView.java:17369`（8 参）、`createEmojiView` `:16604`、`EmojiView.delegate` `EmojiView.java:368`、`onGifSelected` 7 参 `:17018` / 9 参 `:17022` | 🟡 | 贴纸一条锚点就够；GIF 必须先运行时拿到匿名 delegate 类再动态 hook（锚点类名不可预知），且 13.4.4 有两个重载（7 参转发给 9 参），只能 hook 9 参，否则一次点击弹两次。 |
| 4 | 默认禁用链接预览 | `ChatActivity#showFieldPanelForWebPage(Z,WebPage,Z)` before → `args[1]=null`；`ChatActivityEnterView` 构造后 → `messageWebPageSearch=false` + TextWatcher 循环置 false；`#setWebPage(WebPage,Z)` before → `args[0]=null,args[1]=false` | 存在：`ChatActivity.java:15556`、`ChatActivityEnterView.java:11419`、构造 `:3936/:3941`、字段 `messageWebPageSearch` `:983` | ✅ | 更干净的做法：直接在 `SendMessagesHelper#sendMessage(SendMessageParams)` 里把 `searchLinks=false`、`mediaWebPage=null`（字段 `:12356/:12349`，Telegram 自己在 `ChatActivityEnterView.java:12372-12374` 就是这么干的），一条锚点覆盖全部发送路径。 |
| 5 | 发送消息前确认 | `ChatActivityEnterView#sendMessageInternal(Z,I,I,J,Z)Z` before → `args[4]==false` 时放行，否则 `setResult(false)` 取消并弹 SendMessage，OK 后重放原方法 | 存在：`ChatActivityEnterView.java:11780`，**参数表完全一致** | ✅ | `args[4]` 是 `allowConfirm`（内部重入守卫，见 `:11805`/`:11932`），必须照抄判据，否则付费消息二次确认会重复弹窗；副作用只是 `sendMessageInternal` 返回 false 时 `MessageSendPreview` 的关闭动画会当「已发送」。 |
| 6 | 发送 Bot 指令前确认 | `ChatActivityEnterView#setCommand`（hookAllMethods）before → `args[2]`（longPress）为真、或指令不以 `/` 开头、或消息不在超级群时放行；否则取消并弹 SendCommand，OK 后重放 | 存在：`ChatActivityEnterView.java:14394`，但 13.4.4 是 **4 参**（`MessageObject,String,Z,Z`）；参考按 3 参写的 `args[0..2]` 索引仍然对得上 | ✅ | 需复刻参考的「仅超级群」判据（`messageOwner.peer_id.channel_id` + `isMegagroup`，`l0.java:209-219`）；私聊/机器人界面不弹，正好符合「机器人界面不受影响」。 |
| 7 | 发送语音/录像前确认 | `MediaController#stopRecording(I,Z,I,Z,J)` before → `args[0]==1` 时取消并弹 SendVoiceMessage；`ChatActivity$ChatActivityEnterViewDelegate#needStartRecordVideo(...)` before → state∈{1,3,4} 时取消并弹 SendVideoMessage，Cancel 分支把 state 改 5 后重放 | 语音**存在**：`MediaController.java:5512`；视频**不存在**：13.4.4 委托接口搬到 `ChatActivityEnterView$ChatActivityEnterViewDelegate`（`ChatActivityEnterView.java:290`，`:328` 是抽象方法，无法 hook），实现重构为 `InstantCameraViewBase#send`（`:145` 抽象）/`InstantCameraView2#send`（`:497`） | 🟡 | 语音一条锚点就够；录像必须换锚点到 `InstantCameraView2#send(...)` 或 `ChatActivity.instantCameraView`（`:654`）的调用点，参考的接口 hook 在 13.4.4 直接装不上。 |
| 8 | 静音发送消息 | `ChatActivityEnterView` 构造后 → 强制 `notifyButton` 可见并把点击改成切换「模块自己的按会话静音表」；`#updateScheduleButton(Z)` after → 再兜一次可见性；`SendMessagesHelper#sendMessage(SendMessageParams)` before → 按该表把 `notify` 置 false | 存在：构造 `:3941`、`updateScheduleButton` `:15788`、字段 `notifyButton` `:753`/`notifySilentDrawable` `:454`/`attachLayout` `:729`；`SendMessagesHelper#sendMessage(SendMessageParams)` `SendMessagesHelper.java:4441`、`notify` 字段 `:12361` | 🟡 | 13.4.4 自带按会话静音按钮，但只在「频道管理员」才可见（`:4185`、`:15794`），要放开到所有会话；坑在于 EnterView 每次发送都把 `silent_<dialog_id>` 覆写成 `!notify`（`:11794`），所以「粘性静音」必须在发送参数层覆盖——参考实现正是这么做的。 |
| 9 | 默认静音发送消息 | 无独立处理类：开关值 `k8.f2037`（`k8.java:528/739`），在通用 SendMessageHook `m7.C0434` 里 `sendMessageParams.notify = false`（`m7.java:53-57`），锚点 `SendMessagesHelper#sendMessage(SendMessageParams)`（`m7.java:916`） | 存在：`SendMessagesHelper.java:4441`、`notify` 字段 `:12361`、协议落点 `newMsg.silent = !notify || …` `:5006` → `reqSend.silent`（`:5397` 等） | ✅ | 一条 before-hook + 一个开关即可；副作用是**所有**经此方法的发送（含 `/start` 等系统调用、文件、贴纸）都静音，这是功能本身语义，服务器接受 `silent` 标志，无被拒风险。 |

---

## 2. 逐条细节

### 2.1 加入聊天前确认（`confirmBeforeJoinChat` → `defpackage/C1165.java`）

**参考实现装了什么**（`C1165.java:197-205`）：

| Hook | 类型 | 拦截动作 |
|---|---|---|
| `ChatActivity#createView(Context)` | after（`mo32`） | 取 `bottomOverlayChatText` → 取它的 `textLayout` 字段的文字 → 用自定义 OnClickListener 覆盖原 listener（`C1165.java:69-76`） |
| `ChatActivity#updateBottomOverlay(boolean)` | after（`mo32`） | 命中「频道/群 + 未加入但可加入」的判定（`C1165.java:87-92`，含 `dialog_join_requested_time_` 的 120 秒冷却）后，把按钮文字改成模块串 `BlockedJoinRequest`（"🚫 已阻止加入请求"）当**标记**，真实文字存到 `view.setTag(R.id.text)`（`C1165.java:83-97`） |
| `TopicsFragment#createView(Context)` | after（`mo32`） | 同上（`C1165.java:159-166`） |
| `TopicsFragment#updateChatInfo(boolean)` | after（`mo32`） | 按钮文字等于 `ChannelJoin`/`ChannelJoinRequest` 时同样打标记（`C1165.java:173-186`） |

点击时的判断在 `C1165.java:52-64`：文字 == 标记串 → 弹 `AreYouSure` 对话框（标题用 tag 里存的原文字），
**OK 后反射回调原 listener 的 `onClick(view)`**（`C1794.m3086`）；否则直接回调原 listener。
即：参考实现拦截的是「点击」这一层，而不是加入请求本身。

**13.4.4 核对**：四个锚点全部存在。

```java
// ChatActivity.java:29158
public void updateBottomOverlay(boolean animated) {
    if (bottomOverlayChatText == null || chatMode == MODE_SCHEDULED || getContext() == null) return;
// ChatActivity.java:492
private UnreadCounterTextView bottomOverlayChatText;
// ChatActivity.java:8662 / :8681
bottomOverlayChatText = new UnreadCounterTextView(context) { ... };
bottomOverlayChatText.setOnClickListener(view -> { ... });
```

「加入」动作本身没有方法，内联在点击 lambda 里：

```java
// ChatActivity.java:8741-8747
if (ChatObject.isChannel(currentChat) && !(currentChat instanceof TLRPC.TL_channelForbidden)) {
    if (channelMembershipRequest) return;
    if (ChatObject.isNotInChat(currentChat) && !(isNewsChannel() && currentChat.in_news)) {
        if (currentChat.join_request) {
            showBottomOverlayProgress(true, true);
            MessagesController.getInstance(currentAccount).addUserToChat(currentChat.id, ..., true, () -> {...}, err -> {...}, null, ...);
```

TopicsFragment 侧：`TopicsFragment.java:404`（`createView`）、`:2534`（`private void updateChatInfo(boolean forceAnimate)`）、
字段 `:211`；**点击走的是独立方法** `joinToGroup()`：

```java
// TopicsFragment.java:2237-2238
private void joinToGroup() {
    getMessagesController().addUserToChat(chatId, getUserConfig().getCurrentUser(), 0, null, this, false, () -> {...}, e -> {...});
```

两条路径最终都进 `MessagesController#addUserToChat`（`MessagesController.java:13663` 6 参 → `:13711`/`:13724` →
`:13739` 十参工作方法）。

**移植写法（两种，二选一）**

- 方案 A（贴近参考、改动最小）：after 钩 `ChatActivity#createView` / `#updateBottomOverlay(Z)` /
  `TopicsFragment#createView` / `#updateChatInfo(Z)`，反射读 `bottomOverlayChatText` →
  `UnreadCounterTextView.textLayout`（`UnreadCounterTextView.java:32` `private StaticLayout textLayout;`）取文字，
  自己维护「这个按钮当前代表加入」的状态（**建议用自己的布尔标记 + view tag，不要像参考那样改可见文字**，
  否则用户会看到按钮文案被替换）。点击取消 = 不调用原 listener。
- 方案 B（更稳、单一锚点）：before 钩 `MessagesController#addUserToChat(long, TLRPC.User, int, String, BaseFragment,
  boolean, Runnable, ErrorDelegate, Utilities.Callback, boolean)`，
  仅当 `args[1]` 是「自己」（`user.self == true` 或 `user.id == UserConfig.getInstance(acct).clientUserId`）时弹确认；
  取消 = 不 proceed。**代价**：调用方在 `addUserToChat` 之前已经 `showBottomOverlayProgress(true, true)` 了
  （`ChatActivity.java:8746`、`:8773`），取消后必须反射调 `showBottomOverlayProgress(false, …)` 把转圈收起来。

**结论：🟡 可做，有成本。** 锚点都在，但要么碰 3 个私有字段 + 自造「按钮语义」标记（方案 A），
要么拦截共用的 `addUserToChat` 并补回滚 UI 状态（方案 B）；两条路都不是一次反射就能搞定，属于本组成本最高的一项。

---

### 2.2 向下翻页前确认（`confirmBeforeScrollDown` → `defpackage/C1174.java`）

**参考实现**（`C1174.java:56-58`）：只装了一条

| Hook | 类型 | 拦截动作 |
|---|---|---|
| `ChatActivity#onPageDownClicked()` | c1（before + 替换返回值） | `mo763` 里弹 `PageDown`/`AreYouSure` 对话框并 `return null`（方法 void，等于取消）；OK 按钮 → `mj.m1320(param)` 重放原方法（`C1174.java:36-45`） |

对话框父容器用 `AbstractC0939.m2341(thisObject, dialog)` = `ChatActivity#showDialog(Dialog, boolean, OnDismissListener)`
（`AbstractC0939.java:125-130`）。

**13.4.4 核对**：存在。

```java
// ChatActivity.java:11298
public void onPageDownClicked() {
    wasManualScroll = true;
    textSelectionHelper.cancelTextSelectionRunnable();
    final Runnable inCaseLoading = () -> { ... };
```

调用点：侧边「翻到底」按钮 `ChatActivity.java:48351`、`CommunityUtils.java:576`、`DialogsActivity.java:8115`
（`showDialog(Dialog)` 单参重载在 `BaseFragment.java:973`）。

**移植写法**：

```java
Method m = ChatActivity.class.getDeclaredMethod("onPageDownClicked");
hook(m).setId("tf.confirmPageDown").setExceptionMode(PROTECTIVE).intercept(chain -> {
    Object self = chain.getThisObject();
    Object[] args = chain.getArgs().toArray();
    // 已确认过 → 直接放行（用 ThreadLocal/一次性标记避免二次弹窗）
    if (bypass.get()) return chain.proceed();
    runOnUiThread(() -> showConfirm(self, "向下翻页", "Are you sure?",
        () -> invokeOrigin(m, self, args)));   // Invoker.Type.ORIGIN
    return null; // 取消本次点击
});
```

`invokeOrigin` = `getInvoker(m).setType(XposedInterface.Invoker.Type.ORIGIN).invoke(self, args)`。

**结论：✅ 直接可做。** 单锚点、public、无参、纯 UI；取消就是「不 proceed 直接返回 null」，
确认后走 ORIGIN 重放，不碰协议、不影响其它功能。

---

### 2.3 发送 GIF 或贴图前确认（`confirmBeforeSending` → `defpackage/C1180.java`）

**参考实现**（`C1180.java:136-139`）装了两条（外加一条延迟装）：

| Hook | 类型 | 拦截动作 |
|---|---|---|
| `ChatActivityEnterView#onStickerSelected`（**hookAllMethods**，`m1004`） | c1（before + 替换返回值） | 弹 `SendSticker`/`AreYouSure`，取消（`setResult(null)`），OK → 重放（`C1180.java:39-48`） |
| `ChatActivityEnterView#createEmojiView()` | after（`mo32`，`C1183.java:108-116`） | 取 `emojiView.delegate` 的**运行期类**，对它的 `onGifSelected(View,Object,String,Object,boolean,int,int)` 装 before 钩子（先 unhook 上一次，防重复） |
| 动态装的 `delegate#onGifSelected(...)` | before（`mo26`，`C1183.C1184.java:80-100`） | 先排除：定时模式且 `args[5]==0`、`slowModeTimer>0`（用 `m1001`=`this$0` 拿到 EnterView）；否则 `setResult(null)` 取消 + 弹 `SendingGif`，OK → 重放 |

**13.4.4 核对**：锚点全部存在，但注意重载变化。

```java
// ChatActivityEnterView.java:17369
public void onStickerSelected(TLRPC.Document sticker, String query, Object parent, MessageObject.SendAnimationData sendAnimationData,
                              boolean clearsInputField, boolean notify, int scheduleDate, int scheduleRepeatPeriod) {
// ChatActivityEnterView.java:16604
protected void createEmojiView() {
// ChatActivityEnterView.java:16633
emojiView.setDelegate(new EmojiView.EmojiViewDelegate() { ... });
// EmojiView.java:368
private EmojiViewDelegate delegate;
// ChatActivityEnterView.java:17018（7 参，转调 9 参）
public void onGifSelected(View view, Object gif, String query, Object parent, boolean notify, int scheduleDate, int scheduleRepeatPeriod) {
    onGifSelected(view, gif, query, parent, notify, scheduleDate, scheduleRepeatPeriod, null, false);
}
// ChatActivityEnterView.java:17022（9 参，真正的实现）
public void onGifSelected(View view, Object gif, String query, Object parent, boolean notify, int scheduleDate, int scheduleRepeatPeriod,
                          MediaController.PhotoEntry entry, boolean invertMedia) {
```

贴纸真正的发送在 `SendMessagesHelper#sendSticker(...)`（`:17393`），所以取消 `onStickerSelected` 就能完全阻止发送。

**移植写法**：

1. 贴纸：`hook(ChatActivityEnterView.class.getDeclaredMethod("onStickerSelected", TLRPC.Document.class,
   String.class, Object.class, MessageObject.SendAnimationData.class, boolean.class, boolean.class,
   int.class, int.class))` → before 弹窗，取消返回 null，OK 走 ORIGIN。
2. GIF：
   ```java
   Method create = ChatActivityEnterView.class.getDeclaredMethod("createEmojiView");
   hook(create).intercept(chain -> {           // after 语义
       Object r = chain.proceed();
       Object ev = getField(chain.getThisObject(), "emojiView");
       Object delegate = getField(ev, "delegate");
       if (delegate != null) hookGif(delegate.getClass());   // 幂等：先记 class，装过就跳过
       return r;
   });
   // hookGif 只挑 9 参那个重载，别把 7 参也 hook 了，否则一次点击弹两次
   for (Method mm : cls.getDeclaredMethods())
       if (mm.getName().equals("onGifSelected") && mm.getParameterCount() == 9) { ... }
   ```
   `delegate` 是 javac 生成的匿名类，outer 实例字段名是 `this$0`（对应参考的 `g1.m1001`）；
   非混淆构建下可用（模块只支持 R8 关闭的宿主）。

**结论：🟡 可做，有成本。** 贴纸部分很简单；GIF 部分必须「先等 `createEmojiView` 跑完 → 反射拿匿名 delegate →
运行时给它的 9 参 `onGifSelected` 装钩子」，还要处理重载去重和重复安装。锚点都在，属于工程量大但风险低。

---

### 2.4 默认禁用链接预览（`disableLinkPreviewByDefault` → `defpackage/C1415.java`）

**参考实现**（`C1415.java:73-81`）装了三条：

| Hook | 类型 | 拦截动作 |
|---|---|---|
| `ChatActivity#showFieldPanelForWebPage(boolean, WebPage, boolean)` | before（`mo26`） | `args[1] = null` —— 不再弹「链接预览」面板（`C1415.java:14-16`） |
| `ChatActivityEnterView` **构造器**（`m981`，5 参） | after（`mo32`） | 反射把 `messageWebPageSearch` 置 false，并 `addTextChangedListener` 一个 TextWatcher，每次输入变化再置 false（`C1415.java:48-51`） |
| `ChatActivityEnterView#setWebPage(WebPage, boolean)` | before（`mo26`） | `args[0]=null; args[1]=FALSE` —— 不允许挂 web page（`C1415.java:58-62`） |

**13.4.4 核对**：三条都在。

```java
// ChatActivity.java:15556
public void showFieldPanelForWebPage(boolean show, TLRPC.WebPage webPage, boolean cancel) {
    showFieldPanel(show, null, null, null, webPage, true, 0, null, cancel, 0, true);
// ChatActivityEnterView.java:11419
public void setWebPage(TLRPC.WebPage webPage, boolean searchWebPages) {
    messageWebPage = webPage;
    messageWebPageSearch = searchWebPages;
// ChatActivityEnterView.java:983
private boolean messageWebPageSearch = true;
// 构造器：:3936（4 参）/ :3941（5 参，含 Theme.ResourcesProvider）—— 与参考的 m981 参数表一致
```

**更省事的等价锚点**（推荐）：发送参数里就有开关，且 Telegram 自己就用这个办法关预览：

```java
// SendMessagesHelper.java:12356
public boolean searchLinks = true;
// SendMessagesHelper.java:4461 → :5487
boolean searchLinks = sendMessageParams.searchLinks;   // :4461
...
if (!searchLinks) { reqSend.no_webpage = true; }        // :5487-5489
// ChatActivityEnterView.java:12372-12374 现成的先例
if (parentFragment != null && parentFragment.getCurrentChat() != null && !ChatObject.canSendEmbed(parentFragment.getCurrentChat())) {
    params.searchLinks = false;
    params.mediaWebPage = null;
}
```

**移植写法**：before 钩 `SendMessagesHelper#sendMessage(SendMessageParams)`（`SendMessagesHelper.java:4441`），
`searchLinks=false`、`mediaWebPage=null`，然后 `chain.proceed()`。
可选再加 `ChatActivityEnterView#setWebPage` 的 before（`args[0]=null,args[1]=false`）让输入框连预览面板都不弹。
不需要碰构造器和 TextWatcher。

**结论：✅ 直接可做。** 锚点存在且逻辑独立；`no_webpage=true` 是标准协议字段（用户手动关预览走的就是这条路），
无被服务器拒绝的风险。唯一副作用是编辑旧消息时也不会再自动找链接预览，属于功能预期。

---

### 2.5 发送消息前确认（`confirmBeforeSendingMessage` → `defpackage/C1186.java`）

**参考实现**（`C1186.java:58-64`）：一条

| Hook | 类型 | 拦截动作 |
|---|---|---|
| `ChatActivityEnterView#sendMessageInternal(boolean, int, int, long, boolean)` | before（`mo26`） | `args[4]`（`allowConfirm`）为 false 时**直接放行**；否则 `setResult(FALSE)` 取消，弹 `SendMessage`/`AreYouSure`，OK → `mj.m1320` 重放（`C1186.java:36-48`） |

**13.4.4 核对**：存在，参数表逐一对上。

```java
// ChatActivityEnterView.java:11780
protected boolean sendMessageInternal(boolean notify, int scheduleDate, int scheduleRepeatPeriod, long payStars, boolean allowConfirm) {
    final boolean allowConfirmFinal = allowConfirm && !animatorEphemeralMessageVisibility.getValue();
    final Runnable send = () -> { ... };
// 内部重入（allowConfirm=false）的证据
// :11805
sendMessageInternal(notify, scheduleDate, scheduleRepeatPeriod, payStars, false);
// :11932
boolean alertShown = AlertsCreator.ensurePaidMessageConfirmation(currentAccount, dialog_id, getMessagesCount(),
        starsPrice -> sendMessageInternal(notify, scheduleDate, scheduleRepeatPeriod, starsPrice, false), payStars);
```

**移植写法**：

```java
Method m = ChatActivityEnterView.class.getDeclaredMethod("sendMessageInternal",
        boolean.class, int.class, int.class, long.class, boolean.class);
hook(m).intercept(chain -> {
    if (!(Boolean) chain.getArg(4)) return chain.proceed();     // 内部二次调用不弹
    if (bypass.get()) return chain.proceed();                   // 已确认
    Object self = chain.getThisObject(); Object[] args = chain.getArgs().toArray();
    postDialog(self, "发送消息", "确定发送？",
            () -> invokeOrigin(m, self, args));
    return Boolean.FALSE;                                       // 取消本次发送
});
```

**结论：✅ 直接可做。** 单锚点、签名完全对齐、返回 boolean 好取消；必须照抄 `args[4]` 判据（否则付费消息
确认后会再弹一次）。小瑕疵：取消后 `sendMessageInternal` 返回 false，调用方会按 `!shownDialog` 关闭
`MessageSendPreview`（`:7600-7603`、`:7721-7724`），表现为「预览面板以已发送动画收起」，可接受。

---

### 2.6 发送 Bot 指令前确认（`confirmBeforeSendingBotCommand` → `defpackage/C1177.java`）

**参考实现**（`C1177.java:60-61`）：一条（hookAllMethods）

| Hook | 类型 | 拦截动作 |
|---|---|---|
| `ChatActivityEnterView#setCommand`（**hookAllMethods**） | before（`mo26`） | 放行条件：`args[2]`（长按）为真、或 `args[1]` 不是以 `/` 开头、或 `args[0]` 不是「超级群里的消息」；否则 `setResult(null)` 取消并弹 `SendCommand`，OK → 重放（`C1177.java:36-48`） |

「超级群」判据 = `l0.m1211(messageObject)`：

```java
// l0.java:209-219（C1104.m2514 反射调的是静态的 ChatObject.isMegagroup(int,long)）
long channelId = messageOwner.peer_id.channel_id;
if (channelId == 0) return false;
return ChatObject.isMegagroup(account, channelId);
```

**13.4.4 核对**：存在，但多了一个参数（参考按 3 参写，索引仍成立）。

```java
// ChatActivityEnterView.java:14394
public void setCommand(MessageObject messageObject, String command, boolean longPress, boolean username) {
    if (command == null || getVisibility() != VISIBLE || messageEditText == null) return;
    if (longPress) { ... } else {
        ...
        SendMessagesHelper.getInstance(currentAccount).sendMessage(sendMessageParams);   // :14434
    }
}
```

`longPress=true` 只是把指令填进输入框（不发送）；`longPress=false` 直接 `sendMessage`（`:14424-14434`），
所以取消 `setCommand` 就能完全阻止发送。

**移植写法**：`getDeclaredMethod("setCommand", MessageObject.class, String.class, boolean.class, boolean.class)`
→ before：`if ((Boolean) chain.getArg(2)) return chain.proceed();`；`command` 不以 `/` 开头放行；
`messageObject == null` 放行；取 `messageOwner.peer_id.channel_id`，为 0 放行；再反射调
`ChatObject.isMegagroup(int currentAccount, long chatId)`（`ChatObject.java:2118`，**静态**）判断；
命中则弹窗 + `return null`，OK 走 ORIGIN 重放。

**结论：✅ 直接可做。** 单锚点、逻辑独立；「只在超级群里弹」这个条件正好实现需求里「机器人界面不受影响」，
照抄参考即可。

---

### 2.7 发送语音/录像前确认（`ConfirmBeforeSendingVoiceOrRecordVideoMessage` → `defpackage/C1190.java`）

**参考实现**（`C1190.java:152-164`）：两条（`k8.f2034`（disableAudioVideoButton）开启时整条不装）

| Hook | 类型 | 拦截动作 |
|---|---|---|
| `MediaController#stopRecording(int, boolean, int, boolean, long)` | before（`mo26`） | `args[0]==1` 时 `runOnUIThread` 弹 `SendVoiceMessage`/`AreYouSure` 并 `setResult(null)` 取消；**Cancel 按钮把 `args[0]` 改成 0（丢弃录音）后重放**，OK 保持 1 重放（`C1190.java:69-74`、`C1190.java:36-50`） |
| `ChatActivity$ChatActivityEnterViewDelegate#needStartRecordVideo(int, boolean, int, int, int, long, long)` | before（`mo26`） | state ∈ {1,3,4} 时弹 `SendVideoMessage`；**Cancel 把 state 改 5（丢弃录像）后重放**，OK 保持原 state 重放（`C1190.java:136-142`、`C1190.java:102-117`） |

**13.4.4 核对**：

- 语音：**存在**，参数表一致。

```java
// MediaController.java:5512
public void stopRecording(final int send, boolean notify, int scheduleDate, boolean once, long payStars) {
    if (audioRecorderV2Active) { stopRecordingV2(send, notify, scheduleDate, once, payStars); return; }
// 调用点（EnterView 的发送语音）
// ChatActivityEnterView.java:4438
MediaController.getInstance().stopRecording(isInScheduleMode() ? 3 : 1, true, 0, voiceOnce, 0);
```

- 录像：**锚点不存在（已改名/重构）**。13.4.4 的委托接口在 `ChatActivityEnterView` 里：

```java
// ChatActivityEnterView.java:290
public interface ChatActivityEnterViewDelegate {
// ChatActivityEnterView.java:328  ← 抽象方法，无法 hook
void needStartRecordVideo(int state, boolean notify, int scheduleDate, int scheduleRepeatPeriod, int ttl, long effectId, long stars);
// ChatActivity.java:654
public InstantCameraViewBase instantCameraView;
// ChatActivity.java:2376 / :2384（ChatActivity 里的匿名实现）
public void needStartRecordVideo(int state, boolean notify, int scheduleDate, int scheduleRepeatPeriod, int ttl, long effectId, long stars) {
    ...
    } else if (state == 1 || state == 3 || state == 4) {
        instantCameraView.send(state, notify, scheduleDate, 0, ttl, effectId, stars);
// InstantCameraViewBase.java:145（抽象）/ InstantCameraView2.java:497（实现）
public void send(int state, boolean notify, int scheduleDate, int scheduleRepeatPeriod, int ttl, long effectId, long stars) {
    if (state == 3) { pauseForPreview(); return; }         // :507-510
    if (state != 1 && state != 4 || pendingSend != null) return;   // :511
```

**移植写法**

- 语音（照抄参考）：before 钩 `stopRecording`，`send==1` 时弹窗；`return null` 取消。
  Cancel 分支需要「放行但带改参」→ `chain.proceed(new Object[]{0, notify, date, once, payStars})`。
- 录像（换锚点）：before 钩 `InstantCameraView2#send(...)`（或更通用地 `InstantCameraViewBase` 的实现类），
  只在 `state==1 || state==4` 时弹窗（**不要拦 state==3**，那是暂停预览）；取消时 `return null`，
  另外反射调 `InstantCameraViewBase#cancel(boolean)`（`:559` 实现）把录好的片段丢掉，避免相机卡在暂停态。
  也可以换第二条路：从 `ChatActivity` 的 `chatActivityEnterView.delegate` 拿匿名类，hook 它的
  `needStartRecordVideo`（具体类、可 hook），但那样要处理多个页面（`PeerStoriesView`、`GiftMessageBottomSheet`
  等都实现了该接口，见 grep 结果），反而更碎。

**结论：🟡 可做，有成本。** 语音一条锚点即可移植；录像因为 13.4.4 把 `InstantCameraView` 重构成
`InstantCameraViewBase/InstantCameraView2`、委托接口也搬了家，参考那条接口 hook 在 13.4.4 **装不上**，
必须换锚点并额外处理「取消时丢弃片段」的状态回滚。

---

### 2.8 静音发送消息（`silentSendMessage` → `defpackage/e9.java`）

**参考实现**（`e9.java:148-153`）装了 3 条：

| Hook | 类型 | 拦截动作 |
|---|---|---|
| `ChatActivityEnterView` 构造器（5 参，`m981`） | before（`mo26`） | `args[3] = TRUE`（强制 `isChat=true`），让输入栏走群聊分支（`e9.java:86-91`） |
| 同一构造器 | after（`mo32`） | 按模块自己存的按会话静音状态设置 `notifySilentDrawable.setCrossOut`，并把 `notifyButton` 的点击换成「切换模块 DB 里的静音标记 + 更新图标/无障碍描述」（`e9.java:56-82`） |
| `ChatActivityEnterView#updateScheduleButton(boolean)` | before + after | before：同步图标状态；after：`notifyButton.setVisibility(VISIBLE)` 并调 `updateFieldRight(...)`，即**在所有会话里都显示静音按钮**（`e9.java:98-137`） |

真正让它生效的是**通用发送钩子** `m7.C0434`（`m7.java:53-57`）：

```java
// m7.java:53-57（SendMessageHook）
if (k8.f2037) {                                   // 默认静音（见 2.9）
    sendMessageParams.notify = false;
} else if (!e9.f1495.m2349()) {                   // 手动静音功能已生效
    sendMessageParams.notify = C1331.m2753(j, m2035);   // 读模块自己的 per-dialog 标记
}
```

即：**手动/默认静音都不改 UI 里的 `notify` 参数，而是在 `SendMessagesHelper#sendMessage(SendMessageParams)`
入口把 `notify` 字段改掉**。

**13.4.4 核对**：锚点都在，而且 Telegram 自己已经有一套静音发送机制。

```java
// ChatActivityEnterView.java:753 / :454 / :729
private ImageView notifyButton;
private CrossOutDrawable notifySilentDrawable;
private LinearLayout attachLayout;
// ChatActivityEnterView.java:4177-4206（按钮创建 + 原生点击逻辑，写 pref）
notifyButton.setVisibility(canWriteToChannel && (delegate == null || !delegate.hasScheduledMessages()) ? VISIBLE : GONE);
...
MessagesController.getNotificationsSettings(currentAccount).edit().putBoolean("silent_" + dialog_id, silent).commit();
// ChatActivityEnterView.java:15788-15804（每次刷新都会重新读 pref 并按 canWriteToChannel 决定可见性）
silent = MessagesController.getNotificationsSettings(currentAccount).getBoolean("silent_" + dialog_id, false);
canWriteToChannel = ChatObject.isChannel(currentChat) && (currentChat.creator || ...) && !currentChat.megagroup;
```

**关键坑**：每次发送时 EnterView 会把 pref 覆写掉：

```java
// ChatActivityEnterView.java:11790-11795（sendMessageInternal 里的 send Runnable）
if (parentFragment != null) {
    TLRPC.Chat chat = parentFragment.getCurrentChat();
    TLRPC.User user = parentFragment.getCurrentUser();
    if (user != null || ChatObject.isChannel(chat) && chat.megagroup || !ChatObject.isChannel(chat)) {
        MessagesController.getNotificationsSettings(currentAccount).edit().putBoolean("silent_" + dialog_id, !notify).commit();
    }
}
```

所以「按钮一按就永久静音」不能只靠 pref，必须在发送参数层再覆盖一次（参考实现正是这么做的，见上 `m7.java:53-57`）。

**silent 标志的完整传递链**（本组必答项）：

```
ChatActivityEnterView.sendMessageInternal(notify, …)             // 11780
  → SendMessagesHelper.SendMessageParams.of(…, notify, …)        // 文本：12363（notify 在第 10 参）
  → 或 onStickerSelected / stopRecording 等各自构造 params        // 17393 / 4438
SendMessagesHelper.getInstance().sendMessage(params)               // 4441
  → boolean notify = sendMessageParams.notify;                    // 4466
  → newMsg.silent = !notify || getNotificationsSettings()
                    .getBoolean("silent_" + peer, false);         // 5006
  → TLRPC.TL_messages_sendMessage#silent / TL_messages_sendMedia#silent
      reqSend.silent = newMsg.silent;                             // 5397（媒体 :5462/:5537/:5557，定时 :5903 等）
  → 服务器据 silent 决定是否推送声音提示（服务器侧判定，客户端只负责置位）
```

**移植写法**：

1. before 钩 `ChatActivityEnterView#updateScheduleButton(boolean)` → `chain.proceed()` 之后
   反射把 `notifyButton.setVisibility(View.VISIBLE)`（仅当会话可发言且 `delegate.hasScheduledMessages()==false`，
   可复用原生判据）；before 阶段按「我们自己存的按会话静音状态」设置 `CrossOutDrawable.setCrossOut`。
2. 点击：反射替换 `notifyButton` 的 listener（`View#setOnClickListener` 可反射调用），
   写我们自己的存储（`XposedInterface#getRemotePreferences(...)` 或宿主 SharedPreferences），
   不动 Telegram 的 `"silent_"` pref（避免和原生语义打架）。
3. before 钩 `SendMessagesHelper#sendMessage(SendMessageParams)`：
   `Field f = params.getClass().getField("notify"); if (我们的标记) f.setBoolean(params, false);` 再 `proceed()`。

**结论：🟡 可做，有成本。** 三处改动（输入栏加按钮 + 自有状态存储 + 发送参数覆盖），锚点全部核实存在；
真正的工作量在「让按钮在非频道会话里也能出现并且不压到发送/附件按钮布局」（`updateFieldRight`，`:13293`）。

---

### 2.9 默认静音发送消息（`defaultSilentSendMessage`，无独立处理类）

**参考实现**：没有单独的处理类，只是 `SendMessageHook`（`defpackage/m7.java`）里的一个分支：

```java
// m7.java:911-917（mo25）——这是整个模块的通用发送钩子，不属于本功能
m2346(g1.m984("org.telegram.messenger.SendMessagesHelper", "sendMessage",
        org.telegram.inject.messenger.SendMessagesHelper.SendMessageParams.CLASS, new m7.C0434()));
// m7.java:53-57（C0434 = before）
if (defpackage.k8.f2037) {                 // 开关：k8.java:528 初始化，:738-740 开关变更
    sendMessageParams.notify = false;
}
// m7.java:61
methodHookParam.args[0] = sendMessageParams.create();   // 反射回写（模块用一份字段同构的包装类）
```

开关值：`k8.java:528` `f2037 = mainHook.m1289("defaultSilentSendMessage", false)`；
设置界面注册在 `i8.java:258`（`R.string.DefaultSilentSendMessage` = 「默认静音发送消息」）。

**13.4.4 核对**：存在。

```java
// SendMessagesHelper.java:4441
public void sendMessage(SendMessageParams sendMessageParams) {
// SendMessagesHelper.java:12335 / :12361
public static class SendMessageParams { ... public boolean notify; ... }
// SendMessagesHelper.java:4466 → :5006
boolean notify = sendMessageParams.notify;
...
newMsg.silent = !notify || MessagesController.getNotificationsSettings(currentAccount).getBoolean("silent_" + peer, false);
```

**移植写法**（本组最省事的一条，不需要任何 UI）：

```java
Method m = SendMessagesHelper.class.getDeclaredMethod("sendMessage",
        Class.forName("org.telegram.messenger.SendMessagesHelper$SendMessageParams", false, cl));
Field notifyField = paramsClass.getField("notify");
hook(m).setId("tf.defaultSilent").setExceptionMode(PROTECTIVE).intercept(chain -> {
    if (prefs.getBoolean("defaultSilentSendMessage", false)) {
        Object p = chain.getArg(0);
        if (p != null) notifyField.setBoolean(p, false);
    }
    return chain.proceed();
});
```

不需要像参考那样准备一个字段同构的包装类（那是为了改动多个字段时省反射），单改 `notify` 一个字段直接
`Field#setBoolean` 即可。开关放模块自己的设置页（新建，见 3 节说明）。

**结论：✅ 直接可做。** 一条 before-hook + 一个布尔开关；`silent` 是标准协议字段，服务器接受，无被拒风险。
副作用（需在功能说明里写清）：**所有**经 `sendMessage(SendMessageParams)` 发出的内容都会静音，
包括文件/贴纸/日程消息，以及 `ChatActivity` 里给 bot 发的 `/start`（`ChatActivity.java:8719`/`:8736`），
另外 `ChatActivityEnterView.java:11794` 会把 pref 写成 `false`（不影响我们每次发送前的覆盖，但会让原生静音按钮的
勾选状态在发完后复位）。

---

## 3. 本组小结

**能立刻做（5 项，都是单锚点、无 UI 注入）**

| 功能 | 锚点 |
|---|---|
| 向下翻页前确认 | `ChatActivity#onPageDownClicked()` `ChatActivity.java:11298` |
| 发送消息前确认 | `ChatActivityEnterView#sendMessageInternal(Z,I,I,J,Z)Z` `:11780` |
| 发送 Bot 指令前确认 | `ChatActivityEnterView#setCommand(MessageObject,String,Z,Z)` `:14394` |
| 默认禁用链接预览 | `SendMessagesHelper#sendMessage(SendMessageParams)` `:4441`（`searchLinks`/`mediaWebPage` 字段） |
| 默认静音发送消息 | 同上锚点（`notify` 字段） |

「默认禁用链接预览」与「默认静音发送消息」共用同一个发送入口，可以两条 Hook 并排装，互不干扰（各改自己的字段）。

**要先搭基础设施的（4 项）**

- 「加入聊天前确认」：要在 `ChatActivity`/`TopicsFragment` 两套 UI 上判断「这个按钮当前是加入」，
  建议方案 B（拦 `MessagesController#addUserToChat` + 回滚 `showBottomOverlayProgress`）。
- 「发送 GIF 或贴图前确认」：需要「运行时 hook 匿名 delegate 类」这套小框架（只此一项用到）。
- 「发送语音/录像前确认」：录像必须改锚到 `InstantCameraView2#send` 并处理丢弃片段。
- 「静音发送消息」：要在输入栏插/放行按钮，并自带按会话状态存储。

**共同的一次性基础设施（不计入单项成本，但必须做）**

1. **设置界面 + 偏好存储**：`Tele-Fuck` 目前 `MainActivity` 只是说明页（`app/src/main/java/com/telefuck/localpremium/MainActivity.java`），
   没有任何开关存储；本组 9 项每一项都需要一个用户开关。`libxposed` 提供
   `XposedInterface#getRemotePreferences(String)` 可用于宿主侧读取，模块侧仍需一个设置页 + 同步机制。
2. **确认对话框封装**：统一封装一次（`AlertDialog.Builder` 反射 + `OnButtonClickListener` 的 Proxy），
   7 个确认类功能共用。
3. **「先拦后放」工具方法**：封装 `saveArgs(chain)` + `invokeOrigin(method, thisObj, args)`，
   等价参考实现的 `mj.m1320`。所有确认类功能共用。

**建议放弃 / 降级的点**

- 参考实现里「改按钮文字当标记」的做法（`C1165`/`C1173`）不要照抄：13.4.4 的底部按钮是
  `UnreadCounterTextView`（`ChatActivity.java:492/8662`，自定义 View），换文字会直接改到用户可见文案。
  改用 view tag 或自己维护状态。
- `C1165` 里对 `TopicsFragment` 的两条 hook 可以被 `joinToGroup()`（`TopicsFragment.java:2237`）单点替代。
- 参考实现对 `ChatActivity$ChatActivityEnterViewDelegate` 的 hook 在 13.4.4 **无效**（类名/结构都变了），
  移植时必须换锚点，不要以为「参考能跑所以能跑」。

**本组无 ❌ 项**：9 项都能在客户端侧实现，差别只在工程量与需要几张锚点。
