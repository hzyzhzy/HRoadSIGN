# HRoadSIGN 六版本工程方案（目录 / 构建 / 抽象层 / 降级 / 风险）

> 配套文档：`port-matrix.md`（归类与差异判定）。本文回答「具体怎么落地」。
> 前提结论（来自 port-matrix §1）：**37% 代码零改动共用，53% 只需换壳，10% 重写**；不引入 Architectury。

---

## 1. 目录方案（文件级，可直接照做）

根目录：`C:\Users\hzy\mcstudio\`（与现有 `HZY Road Signs` 平级，**旧工程原样保留做参照/回滚**）

```
C:\Users\hzy\mcstudio\
├─ .maven-local\                        # 沿用：ForgeGradle 配置期要用的预置仓库
├─ hrsign-common\                       # 共享源（不是可构建工程，无 build.gradle）
│  ├─ src\core\java\com\hzy\lupai\      # 桶 A：三版本 + 双加载器共用，零改动
│  │  ├─ LupaiLog.java                  # 新增：slf4j 包装，替代 Lupai.LOG（原样搬构造器里的 ImageIO 修复）
│  │  ├─ api\                           # 新增：平台抽象接口（见 §4）
│  │  │  ├─ GameDirs.java
│  │  │  ├─ ClientOpener.java
│  │  │  ├─ Network.java
│  │  │  ├─ NetworkPayload.java
│  │  │  ├─ Registration.java
│  │  │  ├─ PlatformConfig.java
│  │  │  ├─ ClientHooks.java
│  │  │  ├─ ServerHooks.java
│  │  │  └─ CommandRegistrar.java
│  │  ├─ data\ JunctionDump.java, JunctionFinder.java, RoadNet.java, SignContent.java
│  │  ├─ render\ LargeSignPainter.java, SmallSignPainter.java, RoadNamePainter.java, ObjModel.java
│  │  ├─ block\ ISignTool.java, SignBlockEntity.java, TrafficLightBlockEntity.java
│  │  ├─ item\ SignWrenchItem.java, TrafficLightCopierItem.java
│  │  ├─ client\ ClientScreens.java, FontLibrary.java, IvrCompat.java
│  │  ├─ mtr\ MtrSignalRegistry.java
│  │  ├─ traffic\ TrafficPulseSignals.java     # 从 client/traffic 移出（包名保持 com.hzy.lupai.traffic）
│  │  └─ debug\ BenchStats.java
│  │     （以上 19 个文件 = port-matrix 的桶 A，三版本 + 双加载器完全同源）
│  ├─ src\test\java\com\hzy\lupai\data\JunctionFinderTest.java
│  ├─ tools\ PreviewBig.java, PreviewSlot.java, TestDir.java   # 离线工具，只依赖 core
│  ├─ src\1192\java\com\hzy\lupai\      # 桶 B，1.19.2 专属（PoseStack GUI）
│  │  ├─ client\ ArmEditScreen.java, FontPickScreen.java, PosterSelectScreen.java,
│  │  │           RoadNameEditScreen.java, SignEditScreen.java, GuiBlur.java,
│  │  │           GuiCtx.java（新增，PoseStack 版）, LupaiScreen.java（新增，签名适配基类）
│  │  ├─ block\ SignBlock.java, TrafficLightBlock.java
│  │  ├─ cache\ SignCache.java
│  │  ├─ data\ RoadNames.java
│  │  ├─ client\ CameraRig.java, SignDataProvider.java, SignLodIndex.java, SignLodRenderer.java,
│  │  │           SignRenderer.java, TrafficLightLodRenderer.java, TrafficLightRenderer.java,
│  │  │           LampShaderRenderer.java
│  │  ├─ command\ PosterCommand.java
│  │  ├─ config\ LupaiConfig.java
│  │  ├─ poster\ PosterLibrary.java
│  │  └─ mixin\ JunctionSignalMixin.java, LampRendererGuardMixin.java, TrainServerSignalMixin.java
│  │     （以上 24 个文件 + 新增 GuiCtx/LupaiScreen = port-matrix 的桶 B）
│  ├─ src\1201\java\com\hzy\lupai\      # 同上结构，GuiGraphics 版（= 现有代码，几乎原样）
│  └─ src\1211\java\com\hzy\lupai\      # 同上结构，GuiGraphics + 4 参 renderBackground
│  └─ resources\                        # 共用资源（只放与版本无关的）
│     ├─ assets\lupai\**                # 原样搬：blockstates/ models/(OBJ/MTL) textures/ font/sign.ttf
│     │                                 #        lang/ shaders/ roads_en.json
│     └─ (不放 pack.mcmeta / mods.toml / *.mixins.json —— 这些每版本不一样)
│
├─ hrsign-1192-forge\   ├─ settings.gradle ├─ build.gradle ├─ gradle.properties
│  │                    └─ src\main\java\com\hzy\lupai\  # 桶 C 平台胶水（Forge 1.19.2 专用）
│  │                       ├─ LupaiMod.java               # 入口（替代 Lupai.java 的 @Mod 部分）
│  │                       ├─ platform\ ForgeRegistration.java, ForgeNetwork.java,
│  │                       │            ForgeConfig.java, ForgeGameDirs.java,
│  │                       │            ForgeClientHooks.java, ForgeServerHooks.java,
│  │                       │            ForgeCommands.java, ForgeClientOpener.java
│  │                       └─ block\ ModBlocks.java       # 注册表 API 每平台不同
│  └─ src\main\resources\ META-INF\mods.toml, pack.mcmeta(pack_format=9), lupai.mixins.json,
│                          lupai-mtr.mixins.json, lupai-traffic.mixins.json
│
├─ hrsign-1192-fabric\ 同结构；resources 为 fabric.mod.json + *.mixins.json + pack.mcmeta(9)
├─ hrsign-1201-forge\  同结构；pack_format=15；额外 dev 基准 debug\BenchClient.java, BenchHarness.java
│                      + 黑山车流 mixin 与 src\trafficExt\**（唯一有第三方 jar 的一格）
├─ hrsign-1201-fabric\ pack_format=15
├─ hrsign-1211-forge\  桶 C 用 Forge 52 API（可能换 RegisterPayloadHandlersEvent）；pack_format=34；JDK 21
└─ hrsign-1211-fabric\ 桶 C 用 Fabric 1.21 新网络 API + BlockEntityRendererFactories；pack_format=34
```

**三条硬规矩**（违反就会编译不过或版本串味）：

1. `hrsign-common/src/core` **只允许** import `java.*` / `com.google.gson.*` / `javax.imageio.*` / `java.awt.*`，以及 `net.minecraft.*` 里三版本签名一致的那些（`BlockPos`、`CompoundTag`、`ItemStack`…）。**禁止** `net.minecraftforge.*` / `net.fabricmc.*` / `org.spongepowered.*`。
2. `hrsign-common/src/<ver>` 允许 `net.minecraft.*` 和 `org.spongepowered.asm.*`，**禁止** `net.minecraftforge.*` / `net.fabricmc.*`。
3. 平台工程只放「注册 / 网络壳 / 配置注册 / 事件订阅 / 入口」，**不放任何业务逻辑**；违反此条的判据：平台工程里出现 `SignPainter` / `JunctionFinder` / `ObjModel` 字样即视为违规。

---

## 2. 共享源怎么接进去（关键：sourceSets，不用复制文件）

每个工程都是「自己的 `src/main` + 两个共享 srcDir」。**同一份 core 文件被 6 个工程引用，改一次六版本同时生效**（这点对 `JunctionFinder` 那个未修的左右栏 bug 尤其重要：修一次六个版本都好）。

```groovy
sourceSets {
    main {
        java {
            srcDirs = [
                'src/main/java',                      // 本平台胶水（桶 C）
                '../hrsign-common/src/core/java',      // 桶 A（三版共用）
                '../hrsign-common/src/1201/java',      // 桶 B（本 MC 版本）
            ]
        }
        resources {
            srcDirs = [
                'src/main/resources',                 // 本平台元数据（mods.toml/fabric.mod.json/mixins）
                '../hrsign-common/resources',          // 共用 assets
            ]
        }
    }
    test {
        java.srcDirs = ['../hrsign-common/src/test/java']
    }
}
```

---

## 3. 六个工程的可照抄片段

### 3.1 `hrsign-1201-forge`（基线，从现有工程拆出来）

**`gradle.properties`**
```properties
org.gradle.jvmargs=-Xmx3G -Dsun.net.client.defaultConnectTimeout=5000 -Dsun.net.client.defaultReadTimeout=5000
org.gradle.daemon=false
org.gradle.configureondemand=false
org.gradle.java.home=C:/Program Files/Java/jdk-17

minecraft_version=1.20.1
forge_version=47.4.29
mapping_channel=official
mapping_version=1.20.1

mod_id=lupai
mod_archive_name=HRoadSIGN
mod_name=HRoadSIGN
mod_license=All Rights Reserved
mod_description=HRoadSIGN - road signs and traffic lights for Minecraft 1.20.1
mod_version=0.1.0
mod_group_id=com.hzy.lupai
mod_authors=DSH
```
> ⚠ 与现状一致：`org.gradle.java.home` 现指 jdk-21（工坊统配），但**这个工程用 JDK 17 更稳**（ForgeGradle 6 对 21 的支持要实测）。若本机只有 21，可保留 21——判据见 §6 R9。

**`settings.gradle`**
```groovy
pluginManagement {
    repositories {
        maven { url = uri('../.maven-local') }
        maven { url = 'https://bmclapi2.bangbang93.com/maven/' }
        maven { url = 'https://maven.aliyun.com/repository/public/' }
        gradlePluginPortal()
        mavenCentral()
    }
}
gradle.startParameter.configureOnDemand = false
rootProject.name = 'hrsign-1201-forge'
```

**`build.gradle`（骨架，保留现有工程里已被验证的 mixin/refmap/manifest 三件套）**
```groovy
plugins {
    id 'eclipse'; id 'idea'; id 'maven-publish'
    id 'net.minecraftforge.gradle' version '6.0.54'
}

version = "${mod_version}+mc${minecraft_version}-forge"
group = mod_group_id
base { archivesName = mod_archive_name }        // -> HRoadSIGN-0.1.0+mc1.20.1-forge.jar

java.toolchain.languageVersion = JavaLanguageVersion.of(17)

minecraft {
    mappings channel: mapping_channel, version: mapping_version
    runs {
        configureEach {
            workingDirectory project.file('run')
            property 'forge.logging.console.level', 'debug'
            mods { "lupai" { source sourceSets.main } }
        }
        client {
            def srg = file('build/createSrgToMcp/output.srg')
            jvmArgs "-Dmixin.env.remapRefMap=true",
                    "-Dmixin.env.refMapRemappingFile=${srg.absolutePath}",
                    "-Dmixin.config=${mod_id}.mixins.json"
        }
        server { args '--nogui' }
    }
}

sourceSets { /* §2 的片段原样粘进来 */ }

tasks.withType(JavaCompile).configureEach { options.encoding = 'UTF-8' }

repositories {
    maven { url = uri('../.maven-local') }
    maven { url = 'https://bmclapi2.bangbang93.com/maven/' }
    maven { url = 'https://maven.aliyun.com/repository/public/' }
    flatDir { dirs 'libs' }
    mavenCentral()
}

dependencies {
    minecraft "net.minecraftforge:forge:${minecraft_version}-${forge_version}"
    annotationProcessor 'org.spongepowered:mixin:0.8.5:processor'
    compileOnly files('libs/MTR-compile-only.jar')                 // 只为 mixin AP 解析目标
    // dev 运行用（deobf 后进 run/mods），不进 jar
    // mtrDeobf fg.deobf('local:MTR-forge:1.20.1-3.6.7.1')
}

tasks.named('jar', Jar).configure {
    manifest { attributes([
        'MixinConfigs': "${mod_id}.mixins.json,${mod_id}-mtr.mixins.json,${mod_id}-traffic.mixins.json"
    ]) }
    finalizedBy 'reobfJar'
}
```

### 3.2 `hrsign-1192-forge`

与 3.1 的差异只有 4 行：

```properties
org.gradle.java.home=C:/Program Files/Java/jdk-17
minecraft_version=1.19.2
forge_version=43.5.2
mapping_version=1.19.2
```
```groovy
sourceSets { main { java { srcDirs = ['src/main/java',
        '../hrsign-common/src/core/java', '../hrsign-common/src/1192/java'] } } }
```
+ `pack.mcmeta` 写 `"pack_format": 9`（1.19.2 本来就是这个值，现状反而正确）
+ `hrsign-common/src/1192` 里的 GUI 用 `PoseStack`
+ `ModBlocks` 去掉创造标签（`Registries.CREATIVE_MODE_TAB` 不存在）

### 3.3 `hrsign-1211-forge`

```properties
org.gradle.java.home=C:/Program Files/Java/jdk-21
minecraft_version=1.21.1
forge_version=52.1.21
mapping_version=1.21.1
```
```groovy
java.toolchain.languageVersion = JavaLanguageVersion.of(21)
minecraft { mappings channel: 'official', version: '1.21.1' }
```
+ `pack.mcmeta` → `"pack_format": 34`
+ `lupai*.mixins.json` → `"compatibilityLevel": "JAVA_21"`
+ `sourceSets` 指向 `../hrsign-common/src/1211/java`
+ `ModBlocks` 配 `config.yml`?? 否——保持 `DeferredRegister`（Forge 52 仍在）
+ 网络层视 `SimpleChannel` 存废二选一（判据 §6 R3）
+ `LampShaderRenderer` / 静态池若 API 缺失：`POOL_ENABLED=false` 回退逐顶点（见 §5）

### 3.4 `hrsign-1201-fabric`

**`gradle.properties`**
```properties
org.gradle.jvmargs=-Xmx3G
org.gradle.java.home=C:/Program Files/Java/jdk-17
minecraft_version=1.20.1
yarn_or_mojmap=mojmap
loader_version=0.16.14
fabric_api_version=0.92.13+1.20.1
```

**`settings.gradle`**
```groovy
pluginManagement {
    repositories {
        maven { url = 'https://maven.fabricmc.net/' }
        maven { url = 'https://bmclapi2.bangbang93.com/maven/' }
        maven { url = 'https://maven.aliyun.com/repository/public/' }
        gradlePluginPortal()
        mavenCentral()
    }
}
rootProject.name = 'hrsign-1201-fabric'
```

**`build.gradle`**
```groovy
plugins {
    id 'fabric-loom' version '1.7.4'
    id 'maven-publish'
}

version = "${mod_version}+mc${minecraft_version}-fabric"
group = mod_group_id
base { archivesName = mod_archive_name }

java.toolchain.languageVersion = JavaLanguageVersion.of(17)

dependencies {
    minecraft "com.mojang:minecraft:${minecraft_version}"
    mappings loom.officialMojangMappings()          // ★ 与 Forge 的 official 同名 -> 共享源才能编译
    modImplementation "net.fabricmc:fabric-loader:${loader_version}"
    modImplementation "net.fabricmc.fabric-api:fabric-api:${fabric_api_version}"
    // 可选：让 LupaiConfig 的 ForgeConfigSpec 代码零改动
    // modImplementation "fuzs.forgeconfigapiport:forgeconfigapiport-fabric:8.0.3"
}

loom {
    // mixin refmap 由 loom 生成，不需要 jar manifest 的 MixinConfigs
    runs { client { client(); } server { server(); } }
}

sourceSets { /* §2 片段，桶 B 指向 src/1201/java */ }

tasks.withType(JavaCompile).configureEach { options.encoding = 'UTF-8' }

processResources {
    inputs.property 'version', project.version
    filesMatching('fabric.mod.json') { expand 'version': project.version, 'minecraft': minecraft_version }
}
```
> ⚠ `loom.officialMojangMappings()` 是**本方案成立的前提**：Forge 的 `official` 与 Fabric 的 mojmap 名称完全一致，共享源才能两边都编译。若用 yarn（`loom.officialMojangMappings()` 换成 `loom.yarnMojangMappings()`/默认 yarn），**全部共享源都要改名，方案作废**。

**`src/main/resources/fabric.mod.json`（最小可用）**
```json
{
  "schemaVersion": 1,
  "id": "lupai",
  "version": "${version}",
  "name": "HRoadSIGN",
  "description": "Road signs and traffic lights.",
  "license": "All Rights Reserved",
  "environment": "*",
  "entrypoints": {
    "main": ["com.hzy.lupai.LupaiMod"],
    "client": ["com.hzy.lupai.client.LupaiClient"]
  },
  "mixins": ["lupai.mixins.json", "lupai-mtr.mixins.json", "lupai-traffic.mixins.json"],
  "depends": {
    "fabricloader": ">=0.16.0",
    "fabric-api": "*",
    "minecraft": "~1.20.1",
    "java": ">=17"
  }
}
```

### 3.5 `hrsign-1192-fabric`

差异：`loader_version=0.16.14`、`fabric_api_version=0.77.0+1.19.2`、`fabric-loom 1.7.4`、
桶 B 指向 `src/1192/java`、`pack_format: 9`、`"minecraft": "~1.19.2"`、GUI 用 `PoseStack`。

### 3.6 `hrsign-1211-fabric`

```properties
org.gradle.java.home=C:/Program Files/Java/jdk-21
minecraft_version=1.21.1
loader_version=0.16.14
fabric_api_version=0.116.19+1.21.1
```
```groovy
plugins { id 'fabric-loom' version '1.9.2' }
java.toolchain.languageVersion = JavaLanguageVersion.of(21)
```
+ 桶 B 指向 `src/1211/java`；`pack_format: 34`；`"minecraft": "~1.21.1"`、`"java": ">=21"`
+ 网络用 `PayloadTypeRegistry` + `CustomPacketPayload`（判据 §6 R4）
+ BER 注册换 `BlockEntityRendererFactories`

---

## 4. 平台抽象接口清单（`hrsign-common/src/core/java/com/hzy/lupai/api/`）

设计原则：接口只暴露**业务需要的东西**，不暴露 `IEventBus`/`ModContainer` 这类加载器类型（否则 core 又变成平台绑定了）。

```java
// ① 路径：替代 9 处 FMLPaths.GAMEDIR
public interface GameDirs {
    Path gameDir();                        // Forge: FMLPaths.GAMEDIR | Fabric: FabricLoader.getInstance().getGameDir()
    default Path configDir() { return gameDir().resolve("config"); }
    default Path cacheDir()  { return gameDir().resolve("lupai_cache"); }
}

// ② 客户端界面：替代 2 处 DistExecutor
public interface ClientOpener {
    void openSignEdit(BlockPos pos);       // 服务端实现 = 空实现（SecurityManager 无关，纯 no-op）
    void openPoster(BlockPos pos);
    void openArmEdit(BlockPos pos);
    ClientOpener NOOP = new ClientOpener() { ... };   // 默认给服务端用
}

// ③ 网络：壳（编解码仍用 FriendlyByteBuf + 静态 encode/decode，业务零改动）
public interface Network {
    <T extends NetworkPayload> void registerC2S(int id, Class<T> type,
        BiConsumer<T, FriendlyByteBuf> enc, Function<FriendlyByteBuf, T> dec,
        BiConsumer<T, Player> handler);
    <T extends NetworkPayload> void registerS2C(int id, Class<T> type,
        BiConsumer<T, FriendlyByteBuf> enc, Function<FriendlyByteBuf, T> dec,
        BiConsumer<T, Minecraft> handler);          // 客户端专用，服务端实现可为空
    void sendToServer(NetworkPayload p);
    void sendToPlayer(ServerPlayer player, NetworkPayload p);
}
public interface NetworkPayload { int id(); }
// 现有 7 个包（Upload/Request/ListMsg/SetSignText/SetPoster/SetFont/Push）+ 2 个（SaveAll/SetRoadName）
// 只加 implements NetworkPayload + id()，encode/decode 完全不动。

// ④ 注册：每平台一份实现
public interface Registration {
    void blocks(BiConsumer<String, Supplier<Block>> sink);      // 名字 -> 构造器
    void items(BiConsumer<String, Supplier<Item>> sink);
    void blockEntities(Consumer<BERegistrar> sink);
    void creativeTab();                                          // 1.19.2 实现为空
}

// ⑤ 配置：SPEC 定义共享，注册方式平台化
public interface PlatformConfig {
    void register();                                  // Forge: ModLoadingContext.registerConfig
                                                      // Fabric: forgeconfigapiport 或自写 JSON
    SignalSource signalSource();
    boolean mtrEnable();
    double mtrRadius();
}

// ⑥ 客户端事件：把 8 套 Forge 事件压成 6 个回调
public interface ClientHooks {
    void onRegisterRenderers(Runnable r);                        // BER 注册时机
    void onWorldRenderAfterEntities(WorldRenderCallback cb);      // 替代 RenderLevelStageEvent.AFTER_ENTITIES
    void onCameraAngles(CameraAngleCallback cb);                  // 替代 ViewportEvent（Fabric 只能 mixin）
    void onClientTick(Runnable r);                                // 替代 TickEvent.ClientTickEvent.END
    void onClientLogin(Runnable r);                                // 替代 ClientPlayerNetworkEvent.LoggingIn
    void onClientLogout(Runnable r);                               // 替代 LoggingOut
    void onRegisterItemProperties();                               // 替代 FMLClientSetupEvent + ItemProperties
}

// ⑦ 服务端事件
public interface ServerHooks {
    void onPlayerJoin(Consumer<ServerPlayer> cb);                  // 替代 PlayerEvent.PlayerLoggedInEvent
    void onServerStarted(Runnable r);                              // 替代 ServerLifecycleHooks（dev 基准用）
}

// ⑧ 命令
public interface CommandRegistrar { void commands(CommandDispatcher<CommandSourceStack> d, boolean dedicated); }
```

**实现清单（每个平台工程 `platform/` 包）**：
`ForgeRegistration/FabricRegistration`、`ForgeNetwork/FabricNetwork`、`ForgeConfig/FabricConfig`、
`ForgeGameDirs/FabricGameDirs`、`ForgeClientHooks/FabricClientHooks`、`ForgeServerHooks/FabricServerHooks`、
`ForgeCommands/FabricCommands`、`ForgeClientOpener/FabricClientOpener`。

**GUI 兼容层（每 MC 版本一份，不是每加载器一份）**：
```java
// hrsign-common/src/1201/java/.../client/LupaiScreen.java
public abstract class LupaiScreen extends Screen {
    public final void render(GuiGraphics g, int mx, int my, float pt) {   // 1.20+ 签名
        render(new GuiCtx(g), mx, my, pt);
    }
    protected abstract void render(GuiCtx g, int mx, int my, float pt);
}
// 1192 版：render(PoseStack p, ...) + GuiCtx 包 PoseStack + font.draw 走 PoseStack
// 1211 版：与 1201 同，仅 renderBackground 调用点改 4 参
```
`GuiCtx` 只做 8 件事：`fill / blit / drawString / drawCenteredString / push / pop / translate / scissor`。
5 个 Screen 的绘制代码改成调 `GuiCtx` 后，**三份实现之外的代码不再分叉**。

---

## 5. 功能降级表

| 功能 | 1.19.2-Forge | 1.19.2-Fabric | 1.20.1-Forge | 1.20.1-Fabric | 1.21.1-Forge | 1.21.1-Fabric | 降级判据 |
|---|:-:|:-:|:-:|:-:|:-:|:-:|---|
| 路牌/灯杆放置、编辑、渲染 | ✅ | ✅ | ✅ | ✅ | ✅ | ✅ | 全版本必达（发布门） |
| 牌照面 AWT 绘制 + 磁盘缓存 | ✅ | ✅ | ✅ | ✅ | ✅ | ✅ | 纯 core |
| 自动算出路口版面（JunctionFinder） | ✅ | ✅ | ✅ | ✅ | ✅ | ✅ | 纯 core |
| LOD 远景（2D 牌面） | ✅ | ✅ | ✅ | ✅ | ✅ | ✅ | `SignLodRenderer` |
| **黑山车流相位桥**（`JunctionSignalMixin`） | ❌ | ❌ | ✅ | ✅ | ❌ | ✅ | 2026-12-12 更正：车流官方有 forge 1.20.1 + fabric 1.20.1/1.21.1（1.21.1-Forge 无）；Fabric 侧用 mixin 注入官方 jar，不装车流时 `required:false` 跳过 |
| **黑山车流护栏**（`LampRendererGuardMixin`） | ❌ | ❌ | ✅ | ❌ | ❌ | ❌ | 同上 |
| **MTR 列车拦截** | ⚠ 锁 MTR 3.2.2 | ⚠ 锁 3.2.2-Fabric | ✅ 锁 3.6.7.1/3.2.2 | ⚠ 需 Fabric 3.x | ❌ **关闭** | ❌ **关闭** | MTR 4.x 已 `org.mtr.*` 且无 `TrainServer`（实测）；1.21.1-Forge 无 MTR |
| **光影（Oculus/Iris）自适应** | ✅ 反射探测 | ✅ 反射探测 | ✅ | ✅ | ⚠ 待验 | ⚠ 待验 | 只探测 `net.irisshaders.iris.api.v0.IrisApi`，缺席即走非光影路径 |
| 静态 VBO 池（性能路径） | ✅ | ✅ | ✅ | ✅ | ⚠ 视 API | ⚠ 视 API | `GameRenderer.*Shader`/`GlStateManager._*` 缺失则 `POOL_ENABLED=false`，回退逐顶点（功能不减，帧率降） |
| 自管 shader 灯箱（`LampShaderRenderer`） | ✅ | ✅ | ✅ | ✅ | ⚠ 视 API | ⚠ 视 API | 同上；再降级 = 灯箱只走 `RenderType.entityTranslucentEmissive` |
| IVR 误剔除兼容（`IvrCompat`） | ✅ | ❌ 无 IVR | ✅ | ❌ | ✅ | ❌ | 全反射，缺席即跳过 |
| voxy / DH 视距适配（`SignRenderer:338,352`） | ✅ | ✅ | ✅ | ✅ | ✅ | ✅ | 纯文件探测，与加载器无关 |
| 创造模式标签 | ❌ 无 registry | ✅ FabricItemGroup | ✅ | ✅ | ✅ | ✅ | 1.19.2-Forge 用 `/give` |
| dev 基准（`BenchClient/Harness`） | ❌ 不带 | ❌ | ✅ | ❌ | ❌ | ❌ | 只留 1201-forge，避免把 dev 代码带进 5 个发布版 |
| 相机运镜 / FOV（`CameraRig`） | ✅ 事件 | ⚠ 需 mixin | ✅ | ⚠ 需 mixin | ✅ | ⚠ 需 mixin | Fabric 无 ViewportEvent；mixin 失败则运镜关掉（编辑界面仍可用） |

---

## 6. 风险清单（15 条，每条给判据与缓解）

判据是可以**执行**的检查，不是「注意一下」。

| # | 风险 | 判据（怎么判它发生了） | 缓解 |
|---|---|---|---|
| **R1** | MTR 4.x 包名迁移导致拦截静默失效 | `ZipFile.OpenRead(mtr-4*.jar).Entries \| ? FullName -match 'mtr/data/TrainServer'` 返回空 | 锁 MTR 3.x（1.19.2:3.2.2 / 1.20.1:3.6.7.1）；文档写明 4.x 不支持；1.21.1 关闭 |
| **R2** | 黑山车流此前只在 1.20.1-Forge 验证（2026-12-12 已补 Fabric 1.20.1/1.21.1） | 在 1192/1211 工程里 `grep -r heishan` 有引用但运行时类不在 ⇒ mixin 日志无 `Mixing … into heishan` | 三份 mixin 配置拆开（`lupai-traffic.mixins.json` 只在 1201-forge 的 manifest/fabric.mod.json 里声明），其余版本不加载 |
| **R3** | Forge 52 的 `SimpleChannel` 可能已移除 | `javap -cp forge-1.21.1-52.1.21_mapped_official_1.21.1.jar net.minecraftforge.network.simple.SimpleChannel` 报 `找不到类` | 保留则零改动；否则 7+2 包改 `CustomPacketPayload` + `StreamCodec`（语义等价，`FriendlyByteBuf` 逻辑照旧） |
| **R4** | Fabric 1.21.1 网络 API 是全新一套 | 编译期报 `PayloadTypeRegistry` 不存在（说明用错了版本），或运行时 `registerGlobalReceiver` 签名不匹配 | 直接用 1.20.5+ 新 API（`PayloadTypeRegistry` + `CustomPacketPayload`），不要试图复用 1.20.1 Fabric 写法 |
| **R5** | 1.21.1 `renderBackground` 签名（4 参） | 编译报 `方法 renderBackground 无法应用于给定类型`（4 处） | 已在 `src/1211` 的 Screen 里改成 4 参；`LupaiScreen` 基类收敛这一处差异 |
| **R6** | 1.19.2 无 `GuiGraphics`，涉及 2170 行 GUI | 1.19.2 编译期 `找不到符号: 类 GuiGraphics` | `GuiCtx` 抽象（§4）；先移植 3 个简单 Screen（FontPick/RoadNameEdit/GuiBlur）验证抽象，再动 `SignEditScreen`(764 行)/`ArmEditScreen`(606 行) |
| **R7** | `LampShaderRenderer` 裸 GL `_glGenVertexArrays` 等在 1.21.1 可能在 | `javap -cp <1.21.1 mapped jar> com.mojang.blaze3d.platform.GlStateManager \| Select-String '_glGenVertexArrays'` 无输出 | 该文件 1.21.1 版改为 `RenderSystem`/`VertexBuffer` 路径；最差情况整体禁用自管 shader，灯箱走 `RenderType`（视觉略降） |
| **R8** | 1.19.2 无 `Registries.CREATIVE_MODE_TAB` | 编译期 `CREATIVE_MODE_TAB` 找不到 | `src/1192` 的 `ModBlocks` 删掉 tab 段；`Registration.creativeTab()` 空实现；文档写 `/give lupai:sign_big` |
| **R9** | ForgeGradle 6.0.54 对 1.21.1 的 MCP/patcher 步骤 | 首次 `gradlew build` 在 `decompile`/`genPatches` 阶段失败 | 已验证 `forge-1.21.1-52.1.21-userdev.jar` 存在（HEAD 200）⇒ 有料可吃；失败则①换 JDK 21 跑 Gradle（`org.gradle.java.home`）②清 `forge_gradle` 缓存重试③最后手段：1.21.1-Forge 只出「可加载最小版」，正式版主打 1.21.1-Fabric |
| **R10** | Fabric 无相机/视场事件 | Fabric 侧编译要么找不到事件，要么运行后运镜完全不动 | 写 `mixin/GameRendererViewMixin`（`@Inject` 到 `renderLevel` 里 `camera.setup` 之后）改相机角度；**判据**：进编辑界面看视角是否被抬到牌面；不动则 mixin 未挂 |
| **R11** | 1.21.1 `ResourceLocation` 构造被 deprecate（12 处） | 编译通过但有 deprecation 警告；若某版本移除则报错 | 统一改 `ResourceLocation.fromNamespaceAndPath(ns,path)`（1.19.2 也支持？**待验**）——**不在 core 用，因为不确定 1.19.2 有**；放在桶 B 各自处理，1.19.2 保留构造器【判据：1192 编译若报错则两份写法并存】 |
| **R12** | AWT 在无显示环境（服务端 / 某些 Linux） | 服务端启动日志出现 `java.awt.HeadlessException` | 现状已在 `SignBlock` 里只做服务端**数据**计算、绘制全在客户端；六版本必须保持这条分界。判据：`gradlew runServer` 进世界放一块牌不崩 |
| **R13** | 缓存目录语义在 Fabric 上不同 | Fabric 的 `FabricLoader.getInstance().getGameDir()` 与 Forge `FMLPaths.GAMEDIR` 语义**相同**（都是 .minecraft 根）；但若有人用 `--gameDir` 启动会分叉 | 统一走 `GameDirs.gameDir()`；判据：切换加载器后 `lupai_cache/` 仍在同一位置（对比两次启动的 `Paths.get(".").toRealPath()`） |
| **R14** | 资源/元数据版本错配（`pack_format` / `compatibilityLevel` / `mods.toml` 版本范围） | 进游戏弹「资源包版本不匹配」；MixIN 日志 `Unsupported class file major version` | 每工程独立 `pack.mcmeta`（9/15/34）+ 独立 mixin json（JAVA_17/JAVA_21）+ `mods.toml` 的 `versionRange` 按版本；加一条构建后自检脚本扫这三处 |
| **R15** | 三份桶 B 分叉后修 bug 只修一份 | `git`（若启用）里 `src/1192` 与 `src/1201` 同文件 diff 出现**业务逻辑**差（不是 GUI 签名差） | 规矩：只有 `GuiCtx`/`LupaiScreen`/`renderBackground` 允许分叉；判据 = `diff` 里出现 `if (` 逻辑行即视为违规，需回填另两份 |

---

## 7. 版本号策略（建议）

| 项 | 取值 | 理由 |
|---|---|---|
| `mod_id` | 恒为 **`lupai`** | 方块/物品注册名由它决定，**改了存档里的牌全部丢失**（AGENTS.md 明确警告） |
| `mod_version` | 六版本**统一**从 `0.1.0` 起 | 同一份 core 逻辑，版本号分叉会让用户以为功能不同 |
| 产物 `version` 字段 | `0.1.0+mc1.20.1-forge`（按 §3 的 `version = "${mod_version}+mc${minecraft_version}-${loader}"`） | semver build metadata，排序/识别都正确 |
| jar 文件名 | `HRoadSIGN-0.1.0+mc1.20.1-forge.jar` | 沿用 `mod_archive_name`，避免历史上 `lupai-0.1.0.jar` 与 `HZYRoadSIGN-0.1.0.jar` 并存 |
| 后续修 bug | **改 core → 六版本同升**（`0.1.1`）；只影响单版本 → 只升该版本（`0.1.1+mc1.21.1-fabric`） | 判据：改动落在 `src/core` ⇒ 六个 `mod_version` 一起改；改动落在 `src/<ver>` 或平台工程 ⇒ 只改那一两个 |
| 首发建议 | 六版本同时发 `0.1.0`，**1.21.1-Forge 标 `beta`**（受 R3/R7/R9 影响） | 不让一个不确定的格子拖住其余五格 |
| 发布页必写 | MTR 需 3.x（4.x 不崩但拦截失效）；黑山车流 1.20.1-Forge/Fabric、1.21.1-Fabric 可用（1.21.1-Forge 无） | 避免「装了不生效」的投诉 |
| 缓存 | `SignContent.BUILD_VER` 与 `big|L<n>|` 版本号**随牌面逻辑改动同步 +1** | 沿用 AGENTS.md 第 6 节铁律；六版本共用 core ⇒ 一次生效 |

---

## 8. 执行顺序与验收门（给后续实现任务用）

| 阶段 | 动作 | 验收门（不过不许进下一阶段） |
|---|---|---|
| P0 | 建 6 个工程骨架（空 mod，只注册一块方块） | 6 个 `gradlew build` 全绿，且 6 个 jar 都能被对应加载器加载不崩 |
| P1 | 搬桶 A（core 19 文件 + resources）进所有工程 | 6 个工程编译通过；`JunctionFinderTest` 全绿；1.20.1-Forge 实机出牌面图与现状**逐像素一致**（对比 `lupai_cache` 里已有 PNG） |
| P2 | 搬桶 B（先 1201 两份，再 1192，再 1211） | 每版本：进世界 → 放小牌/大牌/灯杆 → 牌面正确 → 能开编辑界面 |
| P3 | 重写桶 C（网络/注册/事件/命令） | 每版本：客户端与专用服务器互连，编辑文案能在服务器保存并广播给第二个客户端 |
| P4 | 降级项落地（MTR / 车流 / 光影 / VBO 池） | 装了对应第三方就生效、没装就不崩（对照 §5 表格逐格勾） |
| P5 | 六版本实机回归 + 打包 | 每版本 `diagnose` 无 crash-report；MTR 3.x 服上列车能在红灯前停车（仅支持版本） |

---

## 9. 与现有工程的迁移映射（不删旧工程）

| 现有位置 | 去向 |
|---|---|
| `src/main/java/.../Lupai.java` | 拆：`ImageIO` 修复 + `MOD_ID` + `LOG` → `hrsign-common/src/core/.../LupaiLog.java`；`@Mod` 部分 → 各平台 `LupaiMod.java` |
| `src/main/java/.../{data,render,item,block/ISignTool,block/*BlockEntity,mtr,debug/BenchStats,client/traffic}` | `hrsign-common/src/core` |
| `src/main/java/.../{block/{SignBlock,TrafficLightBlock},cache,poster,command,config,client/*,mixin/*}` | `hrsign-common/src/{1192,1201,1211}`（三份，先以 1201 = 现状起步） |
| `src/main/java/.../{Lupai.java, block/ModBlocks.java, client/ClientSetup.java, net/ArmNet.java, net/PosterNet.java, debug/BenchClient.java, debug/BenchHarness.java}` | 各平台工程 `src/main/java`（+ `1201-forge` 独享 debug 两个） |
| `src/main/resources/assets/**` | `hrsign-common/resources/assets/**`（原样） |
| `src/main/resources/{META-INF/mods.toml,pack.mcmeta,*.mixins.json}` | 各平台工程 `src/main/resources`（每版一份，内容见 §3 与 port-matrix §6） |
| `src/main/resources/lupai.mixins.json` 里的 client 列表 | 拆三份：`lupai.mixins.json`(无第三方目标，实际可为空) / `lupai-mtr.mixins.json` / `lupai-traffic.mixins.json` |
| `libs/{MTR,architectury,oculus,embeddium,trafficpulse}*.jar` | 只复制到需要的工程（1201-forge 全要；1192 要 MTR-3.2.2；其余按 §5 降级表） |
| 根目录 `_*.py`（100+ 个历史修补脚本） | **不迁移**（是历史操作记录，不是源码）；建议归档到 `_archive/` |
