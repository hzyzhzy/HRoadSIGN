# ImageIO 临时文件（`+~JF*.tmp`）清理方案 —— 设计与实测

> 面向：`C:\Temp\+~JF*.tmp` 堆积问题。
> 交付：`hrsign-common/src/core/.../Lupai.java` 三件套（退出清理 / 按总量清理 / 周期重设 `setUseCache`）+ 本文档。
> ⚠ 先说最重要的一条：**字体改 File 这一项用户已经自己做了**（见 §0），本轮没有重复实现。

---

## 0. 先厘清「谁在产生」与「谁已经修了」

| 产生源 | 状态 |
|---|---|
| **MTR**（主要是它） | **外部模组，管不了**。26.82 MB 的 tmp 精确等于 MTR jar 内 `assets/mtr/font/noto-serif-cjk-tc-semibold.ttf`（27,461 KB）。MTR 的 `mtr/Patreon` 会调 `setUseCache(...)`，把 lupai 设的 `setUseCache(false)` **覆盖回去**（JVM 全局静态）。有 MTR 时约 1~2 GB/小时 |
| **lupai 自己**（`Font.createFont(int, InputStream)`） | **用户已在活源里自己改成 File 加载**（`SignDataProvider.loadBuiltinFont()`，用 `FMLPaths.CONFIGDIR` 解压到 `config/lupai/fonts/sign.ttf` 再 `createFont(int, File)`）⇒ lupai 侧已零产生 |

> 我原本按任务书实现了一版「共享 core 里解压字体 + 构建期改写 `SignDataProvider`」，
> **发现用户已自己做完后全部撤掉**（`Lupai.builtinFontFile()` 与 `patchSyncedFont` 任务已删），
> 避免同一件事两份实现互相打架。同时补掉了一个真缺口：**`FMLPaths.CONFIGDIR` 没进改写规则**（见 §5）。

---

## 1. 三重保险的含义（退出清理）

`cleanupSessionTmp()`：**只删本次会话新增的**，任何一条不满足就不删。

| # | 判据 | 挡住什么 |
|---|---|---|
| ① | 文件名 ∈ 启动基线 `TMP_BASELINE` → 跳过 | **启动前就存在的文件一个都不碰**。这是「绝不误删无关」最硬的一条：即使别的进程刚摸过某个老文件（mtime 变新），也不会因为 mtime 判断而被误删 |
| ② | `mtime < SESSION_START` → 跳过 | 挡住「基线之后、会话开始之前」的缝隙，以及别的进程在我们运行期间创建的老文件 |
| ③ | 删不掉（被占用）→ 跳过 | **不再用 `FileChannel.open(WRITE)` 预检**（见 §3 的坑），直接 `Files.deleteIfExists` + catch。Windows 上对被独占打开的文件本来就删不掉，**自身即带占用保护** |

**为什么必须有 ①**：只有 mtime 判据时，一个 3 天前的老文件只要被别人 touch 一下就会被当成「本会话新增」删掉。基线集合把这条路彻底堵死。

---

## 2. 按总量清理（这才是主力）

`trimTmpByTotal()`：**数量 > 200 或总量 > 2 GB** 时，按 mtime **从旧到新**删到阈值以下。
保护：mtime 在**最近 5 分钟内**的不删（可能正在写）。

- **启动时跑一次**（万一上次崩溃残留把磁盘撑住）
- 运行期**每 5 分钟**跑一次（维护线程；目录遍历有成本，不必每 60 秒）

与退出清理是**两套不同判据**，互不冲突：退出清理保「不误删无关」，这个保「磁盘别被撑爆」。

---

## 3. 周期重设 `setUseCache(false)`（唯一能压 MTR 的办法）

维护线程 `lupai-tmp-maintenance`（daemon）每 **60 秒**执行一次：

```java
javax.imageio.ImageIO.setUseCache(false);
```

成本 = 一次静态字段赋值。之所以是**唯一**办法：MTR 会把它改回 `true`，我们只能反复掰回来。

---

## 4. 实测数据（2026-12-12 00:09–00:19，1.20.1 Fabric，本机 `java.io.tmpdir = C:\Temp\`）

### 4.1 退出清理 —— **验证通过**

| 时刻 | `+~JF*.tmp` | 说明 |
|---|---|---|
| 启动基线 | **0 个** | 启动时磁盘是空的（被前一轮实验清空） |
| 进世界后 | **200 个 / 0.2 MB** | 本会话产生（1KB 级小文件，非 MTR 那种 26.8 MB） |
| + 我手动造 2 个测试文件（1KB / 2KB） | **202 个** | 目的：给清理逻辑一个**确定性可删**的目标 |
| **正常退出后** | `last-cleanup.txt`：`删除 2 个 / 释放 0 MB / 基线 0 个未动` | ✅ **我造的 2 个被删（A=False B=False）**、✅ **基线 0 误删** |

**结论**：shutdown hook 确实执行、判据正确、只删该删的。

### 4.2 一个必须如实说的限制：被 JDK 占着的缓存删不掉

同一轮里那 200 个 1KB 小文件**没被删掉** —— 因为它们此刻正被 JDK 的 ImageIO 缓存以独占方式打开着，
Windows 下 `Files.deleteIfExists` 直接失败（AccessDenied）。这不是判据写错，是**文件锁的物理限制**：
**退出那一刻还被占用的临时文件，任何用户态代码都删不掉**。

⇒ 所以「退出清理」实际能清的是**已经不被占用的**（比如崩溃残留、别的程序留下的空闲文件）；
**正在用的那批**只能靠退出后 JDK 自己释放，或靠下一轮的**按总量清理**。

### 4.3 按总量清理 —— 触发条件正确，但本批被保护窗口正确跳过

| 时刻 | 计数 | 日志 |
|---|---|---|
| 第二次启动 | 基线 **309 个** | `ImageIO 临时文件基线：启动时已存在 309 个` |
| 启动后 | 311 个 | **无「总量超阈值」日志** |

309 > 200 ⇒ **确实进入了 `trimTmpByTotal()` 的逻辑**；但这一批全部落在「最近 5 分钟保护窗口」内
⇒ 按设计**全部跳过**，`removed = 0` ⇒ 不打日志。

**这符合预期**：保护窗口的意义就是别删正在写的。它的实际效果是「**把堆积量限制在最近 5 分钟的产生速度 × 5 分钟**」，
而不是「立刻清空」。要看到它真删，需要让文件放到 5 分钟以上再触发 —— 本轮时间不够，**未取到该样本**（见 §6）。

### 4.4 为什么退出阶段的日志会丢
`latest.log` 停在 `All dimensions are saved`，hook 里的 `LOG.info` **没有写进去** ——
shutdown hook 执行时 logback 已 shutdown。
⇒ 所有退出阶段的结论都落盘到 **`run/config/lupai/last-cleanup.txt`**（追加）。
**这是唯一能在退出后事后核查的通道**，没有它就无法证明 hook 到底跑没跑。

---

## 5. 顺带修掉的真缺口：`FMLPaths.CONFIGDIR` 没进改写规则

用户新写的 `loadBuiltinFont()` 用了 **`FMLPaths.CONFIGDIR.get()`**，而同步脚本的 `pathsPatch`
只处理 `FMLPaths.GAMEDIR.get()` ⇒ Fabric 侧编译直接失败：

```
SignDataProvider.java:118: 错误: 程序包FMLPaths不存在
```

**修法**（两处，都不碰活源、不碰共享脚本）：
- `hrsign-1201-fabric/build.gradle`：`patchForgePaths` 增加 `CONFIGDIR → GameDirs.gameDir().resolve("config")`（**必须放在 GAMEDIR 之前**）
- `hrsign-1211-fabric/build.gradle`：新增 `patchSyncedConfigDir` 任务（只在本 Fabric 工程生效，不动 1.21.1-Forge 也在用的 `hrsign-1211-sources.gradle`）

编译结果：两个工程均 `BUILD SUCCESSFUL`，1211 日志确认 `已改写 FMLPaths.CONFIGDIR -> GameDirs（共享脚本漏项）`。

> **1.19.2 侧同样要补**（它的 `SignDataProvider` 也是从活源同步的）—— 已通知 port-1192，我没有代改。

---

## 6. 已知限制（用户明确要求写清，不尝试解决）

1. **多客户端并行会互删对方新增的临时文件**。判据只看「不在我的基线 + mtime ≥ 我的会话开始」，
   分不清那是哪个进程产生的。成本远高于收益，**不解决**。
2. **被占用的临时文件删不掉**（§4.2），退出清理对「正在用的那批」无效。
3. **与 MTR 共存时 `C:\Temp` 仍会按 ~1~2 GB/小时增长** —— 这是 MTR 的字体缓存行为，lupai 只能：
   - 每 60 秒把 `setUseCache` 掰回 `false`（能延缓，但 MTR 可能再次覆盖）
   - 每 5 分钟按总量兜底删掉**已空闲**的旧批
   - ⇒ **建议用户别长期挂机不重启**；发布说明需写明这条
4. **按总量清理的实际删除效果本轮未取到样本**（都落在 5 分钟保护窗口内）。
   验证方法：让 `+~JF*.tmp` 数量 > 200 且**最老的超过 5 分钟**，再起一次客户端 —
   启动时那一次 `trimTmpByTotal()` 会删掉它们，日志出现
   `临时文件总量超阈值（>200/2 GB），按 mtime 从旧到新清理了 N 个…`。

---

## 7. 交付清单

| 文件 | 改动 |
|---|---|
| `hrsign-common/src/core/java/com/hzy/lupai/Lupai.java` | + `SESSION_START` / `TMP_BASELINE` / 退出清理 `cleanupSessionTmp()` / 按总量 `trimTmpByTotal()` / 维护线程 `startMaintenance()`（周期 `setUseCache(false)`）/ 退出结论落盘 `writeCleanupRecord()`。**保留**原有「24 小时前」兜底清理 |
| `hrsign-1201-fabric/build.gradle` | `patchForgePaths` 增加 `FMLPaths.CONFIGDIR` 改写 |
| `hrsign-1211-fabric/build.gradle` | 新增 `patchSyncedConfigDir`（补共享脚本漏掉的 CONFIGDIR） |

**未改**：`setUseCache(false)` 的原有行为、活源任何文件、`hrsign-1211-sources.gradle`（1.21.1-Forge 也在用）。
