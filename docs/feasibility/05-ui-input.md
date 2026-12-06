# G5「界面杂项与输入」可行性分析（8 项）

- 分析对象：Tele-Fuck（LSPosed 模块，libxposed API 102，目前只有「本地会员」8 个 Hook）
- 参考实现：TAuxiliary 13.4.1.4（已解密，`tele-fuck/.Tool/out/TAuxiliary_dec/`）
- 目标源码：Telegram 13.4.4（`telegram/Telegram-Android/TMessagesProj/src/main/java/`）
- 结论：这 8 项**全部落在客户端可改范围**（纯 UI/输入层），没有一项由服务器判定；难点不在「能不能」，而在「拦截点选得对不对」与「改完会不会崩」。

## 0. 读参考实现前必须纠正的三件事

1. **`b1` 的钩子方向**（实测 `defpackage/b1.java:43-60`，与简报 §3「勘误」一致）：
   - `b1.mo26(...)` 由 `beforeHookedMethod` 调用 → **before**（在 before 里 `setResult(...)` = 跳过原方法）
   - `b1.mo32(...)` 由 `afterHookedMethod` 调用 → **after**（改的是已执行完的返回值）
   - `c1` 继承 `b1` 并重写 `mo26`（`c1.java:41-43`）：`methodHookParam.setResult(mo763(param))` → **before 里替换返回值 = 跳过原方法**；
     `c1.f1163`（`c1.java:7-20`）是「一律返回 null」的常量钩子；`d1` 是它的「返回指定常量」版本。
   这条决定第 1、3、5、6、7 项是「before 拦住原方法」（不是 after 改结果），第 4、8② 项是「跳过原方法直接给返回值」。
2. **`g1.m1001(obj)` 不是 `getParent()`**，而是读「匿名/内部类的合成外层引用」：依次尝试 `this$0` → `f$0` → `a`（`g1.java:344-354`）。
   第 5 项的门控语义完全依赖这一点（见 §2.5）。
3. **参考实现自带一份 `org.telegram.inject.ui.Cells.ChatMessageCell`**（注入副本），其中 `m1529()~m1547()` 全是
   「反射读真实 `ChatMessageCell` 私有字段」的静态 getter：`adminLayout`(m1529)、`nameLayout`(m1545)、
   `currentTimeString`(m1537)、`currentUser`(m1538)、`currentChat`(m1535)、`currentMessageObject`(m1536)、
   `getThemedColor()`(m1542)、`avatarImage`(m1530) …（`ChatMessageCell.java:274-381`）。
   **这就是「为什么参考实现能改私有字段」**：它靠注入副本里的公开 getter + `g1.m978` 反射写字段；
   Tele-Fuck 不必注入副本，直接对真实类 `hook` + `Field#setAccessible` 即可，但要自己复刻这些读取逻辑。

API 102 实况（已用 javap 核对 `tele-fuck/Tele-fuck/libs/libxposed-api-102.jar`）：
`hook(Executable)` → `HookBuilder.setId/setExceptionMode/intercept`；`Chain` 提供
`getThisObject()`、`getArgs()`、`getArg(int)`、`proceed()`、`proceed(Object[])`；
**没有 `hookAllMethods`/`hookAllConstructors`**，多重重载要自己遍历 `getDeclaredMethods()/getDeclaredConstructors()`。
另外 `XposedInterface#getRemotePreferences(String)` 存在，可直接作为「开关存储」的现成通道。

---

## 1. 汇总表

| # | 功能（TA 功能键 / 中文名） | 参考实现锚点（类#方法 → 拦截动作） | Telegram 13.4.4 核对 | 结论 | 说明 |
|---|---|---|---|---|---|
| 1 | `highLightAdminLabel` 高亮显示管理员头衔 | `ChatMessageCell#drawNamesLayout(Canvas,float)`（before）→ 用「名字取色」的结果重建 `adminLayout` 的 `StaticLayout`（改 paint 颜色） | `存在`：`ChatMessageCell.java:19469`（同签名），`adminLayout` 私有字段 `:1634`，绘制 `:19822`，`Theme.chat_adminPaint` `Theme.java:2133`，`Theme.keys_avatar_nameInMessage` `Theme.java:2435` | ✅ | 一个 before 钩子 + 复刻 measureTime 里同一套取色分支即可；无数据副作用，唯一代价是参考实现**每帧**重建 StaticLayout（可改挂 `measureTime` 只重建一次）。 |
| 2 | `showMessageId` 显示消息 ID | 无独立处理类。实现藏在功能键 `ChatMessageCellHook` 的 `C1100$C1103` 里：`ChatMessageCell#measureTime(MessageObject)`（after）→ `currentTimeString` 末尾追加 `" " + messageOwner.id`，并把 `timeTextWidth`/`timeWidth` 加上实测宽度 | `存在`：`ChatMessageCell.java:15696`（`void measureTime(MessageObject)`）；`currentTimeString` `:1679`、`timeTextWidth` `:1676`、`timeWidth` `:1675`；时间串拼装 `:15768-15775`、宽度计算 `:15806` | 🟡 | 机制成立且只改绘制文本；坑是气泡宽度 `backgroundWidth` 在同一方法里已经算完，after 钩子只补时间宽度，长 ID 会贴边/溢出，需要额外补宽度或触发重排。 |
| 3 | `forceShowDownloadsButton` 始终显示下载按钮 | `DialogsActivity#checkUi_itemDownloadsVisibility()`（before）→ 写 `downloadsItemVisible=true`，并按「是否有正在下载的文件」替换 `downloadsItem` 的图标 | `存在`：`DialogsActivity.java:14063`（同签名私有方法，`:14064` 读 `downloadsItemVisible`）；字段 `downloadsItem` `:506`、`downloadProgressIcon` `:507`、`downloadsItemVisible` `:508`、`proxyDrawable` `:514`、`doneItem` `:513`；`updateProxyButton` `:10413-10429` | ✅ | 只写一个 boolean + 可选图标处理；`FragmentFloatingButton.setAnimatedVisibility()`（`:295-303`）会按 factor 直接 `setAlpha/setScale/setVisibility`，所以强制 `true` 就能常显。 |
| 4 | `disableShortNumberFormat` 禁止舍入 | `LocaleController#formatShortNumber(int,int[])`（替换返回值）→ 写 `rounded[0]=number`，返回千分位完整数字 | `存在`：`LocaleController.java:2892`（同签名 `public static String formatShortNumber(int, int[])`） | ✅ | 全组最干净的一项：3 行代码即可，且官方自己的无障碍分支就是同样写法（`ChatAvatarContainer.java:1340-1341`）。副作用是「1.2K」类文本全部变长（阅读量/回复/投票人数也一起变），可能换行。 |
| 5 | `plusDisableSwipeToReplyVibration` 禁用滑动回复时的震动反馈 | `android.view.View#performHapticFeedback(int,int)`（before）→ 当 `args[0]==3(KEYBOARD_TAP)`、`args[1]==2(FLAG_IGNORE_GLOBAL_SETTING)`、`thisObject instanceof RecyclerListView`、其 `this$0 instanceof DialogsActivity` 且 `DialogsActivity.canShowHiddenArchive==true` 时 `setResult(false)` | `存在`（框架方法恒在）：13.4.4 匹配点是 `DialogsActivity.java:4251`（下拉归档提示，`DialogsRecyclerView` 是非静态内部类 `:1707`，`canShowHiddenArchive` `:726/:4247`）。**但聊天内左滑回复的震动在 `ChatActivity.java:5197`（同 (3,2)，`this$0` 是 `ChatActivity`），参考实现不覆盖** | 🟡 | 参考实现的名字叫 swipe-to-reply，实际拦的是「会话列表下拉归档」的震动；要满足用户语义，必须把门控改成 `this$0 instanceof ChatActivity`（或直接放宽到所有 (3,2)，但那会误伤键盘点击等）。 |
| 6 | `disableActionsVibrations` 操作中禁用振动 | ① `android.os.SystemVibrator#vibrate`（**所有重载**，before）→ 返回 null；② `View#performHapticFeedback(int,int)`（before）→ (3,2) 无条件 `setResult(false)` | ①`部分存在`：Telegram 源码不直接引用 `SystemVibrator`（grep 0 命中），它走 `AndroidUtilities.getVibrator()` `:4681-4686`（`getSystemService(VIBRATOR_SERVICE)`）→ 例 `BotWebViewVibrationEffect.java:44-48`；运行时实现类才是隐藏类 `android.os.SystemVibrator` ②`存在`：调用点 100+ 处，例 `ChatActivity.java:5197`、`DialogsActivity.java:8455`、`ChatMessageCell.java:5053` | ⚠️ | ② 可行但「全拦」= 键盘/表情/投票等所有反馈一起没（字面上就是「操作中禁用」，但用户可能只想关一类）；① 依赖隐藏类 + 具体 ROM 实现，`setResult(null)` 全局静音所有应用内振动，风险最高，建议改写成「动态对 `AndroidUtilities.getVibrator()` 运行时类装 hook」。 |
| 7 | `hideInstantCamera` 隐藏即时相机 | `ChatAttachAlertPhotoLayout` 构造函数（before）→ `args[3]=false` | `存在`：`ChatAttachAlertPhotoLayout.java:760` 唯一构造器 `(ChatAttachAlert, Context, boolean forceDarkTheme, boolean needCamera, Theme.ResourcesProvider)`，`this.needCamera=needCamera` `:763`，`new PhotoAttachAdapter(context, needCamera)` `:852` | ✅ | 参数位 1:1 对上（`args[3]` 就是 `needCamera`），设 false 后相机格不再生成；13.4.4 只有一个构造器，照抄 `hookAllConstructors` 不会越界，但仍要 try/catch 兜跨版本。 |
| 8 | `disableAudioVideoButton` 禁用 录音/拍摄 按钮 | ① `ChatActivityEnterView` 5 参构造器（after）→ 把 `audioVideoButtonContainer` 从父容器 `removeView`；② `ChatActivityEnterView#getSendButton()`（替换返回值）→ 直接返回 `sendButton` 字段 | `存在`：构造器 `ChatActivityEnterView.java:3941`（4 参 `:3936` 委托它）、`audioVideoButtonContainer` `:615`、加入 `sendButtonContainer` `:4686`、`getSendButton()` `:14916-14918`、`getSendButtonInternal()` `:14920`、`sendButton` `:598` | ⚠️ | 能实现，但 `removeView` 会让 `getParent()` 变 null，而 `:1195`、`:10174` 两处写着 `audioVideoButtonContainer.getParent().requestDisallowInterceptTouchEvent(true)` → 语音/听写开始路径可能 NPE。建议改「宽高置 0 保留 parent」，并保留 `getSendButton()` 的替换。 |

---

## 2. 逐条细节

### 2.1 高亮显示管理员头衔（`highLightAdminLabel` → `C1788`）

**参考实现怎么做的**

- 钩子：`g1.m984("org.telegram.ui.Cells.ChatMessageCell", "drawNamesLayout", Canvas.class, float.class, new C1789())`（`C1788.java:80`），
  `C1789 extends b1` 重写 `mo26` = **before**。
- 前置判断（`C1788.java:19-31`，已按 `g1/l0/zh` 语义翻译）：
  - 读 `currentUser`；若 `currentUser == null || !UserObject.isDeleted(currentUser)` 才继续；
  - 读 `nameLayout`（m1545）与 `adminLayout`（m1529），二者都非 null 才继续；
  - 要求 `drawNameLayout==true` 或 `transitionParams.animateDrawNameLayout==true`（`C0599.m1547`）；
  - 读 `currentMessageObject`（`currentMessageObject == null` 时走 `l0.m1190` = `shouldDrawWithoutBackground()` 分支）。
- 取色：**完整复刻 `measureTime` 里给「发件人名」选颜色的分支**（顺序与 Telegram 一致）：
  1. `MessageObject.overrideLinkColor >= 0` → 用它；
  2. `isSponsored()` 且 `sponsoredChatInvite` 是 `ChatInvite` → 读 `color` 字段（`rb.m1883`）；
  3. `isSponsored()` 且 `sponsoredChatInvite.chat != null` → `ChatObject.getColorId(chat)`（`rb.m1882` + `C1104.m2517`）；
  4. `isFromUser()` 且 `currentUser != null` → `UserObject.getColorId(currentUser)`（`zh.m2158`）；
  5. `isFromChannel()` 且 `currentChat != null` → `ChatObject.getColorId(currentChat)`。
  索引 `< 7` → `Theme.keys_avatar_nameInMessage[idx]`（参考实现里是 `C0595.f2706[]`，`C0595.java:11/506`，7 个元素，正好对应
  `Theme.java:2435` 的 `{Red,Orange,Violet,Green,Cyan,Blue,Pink}`），再 `ChatMessageCell#getThemedColor(key)`；
  索引 `>= 7` → 从「自定义配色集合」取（`p0.C0693.m1694` / `p0.C0692.m1693`，即 `ThemeColors` 那套）。
  另外两个兜底分支直接取 `Theme` 的固定 key（贴纸名 / 自己的转发名颜色，`C1788.java:28/35/38/57/60`）。
- 改什么：`new TextPaint(Theme.chat_adminPaint)` → `setColor(color)` → 用**原 adminLayout 的 text/width/alignment/spacing** 重建
  `new StaticLayout(...)` → `g1.m978(thisObject, layout, "adminLayout")` 写回私有字段（`C1788.java:52-54/64-66`）。
  效果 = 管理员头衔文字改用「发件人名」的颜色（与中文说明「管理员头衔跟随名称颜色」完全一致，`strings.xml:504-505`）。
- 副作用：钩在绘制路径上，**每一帧**都 new TextPaint + new StaticLayout + 重新 measure；滚动列表时有可观的分配/CPU 开销。

**Telegram 13.4.4 核对：存在**

`org/telegram/ui/Cells/ChatMessageCell.java:19469`：

```java
public void drawNamesLayout(Canvas canvas, float alpha) {
    long newAnimationTime = SystemClock.elapsedRealtime();
```

- 私有字段 `adminLayout`：`ChatMessageCell.java:1634`；`nameLayout`：`:1631`（包可见）。
- 管理员标签的原始构建：`:16286-16290`，用的是 `Theme.chat_adminPaint`：

```java
16287:  adminLayout = new StaticLayout(adminString, Theme.chat_adminPaint, adminWidth + dp(2), Layout.Alignment.ALIGN_NORMAL, 1.0f, 0.0f, false);
16288:  adminLayoutIsAdmin = isAdmin || isOwner;
```

- 绘制：`:19822` `adminLayout.draw(canvas);`（`StaticLayout` 用的是构造时那份 paint，所以换掉 `adminLayout` 就能换色）。
- 取色链可复用：`getThemedColor(int)` 在 `ChatMessageCell.java:24208`；`Theme.keys_avatar_nameInMessage` 在 `Theme.java:2435`；
  `Theme.chat_adminPaint` 在 `Theme.java:2133`（初始化 `:7741`）。

**移植到 libxposed**

不要照抄「每帧重建」，改挂 `measureTime` 的 after（`adminLayout` 是 `measureTime` 里创建的，只在内容变化时执行一次）：

```java
// 伪代码：hook ChatMessageCell#measureTime(MessageObject) after
hook(measureTime).setId("tf.highLightAdminLabel").intercept(chain -> {
    Object cell = chain.getThisObject();
    Object r = chain.proceed();                       // 先让 Telegram 正常算出 adminLayout/nameLayout
    Object admin = F_ADMIN_LAYOUT.get(cell);          // private StaticLayout adminLayout
    if (admin != null && shouldDrawNames(cell)) {
        int color = resolveNameColor(cell);           // 复刻 §2.1 的 5 个分支 + Theme.keys_avatar_nameInMessage
        TextPaint p = new TextPaint(Theme.chat_adminPaint);
        p.setColor(color);
        StaticLayout src = (StaticLayout) admin;
        F_ADMIN_LAYOUT.set(cell, new StaticLayout(src.getText(), p, src.getWidth(),
                src.getAlignment(), src.getSpacingMultiplier(), src.getSpacingAdd(), false));
        // 可选：触发一次 invalidate()
    }
    return r;
});
```

要点：`getThemedColor` 必须从 `thisObject` 上调（它是实例方法，且会走 `resourcesProvider` 主题），不能用 `Theme.getColor()` 替代。

**结论：✅ 直接可做。** 锚点存在、无数据副作用；主要工作量在「复刻取色分支」（约 30-40 行），完全不涉及 UI 基础设施。

---

### 2.2 显示消息 ID（`showMessageId`，无独立处理类）

**参考实现怎么做的（追踪过程）**

- `showMessageId` 在参考实现里**只是一个偏好位**：`k8.java:139` 声明 `f1993`，`:508` 从 `MainHook` 读默认 false，`:658` 在设置变更 switch 里赋值；
  `m8.java:319` 只是偏好键 ID 映射，`i8.java:143` 是设置界面注册（`R.string.ShowMessageId`）。**没有 `AbstractC0942` 子类的 `mo24()` 返回 `"showMessageId"`。**
- 真正的实现在功能键 **`ChatMessageCellHook`**（`C1100.java`，`mo24()` 返回 `"ChatMessageCellHook"`）：
  它一次装 3 个钩子（`C1100.java:265-267`）：`ChatMessageCell` 的 hookAllConstructors、`setAlpha(float)`、`measureTime(MessageObject)`；
  `showMessageId` 只在第 3 个钩子 `C1103`（`mo32` = **after**）里生效：

```java
// C1100.java:73-85（已解密）
if (defpackage.k8.f1993) {                                   // showMessageId
    String str = " " + defpackage.dc.m862(m1201);            // m1201 = messageObject.messageOwner；dc.m862 = 读 "id" 字段
    valueOf.append(str);                                     // valueOf 初值 = currentTimeString（m1537）
    sb.append(str);
}
if (sb.length() > 0) {
    g1.m978(thisObject, valueOf, "currentTimeString");        // 写回时间串
    int ceil = (int) Math.ceil(Theme.chat_timePaint.measureText(sb.toString()));
    g1.m974(g1.m992(thisObject,"timeTextWidth") + ceil, thisObject, "timeTextWidth");
    g1.m974(g1.m992(thisObject,"timeWidth")     + ceil, thisObject, "timeWidth");
}
```

  即：**在消息时间那一行（`currentTimeString`）末尾追加 `" 消息ID"`，再手工把两个宽度字段补上**——改的是 `ChatMessageCell` 的字段，不是 `MessageObject`。

**Telegram 13.4.4 核对：存在**

`ChatMessageCell.java:15696`（包可见，不影响 hook）：

```java
15696:  void measureTime(MessageObject messageObject) {
...
15775:              currentTimeString = timeString;
15806:      timeTextWidth = timeWidth = (int) Math.ceil(Theme.chat_timePaint.measureText(currentTimeString, 0, currentTimeString == null ? 0 : currentTimeString.length()));
```

字段：`currentTimeString` `:1679`（`CharSequence`）、`timeWidth` `:1675`（public int）、`timeTextWidth` `:1676`（int）。
`messageOwner.id` 在 13.4.4 依旧是 `TLRPC.Message.id`，用 `MessageObject.getId()` 或反射 `messageOwner.id` 都行。

**移植到 libxposed**

```java
hook(measureTime).setId("tf.showMessageId").intercept(chain -> {
    Object r = chain.proceed();
    Object cell = chain.getThisObject();
    MessageObject mo = (MessageObject) chain.getArg(0);
    if (!showMessageId || mo == null || mo.messageOwner == null) return r;
    CharSequence cur = (CharSequence) F_TIME_STRING.get(cell);
    String add = " " + mo.messageOwner.id;
    SpannableStringBuilder sb = new SpannableStringBuilder(cur == null ? "" : cur).append(add);
    int extra = (int) Math.ceil(Theme.chat_timePaint.measureText(add));
    F_TIME_STRING.set(cell, sb);
    F_TIME_TEXT_WIDTH.setInt(cell, F_TIME_TEXT_WIDTH.getInt(cell) + extra);
    F_TIME_WIDTH.setInt(cell, F_TIME_WIDTH.getInt(cell) + extra);
    return r;
});
```

坑（必须写进实现说明）：
1. `backgroundWidth`（气泡宽度）是在 `measureTime` 内部、用补宽度**之前**的 `timeWidth` 算出来的，after 钩子补不回去 →
   短气泡（纯表情、单字消息）可能出现 ID 贴边/压住状态图标。补救：同一钩子里按 `extra` 再加一次 `backgroundWidth`，
   或 `cell.invalidate()` + 对 `backgroundWidth` 做 buffer；更稳的做法是把追加放在 `measureTime` **之前**（但那时 `currentTimeString` 还没生成，需要自己重建时间串，成本更高）。
2. 只在 `drawTime` 为 true 的消息上有意义（设置消息、部分服务消息不画时间行），必要时判 `currentTimeString != null`。
3. 参考实现把功能挂在 `ChatMessageCellHook` 这个「大杂烩」类里，说明同一位置还挤着「贴纸隐藏时间 / 时间加秒 / 已删除标记」等 4-5 个功能 →
   Tele-Fuck 若只做消息 ID，用一个独立钩子即可，不必跟着拆。

**结论：🟡 可做，有成本。** 钩子本身简单，但「时间串变长 + 气泡宽度已定」的排版问题是真实成本，需要额外调宽度或接受轻微错位。

---

### 2.3 始终显示下载按钮（`forceShowDownloadsButton` → `C1662`）

**参考实现怎么做的**

- 钩子：`g1.m984("org.telegram.ui.DialogsActivity", "checkUi_itemDownloadsVisibility", new C1663())`（`C1662.java:64`），
  `C1663.mo26` = **before**，无参方法。
- 动作（`C1662.java:16-51`）：
  1. 若 `proxyDrawable == null` 直接返回（同 13.4.4 `:10414` 的前置条件）；
  2. 若 `doneItem != null && doneItem.getVisibility() == View.VISIBLE` 则跳过（正在多选时不抢位）；
  3. 遍历 `getDownloadController().downloadingFiles`，用 `getFileLoader().isLoadingFile(fileName)` 判断「是否有正在下载」；
  4. **写 `downloadsItemVisible = true`**（`g1.m972`）；
  5. 图标处理：把 `downloadProgressIcon` 从 `downloadsItem` 摘掉；没在下载 → `downloadsItem.setIcon(R.drawable.msg_download)`；
     在下载 → `downloadsItem.setIcon(null)` 并把进度打圈图标加回去。
- 副作用：只改菜单项可见性/图标，不触发网络、不改数据；`downloadsItemVisible` 会在下一次 `updateProxyButton()` 被重算，
  但每次重算后都会再调 `checkUi_itemDownloadsVisibility()`，所以 before 钩子能持续压住。

**Telegram 13.4.4 核对：存在**

`DialogsActivity.java:14063`：

```java
14063:  private void checkUi_itemDownloadsVisibility() {
14064:      final float factor0 = downloadsItemVisible ? 1 : 0;
...
14069:      FragmentFloatingButton.setAnimatedVisibility(downloadsItem, factor);
```

- `downloadsItemVisible`：`:508`；`downloadsItem`：`:506`；`downloadProgressIcon`：`:507`（`:3218-3221` 创建，初始 `View.GONE`）；
  `proxyDrawable`：`:514`；`doneItem`：`:513`。
- 唯一会把它写 false 的地方是 `updateProxyButton()` `:10424-10429`，写完后立刻 `:10429 checkUi_itemDownloadsVisibility();` → 钩子每次都能覆盖。
- `FragmentFloatingButton.setAnimatedVisibility()` `:295-303`：`setAlpha(f); setScaleX/Y(lerp); setVisibility(f > 0 ? VISIBLE : GONE);`
  → `factor0=1` 就足够让按钮常显，不用自己动 View。

**移植到 libxposed**

```java
hook(checkUiItemDownloadsVisibility).setId("tf.forceShowDownloadsButton").intercept(chain -> {
    if (!forceShowDownloads || !visible) return chain.proceed();   // 开关关掉就原样放行
    Field f = findField(DialogsActivity.class, "downloadsItemVisible");
    if (f != null) f.setBoolean(chain.getThisObject(), true);
    return chain.proceed();                                        // 不调 proceed 会跳过原方法，这里必须调
});
```

图标替换（`setIcon(msq_download)`）是可选项：不做也能「常显」，只是下载中的打圈图标会消失；
要做的话和参考实现一样用反射拿 `downloadsItem` / `downloadProgressIcon` 两个字段即可。

**结论：✅ 直接可做。** 一个 before 钩子 + 一个字段写入；不需要新 UI，也不影响其它功能。

---

### 2.4 禁止群组人数四舍五入（`disableShortNumberFormat` → `C1467`）

**参考实现怎么做的**

- 钩子：`g1.m984("org.telegram.messenger.LocaleController", "formatShortNumber", int.class, int[].class, new C1468())`（`C1467.java:33`），
  `C1468 extends c1` → 重写 `mo763`，由 `c1` 的 before 钩子 `setResult(mo763(...))` 生效 = **跳过原方法、直接返回新串**。
- 动作（`C1467.java:14-21`）：

```java
Object[] a = param.args;
if (a[1] != null) Array.set(a[1], 0, a[0]);        // rounded[0] = number（原数，供调用方拼 "Members"）
return C1994.m3381(((Integer) a[0]).intValue(), ',');  // 千分位完整数字："1,234"
```

  `C1994.m3381(long, char)`（`C1994.java:22-28`）的实现就是 `String.format("%d")` 后每 3 位插一个 `c` —— 等价于 `String.format("%,d")`。
- 为什么这样拼是对的：Telegram 的调用方普遍是
  `formatShortNumber(count, result)` + `formatPluralString("Members", result[0]).replace(String.valueOf(result[0]), shortNumber)`，
  所以既要改返回值（显示文本），也要把 `result[0]` 改回原数，否则会出现「1,234 人」里套「1.2K」的错乱。

**Telegram 13.4.4 核对：存在**

`LocaleController.java:2892`：

```java
2892:  public static String formatShortNumber(int number, int[] rounded) {
2893:      StringBuilder K = new StringBuilder();
...
2901:      if (rounded != null) {
2906:          rounded[0] = (int) value;      // 原实现：四舍五入后的近似值
```

最有力的旁证：**官方自己就有一条「不要舍入」的分支**（无障碍朗读用），写法与参考实现完全一致 ——
`ChatAvatarContainer.java:1339-1341`：

```java
1339:  int[] result = new int[1];
1340:  boolean ignoreShort = AndroidUtilities.isAccessibilityScreenReaderEnabled();
1341:  String shortNumber = ignoreShort ? String.valueOf(result[0] = info.participants_count) : LocaleController.formatShortNumber(info.participants_count, result);
```

确认「群组成员数」确实走这里：`ChatAvatarContainer.java:1341`（聊天页标题栏）、`ProfileActivity.java:12043`、
`ProfileChannelCell.java:211`（频道订阅数）、`ChatMessageCell.java:15813`（阅读量）、`:15824`（回复数）、`ReactionTabHolderView.java:127`
（表情回应数）、`PollButtonDrawable.java:271`（投票人数）。

**移植到 libxposed**

```java
Method m = LocaleController.class.getDeclaredMethod("formatShortNumber", int.class, int[].class);
hook(m).setId("tf.disableShortNumberFormat").intercept(chain -> {
    int n = (int) chain.getArg(0);
    int[] rounded = (int[]) chain.getArg(1);
    if (rounded != null && rounded.length > 0) rounded[0] = n;   // 直接把出参改成原数
    return String.format(Locale.US, "%,d", n);                   // "1,234"
});
```

注意：`formatShortNumber` 是**全局**格式化入口，开了之后「1.2K 查看」「3.5K 回应」也一起变成完整数字，
长数字在气泡/标题里可能换行（这是参考实现也有的行为，不是 bug）。若只想改群组人数，可加调用栈判断或只对特定调用方生效，但成本高、不建议。

**结论：✅ 直接可做。** 全组最简单、最安全的一项，连 UI 都不需要额外字段。

---

### 2.5 禁用滑动回复时的震动反馈（`plusDisableSwipeToReplyVibration` → `C1469`）

**参考实现怎么做的**

- 钩子：`g1.m983(View.class, "performHapticFeedback", int.class, int.class, new C1470())`（`C1469.java:35`），
  `C1470.mo26` = **before**（所以 `setResult(false)` 能真正跳过原方法，不产生震动）。
- 门控（`C1469.java:15-19`）：

```java
if (C1128.m2595(args[0], 3) && C1128.m2595(args[1], 2)                 // == (KEYBOARD_TAP, FLAG_IGNORE_GLOBAL_SETTING)
        && RecyclerListView.class.isInstance(thisObject)) {
    Object outer = g1.m1001(thisObject);                               // 读合成字段 this$0（不是 getParent()！）
    if (C1341.f4934.isInstance(outer)                                 // C1341 = org.telegram.ui.DialogsActivity
            && g1.m990(outer, "canShowHiddenArchive")) {
        setResult(Boolean.FALSE);
    }
}
```

  即：只在「会话列表那个 RecyclerListView、且外层实例是 DialogsActivity、且 `canShowHiddenArchive` 为真」时拦掉
  `KEYBOARD_TAP + FLAG_IGNORE_GLOBAL_SETTING` 的震动。

**Telegram 13.4.4 核对：存在，但参考实现的门控对不上「滑动回复」**

- 框架侧：`android.view.View#performHapticFeedback(int,int)` 是公开非 final 方法，任何版本都在（`3=KEYBOARD_TAP`、`2=FLAG_IGNORE_GLOBAL_SETTING` 是 AOSP `HapticFeedbackConstants` 的常量值）。
- 13.4.4 里真正匹配 (3,2) 且 `thisObject` 是列表的调用点有两处：
  - **`DialogsActivity.java:4251`**（下拉归档提示，正是 `canShowHiddenArchive` 变化的地方，`:4247-4251`）：

    ```java
    4247:  if (canShowHiddenArchive != canShowInternal) {
    4248:      canShowHiddenArchive = canShowInternal;
    4251:          viewPage.listView.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP, HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING);
    ```

    接收者 `viewPage.listView` 是 `new DialogsRecyclerView(context, viewPage)`（`:4020`），而 `DialogsRecyclerView` 是
    `DialogsActivity` 的**非静态内部类**（`:1707`）→ 有合成字段 `this$0` 指向 `DialogsActivity` → 参考实现的条件 **1:1 命中**。
  - **`ChatActivity.java:5197`**（聊天内「左滑回复」的手势反馈，`:5194-5199`）：

    ```java
    5194:  if (Math.abs(dx) >= AndroidUtilities.dp(50)) {
    5195:      if (!wasTrackingVibrate) {
    5197:          performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP, HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING);
    ```

    这里的 `performHapticFeedback` 是在 `ChatActivity` 里 `chatListView = new ChatListRecyclerView(...) {...}`（`:4699`）的匿名子类中调用的，
    所以 `thisObject` 是那个列表、`this$0` 是 **`ChatActivity`** → **不满足 `instanceof DialogsActivity`，参考实现拦不到**。
- 补充：13.4.4 已没有「聊天内上滑/左滑消息直接回复」的旧实现（`swipeToReply` 关键字只剩 Stories 里的），
  用户所说的「滑动回复」在本版本就是 `ChatActivity.java:5197` 这条左滑手势（`:5074` 注释也写明「swipe to the left … elsewhere it replies」）。

**移植到 libxposed（修正版）**

```java
hook(View.class.getDeclaredMethod("performHapticFeedback", int.class, int.class))
    .setId("tf.disableSwipeReplyVibration").intercept(chain -> {
        int kind = (int) chain.getArg(0), flags = (int) chain.getArg(1);
        if (!disableSwipeVibration || kind != HapticFeedbackConstants.KEYBOARD_TAP
                || flags != HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING) {
            return chain.proceed();
        }
        Object self = chain.getThisObject();
        if (!(self instanceof RecyclerListView)) return chain.proceed();
        Object outer = readSyntheticOuter(self);                 // 反射 this$0
        if (outer instanceof ChatActivity) return Boolean.FALSE; // ← 聊天内左滑回复：真拦截
        if (outer instanceof DialogsActivity
                && ((DialogsActivity) outer).canShowHiddenArchive) {
            return Boolean.FALSE;                                // 会话列表下拉归档：保留参考实现的行为
        }
        return chain.proceed();
    });
```

要点：
1. 不调用 `chain.proceed()` 并直接返回 `FALSE`，才是「不震动」；参考实现用的是 before 钩子，语义正确，别照简报写成 after。
2. `canShowHiddenArchive` 是 **private** 字段（`:726`），需反射（Tele-Fuck 已有同类 `findField` 工具）。
3. 建议默认**只**拦 `ChatActivity` 那条，把 `DialogsActivity` 那条做成独立开关（或跟随「操作中禁用振动」），否则一个开关同时关掉两处反馈。

**结论：🟡 可做，有成本（要改门控）。** 机制没问题、锚点明确，但参考实现的门控对象写的是「会话列表下拉归档」，
直接照抄会得到「关不掉滑动回复、却关掉列表归档震动」的错误效果。

---

### 2.6 操作中禁用振动（`disableActionsVibrations` → `C1484`）

**参考实现怎么做的**（两个钩子，`C1484.java:31-35`）

```java
m2347(g1.m1004("android.os.SystemVibrator", "vibrate", c1.f1163));          // ① 所有 vibrate 重载 → 返回 null（等于不执行）
m2346(g1.m983(View.class, "performHapticFeedback", int.class, int.class, new C1485()));  // ② before
// C1485: if (args[0]==3 && args[1]==2) setResult(FALSE);   —— 无条件，没有任何类判断
```

- ① 是 `XposedBridge.hookAllMethods`，钩的是**隐藏框架类** `android.os.SystemVibrator` 的全部 `vibrate` 重载，
  `c1.f1163` 的实现是 `return null`（`c1.java:10-20`）→ 任何 `Vibrator.vibrate(...)` 调用都被吞掉。
- ② 是「所有 `KEYBOARD_TAP + FLAG_IGNORE_GLOBAL_SETTING` 的视图反馈一律不震」，没有类/页面过滤。
- 副作用：应用内**所有**振动与「键盘点击类」触感反馈全部消失（含 WebView 机器人回调、表情、投票、开关等）。

**Telegram 13.4.4 核对：① 部分存在（隐藏类），② 存在**

- ① Telegram 源码里**没有任何** `android.os.SystemVibrator` 的直接引用（grep 0 命中）。它统一走
  `AndroidUtilities.getVibrator()`（`AndroidUtilities.java:4681-4686`）：

  ```java
  4681:  public static Vibrator getVibrator() {
  4682:      if (vibrator == null) {
  4683:          vibrator = (Vibrator) ApplicationLoader.applicationContext.getSystemService(Context.VIBRATOR_SERVICE);
  ```

  使用点例如 `BotWebViewVibrationEffect.java:44-48`（`getVibrator().vibrate(getVibrationEffectForOreo())`）、
  `DialogsActivity.java:5141`（`BotWebViewVibrationEffect.APP_ERROR.vibrate()`）。
  `getSystemService(VIBRATOR_SERVICE)` 返回的运行时实现类在 AOSP 上就是隐藏类 `android.os.SystemVibrator`，
  但**它不是 SDK 类**：模块里只能用 `Class.forName`/类名字符串，且 OEM 可能换成别的实现（此时 ① 完全不生效）。
- ② 的调用点非常多（全仓库 `performHapticFeedback(` 共 293 处，带 `FLAG_IGNORE_GLOBAL_SETTING` 的占多数），例如：
  `ChatActivity.java:5197`（左滑回复）、`DialogsActivity.java:4251/8455`、`ChatMessageCell.java:5053`（待办勾选）、
  `ChatActivityEnterView.java:2743/7016`、`EmojiView`、`MediaController`、`GroupCallActivity` 等 —— 一旦全拦，触感反馈全面消失。

**移植到 libxposed（建议改写 ①）**

```java
// ② 保留：全局拦 KEYBOARD_TAP+FLAG_IGNORE_GLOBAL_SETTING（与原实现同）
hook(View.class.getDeclaredMethod("performHapticFeedback", int.class, int.class))
    .setId("tf.disableActionsVibrations.haptic").intercept(chain -> {
        if (disableActionsVibrations
                && (int) chain.getArg(0) == HapticFeedbackConstants.KEYBOARD_TAP
                && (int) chain.getArg(1) == HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING) {
            return Boolean.FALSE;
        }
        return chain.proceed();
    });

// ① 改造：不写死隐藏类，改为在 getVibrator() 返回时对「运行时类」装 vibrate 钩子（每类只装一次）
hook(AndroidUtilities.class.getDeclaredMethod("getVibrator")).intercept(chain -> {
    Object v = chain.proceed();
    if (disableActionsVibrations && v != null) hookAllVibrateOnce(v.getClass());  // 遍历 getDeclaredMethods()，名字以 vibrate 开头则 hook，返回 null
    return v;
});
```

这样做的理由：`getVibrator()` 是 Telegram 唯一的振动出口（`AndroidUtilities.java:4681`），拿到真实对象后再对
`getClass()` 装钩子，既避开隐藏 API 的类名硬编码，也能兼容 OEM 实现；代价是多一层反射 + 需要「每类只装一次」的集合。
若不想做这层，就**只保留 ②** 并明确告知用户「WebView/媒体类振动关不掉」——实践上 ② 已覆盖绝大多数可感知反馈。

**结论：⚠️ 可做，有副作用/风险。** ② 简单可靠但「全拦」语义很重；① 依赖隐藏类与具体 ROM，且 `setResult(null)`
会把应用内所有振动静音（包括用户可能想要的），建议按上面的方式改造或直接放弃 ①。

---

### 2.7 隐藏即时相机（`hideInstantCamera` → `C1767`）

**参考实现怎么做的**

- 钩子：`g1.m1002("org.telegram.ui.Components.ChatAttachAlertPhotoLayout", new C1768())`（`C1767.java:28`）=
  `XposedBridge.hookAllConstructors`，`C1768.mo26` = **before**，动作只有一行（`C1767.java:15`）：

```java
methodHookParam.args[3] = Boolean.FALSE;      // 第 4 个构造参数置 false
```

- 副作用：附件面板的「即时相机」格子不再创建；不影响相册选择、不影响拍照权限，也不影响 `ChatAttachAlert`
  其它 tab（`needCamera` 只喂给照片布局的适配器）。
- 这解释了为什么用 `hookAllConstructors` 而不是精确钩构造器：类名一样、只需改参数，作者图省事；13.4.1.4 与 13.4.4 都只有一个 5 参构造器，所以安全。

**Telegram 13.4.4 核对：存在，参数位一致**

`ChatAttachAlertPhotoLayout.java:760`：

```java
760:  public ChatAttachAlertPhotoLayout(ChatAttachAlert alert, Context context, boolean forceDarkTheme, boolean needCamera, Theme.ResourcesProvider resourcesProvider) {
761:      super(alert, context, resourcesProvider);
762:      this.forceDarkTheme = forceDarkTheme;
763:      this.needCamera = needCamera;
```

- `needCamera` 字段：`:147`；传给适配器：`:852 gridView.setAdapter(adapter = new PhotoAttachAdapter(context, needCamera));`；
  相机格判定：`:993`、`:997`、`:2511`（`!needCamera` 直接 return）、`:4278`（`if (needCamera && !noCameraPermissions)`）。
- `args[3]` 精确对应 `needCamera` ✔（`args[0]=ChatAttachAlert`、`1=Context`、`2=forceDarkTheme`、`3=needCamera`、`4=ResourcesProvider`）。

**移植到 libxposed**

```java
Constructor<?> ctor = ChatAttachAlertPhotoLayout.class.getDeclaredConstructor(
        ChatAttachAlert.class, Context.class, boolean.class, boolean.class, Theme.ResourcesProvider.class);
hook(ctor).setId("tf.hideInstantCamera").intercept(chain -> {
    if (hideInstantCamera) {
        Object[] args = new Object[]{chain.getArg(0), chain.getArg(1), chain.getArg(2), Boolean.FALSE, chain.getArg(4)};
        return chain.proceed(args);            // 只改第 4 个参数
    }
    return chain.proceed();
});
```

注意：参考实现用 `hookAllConstructors` + `args[3]` 的写法在「构造器数量变化」时会 `ArrayIndexOutOfBounds`；
建议精确钩 5 参构造器，或包一层 try/catch（Tele-Fuck 每条钩子本来就有 try/catch）。

**结论：✅ 直接可做。** 一个构造器钩子 + 一个参数，无副作用，是全组第二简单的一项。

---

### 2.8 禁用 录音/拍摄 按钮（`disableAudioVideoButton` → `C1388`）

**参考实现怎么做的**（两个钩子 + 一个跨功能联动，`C1388.java:44-45`）

```java
m2346(g1.m981("org.telegram.ui.Components.ChatActivityEnterView",
        Activity.class, SizeNotifierFrameLayout.class, ChatActivity.class, boolean.class,
        Theme.ResourcesProvider.class, new C1389()));                       // ① 5 参构造器，C1389.mo32 = after
m2346(g1.m984("org.telegram.ui.Components.ChatActivityEnterView", "getSendButton", new C1390())); // ② 替换返回值
```

- ① after（`C1389.java:14-20`）：读 `audioVideoButtonContainer`（FrameLayout），取它的 parent，`parent.removeView(container)`
  —— 把「按住说话/拍摄圆视频」按钮从输入栏里整块摘掉。
- ② 替换返回值（`C1390.java:27-29`）：`getSendButton()` 直接返回 `sendButton` 字段。原因：官方实现是
  `return getSendButtonInternal().getVisibility() == VISIBLE ? getSendButtonInternal() : audioVideoButtonContainer;`，
  AV 容器被摘掉后这个兜底会返回一个已 detach 的 View，所以参考实现把它短路掉。
- 联动（`C1388.java:41-43 / 52-54`）：开启本功能时若「发送语音/录像前确认」（`k8.f1990`）开着，会调用
  `C1190.f4714.mo913()` 把它关掉（按钮都没了，确认无意义）；关闭本功能时再 `C1190.f4714.m2348()` 恢复。
  **这是参考实现里少见的功能间互相影响，移植时要决定是否保留。**

**Telegram 13.4.4 核对：存在（4 个锚点全部命中）**

- 构造器 `ChatActivityEnterView.java:3941`（4 参版 `:3936` 转调它，所以钩 5 参就够）：

  ```java
  3941:  public ChatActivityEnterView(Activity context, SizeNotifierFrameLayout parent, ChatActivity fragment, final boolean isChat, Theme.ResourcesProvider resourcesProvider) {
  ```

- 目标容器 `:615` `private FrameLayout audioVideoButtonContainer;`，挂载点 `:4686`：
  `sendButtonContainer.addView(audioVideoButtonContainer, LayoutHelper.createFrame(DEFAULT_HEIGHT, DEFAULT_HEIGHT, Gravity.RIGHT | Gravity.BOTTOM));`
- `getSendButton()` `:14916-14918`，`getSendButtonInternal()` `:14920-14921`，`sendButton` 字段 `:598`。
- 调用量：`getSendButton()/getSendButtonInternal()` 在类内被引用 160+ 次（可见性动画、measure、录音状态机都读它）→ ② 不能省。

**坑（这是本组唯一有崩溃风险的一项）**

摘掉容器后 `container.getParent()` 为 null，而 13.4.4 有两处直接解引用：

```java
1195:  audioVideoButtonContainer.getParent().requestDisallowInterceptTouchEvent(true);   // 按住录音开始路径
10174: audioVideoButtonContainer.getParent().requestDisallowInterceptTouchEvent(true);   // 听写(dictation)开始路径
```

按钮被移除后 `:1195` 基本不可达（没有按钮可按），但 `:10174` 属于「听写/录音由其它入口启动」的路径，仍有 NPE 可能。

**移植到 libxposed（推荐「保留 parent」的变体）**

```java
// ① 构造器 after：不 removeView，改为把容器压成 0 尺寸并禁用其自身触摸
hook(ctor5).setId("tf.disableAudioVideoButton.enterView").intercept(chain -> {
    Object r = chain.proceed();
    if (disableAudioVideoButton) {
        FrameLayout c = (FrameLayout) F_AV_CONTAINER.get(chain.getThisObject());
        if (c != null) {
            ViewGroup.LayoutParams lp = c.getLayoutParams();
            if (lp != null) { lp.width = 0; lp.height = 0; c.setLayoutParams(lp); }
            c.setVisibility(View.GONE);
            c.setOnTouchListener((v, e) -> true);      // 吞掉触摸
        }
    }
    return r;
});
// ② getSendButton -> 始终返回 sendButton（必须保留，否则发送按钮 GONE 时返回不可见容器）
hook(getSendButton).setId("tf.disableAudioVideoButton.getSendButton").intercept(chain -> F_SEND_BUTTON.get(chain.getThisObject()));
```

若坚持参考实现的 `removeView` 方案，则必须同时给 `:1195` / `:10174` 所在方法加保护（例如同时 hook 这两处的外层方法），
否则听写路径概率性崩溃。两种方案都要保留 ② —— 否则 `getSendButton()` 在「有文字→发送按钮可见」之外的状态下会返回异常 View。

**结论：⚠️ 可做，有风险。** 锚点齐全、效果直观，但参考实现的「从父容器移除」会破坏两处对 `getParent()` 的假设；
推荐用「0 尺寸 + GONE」的变体，并保留 `getSendButton()` 替换。

---

## 3. 本组小结

**立刻能做（1 个钩子、无基础设施、无副作用）**

- §2.4 `disableShortNumberFormat`（禁止舍入）—— 最简单，3 行，建议第一个做，用来验证「设置项 → 钩子」链路。
- §2.7 `hideInstantCamera`（隐藏即时相机）—— 构造器参数位 1:1，无副作用。
- §2.3 `forceShowDownloadsButton`（始终显示下载按钮）—— 一个 before 钩子写 bool，图标替换可选。
- §2.1 `highLightAdminLabel`（高亮管理员头衔）—— 锚点存在，但要复刻 Telegram 的「名字取色」5 个分支（约 30-40 行），
  并建议把参考实现的「每帧重建 StaticLayout」改成挂 `measureTime` 只重建一次。

**需要额外适配 / 多锚点联动**

- §2.2 `showMessageId`（显示消息 ID）—— 追加文本容易，气泡宽度已算完导致的排版问题是真正成本。
- §2.5 `plusDisableSwipeToReplyVibration`（滑动回复不震动）—— 参考实现的门控写的是「会话列表下拉归档」，
  要命中用户语义必须改成 `this$0 instanceof ChatActivity`（`ChatActivity.java:5197`）。

**有副作用 / 有风险，建议降级或改造**

- §2.6 `disableActionsVibrations`（操作中禁用振动）—— 建议只做 `performHapticFeedback` 那一条；`SystemVibrator` 那条是隐藏类 + 全应用静音，
  建议改成「对 `AndroidUtilities.getVibrator()` 的运行时类动态装钩子」，或直接放弃。
- §2.8 `disableAudioVideoButton`（禁用录音/拍摄按钮）—— 别照抄 `removeView`，改「0 尺寸 + GONE + 吞触摸」，并保留 `getSendButton()` 替换。

**共同前置条件**

1. 这 8 项**全部需要开关**，而 Tele-Fuck 目前没有设置界面（`MainActivity` 是说明页）→ 先建设置 UI + 偏好存储。
   API 102 自带 `XposedInterface#getRemotePreferences(String)`（已在 jar 里核对到），可以和模块 APP 端共享，
   不必自己写 IPC/文件互读。
2. 跨版本：本组锚点在 13.4.4 全部核对为「存在且签名一致」，但模块声明支持 10.12.0–13.4.4：
   - §2.1 的 `keys_avatar_nameInMessage`、§2.2 的 `measureTime`/`timeWidth` 字段、§2.3 的 `checkUi_itemDownloadsVisibility`,
     §2.5/§2.6 的调用点位置在各版本间都可能变动；
   - §2.7 的构造器参数位、§2.8 的 `getSendButton()` 兜底实现同样逐版本会变。
   逐版本核对是必须的，且每项都要能「找不到就安静跳过」。
3. 参考实现的两个通用经验：
   - 它**不修改** Telegram 的类结构，只是 hook 真实类 + 反射改字段（`ChatMessageCell` 注入副本只是为拿私有字段提供 getter）→
     Tele-Fuck 用纯反射即可复刻；
   - 它大量使用「before + `setResult`」来拦截（`b1.mo26`），而不是 after —— 判断拦截点时要按这个方向读代码。
