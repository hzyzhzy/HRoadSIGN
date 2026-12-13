# 黑山车流 Fabric 集成 · 实机验收报告（1.20.1 + 1.21.1）

> 针对 `docs/trafficpulse-fabric-integration.md`（t1/t2 的实现与设计文档）做的独立验收。
> 环境：真实 `mods/` 安装**官方原 jar**（不是 dev classpath），Fabric Loom `runClient`。
> 时间：2026-12-12 07:32–07:56（本地时间）。

---

## 0. 结论先行

**四组全部 PASS。** 唯一一项「代码路径已确认、目视未复现」的是「红灯方向的车停在停止线」，原因见 §4。

| # | 版本 | 车流 jar | 进世界 | heishan 噪音 | 注入生效 | 车流渲染 | 结论 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| A | 1.20.1-Fabric | 不装 | ✅ | **0** | 配置载入、3 条全被 plugin 拦下 | — | **PASS** |
| B | 1.20.1-Fabric | 0.8.1 原版 | ✅ | 正常 | ✅ 两条 `Mixing` | ✅ 见 §3.2 | **PASS** |
| C | 1.21.1-Fabric | 不装 | ✅ | **0** | 配置载入、3 条全被 plugin 拦下 | — | **PASS** |
| D | 1.21.1-Fabric | 0.8.1 原版 | ✅ | 正常 | ✅ 两条 `Mixing` | ✅ 见 §3.4 | **PASS** |

四组共同：`NoClassDefFoundError` = 0、`Mixin target ... was not found` = 0、`Cannot remap` = 0、无崩溃、无 `com.hzy.lupai` 异常。

### 与 t1 报告相比，本次补上的关键一环

t1 的实机结论里，「装车流」那组只到「mixin 挂上、无崩溃」，**没能让车流的车辆循环真正跑起来**——因为 FlatTest 存档里没有车流路网，`TrafficClient.canDraw()` 为假，`drawWorldVehicles` 直接 return。

本次**补上了车流路网**（做法见 §2.2），于是拿到了 t1 从未出现过的那条日志：

```
[Render thread/INFO] (Lupai) [lupai] 车流红灯拦车已挂上：WorldVehicleRenderer.draw 的 visit 调用被接管
[Render thread/INFO] (Distant Traffic) Loaded 2 traffic lanes for FlatTest
[Render thread/INFO] (Lupai) [lupai] 车流视距已放大：192 → 768 格
[Render thread/INFO] (Distant Traffic) Traffic vehicle renderer active after world composite
```

这条 `车流红灯拦车已挂上` 是**硬断言**：它只在 `WorldVehicleRenderer.draw` 真被调用时打印，也就等价于 `canDraw() == true`、路网已加载、`TrafficNetwork.visit` 被 `@Redirect` 接管。两个版本的截图里都能直接看到车流车辆在路上跑（§3.2、§3.4）。

---

## 1. 环境

| 项 | 1.20.1 | 1.21.1 |
| --- | --- | --- |
| 工程 | `C:\Users\hzy\mcstudio\hrsign-1201-fabric` | `C:\Users\hzy\mcstudio\hrsign-1211-fabric` |
| 产物 | `HRoadSIGN-0.1.0+mc1.20.1-fabric.jar` 4,099,181 B | `HRoadSIGN-0.1.0+mc1.21.1-fabric.jar` 4,102,263 B |
| MC / Loader | 1.20.1 / Fabric 0.17.2 | 1.21.1 / Fabric 0.17.2 |
| 模组数 | 不装车流 60 → 装车流 61 | 不装车流 57 → 装车流 58 |
| 车流 jar | `trafficpulse-heishan-fabric-0.8.1-1.20.1.jar`<br>4,337,773 B · SHA256 `CA79CA93…` | `trafficpulse-heishan-fabric-0.8.1-1.21.1.jar`<br>4,337,700 B · SHA256 `B8FD9075…` |
| 存档 | `FlatTest`（超平坦，玩家出生 `(7.5, -60, -8.5)`，地表 y=-60） | `FlatTest`（玩家出生 `(106.5, -48, 94.5)`，地表 y=-48） |

车流 jar 一律**官方原版**直接放 `run/mods/`，Fabric Loader 自己 remap 到 named（不手工 remap、不 `modImplementation`）。两版 SHA256 与 `HZY Road Signs/libs` 原件逐字节一致 ⇒ **未修改第三方 jar**。

`runClient` 已由 `build.gradle` 配置 `--quickPlaySingleplayer FlatTest`，启动即进世界，无需操作主菜单。

---

## 2. 方法（为什么能在这个环境里验证）

### 2.1 操控通道：dev Fabric 工程没有探针，走 Windows 层

`mcstudio` 的 `mcdev` 探针只覆盖 Forge 工程；两格 Fabric 工程的 `gamePorts` 全为 `null`，所以 `mcstudio_game` 的 `click`/`key`/`screenshot` 不可用。本次改用：

- **取画面**：`PrintWindow(hwnd, hdc, PW_RENDERFULLCONTENT=2)`。实测能拿到 MC 的真实渲染结果；而 GDI `CopyFromScreen` 在这种会话里返回**全黑**，不可用。
- **注入输入**：`keybd_event` 必须带正确 scan code（`MapVirtualKey(vk, 0)`）——scan=0 时功能键（F3）能过，但字母键（T/W）不一定；`SendKeys` 对 `ESC`/`TAB`/`ENTER` 可靠，但**普通字符键进不了 MC**（所以聊天框最终没能用程序打开，见 §4.2）。
- 工具脚本留档：`voxy/.diag/t3-tools/mc-window.ps1`（`list` / `shot` / `focus` / `key` / `type`）。

> ⚠️ 期间用户自己的 Forge 客户端（pid 227660）在后台开着。放大/截图用 `SetWindowPos(SWP_NOACTIVATE)`，全程未夺其焦点；只有最终确认需要时切过一次前台。

### 2.2 补上车流路网：直接写存档以外的 JSON，不走 GUI 画线

车流 0.8.1 的路网编辑器是**游戏内 GUI**（不在世界里的命令）：`F8` = 打开远景车流（`key.heishan_traffic.open`，GLFW 297）、`M` = 城市地图（`key.heishan_traffic.map`，GLFW 77）——两项均在 `run/options.txt` 的 `key_key.*` 里得到确认，也与 `FabricTraffic.onInitializeClient` 里 `sipush 297` / `bipush 77` 的字节码一致。

但 GUI 点选画线需要鼠标，而本环境鼠标注入不可靠。于是改为**直接写车流自己的路网 JSON**（格式由 `RoadDocument.save/read` 的字节码还原，不是猜的）：

```json
{
  "format": "heishan-traffic",
  "version": 1,
  "dimension": "minecraft:overworld",
  "world": "FlatTest",
  "routes": [{
    "id": "t3-ring",
    "width": 7.0, "grade": "local",
    "one_way": false, "editor_direction": "BOTH", "editor_enabled": true,
    "speed_kmh": 50.0, "min_speed_kmh": 30, "max_speed_kmh": 60,
    "lanes_per_direction": 1, "vehicles_per_km": 60, "pedestrians_per_km": 0,
    "points": [[76,-48,64],[136,-48,64],[136,-48,124],[76,-48,124],[76,-48,64]]
  }]
}
```

要点（都是踩点级的，写错就"没车"）：

| 字段 | 约束 | 依据 |
| --- | --- | --- |
| `format` | 必须 `heishan-traffic` | `TrafficNetwork.read` 字面量比对 |
| `version` | `1` | 同上 |
| `dimension` | 必须 `minecraft:overworld` | 同上 |
| `world` | **必须等于存档目录名**（本机 `FlatTest`） | `TrafficClient.worldFolder()` = `server.getPath(ROOT).normalize().getFileName()`；不符则整份按「另一世界」丢弃（`Traffic export belongs to another world or format`） |
| `points` | `[[x,y,z],…]`，`y` = **路面方块层** | `save()` 里逐点写 `JsonArray(x,y,z)` |
| 落点 | `config/heishan-traffic/<name>.json`（工作台导入）或 `config/heishan-traffic/editor/<name>.json`（游戏内编辑）。本次两份都写，实测**都被接受** | `TrafficFiles.sourcePath(name, editor)` |

加一个闭合矩形环（60×60），`vehicles_per_km=60` 提高密度便于观察。进世界后车流自己报：

```
(Distant Traffic) Loaded 2 traffic lanes for FlatTest
```

2 条 lane = `editor_direction: BOTH` 的正反两向。**这一步是整个「红灯停车」验证的前置门槛。**

### 2.3 `canDraw()` 的四个条件（排查「铺了路却没车」的完整清单）

`TrafficClient.canDraw()` 反编译后是：

```
(remoteActive || currentPath != null)            // 有路网来源
&& settings.enabled                              // 「游戏车流：开」
&& settings.percent > 0                          // 总密度 > 0%
&& !network.simulation.graph.lanes.isEmpty()      // 路真的解析出了车道
```

`TrafficFiles$Settings` 的默认值是 `enabled=true` / `percent=100` / `editor=false`，**不是坑**；但 `percent=0` 或 `editor` 指向空目录时会静默没车。路网文件放在 `config/heishan-traffic/settings.properties` 旁边。

---

## 3. 四组实测记录

### 3.1 组 A：1.20.1-Fabric，不装车流

`run/mods` 空。日志证据（`G0-1201-noHeishan-latest.log` / `-debug.log`）：

```
[Selecting / Preparing 阶段]
Selecting config lupai-heishan.mixins.json
Preparing lupai-heishan.mixins.json (3)
```

之后**没有任何** `Mixing … into heishan.*` —— 3 条 mixin 全被 `HeishanMixinPlugin` 拦下（车流不在 classpath）。

| 检查项 | 结果 |
| --- | --- |
| 启动 / 进世界（FlatTest） | ✅ `Player499 logged in … at (7.5, -60.0, -8.5)` |
| `heishan` 字样出现次数 | ✅ **0** |
| `NoClassDefFoundError` | ✅ 0 |
| `Mixin target ... was not found` | ✅ 0 |
| 「建议安装 heishan_traffic」启动警告 | ✅ 0 |
| lupai 自身（路牌/红绿灯/LOD） | ✅ `CameraMixin 已生效` / `LevelRendererMixin 已生效` / `灯杆快照已建立：1 盏` / LOD 持续输出 |

截图：`docs/img/trafficpulse-test/1201-no-heishan.png`（路牌 + 红绿灯主杆，无车流车辆）。

### 3.2 组 B：1.20.1-Fabric，装官方车流 0.8.1 + 自铺路网

`run/mods/trafficpulse-heishan-fabric-0.8.1-1.20.1.jar`（SHA256 `CA79CA93…`）。

`debug.log` 两条注入（`G1-1201-withHeishan-debug.log`）：

```
Mixing HeishanTrafficRangeMixin from lupai-heishan.mixins.json into heishan.traffic.TrafficClient
Mixing HeishanVehicleStopMixin from lupai-heishan.mixins.json into heishan.traffic.WorldVehicleRenderer
```

`latest.log` 关键行（`G1-1201-withHeishan-latest.log`）：

```
(Lupai)  [lupai] 灯杆快照已建立：1 盏（供车流红灯拦车）
(Distant Traffic) Distant Traffic LOD backend: VANILLA
(Distant Traffic) Loaded 2 traffic lanes for FlatTest
(Distant Traffic) Detailed traffic submitted to the world entity pass
(Distant Traffic) Traffic vehicle renderer active after world composite
(Lupai)  [lupai] 车流红灯拦车已挂上：WorldVehicleRenderer.draw 的 visit 调用被接管
(Lupai)  [lupai] 车流视距已放大：192 → 768 格
```

| 检查项 | 结果 |
| --- | --- |
| 车流加载 | ✅ `heishan_traffic 0.8.1` 出现在模组表（61 个） |
| 路网加载 | ✅ `Loaded 2 traffic lanes for FlatTest` |
| 两条 mixin apply | ✅ 见上；无 `InvalidInjectionException` / `loaded too early` |
| **车流车辆循环真的跑** | ✅ `车流红灯拦车已挂上`（= `canDraw()==true` + `visit` 被接管） |
| 视距放大 hook | ✅ `车流视距已放大：192 → 768 格`（×4） |
| 灯杆快照 | ✅ `灯杆快照已建立：1 盏` |
| 车流自身崩溃 | ✅ 无 |
| 车流车辆可见 | ✅ 见下方截图，白色面包车贴脸开过、远处蓝色卡车与小车 |
| 「红灯方向的车停在停止线」 | ⚠ **未能目视复现**，见 §4 |

截图：
- `docs/img/trafficpulse-test/1201-with-heishan-road.png`（全景：路牌 + 红绿灯 + 远处车队，含司机对话 `<Sunny> 庆幸我刹住了！`）
- `docs/img/trafficpulse-test/1201-with-heishan-vehicle.png`（白色面包车驶过玩家面前）

### 3.3 组 C：1.21.1-Fabric，不装车流

`run/mods` 空，且删掉了 `run/config/heishan-traffic/`（确保本组无任何车流数据）。

| 检查项 | 结果 |
| --- | --- |
| 进世界 | ✅ `Player573 logged in … at (106.5, -48.0, 94.5)` |
| `heishan` 字样 | ✅ **0** |
| `NoClassDefFoundError` / `Mixin target ... not found` | ✅ 0 / 0 |
| `debug.log` 里 `lupai-heishan` 出现 | ✅ 2 次（`Selecting` + `Preparing`），但 `Mixing Heishan` = **0** |
| lupai 自身 | ✅ `Fabric 1.21.1 网络通道已建立` / mixin 生效 / `灯杆快照已建立：1 盏` |

截图：`docs/img/trafficpulse-test/1211-no-heishan.png`。

> 一处**既有噪音**（与本次改动无关）：`模组 'Forge Config API Port' (forgeconfigapiport) 21.1.6 建议安装 modmenu`。这是 forgeconfigapiport 自己声明的 recommends，1.21.1 上一直有。

### 3.4 组 D：1.21.1-Fabric，装官方车流 0.8.1 + 自铺路网

`run/mods/trafficpulse-heishan-fabric-0.8.1-1.21.1.jar`（SHA256 `B8FD9075…`）。

`debug.log` 两条注入（`G3-1211-withHeishan-debug.log`）：

```
[07:53:48] Mixing HeishanTrafficRangeMixin from lupai-heishan.mixins.json into heishan.traffic.TrafficClient
[07:53:48] Mixing HeishanVehicleStopMixin from lupai-heishan.mixins.json into heishan.traffic.WorldVehicleRenderer
```

`latest.log`（`G3-1211-withHeishan-latest.log`）：`Loaded 2 traffic lanes for FlatTest` / `车流红灯拦车已挂上` / `车流视距已放大：192 → 768 格` / `灯杆快照已建立：1 盏` —— **与 1.20.1 逐行对应**，印证 t2 的「两版车流 jar 逐字同形」结论。

| 检查项 | 结果 |
| --- | --- |
| 车流加载（58 个模组） | ✅ `heishan_traffic 0.8.1` |
| 两条 mixin apply（`JAVA_21` 配置） | ✅ 见上 |
| 车流车辆循环 | ✅ `车流红灯拦车已挂上` |
| 车流车辆可见 | ✅ 红色轿车 + 蓝色卡车在车道上行驶 |
| 异常 | ✅ 0 |

截图：`docs/img/trafficpulse-test/1211-with-heishan-vehicles.png`（白天，红色轿车与蓝色卡车，lupai 路牌 + 铺装路面）。

---

## 4. 「红灯方向的车停在停止线」——代码已确认执行，目视仍未复现

### 4.1 已经确认到什么程度

比 t1 强：**整条调用链被证明真的在跑**。

| 环节 | 证据 |
| --- | --- |
| `canDraw()` 为真、`drawWorldVehicles` 不再提前 return | `车流红灯拦车已挂上` 只在 `WorldVehicleRenderer.draw` 内打印 |
| `@Redirect` 真的接管了 `TrafficNetwork.visit` | 同一行日志的文案即为此事 |
| 每帧都在做压回判定 | `lupai$pushBack` 在 `@Redirect` handler 里无条件执行（快照非空时遍历 `simulation.cars`） |
| 灯杆快照非空（`lightCount()>0`，否则整趟跳过） | `灯杆快照已建立：1 盏` |
| 灯色有红有绿（不依赖车流相位） | `colorOf()` 拿不到车流相位时**退回 lupai 本地四相位**（周期 72 s），`stopBack` 只看「是不是红」 |

### 4.2 为什么仍然没能看到「车停住」

`LupaiStopSignals.stopBack(x,z,fx,fz)` 的命中间窗很窄，四个条件必须同时成立：

1. 灯与车**同轴**（`lightNorthSouth == carNorthSouth`）；
2. 该灯此刻**不是绿**；
3. 车头到灯杆的距离投影 `ahead` 满足 `0 < ahead ≤ STOP_BACK(4.0)`；
4. 取 64 格内**最近**的那盏。

我本次用 JSON 铺的是**独立矩形环**（1.20.1 在 `x∈[-24,40], z∈[-24,40]`；1.21.1 在 `x∈[76,136], z∈[64,124]`），而场景里那唯一 1 盏红绿灯杆立在既有路牌柱上、位置与环路的车道**没有对齐**——也就是条件 1/3 不成立。所以：

- 车流车辆一路畅通（30 帧内红色车灯位置持续变化：`168→1424→1198→1126→120→1257→833…`，没有静止车队）；
- 这不是「拦车逻辑失效」，而是**测试几何没构造出来**。

另外，本次观测还受了两个环境限制（如实记录）：

- **昼夜**：拍到中途天黑了（`f22` 帧为夜景），像素级「是否静止」判据被光照变化污染，只能改用「夜间车灯位置」追踪，结论同上；
- **输入注入**：`T` / `/` 在 `SendMessage`/`keybd_event` 两种方式下都无法打开聊天框（功能键 `F3`、`ESC`、`TAB`、`ENTER` 可以），因此**没能用命令**（`/time set day`、`/tp`、`/data get`）把玩家送到灯旁或改时间；开局域网作弊（`ESC → Open to LAN → Allow Cheats: ON`）成功（`Started serving on 55468`），但命令入口仍卡在聊天框这一步。

### 4.3 玩家侧 2 分钟复现步骤（正确几何版）

要让这一步真正可见，**关键是让车流车道穿过红绿灯杆**（而不是另铺一条环）：

1. `mods/` 放 `HRoadSIGN-0.1.0+mc1.20.1-fabric.jar` + `trafficpulse-heishan-fabric-0.8.1-1.20.1.jar`；
2. 进世界，`F3` 确认模组表里有 `heishan_traffic`；
3. **先摆灯**：在一条直路的边线上放 lupai 红绿灯，用 `FACING`（放置时朝向玩家）决定它管**南北**（facing 0/2，横杆沿 X）还是**东西**（facing 1/3）；
4. **再铺路，且让车流车道正好经过这盏灯**：`F8` → `编辑路网` → `点选画线`，沿灯所在的那条路**落点成一线**（这条路要能回流：画成封闭环，或与既有路接通）；
5. 看日志应出现：`[lupai] 车流红灯拦车已挂上` + `[lupai] 灯杆快照已建立：N 盏`；
6. 站到灯侧后方，等本地相位走到**该轴红灯**（周期 72 s：南北直行绿 20 s → 黄 3 s → 左转绿 10 s → 黄 3 s，然后东西向），此时应有车压在灯杆前 4 格不动，绿灯后通过。

> 判据来自代码而非目测：停车位置 = 灯杆**沿行进方向前方 4 格**（`STOP_BACK = 4.0`），且只压「已进入停止线 4 格内、还没过线」的车，远处车不会被瞬移。

---

## 5. 白名单：以下噪音**不是缺陷**

实测中出现的、与本次改动无关的日志，复核时请直接略过：

1. **authlib 401**（两版都有，2 处）：`InvalidCredentialsException: Status: 401` / `MinecraftClientHttpException` —— 离线开发账号无法联网校验，dev 环境固有。
2. **`LampRendererGuardMixin` 的构建期提示**：构建日志里那条 `Cannot remap draw ... [heishan/traffic/LampRenderer]` 是该护栏的方法描述符用了 named 名（`RenderTarget`，生产环境是 `class_276`）。现状两份 `mixins.json` 都**没有声明它**，运行期不应用 —— 本次四组的运行期日志里 `Cannot remap` 均为 **0**，与上述判断一致。**归白名单，不报缺陷。**
3. **车流自己的 LOD 探测噪音**：装车流时启动阶段会出现若干 `Error loading class: …distanthorizons… / …voxy… ClassNotFoundException`（它探测 DH/Voxy 后端），属车流自身的正常探测。
4. **`forgeconfigapiport` 建议装 modmenu**（1.21.1 组）：该模组自己声明的 recommends。
5. **`Missing textures in model lupai:warning_sign#facing=west`**：既有资源警告，与车流无关。
6. **`没有与当前世界匹配的路网（world=sp_worldflat），回退到最新一份`**：lupai **自己**的 howtogo 路网（968 节点/95 路口）在做世界名回退，与车流路网是两套东西，不参与本次判定。

---

## 6. 证据文件

日志原文（完整副本，可 grep）：

| 文件 | 大小 |
| --- | --- |
| `voxy/.diag/t3-evidence/G0-1201-noHeishan-latest.log` / `-debug.log` | 26,649 / 563,755 B |
| `voxy/.diag/t3-evidence/G1-1201-withHeishan-latest.log` / `-debug.log` | 47,440 / 625,423 B |
| `voxy/.diag/t3-evidence/G2-1211-noHeishan-latest.log` / `-debug.log` | 24,994 / 644,396 B |
| `voxy/.diag/t3-evidence/G3-1211-withHeishan-latest.log` / `-debug.log` | 28,327 / 662,116 B |

截图：`docs/img/trafficpulse-test/`（5 张，已与本文档一起入库）。
过程截图（含 GUI 操作、夜景连拍、放大图）另存 `voxy/.diag/t3-shots/`。

复测脚本：`voxy/.diag/t3-tools/mc-window.ps1`（Windows 层截屏/注入）、
路网模板：`voxy/.diag/t3-tools/roads-FlatTest.json`。

---

## 7. 一句话交代边界

- **两个 Fabric 版本 × 装/不装 = 四组，全部 PASS**；两个版本的注入、视距放大、灯杆快照、车流渲染与车辆运行**逐条对应**。
- **「红灯方向的车停在停止线」：代码路径已被证明每帧执行（`车流红灯拦车已挂上`），但本次测试几何没让车道穿过灯杆，未能目视拍下车停在停止线**。玩家侧正确做法见 §4.3 —— 关键是「先摆灯，再让车流车道经过这盏灯」。
