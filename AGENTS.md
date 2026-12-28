## 🚫 主版本保护（2026-12-22 用户定，最高优先）

- **不要动主版本**：`C:\minecraftje\.minecraft\versions\HZYMTR\` 的 `mods/`、存档、配置等主实例内容，**除非用户特别说明**。
- **只有「导出到测试实例」和「导出到桌面」不用特别说明**；构建产物默认留在 `build/libs/`，等用户取或明确发话再动。
- 2026-12-22 06:15 曾把 MTR 修复 jar 直接写进 HZYMTR\mods（违规）；用户指出后已恢复原状（0.1.4 98c6711a），以后不得再犯。

## AI 修路必须留实体节点，保证玩家可续建

- 所有 AI、脚本、示例和测试路都必须先放置或复用 `lupai:road_node` 实体方块，再连接路段。起点、终点、共享点和分支点逐个核对方向，禁止仅写路网数据或用标记代替方块。
- 交付前回读节点坐标与 direction，手持道路工具验证能看到、右键选中并预览续接。缺失、被覆盖或无法点选都不算完成。旧路先报告冲突，不覆盖已有建筑。施工与快照要求见 `docs/道路工具-建设接口.md`。

## 双实例测试（用户约定）

- 每次游戏测试保留两个独立实例：玩家可见的自由操作客户端和 AI 隐藏的自动测试客户端。已在运行的玩家窗口直接保留，不重复开、不擅自关闭或重启；不要向其发送测试命令、传送、锁视角、清按键、切模式、自动施工或定时退出。
- 两边独立工程、运行目录、存档、日志和探针端口，启动前核对工程和端口；自动测试只针对隐藏窗口。两边从同一版正式源码构建，核对跨会话改动，保留各自探针。玩家窗口未重启时注明实际版本。性能报告记录另一个实例是否在运行。
- 协作测试时玩家可见实例 RoadCurveWalk21（Dev）加入隐藏房主 RoadCoopHost（RoadTester）的同一房间，默认只监听 127.0.0.1:25581。共用房主测试世界，不共享存档文件或玩家身份。只操作 RoadTester，不接管 Dev。用户要求每次更新模组后自动重启测试实例：先通知、保存协作世界，正常退出并同步更新两端；先启隐藏房主确认监听，再启动可见 Dev 自动重连，核验入服与版本。非更新时不擅自断开玩家；主实例不在授权内。批量破坏、自动退出和压测另用一次性隔离世界，不能在合作房间执行。

## 🔁 性能改动必须双侧验证（2026-12-23 用户定）

- 每次改渲染/性能代码后，必须同时验证「开启光影」和「关闭光影」两条路径，确认另一边没有退步（平均 FPS、P95/P99 帧时间、绘制/回退日志、画面截图至少各看一眼）。
- 只改一条路径时，另一条路径必须保持或提升；发现退步立即修复或撤回，不得只报其中一项成绩。
- 机器验证统一用 `mcstudio_game` 启动隔离压测工程 `RoadDenseBench`，改完关光影测完要把 `run/config/oculus.properties` 恢复为 `enableShaders=true` 再测光影；两份结果都记录进本台账。

## 🧊 新模型方块制作与渲染优化约定（2026-12-23 用户定，强制）

### 🎥 牌面编辑器接入强制规范（2026-12-25 用户定）

- 以后任何新标牌/路牌/广告牌/海报牌接入 `GantrySignEditorScreen` 牌面编辑器，必须使用“世界镜头直拍真实牌面 + livePoster 实时覆盖”的方式，禁止再走二维低清预览贴图或只保存静态 PNG 不接实时渲染。
- 每种标牌按自己的真实渲染几何单独提供相机 helper（参考 `RoadSignPreviewCamera`、`GantryPreviewCamera`、`LampPreviewCamera`、`CustomSignPreviewCamera`）：牌面中心、朝向法线、物理宽高、正反面、槽位/比例/尺寸以及模型局部 z 偏移必须与渲染器一致，让牌面投影与编辑选框四角对齐（目标误差 ≤1px）。
- 渲染器必须提供按 `(维度,BlockPos,槽位)` 的稳定 `livePoster` 覆盖：同尺寸原地更新 DynamicTexture/upload，尺寸变化安全重建，延迟释放旧纹理；保存退出时若新牌面仍在后台写盘，必须保留 live 覆盖到 `finishPending` 后再撤，空/等待回退只能是中性占位，绝不能回退成违法抓拍牌或其它牌面。
- 编辑器进入/退出动画必须同步：窗口从屏幕右侧外完全滑入与相机进入同为 1s；退出从当前预览机位连续接力，不瞬移；保存写盘/全库扫描不得阻塞主线程。

- **先把高频实例数当设计约束**：新 OBJ/大型模型方块上线前按“单模型面数 × 同屏实例数”评估。禁止在 BER `render()` 里每帧对整模型逐顶点提交（旧牌、灯杆、信号灯实测都是主瓶颈）；静态模型应尽早接入共享 GPU 缓冲。
- **静态与动态分开**：杆体、横臂、端盖、灯箱外壳、框架等静态件进共享网格/缓存；LED 点阵颜色、广告屏、风向标、可编辑文字/海报等动态部件只每帧画变化的小面片，不要因为动态状态变化重建整套静态几何。
- **共享几何与缓存键**：同模型多实例共享顶点/索引数据，不按方块坐标复制整份高模。缓存键必须覆盖所有影响顶点/像素的输入：模型身份、臂长/尺寸、朝向/旋转、光照/满亮、是否阴影 pass、显示开关、动态贴图等；漏一项就会出现错灯、错位、错贴图。缓存必须有显存预算/条目上限和淘汰；只在渲染线程上传或释放；换世界、资源重载、`irisInUse()`/光影管线变化必须清空缓存。
- **合批而不是每实例单独 draw**：大量同材质实例使用区域合批（3D 局部坐标，如 32×32×32 或分区原点仅用于局部化），减少每帧 draw call 与材质状态切换。只按 X/Z 两轴本地化会丢 Y 轴导致高处护栏消失（实测过）。不要把“每实例一个 VBO + drawWithShader”当合批：816 个护栏阴影盒这样做实测从 38.84 掉到 22.25 FPS，已撤回。
- **光影必须单独设计**：Iris/Oculus 会额外跑 shadow pass，主画面与阴影路径分别统计、分别缓存、分别验证。阴影可使用共享预烘焙网格或轻量几何，但不要靠删阴影/隐藏模型换帧率；大路牌牌面仍保留必要细分防自阴影条纹。`POOL_ENABLED` 这类历史开关默认关闭，没有完整两侧验证不要直接打开。
- **顶点提交细节**：不要对同一盒体每个顶点重复做矩阵/法线乘法或疯狂分配临时 `Vector`，能预变换 8 个角点 + 6 个法线一次就用一次；手动展开矩阵运算必须保持原运算顺序，改后用固定场景验证缓冲/画面一致。所有 `VertexConsumer` 顶点必须 `.overlayCoords(OverlayTexture.NO_OVERLAY)`，禁止写 `0`（会泛红，铜字踩过两次）。绕序不统一的 OBJ 不要赌背面剔除，保持 `entityCutoutNoCull` 等 no-cull。
- **每帧热路径不要做的事**：不在 `render()` 里反复拼签名/字符串、造大对象、重复查模型/贴图、反复反射 `IrisApi.getInstance()`（约 1ms/次，旧注释有记录）。内容签名可缓存，但必须带上方失效条件。缓存失败要有原逐顶点回退路径，不能在异常后永久黑块。
- **LOD 与模型资源本身**：优先合并贴图/材质组减少 RenderType 切换；静态面与动态面按材质拆。面数大且同屏多的模型要设计按屏幕尺寸/距离的 LOD 与降面，但近景保持原模，不得靠删模型细节或删双面冒充优化（今天 82 个 OBJ、35014 面，同材质没有可删的完全重复面）。模型实际包围盒大于 1×1×1 时仍强制按上方规则登记真实 AABB + IVR provider。
- **新增 OBJ/自定义方块必须动态覆写 `getViewDistance()`，禁止硬编码固定距离**：近景渲染器的可见距离必须随玩家 `renderDistance` 伸缩，统一用 `Math.max(512.0, SignRenderer.viewDistanceBlocks() * 2.0)` 这类口径（与同批装饰/标牌保持一致），覆盖到远距 LOD 的接管起点，并由 `NearLodTracker` 在近景真正画过后完成无缝交接；不得沿用默认约 64 格渲染距离，也**严禁写死 `256` 这类常数**。反例：城市路灯 `CityLampRenderer` 曾硬编码 `return 256`，视距 17（`from=272`）时 7 款城市路灯在 256–272 格出现 16 格真空带，`DecorLodRenderer` 又因该处 BE 仍存在而跳过粗模，导致细模已停、粗模不接的盲区。改完必须重查全部同类渲染器，不能只修被发现的那一个。
- **视距真空专项验收**：新方块/新渲染器合入前，必须用非默认的大视距实测（至少 `renderDistance=17`，并再换一档），拉远镜头逐段检查「近景→LOD」全程连续可见，重点核对全模型渲染器的 `getViewDistance()` 与当前 `SignRenderer.viewDistanceBlocks()`/LOD 起点之间的区间；只测默认视距或用固定相机看近景不算通过。
- **验收门槛**：新模型/新渲染路径完成前，必须用隔离压测工程 `RoadDenseBench` 做固定相机密集场景（几十/几百实例、854×480、视距 8、记录平均 FPS、1%Low、P95/P99、draw call、JFR），并以空场景性能为上限参照；不能只看平均帧率。开光影、关光影都要通过且互不退步，截图要覆盖近/远、白天/夜间、阴影、换图/转向、资源重载。压测代码/接影平台/采样器只留隔离工程，不进正式包。

## 测试实例启动约定（2026-12-22 用户定）

- **Jade（方块信息，2026-12-23 用户要求）**：DSH 开发测试实例的 `run/mods` 必须放利用 ForgeGradle 生成的 `jade-deobf.jar`（11.13.4+forge，mojmap）；直接把 Modrinth 生产 jar 放入 dev 的 `run/mods` 会因 `InputConstants$Type.m_84895_` SRG 名找不到而启动崩溃。外部正常 Forge 测试实例可用生产 `Jade-1.20.1-Forge-11.13.4.jar`；隔离压测工程 `RoadDenseBench` 也安装了同一 deobf Jade。主版本 `HZYMTR` 未动。详细说明见 `docs/道路弯坡真实方块特性.md`。


- 测试实例统一使用 **DSH 自带 MC 工坊**的 `mcstudio_game` 工具启动和操作，`projectId` 使用工坊中的 `HZY Road Signs`；不要用 PCL、不要手拼 Java 命令绕过 DSH 启动测试实例。`mcstudio_state` 可查看工坊工程与运行状态，`mcstudio_game(action="launch"|"window"|"state"|"screenshot"|...)` 操作游戏窗口。
- `C:\minecraftje\forge\.minecraft\versions\1.20.1-Forge_47.4.23test\mods` 可以继续同步构建产物作独立副本，但启动测试必须优先走上述 DSH 自带入口；不要把测试实例启动误指向主版本 `HZYMTR`。

## 🚦 当前状态（改代码前先看这里）

- **当前有效构建**：`HRoadSIGN-0.1.0-1.20.1forge.jar` / `BUILD_VER=68`（含 dataRev 自动版本）/ **2026-12-13 03:19:06**
- **改路网取数逻辑必须 BUILD_VER +1 并重新部署**，否则旧牌不会重算；游戏里改名则由 dataRev 自动处理，不需要动 BUILD_VER。

## 🧱 大体积新方块必须登记真实渲染包围盒（强制）

- 注册任何**实际模型/渲染体积大于普通 1×1×1 方块**的新方块时，必须同时为它的 BlockEntity 覆写 `getRenderBoundingBox()`，按模型最大宽/高/深度及旋转、偏移量返回真实世界 AABB（如 `RoadSignBlockEntity` 的 ±2.65 水平、上方 8.5 格）。不能只依赖方块自身 1×1×1 体积；否则玩家移动视角时会被视锥/优化模组提前剔除，模型闪现消失。
- 若方块有动态尺寸（横杆长度、任意宽高矩形、上下避让等），包围盒必须取配置允许的**最大范围**或按当前状态重算；`shouldRenderOffScreen()` 不能替代真实包围盒登记。
- 与 IVR 等自带实体渲染剔除的兼容层并存时，除覆写 `getRenderBoundingBox()` 外，还必须在 `IvrCompat.install()` 里用 `registerBoundsProvider` 注册同一真实包围盒提供函数，并在开发测试检查日志。
- 验收大体积方块时，除正常视角渲染，还要移动/偏转视角验证近距离侧面、边缘和远近切换时模型不被提前剔除。

## 🎨 实体/方块实体顶点叠加色强制规范

- 所有走 `VertexConsumer` 的实体或方块实体顶点，未做受伤/受击叠加时必须写 `.overlayCoords(net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY)`，**绝对禁止把 `.overlayCoords()` 写成 `0`**。
- 原版实体 shader 会按 `overlayColor` 混合顶点颜色；`0` 经 `OverlayTexture.pack` 解释会变成受伤红叠层，给每个像素强行混入约 30% 红色，导致白色、蓝色等所有颜色整体偏红。此坑已犯过两次（2026-12-23 铜字再次复发），新渲染代码审查必须专门检查这一项。

# HZY Road Signs（lupai）—— 给 agent 的约定

Forge 1.20.1 路名牌模组。主杆/横杆复用大路牌模型，红绿灯和交通标志共用同一根杆。

---

## 📌 改动台账 —— **每次改完必须在这里加一行**

> 有别的智能体团队在做**最终移植和测试**。他们只能看到"某个时间点之后的构建"，
> 所以每次改完必须写清：**改了什么 / BUILD_VER / 之前哪个时间点编译的 jar 必须重编**。

**判定规则**：

- 动了 `JunctionFinder` / `SignContent` / `AsphaltProbe` / `SignDataProvider` /
  `SignBlock` / `SignRenderer` 的**任何取数或渲染逻辑** ⇒ **BUILD_VER +1，必须重编**，
  并且「上次编译时间之前的所有 jar 一律作废」
- 只改注释 / 日志文案 / `AGENTS.md` ⇒ 不需要重编，BUILD_VER 不用动

| BUILD_VER | 时间 | 改了什么 | 是否必须重编 |
|---|---|---|---|
| 71（不+1） | 2026-12-28 10:30 | **t32/t33：0.1.6 六格测试 + 发布包刷新到 0.1.6（BUILD_VER 71）+ 文档/发布**。① 测试（t32，`docs/0.1.6-test-report.md`）：1.20.1-Forge dev 进世界 PASS（fps 88、give 4 个地区小牌 + setblock → 截图确认 4 种版式：单杆「未知道路」/ 单杆「Unknown Rd」/ 双杆 / 支架式；编辑器/字体切换、CopperText 0.1.6、road 系列、LampPlacerNet、NameLine 未验证）；其余 4 格仅静态；1.21.1-NeoForge dev 仍无法加载（`NoClassDefFoundError: com/hzy/lupai/config/LupaiConfig at LupaiMod.<init>(LupaiMod.java:80)`，根因：build.gradle 的 runtime classpath 缺单独编译的 `build/neoforge-cfg-classes`；产物 jar 内含 `LupaiConfig.class` 3604 B + `$SignalSource` 1357 B；未修、生产 jar 未实机）。② 发布包 `release/` 刷新为 0.1.6 六格（t33）：1.19.2-Forge 16,494,999 `73cf6ecf…`；1.19.2-Fabric 16,699,067 `280d9c58…`；1.20.1-Forge 16,539,518 @09:53:56 `21bd2aaa…`（09:39 的 16,482,968 / 1366e8c1 作废）；1.20.1-Fabric 16,495,066 `a77d62bf…`；1.21.1-Fabric 16,500,247 `0b399750…`；1.21.1-NeoForge 16,482,535 `4f135d7f…`；`SHA256SUMS.txt` 重算 6/6 自校验；`rebuild-and-pack.ps1 -SkipBuild -VerifyOnly` **一次通过 exit 0**、六格 `\|v71`；**t33 未重编任何格**（六格 jar 均晚于对应源：活源最新 FontLibrary 09:53:14、core 最新 IvrCompat 09:57:54、1192 桶最新 CreativeTabs1192 10:01:14）。脚本 `$projects` 改 0.1.6、check-buildver 示例 `-Expected 71`。文档：release/RELEASE.md 重写 0.1.6（新降级/沿用降级/NeoForge dev 根因/观察项）、根 RELEASE.md §1+§2 0.1.6。 | ✅ 不需要重编（BUILD_VER 71 已含） |
| 69（不+1） | 2026-12-28 07:48 | 弯坡渲染三问题：①`RoadModelCapture` 普通方块模型保留 `solid/cutout/cutoutMipped` 地形 RenderType，使路面进入 `gbuffers_terrain`，恢复 Helian 雨湿/积水反射并避开 Iris 实体渲染的受伤红色 uniform/overlay；②`RoadSurfaceRenderer` 顶点 stride 9→10，弃用每 16 块模板段单点光照，改为逐顶点采样方块光与天光（统一 `putVertex` 兼容地形/实体格式），GPU 与 CPU 回退共用；③`RoadClientLevelMixin` 增加 `RoadSurfaceRenderer.lightChanged(pos)`，方块变化后对 16 格内路段做光照失效重建。`gradlew --init-script ... build --offline` 通过；`RoadMeshTest` 通过、`RoadDraftHitTest` PASS 255 checks；`PlacementDryRun` 的“水平插值接触点0.25”断言在基线类上也失败（既有失败）。产物 `build/libs/HRoadSIGN-0.1.5-1.20.1forge.jar`（16,477,241 B，SHA-256 `4826112CE4271C48DA31252F6940A155421B5C6440374FFF891DE9D449DA30F2`）；已备份并替换 HZYMTR 客户端 mods、桌面与工程 build/libs，待在运行中的主游戏重启后目视复核夜/雨/视锥场景。 | 必须重编并替换 jar |
| 71 | 2026-12-28 07:35 | 四地小牌、手动长名兜底、字体置顶与编辑入口、两图库新增 15+18 项、牌面做旧和光影法线反射；日港背面、美国深杆、长名、字体选取已在 RoadPlateLab 实测。地区样字外用系统补字。位置与槽位种子对称碰撞已修，128 组独立断言通过。RoadDenseBenchPlate 隔离副本 854×480 视距8、1088 方块，开关再开涂层：无光影 72.65/62.42/62.64 FPS，Helian 9.53/16.30/8.16 FPS；此前光影 44.06/39.89/46.63 FPS，外部负载波动，性能不判通过。JFR 在副本 run，日志 build/plate-preload-{off,on}.log。种子修复及编辑器草稿改动未参与该组压测。 | 已构建；不部署主实例或桌面 |
| 69（不+1） | 2026-12-28 06:06 | ①方向指向标再加大：框选主方向箭头 6.5 格长、9px 宽且加发光描边，右侧方向 3.8 格长、6px 宽；普通箭头默认 4.2 格/5px。②MTR 轨道节点冲突 30 秒高亮：`RoadNet` 协议 5→6 新增 S2C `HighlightMsg`（ID8，维度+节点列表）；`RoadPlacer.change` 不再遇到第一个轨道节点就抛错，而是收集范围内全部命中的 `RoadRail.node` 或 `mtr:*node*` 节点后再失败并调用 `RoadNet.highlightRailNodes` 通知操作者；`RoadNetClient` 转入 `RoadClient` 记录 30 秒，`RoadOverlay` 在 GUI 层按实时相机投影绘制脉冲红/橙发光方块框、光柱和带剩余秒数的“MTR 轨道节点”标签（相邻标签自动错位）。③护栏阴影修复：`DecorRenderer` shadow pass 的 AABB 盒原来用模型贴图 0..1 采样，`langan3` 约67%透明、`langan`/`langan10` 也含透明，alpha test 把阴影裁碎；现护栏/隔离栏/高速隔离带 `guardrail_*`/`divider_barrier_*`/`highway_median` 在 shadow pass 直接用真实模型投出轮廓并跳过发光叠加，其余用 AABB 盒的小件改用全不透明 `langan2.png` 阴影贴图。隔离实例实测：范围放置 `mtr:rail` 与 `mtr:boat_node` 后执行 `/lupai road preview ... 3 0 0 0 0`，聊天回执“道路范围内有轨道节点：1099, -59, 1104 等共 2 个，已高亮 30 秒…”，截图确认两个节点橙红发光框、光柱与倒计时标签正常显示；截图中相邻标签重叠的问题已随后加屏幕矩形避让，最终包未再次截图复核。产物 `build/libs/HRoadSIGN-0.1.5-1.20.1forge.jar`（16,476,400 B，SHA-256 `78771397b080998391a6d62b57b1c2753b0a16e204ca35a99eb53f35ebc1af42`）；未部署主版本/桌面。 | 必须重编并替换 jar（用户未要求不动主版本） |
| 69（不+1） | 2026-12-28 04:58 | ①光影下道路预览选框延迟：`RoadOverlay` 不再缓存相机位置/旋转并用 shadow 投影；`RoadOverlay.camera` 跳过 `shadowPassNow()`，仅缓存主画面投影；`RenderGuiEvent.Post` 每帧实时取 `Camera` 位置/xRot/yRot 重建视图矩阵后绘制；`TrafficLightRenderer.shadowPassNow()` 改 public。②修路范围替换不全/边界残留/缺面：`RoadSurfaces.singleCells()` 在服务端且 `replace==ALL` 时，对每个模板格经曲线变形后的 8 顶点凸六面体做 SAT，收集与变形体积有正重叠的全部 BlockPos 进 section.air（贴边邻格不算，放置点 shapes 保留）；`RoadPlacer.affected()` 因此覆盖完整模板体，范围内旧方块与空气全部替换/清空，消除因残留导致的曲面剔面缺面。③方向指向标放大：`RoadOverlay.Pen.arrow` 支持自定义长度/线宽并加发光描边；框选主方向箭头 4.0 格长、6px 宽，右侧方向 2.4 格长、4px 宽，普通箭头默认 2.8 格/3.4px。验证：隔离实例 `/lupai road preview/apply` 实测 5×3×5 模板路段写入 140 格，应用后范围内 `replace dirt` 无方块（0 残留）、`replace stone` 45 个符合预期；`gradlew build` 通过。光影选框同步逻辑未单独实机目视复核。产物 `build/libs/HRoadSIGN-0.1.5-1.20.1forge.jar`（16,470,198 B，SHA-256 `09d0a33dafb34666b2bdb173b70320c3dcfb8413289e6d1f689ac8a473da29ea`）；未部署主版本/桌面。 | 必须重编并替换 jar（用户未要求不动主版本） |
| 69（不+1） | 2026-12-28 04:38 | 铜字远近显示修复：①新增 `CopperTextRenderTypes`，铜字近景/粗模改用线性过滤+mipmap 的专用 cutout，并加 polygon offset 防止字面与墙共面深度冲突；`CopperTextTextures` 动态贴图改 `MipDynamicTexture`，每次上传后重设线性过滤并 `glGenerateMipmap`。②`CopperTextRenderer` 只画相机侧一面（去掉双面/按厚度多层叠加与半透明发光叠层，夜间发光直接满亮度；阴影 pass 保持原版 RenderType），消除重影与稍远 z-fight；从视距外开始交 LOD。③`OctaLod.copper`/新增 `beginCopper` 与近景共用 -0.5+0.035 平面位置和完整朝向（支持顶/底与 ROT），`DecorLodIndex` 记录铜字 ROT。④`NearLodTracker` 改为帧级交接（保留上一帧余量、忽略 shadow pass），`DecorLodRenderer`/`SignLodRenderer` 删除“BE 还在就跳过 LOD”的兜底，只按近景真实绘制状态交接。隔离测试实例实拍 5m/30m 近景单层正常、无重影；远端与其余档位未继续实测（用户要求停止测试）。构建 `build/libs/HRoadSIGN-0.1.5-1.20.1forge.jar`（16,467,537 B，SHA-256 `435a974111db1bf6c0df42e18eb0ca717416dd34338babef9bf7e64d675b4be7`）；未部署主版本/桌面。 | 必须重编并替换 jar（用户未要求不动主版本） |
| 69（不+1） | 2026-12-27 07:31 | MTR 按累计段终点、真实轨迹、灯向/挂位、入口估算、车头偏移和制动距离限速；不再覆盖车门、回拉位置、抢占或超时闯灯。旧 precise_stop=false 仅保留原生逻辑。隔离 RoadSignalLab 的 MTR 模拟 15 项断言通过（闭塞输入受控，非运营线路）。道路三键沿已加载区块选点，40/60/50 格验证通过。5 套护栏和 3 套杆材质同步底图、法线、PBR，修正信号杆 UV。构建 15,759,263 B，SHA256 8a9b05615e380a4278bed515701c168a30fa570411d4941a0e081b04c71642d6。Helian 弯坡基线和双加速组合各 16 机位未复现整路发红，未改路面绘制。 | 需要重编，未部署主实例或桌面 |
| 69（不+1） | 2026-12-27 06:48 | AGENTS 新模型方块约定补强视距真空规则：新 OBJ/自定义方块的 `getViewDistance()` 必须动态取 `Math.max(512.0, SignRenderer.viewDistanceBlocks() * 2.0)`，禁止硬编码固定值（反例 `CityLampRenderer` 写死 256，视距 17/`from=272` 时 7 款城市路灯在 256–272 格出现 16 格真空，且 `DecorLodRenderer` 因 BE 仍在跳过 LOD）；新增「视距真空专项验收」：至少 `renderDistance=17` 并再换一档，拉远逐段检查近景→LOD 连续，改渲染器必须全量排查同类。仅文档改动，无需重编。 |
| 69（不+1） | 2026-12-27 05:17 | 模型显示真空带：全渲染器视距核对仅 CityLampRenderer 仍硬编码 return 256，违反规则；实测视距 renderDistance=17(from=272) 时7款城市路灯整类在256–272格出现16格无近景且 DecorLodRenderer 因 BE仍在跳过LOD的真空带。现改为与其它渲染器同口径 max(512, SignRenderer.viewDistanceBlocks()*2)，NearLodTracker/LOD 承接。产物 `build/libs/HRoadSIGN-0.1.5-1.20.1forge.jar`（15,578,430 B，SHA-256 `86fd0e66ea018298ddd10d906a092c9716e2f510d011ceeb380cadc4c7fee3c7`）；仅重启测试实例端口62302，未改主版本/桌面。 | 必须重编并替换 jar（未要求不动主版本） |
| 69（不+1） | 2026-12-27 04:44 | 路灯工具界面统一网格：右栏统一左x=rx/右=rx+rw；路灯选择与翻页按钮同一行右对齐、名称居中；方向标签一行+四按钮下一行四等分铺满；间隔/个数输入右对齐、标签基线+6、总长右对齐显示；清理按钮铺满；广告标签一行+三按钮下一行（选择广告图片/恢复默认/不显示广告牌同排右对齐）；撤销按钮全宽；底部“保存选项并退出/立刻开始摆放”两等分铺满；panelH min 360→420，所有行标签与控件基线统一。测试实例端口61144，未改主版本。产物 `build/libs/HRoadSIGN-0.1.5-1.20.1forge.jar`（15,578,330 B，SHA-256 `7f932df5e4a20feca7207920dc3e772f5b9679b0fa2e3af97dee78cb82fdb885`）。 | 必须重编并替换 jar（未要求不动主版本/桌面） |
| 69（不+1） | 2026-12-27 04:36 | 路灯批量摆放撤销：LampPlacerScreen 新增“撤销上次批量摆放（恢复覆盖）”按钮；LampPlacerNet 协议3新增 UndoLast，服务端 LAST_BATCH 按玩家记录该批 originals（LinkedHashMap<BlockPos,SavedBlock(BlockState,BlockEntity NBT)>），clearBoundingBox/路灯放置前 record 原始状态，包含 clearBox 清掉的非灯方块及 BlockEntity NBT；撤销恢复原方块/方块实体并移除本批路灯及其 lamp_light（邻灯共用保留），跨维度/未加载/无权限有提示。测试实例重启端口55260；未改主版本；最新 jar 已复制到桌面 `E:\Desktop\HRoadSIGN-0.1.5-1.20.1forge.jar`（15,578,358 B，SHA-256 `260160e0e965a5663285b0ea47607b75daca0b5695eee29662d0bbd3df91ff4d`）。 | 必须重编并替换 jar（未要求不动主版本） |
| 69（不+1） | 2026-12-27 03:17 | 路灯一批：①CityLampSpec.lightOffsets 改为沿灯头指向的前向扩散光锥：单臂灯从灯头投影沿指向放到 +12 格并远距横向扩散（含中心/两侧，共11点）；玉兰四向灯头各向前 3/6/9/12 格（16点），范围大幅扩大，仍为 y=0 地面空气位放 lamp_light（亮度15）。②LampPlacerScreen：选择广告图片/恢复默认/不显示广告牌同排（广告按钮按剩余宽度，恢复默认70、隐藏112右对齐）；摆放间隔下方新增“摆放路灯个数”输入(1–32)，右侧实时显示总长=(N-1)×间隔+1格；间隔行悬停说明：输入n=含一侧端点=真实空隙+1，间隔8→空隙7，N盏含两端总长公式；预览鼠标旋转幅度 yaw±0.88rad/pitch±0.38rad（原±0.42/±0.16），提示改“旋转预览”。③LampPlacerNet 协议1→2，PlaceRow 增加 count，服务端循环按 count 限制实际摆放数量；Saved/remember 同步 count。构建成功，产物 `build/libs/HRoadSIGN-0.1.5-1.20.1forge.jar`（15,573,032 B，SHA-256 `d4ffba33a3924374c40b23c424dfa549a37b7ff5e5ae6825871895b06229f27e`）；仅重启测试实例端口55041，未改主版本。 | 必须重编并替换 jar（用户未要求时不动主版本） |
| 69（不+1） | 2026-12-27 01:56 | 铜字编辑器文字方向按钮移至颜色/粗细同一行粗细＋0.5右侧，x=x+404、宽度=right-(x+404) 正好顶到右边，与字体下拉、完成按钮右边缘对齐；恢复 panelH=196 与滑杆位置。最新 jar 含 RoadDeckCover 道路接缝修复；已按要求复制到桌面 `E:\Desktop\HRoadSIGN-0.1.5-1.20.1forge.jar`（15,571,038 B，SHA-256 `45956397aaabe3edfa837756fbc088f72287386977bb4ef146ce668dc207ba72`）。仅重启测试实例，未改主版本。 | 必须重编并替换 jar（不动主版本除非用户要求） |
| 69（不+1） | 2026-12-27 01:46 | 铜字竖排高光与横排差异修复：surface/prepareLiveData 的浮雕模糊半径 r、深度及条带高光坐标原按整张纹理高度 h 计算，竖排纹理高导致 r/深度放大、条带频率变低；改为 glyphPixelHeight(layout,cfg) 按单字像素高度计算（竖排 refPx/patternPx=glyphPx*1.06，横排保持 h 参照），TEX_VERSION v12→v13 强制重建缓存。构建成功，产物 `build/libs/HRoadSIGN-0.1.5-1.20.1forge.jar`（15,571,042 B，SHA-256 `7356bafa547f357bc76f1c1efe81f2d37798b8b27448641e1a3ca7fe8213af10`）；仅重启测试实例端口54051，未再改主版本。 | 必须重编并替换 jar（用户未要求时不动主版本） |
| 69（不+1） | 2026-12-27 01:13 | 铜字方块新增横竖排文字方向切换：CopperTextConfig 增加 vertical（默认false，9参旧构造兼容；hash/extra 末尾追加方向；fromExtra 旧数据缺省false）；CopperTextBlockEntity 增加 vertical、NBT CopperVertical、同步包/渲染包围盒竖排交换宽高；CopperTextNet PROTOCOL 2→3 与 Set 增 vertical；CopperTextEditScreen 增加“文字方向：横排/竖排”按钮并向上加大面板；CopperTextTextures layout 竖排按单字最大宽+字数×1.12高计算，TEX_VERSION→v12，renderMaskAt 竖排逐字纵排（每字保持512px高、自动限8192），LOD/相机/缩放随布局自适应。构建成功，产物 `build/libs/HRoadSIGN-0.1.5-1.20.1forge.jar`（15,570,826 B，SHA-256 `1042f63d0f5d97241faf940b6e33adcd6707499eca0a8450b10b8355da59335b`）；已同步安装主版本 `C:\minecraftje\.minecraft\versions\HZYMTR\mods`；测试实例端口60013（ANTE 1.2.2 dev-mojmap 与现代城市资源包保持启用）。 | 必须重编并替换 jar |
| 69（不+1） | 2026-12-27 00:53 | 测试实例 ANTE 改为真正 dev 可用版本：主版本 MTR-hANTE-1.2.2-universal.jar 用 mapping-io 将 srg_to_official_1.20.1.tsrg 转 Tiny2 → TinyRemapper 全量重映射 SRG→Mojmap → ASM 自定义 Remapper 额外替换混入类 Shadow 字段/方法及 invokedynamic 残留 SRG 名（最终 class 中 f_/m_ 残留 0）→ refmap 目标值改 Mojmap；部署 `run/mods/MTR-hANTE-1.2.2-dev-mojmap.jar`（23,386,323 B）。修复此前手工 named ANTE 打开 EyeCandy 配置报 Component.m_237115_ NoSuchMethodError 崩溃。测试实例端口57637启动成功，日志 Preparing forge-mtrsteamloco.mixins.json(55) 无 InvalidMixin/NoSuchMethodError，资源包现代城市正常加载。 | 测试实例工具链说明，不影响发布 jar |
| 69（不+1） | 2026-12-25 23:02 | **t28/t29：0.1.5 六格测试 + 发布包刷新到 0.1.5 + 文档/发布**。① 测试（t28，`docs/0.1.5-test-report.md`）：1.20.1-Forge dev 进世界 PASS（give 5 件、copper_text setblock ×3 渲染「铜字」、0 崩溃；⚠ LampPlacer 编辑器未验证）；1.19.2-Forge 到主菜单（加载成功 ERROR=0 FATAL=0，未进世界）；其余 4 格仅静态核验。② 发布前重编 3 格（t29，22:56–22:58）：`-VerifyOnly` 发现 `core/.../RoadSignBlock.java` 21:34:41 的最后改动晚于 1.20.1-Fabric / 1.21.1-Fabric / 1.21.1-NeoForge 的 jar → 三格重编（BUILD SUCCESSFUL 33s/33s/17s；新尺寸 15,518,798 / 15,521,178 / 15,505,767 B；新 md5 `2036e382…` / `7860a5c5…` / `165b8e69…`）。③ 发布包 `release/` 刷新为 0.1.5 六格（t29）：1.19.2-Forge 15,518,885 `759e5496…`；1.19.2-Fabric 15,722,634 `2d630fbe…`；1.20.1-Forge 15,567,236 `655beba1…`（21:55:43 最新；16:26 旧值作废）；1.20.1-Fabric 15,518,798 `2036e382…`；1.21.1-Fabric 15,521,178 `7860a5c5…`；1.21.1-NeoForge 15,505,767 `165b8e69…`；`SHA256SUMS.txt` 重算 6/6 自校验；`rebuild-and-pack.ps1 -SkipBuild -VerifyOnly` 五层判据全过、六格 `\|v69`；脚本与 RELEASE 文档改 0.1.5（已知降级 + 0.1.5 修复写进 release/RELEASE.md §1.3/§5）。未部署用户游戏。 | ✅ 不需要重编（BUILD_VER 69 不变） |
| 69（不+1） | 2026-12-25 16:05 | 关键根因：退出存档回标题崩溃（crash-15_58_37）为 Jade AssertionError Missing config translation: config.jade.plugin_lupai.road_original_block（RoadJadePlugin UID）。补 zh_cn/en_us 翻译键修复退出存档崩溃。保存优化：PNG改 ImageWriter compressionQuality=0.25快速编码（实测1600×1067约40ms，默认约187ms），保存后立即低优先级后台写盘（移除1150ms延迟）；成功保存后保留live贴图不执行清live（避免渲染线程重载/重烘）；JVM关闭钩子保留。PosterLibrary.rescan 改增量：FILE_STAMPS mtime+size，复用未变Entry宽高，只ImageIO解码新增/变化图片；内容无变化不自增revision/不清FULL_CACHE，避免退出同步requestMissing→byName触发全库解码卡顿。构建成功，产物 `build/libs/HRoadSIGN-0.1.5-1.20.1forge.jar`（15,564,844 B，SHA-256 `9eec1a3dd3e0a2cbcec9bc475410c9e359c03741acd433393a4f93d8c44a0712`）；测试实例端口59882，保持标题屏运行。 | 必须重编并替换 jar |
| 69（不+1） | 2026-12-25 15:58 | ①双竖杆位置再改为中心±牌宽/4（1/4、3/4处）。②退出右键道路标牌界面(RoadSignEditScreen)严重卡顿与保存丢失：根因牌面保存被延后1150ms，后台PNG编码延迟落到退出RoadSignEditScreen时，且快速退出进程会丢写盘；改为保存后立即低优先级后台快编码写盘：ImageWriter PNG compressionQuality=0.25（实测1600×1067约40ms、默认约187ms），JVM关闭钩子仍awaitTermination(15s)；成功保存继续保留live贴图避免渲染线程重载。③模板读取比例：loadTemplateFrom读取A行savedAspect，仅道路标牌roadSignMode可改比例，applyTemplateAspect按精确比例重设rectW/H（保证宽高比=模板），发送PosterNet.RoadSignSet、更新aspect并重置取景；龙门架/灯箱等不可改比例保持原比例并提示；同比例下元素归一化坐标与模板完全一致。构建成功，产物 `build/libs/HRoadSIGN-0.1.5-1.20.1forge.jar`（15,564,221 B，SHA-256 `bcc40a8b273462712a380d65594cd93a6532c1000e92b796fa546d6aa25a4a9a`）；测试实例端口57569（标题屏，保持运行未退出）。 | 必须重编并替换 jar |
| 69（不+1） | 2026-12-25 15:50 | ①双竖杆位置改为中心±牌宽/4（1/4、3/4处）。②保存牌面后完全退出仍严重卡顿：原在 finishPending 时清 live 贴图导致渲染线程重新解码新 PNG+重烘 VBO；改为成功保存后保留 live 贴图作当前显示（PENDING_LIVE_CLEAR.remove 不执行），失败仍回退清理，切世界由渲染器清理/下次编辑替换。③模板读取应用比例：loadTemplateFrom 读取 A 行 savedAspect，仅道路标牌（可改比例）调用 applyTemplateAspect：按精确目标比例重设 rectW/rectH（0.5..8、maxW8/maxH8内保证 w/h===target）、发送 RoadSignRectSet? 实际 PosterNet.RoadSignSet、更新 aspect、重置相机取景并在当前屏幕 init；同一比例下模板元素归一化坐标完全对应模板原位；龙门架/灯箱等不可改比例保留原比例并在 templateMsg 标明。构建成功，产物 `build/libs/HRoadSIGN-0.1.5-1.20.1forge.jar`（15,563,642 B，SHA-256 `580da01ff8a64fed9535441c9440c0d6d952639300d42403bd64f0bc264d8f54`）；测试实例端口64605，ANTE named 与资源包仍正常加载。 | 必须重编并替换 jar |
| 69（不+1） | 2026-12-25 15:37 | ①道路标牌矩形尺寸纠正：MAX_WIDTH=8、MAX_HEIGHT=8（高不再卡4格），高≥4的牌位中心仍抬1格。②宽≥3的矩形牌双竖杆：RoadSignRenderer 按最宽矩形槽 p.w/6 取两根杆（1/3、2/3 均分），BASE/SHAFT/CAP/CLAMP 按两杆渲染，RAIL 加宽覆盖双杆；RoadSignBars 对矩形后横支撑按实际牌宽(-w/2+0.08..+)展开。③退出游戏丢牌面：SAVE_WRITER 延迟1150ms+daemon 导致快速退出JVM杀掉后台写盘；加 JVM shutdown hook 关闭线程池并 awaitTermination(15s) 等所有排队写盘完成。④测试实例加 ANTE：生产 1.2.2 universal 在 mcstudio dev runClient 因 SRG refmap @Shadow PackMixin 崩，改用 ANTE 源码 named classes+无refmap mixin配置 组装 `run/mods/forge-1.2.0+1.20.1-dev-named.jar`（1.2.0，跳过重复 mtr.data HanteBogieMixin 避免 module split，MANIFEST MixinConfigs:mtrsteamloco.mixins.json），已验证全部 mixin 成功。⑤资源包：E:\Downloads\§9§l现代城市系列追加包§7-v2.0.zip 复制为 `run/resourcepacks/现代城市系列追加包-v2.0.zip` 并 options resourcePacks 置顶；验证日志 Reloading ResourceManager 含该包、无 Caught error loading resourcepacks。资源包与 HZY Road Signs/MTR 无同名命名空间资源（仅 pack.mcmeta）；与 ANTE 共享 mtrsteamloco 命名空间（资源包654条 assets/mtrsteamloco：653 models+eyecandies/mcav2.json，ANTE 290条）但无相同文件路径。最新构建 `build/libs/HRoadSIGN-0.1.5-1.20.1forge.jar`（15,562,835 B，SHA-256 `535d1cf6ed41d0d1f04b0efb6e8ce3e4a0b6ba50224de46772d8e8f69f552d7c`）；测试实例端口50763。 | 必须重编并替换 jar |
| 69（不+1） | 2026-12-25 15:08 | 道路标牌矩形尺寸：RoadSignLayout.MAX_WIDTH 4.0→8.0（高仍0.5..4.0）；牌面高度≥4格时牌位中心在原基准上抬1格（上槽2.9375→3.9375，下槽基准1.75→2.75，再按离地与上下避让计算并抬升杆顶）。RoadSignEditScreen 宽高范围提示随常量自动更新。构建成功，产物 `build/libs/HRoadSIGN-0.1.5-1.20.1forge.jar`（15,561,938 B，SHA-256 `1f74527b5d59afc48b39905bc457738176f7302f28e502dc9955da099f46097c`）；测试实例已启动（端口58983）。 | 必须重编并替换 jar |
| 69（不+1） | 2026-12-25 14:52 | ①道路标牌提早消失：RoadSignRenderer 补 getViewDistance()=max(512, SignRenderer.viewDistanceBlocks()*2)，不再受默认64格块实体距离限制。②70-120最低限速字体：limit 系列原用 bahnschrift 错，改为工程交通B型字体 jtbz.ttf；按 SignDataProvider 的路牌B型数字规则加粗（填色+圆角描边，描边宽≈字高×0.028），重新生成 limit_min_70..120 并同步 gantry_icons；daobiao 系列保持 daobiao-unicode.otf。③图标库等子界面返回重播/丢镜头：GantrySignEditorScreen 加 childScreenOpen，打开 FontPick/IconPicker/TemplateName/TemplateBrowser 时子界面往返不清 live、不调用 CameraRig.leave，返回 init 只刷新界面不重播动画，相机保持原位；正常退出仍清理并 leave。④道路标牌背面横支撑杆贴合：ylupai2_bars 实测正面 z=0.059375，牌背 PLATE_BACK_LOCAL_Z=0.0965，RoadSignBars 对正半侧顶点前移 0.037125，负半侧保持扣杆。构建成功，产物 `build/libs/HRoadSIGN-0.1.5-1.20.1forge.jar`（15,561,878 B，SHA-256 `a912038993c7fd1e088a7bcf2ada012c1eb7f5f3405d10da4c236f70bc3a2144`）；测试实例已启动（端口60692）。 | 必须重编并替换 jar |
| 69（不+1） | 2026-12-25 14:45 | 铜字冷启动/清晰度/字数/阴影一批：①CopperTextConfig.MAX_TEXT 8→32。②CopperTextTextures 冷启动异步：首次配置立即返回占位铜色贴图，后台低优先级线程生成 mask/法线/LabPBR PNG/预计算 Live 数组，完成后回主线程仅 uploadDynamic 注册；PENDING 按 hash+shader 模式区分；ensurePack 不再首次循环写 384 个 dummy PNG，仅按需生成；applyView 在生成中不触发主线程 rebuildLive。③布局由总宽高统一缩放改为每字固定 512px 高、按字数横向延展（上限8192px，超长才缩小），解决单字约2048px高而多字被压扁导致清晰度不一致；TEX_VERSION 升 v11。④高光更新节流 12ms→33ms、视角阈值 .12°→.22°，减少 2K 纹理整图上传/合成频率。⑤铜字阴影 shadowSheet 背面 UV 改为与正面同序（不镜像），修复太阳从背面照时影子文字左右颠倒。⑥新增 ClientWarmup：进世界后低优先级后台预热 SignDataProvider/GantryIconLibrary/SignFlagLibrary。完整构建成功，产物 `build/libs/HRoadSIGN-0.1.5-1.20.1forge.jar`（15,546,518 B，SHA-256 `089398f160bcc53fdc9a3852842d32a68fcbc8cccb154d304303698b439dd95f`）；测试实例已启动（端口50884）。 | 必须重编并替换 jar |
| 69（不+1） | 2026-12-25 11:46 | 退出保存仍掉帧：后台 PNG 编码立即与1秒退出动画争抢CPU。SAVE_WRITER 改为 ScheduledExecutorService 低优先级线程(MIN_PRIORITY+1)，写盘在 backToGantry() 后延迟1150ms再开始，动画期间不编码大图；其余退出动画、live覆盖、后台上传不变。构建成功，产物 `build/libs/HRoadSIGN-0.1.5-1.20.1forge.jar`（15,534,511 B，SHA-256 `280aa82d402d6146ee41c6055f5f39e0e26f84e965be1d6e679f78fb55898ac4`）；测试实例已启动（端口52428）。 | 必须重编并替换 jar |
| 69（不+1） | 2026-12-25 11:35 | ①从图标库返回重播镜头动画：GantrySignEditorScreen.init 不再无条件重置 lastCamW/H，仅 !cameraEntered 首次进入才重置，子界面返回同窗口尺寸不触发 retarget。②保存退出掉帧：save() 复用编辑时已生成的 lastPreviewImage（不再主线程 renderImage 1600 Java2D），PNG 写盘原已后台，ClientSync.uploadAll 读整图分块发送也移到 SAVE_WRITER 后台线程，主线程完成后只 finishPending+清 live。完整构建成功，产物 `build/libs/HRoadSIGN-0.1.5-1.20.1forge.jar`（15,534,385 B，SHA-256 `9759e9dc946f294ec9efc4930ff74ed1e5b9583a56f740eb9fd78cc7b88d14a4`）；测试实例已启动（端口61574）。 | 必须重编并替换 jar |
| 69（不+1） | 2026-12-25 11:15 | 退出牌面编辑器短暂变违法抓拍牌修复：根因 removed() 立即清 livePoster，新牌面仍 pending/后台写盘中 posterTex 返回 null，GantryRenderer 回退成 CAPTURE(violation_capture)。现保存中保留 live 覆盖（PENDING_LIVE_CLEAR 在 finishPending/dropPending 后清理），并给龙门架缺图改中性蓝底 pendingPosterFallback()，不再回退抓拍牌。AGENTS 新增“牌面编辑器接入强制规范”：新标牌必须世界镜头 helper + livePoster，按真实几何/比例分别求相机，退出保存期间保留 live 到写入完成，动画1s同步异步保存。完整构建成功，产物 `build/libs/HRoadSIGN-0.1.5-1.20.1forge.jar`（15,533,236 B，SHA-256 `e4b3285ed49be715ed969e8966238977e329ab4372ef0f90d76a9cdc4d5ae0df`）；测试实例已启动（端口52602）。 | 必须重编并替换 jar |
| 69（不+1） | 2026-12-25 11:04 | 四类标牌预览镜头统一由子代理 helper 精确计算并完成整合：①RoadSignRenderer.computeForEditor + RoadSignPreviewCamera（道路标牌真实牌面中心/朝向/槽位尺寸，四象限投影自测9208例误差0.25px内）；②GantryPreviewCamera.computeForEditor（槽位中心/PLATE_W/H/ARM_Y/牌面正面 z=0.20+POSTER_Z_SHIFT/朝向，10240组误差≤0.13px；修 livePoster 24槽+维度key+尺寸重建+延迟释放）；③LampPreviewCamera.computeForEditor（CityLampSpec.Panel 几何、朝向、正反面，自测1800例≤0.25px；CityLampRenderer livePoster 尺寸重建/隐藏广告预览）；④CustomSignPreviewCamera + SignRenderer livePoster（BIG/POSTER/POSTER2左右/SMALL，768例误差≤3e-6px）。GantrySignEditorScreen 已接入 previewKind 1/2/3/4 全部 computeForEditor 与 livePoster 清理；signSide 不再压成0/1（保留0..23龙门架槽），自定义路牌识别 SignBlock→previewKind4；进入动画/退出相机接力/异步保存沿用 exit-anim-lag 修复。统一构建成功，产物 `build/libs/HRoadSIGN-0.1.5-1.20.1forge.jar`（15,532,640 B，SHA-256 `cd5627b9ba947810782aa3f19971022c1675ee3f91fb1c11d0b0da67fa1da885`）；测试实例已启动（端口51680）。 | 必须重编并替换 jar |
| 69（不+1） | 2026-12-25 09:06 | 退出/动画修复（exit-anim-lag 子代理完成）：CameraRig.enter 在 active 且 curPos 存在时从当前预览机位接力，不再因 leaving 跳回玩家眼位；新增 retarget(...,durationMs) 重载；GantrySignEditorScreen 首次相机进入统一 1 秒并与窗口滑入同一 openTimeNs 起点、resize 保持420ms；save() 改为主线程 renderImage+轻量 registerPending、后台单线程写 PNG/sidecar 后 finishPending+uploadAll，不再主线程全库 rescan；PosterLibrary 增加 pending/finish/dropPending 局部登记。镜头对准子代理 cam-road-sign/cam-gantry/cam-lamp/cam-custom-sign/cam-custom-sign-2 均因 PI_AI_ERROR/TRANSPORT 中断，仅留下部分未集成的 helper/修改（RoadSignPreviewCamera.java、GantryPreviewCamera.java 等），镜头对齐仍未完成。完整构建成功，产物 `build/libs/HRoadSIGN-0.1.5-1.20.1forge.jar`（15,511,273 B，SHA-256 `aa888502cf57a78563e738ae2a980f85e00fa812cd531c60b7c3bfbb8b6a9a10`）；测试实例已启动（端口51559）。 | 必须重编并替换 jar |
| 69（不+1） | 2026-12-25 08:42 | 编辑器进入动画修正：只让右侧悬浮圆角窗口与控件从屏幕右侧外完全滑入（偏移=rw+60，不再从中间突然出现）；动画时长1s并等宽缓动，与 CameraRig ENTER_MS=1000ms 同步（相机 enter 时记录 openTimeNs）；世界预览与编辑选框不随窗口平移；CameraRig PREVIEW_FOV 确认80。镜头对准与退出动画/卡顿已分别派给5个子代理：cam-road-sign、cam-gantry、cam-lamp、cam-custom-sign、exit-anim-lag（主代理不再自行改镜头数学）。构建成功，产物 `build/libs/HRoadSIGN-0.1.5-1.20.1forge.jar`（15,490,084 B，SHA-256 `a7f1a55808f3faddd4cc21bca4320ab2be6751bfcba79550b33a3e0cab8af2e8`）；测试实例已启动（端口62405）。 | 必须重编并替换 jar |
| 69（不+1） | 2026-12-25 08:31 | 相机对齐最终修正：右向量改回 `cross(worldUp,forward)`、上向量 `cross(forward,right)`（此前两者符号均反，导致牌面偏移/错位）；道路标牌底座（含下方四块加强板）随竖杆同步 XZ 缩放 1.20 外扩；新增 `ylupai2_n.png`、`ylupai2_s.png`（2048，金属法线与 LabPBR 金属贴图）给竖杆/底座/杆帽使用。完整构建成功，产物 `build/libs/HRoadSIGN-0.1.5-1.20.1forge.jar`（15,490,055 B，SHA-256 `97d5e4f3f2bb154b590480621e59989051c1fba1df0098db1f17d628ab38003a`）；测试实例已启动（端口62014）。 | 必须重编并替换 jar |
| 69（不+1） | 2026-12-25 08:21 | ①牌面编辑器镜头实时预览扩展到三类：道路标牌（按槽位 p.w/p.h 与中心）、灯箱（按 CityLampSpec.Panel 尺寸与位置）、龙门架（按槽位 i/臂长/尺寸 PLATE_W/H、ARM_Y、POSTER_Z_SHIFT 与旋转）；修正相机 right/up 基向量符号（right=cross(forward,up)），使牌面显示与编辑选框对齐；`GantryGenerate` 不再适用。②新增 GantryRenderer/CityLampRenderer 的 LIVE 稳定动态贴图覆盖，GantryVbo 签名接入 live loc，龙门架编辑传真实槽位 slot；三类编辑保存/退出时清理覆盖并 CameraRig.leave（CamerRig ENTER_MS 放慢到1000ms）。③右侧属性区改为贴右上方悬浮圆角窗口（rx=width-rw-16, ry=44, 不居中、不挡左侧牌面），飞入动画 1s 缓动从右侧180px滑入。④此前已含灯杆路名牌槽位随包提交、RoadDeckCover 合并、圆角矩形/图标颜色等。完整构建成功，产物 `build/libs/HRoadSIGN-0.1.5-1.20.1forge.jar`（15,175,597 B，SHA-256 `75eb765ef23b17d59702b6666ba67801f32dae4da43e67769a7d1169c25b585f`）；测试实例已启动（端口57978）。 | 必须重编并替换 jar |
| 69（不+1） | 2026-12-25 08:06 | ①圆角矩形描边同样按距自身外沿一个边框厚度内收（inset=1.5×bw2，尺寸减3×bw2）；颜色按牌面边框同一明暗对比规则依据圆角矩形自身填充色选黑/白；新建默认边框厚度取当前牌面边框，单独可调（缺省-1跟随牌面）。②路牌编辑器 `roadSignMode` 改为真实世界相机实时预览：CameraRig 按牌面宽高计算取景距离并把目标落在原预览矩形（px/py/pw/ph 不变），透明左侧+右侧控制面板；`RoadSignRenderer` 新增按方块+槽位的 LIVE 实时贴图覆盖，拖动/编辑时直接更新世界路牌；打开时 CameraRig 缓动 + 界面320ms右侧滑入飞入动画；退出清除实时覆盖并 CameraRig.leave，RoadSignEditScreen.onClose 也 leave 防相机锁。③灯杆手动路名牌保存后消失：根因槽位尚未随 SaveAll 提交时服务端 SetRoadName 先 sync 把客户端槽位覆盖回旧值；ArmNet.SetRoadName 增加 slot 字段，保存路名时一并写服务端槽位（必要时扩臂长）再 sync；ArmEditScreen 传当前槽位给 RoadNameEditScreen。④合并另一会话留在 `RoadCurveWalk21` 副本的道路修补 `RoadDeckCover.java` 并在 `RoadSurfaces.singleCells` 调用，修弯坡单格路面格位覆盖/对齐（RoadFeatureProbe 为测试探针未合并）。完整构建成功，产物 `build/libs/HRoadSIGN-0.1.5-1.20.1forge.jar`（15,172,319 B，SHA-256 `757886d7c255a83d19b8c71a1bc3fa59fc38fa2972a9ac4c658d1a49ba5abde1`）；测试实例已启动（端口58742）。 | 必须重编并替换 jar |
| 69（不+1） | 2026-12-25 07:38 | ①牌面边框定位改为外沿距真实牌边恒等于当前边框厚度（`outer=bw`，描边中心 1.5bw），牌面边框与圆角矩形边框档位统一扩为 0/4/6/8/12/16/20/24/32/40/48px，上限 48；圆角矩形新建默认厚度等于当前牌面边框，之后可独立调节（旧记录缺省跟随牌面）。②圆角矩形描边颜色按与牌面边框同一套明暗对比规则、依据圆角矩形自身填充色选择黑/白（`lightColor`，自动色跟随牌面前景）。③修退出路牌编辑器相机锁：`RoadSignEditScreen.onClose` 与 `GantrySignEditorScreen.removed`（roadSign/lamp模式）主动 `CameraRig.leave()`。④编辑器牌面预览纹理改为按 `pw*guiScale` 物理像素渲染，随窗口缩放与游戏分辨率一致（不再是固定768/800px）。完整构建成功，产物 `build/libs/HRoadSIGN-0.1.5-1.20.1forge.jar`（15,163,445 B，SHA-256 `c2af854e479056a93f2eb11dbc0641910a4c3031b81baa4f35244094217e57a3`）；测试实例已启动（端口51311）。 | 必须重编并替换 jar |
| 69（不+1） | 2026-12-25 07:19 | ①编辑器基本图形新增第 5 种“圆角矩形”，圆角程度 7 档循环调节（`corner` 0.05–0.50），支持圆角贴合描边，颜色/圆头圆角线型与牌面现有边框一致，边框粗细独立 0/8/16/24/32px 档（`cornerBorder`，默认16）并可持久化 `R` 记录。②图标库：图标新增颜色字段 `iconColor`（原色/黑/白/橙/黄/绿/棕）并序列化；选择器只列去重后的基础图标（arr_b_* 不重复列出），底部单独颜色按钮循环选色；编辑器选中图标也可用“图标颜色”按钮换色；不可换色的彩色图标选任何颜色仍显示原图。③桌面两图标加入 gantry_icons（`desk_arrow_up_1` 宽上行导向箭头、`desk_arrow_up_2`），并为全部 45 个纯度≥95%的可换色单色基础图标生成 270 个六色变体（脚本 `tools/gen_icon_color_variants.py`）。④出口警示拆成“底部黄/顶部白”两个独立开关，可单独或同时显示，均为 1/4 高度+同款黑色圆角边框，`warnTop` 持久化到 L 行第6字段。GIF/视频播放尚未实现。完整构建成功，产物 `build/libs/HRoadSIGN-0.1.5-1.20.1forge.jar`（15,162,975 B，SHA-256 `7cb4044710c6dbed96e693ab29907817a3ad93bd65d9d2df5df92a9e9490161e`）；测试实例已重启加载（端口64668）。 | 必须重编并替换 jar |
| 69（不+1） | 2026-12-25 07:02 | ①道路标牌竖杆加粗20%：SHAFT/CAP/CLAMP/RAIL 同步横向/截面缩放 POLE_THICKNESS=1.20，牌面 PLATE_Z 0.086→0.096 留净间隙避免与扣环穿模。②弯坡道路区域替换：新增 RoadReplaceMode（ALL 全部空气+方块=旧行为 / BLOCKS_ONLY 仅替换方块 / NONE 完全不替换、仅叠加显示），持久化到 Segment、编解码与网络包协议4，RoadEditScreen/RoadSettingsScreen 增加切换按钮；RoadSurfaces 对 NONE 置空占位恢复世界方块、BLOCKS_ONLY 不收集空气格；RoadSurfaceRenderer NONE 跳过世界方块冲突检查直接叠加绘制；hitSegment 对非ALL按曲线几何判定。③动态文字刷新：路牌编辑器保存的动态文字不再是永久静态烘焙；`GantrySignEditorScreen` 增加侧车数据读取/预览随 SignContent.cacheTag 刷新，`renderRuntime` 按当前路网和方块朝向重画；`RoadSignRenderer` 按位置/槽位缓存并在 dataRev 变化时重建动态纹理。④最低限速图标补齐 70/80/90/100/110/120 两套（limit/Bahnschrift SemiBold 与 daobiao-unicode），生成脚本 `tools/gen_min_speed_icons.py`，已登记 sign_flag_icons 与 gantry_icons 的 index.txt，预览 `tools/_min_preview_new.png`。GIF/视频播放尚未实现。完整构建成功，产物 `build/libs/HRoadSIGN-0.1.5-1.20.1forge.jar`（14,182,028 B，SHA-256 `501bb2307d0e1fc32abc9d4c007e8885ef6199710f88ebaf7024a03a73fa69da`）；路网测试8/8通过，测试实例已启动（端口54931）。 | 必须重编并替换 jar |
| 69（不+1） | 2026-12-23 22:24 | 弯坡闪烁修复：①`RoadSurfaces.needsCurvedRefresh` 过滤无关状态变化（草随机刻等），仅空气↔非空气及门/拉杆 OPEN/POWERED 变化触发刷新；②`RoadSurfaceRenderer.invalidate()` 不再清空 PARTS，改为 `DIRTY` 集合局部标记（`invalidateAt(pos)`），dirty Part 同一帧 bake/上传后绘制，不再整条路缺批次闪烁；`RoadSurfaceBlock.onRemove` 改 `invalidateAt(pos)`；破坏后真实方块消失、曲面跳过该格（空洞为正常结果）。最终正式包 13,631,020 B，SHA-256 `887364D7F70D97304D4F34398EC43881E0173E7971C149E5A63DF9B60FDE3218`，已部署外部测试副本（旧包 .bak-20261223-2225），DSH 测试实例重启端口 49357。 | 必须重编并替换 jar |
| 69（不+1） | 2026-12-23 21:28 | 弯坡朝向/交互刷新修复：①确认 Embeddium `BlockRenderContext.pos()` 即世界坐标（origin 为局部偏移），恢复 mixin 用 `ctx.pos()`；②曲线渲染改为只同步门/活板门/栅栏门/拉杆/按钮的 OPEN/POWERED 世界属性，静态朝向/形状用模板状态，修复楼梯/栅栏被邻居更新改乱；③新增 `RoadClientLevelMixin` 注入 `ClientLevel.setBlocksDirty`（refmap `m_6550_`），门/拉杆/破坏状态变化触发曲线重建，右键门/拉杆视觉同步更新。隔离近景四向楼梯网格验证朝向一致；干净场景 lever/door/chest 交互通过，普通灰混凝土破坏 7053→7052。最终正式包 13,630,142 B，SHA-256 `6BFDDEAAC4C5F6BD4645684BBCAB061F42671EB479880CE7B0FDA5041F4AA9DF`，已部署外部测试副本（旧包 .bak-20261223-2125），DSH 测试实例重启端口 58593，4 mixin+Jade+Effortless 全加载。 | 必须重编并替换 jar |
| 69（不+1） | 2026-12-23 20:20 | 弯坡全真实方块承载+曲面渲染修正：所有普通模板承载格都写真实方块（保留真实方块语义），可交互方块只在格中心物化一次，避免复制；同格多方块按碰撞子格票数选主（格中心可交互状态优先）。`RoadSurfaces.Index` 保存每承载坐标主状态 `originals`；`RoadSurfaceRenderer` 绘制所有格曲线网格，只跳过世界方块为空气的已破坏格；新增 `EmbeddiumRoadRenderMixin`/`VanillaRoadRenderMixin`/`RoadBlockEntityRenderMixin` 屏蔽原版与 BER 渲染，手工 `lupai.refmap.json` 映射 `m_112267_`/`m_234355_`（已关 Mixin AP）；`road_surface` 用灰混凝土合法模型修复紫黑粒子。Jade 插件显示原始模板名+属性（验证 Stone Bricks/道路原方块）。干净世界验证：DENSE_REAL_TOTAL 33，交互 lever/door/chest 全通过，普通灰色混凝土破坏 7058→7057 只少 1；截图弯坡连续曲面有破洞无虚影；Helian+Jade+Effortless **508.16 FPS**（中位1.87/P95 2.90/P99 3.73/1%Low 224.90）。Effortless Building 3.11 已转 deobf 安装到两个 DSH 测试实例 run/mods/effortless-deobf.jar；正式包 13,627,018 B，SHA-256 `F191C34EA1335007B20E8E8296A461A19FEAABD61291A2D7E77C7AF84E93A4E0`，已部署外部测试副本（旧包 .bak-20261223-2018），DSH 测试实例重启加载成功（端口54165）。已知边界：同格第二块仅曲线外观无原生语义；特殊格扫到的非中心边角回退辅助 road_surface；MTR 实际列车停靠未活体验证；并行高度偏移/坡度上限令旧 PlacementDryRun/RoadCurveTest 断言仍失败。主版本 HZYMTR 未动。 | 必须重编并替换 jar |
| 69（不+1） | 2026-12-23 19:53 | 铜字最大字号从 8.0 提高到 16.0（`CopperTextConfig` clamp 与编辑器 `stepSize` 同步）；其余不变。完整构建通过，产物 `build/libs/HRoadSIGN-0.1.5-1.20.1forge.jar`（13,621,785 B，SHA-256 `1e675681bc7b3757ddb6c30eab0b4b39af08735080cca479ceadc3c102648c82`）；测试实例已重启加载（端口64641）。 | 必须重编并替换 jar |
| 69（不+1） | 2026-12-23 19:47 | ①铜字远距空档：CopperTextRenderer 未覆写 getViewDistance() 默认约64格，LOD 却从视距（如192）才开始导致中间无人绘制；现覆写为 `max(512, SignRenderer.viewDistanceBlocks()*2)`，由 NearLodTracker 交接；并在 AGENTS 强制规范新增“新增 OBJ/自定义方块必须覆写 getViewDistance() 覆盖到 LOD 起点并无缝交接”。②红铜色值从 0x9E4B32 调整为 0xA23A22（提高红色饱和度）。③铜字最大字号从 4.0 调到 8.0（CopperTextConfig clamp 与编辑器 stepSize 同步）。完整构建通过，产物 `build/libs/HRoadSIGN-0.1.5-1.20.1forge.jar`（13,621,780 B，SHA-256 `3316fdacbe31ac40e2ad45a593e2d72e79e1aff7b5786b77bf08d434b5e0c96b`）；测试实例已重启进入世界（端口61094）。 | 必须重编并替换 jar |
| 69（不+1） | 2026-12-23 19:42 | 修字号/粗细/字体错乱：槽位满128循环复用但 `ensure` 只按文件大小把旧配置 PNG 当可复用，导致新字体/字号加载旧图；现 TEX_VERSION v9，启动只保留当前版本槽映射，新配置分配到槽时删除旧 base/_n/_s 并清理被淘汰哈希的 NEAR/LIVE/LOD/COPIES；修开光影靠近错误阴影：CopperTextRenderer shadow pass 改单张零厚度16×8细分面片投射（避免大三角形阴影坐标畸变和前后多层自遮挡），双面同深度；LOD 铜字贴图分辨率从 MAX_LOD_H=28/宽192 提高到96/宽512，细笔画不再融合。完整构建通过，产物 `build/libs/HRoadSIGN-0.1.5-1.20.1forge.jar`（13,621,678 B，SHA-256 `ad17dceb47d9a42ff40e6090ed2e86e631212d13598b892c33ba2084f978d134`）；测试实例已重启进入世界（端口58420）。 | 必须重编并替换 jar |
| 69（不+1） | 2026-12-23 19:26 | 修滑杆参数乱：三个光照参数（reflection/highlightWidth/brightness）从 `CopperTextConfig.hash()`/keyHash 移出，只由前六项决定静态贴图槽，拖动滑杆不再不断分配/淘汰 128 个槽；`CopperTextTextures.updateView` 的 `last` 扩到 7 格并把光照参数变化检测放到视角阈值之前（镜头不动改滑杆也会立刻重算，修复此前提前 return/越界导致参数时机错乱）；brightness 只缩放底色、镜面反射改为独立白叠加，二者不再互相连带；highlightWidth 改为温和映射（默认1保持原观感，最大3约2.1倍宽），避免三条反光合并成大片白。完整构建通过，产物 `build/libs/HRoadSIGN-0.1.5-1.20.1forge.jar`（13,620,612 B，SHA-256 `453f07b8c1961519558bfad13dec12fdddb1989a1c56565bbcbe4f1bc279fabb`）；测试实例已重启进入世界（端口61670）。 | 必须重编并替换 jar |
| 69（不+1） | 2026-12-23 19:28 | 用户点名 Astra（copper-astra-final）彻底修复铜字光照：修正法线矩阵行列与朝向（`nm.transform(facing)`）、按贴面逐像素视线/镜面条带，古铜高光随相机平移在笔画间局部移动而不再整面同步亮暗；异步稀疏采样合成、移出每块每帧384次文件检查、取消全局节流、同配置同位置副本隔离动态贴图防抢写（12份LRU副本不单绑PBR）；保留 v7 `_s` G=255，旧版/固定转头变暗实拍与修复后双视角实拍见 run 日志与 `.mcstudio\frames\HZY Road Signs\2026-12-23T11-19-13-178Z.png`、`11-20-14-841Z.png`；子代理构建 13,618,394 B SHA `e6525803889f77380ab954e91f8ffead91eb160a9a842d9c1394d6f21fc24bd7`（端口56310）仅为其验证中间版。主代理接手新增可调参数：`CopperTextConfig` 在 glow 后追加 `reflection`（镜面反射度0–2）、`highlightWidth`（高光宽度0.25–3）、`brightness`（底色明暗0.5–1.5），默认/旧档均1；NBT、`extra()`哈希/序列化、网络协议2、`CopperTextEditScreen` 新增三个可拖动滑杆并即时预览发送，渲染 `compose` 接入三参数（三处峰值宽度除以 highlightWidth、sp乘reflection限1、底色乘brightness限255）。统一构建通过，产物 `build/libs/HRoadSIGN-0.1.5-1.20.1forge.jar`（13,620,495 B，SHA-256 `5383fd57eb4ec73891a9104c96cda5a3967f0c557607723c1a01331c57d5d7e4`）；测试实例已重启加载（端口59472）。未更新桌面/主版本。 | 必须重编并替换 jar |
| 69（不+1） | 2026-12-23 19:16 | 弯坡真实方块修复：①`RoadSurfaces.Index` 为每个碰撞采样世界坐标保存原始模板 BlockState（`originals`），新增 `originalState`；②新增可选 `RoadJadePlugin`（compileOnly `libs/jade-deobf-compile.jar`，priority 10000）显示原始方块名+属性，实测 Jade 显示 Stone Bricks，不再显示 Road Surface；补 `block.lupai.road_surface` 中英翻译；③`RoadCellEvents.onLevelTick` 按版本每 tick 最多迁移 64 格旧 `road_surface` 特殊格为真实方块（已破坏空气不复活）；④`RoadClient.roadHit` 增加不超过首命中距离的 0.05 格步进曲线射线，破损空洞仍可左键拆路段/右键编辑。外部测试副本旧 0.1.5 已备份并替换为最新正式包（SHA-256 `59FE4BC8A6B362C15C830F40C2501A395DC687296A7D0696EAABA11E0B9C0FFA`，13,614,707 B），主版本 HZYMTR 0.1.4 未动；外部副本移除重复 Jade 11.13.4，保留自带 Jade 11.13.2；DSH 测试实例重启加载最新类（端口52359）。`gradlew build` 成功；并行高度偏移/坡度上限导致 `PlacementDryRun` 等旧断言仍失败。 | 必须重编并替换 jar |
| 69（不+1） | 2026-12-23 18:55 | 铜字光影亮度问题：模组无共享视角光照 mixin；测试实例(iris=false)下动态高光此前只有边缘距离权重但用户仍报告整字变亮。发现大量 `_s.png` 金属度 G=255（铜字动态 `_s` 整张 G=255 高平滑度），光影会把整块当纯金属镜面使亮度随视角剧烈变化并压低 albedo 高光；先把铜字动态 `_s` 的 G 改为 0（非金属漫反射），TEX_VERSION v8 强制重建，并保留真实笔画内侧距离边缘权重（内部权重0、只边缘随视角）。未动其他方块材质。完整构建通过，产物 `build/libs/HRoadSIGN-0.1.5-1.20.1forge.jar`（13,607,017 B，SHA-256 `3160c5b8b6429f01ea4247a1d4f89f723d4daad7ab7037ed67819950d0c65b51`）；测试实例已重启进入世界（端口58824）。 | 必须重编并替换 jar |
| 69（不+1） | 2026-12-23 18:47 | 铜字整字变亮根因修正：上一版 bevel=1-fz 阈值仍被 blur+crown 内部非平面法线触发，几乎全字参与动态高光；现 buildLive 对 mask 做笔画内侧距离变换，生成真实边缘权重 `edge`（距边界 r*2.4 像素内 smoothstep，笔画内部权重严格为0），compose 只对边缘加权、内部每帧写回静态 base 像素，不再整体提亮/压暗；保留 v7 完整立体底图和连续高光，不改其他功能。子代理 copper-lighting-fix/-2/-3 均因上游网关 521 未执行，修复由主代理完成。完整构建通过，产物 `build/libs/HRoadSIGN-0.1.5-1.20.1forge.jar`（13,607,024 B，SHA-256 `8159cdafd2e9df64d807ca2d46b6030fd5c3579db2ec77313b244d6d8769e7ca`）；测试实例已重启进入世界（端口56565）。 | 必须重编并替换 jar |
| 69（不+1） | 2026-12-23 18:44 | 弯坡道路真实方块特性：采用“不可见 road_surface + 曲线 GPU 网格”和“特殊格真实方块”混合承载。`RoadSurfaces.isMaterialized` 判定 BlockEntity/EntityBlock、门/活板门/栅栏门/拉杆/按钮/床及 MTR 站台/门类；Index 增 `reals` 映射，`RoadPlacer` 写真实 BlockState 并纳入自有方块/撤销；`RoadSurfaceRenderer` 对已物化且世界方块非 road_surface 的格跳过曲线重复渲染；`road_surface` 硬度改 0.5 可空手逐格破坏，`onRemove` 客户端 invalidate；真实方块破坏由 `RoadCellEvents` 监听 BreakEvent 经 `RoadNet.broadcastInvalidate` 通知客户端重建。隔离验收：V3 模板 13×5×16/523 格，两段弯坡写入 33 个真实方块（chest 带 ChestBlockEntity、lever、oak_door）；交互验证 lever powered=true、door toggled、chest opened ChestMenu；逐格破坏 1 个 road_surface 数量只减 1（14283→14282）。含 Jade+真实方块场景两侧性能：Helian **454.13 FPS**（中位2.11/P99 3.96/1%Low 207.44），无光影 **1451.06 FPS**（0.589ms/P99 1.85/1%Low 422.16，当前多显示一条旧路）。Jade 11.13.4 已安装：开发测试实例 run/mods 用 ForgeGradle 生成的 `jade-deobf.jar`（生产 jar 在 dev 因 SRG m_84895_ 报错），外部正常 Forge 测试副本保留生产 `Jade-1.20.1-Forge-11.13.4.jar`；DSH 主测试实例 run/mods 已同步 jade-deobf.jar。完整构建成功，最终产物 13,606,432 B，SHA-256 `2915435EFB11A45BD98D4E6A03C9FCC6712EDA7336B182D651ACED2ACD8C5E37`。已知边界：模板不复制 BlockEntity NBT；真实方块原版平直渲染；MTR 停靠未活体验证；`PlacementDryRun` 仍因并行 RoadObjDeformer 高度偏移 0.125→1.125 未更新断言失败。主版本未动。 | 必须重编并替换 jar |
| 69（不+1） | 2026-12-23 18:42 | 在精确恢复的 v7 原始铜字渲染/贴图上做唯一修正：动态视角高光只作用于倒角边缘（bevel=1-fz，bevel<=.012 的平面内部不参与、不写入高光），避免笔画内部法线同为 (0,0,1) 时整片字同步亮暗；静态立体底图完整保留，其余 v7 逻辑与所有其他功能文件未动。完整构建通过，产物 `build/libs/HRoadSIGN-0.1.5-1.20.1forge.jar`（13,606,432 B，SHA-256 `2915435efb11a45bd98d4e6a03c9fcc6712eda7336b182d651aced2acd8c5e37`）；测试实例已重启（端口55329）。未更新桌面/主版本。 | 必须重编并替换 jar |
| 69（不+1） | 2026-12-23 18:35 | 按用户要求精确回退铜字光照：从子代理会话历史恢复 15:32 首版高质量“卡顿版”原始源码 `CopperTextRenderer.java`（128行）与 `CopperTextTextures.java`（560行，TEX_VERSION v7），覆盖当前两文件；恢复固定方向光、每帧/12ms连续主 albedo 高光合成、blur+crown 高度场、六向贴面与 NO_OVERLAY 修复；不做任何额外算法改动；其他功能文件未动。完整构建与路网8/8通过，产物 `build/libs/HRoadSIGN-0.1.5-1.20.1forge.jar`（13,603,078 B，SHA-256 `599f39d049aee773d215651159dd054fd2ec471eb96bb67b3a5cd706d7205386`）；测试实例已重启进入世界（端口64496）。未更新桌面/主版本。 | 必须重编并替换 jar |
| 69（不+1） | 2026-12-23 18:22 | 第四轮渲染与道路优化（隔离工程 RoadDenseBench）：①新增“新模型方块制作与渲染优化约定”（见上方强制章节）；②阴影盒临时数组复用、DecorLodRenderer 消除 `Direction.values()` 复制；③`SignRenderer` 按图像底层格式批量转 NativeImage + 同内容牌面共享已上传纹理（首次渲染预热长帧无光影 3.64s→604ms）；④`RoadCurve.frame` 复用单次弧长参数与曲率，微基准约 2.5 倍；曲线 973385 断言通过；⑤`RoadSurfaceRenderer` batch 接入静态 GPU VBO，按亮度重建，移除/清空/粗细分切换释放，支持大模板长弯坡（13×5×16 半填充 520 格、2 段弯坡、38 分块/可见 10、199,680 顶点/帧）：无光影 54.33→**1684.73 FPS**（P99 2.21ms），Helian 854×480 **411.19 FPS**（中位 2.23ms/P95 4.00/P99 5.20/1%Low 169.70），截图确认画面一致；早期 raw 坐标提交导致弯坡不可见已撤回。密集方块场景复测无光影 **320.76 FPS**（中位 3.00/P99 4.81）、Helian **58.62 FPS**（波动内未退步）。最终构建成功，产物 13,606,729 B，SHA-256 `A23DCDA8915C0E7F1DCC57F992B5E0F9A1113AE247D95E35F9F6730F09D2191D`；`PlacementDryRun` 因并行改动 `RoadObjDeformer.curve` 高度偏移 0.125→1.125 未同步断言而失败（非本轮改动），其余网格/命中回归通过。主版本未动。 | 必须重编并替换 jar |
| 69（不+1） | 2026-12-23 18:20 | 按用户要求撤回圆拱高度场尝试，铜字光照回退到旧版“边缘倒角 + 宽面微弧”高度场（blur + .19 crown），保留每帧连续宽高光合成、完整立体倒角底图、正确 NO_OVERLAY 和太阳方向修正；仅改 CopperTextTextures，不动其他功能；TEX_VERSION v13。完整构建通过，产物 `build/libs/HRoadSIGN-0.1.5-1.20.1forge.jar`（13,603,146 B，SHA-256 `d2d91821eea25dd3bca8dad4a99c67d2fed8cebec0613b1e364bbda18bc2313d`）；测试实例已重启加载（端口64915）。 | 必须重编并替换 jar |
| 69（不+1） | 2026-12-23 18:14 | 铜字立体高光根因修复：原法线高度场只让笔画边缘倒角变化、笔画内部恒为平面法线导致整片字同步亮暗；现改为笔画内部欧氏距离场→圆拱浮雕高度（中心最高、向两侧连续变陡），整条笔画法线连续变化，`surface` 动态法线贴图与 `buildLive/compose` 实时高光共用同一高度场；太阳方向修正为 `(cos(getSunAngle), sin(getSunAngle), 0)`，夜晚月亮取反并保留六邻格方块光方向；TEX_VERSION v12。完整构建通过，产物 `build/libs/HRoadSIGN-0.1.5-1.20.1forge.jar`（13,602,933 B，SHA-256 `3dfa241ef6158f500a315b6342f3507f0e7d623b40f467f950ccbe3ec2b8ef0e`）；测试实例已重启进入世界（端口58838）。未更新桌面/主版本。 | 必须重编并替换 jar |
| 69（不+1） | 2026-12-23 18:02 | 铜字光照按用户要求回退到高画质卡顿版本：`applyView` 取消 90ms/26ms 节流、1°/3° 步进和 26格外停更，改为每帧连续重算并上传主 albedo；恢复更宽的金属高光（shader sharp 1.65-.30*f、broad .10+.28*(1-f)^2；无光影 sharp1.50、broad .48）；保留完整立体倒角底图、正确 Overlay NO_OVERLAY、方向光与夜光一致；TEX_VERSION v11。完整构建与路网8/8通过，产物 `build/libs/HRoadSIGN-0.1.5-1.20.1forge.jar`（13,602,130 B，SHA-256 `cf8c45e43a23bc2185036e646d708fec3ebeef7c286e7da950dbdd318d1e5828`）；测试实例已重启并进入世界（端口52739）。未更新桌面/主版本。 | 必须重编并替换 jar |
| 69（不+1） | 2026-12-23 17:56 | 道路高度最终精确改为节点 +1.0（上一版 +1.125 仍多一个节点薄片 0.125，已按用户纠正修正）；节点坡度范围放宽至 -360%..360%，超高范围放宽至 -360°..360°并支持负值反向倾斜（`RoadCurve.effectiveBankDeg` 带符号，`RoadData`、节点编辑、工具设置、命令参数同步），支持扭曲路面。完整构建与路网8/8通过，产物 `build/libs/HRoadSIGN-0.1.5-1.20.1forge.jar`（13,602,207 B，SHA-256 `d8a7258575b992193d5e8a5176c8cf108a1bac6e3e018c6ef1847dd50d21bf75`）；测试实例已加载（端口64425，inGame）。未更新桌面/主版本。 | 必须重编并替换 jar |
| 69（不+1） | 2026-12-23 17:52 | ①铜字恢复完整立体倒角底图（取消 shaders 分支压平），视角叠加只保留局部窄高光（sharp1.32、broad shader .06/无光影 .16），避免整字块状明暗；TEX_VERSION v10。②灯杆连续圆形标牌整组（牌面、背部吊架、圆形扣件）一起左右偏移，不再扣件留在原槽位；间距额外增加0.08格形成可见净间隙。③修路曲线高度从节点+0.125提高到节点+1.125（`RoadObjDeformer.curve` 与 `RoadDraft.center` 同步），路面最低格与道路节点上方一格平齐。④保留此前：RoundIcons 复制、复制工具直接放行道路标牌、lamp_aged_s A通道清零、实体顶点 NO_OVERLAY、铜字方向光/性能/镜头/字体焦点修复。完整构建与路网8/8通过，产物 `build/libs/HRoadSIGN-0.1.5-1.20.1forge.jar`（13,602,196 B，SHA-256 `307144de6dbe40f06a8745529c8a5c5dd2872d443796d47a983a51d6a839fb9b`）；测试实例已重启加载（端口60646）。 | 必须重编并替换 jar |
| 69（不+1） | 2026-12-23 17:16 | ①铜字渲染修复（非 Astra 子代理 copper-render-fix，默认 DeepSeek）：偏红根因是顶点 `.overlayCoords(0)` 混入受伤红，全部改 `OverlayTexture.NO_OVERLAY`；视角高光连续逐像素合成进主 albedo（`entityCutout` 开/关光影均可见），接入太阳/月光与六邻格 blockLight 方向转换到切线空间，夜光复用主贴图方向一致；性能改配置 FAST 缓存、像素列表、节流/步进/26格外停止更新；编辑器按底部面板可用区自动上移居中、距离随尺寸变，字体下拉打开即聚焦搜索框；TEX_VERSION v9。②灯杆复制补充 `RoundIcons` 数组，粘贴保留圆形道路标牌图案不再恢复默认；连续 SLOT_ROUND 按整段中心向左右均匀错开（槽距1→1.125）避免相邻圆牌重叠，吊架仍在原槽位。③复制工具 `onItemUseFirst` 对道路标牌/灯杆/龙门架/信息屏/路灯杆直接放行，不再被附近广告灯射线扫描抢走，单独道路标牌可复制粘贴。④红绿灯杆共用 `lamp_aged_s.png` 整张 LabPBR 自发光 A 通道 255 导致夜间全杆全亮，已将 A 置0，只保留真正灯面发光贴图。完整构建与路网8/8通过，产物 `build/libs/HRoadSIGN-0.1.5-1.20.1forge.jar`（13,602,640 B，SHA-256 `d34ae2e8a190893a8406e511a06b0a3eb3f8b650bbe7a9b262639fefcd7faf86`）；测试实例已重启加载（端口51328）。项目 AGENTS 已加“实体顶点必须用 OverlayTexture.NO_OVERLAY，禁止 overlayCoords(0)”强制规范。未更新桌面/主版本。 | 必须重编并替换 jar |
| 69（不+1） | 2026-12-23 15:22 | 第二轮方块渲染优化（隔离压测，同一密集场景 1088 方块、854×480、视距8，石质接影平台同场景）：①`StaticObjMesh` 增加带任意 key 的 `drawParts`，信号灯阴影阶段细分杆体+横臂端盖按(模型,臂长,亮度)共享 GPU 网格（Helian 22.81→32.77 FPS）；②信号灯主画面主杆/横臂/端盖按(模型,臂长,亮度)缓存（Helian→38.84 FPS，P99 107.7→44.9 ms）；③护栏阴影盒不再逐顶点乘矩阵，每盒仅变换8角点+6法线一次（Helian→**49.48 FPS**，中位18.80 ms，P95 28.17，P99 35.77，1%Low 21.22）；逐实例阴影盒 VBO 方案实测退步到22.25 FPS已撤回。④`StaticObjMesh` 放开无光影路径并在光影开关切换时清缓存，无光影 36.81→**273.30 FPS**（中位3.48 ms，P95 4.99，P99 5.77，1%Low 158.29）。结果日志与 JFR 在 `RoadDenseBench/build/`（`dense-formal-on-*.log`、`dense-off-static-vanilla.log`、`new-on-*.jfr`、`off-vanilla.jfr`）。双侧最终复测（同一最终源码）：Helian 光影 **60.31 FPS**（1206帧，中位15.71 ms，P95 22.51，P99 28.50，1%Low 32.95，日志 `RoadDenseBench/build/dense-final-on.log`）；关闭光影 **273.30 FPS**（5466帧，中位3.48 ms，P95 4.99，P99 5.77，1%Low 158.29，日志 `RoadDenseBench/build/dense-off-static-vanilla.log`）。正式构建成功、255项回归+6真实OBJ+Forge GameTest 5/5通过（ALL PASS 255 checks；All 5 required tests passed），最终产物 13,597,644 B，SHA-256 `21A844A7137907A2F44555962AB11F3582091E92427158EEFAF69C86541CFD3B`；新增规则“性能改动必须双侧验证”。主版本未动。 | 必须重编并替换 jar |
| 69（不+1） | 2026-12-23 14:40 | 铜字高光与色偏修正：①高光叠加由 `entityTranslucentEmissive` 改为普通 `entityTranslucent(hl)` 受光透明层，避免光影包吞掉 emissive，并增强高光强度/宽面范围；②去掉所有非光影颜色通道补偿并恢复默认铜色/调色板，色偏根因修正为暖色高光层改为纯白 `(255,255,255)`，只改亮度不改色相；③残留高光方位偏移已在上一构建修正。纹理版本键升至 v6 使旧污染缓存失效。完整构建与路网8/8通过，产物 `build/libs/HRoadSIGN-0.1.5-1.20.1forge.jar`（13,593,742 B，SHA-256 `c58fae170a2782e66e79ed86af674b56eb6e8b0b17639039e2df284c3a4977c1`）；测试实例已重启（探针49737），未更新桌面/主版本。 | 必须重编并替换 jar |
| 69（不+1） | 2026-12-23 14:12 | 修复铜字显示成整块棕色矩形：固定槽池预创建的 2×2 铜色占位 PNG 被贴图复用逻辑误判为已生成贴图；现仅当 base/_n/_s 文件均大于有效体积阈值才复用，否则重新生成并覆盖占位图。六面贴面位置复核：文字平面始终位于 `FACING` 对应被贴面的反向内侧 0.035 格。完整构建通过，产物 `build/libs/HRoadSIGN-0.1.5-1.20.1forge.jar`（13,583,701 B，SHA-256 `fdf6811a693e8d3e38f85e248eefd84ffeb91ce997a0d1f2be2f22e10442e6a5`）；测试实例已重启加载（探针端口52243），实拍确认文字不再显示为矩形。未更新桌面/主版本。 | 必须重编并替换 jar |
| 69（不+1） | 2026-12-23 13:44 | 铜字视角高光平滑与优化：①视角高光由粗档位改为 32×16 方位/俯仰分片，渲染端相邻四片按玩家连续角度双线性 alpha 混合，消除档位跳变；②分片贴图降为 56 像素高、最宽 256，缓存上限512；近景 albedo/_n/_s 启动时优先复用磁盘同配置同光影模式槽位，模式/配置变化才重算，纹理版本键 v4；③字体列表加可拖动竖向滑杆，保留滚轮；④无光影通道减红增金补偿；⑤法线贴图与 LabPBR 仍在，视角叠加层作为实体 PBR 未采样时的平滑兜底。完整构建与路网8/8通过，产物 `build/libs/HRoadSIGN-0.1.5-1.20.1forge.jar`（13,583,610 B，SHA-256 `60b1a0b45c4300fa87a29ea724527aa7e8682ae427f6cf66858bf86ae56d08082`）；测试实例已重启加载（探针端口53374），未更新桌面/主版本。 | 必须重编并替换 jar |
| 69（不+1） | 2026-12-23 13:36 | 铜字反馈修正：①无光影通道 albedo 做减红增金补偿，改善整体偏红；②字体下拉列表右侧加可拖动竖向滑杆（滚轮保留）；③光影下高光改由渲染器每帧按相机局部方位计算并叠加视角高光层，不再依赖光影包是否采样动态 `_n/_s`，夜间只绘制当前镜头侧；④粗模透明像素保留铜色 RGB 消除黑边；⑤白天高光提升。Astra 子代理最终版带光影/无光影双模式、宽面微弧与加宽亮带；离线样图仅法线方向光模拟。完整构建与路网8/8通过，产物 `build/libs/HRoadSIGN-0.1.5-1.20.1forge.jar`（13,582,716 B，SHA-256 `3be93fa918546b143da21aa56cbd84920301a9a05f499e1ba2d4de12b0a83f75`）；MC 工坊测试实例已重启加载最新版（探针端口53905），未更新桌面/主版本。 | 必须重编并替换 jar |
| 69（不+1） | 2026-12-23 13:22 | 新增铜字方块 `copper_text`：六向 FACING + ROT 贴面放置（侧/顶/底），贴面内退 0.035 格防远距离穿模；`CopperTextBlockEntity` 保存文字/字体/颜色/粗细/字号（0.5 格步进）/夜间发光；`CopperTextEditScreen` 用 CameraRig 世界相机正对文字并按实际宽高自动变距，字体下拉框带搜索、颜色/粗细/字号/夜光控件，无资源重载；`CopperTextRenderer` 正反两面 RenderType cutout，夜光只叠加镜头侧 emissive 防重叠；`CopperTextTextures` 用 Astra 子代理（openai-codex/gpt-6.3-astra medium，用户指定）优化金属浮雕反照率、宽面微弧法线、LabPBR `_n/_s`，固定 128 槽池 + 强制运行时资源包，修改只更新同槽动态纹理不重置资源；粗模低清图透明像素保留铜色 RGB 消除黑边；远景索引 `DecorLodIndex` Entry 增 extra 列，`OctaLod.copper` 逐配置哈希动态注册低清文字贴图；BlockEntity 真实包围盒 + IVR 注册。完整构建、资源 JSON 校验、路网8/8通过；实机验证打开编辑器、世界镜头对准、动态三贴图生成与贴面渲染；Astra 最终样图在 `build/copper-aesthetic/`（离线法线模拟非实机 PBR 证明）。产物 `build/libs/HRoadSIGN-0.1.5-1.20.1forge.jar`（13,579,048 B，SHA-256 `f67a031179f8841886806c9494f34770e9d52eb6a2ea6e0c5d2aff2355373469`）；未更新桌面/主版本。 | 必须重编并替换 jar |
| 69（不+1） | 2026-12-23 05:01 | 修复模板保存/道路连接回执超时的根因：`RoadPreservation.scanChunk` 在 `ChunkEvent.Load` 中调用 `level.getBlockEntity` 反查正在加载区块导致服务端主线程死锁；改为直接读取事件传入的 `LevelChunk` 与 `chunk.getBlockEntity`。模板读取页补齐文件预设库与完整按钮：`config/lupai/road_templates/*.lupai.road` 压缩 NBT、后退/前进/上级/新建文件夹/导入/删除/使用模板/预览；新增 `InstallTemplateMsg`（ID7）把选定文件同步到服务端模板表，同名同内容复用、同名不同内容拒绝。已实机验证模板页加载文件、目录进入/后退、删除文件、使用模板回传、两节点右键连接生成路面；回归 `run.py` 255 项全过、`game.py` GameTest 5/5 全过。最终构建 `build/libs/HRoadSIGN-0.1.5-1.20.1forge.jar`，13,529,603 B，SHA-256 `FA86537837A89BCD5175653A6FCD27B3397F58CBD179690B26C178F48C9B19A3`；已同步测试实例外部副本，主版本未动。 | 必须重编并替换 jar |
| 69（不+1） | 2026-12-22 13:49 | `RoadData.MAX_TEMPLATES` 从 64 提高到 1024，文档同步；完整构建通过，产物 `build/libs/HRoadSIGN-0.1.5-1.20.1forge.jar`，13,517,654 B，SHA-256 `F1345807D8A71E9CE899182A2D7EAC40AE6F2B0AACD8EE7E90111FB5A754BAE7`，已同步测试实例外部副本。按用户要求写入并执行测试实例启动约定：使用 DSH 自带 `mcstudio_game` 启动 `HZY Road Signs`（job `game-mxyaevpw`，探针端口 62446，已进入单人世界 `Dev`/`minecraft:overworld`，inGame=true）；未用 PCL，未动主版本。 | 必须重编并替换 jar |
| 69（不+1） | 2026-12-22 13:24 | 团队本批改道路工具交互与路网：左键点路面拆除两节点间路段（可 Ctrl+Z 撤回）、右键路面直接进入路段参数、潜行右键任意位置打开全局建设设置（模板/超高/半径/起终点坡度，连线下一次沿用）；切物品保留已选节点；Ctrl+R 旋转保存朝向并在选框显示朝向/右侧/尺寸；模板配额解除长宽高/单模板/总格数限制，旧 cells 兼容、新 cellsV2(x/y/z/p 并行数组)；`RoadTemplateBrowserScreen` 沿用路牌读取预设 LupaiUi 列表，右侧等轴模板预览（尺寸/方块数/朝向，>1400列抽样）；`RoadLod.reduce` 不再压成灰盒，远景保留正常方向模型贴图仅减沿路细分；方块随机纹理按世界位置缓存 4 个变体恢复。通过编译、RoadDraft/节点/碰撞/OBJ/HowToGo 回归（255项）、Forge GameTest 5/5（含 5200 格大模板、旧格式 20480 格、卸载保留恢复）、隔离 Voxy+Yuushya 四段桥 1716 接触采样 0 失败/1920 次移动 0 阻断及远景截图（visual-n1ugf55z）。产物 `build/libs/HRoadSIGN-0.1.5-1.20.1forge.jar`，13,517,642 B，SHA-256 `E135E22DB82875BB7C52C4E43BBDAC83C7E4B2CF8A35DD9F1B5716862931AE99`；已备份并更新测试实例，主版本未动（仍为 11:53 构建的 0.1.5）。 | 必须重编并替换 jar |
| 69（不+1） | 2026-12-22 11:54 | 0.1.5 隔离验收补充：Forge GameTest 2/2 通过；Voxy+Yuushya 四段桥 1716 接触采样 0 失败、1920 次实体移动 0 阻断；移出常加载区后服务端 `serverLoaded=false`（客户端缓存仍可见属 Voxy），远距粗模与返回后完整贴图/标线均有截图（`visual-e7w4qfh3`）。主版本崩溃诊断见 `docs/道路工具-主版崩溃诊断-20261222.md`。 | 最终复构建包与已装 F550 的所有类/资源条目逐哈希一致（仅 zip 时间戳不同），AE8C5350389D8A4E87AD9036994E113ABE47AD6B4727CB8532DE7756B991B64F 已原子同步主版本与测试实例 |
| 69（不+1） | 2026-12-22 11:32 | 道路模块 0.1.5：修复曲线终点反向与超高横轴、节点碰撞承接、连续高度场落地/顶板/侧向碰撞、路网-方块事务回滚、Ctrl+Z 恢复路网与方块实体 NBT；模板记录采样朝向；真实 OBJ/装饰/路网方块材质沿弯坡变形并校正护栏底座；支持 Yuushya 标线/半板/箭头/斜坡划线收投影与 HowToGo 无名路段写入；新增 `/lupai road capture/list/preview/apply/undo` 服务端指令、道路粗模 LOD（跟随 Voxy 距离）和 `RoadPreservation` 卸载保留（`data/lupai_preserve.dat`，重装启动恢复并按保留记录校验）。回归：曲线 973385 断言、节点/碰撞/OBJ/HowToGo 测试通过，隔离 Forge GameTest 2/2 通过。产物 `build/libs/HRoadSIGN-0.1.5-1.20.1forge.jar`，13,488,617 B，SHA-256 `F55043C68BA85E0F561553ACC4834C0B8972F65C998897A8AFBE17DB63F0E143`；已备份主版本旧 0.1.4 并安装到主版本 HZYMTR（唯一生效 HRoadSIGN jar），同步测试实例。注意：主版本曾因 Voxy 0.2.15 在 `renderDistance:2` 时发送系统消息、e33chat 2.4.13 的 ChatListener 空指针崩溃（非 lupai 栈）；未修改主版本 options.txt。Voxy 卸载区块远景与近远切换最终复跑结果见后续记录。 | 必须重编并替换 jar |
| 69（不+1） | 2026-12-22 09:07 | 道路标牌渲染与包围盒修复：①`RoadSignRenderer` 只要拆分零件可用就始终走 `renderDynamic`，不再回落含内嵌横杆残面的旧 `ylupai2_skeleton.obj`，关闭槽位时不再残留横杆贴图。②`renderDynamic` 检测 `be.getBlockPos().below()` 为 `RoadSignItem.isSupportedHost` 受支持宿主时，跳过自身底座、竖杆各段与顶盖，仅保留牌面/扣件/背杆；普通地面放置仍渲染完整模型。③`RoadSignBlockEntity.getRenderBoundingBox()` 返回中心±2.65水平、y-0.05..y+8.5 的旋转无关真实包围盒，覆盖最大4格矩形、避让后杆顶约8.28及整模前移；`IvrCompat.install()` 新增 `roadSignBounds` 注册到 IVR。④项目 `AGENTS.md` 顶部新增强制规则：新方块实际渲染体积大于1×1×1时必须登记真实 `getRenderBoundingBox()`，动态尺寸取最大范围，且在 `IvrCompat.install()` 注册同一包围盒；不得用 `shouldRenderOffScreen()` 代替。全量构建和路网8/8通过，开发 runClient 加载进入世界无 Java/模组异常（开发环境未装 IVR）；产物 `build/libs/HRoadSIGN-0.1.4-1.20.1forge.jar`（13,431,960 B，SHA-256 `4559451566a8eae19bc4701676245b527b0fae38c261c9dac884c2d2e2517023`）。未更新桌面/主版本。 | 必须重编并替换 jar |
| 69（不+1） | 2026-12-22 08:38 | 将当前最新成品 `HRoadSIGN-0.1.4-1.20.1forge.jar`（13,431,292 B，SHA-256 `02b7d551bbf401dc56a89c940ea520a147bbc72560110b902952e448e28de6de`）原子更新到 `E:\Desktop`，旧桌面副本备份为 `.bak-20261222-0836`（SHA-256 `90cc76ec…8d5064`）。开发测试客户端已用最新构建启动并进入「新的世界」，PID 6744、探针端口 58992、paused=false；未替换主版本 mods。 | 不需要额外重编，已产出最新 jar |
| 69（不+1） | 2026-12-22 08:02 | ①新增 `RoadSignItem` 替代普通 BlockItem：手持道路标牌物品右键龙门架/高速信息屏/交通灯杆/旧街道灯/节庆灯杆/七款城市路灯时，强制以宿主方块 UP 面构造放置上下文，固定放到宿主**正上方一格**；其余方块仍按点击面邻格放置。GantryBlock/TrafficLightBlock/HighwayInfoScreenBlock 的 use 对 RoadSignItem 让路。②新增 `LastRoadSign` SavedData（world/data/lupai_last_road_sign.dat）：按玩家 UUID 保存上次通过 RoadSignSet 编辑的整组参数（上下槽开关/形状/图标/颜色/矩形宽高/自定义牌面名）；RoadSignBlock.setPlacedBy 在新标牌放置时读取该玩家记录并回填 BE、sync，不覆盖复制工具直接粘贴的 NBT。完整构建和路网8/8通过，产物 `build/libs/HRoadSIGN-0.1.4-1.20.1forge.jar`（13,431,292 B，SHA-256 `02b7d551bbf401dc56a89c940ea520a147bbc72560110b902952e448e28de6de`）；已重启开发测试客户端 PID50712（单人世界，探针50227），未部署主版本/桌面。 | 必须重编 |
| 69（不+1） | 2026-12-22 07:32 | 模板浏览器 `GantryTemplateBrowserScreen` 在每条模板右侧直接显示读取到的保存比例（`A` 字段，近似整数比或三位小数；无比例为「默认比例」），长文件名自动截断避免遮挡。完整构建通过，产物 `build/libs/HRoadSIGN-0.1.4-1.20.1forge.jar`（13,427,131 B，SHA-256 `c9814430b62a8e9eba7312c45aff6ee054375286bc13024ba6430c70239c9558`）；已启动开发测试客户端 PID 48572（单人世界，探针端口53963），未部署主版本。 | 必须重编 |
| 69（不+1） | 2026-12-22 07:23 | ①牌面编辑器文字拆为「＋横排文字」「＋竖排文字」；`Item.vertical` 逐字向下居中渲染并写入 T 行第 8 字段，旧侧车兼容；竖排参与命中/选框/旋转/复制。②边框粗细可调：`L` 行追加 borderWidth(-1自动/0–32px)，± 按 0/8/16/24/32 档切换；道路标牌矩形自动档改为 `min(32,max(8,round(短边*0.026)))`；调粗时外沿内缩 `outer=m+round(bw*.75)` 且裁剪内缩 `outer+bw`，bw=0 不绘边框且不裁剪元素（仅保留画布自然边界）。③模板保存增加 `A\t<aspect>`，读取恢复比例并重新布局；旧模板无 A 保持当前比例。④道路标牌渲染撤回“牌面单独前移+连接臂”，恢复牌面相对自身竖杆原位置；改为整套模型（底座/竖杆/扣环/牌面/背杆）一起沿局部 +Z 平移 `MODEL_FORWARD_SHIFT=0.175f`。实测龙门架顶点半径0.26、牌面背面z=.0865 ⇒ D≥.1735；道路标牌竖杆半径.066589、扣环.076152，按龙门架八边形逐边包含 D≤.188885/.177577，选可行区间[.1735,.177577]内.175；交通灯杆半径.22，牌面间隙.0415、自身竖杆尖端约.022露出。⑤复制工具：新增 `RoadSignCopyHelper`，单独右键 road_sign 保存/还原完整 NBT；复制龙门架、高速信息屏、交通灯杆、旧道路路灯、节庆灯杆、七款城市路灯时按宿主局部模型包围盒+实际朝收集真实位于其中的 road_sign 及其 NBT，粘贴按新朝向旋转相对位移和标牌 FACING；高速信息屏新增复制工具让路与复制/放置支持；城市路灯整灯复制支持非广告款。全量构建与路网8/8通过，runClient 最终构建加载进世界且道路标牌正常渲染无运行时异常；产物 `build/libs/HRoadSIGN-0.1.4-1.20.1forge.jar`（13,425,975 B，SHA-256 `7f8b9dcf2f7ced433f36e1d07d41086158438b93170c7a34b2c999216a0f0c69`）。未部署；编辑器按钮交互、模板往返和复制工具跨宿主旋转粘贴尚待实机逐项验收。 | 必须重编并替换 jar |
| 69（不+1） | 2026-12-22 06:11 | ①路灯默认朝向：`CityLampSpec.headSide/facingForHead/defaultFacing` 统一按模型灯头侧映射，普通放置与 `TrafficLightCopierItem` 整灯放置均使灯头朝玩家左侧（7 款城市灯；两只旧双臂灯杆对称无单侧）。②新增 `lamp_placer` 路灯批量摆放工具（`LampPlacerItem`/`LampPlacerNet`/`LampPlacerScreen`/`LampPreviewRenderer`）：右键点击面相邻格打开设置；界面左侧实时 3D 预览，相机按玩家视角定位并随鼠标轻微旋转；右侧可选 9 款灯、灯头绝对方向、1–64 格间隔、清理包围盒开关，并仅对四款广告灯显示选图/恢复默认/隐藏广告牌；右下角「保存选项并退出」与「立刻开始摆放」。立即摆放沿玩家打开界面时的面向方向成排施工（最多 32 盏），可选清理每盏灯模型包围盒内方块（保留各路灯、灯珠与不可破坏方块）。新增物品图标/模型/语言。全量构建与路网 8/8 通过，产物 `build/libs/HRoadSIGN-0.1.4-1.20.1forge.jar`（13,415,843 B，SHA-256 `3bb9c126735fe07ecf978ad493ab7ec7a2495cd82da6d37a7cd71ab202d609c8`）。开发端 `runClient` 实测：物品右键打开界面、切换款式预览更新、点击立刻摆放成功生成路灯；最终预览相机截图确认默认灯头在玩家视角左侧。未部署正式实例/桌面。 | 必须重编并替换 jar |
| 69（不+1） | 2026-12-22 05:15 | 高速信息屏第一页默认文字由「港珠澳大桥欢迎您」改为「车技不佳不要上桥」（`DEFAULT_PAGE_1`，同时用于新实体默认页与空 Pages 回退）；第二页「注意行车安全」及已保存页面不变。完整构建与路网 8/8 通过，产物 `build/libs/HRoadSIGN-0.1.4-1.20.1forge.jar`（13,389,678 B，SHA-256 `6b061869c3f8973674c9513a3c401bf0b9737f5cf5dfc39d0db364e10880073a`）；未部署。 | 必须重编并替换 jar |
| 69（不+1） | 2026-12-22 04:39 | 牌面编辑器 `GantrySignEditorScreen` 多选与临时关闭吸附：`selection` 集合支持 Ctrl+点击画布元素/层级行增减选择，多选组显示蓝框、橙色外接框与组旋转手柄；拖动任一已选项按组快照整体平移，拖组旋转手柄绕组中心批量旋转并同步更新成员中心与各自 `rot`，吸附时排除组内成员。Shift 在批量移动、单/多选旋转、图形顶点拖动时临时关闭坐标/15° 角吸附与参考线。文字/动态文字加入旋转绘制与侧车 `rot` 持久化（兼容旧 6 列）。完整构建与路网 8/8 通过，产物 `build/libs/HRoadSIGN-0.1.4-1.20.1forge.jar`（13,389,674 B，SHA-256 `7e912587d96a58f42960ed6a1c422cb608b577389c01a2275593c740029217d3`）；未部署，游戏内鼠标/键盘交互待实机验收。 | 必须重编并替换 jar |
| 69（不+1） | 2026-12-22 02:18 | `road_sign` 道路标牌升级：①每槽新增第 5 种「矩形」形状，宽/高可在 0.5–4.0 格内任意输入，自动按比例生成牌面；无自定义图时可铺纯色底板并选 Gantry 图标。②新增「使用路牌编辑器」入口，复用 `GantrySignEditorScreen` 新 `roadSignMode`，按最长边 1600px 出图、保存侧车与 PNG、经 `RoadSignSet` 扩展字段同步 `rs_w/rs_h/rs_poster`，图片贴图按目标比例居中裁切并随图库版本/登出回收。③新增 `RoadSignLayout` 纯几何：上/下槽自然中心 2.9375/1.75；两槽相交时只上移上槽，上移后整块牌底边 ≥3 格且与下槽保持 ≥0.05 格间隙；超高下槽先按离地 0.15 格保护再参与避让。④动态渲染：`ylupai2_base/shaft/cap/clamp/rail.obj` 拆分自原模型，竖杆按新高度延长、扣环/背杆随牌面中心与宽高移动并随牌宽伸缩；无矩形且无需避让时保留原 `ylupai2_skeleton.obj` 静态路径。⑤`RoadSignEditScreen` 增加宽高输入、应用尺寸、编辑/清除自定义牌面与遮挡提示。布局探针 9 组通过，Gradle 全量构建与路网 8/8 通过；产物 `build/libs/HRoadSIGN-0.1.4-1.20.1forge.jar`（13,383,648 B，SHA-256 `0beca9f20221f6dd6565d53021ac76a8c1efb238f58f4ca8103dabf0f0750e77`）。未部署、未实机验证；游戏内编辑器重开/出图/联机同步与动态部件渲染待实机验收。 | 必须重编并替换 jar |
| 69（不+1） | 2026-12-21 08:52 | **t20/t21：0.1.4 六格测试 + 发布包刷新到 0.1.4 + 文档/发布**。① 测试（t20，`docs/0.1.4-test-report.md`）：**只有 1.20.1-Forge dev 实机 PASS**（give 10 新物品 / setblock 9 类新方块 / road_sign 圆形「DOUANE」渲染正常 / DecorVbo·LOD 日志正常 / 0 崩溃）；其余 5 格仅静态核验。② t20 发现 1.21.1 两格初版缺 `WeatherDisplay`/`WeatherPainter` → **t22 补漏并重编**：1.21.1-Fabric 13,353,833 B @08:43:18 `a24a161c…`、1.21.1-NeoForge 13,343,660 B @08:43:40 `9b3df462…`（旧 `710878ab…`/`074c5f6b…` 作废）。③ 发布包 `release/` 刷新为 0.1.4 六格（t21）：1.19.2-Forge 13,343,478 B `cdecb363…`；1.19.2-Fabric 13,549,649 B `1f3dca25…`；1.20.1-Forge 13,361,680 B `98c6711a…`；1.20.1-Fabric 13,349,828 B `fad28e7f…`；`SHA256SUMS.txt` 重算 6/6 自校验；`rebuild-and-pack.ps1 -SkipBuild -VerifyOnly` 五层判据全过、六格 `\|v69`；脚本与 RELEASE 文档均改 0.1.4；已知降级写进 `release/RELEASE.md` §1.3 / §5。未部署用户游戏。 | ✅ 不需要重编（BUILD_VER 69 不变） |
| 69（不+1） | 2026-12-21 06:07 | 新增七款城市路灯、天气屏与模拟风向标，四款广告灯支持选图、排版、逐灯显隐、复制放置及跨款粘贴。接入远景与新旧灯共用光点保护；新灯和旧道路灯、节庆灯杆、交通杆配套 LabPBR。七主体 5646 面，风向标 46 面。构建与路网 8 项回归通过，已核对包内资源（SHA-256 37edae48…b8db1f28）；2026-12-21 06:14 已原子部署至主版本 HZYMTR（旧版备份 .bak-20261221-0614），正在运行的旧进程需重启后生效，游戏、联机和光影待实测。 | 必须重编并替换 jar |
| 69（不+1） | 2026-12-21 06:40 | 版本号升至 0.1.4：`gradle.properties` 的 `mod_version` 与 `mod_archive_name` 同步更新。完整构建与路网回归 8 项全过，产物 `HRoadSIGN-0.1.4-1.20.1forge.jar`（包内 mods.toml 声明 version="0.1.4"，SHA-256 2DBA78DD…230D8686）已复制到桌面 `E:\Desktop`；主版本 mods 目录仍保留 0.1.3，未替换。 | 必须重编 |
| 69（不+1） | 2026-12-21 06:50 | 智慧气象路灯新增近景动态屏（`WeatherPainter`/`WeatherDisplay`）：世界时钟、天数/月相、当前道路名（60 格内最近有名路段，去掉辅路/辅道后缀；无路或路网未就绪回退群系）、温度、风向/风速、降水强度、日出日落与出行提示；界面去掉“模拟”字样及底部说明行。包内 `mods.toml` 为 0.1.4，完整构建与路网回归 8 项全过（SHA-256 c542872b…fea6e7cd）。主版本与桌面旧 jar 未替换，游戏内动态刷新与光影效果待实测。 | 必须重编 |
| 69（不+1） | 2026-12-21 06:51 | 已部署动态气象屏版本 0.1.4 至主版本 `HZYMTR\mods`（SHA-256 c542872b…fea6e7cd）；旧 0.1.3 改名为 `HRoadSIGN-0.1.3-1.20.1forge.jar.bak-20261221-0651` 保留，主目录只剩一份生效 `HRoadSIGN*.jar`。桌面 `HRoadSIGN-0.1.4-1.20.1forge.jar` 同步替换，旧副本备份为 `.bak-20261221-0651`。未改测试实例、存档与配置；动态刷新、联机和光影效果待实机验证。 | 必须重编 |
| 69（不+1） | 2026-12-21 05:26 | 修复近景停止到粗模出现的约 1 秒真空：新增 `NearLodTracker`，六类近景渲染器仅在真正绘制时打时间戳（Gantry/Screen/Signal 在 `outside` 提前返回之后），`SignLodRenderer`/`DecorLodRenderer` 改为“最近 80ms 真正画过才跳过 LOD”，不再以 BE 是否仍在已加载区块判断；近景一停 1–2 帧内粗模接管。已构建并原子替换主版本/测试实例 jar（SHA-256 343F36EE…5DD8D972；主版本进程 PID 17176 仍运行旧 jar，需重启）。 | 必须重编并替换 jar |
| 69（不+1） | 2026-12-21 05:22 | `festival_pole` 自动灯光：放置时调用 `DecorBlock.lampLightPositions` 在四个灯臂位置放 `lamp_light` 光源方块，拆除/替换时清除；`FestivalPoleBlock.getTicker` 每 32 tick 给已放置的旧灯杆补空洞位（只填空位，和 street_lamp 同一套四点），新老灯杆都会自动带地面光照块。已构建并原子替换主版本/测试实例 jar（SHA-256 BFE89B23…726C27；主版本游戏进程 PID 17176 正在运行旧 jar，需重启生效）。 | 必须重编并替换 jar |
| 69（不+1） | 2026-12-21 05:09 | 给 `festival_pole` 补远景索引与粗模：`DecorLodIndex.rememberFestival`/`purgeDead` 识别 FestivalPoleBlockEntity；`FestivalPoleRenderer` 近景登记；`DecorLodRenderer` 跳过条件按 id 区分，远景用 `OctaLod` 的 `lamp(lod)` + `festival()` 两个红色中国结 cutout 贴片（`OctaLod.knot`，读 `festival_pole_bb.png` 左半），不再依赖旧 DecorBlockEntity 索引。已构建并原子替换主版本/测试实例 jar（SHA-256 CD398868…C8BD6；主版本进程 PID 42748 仍在运行旧 jar，需重启生效）。 | 必须重编并替换 jar |
| 69（不+1） | 2026-12-21 05:08 | 中国结灯杆再修：转换器按 Blockbench Mesh 显示规则 `顶点+origin` 并减 16px 重定心，灯杆与全部 25 个 cube 架子/灯箱对齐；底模改回原 `street_lamp.obj` 原始 UV + `ludeng1.png`（弯杆等原路灯贴图不动），金属支架用 `metal_aged.png`，仅中国结用 bbmodel 内嵌图集左半；`ObjModel.renderWithEmissiveCutout` 用 cutout 满亮写深度修发光面穿模；`FestivalPoleBlockEntity.getRenderBoundingBox` + IVR 注册（±4.5,17 格）修视角一动消失；物品从主栏移到“道路护栏与标线”栏。`DecorBakedModelGuard` 跳过 `ModelResourceLocation` 的 `inventory` 变体，修道路标线/护栏物品图标全消失。已构建并原子替换主版本与测试实例 jar（SHA-256 2D478F51…CD8F10；主版本游戏需重启生效）。 | 必须重编并替换 jar |
| 69（不+1） | 2026-12-21 04:32 | 中国结灯杆改为完全按用户改后的桌面 `festival_pole.bbmodel` 逐元素转换：`tools/convert_festival_bbmodel.py` 直接读取 bbmodel（副本存 `tools/festival_pole_source.bbmodel`），把 1 个 mesh（2326 顶点/4536 三角面，按原 street_lamp.obj 材质识别出 936 个 glow 发光面）与 25 个 cube（134 个非零面积面；4 个零厚度灯箱的 16 个退化面忽略）全部写成单一 `models/decor/festival_pole.obj`，内嵌 512×512 图集原字节写到 `textures/decor/festival_pole_bb.png`；`FestivalPoleRenderer` 只加载这一份 OBJ+图集，材质 `knot`/`glow` 满亮自发光，`base`/`metal` 正常受光。用户修改后的挂架位置、8 个新增回纹件、4 个较窄中国结灯箱全部保留，零遗漏（0 unmatched）。已重编部署测试实例（SHA-256 B365CE2A…DA4328）。 | 必须重编并替换 jar |
| 69（不+1） | 2026-12-21 04:17 | 修复底部紫黑块真因：Voxy 把装饰方块的 `ENTITYBLOCK_ANIMATED` 静态占位立方体（`models/block/decor/*.json`）也烘进场景，占位贴图缺失显示 missingno；新增 `DecorBakedModelGuard` 在模组构造阶段挂 `ModelEvent.ModifyBakingResult`，按键名匹配 `ModBlocks.DECOR_IDS` 把这 135 个占位 baked 模型清空（日志已确认 `已清空 135 个`），不影响真实 OBJ 渲染。新增方块 `lupai:festival_pole` 中国结灯杆：`festival_pole.obj` 完整复制 `street_lamp.obj`，保留原灯臂灯头；装饰 OBJ 含左右两面塑料灯箱中国结（独立满亮自发光，原位置）、内侧灰色挂架（无外侧白框），位于杆体中上部；`FestivalPoleRenderer` 近模用 `ludeng1.png`+knot 材质；物品栏主页可拿；桌面 `E:\Desktop\festival_pole.bbmodel` 为含原 `street_lamp.obj` 完整 mesh 的 Blockbench 检查版。已移除测试存档旧 Voxy 缓存（备份为 `voxy.bak-*` 未删）并部署测试实例（SHA-256 16EEA99F…8047D）。 | 必须重编并替换 jar |
| 69（不+1） | 2026-12-21 04:02 | 修复 Voxy 下远近叠画：`SignLodRenderer`/`DecorLodRenderer` 现在仅当目标 BlockEntity 已不存在时才绘制远景，Voxy 保留已加载区块时交给近景渲染（实测远景 `DecorVbo solo=50` 与 LOD 同时提交）。图集增至 24 行（pole 256×512），各隔离栏独立按细模烘焙并 4× 超采样降 32px；`langan7_e_mask.png` 透明蒙版只保留原位置亮条；固定面板改正面/背面投影贴图并去除镂空护栏顶面；路灯远景改用近景细模同位置灯头发光片 + 全身满亮，不再叠加原 street_lamp glow 模型。已重编并替换测试实例 jar（SHA-256 8658CAB8…69BCA59）。 | 必须重编并替换 jar |
| 69（不+1） | 2026-12-21 03:57 | 修复远景贴图/空洞：`OctaLod.part` 的固定前后平面改用正面(0)/背面(4)图块、侧面用侧视列，去掉斜视二次透视造成的大牌空洞；镂空护栏/防眩板不再绘制顶部面。图集改用 4× 超采样后按覆盖率缩到 32px（大牌基图 256×256、杆/装饰图 256×512），每个隔离栏单独取细模烘焙（divider_barrier_1/2/3/miku、bridge_2 新增行 16–19），薄板侧视空格用细模金属贴图填充。`langan7_e.png` alpha 全 255 导致紫黑覆盖：由烘焙脚本从其亮度派生透明蒙版 `langan7_e_mask.png`，`MIKU_E` 改指蒙版，只保留原位置青/品红发光条。已重编并替换测试实例 jar（SHA-256 238ADB8E…74EA9A0）。 | 必须重编并替换 jar |
| 69（不+1） | 2026-12-21 03:47 | 远景图集改为 32px/格（256×256）全量从细模 OBJ/JSON 与实际贴图软件烘焙，不再手绘：大牌/出口牌/抓拍/路名取自 gantry_plate/small/exit_badge，灯箱取自 traffic/light_body，桁架与屏框取自 gantry.json/info_screen_user.json，护栏/隔离带/公路隔离带取自 decor OBJ；修正 Blockbench UV 方向、模型居中，补齐侧视空格，发光用细模实际贴图亮度蒙版；高速隔离带上半仅绿色防眩板竖叶（无灰无横梁）、下半灰色护栏；护栏厚度回调至 0.22–0.42 格；`OctaLod` UV 内缩按 32px 调整；`purgeDead` 仅清相机附近安全范围且发光缓冲始终 `endBatch`。已打包并复制到测试实例（SHA-256 0BA4CF9E…17E9F5）。 | 必须重编并替换 jar |
| 69（不+1） | 2026-12-21 03:25 | 修正测试实例暴露的问题：`SignLodIndex`/`DecorLodIndex` 的 `purgeDead` 只检查相机附近安全范围，避免客户端空区块误删全部远景索引（实测曾 `装饰索引 61→2`、`路牌 14→0`）；装饰发光叠加确保在只有重模型时也 `endBatch` 刷新。护栏远景改为透明镂空图集（不加面），高速隔离带上半全为绿色竖向防眩板、无横梁无灰色，下半灰色立柱+银色波形护栏；全部护栏远景厚度压到 0.08–0.18 格薄片。 | 必须重编并替换 jar |
| 69（不+1） | 2026-12-21 02:47 | 远景粗模与性能：路牌/灯杆/龙门架/信息屏远景重建八向图集、完整四边形提交、实际比例/双牌/出口牌/24槽灯位/屏幕颜色，统一相机视距并持久化远景索引；新增装饰独立持久化索引，护栏/隔离带/路灯远景用少面数盒体替身，原模型发光材质/亮像素面按原位置单独叠加；近景装饰缓存改为命中跳过矩阵重算、按材质局部重建、拆除/换向/卸载失效，阴影道不细分模型、道路标牌轮廓/横杆裁剪缓存、警示牌材质合批；共享 OBJ 合并连续同材质段并修正五/六边形扇形拆分。隔离副本实机验证：装饰索引14、装饰画14，日志无渲染回退；未安装到主实例或测试实例。 | 必须重编并重新加载 jar（旧 jar 不含本改动）；BUILD_VER 未改 |
| 69（不+1） | 2026-12-20 22:46 | 连续路面绕序判定修正：Minecraft 正面为顺时针，世界法线检查由 `cross·n<0` 改 `>0` 时交换顶点，修贴图整体朝内/反过来。Gradle 重建并仅更新测试实例 `1.20.1-Forge_47.4.23test`，哈希一致；主实例未动。 | 需重编，已更新测试实例 |
| 69（不+1） | 2026-12-20 19:41 | 向测试实例 `1.20.1-Forge_47.4.23test/mods` 安装 Yuushya 2.2.3（从主实例复制，哈希一致）、最新 `HRoadSIGN-0.1.3`（哈希一致）；Effortless Building 3.11 该实例原本已有，未重复安装。主实例 HZYMTR 未改动。 | 不需重编（仅部署到测试实例） |
| 69（不+1） | 2026-12-20 16:43 | 道路工具首版：框选模板（拾取键扩展/回车保存/光影可见选框）、24 向节点、曲线预览、潜行右键参数面板、服务端权威 NBT、C2S/S2C 同步。新增模板含显式空气格，连接/编辑后 `RoadPlacer` 按模板铺设并把空气写入世界；Ctrl+Z 按玩家撤回最近一次铺设，恢复原方块状态与方块实体 NBT。详见 `docs/道路轨道-工具设计.md`。仅隔离 javac 编译和离线逻辑/曲线回归，未实机、未部署。 | 需要重编（新增物品/方块、网络协议与客户端事件），BUILD_VER 未改；旧 jar 不包含本功能 |
| 69（不+1） | 2026-12-20 16:52 | 道路代码干验证：`RoadPlacer` 抽最小世界接口；新增 `tools/road-authoring/PlacementDryRun.java` 跑真实铺设计划（直线 95 格、节点排除、弯坡组合）；隔离编译、曲线、逻辑测试均通过。真实 setBlock/方块实体 NBT 恢复未在无头执行，仍待游戏内验证。 | 需重编（RoadPlacer 内部重构，行为不变） |
| 69（不+1） | 2026-12-20 17:16 | 修复“弯道仍是一格一格”：新增 `RoadSurfaces`（模板沿曲线 1/8 精度裁剪碰撞形状）、无实体 `RoadSurfaceBlock`（不可见承重格）、客户端 `RoadSurfaceRenderer`（模板烘焙四边形沿曲线精确变形并细分，连续曲面无方块/体素可见切面）；`RoadPlacer` 改为写裁剪路面方块+显式空气，撤回移除本次形状；客户端进世界即同步快照并重建形状；节点移除重建索引。已离线 Gradle 重建 `build/libs/HRoadSIGN-0.1.3-1.20.1forge.jar`（17:15）。**未实机验证**。 | 必须重新加载 jar；BUILD_VER 未改 |
| 69（不+1） | 2026-12-20 17:21 | 按实机反馈修连续路面渲染：不再使用事件 `PoseStack`，自建 `Rx(pitch)·Ry(yaw+180)·T(-eye)` 模型视图矩阵，修“天空虚影随视角转动/面片反向”；重新 Gradle 构建并替换 HZYMTR 实例模组（旧包备份 `.bak-road-1721`）。仍待实机确认，碰撞层仍为 1/8 体素。 | 已重建并安装，重启游戏生效 |
| 69（不+1） | 2026-12-20 17:52 | 贴图朝内：翻转连续网格绕序并取反法线；碰撞：新增 `RoadSmoothShape` 连续高度场（双线性顶面，Y 轴 collide 解析无台阶），X/Z 与 toAabbs 仍走原体素备用；新增 `RoadCurve.frame(t,right,up)` 返回坐标/偏航/俯仰/横滚与方向向量供 OBJ 方块贴合。重建并安装 HZYMTR（备份 `.bak-road-1752`）。**未实机、未做 OBJ 渲染接线，碰撞仅竖向连续。** | 已重建并安装，重启游戏生效 |
| 69（不+1） | 2026-12-20 18:34 | 性能：`RoadSurfaceRenderer` 改为按快照版本/资源重载缓存世界空间顶点（位置/UV/法线），帧内只做矩阵变换与一次 cutout 批次提交，去掉每帧 getQuads/细分/曲线求值；`RoadSmoothShape` X/Z 滑动采样 64→8 步、二分 14→10 次。Gradle 重建并替换 HZYMTR jar。未实机测量帧率；帧内仍逐顶点重提交，若仍卡下一步改静态 VBO。 | 已重建并安装，重启游戏生效 |
| 69（不+1） | 2026-12-20 18:37 | `RoadSurfaceRenderer` 按 `DecorVbo` 通用优化改为静态 `VertexBuffer`：重建时 `BufferBuilder(NEW_ENTITY)` 上传世界坐标顶点，帧内 `entityCutoutNoCull` 着色器 + `drawWithShader(view,proj)` 直接绘制，重建/失效时 `vbo.close()` 释放；去掉逐顶点重提交。Gradle 重建并安装 HZYMTR。未实机测帧率。 | 已重建并安装，重启游戏生效 |
| 69（不+1） | 2026-12-20 18:50 | 按用户要求清理项目内全部外部模组名称引用：删除探针脚本 `ASPHALT_NS` 中的对应命名空间、旧探查文档相关章节与台账说明；**今后禁止在项目中新增该名称、字段、命名空间或依赖引用**。仅文档/工具清理，不需重编。 | 不需要重编 |
| 69（不+1） | 2026-12-20 18:54 | `AGENTS.md` 新增项目编写约定：仅明确相关模组（前置依赖/实时数据/LOD）可写名称；代码注释只写为什么、默认少写，禁止逐行旁白、装饰横幅、元话语、空洞夸评；保留真实约束与危险警告。仅文档，不需重编。 | 不需要重编 |
| 69（不+1） | 2026-12-20 18:58 | 按用户要求把“模组名称引用规则 / 代码注释去 AI 味”移到全局 `C:\Users\hzy\.dsh\AGENTS.md`，项目 `AGENTS.md` 不再保留规则正文；另已对 `src/main/java` 纯注释行做去装饰/emoji/加粗/元话语清理，`compileJava` 通过。 | 不需重编（仅注释与规则文档） |
| 69（不+1） | 2026-12-20 16:08 | `tools/road-probe/iv/` 回放 IV 24.0.0：道路同格深度、缓存漏碰修正与连续扫掠对照通过，未接入正式游戏。见 `docs/道路轨道-零实体离线验证.md` §4.1。 | 不需要，独立测试及文档，不影响任何发布包 |
| 69（不+1） | 2026-12-20 15:53 | 独立实验 `tools/road-probe/`：零实体弯坡、长短鱼骨零碰撞、悠夏非整块、原版碰撞回归；IV 同格误判待实机。详见 `docs/道路轨道-零实体离线验证.md`。 | 不需要，未动生产源码、路网或部署 |
| 69（不+1） | 2026-12-20 09:10 | **t16/t17：0.1.3 六格测试 + 发布包刷新到 0.1.3 + 文档**。① 测试（t16，`docs/0.1.3-test-report.md`）：**只有 1.20.1-Forge dev 实机 PASS**（give 8 物品 / setblock 7 类新方块 / 龙门架·信息屏·chevron·道钉渲染正常 / SignEditScreen 打开并选中槽位 / 0 崩溃）；其余 5 格仅静态核验（1.20.1-Fabric / 1.19.2 双端 / 1.21.1-Fabric）；**1.21.1-NeoForge 从未启动客户端**。② 发布包 `C:\Users\hzy\mcstudio\release\` 刷新为 0.1.3 六格（t17）：1.19.2-Forge 6,656,051 B `cbfca555…`；1.19.2-Fabric 6,862,291 B `b101ded6…`；1.20.1-Forge 6,664,074 B `4af925cc…`；1.20.1-Fabric 5,891,628 B `2d92a8e4…`；1.21.1-Fabric 6,666,435 B `d78cbdd8…`；**1.21.1-NeoForge** 6,660,336 B `74c4a102…`（新建 `release/1.21.1-neoforge/`，移除 `1.21.1-forge/` 与旧 0.1.1 jar）；`SHA256SUMS.txt` 重算并自校验 6/6；`rebuild-and-pack.ps1 -SkipBuild -VerifyOnly` 五层判据全过、六格 `\|v69`。`rebuild-and-pack.ps1` 的 `$projects` 改 NeoForge（产物 `HRoadSIGN-0.1.3-mc1.21.1-neoforge.jar`、目录 `1.21.1-neoforge`）；`check-buildver.ps1` 示例改 0.1.3 / 69。③ 文档：`release/RELEASE.md` 重写为 0.1.3 版（车流矩阵 3 格能连、1.21.1-NeoForge 未接入、实机只 1.20.1-Forge）；仓库根 `RELEASE.md` 更新当前版本/同族产物/变更记录；`DEPLOY-1.20.1-Forge.md` 顶部加「0.1.0 旧值已过期」横幅。④ 要点：1.21.1 由 Forge 改 **NeoForge**；howtogo-connect 共建适配（core `HowtogoBridge`，1.20.1-Forge 离线自测 8/8，其余格未实机）；**虚影修复 / Axiom 预览占位模型 / LOD 真空修复** 在 0.1.3 内（t16 只验证到日志佐证，Axiom 与拆装目视未验证）；**1.19.2 双端 decor 创造标签页未加**（只在 main 标签，可 `/give`）。未部署用户游戏。 | ✅ 不需要重编（BUILD_VER 69 不变） |
| 69（不+1） | 2026-12-21 08:12 | **t18：0.1.4 同步 1201 链 + 三格构建**（1201-fabric / 1192-forge / 1192-fabric，fabric-1201）。按「0.1.4 工作区全量」同步：core +7 block（RoadSignBlock/Entity、CityLampBlock/Entity/Spec、FestivalPoleBlock/Entity）+ TrafficLightBlockEntity/ClientScreens/IvrCompat/SignWrenchItem/TrafficLightCopierItem/ArmNet(roundIcons)/PosterNet(11 条 register 含 RoadSignSet/LampVisibility、onLogout)/ModRefs(ROAD_SIGN/ROAD_TOOL/ROAD_NODE/ROAD_SURFACE/FESTIVAL_POLE/CITY_LAMP_IDS/CITY_LAMP_BLOCKS/CITY_LAMP_ITEMS/CITY_LAMP_BE)；1201 桶 +33 文件（client 新类含 road/*、WeatherDisplay/WeatherPainter）+ 重转 16 文件 + RoadNet→api.Net 版；三格平台 ModBlocks 0.1.4 注册 + 3 BER + RoadNet.register()；gen-1192 加 0.1.4 适配（Vector3f getter、Quaternion、Biome、NbtUtils、sizeInBytes、GuiConsumer/flush/guiWidth/renderOutline、VertexBuffer、链式拆分、import Btn 等）；core RoadSignBlock 去 getDrops → data/lupai/loot_tables/blocks/road_sign.json。三格 0.1.4：1201-fabric 13,349,828 B @08:11:28 md5 FAD28E7FE0DF0DF542503252AB621F91；1192-forge 13,343,478 B @08:07:51 md5 CDECB3637F7171C6D15213A2D76BC2C0；1192-fabric 13,549,649 B @08:10:56 md5 1F3DCA25AEDAF514E11169EA7761B93A。已知降级：Fabric 侧 road_tool 鼠标点击/按键（Forge InputEvent）未接、DecorBakedModelGuard 未启用、onItemUseFirst/onLeftClickEntity 不生效、1192 无 decor 创造标签页。**未部署、未 commit**；详见 hrsign-common/NOTES-1201-014.md | ✅ 三格 0.1.4 已出（08:07~08:11）；BUILD_VER 69 不动 |
| 69（不+1） | 2026-12-20 08:36 | **t14：0.1.3 同步 1201 链 + 三格构建**（1201-fabric / 1192-forge / 1192-fabric，fabric-1201）。core 已在 0.1.2 到位（0.1.3 的 8 个改动文件全在桶 B client）；1201 桶新增 8 个 client 类（GantryIconLibrary/GantryIconPickerScreen/GantrySignEditorScreen/GantryTemplateBrowserScreen/GantryTemplateNameScreen/GantryTemplatePickerScreen/LupaiUi/PosterRemote）+ 3-way 合并 0.1.3 改动的 6 文件（GantryRenderer/HighwayInfoScreenRenderer/PosterSelectScreen/SignEditScreen/SignRenderer/SignVbo）；gen-1192 加补丁（DecorVbo/SignVbo/GantryVbo 的 Matrix4f → multiplyWithTranslation/multiply(Vector3f.XP..rotation)/createScaleMatrix/setIdentity/load；GantryEditScreen/GantrySignEditorScreen/GantryTemplateBrowserScreen/GantryTemplateNameScreen 的 setFocused→this.setFocused(widget|null)；textBox.x/y + setWidth；serverLevel()→getLevel()）；1192 两格平台层补 ModBlocks 新方块/BE/物品/ModRefs + 3 BER + 3 net register。三格 0.1.3 产物：1.20.1-Fabric 5,891,628 B @08:28:52 md5 2D92A8E448CA1190CC86F6D49D6EC3AD；1.19.2-Forge 6,656,051 B @08:35:47 md5 CBFCA5552D8DBDDC28C9CBF9564EF69E；1.19.2-Fabric 6,862,291 B @08:36:08 md5 B101DED6BAE94D8E73759986E88B5591。三格 jar 抽查关键类全在（GantrySignEditorScreen/GantryIconLibrary/…/ChevronNet/GantryNet/InfoScreenNet/LastArm）；资源 hrsign-common/resources 392 = 活源 392 一致。**未部署、未 commit；1192 的 decor 创造标签页未加（1.19.2 反射挂 TABS，物品可 /give）**；详见 hrsign-common/NOTES-1201-013.md | ✅ 三格 0.1.3 已出（08:28~08:36）；BUILD_VER 69 不动 |
| 69（不+1） | 2026-12-20 04:01 | **t12：1.21.1 发布线从 Forge 改为 NeoForge**。新建 `hrsign-1211-neoforge`（ModDevGradle 2.0.151 + NeoForge 21.1.268，复用同一份 1211 桶），平台层 8 个类改 NeoForge API（DeferredRegister/DeferredHolder、构造注入 IEventBus+ModContainer、CustomPacketPayload+StreamCodec+RegisterPayloadHandlersEvent、NeoForge.EVENT_BUS 事件）；1211 桶 `LupaiConfig` 的 `ForgeConfigSpec` 在 NeoForge 不存在 ⇒ 主源集排除 + `prepLupaiConfigForNeo` 改写为 `ModConfigSpec` 单编并进 jar（**没动 hrsign-common 共享源**）；`META-INF/neoforge.mods.toml`；`gradle.properties` 配本机 7890 代理（本机 DNS 对 maven.neoforged.net 不稳）。产物 `hrsign-1211-neoforge/build/libs/HRoadSIGN-0.1.2-mc1.21.1-neoforge.jar` 5,823,943 B @04:01:32 MD5 `dfa592468b1bffdd4f424ed419fad8e1`（未部署）。**旧 `hrsign-1211-forge`（0.1.1 止）已弃用，由 NeoForge 取代** | ✅ 1.21.1 产物以 NeoForge 为准；BUILD_VER 不动 |
| 69（不+1） | 2026-12-20 03:47 | **t13：howtogo-connect（问道互联）共建模式路网读取（内存优先）**。新增 `data/HowtogoBridge`（纯反射，不依赖 mod）：① 服务端优先 `htg ServerRoads.LIVE[当前维度id]`，否则 `howtogo RoadStore.get()`；都没有→原 `config/howtogo` 文件逻辑不变；② `RoadNetwork` nodes/segments → lupai `RoadNet`（id/x/y/z；id/fromNode/toNode/name/oneWay/y）；③ 指纹=内存源+维度+节点/路段数+**内容哈希**（`ClientCoBuild.onDelta` 不递增 revision，故不能只看 revision）；内容变→`SignContent` 原 `PENDING_RELOAD`→服务端线程重载→`dataRev++`→牌面重算；④ `SignContent.ensureLoadedForDimension` + `SignBlock`/`SignDataProvider` 传 `level.dimension()`；旧 ensureLoaded 签名保留。离线自测 8/8（真实 howtogo 0.2.3 + htg_connect 0.2.8 jar），1.20.1-Forge BUILD SUCCESSFUL in 31s，`HRoadSIGN-0.1.2-1.20.1forge.jar` 7,247,372 B / 2026-12-20 03:47:31 / md5 `746E101331F01FD2C7C044C68E2DF6FF`；**实机未验**（未动用户存档）；文档 `docs/htg-connect-integration.md` | ✅ 03:47 之前的 1.20.1-Forge jar 需重编（数据源变了；dataRev 自动重算，BUILD_VER 不+1） |
| 69 | 2026-12-18（1211 同步 2026-12-20） | **0.1.2（BUILD_VER 69）：装饰方块 23 种 + 龙门架 + 高速公路信息屏 + 双面海报牌 + 出口编号小牌 + LastArm**。① `ModBlocks` 新增：23 种装饰（`DecorBlock`/`RoadStudBlock`，共用一个 `DECOR_BE`）、`gantry`、`highway_info_screen`、`sign_poster2`（并入 `SIGN_BE`）、`lamp_light`（隐藏光源，无物品）、独立创造标签 `decor`；② 双面海报牌 `SignBlockEntity` 新字段：左右两套图片/比例/出口编号（`posterIndex2/posterName2/posterRatio/posterRatio2/exitCode/exitCode2/exitCorner/exitCorner2`）；③ 新 C2S 网络包 `ChevronNet`（诱导标角度）、`GantryNet`（龙门架保存）、`InfoScreenNet`（信息屏保存）；④ 新客户端界面/渲染器：`ChevronAngleEditScreen`、`GantryEditScreen`、`InfoScreenEditScreen`、`DecorRenderer`、`GantryRenderer`、`HighwayInfoScreenRenderer`、静态 VBO `DecorVbo`/`GantryVbo`/`SignVbo`、`TrafficLightRenderer` 的 shadowPassNow/irisInUse/subdivided/coneX；⑤ `PosterNet` 新消息 `SetPosterRatio`/`SetExit`/`PosterNet.SetPoster(pos,name,side,ratio)`/`ClientSync.requestMissing`；`PosterLibrary.revision()` 进贴图签名；`TrafficLightCopierItem` 可复制龙门架；⑥ `LastArm`（SavedData `lupai_last_arm`）记住红绿灯/龙门架/信息屏上次横杆长度（12-20 02:13 活源新增）；⑦ 资源：models/textures/blockstates/font/pinyin.tsv/lang 全量同步到 `hrsign-common/resources`（当前活源有效 307 个文件，15 个 `.bak` 构建排除）。**t11（1211 链）**：`hrsign-common/src/1211` + `hrsign-1211-fabric` + `hrsign-1211-sources.gradle` 预处理同步（1211 桶 38 个 java；core 的 8 个新 block / 3 个新 net / LastArm 由 fabric-1201 落 core）；MTR 4 个类 + `MTR_MAX_DY` 因 1211 无 MTR 跳过。产出 `hrsign-1211-fabric/build/libs/HRoadSIGN-0.1.2+mc1.21.1-fabric.jar`：5,822,115 B / 2026-12-20 03:10:25 / md5 `19381B8C588A8A5304DF8E641E882394`（BUILD SUCCESSFUL in 1m 12s）。未部署到任何游戏。 | ✅ BUILD_VER 68 及更早的牌面 jar 全部作废，需重编（双面海报牌取数/渲染 + 新方块体系）；BUILD_VER = 69 |
| 68（不+1） | 2026-12-14 05:01 | **t9：MTR 只拦单节公交 + 高度差兜底 + 修绿灯不走**。① `Train#trainCars > 1` ⇒ 不拦（两个 mixin 都加，反射读不到不直接放行）；② 新增 `mtr.max_height_diff`（默认 3.0）：轨道段中点 Y 与灯杆 Y 差超阈值 ⇒ 不算这个路口的停止线（治高架轻轨与地面道路 XZ 重合的误拦）；③ `claimStop` 占位加 10s 无条件释放（`Claim.bornMs`），修「前车被拦死后车永远停不了 / 绿灯不走」；④ `activeColorFor` 服务端分支改为先查 `TrafficPhaseCache`（`jn` 为空时用灯自身坐标查），不再因服务端算不出路口退回四相位；⑤ `/lupai mtr` 加四行：相位来源 / 因车厢数跳过 N 辆 / 因高度差跳过 M 次 / 占位表 K 条。文档 `docs/mtr-train-blocking.md` 附录 A + 新建 `RELEASE.md` | ✅ 05:01 之前的 jar 作废（重编重装）；BUILD_VER 不动（没碰取数/渲染） |
| 68+（不+1） | 2026-12-14 01:20 | **相位上报接到 1.20.1 Forge 活源 + 1.21.1 双端**（t8）。活源：新增 `data/TrafficPhaseCache`（与 core 同源）、`net/PhaseReportNet`（**Forge SimpleChannel 版**，活源没有 `api.Net`）、`client/traffic/PhaseReporter`、`TrafficPulseSignals.forEachActive`；`activeColorFor` 服务端分支改「缓存 → 车流桥 → 四相位」；`Lupai.java` 注册包；`ClientSetup` 静态块挂 tick + LoggingOut。1211 双端只加平台入口。**修两处坑**：① `syncLiveSources` 把活源 `data/TrafficPhaseCache.java` 同步进移植工程 → 与 core 撞「重复类」，已在 `hrsign-1211-sources.gradle` / `hrsign-1201-fabric/build.gradle` 加 exclude（模式要相对 from 根）；② `/lupai mtr` 的注入探测原来用 `startsWith("lupai$")`，Mixin 实际加了 `handler$xxx$` 前缀 → 误报「没挂上」，改 `contains`。**实机（dev 客户端单人世界）**：debug.log 有 `Mixing TrainStopLineMixin ... into mtr.data.Train` 与 `Mixing TrainServerSignalMixin ... into mtr.data.TrainServer`（Server thread），`/lupai mtr` 两行都「已注入」 | ✅ **01:20 之前的 jar 全部作废（要重编重装）**；BUILD_VER 不用动（不碰牌面取数/渲染） |
| 不变（未动活源） | 2026-12-14 01:06 | **车流相位客户端上报 → 服务端缓存**（t7，改的是 `hrsign-common/src/core` + `hrsign-1201-fabric`）：新增 `data/TrafficPhaseCache`（TTL 5s、多客户端取最近、20 格同轴最近邻兜底）、`net/PhaseReportNet`（C2S，包体只有基本类型，服务端不装车流也能解）、`client/traffic/PhaseReporter`（20 tick 节流、只报 2 秒内还在更新的路口）；`activeColorFor` 服务端分支改为「缓存 → 车流桥 → 四相位」；`/lupai signal`、`/lupai mtr` 多打一行「相位来源」。文档 `docs/phase-report-design.md` | ❌ 活源与 HZY 产物不变（BUILD_VER 不动）；Fabric 1.20.1 需重编 |
| 68+（不+1） | 2026-12-13 15:55 | **MTR 列车拦截三问题**（停太早 / 绿灯不走 / 前后穿模）。查明此前那条 mixin **从未应用过**（5 个会话日志里 0 次 `Mixing TrainServerSignalMixin`；那条 `should be specified in value` 是 `MixinInfo` 的 DEBUG 级提示，不是失败）。改动：新增 `TrainStopLineMixin`（注入 `mtr.data.Train#simulateTrain`，HEAD 限速 + RETURN 夹位，停车误差 <1 格）、`TrainServerSignalMixin` 改 `@Mixin(value=…)` 类常量且默认不干活、`MtrSignalRegistry` 重写（方向+垂距判据 / 每 tick 灯色缓存 / 停止线占位 / 超时兜底）、`/lupai mtr` 改成**直接扫 `getDeclaredMethods()` 里的 `lupai$` 方法**来自证注入。详见 `docs/mtr-train-blocking.md` | ✅ **15:55 之前的 jar 全部作废（要重编重装）**；BUILD_VER 不用动（没碰取数/渲染） |
| 68+ | 2026-12-12 04:03 | **警示立牌**几何改为「遍历 bbmodel 导出表」WarningSignModel.ELEMS（不再手写尺寸）；**改名卡顿**：渲染线程禁止就地重载→服务端 ticker 消费（8 tick）、沥青探测加缓存、贴图 key 回 BUILD_VER 只重画受影响牌；**版本语义拆分**：BUILD_VER 只读(代码版本) + dataRev 自动(数据版本) + cacheTag()；**改名不同步根治**：ticker 每 16 tick 嗅探路网文件（以前只有 fillContent 调 ensureLoaded，改名后没人检测→死锁） | ✅ **04:03 之前的全部作废** |
| 68 | 2026-12-12 02:45 | **警示立牌定稿**：两根竖杆贴着牌背、顶部横撑、贴地底脚；牌面 UV 只取贴图内容区（贴图补到 128×512 避免非 2 次幂被截）；朝向 180 - toYRot 修正镜像。**性能**：indDataFile 加 2 秒 TTL（原来是每次 ensureLoaded 都跑两遍 Files.walk，实测 Render thread 每帧一次、12-12-3.log 里 55397 次）；SignBlock 失败指数退避（10→160s）；liveJunctionY 加 NaN 负缓存；灯杆路名 ensureLoadedThrottled 全局 500ms | ✅ **02:45 之前的全部作废** |
| 66 | 2026-12-12 02:15 | **新增「施工警示立牌」方块** lupai:warning_sign：占 1 格、画 2 格高；正面用透明角色贴图（entityCutoutNoCull，否则透明区变黑块），背面和两根支撑腿用大牌主杆材质 metal.png（同目录 metal_n.png / metal_s.png 由 Oculus 自动接 PBR）。碰撞箱 0.69×1×0.22 | ✅ **02:15 之前的全部作废** |
| 65 | 2026-12-12 01:59 | **修致命卡顿**：setSurfaceProbe 在「同一个探针实例」时也清空了 loadedFp，导致<b>每秒重载路网 20~30 次</b>（日志里「路网按世界匹配成功」刷几百条，帧时间 1087 ms）。改成同实例直接返回；并把该日志限流为「真的换世界才打一次」 | ✅ **01:59 之前的全部作废** |
| 64 | 2026-12-12 01:47 | scanSegmentCrossings（几何补漏）的层过滤改用**沥青验证**：人民东路标成 y=137（实际是地面），与东二环差 48 格被纯 y 筛整个丢掉 | ✅ **01:47 之前的全部作废** |
| 63 | 2026-12-12 01:38 | 环线**允许跨一次象限**（北二环→东二环，沿线确实经过东二环×雨花大道的真实交叉）；SHORT_SEG_IGNORE=60 格内的「改名」当路网标注噪音，直接跨过去不计次数 | ✅ **01:38 之前的全部作废** |
| 62 | 2026-12-12 01:25 | **路口高度改为「用的时候现探」**：`findAll()` 是对整张路网一次跑完的，那一刻绝大多数路口所在区块都没加载、探不到沥青；改成 liveJunctionY() 在算某面牌时现探（+ 永久缓存）。放牌时脚下区块一定是加载的 | ✅ **01:25 之前的全部作废** |
| 61 | 2026-12-12 01:15 | **路口合并彻底去掉 y 判据**（路网 y 是 MTR 路径层、毫无参考价值）。改成「平面距离 ≤45 格；能探到沥青时再用沥青层校验，真差一层以上才分开」。修掉了「同一条东西向大道西段叫高穗大道(y=137)、东段叫北二环(y=96) 被拆成两个路口 → 地面组缺往西的腿 → 东/西两块牌内容一样」 | ✅ **01:15 之前的全部作废** |
| 60 | 2026-12-12 01:06 | 大牌找不到对应朝向时不再用 `panels.get(0)` 凑数，改为返回 null + 日志 | ✅ 已包含在 61 里 |
| 59 | 2026-12-12 01:02 | **`drive` 禁止沿环线绕圈**（北二环→南二环→东二环……绕到 1.5 km 外撞上 G1）；左右栏认「同一条路在路口两侧换了名字」；高速名补英文 `G1 Capital Expy.` | ✅ 已包含在 60 里 |
| 58 | 2026-12-12 00:42 | 灯杆路名牌语义改为「和小路牌相反」（牌面朝哪就显示那个方向的本路名），新增 `SignContent.roadNameAt()` | ✅ 已包含在 59 里 |
| 57 | 2026-12-12 00:34 | LOD 粗模完全按 `big.obj` 顶点实测（牌面 `Y 6.5~10.54`、底座 `Y -1.5~-0.5 / XZ ±0.4232`），**不补连接杆**（模型 Y 0~6.5 无顶点） | ✅ 已包含在 58 里 |
| 56 | 2026-12-12 00:11 | LOD 粗模尺寸按 big.obj 重画（杆子原来画成 8 格巨柱）；小牌不显示粗模 | ✅ 已包含在 57 里 |
| 55 | 2026-12-12 00:02 | `SignLodIndex.forget()` 原来全库零调用 → 拆掉的牌子永久残留（实测 187 条），远处画成一堆幽灵粗模。加 `purgeDead()` 定期清理已加载区块；灯箱改黑、背面改灰 | ✅ 已包含在 56 里 |
| 54 | 2026-12-11 23:25 | **首次生成优化**：模板分析（底色+面板矩形）按图片实例缓存（原来每次扫 419 万像素）；PNG 落盘改后台单线程 + 最低压缩 + 原子改名 | ✅ 已包含在 55 里 |
| 53 | 2026-12-11 23:18 | **放牌卡顿真因**：`SignCache` 文件名带「位置前缀」，内容相同的牌也会重绘+写盘+扫目录。改成只用内容哈希 | ✅ 已包含在 54 里 |
| 52 | 2026-12-11 23:09 | 沥青探测开销优化（Block 实例集合、可变坐标、找到即停）—— 有效但不是卡顿主因 | ✅ 已包含在 53 里 |
| 51 | 2026-12-11 19:54 | 小牌**侧立语义**修正：`wantAxis` 原来反了（朝南北却取南北向路），导致牌面左右印东西、写的却是南北向路名 | ✅ 已包含在 52 里 |
| 50 | 2026-12-11 19:27 | 小牌取数补传 `facing`（`smallAt(cx,cz)` 两参版永远按南北向找路名） | ✅ 已包含在 51 里 |
| 49 | 2026-12-11 18:57 | **路口合并阈值 95 → 45 格**（原先把相距 72 格的两个路口并成一个，牌面混进 220 米外的路名） | ✅ 已包含在 51 里 |
| 48 | 2026-12-11 18:26 | `BUILD_VER` 进路口缓存失效判据；采样点改路口中心；② 段三段兜底；`setBuildVer` 算完才写；层语义统一 | ✅ 已包含在 51 里 |
| 47 | 2026-12-11 17:52 | 加 `getTicker`：世界里已有的旧牌发现自己过期就重算（原来只有 `onPlace` 才重算） | ✅ 已包含在 51 里 |


## ⚠️ 改牌面内容 / 加新元素：必须同步改缓存 key

牌面是**画好之后缓存成 PNG** 的（`SignCache`），命中缓存就直接用，不会重画。
缓存 key 是一份「内容签名」，写在 `SignDataProvider` 里：

```java
// 大牌（bigTexture）
String key = "big|L22|" + theme + "|" + panel.current + "|" + panel.cross
        + "|" + panel.heading + "|" + fmtDist(panel.junctionDist)
        + "|" + describe(panel.ahead)
        + "|" + describe(panel.left) + "|" + describe(panel.right)
        + "|m" + be.isManualEdit() + "|" + be.getCustomText().hashCode();
```

**规矩**：

1. **往牌面上加任何新内容，就把那个字段加进 key。**
   否则老图 key 不变、直接命中，表现是「代码改了但牌面纹丝不动」，
   而且清缓存也不一定有用（key 还是同一个）。

   典型漏项：新增一个槽位（比如「出口编号」）、
   给已有槽位加个后缀（比如方向后面补「方向」二字）、
   换了字体/字号、换了底图但 theme 没变。

2. **改动版面结构（新增/移动/删掉某个槽位）时，把 `big|L22|` 的版本号 +1。**
   `L22` 就是这个用途。这样所有历史缓存一次性作废，不用手动删目录。

3. 小牌的 key 是 `small|L6|...`，同样规矩。

4. **不要用 howtogo 的数据指纹去整批清缓存。**
   那块逻辑（`SignCache.syncDataVersion`）现在只清内存里解码好的图，
   磁盘 PNG 一张都不删 —— 因为每块牌的 key 已经带全了内容，
   路网改动后没受影响的牌 key 不变，会自动复用。

---

## 缓存文件命名与去重

```
lupai_cache/<x>_<z>_<y>_<内容哈希8位>.png
```

- **位置前缀**让它能按「同一块牌」聚合；内容哈希区分版本
- 写完新图会调 `deleteOtherVersions()` 删掉同一位置的其它版本
  （之前不删，一块牌堆过 7 个历史版本）
- 另有 `MAX_FILES = 600` 的兜底：超了按 mtime 删最旧的
- 位置里的负号会换成 `m`，避免和 `_` 分隔符混淆

---

## ⚠️ ImageIO 必须关磁盘缓存

`Lupai` 构造器里有一行：

```java
javax.imageio.ImageIO.setUseCache(false);
```

**不能删**。默认 `useCache = true` 时，`ImageIO.write(img, "png", file)` 会先在系统
临时目录建一个 `FileCacheImageOutputStream`（`C:\Temp\+~JF*.tmp`），
一块大牌牌面 27 MB。JVM 崩溃退出时来不及清，实测堆到过 **45.6 GB**。
加任何新的图片编解码之前，也要保证这行已经执行过。

---

## 牌面数据存在哪

| 数据 | 位置 | 说明 |
|---|---|---|
| 手动编辑文字 | BE 的 NBT（`ManualEdit` / `CustomText`） | 删图片缓存不影响 |
| 自动算出的版面 | BE 的 NBT（`Layout` / `BuildVer`） | 有它就不依赖 howtogo |
| 牌面渲染结果 | `lupai_cache/*.png` | **可以随便删**，会按上面两个重建 |

手动数据和自动数据是**逐槽位合并**的（`applyCustomText`）：
手动只覆盖它改过的那几个槽，其余仍是自动值。

---

## 🚧 大路牌（LargeSign）槽位语义 —— **唯一权威定义，改之前先读这节**

> 2026-12-11 用户要求定死。之前因为理解偏差，左/右栏被改错过三次，
> 每次都是「以为在修 bug，其实在改语义」。**这一节没写到的行为，一律不许自己脑补。**

### 0. 一条铁律

**改任何一条判定逻辑，必须同时把 `SignContent.BUILD_VER` +1**（缓存 key `big|L<n>|` 也要跟着改），
否则旧牌子会继续吃缓存，你会以为代码没生效 —— 这一晚在这上面白跑了七八轮。

### 1. 牌面方向

| 概念 | 含义 |
|---|---|
| 方块 `FACING` | **牌面朝哪**（放置时 = 玩家朝向的反方向） |
| `dirIdx = (facing + 2) & 3` | 牌上那个方向字 / 箭头图的方向 = **来车行进方向** |
| `Panel.heading` | 同上，也是**来车行进方向** |

牌面朝北 ⟹ 站在北边往南看 ⟹ 显示「南 S」⟹ 整块牌讲的是「往南开的人」看到的。

### 2. 六个槽位

| 槽位 | 内容 | 数据来源 |
|---|---|---|
| `north` | 方向字（`南 S`）+ 箭头图 | 由 `facing` 推 |
| `top_name` + `top_dist` | **沿本路继续往前**，下一个路口的名字 + 距离 | `panel.ahead[0]` |
| `cross` | **本路口横穿过去那条路**（菱形里写的） | `panel.cross` |
| `left_name` + `left_dist` | **左转**之后，沿那条横穿路**往左**遇到的第一个交叉 | `panel.left[0]` |
| `right_name` + `right_dist` | **右转**之后，沿那条横穿路**往右**遇到的第一个交叉 | `panel.right[0]` |
| `bottom` | 再往后的第二个、第三个路口 | `panel.ahead[1]` / `[2]` |

### 3. ⚠️ 左/右栏到底写什么（这里错过三次）

**十字路口左转和右转上的是「同一条」横穿路** —— 就是菱形里写的那条。
所以：

```
菱形 = 高穗大道
左栏 = 沿高穗大道往「左」走，遇到的第一个交叉
右栏 = 沿高穗大道往「右」走，遇到的第一个交叉
```

**不是**「路口左边那条腿」「路口右边那条腿」分别是什么路。
选 left/right 出口时必须**限定在菱形那条路（`sameRoad(o.road, crossRoad)`）**，
不能只按「方位接近 ±90°」挑 —— 那样会挑到路口的其它腿。

左右栏写的是「**沿那条横穿路走遇到的第一个交叉**」，**不是横穿路本身的名字**。

### 3b. 🪧 小路牌（SmallSign）—— **侧立**语义，别把走向搞反

小牌是**侧立**在路边的：**牌面朝哪边，它服务的车流就跑在垂直于那个方向的那条路上。**

| 牌面朝向 `facing` | 立在什么路旁 | 牌面左右 = | 该取哪条路（`wantAxis`） |
|---|---|---|---|
| **朝南 / 朝北**（0 / 2） | **东西向**道路旁 | 东西 | **东西向**（`axis=2`） |
| **朝东 / 朝西**（1 / 3） | **南北向**道路旁 | 南北 | **南北向**（`axis=1`） |

- 布局模板同理：朝南北 → 左右是东西 → `"ew"`；朝东西 → 左右是南北 → `"ns"`
- ⚠ **`wantAxis` 曾经写反过**（朝南北却取南北向），于是牌面左右印着东西、写的却是南北向那条路的名字 —— 就是「方向反了」的直接来源
- ⚠ **`smallAt(x, z)` 必须带 `facing`**：两参版本默认 facing=0，服务端会永远按东西向去找路名
- 牌面左右方向字**印在模板图上**（`small_ew.png` / `small_ns.png`），所以「用哪个模板」必须和「取哪条路」严格一致，否则左右方向必然错

### 4. 距离与过滤
- **一律从路口中心起算**（不是从牌子，也不是从出口节点）
- 前方 / 左 / 右，**< 50 m 的条目一律丢掉**（那是本路改名后的延续段，不是路口）
- 前方列表必须先**按距离升序排序**再过滤
- 出口列表里，同一「路名 + 方位差 <25°」只保留一个

### 5. 分层（挡高架）—— 判据是**沥青层**，不是 y

> ⚠️⛔ **路网的 `segment.y` / `node.y` 不是世界高度。**
> `tools/howtogo2traffic.py` 开头就写着：那套数据是 **MTR 的路径层，和地形无关**。
> 本服实测：G1 高速市区实际 **84**，数据标 96/137；机场大道标成 92/130/137/148；
> `(-516,62)`（解放西路 × 机场大道）地面沥青 **65**，路网标 **130** —— 那是头顶的**地铁高架**。
> 用 y 判层就是在猜，永远会有地方猜错。

**唯一可信的判据：直接读世界里的 `yuushya:asphalt`**（悠夏模组，与车流识别同一套）。

| 项 | 做法 |
|---|---|
| 扫描起点 | **地表** `Heightmap.MOTION_BLOCKING`，取它和 `refY` 的较大者，往下扫 **128 格** |
| 牌子选层 | `AsphaltProbe.nearestLevel` —— 离牌子**最近**那层 |
| 路口选层 | `AsphaltProbe.lowestLevel` —— **最低**那层（上层高架不在路口） |
| 搜索半径 | 牌子 **±10** 圈（挂路边，路面常在 5~10 格外）；路口腿 **±3** 圈 |
| 无沥青回退 | 注册表没这方块 → 探测链关闭；连续 32 块牌探不到 → 判定该存档不用沥青铺路，退回「按牌子 y」 |

- 服务端 `SignBlock` 和客户端 `SignDataProvider` **都必须用探到的沥青 y**，
  客户端读的是服务端写进 BE 的那份，少传一处等于没改
- 路口高度在 `findAll()` 里用 `surfaceProbe.groundY(...)` **重算**（各腿中点取中位数），
  探不到才保持路网 y。⚠️ 不重算的话牌子按沥青（65）、路口按路网（130），差 65 格永远匹配不上
- `drive()` 里**节点级的腿不按 y 筛层**：`nodeSegs.get(node)` 拿到的段都挂在这个节点上，
  共享节点 = 真连通（高架从地面路口上方穿过时两边根本不共享节点，压根进不来）
- `scanSegmentCrossings`（几何补漏）**仍按 y 筛** —— 那里两边不共享节点，只有平面相交

### 6. 去重优先级

整块牌同一个路名只出现一次，顺序：

```
本路 current  →  菱形 cross  →  前方 ahead  →  左 left  →  右 right
```

（`dedupe()`，用 `roadBase` 比「主体名」，`中央北路` 和 `中央南路` 会被视为同一条）

⚠️ **dedupe 会让「前方」抢先占掉路名**：实测左栏本该是「幸福巷/400」，只因
`ahead` 里已经有幸福巷，就被删掉，剩下的「中央北路/400」浮上来当左栏。
排查左右栏「出现完全不相干的路名」时，**先看 ahead 是不是把它吃掉了**。

#### 命名铁律（这几条错一次就要重来）

| 规则 | 为什么 |
|---|---|
| **「××辅路」是真实的一条路**，`effectiveNames` 统计路口时必须算 | 被当噪声排除后，「新雨路 × 西二环辅路」被判成只有 1 条路 → 地面路口**整个消失** → 牌子落到 25 格外的**高架环岛**上，本路名印成高架层的路。实测一次救回 13 个路口、方向错位 5→2 |
| 但**主路和辅路不是同一条路**（`sameRoad` 里用 `isAux` 分开） | 否则 drive 能从主路无条件转进辅路、再沿辅路反向开几百米，左栏于是取到反方向的路 |
| **「××环岛」并入主路**（`roadBase` / `mainRoadOf` 剥「环岛」） | 环岛是路口本身，不是路名。不剥就会印出「本路＝西二环环岛」，而且环岛出口接回本路时被当成「前方的新路」→ 前方写着本路名 |
| **菱形兜底必须排除名字含「高速」的段** | 高速在平面上常正压在地面路正上方，还离得更近。实测 1 格外就是 G1 高架，真正的雨花大道在 517 格外 |
| 菱形的层容差用 **`CROSS_LEVEL_TOL=20`**，不用 `SAME_LEVEL_TOL=5` | 那是「菱形为空」的最后兜底，宁可认下一条同属地面但 y 差十几格的路。实测新雨路 y=74、路口段 y=92，差 18 格，用 5 会判死、菱形空白 |

### 7. 出口三元组（出口段 / 出发节点 / 方位）

`junctionExits` 里这三者**必须同源**，这是反复出 bug 的地方：

- `drive(exitNode, seg, ...)` 用 `seg.other(exitNode)` 决定从哪一端出发
- `e.deg` 必须用**同一个 exitNode** 算方位，不能用原路口节点
- 穿透无名段时 `exitNode = far`（hop 挂在 far 上）

✅ **「左栏写成中央北路 400m」已修（2026-12-11）**，真因不是方位算错，是下面 4 条：

1. **辅路冒充主路**：`mainRoadOf` 把「××辅路」剥成「××」，去重时撞车，谁先谁赢 →
   辅路出口顶掉了主路出口。辅路段 parallel 主路、几百米无节点，drive 沿它跑会把
   平行的主路和附近的横穿路**一次性全扫进来**，距离挤在同一个数上。
   修：`isAux()` 判辅路，去重时**主路胜出**；`sameRoad` 里主路/辅路**不互认**
2. **穿透距离是假的**：`probeNamedRoads` 只返回路名，调用方一律用「cum + 第一跳长度」，
   4 跳外几百米的路名全被记成很近 → 改成返回真实累计路径，并给穿透总长封顶 80 格
3. **环岛接管路名**：走环岛段时 `cur` 变成「××环岛」，出环岛认不回原路 →
   环岛段不再接管 `cur`，`roadBase`/`mainRoadOf` 也把「环岛」并入主路
4. **长无名段被当连接段**：一条 920 格的无名段（其实是地面雨花大道）穿透到 920 格外，
   把「政修路」当成这个丁字口的出口。修：>60 格的无名段**本身作为一条腿**，
   名字按**共线推断**（同一直线上最近的有名段）。⚠️ 共线也推不出时**不能丢**，
   要退回穿透 —— 丢了会让靠它凑腿的路口整块牌都不出

### 8. 数据事实（省得重新查）

- 路网：`config/howtogo/<space>/minecraft_overworld.json`
- ⚠️ **`sp_` = 单机，`mp_` = 联机，是两套数据。** 用户实际在玩的是
  `sp__EDU__wo_huang`（世界名 `[EDU]我黄`，存档目录 `saves\SKIsXZvIFwA=`，
  **目录名是 base64，不是世界名**）。`mp_hzymtr.space` 是联机那份。
  两者路口层面等价，但**测试请优先用 `sp__EDU__wo_huang`**
- `howtogo/mp_hzymtr.space/` 下那份 1030 节点是**旧的**，别用
- 沥青方块：**`yuushya:asphalt`**（另有 `asphalt_pbr`；
  `createdieselgenerators:asphalt_block` 也存在，探针都认）。
  标线 `yuushya:road_marking` **不算**高度基准（部分带厚度，会把那列垫高一格）
- **y 值不可信**（见第 5 节）。实测：主线城市路面沥青多在 **65~70**；
  `(-516,62)` 地面 65 / 地铁高架 130；`(160,-610)` 沥青 70
- `东方红环岛` 四段接 `东方红路`（南北）和 `人民东路`（东西）
- `(-516,62)` = 解放西路 × 机场大道；`(-1636,318)` = 新雨路 × **西二环辅路**
  （y=74，共享节点 928）；`(-1640,319)` 是它 25 格外的**高架环岛**，别混

### 9. 离线验证工具

```powershell
$gson=(Get-ChildItem "$env:USERPROFILE\.gradle\caches\modules-2\files-2.1\com.google.code.gson\gson\2.10" -Recurse -Filter 'gson-2.10.jar' | Select -First 1).FullName
$cp="build\classes\java\main;$gson"
# 看某个坐标附近所有路口、每个朝向面板的四个槽位
java -cp $cp com.hzy.lupai.data.JunctionDump <路网json> <x> <z>
# 加 -Dlupai.trace=true 会打印 drive() 走过的每一步
```

⚠️ 离线跑**没有 Level，探针为 null** → 一律用路网 y、保持旧行为。
所以「沥青定层」只能靠下面两个脚本验，不能靠 JunctionDump。

```powershell
$saves='C:\minecraftje\.minecraft\versions\HZYMTR\saves\SKIsXZvIFwA='   # [EDU]我黄
# 1) 某列每层是什么方块（验证「这里到底有没有沥青」）
python tools\probe_column.py $saves <x> <z> [yTop] [yBottom]
# 2) 某位置周围找沥青层
python tools\probe_column.py $saves --road <x> <z> [半径]
# 3) 模拟 Java 的 probeJunctionY：各腿中点探沥青 → 重算后的路口高度
python tools\probe_junction.py $saves <路网json> <x> <z>
```

**全量回归**（语义 + 几何方向）：

```powershell
python tools_semantic_check.py <dump.txt> <路网json>    # 规则违规应为 0
python tools_dir_check.py <dump.txt> <路网json>         # 方向错位，当前基线 2 处
```

⚠️ 这两个在**项目根目录**（文件名带 `tools_` 前缀）；`probe_*.py` 在 `tools\` 下。

**这块牌（(149,72,-653) 朝南）的基准答案**（2026-12-11 定稿）：

```
本路 东方红路 | 菱形 高穗大道 | 前方 幸福巷 115m | 底部 人民东路 328m
左 黄远大道 398m | 右 中央北路 288m
```

---

## 构建环境

- Forge 47.4.15，JDK 17 构建 / Gradle 8.14
- 构建命令：`gradlew.bat build --console=plain`
- **`exit code: 1` 是正常的**（沙箱里 gradle 的 File watcher 线程报 `error = 5`），
  以 `BUILD SUCCESSFUL` 和 `build/libs/*.jar` 是否产出为准
- ⚠️ 不要在 dev 客户端运行时 `build`：jar 里的资源被占用会导致
  `Could not add file ... to ZIP`，先 `quit` 再构建
- 覆盖文件用 `[System.IO.File]::WriteAllText(path, text, (New-Object System.Text.UTF8Encoding($false)))`，
  PowerShell 的 `Set-Content -Encoding UTF8` 会写 BOM，javac 报「非法字符 '\ufeff'」

---

## 部署

用户已授权：编译好直接替换，不用问。

```
C:\minecraftje\.minecraft\versions\HZYMTR\mods\lupai-0.1.0.jar
```

**替换前先删同 modId 的旧 jar**（历史上出现过 `HZYRoadSIGN-0.1.0.jar` 和
`lupai-0.1.0.jar` 并存，两个都是 `modId=lupai`）。

---

## 红绿灯 / 信号

- **纯朝向判断，不查路网**。`isNorthSouthGroup()`：`facing & 3` 是 0/2 →
  横杆沿 X → 管南北；1/3 → 横杆沿 Z → 管东西。
- 四相位 72 秒：南北直行 20 → 黄 3 → 南北左转 10 → 黄 3 → 东西直行 20 → 黄 3 →
  东西左转 10 → 黄 3。
- 同一套相位用在 `TrafficLightBlockEntity.activeColorFor`、
  `TrafficLightLodRenderer.signalRgb`、远景车流的 `isRed` 三处，**改一处要同步另外两处**。

---

## 🚂 MTR 列车拦截（让列车守红绿灯）

**只看这一句判断当前状态**：进世界跑 `/lupai mtr`，两行都要是 `已注入`。

| 事实 | 别记错 |
|---|---|
| `mtr.data.TrainServer` 是**服务端独有**类 | 联机时客户端日志**永远**不会出现 `Mixing TrainServerSignalMixin`，要去服务端 log 看；`mtr.data.Train` 客户端也有，那条最容易拿到证据 |
| 日志里 `@Mixin target … should be specified in value` | 是 `MixinInfo` 的 **DEBUG 提示**（建议用 `value=`），**不是失败**。别再当线索查 |
| `TrainServer`/`Train` 没有 `tick()`，也没有 `stopped` 字段 | 每 tick 唯一入口是 `Train#simulateTrain(Level,float,Depot)`。想控车速就注它，别去找 tick |
| `isRailBlocked(int)` 的 index = 车头前方**一个 spacing** | 用它拦灯必然早一个车距。精停走 `TrainStopLineMixin`（`precise_stop=true`），两者**二选一** |
| 配置是 `ModConfig.Type.CLIENT` | 专用服务器不读这份 toml，`.get()` 会抛异常。列车侧必须走 `LupaiConfig.mtrXxx()`（带 1 秒缓存 + 默认值兜底） |

完整根因、几何口径、验收方法与已知限制见 **`docs/mtr-train-blocking.md`**。

---

## 远景车流（TrafficPulse）适配

`libs/trafficpulse-voxy-0.5.6.jar` 是一个改过的第三方 jar（原版在
`libs/trafficpulse-0.5.6.jar`），改动都靠 `tools/howtogo2traffic.py` +
`src/trafficExt/tools/PatchTraffic.java` 生成，**不要直接手改 jar**：

1. 去掉 `mods.toml` 里的 `distanthorizons` 强制依赖
2. 清空 `heishan_traffic.mixins.json` 的 client 列表（它自己的三个 DH mixin）
3. 从 DH jar 提取 17 个 API 类塞进去
   （`TrafficClient` 类加载阶段就要解析 `IBindable` 等，**漏了必崩**）
4. 放入 `heishan/traffic/LupaiBridge` + `LupaiStopFilter`（`src/trafficExt`）
5. ASM 三处：
   - `WorldVehicleRenderer.draw` 的 `vehicles` 调用 → `LupaiStopFilter.vehicles`
   - `HelianVehicles.draw` 清空（它在没有 DH 时矩阵是错的，车会跟着视角转）
   - `TrafficClient.trafficRange` → `视距 * 4`（原逻辑没有 DH 就只画到视距）

**lupai 侧**：`TrafficPulseRenderHook` 用 Forge 事件驱动
（`AFTER_SKY` 递矩阵 + 推灯杆快照，`AFTER_LEVEL` 让它画车）。

⚠️ `AFTER_SKY` 时 `LevelRenderer` 已经把 pose 平移过 `-camPos`，
必须**加回去**再传给车流，否则所有车会压成一个点、跟着视角转。

---

## 不要动的东西

- `metal.png` / `metal_s.png` / `metal_n.png` 和 `SignRenderer` 的牌面逻辑 ——
  大路牌依赖它们，改了会回归
- `pole.obj` / `light_body.obj` 的模型尺寸常量（`ARM_Y`、`PoleRadius` 等）
  和 `TrafficLightBlockEntity` 里的几何常量是配套的，改一边要同步另一边

---

## 📜 许可（代码 / 资源分离）

**这是对整个工程有约束力的一节，改代码或加资源之前先读。**

| 部分 | 许可 | 文件 |
|---|---|---|
| **代码**：`*.java`、`build.gradle`、`settings.gradle`、`gradle.properties`、`*.md`、脚本 | **AGPL-3.0** | `LICENSE` |
| **视觉 / 音频 / 美术资源**：`*.png`、`*.obj`、`*.mtl`、`*.json`（models/blockstates）、`*.ttf`、`*.ogg`、`*.wav`、截图与渲染图 | **ARR（All Rights Reserved）** | `LICENSE-ASSETS.md` |

**规矩**：

1. **新增文件先归属**：`.java` 等代码走 AGPL；`.png/.obj/.mtl/.ttf/.ogg` 等资源走 ARR。不确定时按"资源 ARR"处理更安全。
2. **不要因为 AGPL 就把资源当开源**：AGPL 只覆盖代码。资源虽然随仓库公开（源码可读义务），但**不授权**再分发、修改、商用、提取另用、训练模型。
3. **整合包收录**：未修改的官方 jar 整体收录允许；从中提取资源另作他用不允许。
4. **修改 `gradle.properties` 的 `mod_license`** 时，保持 `AGPL-3.0`（这是 mods.toml / fabric.mod.json 里的代码许可声明）。
5. 想放松资源许可（比如换成 CC-BY）必须由作者本人决定，agent 不得擅自改。

- AGPL-3.0 全文：仓库根 `LICENSE`（34 KB，来自 gnu.org）
- 资源 ARR 说明：仓库根 `LICENSE-ASSETS.md`

## 📦📦 构建产物命名（**铁律**，2026-12-12 定，改之前先读完这一节）

### 唯一正确的文件名

```
HRoadSIGN-0.1.0-1.20.1forge.jar
```

结构是：`<产品名>-<mod语义版本>-<MC版本><加载器>`

| 段 | 值 | 说明 |
|---|---|---|
| 产品名 | `HRoadSIGN` | 固定，不要改 |
| mod 语义版本 | `0.1.0` | 功能版本，改动 jar 内容就考虑 +1 |
| MC 版本 | `1.20.1` | **必须和 `minecraft_version` 一致** |
| 加载器 | `forge` | 本工程是 Forge |

### 三个字段各管一段，谁都别越界

```properties
mod_archive_name=HRoadSIGN-0.1.0-1.20.1forge   # 只决定 jar 文件名
mod_version=0.1.0                              # 只决定 mods.toml 的 version 字段
mod_name=HRoadSIGN                             # 只决定 mods.toml 的 displayName
```

`build.gradle` 里对应两行（**第二行不能省**）：

```groovy
base { archivesName = findProperty('mod_archive_name') ?: mod_id }
jar  { archiveFileName = "${findProperty('mod_archive_name') ?: mod_id}.jar" }
```

没有 `archiveFileName` 那行，gradle 会把 version 再拼一次，产物变成
`HRoadSIGN-0.1.0-1.20.1forge-0.1.0.jar`（版本重复），部署脚本和别的团队会拷错文件。

### 🚫 绝对不要做的事

1. **不要把游戏版本塞进 `mod_version`。**
   写 `mod_version=0.1.0-1.20.1forge` 会让 `mods.toml` 里出现
   `version="0.1.0-1.20.1forge"` —— 那是「mod 版本」字段，塞游戏版本语义就错了。
   （这个错犯过一次，已改回来。）

2. **不要手改 `build/libs` 里的文件名。**
   名字由 `gradle.properties` 决定；手改会在下次构建时消失，还会让部署拷到旧文件。

3. **不要在 mods 目录留多个 HRoadSIGN jar。**
   `.bak` / 旧名必须挪出 mods 目录。同一个 modId 有两个 jar 会被 Forge 判
   duplicate modId 而**启动失败**。

4. **不要用 `+mc1.20.1-forge` 这种写法。**
   已统一为 `-1.20.1forge`。别的团队若产出 `+mc` 风格，一律改名成本工程格式再进 mods。

### 换 MC 版本时改哪里

```
gradle.properties:  minecraft_version=1.20.1
                    mod_archive_name=HRoadSIGN-0.1.0-<新版本><加载器>
build.gradle:       minecraft { ... } 里的 forge 版本
```

**`mod_version` 不需要跟着动**，除非功能版本也变了。

### 部署检查清单（每次都过一遍）

1. `gradlew build` → `BUILD SUCCESSFUL`，且 `build/libs` 里**只有一个** jar
2. 核对产物名 == `HRoadSIGN-<版本>-<MC><加载器>.jar`
3. `mods` 目录里**删掉**所有旧名 / `.bak` / `+mc` 风格的 HRoadSIGN jar
4. 拷入新 jar
5. 校验 `mods.toml` 的 `version` 是干净语义版本（`0.1.0`，不是 `0.1.0-1.20.1forge`）
6. **看游戏进程的 `StartTime`**：比 jar 新才说明已加载新版，否则提醒用户重启


---

## 📦 项目状态（2026-12-14 · 0.1.1）

> 这一节是**当前现状的唯一权威**。改代码前先看这里，别信旧文档里的历史描述。

### 版本与产物

- **版本**：`mod_version=0.1.1`（六格统一）；1.20.1-Forge 的 `mod_archive_name=HRoadSIGN-0.1.1-1.20.1forge`
- **BUILD_VER = 68**（牌面缓存签名 `|v68`，六格一致）
- **六格**：1.19.2 / 1.20.1 / 1.21.1 × Forge / Fabric
  - 1.20.1-Forge = `HZY Road Signs`（活源，不编译共享源）
  - 1.20.1-Fabric = `hrsign-1201-fabric`（core + src/1201）
  - 1.19.2 双端 = `hrsign-1192-*`（core + src/1192，**生成产物**）
  - 1.21.1 双端 = `hrsign-1211-*`（core + src/1211，**生成产物**）

### 第三方集成现状（2026-12-14 核实）

| 集成 | 1.19.2-F | 1.19.2-Fab | 1.20.1-F | 1.20.1-Fab | 1.21.1-F | 1.21.1-Fab |
|---|---|---|---|---|---|---|
| **MTR 桥接** | ❌ | ❌ | ✅ 3.x | ❌ | ❌ | ❌ |
| **黑山车流** | ❌ | ❌ | ✅ | ✅ | ❌ | ✅ |

- **MTR 必须是 3.x**（4.x 包名迁到 `org.mtr.*`，`mtr.data.TrainServer` 不存在）
- **1.21.1 有车流 Fabric 版但没有 Forge 版**（车流 1.21.1 只发 Fabric/NeoForge）

### 近期重大改动（0.1.1）

1. **MTR 列车拦截重写**（`TrainServerSignalMixin` + `TrainStopLineMixin`）
   - 旧实现从未生效：`TrainServer` 在集成服务器进程内加载，但 5 个历史会话里**没触发到**（没有已发车列车）
   - 注入点从 `isRailBlocked` 扩展到 `Train#simulateTrain`（MTR 3.6.7.1 没有 `tick()`/`stopped`）
   - 停车点 = 灯在轨道段上的投影；绿灯恢复 + 20s 超时兜底；`claimStop` 防前后车穿模
   - 配置从 `ModConfig.Type.CLIENT` 改成 `LupaiConfig.mtrXxx()`（专用服务器 `.get()` 会抛异常）
   - 实机证据：`[Server thread] Mixing TrainServerSignalMixin into mtr.data.TrainServer`
2. **灯箱贴图修复**（`TrafficLightRenderer` + `ObjModel`）
   - 根因：`drawPendingBodies()` 的 `drawWithShader` **漏设纹理 uniform** → 灯箱拿了杆件的浅灰贴图
   - 次因：`light_body.obj` 12-12 改版后丢了 `vn`（法线），`bake()` 兜底 `(0,1,0)` 导致所有面按"朝上"受光
   - 修法：补 `setShaderTexture`；`ObjModel.bake()` 面缺 vn 时用叉积算面法线 + **朝外修正**（52.9% 面绕序朝内）
3. **车流相位上报 → 服务端**（`TrafficPhaseCache` + `PhaseReportNet` + `PhaseReporter`）
   - 客户端（装了车流的）每 20 tick 上报路口相位；服务端缓存 TTL 5s
   - `activeColorFor` 服务端分支：缓存 → 车流桥 → 四相位；MTR 列车与灯同源
   - 坐标兜底 20 格同轴最近邻；多客户端「最近看到的赢」
4. **警示立牌** `warning_sign`（新方块，六格全含）
5. **临时文件治理**：字体改 File 加载（零产生）+ 按量清理（>200 个或 >2GB）+ 退出清理 + 60s 重设 `setImageIO.useCache(false)`
   - 根因是 **MTR 的字体缓存**（`mtr/Patreon.class` 会覆盖全局 `setUseCache`）
6. **快照漂移修复 D1-D5**：幽灵清理 `purgeDead`、灯杆路名 `roadNameAt`、缓存签名 `|v`、LOD 粗模包围盒、灯箱黑壳

### 发布

- GitHub：`hzyzhzy/HRoadSIGN`，tag `v0.1.0`、`v0.1.1`、**`v0.1.3`**（0.1.2 未打 tag）。0.1.3：commit `3377e06`（AGENTS / RELEASE.md / docs/0.1.3-test-report.md + 4 截图），`main` 与 `master` 均指向它；Release `v0.1.3` id 489596246（https://github.com/hzyzhzy/HRoadSIGN/releases/tag/v0.1.3），6 个 jar asset 已上传，API 回读的 sha256 与本地一致
- CurseForge：项目 1883636（HRoadSIGN）——2026-12-20 t17 经 Edge Authors 后台逐个 Add File 上传 0.1.3 六格（每个都是 Environment=Client+Server、Release Type=Release、Publish automatically once approved）。10:03 状态：**5 个 Approved**（1.21.1-fabric / 1.21.1-neoforge / 1.20.1-forge / 1.20.1-fabric / 1.19.2-forge），**1.19.2-fabric = Scanning For Malware**（刚传完 ~2 分钟，等 CurseForge 流水线转 Approved）
- **0.1.4（t21，2026-12-21）**：**GitHub**：commit `56020fa`（"release 0.1.4: 道路标牌/城市灯/道路测绘/OctaLod + 0.1.4 测试报告与发布文档"，288 files；被 tag `v0.1.4` 指向），推送后 `main` / `master` = `56020fa`；annotated tag **`v0.1.4`**（tag object `6b82b927…`）。**Release `v0.1.4` id 490562368**（https://github.com/hzyzhzy/HRoadSIGN/releases/tag/v0.1.4），draft=false，6 个 jar asset 全部 uploaded，API 回读 sha256 与本地 `SHA256SUMS.txt` 逐条一致。**CurseForge**：项目 1883636，经 Edge Authors 后台六个 Add File 逐个上传 0.1.4 六格（每个 Environment=Client+Server、Release Type=Release、Publish automatically once approved、带 changelog）—— 2026-12-21 10:14 刷新状态：**5 个 Approved**（1.21.1-fabric / 1.20.1-forge / 1.20.1-fabric / 1.19.2-forge / 1.19.2-fabric）+ **1 个 Under Review**（`HRoadSIGN-0.1.4-mc1.21.1-neoforge.jar`，最后上传，等审核）。未部署用户游戏（t21 只打包/上传，不碰 HZYMTR）。
- **0.1.5（t29，2026-12-25/26）**：**GitHub**：commit `25902f7`（"release 0.1.5: CopperText 铜字 / LampPlacer 路灯批量摆放 / RoadSign 系列更新 + 1.19.2-Forge 平台层补齐 + 0.1.5 测试报告与发布文档"，489 files，+17997/−1666；被 tag `v0.1.5` 指向），推送后 `main` / `master` = `25902f7`；annotated tag **`v0.1.5`**（tag object `7f5fdbb7…`）。**Release `v0.1.5` id 497439470**（https://github.com/hzyzhzy/HRoadSIGN/releases/tag/v0.1.5），draft=false，6 个 jar asset 全部 uploaded，API 回读 digest 与本地 `SHA256SUMS.txt` 逐条一致。**CurseForge**：项目 1883636，经 Edge Authors 后台六个 Add File 逐个上传 0.1.5 六格（每个 Environment=Client+Server、Release Type=Release、Publish automatically once approved、带 changelog；attempt 1 传前 4 格 + attempt 2 续传 1.21.1-fabric / 1.21.1-neoforge）—— 2026-12-26 00:27 刷新状态：**4 个 Approved**（1.20.1-fabric / 1.20.1-forge / 1.19.2-forge / 1.19.2-fabric）+ **1 个 Under Review**（`HRoadSIGN-0.1.5+mc1.21.1-fabric.jar`）+ **1 个 Processing File**（`HRoadSIGN-0.1.5-mc1.21.1-neoforge.jar`，最后上传，等流水线处理）。⚠ t29 重编三格（1.20.1-Fabric / 1.21.1-Fabric / 1.21.1-NeoForge，含 core RoadSignBlock 21:34:41 最后改动）→ 发布指纹为 2036e382… / 7860a5c5… / 165b8e69…；1.19.2 双端与 1.20.1-Forge 指纹同 t28（1.20.1-Forge 用 21:55:43 最新版 655beba1…）。未部署用户游戏（t29 只打包/上传，不碰 HZYMTR）。
- **0.1.6（t33，2026-12-28）**：**GitHub**：commit `5fad140`（"release 0.1.6: 四地区小牌 RegionalSign / CopperText 做旧 / RoadGeometry·RoadCurve·RoadVehicleMixin / FontLibrary Roadgeek + 0.1.6 测试报告与发布文档"，198 files，+8017/−1307；被 tag `v0.1.6` 指向），推送后 `main` / `master` = `5fad140`；annotated tag **`v0.1.6`**（tag object `ed47a51b…`）。**Release `v0.1.6` id 500269144**（https://github.com/hzyzhzy/HRoadSIGN/releases/tag/v0.1.6），draft=false，6 个 jar asset 全部 uploaded，API 回读 digest 与本地 `SHA256SUMS.txt` 逐条一致。**CurseForge**：项目 1883636，经 Edge Authors 后台六个 Add File 逐个上传 0.1.6 六格（每个 Environment=Client+Server、Release Type=Release、Publish automatically once approved、带 changelog）—— 2026-12-28 11:26 列表：**3 个 Approved**（1.20.1-fabric / 1.19.2-forge / 1.19.2-fabric）+ **1 个 Under Review**（`HRoadSIGN-0.1.6+mc1.21.1-fabric.jar`，7 分钟前）+ **1 个 Processing File**（`HRoadSIGN-0.1.6-mc1.21.1-neoforge.jar`，刚上传）+ 1.20.1-forge（19 分钟前；该行状态被悬停 tooltip 遮挡未直接读到，11:19 截图时为 Under Review，同批 1.20.1-fabric 已转 Approved）。**t33 未重编任何格**：六格 jar 均晚于对应源，`-VerifyOnly` 一次通过 exit 0、六格 `|v71`；脚本改 0.1.6 / Expected 71。⚠ 文档写明 1.21.1-NeoForge dev runClient 仍无法加载（根因 build.gradle runtime classpath 缺 `LupaiConfig`，未修、生产 jar 未实机、不声称已修）。未部署用户游戏（t33 只打包/上传，不碰 HZYMTR）。
- 历史：0.1.0 / 0.1.1 / 0.1.3 / 0.1.4 / 0.1.5 已发 GitHub + CurseForge（0.1.3/0.1.4/0.1.5 详见上三行）
- 本地发布包：`C:\Users\hzy\mcstudio\release\` —— **0.1.6 六格**（1.19.2-forge/fabric、1.20.1-forge/fabric、1.21.1-fabric、**1.21.1-neoforge**；六 jar + SHA256SUMS + RELEASE.md + DEPLOY + `rebuild-and-pack.ps1` / `check-buildver.ps1`），2026-12-28 t33 刷新，判据全过（`|v71`），未重编

### 已知限制

- 1.19.2-Fabric 无创造标签（`field_7921` 是 final）→ 用 `/give`
- 1.21.1-Forge 标 beta
- 灯箱白边框（`frame_round.png`）是设计，不是 bug
- 车流红灯拦车已代码验证，**「停准 + 绿灯起步 + 不穿模」三项需在真实 MTR 存档确认**

---

## 0.1.2 → 0.1.3 构建与发布进度（2026-12-20）

**0.1.3 收尾状态（t16/t17 后更新）**：
- 六格 0.1.3 已全部构建（t12/t14/t15）：1.19.2-Forge 6,656,051 B / 1.19.2-Fabric 6,862,291 B / 1.20.1-Forge 6,664,074 B / 1.20.1-Fabric 5,891,628 B / 1.21.1-Fabric 6,666,435 B / 1.21.1-NeoForge 6,660,336 B（均 `|v69`）。
- 测试（t16）：只有 1.20.1-Forge dev 实机 PASS；其余 5 格仅静态核验（含 1.21.1-NeoForge 从未启动）。见 `docs/0.1.3-test-report.md`。
- 发布包（t17）：`release/` 已刷新为 0.1.3 六格；`release/1.21.1-forge/` 已移除，新 `release/1.21.1-neoforge/`；`SHA256SUMS.txt` 已重算；`release/RELEASE.md` 为 0.1.3 版；仓库根 `RELEASE.md` 已更新。**GitHub Release v0.1.3 已发**（tag v0.1.3 → commit `3377e06`，6 个 jar asset，id 489596246）；**CurseForge 0.1.3 六格已提交**（2026-12-20 10:03：5 个 Approved，1.19.2-Fabric 处于 Scanning For Malware）。均**未部署到用户 HZYMTR 实例**。
- **以下为 0.1.2 阶段的原始记录（历史）**：


- 活源 0.1.2（**BUILD_VER 69**）在 12-18 ~ 12-20 持续开发：新增 20 个类（`DecorBlock`/`GantryBlock`/`HighwayInfoScreenBlock`/`LampLightBlock`/`RoadStudBlock` + 渲染器/GUI + `ChevronNet`/`GantryNet`/`InfoScreenNet`）、111 个新资源、`LastArm`（横杆长度持久化，12-20 02:13）、`metal_pole` 贴图（02:26）。
- **03:05–03:08 的后继开发（`GantryEditScreen` 大改 + 新增 `GantrySignEditorScreen` 22KB）不纳入本次 0.1.2**，留待下一版。
- 已构建的 0.1.2 jar：
  - **1.20.1-Forge**：`build/libs/HRoadSIGN-0.1.2-1.20.1forge.jar` 5,804,089 B @12-20 02:23:36（活源快照）
  - **1.21.1-Fabric**：`hrsign-1211-fabric/build/libs/HRoadSIGN-0.1.2+mc1.21.1-fabric.jar` 5,822,115 B @12-20 03:10:25，md5 `19381b8c588a8a5304df8e641e882394`（含 `metal_pole` 贴图；不含 03:05+ 新编辑器；|v69）
- **待完成**：1.20.1-Fabric + 1.19.2 双端（fabric-1201，t10）；1.21.1-NeoForge 新工程（forge-1201，t12）；howtogo-connect（问道互联）共建模式路网适配（forge-1201，t13）。
- 实机测试、打包、上传（CurseForge / GitHub）待六格齐后做。

---

## 渲染陷阱：顶点绕序（已踩多次，2026-12-20）

- **朝 +Z 的面 / 扇形正面必须逆时针（CCW，从 +Z 方向看）**。Oculus / Iris 光影的 `gbuffers_entities` 在 `!gl_FrontFacing` 时会翻转法线，光照反向 → 面发暗；而 `entityCutoutNoCull` 不剔除背面，无光影时看不出来，只有开光影才暴露，排查很费时。
- 常见来源：用图像像素坐标（y 向下）按 `θ = +2πk/n` 生成轮廓，转成世界坐标（y 向上：`o.y = 0.5 - py/H`）后点序变成顺时针。把角度取负（`θ = -2πk/n`）或反转点序即可，点集/UV 不变。
- 扇形三角化统一按 `中心 → p[i] → p[i+1]` 写顶点。
- 新增任何程序化几何（圆牌、多边形标牌、VBO 烘焙面片）后先做一次绕序检查：对朝 +Z 的面取前三个顶点算 `(p1-p0) × (p2-p0)`，z 分量必须 > 0；朝 -Z 的背面相反。
- 已发生：灯杆圆形标志牌（`RoadSignShapes.iconOutline` 的 shape==0 理想圆）2026-12-20 开光影整牌偏暗，三角/八角/抓拍牌/路名牌都正常；根因是圆形轮廓 CW（`th = +2πk/nc`），改为 `th = -2πk/nc` 修复（提交 `8135072`）。
