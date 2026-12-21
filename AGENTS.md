## 🚦 当前状态（改代码前先看这里）

- **当前有效构建**：`HRoadSIGN-0.1.0-1.20.1forge.jar` / `BUILD_VER=68`（含 dataRev 自动版本）/ **2026-12-13 03:19:06**
- **改路网取数逻辑必须 BUILD_VER +1 并重新部署**，否则旧牌不会重算；游戏里改名则由 dataRev 自动处理，不需要动 BUILD_VER。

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
- 历史：0.1.0 / 0.1.1 / 0.1.3 已发 GitHub + CurseForge（0.1.3 详见上两行）
- 本地发布包：`C:\Users\hzy\mcstudio\release\` —— **0.1.4 六格**（1.19.2-forge/fabric、1.20.1-forge/fabric、1.21.1-fabric、**1.21.1-neoforge**；六 jar + SHA256SUMS + RELEASE.md + DEPLOY + `rebuild-and-pack.ps1` / `check-buildver.ps1`），2026-12-21 t21 刷新，判据全过（`|v69`）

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
