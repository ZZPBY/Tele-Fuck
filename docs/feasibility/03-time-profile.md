# G3 · 时间与资料显示（8 项）可行性分析

- 目标模块：`tele-fuck/Tele-fuck`（libxposed API 102，单文件 `TeleFuckModule.java`，目前只有「本地会员」8 个 Hook）
- 参考实现：TAuxiliary 13.4.1.4（`tele-fuck/.Tool/out/TAuxiliary_dec/`，字符串已解密）
- 目标宿主：Telegram 13.4.4 / 74079（`telegram/Telegram-Android/TMessagesProj/src/main/java/`）
- 中文功能名：`tele-fuck/.Tool/out/TAuxiliary_res/res/values/strings.xml`

> 本文所有结论都基于实际读到的代码，行号即证据。凡「参考实现有、13.4.4 没有」的地方都如实标出。

---

## 0. 读参考实现前必须先纠正的三件事

### 0.1 共享简报里 `b1` 的 mo32/mo26 语义是反的

简报写的是「`b1.mo32` = before，`mo26` = after」，实际读 `b1.java` 正好相反：

```java
// b1.java:24-26
public final void afterHookedMethod(...) {
    try { mo32(methodHookParam); }        // mo32 = after
// b1.java:43-45
public final void beforeHookedMethod(...) {
    try { mo26(methodHookParam); }        // mo26 = before
```

`c1`（继承 b1）则是「before 里 `setResult(mo763(...))`」= 替换返回值钩子：

```java
// c1.java:41-43
public final void mo26(...) {
    methodHookParam.setResult(mo763(methodHookParam));
}
```

**影响**：如果你把 `C1105`/`b1.mo26` 判成 after，就会以为它在 `setCustomDate` 返回后改字段；实际它是 before + `setResult(null)` 跳过原方法。本文所有「拦截动作」都按更正后的语义写。

### 0.2 `C1163.f4684` = 「当前包名是 org.telegram.plus」

```java
// C1163.java:254-261
public static void m2638(String str) {
    ...
    f4684 = str.startsWith("org.telegram.plus");   // :261
```

这解释了参考实现里两处奇怪的守卫：
- `C1266` 的第二条 Hook（`formatDateLong`）只在 `if (C1163.f4684)` 时安装 → **只有 Telegram Plus 包才有这个方法**；
- `C1100`（addSecondsToTime）里写着 `&& !C1163.f4684` → Plus 包里不生效（那边自带该功能）。

我们的目标包 `org.telegram.messenger` 下 `f4684 == false`，所以：`formatDateLong` 这条不要移植（13.4.4 全源码不存在，见 §2.1），`addSecondsToTime` 的 `!f4684` 判断可以直接去掉。

### 0.3 时间类功能有一半不在「功能键 → 处理类」表里

`h1.java` 是「功能键 → 处理类」映射表，但 `addSecondsToTime`、`hidePhoneNumber` 这类**没有自己的处理类**：它们只是 `k8` 里的静态开关，行为写在两个「聚合处理类」里，聚合类由主开关统一装卸：

```java
// h1.java:171-179
if (m2349) {
    ...
    defpackage.w3.f3832.m2348();      // ProfileActivityHook：含 hidePhoneNumber
    defpackage.C1100.f4566.m2348();   // ChatMessageCellHook：含 addSecondsToTime
}
```

对应开关：

```java
// k8.java:244 / 253
public static boolean f2028;   // addSecondsToTime
public static boolean f2031;   // hidePhoneNumber
// k8.java:524-525（初始值从模块偏好读）
f2028 = org.telegram.inject.MainHook.f2499.m1289("addSecondsToTime", false);
f2031 = org.telegram.inject.MainHook.f2499.m1289("hidePhoneNumber", false);
```

设置界面入口：`i8.java:215`（addSecondsToTime）、`i8.java:235`（hidePhoneNumber）。

顺带记一笔（不属于本组 8 项）：同样挂在 `ChatMessageCellHook` 里的 `showMessageId`（`k8.java:508` flag、`i8.java:143` 设置项、实现在 `C1100.java:73-77`，把消息 id 追加到时间串后面）也是「无独立处理类」的同款结构，可交给负责那一组的同学复用本文 §3.3 的替换写法。

---

## 1. 汇总表

| 功能 | 参考实现锚点（类#方法 → 拦截动作） | Telegram 13.4.4 核对 | 结论 | 说明 |
|---|---|---|---|---|
| 1 其他用户订阅加入频道时间精确到秒<br>`customFormatDateJoined` | `LocaleController#formatJoined(J)String` → 返回 `formatString("ChannelOtherSubscriberJoined", "yyyy-MM-dd HH:mm:ss")`（`C1266.java:47-53`；`formatDateLong` 那条仅 Plus 包） | 存在：`LocaleController.java:2926`；`formatDateLong` **不存在**（全源码无匹配） | ✅ 直接可做 | 单个静态方法出口，13.4.4 已自带 `getFormatterDayWithSeconds()`，用「替换 HH:mm → HH:mm:ss」即可，不必像参考实现那样整串重写（会丢「今天/昨天」本地化）。 |
| 2 在对话中显示时间精确到秒<br>`addSecondsToTime` | 无独立处理类；`ChatMessageCellHook`（`C1100`）after `ChatMessageCell#measureTime(MessageObject)` → 改 `currentTimeString` 并手工补 `timeTextWidth/timeWidth`（`C1100.java:44-87`、`:267`） | 存在：`ChatMessageCell.java:15696`；字段 `currentTimeString:1679`、`timeTextWidth:1676`、`timeWidth:1675`。**另有更优锚点** `timeString(...)`：`ChatMessageCell.java:15667`（public static，仅 2 处调用） | ✅ 直接可做 | 挂 `timeString` 后宽度由宿主 `15806` 自己量，不需要参考实现那套「手工加 `:00` 宽度」的脆弱写法。 |
| 3 在浮动日期后附上具体时间<br>`setCustomDateAndTime` | `ChatActionCell#setCustomDate(IZZ)` → before：写 `customDate`/`customText`、清 `accessibilityText`、反射调 `updateTextInternal(args[2])`、`setResult(null)`（`C1105.java:34-39` + `:11-24`） | 存在：`ChatActionCell.java:586`；字段 `customDate:406`、`customText:407`、`accessibilityText:4379`；方法 `updateTextInternal:609` | 🟡 可做，有成本 | 要反射 3 个私有字段 + 调私有方法；`scheduled=true` 时原分支的 `MessageScheduledOn` 前缀会被吞掉，得自己补。改 `formatDateChat` 全局则影响 28 处（列表灰条/浏览器历史/Stars 订阅），不划算。 |
| 4 受限时间精确到秒<br>`customFormatDateBan` | `LocaleController#formatDateForBan(J)String` → 返回 `formatString("ChannelOtherSubscriberJoined", "yyyy-MM-dd HH:mm:ss")`（`C1264.java:24-34`） | 存在：`LocaleController.java:2847`；底层 formatter 本就带 `HH:mm`（`LocaleController.java:216-238`，`strings.xml:5200/5202`） | ✅ 直接可做 | 只换时间片段即可。**参考实现此处是复制粘贴 bug**：它复用了「加入频道」模板，会显示成 “joined 2026-12-06 12:34:56” 之类，移植时别照抄。 |
| 5 最后上线时间精确到秒<br>`customFormatDateOnline` | `LocaleController#formatDateOnline(J[Z)String` → 返回 `"yyyy-MM-dd HH:mm:ss"`，并按「昨天」条件把 `args[1][0]` 置 true（`C1269.java:43-45` + `:11-33`） | 存在：`LocaleController.java:2634`（`madeShorter` 是出参，`:2657-2665`） | ✅ 直接可做 | 建议**不要**动 `madeShorter`、也不要丢掉 `LastSeenFormatted` 前缀。能否显示取决于对方是否公开上线状态（`strings.xml:192` 的说明是对的）。 |
| 6 在资料页显示 ID<br>`showIdInProfile` | `ProfileActivity#createView(Context)` / `#updateProfileData(Z)` / `#needLayout(Z)` / `#calculatePositionsOnFirstLoad()` / `#refreshNameAndOnlineYBasedOnExpand(FF)` 五钩联动，往 `avatarContainer2` 塞一个 `TextView`（`c9.java:207-219`，实现 220 行） | 全部存在：`ProfileActivity.java:2550` / `:11680` / `:8696` / `:9130` / `:9197`；字段 `avatarContainer2:403`、`onlineTextView:373`、`chatInfo:558`、`userInfo:559` | 🟡 可做，有成本 | 锚点不缺，成本全在「手工布局 + 动画对位」：参考实现的位移公式是按 13.4.1.4 头部算的，13.4.4 头部动画重写（`:8513-8520`、`:9130`、`:16050`），照抄会错位。 |
| 7 显示完整的个人简介以及信息<br>`showFullBio` | `ProfileActivity$ListAdapter#onBindViewHolder` → after：`getItemViewType(args[0])==3` 时 `itemView.setMoreButtonDisabled(true)` + `itemView.updateCollapse(true,false)`（`b9.java:32-34` + `:10-22`） | 存在：`onBindViewHolder`:13662、`VIEW_TYPE_ABOUT_LINK=3`:13323、`AboutLinkCell#updateCollapse`:601、`#setMoreButtonDisabled`:844；**但**该标志在 13.4.4 会被 `checkTextLayout`（`:716-722`）覆盖，且 stock 已对 bio 行调过一次（`ProfileActivity.java:13908`） | 🟡 可做，有成本 | 折叠不是 TextView 的 maxLines/ellipsize，而是 `AboutLinkCell` 自绘 `StaticLayout` + `shouldExpand`。参考实现那条路在 13.4.4 只生效一半，建议改挂 `AboutLinkCell#checkTextLayout(int,boolean)` 强制 `shouldExpand=false`。 |
| 8 显示用户名而非手机号码<br>`ShowUsernameInMenu` | **无**：`ShowUsernameInMenu` 只是资源字符串（`strings.xml:757`、`R.java:2949`、`R$string.java:714`），无 h1 注册、无 i8 设置项、无 k8 flag、无任何代码引用 | 两个候选落点都存在：`SettingsActivity#setInfo(TLRPC.User)`:524-539（stock 已显示「手机号 • @username」）；`ProfileActivity` 电话行 `phoneRow:671` / 赋值 `:11131` / 取值 `:13822` | 🟡 可做，有成本 | 参考实现根本没做这一项（死字符串）；最接近的是 `hideMobile`（设置菜单头部换成 @用户名）和 `hidePhoneNumber`（资料页整行删除，不替换）。要用户先定「改哪个界面」。 |

---

## 2. 逐条细节

### 2.1 其他用户订阅加入频道时间精确到秒（`customFormatDateJoined`）

**参考实现怎么做的**（`C1266.java`）

```java
// C1266.java:47-56
public final void mo25() {
    m2346(g1.m984("org.telegram.messenger.LocaleController", "formatJoined", Long.TYPE, new C1267()));
    if (C1163.f4684) {                        // 只有 org.telegram.plus 包才装
        m2346(g1.m984("org.telegram.messenger.LocaleController", "formatDateLong", Long.TYPE, new C1268()));
    }
}
// C1266.java:14-21（C1267 = c1 = 替换返回值）
return C1994.m3384("ChannelOtherSubscriberJoined", gh.m1013(args[0] * 1000));
```

- `g1.m984` = `findAndHookMethod`，`c1` = 替换返回值（见 §0.1）。
- `gh.m1013(long)` 就是 `String.format(Locale.US, "%tF %tT", …)`（`gh.java:31-33`），输出 `2026-12-06 12:34:56`。
- 效果：把「张三 于 12月6日 14:32 加入频道」整段换成「加入了 2026-12-06 12:34:56」，**丢掉了本地化的「今天/昨天/日期」前缀**，而且中文下 `ChannelOtherSubscriberJoined` 的语序会变得很怪。
- 第二条 `formatDateLong` 只在 Plus 包里存在（见 §0.2），与本项在官方包上的行为无关。

**Telegram 13.4.4 核对：存在**

```java
// LocaleController.java:2926-2935
public static String formatJoined(long date) {
    date *= 1000;
    ...
    format = LocaleController.formatString(R.string.formatDateAtTime,
            getInstance().getFormatterDayMonth().format(new Date(date)),   // "d MMMM"
            getInstance().getFormatterDay().format(new Date(date)));       // "HH:mm"
    return formatString(R.string.ChannelOtherSubscriberJoined, format);
```

- 调用点：`ChatUsersActivity.java:3530`、`InviteLinkBottomSheet.java:1258`。
- `formatDateLong`：`grep` 整个 `TMessagesProj/src/main/java` **无任何匹配**（`telegram/Telegram-ZZPBY` 同版本 fork 也没有）。这是 Plus 专属方法，不是 13.4.1.4 与 13.4.4 的差异。

**移植到 libxposed 102 的写法**

不要整串替换。拿原串、把里面的 `getFormatterDay()` 输出换成 `getFormatterDayWithSeconds()` 输出（13.4.4 自带，见 §3）：

```java
Method m = localeControllerClass.getDeclaredMethod("formatJoined", long.class);
hook(m).setId("tf.formatJoined")
       .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
       .intercept(chain -> {
           String stock = (String) chain.proceed();
           return TimeTexts.injectSeconds(stock, ((Long) chain.getArg(0)) * 1000L); // §3.3
       });
```

**结论：✅ 直接可做。** 锚点唯一、逻辑独立、不需要反射私有成员；唯一要自己决定的只是「秒级时间串要不要保留本地化前缀」（建议保留）。

---

### 2.2 在对话中显示时间精确到秒（`addSecondsToTime`）

**参考实现怎么做的**（无独立处理类）

- 开关：`k8.f2028`（`k8.java:244/524/784`），设置项 `i8.java:215`。
- 安装点：聚合处理类 `C1100`（`mo24()` 返回 `"ChatMessageCellHook"`，由 `h1.java:172` 全局装卸）：

```java
// C1100.java:264-267
m1002("org.telegram.ui.Cells.ChatMessageCell", new C1101());          // 构造器 after
m984("org.telegram.ui.Cells.ChatMessageCell", "setAlpha", Float.TYPE, new C1102());
m984("org.telegram.ui.Cells.ChatMessageCell", "measureTime", l0.f2082, new C1103());  // l0.f2082 = MessageObject.class
```

- `C1103` 继承 `b1` 重写 `mo32` = **after** `measureTime(MessageObject)`：

```java
// C1100.java:60-66（节选）
Object m1201 = l0.m1201(args[0]);                       // 取 messageOwner.date
StringBuilder sb = new StringBuilder();
if (k8.f2028 && !C1163.f4684 && (m2513 = C1100.m2513(thisObject, args[0], m1201, valueOf)) != null) {
    sb.append(":00");                                   // 只有量宽度用
    valueOf = m2513;
}
// C1100.java:78-85
if (sb.length() > 0) {
    g1.m978(thisObject, valueOf, "currentTimeString");
    int ceil = (int) Math.ceil(ActionBar.m1519().measureText(sb.toString()));
    g1.m974(g1.m992(thisObject, "timeTextWidth") + ceil, thisObject, "timeTextWidth");
    g1.m974(g1.m992(thisObject, "timeWidth") + ceil, thisObject, "timeWidth");
}
```

- `m2513`（`C1100.java:99-254`）负责「生成带秒的时间串」：它用 TAuxiliary **自带的一份 LocaleController/TimeFormat/FastDateFormat 克隆**（`C1997` 的 tag 是 `"LocaleControllerCompat"`，`C1997.java:8`；`C1581` 的 `toString()` 是 `"FastDatePrinter[…]"`，`C1581.java:562-571`），按当前语言/12-24 小时制拼出 `日期 + HH:mm:ss`，再在 `currentTimeString` 里正则找到旧的 `日期 + HH:mm` 片段换成它。
- 副作用坑：宽度是用 `measureText(":00")` **估算**的，遇到 12 小时制、RTL、「已编辑」前缀时并不总是够；参考实现里还专门加了 `k8.f1993`/`k8.f1985` 之类的并列逻辑（同文件），互相叠宽度。

**Telegram 13.4.4 核对：锚点都在，但有更干净的入口**

```java
// ChatMessageCell.java:1675-1679
public int timeWidth;
int timeTextWidth;
...
CharSequence currentTimeString;

// ChatMessageCell.java:15667 / 15693
public static String timeString(MessageObject current, MessageObject message, boolean edited, int editDate) {
    ...
    return LocaleController.getInstance().getFormatterDay().format((long) (message.messageOwner.date) * 1000);
}

// ChatMessageCell.java:15762 / 15806
timeString = timeString(currentMessageObject, messageObject, edited, ...);
timeTextWidth = timeWidth = (int) Math.ceil(Theme.chat_timePaint.measureText(currentTimeString, ...));
```

`timeString` 全源码只有两个调用点：`ChatMessageCell.java:15762`（气泡）和 `RichWidgetBlock.java:152`（小组件气泡角宽度估算）。也就是说：

- Hook `timeString` **只影响消息气泡**，不会碰会话列表、不会碰已读时间；
- 返回值之后宿主自己会量宽（`:15806`），**不需要**再手工改 `timeTextWidth/timeWidth`，参考实现那 20 行宽度补丁可以整段删掉。

**移植写法**

```java
Method ts = chatMessageCellClass.getDeclaredMethod("timeString",
        messageObjectClass, messageObjectClass, boolean.class, int.class);
hook(ts).setId("tf.chatTimeSeconds")
       .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
       .intercept(chain -> {
           String stock = (String) chain.proceed();
           if (!Prefs.addSecondsToTime()) return stock;
           Object msg = chain.getArg(1);                       // 真正计时的那条消息
           long date = ((Integer) dateField.get(msg)) * 1000L;
           return TimeTexts.injectSeconds(stock, date);        // §3.3
       });
```

若要 100% 对齐参考实现（连「已编辑」「转发原始时间」都带秒），也只需对 `stock` 做一次「所有 `HH:mm` 都升级」的正则，风险仍低于改字段。

**结论：✅ 直接可做**，而且是本组里「比参考实现更简单」的一项。坑只有两个：① 别去 hook `LocaleController.getFormatterDay()`（会把会话列表时间一起改掉，见 §3.2）；② 别照抄参考实现改 `currentTimeString/timeTextWidth`，13.4.4 的 `measureTime` 内部顺序已变（`:15806` 在 `timeString` 之后统一量宽）。

---

### 2.3 在浮动日期后附上具体时间（`setCustomDateAndTime`）

**参考实现怎么做的**（`C1105.java`）

```java
// C1105.java:34-38
m2346(g1.m984("org.telegram.ui.Cells.ChatActionCell", "setCustomDate",
        Integer.TYPE, Boolean.TYPE, Boolean.TYPE, new C1106()));

// C1105.java:14-22（C1106 = b1 + mo26 = before）
int intValue = ((Integer) args[0]).intValue();
if (intValue != g1.m992(thisObject, "customDate")) {
    g1.m974(intValue, thisObject, "customDate");                       // 写字段
    g1.m978(thisObject, gh.m1013(intValue * 1000), "customText");      // yyyy-MM-dd HH:mm:ss
    g1.m978(thisObject, null, "accessibilityText");
    g1.m975(thisObject, "updateTextInternal", args[2]);                // 反射调私有方法
    methodHookParam.setResult(null);                                   // 跳过原方法
}
```

- 效果：浮动日期从「12月6日」变成「2026-12-06 12:34:56」——是**整段替换**，「在……后附上具体时间」这个描述其实被实现成了「日期+时间全量显示」。
- `if (intValue != customDate)` 这个判重是为了绕开宿主自己的 `customDate / 3600 == date / 3600` 短路（见下）。

**Telegram 13.4.4 核对：存在**

```java
// ChatActionCell.java:586-601
public void setCustomDate(int date, boolean scheduled, boolean inLayout) {
    if (customDate == date || customDate / 3600 == date / 3600) {
        return;                                  // ← 同小时内不刷新，参考实现正是要绕它
    }
    CharSequence newText;
    if (scheduled) {
        newText = formatString("MessageScheduledOn", R.string.MessageScheduledOn, LocaleController.formatDateChat(date));
    } else {
        newText = LocaleController.formatDateChat(date);
    }
    customDate = date;
```

- 字段/方法：`customDate:406`、`customText:407`、`accessibilityText:4379`、`updateTextInternal(boolean):609` 全部存在。
- 影响面：`setCustomDate` 的调用点有 6 处 —— `ChatActivity.java:7261`（滚到底时的“当前时间”灰条）、`ChatActivity.java:17232`（消息日期，`scheduled` 由 `MODE_SCHEDULED` 决定）、`SharedMediaLayout.java:3473/4723/4727`、`ChannelAdminLogActivity.java:2647`。
- 也就是说：`scheduled=true` 时原文案是「定于 %s」，参考实现会把这一层前缀整个吞掉。

**移植写法**

before-hook + 反射重建文本（不要整段换成 `yyyy-MM-dd HH:mm:ss`，保留 `MessageScheduledOn` 和本地化日期）：

```java
hook(cellClass.getDeclaredMethod("setCustomDate", int.class, boolean.class, boolean.class))
    .setId("tf.floatingDateTime").setExceptionMode(PROTECTIVE)
    .intercept(chain -> {
        if (!Prefs.floatingDateWithTime()) return chain.proceed();
        int date = (int) chain.getArg(0);
        boolean scheduled = (boolean) chain.getArg(1);
        boolean inLayout  = (boolean) chain.getArg(2);
        Object cell = chain.getThisObject();
        String dateText = (String) formatDateChat.invoke(null, (long) date);        // "d MMMM"
        String time = TimeTexts.dayWithSeconds(date * 1000L);                      // "HH:mm:ss"
        String text = scheduled
                ? formatScheduledOn(dateText + " " + time)                          // 复用宿主资源串
                : dateText + " " + time;
        customDateField.setInt(cell, date);
        customTextField.set(cell, text);
        accessibilityField.set(cell, null);
        updateTextInternal.invoke(cell, inLayout);
        return null;                          // 等价于 setResult(null)，跳过原方法
    });
```

**结论：🟡 可做，有成本。** 锚点和字段都在，但要反射 3 个私有字段 + 调 1 个私有方法，且必须自己补齐 `scheduled` 语义（参考实现这里是有缺陷的）。另一条路「hook `LocaleController#formatDateChat` 全局加时间」不建议：`grep` 显示该方法是 28 处 UI 的公共出口（会话列表灰条 `MessageObject.java:2227`、浏览器历史 `HistoryFragment.java:245/257`、Stars 订阅 `StarsIntroActivity` 6 处等），会把很多不该带时间的标签一起改掉。

---

### 2.4 受限时间精确到秒（`customFormatDateBan`）

**参考实现怎么做的**（`C1264.java`）

```java
// C1264.java:32-33
m2346(g1.m984("org.telegram.messenger.LocaleController", "formatDateForBan", Long.TYPE, new C1265()));
// C1264.java:16
return C1994.m3384("ChannelOtherSubscriberJoined", gh.m1013(args[0] * 1000));
```

- 注意这里：`C1265` 用的是 **`ChannelOtherSubscriberJoined`**（「加入频道」模板），和 §2.1 一模一样 —— 显然是复制粘贴遗留。13.4.4 里该串原文是 `joined %1$s`（`strings.xml:571`），所以参考实现的「受限时间精确到秒」实际会显示成 “joined 2026-12-06 12:34:56”，而不是「受限至 ……」。**这是参考实现的 bug，移植时不要照抄。**

**Telegram 13.4.4 核对：存在**

```java
// LocaleController.java:2847-2858
public static String formatDateForBan(long date) {
    date *= 1000;
    ...
    if (year == dateYear) {
        return getInstance().getFormatterBannedUntilThisYear().format(new Date(date));
    } else {
        return getInstance().getFormatterBannedUntil().format(new Date(date));
    }
```

```java
// LocaleController.java:234（ThisYear）
formatterBannedUntilThisYear = createFormatter(locale, ... , "MMM dd, HH:mm");
// LocaleController.java:221（跨年）
formatterBannedUntil = createFormatter(locale, ... , "MMM dd yyyy, HH:mm");
// strings.xml:5200/5202 与默认值一致
```

- 也就是说：**受限时间本来就精确到分钟**，要精确到秒只需要把 `HH:mm` 换成 `HH:mm:ss`。
- 额外调用点（会被一起影响）：`ChatObject.java:2448-2520` 的 10 处限制提示、`ChatRightsEditActivity.java:2318`、`PassportActivity.java:4864`（护照文件日期）、`ChatActivity.java:13921/19984`、`EmojiView.java:6475-6479`、`MentionsAdapter.java:1998`。

**移植写法**

```java
hook(localeControllerClass.getDeclaredMethod("formatDateForBan", long.class))
    .setId("tf.banDateSeconds").setExceptionMode(PROTECTIVE)
    .intercept(chain -> {
        String stock = (String) chain.proceed();
        return Prefs.banDateSeconds()
                ? TimeTexts.injectSeconds(stock, ((Long) chain.getArg(0)) * 1000L)
                : stock;
    });
```

**结论：✅ 直接可做。** 单锚点、无私有成员；13.4.4 的 formatter 已经带时间，替换法足够。唯一提醒：`PassportActivity` 复用同一个方法，护照里的文件日期也会变成带秒（语义上无碍，但要知道）。

---

### 2.5 最后上线时间精确到秒（`customFormatDateOnline`）

**参考实现怎么做的**（`C1269.java`）

```java
// C1269.java:43-44
m2346(g1.m984("org.telegram.messenger.LocaleController", "formatDateOnline",
        Long.TYPE, boolean[].class, new C1270()));

// C1269.java:17-27
long longValue = ((Long) args[0]).longValue() * 1000;
Calendar calendar = Calendar.getInstance();
int i = calendar.get(6);            // 今天 day-of-year
int i2 = calendar.get(1);           // 今天 year
calendar.setTimeInMillis(longValue);
if (calendar.get(6) + 1 == i && i2 == calendar.get(1) && args[1] != null) {
    Array.setBoolean(args[1], 0, true);   // 模拟宿主的「昨天 → 短格式」出参
}
return gh.m1013(longValue);               // yyyy-MM-dd HH:mm:ss
```

- 效果：把「最后上线：今天 14:32」整段换成 `2026-12-06 14:32:07`，本地化前缀和「最后上线」字样都没了。
- 顺手改 `madeShorter`（宿主用来决定是否走短布局的**出参**）：只有在“日期是昨天”时才置 true，意图是让布局按宿主的短格式分支走。

**Telegram 13.4.4 核对：存在**

```java
// LocaleController.java:2634-2647
public static String formatDateOnline(long date, boolean[] madeShorter) {
    date *= 1000;
    ...
    if (dateDay == day && year == dateYear) {
        return LocaleController.formatString(R.string.LastSeenFormatted,
                LocaleController.formatString("TodayAtFormatted", R.string.TodayAtFormatted,
                        getInstance().getFormatterDay().format(new Date(date))));
```

```java
// LocaleController.java:2657-2665（昨天分支，madeShorter 出参）
if (madeShorter != null) {
    madeShorter[0] = true;
    ...
```

- 调用点：`LocaleController.java:2994`（`formatUserStatus` 内部，传 `madeShorter`）、`ThemePreviewActivity.java:1148`（传 `null`）。
- 每个分支的最终文本都包含 `getFormatterDay()` 的结果（`HH:mm`），所以替换法对所有分支都成立。

**移植写法**

```java
hook(localeControllerClass.getDeclaredMethod("formatDateOnline", long.class, boolean[].class))
    .setId("tf.onlineDateSeconds").setExceptionMode(PROTECTIVE)
    .intercept(chain -> {
        String stock = (String) chain.proceed();
        return Prefs.onlineDateSeconds()
                ? TimeTexts.injectSeconds(stock, ((Long) chain.getArg(0)) * 1000L)
                : stock;
    });
```

- **不要**动 `chain.getArg(1)` 那个 `boolean[]`：我们保留了「今天/昨天/日期」前缀，长度只多 3 个字符，不需要短布局；乱置 true 会让 `ProfileActivity` 走短格式分支，反而可能截断。

**结论：✅ 直接可做。** 锚点存在、单出口。事实边界要说清：能否给出秒级时间取决于 `user.status.expires` 是否有值（对方关闭上线状态时根本没有时间可显示），`strings.xml:192` 的说明是对的 —— 客户端只能改「显示精度」，不能改「有没有」。

---

### 2.6 在资料页显示 ID（`showIdInProfile`）

**参考实现怎么做的**（`c9.java`，220 行，本组最重的一项）

5 条 Hook，全部挂 `ProfileActivity`：

```java
// c9.java:207-218
m2346(m984("org.telegram.ui.ProfileActivity", "createView", Context.class, new C0242()));
m2346(m984("org.telegram.ui.ProfileActivity", "updateProfileData", Boolean.TYPE, new C0244()));
m2346(m984("org.telegram.ui.ProfileActivity", "needLayout", Boolean.TYPE, new C0245()));
m2346(m984("org.telegram.ui.ProfileActivity", "calculatePositionsOnFirstLoad", new C0246()));
m2346(m984("org.telegram.ui.ProfileActivity", "refreshNameAndOnlineYBasedOnExpand",
        Float.TYPE, Float.TYPE, new C0247()));
```

各钩子动作（全部是 `b1.mo32` = after）：

| 钩子 | 动作 | 证据 |
|---|---|---|
| `createView` | 从 `avatarContainer2` 里 new 一个 TextView，`setId(android.R.id.summary)`，`LayoutHelper.createFrame(-2,-2, 51, 110, 0, 48, 0)`（gravity=TOP\|LEFT，leftMargin 110dp），点击复制 ID（`ViewOnClickListenerC0243`），然后反射调 `updateProfileData(true)` | `c9.java:24-38` |
| `updateProfileData` | 计算 `ID: 123456, DC: 2, SDC: 1` 文本，套用 `onlineTextView.getTextColor()` 的颜色，`setTag(id)` 供点击复制用 | `c9.java:64-125` |
| `needLayout` | 跟随 `avatarScale`/`openAnimationInProgress`/`isPulledDown`/`searchMode` 做 translationX/Y 与 visibility | `c9.java:133-155` |
| `calculatePositionsOnFirstLoad` | 首帧定位（按 `nameTextView` 的 left margin 居中） | `c9.java:162-174` |
| `refreshNameAndOnlineYBasedOnExpand` | 展开动画过程中按 `args[0]`(diff)/`args[1]`(newTop) 重算 Y 偏移 | `c9.java:181-196` |

- 里面 `C0839.m2186()*21`、`C0839.m2188(42)`、`C0839.m2189(8)`、`C0839.m2199(...)` 是作者自己抄的一套 dp/动画常量（对照宿主的 `Theme`/`AndroidUtilities`）。
- ID 值：`v3.m1953(thisObject)` = 反射读 `ProfileActivity.userId` 字段（`v3.java:32-34`）；dc/sdc 走 `userInfo`/`chatInfo`。

**Telegram 13.4.4 核对：5 个锚点全部存在**

```java
// ProfileActivity.java:2550
public View createView(Context context) {
// ProfileActivity.java:11680
private void updateProfileData(boolean reload) {
// ProfileActivity.java:8696
private void needLayout(boolean animated) {
// ProfileActivity.java:9130
public void calculatePositionsOnFirstLoad() {
// ProfileActivity.java:9197
private void refreshNameAndOnlineYBasedOnExpand(float diff, float newTop) {
```

```java
// ProfileActivity.java:402-403
private FrameLayout avatarContainer;
private FrameLayout avatarContainer2;
// ProfileActivity.java:373
private AnimatedClickableSmallTextView onlineTextView;   // 13.4.4 是自定义子类，不是裸 TextView
```

- `onlineTextView` 在 13.4.4 已经被做成 `AnimatedClickableSmallTextView`，且挂了一堆新逻辑（`:5572 setEllipsizeByGradient`、`:11832 setRightDrawableInside`、`:9076-9094` 的展开位移），参考实现那套「按 `nameTextView` leftMargin 手算 x」在 13.4.4 会失准。
- 宿主 13.4.4 头部动画已经重写：`:8513-8520`（反向动画初值数组）、`:9130`（首帧定位）、`:16050`（`photoDescriptionProgress`）。**参考实现的位移公式不可直接照抄。**

**移植写法**

结构照抄可行（都是反射 + 直接 addView），但建议先用「最小版」验证：

1. `createView` after：把 ID TextView 加到 `avatarContainer2`，用固定 `FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT)` + `leftMargin=110dp` / `topMargin` 用「`onlineTextView.getTop() + onlineTextView.getHeight()`」动态算（而不是抄死 21dp/32dp）；
2. `updateProfileData` after：只负责 `setText` 与 `setTextColor`；
3. **先不挂** `needLayout` / `calculatePositionsOnFirstLoad` / `refreshNameAndOnlineYBasedOnExpand` 三条动画钩子 —— 让 ID 行跟着 `avatarContainer2` 一起被 `setTranslationY` 带走（因为它是 `avatarContainer2` 的子 View，宿主的头部整体位移会自动带上它），能省掉 100 行易错代码；
4. 只有发现折叠/展开时 ID 行不跟随，再逐条补钩子。

点击复制 ID 用 `android.content.ClipboardManager` + `Toast`（无需依赖参考实现的 `C1145`/`C1038` 工具类）。

**结论：🟡 可做，有成本。** 锚点不缺、逻辑不碰协议，但这项的复杂度全在「往一个动画极重的头部里塞自定义 View」：参考实现 220 行里有 ~120 行是位移/可见性微调，且公式基于 13.4.1.4。建议按上面的最小版分期做，别一次性照搬。

---

### 2.7 显示完整的个人简介以及信息（`showFullBio`）

**参考实现怎么做的**（`b9.java`）

```java
// b9.java:32-34
m2347(g1.m1004("org.telegram.ui.ProfileActivity.ListAdapter", "onBindViewHolder", new C0240()));

// b9.java:14-20（C0240 = b1 + mo32 = after）
if (C1128.m2595(g1.m975(args[0], "getItemViewType", new Object[0]), 3)) {
    Object m995 = g1.m995(args[0], "itemView");
    g1.m975(m995, "setMoreButtonDisabled", Boolean.TRUE);
    g1.m975(m995, "updateCollapse", Boolean.TRUE, Boolean.FALSE);
}
```

- 挂钩 `ProfileActivity$ListAdapter#onBindViewHolder` 之后，判断 `getItemViewType(holder) == 3`，然后让 cell 展开、并禁用「更多」按钮。

**Telegram 13.4.4 核对：锚点都在，但参考实现只有一半有效**

```java
// ProfileActivity.java:13323-13324
VIEW_TYPE_ABOUT_LINK = 3,
VIEW_TYPE_TEXT = 4,
// ProfileActivity.java:13662
public void onBindViewHolder(RecyclerView.ViewHolder holder, int position) {
// ProfileActivity.java:13908（stock 自己就调了！）
aboutLinkCell.setMoreButtonDisabled(true);
```

```java
// AboutLinkCell.java:601
public void updateCollapse(boolean value, boolean animated) {
// AboutLinkCell.java:844-846
public void setMoreButtonDisabled(boolean moreButtonDisabled) {
    this.moreButtonDisabled = moreButtonDisabled;
}
```

问题在 `checkTextLayout`：

```java
// AboutLinkCell.java:716-722
private void checkTextLayout(int maxWidth, boolean force) {
    if (moreButtonDisabled) {
        shouldExpand = false;          // ← 717-719 刚置 false
    }
    if (stringBuilder != null && (maxWidth != lastMaxWidth || force)) {
        textLayout = makeTextLayout(stringBuilder, maxWidth);
        shouldExpand = textLayout.getLineCount() >= 4;   // ← 722 立刻重新覆盖
```

所以 `setMoreButtonDisabled(true)` 在 13.4.4 **基本是死开关**（且 stock 已经在 `13908` 对 bio 行调过一次），真正决定「折叠/完整」的是 `shouldExpand`。

13.4.4 的折叠根本不是 `TextView` 的 `maxLines`/`ellipsize`（**这点和任务里的猜测不同**，要按实际代码来）：

- `AboutLinkCell` 自绘 `StaticLayout`：`textLayout`（全文）、`firstThreeLinesLayout`（前 3 行）；
- 绘制分叉：`AboutLinkCell.java:313` `if (firstThreeLinesLayout == null || !shouldExpand) { textLayout.draw(canvas); }` → **`shouldExpand == false` 时画的是全文**；
- 高度分叉：`AboutLinkCell.java:666-672` `int height = shouldExpand ? lerp(fromHeight, textHeight, expandT) : textHeight;`
- 测量入口：`AboutLinkCell.java:695-697` `onMeasure → checkTextLayout(宽度, false) → updateHeight()`；
- 「更多」是独立子 View：`showMoreTextView`（`:79/:143`）、`showMoreTextBackgroundView`（`:80/:178`），可见性由 `:773` 决定。

**移植写法（13.4.4 专用，比参考实现更稳）**

after-hook `checkTextLayout`，在它算完后强制「不折叠」：

```java
Method m = aboutLinkCellClass.getDeclaredMethod("checkTextLayout", int.class, boolean.class);
hook(m).setId("tf.fullBio").setExceptionMode(PROTECTIVE)
    .intercept(chain -> {
        Object r = chain.proceed();
        if (!Prefs.fullBio()) return r;
        Object cell = chain.getThisObject();
        // 只处理 bio 行：ProfileActivity 用 aboutLinkCell 同时渲染 userInfoRow/channelInfoRow/bioRow
        if (!isBioCell(cell)) return r;               // 见下：靠 hook ProfileActivity 侧打标记，或按 "UserBio" 文案判断
        shouldExpandField.setBoolean(cell, false);
        ((View) showMoreViewField.get(cell)).setVisibility(View.GONE);
        ((View) showMoreBgViewField.get(cell)).setVisibility(View.GONE);
        ((View) cell).requestLayout();
        return r;
    });
```

- 因为 `onMeasure` 在 `checkTextLayout`（`:696`）之后立刻调 `updateHeight()`（`:697`），after-hook 里改 `shouldExpand=false` 能让高度直接等于全文高度，且 `drawText` 走全文分支。
- 「只对 bio 行生效」：`AboutLinkCell` 同时被 `userInfoRow`/`channelInfoRow`/`bioRow` 复用（`ProfileActivity.java:13886-13909`），所以需要一个行判定。最省事的做法是额外 hook `ListAdapter#onBindViewHolder`（就是参考实现那条），在 bio 行时给 cell 打一个 `setTag`，`checkTextLayout` 钩子里读 tag；或者按其 value 文案（`R.string.UserBio`）判断。

**结论：🟡 可做，有成本。** 参考实现的「`setMoreButtonDisabled` + `updateCollapse`」在 13.4.4 只生效一半（`updateCollapse(true,false)` 有效、`setMoreButtonDisabled` 被覆盖），要改挂 `checkTextLayout` 才干净；实现上需要 2 个私有字段 + 1 个私有方法 + 一个「只对 bio 行」的判定。

---

### 2.8 显示用户名而非手机号码（`ShowUsernameInMenu`）

**参考实现：这一项根本没实现**

证据链（全量 grep `TAuxiliary_dec/`）：

| 位置 | 内容 | 结论 |
|---|---|---|
| `strings.xml:757` | `<string name="ShowUsernameInMenu">显示用户名而非手机号码</string>` | 有翻译 |
| `R.java:2949` / `R$string.java:714` | `ShowUsernameInMenu = 0x7f0c02c5 / 2131493573` | 有资源 ID |
| `h1.java`（113 项功能注册表） | 无 `ShowUsernameInMenu` | 无处理类 |
| `i8.java` / `C1263.java`（设置界面） | 无 `ShowUsernameInMenu` | 无开关 |
| `k8.java`（静态 flag 表） | 无对应字段 | 无运行时开关 |
| 其余全部 `.java` | 无任何调用 | **死字符串** |

所以 task-3 里的判断是对的：字符串存在但代码未直接引用。它不是「换了实现」，而是 **13.4.1.4 里只翻译了文案、功能没写完**（或后来被 `hideMobile` 吞并）。

**最接近的两个已实现行为**

1. `hideMobile`（中文名「隐藏设置菜单中的手机号码」，`strings.xml:490`）→ `C1769.java:38` hook `SettingsActivity#setInfo(TLRPC.User)`，after-hook 把副标题整段改成 `@username`：

```java
// C1769.java:16-24
TextView textView = (TextView) g1.m995(thisObject, "subtitleView");
String m2159 = zh.m2159(args[0]);                 // zh = UserObject 包装器，m2159 = getPublicUsername
textView.setText(m2159 != null ? "@" + m2159 : "");
```

2. `hidePhoneNumber`（「隐藏手机号码」，`strings.xml:493`）→ `w3.java:148` hook `ProfileActivity#updateRowsIds()`，after-hook 把 `phoneRow` 置 -1、所有大于它的 `*Row/*RowEmpty` 减 1、`rowCount-1`、`listAdapter.notifyDataSetChanged()`（`w3.java:19-37`）—— **是整行删除，不是替换成用户名**。

**Telegram 13.4.4 核对（两个候选落点都在）**

候选 A：设置/抽屉菜单头部 —— **13.4.4 已经显示「手机号 • @username」了**

```java
// SettingsActivity.java:524-539
public void setInfo(TLRPC.User user) {
    if (avatarView == null) return;
    ...
    final StringBuilder sb = new StringBuilder();
    if (user != null) {
        sb.append(PhoneFormat.getInstance().format("+" + user.phone));
    }
    final String username = UserObject.getPublicUsername(user);
    if (username != null) {
        sb.append(" • @").append(username);
    }
    subtitleView.setText(sb);
```

→ 在 13.4.4 上实现「显示用户名而非手机号」= 把 `sb` 里的 phone 段去掉（1 个 after-hook 改 `subtitleView`）。字段：`avatarView:180`、`subtitleView:185`、`titleView:184`。

候选 B：资料页电话行

```java
// ProfileActivity.java:671
private int phoneRow;
// ProfileActivity.java:11131
phoneRow = rowCount++;
// ProfileActivity.java:13822（绑定值）
value = PhoneFormat.getInstance().format("+" + user.phone);
// ProfileActivity.java:16555（复制）
} else if (position == phoneRow) {
```

→ 要「替换成 @用户名」得 hook `ListAdapter#onBindViewHolder`（`:13662`）里 `position == phoneRow` 的分支改写 value（`:13720-13728`），比 `hidePhoneNumber` 的「删行」方案难。

**移植写法**

```java
// 方案 A（推荐，最省事）
hook(settingsActivityClass.getDeclaredMethod("setInfo", userClass))
    .setId("tf.usernameInsteadOfPhone").setExceptionMode(PROTECTIVE)
    .intercept(chain -> {
        Object r = chain.proceed();
        if (!Prefs.usernameInsteadOfPhone()) return r;
        Object user = chain.getArg(0);
        String uname = (String) userObjectGetPublicUsername.invoke(null, user);
        if (uname != null) {
            ((TextView) subtitleViewField.get(chain.getThisObject())).setText("@" + uname);
        }
        return r;
    });
```

**结论：🟡 可做，有成本。** 不是技术上难，而是**参考实现没做，语义要我们先定**：要改「抽屉/设置头部」（`SettingsActivity.java:524`，最省事，且 stock 本来就带 @username，只需删手机号）还是「资料页电话行」（`ProfileActivity.java:13822`，需要改行内容）。建议先做方案 A，并在开关说明里写清作用位置。

---

## 3. 专题：5 个「精确到秒」到底改的是哪条出口，会不会打架

### 3.1 出口对照表（以 Telegram 13.4.4 为准）

| # | 功能 | 13.4.4 出口 | 底层 formatter | 时间从哪来 | 这个出口还服务谁 |
|---|---|---|---|---|---|
| 1 | 加入频道 | `LocaleController#formatJoined(long)` `:2926` | `getFormatterDayMonth()` + **`getFormatterDay()`**（经 `formatDateAtTime`） | 入参 `joined_date`（秒） | `ChatUsersActivity:3530`、`InviteLinkBottomSheet:1258` |
| 2 | 对话内 | `ChatMessageCell#timeString(...)` `:15667`（`measureTime:15762` 调） | **`getFormatterDay()`**（今天/已编辑），另有 `formatSmallDateChat`/`formatSeenDate`/`formatPmEditedDate` 分支 | `message.messageOwner.date` | `RichWidgetBlock:152`（气泡角宽度估算） |
| 3 | 浮动日期 | `ChatActionCell#setCustomDate(...)` `:586` → `LocaleController#formatDateChat` `:2115` | `getChatDate()` = `"d MMMM"`、`getChatFullDate()` = `"d MMMM yyyy"` —— **本身没有时间** | 入参 `date`（秒） | `formatDateChat` 被 28 处 UI 调用（`MessageObject:2227`、`ChatActivity:4244`、`HistoryFragment`、`StarsIntroActivity` …） |
| 4 | 受限时间 | `LocaleController#formatDateForBan(long)` `:2847` | `getFormatterBannedUntil[ThisYear]()`（`"MMM dd yyyy, HH:mm"` / `"MMM dd, HH:mm"`） | `banned_rights.until_date` | `ChatObject:2448-2520`、`ChatRightsEditActivity:2318`、`PassportActivity:4864` |
| 5 | 最后上线 | `LocaleController#formatDateOnline(long, boolean[])` `:2634` | **`getFormatterDay()`** + `formatDateAtTime` | `user.status.expires` | `formatUserStatus:2994`、`ThemePreviewActivity:1148` |

### 3.2 真正的共享点只有一个

- **`getFormatterDay()`（`"HH:mm"`）被 1 / 2 / 5 共用**；4 用自己独立的 `BannedUntil` formatter；3 用的 `chatDate` 干脆没有时间部分。
- 因此存在两条实现路线：

| 路线 | 做法 | 覆盖 | 代价 |
|---|---|---|---|
| 粗粒度（不推荐） | hook `LocaleController#getFormatterDay()`，开关打开时返回 `getFormatterDayWithSeconds()` | 1/2/5 一起带秒，但**同时**改掉会话列表最后消息时间（`stringForMessageListDate:2879`）、已读/编辑时间（`formatPmReadDate` 等 ~40 处 `getFormatterDay()` 调用） | 1 个 Hook，但无法按功能单独开关，属于全局副作用（⚠️ 风格） |
| 细粒度（推荐，= 参考实现的思路） | 每个静态出口各一个 Hook | 每个功能一个开关 | 4 个方法级 Hook + 1 个 Cell 级 Hook（浮动日期） |

- 13.4.4 比 13.4.1.4 多一个现成利好：`getFormatterDayWithSeconds()` 已经存在（`LocaleController.java:102-116`，pattern `"HH:mm:ss"` / `"h:mm:ss a"`，`:112`）。所以每处替换只要把 `getFormatterDay()` 的输出换成它的输出即可 —— 参考实现为了这件事在 APK 里自带了一份 `LocaleControllerCompat`（`C1997.java:8`）+ `FastDateFormat` 克隆（`C1581.java:562`），**我们完全不需要**。

### 3.3 同一方法被多处 Hook 时的处理规则

1. **一个 Method 只允许一个 Hook 负责改写**。libxposed API 102 的 `intercept` 是链式的：只有调 `chain.proceed()` 才会进入下一层；若两个 Hook 都直接 `return 常量`，谁在外层谁赢，而注册顺序没有稳定保证。
2. **替换型 Hook 一律写成「先 proceed、再改结果」**，不要 `return` 常量：

```java
String stock = (String) chain.proceed();
return inject(stock);
```

这样别的模块/别的功能先算好的结果不会被吞，叠加多个开关时也只会「先到先改、后到匹配不到就原样返回」。

3. `injectSeconds(stock, millis)` 建议这样实现（幂等、locale 安全、12/24 小时制都覆盖）：

```java
static String injectSeconds(String stock, long millis) {
    String shortT = fmtDay().format(millis);          // getFormatterDay()          "HH:mm" / "h:mm a"
    String longT  = fmtDaySec().format(millis);       // getFormatterDayWithSeconds() "HH:mm:ss" / "h:mm:ss a"
    if (shortT.isEmpty() || stock.contains(longT)) return stock;   // 幂等
    int i = stock.indexOf(shortT);
    return i < 0 ? stock : stock.substring(0, i) + longT + stock.substring(i + shortT.length());
}
```

4. **开关读取统一走一个快照对象**，避免 4 个钩子各自读 SharedPreferences 造成同一帧内不一致（尤其 3 个秒级功能叠在一起时）。

---

## 4. 本组小结

**立刻能做（4 项，每项 ≤ 1 个 Hook）**

- **1 加入频道时间**（`LocaleController#formatJoined`:2926）
- **2 对话内时间**（`ChatMessageCell#timeString`:15667，比参考实现的 `measureTime` + 手算宽度稳得多）
- **4 受限时间**（`LocaleController#formatDateForBan`:2847，顺带修掉参考实现复用「加入频道」文案的 bug）
- **5 最后上线时间**（`LocaleController#formatDateOnline`:2634）

这 4 项共用 §3.3 的 `injectSeconds` 工具，实际新增代码量很小（每项 ~15 行）。它们唯一的共同基础设施是**开关 + 偏好存储** —— Tele-Fuck 目前没有设置界面（`MainActivity` 只是说明页），这是本组乃至所有组的一次性成本，不应计入这 4 项各自的成本。

**要额外适配（3 项）**

- **3 浮动日期**（`ChatActionCell#setCustomDate`:586）：反射 3 个私有字段 + 调私有 `updateTextInternal`，且要自己补 `MessageScheduledOn` 前缀；不要改 `formatDateChat`（28 处 UI 共用）。
- **6 资料页显示 ID**（5 个 ProfileActivity 锚点全在）：难在动画对位，建议先做「不参与动画的最小版」（只挂 `createView` + `updateProfileData`，靠 `avatarContainer2` 自动跟随位移）。
- **7 完整简介**：参考实现的 `setMoreButtonDisabled` 在 13.4.4 被 `checkTextLayout:722` 覆盖，必须换锚点（`AboutLinkCell#checkTextLayout`:716，强制 `shouldExpand=false`）。**注意：折叠不是 TextView 的 maxLines/ellipsize，而是自绘 StaticLayout。**

**需要用户先定语义（1 项）**

- **8 显示用户名而非手机号码**：参考实现只有死字符串（`strings.xml:757`），没写过代码。13.4.4 上两个落点都能做：设置/抽屉头部（`SettingsActivity#setInfo`:524-539，stock 已显示「手机号 • @username」，只需删手机号）和资料页电话行（`ProfileActivity.java:13822`，需要改行内容）。建议先做前者。

**建议放弃的替代方案**

- 不要用「hook `getFormatterDay()` 一刀切」来实现秒级显示：会把会话列表时间（`stringForMessageListDate:2879`）和 ~40 处已读/编辑时间一起改掉，无法按功能开关，属于全局副作用。

**跨版本注意**

- 参考实现的 `formatDateLong`（`C1266.java:55`）只在 `org.telegram.plus` 包才有（`C1163.java:261`），13.4.4 官方源码里不存在（`TMessagesProj` 与 ZZPBY fork 均 grep 无匹配）——**不要移植这条**。
- 本组 8 项全部只改客户端显示，不涉及协议/服务器判定；唯一的「事实边界」是「最后上线」：`user.status.expires` 为 0（对方隐藏）时根本没有秒可显示，这一点任何客户端 Hook 都改不了。

---

### 附：本文引用到的参考实现文件索引

| 文件 | 作用 | 关键行 |
|---|---|---|
| `defpackage/C1266.java` | customFormatDateJoined | 47-57（mo25）、14-21（替换返回值） |
| `defpackage/C1100.java` | ChatMessageCellHook（含 addSecondsToTime） | 44-87（measureTime after）、99-254（m2513）、264-267（mo25） |
| `defpackage/C1105.java` | setCustomDateAndTime | 11-24（before）、34-38（mo25） |
| `defpackage/C1264.java` | customFormatDateBan | 16、32-33 |
| `defpackage/C1269.java` | customFormatDateOnline | 14-32、43-44 |
| `defpackage/c9.java` | showIdInProfile | 207-218（5 钩）、24-38（加 View）、64-125（算文本） |
| `defpackage/b9.java` | showFullBio | 10-22、32-34 |
| `defpackage/C1769.java` | hideMobile | 14-25（subtitleView 换 @username）、38 |
| `defpackage/w3.java` | hidePhoneNumber（ProfileActivityHook） | 13-39（删 phoneRow）、148 |
| `defpackage/b1.java` / `c1.java` | before/after/替换返回值语义 | b1:24-26 / 43-45；c1:41-43 |
| `defpackage/k8.java` | 静态开关表 | 244/253、524-525、784/814 |
| `defpackage/i8.java` | 设置界面注册 | 215/216/234/235/236/238-239/244-246/331 |
| `defpackage/h1.java` | 功能键 → 处理类；聚合类装卸 | 34/35/93/101-103/122、171-179 |
| `defpackage/gh.java` | `%tF %tT` 格式化工具 | 31-33 |
| `defpackage/C1263.java` | customFormatDateOnline 的设置项（不在 i8） | 33 |
