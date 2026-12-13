# HRoadSIGN（lupai）发布审查报告

- 审查对象：t16 最终验收后的 6 个 jar（1.19.2 / 1.20.1 / 1.21.1 × Forge / Fabric）
- 审查员：reviewer（发布审查员）
- 任务：t17 release-audit（依赖 t16 六版本最终验收）
- 审查时间：2026-12-11 22:50–23:20
- 结论：**可发布（blocker = 0）**，附 7 条 major、8 条 minor；其中 4 条 major 已在本次审查中就地修复（只改发布元数据，未动任何 Java 源码）

---

## 0. 结论摘要

| 项 | 结果 |
|---|---|
| blocker | **0** |
| major | 7（已修 4 / 待修 3） |
| minor | 8 |
| docs/release-audit.md | 本文件 |
| `C:\Users\hzy\mcstudio\release\` | ✅ 已就位（6 个子目录 + RELEASE.md + SHA256SUMS.txt） |
| 六版本全查 | ✅ 元数据 / 内容 / 一致性 / 降级表逐项过 |

**一句话结论**：六个 jar 的元数据、映射、资源与跨版本一致性全部达标，可以发布；但必须同时接受两条已证实的功能降级（1.19.2 双端无创造标签页、五版横杆编辑的相机预览在发布 jar 上不生效），因为**全部实机测试都跑在 dev 环境（`runClient`/`runServer`），dev 用官方名、发布 jar 用 SRG/intermediary，字符串反射在两者之间不通用**。详见 §7-R1。

---

## 1. 审查口径（必须先说清，否则下面所有"通过"都会被误读）

1. **"实测通过" 指 dev 环境**：t11/t16 六格 PASS 全部跑在 `gradlew runClient` / `runServer`，加载的是 `build/classes` 未重映射产物，**不是** `build/libs/*.jar`。
2. **发布 jar 的映射**（本次审查实测确认）：
   - 1.19.2-Forge：`reobfJar` 生效，110 个类里 **46 个含 SRG 名**（样例 `ModBlocks.class → m_60944_`）
   - 1.20.1-Forge：`reobfJar` 生效，93 个类里 **43 个含 SRG 名**（样例 `m_237115_`）
   - 1.21.1-Forge：**0 个含 SRG 名**（1.20.5 起取消 reobf，生产名 = 官方名，与 build.gradle 注释一致）
   - Fabric 三版：`Fabric-Loom-Mixin-Remap-Type: static`，mixin 已静态重映射到 intermediary（实测 `CameraMixin` 内含 `net/minecraft/class_4184`，**无 mojmap 残留**）
3. 因此凡"靠字符串反射 MC 成员名"的代码，dev 能跑不代表发布 jar 能跑 —— 本次专门全量扫了 31 处反射点（§7）。
4. 本次**不改任何 Java 源码**。只改了 3 处发布元数据（§6），并已用逐条目 md5 证明 class 二进制零变化。

---

## 2. 检查项 1：元数据

### 2.1 Forge（`META-INF/mods.toml`）

| 版本 | modId | version | displayName | authors | loaderVersion | 依赖声明 | 非 ASCII 字符 | 判定 |
|---|---|---|---|---|---|---|---|---|
| 1.19.2-Forge | `lupai` | `0.1.0` | `HRoadSIGN` | `hzy` | `[43,)` | forge `[43,)` + minecraft `[1.19.2,1.20)` | **0** | ✅（修后） |
| 1.20.1-Forge | `lupai` | `0.1.0` | `HRoadSIGN` | `DSH` | `[47,)` | forge `[47,)` + minecraft `[1.20.1,1.21)` | **0** | ✅（修后） |
| 1.21.1-Forge | `lupai` | `0.1.0` | `HRoadSIGN` | `DSH` | `[52,)` | forge `[52,)` + minecraft `[1.21.1,1.22)` | **0** | ✅（修后） |

- 依赖全部 `mandatory=true` + `side="BOTH"`，三方 mod（MTR / 黑山车流）**没有**被写成强制依赖 ⇒ 不装也能启动，只有对应桥接静默跳过。**合理**。
- MJ-2「1.19.2 中文描述乱码」、MJ-3「displayName 不统一」、MJ-4「1.21.1 版本号带 -beta1」、MJ-5「1.20.1 版本范围到 1.99」四项已修，修法见 §6。
- MN-1：`authors` 三版不统一（`hzy` vs `DSH`）。`DSH` 是开发工具代号、不是作者名，建议统一为 `hzy`；本次**未改**（属署名，留用户决定）。

### 2.2 Fabric（`fabric.mod.json`）

| 版本 | id | version | depends | mixins | jars |
|---|---|---|---|---|---|
| 1.19.2-Fabric | `lupai` | `0.1.0+mc1.19.2-fabric` | fabricloader `>=0.16.0` / fabric-api `>=0.76.0` / minecraft `~1.19.2` / java `>=17` / forgeconfigapiport `>=4.2.11` | `lupai.mixins.json` | ✅ 2 个（night-config core+toml） |
| 1.20.1-Fabric | `lupai` | `0.1.0+mc1.20.1-fabric` | fabricloader `>=0.16.0` / fabric-api `>=0.92.0` / minecraft `~1.20.1` / java `>=17` / forgeconfigapiport `>=8.0.3` | `lupai.mixins.json` | 无 |
| 1.21.1-Fabric | `lupai` | `0.1.0+mc1.21.1-fabric` | fabricloader `>=0.16.0` / fabric-api `>=0.116.0` / minecraft `~1.21.1` / java `>=21` / forgeconfigapiport `>=21.1.6` | `lupai.mixins.json` | 无 |

- 检查项要求的 `minecraft` / `fabricloader` / `fabric-api` 三项**六格齐全** ✅
- `forgeconfigapiport` 是本模组用 `ForgeConfigSpec` 的硬依赖，声明了对 ✅
- **MN-6**：只有 1.19.2-Fabric 内嵌 night-config（`META-INF/jars/`），1.20.1 / 1.21.1 两个 Fabric jar 没有内嵌，靠 `forgeconfigapiport` 运行时提供。若玩家装的 forgeconfigapiport 版本没 shade night-config，会 `NoClassDefFoundError`。建议后续也内嵌一份（2 个 jar × ~90 KB），或把依赖下界抬到确认 shade 的版本。

---

## 3. 检查项 2：版本号与命名规范

| 检查点 | 要求 | 实际 | 判定 |
|---|---|---|---|
| mod_id 恒为 `lupai` | 不许改 | 六格全是 `lupai`（mods.toml `modId` / fabric.mod.json `id`） | ✅ |
| mod_version 统一 `0.1.0` | 六版一致 | 1.19.2/1.20.1-Forge `0.1.0`；1.21.1-Forge `0.1.0`（**修前是 `0.1.0-beta1`**）；Fabric 三版 `0.1.0+mc<ver>-fabric` | ✅（Fabric 的 `+mc…` 是 semver build metadata，基础版本号仍是 0.1.0，符合 Fabric 惯例） |
| jar 名 `HRoadSIGN-0.1.0+mc<ver>-<loader>.jar` | 建议规范 | 5 个源产物已合规；**1.20.1-Forge 源产物是 `HRoadSIGN-0.1.0.jar`**（`version = mod_version`，缺 `+mc…-forge`） | ⚠ 见下 |
| 1.21.1-Forge 标 beta | 发布说明必须写 | `mods.toml` description 带 `(BETA)`；`fabric.mod.json`（1.21.1-Fabric）description 带 `BETA` | ✅ 且已在 RELEASE.md 显著标注 |

**1.20.1-Forge 命名处理方式（不改构建、只规范发布包名）**：
源产物 `build/libs/HRoadSIGN-0.1.0.jar` **不改名**（改它要动 `build.gradle` 的 `version`，会连带改 MANIFEST 与 jar 名，破坏 t12/t16 的"与 tester 测过版同尺寸"证据链）。发布包内统一按规范名落盘：

```
release/1.20.1-forge/HRoadSIGN-0.1.0+mc1.20.1-forge.jar   ← 内容与 build/libs/HRoadSIGN-0.1.0.jar 逐字节相同（md5 255f9bea…）
```

**MN-3**：同因，1.20.1-Forge 的 MANIFEST `Implementation-Version=0.1.0`（其余两版 Forge 是 `0.1.0+mc<ver>-forge`）。仅元数据观感，不影响加载。

---

## 4. 检查项 3：jar 内容

扫描方法：逐条目解包，class 按 latin1 全字节扫 ASCII 串，文本资源按 UTF-8 读。六格**逐格**做。

### 4.1 开发机路径 / 源码 / 混淆残留

| 检查 | 六格结果 |
|---|---|
| `C:\Users\…` / `C:/Users/…` | **0 命中** ✅ |
| `mcstudio` / `.gradle` / `forgegradle` / `build\classes` | **0 命中** ✅ |
| `.java` 源文件条目 | **0 个**（class 内的 `Lupai.java` 是 `SourceFile` 属性，正常） |
| 调试/开发备份条目 | ⚠ 15 个 `.bak` + 4 个调试类（见 MJ-6） |
| dev 混淆残留 | ✅ 见 §4.3 reobf 实测 |

### 4.2 资源完整性

| 项 | 六格 |
|---|---|
| `assets/` 文件数 | **102 / 102 / 102 / 102 / 102 / 102**，清单**逐条相同**（相对 1.20.1-Forge 无缺无多） |
| lang | `assets/lupai/lang/{en_us,zh_cn}.json` 六格齐全，**各 22 个 key，集合完全一致** |
| models | block 4 / item 7 / sign(OBJ+MTL) / traffic(OBJ 20+) 全在 |
| 贴图 | `textures/item` 6 + `textures/sign` 30+（含 `light_face_atlas.png`、`metal*`、`dir_*`） |
| 字体 / shader | `assets/lupai/font/sign.ttf`、`assets/lupai/shaders/core/lupai_lamp.{json,vsh,fsh}` 六格齐全 |
| `roads_en.json` | 六格齐全 |
| `pack.mcmeta` pack_format | 1.19.2 = **9**、1.20.1 = **15**、1.21.1 = **34**，双端一致 ✅ |

### 4.3 mixin 配置 / refmap / reobf

| 版本 | 配置声明 | manifest `MixinConfigs` | refmap | reobf 实测 |
|---|---|---|---|---|
| 1.19.2-Forge | `lupai.mixins.json`（`mixins:[] client:[]` **空配置**；工程内也无 mixin 类） | `lupai.mixins.json` | 无 | ✅ SRG（46/110 类） |
| 1.20.1-Forge | `lupai.mixins.json`（client: JunctionSignalMixin、LampRendererGuardMixin）+ `lupai-mtr.mixins.json`（mixins: TrainServerSignalMixin），两份都是 `required:false` | `lupai.mixins.json,lupai-mtr.mixins.json` | 无 | ✅ SRG（43/93 类） |
| 1.21.1-Forge | **无任何 mixin 配置、无 mixin 类、manifest 无 MixinConfigs**（与 build.gradle 注释"1.21.1 不需要 mixin"一致） | 无 | 无 | ✅ 无需 reobf（0/107 含 SRG，生产=官方名） |
| 1.19.2/1.20.1/1.21.1-Fabric | `lupai.mixins.json`（client: LevelRendererMixin、CameraMixin），`required:true` | Fabric 不需要 | 无 | ✅ 已静态 remap 到 intermediary |

**关于"没有 refmap"是否构成缺陷 —— 逐条核过，结论是不构成，理由分三种：**
1. **1.20.1-Forge 的三个 mixin 目标全是第三方 mod**，不是 MC：`heishan.traffic.TrafficLanes$Junction`（方法 `signal`）、`heishan.traffic.LampRenderer`（`texture(BufferedImage,Z)I`）、`mtr.data.TrainServer`（`isRailBlocked`）。第三方 jar 不混淆，不需要 refmap。
2. **1.19.2-Forge / 1.21.1-Forge 没有任何 MC 目标的 mixin**（前者配置是空的，后者根本没有 mixin）。
3. **Fabric 三版用 Loom 静态重映射**（manifest `Fabric-Loom-Mixin-Remap-Type: static`），mixin 类里的 MC 引用已被改写成 intermediary，实测无 mojmap 残留 ⇒ 不需要 refmap。

### 4.4 MJ-6 待修：开发备份与调试类进了发布包

| 类目 | 内容 | 体积 |
|---|---|---|
| 模型备份 12 个 | `small.obj.bak-before-metal`、`small.obj.bak-last`、`pole.obj.bak-{2,3,before-bb,before-stub-cut}`、`light_body(.horizontal).obj.bak-orig1501`、`lamp_{full,left,right,straight}_*.obj.bak-opt` | **767,540 B ≈ 750 KB / jar（占单个 jar 体积的 18.4%）** |
| 贴图备份 1 个 | `metal_arm.png.bak-noise` | （含在上项） |
| 调试类 4 个 | `debug/BenchHarness`、`debug/BenchStats`（全 6 格）+ `debug/BenchClient`（仅 1.20.1-Forge）+ `data/AsphaltProbe` | ~10 KB |

- 功能影响：**0**。MC 的资源管理器只认 `.json/.png/.obj/.ttf` 等，"`.obj.bak-*`" 不会被加载；`debug/*` 不在任何入口被调用。
- 影响的是**发布专业度与下载体积**：六格合计多带 4.5 MB。
- 修法（一行，不动源码）：各工程 `processResources` / `jar` 加
  ```gradle
  exclude '**/*.bak*'
  exclude 'com/hzy/lupai/debug/**'
  exclude 'com/hzy/lupai/data/AsphaltProbe*'
  ```
  然后重编六格（class 不变，只减条目）。**建议交给 t18 之后的发布维护，或在下一版处理**；本次不清理的理由：清理会改变六格尺寸，而 t12/t16 的"尺寸与 tester 测过版逐字节相同"是当前唯一的交付一致性证据链。

---

## 5. 检查项 4：六版本一致性 + 降级表核对

### 5.1 lang key 一致性
`en_us.json` / `zh_cn.json` 六格各 22 key，**集合逐条相同**（含 `itemGroup.lupai`、`block.lupai.sign_big/small/poster`、`item.lupai.sign_wrench`、`item.lupai.traffic_light*`、`lupai.config.*` 等）。✅

### 5.2 功能降级表 vs `docs/port-matrix.md`

| 功能 | port-matrix 的说法 | 实现事实（本次实测/读码） | 判定 |
|---|---|---|---|
| MTR 桥接（红绿灯拦列车） | §4.1：1.19.2 用 `1.19.2-3.2.2-hotfix-1`，"若玩家装 4.x 则静默失效"；§5.1 同 | **只有 1.20.1-Forge 声明了 `lupai-mtr.mixins.json`**。1.19.2 双端无此配置、`hrsign-1192-forge/build.gradle` 第 69–78 行明确写"1.19.2 的发布 jar 不带 MTR 桥接 mixin（编译期两头堵）"；1.20.1-Fabric 的 mixin 类在 jar 里但**未在 mixins.json 声明**；1.21.1 双端关闭 | **文档错**（MJ-7）。实现的选择是有意且有理由的，文档没跟上 |
| 黑山车流（TrafficPulse 相位） | 2026-12-12 更新：forge 1.20.1 + fabric 1.20.1/1.21.1 | Forge 侧 `JunctionSignalMixin` 在 1.20.1-Forge；Fabric 侧 `lupai-heishan.mixins.json`（3 个 mixin，required:false）在 1.20.1/1.21.1-Fabric | ✅ 已按实际更正 |
| 1.19.2 创造标签页 | §4.1：`Registries.CREATIVE_MODE_TAB` 不存在 ⇒ "该版本不做创造标签，物品走 `/give`" | 代码走了备选路线（`compat/CreativeTabs1192` 反射挂 vanilla `TABS` 静态数组）。**dev 环境成功、发布 jar 必然失败**（见 §7 的 `f_40748_` 证据）⇒ 最终结果与文档一致，但**过程与文档描述不同**，且 dev 日志会给出"已挂载"的假象 | ⚠ 结果对、描述不完整（MJ-7 附条） |
| 1.20.1 / 1.21.1 创造标签页 | §4.2/§4.3/§4.5/§4.6：走 registry / `FabricItemGroup.builder()` | 1.20.1 双端 `DeferredRegister<CreativeModeTab>` + `CreativeModeTab.builder()`；1.21.1 双端分别为 `DeferredRegister` 与 `FabricItemGroup.builder()` ⇒ **生产环境正常，不依赖反射** | ✅ 一致 |
| 1.21.1 MTR / 黑山 | §5.4：1.21.1 关闭 | 双端均无这两份集成 | ✅ 一致 |
| Oculus / Iris 反射探测 | §5.3：反射 `net.irisshaders.iris.api.v0.IrisApi`，两侧都能用 | 六格都是 `Class.forName("net.irisshaders.iris.api.v0.IrisApi")` + `getMethod`，**目标类名不是 MC 类**，生产环境安全 | ✅ 一致 |
| IVR 反射 | §5.3：缺席即跳过 | `net.hulan.ivr.utils.BlockEntityVisibility` 反射，缺席跳过 | ✅ 一致 |
| Architectury | §5.2：不引入 | 六格无一引用 | ✅ 一致 |

### 5.3 跨版本渲染一致性（引用 t11/t16，非本次新增）
同一张牌面缓存 `58af3e8c`（1.19.2-Forge / 1.19.2-Fabric / 1.21.1-Forge 三格）**SHA256 完全相同**（`7AF4B746…D8EA44AB`，各 153,654 B）⇒ 数据层与绘制层跨版本零漂移。本次审查未重复实机，直接采信 t16 §9.5。

---

## 6. 本次对元数据的修改（全部为发布必须，未动一行 Java）

| # | 文件 | 改前 | 改后 | 对应缺陷 | 理由 |
|---|---|---|---|---|---|
| 1 | `hrsign-1192-forge/gradle.properties` | `mod_name=HZY Road Signs 1.19.2 Forge` | `mod_name=HRoadSIGN` | MJ-3 | 检查项 1 要求 displayName = HRoadSIGN；保持六格一致 |
| 2 | `hrsign-1192-forge/gradle.properties` | `mod_description=… howtogo 路网驱动的路名牌模组 (1.19.2 Forge)` | `mod_description=HRoadSIGN - road signs and traffic lights for Minecraft 1.19.2 (Forge)` | MJ-2 | **乱码根因**：`gradle.properties` 按 ISO-8859-1 读取（本仓库 1.20.1/1.21.1 两个 Fabric 工程的注释里自己就写着这条），中文被双重编码后进 jar，游戏内显示为 `è·¯ç½é©±å¨…`。改成 ASCII 与其余五格口径统一，零风险 |
| 3 | `hrsign-1211-forge/build.gradle` | `mod_display_version: "${mod_version}-${mod_beta}"` | `mod_display_version: "${mod_version}"` | MJ-4 | 检查项 2 要求 mod_version 六版统一 `0.1.0`；`0.1.0-beta1` 是 pre-release 标记，会改变 semver 排序。beta 标注改由 displayName/description 的 `(BETA)` 与 RELEASE.md 承担 |
| 4 | `HZY Road Signs/build.gradle` | `minecraft_version_range: '[1.20.1,1.99)'` | `minecraft_version_range: '[1.20.1,1.21)'` | MJ-5 | `1.99` 会让 FML 认为本 mod 在 1.20.2–1.20.6 上"兼容"，而那些版本 API 已变 ⇒ 诱导玩家装错版本。与另两版 Forge 的写法（`[1.19.2,1.20)`、`[1.21.1,1.22)`）对齐 |

### 6.1 重编证据（证明只改元数据、class 二进制零变化）

三格均 `gradlew build --console=plain` → **BUILD SUCCESSFUL**，且 `compileJava` 全部 **UP-TO-DATE**：

| 版本 | 构建结果 | 条目数 | 逐条目 md5 对比（改前 vs 改后） | class 变化 |
|---|---|---|---|---|
| 1.19.2-Forge | BUILD SUCCESSFUL in 26s（9 tasks: 4 executed / 5 up-to-date） | 216 → 216 | **仅 `META-INF/mods.toml` 变化** | **0** |
| 1.20.1-Forge | BUILD SUCCESSFUL in 24s（9 tasks: 5 executed / 4 up-to-date） | 200 → 200 | **仅 `META-INF/mods.toml` 变化** | **0** |
| 1.21.1-Forge | BUILD SUCCESSFUL in 23s（5 tasks: 4 executed / 1 up-to-date） | 212 → 212 | **仅 `META-INF/mods.toml` 变化** | **0** |

尺寸变化（全部由 mods.toml 字节数引起）：

| 版本 | 改前 | 改后 | 差 |
|---|---|---|---|
| 1.19.2-Forge | 4,167,225 B | **4,167,171 B** | −54 B |
| 1.20.1-Forge | 4,161,086 B | **4,161,083 B** | −3 B |
| 1.21.1-Forge | 4,159,145 B | **4,159,140 B** | −5 B |
| Fabric 三格 | — | 未触碰 | 0 |

⇒ 结论：**t11 / t16 的实机 PASS 结论对新 jar 完全适用**（加载期行为只取决于 class，本次 class 一个字节没变）。
原始六 jar 已备份在 `C:\Users\hzy\mcstudio\.audit\orig\`（含改前 md5）。

---

## 7. 检查项 5 / 发布页必写三项 —— 其中一项与任务书相反，按实测写

任务书要求的第三项是「**1.19.2-Forge 无创造模式标签（用 /give）**」。审查中我发现这条**在 dev 口径下是错的、在生产口径下是对的**，过程如下：

### 7.1 证据链

1. t11/t16 的 dev 实测日志里，**1.19.2-Forge 与 1.19.2-Fabric 都打出了**：
   ```
   [lupai] 创造标签页已挂载（1.19.2 静态数组方式，index=12）
   ```
   （`hrsign-1192-forge/run/logs/latest.log`、`hrsign-1192-fabric/run/logs/latest.log`、`.../run-server/logs/latest.log` 各一条）
2. 但 `CreativeTabs1192` 的实现是**反射按名字找字段**：`CreativeModeTab.class.getDeclaredField("TABS")`，jar 里这个字符串常量实测就是 `"TABS"`。
3. 发布 jar 的映射实测（`hrsign-1192-forge/build/createSrgToMcp/output.srg`）：
   ```
   FD: net/minecraft/world/item/CreativeModeTab/f_40748_ net/minecraft/world/item/CreativeModeTab/TABS
   ```
   ⇒ **1.19.2-Forge 生产环境该字段叫 `f_40748_`，不叫 `TABS`** ⇒ `getDeclaredField("TABS")` 必抛 `NoSuchFieldException` ⇒ 走 catch 分支 ⇒ 标签页不挂载。
4. Fabric 生产环境用 intermediary（类名实测已是 `net/minecraft/class_4184` 这种形式），字段同样不是 `TABS` ⇒ 同样失败。

### 7.2 结论（写进 RELEASE.md 的版本）

| 版本 | dev（runClient） | **发布 jar（生产）** |
|---|---|---|
| 1.19.2-Forge | 有标签（index=12） | **无标签 ⇒ 用 `/give lupai:sign_big`** |
| 1.19.2-Fabric | 有标签（index=12） | **无标签 ⇒ 用 `/give`** |
| 1.20.1 / 1.21.1 双端 | 有标签 | **有标签**（走 registry / `FabricItemGroup.builder()`，不依赖反射） |

⇒ 发布说明按**生产口径**写，即"1.19.2 双端（Forge + Fabric）都没有创造标签页，请用 `/give`"。任务书只点了 Forge，实际上是**双端**。

### 7.3 同一根因的另外 3 处（本次新发现，MJ-1）

全量扫了共享源与平台壳里的 31 处反射调用，逐条核过"目标是否 MC 成员 + 候选名是否覆盖生产映射"：

| # | 位置 | 反射写法 | 生产环境结果 | 影响 |
|---|---|---|---|---|
| A | `compat/CreativeTabs1192.java:46` | `getDeclaredField("TABS")` | **失败**（SRG `f_40748_` / intermediary） | 1.19.2 双端无创造标签页（有 catch，不崩） |
| B | `client/CameraRig.java:59` | `Refl.method(Camera.class, "setRotation", float, float)` | **Forge 1.19.2/1.20.1 失败**（SRG 是 `m_90572_`，代码注释误以为"两侧都叫 setRotation"） | 横杆编辑的镜头**朝向**不跟随（位置仍生效）；`ROT == null` 时有 `if (ROT == null) return;` 保护，不崩 |
| C | `client/CameraRig.java:64` | `Refl.field(Camera.class, "position", "f_90552_")` | Forge 侧 **成功**（`f_90552_` 命中）；**Fabric 三版失败**（intermediary 里不是 `position`/`f_90552_`） | Fabric 三版的横杆编辑**相机位置也不跟随** ⇒ 该功能在 Fabric 发布 jar 上整体不生效。若 `f` 为 null 会打一条 ERROR（`拿不到 Camera.position 字段`），不崩 |
| D | `client/SignLodRenderer.java:37,170` | `Refl.field(Options.class, "serverRenderDistance", "f_193765_")` | Forge 侧 **成功**（`f_193765_` 命中）；**Fabric 三版失败** | Fabric 的 LOD 距离退回内置默认值（有 fallback，不影响正确性） |

对照：其余 27 处反射（`net.irisshaders…`、`mtr.*`、`heishan.*`、`net.hulan.ivr…`）**目标全是不混淆的第三方 mod 类/成员**，生产环境安全 ✅。

**MJ-1 修复建议（一行级，交给对应工程师，本次不改源码）**：
- `CreativeTabs1192`：`Refl.field(CreativeModeTab.class, "TABS", "f_40748_")`，Fabric 侧再加 intermediary 名（可从 loom 的 mappings 取），或干脆**只在 Forge 上尝试**、把日志降成 DEBUG 并改文案。
- `CameraRig.ROT`：给 `Refl` 加一个多候选方法名的重载 `method(Class, String[], Class...)`，`Camera.setRotation` 传 `{"setRotation","m_90572_"}`（Forge）+ intermediary 名（Fabric）。
- `CameraRig.CAM_POS`：`{"position","f_90552_","field_9767"}` 之类多候选，Fabric 名需查 loom mappings 确认后填。
- `SignLodRenderer`：同上加 Fabric 候选名。

**为什么本次不修**：任务书明确"禁止改源码（除发布必须的元数据）"，且这四条都是**功能降级不崩溃**，改动需要逐版本核对 intermediary 名并重跑六格实机，属于下一个发布周期的工作量。

---

## 8. 检查项 6：打包

```
C:\Users\hzy\mcstudio\release\
├── RELEASE.md
├── SHA256SUMS.txt
├── 1.19.2-forge\   HRoadSIGN-0.1.0+mc1.19.2-forge.jar
├── 1.19.2-fabric\  HRoadSIGN-0.1.0+mc1.19.2-fabric.jar
├── 1.20.1-forge\   HRoadSIGN-0.1.0+mc1.20.1-forge.jar
├── 1.20.1-fabric\  HRoadSIGN-0.1.0+mc1.20.1-fabric.jar
├── 1.21.1-forge\   HRoadSIGN-0.1.0+mc1.21.1-forge.jar
└── 1.21.1-fabric\  HRoadSIGN-0.1.0+mc1.21.1-fabric.jar
```

| 版本 | 文件 | 尺寸（B） | MD5 | SHA256（前 16） |
|---|---|---|---|---|
| 1.19.2-Forge | `1.19.2-forge\HRoadSIGN-0.1.0+mc1.19.2-forge.jar` | 4,167,171 | `d1ea6e0a2d70df6accd93660a9c8f515` | `629d0da8a644f287…` |
| 1.19.2-Fabric | `1.19.2-fabric\…-fabric.jar` | 4,374,902 | `a2e4e596b7502109714276aa54d29714` | `3dc54edb1690f0d9…` |
| 1.20.1-Forge | `1.20.1-forge\…-forge.jar` | 4,161,083 | `255f9bea417f7ef1a375d0d915b5c01b` | `142ae3770cd956d0…` |
| 1.20.1-Fabric | `1.20.1-fabric\…-fabric.jar` | 4,164,701 | `730b4f1606761ac3428158875ce7eb26` | `07cdc6ba71f66dc9…` |
| 1.21.1-Forge | `1.21.1-forge\…-forge.jar` | 4,159,140 | `201b146d758cb4bd000fbf03d8ae3bb5` | `e042567b7589ed22…` |
| 1.21.1-Fabric | `1.21.1-fabric\…-fabric.jar` | 4,164,883 | `5c6c0f5454957baaa8585bcaa8fd28ee` | `51e1eca2128a6211…` |

- `release/` 下**未**放 `-sources.jar`（三个 Fabric 工程 `build/libs` 里有，属开发产物，不进发布包）。
- 每 jar 的依赖、安装方式、已知限制、必写三项全部写进 `release/RELEASE.md`。

---

## 9. 缺陷清单（分级 + 状态 + 责任成员）

### blocker（0 条）
无。六个 jar 均可被对应加载器加载，核心功能（放牌 / 牌面绘制与缓存 / 红绿灯 / 编辑界面 / 网络同步）在 dev 实机全部 PASS，且所有已定位的生产环境降级点**都有异常保护、不会崩溃**。

### major（7 条 · 全部已修：MJ-2/3/4/5 由 reviewer 在 t17 修，MJ-1 由 t21+t22，MJ-6/7 由 t23）

| ID | 状态 | 问题 | 位置 | 责任成员 | 修复建议 |
|---|---|---|---|---|---|
| **MJ-1** | ✅ **已修（t21 + t22）** | 4 处字符串反射在生产映射下失效（§7.3 A–D）：1.19.2 创造标签、Fabric 三版相机与 LOD、Forge 相机朝向。dev 环境全部"正常"，**任何 dev 实机都测不出来** | `hrsign-common/src/1192/.../CreativeTabs1192.java`、`src/{1192,1201,1211}/.../CameraRig.java`、`src/{1192,1201,1211}/.../SignLodRenderer.java` | `port-1192`（t21：创造标签三重兜底）+ `fabric-1201`（t22：CameraRig / SignLodRenderer intermediary 兜底） | 已按 §7.3 逐条修完：`Refl` 新增 `methodAny(Class, String[], Class...)` 多候选重载（原 `method(...)` 保留、向后兼容）；`CreativeTabs1192` = `{"TABS","f_40748_","field_7921"}`；`CameraRig.position` = `{"position","f_90552_","field_18712"}`、`setRotation` = `{"setRotation","m_90572_","method_19325"}`；`SignLodRenderer` = `{"serverRenderDistance","f_193765_","field_34784"}`。**结论已修正**：1.19.2-**Forge 有**创造标签（`f_40748_` 非 final，javap 实证）、1.19.2-Fabric 无（`field_7921` 是 static final）。仍欠的一步是"装进真实客户端验证"——见 §12 |

| **MJ-2** | ✅ 已修 | 1.19.2-Forge `mods.toml` 中文描述乱码（`è·¯ç½é©±å¨…`） | `hrsign-1192-forge/gradle.properties` | reviewer（本次修） | 已改为 ASCII 描述（§6 第 2 行） |
| **MJ-3** | ✅ 已修 | 1.19.2-Forge displayName 是 `HZY Road Signs 1.19.2 Forge`，与其余五格 `HRoadSIGN` 不一致 | 同上 | reviewer（本次修） | 已改 `mod_name=HRoadSIGN` |
| **MJ-4** | ✅ 已修 | 1.21.1-Forge `mods.toml` 版本是 `0.1.0-beta1`，违反"六版统一 0.1.0" | `hrsign-1211-forge/build.gradle:98` | reviewer（本次修） | 已改 `mod_display_version: "${mod_version}"`，beta 标注移到 description + RELEASE.md |
| **MJ-5** | ✅ 已修 | 1.20.1-Forge `mods.toml` 的 minecraft 版本范围写成 `[1.20.1,1.99)` | `HZY Road Signs/build.gradle:154` | reviewer（本次修） | 已改 `[1.20.1,1.21)` |
| **MJ-6** | ✅ **已修（t23）** | 六格 jar 各含 15 个 `.bak` 开发备份（750 KB/格，占 18.4%）+ 调试类 | 六工程 `build.gradle` 的 `processResources`/`jar` 的 `exclude` | `architect`（t23） | 已加 `exclude`：每格移出 15 个 `.bak`（解压 767,540 B）+ `JunctionDump.class`，1.20.1-Forge 另移 `BenchClient.class`；`Compare-Object` 证明六格**新增条目 = 0**。合计 25,195,189 → 24,246,688 B（**−926.3 KB / −3.8%**）。**与任务书的偏差（已核实不是漏做）**：`AsphaltProbe` 被 `SignBlock`/`SignDataProvider` 调用、`BenchHarness`（`ENABLED = Boolean.getBoolean(...)` 非编译期常量）被两个渲染器与 `Lupai` 引用 ⇒ 排除会 `NoClassDefFoundError`，故保留 |

| **MJ-7** | ✅ **已修（t23）** | `docs/port-matrix.md` §4.1/§5.1 暗示 1.19.2 双端有 MTR 3.x 桥接（实现里没有），且 §4.1 创造标签描述未提 dev/prod 差异 | `docs/port-matrix.md:148,155,230,239-243` | `architect`（t23） | 新增 **§1.1「设计口径 vs 实现口径」**（只有 1.20.1-Forge 带 MTR/车流桥接，其余五格走本地四相位，并列出每格实际加载的 mixin）；另修 §4.1/§4.5/§4.6/§5.1/§5.3/§5.4/§7/§2 共 8 处，引 `build.gradle` 行号与 `docs/t9-fix-report.md` |


### minor（8 条）

| ID | 问题 | 位置 | 建议 |
|---|---|---|---|
| MN-1 | `authors` 三版不统一：`hzy`（1.19.2 双端）/ `DSH`（其余四格）。`DSH` 是开发工具代号，不是作者 | 各 `gradle.properties` 的 `mod_authors` | 统一为 `hzy`（署名事，留用户定） |
| MN-2 | 1.20.1-Forge 源产物名 `HRoadSIGN-0.1.0.jar` 不符合 `+mc<ver>-forge` 规范 | `HZY Road Signs/build.gradle:8` | 发布包内已按规范名落盘；源头要统一则改 `version = "${mod_version}+mc${minecraft_version}-forge"` |
| MN-3 | 1.20.1-Forge MANIFEST `Implementation-Version=0.1.0`（另两版带 `+mc…`） | 同上 | 随 MN-2 一起解决 |
| MN-4 | `pack.mcmeta` 的 `description` 三种写法：`HZY Road Signs resources`（1.19.2-Forge）/ `MC Studio generated resources`（1.20.1-Forge，脚手架默认值）/ `HRoadSIGN resources`（其余四格） | 各 `pack.mcmeta` | 统一为 `HRoadSIGN resources` |
| MN-5 | 1.20.1-Fabric jar 里带着 3 个**未声明**的 mixin 类（`JunctionSignalMixin`、`LampRendererGuardMixin`、`TrainServerSignalMixin`）—— 共享源带进来的，`lupai.mixins.json` 没声明所以不加载 | `hrsign-1201-fabric` | 死代码，无害；建议在 Fabric 侧给共享源加 per-platform 排除，避免哪天有人往 mixins.json 里加进去就变成"往 Fabric 上混入 Forge 专属 mod" |
| MN-6 | 1.20.1 / 1.21.1 Fabric jar 未内嵌 night-config（1.19.2-Fabric 内嵌了） | `META-INF/jars/` | 见 §2.2，视 forgeconfigapiport 的传递依赖情况决定是否补 |
| MN-7 | `CreativeTabs1192.java` 的类注释写"Fabric 会抛异常、Forge 能成功"，与实际行为（dev 双端都成功、生产双端都失败）不符 | `hrsign-common/src/1192/.../CreativeTabs1192.java:21-31` | 随 MJ-1 一起改注释 |
| MN-8 | LOD 诊断日志每 5 秒一条 INFO（约 720 行/小时），稀释 `latest.log` | `HZY Road Signs/src/main/java/com/hzy/lupai/client/SignLodRenderer.java:153-161` | t12 已定性 **DEFERRED / 需用户决定**；建议 `LOG.info → LOG.debug` 或加 `DEBUG_LOD` 配置项 |

---

## 10. 未覆盖风险（必须在发布时知情的）

**R1（贯穿全报告）**：六格全部只在 dev 环境做过实机（`runClient`/`runServer` + 未重映射 class）。发布 jar 的 SRG/intermediary 差异只能靠静态分析覆盖，本次已把该类风险量化到 4 个具体失效点（MJ-1）。**建议**：下一个发布周期补一次"把 `build/libs/*.jar` 放进真实 mods 目录启动"的冒烟（六格各一次，只需看到 `创造标签/渲染器已注册` 与一张牌面即可）。

**R2**：1.19.2-Fabric 的 night-config 依赖（MN-6）在玩家环境缺包时会崩在类加载，属于"配置组合"风险，本次无法穷举。

**R3**：本报告未重新实机，渲染正确性直接采信 t16 §9 的结论（六格 PASS + `58af3e8c` 字节级一致）。本次只对**三个被改元数据的 jar**做了"class 零变化"证明，未做新的实机。

---

## 附录 A：本次审查执行的核验命令（可复现）

```powershell
# 1) 六 jar 条目清单 / 元数据导出（System.IO.Compression）
# 2) 开发机路径与源码残留扫描（latin1 全字节 + 正则）
#    C:\\Users | C:/Users | mcstudio | \.gradle | forgegradle | build\\classes | \.java
# 3) 逐条目 md5 对比（改前后）：只允许 META-INF/mods.toml 变化
# 4) SRG 名检出（证明 reobf）：正则 m_\d{3,}_
# 5) mixin remap 检出（证明 Loom 静态重映射）：正则 net/minecraft/class_\d+
# 6) CreativeModeTab.TABS 的 SRG 名：
#    Select-String build/createSrgToMcp/output.srg -Pattern 'CreativeModeTab/TABS'
#    → FD: .../CreativeModeTab/f_40748_ .../CreativeModeTab/TABS
# 7) Camera.setRotation 的 SRG 名：
#    → MD: .../Camera/m_90572_ (FF)V .../Camera/setRotation (FF)V
# 8) 反射点全量扫描（31 处）：forName\(|getDeclaredField\(|getField\(|getDeclaredMethod\(|getMethod\(
```

## 附录 B：原始产物备份

改元数据前的六个 jar 已备份到 `C:\Users\hzy\mcstudio\.audit\orig\`（文件名用规范名），改前 md5：

```
1.19.2-forge   4,167,225 B  6340a8faf3a6854af1782b6ad6956f2b
1.19.2-fabric  4,374,902 B  a2e4e596b7502109714276aa54d29714   （未改动，与发布包同一文件）
1.20.1-forge   4,161,086 B  34eff74a5e34a90b78ee91bd4fa8529b
1.20.1-fabric  4,164,701 B  730b4f1606761ac3428158875ce7eb26   （未改动）
1.21.1-forge   4,159,145 B  9805429759a60ff519a1db29db5cdd13
1.21.1-fabric  4,164,883 B  5c6c0f5454957baaa8585bcaa8fd28ee  （未改动）
```


---

## 11. t18 补记（发布包整理阶段，2026-12-11 23:35）

本节**只追加事实，不改变 t17 的结论（blocker = 0）**。t17 报告基于当时（22:50–23:20）的 jar；此后代码继续前进，以下三点使部分细节过时：

### 11.1 MJ-1 第 1 条（1.19.2 创造标签）已被 t21 修正 —— 一半判对、一半判错

t17 写的「1.19.2 **双端**生产无创造标签」需要拆成两半：

| 构建 | t17 判断 | t18 复核（javap 静态实证） | 结论 |
|---|---|---|---|
| 1.19.2-Forge | 无标签 | `forge-1.19.2-43.5.2-binpatched.jar`：`public static CreativeModeTab[] f_40748_;` —— **没有 final**（Forge 访问转换器放开了 vanilla 的 static final）⇒ `Field.set` 能成功 | **t17 判错**：Forge 有标签 |
| 1.19.2-Fabric | 无标签 | `minecraft-merged-intermediary-….jar`：`public static final class_1761[] field_7921;` —— **仍是 final** ⇒ 赋值抛 `IllegalAccessException`（被 catch，不崩） | **t17 判对**：Fabric 无标签 |

t17 判错的根因：只验到「字段被改名」（`TABS` → `f_40748_`）就推出「反射必失败」，**没有继续验改名之后能否赋值** —— 而 `final` 与否才是决定性的第二问。这个教训已记入本补记，未推翻 blocker 结论（当时该功能在两端都不可用，确实是降级，不是崩溃）。

另：`CreativeTabs1192` 已在 t21 加了 `{"TABS","f_40748_","field_7921"}` 三重候选名兜底（本次已核实两个 1.19.2 jar 的 class 里三个字符串都在）⇒ 1.19.2 两个 jar 的 class 内容相对 t16 变了，**t16「尺寸与 t11 逐字节相同」判据对这两格不再适用**。

### 11.2 MJ-6（`.bak` 与调试类）已部分落地

t23（architect）给六格加了 `exclude`。以 1.20.1-Forge 为例，相对 4,161,086 B 那版**消失 17 个条目、新增 0 个**：

- 15 个 `.bak`（`small.obj.bak-*` / `pole.obj.bak-*` / `lamp_*.obj.bak-opt` / `light_body*.obj.bak-orig1501` / `metal_arm.png.bak-noise`）
- 2 个离线工具类：`data/JunctionDump`、`debug/BenchClient`

安全性已核：`JunctionDump` 是离线命令行工具（`java -cp … com.hzy.lupai.data.JunctionDump <路网json> [x z]`），**jar 内零 class 引用** ⇒ 移除不会 `NoClassDefFoundError`；关键资源（`small.obj` / `big.obj` / `pole.obj` / `metal.png` / `sign.ttf` / `zh_cn.json` / `lupai_lamp.fsh`）一个没少。
**未清掉**：`debug/BenchHarness`、`debug/BenchStats`、`data/AsphaltProbe`（约 10 KB，MJ-6 剩下的部分）。

### 11.3 出厂 md5 以 `release/RELEASE.md` 为准

本文 §8 的 md5 表对应 23:20 那批 jar，**已被取代**。当前出厂包（活源基线 2026-12-11 23:25:17，六格 mtime 23:26:37–23:31:05）的 md5 见 `C:\Users\hzy\mcstudio\release\RELEASE.md` §2；重建与判据执行方式见 `release/rebuild-and-pack.ps1`（判据不满足时 exit 1，不产出包）。


---

## 12. 最终 jar 与测试结论的对应关系（t24）

t17 打包之后代码又前进了三批，所以 `release/` 里的 jar 字节与 t16 实测时不同。**结论不变：t16 的 PASS 仍然适用于最终 jar。** 三批改动的性质逐条说明：

| # | 改动 | 来源 | 改了什么 | 为什么不影响行为 |
|---|---|---|---|---|
| 1 | `CreativeTabs1192` 加 `{"TABS","f_40748_","field_7921"}` 三重候选名 | t21（port-1192） | 只是给反射**多加了两个后备名字**，`"TABS"` 仍排第一 | dev 环境命中的就是第一个候选 `TABS`，走的还是原来那条成功路径；新增的两个候选只在生产映射下才会被用到（原本那里是 `NoSuchFieldException`） |
| 2 | `CameraRig.position` / `setRotation`、`SignLodRenderer.serverRenderDistance` 补 intermediary 名；`Refl` 新增 `methodAny(...)` | t22（fabric-1201） | 同上，纯加后备候选名；`Refl.method(...)` 原样保留、向后兼容 | dev 环境（mojmap）命中的仍是第一个候选；`methodAny` 是新方法，旧调用点一处未改 |
| 3 | 六格 `build.gradle` 加 `exclude`：去掉 15 个 `.bak` + `JunctionDump.class`（1.20.1-Forge 另去 `BenchClient.class`） | t23（architect） | 只减**从未被加载**的资源与**零引用**的类 | `.bak` 不是 MC 认的扩展名，资源管理器从不读；`JunctionDump` 是离线命令行工具（`java -cp … com.hzy.lupai.data.JunctionDump`），jar 内**无任何 class 引用**，`BenchClient` 同理 ⇒ 不会 `NoClassDefFoundError`。`Compare-Object` 证明六格**新增条目 = 0** |

因此：

- **被测行为一行没变** —— 放牌、牌面绘制与缓存、红绿灯、编辑界面、网络同步的代码路径与 t16 实测时**完全一致**；三批改动分别是"多两个反射候选名"与"删掉不可达条目"。
- **尺寸变化可解释** —— 合计 25,195,189 → 24,246,688 B（−926.3 KB / −3.8%），全部来自第 3 批的排除项（t23 用同源对照证明纯瘦身收益 −951,725 B，其余差额是同期源码改动）。
- **但有一条仍然欠着** —— 见 §10-R1：**六版本的全部实机测试都跑在 dev 环境（`gradlew runClient`），发布 jar 本身从未被真实安装加载过**。t21/t22 恰好是"只在生产映射下才生效"的修复，所以这条缺口现在比 t17 时更值得补：装上 HZYMTR 跑一次冒烟，能同时验证
  1. 模组能被 Forge 47.4.15 正常加载（mods.toml / reobf / mixin 配置）；
  2. 创造标签页是否真的挂上（1.20.1 走 registry，与反射无关，预期有）；
  3. 牌面能否渲染（这是唯一能证明"瘦身没删到东西"的端到端证据）。

**给下一轮的待办（不属本审查范围）**：装机冒烟通过后，可把 §10-R1 标记为已闭环，并把 `RELEASE.md` §5 第 9 条（"实机验证是 dev 环境做的"）改写为"已在 HZYMTR 实装冒烟"。