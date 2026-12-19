# RELEASE — HZY Road Signs（lupai）

> 这份文件只记**可交付的事实**：当前是哪一版、这一版改了什么、装哪里、怎么自检、怎么回滚。
> 每次改完必须补一行到 §2，否则下一班人要重新翻日志。

---

## 1. 当前版本

| 项 | 值 |
|---|---|
| **版本** | `0.1.1`（`gradle.properties` 的 `mod_version`） |
| **产物名** | `HRoadSIGN-0.1.1-1.20.1forge.jar` |
| **构建时间** | 2026-12-14 05:01:28 |
| **体积 / md5** | 4,990,948 B / `3e49aa9f160ee9eb7e719f7f5dc6fd64` |
| **产物路径** | `HZY Road Signs/build/libs/HRoadSIGN-0.1.1-1.20.1forge.jar` |
| **BUILD_VER** | 68（牌面缓存版本；本轮没动取数/渲染，所以没 +1） |
| 平台 | Forge 47.4.15 / MC 1.20.1 / JDK 21 编译（release 17） |

> ⚠ `build/libs` 里**只允许有一个 jar**。本次已经清掉旧的 `0.1.0` 产物，别把旧名字的 jar 拷进 mods。

### 同族产物（共享源 `hrsign-common`）

| 目标 | 产物 | 备注 |
|---|---|---|
| **1.21.1 NeoForge** | `hrsign-1211-neoforge/build/libs/HRoadSIGN-0.1.2-mc1.21.1-neoforge.jar` | **当前 1.21.1 发布产物**：5,823,943 B，mtime 2026-12-20 04:01:32，MD5 `dfa592468b1bffdd4f424ed419fad8e1`；NeoForge 21.1.268，ModDevGradle 2.0.151 |
| ~~1.21.1 Forge~~ | `hrsign-1211-forge/build/libs/*.jar`（0.1.1 止） | **已弃用，由 NeoForge 取代**（保留工程做参考，不再作为发布产物） |
| 1.21.1 Fabric | `hrsign-1211-fabric/build/libs/HRoadSIGN-0.1.2+mc1.21.1-fabric.jar` | 0.1.2（5,822,115 B @2026-12-20 03:10:25，MD5 `19381B8C588A8A5304DF8E641E882394`） |
| 1.20.1 Fabric | `hrsign-1201-fabric/build/libs/HRoadSIGN-0.1.2+mc1.20.1-fabric.jar` | 0.1.2（5,818,548 B @2026-12-20 03:24:32） |

---

## 2. 变更记录

### 0.1.2 — 2026-12-20 04:01（t12：1.21.1 发布线从 Forge 改为 **NeoForge**）

- **新建工程 `hrsign-1211-neoforge`**（MC 1.21.1 + NeoForge **21.1.268** + ModDevGradle **2.0.151**，Gradle 8.14 / JDK 21），
  复用同一份 1211 桶（`hrsign-common/src/core` + `src/1211` + 活源同步），把 0.1.2 编成
  **`HRoadSIGN-0.1.2-mc1.21.1-neoforge.jar`**：**5,823,943 B**，mtime **2026-12-20 04:01:32**，
  MD5 **`dfa592468b1bffdd4f424ed419fad8e1`**，`BUILD SUCCESSFUL in 40s`。
- **旧的 1.21.1-Forge 工程/产物弃用**（`hrsign-1211-forge` 留作参考，0.1.1 止，不再作为发布产物）。
- **平台层全部改 NeoForge API**（新写 8 个类在 `src/main/java`）：
  - `LupaiMod`：构造注入 `IEventBus` + `ModContainer`；`Net.install` → 注册 → 配置 `modContainer.registerConfig(CLIENT, SPEC)`；`NeoForge.EVENT_BUS` 挂命令/进服钩子；`modBus.addListener(RegisterPayloadHandlersEvent)`。
  - `block/ModBlocks`：`net.neoforged.neoforge.registries.DeferredRegister` + `DeferredHolder`（NeoForge 没有 `RegistryObject`）；**注册清单与 0.1.2 Fabric 版逐一对应**：sign_poster2、highway_info_screen、gantry、23 种 decor（`DecorBlock`/`RoadStudBlock`，共用一个 `DECOR_BE`）、`lamp_light`、6 个 BE、2 个创造标签（main / decor）。
  - `platform/NeoForgeNetwork` + `LupaiPayload implements CustomPacketPayload`（`Type` + `StreamCodec<FriendlyByteBuf, LupaiPayload>`）：`RegisterPayloadHandlersEvent` → `registrar("1").optional()` → `playToServer` / `playToClient`；收包 `IPayloadContext.enqueueWork` 回主线程、`player()` 取 ServerPlayer；发包 `PacketDistributor.sendToServer / sendToPlayer`。共享源 `PosterNet/ArmNet/InfoScreenNet/ChevronNet/GantryNet/PhaseReportNet` 一行未改。
  - `client/ClientSetup`（`@EventBusSubscriber` MOD 总线）：`EntityRenderersEvent.RegisterRenderers` 注册 6 个 BER（Sign / TrafficLight / WarningSign / HighwayInfoScreen / Decor / Gantry）+ `ItemProperties` 图标谓词。
  - `client/NeoForgeClientHooks`（`NeoForge.EVENT_BUS`）：`ClientTickEvent.Post`→`PhaseReporter.tick` + `TrafficLightLodRenderer.onClientTick`；`ClientPlayerNetworkEvent.LoggingIn/LoggingOut`；`RenderLevelStageEvent.AFTER_BLOCK_ENTITIES` 灯箱 flush + 两个 LOD；`ViewportEvent.ComputeCameraAngles/ComputeFov`。
  - `platform/NeoForgeCommands`（`RegisterCommandsEvent`）、`platform/NeoForgeServerHooks`（`PlayerEvent.PlayerLoggedInEvent`）。
- **配置类唯一源码差异**：1211 桶的 `LupaiConfig.java` 用 `net.minecraftforge.common.ForgeConfigSpec`（NeoForge 没有这个包）→ 主源集排除它，用 `prepLupaiConfigForNeo` 生成改写副本（`ForgeConfigSpec` → `net.neoforged.neoforge.common.ModConfigSpec`）单独编译、并进 jar。**没改 `hrsign-common` 共享源**，Forge/Fabric 两格不受影响。
- 元数据：`META-INF/neoforge.mods.toml`（`modLoader="javafml"`，`loaderVersion="[4,)"`，依赖 `neoforge [21.1,)` + `minecraft [1.21.1,1.22)`，`type="required"`）；无 mixin 配置（与旧 1.21.1-Forge 一致，1.21.1 无 MTR/车流混入）。
- 构建备注：本机 DNS 对 `maven.neoforged.net` 解析不稳（常指到 199.59.x 超时）⇒ 该工程 `gradle.properties` 里配了本机 7890 代理（`systemProp.http(s).proxyHost/Port`），删掉那几行也能在 DNS 正常时直连。
- 未部署到用户游戏（按要求只构建）。
### 0.1.2 — 2026-12-18（BUILD_VER 69：双面海报牌 + 龙门架 / 信息屏 / 道路装饰 + LastArm）

- **双面海报牌 `sign_poster2`**：`SignBlock.Kind.POSTER2`、`SignBlockEntity` 左右两套图片 / 比例（6:4、5:4、4:3）/ 出口编号小牌；`poster2_<L>_<R>.obj` 等新模型与贴图。
- **新方块体系**：`gantry`（龙门架：24 槽 × 4 种类型 + 5 档尺寸 + 出口编号）、`highway_info_screen`（高速公路信息屏：杆长 / 多页文字 / 翻页动画 / 颜色）、23 种道路装饰（`DecorBlock` / `RoadStudBlock`，一个 `DECOR_BE`，独立创造标签 `decor`）、隐藏光源 `lamp_light`（路灯自动放置，无物品）。`sign_poster2` 并入 `SIGN_BE`。
- **新网络包（C2S）**：`ChevronNet`（诱导标旋转角度）、`GantryNet`（龙门架整份配置保存）、`InfoScreenNet`（信息屏整份配置保存）；`PosterNet` 新增 `SetPosterRatio`、`SetExit`、带 side/ratio 的 `SetPoster`、`ClientSync.requestMissing`（跨玩家图片同步后自动重画）；`PosterLibrary.revision()` 进贴图签名。
- **新客户端界面 / 渲染**：`ChevronAngleEditScreen`、`GantryEditScreen`、`InfoScreenEditScreen`、`DecorRenderer`、`GantryRenderer`、`HighwayInfoScreenRenderer`；静态 VBO `DecorVbo` / `GantryVbo` / `SignVbo`；`TrafficLightRenderer` 增加 `shadowPassNow()`、更可靠的 Iris 检测、阴影细分的立杆/横杆（`ObjModel.subdivided`）。
- **`TrafficLightCopierItem`** 可复制龙门架；**`LastArm`**（SavedData `lupai_last_arm`，12-20 02:13 活源新增）记住红绿灯 / 龙门架 / 信息屏上次设置的横杆长度，新放置的方块沿用。
- **资源**：新模型 / 贴图 / blockstates / 字体 / `pinyin.tsv` / lang（zh_cn、en_us 各 +40 行）。共享 `hrsign-common/resources` 已同步到活源当前有效 307 个文件（15 个 `.bak` 按构建规则排除）。
- **1.21.1-Fabric（t11）**：`hrsign-common/src/1211`（38 个 java，新增 9 个客户端新类 + `VboBuf`）、`hrsign-1211-fabric` 平台层与 `hrsign-1211-sources.gradle` 的 1211 预处理全部同步（新方块 / BE / BER / 3 个网络包注册；1.21.1 API：useItemOn + codec、NBT Provider、SavedData.Factory、ItemNbt 组件、BufferBuilder/VertexBuffer、VertexConsumer）。MTR 4 个类与 `MTR_MAX_DY` 因 1211 无 MTR 跳过。
  - 产物：`hrsign-1211-fabric/build/libs/HRoadSIGN-0.1.2+mc1.21.1-fabric.jar`，**5,822,115 B**，mtime **2026-12-20 03:10:25**，MD5 **`19381B8C588A8A5304DF8E641E882394`**，`BUILD SUCCESSFUL in 1m 12s`。
  - 核对：jar 180 个 class；22 个必查新类（8 block、9 client、3 net、VboBuf、LastArm）全在；`lupai-heishan.mixins.json` + 7 个 mixin 类保留；`SignContent.BUILD_VER = 69`；307 个有效资源与活源逐字节一致。
  - 未部署到用户游戏；`hrsign-1211-forge` 未改动（由 NeoForge 工程取代）。
  - ⚠ 活源在 12-20 03:05–03:08 又出现后续开发（`GantryEditScreen` 大改 + 新 `GantrySignEditorScreen`），不在本次 0.1.2 快照内。

### 0.1.1 — 2026-12-14 05:01（t9：MTR 只拦单节公交）

- **新增「车厢数」判据**：`mtr.data.Train#trainCars > 1` ⇒ 不拦（多节 = 轻轨/列车）。
  两个 mixin（`TrainStopLineMixin` / `TrainServerSignalMixin`）都加了；反射读不到时不直接放行也不直接拦。
- **新增「高度差」兜底判据**：轨道段中点 Y 与灯杆 Y 相差 > `mtr.max_height_diff`（默认 **3.0** 格）
  ⇒ 这段不算这个路口的停止线。治「高架轻轨与地面道路 XZ 完全重合」的误拦。
- **修「绿灯不走」**：`claimStop` 占位加 **10 秒无条件释放**（原来只有续期，前车被拦死会永久占位）；
  `activeColorFor` 服务端分支改为**先查车流相位缓存**（`jn` 为空时用灯自身坐标查），不再因为
  服务端算不出路口而退回四相位。
- **`/lupai mtr` 自检**新增四行：相位来源 / 因车厢数跳过 N 辆 / 因高度差跳过 M 次 / 占位表 K 条。
- 文档：`docs/mtr-train-blocking.md` 附录 A。

### 0.1.0 — 2026-12-14 01:19（t7/t8：车流相位客户端上报 → 服务端缓存）

- 新增 `data/TrafficPhaseCache`、`net/PhaseReportNet`（C2S）、`client/traffic/PhaseReporter`；
  `activeColorFor` 服务端分支改「缓存 → 车流桥 → 四相位」；`/lupai signal`、`/lupai mtr` 加「相位来源」。
- 设计文档：`docs/phase-report-design.md`。

### 0.1.0 — 2026-12-13（t5：MTR 列车拦截重写）

- 查明旧 mixin **从未生效**（`@Mixin(targets="字符串")` + 目标类未加载）。
- 新增 `TrainStopLineMixin`（精停）、重写 `MtrSignalRegistry`（方向 + 垂距判据、灯色每 tick 缓存、
  停止线占位、超时兜底）、`/lupai mtr` 改成扫 `getDeclaredMethods()` 自证注入。
- 设计文档：`docs/mtr-train-blocking.md`。

---

## 3. 装哪里

```
C:\minecraftje\.minecraft\versions\HZYMTR\mods\
```

**替换规则**（AGENTS 铁律）：先把 mods 里同 modId 的旧 jar（含 `.bak` / 旧版本号）**删掉**，再拷新的。
两个 `HRoadSIGN*.jar` 并存会被 Forge 当两个 mod 加载。

---

## 4. 进游戏自检（两条命令）

| 命令 | 看什么 | 正常应该看到 |
|---|---|---|
| `/lupai mtr` | mixin 有没有织入 + 三条规则有没有在跑 | `mtr.data.Train: 已注入` / `mtr.data.TrainServer: 已注入`；`因车厢数跳过: N 辆`；`占位表: K 条` |
| `/lupai signal` | 灯色来源 | 装了车流且路口有车：`相位来源: 车流上报（缓存 N 条，TTL 5s）`；否则 `四相位（没有客户端上报）` |

⚠ `/lupai mtr` 的注入探测必须用 `name.contains("lupai")`：Mixin 会给注入方法加 `handler$xxx$` 前缀，
用 `startsWith("lupai$")` 会**误报没挂上**（踩过一次）。

---

## 5. 配置项（`mods` 列表里点 lupai 的 Config）

| 键 | 默认 | 说明 |
|---|---|---|
| `mtr.enable` | true | 列车拦停总开关 |
| `mtr.precise_stop` | true | 精停（走 `Train#simulateTrain`）；关掉退回 `isRailBlocked` 老口径 |
| `mtr.stop_perp_tolerance` | 14.0 | 灯杆到轨道中心线的水平垂距上限（格） |
| `mtr.stop_lookahead` | 24.0 | 沿轨道往前找停止线的距离（格） |
| `mtr.brake_ticks` | 1.5 | 限速曲线时间余量（调大更早减速，调小更贴线更急） |
| `mtr.max_height_diff` | **3.0** | 轨道 Y 与灯杆 Y 的最大差值；超过就不算这个路口 |
| `mtr.hold_timeout_seconds` | 20 | 同一列车连拦多久放行一次（防卡死），0 = 关 |
| `mtr.radius` | 已废弃 | 旧「40 格大圆」，只为兼容旧 toml 保留 |

⚠ 配置注册类型是 `ModConfig.Type.CLIENT`：**专用服务器不读这份 toml**，列车侧一律走
`LupaiConfig.mtrXxx()`（1 秒缓存 + 代码默认值兜底）。

---

## 6. 回滚

| 症状 | 一步回滚 |
|---|---|
| 列车被拦得太狠 / 该走不走 | `mtr.precise_stop = false`（退回老口径），或 `mtr.enable = false`（完全不管列车） |
| 还在误拦高架 | 调小 `mtr.max_height_diff`（如 2.0）或调小 `mtr.stop_perp_tolerance`（如 8.0） |
| 灯色与车流不一致 | 确认客户端装了车流且路口有车；`/lupai signal` 看「相位来源」那一行 |
| 整个 jar 出问题 | 把上一版 jar 拷回 `mods/`（记得先删当前这个） |
