# 版本适配范围（逐版本锚点核对）

- **结论**：模块支持 **Telegram 13.2.1 – 13.4.4**（无混淆构建）。
- **日期**：2026-12-06
- **判据**：43 项功能（含 2 项隐藏的二维码能力）共用到 **120 个 Hook 锚点、涉及 46 个宿主类**（类 + 方法/字段）。在 14 个上游版本上逐个核对锚点是否存在。

## 1. 为什么要抬到 13.2.1

按「功能优先」定下限，而不是为了兼容老版本去砍功能或写脆弱的降级：

- 95 个锚点在 **13.2.1 及以后全部存在**；
- 13.1.1 及更早**只差 1 个锚点**：`org.telegram.ui.Cells.ChatMessageCell#timeString`，
  它是「在对话中显示时间精确到秒」用的锚点（13.2.1 起才有）。
  老版本只有 `measureTime`，要自己在 `after` 里手工补 `timeTextWidth/timeWidth`
  ——参考实现 TAuxiliary 就是这么干的，但那条路在气泡宽度已经算完之后才补，长文本会贴边。

**取舍**：与其为 13.0/13.1 保留一条易碎路径，不如把下限抬到 13.2.1，让 41 项在声明范围内
都是「一条正经锚点」。老版本上的这个功能也不会崩：它带 `minVersion = 130201`，
低于该版本时只记一条 `skip` 日志，其余 40 项照常安装。

## 2. 逐版本核对结果

核对方式（可复现，见 [`check-anchors.ps1`](../../.Tool/tools/check-anchors.ps1)）：

1. 从模块源码里抽取所有 `hooks.method/anyMethod/hookAllMethods/hookAllConstructors/cls/field`
   调用（含文件内 `static final String` 常量解析），得到 120 个唯一锚点、涉及 46 个类；
2. 对每个 tag 跑一次 `git grep` 扫全树，取回每个锚点成员出现的行；
3. 按「锚点所在类 → 源文件 → 该成员的匹配行」判定存在性。

仓库：`telegram/Telegram`（本地，自带 v12.10.6 … v13.4.4 共 14 个 tag，离线可复现）。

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

原始数据：[`anchor-matrix.tsv`](../../.Tool/out/anchor-matrix.tsv)

## 3. 核对的精度与边界

| 项 | 结论 |
|---|---|
| 锚点**存在性** | 13.2.1 – 13.4.4 全部逐版本核对（上表） |
| 锚点**签名（重载参数）** | 只在 **13.4.4** 逐条核对；13.2.1 – 13.4.3 只核对「类里存在同名成员」 |
| 运行时行为 | 未实机验证（本次没有设备）。每条锚点独立 `try/catch`，缺失只影响该功能 |
| 混淆构建 | 全部锚点失效，模块设计上只支持无混淆构建 |
| 13.4.4 以上 | 未验证，运行时会尝试安装并记 `above tested maximum` |

**为什么不把签名也逐版本对**：95 个锚点 × 14 个版本 = 1330 组签名比对，其中绝大多数是
`hooks.anyMethod(类, 名字, 参数个数)` 这种按个数匹配的写法，本身对重载不敏感；
真正按精确签名写的锚点集中在 13.4.4 已经逐条对过。如果以后要放宽到 13.2.x 全量支持，
再按需补签名级核对。

## 4. 代码里怎么体现

- `core/Version.java`：`MIN_SUPPORTED = 130201`、`MAX_TESTED = 130404`；
- `core/Feature.java`：每个功能可声明 `minVersion`，宿主不满足时跳过并记日志；
- 目前只有「在对话中显示时间精确到秒」声明了 `minVersion = 130201`（原因见 §1）；
- 版本日志：`Telegram 13.4.4 (module supports 13.2.1+)`，超出范围会打 warning 但仍尝试安装。

## 5. 复现方式

```powershell
# 默认版本阶梯（6 个 tag）
powershell -ExecutionPolicy Bypass -File .\.Tool\tools\check-anchors.ps1

# 全部 14 个 tag
$tags = (& .\.Tool\git\mingit\cmd\git.exe -C telegram\Telegram tag) -join ','
powershell -ExecutionPolicy Bypass -File .\.Tool\tools\check-anchors.ps1 -Tags $tags
```

输出在 `.Tool/out/anchor-matrix.tsv`，每行一个 tag，`detail` 列写明缺失的
`类#成员(原因)@来源文件`。
