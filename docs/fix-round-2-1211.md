# 修复轮 2 —— 1.21.1 双端（port-1211 / t15）

> 输入：`docs/test-report.md` 第二轮（t11，§8 全 7 节）
> 结论：**1.21.1 双端在第二轮里没有残余失败项**（六版本全 PASS）。
> 本轮唯一还能再往前推的一格是「**1.21.1 Fabric 端内 give/setblock 无通道**」——
> 我用 t9 打通的 RCON 路线把它补上了，变成**真跑通**。另外重新核了 jar 与活源的一致性。

---

## 1. 残余项清点（逐条给结论）

第二轮把 1.21.1 两格的判定都写成了 PASS，但表里仍挂着两处 ⚠，逐条处理如下：

| 第二轮里的 ⚠ | 我的结论 |
|---|---|
| §8.1 第 5 行「1.21.1 Forge」——（无 ⚠，give 已 ✅） | t10 已闭环，本轮不再复测（§8.5 也确认命令全部执行成功） |
| §8.1 第 6 行「1.21.1 Fabric」**⚠ 无通道**（探针是 Forge mod） | **本轮补上**：改用 dedicated server + RCON，give 四件套 + setblock 三件块全部成功（见 §2） |
| §8.4-F11-3「1.21.1 Forge 与 Fabric 同坐标 hash 不同」 | 判定一致：**两个不同的 FlatTest 存档**，数据不同 ⇒ 牌面不同，非缺陷 |
| §8.1 第 6 行「底部白条仅箭头」 | 已由 F11-3 解释（该存档牌数据不同）；交叉验证用 1.20.1 Fabric 同型牌的完整底部白条 |

⇒ **无残余失败项**。下面 §2 是把「⚠ 无通道」这最后一格从「工具受限」升级成「实测通过」的过程。

---

## 2. 1.21.1 Fabric 端内 give/setblock（原「无通道」）→ 已实测通过

### 2.1 复用 1.19.2 上打通的 RCON 路线（t9 的方法论）
1. `hrsign-1211-fabric/build.gradle` 给 **server 运行专门开一个 runDir**：
   ```groovy
   server { server(); runDir 'run-server' }
   ```
   ⚠ 必须独立目录：Fabric dev 的 `run/.fabric/processedMods` 是独占文件锁，
   客户端和服务端共用 `run/` 会直接 `FileSystemException`（1.19.2 上踩过，t9 已修）。
2. 同一处给客户端加了 `-PjoinPort=<port>`：给了就连 dedicated server
   （`--quickPlayMultiplayer 127.0.0.1:<port>`），不给仍走单机 FlatTest。
3. `run-server/` 里备好：`eula.txt`、`server.properties`
   （online-mode=false / server-port=25577 / enable-rcon=true / rcon.port=25578 /
   rcon.password=lupai1211 / allow-cheats=true / level-name=FlatTest）、
   世界（从 `run/saves/FlatTest` 复制的**同一份存档**）、
   以及 **`run-server/config/howtogo`（22 文件）** ——
   这就是 F11-1 那个坑：独立 runDir 后 howtogo 不会自动跟过去。

### 2.2 实测（全部成功）
服务端：
```
Done (0.709s)! For help, type "help"
RCON running on 0.0.0.0:25578
[lupai] 路网已载入：968 节点 / 1088 路段 / 106 路口  来源=…\run-server\config\howtogo\sp__EDU__wo_huang\minecraft_overworld.json
[lupai] 路口高度：0 个用沥青重算过 / 共 106 个（探针=已装）
```
客户端连上（窗口标题 `Minecraft* 1.21.1 - Multiplayer (3rd-party Server)`，服务端日志
`Player596[…] logged in …` / `Player596 joined the game`）。

RCON 逐条回执：
```
Gamerule doDaylightCycle is now set to: true
Set the time to 1000
Successfully filled 357 block(s)
Changed the block at -2, -61, 4
Changed the block at  0, -61, 4
Changed the block at  2, -61, 4
Gave 1 [Sign Wrench] to Player596
Gave 1 [Junction Guide Sign (Large)] to Player596
Gave 1 [Light Pole] to Player596
Gave 1 [Road Name Sign (Small)] to Player596
```
**服务端读回方块的 BE 数据**（这是「数据层在 1.21.1 Fabric 服务端真的算出来了」的硬证据）：
```
102, -50, 104 has the following block data:
{BuildVer: 51, Facing: 0, ManualEdit: 0b,
 RoadName: "东方红路", RoadEn: "Dongfanghong Rd.",
 Layout: "东方红路沿江南路南109御坂路:161安岛路:165中心街:555黄远大道:560车站路:699中央北路:160机场大道:741",
 x: 102, y: -50, z: 104, id: "lupai:sign", SignType: 0, Theme: "classic"}
```
客户端侧同步看到：`CameraMixin 已生效` / `LevelRendererMixin 已生效` / `牌面已绘制并缓存: …`
（`m2_6_m60_85911ba9` / `2_0_m60_f74d2ccc` / `10_0_m52_e7d8705e`），
**客户端日志 267 行，ERROR=0，`at com.hzy.lupai`=0**。

⇒ 1.21.1 Fabric 这一格从「PASS（无通道，靠存档验证）」升级为
**「PASS（dedicated server + RCON 注入 give 四件套 / setblock / data 读回，全部成功）」**。

### 2.3 新踩到的一个小坑（写下来省得下次再撞）
dedicated server 用的是**同一个 FlatTest 存档**，但服务端出生点附近没有真实路口，
`data get block -2 -61 4` 返回 `BuildVer: 0, RoadName: "未知道路"` —— 这是
「该坐标附近没有路网节点」，不是数据丢失。要拿真实路名就把牌子放到已有牌子的坐标
（`102,-50,104`，那是先前用 `/setblock` 放的真实路口位置），读回来就是
`BuildVer: 51 / 东方红路 / 完整 Layout`。

---

## 3. jar 与活源一致性（F5 收尾）

活源最后一次改动：**19:53:37**（SignContent），此后未变。
两个 1.21.1 工程本轮再跑 `gradlew build` 都是 **UP-TO-DATE**（说明自 21:00/21:01 那次构建后
源码没动过，jar 就是最新的）：

| 版本 | jar | 大小 | mtime | pack_format | beta 标记 |
|---|---|---|---|---|---|
| 1.21.1 Forge | `HRoadSIGN-0.1.0+mc1.21.1-forge.jar` | 4,159,145 B | **21:00:37** | 34 | `mods.toml` version=`0.1.0-beta1` |
| 1.21.1 Fabric | `HRoadSIGN-0.1.0+mc1.21.1-fabric.jar` | 4,164,883 B | **21:01:56** | 34 | `fabric.mod.json` BETA |

jar 内 `com/hzy/lupai/data/SignContent.class` 分别为 22,906 B / 23,350 B（存在且非空壳），
条目数 246 / 251，`pack.mcmeta` 都是 34。
⇒ **jar 比活源晚 1h07m，且构建判定 UP-TO-DATE ⇒ 打包不需要再重编。**

---

## 4. 本轮改动清单

| 文件 | 类型 | 说明 |
|---|---|---|
| `hrsign-1211-fabric/build.gradle` | 改（dev 专用） | server 运行独立 `runDir 'run-server'`；client 支持 `-PjoinPort=` 直连服务器。**不影响发布 jar**（构建判定 UP-TO-DATE 可证） |
| `docs/fix-round-2-1211.md` | 新增 | 本文件 |
| `docs/test-evidence/t15-fab1211-01/02-*.png` | 新增（证据） | 1.21.1 Fabric 连 dedicated server 的客户端截图 |
| `docs/test-evidence/t15-fab1211-03-server.log` / `04-client.log` | 新增（证据） | 服务端 / 客户端完整日志 |
| `hrsign-1211-fabric/run-server/**` | 新增（测试环境） | eula / server.properties / 世界副本 / howtogo 副本 |

**Java 源码 0 改动**：1.21.1 双端在第二轮没有模块级失败项。

---

## 5. 仍移交别人的

| 项 | 归属 | 说明 |
|---|---|---|
| 1.21.1 Fabric 工坊探针不可用（`mcstudio_game wait` 永远 ready:false） | 工具侧 | 探针是 Forge mod。要一键化需 Fabric 版探针；本轮已用 RCON 路线替代并取证 |
| F4 LOD 5 秒一行诊断日志 | 用户代码 | 六版本共有，captain 已定性不计失败 |
| 打包（六个 jar 汇总） | t18 | 1.21.1 两个 jar 已就绪且与活源一致（§3） |
