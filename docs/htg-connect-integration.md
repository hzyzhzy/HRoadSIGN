# howtogo-connect（问道互联）共建模式路网读取（t13）

> 适用：1.20.1-Forge 活源（`HZY Road Signs`），联动 howtogo 0.2.3 + howtogo-connect 0.2.8。
> 目标：共建模式下 howtogo 不再写本地路网 json 时，lupai 也能读到最新路网；没装时行为不变。

## 1. 现象与根因

- 现象：服务器已开共建，howtogo 里改名/加路后 lupai 路牌不更新。
- 证据：客户端 `config/howtogo/mp_hzymtr.space/minecraft_overworld.json` 停在进入共建那一刻（02:49:56），之后编辑只有 htg 的网络增量，不再写这个文件；lupai 旧数据源只读文件。
- howtogo-connect 是**服务器权威**：
  - 服务端 `io.github.moshushimjs.htgconnect.server.ServerRoads.LIVE`：`Map<String /*维度id*/, bili.dongsz.howtogo.road.RoadNetwork>`（按维度存，同时落 `config/htg_connect/server_network.json` / 文件）。
  - 客户端 `bili.dongsz.howtogo.client.RoadStore.get()`：客户端内存路网；`ClientCoBuild.onDelta` 收到服务器增量后直接改这份 `RoadNetwork`。
  - `client_roads.json` 里只有 decision/versions，没有路网数据。

## 2. 数据源优先级（全进程一致）

| 顺序 | 条件 | 来源 | 指纹前缀 |
|---|---|---|---|
| 1 | `ServerRoads.LIVE` 非空且含当前维度 | `howtogo-connect ServerRoads.LIVE[<key>]` | `mem:htg-server:<key>:...` |
| 2 | howtogo 内存路网有节点/路段 | `howtogo RoadStore.get()` | `mem:howtogo-store:<dim>:...` |
| 3 | 上面都不可用 / 类缺失 / 空路网（0 节点且 0 路段） | **原文件逻辑不变**：`config/howtogo/**/minecraft_overworld.json` | 原 `size-mtime` |

- 维度键兼容：`minecraft:overworld`、htg `Dimensions.fileStem` 形式 `minecraft_overworld`、裸 `overworld`；`dimensionId == null` 时若 LIVE 只有一个条目就用它，否则试 overworld 三个候选。
- 单人集成服里客户端与服务端同 JVM：`ServerRoads.LIVE` 可用时**两边都用它**（不会一边 mem-server 一边 mem-store 互相顶掉 `loadedFp`）；`LIVE` 空时（未进共建）由 `RoadStore.get()` 供数；只有 howtogo 没装（或全不可用）才读文件。

## 3. 实现（改动文件）

### 3.1 新增 `data/HowtogoBridge.java`（纯反射，可选）

- 不 import howtogo / htg 任何类：`Class.forName` + `Field/Method`，失败/异常一律返回 null → 调用方走文件。
- 只读，不改第三方内存对象。
- 转换（与 `RoadNet.parse(json)` 用到的字段完全一致）：
  - `RoadNetwork.nodesSnapshot()`（旧版回退 `nodes()`）→ `RoadNode`：`id(), x(), y(), z()` → `new RoadNet.Node(id, x, y, z, "")`。
    `RoadNode.type()` lupai 的 `RoadNet`/`JunctionFinder` 完全没用到，不搬。
  - `RoadNetwork.segmentsSnapshot()`（旧版回退 `segments()`）→ `RoadSegment`：`id(), fromNode(), toNode(), name(), oneWay(), y()` → `new RoadNet.Seg(...)`。
  - 与 `HowtogoBridge` 同在 `com.hzy.lupai.data` 包，直接调用包内的 `RoadNet.of(nodes, segs)` 与 `Node/Seg` 构造器，不改 `RoadNet` 可见性、不经过 JSON 文本。

### 3.2 内容指纹与变化检测（关键）

- `RoadNetwork.revision()` **不可全信**：`ClientCoBuild.onDelta` 应用服务器增量时只调用 `RoadStore.markDirty()/refreshKnown()`，不递增 revision（`setName` 等 setter 也不递增）；只靠 revision 会漏掉「客户端收到改名」。
- 指纹：`mem:<srcTag>:<dimensionId>:<节点数>:<路段数>:<内容哈希>`。
  - 内容哈希：每个节点对 `id,x,y,z`、每个路段对 `id,from,to,name(逐字符),oneWay,y(doubleToLongBits)` 做 FNV‑1a 再乘常数**按元素相加**（与 map 迭代顺序无关）；只覆盖 lupai 真正使用的字段（改节点名不会导致无谓重载）。
- 每次只读快照比指纹；指纹相同直接返回缓存的 `Snapshot`（不重复构造 `RoadNet`）。`SignContent.loadedFp` 存该指纹。

### 3.3 `data/SignContent.java`

- 新增入口：
  - `ensureLoadedForDimension(List<Path> roots, String worldKey, String dimensionId)`（沿用当前 `surfaceProbe`；SignBlock / SignDataProvider 用）。
  - `ensureLoaded(List<Path> roots, String worldKey, SurfaceProbe probe, String dimensionId)`。
  - 旧的 2 参 / 3 参 `ensureLoaded` 原样保留（`dimensionId=null`）。
- `ensureLoaded(...)` 内：
  1. `HowtogoBridge.snapshot(dimensionId)` 非空 → `fp = mem.fingerprint`，不调用 `findDataFile`；
  2. 否则走原 `findDataFile` / `fingerprint(Path)` 逻辑（仅警告文案补「内存路网源不可用」）。
  3. `fp` 变化时：一切照旧 —— 渲染线程只设 `PENDING_RELOAD` 返回旧数据；服务端线程真正 `new JunctionFinder(roadNet).findAll()`；成功后 `dataRev++`（→ `cacheTag()` 变 → 已放置牌在下一次 ticker 检查时 `fillContent` 重新计算并 sync）；清 `LIVE_Y` 等缓存；日志 `来源=howtogo-connect ServerRoads.LIVE[...]` 或 `howtogo RoadStore.get()`。
  4. 内存源时 `loadedFile = null`（`dataFile()` 返回 null）；不回退读文件，除非内存源消失。
- 未改 `BUILD_VER`（仍 69）：数据变化由现有 `dataRev` 自动触发全量重算，无需靠 BUILD_VER 换代；原有文件路径的指纹/重载语义不变。

### 3.4 `block/SignBlock.java`

- 新增 `dimensionIdOf(Level)`：`level.dimension().location().toString()`。
- 三处改传维度：ticker 每 16 tick 嗅探（原 `ensureLoaded(r2,w2[0])`）、`reloadRoadNet(Level)`、`fillContent(Level, ...)` → `SignContent.ensureLoadedForDimension(..., dimensionIdOf(level))`。

### 3.5 `client/SignDataProvider.java`

- `ensureLoaded()` 取 `Minecraft.getInstance().level.dimension().location().toString()`，调 `SignContent.ensureLoadedForDimension(roots, worldKey, dimensionId)`。

## 4. 验证

### 4.1 编译

```
cd C:\Users\hzy\mcstudio\HZY Road Signs
.\gradlew.bat build --console=plain
# BUILD SUCCESSFUL in 31s
```

产物：`HZY Road Signs/build/libs/HRoadSIGN-0.1.2-1.20.1forge.jar`
- 大小 **7,247,372 B**，mtime **2026-12-20 03:47:31**，MD5 **`746E101331F01FD2C7C044C68E2DF6FF`**
- jar 内含 `com/hzy/lupai/data/HowtogoBridge.class` 与 `HowtogoBridge$Snapshot.class`。
- ⚠ 该 jar 由活源当前快照构建，除 t13 外还包含用户 12-20 凌晨在活源里的 0.1.2 后续内容（GantrySignEditorScreen 等）；**未部署到用户游戏**。

### 4.2 离线自测（真实 jar，无 Minecraft 启动，不读写存档）

测试程序：`C:\Temp\t13-bridge-test\TestBridge.java`，classpath = 产物 jar + `howtogo-connect-forge-1.20.1-0.2.8.jar` + `howtogo-forge-1.20.1-0.2.3.jar` + gson。
用 howtogo `RoadNetwork.addNode/putSegment` 造 2 节点 + 1 路段（`RoadSegment(id, RoadClass, y, vertexCapacity)`，再 `setFromNode/setToNode/setName/setDirection`），反射塞进真实 `ServerRoads.LIVE`。

结果（全部 PASS）：

```
[1] 空 LIVE -> snapshot = null
[2] 注入 LIVE[minecraft:overworld] -> snapshot=howtogo-connect ServerRoads.LIVE[minecraft:overworld]
    fingerprint=mem:htg-server:minecraft:overworld:minecraft:overworld:2:1:58fbb813eee91481
    nodes=2 segs=1
    node: id=1 x=0.0 y=64.0 z=0.0
    seg : id=7 from=1 to=2 name=人民路 oneWay=true y=64.0
[3] 再取同内容 -> 缓存同实例=true fp同=true
[4] setName 后 rev=3->3 fpChanged=true newName=人民大道
[5] 其他维度(无条目) -> null
[6] key=minecraft_overworld -> howtogo-connect ServerRoads.LIVE[minecraft_overworld]
[7] dimensionId=null 且唯一条目 -> howtogo-connect ServerRoads.LIVE[custom:dim]
[8] 清空 LIVE -> null
ALL BRIDGE CHECKS PASSED
```

重点：`[4]` 证明 **revision 不变（3→3）时靠内容哈希仍能检测改名**；`[5]/[8]` 证明源不可用时返回 null 走文件回退。

### 4.3 实机验证（未做，如实标注）

- 本轮**没有**启动/重启用户 HZYMTR，也没有写任何用户存档/配置；没有用 dev 实例模拟共建（dev 没有装 htg 且需要第二客户端/服）。
- 待用户/测试同学在已装 htg 的客户端验证：
  1. 进入已开共建的服务器，查看日志应出现 `路网已载入：… 来源=howtogo-connect ServerRoads.LIVE[...]`（服务端/单人集成）或 `来源=howtogo RoadStore.get()`（多人客户端）。
  2. 共建里改一条路名 → 约 0.8–1 秒内服务端 ticker 检测到指纹变化、`dataRev++` → 路牌重算同步；或 `/lupai junction` / `/lupai signal` 输出随新路名变化。
  3. 退出共建 / 卸载 howtogo → 日志来源回到原文件路径，行为与旧版一致。

## 5. 回滚 / 排错

- 卸载 htg 或未进共建时：自动回退文件（不需要改配置）。
- 若日志 `来源=` 仍是文件而 htg 已开共建：检查 `ServerRoads.LIVE` 是否为空（需服务器已 enterCoBuild）、当前维度 key 是否匹配（已兼容三种写法）；看是否有 `HowtogoBridge` 反射异常（当前 catch 不打印异常，可临时加日志）。
- 回滚代码：删除 `data/HowtogoBridge.java`，还原 `SignContent.ensureLoaded`（恢复原 3 参逻辑）、`SignBlock` 三处调用与 `SignDataProvider` 一处调用即可（以上改动独立于 0.1.2 的其他文件）。
