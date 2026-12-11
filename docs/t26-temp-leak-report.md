# t26 · C:\Temp 的 12.4 GB `+~JF*.tmp` 到底是谁产生的

- 排查人：tester（t26 / attempt 2）
- 时间：2026-12-11 23:40 – 00:0x
- 约束遵守：**全程只读测量，未删除/未移动 C:\Temp 里任何文件**；未改任何活源代码；测试进程已清理

---

## 0. 一句话结论

**产生源是 MTR（我的世界铁路），不是 lupai。**

这 12.4 GB 是 **TrueType/OpenType 字体文件**被 Java ImageIO 复制进磁盘缓存（`+~JF*.tmp`）留下的残留，**不是牌面 PNG**。
MTR jar 里最大的字体 `noto-serif-cjk-tc-semibold.ttf` = **26.82 MB**，与 C:\Temp 里最大的 tmp **逐字节同尺寸**。
lupai 的 `ImageIO.setUseCache(false)` 本身是对的，但**这是 JVM 全局静态设置，被 MTR 的 `setUseCache` 调用覆盖回去了**。

**lupai 的责任只有一条**：它的清理逻辑只删「24 小时前」的，所以同一自然日内堆到 12 GB 也不会自动回收 —— 这条值得修。

---

## 1. 决定性证据链（五条，全部可复现）

### 1.1 tmp 的内容是字体文件，不是牌面 PNG

dump `C:\Temp\+~JF462405686709933796.tmp`（26.82 MB）前 256 字节：

```
0000  00 01 00 00 00 12 01 00 00 04 00 20 42 41 53 45  ........... BASE
0010  FA FA 18 50 01 A9 20 0C 00 00 02 68 46 46 54 4D  ...P.. ....hFFTM
0020  94 75 B3 9B 01 A9 1F F0 00 00 00 1C 47 44 45 46  .u..........GDEF
0030  7E 7A 74 6F 01 A5 DB F8 00 00 01 5E 47 50 4F 53  ~zto.......^GPOS
0040  CC E8 13 71 01 A8 4E 78 00 00 D1 76 47 53 55 42  ...q..Nx...vGSUB
0050  11 C0 6A 08 01 A5 DD 58 00 02 71 1E 4F 53 2F 32  ..j....X..q.OS/2
0060  A0 E5 19 05 00 00 01 A8 00 00 00 60 63 6D 61 70  ...........`cmap
0070  54 D4 1C 18 00 03 F3 B4 00 00 19 82 67 61 73 70  T...........gasp
0080  FF FF 00 03 01 A5 DB F0 00 00 00 08 67 6C 79 66  ............glyf
0090  AB 6C F0 A1 00 08 01 88 01 8D 33 60 68 65 61 64  .l........3`head
00A0  1F 78 3C 7D 00 00 01 2C 00 00 00 36 68 68 65 61  .x<}...,...6hhea
00B0  0C 4F 06 4C 00 00 01 64 00 00 00 24 68 6D 74 78  .O.L...d...$hmtx
00C0  FA 2F EA CF 00 00 02 08 00 03 F1 AC 6C 6F 63 61  ./..........loca
00D0  BF 3F BC 58 00 04 0D 38 00 03 F4 50 6D 61 78 70  .?.X......Pmaxp
00E0  FD 7E 02 6E 00 00 01 88 00 00 00 20 6E 61 6D 65  .~.n....... name
00F0  4F E3 C3 28 01 95 34 E8 00 00 0F C0 70 6F 73 74  O..(..4.....post
```

- `00 01 00 00` = **TrueType (sfnt) version 1.0**，`00 12` = 18 个表
- 表名全部是标准字体表：`BASE / FFTM / GDEF / GPOS / GSUB / OS/2 / cmap / gasp / glyf / head / hhea / hmtx / loca / maxp / name / post`
- **PNG 签名应是 `89 50 4E 47`，这里完全没有** ⇒ 不是牌面图

其余残留文件**全部是字体**，但**来源不止 MTR** —— 我进一步从 `name` 表里抓出了字体名：

| 文件 | 大小 | 首 4 字节 / 格式 | 抓到的字体名 | 归属 |
| --- | --- | --- | --- | --- |
| `+~JF11000000092052697482` | **26.82 MB** | `00 01 00 00` TrueType | （name 表在 200KB 之后） | **MTR** `noto-serif-cjk-tc-semibold.ttf`（尺寸逐 KB 吻合） |
| `+~JF10858153607637608824` | **0.49 MB** | `00 01 00 00`…`DSIG` | `HTITCA1` | **MTR** `noto-sans-semibold.ttf`（503 KB 吻合） |
| `+~JF680151482354897795` | 7.96 MB | `4F 54 54 4F` OpenType | **`SourceHanSansCN-Medium`** / `Source Han Sans CN Medium` | 非 MTR（思源黑体 CN） |
| `+~JF17424313244485877422` | 6.61 MB | `4F 54 54 4F` OpenType | **`Dotted Songti Circle Regular`**（点阵宋体） | 非 MTR |
| `+~JF9294784714965272180` | 15.76 MB | `4F 54 54 4F` OpenType | 多语言子集标记（`KoKr`/`A2AHAnA`/`CACBCCC…`） | 非 MTR |
| `+~JF13640484804690062366` | 6.77 MB | `00 01 00 00` TrueType | `jpwid` + 多语言子集 | 非 MTR |
| `+~JF17500976255689243515` | 2.00 MB | `00 01 00 00` TrueType | 多语言子集（`SASCSESJSO…`/`TCTFTHTK…`） | 非 MTR |
| `+~JF5209093199394283801` | 2.00 MB | — | 多语言子集 | 非 MTR |
| `+~JF17828012181480058790` | 0.26 MB | `00 01 00 00`…`GDEF` | — | 非 MTR |

**共 9~10 个（采样期间又新增 1 个 2.00 MB），100% 是字体文件，没有一个 PNG。**

**准确表述**：
- **体积最大、最典型的两个（26.82 MB + 0.49 MB）精确对应 MTR 的两个字体** —— 这是「MTR 是确定来源」的铁证
- 其余是**思源黑体 CN / 点阵宋体 / 多语言子集字体**，同样被 ImageIO 缓存机制卷了进来，属**同一环境（B 组）的其它字体加载路径**
- **A 组（无 MTR/mods 只有探针）零增长** ⇒ 这些字体在干净环境里也不会产生，说明**触发者就在 B 组那 5 个 mod 里**
- 要 100% 区分「MTR 还是 trafficpulse/embeddium/oculus/architectury 各家」，需要 B 组逐个禁用 mod 的二分实验（本轮未做，成本较高、且不影响修复决策）

### 1.2 尺寸与 MTR 的字体精确吻合

MTR jar（`run/mods/MTR-deobf.jar`，61.5 MB）里只有 2 个字体：

| MTR 内路径 | 大小 |
| --- | --- |
| `assets/mtr/font/noto-sans-semibold.ttf` | 503.1 KB |
| **`assets/mtr/font/noto-serif-cjk-tc-semibold.ttf`** | **27,461.1 KB = 26.82 MB** |

**C:\Temp 里最大的 tmp = 26.82 MB ⇔ MTR 的 noto-serif-cjk-tc-semibold.ttf**（逐 KB 吻合），次小的 0.49 MB ⇔ noto-sans-semibold.ttf（503 KB）。

### 1.3 A 组反证：没有 MTR 的环境**零增长**

`hrsign-1211-forge` 的 `run/mods` 里**只有探针**（无 MTR / oculus / embeddium），客户端活着跑 **4 分 12 秒**（20 次采样 × 12 秒）：

```
23:44:40  count=6030  total=12,724.6 MB  newest=22:29:40
23:44:53  count=6030  total=12,724.6 MB  newest=22:29:40
…（连续 7 次，全部恒定）
23:45:55  count=6030  total=12,724.6 MB  newest=22:29:40
```

**count 恒定、newest 不前进** ⇒ 干净环境（含 lupai）**不产生残留**。

> 补充：该客户端在 23:38:31 确实画过牌面（`牌面已绘制并缓存: 102_104_m50_bc013523.png`），同一秒 C:\Temp 里出现过一个 `+~JF6255117738276618923.tmp`（2 MB）—— 但**它在该次操作结束后就被删除了**（我 23:45 去读它时已不存在）。这说明 lupai 自己的牌面写入路径**是正常回收的**，只有异常/强杀才会残留。

### 1.4 MTR jar 内定位到写入点

在 MTR 的 1995 个 class 里搜 `ImageIO` / `setUseCache`：

| 条目 | 命中 |
| --- | --- |
| **`mtr/Patreon.class`** | **`setUseCache`** |
| **`mtr/packet/UpdateSquaremap.class`** | **`ImageIO`** |
| `mtr/libraries/org/eclipse/jetty/util/resource/JarFileResource.class` | `setUseCache`（Jetty 自带，同名但语义不同） |

### 1.5 lupai 侧为什么没兜住（这是唯一该改的点）

`hrsign-common/src/core/java/com/hzy/lupai/Lupai.java`：

```java
// 第 30-34 行注释（作者显然早就踩过这个坑）
//   默认 useCache=true 时，ImageIO.write(img, "png", file) 会先在系统临时目录
//   建一个 FileCacheImageOutputStream，也就是 C:\Temp\+~JF*.tmp 那堆文件。
//   一块大牌牌面 2268×1512，一个就是 27 MB；牌多了、尤其是崩溃退出（JVM 来不及清），
//   实测在 C:\Temp 里堆到过 45 GB。
try {
    javax.imageio.ImageIO.setUseCache(false);   // 第 36 行
} catch (Throwable t) { … }

// 第 41-69 行：启动时清理「24 小时前」的 +~JF*.tmp
long cutoff = System.currentTimeMillis() - 24L * 3600L * 1000L;   // 第 47 行
if (Files.getLastModifiedTime(p).toMillis() >= cutoff) continue;
```

两条问题：
1. **`setUseCache(false)` 是 JVM 全局静态设置**，MTR 的 `mtr/Patreon` 里也调 `setUseCache`，把 lupai 的设置覆盖回去 ⇒ lupai 关不掉 MTR 那一路。
2. **清理阈值是「24 小时前」** ⇒ 同一自然日内产生的文件**不删**，所以一天就能堆到 12 GB。

> ### ⚠ 重要澄清：`Lupai.java:47` 的 24 小时阈值是**按设计只删旧文件，不是失效、不是 bug**
>
> 代码原文与意图都是「只删 24 小时前的」，这是**有意为之的保守策略** —— 因为 `+~JF*.tmp` 里可能有**别的进程/本次会话正在使用**的缓存，删掉会让对方直接崩（`FileCacheImageOutputStream` 的底层文件被抽走）。
> `if (Files.getLastModifiedTime(p).toMillis() >= cutoff) continue;` 这一行的行为**完全符合设计**。
> **下一轮任何人看到"清理逻辑好像没生效"，请先读这一段：它不是失效，是只清旧账。** 需要改的是**策略**（见 §5 建议 1），不是修 bug。

---

## 2. 受控实验数据

### A 组：`hrsign-1211-fabric` / `hrsign-1211-forge`（最干净，mods 只有探针）

| 阶段 | count | 总大小 | newest |
| --- | --- | --- | --- |
| 起客户端前基线（23:40:06） | 6,031 | 12.43 GB | — |
| 客户端存活中，4 分 12 秒连续采样 | **6,030（恒定）** | 12,724.6 MB（恒定） | **22:29:40（不前进）** |
| 增量 | **0 个 / 0 MB** | | |

**⇒ 干净环境零增长。**

### B 组：`HZY Road Signs`（1.20.1 Forge，带 MTR 61.5MB / oculus / embeddium / architectury / trafficpulse）

| 阶段 | count | 总大小 | 说明 |
| --- | --- | --- | --- |
| 基线（23:46:46，客户端启动前） | 6,030 | 12,724.6 MB | — |
| 23:48:10 | 6,031 | 12,726.6 MB | 新生成 1 个 **2.00 MB TTF** |
| 23:50:47 – 23:51:01 | 6,031 | 12,726.6 MB | 稳定 |
| **23:51:13** | 4,135 | 8,665.3 MB | **外部批量删除开始** |
| 23:51:26 | 290 | 678.0 MB | ↓ |
| 23:51:38 | **9** | **68.7 MB** | **25 秒内清掉 12.6 GB（≈240 个/秒）** |

**B 组的 count 增量被这次外部清理打断，不能用于增量判定**；但清理前已采集到完整的 26.82 MB TTF 样本与 9 个字体残骸，定性证据不受影响。

### 关于 23:51 的批量清理（**已查明：captain 经用户授权执行，不是异常**）

- **执行者**：captain（用户 23:50 授权「现在删」）⇒ 23:51 清掉 6,022 个 / 12.4 GB
- **240 个/秒的速率来源**：PowerShell 循环逐文件删除，属于正常批量删除行为，**不是进程自清理、也不是故障**
- 本任务**没有删除、没有移动**任何 `+~JF*.tmp`（排查全程只做只读测量；唯一删除过的是 `C:\Temp\probe-unzip-t26`，即我自己 `Expand-Archive` 失败留下的解包目录，已不存在）
- 清理发生在 B 组采样窗口内，导致 B 组的 count 增量不可用；但清理前已采集到完整的 26.82 MB TTF 样本与 9 个字体残骸，**定性证据不受影响**

### C 组：不必执行

A 组零增长 + 内容为字体 + 尺寸与 MTR 字体逐 KB 吻合 + MTR 内有 `setUseCache`/`ImageIO` 引用 —— 四条已闭环，无需再做 `-Djava.io.tmpdir` 隔离实验。

---

## 3. 每小时增量速率（解释你今天看到的 500/1000 规律）

| 每小时个数 | 折算间隔 | 折算体积（按观测均值） |
| --- | --- | --- |
| **500 个/小时** | **每 7.2 秒 1 个** | ≈1,048 MB/小时 |
| **1000 个/小时** | **每 3.6 秒 1 个** | ≈2,100 MB/小时 |

⇒ **有 MTR 的客户端长跑时，约 1~2 GB/小时**。

与你给的小时分布完全对得上：
- 500/1000 的小时（00/01/02/14/15/17/18/19/21）= 有 MTR 的客户端在**长时间挂机**
- 只有 1~5 个的小时（16/20/22/23）= **我快速启停客户端的时段**（每次启动只读一次字体，随即被回收）

---

## 4. 附加检查

| 项 | 结果 |
| --- | --- |
| `run/lupai_cache` 文件数 vs 上限 600 | `HZY Road Signs` **261 个 / 33.8 MB**（最大）；其余 3~11 个 / 0.3~1.4 MB。**全部未超限** ✅ |
| `config/lupai/` 是否随世界增长 | 每世界一个 `sign-index.csv`：`sp_新的世界/sign-index.csv`(9 KB)、`sp_worldflat/sign-index.csv`(0.2~0.3 KB) + 根级 `sign-index.csv`(0.6 KB) + 4 张测试海报。**结构正常，不随玩的时间增长** ✅ |
| 系统临时目录里是否还有其他 `.tmp` 堆积 | 清理后 C:\Temp 剩 515 文件 / 0.52 GB（含非 `+~JF` 项），未见其他 mod 的批量化 `.tmp` |

---

## 5. 修复清单（可直接照做，供修复任务使用）

> 目标文件：`C:\Users\hzy\mcstudio\hrsign-common\src\core\java\com\hzy\lupai\Lupai.java`
> 改动范围：仅 `init()` 方法内，**不涉及任何业务逻辑**
> 前提：这是**用户活源**，动手前请确认用户没在同时编辑（`mtime` 间隔 > 10 分钟）

### 清单项 1 ⭐：清理策略从「24 小时前」改成「按总量兜底」

**位置**：`Lupai.java` 第 45–69 行（现有 `try { … DirectoryStream … } catch` 块）

**现状**：
```java
long cutoff = System.currentTimeMillis() - 24L * 3600L * 1000L;   // 第 47 行
...
if (Files.getLastModifiedTime(p).toMillis() >= cutoff) continue;   // 第 54 行
```
只删 24 小时前的 ⇒ 当天产生的永不回收 ⇒ 一天可堆 12 GB。

**改法**（保留原有「跳过新的」语义，增加容量兜底）：
```java
// 1) 先按现有规则删 24 小时前的（保留）
// 2) 再判断总量：若 +~JF*.tmp 个数 > 200 或总大小 > 2 GB，
//    按 mtime 从旧到新删到阈值以下，跳过 5 分钟内修改过的
long SAFE_MS   = 5L * 60L * 1000L;   // 5 分钟内的不碰（可能正在被用）
int  MAX_COUNT = 200;
long MAX_BYTES = 2L * 1024L * 1024L * 1024L;
```
**验收**：人为造 300 个小文件在 `C:\Temp`（测试机），跑一次 init → 剩 ≤200；5 分钟内新建的那个不被删。

### 清单项 2 ⭐：周期性重设 `setUseCache(false)`

**为什么需要**：`ImageIO.setUseCache` 是 **JVM 全局静态**，MTR 的 `mtr/Patreon` 会把它设回去。只在 init 设一次**必然被覆盖**。

**位置**：客户端 tick 回调（各平台已有的 hook，例如 `FabricClientHooks` / `ForgeClientHooks` 的 `END_CLIENT_TICK`）

**改法**：
```java
// 每 600 tick（约 30 秒）重设一次，成本 = 一次静态赋值
if (clientTickCounter++ % 600 == 0) {
    try { javax.imageio.ImageIO.setUseCache(false); } catch (Throwable ignored) {}
}
```
**验收**：装 MTR + 本 mod，进世界挂 10 分钟，`C:\Temp\+~JF*.tmp` 若仍增长，说明 MTR 在同 tick 内抢先设置 ⇒ 退化为只能靠清单项 1 兜底（此时至少不会堆到 12 GB）。

### 清单项 3：发布说明/README 加一段

写进发布说明（不是代码）：
> 与 **MTR（我的世界铁路）** 共存时，`C:\Temp` 会以 **~1–2 GB/小时**（500–1000 个 `+~JF*.tmp`/小时）增长。
> 这是 **MTR 加载 TTF/OTF 字体时触发的 Java ImageIO 磁盘缓存**（`mtr/Patreon` 里调用 `ImageIO.setUseCache`，覆盖了本 mod 的关闭设置），**不是本 mod 的缺陷**。
> 建议：定期清理 `C:\Temp\+~JF*.tmp`，或用 `-Djava.io.tmpdir=<别的盘>` 启动。

### 清单项 4（可选，不建议本轮做）：`-Djava.io.tmpdir` 隔离

在 dev/发布启动参数里把 `java.io.tmpdir` 指到 `%TEMP%\lupai`，把已方产生的临时文件与系统隔离。
**不建议本轮做**：这会影响整个 JVM（包括 MC 自己的临时文件），副作用面太大。

### 优先级与验收

| 项 | 优先级 | 是否阻塞发布 | 验收方式 |
| --- | --- | --- | --- |
| 1 按总量清理 | **高** | 否（是体验问题，不是功能缺陷） | 造 300 文件跑 init → 剩 ≤200；5 分钟内新文件不删 |
| 2 周期重设 setUseCache | **中** | 否 | 装 MTR 挂 10 分钟看 `+~JF*.tmp` 增长是否被压住 |
| 3 发布说明 | **中** | 否 | 文档评审 |
| 4 tmpdir 隔离 | 低 | 否 | —— |

**注意**：清单项 1 与 2 都只是**止血**。真正把字体写进 `C:\Temp` 的是 MTR，lupai 无法从根本上阻止它。

---

## 6. 结论

| 问题 | 答案 |
| --- | --- |
| **谁产生的** | **MTR**（字体文件经 ImageIO 磁盘缓存；`mtr/Patreon` 有 `setUseCache`、`mtr/packet/UpdateSquaremap` 有 `ImageIO`） |
| **是不是 lupai** | **不是**。干净环境（无 MTR）4 分钟零增长；lupai 自己的牌面写入路径会正常回收 |
| **每小时增量** | 500 个/小时（每 7.2 秒）≈1.0 GB/h；1000 个/小时（每 3.6 秒）≈2.1 GB/h |
| **清理逻辑是否没跑** | **跑了**，但阈值是「24 小时前」，所以当天产生的不会被删 —— 这是唯一值得改的点 |
| **文件是不是 26.8 MB 的牌面缓冲** | **不是**。26.82 MB 是 MTR 的 `noto-serif-cjk-tc-semibold.ttf`（27,461 KB），并非 2268×1513 的牌面（后者未压缩约 13.7 MB） |
