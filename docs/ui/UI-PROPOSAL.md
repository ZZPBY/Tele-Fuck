# Tele-Fuck UI 设计方案（2026-12）

> 范围：插件自己的 App（`MainActivity` / `ChangelogActivity`）+ Telegram 设置里的「Tele-Fuck」面板（`SettingsScreen`）
> 状态：**方案 A 已实现（13.4.4-2，本地构建，未推送）**；B/C/D 仍为可选的后续皮肤
> 2026-12-12 调整：批量操作（全部开启 / 全部关闭）与「查看日志」移到搜索框上方；导出日志改为进程内实时日志页；分组默认全部收起，展开后直接显示全部功能。下方样式稿里的旧布局以本节为准。
> 载体：4 套风格方向 × 3 张界面（插件 App、Telegram 设置浅色、Telegram 设置深色）

---

## 0. 结论

**默认推荐 A「原生 · Telegram」**：它和宿主最像、亮暗/换主题都不违和、只用 Android 框架控件就能做出来，落地风险最低，适合作为正式默认方案。

另外三套不是陪跑，分别解决不同的“更好看”：

| 如果你想要 | 选 |
|---|---|
| 像 Telegram 自带功能，稳、耐看、随时能上线 | **A 原生 · Telegram** |
| 明显“设计过”的安卓 2026 主流感，年轻、有颜色 | **B 材质 · M3 Expressive** |
| 最精致、最高级、愿意为质感多花实现成本 | **C 玻璃 · Liquid Glass** |
| 一眼认出是“增强模块”，夜间、极客、有个性 | **D 暗夜 · Neon Terminal** |

也可以混搭：**A 的信息架构 + C 的 App 页玻璃质感**，或 **A 作为默认 + D 作为可选夜间皮肤**。混搭的代价是维护两套 token 和两套组件状态，工作量约等于 1.5 套方案。

---

## 1. 现状与目标

### 1.1 重做前的界面（13.4.4-1）

- **Telegram 设置面板**：全屏 `Dialog`，一个白色大圆角卡片，里面是 5 个默认折叠的分组、原生 `Switch`、顶部三个文字按钮（全部开启 / 全部关闭 / 导出日志）。41 个开关没有搜索、没有总览、没有分组进度；开关样式跟随系统而不是 Telegram；深色主题下只换了背景色，卡片和文字对比度不够。
- **插件 App**：灰色背景 + 白色卡片堆叠：状态卡、简介、使用步骤、日志、作用域、说明；右上角进更新日志。信息齐全，但层级平、缺少品牌感。
- **更新日志页**：一个白卡片里放整段纯文本。

### 1.2 这次要解决的问题

1. **一眼看到状态**：现在打开面板不知道开了几项、哪组用得多。
2. **41 项的可发现性**：分组折叠是好的，但没有搜索、没有“已开启”筛选。
3. **设置页要像 Telegram 的一部分**：A 直接使用宿主主题色；B/C/D 至少保证在亮暗两套主题下都可读。
4. **插件 App 要像一个产品**：有品牌、有状态、有下一步动作，而不是五张说明卡。
5. **不牺牲稳定性**：UI 不引入 AndroidX / Material / 新依赖，不碰 Hook 安装路径。

### 1.3 硬约束（来自项目）

- 不用 Gradle，构建仍走 `build.ps1`；编译期只有 `android.jar` 和 `libxposed`，**UI 不能用 Material Components / Compose**。
- 插件代码不能 `import org.telegram.*`；主题色靠反射 `org.telegram.ui.ActionBar.Theme.getColor(int)` 读取。
- `minSdk 26`、`targetSdk 36`；API 31+ 才有 `RenderEffect`，真模糊不能当作所有设备的前提。
- 41 个可见开关默认全关；2 个二维码能力隐藏且默认开；**不改默认值、不改 Hook 逻辑**。
- 设置面板跑在 Telegram 进程内，崩溃代价很高；自定义 View 必须判空、少用宿主类、动画要能降级。

### 1.4 非目标

- 不改任何功能行为、不新增 Hook 锚点、不新增权限。
- 不做联网、不做账号体系、不做插件内功能开关（功能开关仍在 Telegram 设置里）。
- 不引入自定义字体文件（保持 APK 体积；使用系统 `sans-serif` / `sans-serif-medium`）。

---

## 2. 四套方案

### 方案 A · 原生 · Telegram（01）

![方案 A · 原生 Telegram](mockups/concept-a-native.png)

**关键词**：原生感 / 主题跟随 / 卡片分组 / 低风险

**设计语言**：把 Telegram 自己的蓝、灰、圆角和列表节奏拿过来，只做“更清楚的层级”。顶部是一张带进度环的蓝色摘要卡；分组是白色圆角卡，标题前有彩色图标；行内是 13sp 标题 + 9.5sp 说明 + Telegram 比例开关；底部是浅色批量操作条。

**为什么适合宿主**：A 的色值全部可以映射到 Telegram 主题 key（见 §6.4）。换主题、换深色、换第三方主题时，卡片、文字、分割线、开关都跟着走，用户不会觉得“这是外挂画的一页”。

**信息架构**：摘要 → 搜索/筛选 → 5 个分组卡（每组带 `8 项 · 3 项已开启`）→ 底部操作条。展开一组时只显示 4 行 + “展开其余 4 项”，把 41 项切成可消化的块。

**代价**：第一眼最“稳”，但个性最弱；如果用户期待“插件就应该很酷”，A 可能不够。

| 大图 | |
|---|---|
| [插件 App](mockups/screens/a-app.png) | [Telegram 设置 · 浅色](mockups/screens/a-settings-light.png) · [深色](mockups/screens/a-settings-dark.png) |

---

### 方案 B · 材质 · M3 Expressive（02）

![方案 B · Material 3 Expressive](mockups/concept-b-expressive.png)

**关键词**：大圆角 / 色调面 / 胶囊控件 / 弹簧动效

**设计语言**：Material 3 Expressive（2025 年发布、2026 年 11 月 Compose API 稳定）是现在安卓最有代表性的“主流表情”：更大的圆角、色调化 surface、胶囊按钮、带勾选图标的开关、重一些的标题字。B 把这些语言搬进面板，同时在 App 里加了 M3 底部导航。

**细节**：
- 26–30dp 卡片圆角、52×32 开关、50dp 搜索胶囊、筛选胶囊。
- 摘要卡用 `primary-container → secondary-container` 的柔和渐变，数字用 38sp 的 display 字号。
- 分组图标是 14dp 圆角的 tonal 方块，五组分别用蓝/绿/橙/紫/粉的色调容器。
- App 底部 3 个 tab（概览 / 功能 / 日志），选中态是 58×29 的胶囊指示器。

**代价**：和 Telegram 原界面的反差最大；自绘组件最多（开关勾、指示器、胶囊），需要更多动画/状态代码。做得好是“很现代”，做不好会像“另一套 App 套在 Telegram 里”。

| 大图 | |
|---|---|
| [插件 App](mockups/screens/b-app.png) | [Telegram 设置 · 浅色](mockups/screens/b-settings-light.png) · [深色](mockups/screens/b-settings-dark.png) |

---

### 方案 C · 玻璃 · Liquid Glass（03）

![方案 C · Liquid Glass](mockups/concept-c-glass.png)

**关键词**：毛玻璃 / 渐变光 / 悬浮层 / 景深

**设计语言**：iOS 26 的 Liquid Glass：半透明玻璃卡片浮在渐变光晕上，细白描边 + 高光 + 柔和投影；顶部是悬浮玻璃导航，底部是悬浮玻璃操作条；开关选中时是蓝紫渐变。Telegram 自己在近几个版本也引入了 `key_glass_*` 主题 key（主 tab / 顶部面板的玻璃材质），所以方向并不“外来”。

**细节**：
- 背景是三层 radial-gradient mesh（浅色：蓝/紫/薄荷；深色：深蓝/紫/青），玻璃卡 `rgba(255,255,255,.58)` + `backdrop-filter: blur(20px)` + 1px 白色高光边。
- 摘要卡是玻璃 + 渐变进度环；App 品牌图标是蓝紫渐变方块。
- 悬浮 dock：底部 12dp 内缩、21dp 圆角、玻璃底、渐变主按钮。

**代价**：**Telegram 里没有可靠的“真背景模糊”**。`Window.setBackgroundBlurRadius()` 只在 API 31+ 且窗口/设备支持时有效，宿主内不一定生效；`RenderEffect` 只能模糊自己的图层，不能模糊窗口后面的 Telegram 内容。所以 C 落地必须接受“半透明 + 渐变 + 高光模拟玻璃”，而不是实时毛玻璃；低端机还要把透明度调高、关掉模糊。实现成本最高，亮色/深色的对比度也要逐项校验。

| 大图 | |
|---|---|
| [插件 App](mockups/screens/c-app.png) | [Telegram 设置 · 浅色](mockups/screens/c-settings-light.png) · [深色](mockups/screens/c-settings-dark.png) |

---

### 方案 D · 暗夜 · Neon Terminal（04）

![方案 D · Neon Terminal](mockups/concept-d-neon.png)

**关键词**：AMOLED / 霓虹 / 等宽数字 / 终端

**设计语言**：纯黑底 + 薄荷霓虹 + 细网格 + 等宽数字；把设置页做成一块“终端面板”。分组有 `01–05` 编号，行内的开关是霓虹小胶囊，开启的行左侧有一道发光竖线；底部是命令条。亮色 Telegram 主题下自动切成“纸感终端”：白底、细网格、深绿强调，不牺牲可读性。

**细节**：
- `#05070A` 底 + 26px 网格 + `#00E5A0` 霓虹；卡片 14dp 圆角、1px 冷灰描边。
- 摘要卡是 `SYS.SUMMARY // ENABLED` + 36sp 等宽数字 + 10 段进度条。
- App 页是终端窗口：标题 `TELE-FUCK_`、43 大数字、三步命令、状态栏 `SYS.ONLINE`。
- 浅色版不是简单反色，而是“纸感终端”：`#F2F5F6` + `#008F6E`。

**代价**：最有个性，也最小众。亮色主题下个性过强、长时间阅读更容易累；Dark-only 的视觉如果强加到浅色 Telegram 上会违和，所以必须维护“纸感终端”这一套浅色 token。

| 大图 | |
|---|---|
| [插件 App](mockups/screens/d-app.png) | [Telegram 设置 · 浅色（纸感）](mockups/screens/d-settings-light.png) · [深色](mockups/screens/d-settings-dark.png) |

---

## 3. 方案对比

| 维度 | A 原生 | B M3 Expressive | C 玻璃 | D 霓虹 |
|---|---|---|---|---|
| 第一眼 | 熟悉、干净 | 年轻、鲜明 | 高级、通透 | 酷、有记忆点 |
| 与 Telegram 的融合 | ★★★★★ | ★★★☆☆ | ★★★★☆ | ★★☆☆☆ |
| 视觉强度 | ★★☆☆☆ | ★★★★★ | ★★★★★ | ★★★★★ |
| 实现成本（低→高） | 低 | 中 | 高 | 中低 |
| 亮/暗两套主题 | 跟随宿主 | 专门设计 | 专门设计 | 专门设计（纸感/暗夜） |
| 长期耐看 | ★★★★★ | ★★★★☆ | ★★★★☆ | ★★★☆☆ |
| 适合 | 默认、稳定发布 | 想明显现代化 | 想做“最精美” | 极客/夜间 |
| 最大风险 | 个性弱 | 与宿主反差大 | 真模糊不可用 | 亮色主题违和 |

---

## 4. 共用信息架构（四套方案共享）

无论选哪套，下面这些 UX 改进建议一起做——它们不依赖风格，收益最大：

### 4.1 Telegram 设置面板

```
┌──────────────────────────────┐
│ ←        Tele-Fuck        ⋯  │  顶栏：返回 / 标题 / 更多
├──────────────────────────────┤
│ TELE-FUCK · 13.4.4-1         │
│ 12 / 41 项已开启       ◔29%  │  摘要：总数、已开、支持范围
│ 支持 Telegram 13.2.1–13.4.4  │
├──────────────────────────────┤
│ 🔍 搜索 41 项功能      ✓已开启 │  搜索 + 已开启筛选
├──────────────────────────────┤
│ [icon] 解锁与媒体        ⌃    │  分组头：名称 + 8 项/3 开启
│        8 项 · 3 项已开启       │
│ 本地会员             [on]     │
│ 禁用安全窗口         [on]     │
│ 解除复制和保存限制   [on]     │
│ 显示私密媒体按钮     [off]    │
│        展开其余 4 项 ›         │
├──────────────────────────────┤
│ [icon] 消息与隐私        ⌄    │
│ [icon] 时间与资料        ⌄    │
│ [icon] 界面              ⌄    │
│ [icon] 发送与输入        ⌄    │
├──────────────────────────────┤
│ ✓ 全部开启   ✕ 全部关闭  ⇩ 日志 │  底部批量操作
└──────────────────────────────┘
```

**新增/改进点**：

1. **总览摘要**：`已开启 N / 41` + 进度环 + 宿主支持范围。用户打开就知道状态。
2. **搜索**：按标题 + summary 过滤；无结果时给一句“没有匹配的功能，试试‘撤回’或‘秒’”。实现上不需要 RecyclerView，41 行预建后切 visibility 即可。
3. **“已开启”筛选**：一键只看开着的项，方便排查“我到底开了什么”。
4. **分组进度**：每组标题右侧/副标题显示 `8 项 · 3 项已开启`；折叠时也保留进度。
5. **批量操作**：全部开启 / 全部关闭要**二次确认**（41 项全开不是小事）；导出日志保留。
6. **版本门槛**：`feature.versionOk() == false` 的行显示为 disabled，并在副标题后加“需要 Telegram ≥ x.y”；不静默隐藏，避免用户以为功能丢了。
7. **入口行（2026-12-19 更新）**：Telegram 设置里的 `Tele-Fuck` 行改为复用宿主 `SettingsActivity.SettingCell.Factory`，和原生选项一样显示「模块 App 图标 + 名称 + 一句简介」，并固定在资料卡后的第一位；不再使用 `TextSettingsCell` 与右侧开启计数。
8. **隐藏项说明**：二维码两项默认开启但不在面板显示；可在 App 的“兼容性/说明”里提一句，不需要在设置页加行。

### 4.2 插件 App

```
┌──────────────────────────────┐
│ LSPOSED MODULE · 13.4.4-1  GH│
│ Tele-Fuck                    │  品牌头
│ Telegram 增强模块 · 43 项功能 │
├──────────────────────────────┤
│ ● 模块已生效    LSPOSED 3/3  │
│ 43 项增强                    │  状态主卡
│ 已准备就绪                   │
│ Telegram 13.4.4 · 无混淆构建  │
│ [打开 Telegram] [使用步骤]    │
├──────────────────────────────┤
│ 日志导出   更新日志   使用步骤 │  3 个快捷入口
├──────────────────────────────┤
│ 三步启用                     │
│ ① LSPosed 启用模块…          │  步骤卡
│ ② 强制停止后重新打开…         │
│ ③ 设置 → Tele-Fuck…          │
├──────────────────────────────┤
│ 作用域 3/3 已勾选             │
│ [主版✓][华为版✓][Web 版✓]     │  作用域
├──────────────────────────────┤
│ 更新日志 13.4.4-1 …          │  最近更新
├──────────────────────────────┤
│ 兼容性 13.2.1–13.4.4         │  边界说明
│ 无混淆构建（R8 关闭）…        │
└──────────────────────────────┘
```

- 主卡用“已生效 / 43 项 / 3 个客户端已勾选”回答“装好了吗、开了什么、有没有生效”。
- 快捷入口只保留三件用户真会做的事：导出日志、看更新、看步骤。
- 兼容性卡明确写“无混淆构建、测试版/Plus/Group 不支持”，减少无效反馈。
- 更新日志页建议改成时间线：版本号胶囊 + 该版本 3–6 条改动，而不是一段长文本。

---

## 5. 设计令牌

> 下面只列实现时真正会用到的值；四套方案的完整色板见各自的 CSS（`mockups/src/`）。

### 5.1 A 方案（推荐默认）

| Token | 浅色 | 深色 |
|---|---|---|
| 页面背景 | `#EFF1F4` | `#0E1621` |
| 卡片 | `#FFFFFF` | `#17212B` |
| 主文字 | `#0F1621` | `#F1F5F9` |
| 次文字 | `#6F7986` | `#7D8E9E` |
| 强调/开关开 | `#3390EC` | `#58A9F5` |
| 成功 | `#2F9E4F` | `#7BD88F` |
| 分割线 | `rgba(15,22,33,.075)` | `rgba(255,255,255,.075)` |
| 摘要渐变 | `#48A2F6 → #2F86E6 → #2A75D4` | `#2F7FD6 → #2768B9 → #245FA9` |
| 卡片/摘要圆角 | 18 / 22dp | 同左 |
| 开关 | 46×27dp | 同左 |
| 行高 | ≥ 55dp | 同左 |

### 5.2 其他方案一句话令牌

| | B | C | D |
|---|---|---|---|
| 主色 | `#4C6FFF` / 暗 `#B9C6FF` | `#5B8CFF → #8B5CF6` | `#00E5A0` / 亮 `#008F6E` |
| 背景 | `#F6F6FA` / `#101014` | mesh 渐变 / 深色 mesh | `#F2F5F6` 纸感 / `#05070A` |
| 卡片 | `#FFFFFF` / `#1B1B20` | 玻璃 `rgba(255,255,255,.58)` | `#FFFFFF` / `#0C1116` |
| 圆角 | 26 / 30dp | 24 / 28dp | 14 / 16dp |
| 开关 | 52×32dp，带勾 | 46×27dp，渐变 | 42×24dp，霓虹 |
| 字体 | 系统 sans，重标题 | 系统 sans，细字重 | 系统 sans + 等宽数字 |

### 5.3 字号 / 间距

| 用途 | 值 |
|---|---|
| App 标题 | 26–33sp（A 30 / B 33 / C 27 / D 26 等宽） |
| 摘要大数字 | 33–38sp，700–800 |
| 主卡标题 | 22–24sp |
| 分组标题 | 13.5–14sp，600 |
| 行标题 | 13–13.5sp，500 |
| 行说明 | 9.5–10sp，400，次色 |
| 分组副标题 | 9.5sp |
| Eyebrow / 标签 | 9–10sp，700，letter-spacing 1–2px |
| 卡片内边距 | 13–16dp |
| 页面左右留白 | 12–16dp |
| 最小触控 | 48dp（行 55–58dp） |

> 实现时全部用 `sp` / `dp`，行高只设 `minHeight`，文案允许换行；Android 字体用 Roboto（`sans-serif` / `sans-serif-medium`），设计稿里的 Segoe UI / 微软雅黑只是桌面预览替代。

---

## 6. 组件与实现映射

### 6.1 新增/调整的类

建议把 UI 从 `core/SettingsScreen` 拆出来，新增包 `com.tele.fuck.ui`（只依赖 Android SDK）：

| 类 | 职责 |
|---|---|
| `UiTokens` | 读 Telegram 主题 key + fallback；提供 A 方案色值；亮/暗判断 |
| `TfSettingsDialog` | 全屏 Dialog；顶栏 + 摘要 + 搜索 + 分组列表 + 底栏；替代 `SettingsScreen.show()` |
| `TfTopBar` | 返回/标题/更多（`⋯` 菜单里放导出日志、版本信息） |
| `TfSummaryCard` | `N/41` + 进度环 + 支持版本 |
| `TfSearchBar` | `EditText` + 搜索图标 + “已开启”筛选 |
| `TfGroupCard` | 分组头（图标、标题、进度、折叠箭头）+ 行容器 + “展开其余 N 项” |
| `TfFeatureRow` | 标题/说明/版本门槛 + 开关；点击整行可展开详情（可选） |
| `TfSwitch` | 自绘 46×27 开关；`AccessibilityNodeInfo` 暴露 checked/clickable；动画 `ValueAnimator` |
| `TfRingView` | 摘要进度环（`Canvas` + `Paint`，ARC 或 conic 等价实现） |
| `TfBottomBar` | 全部开启/关闭/导出；危险操作二次确认 |
| `TfIconTile` | 分组彩色图标底；VectorDrawable + tint |
| `TfAppHome` | 插件 App 的头部/主卡/快捷入口/信息卡（供 `MainActivity` 组合） |
| `TfChangelog` | 更新日志时间线（供 `ChangelogActivity`） |

`SettingsEntry`：用宿主 `SettingCell.Factory.of(...)` 生成同款「图标 + 标题 + 简介」行，插在设置列表第一位，并在 `bindView` 后把图标换成模块 App 图标；旧版 `asSettingsCell` 仅作兜底。

### 6.2 结构示意

```
Dialog(window fullscreen, transparent)
└─ FrameLayout
   └─ LinearLayout (vertical, background = theme bg, padding top = statusBar inset)
      ├─ TfTopBar (54dp)
      ├─ ScrollView (weight 1)
      │  └─ LinearLayout
      │     ├─ TfSummaryCard
      │     ├─ TfSearchBar
      │     └─ 5 × TfGroupCard
      └─ TfBottomBar (78dp, includes gesture inset)
```

- **不要**用 `RecyclerView`（无 AndroidX）；41 行 `LinearLayout` 足够。搜索时只切 `Visibility`，不重绑。
- 状态栏：Dialog `setDecorFitsSystemWindows(false)` 类似效果（API 30+ 用 `WindowInsetsController`；低版本用 `SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN` + inset），内容顶部用 `insets.getSystemWindowInsetTop()` 手动加 padding。设计稿里的状态栏是系统层，实际布局不要自己画时间/电量。
- 列表底部留 96dp，让内容可以滚到操作条上方；用 `ScrollView` 的 `clipToPadding=false` + `paddingBottom`，避免最后一行被遮。

### 6.3 开关（关键组件）

现有代码用 `android.widget.Switch`，在 Telegram 里会显得“系统自带”。建议自绘 `TfSwitch extends View`：

- `onDraw`：圆角 track（`Paint`/`GradientDrawable`） + thumb 圆 + 阴影；
- 选中：track 用 accent（A 用 `key_switchTrackChecked` / `#3390EC`）；
- 未选中：track 用 `key_switchTrack` / `#E2E6EB`；
- 120–160ms `ValueAnimator` + `OvershootInterpolator(0.8f)`（只动 thumb 的 x，不重排）；
- `setOnCheckedChangeListener` 在动画开始前回调，数据立即落盘（`Prefs.setBoolean`）；
- 无障碍：`setClickable(true)`、`onInitializeAccessibilityNodeInfo` 设 `setCheckable(true)` / `setChecked(true/false)` / 点击 action；
- 版本不满足时 `setEnabled(false)`，track/thumb 降透明度，行说明追加“需要 Telegram ≥ x.y”。

如果不想写无障碍细节，可以退化为 `CheckBox` + 自定义 `buttonDrawable`（隐藏文字），但视觉控制力不如自绘；**不建议**直接用宿主 `org.telegram.ui.Components.Switch`（构造/参数随版本变，插件已经吃过宿主类的亏）。

### 6.4 主题映射（A 方案）

| 用途 | Telegram theme key | fallback |
|---|---|---|
| 页面背景 | `key_windowBackgroundGray` | `#EFF1F4` |
| 卡片 | `key_windowBackgroundWhite` | `#FFFFFF` |
| 主文字 | `key_windowBackgroundWhiteBlackText` | `#0F1621` |
| 次文字 | `key_windowBackgroundWhiteGrayText2` | `#6F7986` |
| 强调色 | `key_windowBackgroundWhiteBlueHeader` | `#3390EC` |
| 分割线 | `key_divider` | `rgba(15,22,33,.075)` |
| 开关关/开 | `key_switchTrack` / `key_switchTrackChecked` | `#E2E6EB` / `#3390EC` |
| 弹窗底 | `key_dialogBackground` | 同卡片 |

- 现有 `SettingsScreen.themeColor()` 已经用 `Theme.getColor(int)` 反射；保留这套 helper，集中到 `UiTokens`，取不到就走 fallback。
- 深色不需要单独写：Telegram 的 key 本身会返回深色值。A 的深色 mockup 是“key 返回深色值”的样子；B/C/D 需要显式的亮/暗两套 token。
- 不要监听宿主主题变化并重建 Dialog（会引入宿主类耦合）；主题变化时用户重开面板即可，或者 `onConfigurationChanged` 重建。

### 6.5 图标

- 设计稿用了约 14 个描边图标（锁、盾、时钟、布局、发送、搜索、下载、文档、列表、勾、关闭、GitHub、home、sliders）。
- 落地时做成 `res/drawable/*.xml` VectorDrawable（单色、`android:tint` 跟随 token），不要引入图标库；每个 24×24，stroke 1.7–1.8，圆角端点。
- 分组图标底色用主色 12% 透明（A/B）或渐变（C）；不要用彩色 emoji。

### 6.6 动画

| 交互 | 建议 |
|---|---|
| 展开/折叠分组 | 180–220ms，`TransitionManager.beginDelayedTransition` + `AutoTransition`；或高度 `ValueAnimator`（内容少，不会卡） |
| 开关 | 120–160ms thumb 位移 + 轻微 overshoot |
| 搜索过滤 | 120ms 透明度/位移；不要做逐行 stagger |
| 全部开启/关闭 | 确认弹窗 → 一次性刷新所有行；数字滚动可选，不做 |
| 返回/关闭 | Dialog 默认；如需下滑关闭，自己加手势要谨慎（宿主内防误触优先） |

### 6.7 实现边界

- **C 的模糊**：见 §2 的说明；`backdrop-filter` 在桌面浏览器有，Android 没有等价物。落地时用半透明底 + 渐变 + 1px 高光 + 阴影模拟；API 31+ 可以尝试 `Window.setBackgroundBlurRadius()`，但不作为依赖，失败也必须是完整可用的界面。
- **阴影**：`View.setElevation` + `OutlineProvider` 在 API 26+ 可用；Telegram 内背景可能不是纯色，阴影要轻（A 5% 左右），否则脏。
- **性能**：41 行 + 5 个分组 + 2 个 `backdrop-filter` 级别的自绘不会卡；但 C 的每张卡都画模糊会明显增加 overdraw，低端机降级为不透明卡。
- **状态**：`Prefs` 是唯一数据源；UI 不缓存“开关状态”，每次打开重新读；批量操作后同步刷新所有行、摘要、分组进度、入口行计数。

---

## 7. 落地顺序与验收

### 7.1 顺序（建议）

1. `UiTokens` + `TfSwitch` + `TfRingView` + 图标资源（先做可复用底座）。
2. `TfSettingsDialog`：顶栏、摘要、搜索、分组、底栏；替换现有 `SettingsScreen.show()`。
3. `SettingsEntry` 的入口行改为原生「图标 + 名称 + 简介」样式。
4. `MainActivity` 重做；`ChangelogActivity` 时间线。
5. 亮/暗、字体缩放、三客户端实机回归；性能/内存/滚动检查。
6. 如选 B/C/D，再按对应 token 换皮肤；**不要**在业务代码里散落色值。

### 7.2 验收清单

- [ ] Telegram 主版 / 华为版 / web 版三个客户端，设置入口和面板都能打开。
- [ ] 浅色、深色、系统字体 1.0 / 1.3 倍下无截断、无重叠。
- [ ] 41 项全部可见、可搜索、可单独开关；默认值未变（全部关，二维码隐藏开）。
- [ ] 搜索“撤回 / 秒 / 会员”能命中；无结果有空状态。
- [ ] 全部开启/关闭有确认；完成后摘要、分组进度同步。
- [ ] 版本不满足的行 disabled，并有说明。
- [ ] 导出日志、更新日志、返回、滚动位置正常。
- [ ] 无新的 Hook/安装期宿主静态访问；`run-tests.ps1` 全过；`build.ps1` 成功。
- [ ] dark/light 下文字对比度达标（尤其 C 的浅色玻璃、D 的纸感）。

---

## 8. 版本与流程

- 方案 A 已于 **2026-12-12** 落地：版本 `13.4.4-2`，本地构建通过，**未推送**。
- 当前 `origin/main` 仍是 `13.4.4-1`（已推送）；本地这次实现按规则升到 **`13.4.4-2`**：
  - `version.properties` → `13.4.4-2`，`versionCode=7407929`（只增）；
  - `CHANGELOG.md` 顶部 `## 13.4.4-2`；
  - `Version.java` 的 `MODULE_VERSION` 同步；
  - `AndroidManifest.xml` 由 `build.ps1` 同步；
  - `run-tests.ps1` 29/29 通过；`build.ps1` 产出 `out/Tele-Fuck-13.4.4-2.apk`。
  - **未明确说“推送”绝不 push**。

### 8.1 实施记录

| 文件 | 变化 |
|---|---|
| `ui/UiTokens.java` | 宿主主题反射 + A 方案兜底色 + 圆角/图标/排版工具 |
| `ui/TfSettingsDialog.java` | A 版设置面板：摘要、搜索、筛选、分组、行、批量条、关于 |
| `ui/TfSwitch.java` | 46×27 手绘开关 + 无障碍语义 |
| `ui/TfRingView.java` | 62dp 进度环 |
| `ui/TfGradientCard.java` | 渐变主卡 + 装饰圆 |
| `ui/TfIcons.java` / `TfIconView.java` | Canvas 线性图标（不依赖 res） |
| `ui/EdgeToEdge.java` | App 页在 Android 15 edge-to-edge 下的系统栏避让 |
| `ui/ChangelogData.java` | 更新日志解析 |
| `core/SettingsScreen.java` | 入口收口到 `TfSettingsDialog`，保留 `enabledCount()` |
| `core/SettingsEntry.java` | 入口行复用宿主 `SettingCell`：图标 + 标题 + 简介，置顶 |
| `MainActivity.java` | A 版 App 首页 |
| `ChangelogActivity.java` | A 版时间线更新日志 |
| `version.properties` / `CHANGELOG.md` / `Version.java` | 13.4.4-2 / 7407929 |

### 8.2 与样式稿的差异（实现说明）

- **设置页跟随宿主主题**：摘要渐变由宿主 accent 推导，不是固定蓝；如果 Telegram 主题是绿色/橙色，摘要也会跟着变。
- **App 无法读取 LSPosed 作用域**：样式稿的“3/3 已勾选”在实现里改为“3/3 已支持”，状态卡根据是否有运行日志显示“模块已生效 / 模块已安装”。
- **GitHub 图标**：App 里用 `</>` 代码图标代替 GitHub 猫，避免手绘复杂路径；语义不变。
- **底部操作条**：实现为普通底栏（不覆盖列表），比样式稿的悬浮条更稳、更好点按。
- **默认状态**：41 项默认全关，所以首次打开摘要显示 `0 / 41`；样式稿里的 `12 / 41` 只是示意。
- **设置面板图标仍为 Canvas 手绘**：不依赖模块 drawable；只有 Telegram 设置入口行会通过模块 `ApplicationInfo` 读取 App 图标，加载失败时回退到宿主的纸飞机图标。
- **设置入口行（2026-12-19）**：由 `TextSettingsCell` 改为宿主原生 `SettingCell.Factory` 样式（模块 App 图标 + 名称 + 简介），放在资料卡后的第一位；右侧不再显示「已开启 N / 44」。
- **App 右上角设置（2026-12-19）**：在 GitHub 说明图标右侧新增齿轮「设置」，可隐藏手机桌面上的应用图标；桌面入口是独立的 `LauncherAlias`，隐藏它不影响 `MainActivity` 的 LSPosed / Vector 模块设置入口，仍可从那里打开 App 恢复。
- **未实机验证**：本次没有设备；JVM 测试与构建通过，但设置页/App 的真实渲染还需在 Telegram 里打开确认。

---

## 9. 文件与复现

```
Tele-fuck/docs/ui/
├─ UI-PROPOSAL.md                 ← 本文
└─ mockups/
   ├─ concept-a-native.png        ← 4 张方案板（1920×1080 @1.5x）
   ├─ concept-b-expressive.png
   ├─ concept-c-glass.png
   ├─ concept-d-neon.png
   ├─ screens/                   ← 12 张单屏大图（1179×2556）
   │  ├─ a-app.png / a-settings-light.png / a-settings-dark.png
   │  ├─ b-…
   │  ├─ c-…
   │  └─ d-…
   └─ src/                        ← 可复现的样式稿
      ├─ mockup.html
      ├─ base.css / a.css / b.css / c.css / d.css
      └─ mockup.js
```

- 浏览器直接打开 `mockup.html` 看默认 A；URL 参数：`?concept=b`、`?concept=c&shot=settings-dark`。
- 生成单屏 PNG（Windows + Edge）：
  ```powershell
  msedge --headless --no-sandbox --hide-scrollbars `
    --window-size=393,852 --force-device-scale-factor=3 `
    --screenshot=out.png "file:///.../mockup.html?concept=a&shot=app"
  ```
  生成方案板用 `1920,1080` 和 `--force-device-scale-factor=1.5`。
- 样式稿里的字体是 Segoe UI / 微软雅黑（Windows 预览）；Android 落地用 Roboto / `sans-serif`，字号和间距按 §5.3 对应。

---

## 10. 后续可选

1. **A 已落地**：设置页 + App 首页 + 更新日志页都按方案 A 实现，版本 `13.4.4-2`（本地）。
2. 如果之后想换皮肤：可以按 B / C / D 的方向做 token 切换，或“A 设置页 + C App 页”混搭；
   现有 `UiTokens` 已把颜色/圆角/字号集中，换肤不需要改业务逻辑。
3. 强调色当前跟随 Telegram 主题；若想固定插件品牌蓝，改 `UiTokens.forHost()` 的 accent 取值即可。
4. 全部开启/关闭已带二次确认；如果嫌确认多余，可以从 `confirmSetAll()` 去掉确认弹窗。

选好后续方向后，我按同样方式改 token 或直接调整；本次先交付 A 版可安装 APK。
