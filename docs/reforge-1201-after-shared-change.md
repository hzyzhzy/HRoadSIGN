# 1.20.1 Forge 重编核查（t25）—— 共享源改动到底有没有进本格

> 生成时间：2026-12-11 23:40（本地）
> 工程：`C:\Users\hzy\mcstudio\HZY Road Signs`（= 1.20.1 Forge，**没有** `hrsign-1201-forge` 这个独立工程，已核实）
> 触发：fabric-1201 在 t22 改了 `hrsign-common/src/{1192,1201,1211}` 的 `CameraRig` / `SignLodRenderer`，补了三个映射体系的候选名（mojmap / Forge SRG / Fabric intermediary）。

---

## 0. 一句话结论

**构建通过、jar 已重出，但「共享源的候选名」并没有进 1.20.1 Forge 的 jar —— 因为本工程根本不编译 `hrsign-common`。**
本工程的 `CameraRig` / `SignLodRenderer` 是**Forge 专用版**（`ObfuscationReflectionHelper` + `ViewportEvent` 事件），只带 SRG 名。
**这对 Forge 生产环境是正确的**（Forge 运行时用的就是 SRG 名），因此不是 MJ-1 的暴露面；但「三个映射体系都在」这条字面验收，在不动源码的前提下无法满足 —— 而 t25 明确禁止我改源码。

---

## 1. 前提核查：本工程到底编译哪份源？

| 检查项 | 结果 | 证据 |
|---|---|---|
| `build.gradle` 是否引用 `hrsign-common` | **否** | 全文只有 `mods { "lupai" { source sourceSets.main } }` 与 `sourceSets.main.resources { srcDir 'src/generated/resources' }`；无 `../hrsign-common`、无 `syncLive*` 任务 |
| 本工程是否有 `com.hzy.lupai.api` 包 | **没有** | `src\main\java\com\hzy\lupai\api` 目录不存在 |
| `hrsign-common/src/1201` 能不能在本工程直接编译 | **不能** | 该版本 `CameraRig` 用 `com.hzy.lupai.api.Refl.methodAny(...)`、`SignLodRenderer` 用 `com.hzy.lupai.api.Refl.field(...)` 与 `com.hzy.lupai.api.GameDirs` —— 本工程没有这些类 |
| 本工程自己的两个文件 | Forge 专用版 | `CameraRig.java` 12-08 03:09:44 / `SignLodRenderer.java` 12-02 00:14:11（**均未随 t22 更新**） |
| 与 `hrsign-common/src/1201` 的差异 | CameraRig **44 行**、SignLodRenderer **31 行** | `Compare-Object` 实测 |

⇒ 共享源改动只到达了 Fabric 三版与（经 `hrsign-common` 的）1192/1211；**1.20.1 Forge 这一格不在其中**。t25 的前提「1.20.1 Forge 也编译这份共享源」不成立。

---

## 2. 构建结果

```
构建前 jar: 4,000,751 B  @ 23:30:01   （216 条目，已含 MJ-6 的 .bak/调试类排除）
gradlew build --console=plain → BUILD SUCCESSFUL in 22s   （9 tasks: 4 executed, 5 up-to-date）
构建后 jar: 4,000,751 B  @ 23:37:58   （尺寸与构建前完全一致 ⇒ 源码未变，构建可复现）
```

- JAVA_HOME = `C:\Users\hzy\.gradle\jdks\eclipse_adoptium-17-amd64-windows.2`（Temurin 17.0.20.1；任务书里的 `C:\Program Files\Java\jdk-17` 本机不存在）
- GRADLE_USER_HOME = `C:\Users\hzy\.gradle`，未加 `--offline`
- 构建前已确认 `run\saves\新的世界\session.lock` 可独占打开（无 runClient 在跑）

---

## 3. javap 证据（对 jar 内 class 直接反编译）

命令：
```powershell
& "$env:JAVA_HOME\bin\javap.exe" -p -c -cp "build\libs\HRoadSIGN-0.1.0.jar" com.hzy.lupai.client.CameraRig
& "$env:JAVA_HOME\bin\javap.exe" -p -c -cp "build\libs\HRoadSIGN-0.1.0.jar" com.hzy.lupai.client.SignLodRenderer
```

| 反射点 | 期望的三个候选 | 本 jar 实际含有的字符串 | 判定 |
|---|---|---|---|
| `Camera.position` | `position` / `f_90552_` / `field_18712` | **`f_90552_`**（仅此一个） | ✗ 只有 SRG |
| `Camera.setRotation` | `setRotation` / `m_90572_` / `method_19325` | **完全没有**（本工程不反射写朝向） | — 不适用 |
| `Options.serverRenderDistance` | `serverRenderDistance` / `f_193765_` / `field_34784` | **`f_193765_`**（仅此一个） | ✗ 只有 SRG |
| `api.Refl.methodAny` | 存在于共享版 | **不存在**（本工程无 `api` 包） | — 不适用 |

javap 原始命中行（节选）：
```
42: ldc_w  #315   // String f_90552_          ← CameraRig
 37: ldc   #102   // String f_193765_         ← SignLodRenderer（onLogin 路径）
 52: ldc   #102   // String f_193765_         ← SignLodRenderer（onRenderStage 路径）
```

---

## 4. 功能影响评估：对 Forge 生产**不构成缺陷**

1. **Forge 运行时用的是 SRG 名**。1.20.1 Forge 生产 jar 里 `Camera.position` 就是 `f_90552_`、`Options.serverRenderDistance` 就是 `f_193765_` —— 本 jar **两个都在**，反射能命中。
2. **朝向根本不走反射**：本工程是
   ```java
   CAM_POS.set(event.getCamera(), curPos);   // ViewportEvent.ComputeCameraAngles
   event.setYaw(curYaw);
   event.setPitch(curPitch);
   applyFovOption();
   ```
   Forge 事件原生提供 yaw/pitch 读写 ⇒ MJ-1 第 2 条（`setRotation` 缺 SRG 兜底）对 1.20.1 Forge **不适用**。
3. MJ-1 第 3、4 条讲的是 **Fabric intermediary**（`field_18712` / `field_34784`）—— 对 Forge 是永远不会用到的死常量。
4. 故：**1.20.1 Forge 不存在 MJ-1 暴露**；缺的只是「三套候选名并存」这一代码统一性。

---

## 5. 要满足字面验收，可选两条路（都不在 t25 给我的权限内）

| 方案 | 工作量 | 代价 |
|---|---|---|
| **A（推荐）** 由 fabric-1201 / port-1192 把候选名移植进本工程这份 **Forge 专用版**：`findField(Camera.class, "f_90552_")` → `{"position","f_90552_","field_18712"}`；`findField(Options.class, "f_193765_")` → `{"serverRenderDistance","f_193765_","field_34784"}`（用 `ObfuscationReflectionHelper.findField` 逐个 try，或引入共享的 `Refl` 小工具） | ~10 行，2 个文件 | 会改动本格源码 ⇒ 需重跑一次 1.20.1 Forge 实机 smoke（当前 PASS 基于 23:30/23:37 的 jar） |
| **B** 把本工程改写为编译 `hrsign-common/src/1201` + 补 `com.hzy.lupai.api` 包 | 大（平台层重构） | 等于把 `HZY Road Signs` 改成「hrsign-1201-forge」，会推翻 t16/t17 已审过的 jar 结构，**不建议** |

**我本轮选了「不动」**：t25 第 5 条明确「不要改任何源码」，且 A 方案一旦落地必须配一次实机复测，不该由重编任务顺手做。

---

## 6. 交付记录

| 项 | 值 |
|---|---|
| jar | `build\libs\HRoadSIGN-0.1.0.jar` |
| 尺寸 | **4,000,751 B** |
| mtime | **2026-12-11 23:37:58** |
| 条目数 | **216**（其中 `.bak` = **0**） |
| pack.mcmeta | 94 B（`pack_format: 15`） |
| 全树最新源码 | `hrsign-common\src\1192\...\PosterLibrary.java` @ **23:35:24** |
| jar 是否晚于全树最新源码 | **是**（23:37:58 > 23:35:24） |
| 本工程内最新源码 | `SignContent.java` @ 19:53:37 |

---

## 7. 复现命令

```powershell
$env:GRADLE_USER_HOME='C:\Users\hzy\.gradle'
$env:JAVA_HOME='C:\Users\hzy\.gradle\jdks\eclipse_adoptium-17-amd64-windows.2'
cd 'C:\Users\hzy\mcstudio\HZY Road Signs'
.\gradlew.bat build --console=plain

# 三套候选名核对（本格应有：仅 f_90552_ / f_193765_）
& "$env:JAVA_HOME\bin\javap.exe" -p -c -cp "build\libs\HRoadSIGN-0.1.0.jar" com.hzy.lupai.client.CameraRig | Select-String 'position|field_18712|f_90552_|setRotation|m_90572_|method_19325'
& "$env:JAVA_HOME\bin\javap.exe" -p -c -cp "build\libs\HRoadSIGN-0.1.0.jar" com.hzy.lupai.client.SignLodRenderer | Select-String 'serverRenderDistance|f_193765_|field_34784'
```

---

# 二、C:\Temp 临时文件治理（captain 追加，并入 t25）

> 追加时间：2026-12-12 00:10（本地）
> 定性来源：t26 查明 `C:\Temp` 里 26.82 MB 的 tmp **精确等于 MTR jar 内 `assets/mtr/font/noto-serif-cjk-tc-semibold.ttf`**，且 MTR 的 `mtr/Patreon` 会把 `ImageIO.setUseCache` 覆盖回 true（JVM 全局静态）。lupai 自己也有一处 `Font.createFont(InputStream)` 会产生同尺寸副本。

## 2.1 三处改动

| # | 文件 | 改动 |
|---|---|---|
| ① | `client/SignDataProvider.java` | 新增 `loadBuiltinFont()`：先把 `assets/lupai/font/sign.ttf` 解压到 `config/lupai/fonts/sign.ttf`（幂等，不存在或长度 0 才写），再用 **`Font.createFont(int, File)`** 加载。原 `Font.createFont(int, InputStream)` 整个替换掉。 |
| ② | `Lupai.java`（构造器） | 临时文件清理从「删 24 小时前的」改成**按总量触发**：文件数 > 200 **或** 总大小 > 2 GB → 按 mtime **从旧到新**删到阈值以内；**最近 5 分钟**内改过的跳过。启动时跑一次。 |
| ③ | `client/ClientSetup.java` | 新增 `ClientTickEvent` 监听：每 **60 秒**（1200 tick）重新 `ImageIO.setUseCache(false)`，对抗 MTR 把它覆盖回去。 |

## 2.2 改前 / 改后实测（同机、同 run/mods、都带 MTR 61.5 MB）

**A 轮 = 改前**（jar 23:37:58，旧字体代码）
- 起点（23:55:35 退出后）：**8 个 / 66.7 MB**
- 进世界 → `/setblock` 放 2 块大牌 → 客户端运行中实测：**9 个 / 68.7 MB**
- **新增 `+~JF5209093199394283801.tmp` = 2,093,036 B @ 23:57:09**（正是放牌那一刻）
- 对照：`src/main/resources/assets/lupai/font/sign.ttf` = **2,093,036 B** ⇒ **字节数完全相同**，铁证这一个是 lupai 自己的字体副本

**B 轮 = 改后**（jar 00:03:38，三处改动全在）
- `config/lupai/fonts/sign.ttf` 首次解压成功：**2,093,036 B @ 00:05:09**（与源一致）
- 同样的操作（进世界 → 放 2 块大牌 → 截图）后实测：**9 个 / 68.7 MB**，最新文件仍是改前的 23:57:09 ⇒ **新增 0 字节 / 0 个**
- 牌面渲染截图对照：改前与改后完全一致（「南S / 幸福巷 120m / 黄远大道 400m / 中央北路 290m / 高穗大道 / 人民东路 330m 解放西路」），中英文都正常

## 2.3 结论

- **lupai 侧已从源头消除临时文件产生**：每启动一次少一个 2,093,036 B 的 `+~JF*.tmp`。
- **MTR 那 26.82 MB 一路**仍会产生（不是 lupai 的代码），但 ② 的「按总量清理」会在启动时把超阈部分从旧到新删掉，③ 的 60 秒重设能把被覆盖的窗口压到 ≤60 秒。
- 净效果：增长曲线由「只增不减」变成「超阈即回落」。单次运行内的峰值仍受 MTR 影响，属跨模组问题，需上游修。

## 2.4 复现 / 复核命令

```powershell
# 改后应只有 9 个、且最新文件早于本次运行开始时间
Get-ChildItem 'C:\Temp' -Filter '+~JF*.tmp' | Sort-Object LastWriteTime -Descending |
    Select-Object Name, Length, LastWriteTime -First 5

# 字体副本（首次运行才会出现，期望 2093036）
Get-Item 'C:\Users\hzy\mcstudio\HZY Road Signs\run\config\lupai\fonts\sign.ttf' |
    Select-Object Length, LastWriteTime
```

## 2.5 追加实测（00:16 复核）与一个**比 sign.ttf 大两个数量级**的发现

### ② 启动清理阈值：已实测生效
造 250 个假的 `+~JF*.tmp`（各 1 KB、mtime 设成 30 分钟前）→ 起客户端 → 日志出现：

```
[00:16:22] [modloading-worker-0/INFO] [com.hzy.lupai.Lupai/]:
[lupai] ImageIO 临时文件超阈（>200 个 或 >2GB）⇒ 从旧到新清理 200 个，释放 0 MB，剩余 309 个 / 244 MB
```

⇒ 阈值触发、从旧到新、删 200 个都按设计执行；「剩余 309」是**本次启动自身又产生了 ~259 个**字体临时文件（见下）。

### ⚠ 新发现：真正的大头不是 sign.ttf，是 **AWT 字体管理器初始化**
- 一次 12 分钟的运行里，`C:\Temp\+~JF*.tmp` 从 **9 个 / 68.7 MB → 458 个 / 898.8 MB**，全部集中在 `00:06:21–00:10:52`。
- 取任意一个文件读头 16 字节：`00 01 00 00 00 0A 00 80 00 03 00 20 4F 53 2F 32` → 尾部是 ASCII **`OS/2`** ⇒ 这是 **TrueType 字体表**，不是 PNG。⇒ 这 458 个都是「字体流被复制到临时目录」。
- 排除 lupai 自己的枚举：本轮日志里**没有** `[lupai] 系统字体共 N 个`（说明 `FontLibrary.systemFamilies()` 没被调用）；项目里 `createFont` 也只有 3 处，其中 2 处本来就是 File 版、剩下 1 处（sign.ttf）已被本次改掉。
- 本机规模：`InstalledFontCollection` = **431 族**，`C:\Windows\Fonts` = **719 个文件**。458 这个量级与之吻合。
- 结论：**JDK 的 AWT 字体管理器一旦被初始化，就会把本机字体整个读一遍**，每读一个字体流就在 `%TEMP%` 落一个 `+~JF*.tmp`。进程里第一次用到 AWT 字体（`Font.createFont(...)`、`new Font(...)`、`GraphicsEnvironment` 任一）都会触发 —— lupai 与 MTR 都在其中，MTR 的 26.82 MB 字体只是 458 条里的一条。
- 这一条**不是 lupai 单方面能消掉的**（要么完全不初始化 AWT 字体，等于废弃「每块牌可选系统字体」这个功能；要么接受 JDK 行为）。可行的兜底就是 ② 的启动清理。

### 干净退出 vs 非干净退出（解释了「12.4 GB 从哪来」）
- 一次**正常 quit**：temp 归 **0**（JDK 的 `deleteOnExit` 生效）。
- 一次**被强杀 / 崩溃**：temp 全部留下（上一条 458 个就是这样留下的，quit 后仍剩 311 个 / 245 MB）。
⇒ 堆积只在「非干净退出」这条路径上累积，与 captain 查到的现象一致；② 就是为这条路径兜底的。

### 给 captain 的建议（需决策，不在本轮权限内）
1. 若要**从源头**消除 AWT 那一批，唯一干净的做法是「客户端不初始化 AWT 字体」—— 代价是「每块牌自选系统字体」功能要退回两种（内置 / 少量白名单字体，白名单用 `Font.createFont(File)` 加载）。这是功能取舍，需用户点头。
2. 否则维持现状：② 的阈值清理足够防住 GB 级堆积（阈值 200 个 / 2 GB，可随时调小）。


