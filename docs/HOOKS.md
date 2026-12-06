# Tele-Fuck Hook 明细

> **历史文档（2026-12-06 之前）**：本文只描述最初那 8 个「本地会员」Hook。
> 模块现在有 41 项功能、95 个锚点，完整清单见 [`FEATURES.md`](FEATURES.md)，
> 版本范围见 [`VERSION-SUPPORT.md`](VERSION-SUPPORT.md)。
> 本文保留下来是因为会员那 12 条锚点的设计原因（双保险、内联风险、字段强制路径）仍然成立。

本文记录每个 Hook 的目标、源码位置、拦截逻辑与设计原因。源码路径均相对于上游 Telegram
源码目录 `telegram/Telegram-ZZPBY/TMessagesProj/src/main/java/`（Telegram 13.4.4 / 7407；
这里只引用源码作对照，不涉及工具调用或工具共享）。

## 0. 支持的 Telegram 版本

| 项目 | 值 |
|---|---|
| 支持范围 | **10.12.0 – 13.4.4**（无混淆构建） |
| 模块版本 | 13.4.4-1 (7407901)，`versionName` = 支持的最高 Telegram 版本 `-` 修订号 |
| 下限依据 | `MessagesController#isSponsoredDisabled()` 从 10.12.0 起才存在 |
| 上限依据 | 当前验证与构建目标为 13.4.4；更高版本未验证，会尝试并记录 warning |

已核对版本（8 个 Hook 目标 + 字段全部存在）：
10.12.0、10.13.1、10.14.2、10.14.3、10.14.5、11.0.0、12.0.0、12.2.0、12.6.0、
12.8.0、12.10.0、13.0.0、13.2.0、13.4.4。

不支持：9.7.0 / 10.0.1 / 10.2.0（缺 `premiumFeaturesBlocked`、`isSponsoredDisabled`）、
10.6.1 / 10.10.0（缺 `isSponsoredDisabled`）、R8 混淆构建、13.4.4 以上未验证版本。

运行时：首次 `isPremium()` 调用会读取 `BuildVars.BUILD_VERSION_STRING`，
在 Xposed 日志输出 `Telegram <版本> is supported (10.12.0 - 13.4.4)` 或对应 warning。

## 1. 设计前提

Telegram 的 Premium 客户端判断集中且一致：

- `org.telegram.messenger.UserConfig#isPremium()`：
  ```java
  public boolean isPremium() {          // UserConfig.java:575
      TLRPC.User user = currentUser;
      if (user == null) return false;
      return user.premium;
  }
  ```
- 其它地方大量直接读 `user.premium` 字段，或者通过
  `getUserConfig().getCurrentUser().premium`、`MessagesController#isPremiumUser(user)`。

只 Hook `isPremium()` 存在内联风险（ART 可能把方法体内联进调用方，入口 Hook 不再触发）。
所以模块采用「**方法 Hook + 字段强制**」双保险：把当前账号 `TLRPC.User` 实例的
`premium` 字段在所有写入路径上改成 true，内联代码读到的字段也是 true。

## 2. 字段强制覆盖的写入路径

| 时机 | 调用链 | Hook |
|---|---|---|
| 首次登录、切换账号 | `LoginActivity` → `UserConfig#setCurrentUser(User)`（`LoginActivity.java:1691/4979`） | `tf.setCurrentUser` |
| 服务器下发自己的 User | `MessagesController#putUser(User,boolean[,boolean])`（`MessagesController.java:4728/4732`） | `tf.putUser` / `tf.putUserForce` |
| 启动时从 SharedPreferences 恢复 | `UserConfig#loadConfig` → `checkPremiumSelf(null, currentUser)`（`UserConfig.java:371/376`） | `tf.checkPremiumSelf` |
| 任意读取当前用户对象 | `UserConfig#getCurrentUser()`（`UserConfig.java:256`） | `tf.getCurrentUser` |
| 任意读取当前用户（方法） | `UserConfig#isPremium()`（`UserConfig.java:575`） | `tf.isPremium` |

`currentUser` 字段的赋值点只有三处（`UserConfig.java:265` 的 `setCurrentUser`、
`:371` 的 `loadConfig`、`:467` 的登出置空），前两处都被覆盖。

## 3. Hook 逐条说明

### 3.1 `tf.isPremium`

- 目标：`UserConfig#isPremium()Z`
- 逻辑：`return true`
- 说明：登录前 `currentUser == null` 时也返回 true；此时还没有任何 Premium 相关界面，
  影响可忽略。登录后与字段强制的结果一致。

### 3.2 `tf.getCurrentUser`

- 目标：`UserConfig#getCurrentUser()Lorg/telegram/tgnet/TLRPC$User;`
- 逻辑：`chain.proceed()` 后若返回值非空，把 `premium` 字段置 true 再返回。
- 说明：覆盖 `ConnectionsManager`（`ConnectionsManager.java:274`）等直接读
  `getCurrentUser().premium` 的位置，也让本地缓存/序列化时带上会员状态。

### 3.3 `tf.setCurrentUser`

- 目标：`UserConfig#setCurrentUser(Lorg/telegram/tgnet/TLRPC$User;)V`
- 逻辑：先把入参 User 的 `premium` 置 true，再 `proceed()`。
- 说明：`setCurrentUser` 内部会调用私有方法 `checkPremiumSelf(old,new)`；先改字段能让它
  走进「新用户是会员」的分支，触发 `MessagesController#updatePremium(true)` 与
  `currentUserPremiumStatusChanged` 通知，Premium 界面才会即时刷新。

### 3.4 `tf.checkPremiumSelf`

- 目标：`UserConfig#checkPremiumSelf(TLRPC$User, TLRPC$User)V`（私有）
- 逻辑：把第二个参数（新用户）的 `premium` 置 true，再 `proceed()`。
- 说明：专门覆盖 `loadConfig()` 的本地恢复路径（此时不经过 `setCurrentUser`），
  以及任何直接调用 `checkPremiumSelf` 的路径。

### 3.5 `tf.premiumFeaturesBlocked`

- 目标：`MessagesController#premiumFeaturesBlocked()Z`（`MessagesController.java:584`）
- 原逻辑：`config.premiumLocked.get() && !getUserConfig().isPremium()`
- 逻辑：`return false`
- 说明：Premium 在部分地区被锁定（`premiumLocked`）时，客户端会隐藏 Premium 入口。
  强制 false 后再配合 `isPremium()=true`，界面按「已订阅 + 可用」渲染。

### 3.6 `tf.isSponsoredDisabled`

- 目标：`MessagesController#isSponsoredDisabled()Z`（`MessagesController.java:22658`）
- 原逻辑：读自己的 `UserFull.sponsored_enabled`
- 逻辑：`return true`
- 说明：Premium 权益之一是关闭频道赞助消息。调用点（`ChatActivity.java:26284`、
  `DialogsSearchAdapter.java:1135`、`VideoAds.java:199`）都同时要求 `isPremium()`，
  因此不会影响非会员语义。

### 3.7 `tf.putUser` / `tf.putUserForce`

- 目标：`MessagesController#putUser(TLRPC$User, Z)Z` 与
  `putUser(TLRPC$User, Z, Z)Z`（`MessagesController.java:4728/4732`）
- 逻辑：放行前检查第一个参数（User）：
  - `user.self == true` → 置 `premium=true`；
  - 否则若 `user.id == UserConfig.getInstance(currentAccount).clientUserId` → 置 `premium=true`；
  - 其它用户不动。
- 说明：`putUser` 是所有用户对象进入 `MessagesController.users` 缓存的入口
  （`putUsers` 逐条调用），也是服务器刷新自己的 User 时唯一必经之路。
  `self` 标记由服务器下发，登录早期 `clientUserId` 仍为 0 时也能正确识别自己。

## 4. 为什么能影响 UI

- 头像/昵称星标：`ChatMessageCell`、`ProfileSearchCell`、`DialogCell` 等用
  `MessagesController#isPremiumUser(user)`，其实现是 `user.premium`；
- 个人资料：`ProfileActivity` 用 `getMessagesController().isPremiumUser(user)` 决定星标；
- Premium 设置页：`PremiumPreviewFragment` 用 `getUserConfig().isPremium()` 显示「已订阅」；
- 贴纸/表情/动态表情/主题/颜色/图标：各自 `isPremium()` 或 `premiumFeaturesBlocked()` 判断；
- 文件夹、置顶、账号上限等：`UserConfig#getMaxAccountCount()` 等派生方法。

因为这些对象都来自 `users` 缓存或 `UserConfig.currentUser`，字段一旦被强制，
所有下游判断自然为 true。

## 5. 失败与降级

- 每条 Hook 独立 `try/catch`，安装失败只记录日志，不影响其它 Hook；
- 目标类缺失（混淆包）时整体跳过，日志写 `Telegram classes not usable in this build`；
- `putUser` 中单个 User 处理异常被吞掉，不影响 Telegram 正常收发消息；
- 所有 Hook 使用 `ExceptionMode.PROTECTIVE`，异常不会传播给 Telegram。
