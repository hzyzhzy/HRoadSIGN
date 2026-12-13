# HRoadSIGN 1.21.1 移植笔记（Forge + Fabric，首发 beta）

> 适用工程：`C:\Users\hzy\mcstudio\hrsign-1211-forge` / `hrsign-1211-fabric`
> 共享源：`hrsign-common`（`src/core` = 桶 A、`src/1211` = 桶 B）+ 活源直取（数据层）
> 本文所有 API 结论都是 **javap 实测**，不是「应该没问题」。

---

## 1. 产物

| 加载器 | jar | 大小 | 构建时刻 |
|---|---|---|---|
| Forge 52.0.28 | `hrsign-1211-forge/build/libs/HRoadSIGN-0.1.0+mc1.21.1-forge.jar` | 4,159,161 B | 19:23:36 |
| Fabric 0.17.2 + API 0.116.19 | `hrsign-1211-fabric/build/libs/HRoadSIGN-0.1.0+mc1.21.1-fabric.jar` | 4,164,895 B | 19:24:25 |

- `pack.mcmeta` 两边都是 **pack_format 34**（1.21.1）。
- Forge 的 `META-INF/mods.toml` 里 `version="0.1.0-beta1"`、`description` 带 **(BETA)** —— 游戏内可见的 beta 标记；jar 文件名保持 `0.1.0+mc1.21.1-forge`（与另外四个版本同一命名规则）。
- Fabric 的 `fabric.mod.json` 同样在 description 里标 BETA。
- jar 内已确认含 `com/hzy/lupai/api/{ItemNbt,MeshNormals}.class`（1.21.1 专用的两处兼容层）。

---

## 2. port-matrix §7 三处「存亡未定」API：javap 结论

用 `forge-1.21.1-52.0.28_mapped_official_1.21.1.jar` 实测（`javap -cp <jar> <class>`）：

| # | API | 结论 | 影响 |
|---|---|---|---|
| ① | `net.minecraftforge.network.simple.SimpleChannel` | **类没了**（javap 报「找不到类」），但同名新类 `net.minecraftforge.network.SimpleChannel` 还在，且 `messageBuilder(...).encoder().decoder().consumerMainThread().add()` **四段式接口原样保留** | 网络层**不用**改成 NeoForge 那套 `RegisterPayloadHandlersEvent`/`PayloadRegistrar`（那两个类在 Forge 52.0.28 里**根本不存在**，javap 验证）。只需换包名 + 用 `ChannelBuilder.named(...).simpleChannel()` |
| ② | `GameRenderer.getRendertypeEntityCutoutNoCullShader()` | **在**（还有 `getRendertypeSolidShader` 等一整排） | 灯箱/本体渲染的静态池**不用降级**，`VertexBuffer.drawWithShader(Matrix4f,Matrix4f,ShaderInstance)` 也在 |
| ③ | `GlStateManager._glGenVertexArrays / _glBindVertexArray / _glBindBuffer / _glBufferData / _vertexAttribPointer / _drawElements / _glDeleteVertexArrays` | **全在** | `LampShaderRenderer` 的自管 VAO/VBO/IBO 管线**原样保留**，`POOL_ENABLED` 不必关 |

结论：**三条最坏回退一个都没用上**，网络层与灯箱 VBO 池都是「换实现壳、语义不变」。

---

## 3. 真正踩到的 1.21.1 API 断裂（逐条，全部已修）

| 断裂点 | 1.20.1 写法 | 1.21.1 写法 | 处理位置 |
|---|---|---|---|
| `ResourceLocation` 构造器 | `new ResourceLocation(ns, path)` | 构造器 **private**（javap 实测），只有 `fromNamespaceAndPath(ns, path)` | core/活源统一 filter；`src/1211` 内直接改 |
| 方块交互 | `use(BlockState, Level, BlockPos, Player, Hand, HitResult) : InteractionResult` | `useItemOn(ItemStack, BlockState, Level, BlockPos, Player, Hand, HitResult) : ItemInteractionResult`（另有 `useWithoutItem`） | 活源方块文件 filter 改写（`sidedSuccess` 常量在 `ItemInteractionResult` 上仍存在；`PASS` → `PASS_TO_DEFAULT_BLOCK_INTERACTION`） |
| 方块 codec | 不需要 | `HorizontalDirectionalBlock.codec()` 是 **abstract** | filter 往类声明后插 `MapCodec.unit(this)` |
| BlockEntity NBT | `saveAdditional(tag)` / `load(tag)` / `getUpdateTag()` | 都多一个 `HolderLookup.Provider`：`saveAdditional(tag, regs)` / `loadAdditional(tag, regs)` / `getUpdateTag(regs)` | `prepCore1211` 任务改写 core 的 2 个 BE |
| ItemStack NBT | `getTag()` / `getOrCreateTag()` | 没了，改 `DataComponents.CUSTOM_DATA` + `CustomData` | `src/1211/api/ItemNbt` 兼容层 + 改写 4 处调用 |
| `appendHoverText` | 第二参 `Level` | 第二参 `Item.TooltipContext` | filter |
| `Screen.renderBackground` | `renderBackground(GuiGraphics)` | 4 参：`(GuiGraphics, int, int, float)` | 4 个界面逐个改 |
| `mouseScrolled` | `(double,double,double)` | 多一个横向量：`(double,double,double,double)` | 2 个界面改 |
| `PoseStack.mulPoseMatrix` | 存在 | 只剩 `mulPose(Matrix4f)` | SignEditScreen |
| `VertexConsumer` 整代 | `vertex/color/uv/overlayCoords/uv2/normal/endVertex` | `addVertex/setColor/setUv/setUv1/setUv2/setNormal`，`endVertex` 取消 | core/活源/1211 全线 filter + `WorldVC` 重写 |
| 法线矩阵重载 | `normal(Matrix3f, x,y,z)` | 只有 `setNormal(Pose, x,y,z)` | `src/1211/api/MeshNormals` 补等价变换 |
| `BufferBuilder` | `new BufferBuilder(int)` + `begin()/end()` | `new BufferBuilder(ByteBufferBuilder, Mode, VertexFormat)` + `buildOrThrow()` → `MeshData`（必须 close） | `LampShaderRenderer` / `TrafficLightRenderer` 两处静态池 |
| `MinecraftServer.getServerIp()` | 存在 | 改名 `getLocalIp()` | 活源 SignBlock filter |
| `RenderLevelStageEvent.getPoseStack()` | 返回 `PoseStack` | 返回 **`Matrix4f`** | Forge 侧自己造一个空 PoseStack（语义见注释：TAU 处原本就是已配平的空栈） |
| `Camera.setup` / `LevelRenderer.renderLevel` | `renderLevel(PoseStack, float, long, ...)` | `renderLevel(DeltaTracker, boolean, Camera, GameRenderer, LightTexture, Matrix4f, Matrix4f)` | Fabric 侧 mixin 注入点与签名重写；`Camera.setup` 签名未变 |
| `forgeconfigapiport`（Fabric） | `fuzs.forgeconfigapiport.api.config.v2.ForgeConfigRegistry`（8.0.3） | `fuzs.forgeconfigapiport.fabric.api.forge.v4.ForgeConfigRegistry`（**v21.1.6**） | FabricConfig |

---

## 4. Forge 侧 dev 运行的三个坑（不是代码问题，是 ForgeGradle 6.0.54 对 1.21.1 支持不全）

1. **`reobfJar` 不存在** —— 1.20.5+ 起 Forge 生产名=官方名，`finalizedBy 'reobfJar'` 会直接
   `Task with path 'reobfJar' not found`。骨架里默认带着这一行，必须删。
2. **`Module jopt.simple not found, required by cpw.mods.modlauncher`** —— FG 没把 jopt-simple 放进
   运行 classpath，而 Forge 的传递依赖还会把它抬到 **6.0-alpha-3**（那一版 MANIFEST 写着
   `Automatic-Module-Name: joptsimple`，模块名对不上）。修法：
   `implementation 'net.sf.jopt-simple:jopt-simple:5.0.4'` + `resolutionStrategy.force` 钉版本
   （5.0.4 没有 Automatic-Module-Name，模块名由文件名推导正好是 `jopt.simple`，与 modlauncher
   module-info 一致 —— Forge 自己的安装器用的也是 5.0.4）。
3. **`mods.toml 构造 0 mods`** —— 1.21.1 的 FML 没有老的 `-Dfml.modFolders`（fmlloader 里搜不到这个
   字符串），dev 模组由 `ForgeDevLocator` 从 **classpath 上的某一个目录**里找，要求同一个目录里既有
   `META-INF/mods.toml` 又有 `@Mod` 的 class。Gradle 默认把 classes 和 resources 分成两个目录 ⇒ 必崩。
   修法：`sourceSets.main.output.resourcesDir = build/classes/java/main`（合成一份，这也是 1.21 官方
   MDK 的实际布局），并给 `jar` 加 `duplicatesStrategy = EXCLUDE`。
4. 附带：`FMLJavaModLoadingContext.get()` / `ModLoadingContext.get()` 在 52.0.28 只是 **deprecated**，
   仍可用；`mods.toml` **不能带 BOM**（PowerShell `Set-Content -Encoding UTF8` 会写 BOM，
   nightconfig 会报 `Invalid bare key: '﻿modLoader'` —— 实机踩过）。

---

## 5. 共享源装配（**没有物理复制数据层**）

`hrsign-1211-sources.gradle`（两个工程 `apply from:` 同一份）做四件事：

1. `srcDirs = [src/main/java, ../hrsign-common/src/1211/java]`（桶 C + 桶 B）
2. `prepCore1211`（Sync，**每次编译都重跑**）：把 `hrsign-common/src/core` 落一份到
   `build/core1211`，只改写 4 个 1.21.1 断裂文件（2 个 BE + CopierItem + Net.java 的 ResourceLocation）
3. `syncLiveSources`（Sync）：从活源 `HZY Road Signs/src/main/java/com/hzy/lupai` 取
   `data/`(6) + `render/`(4) + `SignDataProvider` + `SignBlock` + `TrafficLightBlock`，
   只做平台无关改写（`FMLPaths`→`GameDirs`、`DistExecutor` 三行块折叠、`ResourceLocation`、
   `VertexConsumer` 换代、方块交互签名）
4. 两个 Sync 都加了 `outputs.upToDateWhen { false }`：改写逻辑不在 mtime 依赖里，
   否则会拿到上一次的旧产物（踩过：加了 tooltip 改写但产物没变）

**活源 mtime 记录（开工 → 交付）**

| 文件 | 开工 16:20 | 交付 19:23 |
|---|---|---|
| JunctionFinder.java | 15:22:26 | 18:53:52 |
| SignContent.java | 16:02:41 | 18:56:35 |
| SignDataProvider.java | 16:02:50 | 18:25:44 |
| SignBlock.java | —— | 18:17:51 |
| AsphaltProbe.java | —— | 18:06:01 |

⚠ 交付前活源一直在变（17:43 / 17:57 / 18:03 / 18:17 / 18:25 / 18:53 / 18:56），其中两次处于
**中间态、本身编译不过**（`SignContent.loadedBuildVer` 未声明、`AsphaltProbe.lowestLevel` 的
`refY` 类型不匹配、`JunctionFinder` 把 `RoadNet.Node.x`(double) 传给 `int` 形参）。
后者用 filter 补了 `(int)` 转换让 1.21.1 能编过（用户把签名统一回 double 后这条也不会报错），
**没有改活源本身**。

---

## 6. 降级（不静默删功能）

| 功能 | 1.21.1 状态 | 原因 |
|---|---|---|
| MTR 信号桥接 | **UNSUPPORTED**（两个加载器都关） | 1.21.1 只有 `FABRIC-4.1.0-beta.2`，无 Forge 版；且 MTR 4.x 迁到 `org.mtr.*`、没有 `mtr.data.TrainServer` ⇒ 现有 mixin 无目标 |
| 黑山车流（TrafficPulse） | 1.21.1-Fabric ✅ 启用；1.21.1-Forge ❌ 无 | 上游 1.21.1 只有 Fabric/NeoForge，没有 Forge 版（2026-12-12 更正） |
| 混合 mixin 配置 | **不需要**：Forge 侧零 mixin（全走原生事件），Fabric 侧 2 个 MC mixin | —— |
| 光影（Iris/Oculus） | 未测（不阻塞） | 1.21.1 无对应光影包环境 |

配置项里 `MTR_ENABLE` 保留（默认 false），代码走反射，缺类自动静默。

---

## 7. 实机验证

### 7.1 Forge 1.21.1（`mcstudio_game`，探针可用）
- 启动 → 下载 1.21.1 assets → 进世界（`/quickPlaySingleplayer FlatTest`，世界由 1.20.1 升级而来）
- 首启踩到两个**真空洞**：① `EntityRenderersEvent` 早于 common setup ⇒ `ModRefs` 还是 null
  （NPE 在 `ClientSetup:31`）→ 改成直接读 `ModBlocks` 的 `RegistryObject`；
  ② 世界未开作弊 ⇒ 所有命令「Unknown or incomplete command」→ 用「Open to LAN → Allow Commands: ON」解决
- `/give` 四件套全部成功（聊天栏回显 `Sign Wrench` / `Junction Guide Sign (Large)` / `Light Pole` / `Road Name Sign (Small)`）
- `/setblock` 放置 `lupai:sign_big` / `lupai:traffic_light` / `lupai:sign_small` → 三个都渲染出来
- **latest.log：0 ERROR / 0 FATAL**（234 行）
- 截图：`hrsign-1211-forge/docs/smoke-evidence/01-forge1211-大牌+红绿灯+小牌.png`（同目录还有 02 全景、03 牌面缓存 PNG）

### 7.2 Fabric 1.21.1（**工坊探针不可用**）
- 工坊探针是 Forge 模组，Fabric loader 不认 ⇒ `mcstudio_game wait/screenshot` 永远 `ready:false`
  （t4 就记过这条）。截图改用 **Win32 `PrintWindow(PW_RENDERFULLCONTENT)`**（`hrsign-1211-fabric/shot.ps1`）
- 客户端实测日志：`lupai 0.1.0+mc1.21.1-fabric` / 网络通道已建立（payload 双向注册）/
  方块与物品已注册 / 配置已注册 / 路牌渲染器已注册 /
  **`CameraMixin 已生效：Camera.setup TAIL`** / **`LevelRendererMixin 已生效：renderLevel TAIL`** /
  `OBJ 载入: 214 顶点…` / `红绿灯模型载入: 主杆=true 灯箱=true 灯面=12/12` / `LOD: 索引=2`
- 进世界后同一份存档里的 `sign_big` / `traffic_light` / `sign_small` **全部渲染出来**（截图见下）
- **latest.log：0 ERROR / 0 FATAL**（203 行）
- 截图：`hrsign-1211-fabric/docs/smoke-evidence/01-fabric1211-inworld.png`
- ⚠ 已知限制：Fabric 侧没做「客户端内 `/give` + `/setblock`」——
  这台机器上同时跑着队友的 1.20.1 / 1.19.2 客户端，键盘注入按标题匹配会误伤他们的窗口
  （踩过一次）。Fabric 侧的「方块已放置且渲染正确」用**同一份已含方块的存档**验证
  （方块是 Forge 会话用 `/setblock` 放进世界并存盘的，方块 ID 与 BE 数据跨加载器通用）。

---

## 8. jar 里到底有什么（两个 jar 都核过）

- forge：246 条目；`META-INF/mods.toml`（`version="0.1.0-beta1"`）、`pack.mcmeta`(34)、
  `assets/lupai/**` 117 条（含 16 个 OBJ、字体、贴图）
- fabric：250 条目；`fabric.mod.json`（`depends`: fabricloader ≥0.16 / fabric-api ≥0.116 /
  minecraft ~1.21.1 / java ≥21 / forgeconfigapiport ≥21.1.6）、`lupai.mixins.json`
  （`compatibilityLevel: JAVA_21`，client 段 `LevelRendererMixin` + `CameraMixin`）、`pack.mcmeta`(34)
