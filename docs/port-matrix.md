# HRoadSIGN（lupai）六版本移植矩阵

> 审计对象：`C:\Users\hzy\mcstudio\HZY Road Signs`（Forge 1.20.1 / Forge 47.4.15 / Java 17）
> 目标：1.19.2 / 1.20.1 / 1.21.1 × Forge + Fabric = 6 个可构建可运行版本
> 本文只做**归类与差异判定**，不动任何源码；目录与工程方案见 `arch-plan.md`。
>
> **证据等级标记**（本文所有结论都带标）：
> - `【实测】`＝本次审计在这台机器上真跑出来的（jar 内容、maven 元数据、API 探测）
> - `【读码】`＝逐行读源码得出，有文件:行号
> - `【待验】`＝推断，必须在对应工程首次 `gradlew build` 时用给出的判据核实（不可当结论用）

---

## 0. 事实校正：不是 54 个文件，是 50 + 4 + 3

任务书写的「54 个 Java 文件」需要拆开看，否则归类会漏项：

| 位置 | 数量 | 性质 | 是否要移植 |
|---|---|---|---|
| `src/main/java` | **50** | 模组本体 | 要 |
| 项目根 `PreviewBig.java` / `PreviewSlot.java` / `TestDir.java` | 3 | 离线出图/校验工具（只依赖 data+render，`java` + `awt`） | 随桶 A 走，零改动 |
| `src/test/java/.../JunctionFinderTest.java` | 1 | 纯 JUnit 风格单测（无 MC 依赖） | 零改动 |
| `src/trafficExt/java/heishan/traffic/*.java` | 2 | **不属于 lupai**，是 trafficpulse 补丁（包名 `heishan.traffic`） | 按目标第三方 jar 重编，不随六版本 |
| `src/trafficExt/tools/PatchTraffic.java` | 1 | 同上，ASM 补丁工具 | 同上 |

50 + 3 + 1 = **54**，与任务书数字一致。【实测：`Get-ChildItem -Filter *.java` 计数 + 逐文件行数】

---

## 1. 结论摘要

| 桶 | 含义 | 文件数 | 代码行 | 占比 |
|---|---|---:|---:|---:|
| **A 纯逻辑可共享** | 不 import `net.minecraftforge.*` / `net.fabricmc.*`，且 `net.minecraft.*` 部分三版本签名一致（或干脆不用 MC） | 19 | 5466 | 37.2% |
| **B 需平台抽象** | 逻辑全部保留，但平台/版本调用必须挪到接口后面（`FMLPaths`、事件订阅、`GuiGraphics`、`SimpleChannel` 之外的网络收发、Mixin 配置） | 24 | 7769 | 52.8% |
| **C 完全绑定 Forge API 需重写** | 每个平台各写一份（注册表、入口、网络通道、注册胶水、dev 基准） | 7 | 1467 | 10.0% |
| 合计 | | **50** | **14702** | 100% |

三条最重要的结构性结论：

1. **数据层与牌面绘制层与平台完全无关**（桶 A 的 19 个文件里，`JunctionFinder` 1279 行 + `SignContent` 528 行 + `ObjModel` 560 行 + 三个 Painter 1124 行全部只依赖 `java.*` / `gson` / `awt`）。根目录那三个离线预览工具（`PreviewBig` 等）本身就是「这段代码不需要 MC 就能跑」的活证明。【读码：import 全量清单见 §3】
2. **OBJ 是自研解析器，不是 Forge 的 OBJ loader**（`render/ObjModel.java` 头部注释 + 只 import `PoseStack/VertexConsumer/LightTexture/RenderType/OverlayTexture`）。这意味着六版本**不需要**处理 `ModelLoaderRegistry` / `ObjModel` 的 Forge 专属 API——这是本次移植最大的运气。【读码：`ObjModel.java:1-30`】
3. **真正要平台化的表面只有 6 处**：注册、网络、配置、命令、客户端事件、路径（外加 GUI 签名与 Mixin 配置两条版本差异）。C 桶 7 个文件、1467 行，是全部重写量的上限。

### 1.1 ⚠ 设计口径 vs 实现口径（2026-12-12 t23 修正；同日晚黑山车流 Fabric 落地后再次更新，读下面的章节前先看这张表）

本文 §3–§7 是**设计态**（「这个版本按理需要改什么」）。**实际交付的 0.1.0 只启用了其中一部分第三方桥接**，
下面的表才是 `hrsign-*/build.gradle` 与各工程 `*mixins.json` 的真实状态（逐项实测）：

| 版本 | MTR 列车拦截 | 黑山车流联动（相位桥 + 红灯拦车） | 该版本实际加载的 mixin |
|---|:-:|:-:|---|
| 1.20.1 Forge | ✅ **启用** | ✅ **启用** | `lupai.mixins.json`(client: JunctionSignalMixin, LampRendererGuardMixin) + `lupai-mtr.mixins.json`(TrainServerSignalMixin) |
| 1.20.1 Fabric | ❌ 不启用 | ✅ **启用**（2026-12-12 新增，mixin 注入，不改第三方 jar） | `lupai.mixins.json`(client: LevelRendererMixin, CameraMixin) + `lupai-heishan.mixins.json`(client: HeishanVehicleStopMixin, HeishanTrafficRangeMixin, JunctionSignalMixin；`required:false` + plugin 守门) |
| 1.19.2 Forge | ❌ 不启用（Mixin AP 两头堵，见 §4.1） | ❌ 不启用（车流无 1.19.2 构建） | `lupai.mixins.json` = `mixins: []` / `client: []`（**空配置**） |
| 1.19.2 Fabric | ❌ 不启用 | ❌ 不启用（车流无 1.19.2 构建） | `lupai.mixins.json`(client: LevelRendererMixin, CameraMixin) |
| 1.21.1 Forge | ❌ 不启用 | ❌ 不启用（车流 1.21.1 只发 Fabric / NeoForge，**无 Forge 版**） | 无 mixin 配置（manifest 不声明 `MixinConfigs`） |
| 1.21.1 Fabric | ❌ 不启用 | ✅ **启用**（2026-12-12 新增，mixin 注入，不改第三方 jar） | `lupai.mixins.json`(client: LevelRendererMixin, CameraMixin) + `lupai-heishan.mixins.json`(client: HeishanVehicleStopMixin, HeishanTrafficRangeMixin, JunctionSignalMixin；`required:false` + plugin 守门) |

**一句话**：**MTR 桥接只在 1.20.1-Forge 启用；黑山车流联动在 3 格启用（1.20.1-Forge、1.20.1-Fabric、1.21.1-Fabric）**，
其余格的红绿灯一律走模组自带的本地四相位（`VANILLA`）。
黑山车流这 3 格的实现方式**不同**：Forge 侧是把 `JunctionSignalMixin` / `LampRendererGuardMixin` 声明进 `lupai.mixins.json`；
Fabric 两格是**不改第三方 jar**，用独立配置 `lupai-heishan.mixins.json`（`required:false` + `IMixinConfigPlugin` 守门 ——
车流不在 classpath 时整份配置一条都不应用，日志零噪音）。两格产物 jar 内 `heishan/**` 条目数 = 0（第三方类一个都不打包）。

> ⚠ **本表 2026-12-12 更正过一处事实错误**：旧版这里写「只有 1.20.1-Forge 这一格带第三方桥接」「黑山车流只有 forge 1.20.1（1.20.1-Fabric 也没有）」。
> 官方实际有 **三份** jar：`trafficpulse-heishan-forge-0.8.0-1.20.1`、`trafficpulse-heishan-fabric-0.8.1-1.20.1`、`trafficpulse-heishan-fabric-0.8.1-1.21.1`
> （Fabric 线的 0.8.1 比 Forge 线的 0.8.0 还新一格）。详见 `docs/trafficpulse-fabric-integration.md` §0 与 §8。

依据：`hrsign-1192-forge/build.gradle:69-78`（MTR 编译期不可行）、`hrsign-1201-fabric/build.gradle`（4.0.5 实测无 `TrainServer`）、
`hrsign-1211-fabric/build.gradle`（1.21.1 只有 4.1.0-beta 且包名已变）、`hrsign-1211-forge/build.gradle:132-134`、`docs/t9-fix-report.md`；
车流 Fabric 侧的接口实测、注入证据与两版差异见 `docs/trafficpulse-fabric-integration.md`。

下面 §4/§5 里凡是写「✅/⚠ 可用」的，都是**依赖可得性**与**设计建议**，不代表 0.1.0 已启用——以本表为准。

---

## 2. 逐文件归类（50 个本体文件）

列说明：**Forge 句柄** = 该文件里直接引用 `net.minecraftforge.*` 的次数（含全限定名）；**MC 句柄** = import 的 `net.minecraft.*` 条数。

| # | 文件（`src/main/java/com/hzy/lupai/`） | 行 | Forge | MC | 桶 | 六版本要点 |
|---:|---|---:|---:|---:|:-:|---|
| 1 | `block/ISignTool.java` | 39 | 0 | 4 | **A** | 只用 `ItemStack/Level/Player/BlockPos`，三版一致，零改动 |
| 2 | `block/SignBlockEntity.java` | 225 | 0 | 6 | **A** | `CompoundTag` + `ClientboundBlockEntityDataPacket`，三版一致 |
| 3 | `block/TrafficLightBlockEntity.java` | 496 | 0 | 9 | **A** | 纯 BE + 相位计算；**唯一跨界点**是 `client.traffic.TrafficPulseSignals`（该类零 import，安全），建议把它挪进 core 包 |
| 4 | `client/ClientScreens.java` | 24 | 0 | 2 | **A** | 只 `Minecraft.setScreen`，三版一致 |
| 5 | `client/FontLibrary.java` | 107 | 0 | 0 | **A** | 纯 AWT/字体枚举 |
| 6 | `client/IvrCompat.java` | 65 | 0 | 2 | **A** | 全反射注册 IVR 包围盒；IVR 只有 Forge ⇒ Fabric 版静默 `ClassNotFoundException`，天然降级 |
| 7 | `client/traffic/TrafficPulseSignals.java` | 300 | 0 | 0 | **A** | 零 import 的纯数据桥；**数据写入方 = 车流相位桥 `JunctionSignalMixin`**，2026-12-12 起 **3 格都有**（1.20.1-Forge / 1.20.1-Fabric / 1.21.1-Fabric）；1.19.2 双端与 1.21.1-Forge 无写入方 |
| 8 | `data/JunctionDump.java` | 63 | 0 | 0 | **A** | 离线排查工具 |
| 9 | `data/JunctionFinder.java` | 1279 | 0 | 0 | **A** | 路网几何核心，纯 `java.util` |
| 10 | `data/RoadNet.java` | 200 | 0 | 0 | **A** | gson 解析 howtogo JSON |
| 11 | `data/SignContent.java` | 528 | 0 | 0 | **A** | 版面语义（AGENTS.md 第 6 节唯一权威）；仅用 `Lupai.LOG` ⇒ 把日志换成 core 里的 `LupaiLog` |
| 12 | `debug/BenchStats.java` | 36 | 0 | 0 | **A** | 计数器 |
| 13 | `item/SignWrenchItem.java` | 120 | 0 | 8 | **A** | 纯 `Item` API，三版一致 |
| 14 | `item/TrafficLightCopierItem.java` | 231 | 0 | 15 | **A** | `TooltipFlag` 在 1.20.5+ 变接口，但 `appendHoverText` 签名未变 ⇒ 三版一致 |
| 15 | `mtr/MtrSignalRegistry.java` | 69 | 0 | 1 | **A** | 纯注册表（`BlockPos` 列表） |
| 16 | `render/LargeSignPainter.java` | 443 | 0 | 0 | **A** | 纯 AWT 绘制 |
| 17 | `render/ObjModel.java` | 560 | 0 | 4 | **A** | **自研 OBJ 解析**；`VertexConsumer/LightTexture/OverlayTexture` 三版一致 |
| 18 | `render/RoadNamePainter.java` | 298 | 0 | 0 | **A** | 纯 AWT |
| 19 | `render/SmallSignPainter.java` | 383 | 0 | 0 | **A** | 纯 AWT |
| 20 | `block/SignBlock.java` | 356 | 1(+2 全限定) | 24 | **B** | `FMLPaths.GAMEDIR`(:131) + `DistExecutor.unsafeRunWhenOn`(:303,:307) ⇒ 抽 `GameDirs` + `ClientOpener`；其余 Block 逻辑三版一致 |
| 21 | `block/TrafficLightBlock.java` | 169 | 0(+2 全限定) | 23 | **B** | `DistExecutor`(:155) ⇒ `ClientOpener` |
| 22 | `cache/SignCache.java` | 254 | 1 | 1 | **B** | `FMLPaths.GAMEDIR`(:62) ⇒ `GameDirs`；磁盘布局不变（注意 Fabric 的 gameDir 语义相反，见 §7 降级） |
| 23 | `client/ArmEditScreen.java` | 606 | 0 | 8 | **B** | 1.19.2 无 `GuiGraphics`；1.21.1 `renderBackground` 需 4 参 |
| 24 | `client/CameraRig.java` | 259 | 4 | 8 | **B** | `ViewportEvent.ComputeCameraAngles`(:179) / `ComputeFov`(:196) ⇒ Fabric **无事件**，必须 mixin `GameRenderer`/`Camera` |
| 25 | `client/FontPickScreen.java` | 197 | 0 | 6 | **B** | 同 GUI |
| 26 | `client/GuiBlur.java` | 29 | 0 | 1 | **B** | `GuiGraphics` + `RenderSystem` 状态；1.19.2 需 `PoseStack` 重载 |
| 27 | `client/LampShaderRenderer.java` | 233 | 0 | 4 | **B** | `ShaderInstance` 自建 + `GlStateManager._glGenVertexArrays/_glBufferData/_drawElements` 裸 GL；1.21.1 需核对 `GlStateManager` 私有 API |
| 28 | `client/PosterSelectScreen.java` | 426 | 0 | 9 | **B** | 同 GUI + `DynamicTexture` |
| 29 | `client/RoadNameEditScreen.java` | 178 | 0 | 7 | **B** | 同 GUI |
| 30 | `client/SignDataProvider.java` | 506 | 1 | 2 | **B** | `FMLPaths.GAMEDIR`(:151)、`getWorldPath(LevelResource.ROOT)`(:127) ⇒ `GameDirs` |
| 31 | `client/SignEditScreen.java` | 764 | 0 | 9 | **B** | 最大 GUI；`renderBackground(g)`(:523) 1.21.1 必改 |
| 32 | `client/SignLodIndex.java` | 213 | 1 | 4 | **B** | `FMLPaths`(:72) + `ServerData` 做 key |
| 33 | `client/SignLodRenderer.java` | 215 | 4 | 8 | **B** | `RenderLevelStageEvent.AFTER_ENTITIES`(:66) ⇒ Fabric `WorldRenderEvents.AFTER_ENTITIES` |
| 34 | `client/SignRenderer.java` | 426 | 2 | 10 | **B** | BER（三版签名同）+ 两处 `FMLPaths`(:338,:352，voxy/DH 探测) + `RenderType.debugFilledBox`(:283，1.19.2 【待验】) |
| 35 | `client/TrafficLightLodRenderer.java` | 249 | 6 | 11 | **B** | `RenderLevelStage` + `ClientPlayerNetworkEvent.LoggingIn/Out` + `TickEvent.ClientTickEvent` 三套 Forge 事件 ⇒ 全换 |
| 36 | `client/TrafficLightRenderer.java` | 1826 | 0 | 10 | **B** | 最大渲染器：`GameRenderer.getRendertypeEntityCutoutNoCullShader()`(:925,:1153)、`VertexBuffer.drawWithShader`、Iris 全反射探测 ⇒ 1.21.1 【待验】 |
| 37 | `command/PosterCommand.java` | 232 | 1 | 9 | **B** | `RegisterCommandsEvent`(:) ⇒ Fabric `CommandRegistrationCallback`；brigadier 部分共享 |
| 38 | `config/LupaiConfig.java` | 58 | 1 | 1 | **B** | `ForgeConfigSpec`；Fabric 用 `forgeconfigapiport`（三版本都有 Fabric 版，见 §5）⇒ **SPEC 定义可共享**，只换注册方式 |
| 39 | `data/RoadNames.java` | 83 | 1 | 1 | **B** | `FMLPaths`(:55) ⇒ `GameDirs` |
| 40 | `poster/PosterLibrary.java` | 211 | 1 | 1 | **B** | `FMLPaths`(:62) ⇒ `GameDirs` |
| 41 | `mixin/JunctionSignalMixin.java` | 132 | 0 | 0 | **B** | `@Pseudo` 打黑山车流 `heishan.traffic.TrafficLanes$Junction`；**目标 jar 有 3 份**（forge 0.8.0-1.20.1 / fabric 0.8.1-1.20.1 / fabric 0.8.1-1.21.1）⇒ 实现上 **3 格都声明它**：1201-Forge 在 `lupai.mixins.json`，两个 Fabric 格在 `lupai-heishan.mixins.json`；1.19.2 双端与 1.21.1-Forge 的配置里没有这条 |
| 42 | `mixin/LampRendererGuardMixin.java` | 58 | 0 | 0 | **B** | 打 `heishan.traffic.LampRenderer`，含完整描述符注入。**只有 1201-Forge 声明**：Fabric 侧描述符写的是 named 名（`RenderTarget`），而 Fabric 生产环境是 `class_276`，注册会注入失败 ⇒ 两个 Fabric 格有意不声明 |
| 43 | `mixin/TrainServerSignalMixin.java` | 89 | 0 | 1 | **B** | 打 `mtr.data.TrainServer`——**实测 MTR 4.x 已迁到 `org.mtr.*` 且无此类**（见 §5.1）；且 1.19.2 的 Mixin AP 不可行 ⇒ **实现上只有 1201-forge 声明它**（`lupai-mtr.mixins.json`） |
| 44 | `Lupai.java` | 82 | 3(+4 全限定) | 3 | **C** | 入口：`@Mod` + `FMLJavaModLoadingContext` + `MinecraftForge.EVENT_BUS.addListener` + `ModLoadingContext.registerConfig`（另有 `ImageIO` 全局修复，**这段逻辑必须原样搬进 core**） |
| 45 | `block/ModBlocks.java` | 140 | 4 | 14 | **C** | `DeferredRegister`×4 + `ForgeRegistries` + `Registries.CREATIVE_MODE_TAB`（**1.19.2 没有这个 registry**，1.19.3 才引入） |
| 46 | `client/ClientSetup.java` | 73 | 4(+6 全限定) | 0 | **C** | 一个类里塞了 5 套注册：`EntityRenderersEvent.RegisterRenderers`、`FMLClientSetupEvent`+`ItemProperties`、`PlayerInteractEvent` 诊断、`RenderLevelStageEvent` 刷池、`IvrCompat.install()` |
| 47 | `net/ArmNet.java` | 176 | 4 | 8 | **C** | `SimpleChannel` + `messageBuilder().consumerMainThread` |
| 48 | `net/PosterNet.java` | 627 | 9 | 13 | **C** | 7 个包 + `PacketDistributor` + `PlayerEvent.PlayerLoggedInEvent`（重发）⇒ 网络层全平台重写 |
| 49 | `debug/BenchClient.java` | 185 | 5 | 6 | **C** | dev 专用基准（`TickEvent`+`FMLClientSetupEvent`）⇒ 建议**移出共享源**，只留 1201-forge |
| 50 | `debug/BenchHarness.java` | 184 | 3 | 10 | **C** | 同上（`ServerLifecycleHooks`） |

### 2.1 另外 4 个（根目录 3 + 单测 1）

| 文件 | 行 | 桶 | 说明 |
|---|---:|---|---|
| `PreviewBig.java` | 94 | **A** | 离线渲染大牌 PNG，只依赖 `data`+`render` |
| `PreviewSlot.java` | 38 | **A** | 槽位预览 |
| `TestDir.java` | 59 | **A** | 方向图校验 |
| `src/test/java/com/hzy/lupai/data/JunctionFinderTest.java` | 173 | **A** | 纯 JUnit，六版本共用一份，建议进 core 的 test 源集 |

### 2.2 `src/trafficExt` 3 个（不属 lupai，不计入六版本）

| 文件 | 行 | 处理 |
|---|---:|---|
| `heishan/traffic/LupaiBridge.java` | 39 | 只能针对**目标第三方 jar** 重编。目标 jar 实有 3 份（forge 1.20.1 + fabric 1.20.1/1.21.1），但**Fabric 两格改用 mixin 注入、不改第三方 jar** ⇒ 这两个补丁类仍只在 1201-forge 编 |
| `heishan/traffic/LupaiStopFilter.java` | 139 | 同上（Fabric 侧的等价逻辑是 `LupaiStopSignals`，走 mixin 不改 jar） |
| `tools/PatchTraffic.java` | 79 | ASM 补丁脚本，jar 变了就得重打；与六版本无关 |

---

## 3. 平台表面清单（横向：6 类表面 × 涉及文件）

这一节是「改哪里」的清单，§4 是「每个版本怎么改」。

| 表面 | 入口点（现状） | 涉及文件 | 目标抽象 |
|---|---|---|---|
| **注册** | `DeferredRegister`×4 + `FMLJavaModLoadingContext` | `Lupai`, `ModBlocks` | `api/Registration`（每平台实现） |
| **网络** | `SimpleChannel` + `MessageBuilder` + `PacketDistributor` | `ArmNet`, `PosterNet` | `api/Network`（每平台实现；payload 用 `FriendlyByteBuf` 手写编解码保持不变） |
| **配置** | `ForgeConfigSpec` + `ModLoadingContext.registerConfig` | `LupaiConfig`, `Lupai` | `api/Config`（SPEC 定义共享） |
| **命令** | `RegisterCommandsEvent` | `PosterCommand` | `api/CommandRegistrar` |
| **客户端事件** | `RenderLevelStage`(×3)、`ViewportEvent`(×2)、`EntityRenderersEvent`、`FMLClientSetupEvent`、`ClientPlayerNetworkEvent`(×2)、`TickEvent.ClientTickEvent`、`PlayerInteractEvent`、`PlayerEvent.PlayerLoggedInEvent` | `ClientSetup`, `SignLodRenderer`, `TrafficLightLodRenderer`, `CameraRig`, `PosterNet`, `BenchClient`, `BenchHarness` | `api/ClientHooks` + `api/ServerHooks` |
| **路径** | `FMLPaths.GAMEDIR.get()`（9 处） | `SignBlock`, `SignCache`, `SignDataProvider`, `SignLodIndex`, `SignLodRenderer`, `SignRenderer`, `RoadNames`, `PosterLibrary` | `api/GameDirs` |
| **[版本差异] GUI 签名** | `render(GuiGraphics,…)` / `renderBackground(GuiGraphics)` | 5 个 Screen + `GuiBlur` | 每 MC 版本一份 `LupaiScreen`/`GuiCtx` |
| **[版本差异] Mixin 声明** | jar manifest `MixinConfigs` + `lupai.mixins.json` | `mixin/*`（3 个） | Forge：manifest；Fabric：`fabric.mod.json` 的 `mixins` |

---

## 4. 六版本差异矩阵

每版本一张表，8 个维度。`⚠` = 会编译失败或行为不同，必须有代码改动；`=` = 无需改动。

### 4.1 1.19.2 Forge（Forge 43.5.2 / Java 17 / mapping official 1.19.2）

| 维度 | 结论与所需改动 |
|---|---|
| 注册 | `DeferredRegister`/`ForgeRegistries` 均在。⚠ **`Registries.CREATIVE_MODE_TAB` 不存在**（1.19.3 才引入）⇒ 该版本不做创造标签，物品走 `/give lupai:sign_big`；或退化用 `CreativeModeTab` 静态字段（vanilla 1.19.2 无 registry 注册路径）【待验：`javap -cp forge-1.19.2-43.5.2_mapped_official_1.19.2.jar net.minecraft.core.registries.Registries \| grep CREATIVE`】 |
| 网络包 | `SimpleChannel` 存在。⚠ `.consumerMainThread()` 在 1.19.2 是否齐全【待验】；缺则改 `.consumer()` + `ctx.enqueueWork`。协议号 `PROTOCOL="2"` 需按版本分支，否则跨版本客户端握手失败 |
| 配置 | `ForgeConfigSpec` 一致，`=` 零改动 |
| Screen | ⚠ **无 `GuiGraphics`**（1.20 引入）⇒ 5 个 Screen + `GuiBlur` 全部改 `render(PoseStack,int,int,float)` / `renderBackground(PoseStack)`；`font.draw*` 系列签名随 GL 走 `PoseStack` |
| BER | `render(BE,float,PoseStack,MultiBufferSource,int,int)` 一致，`=` |
| OBJ 模型 | 自研解析器，`=` |
| 事件总线 | `EntityRenderersEvent.RegisterRenderers` / `RenderLevelStageEvent` / `ViewportEvent.ComputeCameraAngles|ComputeFov` / `TickEvent.ClientTickEvent` / `ClientPlayerNetworkEvent.LoggingIn|LoggingOut` 全部存在，`=`（事件名零改动） |
| Mixin | `compatibilityLevel JAVA_17` 不变；`MixinConfigs` manifest 同现状。⚠ **第三方桥接在 1.19.2 一格都不可用（实现口径，非设计口径，见 §1.1）**：黑山车流无 1.19.2 版；MTR 虽然**有** 3.x 的 1.19.2 构建（`MTR-forge-1.19.2-3.2.2-hotfix-1.jar` 实测内含 `mtr/data/TrainServer`、`mtr/path/PathData`），但 **Mixin AP 在 1.19.2 上是两头堵**：把 MTR 挂进 classpath 会报「public target 应写在 `value` 里」，真写 `value=TrainServer.class` 又会让没装 MTR 的客户端类加载崩溃；不挂 classpath 则 AP 直接报「Mixin target could not be found」编译失败 ⇒ **1.19.2 的发布 jar 不带 MTR mixin，红绿灯只走本地四相位**。证据：`hrsign-1192-forge/build.gradle:69-78` 注释 + `docs/t9-fix-report.md`；实测该工程 `lupai.mixins.json` 是 `mixins: []`、`client: []`（空配置） |

### 4.2 1.20.1 Forge（Forge 47.4.15→建议 47.4.29 / Java 17）—— 现状基线

| 维度 | 结论 |
|---|---|
| 注册 / 网络 / 配置 / Screen / BER / OBJ / 事件 / Mixin | **全部 `=`**，即以当前代码为基线 |
| 唯一要修 | `pack.mcmeta` 的 `pack_format` 现为 **9**（1.19.2 的值），1.20.1 应为 **15**，否则进游戏弹资源包版本警告【读码：`src/main/resources/pack.mcmeta`】 |
| 依赖 | MTR 3.6.7.1（本地 `libs/` 已有，实测类 `mtr.data.TrainServer`、`mtr.path.PathData` 存在）；黑山车流 0.8.0 |

### 4.3 1.21.1 Forge（Forge 52.1.21 / Java 21 / mapping official 1.21.1）

| 维度 | 结论与所需改动 |
|---|---|
| 注册 | `DeferredRegister` 仍在；`Registries.CREATIVE_MODE_TAB` 在（1.21.1 用 `CreativeModeTab.builder()` + `displayItems(CreativeModeTab.Output)`，与 1.20.1 同形）⇒ `=` |
| 网络包 | ⚠ **这是 1.21.1 最大改动**：`SimpleChannel` 在 Forge 52 已弃用（`RegisterPayloadHandlersEvent` + `CustomPacketPayload` + `StreamCodec` 为新路）【待验：`javap -cp forge-1.21.1-52.1.21_mapped_official_1.21.1.jar net.minecraftforge.network.simple.SimpleChannel`】⇒ 若类还在则先保留（省一次重写）；不在则 7 个包全部改 `CustomPacketPayload` |
| 配置 | `ForgeConfigSpec` 保留（Forge 52 未移除），`=` |
| Screen | ⚠ `renderBackground(GuiGraphics)` 单参**已移除**（1.20.2 起为 `renderBackground(GuiGraphics,int,int,float)`）⇒ `SignEditScreen:523`、`FontPickScreen:150`、`PosterSelectScreen:303`、`RoadNameEditScreen:159` 四处必改 |
| BER | `render(BE,float,PoseStack,MultiBufferSource,int,int)` 在 1.21.1 未变，`=` |
| OBJ 模型 | `=` |
| 事件总线 | 事件名基本一致，`=`；`ItemProperties.register` 仍在，`=` |
| 渲染特殊 API | ⚠ `GameRenderer.getRendertypeEntityCutoutNoCullShader()`（`TrafficLightRenderer:925,1153`）与 `VertexBuffer.drawWithShader` 需核对；`RenderSystem.getModelViewMatrix()` 返回类型改为 `Matrix4fStack`（仍是 `Matrix4f` 子类，多数调用点 `=`）【待验】 |
| 裸 GL | ⚠ `LampShaderRenderer` 的 `GlStateManager._glGenVertexArrays/_glBindBuffer/_vertexAttribPointer/_drawElements` 需核对是否仍在 1.21.1【待验】 |
| Mixin | ⚠ `compatibilityLevel` 改 `JAVA_21`；`org.spongepowered:mixin:0.8.5:processor` 在 JDK 21 上可能报 `UnsupportedClassVersionError`【待验】⇒ 失败则升 0.8.7/0.8.9 |

### 4.4 1.19.2 Fabric（Fabric Loader 0.16.14 / Fabric API 0.77.0 / Java 17）

| 维度 | 结论与所需改动 |
|---|---|
| 注册 | `Registry.register(Registries.BLOCK, id, obj)`；`BlockEntityType.Builder.of(...).build(null)` 一致；创造标签用 `FabricItemGroup.builder()` + `ItemGroupEvents.modifyEntriesEvent` |
| 网络包 | `ServerPlayNetworking` / `ClientPlayNetworking` + `PacketByteBuf`（1.19.2 是旧 API：`ServerPlayNetworking.registerGlobalReceiver(id, (server,player,handler,buf,sender)->…)`）；`FriendlyByteBuf` 编解码函数**可原样复用**（只换收发壳） |
| 配置 | `forgeconfigapiport 4.2.11`（Fabric，实测存在）⇒ `ForgeConfigSpec` 代码零改动，只把 `ModLoadingContext.registerConfig` 换成 `ForgeConfigApiPort.registerConfig` |
| Screen | ⚠ 同 1.19.2 Forge：无 `GuiGraphics` |
| BER | `BlockEntityRendererRegistry.register(type, Provider)`（Fabric API 1.19.2 有） |
| OBJ | `=` |
| 事件总线 | `WorldRenderEvents.AFTER_ENTITIES`（`net.fabricmc.fabric.api.client.rendering.v1`）替代 `RenderLevelStageEvent`；client tick 用 `ClientTickEvents.END_CLIENT_TICK`；断开用 `ClientPlayConnectionEvents.DISCONNECT`；服务端登录用 `ServerPlayConnectionEvents.JOIN`；命令用 `CommandRegistrationCallback` |
| ⚠ 相机/视场 | **Fabric 无 `ViewportEvent` 等价物** ⇒ `CameraRig` 必须加 mixin（`GameRenderer#renderLevel` 的 `Camera#setup` 之后 / 或 `Camera` 角度计算处）；这是唯一「Forge 有事件、Fabric 只能 mixin」的点 |
| Mixin | `fabric.mod.json` 的 `mixins` 数组声明，`refmap` 由 loom 自动生成（不需要 manifest 的 `MixinConfigs`） |

### 4.5 1.20.1 Fabric（Fabric API 0.92.13 / Java 17）

| 维度 | 结论 |
|---|---|
| 注册 / 网络 / 配置 / BER / OBJ | 同 4.4（Fabric API 0.92.x 的 `BlockEntityRendererRegistry` 仍在） |
| 配置 | `forgeconfigapiport 8.0.3-1.20.1-Fabric`（实测存在） |
| Screen | `GuiGraphics` 已有 ⇒ **与当前 Forge 代码 1:1，`=`** |
| 事件总线 | 同 4.4；`WorldRenderEvents` 1.20.1 有 |
| ⚠ 相机/视场 | 仍需 mixin（Fabric 无 ViewportEvent） |
| Mixin | `fabric.mod.json` 声明**两份**配置：`lupai.mixins.json`（自有）+ `lupai-heishan.mixins.json`（第三方车流，`required:false` + `IMixinConfigPlugin` 守门）。**车流 1.20.1 有 Fabric 版**（0.8.1，2026-12-12 已接）⇒ 装了车流就生效；不装时整份配置一条不应用，零噪音 |
| MTR | ❌ **本格不启用（实现口径，见 §1.1）**。`FABRIC-4.0.5+1.20.1` 确实存在，但实测该 jar **没有 `mtr/data/TrainServer`**（10342 个条目里 0 命中，4.x 已迁 `org.mtr.*`），且 jar 内自带一份 `mtr/libraries/...` 重定位库，直接进 compile classpath 会污染共享源 ⇒ `hrsign-1201-fabric/build.gradle:40-46` 决定不挂 classpath；共享源对 MTR 全走反射，没有编译期引用 |

### 4.6 1.21.1 Fabric（Fabric API 0.116.19 / Java 21）

| 维度 | 结论与所需改动 |
|---|---|
| 注册 | 同 Fabric 流程；创造标签 `FabricItemGroup.builder()`（1.21.1 名称未变）【待验】 |
| 网络包 | ⚠ **完全新 API**：`PayloadTypeRegistry.playC2S().register(id, codec)` + `ServerPlayNetworking.registerGlobalReceiver(payloadType, …)`（1.20.5 起重写）⇒ 7 个包必须写成 `CustomPacketPayload` 记录类 + `StreamCodec` |
| 配置 | `forgeconfigapiport v21.1.6-1.21.1-Fabric`（实测存在） |
| Screen | `GuiGraphics` 有；⚠ `renderBackground` 需 4 参（同 4.3） |
| BER | ⚠ `BlockEntityRendererRegistry` 在 1.21+ 换成 `BlockEntityRendererFactories.register(type, provider)`【待验】 |
| OBJ | `=` |
| 事件总线 | `WorldRenderEvents` 1.21.1 仍在；client tick / 连接事件类名不变 |
| 本模组 mixin | `compatibilityLevel JAVA_21`；**实现口径：1.21.1 的第三方 mixin 只落在 Fabric 侧**——`hrsign-1211-fabric/src/main/resources/lupai-heishan.mixins.json`（`required:false` + plugin 守门，2026-12-12 新增）承载 `HeishanVehicleStopMixin` / `HeishanTrafficRangeMixin` / `JunctionSignalMixin`，因为**车流 1.21.1 有 Fabric 版**（0.8.1，已接）；MTR 在 1.21.1 双端都不可用（Fabric 只有 4.1.0-beta 且包名已变、Forge 无），车流 **Forge 侧无 1.21.1 版** ⇒ **1.21.1-Forge 完全不声明 `MixinConfigs`**（`hrsign-1211-forge/build.gradle:132-134`），自有 mixin 仍只有 `LevelRendererMixin` / `CameraMixin` |
| ⚠ 渲染特殊 API | 同 4.3（shader getter / GlStateManager / `debugQuads`） |

---

## 5. 依赖可用性（全部实测，带下载来源）

### 5.1 MTR（Minecraft Transit Railway）—— 最关键的一条

**实测方法**：`GET https://api.modrinth.com/v2/project/minecraft-transit-railway/version` 全量拉取后按 `game_versions` 过滤。【实测】

| 目标 | Forge | Fabric |
|---|---|---|
| 1.19.2 | ✅ `FORGE-4.0.5+1.19.2`；旧线 `FORGE-1.19.2-3.2.2-hotfix-1` | ✅ `FABRIC-4.0.5+1.19.2`；旧线 `FABRIC-1.19.2-3.2.2-hotfix-1` |
| 1.20.1 | ✅ `FORGE-4.0.5+1.20.1`；旧线 `1.20.1-3.2.2-hotfix-2`（本地另有 3.6.7.1） | ✅ `FABRIC-4.0.5+1.20.1` |
| 1.21.1 | ❌ **没有 Forge 版**（该版本线只有 `FABRIC-4.1.0-beta.1/beta.2+1.21.1`） | ✅ `FABRIC-4.1.0-beta.2+1.21.1`（beta） |

下载：`https://api.modrinth.com/v2/project/minecraft-transit-railway/version` 取 `files[0].url`（CDN 直连可用，实测 80.7 MB / 106.4 MB）。国内镜像可走 `https://bmclapi2.bangbang93.com/` 的 maven，但 MTR 本体只发在 Modrinth/CurseForge。

**⚠ 致命细节（实测证据）**：MTR 4.x **把包名从 `mtr.*` 改成了 `org.mtr.*`**，并且 3.x 的 `mtr.data.TrainServer` 在 4.0.5 里**不存在**（已核实 4.0.5 forge 1.19.2 jar 的类清单：有 `org/mtr/core/data/PathData.class`，无任何 `TrainServer.class`，新增 `org/mtr/core/simulation/Simulator`、`VehiclePosition$BlockedSegment`、`SignalBlockUpdate`）。
⇒ 现工程的 `@Mixin(targets = "mtr.data.TrainServer")` 在 MTR 4.x 上**必然找不到目标**（`required:false` 所以不崩，但功能静默失效）。

**最终实现口径（0.1.0 实际交付，见 §1.1）**：**只有 1.20.1-Forge 一格带 MTR 桥接**（`lupai-mtr.mixins.json` + 本地 `libs/MTR-forge-1.20.1-3.6.7.1.jar`，实测含 `mtr/data/TrainServer`、`mtr/path/PathData`）；其余五格**MTR 一律不启用**，红绿灯走模组自带本地四相位（⚠ 这条只说 MTR；**黑山车流是另一回事**，2026-12-12 起 1.20.1-Fabric / 1.21.1-Fabric 也已接上，见 §1.1 与 `docs/trafficpulse-fabric-integration.md`）：

| 版本 | MTR 桥接 | 为什么 |
|---|:-:|---|
| 1.20.1 Forge | ✅ 启用 | 唯一同时满足「有 3.x 的 jar」+「Mixin AP 能解析 `mtr.data.TrainServer`」的格子 |
| 1.19.2 Forge | ❌ | MTR 3.2.2 的 1.19.2 jar 确实存在，但 **Mixin AP 在 1.19.2 两头堵**（挂 classpath 报「public target 应写在 `value` 里」，不挂报「target could not be found」）⇒ `hrsign-1192-forge/build.gradle:69-78` |
| 1.19.2 Fabric | ❌ | 同上，且 Fabric 侧还要额外处理 intermediary |
| 1.20.1 Fabric | ❌ | `FABRIC-4.0.5` 实测无 `TrainServer`（0 命中）；jar 内自带重定位库，进 classpath 会污染共享源 ⇒ `hrsign-1201-fabric/build.gradle:40-46` |
| 1.21.1 双端 | ❌ | Forge 无 MTR；Fabric 只有 4.1.0-beta 且包名已变 ⇒ `hrsign-1211-fabric/build.gradle:40-43` |

发布页/文档要写清：**装了 MTR 4.x 也不会崩，只是「红灯拦车」不生效**；装了 MTR 3.x 也只有 1.20.1-Forge 有联动。

### 5.2 Architectury（结论：**建议不用**）

【实测】`https://maven.architectury.dev/dev/architectury/architectury-{forge,fabric}/maven-metadata.xml`

| 目标 | 坐标 | 状态 |
|---|---|---|
| 1.19.2 | `dev.architectury:architectury-forge:6.5.90` / `architectury-fabric:6.5.90` | ✅ 双加载器都有 |
| 1.20.1 | `9.2.14`（本地 `libs/architectury-forge-9.2.14.jar` 就是它） | ✅ 双加载器都有 |
| 1.21.1 | `architectury-fabric:13.0.6` ✅ / **`architectury-forge` 最高只到 11.0.10**，没有 13.x ❌ | Forge 侧**不可用** |

⇒ 如果引入 Architectury 做抽象层，1.21.1-Forge 这一格就断了，等于要写两套抽象。
**建议自建抽象层（6 个薄适配器，见 `arch-plan.md` §4），不引入 Architectury。** Architectury 只作为「配置/网络壳代码写不出来时」的 1.19.2/1.20.1 备选。

### 5.3 其它依赖（每条都给可照抄的坐标）

| 依赖 | 1.19.2 | 1.20.1 | 1.21.1 | 来源/备注 |
|---|---|---|---|---|
| Forge | `1.19.2-43.5.2` | `1.20.1-47.4.29`（现工程 47.4.15 可用） | `1.21.1-52.1.21` | 【实测】bmclapi maven-metadata；`forge-<v>-userdev.jar` 三版本均存在（HEAD 200）⇒ ForgeGradle 有料可吃 |
| ForgeGradle | `6.0.54`（最新） | 同 | 同 | 【实测】`net/minecraftforge/gradle/ForgeGradle/maven-metadata.xml` |
| Fabric Loader | `0.16.14` | 同 | 同 | 【实测】maven HEAD 200；loader 与 MC 版本无关 |
| Fabric API | `0.77.0+1.19.2`（任务书 0.76.x 亦可） | `0.92.13+1.20.1`（任务书 0.92.6 亦可） | `0.116.19+1.21.1`（任务书 0.116.12 亦可） | 【实测】Modrinth 最新 release |
| fabric-loom | `1.7.4` | `1.7.4` | `1.9.2`（或 1.10.5） | 【实测】maven HEAD 200 |
| forgeconfigapiport（Fabric 侧的 `ForgeConfigSpec`） | `4.2.11` | `v8.0.3-1.20.1-Fabric` | `v21.1.6-1.21.1-Fabric` | 【实测】Modrinth：**三版本 Fabric 都有** ⇒ 配置代码可共享 |
| Mixin AP | `org.spongepowered:mixin:0.8.5:processor` | 同 | 同（JDK21 若报错升 0.8.7） | 【待验】 |
| MTR | 3.2.2 jar 存在但**桥接不启用**（Mixin AP 两头堵） | 3.6.7.1（本地 `libs/`）**桥接启用** | Fabric 4.1.0-beta（不兼容）/ Forge 无 ⇒ **双端都不启用** | 得 ≠ 用：见 §5.1 的「最终实现口径」表 |
| 黑山车流 TrafficPulse | ❌ 无该版本（官方只发了 1.20.1 Forge + 1.20.1/1.21.1 Fabric） | ✅ 两份都有：Forge `trafficpulse-heishan-forge-0.8.0-1.20.1`、Fabric `trafficpulse-heishan-fabric-0.8.1-1.20.1`（本地 `libs/`） | Fabric ✅ `trafficpulse-heishan-fabric-0.8.1-1.21.1`；**Forge 侧没有**（1.21.1 只发 Fabric / NeoForge） | 1201-Forge 走 manifest 声明 `JunctionSignalMixin`/`LampRendererGuardMixin`；两个 Fabric 格走独立配置 `lupai-heishan.mixins.json`（**不改第三方 jar**） |
| Oculus / Iris | Oculus（Forge 专属）/ Iris（Fabric） | 同 | 同 | 代码里是**反射探测** `net.irisshaders.iris.api.v0.IrisApi`（Oculus 内嵌同名）⇒ 两侧都能用，`=` |
| IVR | ❌ | ✅（Forge） | ? | 全反射注册，缺席即跳过 |

### 5.4 拿不到时的降级方案

> 说明：下表的「降级动作」里有 4 条在 0.1.0 里**已经落地**（不是待办），标了 ✅已落地。

| 缺什么 | 降级动作 | 影响面 |
|---|---|---|
| 1.21.1 的 MTR（Forge 无 / Fabric 是 beta 且不兼容） | ✅已落地：不声明 `MixinConfigs`（Forge）/ mixin 配置只剩自有 `LevelRendererMixin`+`CameraMixin`（Fabric），配置项标 UNSUPPORTED | 少一个功能，不崩 |
| 1.19.2 的 MTR（jar 有、Mixin AP 不可行） | ✅已落地：1.19.2 发布 jar 不带 MTR mixin，`lupai.mixins.json` 为空配置 | 少一个功能，不崩 |
| 1.20.1-Fabric 的 MTR（4.0.5 无 TrainServer） | ✅已落地：不挂 classpath、无 mtr mixin | 少一个功能，不崩 |
| Architectury 1.21.1-Forge | 不引入 Architectury，用自建 6 个适配器（本来就是首选） | 0 |
| 黑山车流 1.19.2（两端）/ 1.21.1-Forge | ✅已落地：这 3 格都没有车流 mixin，相位退回模组自带四相位 | 灯色与车流不一致（视觉差异） |
| — 黑山车流 1.20.1-Fabric / 1.21.1-Fabric | ✅已落地（2026-12-12）：mixin 注入接管 `WorldVehicleRenderer.draw` 里的 `TrafficNetwork.visit` + 相位桥，玩家装官方车流即生效 | 不装车流时整份配置一条不应用（`required:false` + plugin 守门），日志零噪音 |
| forgeconfigapiport 某版本拿不到 | 自写 JSON 配置（3 个字段，~120 行），Forge 侧仍用 `ForgeConfigSpec` | 配置文件格式分叉（`.toml` vs `.json`） |
| ForgeGradle 对 1.21.1 失败 | 该版本 Forge 先出「能加载、不崩、基础放置/编辑可用」的最小版，1.21.1 只发 Fabric 正式版 | 版本覆盖少一格 |

---

## 6. 版本敏感 API 明细（逐条，带文件:行号）

| API | 现状位置 | 1.19.2 | 1.20.1 | 1.21.1 | 判定 |
|---|---|---|---|---|---|
| `GuiGraphics`（整类） | 6 文件 / 2170 行 GUI | ❌ 不存在 | ✅ | ✅ | 1.19.2 必改 |
| `renderBackground(GuiGraphics)` 单参 | `SignEditScreen:523`, `FontPickScreen:150`, `PosterSelectScreen:303`, `RoadNameEditScreen:159` | `renderBackground(PoseStack)` | 单参存在 | ❌ 需 4 参 | 两侧各改一次 |
| `new ResourceLocation(ns,path)`（12 处） | `SignRenderer:42,95`、`TrafficLightRenderer` 11 处、`ArmNet:31`、`PosterNet:62`、`PosterSelectScreen:418`、`SignEditScreen:447` | ✅ | ✅ | ⚠ 已 deprecate（未移除）【待验】 | 若报错改 `ResourceLocation.fromNamespaceAndPath` |
| `Registries.CREATIVE_MODE_TAB` | `ModBlocks:31,116` | ❌ 无此 registry | ✅ | ✅ | 1.19.2 降级 |
| `BlockBehaviour.Properties.dynamicShape()` | `ModBlocks:39,49,59,91` | ✅【待验】 | ✅ | ⚠ 1.20.5+ 可能移除【待验】 | 报错则删该行（有 `noOcclusion` 兜底） |
| `GameRenderer.getRendertypeEntityCutoutNoCullShader()` | `TrafficLightRenderer:925,1153` | ✅ | ✅ | ⚠【待验】 | 缺失→关静态池回退逐顶点 |
| `VertexBuffer.drawWithShader(Matrix4f,Matrix4f,ShaderInstance)` | `TrafficLightRenderer` | ✅ | ✅ | ⚠【待验】 | 同上 |
| `GlStateManager._glGenVertexArrays` 等 9 个 `_xxx` | `LampShaderRenderer:87-224` | ✅【待验】 | ✅ | ⚠【待验】 | 缺失→该文件整段降级（灯箱不走自管 shader） |
| `RenderType.debugQuads()` / `debugFilledBox()` | `SignLodRenderer:118,148`、`SignRenderer:283` | ⚠ debugFilledBox【待验】 | ✅ | ✅ | 仅调试分支，缺则跳过 |
| `TooltipFlag` | `SignWrenchItem`, `TrafficLightCopierItem` | ✅（类） | ✅（类） | ✅（接口，`appendHoverText` 签名不变） | `=` |
| `SimpleChannel` | `ArmNet:30`, `PosterNet:61` | ✅ | ✅ | ⚠ 弃用/可能移除【待验】 | 大改点 |
| `ForgeConfigSpec` | `LupaiConfig` | ✅ | ✅ | ✅（Forge 52 保留） | `=` |
| `FMLPaths.GAMEDIR`（9 处） | 见 §3 | 抽 `GameDirs` | 同 | 同 | 一次抽象 |
| `DistExecutor.unsafeRunWhenOn` | `SignBlock:303,307`、`TrafficLightBlock:155` | 抽 `ClientOpener` | 同 | 同 | 一次抽象 |
| `pack.mcmeta` `pack_format` | 现 **9** | 9 | **15** | **34** | 每版本一份 |
| Mixin `compatibilityLevel` | `lupai.mixins.json` | `JAVA_17` | `JAVA_17` | `JAVA_21` | 每版本一份 |

---

## 7. 待实测清单（每条给了判据，不能只写「应该没问题」）

在对应工程**首次 `gradlew build` 后**执行，结果回填本文件。

```powershell
# ① 1.21.1 Forge：SimpleChannel / shader getter / GlStateManager 是否还在
$jar = (Get-ChildItem "$env:USERPROFILE\.gradle\caches\forge_gradle\minecraft_user_repo\net\minecraftforge\forge\1.21.1-52.1.21_mapped_official_1.21.1" -Filter *.jar | Select -First 1).FullName
javap -cp $jar net.minecraftforge.network.simple.SimpleChannel
javap -cp $jar net.minecraft.client.renderer.GameRenderer | Select-String 'Rendertype.*Shader'
javap -cp $jar com.mojang.blaze3d.platform.GlStateManager | Select-String '_glGenVertexArrays|_drawElements'

# ② 1.19.2 Forge：CreativeModeTab registry、consumerMainThread、dynamicShape
$jar = (Get-ChildItem "$env:USERPROFILE\.gradle\caches\forge_gradle\minecraft_user_repo\net\minecraftforge\forge\1.19.2-43.5.2_mapped_official_1.19.2" -Filter *.jar | Select -First 1).FullName
javap -cp $jar net.minecraft.core.registries.Registries | Select-String CREATIVE
javap -cp $jar net.minecraft.world.level.block.state.BlockBehaviour`$Properties | Select-String dynamicShape
javap -cp $jar net.minecraftforge.network.simple.SimpleChannel`$MessageBuilder

# ③ 1.21.1 Fabric：BER 注册器类名
# 在 1211-fabric 工程里：
#   Class.forName("net.fabricmc.fabric.api.client.rendering.v1.BlockEntityRendererFactories")

# ④ MTR 3.x 的类清单（1.19.2 已验过，结论：jar 有、但 Mixin AP 不可行 ⇒ 不启用）
Add-Type -AssemblyName System.IO.Compression.FileSystem
# libs/MTR-forge-1.19.2-3.2.2-hotfix-1.jar（62 MB，已下载并在 hrsign-1192-forge/build.gradle:70-71 注释里记录）：
#   (ZipFile::OpenRead).Entries | ? FullName -match 'mtr/data/TrainServer.class|mtr/path/PathData.class'
# ⇒ 命中 ⇒ 是 3.x 线；但 3.2.2 的 PathData **没有 getEndingPos()**，适配稿留在
#   hrsign-common/scripts/overrides-1192/（见 build.gradle:77-78）
```

**已完成的实测**（本次审计 + 后续移植任务做了，可当既成事实用）：
- ✅ MTR 4.0.5（forge 1.19.2）jar 类清单：`org/mtr/*`，无 `TrainServer`
- ✅ Forge 三版本 + userdev 存在性；Fabric loom/loader/fabric-api/forgeconfigapiport/architectury 版本
- ✅ 本工程 `libs/MTR-forge-1.20.1-3.6.7.1.jar` 内 `mtr/data/TrainServer.class`、`mtr/path/PathData.class` 存在
- ✅ `libs/MTR-forge-1.19.2-3.2.2-hotfix-1.jar` 同样是 3.x 线（含上述两类），但 **1.19.2 的 Mixin AP 无法为本模组生成可用 refmap** ⇒ 该格不启用桥接（§5.1）
- ✅ `libs/MTR-fabric-4.0.5+1.20.1.jar`（10342 条目）**0 命中 `TrainServer`** ⇒ 1.20.1-Fabric 不启用桥接

---

## 8. 已知缺陷（本次审计顺带发现，不属本任务范围，登记备查）

| # | 缺陷 | 位置 | 严重度 | 备注 |
|---|---|---|---|---|
| D1 | `pack_format=9` 但目标是 1.20.1 | `src/main/resources/pack.mcmeta` | 低 | 进游戏弹资源包版本警告；六版本各自一份时顺手修正 |
| D2 | `build.gradle` 用 47.4.15，最新 47.4.29 | `gradle.properties:forge_version` | 低 | 不影响构建 |
| D3 | MTR mixin 目标与 MTR 3.x 强耦合，玩家装 4.x 静默失效 | `TrainServerSignalMixin:33` | 中 | 需要在发布页写清楚 |
| D4 | AGENTS.md 第 7 节「左/右栏出口三元组」仍不一致 | `JunctionFinder.junctionExits` | 中 | 桶 A 文件，六版本共享一份 ⇒ **修一次六个版本都好**，建议在 1201-forge 首次实机测试时一并定位 |
| D5 | AGENTS.md 提到 `TrafficPulseRenderHook`（`AFTER_SKY` 递矩阵），当前源码里**不存在**该类 | `AGENTS.md` §红绿灯/TrafficPulse 段 | 低 | 文档与代码已脱节；现役是 `client/traffic/TrafficPulseSignals` + `JunctionSignalMixin` |
