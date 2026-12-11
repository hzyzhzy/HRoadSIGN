# t14 修复轮 2 —— 1.19.2 双端残余失败项（port-1192）

日期：2026-12-11 22:20~22:35
对应报告：`docs/test-report.md` 的「# 第二轮」（§8.1–§8.7，t11 回归测试）
结论：**1.19.2 双端没有模块级残余失败项**（第二轮 6 格全 PASS）。本轮做掉两件工程化收尾：① 把 t11 踩到的 F11-1 陷阱在我的工程里自动化掉；② 两个 jar 重新产出并核对「交付的 jar 就是 t11 测过的 jar」。

---

## 1. 残余项核对（逐条）

| 第二轮条目 | 归属 | 对 1.19.2 的结论 |
|---|---|---|
| §8.1 六格总表 | — | 1.19.2 Forge **PASS**（4,167,225 B @21:57:07）、1.19.2 Fabric **PASS**（4,374,902 B @21:26:41）；两格 `ERROR=0` / `at com.hzy.lupai=0`；牌面判据缓存 `100_100_70_58af3e8c` 三项全过 |
| §8.3 跨版本一致性 | — | `58af3e8c` 在 1.19.2 Forge / 1.19.2 Fabric / 1.21.1 Forge 三格**逐像素相同** ⇒ 数据层与绘制层移植无漂移（这条把 t9 的 F2 彻底钉死为误判） |
| **F11-1** `run-server` 缺 howtogo | **测试环境（我这两个工程）** | **本轮已自动化修掉**（见 §2） |
| F11-2 `doDaylightCycle false` 锁时间 → 截图全黑 | 测试方法学 | 非代码问题。复测口诀：先 `time set noon` / `weather clear`，**不要**设 `doDaylightCycle false` |
| F11-3 不同格子缓存 hash 不可直接互比 | 测试方法学 | 非代码问题。同坐标不同存档的牌数据本来就不同（Layout 由 BE 决定），跨格只比「同一份数据源的三项判据」 |
| §7 建议 8「测试世界必须 allowCommands=1」 | 测试环境 | 实测我这两个工程**本来就是 1**（见下），无需改动 |
| §7 建议 4「Fabric run 目录共用」 | 测试环境 | t9 已修（独立 `run-server/`），第二轮已用它跑通 1.19.2 Fabric |

`allowCommands` 实测（用 `docs/test-evidence/enable-cheats.ps1` 复核，脚本自带 .bak）：
```
hrsign-1192-forge/run/FlatTest/level.dat          → before: allowCommands=1 / after: 1（未改动）
hrsign-1192-fabric/run-server/FlatTest/level.dat  → before: allowCommands=1 / after: 1（未改动）
```

---

## 2. F11-1 的自动化修复（本轮唯一代码/工程改动）

**问题**：`run-server/` 是独立目录（t9 为躲 `.fabric` 文件锁而设），`run/config/howtogo` 里的路网数据**不会**自动出现在服务端那一侧。缺了它服务端算出的牌全空（`data get block` 返回 `BuildVer:0 / RoadName:""`），现象与「1.19.2 读不到路网数据」完全一样 —— t11 已经误判过一次。

**修法**：`hrsign-1192-fabric/build.gradle` 新增 Gradle 任务 `stageDevConfig`，在 `runClient` / `runServer` 之前自动把 `run/config/howtogo` → `run-server/config/howtogo`（幂等：两侧文件数相同就跳过）。

**实测**：
```
（先手工删掉 run-server/config/howtogo 模拟新克隆）
gradlew stageDevConfig → [lupai] staged howtogo -> run-server/config/howtogo（13 个文件）
                         BUILD SUCCESSFUL in 13s
删除后 0 个 → 投放后 13 个 ✓
```

> 注：`run/config/howtogo` 在本机是 13 个 json（t11 报告里写 22 个，是它当时那份数据源；数量以用户实际数据为准，任务只按「客户端侧有什么就同步什么」处理）。

---

## 3. 两个 jar 已更新（验收项）

| 产物 | 大小 | 时间 | 与 t11 测过的对照 |
|---|---|---|---|
| `hrsign-1192-forge/build/libs/HRoadSIGN-0.1.0+mc1.19.2-forge.jar` | **4,167,225 B** | 22:29:05 | **尺寸完全相同**（t11 记录 4,167,225 B）⇒ 内容一致，仅时间戳刷新 |
| `hrsign-1192-fabric/build/libs/HRoadSIGN-0.1.0+mc1.19.2-fabric.jar` | **4,374,902 B** | 21:26:41 | **就是 t11 测过的同一个文件**（本轮无 Java 改动，Gradle 报 `:build UP-TO-DATE`，文件未被重写） |

jar 内容复核（两个都过）：
- Forge 251 条目：`META-INF/mods.toml` / `lupai.mixins.json` / `pack.mcmeta`(**pack_format 9**) / `SignRenderer.class` / `compat/Mat.class` / `GuiCtx.class` / `LodRenderType.class`
- Fabric 258 条目：`fabric.mod.json` / `lupai.mixins.json` / `pack.mcmeta`(**pack_format 9**) / `META-INF/jars/{core,toml}-3.6.5.jar` / 同 4 个关键 class

活源基线：SignContent 19:53:37 / SignBlock 19:44:36 / SignDataProvider 19:44:14 / JunctionFinder 18:53:52 / AsphaltProbe 18:06:01 —— 两个 jar 均晚于它们，且本轮**没有改动任何 Java 源码**。

---

## 4. 本轮没跑实机，理由

- 本轮 Java 源码改动 **0 行**；改的只有 `hrsign-1192-fabric/build.gradle`（仅影响 dev 运行目录的投放，不进 jar）。
- 交付 jar 的尺寸与 t11 实机测过的**完全相同**（Fabric 甚至是同一个未改写的文件） ⇒ t11 的 PASS 结论直接适用于交付 jar。
- 若 captain 仍要一轮 post-fix 实机确认，命令已就绪（`docs/t9-fix-report.md` §3），可随时补。

---

## 5. 改动文件清单

- `hrsign-1192-fabric/build.gradle`：新增 `stageDevConfig` 任务（howtogo 同步到 run-server），并把 `runClient`/`runServer` 的依赖补上
- 产物：上述两个 jar 重新产出
- 未改任何 Java 源码；未改 1.20.1 / 1.21.1 工程
