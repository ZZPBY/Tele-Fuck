# G4「消息与隐私」8 项可行性分析

- **分析对象**：`tele-fuck`（LSPosed 模块，libxposed API 102，目前只实现「本地会员」），单文件 `app/src/main/java/com/telefuck/localpremium/TeleFuckModule.java`。
- **参考实现**：TAuxiliary 13.4.1.4（已解密）`tele-fuck/.Tool/out/TAuxiliary_dec/`，下文简称 **AUX**。
- **目标宿主**：Telegram 13.4.4（7407）官方源码，根目录 `telegram/Telegram-Android/TMessagesProj/src/main/java/`。下文所有 `Xxx.java:行号` 均相对此根（例如 `MessagesController.java:6332` = `…/org/telegram/messenger/MessagesController.java:6332`）。
- **读法约定**（据 `AUX/defpackage/g1.java` 实测）：`m984/m983` = `findAndHookMethod`、`m1004` = `hookAllMethods`、`m981` = `findAndHookConstructor`、`m995` = 读字段、`m972/m974/m980/m982/m985` = 写 boolean/int/long/int(static)/Object(static) 字段、`m975` = 反射调方法、`m979` = 调静态方法、`m1001` = 取匿名类的 `this$0`、`c1` = 替换返回值、`d1` = 返回常量。
- **诚实边界**：仓库里只有 13.4.4 源码，参考实现是 13.4.1.4；13.4.4 的锚点逐条核对过，**更老版本（10.12.0–13.4.x）无法核对**，需要移植时逐版本 try/catch 降级。

## 0. 先纠正共享简报的一处语义错误（影响全组判读）

`AUX/defpackage/b1.java:24-68` 的实际代码是：

```java
public final void afterHookedMethod(MethodHookParam p) { mo32(p); }   // 24 行
public final void beforeHookedMethod(MethodHookParam p) { mo26(p); }  // 43 行
```

即 **`mo26` = before、`mo32` = after**，与 `ANALYSIS-BRIEF.md` 第 3 节表格原来的「`mo32` = before，`mo26` = after」**相反**（该简报已按勘误同步，见其 §3）。

三条派生事实（本组每一项的「拦截动作」都按它们描述）：

1. `c1`（替换返回值钩子）继承 `b1`，只重写 `mo26`（before），在里面执行 `methodHookParam.setResult(mo763(...))`——即**在原方法执行前拦掉它，用 `mo763` 的返回值替换**；`mo763` 返回 `null` 就是「跳过原方法、返回 null」（`AUX/defpackage/c1.java:41-43`，`mo763` 见 `:46`）。
2. `d1` 继承 `c1`，`mo763` 直接返回构造时给的常量（`AUX/defpackage/d1.java:4/17-19`，构造器优先级 `super(50)`）→ `new d1(Boolean.FALSE)` = **强制返回 false**；`new d1(Boolean.TRUE)` = 强制返回 true。
3. `c1.C0241`（`c1.f1163`）的 `mo763` 返回 `null`（`AUX/defpackage/c1.java:10-20`）→ 对 `void` 方法等于**整段跳过**（第 2 项「禁止检查更新」就是这么做的）。


另外两处与任务描述的出入，如实记录：

1. `C1471`（禁止检查更新）**没有**被 `C2044` 引用。全库检索 `C1471.` 只有两处：自身定义 `AUX/defpackage/C1471.java:8` 与延迟安装点 `AUX/defpackage/C1945.java:297`。
2. `C0999.C1007` 的 `super(20000)`（`AUX/defpackage/C0999.java:649`）是 **Xposed 钩子优先级**，不是延时；`C0999` 本身由 `AUX/org/telegram/inject/MainHook.java:394` 随主 Hook 安装。

## 1. 汇总表

| 功能 | 参考实现锚点 | Telegram 13.4.4 核对 | 结论 | 说明 |
|---|---|---|---|---|
| 1. 禁止分享我的手机号码 | `ContactAddActivity#fillItems`（hookAllMethods，**before**）→ `checkShare = false` | 存在：`ContactAddActivity.java:531`，字段 `checkShare` 在 `:528` | ✅ 直接可做 | before 钩子置 false 后，复选框默认不勾选（`:549` 读该字段），添加联系人时 `needAddException && checkShare`（`:213`）也不会分享号码。逻辑独立、无协议行为。用户仍可手动勾选，与「默认不分享」的官方说明一致。 |
| 2. 禁止 Telegram 检查更新 | `LaunchActivity#checkAppUpdate`（替换返回 null）+ `SharedConfig#loadConfig`（after 清字段）+ `SharedConfig#setNewAppVersionAvailable`（强制 false）+ `MainTabsActivity#updateLayout`/`#didReceivedNotification`（after 隐藏更新条） | 4 处存在、1 处签名/字段变化：`LaunchActivity.java:6137`、`SharedConfig.java:511/776/791`、`MainTabsActivity.java:298/1037`；但 `updateLayout` 字段已变成 `IUpdateLayout`（`IUpdateLayout.java:9`，**无** `updateLayout` 子字段） | 🟡 可做，有成本 | 拦截检查更新本身很便宜；13.4.4 隐藏「更新条」的字段链断了，要改走 `MainTabsActivity.updateLayoutWrapper`（`:151`，`UpdateLayoutWrapper.java:22/35`）。另外 release 构建里 `checkAppUpdate` 本来就早退（`:6138`/`:6141`），收益只在 beta/standalone 构建。 |
| 3. 禁止双击表情回应 | `ChatActivity#selectReaction`（before，`args[7]`=fromDoubleTap 为 true → `setResult(null)`）、`MessageObject#selectReaction`（before，`args[2]`） | 存在且签名一致：`ChatActivity.java:34460`（第 8 个参数 fromDoubleTap）、`MessageObject.java:12759`（第 3 个参数） | ✅ 直接可做 | 双击路径的调用点全部传 `fromDoubleTap=true`（`ChatActivity.java:2029/2042`），长按选表情传 false（`:33802`）→ 只杀双击，不动长按。最短路径。 |
| 4. 同时删除对方消息 | `View#setOnClickListener`（before）→ 命中 `CheckBoxCell` 且文案前缀等于本地化 `DeleteMessagesOptionAlso` 时，把监听器捕获的 `boolean[] f$0[0]` 置 true 并 `setChecked(true,false)` | 存在：`AlertsCreator.java:8044-8048`（lambda 捕获 `deleteForAll[0]`）、`:8095` 使用该值；`CheckBoxCell.java:72/504` | 🟡 可做，有成本 | 改的是「删除确认对话框里那个复选框」的**默认值**（预先勾选），不是可见性。参考实现依赖三件易碎物：全局 `View#setOnClickListener`、本地化文本含 `%`、lambda 捕获字段名 `f$0`；中文语言包该串很可能没有 `%`（`indexOf("%")` = -1 → `substring(0,-1)` 抛异常被吞），建议改挂 `AlertDialog$Builder#setView`。 |
| 5. 隐藏代理赞助商 | `MessagesController` 构造器（after 置 `promoDialogId=0`）+ `#checkPromoInfoInternal`（before 置 0）+ `#addDialogToItsFolder`（before：移除 promoDialog 并 `setResult(null)`） | 存在：字段 `:379-381`、构造器 `:1601`、`checkPromoInfoInternal` `:8923`、`addDialogToItsFolder` `:20839`；促销逻辑仍在（`PROMO_TYPE_PROXY` `:8939`） | ✅ 直接可做 | 三个锚点都在且参数一致，只动本地字段/列表、无上行请求。唯一注意点是「构造器要按 `(int)` 精确匹配」，避免和其它重载混淆。 |
| 6. 禁止跳转到下一个频道 | `ChatActivity$24#scrollVerticallyBy`（替换返回值，整段复刻）：保留「首/尾子项 clamp」，删掉 `pullingDownOffset += dy*k` 的下拉累积 | 存在但类名会变：`ChatActivity.java:6665` 创建匿名 `GridLayoutManagerFixed` 子类，`scrollVerticallyBy` 在 `:6804-6875`（下拉累积 `:6862`，触发跳转在 `:5267-5319`）；13.4.4 中 6665 行之前至少已有 25 处匿名类创建（424/947/1084/…/6599），`$24` 必然不成立 | 🟡 可做，有成本 | 不能靠固定 `$N`；要运行时枚举 `ChatActivity.getDeclaredClasses()` 找父类为 `GridLayoutManagerFixed` 且声明了 `scrollVerticallyBy` 的那个。完整复刻 70 行滚动逻辑不划算，用 after 钩子把 `pullingDownOffset` 归零即可让「进度到 1 → 跳转」永不成立。 |
| 7. 最近贴纸数量 | `MessagesController` 构造器（after `maxRecentStickersCount=MAX_VALUE`）+ `#updateConfig`（after 再置一次）+ `MediaDataController#getRecentStickers(int,boolean)`（替换返回，按自定义数量截断） | 存在：`MessagesController.java:513/1634/3547/3558`；`MediaDataController.java:915-925`（显示上限**硬编码 20**，`:920`），`TYPE_PREMIUM_STICKERS=7`（`:253`） | ✅ 直接可做 | 纯本地：存储上限用 `maxRecentStickersCount` 撑大，显示上限用自己的数字重算，`firstEmpty` 时插 `TLRPC.TL_documentEmpty`（`:921-923`，对应 `AUX/defpackage/ld.java:10`）。必须处理 `updateConfig` 覆盖（`:3558` 用服务器 `stickers_recent_limit` 写回）。 |
| 8. 防撤回消息 | 4 个 `MessagesController` 钩子：`checkDeletingTask`（before）、`processLoadedDeleteTask`（before，改写 task）、`deleteMessagesByPush`（before，`setResult(null)`）、`processUpdateArray`（before，从 updates 里摘掉 3 类删除更新） | 4 个全部存在且签名一致：`:6332`、`:6381`、`:15716`、`:16554`；被摘掉的更新分支在 `:16975`/`:17502`/`:17707` | 🟡 可做，有成本（本组最重） | 锚点在 13.4.4 完全可用，但功能 = 4 个 Hook + 自建 `helper.db` 两张表 + 规则引擎 + 消息存档 + `localType` 标记 + 注入 UI + 记录页，约 1050–1600 行（只做拦截约 600 行）。无上行请求，但会与 pts 序列、`currentDeletingTaskMids` 生命周期冲突；`TL_updateDeleteScheduledMessages`（`:17001`）参考实现没有拦，定时消息仍会消失。 |

---

## 2. 逐条细节

### 2.1 禁止分享我的手机号码

**参考实现**（`AUX/defpackage/C1386.java`）

```java
// mo25()，:28
m2347(g1.m1004("org.telegram.ui.ContactAddActivity", "fillItems", new C1387()));
// C1387.mo26（before），:14-16
XposedHelpers.setBooleanField(param.thisObject, "checkShare", false);
```

即：Hook `ContactAddActivity#fillItems` 的所有重载，**在原方法执行前**把私有字段 `checkShare` 置 false。

**Telegram 13.4.4 核对**（`ContactAddActivity.java`）

```java
:528   private boolean checkShare = false;
:520   if (addContact && needAddException) {
:521       checkShare = true;
:522   }
:531   private void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
:549       items.add(UItem.asCheck(2, getString(R.string.AddContactShareNumber)).setChecked(checkShare));
:213   getContactsController().addContact(user, note, needAddException && checkShare);
:632   } else if (item.id == 2) {
:633       checkShare = !checkShare;
:634       ((TextCheckCell) view).setChecked(checkShare);
```

- `fillItems` 仍是私有方法，但签名从「无参」变成 `(ArrayList<UItem>, UniversalAdapter)`——`hookAllMethods` 不受影响，`getDeclaredMethod` 需要写全参数。
- 13.4.4 把 `ContactAddActivity` 改写成 Fragment + `UniversalRecyclerView`（`:507` `new UniversalRecyclerView(this, this::fillItems, …)`），`fillItems` 会被反复调用（`adapter.update`，`:523`），所以 before 钩子每次都能重置。
- 注意：**只有 `addContact && needAddException` 成立时**才会出现这个复选框（`:548`），普通「编辑联系人」页没有。

**移植写法**（libxposed API 102，与现有 `TeleFuckModule` 风格一致）

```java
Method m = Class.forName("org.telegram.ui.ContactAddActivity", false, cl)
        .getDeclaredMethod("fillItems", ArrayList.class,
                Class.forName("org.telegram.ui.Components.UniversalAdapter", false, cl));
m.setAccessible(true);
hook(m).setId("tf.sharePhone")
       .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
       .intercept(chain -> {
           forceBooleanField(chain.getThisObject(), "checkShare", false);
           return chain.proceed();          // 必须放行，界面要正常构建
       });
```

**结论：✅ 直接可做。** 锚点稳定、逻辑独立、无协议影响。唯一成本是「低版本没有 `fillItems`」需要 try/catch（本仓库只有 13.4.4 源码，老版本未核对）。

---

### 2.2 禁止 Telegram 检查更新

**参考实现**（`AUX/defpackage/C1471.java`）

`mo25()`（`:104-115`，由 `AUX/defpackage/C1945.java:297` 延迟安装）：

| 锚点 | 动作 |
|---|---|
| 静态字段 `SharedConfig.pendingAppUpdate` / `pendingAppUpdateBuildVersion` | 安装时直接置 null / 0，并清掉本地已下载的更新包（`RunnableC1475`） |
| `LaunchActivity#checkAppUpdate(boolean, Browser.Progress)` | `c1.f1163`（返回 null）→ before 里 `setResult(null)`，**对 void 方法等于整段跳过** |
| `SharedConfig#loadConfig()` | after（`mo32`）再清那两个静态字段（`C1472`） |
| `SharedConfig#setNewAppVersionAvailable(TLRPC.TL_help_appUpdate)` | `d1(Boolean.FALSE)` 强制返回 false → 从不记录「有可用更新」 |
| `MainTabsActivity#updateLayout()` | after（`C1473`）：`this.updateLayout.updateLayout` 这个 `FrameLayout` 置 `translationX = dp(44)`、`visibility = GONE` |
| `MainTabsActivity#didReceivedNotification(int,int,Object[])` | after（`C1474`）：仅当 `args[0] == NotificationCenter.appUpdateAvailable`（`w1.m1980()`，见 `AUX/defpackage/w1.java:100-102`）时同样隐藏 |
| `mo913()`（关闭功能时） | `RunnableC1476` 用 `isAppUpdateAvailable()` / `getUpdate()` 恢复显示（`:120-124`） |

**Telegram 13.4.4 核对**

```java
// LaunchActivity.java
:6137  public void checkAppUpdate(boolean force, Browser.Progress progress) {
:6138      if (!ApplicationLoader.isStandaloneBuild() && !ApplicationLoader.isBetaBuild()) return;
:6141      if (!force && !BuildVars.CHECK_UPDATES) return;
// Browser.java:242  public static class Progress   ← 第二参数类型对得上

// SharedConfig.java
:331  public static TLRPC.TL_help_appUpdate pendingAppUpdate;
:332  public static int pendingAppUpdateBuildVersion;
:511  public static void loadConfig() {
:776  public static boolean isAppUpdateAvailable() {
:791  public static boolean setNewAppVersionAvailable(TLRPC.TL_help_appUpdate update) {

// MainTabsActivity.java
:149  private IUpdateLayout updateLayout;
:151  private UpdateLayoutWrapper updateLayoutWrapper;
:298  public void updateLayout() { … }
:1037 public void didReceivedNotification(int id, int account, Object... args) {
// IUpdateLayout.java:9  public abstract class IUpdateLayout { … }  ← 没有 updateLayout 子字段
// UpdateLayoutWrapper.java:22  private View updateLayout;  :35 public boolean isUpdateLayoutVisible()
```

- 4 个锚点原样可用；**第 5 个（隐藏更新条）在 13.4.4 字段链断了**：`MainTabsActivity.updateLayout` 现在是 `IUpdateLayout` 抽象类（`IUpdateLayout.java:9-18`，只有 4 个空方法），参考实现「`thisObject.updateLayout` → 取 `updateLayout` 字段 → FrameLayout」必然拿不到。
- 13.4.4 的等价物是 `MainTabsActivity.updateLayoutWrapper`（`:151`，`UpdateLayoutWrapper extends ViewGroup`），其子 View 存在 `private View updateLayout`（`UpdateLayoutWrapper.java:22`）并由 `onViewAdded` 赋值；整个条的高度由 `isUpdateLayoutVisible()`（`:35`）决定。

**移植写法**

```java
// 1) 直接跳过检查
hook(findMethod(LaunchActivity.class, "checkAppUpdate", boolean.class, Browser.Progress.class))
    .setId("tf.noUpdateCheck")
    .intercept(chain -> null);                     // void 方法：返回 null = 不执行原方法

// 2) 从不让「有更新」成立
hook(findMethod(SharedConfig.class, "setNewAppVersionAvailable", TLRPCHelpAppUpdate.class))
    .setId("tf.noUpdateAvailable")
    .intercept(chain -> Boolean.FALSE);

// 3) 每次 loadConfig 后清掉残留
hook(findMethod(SharedConfig.class, "loadConfig"))
    .setId("tf.clearPendingUpdate")
    .intercept(chain -> { chain.proceed(); setStaticField(SharedConfig.class, "pendingAppUpdate", null);
                          setStaticField(SharedConfig.class, "pendingAppUpdateBuildVersion", 0); return null; });

// 4) 隐藏更新条（13.4.4 用 wrapper，不再用 updateLayout 字段）
hook(findMethod(MainTabsActivity.class, "updateLayout"))
    .setId("tf.hideUpdateBar")
    .intercept(chain -> { chain.proceed();
        Object w = getField(chain.getThisObject(), "updateLayoutWrapper");
        if (w instanceof View) ((View) w).setVisibility(View.GONE);
        return null; });
```

**结论：🟡 可做，有成本。** 5 条里 4 条照搬即可，第 5 条要换成 `updateLayoutWrapper`（13.4.4 新增的包装类），并额外处理 `didReceivedNotification` 里的刷新路径。另外提醒：**release 构建上这个功能本身几乎无收益**——`:6138` 已经保证非 standalone/beta 构建直接 return；它的真实价值是阻止 beta/standalone 构建提示下载。

---

### 2.3 禁止双击表情回应

**参考实现**（`AUX/defpackage/C1409.java`）

```java
// mo25()，:41-42
m2347(g1.m1004("org.telegram.ui.ChatActivity",  "selectReaction", new C1410()));  // before
m2347(g1.m1004("org.telegram.messenger.MessageObject", "selectReaction", new C1411())); // before
// C1410: args[7] 为 true → setResult(null)
// C1411: args[2] 为 true → setResult(null)
```

**Telegram 13.4.4 核对**

```java
// ChatActivity.java:34460
public void selectReaction(View cell, MessageObject primaryMessage, ReactionsContainerLayout reactionsLayout,
        View fromView, float x, float y, ReactionsLayoutInBubble.VisibleReaction visibleReaction,
        boolean fromDoubleTap, boolean bigEmoji, boolean addToRecent, boolean withoutAnimation) {
// ChatActivity.java:34534
final boolean added = primaryMessage.selectReaction(visibleReaction, bigEmoji, fromDoubleTap);

// MessageObject.java:12759
public boolean selectReaction(ReactionsLayoutInBubble.VisibleReaction visibleReaction, boolean big, boolean fromDoubleTap) {
```

参数位置完全对得上：`args[7]` = `fromDoubleTap`（11 参里下标 7），`args[2]` = `fromDoubleTap`（3 参里下标 2）。

调用点核对（说明不会误伤长按选表情）：

```java
// ChatActivity.java:2029 / :2042 —— 双击路径（getMediaDataController().getDoubleTapReaction()）
selectReaction(view, messageObject, null, null, x, y, VisibleReaction.fromEmojicon(…), true, false, false, false);
// ChatActivity.java:33802 —— 长按面板选表情
selectReaction(cell, primaryMessage, finalReactionsLayout, v, x, y, visibleReaction, false, longpress, addToRecent, false);
```

**移植写法**

```java
HookHelper hookAll("org.telegram.ui.ChatActivity", "selectReaction", chain -> {
    Boolean fromDoubleTap = (Boolean) chain.getArg(7);
    return (fromDoubleTap != null && fromDoubleTap) ? null : chain.proceed();
});
HookHelper hookAll("org.telegram.messenger.MessageObject", "selectReaction", chain -> {
    Boolean fromDoubleTap = (Boolean) chain.getArg(2);
    return (fromDoubleTap != null && fromDoubleTap) ? null : chain.proceed();
});
```

（`MessageObject#selectReaction` 有返回值，跳过时返回 `null` 也可，但更稳的是 `Boolean.FALSE`——该方法调用方 `:34534` 只把它当 `added` 用。）

**结论：✅ 直接可做。** 两个签名 13.4.4 与 13.4.1.4 一致、参数位置一致、双击路径与长按路径区分清晰。

---

### 2.4 同时删除对方消息

**参考实现**（`AUX/defpackage/C1301.java`）

```java
// mo25()，:37
m2346(g1.m983(android.view.View.class, "setOnClickListener", View.OnClickListener.class, new C1302()));
// C1302.mo26（before），:14-24
if (!C1108.f4571.isInstance(param.thisObject) || param.args[0] == null) return;
TextView tv = (TextView) XposedHelpers.getObjectField(param.thisObject, "textView");
String prefix = LocaleController.getString("DeleteMessagesOptionAlso");
if (tv.getText().toString().startsWith(prefix.substring(0, prefix.indexOf("%")))) {
    Object arr = XposedHelpers.getObjectField(param.args[0], "f$0");   // lambda 捕获的 boolean[]
    Array.setBoolean(arr, 0, true);
    callMethod(param.thisObject, "setChecked", true, false);
}
```

`C1108.f4571` = `org.telegram.ui.Cells.CheckBoxCell`（`AUX/defpackage/C1108.java:8`）。所以它做的是：**在删除确认对话框里，把「同时删除对方消息」这个复选框预先勾选**（改的是默认值；不改变可见性，也不会自己发请求）。

**Telegram 13.4.4 核对**（`AlertsCreator.java`，所在方法为 `createDeleteMessagesAlert(...)` `:7670`）

```java
:8030  if (myMessagesCount > 0 && hasNonDiceMessages && (user == null || !UserObject.isDeleted(user))) {
:8033      CheckBoxCell cell = new CheckBoxCell(activity, 1, resourcesProvider);   // type=1 = TYPE_CHECK_BOX_DEFAULT
:8036      cell.setText(LocaleController.formatString("DeleteMessagesOptionAlso", R.string.DeleteMessagesOptionAlso, UserObject.getFirstName(user)), "", false, false);
:8038      } else if (chat != null && (hasNotOut || myMessagesCount == count)) { cell.setText(LocaleController.getString(R.string.DeleteForAll), …)
:8044      cell.setOnClickListener(v -> {
:8045          CheckBoxCell cell1 = (CheckBoxCell) v;
:8046          deleteForAll[0] = !deleteForAll[0];
:8047          cell1.setChecked(deleteForAll[0], true);
:8048      });
:8095      MessagesController.getInstance(currentAccount).deleteMessages(ids, random_ids, encryptedChat, thisDialogId, topicId, deleteForAll[0], mode);
```

配套核对：

- `CheckBoxCell.java:72 private View textView;`，`:92` 的 `(Context,int,ResourcesProvider)` 构造器最终走 `:96-98` 的 `textAnimated=false` 分支 → `:181 textView = linksTextView`（`LinkSpanDrawable.LinksTextView extends TextView`）。删除对话框用的正是三参构造，所以参考实现的 `(TextView)` 强转在 13.4.4 依然成立；但**其它 `textAnimated=true` 的 CheckBoxCell 会 CCE**（`AnimatedTextView extends View`，`AnimatedTextView.java:52`），移植时必须 `instanceof TextView` 判断。
- `CheckBoxCell.java:504 setChecked(boolean, boolean)` 存在。
- lambda 只捕获 `deleteForAll` 一个变量（`cell` 是参数 `v`），Desugar 后捕获字段为 `f$0` 的概率高，但仍是**实现细节**。

**三个易碎点（移植时建议绕开）**

1. 全局 `View#setOnClickListener` 每次设置监听都会回调，噪声大；
2. `LocaleController.getString("DeleteMessagesOptionAlso")` 在**中文语言包里很可能没有 `%`**（TAuxiliary 自己的 `strings.xml` 就是「同时删除对方消息」），此时 `indexOf("%") == -1` → `substring(0,-1)` 抛 `StringIndexOutOfBoundsException`，异常被 `b1` 捕获吞掉 → **功能静默失效**；而且中文 UI 下大概率就是这种情况。
3. 只匹配 `DeleteMessagesOptionAlso`，群组/频道用的 `DeleteForAll`（`:8038`）不匹配 → 群组里不会自动勾选。

**推荐的移植写法：改挂 `AlertDialog$Builder#setView`**

```java
hook(findMethod(AlertDialog.Builder.class, "setView", View.class))
    .setId("tf.deleteForAll")
    .intercept(chain -> {
        patchDeleteForAll(chain.getArg(0));      // 遍历子 View 找 CheckBoxCell
        return chain.proceed();
    });

void patchDeleteForAll(Object view) {
    if (!(view instanceof ViewGroup)) return;
    for (int i = 0; i < ((ViewGroup) view).getChildCount(); i++) {
        View child = ((ViewGroup) view).getChildAt(i);
        if (!"org.telegram.ui.Cells.CheckBoxCell".equals(child.getClass().getName())) continue;
        CharSequence text = cellText(child);                  // getTextView()/getAnimatedTextView()
        String key = strings("DeleteMessagesOptionAlso");     // 整串或去掉 %s 后的前缀，不要用 indexOf('%')
        if (text != null && (text.toString().equals(key) || text.toString().startsWith(key.substring(0, Math.max(0, key.length() - 2))))) {
            setChecked(child, true);                          // 反射调用 setChecked(true,false)
            Object listener = getField(listenerInfo(child), "mOnClickListener");
            Object captured = getField(listener, "f$0");      // 找不到就退化为只改 UI
            if (captured instanceof boolean[]) ((boolean[]) captured)[0] = true;
        }
    }
}
```

（`builder.setView(frameLayout)` 在 `:8049`，晚于 `cell.setOnClickListener`（`:8044`），所以钩子里拿到的监听器已经带捕获数组。）

**结论：🟡 可做，有成本。** 锚点在，但要换更稳的锚点与文本匹配方式，否则在中文环境里会静默不生效；效果是「默认勾选」而不是「强制删除对方消息」，用户仍可取消。顺带一提：13.4.4 里这条路径还受 `revokeTimeLimit`（`:8019`）与 `myMessagesCount > 0`（`:8030`）限制，不是任何时候都有这个复选框。

---

### 2.5 隐藏代理赞助商

**参考实现**（`AUX/defpackage/C1781.java`）

| 锚点 | 类型 | 动作 |
|---|---|---|
| `MessagesController` 构造器 `(int)` | after（`C1782`） | `promoDialogId = 0L`（`:15`） |
| `MessagesController#checkPromoInfoInternal(boolean)` | before（`C1783`） | `promoDialogId = 0L`（`:24`） |
| `MessagesController#addDialogToItsFolder(int, TLRPC$Dialog)` | before（`C1784`） | 若 `promoDialog != null && isLeftPromoChannel && args[0] == -2 && args[1] == promoDialog` → 从 `allDialogs` 移除该 dialog，并 `setResult(null)` 跳过加入（`:33-38`） |

**Telegram 13.4.4 核对**（`MessagesController.java`）

```java
:379   private TLRPC.Dialog promoDialog;
:380   private boolean isLeftPromoChannel;
:381   private long promoDialogId;
:382   public int promoDialogType;
:1601  public MessagesController(int num) {
:20747 if (promoDialog != null && isLeftPromoChannel) {
:20748     allDialogs.add(0, promoDialog);
:20749     addDialogToItsFolder(-2, promoDialog);
:8923  private void checkPromoInfoInternal(boolean reset) {
:20839 private void addDialogToItsFolder(int index, TLRPC.Dialog dialog) {
:8939  if (promoDialogId != 0 && promoDialogType == PROMO_TYPE_PROXY && proxyDialogAddress != null && …)
```

字段名、方法名、调用点、`-2` 这个 magic index 全对得上；促销对话框（`PROMO_TYPE_PROXY`）在 13.4.4 仍然存在，所以功能有意义。

**移植写法**

```java
hook(findConstructor(MessagesController.class, int.class))
    .setId("tf.promo.ctor")
    .intercept(chain -> { chain.proceed(); setLongField(chain.getThisObject(), "promoDialogId", 0L); return null; });

hook(findMethod(MessagesController.class, "checkPromoInfoInternal", boolean.class))
    .setId("tf.promo.check")
    .intercept(chain -> { setLongField(chain.getThisObject(), "promoDialogId", 0L); return chain.proceed(); });

hook(findMethod(MessagesController.class, "addDialogToItsFolder", int.class, TLRPCDialog.class))
    .setId("tf.promo.folder")
    .intercept(chain -> {
        Object self = chain.getThisObject(), dlg = chain.getArg(1);
        Object promo = getField(self, "promoDialog");
        if (promo != null && getBoolean(self, "isLeftPromoChannel")
                && ((Integer) chain.getArg(0)) == -2 && dlg == promo) {
            allDialogs(self).remove(promo);
            return null;                     // 跳过原方法
        }
        return chain.proceed();
    });
```

**结论：✅ 直接可做。** 三锚点齐、语义清晰、只影响本地列表与字段，无服务器交互。注意构造器钩子用 `(int)` 精确匹配（`new MessagesController(int num)` `:1601`），以及每个账号都会新建一个 `MessagesController`，钩子天然覆盖多账号。

---

### 2.6 禁止跳转到下一个频道

**参考实现**（`AUX/defpackage/C1413.java`）：`mo25()`（`:100`）

```java
m2346(g1.m984("org.telegram.ui.ChatActivity$24", "scrollVerticallyBy",
        int.class, C1119.f4599 /*RecyclerView.Recycler*/, C1119.f4600 /*RecyclerView.State*/, new C1414()));
```

`C1414 extends c1` → **before + 替换返回值**，即整段重写 `scrollVerticallyBy`（`:14-77`，约 70 行）：保留「找到 `reversed ? 0 : itemCount-1` 那个子项并按 `chatListViewPaddingTop` clamp dy」的原逻辑，**但不执行**原方法末尾那段下拉累积；最后按 `pullingDownOffset` 设置 `overScrollMode`、同步 `animatorPullingDownContainerVisibility`。

也就是说，它拦的是「**在聊天列表底部继续下拉 → 逐渐露出下一个频道卡片 → 松手跳转**」这条手势链路，而不是点击/滑动翻页本身。

**Telegram 13.4.4 核对**（`ChatActivity.java`）

```java
:6665  chatLayoutManager = new GridLayoutManagerFixed(context, 1000, LinearLayoutManager.VERTICAL, !reversed) {
:6803      @Override
:6804      public int scrollVerticallyBy(int dy, RecyclerView.Recycler recycler, RecyclerView.State state) {
:6836          if (allowPullingDownScroll && dy > 0 && scrolled == 0 && (ChatObject.isChannel(currentChat) && !currentChat.megagroup || …)) {
:6862              pullingDownOffset += dy * k;          // ← 就是这段累积驱动「露出下一个频道」
:6866          if (pullingDownOffset == 0) chatListView.setOverScrollMode(View.OVER_SCROLL_ALWAYS);
:6872          if (pullingDownDrawable != null) animatorPullingDownContainerVisibility.setValue(pullingDownOffset > 0 && …);
// 松手后的真正跳转：
:5267  if (pullingDownOffset != 0 && (e.getAction() == ACTION_UP || e.getAction() == ACTION_CANCEL)) {
:5268      float progress = Math.min(1f, pullingDownOffset / AndroidUtilities.dp(110));
:5269      if (e.getAction() == ACTION_UP && progress == 1 && pullingDownDrawable != null && !pullingDownDrawable.emptyStub) { … 跳转 … }
```

相关字段都在：`pullingDownOffset`（`:1210`）、`pullingDownDrawable`（`:1211`）、`chatListViewPaddingTop`（`:1186`）、`reversed`（`:2598`）、`animatorPullingDownContainerVisibility`（`:48183`）。

**关键变化**：13.4.1.4 的 `ChatActivity$24` 在 13.4.4 **几乎肯定不存在**。`scrollVerticallyBy` 所属的匿名类在 `:6665` 创建，而在它之前源码里至少有 25 处匿名类创建（`:424/:947/:1084/:1221/:1338/:1602/:1615/:1635/:1738/:1896/:3651/…/:6599`），javac 的 `$N` 编号只增不减。所以必须**运行时定位**，不能写死 `$24`。

**移植写法（两个方案）**

```java
// A. 运行时定位匿名 LayoutManager
Class<?> lm = null;
for (Class<?> c : ChatActivity.class.getDeclaredClasses()) {
    if (GridLayoutManagerFixed.class.isAssignableFrom(c)) { lm = c; break; }
}
Class<?> ax = Class.forName(lm.getName(), false, cl);
hook(ax.getDeclaredMethod("scrollVerticallyBy", int.class, RecyclerView.Recycler.class, RecyclerView.State.class))
    .setId("tf.noNextChannel")
    .intercept(chain -> {
        Object scrolled = chain.proceed();
        Object outer = getField(chain.getThisObject(), "this$0");   // ChatActivity
        setFloatField(outer, "pullingDownOffset", 0f);              // 永不累积 → progress 恒为 0
        getListView(outer).setOverScrollMode(View.OVER_SCROLL_ALWAYS);
        return scrolled;
    });

// B. 更省事：只要 progress 到不了 1，就不会跳转。也可在 after 里直接
//    setFloatField(outer, "pullingDownOffset", 0f) 且不动原方法，逻辑与 A 等价（A 多保留了 clamp）。
```

**结论：🟡 可做，有成本。** 参考实现「整段替换」的写法在 13.4.4 要重写 70 行滚动逻辑，性价比低；用 after 钩子把 `pullingDownOffset` 归零即可达成同样效果（`:5269` 的 `progress == 1` 永远不成立），代价约 40 行。**副作用**：下拉时不再有「下拉露出下一频道」的视觉反馈（用户会觉得下拉没反应），但不影响正常上滑翻历史。

---

### 2.7 最近贴纸数量

**参考实现**（`AUX/defpackage/C1271.java`）

| 锚点 | 类型 | 动作 |
|---|---|---|
| `MessagesController` 构造器 `(int)` | after（`C1272`） | `maxRecentStickersCount = Integer.MAX_VALUE`（`:15`）——先把**存储**上限撑开 |
| `MessagesController#updateConfig` | **after**（`C1273`，`AUX/defpackage/C1271.java:40` 重写的是 `mo32`） | 丢一个主线程任务再置一次（`:41`、`:34`），因为 `updateConfig` 会用服务器值覆盖 |
| `MediaDataController#getRecentStickers(int, boolean)` | 替换返回值（`C1275`） | `type == 7`（`TYPE_PREMIUM_STICKERS`）或自定义值 `<= 0` → 原样返回；否则取 `min(size, 自定义值)`，`args[1]` 为 true 且非空时在头部插入 `TLRPC.TL_documentEmpty`（`:50-58`） |

自定义值来自 TAuxiliary 自己的偏好 `customRecentStickersNumber`（默认 20，`AUX/defpackage/k8.java:526`）。

**Telegram 13.4.4 核对**

```java
// MessagesController.java
:513   public int maxRecentStickersCount;
:1634  maxRecentStickersCount = mainPreferences.getInt("maxRecentStickersCount", 30);
:3547  public void updateConfig(final TLRPC.TL_config config) {
:3558      maxRecentStickersCount = config.stickers_recent_limit;      // ← 必须在此之后重置
// MediaDataController.java
:253   public static final int TYPE_PREMIUM_STICKERS = 7;
:915   public ArrayList<TLRPC.Document> getRecentStickers(int type, boolean firstEmpty) {
:917       if (type == TYPE_PREMIUM_STICKERS) return new ArrayList<>(recentStickers[type]);
:920       ArrayList<TLRPC.Document> result = new ArrayList<>(arrayList.subList(0, Math.min(arrayList.size(), 20)));  // ← 硬编码 20
:921       if (firstEmpty && !result.isEmpty() && !StickersAlert.DISABLE_STICKER_EDITOR) {
:922           result.add(0, new TLRPC.TL_documentEmpty());
:1024  maxCount = getMessagesController().maxRecentStickersCount;   // 存储侧裁剪
:2099  maxCount = getMessagesController().maxRecentStickersCount;
```

参考实现的替换逻辑与 13.4.4 原方法**逐行等价**（`:917-923`），只把 `20` 换成自定义值——这也是它必须重新实现 `firstEmpty` 插 `TL_documentEmpty` 的原因（对应 `AUX/defpackage/ld.java:10`）。

**移植写法**

```java
// 1) 存储上限撑大（构造器 + updateConfig 后各一次）
hook(findConstructor(MessagesController.class, int.class))
    .setId("tf.stickers.limit.ctor")
    .intercept(chain -> { chain.proceed(); setIntField(chain.getThisObject(), "maxRecentStickersCount", LIMIT); return null; });
hookAll("org.telegram.messenger.MessagesController", "updateConfig", chain -> {
    Object r = chain.proceed();
    setIntField(chain.getThisObject(), "maxRecentStickersCount", LIMIT);   // 覆盖服务器值
    return r;
});
// 2) 显示上限按用户设置裁剪
hook(findMethod(MediaDataController.class, "getRecentStickers", int.class, boolean.class))
    .setId("tf.stickers.count")
    .intercept(chain -> trimRecent((ArrayList<?>) chain.proceed(), (Integer) chain.getArg(0), (Boolean) chain.getArg(1)));
```

**结论：✅ 直接可做。** 纯本地逻辑、无服务器交互、13.4.4 锚点完整。两点提醒：

1. `LIMIT` 不要真的取 `Integer.MAX_VALUE`——13.4.4 里 `maxRecentStickersCount` 同时控制存储/下载列表裁剪（`:1024`、`:2099`），无限增长会白占内存与 DB；建议 200–500 并做上限保护。
2. `updateConfig` 覆盖是**必须**处理的坑，否则打开 App 收一次 config 就恢复 20/服务器值。

---

### 2.8 防撤回消息（本组最重）

#### 2.8.1 参考实现拦的是哪几条路径

`AUX/defpackage/C0999.java:780-794`，四个钩子**全部**在 `org.telegram.messenger.MessagesController`：

| # | 锚点 | 类型 | 拦截动作 |
|---|---|---|---|
| 1 | `checkDeletingTask(boolean)` | before（`C1000`，`:132-141`） | 条件满足时把 `currentDeletingTaskMids` **置 null**（让 Telegram 自己的删除循环跑不到 `deleteMessages`），再把克隆出来的待删任务丢到 storage 队列做本地处理 |
| 2 | `processLoadedDeleteTask(int, LongSparseArray, LongSparseArray)` | before（`C1003`，`:409`） | 把服务端下发的「定时删除任务」表 `args[1]` 里**被保护**的 mid 剔除，重写 `args[1]`（全剔光则置 null），并把剔除的 mid 从 `enc_tasks_v4` 删掉、写记录 |
| 3 | `deleteMessagesByPush(long dialogId, ArrayList ids, long channelId)` | before（`C1004`，`:410-417`） | `setResult(null)` **整段跳过**（这类删除来自推送/静默删除），随后按原逻辑在本机把消息标记为「已撤回」而不是移除 |
| 4 | `processUpdateArray(ArrayList updates, ArrayList users, ArrayList chats, boolean fromCache, int date)` | before（`C1007`，`:654-722`，`super(20000)` = 高优先级） | 遍历 `args[0]`，把 **3 类更新对象 `it.remove()`** 掉：`TL_updateDeleteMessages`、`TL_updateDeleteChannelMessages`、`TL_updateChannelAvailableMessages`；剩下的交给原方法 |

第 4 条的三类对象在参考实现里是三个薄包装类，字段名就是证据：

- `AUX/defpackage/pf.java` → 只有 `messages` 字段 = `TLRPC$TL_updateDeleteMessages`（无 peer，归到 dialogId=0）
- `AUX/defpackage/of.java` → `channel_id` + `messages` = `TLRPC$TL_updateDeleteChannelMessages`（`dialogId = -channel_id`）
- `AUX/defpackage/nf.java` → `channel_id` + `available_min_id` = `TLRPC$TL_updateChannelAvailableMessages`（频道「清空到某条」）

**没有拦** `TL_updateDeleteScheduledMessages`（定时消息撤回）——这是参考实现的覆盖缺口，13.4.4 里对应 `MessagesController.java:17001`。

#### 2.8.2 本地怎么保留被删消息 / 记录存在哪里

**消息体来源（只读 Telegram 的库）**：`AUX/defpackage/C1314.java`

- `m2739`：`SELECT mid, uid, date, data FROM unread_push_messages WHERE mid IN(…) AND uid = ?`（`:243`，推送暂存但还没入库的消息）
- `m2737`：`SELECT mid, uid, date, data, replies_data, is_channel, group_id FROM messages_v2 WHERE mid IN(…) AND uid = ?`（`:85`，普通已入库消息）
- 两个查询把 `data` blob 反序列化成 `TLRPC.Message`（`m2738` 里用 `new TLRPC.Message` + `byteBufferValue`，`:117-131`），再走规则引擎 `m2740`（`:252-331`）分组：**受保护组**与**放行组**。

**受保护组怎么处理**（`C0999.C1000.RunnableC1001`、`C1003`、`C1007` 里三处同构）：

```java
// AUX/defpackage/C0999.java:82-85（以及 :190-193、:99-101）
DELETE FROM enc_tasks_v4 WHERE mid IN(<mids>) AND uid = <dialogId> AND media = 0   // 取消本地删除任务
C1011.m2400(account, dialogId, mids)      // 写 block_recall_messages
C1011.m2399(account, LongSparseArray)     // 同上，批量
```

**放行组怎么处理**：仍然调原生删除，参数与原 `checkDeletingTask` 完全一致（`C0999.java:48` 对应 `MessagesController.java:6347`）：

```java
deleteMessages(mids, null, null, dialogId, 0, true, 0, !mids.isEmpty() && mids.get(0) > 0)
```

**记录到底存在哪**（这是「防撤回记录」页面的数据源）：

- TAuxiliary 自建 SQLite 文件 `helper.db`（`AUX/defpackage/sh.java:10`），位于模块自己的数据目录（`gi.m1022()`，`:29`），**不是** Telegram 的 `cache4.db`。
- 表 1：`block_recall_messages(uid, mid, date)`（`AUX/defpackage/C1011.java:8` `"block_recall_messages"`；插入在 `:46`、`:79`）——「哪条消息被拦了」。
- 表 2：`deleted_messages(mid, uid, date, data, replies_data, thread_reply_id, is_channel, reply_to_message_id, group_id)`（`AUX/defpackage/C1314.java:42`、`:77-80`）——消息体存档，用于重新渲染/编辑记录。
- Telegram 侧只被**读**（`messages_v2` / `unread_push_messages`）和**删任务**（`enc_tasks_v4`），消息本身不会插回 Telegram 的表。

**UI 侧怎么显示**：不复活消息对象，而是给 `MessageObject` 打 `localType` 标记位——`C1011.m2396`（`:104-148`）：

```java
如果 block_recall_messages 里有 (uid, mid) → localType |= 16，return true
否则                                     → localType |= 32，return false
```

再由注入的 UI 类消费这个标记：`AUX/defpackage/C1100.java:32`（命中时改 `ChatMessageCell` 的 alpha）、`AUX/defpackage/C1317.java:15`（`setAlpha(0.65f)`），配字符串「已撤回的消息」（`AUX/…/strings.xml:664 RecalledMessage`）。另外 `g2.m1008` 会调 `NotificationsController.removeDeletedMessagesFromNotifications(...)`（`AUX/defpackage/g2.java:15`）清掉通知里的这些消息。

#### 2.8.3 需要哪些额外 UI（这是工作量大头）

`AUX/…/TAuxiliary_res/res/values/strings.xml` 里能直接看出参考实现的完整子体系：

```
:79  BlockRecallMessage（防撤回消息）
:82  BlockRecallMessageLocal（防撤回消息（本地））
:83  BlockRecallMessageRule（防撤回消息（规则））
:84  BlockRecallMessageRuleSettings（防撤回消息规则设置）
:85  BlockRecallMessageSettings（防撤回消息设置）
:86  BlockRecallMessageWhitelistDescription（防撤回消息不会对此对话生效）
:23/:26/:28/:29 允许机器人撤回 / 允许撤回消息 / 允许「自动回复」撤回 / 允许「收藏夹」撤回
:225/:239/:248 删除防撤回记录（单对话 / 分页 / 批量）
:457 HelperDeleteBlockRecallMessage（删除防撤回消息）
:664 RecalledMessage（已撤回的消息）
```

而 Tele-Fuck 目前**没有设置界面**（`MainActivity` 只是说明页，见简报 §4）→ 这一整块 UI 全要新建。

#### 2.8.4 Telegram 13.4.4 锚点核对

```java
// MessagesController.java
:345   private int currentDeletingTaskTime;
:346   private LongSparseArray<ArrayList<Integer>> currentDeletingTaskMids;
:6332  private boolean checkDeletingTask(boolean runnable) {          // 签名一致 ✓
:6335      if ((currentDeletingTaskMids != null || currentDeletingTaskMediaMids != null) && (runnable || …)) {
:6341      LongSparseArray<ArrayList<Integer>> task = currentDeletingTaskMids != null ? currentDeletingTaskMids.clone() : null;
:6347          deleteMessages(mids, null, null, task.keyAt(a), 0, true, 0, !mids.isEmpty() && mids.get(0) > 0);
:6381  public void processLoadedDeleteTask(int taskTime, LongSparseArray<ArrayList<Integer>> task,
                                            LongSparseArray<ArrayList<Integer>> taskMedia) {   // 3 参一致 ✓
:6394      if (!checkDeletingTask(false)) { … postRunnable(currentDeleteTaskRunnable, …) }
:15716 protected void deleteMessagesByPush(long dialogId, ArrayList<Integer> ids, long channelId) {   // 一致 ✓
:16554 public boolean processUpdateArray(ArrayList<TLRPC.Update> updates, ArrayList<TLRPC.User> usersArr,
                                           ArrayList<TLRPC.Chat> chatsArr, boolean fromGetDifference, int date) {  // 一致 ✓
:16975     } else if (baseUpdate instanceof TL_update.TL_updateDeleteMessages) {
:17001     } else if (baseUpdate instanceof TL_update.TL_updateDeleteScheduledMessages) {   // 参考实现未拦
:17502     } else if (baseUpdate instanceof TL_update.TL_updateDeleteChannelMessages) {
:17510         long dialogId = -update.channel_id;
:17707     } else if (baseUpdate instanceof TL_update.TL_updateChannelAvailableMessages) {
```

被参考实现用到的 Telegram 表在 13.4.4 都在（`MessagesStorage.java`）：

```java
:562  CREATE TABLE messages_v2(mid INTEGER, uid INTEGER, …, data BLOB, …)
:611  CREATE TABLE enc_tasks_v4(mid INTEGER, uid INTEGER, date INTEGER, media INTEGER, PRIMARY KEY(mid, uid, media))
:688  CREATE TABLE unread_push_messages(uid INTEGER, mid INTEGER, …, data BLOB, …, PRIMARY KEY(uid, mid))
:6626 DELETE FROM enc_tasks_v4 WHERE mid IN(%s) AND uid = %d AND media = 0      // 与参考实现的 SQL 完全一致
:6637 SELECT mid, date, media, uid FROM enc_tasks_v4 WHERE date = (SELECT min(date) FROM enc_tasks_v4)   // getNewTask
```

**13.4.4 的差异/风险点**：

1. 13.4.4 多了 `currentDeletingTaskMediaMids`（`:6335`、`:6350-6367`，一次性媒体消息的删除任务）——参考实现（13.4.1.4）没处理；`processLoadedDeleteTask` 的 `taskMedia` 参数如果被整体丢弃，可能影响「一次性查看」消息的清理。
2. `checkDeletingTask` 是 **private 且高频**（`setDeletingTaskTime` 里会调，`:8584`），before 钩子里做 DB 查询/克隆要放到 storage 队列，别在调用线程上跑。
3. 每个账号一个 `MessagesController` 实例，钩子里必须从 `thisObject` 取 `currentAccount` 字段做多账号隔离（参考实现用 `wa.m2035(thisObject)`）。
4. 参考实现在 `processUpdateArray` 里 `it.remove()` 掉带 pts 的更新，等于**跳过 pts 校验**；后续其它 update 的 pts 可能对不上，触发 `getDifference` 重新拉取。参考实现没看到 pts 补偿逻辑，这是该功能最需要实测的地方。

#### 2.8.5 服务器可见影响

- **没有任何上行请求**：四个钩子都在收包/本地删除路径上，参考实现不修改任何 `TL_*` 请求对象，也不发「防止删除」给服务器。
- 服务器与其它设备仍认为消息已删除/已撤回：别人手机上照常消失，本机（装了模块）保留；重新登录、清数据、换设备后**无法恢复**（记录只在 `helper.db`）。
- 本机副作用：Telegram 的 `enc_tasks_v4` 任务被删、`unread_push_messages` 里对应 push 消息被清、通知被清（`NotificationsController.removeDeletedMessagesFromNotifications`）；`currentDeletingTaskMids` 被置空后必须自己补删放行组，否则 Telegram 的定时删除链会丢任务。
- 因此风险等级是本组最高：**不改协议、只改本地状态**，但会与 pts 序列、删除任务生命周期长期「不一致」，出问题表现为「消息列表错位 / 反复拉取 / 定时消息不消失」。

#### 2.8.6 工作量拆解（移植到 libxposed）

| 阶段 | 内容 | 估算 |
|---|---|---|
| A. 核心拦截（可先做） | 4 个 `MessagesController` 钩子 + 用反射操作 `LongSparseArray`（libxposed 下没有 `XposedHelpers`，需自己写 `clone/size/keyAt/valueAt` 或直接用 `androidx.collection.LongSparseArray` 反射）+ 把 `args[1]` 写回 `LongSparseArray` | ~350–450 行 |
| B. 本地存储 | 自建 SQLite（建议直接用 `SQLiteOpenHelper`，不要学参考实现去反射 Telegram 的 DB）+ `block_recall_messages` / `deleted_messages` 两张表 + 从 `messages_v2`/`unread_push_messages` 读消息体（这两张表必须走 Telegram 的 `getDatabase()`，属于交叉访问） | ~200–300 行 |
| C. 规则引擎 | 白名单/黑名单、允许机器人/收藏夹/自动回复撤回、频道 vs 私聊、2 个模式（本地/规则） | ~150–250 行 |
| D. UI 标记 | `localType` 标记位 + 钩 `ChatMessageCell`（或消息列表 adapter）渲染「已撤回的消息」占位 | ~100–200 行 |
| E. 记录页 UI | 设置页 + 记录列表 + 删除记录对话框（参考实现有 6 个相关字符串） | ~250–400 行 |
| **合计** | | **约 1050–1600 行**，且 A/B 需要真机反复验证 |

#### 2.8.7 结论

**🟡 可做，有成本（本组最重、建议单独排期）。** 四个锚点在 13.4.4 全部存在且签名一致，说明可行性没有问题；成本全在「自建存储 + 规则 + UI」以及 pts/删除任务一致性验证。建议**先只做 A 阶段**（拦 `processUpdateArray` 三类更新 + `deleteMessagesByPush` + `processLoadedDeleteTask` 改写 + `checkDeletingTask` 置空），用日志验证「消息不消失、无 pts 死循环」后，再补 B–E。若只求「能防撤回、不做记录页」，可先砍掉 D/E，成本降到 ~600 行。

---

## 3. 本组小结

### 3.1 可以立刻做（✅，且都是几十行）

| 功能 | 前置条件 | 备注 |
|---|---|---|
| 1 禁止分享我的手机号码 | 无 | before 钩子置 `checkShare=false` 即可 |
| 3 禁止双击表情回应 | 无 | 两个 `selectReaction` 签名与参考实现一致 |
| 5 隐藏代理赞助商 | 无 | 三锚点齐，只动本地字段/列表 |
| 7 最近贴纸数量 | 需要 1 个偏好项（数量） | 必须处理 `updateConfig` 覆盖 |

这 4 项都不需要新界面、不改协议，可以作为「消息与隐私」第一批落地；合计约 170–220 行。

### 3.2 要先补基础设施，或需要额外适配（🟡）

| 功能 | 卡点 | 额外成本 |
|---|---|---|
| 2 禁止 Telegram 检查更新 | 13.4.4 `MainTabsActivity.updateLayout` 字段类型变化 | 换成 `updateLayoutWrapper`；另外 release 构建收益有限 |
| 4 同时删除对方消息 | 参考实现的「全局监听 + 本地化文本 `%` + `f$0`」三件套在 13.4.4/中文环境下不可靠 | 改挂 `AlertDialog$Builder#setView`；文本比较不要用 `indexOf('%')` |
| 6 禁止跳转到下一个频道 | `ChatActivity$N` 匿名类编号随版本变 | 运行时枚举 `getDeclaredClasses()`；建议用「`pullingDownOffset` 归零」的轻量方案 |
| 8 防撤回消息 | 4 Hook 之外还要自建 DB + 规则 + UI | 见 2.8.6，约 1050–1600 行 |

### 3.3 建议放弃 / 延后

- **不建议放弃任何一项**：8 项在 13.4.4 都有可用锚点，没有 ❌。
- **建议延后**：防撤回（第 8 项）单独排期。如果目标是「先给用户看到效果」，把 A 阶段（拦截）先做、记录页后补，是性价比较高的拆法。
- **建议放弃的实现方式**（不是功能）：
  - 不要照搬「全局 `View#setOnClickListener` + 本地化文本前缀」来识别第 4 项的复选框；
  - 不要照搬「固定 `ChatActivity$24`」来挂钩第 6 项；
  - 不要把 `maxRecentStickersCount` 真的设成 `Integer.MAX_VALUE`；
  - 不要照搬参考实现「反射 Telegram 的 `messages_v2`/`unread_push_messages`」以外的 DB 方案（自建表更稳），但那两个查询确实免不了。

### 3.4 一次性基础设施（本组共用的隐形成本）

Tele-Fuck 目前没有设置 UI，也没有偏好存储（`TeleFuckModule` 里 `installed` 守卫只装一次、`MainActivity` 只是说明页）。本组 8 项里：

- 第 1/3/5 项可以「装了就生效」，不需要开关；
- 第 2/4/6/7/8 项**需要开关**（第 7/8 还需要额外的数值/白名单配置）。

所以至少要搭一套「XSharedPreferences 读开关 + 简易设置页」的地基（约 150–250 行 + 一个 Activity/Compose 页面），这是全组（也是其它 4 组）共同的成本，建议按组统一排一次。

---

## 附：本组核对过的源码位置一览

| 事项 | Telegram 13.4.4 位置 |
|---|---|
| 联系人页复选框 / `checkShare` | `ContactAddActivity.java:528/531/549/213/632` |
| 更新检查入口 | `LaunchActivity.java:6137`（`Browser.Progress` 见 `Browser.java:242`） |
| 更新状态字段 / 判定 | `SharedConfig.java:331/332/511/776/791` |
| 更新条容器 | `MainTabsActivity.java:149/151/298/1037`，`UpdateLayoutWrapper.java:22/35`，`IUpdateLayout.java:9` |
| 双击表情 | `ChatActivity.java:34460`、`MessageObject.java:12759`、双击调用点 `ChatActivity.java:2029/2042` |
| 删除确认框复选框 | `AlertsCreator.java:7670`（方法）、`8030-8051`、`8095`；`CheckBoxCell.java:72/504` |
| 代理赞助促销 | `MessagesController.java:379-382/1601/8923/20747/20839` |
| 下拉跳下个频道 | `ChatActivity.java:6665/6804/6836/6862/6869`、跳转判定 `:5267-5319`、字段 `:1186/1210/1211/2598/48183` |
| 最近贴纸 | `MessagesController.java:513/1634/3547/3558`；`MediaDataController.java:253/915-925/1024/2099` |
| 防撤回：删除任务 | `MessagesController.java:345/346/6332-6379/6381-6405/8584` |
| 防撤回：推送删除 | `MessagesController.java:15716-15747` |
| 防撤回：更新处理 | `MessagesController.java:16554/16975/17001/17502/17707` |
| 防撤回：Telegram 表结构 | `MessagesStorage.java:562/611/688/6626/6637` |
| 防撤回：消息删除入口 | `MessagesController.java:7362/7366/7374` |

参考实现（TAuxiliary 13.4.1.4）关键类：`C1386`（分享号码）、`C1471`+`C1945:297`（检查更新）、`C1409`（双击表情）、`C1301`+`C1108`（删除复选框）、`C1781`（代理赞助）、`C1413`（跳频道）、`C1271`（最近贴纸）、`C0999`+`C1011`+`C1314`+`sh`（防撤回），以及 `b1`（钩子基类语义）、`g1`（Hook/反射工具）、`w1`（NotificationCenter 包装）、`C1119.f4598`（`androidx.collection.LongSparseArray`）。
