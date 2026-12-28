# RELEASE — HZY Road Signs（lupai）

> 这份文件只记**可交付的事实**：当前是哪一版、这一版改了什么、装哪里、怎么自检、怎么回滚。
> 每次改完必须补一行到 §2，否则下一班人要重新翻日志。

---

## 1. 当前版本

| 项 | 值 |
|---|---|
| **版本** | `0.1.6`（`gradle.properties` 的 `mod_version`） |
| **产物名** | `HRoadSIGN-0.1.6-1.20.1forge.jar` |
| **构建时间** | 2026-12-28 09:53:56（09:39 那份 16,482,968 B / `1366e8c1…` 已作废） |
| **体积 / md5** | 16,539,518 B / `21bd2aaa1f66d03d31debaaa37fc7b75` |
| **产物路径** | `HZY Road Signs/build/libs/HRoadSIGN-0.1.6-1.20.1forge.jar` |
| **BUILD_VER** | 71（牌面缓存版本；0.1.2 从 68→69，0.1.6 从 69→71） |
| **发布包** | `C:\Users\hzy\mcstudio\release\` 已刷新为 **0.1.6 六格**（2026-12-28 t33；`SHA256SUMS.txt` 6/6 自校验通过，六格 `\|v71`） |
| 平台 | Forge 47.4.15 / MC 1.20.1 / JDK 21 编译（release 17） |

> ⚠ **`mods/` 里只允许有一个 `modId=lupai` 的 jar**。`build/libs` 里可能同时留着旧版构建产物（如 0.1.5 / 0.1.4）—— 拷进 mods 前认准 0.1.6 的名字与 md5（见上表 / `release/RELEASE.md` §2）。

### 同族产物（共享源 `hrsign-common`）

| 目标 | 产物 | 备注 |
|---|---|---|
| **1.21.1 NeoForge** | `hrsign-1211-neoforge/build/libs/HRoadSIGN-0.1.6-mc1.21.1-neoforge.jar` | **当前 1.21.1 发布产物（取代 1.21.1-Forge）**：16,482,535 B，mtime 2026-12-28 10:00:01，MD5 `4f135d7f6a8c877da10d2da99d4e86fb`；NeoForge 21.1.268 / ModDevGradle 2.0.151；**无任何 mixin 配置**；仅静态核验；⚠ dev runClient 仍无法加载（根因：build.gradle runtime classpath 缺 `LupaiConfig`，未修；jar 内含该类；生产 jar 未实机） |
| ~~1.21.1 Forge~~ | `hrsign-1211-forge/build/libs/*.jar`（0.1.1 止） | **已弃用，由 NeoForge 取代**（保留工程做参考，不再作为发布产物；`release/1.21.1-forge/` 目录已移除） |
| 1.21.1 Fabric | `hrsign-1211-fabric/build/libs/HRoadSIGN-0.1.6+mc1.21.1-fabric.jar` | 16,500,247 B @ 2026-12-28 09:58:51，MD5 `0b3997509ca039d99f938fe40da7accb`；仅静态核验；车流 mixin 仍在 |
| 1.20.1 Fabric | `hrsign-1201-fabric/build/libs/HRoadSIGN-0.1.6+mc1.20.1-fabric.jar` | 16,495,066 B @ 2026-12-28 09:58:56，MD5 `a77d62bf0d02b8c285cb2eba94135c14`；仅静态核验 |
| 1.19.2 Forge | `hrsign-1192-forge/build/libs/HRoadSIGN-0.1.6+mc1.19.2-forge.jar` | 16,494,999 B @ 2026-12-28 10:01:45，MD5 `73cf6ecfeed5880cbdfb35916746a627`；仅静态核验（0.1.5 曾到主菜单；0.1.6 未实机）；无 `decor` 创造标签页 |
| 1.19.2 Fabric | `hrsign-1192-fabric/build/libs/HRoadSIGN-0.1.6+mc1.19.2-fabric.jar` | 16,699,067 B @ 2026-12-28 10:02:54，MD5 `280d9c58f834737ae1b88a4dee32acb2`；仅静态核验；无创造标签页、无 `decor` 标签页 |

---

## 2. 变更记录

### 0.1.6 — 2026-12-28 09:53–10:02（BUILD_VER 71：RegionalSignBlock 四地区路名牌 / CopperText 做旧 + vertical / RoadGeometry·RoadCurve·RoadVehicleMixin·RoadNet 9 条 / FontLibrary Roadgeek / **发布包已刷新**）

- **发布包刷新（t33）**：`release/` → **0.1.6 六格**（旧 0.1.5 已清）；`SHA256SUMS.txt` 重算并自校验 6/6；`rebuild-and-pack.ps1 -SkipBuild -VerifyOnly` **一次通过 exit 0**（mtime 6/6：差额 +31″ / +1′40″ / +6h38′26″ / +1′02″ / +2′07″ / +57″；内容 A/B/C 6/6；`|v71` 6/6；警示立牌 6/6）。**本轮未重编任何格**：六格 jar 全部晚于对应源（活源最新 FontLibrary.java 09:53:14 < 1.20.1-Forge jar 09:53:56；core 最新 IvrCompat.java 09:57:54 < 三格 Fabric/Neo jar 09:58:51–10:00:01；1192 桶最新 CreativeTabs1192.java 10:01:14 < 1192 两 jar 10:01:45/10:02:54）。脚本 `$projects` → 0.1.6；`check-buildver.ps1` 示例 `-Expected 71`。
- **六格产物**（version 0.1.6；14/14 新类、blockstates 48、8 字体、assets/lupai 条目 1133、heishan/**=0）：1.19.2-Forge 16,494,999 @10:01:45 `73cf6ecf…`；1.19.2-Fabric 16,699,067 @10:02:54 `280d9c58…`；1.20.1-Forge **16,539,518 @09:53:56 `21bd2aaa…`**（09:39 的 16,482,968 / 1366e8c1 作废）；1.20.1-Fabric 16,495,066 @09:58:56 `a77d62bf…`；1.21.1-Fabric 16,500,247 @09:58:51 `0b399750…`；1.21.1-NeoForge 16,482,535 @10:00:01 `4f135d7f…`。
- **0.1.6 内容**：BUILD_VER 69→71；**RegionalSignBlock 四地区路名牌** `sign_small_jp` / `sign_small_hk` / `sign_small_us` / `sign_small_sh`（日本 / 香港 / 美国 / 老上海）+ RegionalSignPainter；**CopperText 做旧**（CopperTextRenderTypes / PlateFinish / PlatePbrTexture）+ CopperTextNet vertical；**road/\* 多项更新**（RoadGeometry / RoadSmoothShape / RoadCurve / RoadObjDeformer / RoadPlacer / RoadDraft / RoadAttachments / RoadCellEvents / RoadPreservation / RoadWire、RoadNet 9 条消息含 HighlightMsg、RoadVehicleMixin 仅 1.20.1-Forge、LampPlacerNet PlaceRow.count·UndoLast、MtrSignalRegistry 改版、MtrStopLine.setback）；**FontLibrary Roadgeek**（roadgeek_b/c/d/e/em/eem/f + transport_medium）+ FontPickScreen + NameLine；资源 `assets/lupai` 1026→1133（jar 条目）。
- **同步**：t30（1201 链：core 0.1.6 到位、1201 桶 3-way、1192 重生成、三格 09:53–10:02 构建）；t31（1211 两格：1211 桶 3-way、资源、两格 09:58:51 / 10:00:01）。
- **实机（t32，`docs/0.1.6-test-report.md`）**：**1.20.1-Forge dev 进世界 PASS**（fps 88、0 崩溃、give 4 个地区小牌、setblock 4 个 → 截图确认 4 种版式：单杆「未知道路」/ 单杆「Unknown Rd」/ 双杆「Unknown Rd+未知道路」/ 支架式「未知道路」；⚠ 编辑器/字体切换、CopperText 0.1.6、road 系列、LampPlacerNet、NameLine 未验证）；其余 4 格仅静态核验；**1.21.1-NeoForge dev 仍无法加载**（`NoClassDefFoundError: com/hzy/lupai/config/LupaiConfig at LupaiMod.<init>(LupaiMod.java:80)`，mod file = `build/classes/java/main/`；根因已定位：build.gradle 把 LupaiConfig 单独编译到 `build/neoforge-cfg-classes` 只进 compileJava classpath 与 jar，没进 runClient runtime classpath；产物 jar 内含 `LupaiConfig.class` 3604 B + `$SignalSource` 1357 B；**未修**、生产 jar 未实机、不声称已修）。
- **0.1.6 新降级/差异**：Fabric `CopperTextRenderTypes` 回退公开 `entityCutout/entityCutoutNoCull`（无 polygon offset / mipmap 定制）；Fabric `RoadModelCapture` vanilla 3 参 getQuads 单层；Fabric `TrainServerSignalMixin` 回退 false；1211 `RoadModelCapture` 未套 0.1.6 分层规则；1211 `MtrSignalRegistry.unload(Level)` 未接平台卸载事件。
- **沿用降级**：RoadRail stub；CopperTextTextures 动态包注入未接；RoadPreservation 部分事件未接（chunkLoad/Unload/blockChanged、blockPlaced/blockBroken、RoadBeams ChunkEvent.Unload）；RoadClient 输入未接；RoadOverlay/RoadSurfaceRenderer 未接（1211）；LOD 视锥剔除关闭；DecorBakedModelGuard/RoadJadePlugin 未转；1192 RoadBeams 逐位扫描；1192 无 decor 标签页。
- **观察项**：road_sign blockstate up/down WARN ×2 仍在；既有 gantry/info_screen 模型 ERROR；`Unidentified mapping mtrsteamloco:*`（dev 测试世界曾装 HANTE 的环境噪声）；`mcinterface1201.WrapperWorld` 探测 WARN；HANTE 12-27 dev jar 仍崩（非 lupai，t32 已移到 `run/mods/_disabled/MTR-hANTE-1.2.2-dev-mojmap-1227.jar`，不属于发布物）。

### 0.1.5 — 2026-12-25 21:26–22:58（BUILD_VER 69：CopperText 铜字 / LampPlacer 路灯批量摆放 / RoadSign 系列更新 / 道路工具改进 / 1.19.2-Forge 平台层补齐（t27）/ **发布包已刷新**）

- **发布包刷新（t29）**：`C:\Users\hzy\mcstudio\release\` 已换成 **0.1.5 六格**（旧 0.1.4 已清）；`SHA256SUMS.txt` 重算并自校验 6/6；`rebuild-and-pack.ps1 -SkipBuild -VerifyOnly` **五层判据全过**、六格 `|v69`。脚本 `$projects` / `check-buildver.ps1` 示例已改 0.1.5。
- **⚠ t29 重编三格**：`-VerifyOnly` 首次发现共享源 `core/.../RoadSignBlock.java` 在 21:34:41 的最后改动晚于 1.20.1-Fabric（21:32:57 编）、1.21.1-Fabric（21:26:01）、1.21.1-NeoForge（21:26:34）的 jar → mtime 判据 STALE。t29 在 22:56–22:58 对这三格 `gradlew build --offline` 重编（均 BUILD SUCCESSFUL 33s/33s/17s），字节码确有变化（1201-Fabric 15,519,014→15,518,798 B；1211-Fabric 15,521,393→15,521,178 B；1211-NeoForge 15,505,995→15,505,767 B）。**发布指纹以本表为准**；t28 报告里这三格旧指纹（`5837a88b…` / `3e58c755…` / `cd8b8735…`）仅代表当时产物。1.19.2 双端与 1.20.1-Forge 指纹未变。
- **六格产物**（version 均 0.1.5；19/19 新类、blockstates 44、heishan/** = 0）：1.19.2-Forge 15,518,885 B @22:18:43 `759e5496…`；1.19.2-Fabric 15,722,634 B @22:07:10 `2d630fbe…`；1.20.1-Forge **15,567,236 B @21:55:43 `655beba1…`**（最新版；t28 任务书里的 15,564,844 @16:26 已作废）；1.20.1-Fabric 15,518,798 B @22:56:37 `2036e382…`；1.21.1-Fabric 15,521,178 B @22:57:34 `7860a5c5…`；1.21.1-NeoForge 15,505,767 B @22:58:21 `165b8e69…`。
- **0.1.5 内容**：CopperText 铜字方块（CopperTextBlock/BE/Config/CopperTextRenderer/CopperTextEditScreen/CopperTextTextures/CopperTextNet；物品 `lupai:copper_text`）；LampPlacer 路灯批量摆放（LampPlacerItem/LampPlacerScreen/LampPreviewRenderer/LampPreviewCamera/LampPlacerNet；物品 `lupai:lamp_placer`）；RoadSign 系列更新（RoadSignItem/RoadSignCopyHelper/RoadSignLayout/LastRoadSign）；道路工具 0.1.5（road/* RoadAttachments/RoadBeam/RoadCellEvents/RoadCommands/RoadDeckCover/RoadGeometry/RoadPreservation/RoadRail/RoadReplaceMode/RoadTemplateView/RoadWire + client/road HowToGoWriter/RoadAttachmentView/RoadBeams/RoadLod/RoadModelCapture/RoadSettingsScreen/RoadTemplateBrowserScreen/RoadTemplateLibrary）；ClientWarmup/StaticObjMesh/预览相机等；资源 assets/lupai 740→1026、blockstates 43→44（+copper_text）、data 1→8（7 个 lamp_* loot table + road_sign.json）。
- **同步**：t25（1201 链三格：core 0.1.5 到位 + 1201 桶 + 三格构建；1201-fabric 21:32:57）；t26（1211 两格：1211 桶 80→110 java、资源 729→1041、两格 21:26 构建）；**t27**（1192-Forge 平台层补齐：`ModBlocks` 新注册、4 BER、`RoadNet`/`LampPlacerNet`/`CopperTextNet`、`RoadCommands`、`ClientSetup` HUD/渲染钩子 → 1192-Forge 22:18:43 重出）。
- **实机（t28，`docs/0.1.5-test-report.md`）**：**1.20.1-Forge dev 进世界 PASS**（进世界 fps 63–75、give 5 件、`copper_text` setblock ×3 截图确认「铜字」铜色立体字、0 崩溃；⚠ LampPlacer 编辑器未验证：选中 lamp_placer 后右键两次 screen 仍空）；**1.19.2-Forge 部分**：dev 启动到主菜单、`[lupai] HZY Road Signs loaded (Forge / mc1.19.2)`、ERROR=0 FATAL=0，**未进世界**（探针 1.20.1 版不兼容；清掉探针后 gradle runClient）；其余 4 格仅静态核验。
- **已知降级（详见 release/RELEASE.md §1.3）**：0.1.4 降级沿用（Fabric 1.20.1/1.19.2 road_tool 鼠标键盘交互未接 / DecorBakedModelGuard 未启用 / onItemUseFirst·onLeftClickEntity 不生效；1.21.1 Fabric/NeoForge RoadClient 输入未接 / RoadOverlay·RoadSurfaceRenderer 未接不显示 / OctaLod·DecorLod 视锥剔除关闭；RoadPreservation blockPlaced·blockBroken（Fabric）未接；DecorBakedModelGuard·RoadJadePlugin 未转；1192 双端无 decor 标签页）；**0.1.5 新增（1.21.1 两格）**：RoadRail MTR 轨道读取 stub（railpreview/alignpreview 不可用）；CopperTextTextures 动态资源包注入未接（铜字动态贴图可能降级）；RoadPreservation chunkLoad/Unload/blockChanged 与 RoadBeams ChunkEvent.Unload 未接平台事件（tick/start/stop 已接）。
- **0.1.5 修复**：1.19.2-Forge 平台层 0.1.4 停在 0.1.2 的缺陷由 t27 补齐（该格 0.1.5 可加载到主菜单；运行时未验证）。
- **观察项**：`road_sign.json` blockstate 含 `facing=up/down` 但方块只有 4 向水平 → 1201-Forge 与 1192-Forge 日志各 2 条 `Exception loading blockstate definition … Unknown value: 'up'/'down'` WARN（六格共用 447 B，0.1.4 已有，不影响加载）；既有模型 ERROR（info_screen_user/gantry）；HANTE dev jar 会崩 dev 客户端（非 lupai，t28 已移到 run/mods/_disabled/，不属于发布物）。
- **⚠「1.21.1 NeoForge 没法加载」未定位/未验证** —— 不声称已修；该格从未实机。
- **未部署**到用户 HZYMTR（t28/t29 均未动用户实例）。

### 0.1.4 — 2026-12-21 06:50–08:43（BUILD_VER 69：道路标牌 road_sign / 道路测绘 road_tool·road_node·road_surface / 城市灯 7 款 + 中国结灯杆 festival_pole / OctaLod 八面体 impostor LOD / 牌面编辑器旋转手柄 / WeatherDisplay / t22 补 1.21.1 两格 / **发布包已刷新**）

- **发布包刷新（t21）**：`C:\Users\hzy\mcstudio\release\` 已换成 **0.1.4 六格**（各格旧 0.1.3 已清）；`SHA256SUMS.txt` 重算并自校验 6/6；`rebuild-and-pack.ps1 -SkipBuild -VerifyOnly` 五层判据全过、六格 `|v69`。脚本 `$projects` / `check-buildver.ps1` 示例已改 0.1.4 文件名。GitHub Release v0.1.4 / CurseForge 六格回执见「### 发布」与 t21 交付记录。
- **六格产物**（version 元数据均 0.1.4）：1.19.2-Forge 13,343,478 B @08:07:51 `cdecb363…`；1.19.2-Fabric 13,549,649 B @08:10:56 `1f3dca25…`；1.20.1-Forge 13,361,680 B @06:50:26 `98c6711a…`；1.20.1-Fabric 13,349,828 B @08:11:28 `fad28e7f…`；1.21.1-Fabric 13,353,833 B @08:43:18 `a24a161c…`（t22 重出）；1.21.1-NeoForge 13,343,660 B @08:43:40 `9b3df462…`（t22 重出）。
- **0.1.4 内容**：道路标牌 `road_sign`（RoadSignBlock/Entity/Renderer/Shapes/Textures/Bars/EditScreen + SignFlagLibrary/SignFlagPickerScreen/RoadFlagShapePickScreen）；道路测绘 `road_tool` / `road_node` / `road_surface` + `road/*` 12 类 + `client/road/*` 5 类；城市灯 7 款 `lamp_crescent` / `lamp_solar` / `lamp_magnolia` / `lamp_weather` / `lamp_knot` / `lamp_ribbon` / `lamp_ink`（共用 `city_lamp` BE）+ `festival_pole` 中国结灯杆；`WeatherDisplay` / `WeatherPainter`；`OctaLod` 八面体 impostor（8 方向 atlas 4×2）；`SignLodRenderer` / `TrafficLightLodRenderer` 重写；`InfoScreenVbo`；`DecorVbo` 发光层优化；牌面编辑器旋转手柄 / 图形 `rot` / 整组选框随转；资源 `assets/lupai` 740 条（blockstates 32→43、`gantry_icons` 约 100）。
- **同步**：t18（1201 链三格：core 同步 7 个 block 新类 + ModRefs/PosterNet 等；1201 桶 +33 新类 + 16 文件重转；`gen-1192.mjs` 补一批 1.19.2 API 补丁；1192 双端平台层 ModBlocks / BER / RoadNet）；t19（1211 链：1211 桶 46→78 java，两格 0.1.4）；**t22**（发现 1211 两格初版缺 `WeatherDisplay` / `WeatherPainter` + `CityLampRenderer` 旧版 → 补两个类 + 重生成 CityLampRenderer → 重编 1.21.1-Fabric / NeoForge：13,353,833 B `a24a161c…` / 13,343,660 B `9b3df462…`，旧 `710878ab…` / `074c5f6b…` 作废）。
- **实机（t20）**：**只有 1.20.1-Forge dev `runClient` PASS**（进世界 fps 37–40、give 10 个新物品全成功、setblock 9 类新方块并渲染、road_sign 圆形「DOUANE」正常、DecorVbo/LOD 日志正常、0 崩溃）；其余 5 格仅静态核验。未验证：`RoadSignEditScreen` 打开（右键 screen 空）、灯杆标志牌槽位、`RoadToolItem` 交互、`OctaLod` 目视、`InfoScreenVbo` / `WeatherDisplay` 实机行为。
- **已知降级（写进 `release/RELEASE.md` §1.3 / §5）**：Fabric 1.20.1/1.19.2：`road_tool` 鼠标键盘交互未接（选角/连线/Ctrl+Z/Enter）· `DecorBakedModelGuard` 未启用 · `onItemUseFirst`/`onLeftClickEntity` 不生效；1.21.1 Fabric/NeoForge：`RoadClient` 输入未接 · `RoadOverlay`/`RoadSurfaceRenderer` 未接 HUD·渲染钩子（不显示）· `OctaLod`/`DecorLod` 视锥剔除关闭；1.19.2 双端无 `decor` 创造标签页（0.1.4 的 7 路灯 / 节庆灯 / 道路标牌 / 道路工具在 1192 无标签条目，可 `/give`）。
- **观察项**：既有模型 ERROR（`info_screen_user` / `gantry`）；新增 Forge Registry ID 漂移 WARN（`lamp_*` `Expected 1292 Got 1564`，旧世界 Forge 自动 remap，运行正常）。
- **未部署**到用户 HZYMTR。

### 0.1.3 — 2026-12-20 08:21–08:36（BUILD_VER 69：牌面编辑器 v4 / 国标图标库 / 模板管理 / 渲染 VBO + 虚影·LOD 修复 / howtogo-connect / 1.21.1 改 **NeoForge** / **发布包已刷新**）

- **发布包刷新（t17）**：`C:\Users\hzy\mcstudio\release\` 已换成 **0.1.3 六格**（新建 `1.21.1-neoforge/`、移除 `1.21.1-forge/`，各格旧 0.1.1 已清）；`SHA256SUMS.txt` 重算并自校验 6/6；`rebuild-and-pack.ps1 -SkipBuild -VerifyOnly` **五层判据全过**、六格 `|v69` 与活源 BUILD_VER=69 一致。`rebuild-and-pack.ps1` 的 `$projects` 表与 `check-buildver.ps1` 用法示例已改为 0.1.3 产物名 + `1.21.1-neoforge`。**未发 GitHub release、未上传 CurseForge、未部署用户游戏**（见 t17 后续）。
- **六格产物**（见上「同族产物」表；version 元数据均 0.1.3）：1.19.2-Forge 6,656,051 B；1.19.2-Fabric 6,862,291 B；1.20.1-Forge 6,664,074 B；1.20.1-Fabric 5,891,628 B；1.21.1-Fabric 6,666,435 B；1.21.1-NeoForge 6,660,336 B。
- **0.1.3 源码改动**（活源 git `4e983f3..6b64590`，9 文件 +301/−36，全在桶 B(client)）：`GantrySignEditorScreen`（+218 行，龙门架 PPT 牌面编辑器）/ `GantryRenderer` / `HighwayInfoScreenRenderer` / `PosterSelectScreen`（在线直链图片 + 牌面编辑入口）/ `SignDataProvider`（自动同步）/ `SignEditScreen` / `SignRenderer` / `SignVbo`；**新增 8 个 client 类**：`GantryIconLibrary`、`GantryIconPickerScreen`、`GantrySignEditorScreen`、`GantryTemplateBrowserScreen`、`GantryTemplateNameScreen`、`GantryTemplatePickerScreen`、`LupaiUi`、`PosterRemote`。另有编辑器配色/快捷键（文字颜色可调、棕色背景 `#A36927`、`Ctrl+C/X/V/Z/Y`、Esc 自动保存）、出口小牌 6:4 宽度、牌面法线 / 信息屏 PBR 修复、双面自定义路牌两侧独立编辑等 10 个后续提交。
- **各格同步**：t14（1201/1192 三格：core 已到位不动；1201 桶加 8 类 + 6 文件 3-way；`gen-1192.mjs` 补 1.19.2 API 补丁；1192 双端平台层补 ModBlocks / 3 个 BER / 3 个 net register）；t15（1211 两格：1211 桶 38→46 java，3-way 合并；`CameraRig.clientTick()` 平台无关化；NeoForge 工程同源构建）；t12（`hrsign-1211-neoforge` 工程，NeoForge 21.1.268 + ModDevGradle 2.0.151）。
- **实机（t16）**：**只有 1.20.1-Forge dev `runClient` PASS**（give 8 物品 / setblock 7 类新方块且渲染正常 / 龙门架·信息屏 VBO 接管 / `SignEditScreen` 打开并选中槽位 / 0 崩溃）。其余 5 格只做静态核验；**1.21.1-NeoForge 从未启动客户端**。报告 `docs/0.1.3-test-report.md`。
- **未验证 / 已知缺口**：牌面「改字→应用→牌面刷新」未验证（dev 探针键盘注入进不了文本框）；拆装残留目视、Axiom 预览、howtogo-connect 实机 均未验证（环境没有 Axiom / howtogo）；1.19.2 双端无 `decor` 创造标签页（物品在 main 标签 / `/give`）；两个既有模型 ERROR（`info_screen_user.json` / `gantry.json` `Missing from`，0.1.2 同，渲染正常）。
- **未部署**：t16/t17 均未动用户 HZYMTR 实例。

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
