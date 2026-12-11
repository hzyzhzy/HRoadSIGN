# MJ-6 + MJ-7 收尾报告（t23）

> 任务：六格 jar 排除 `.bak` / 调试类（MJ-6）＋ `port-matrix.md` 与实现对齐（MJ-7）
> 时间：2026-12-12 23:19–23:28（两轮重编，第二轮起因：构建期间活源被改动，见 §2.3）
> 结论：**六 jar 已瘦身（合计 −926.3 KB / −3.8%），零新增条目；`port-matrix.md` 已对齐实现**
> 约束遵守：**只改了 6 个 `build.gradle`（纯加 exclude）与 1 个文档**，未动任何 Java 源码与 resources 内容。

---

## 0. 一句话结论

| 项 | 结果 |
|---|---|
| MJ-6 六 jar 瘦身 | ✅ 完成。每格移出 15 个 `.bak` + 1 个离线工具类（1.20.1-Forge 另多 1 个 dev 类）；**新增条目 = 0**，其余条目逐条相同 |
| MJ-7 文档对齐 | ✅ 完成。`port-matrix.md` 新增 §1.1「设计口径 vs 实现口径」真状态表，并修正 §2/§4.1/§4.5/§4.6/§5.1/§5.3/§5.4/§7 共 8 处与实现不符的描述 |
| 六格重编 | ✅ 六个工程 `BUILD SUCCESSFUL`（20–41 s）；因活源在首轮构建期间被改动，又补了一轮，**最终六 jar 均比活源新**（§2.3） |
| 未做（明确留给发布环节） | ⚠ `release/` 目录与 3 份文档里的旧尺寸/hash 现已过期，需重新打包（见 §6） |

---

## 1. MJ-6 改动清单

### 1.1 改了哪六个文件（只加 exclude，未改任何其他内容）

| # | 工程 | 文件 | 插入位置 |
|---:|---|---|---|
| 1 | 1.20.1 Forge | `HZY Road Signs/build.gradle` | `processResources`(L152 块) + `jar`(L170 块) |
| 2 | 1.20.1 Fabric | `hrsign-1201-fabric/build.gradle` | `processResources` + 新增 `tasks.named('jar', Jar)` |
| 3 | 1.19.2 Forge | `hrsign-1192-forge/build.gradle` | `processResources` + `jar` |
| 4 | 1.19.2 Fabric | `hrsign-1192-fabric/build.gradle` | `processResources` + 新增 `tasks.named('jar', Jar)` |
| 5 | 1.21.1 Forge | `hrsign-1211-forge/build.gradle` | `processResources` + `jar` |
| 6 | 1.21.1 Fabric | `hrsign-1211-fabric/build.gradle` | `processResources` + 新增 `tasks.named('jar', Jar)` |

加进去的语句（六格一致，只差注释）：

```gradle
// processResources：资源侧（.bak 与兜底模式）
exclude '**/*.bak', '**/*.bak-*', '**/*.bak.*'
exclude '**/PreviewBig*', '**/PreviewSlot*', '**/TestDir*', '**/*Test.class'

// jar：class 侧
exclude 'com/hzy/lupai/data/JunctionDump.class'
exclude 'com/hzy/lupai/debug/BenchClient*.class'   // 仅 1.20.1-Forge 有该类，其余五格为 no-op
exclude '**/PreviewBig*', '**/PreviewSlot*', '**/TestDir*', '**/*Test.class'
```

### 1.2 ⚠ 与任务书的一处偏差（有证据，不是偷懒）

任务书写「4 个调试类」。**实测只有 2 个能排**，另 2 个是**生产可达**的，排了会 `NoClassDefFoundError`：

| 候选类 | 能否排除 | 证据（全 jar 字节码扫描，ASCII 串匹配引用它的 class） |
|---|:-:|---|
| `data/JunctionDump.class`（5431 B） | ✅ **已排** | 只有它自己引用自己；其余 92 个 class 里 0 次出现 |
| `debug/BenchClient.class`（8577 B） | ✅ **已排**（仅 1.20.1-Forge 存在） | 只有它自己引用自己；`BenchHarness` 对它的提及是**注释里的 `{@link}`**，字节码无引用 |
| `data/AsphaltProbe.class`（8.4–8.6 KB） | ❌ **不能排** | 被 `block/SignBlock.class`、`block/SignBlock$1.class`、`client/SignDataProvider.class`、`client/SignDataProvider$1.class` 直接引用（`nearestLevel/lowestLevel/active/whyInactive` 是路面探测的生产逻辑） |
| `debug/BenchHarness.class`（385 B stub / 8.9 KB 完整版） | ❌ **不能排** | 被 `client/TrafficLightRenderer`、`client/LampShaderRenderer`、`Lupai` 引用；且 `ENABLED = Boolean.getBoolean("lupai.bench")` **不是编译期常量**，javac 不会内联 ⇒ 类缺失即崩 |

顺带确认：`BenchStats.class`（683 B）同样被上述两个渲染器引用，必须留（代码里的统计累加是无条件执行的）。
另外 `PreviewBig/PreviewSlot/TestDir` 与 `JunctionFinderTest` **本来就不在发布 jar 里**（0 条目），exclude 只是防以后误加的兜底，实测无任何条目被这条规则误删。

### 1.3 为什么 `.bak` 可以安全排除

- 运行期只按**显式路径**加载模型：`big.obj` / `small.obj` / `pole.obj` / `lamp_*.obj` / `light_body*.obj` / `*.mtl`，没有任何代码枚举目录（全库 grep `.bak` 只命中一个无关变量名 `this.baked`）。
- MC 资源管理器对 `xxx.obj.bak-opt` 这种**非 `.obj` 结尾**的名字本来也不会当成模型加载（release-audit §135 已同结论）。
- 备份原件仍在 `hrsign-common/resources/assets/lupai/models/**` 与 `src/main/resources/**` 里，只是不再打进 jar。

---

## 2. 改前 / 改后逐格对照（全部实测）

### 2.1 首轮：同一份源码的前后对照（**瘦身效果的唯一干净归因证据**）

「改前」= 加 exclude 之前 `build/libs` 里的 jar（与 `release/` 中同名文件同尺寸，可交叉核对）。
本轮构建 23:19:34–23:22:41，六格全绿。

| # | 版本 | jar | 改前 B | 改后 B | Δ B | Δ% | 条目 改前→改后 | 移除项 |
|---:|---|---|---:|---:|---:|---:|---|---|
| 1 | 1.20.1 Forge | `HRoadSIGN-0.1.0.jar` | 4,161,626 | 3,998,850 | −162,776 | −3.9% | 233 → 216 | 15 `.bak` + `JunctionDump` + `BenchClient` |
| 2 | 1.20.1 Fabric | `…+mc1.20.1-fabric.jar` | 4,165,248 | 4,007,116 | −158,132 | −3.8% | 250 → 234 | 15 `.bak` + `JunctionDump` |
| 3 | 1.19.2 Forge | `…+mc1.19.2-forge.jar` | 4,167,710 | 4,010,312 | −157,398 | −3.8% | 251 → 235 | 15 `.bak` + `JunctionDump` |
| 4 | 1.19.2 Fabric | `…+mc1.19.2-fabric.jar` | 4,375,448 | 4,218,032 | −157,416 | −3.6% | 258 → 242 | 15 `.bak` + `JunctionDump` |
| 5 | 1.21.1 Forge | `…+mc1.21.1-forge.jar` | 4,159,699 | 4,001,831 | −157,868 | −3.8% | 246 → 230 | 15 `.bak` + `JunctionDump` |
| 6 | 1.21.1 Fabric | `…+mc1.21.1-fabric.jar` | 4,165,458 | 4,007,323 | −158,135 | −3.8% | 251 → 235 | 15 `.bak` + `JunctionDump` |
| | **合计** | | 25,195,189 (24.03 MB) | 24,243,464 (23.12 MB) | **−951,725** | **−3.8%** | −98 | |

**体积账解释（以 1.20.1-Forge 为例）**：移除项压缩后合计 159,457 B（15 个 `.bak` 152,532 B + JunctionDump 2,732 B + BenchClient 4,193 B），实际 jar 减 162,776 B，差 3,319 B 是 zip 中央目录条目减少带来的开销下降——即**减重完全来自被排除的条目，没有任何其他内容变化**（`Compare-Object` 新增条目 = 0）。

### 2.2 完整性校验（六格逐项，全部通过）

| 检查 | 1.20.1-F | 1.20.1-Fab | 1.19.2-F | 1.19.2-Fab | 1.21.1-F | 1.21.1-Fab |
|---|:-:|:-:|:-:|:-:|:-:|:-:|
| `.bak` 残留数 = 0 | ✅ | ✅ | ✅ | ✅ | ✅ | ✅ |
| `assets/` 条目数（应仍为 102） | 102 | 102 | 102 | 102 | 102 | 102 |
| `textures/**/*.png` = 43 | ✅ | ✅ | ✅ | ✅ | ✅ | ✅ |
| `models/**/*.obj` = 20 | ✅ | ✅ | ✅ | ✅ | ✅ | ✅ |
| `lang/{en_us,zh_cn}.json` 都在 | ✅ | ✅ | ✅ | ✅ | ✅ | ✅ |
| `AsphaltProbe / BenchHarness / BenchStats / JunctionFinder / SignRenderer` 都在 | ✅ | ✅ | ✅ | ✅ | ✅ | ✅ |
| 元数据（`mods.toml` / `fabric.mod.json` / `pack.mcmeta` / `*mixins.json`）都在 | ✅ | ✅ | ✅ | ✅ | ✅ | ✅ |
| 剩余 class 对被排除类的**残余引用** = 0 | 0 | 0 | 0 | 0 | 0 | 0 |

元数据抽查（确认 MJ-2…MJ-5 的修复未被我的改动波及）：
- 1.20.1-Forge `mods.toml`：`version="0.1.0"`、`displayName="HRoadSIGN"`、mc 范围 `[1.20.1,1.21)`、`pack_format=15`
- 1.19.2-Forge `mods.toml`：`range="[1.19.2,1.20)"`、描述纯 ASCII（无 `è·¯ç½…` 乱码）、`pack_format=9`
- 1.21.1-Fabric `fabric.mod.json`：`version=0.1.0+mc1.21.1-fabric`、5 条 depends（含 `java>=21`、`forgeconfigapiport>=21.1.6`）、`pack_format=34`

### 2.3 第二轮重编：跟上构建期间被改动的活源（**最终交付数字**）

**为什么有第二轮**：首轮构建跑 23:19:34–23:22:41，期间**活源被改动**（不是我改的，我只碰 build.gradle/文档）：

| 活源文件 | 改动时间 | 落在我哪次构建之后 |
|---|---|---|
| `hrsign-common/src/1192/…/client/CameraRig.java` | 23:19:00 | 1.19.2 两格之后 |
| `HZY Road Signs/src/main/java/…/cache/SignCache.java` | 23:21:22 | 1.20.1-Forge / 1.20.1-Fabric 之后 |
| `HZY Road Signs/src/main/java/…/render/SmallSignPainter.java` | 23:22:47 | 全部六格之后 |
| `HZY Road Signs/src/main/java/…/data/SignContent.java` | 23:25:17 | 全部六格之后 |

⇒ 23:26:04–23:28:31 又补编了五格（1.20.1-Forge 已在 23:25:44 被他处重编，且其 jar 经复核仍是瘦身版：`.bak=0`、216 条目）。
**最终六 jar 全部比活源基线（23:25:17）新**，尺寸如下：

| # | 版本 | 最终 jar 尺寸 | mtime | 条目 | vs release/ 胖 jar | 校验 |
|---:|---|---:|---|---:|---:|---|
| 1 | 1.20.1 Forge | 4,000,751 B | 23:25:44 | 216 | −160,875 B | `.bak=0`、assets=102、保留类 3、已排类 0 |
| 2 | 1.20.1 Fabric | 4,007,382 B | 23:26:37 | 234 | −157,866 B | 同上 |
| 3 | 1.19.2 Forge | 4,010,580 B | 23:27:14 | 235 | −157,130 B | 同上 |
| 4 | 1.19.2 Fabric | 4,218,298 B | 23:27:38 | 242 | −157,150 B | 同上 |
| 5 | 1.21.1 Forge | 4,002,088 B | 23:28:05 | 230 | −157,611 B | 同上 |
| 6 | 1.21.1 Fabric | 4,007,589 B | 23:28:31 | 235 | −157,869 B | 同上 |
| | **合计** | **24,246,688 B (23.12 MB)** | | | **−948,501 B (−926.3 KB / −3.8%)** | |

> 注：§2.3 的「vs release/ 胖 jar」差额里混入了「源码改动带来的几 KB 增长」，所以比 §2.1 的同源对照（−158~−163 KB/格）略小；**纯瘦身收益以 §2.1 为准（−951,725 B）**，两者不矛盾。
>
> ⚠ **活源仍可能继续被编辑**（本轮已在 23:19–23:25 连续发生 4 次）。发布打包前请按 §6 的流程**再重编一次**，并以那一次的 mtime 作为 F5 判据。

### 2.4 为什么 t16 的 PASS 结论仍然适用

`Compare-Object` 显示六格**新增条目 0**、移除项全部是「不可达」条目（15 个从未被加载的资源备份 + 2 个无人引用的类）。也就是说：
**玩家能玩到的东西一个字节没变**，变的是 jar 里少了几份既不会被加载、也没人调用的文件。
⇒ 不需要重跑六版本实机；`docs/test-report.md` §9 的 STABLE 结论继续有效（尺寸数字见 §6 需更新）。

---

## 3. 验证命令（可复跑）

```powershell
Add-Type -AssemblyName System.IO.Compression.FileSystem
# ① 瘦身复核：任意一格
$z=[System.IO.Compression.ZipFile]::OpenRead('C:\Users\hzy\mcstudio\HZY Road Signs\build\libs\HRoadSIGN-0.1.0.jar')
($z.Entries | ? { $_.FullName -match '\.bak' }).Count            # 期望 0
($z.Entries | ? { $_.FullName -match '^assets/' }).Count         # 期望 102
($z.Entries | ? { $_.FullName -match 'JunctionDump|BenchClient' }).Count   # 期望 0
($z.Entries | ? { $_.FullName -match 'AsphaltProbe|BenchHarness|BenchStats' }).Count  # 期望 3
$z.Dispose()

# ② 六格重编（每格）
cd 'C:\Users\hzy\mcstudio\hrsign-1192-forge'; .\gradlew.bat build --console=plain
```

六格构建日志：首轮 `C:\Users\hzy\mcstudio\docs-t23-build.log`（23:19–23:22）、补重编 `C:\Users\hzy\mcstudio\docs-t23-build2.log`（23:26–23:28），均含每格 `BUILD SUCCESSFUL` 与产出尺寸行。

---

## 4. MJ-7 文档修正摘要（`docs/port-matrix.md`）

| 位置 | 改前（与实现不符） | 改后（对齐实现） |
|---|---|---|
| **新增 §1.1** | 无 | 「设计口径 vs 实现口径」六行真状态表：**只有 1.20.1-Forge 带第三方桥接**，其余五格一律本地四相位；每行列出该版本**实际加载的 mixin** |
| §4.1（1.19.2-Forge）Mixin 行 | 「MTR 用 3.2.2（`mtr.data.TrainServer` 在），若玩家装 4.x 则静默失效」——暗示可用 | 改为「**1.19.2 一格都不可用**」：jar 有 3.x，但 **Mixin AP 两头堵**（挂 classpath 报「public target 应写在 value 里」，`value=TrainServer.class` 又在没装 MTR 时崩，不挂则「target could not be found」）⇒ 发布 jar 不带 MTR mixin；引 `hrsign-1192-forge/build.gradle:69-78` + `docs/t9-fix-report.md`，并注明该工程 mixin 配置是空数组 |
| §4.5（1.20.1-Fabric）MTR 行 | 「4.0.5 存在但包名已变 ⇒ 想生效需针对 3.x 或重写 mixin」 | 改为「**本格不启用**」：4.0.5 实测 10342 条目 0 命中 `TrainServer`，jar 内自带 `mtr/libraries/…` 重定位库会污染共享源，固 `build.gradle:40-46` 不挂 classpath |
| §4.6（1.21.1-Fabric）mixin 行 | 「两份 mixin 配置保持 `required:false`，实际不加载」 | 改为「1.21.1 **双端都不带任何第三方 mixin**，`lupai.mixins.json` 只剩自有 `LevelRendererMixin`/`CameraMixin`；1.21.1-Forge 甚至不声明 `MixinConfigs`」（引 `hrsign-1211-forge/build.gradle:132-134`） |
| §5.1 MTR | 「决策建议：锁 MTR 3.x」的 4 条 bullet（隐含 1.19.2 可用） | 换成「**最终实现口径**」六行表（每格是否启用 + 原因 + 证据行号），并把「装 4.x 不崩只是不生效」写明 |
| §5.3 依赖表 MTR / 车流行 | MTR「3.2.2（双）」；车流「只有 forge 1.20.1」 | MTR 改「jar 存在但**桥接不启用**（1.19.2）/ 启用（1.20.1-F）/ 双端不启用（1.21.1）」，并加一句「**得 ≠ 用**」；车流改「**且 1.20.1-Fabric 也没有**，六 jar 里只有 1201-forge 声明那两个 mixin」 |
| §5.4 降级表 | 「关闭 MTR 拦截」（像待办） | 6 条里 4 条标 **✅已落地**（含 1.19.2 MTR AP 不可行、1.20.1-Fabric 不挂 classpath、车流五格无 mixin），删掉已无意义的「MTR 3.x 某版本拿不到」 |
| §7 待实测 ④ | 「MTR 3.x 在 1.19.2 上的 mixin 目标（待测）」 | 改为已完成：`libs/MTR-forge-1.19.2-3.2.2-hotfix-1.jar` 确为 3.x 线（含 `mtr/data/TrainServer`、`mtr/path/PathData`），但 3.2.2 的 `PathData` **无 `getEndingPos()`**，适配稿在 `hrsign-common/scripts/overrides-1192/`；并把 Fabric 4.0.5 的「0 命中」写进「已完成实测」清单 |
| §2 表 41/43 行 | 「其余 5 版必须靠 `required:false` 跳过」 | 改为「实现上只有 1201-forge 的 `lupai.mixins.json` / `lupai-mtr.mixins.json` 声明它们，其余五格配置里根本没有这条」 |

---

## 5. 改动文件清单

| 类型 | 路径 | 说明 |
|---|---|---|
| 构建（6） | `HZY Road Signs/build.gradle` | +exclude（processResources/jar），其余未动 |
| | `hrsign-1201-fabric/build.gradle` | +exclude，新增 `tasks.named('jar', Jar)` 块 |
| | `hrsign-1192-forge/build.gradle` | +exclude |
| | `hrsign-1192-fabric/build.gradle` | +exclude，新增 `tasks.named('jar', Jar)` 块 |
| | `hrsign-1211-forge/build.gradle` | +exclude |
| | `hrsign-1211-fabric/build.gradle` | +exclude，新增 `tasks.named('jar', Jar)` 块 |
| 文档（2） | `HZY Road Signs/docs/port-matrix.md` | MJ-7 修正（8 处 + 新增 §1.1） |
| | `HZY Road Signs/docs/mj6-mj7-fix.md` | 本报告 |
| 证据（2） | `C:\Users\hzy\mcstudio\docs-t23-build.log` | 首轮六格构建日志（23:19–23:22） |
| | `C:\Users\hzy\mcstudio\docs-t23-build2.log` | 补重编五格构建日志（23:26–23:28） |
| **未改** | 任何 `.java` / resources / `gradle.properties` / `mods.toml` | 0 行 |

---

## 6. ⚠ 遗留：`release/` 与三份文档里的数字现已过期（需发布环节重打包）

重编刷新了六格 jar，但 `C:\Users\hzy\mcstudio\release\` 里放的还是**改前**的胖 jar。以下位置必须刷新，否则「发布包仍带 750 KB `.bak`」，MJ-6 等于没生效：

要拷进去的**最终六件**（§2.3）：

```
1.20.1-forge   HRoadSIGN-0.1.0.jar                        4,000,751 B
1.20.1-fabric  HRoadSIGN-0.1.0+mc1.20.1-fabric.jar        4,007,382 B
1.19.2-forge   HRoadSIGN-0.1.0+mc1.19.2-forge.jar         4,010,580 B
1.19.2-fabric  HRoadSIGN-0.1.0+mc1.19.2-fabric.jar        4,218,298 B
1.21.1-forge   HRoadSIGN-0.1.0+mc1.21.1-forge.jar         4,002,088 B
1.21.1-fabric  HRoadSIGN-0.1.0+mc1.21.1-fabric.jar        4,007,589 B
```

| 位置 | 过期内容 | 需要的动作 |
|---|---|---|
| `release\{1.19.2,1.20.1,1.21.1}-{forge,fabric}\*.jar`（6 个） | 改前胖 jar（4,159,699–4,375,448 B） | 用上表 6 件覆盖 |
| `release\SHA256SUMS.txt` | 6 行旧 hash | 重新生成 |
| `release\RELEASE.md` L96–101 尺寸/md5 表、L189 「已有一个 4,161,626 B」 | 旧尺寸/旧 md5 | 按新值更新 |
| `release\DEPLOY-1.20.1-Forge.md` | 引用了旧尺寸 | 同上 |
| `HZY Road Signs\docs\release-audit.md` L98/L131-139（MJ-6 描述）、L193-195（体积差）、L271-274（尺寸/md5） | 现在应记为「已修」并更新数字 | 建议由发布审查任务补一节「MJ-6 已修」 |
| `HZY Road Signs\docs\test-report.md` §6/§8/§9 里的六格尺寸 | 旧尺寸 | 结论不变（见 §2.4），只更新数字或加注 |

> ⚠ 打包前**先确认活源已停止改动**（本轮 23:19–23:25 连续改了 4 次）。若源码又变了，先重编再拷，并以那一次 `build/libs/*.jar` 的 mtime 作为 F5 判据。

建议命令（**未执行**，留给发布环节，避免与打包任务冲突）：

```powershell
$map = @{
 '1.20.1-forge'  = 'C:\Users\hzy\mcstudio\HZY Road Signs\build\libs\HRoadSIGN-0.1.0.jar'
 '1.20.1-fabric' = 'C:\Users\hzy\mcstudio\hrsign-1201-fabric\build\libs\HRoadSIGN-0.1.0+mc1.20.1-fabric.jar'
 '1.19.2-forge'  = 'C:\Users\hzy\mcstudio\hrsign-1192-forge\build\libs\HRoadSIGN-0.1.0+mc1.19.2-forge.jar'
 '1.19.2-fabric' = 'C:\Users\hzy\mcstudio\hrsign-1192-fabric\build\libs\HRoadSIGN-0.1.0+mc1.19.2-fabric.jar'
 '1.21.1-forge'  = 'C:\Users\hzy\mcstudio\hrsign-1211-forge\build\libs\HRoadSIGN-0.1.0+mc1.21.1-forge.jar'
 '1.21.1-fabric' = 'C:\Users\hzy\mcstudio\hrsign-1211-fabric\build\libs\HRoadSIGN-0.1.0+mc1.21.1-fabric.jar'
}
foreach($k in $map.Keys){ Copy-Item $map[$k] ("C:\Users\hzy\mcstudio\release\$k\" + (Split-Path $map[$k] -Leaf)) -Force }
cd C:\Users\hzy\mcstudio\release
Get-ChildItem -Recurse -Filter *.jar | ForEach-Object {
  $h = (Get-FileHash $_.FullName -Algorithm SHA256).Hash.ToLower()
  $rel = $_.FullName.Replace((Get-Location).Path + '\','').Replace('\','/')
  "$h  $rel"
} | Set-Content SHA256SUMS.txt -Encoding ascii
```
