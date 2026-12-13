# Fabric 平台层约定（1.20.1 已实测跑通）| 给 port-1192 / port-1211 照抄

> 本文是 **hrsign-1201-fabric 的实现记录 + 照抄指南**。
> 基线：`C:\Users\hzy\mcstudio\hrsign-1201-fabric`（已 `build` 出 jar，已 `runClient` 进世界放牌截图）。
> 配套：`docs/arch-plan.md`（目录方案）、`docs/port-matrix.md`（归类判定）。
> ⚠ 本文与 arch-plan 有 **4 处修正**（§7），照抄时以本文为准 —— 那些都是实测撞出来的。

---

## 0. ⚠ 最重要的一条：数据层是「活源直取」，不是复制

用户在**持续修改**数据层（15:22 / 15:49 / 15:59 连续几轮），所以下面这些文件**绝不能复制**进
`hrsign-common` —— 一旦复制就要人工同步六个工程，必漏：

| 活源路径（唯一真相） | 文件 |
|---|---|
| `HZY Road Signs/src/main/java/com/hzy/lupai/data/` | JunctionFinder / SignContent / RoadNet / JunctionDump / RoadNames / **AsphaltProbe**（新） |
| `HZY Road Signs/src/main/java/com/hzy/lupai/render/` | LargeSignPainter / SmallSignPainter / RoadNamePainter / ObjModel |
| `HZY Road Signs/src/main/java/com/hzy/lupai/client/SignDataProvider.java` | 单文件 |

机制（`build.gradle` 里的 `syncLiveSources` 任务）：**每次编译前**从活源重新取到
`build/synced-live/`，并顺手只做**一处**必要改写 —— Forge 的 `FMLPaths.GAMEDIR.get()` → `GameDirs.gameDir()`。

```groovy
def liveModSrc = 'C:/Users/hzy/mcstudio/HZY Road Signs/src/main/java/com/hzy/lupai'

tasks.register('syncLiveSources', Sync) {
    filteringCharset = 'UTF-8'
    into layout.buildDirectory.dir('synced-live')
    def patchForgePaths = { String line ->
        line.replaceAll('net\\.minecraftforge\\.fml\\.loading\\.FMLPaths\\.GAMEDIR\\.get\\(\\)',
                        'com.hzy.lupai.api.GameDirs.gameDir()')
            .replaceAll('FMLPaths\\.GAMEDIR\\.get\\(\\)', 'com.hzy.lupai.api.GameDirs.gameDir()')
            .replaceAll('^\\s*import net\\.minecraftforge\\.fml\\.loading\\.FMLPaths;\\s*$', '')
    }
    from("$liveModSrc/data")   { into 'com/hzy/lupai/data';   filter patchForgePaths }
    from("$liveModSrc/render") { into 'com/hzy/lupai/render'; filter patchForgePaths }
    from("$liveModSrc/client/SignDataProvider.java") {
        into 'com/hzy/lupai/client'; filter patchForgePaths
    }
}
// ★ 用 Task Provider 作 srcDir：Gradle 自动建立到 compileJava / sourcesJar / jar 的依赖
sourceSets.main.java.srcDir(tasks.named('syncLiveSources'))
```

**为什么不用裸 `srcDir` 直指活源目录**（虽然更短）：
- `srcDir` 是**目录级**的。`data/` 里的 `RoadNames.java` 含 `FMLPaths` ⇒ 裸 srcDir 直接编译失败；
- `client/` 包里绝大多数是 Forge 代码，整目录指过去会和 `src/1201` 的同名类**重复**；
- `Sync` + 文件级 `from` 才能既活取、又只做必要改写、又精确到单文件。

**实测**：改完后 `gradlew build` 从活源取到 11 个文件、`FMLPaths` 命中数降为 0、
2 处替换成 `GameDirs.gameDir()`（`SignDataProvider:151`、`RoadNames:55`），
用户 15:59 最新版（含新文件 `AsphaltProbe`）一次编译通过。

---

## 1. 目录结构（物理只有一份共享源）

```
C:\Users\hzy\mcstudio\
├─ hrsign-common\                        # 不是可构建工程，没有 build.gradle
│  ├─ src\core\java\com\hzy\lupai\       # 桶 A + 平台抽象：三版本 × 双加载器完全同源
│  │  ├─ Lupai.java                      # ← 门面：MOD_ID / LOG / init()（原 Lupai 的 @Mod 部分已剥离）
│  │  ├─ api\                            # ← 平台抽象（共 6 个文件，见 §2）
│  │  │  ├─ GameDirs.java  ModRefs.java  Refl.java
│  │  │  └─ Net.java       NetChannel.java  NetCtx.java  NetworkPayload.java
│  │  ├─ (data\ 与 render\ 不在这里 —— 走活源，见 §0)
│  │  ├─ block\   ISignTool / SignBlockEntity / TrafficLightBlockEntity
│  │  ├─ item\    SignWrenchItem / TrafficLightCopierItem
│  │  ├─ client\  ClientScreens / FontLibrary / IvrCompat + client\traffic\TrafficPulseSignals
│  │  ├─ mtr\     MtrSignalRegistry
│  │  ├─ debug\   BenchStats / BenchHarness（Fabric 侧是桩，见 §6）
│  │  └─ net\     ArmNet / PosterNet      # ← 网络包整份共享（关键收益，见 §3）
│  ├─ src\1201\java\com\hzy\lupai\       # 桶 B：1.20.1 专属（GuiGraphics 版），24 个文件
│  │  ├─ block\   SignBlock / TrafficLightBlock
│  │  ├─ cache\   SignCache
│  │  ├─ client\  ArmEditScreen / FontPickScreen / PosterSelectScreen / RoadNameEditScreen /
│  │  │           SignEditScreen / GuiBlur / CameraRig / LampShaderRenderer / SignDataProvider /
│  │  │           SignLodIndex / SignLodRenderer / SignRenderer /
│  │  │           TrafficLightLodRenderer / TrafficLightRenderer
│  │  ├─ command\ PosterCommand            config\ LupaiConfig      data\ RoadNames
│  │  ├─ poster\  PosterLibrary
│  │  └─ mixin\   JunctionSignalMixin / LampRendererGuardMixin / TrainServerSignalMixin
│  └─ resources\assets\lupai\**          # 共用资源（102 个文件，原样搬）
│
└─ hrsign-1201-fabric\
   ├─ build.gradle  gradle.properties  settings.gradle
   ├─ src\main\java\com\hzy\lupai\      # 桶 C：只放平台胶水，10 个文件
   │  ├─ LupaiMod.java                  # main entrypoint
   │  ├─ block\ModBlocks.java           # 注册（Fabric Registry）
   │  ├─ client\LupaiClient.java        # client entrypoint
   │  ├─ client\FabricClientHooks.java  # tick / JOIN / DISCONNECT
   │  ├─ platform\FabricNetwork / FabricConfig / FabricCommands / FabricServerHooks
   │  └─ mixin\LevelRendererMixin / CameraMixin
   └─ src\main\resources\  fabric.mod.json / pack.mcmeta(15) / lupai.mixins.json
```

**平台工程不许出现业务逻辑**。判据：`grep -r "SignPainter\|JunctionFinder\|ObjModel" src/main/java` 必须为空。

---

## 2. 平台抽象只有 6 个文件（比 arch-plan 的 8 接口更少，理由见 §7.1）

`hrsign-common/src/core/java/com/hzy/lupai/api/`

| 文件 | 替代掉的 Forge 东西 | 用法 |
|---|---|---|
| `GameDirs` | `FMLPaths.GAMEDIR.get()`（9 处） | 平台入口 `GameDirs.init(FabricLoader.getInstance().getGameDir())`，业务侧 `GameDirs.gameDir()` |
| `ModRefs` | `ModBlocks.XXX.get()`（`RegistryObject` 类型，6 处） | 平台 `ModBlocks` 注册完把对象写进静态字段；共享源读 `ModRefs.SIGN_BE` |
| `Net` + `NetChannel` + `NetCtx` + `NetworkPayload` | `SimpleChannel` / `NetworkEvent.Context` / `PacketDistributor` | 见 §3 |
| `Refl` | `ObfuscationReflectionHelper.findField(clazz, "f_xxxxx_")` | `Refl.field(Camera.class, "position", "f_90552_")` —— **按 mojmap 名 + SRG 名双候选**，两侧同一份代码都能命中 |
| `Lupai`（在 `com.hzy.lupai`） | `Lupai.MOD_ID` / `Lupai.LOG` | 共享源里成百处 `Lupai.LOG` **一个字没改**；`@Mod` 挪到平台 `LupaiMod` |

---

## 3. 网络层：整份共享的关键设计（照抄价值最高的一段）

**成果**：`ArmNet`(176 行) 与 `PosterNet`(635 行) **整体放进 core，双加载器共用一份**，
`encode` / `decode` / `handle` 的方法体**逐字未改** —— 只改了三处类型名。

### 3.1 三处改动（固定套路，1192/1211 照抄）

| 原（Forge） | 改（共享） |
|---|---|
| `import net.minecraftforge.network.NetworkEvent;` | `import com.hzy.lupai.api.NetCtx;` |
| `Supplier<NetworkEvent.Context> ctx` + `NetworkEvent.Context c = ctx.get();` | `Supplier<NetCtx> ctx` + `NetCtx c = ctx.get();` |
| `CHANNEL.messageBuilder(X.class, id, NetworkDirection.PLAY_TO_SERVER).encoder(X::encode).decoder(X::new).consumerMainThread(X::handle).add();` | `Net.registerC2S(Net.id(X.class), X.class, X::encode, X::new, X::handle);`（S2C 换 `registerS2C`） |

发送侧**完全不用改**：`public static final NetChannel CHANNEL = Net.DELEGATE;`
⇒ 原来 6 处 `ArmNet.CHANNEL.sendToServer(...)` / `PosterNet.CHANNEL.sendToServer(...)` 原样可用。
只有 `CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), x)`（2 处）换成 `Net.sendToPlayer(player, x)`。

每个 payload 类加 `implements NetworkPayload`（空标记接口，没有方法要实现）。

### 3.2 `NetCtx` 三条语义（⚠ 少一条就会崩或丢包）

1. **`enqueueWork(Runnable)` 必须真的回主线程**。Fabric 的 netty 回调里直接改方块实体会跨线程写世界；
   平台层用 `server.execute` / `client.execute` 实现。
2. **`getSender()`** 返回发包的 `ServerPlayer`（S2C 时为 null）。
3. **`setPacketHandled(boolean)` 是空实现** —— 保留它只是为了 handle 体不用删那一行。

### 3.3 Fabric 侧三条硬要求（`FabricNetwork.java`）

- **C2S 两端都要注册**：单人游戏时客户端进程内含内建服务端，物理客户端不注册 C2S receiver
  ⇒ 「单人里编辑牌保存不了」。
- **S2C 只在客户端注册**：`FabricLoader.getEnvironmentType() == CLIENT` 判断，
  专用服务端调 `ClientPlayNetworking.registerGlobalReceiver` 会直接抛错。
- **buf 只能在回调内读完**：Fabric 的 `FriendlyByteBuf` 回调返回后失效，解码必须同步做完。

---

## 4. 平台差异逐项映射表（Forge → Fabric 1.20.1）

| 能力 | Forge | Fabric 1.20.1 | 落点 |
|---|---|---|---|
| 注册 | `DeferredRegister` + `RegistryObject` | `Registry.register(BuiltInRegistries.X, id, obj)` | `block/ModBlocks.java` |
| 创造标签 | `DeferredRegister<CreativeModeTab>` | `FabricItemGroup.builder()` + `BuiltInRegistries.CREATIVE_MODE_TAB` | 同上 |
| 方块实体渲染器 | `EntityRenderersEvent.RegisterRenderers` | `BlockEntityRenderers.register(type, Renderer::new)` | `client/LupaiClient.java` |
| 物品模型谓词 | `FMLClientSetupEvent` + `ItemProperties` | 直接 `ItemProperties.register(...)`（客户端 init 里就行） | 同上 |
| 配置 | `ModLoadingContext.registerConfig` | `ForgeConfigRegistry.INSTANCE.register(modId, ModConfig.Type.CLIENT, SPEC, "lupai-client.toml")` | `platform/FabricConfig.java` |
| 命令 | `RegisterCommandsEvent` | `CommandRegistrationCallback.EVENT` | `platform/FabricCommands.java` |
| 玩家进服 | `PlayerEvent.PlayerLoggedInEvent` | `ServerPlayConnectionEvents.JOIN` | `platform/FabricServerHooks.java` |
| 客户端 tick | `TickEvent.ClientTickEvent` (END) | `ClientTickEvents.END_CLIENT_TICK` | `client/FabricClientHooks.java` |
| 客户端进/退世界 | `ClientPlayerNetworkEvent.LoggingIn/Out` | `ClientPlayConnectionEvents.JOIN` / `DISCONNECT` | 同上 |
| 渲染阶段（AFTER_BLOCK_ENTITIES） | `RenderLevelStageEvent` | **mixin 到 `LevelRenderer.renderLevel` TAIL** | `mixin/LevelRendererMixin.java` |
| 相机角度 / FOV | `ViewportEvent.ComputeCameraAngles/ComputeFov` | **mixin 到 `Camera.setup` TAIL** | `mixin/CameraMixin.java` |
| 环境判断 | `DistExecutor.unsafeRunWhenOn(Dist.CLIENT, ...)` | **删掉**，直接调（外面已有 `if (level.isClientSide)` 挡着） | SignBlock / TrafficLightBlock |
| 反射 | `ObfuscationReflectionHelper.findField(clazz, "f_90552_")` | `Refl.field(clazz, "position", "f_90552_")` | `api/Refl.java` |
| 方块实体钩子 | `BlockEntity.onLoad()` / `onChunkUnloaded()` | 无 → 用 `setLevel(Level)` / `setRemoved()` | TrafficLightBlockEntity |

---

## 5. mixin：不需要 refmap（Loom 1.13 自己会 remap）

`lupai.mixins.json` **不要写 `refmap` 字段**。实测：Loom 1.13.6 在 `remapJar` 阶段
直接把注解里的方法名/描述符改写成 intermediary，jar 里没有 refmap 文件也是对的。

**怎么自证**（每次改完 mixin 都该跑一遍，下游两个版本同样适用）：

```powershell
# 解开 jar，看 @Inject(method=...) 的常量池
javap -v -p -cp <解包目录> com.hzy.lupai.mixin.LevelRendererMixin |
  Select-String 'method_|class_'
```

本机实测输出（正确形态）：

```
#28 = Utf8  method_22710(Lnet/minecraft/class_4587;FJZLnet/minecraft/class_4184;
                          Lnet/minecraft/class_757;Lnet/minecraft/class_765;
                          Lorg/joml/Matrix4f;)V
```

- 出现 `method_xxxxx` + `class_xxxx` ⇒ **已 remap，生产环境能用**。
- 若还是 `renderLevel(PoseStack,...)` 的 mojmap 名 ⇒ remap 没生效，得查 Loom 版本/配置。

**已登记的两个 mixin**（目标均为 vanilla 类，1.19.2 / 1.21.1 需要各自核对签名）：

| mixin | 目标 | 注入点 | 干什么 |
|---|---|---|---|
| `LevelRendererMixin` | `LevelRenderer.renderLevel` | `@At("TAIL")` | 灯箱 shader flush + 静态池 + LOD 粗模（替代 AFTER_BLOCK_ENTITIES） |
| `CameraMixin` | `Camera.setup` | `@At("TAIL")` | 预览机位 + 朝向 + `options.fov`（替代 ViewportEvent） |

**为什么用 `renderLevel` 的 TAIL 而不是 fabric-api 的 `WorldRenderEvents`**：
`WorldRenderEvents.END` 在 renderLevel 之外、`LAST` 在天气之后，都拿不到「与 BER 同帧、同一个 PoseStack」的时机。
而本项目的灯箱 flush 对时机极敏感（早一帧就会画出上一帧矩阵 ⇒ 移动时重影、队列空时外壳消失）。
TAIL 处的 PoseStack 状态与 Forge 的 AFTER_BLOCK_ENTITIES 一致（中间的 push/pop 都配平，仍不含相机平移），
所以 `SignLodRenderer` 里 `pose.translate(-camPos...)` 的前提依然成立。
两个 LOD 渲染器内部都会自己 `buf.endBatch()`，TAIL 处新起批次不会残留。

---

## 6. 功能降级表（Fabric 侧实测口径）

| 功能 | 1.20.1-Fabric | 判据 / 说明 |
|---|:-:|---|
| 路牌/灯杆放置、编辑、渲染 | ✅ | runClient 放牌截图（见 §9） |
| 牌面 AWT 绘制 + 磁盘缓存 | ✅ | 纯 core |
| JunctionFinder 自动算版面 | ✅ | 纯 core |
| LOD 远景 | ✅ | `SignLodRenderer.onRenderStage(camera, poseStack)` 由 mixin 调 |
| 配置（SignalSource / MTR enable / radius） | ✅ | forgeconfigapiport 8.0.3，`config/lupai-client.toml`，**LupaiConfig.java 一字未改** |
| 相机运镜 / FOV 预览 | ✅ | CameraMixin（**判据**：进信号杆编辑界面视角被抬到杆前；若不动 = mixin 未挂） |
| 光影（Iris/Oculus）自适应 | ✅ 反射探测 | 缺席即走非光影路径 |
| **黑山车流相位桥 / 护栏**（2 个 mixin） | ❌ **不加载** | 2026-12-12 更新：车流官方已有 fabric 1.20.1 / 1.21.1（0.8.1），Fabric 侧改为 **mixin 注入官方 jar**（`lupai-heishan.mixins.json`，`required:false`）；详见 `docs/trafficpulse-fabric-integration.md`。 |
| **MTR 列车拦截** | ❌ **不生效** | 实测 MTR **Fabric 4.0.5 里没有 `mtr/data/TrainServer`**（jar 共 10342 项，命中 0）⇒ `TrainServerSignalMixin` 的 `targets` 找不到，`required:false` 自动跳过 |
| dev 性能基准（BenchClient/BenchHarness） | ❌ 桩 | `BenchHarness.ENABLED = false`（static final ⇒ 8 处分支被 javac 内联消除，零开销） |
| IVR 误剔除兼容 | ❌ 无 IVR | 全反射，缺席即跳过 |

---

## 7. 与 arch-plan 的 4 处修正（实测撞出来的，照抄以本节为准）

### 7.1 平台抽象从 8 个接口砍到 6 个文件
arch-plan §4 设计的是 `Registration` / `ClientHooks` / `ServerHooks` / `CommandRegistrar` / `PlatformConfig` 等**接口**。
实际实现时发现：现有代码调的是**静态方法**（`SignLodRenderer.onLogin()`、`PosterCommand.register(dispatcher)`），
套一层接口只是徒增转发，还要求 core 持有「平台实现实例」的全局引用。
⇒ 收敛为「静态回调 + 6 个抽象点」：平台层直接调静态方法，不引入接口。行为完全等价，代码量少一半。

### 7.2 `LupaiConfig` 允许 import `net.minecraftforge.common.ForgeConfigSpec`
arch-plan §1 那条硬规矩（core 禁止 `net.minecraftforge.*`）**有一条例外**：
`ForgeConfigSpec` 由 **forgeconfigapiport** 在 Fabric 侧提供（实测 8.0.3 里有
`net/minecraftforge/common/ForgeConfigSpec*.class` 全家桶），所以它是**跨加载器的公共类型**，不是 Forge 绑定。
判据：`grep -r "net.minecraftforge" src/core` 只应命中这一行 import。

### 7.3 `getRenderBoundingBox()` / `onLoad()` 不是 vanilla 方法
这两个都是 **Forge 在 `BlockEntity` 上加的扩展**，Mojang 原版没有：

| Forge 扩展 | Fabric 侧替代 | 说明 |
|---|---|---|
| `AABB getRenderBoundingBox()` | 改名为普通方法 `renderBounds()`（去掉 `@Override`） | Fabric 的剔除由 `SignRenderer`/`TrafficLightRenderer` 内部粗剔除 + `shouldRenderOffScreen` 负责，本来就不看这个方法 |
| `void onLoad()` | `@Override public void setLevel(Level)` | 语义最接近：方块实体第一次绑到世界上时调用（进世界/区块加载都会走）。`MtrSignalRegistry.register(this)` 只用 level+pos，时机足够 |
| `onChunkUnloaded()` | `setRemoved()`（vanilla 有） | 本项目只用了 `setRemoved` |

⚠ **port-1201-forge 注意**：共享源里这两个方法已经改成上面这样了。
Forge 侧若想恢复 Forge 的剔除路径，在平台工程的 BE 子类里加一层
`@Override public AABB getRenderBoundingBox() { return renderBounds(); }` 转发即可，不要改共享源。

### 7.4 数据层改成活源直取（比 arch-plan 的「复制进 core」更正确）
arch-plan §1 把 `data/` 与 `render/` 列为「原样搬进 hrsign-common」。
实际：用户在持续改这些文件（15:22 / 15:49 / 15:59 三轮，+1196 行），复制方案必然过期。
⇒ 改成构建期 `Sync` 活取（§0）。**下游 port-1192 / port-1211 必须照做**，否则会出现
「1.20.1 版本用新算法、其它版本用旧快照」的静默分叉。

---

## 8. 可直接照抄的 gradle 片段（1.20.1-Fabric 实测通过）

**`gradle.properties`**（本机没有 JDK 17，用 21 + release 17，见 §9.1）
```properties
org.gradle.jvmargs=-Xmx3G -Dsun.net.client.defaultConnectTimeout=5000 -Dsun.net.client.defaultReadTimeout=5000
org.gradle.daemon=false
org.gradle.configureondemand=false
org.gradle.java.home=C:/Program Files/Java/jdk-21

minecraft_version=1.20.1
# ★ 必须 mojmap：Forge 的 official 与它同名，共享源才能两侧同时编译。换 yarn 则方案作废。
loader_version=0.17.2
fabric_api_version=0.92.6+1.20.1
```

**`settings.gradle`**（`pluginManagement` 里必须有 fabric maven，否则 loom 插件解析不到）
```groovy
pluginManagement {
    repositories {
        maven { url = 'https://maven.fabricmc.net/' }
        maven { url = uri('../.maven-local') }
        maven { url = 'https://bmclapi2.bangbang93.com/maven/' }
        gradlePluginPortal()
        mavenCentral()
    }
}
gradle.startParameter.configureOnDemand = false
rootProject.name = 'hrsign-1201-fabric'
```

**`build.gradle` 关键四段**
```groovy
plugins { id 'fabric-loom' version '1.13-SNAPSHOT' }     // 与 vehblur 同版本，本机缓存里有

version = "${mod_version}+mc${minecraft_version}-fabric"
base { archivesName = mod_archive_name }                  // 产出 HRoadSIGN-0.1.0+mc1.20.1-fabric.jar

dependencies {
    minecraft "com.mojang:minecraft:${minecraft_version}"
    mappings loom.officialMojangMappings()                 // ★ 方案前提
    modImplementation "net.fabricmc:fabric-loader:${loader_version}"
    modImplementation "net.fabricmc.fabric-api:fabric-api:${fabric_api_version}"
    modImplementation "fuzs.forgeconfigapiport:forgeconfigapiport-fabric:8.0.3"
}
repositories {
    maven { url = 'https://maven.fabricmc.net/' }
    // forgeconfigapiport 只在这里有
    maven { url = 'https://raw.githubusercontent.com/Fuzss/modresources/main/maven/' }
    mavenCentral()
}

// ★ 共享源：物理只有一份，6 个工程共用
sourceSets {
    main {
        java {
            srcDirs = ['src/main/java',
                       '../hrsign-common/src/core/java',      // 桶 A（三版共用）
                       '../hrsign-common/src/1201/java']      // 桶 B（本 MC 版本）
        }
        resources {
            srcDirs = ['src/main/resources',
                       '../hrsign-common/resources']
        }
    }
}

tasks.withType(JavaCompile).configureEach {
    options.encoding = 'UTF-8'
    options.release = 17          // 本机 JDK 21 编译，产出 17 字节码
}
```

---

## 9. 实机测试怎么做（本机踩过的坑）

### 9.1 本机没有 JDK 17
`C:\Program Files\Java` 下只有 `jdk-21 / jdk-1.8 / jre1.8.0_511`（外加 Zulu 21/25），**没有标准路径的 jdk-17**。
JDK 17 实际装在 `C:\Users\hzy\.gradle\jdks\eclipse_adoptium-17-amd64-windows.2`（Temurin 17.0.20.1）。

本工程实际采用（且实测通过）：**JDK 21 跑 Gradle + `options.release = 17` + JDK 21 运行**
（现有 Forge 工程与 vehblur 都这么跑）。Loom 全程没有报找不到 JDK，所以没切到上面那个 jdk-17。
若换机器/换版本时 Loom 报 JDK 不对，再把它写进 `org.gradle.java.home`。

### 9.2 工坊探针在 Fabric 上不可用
`mcstudio_game action=launch` 会往 `run/mods/` 复制 **`mcdev_probe-dev.jar`（Forge 模组）**，
Fabric loader 不认它 ⇒ 永远等不到探针端口，`action=wait` 会一直返回 `ready:false`。
**这不代表游戏没起起来**：java 进程和 `run/logs/latest.log` 照旧正常。
Fabric 侧的验收改看 `run/logs/latest.log` + 手动 `F2` 截图（或先用 `/setblock` 造出牌再截图）。

### 9.3 构建命令（必须带 GRADLE_USER_HOME）
```powershell
$env:GRADLE_USER_HOME = 'C:\Users\hzy\OneDrive - yijia\文档\voxy\.gradle-home'  # 含 fabric-loom 缓存
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-21'
cd C:\Users\hzy\mcstudio\hrsign-1201-fabric
.\gradlew.bat build --console=plain
```
⚠ **看 `BUILD SUCCESSFUL`，不要看退出码**：本机 PowerShell 会把 javac 的
`注: 某些输入文件使用或覆盖了已过时的 API` 当成 stderr，于是命令以 `exit code: 1` 结束——
构建其实是成功的，`build/libs/*.jar` 有产出就是成功。

---

## 10. 给 port-1192 / port-1211 的差异清单（只需改这些）

| 项 | 1.19.2-Fabric | 1.21.1-Fabric |
|---|---|---|
| `pack.mcmeta` | `pack_format: 9` | `pack_format: 34` |
| `fabric.mod.json` 的 `minecraft` / `java` | `~1.19.2` / `>=17` | `~1.21.1` / `>=21` |
| `fabric-api` | `0.77.0+1.19.2`（待实测） | `0.116.19+1.21.1` |
| loom / JDK | `1.13-SNAPSHOT` / jdk-21 + release 17 | `1.9.2`（或 1.13）/ **jdk-21 + release 21** |
| 桶 B 目录 | `src/1192/java`（GUI 用 `PoseStack`，需 `GuiCtx` 抽象，arch-plan R6） | `src/1211/java`（`renderBackground` 4 参，arch-plan R5） |
| 网络 | 同本文 §3（1.20.1 写法在 1.19.2 可用） | **换新 API**：`CustomPacketPayload` + `PayloadTypeRegistry`（arch-plan R4） |
| BER 注册 | `BlockEntityRenderers.register`（1.19.2 有） | 同（1.21.1 用 `BlockEntityRendererFactories` 判定见 R4，需实测） |
| mixin 目标签名 | `LevelRenderer.renderLevel` 在 1.19.2 是 **7 参**（无 `LightTexture`/`Matrix4f`），需重新 javap | 同需重新 javap |
| `Camera.setup` | 1.19.2 签名需核对 | 1.21.1 签名需核对 |
| MTR | 3.2.2-Fabric（有 `TrainServer` 才可能生效） | 4.1.0-beta Fabric（无 `TrainServer`，同 1.20.1-Fabric 降级） |

**唯一必须逐版本重做的两件事**：① mixin 的方法描述符（用 `javap` 从该版本 mojmap jar 里取，别猜）
② 桶 B 的 GUI 签名适配。其余（平台层 10 个文件、共享源、网络层）照抄即可。

---

## 11. 本次实测结果（2026-12-11 16:00 前后，全部为真实运行输出）

### 11.1 构建
```
> Task :syncLiveSources           # 从活源取 11 个文件
> Task :compileJava
BUILD SUCCESSFUL in 26s
```
产物：`build/libs/HRoadSIGN-0.1.0+mc1.20.1-fabric.jar`（4060 KB，247 条目）

⚠ 命令退出码是 **1**（PowerShell 把 javac 的 `注: …已过时的 API` 当 stderr），
**看 `BUILD SUCCESSFUL` 与 jar 是否产出**，不要看退出码。

### 11.2 客户端（`mcstudio_game action=launch`，Fabric 0.17.2 + MC 1.20.1）
```
	- lupai 0.1.0+mc1.20.1-fabric
[lupai] 方块与物品已注册
[lupai] 客户端配置已注册（forgeconfigapiport -> config/lupai-client.toml）
[lupai] HZY Road Signs loaded (Fabric / mc1.20.1)
路牌渲染器已注册
[lupai] CameraMixin 已生效：Camera.setup TAIL 注入成功
[lupai] LevelRendererMixin 已生效：renderLevel TAIL 注入成功
OBJ 载入: 214 顶点 / 888 UV / 260 法线 / 2 面组        （共 16 个 OBJ 全部载入）
[lupai] 红绿灯模型载入: 主杆=true 灯箱=true 灯面=12/12
```
唯一一条 ERROR 是 `Failed to verify authentication` —— 离线开发客户端的正常现象。

### 11.3 服务端（`runServer`，R12 判据）
```
[lupai] 方块与物品已注册
[lupai] HZY Road Signs loaded (Fabric / mc1.20.1)
Done (2.439s)!
```
**无 `java.awt.HeadlessException`** ⇒ 「服务端只做数据、绘制全在客户端」这条分界在 Fabric 侧成立。

### 11.4 放牌 + 渲染（截图）
- 世界：`run/saves/FlatTest`（超平坦，由 `runServer` 生成后 `robocopy` 成单机存档）
- 放牌方式：服务端控制台 `setblock`（与 `onPlace` 同一套内容计算）
  ```
  Changed the block at 2, -60, 0   → lupai:sign_big
  Changed the block at 2, -60, 4   → lupai:sign_small
  Changed the block at 8, -60, 8   → lupai:traffic_light
  Changed the block at -2, -60, 6  → lupai:sign_poster
  ```
- 客户端 `--quickPlaySingleplayer FlatTest` 直接进世界，`PrintWindow` 抓帧：
  - `shot-10-inworld.png`：两块牌在场景里
  - `shot-11-placed.png`：信号杆（主杆 + 灯箱横杆）+ 两块牌，**模型/结构/材质全部正确**

### 11.5 已知的、不影响判定的现象
| 现象 | 原因 |
|---|---|
| 牌面是纯蓝色（没有文字） | 测试环境没有 howtogo 路网数据 ⇒ `SignContent` 算不出内容。服务端日志 `未找到 howtogo 路网数据（候选目录 2 个）` 就是它。牌面文字要等 `config/howtogo/*/minecraft_overworld.json` 存在才画得出 |
| `LOD: 索引=3 本帧画=0 …` 每 5 秒一条 | `SignLodRenderer` 原有的调试输出（Forge 侧同样会打），不是 Fabric 引入的 |
| 首次启动有 `Configuration file … is not correct. Correcting` | forgeconfigapiport 首次生成 `config/lupai-client.toml` 的正常行为，第二次启动消失 |
| `mcstudio_game action=wait/screenshot/click` 全部不可用 | 工坊探针是 **Forge 模组**，Fabric loader 不认 ⇒ 永远等不到探针端口。截图改用 Win32 `PrintWindow`（对 OpenGL 窗口有效），放牌改用服务端 `setblock` |