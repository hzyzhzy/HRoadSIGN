# B 桶快照 vs 活源 漂移体检（冻结前最后一道把关）

- 审计人：port-1211（t15 后续，captain 批准）
- 时间：2026-12-12 00:50 – 01:0x
- 范围：`hrsign-common/src/1201` 与 `src/1211` 下**全部** B 桶快照文件，逐个与活源
  `C:\Users\hzy\mcstudio\HZY Road Signs\src\main\java\com\hzy\lupai\**` 对应文件比对
- 方式：**只读**（不改代码、不重编）。四类判据：
  1. **方法签名集合**（`public/private/protected … name(params) {`）
  2. **字段声明集合**（`public/private/protected static … ;`）
  3. **日志格式字符串集合**（`Lupai.LOG.*("…")`，能抓出「多/少了格式化字段」这种半隐形改动）
  4. **跨文件调用集合**（`<类>.<成员>`，能抓出「活源换 API 了但快照还在调旧方法」）
  另外对最近改动的 6 个文件补了**数值字面量**对比（只对差异逐条人工判读，避免注释里的时间/计数当噪声）

---

## 1. 结论摘要

| # | 真漂移 | 影响面 | src/1211 | src/1201 |
|---|---|---|---:|---:|
| D1 | 幽灵清理 `purgeDead` 的调用点缺失 —— **已关闭** | 拆掉的牌子永远留在索引里 → 远处一直画重影粗模 | ✅ 已修（我 00:42 补） | ✅ 已在 00:50:41 补上（fabric-1201）|
| D2 | 灯杆路名牌取路名：活源 `SignContent.roadNameAt`，快照仍 `smallAt` | **牌上写着「和挂的方向垂直」那条路**（南北向杆上挂东西向路名） | ❌ **缺** | ❌ **缺** |
| D3 | 牌面纹理缓存签名：活源 `+ "|v" + SignContent.BUILD_VER`，快照没有 | 改了取数逻辑/升 BUILD_VER 后，**牌面一个像素都不变**（要手动清缓存才生效） | ❌ **缺** | ❌ **缺** |
| D4 | 大牌 LOD 粗模几何：活源用 `big.obj` **实测包围盒**，快照用旧估算 | 远处粗模多画一根立柱、牌面偏高 0.46、底座偏宽 0.037，且缺正面/背面双色 | ❌ **缺** | ❌ **缺** |
| D5 | 红绿灯 LOD 灯箱颜色：活源**黑外壳 26,28,31**，快照整箱刷信号色 | 远处一片「红盒子/绿盒子」，与真实「深色外壳 + 一点亮灯面」不符 | ❌ **缺** | ❌ **缺** |

- D1 两侧都已关闭（1211 由我 00:42 补，1201 由 fabric-1201 00:50 补）；**D2/D3/D4/D5 在 1211 与 1201 都仍缺**（本轮只审计，未改代码）。
- 1.21.1 侧修完这 4 项预计：D2/D3 各 1 行，D5 1 行，D4 需要加一个 `box(...)` 过载 + 改 2 处调用（约 15 行）。
- 其余全部差异都是**有意的平台适配**（§4），无功能影响。

---

## 2. 真漂移明细（含活源原文与判据）

### D1 `SignLodRenderer` 缺 `purgeDead` 调用 —— **已关闭**（1211 我 00:42 补 / 1201 fabric-1201 00:50 补）
- 判据：[3] 日志字段 + [4] 跨文件调用
  - 日志：`活源 …from={} to={} 清理幽灵={} 相机=…` vs `快照 …from={} to={} 相机=…`
  - 调用：`活源 [SignLodIndex.purgeDead]`，快照无
- 现状（审计期间有变化，如实记录）：`src/1201/client/SignLodIndex.java` 的 `purgeDead` 由 fabric-1201 在 00:49 补上；
  调用点 `src/1201/client/SignLodRenderer.java` 我审计中途（00:49）看到还是 10,658 B @23:17 **没有调用**，
  但到 00:52 复核时**已被补上**（11,276 B @00:50:41，含 `purgeDead` + `清理幽灵={}`）⇒ **D1 已关闭**。
- 活源注释（原文）：「以前 `forget` 全库**一次都没有被调用过**，于是拆掉的牌子永远留在索引里：实测玩家存档里积了 **187 条**（150 条 big）… 远处就画出一大堆『幽灵大牌粗模』」
- 1.21.1：已按活源逐字移植（方法体相同，调用段拿 `cam/PoseStack` 而非事件），实机日志已见 `清理幽灵=0`。

### D2 灯杆路名牌用了 `smallAt`（**1201 / 1211 都缺**）
- 判据：[4] 跨文件调用 —— `活源 SignContent.roadNameAt`，快照 `SignContent.smallAt`
- 活源原文（`SignContent.roadNameAt` 的 javadoc）：
  > ⚠⚠ **语义和小路牌（smallAt）正好相反。** 小路牌是**侧立**在路边的：牌面朝南北 ⇒ 服务东西向车流 ⇒ 取东西向那条路。而灯杆上的路名牌是**顺着道路走向**挂的：牌面朝哪个方向，就显示那个方向的本路名。
  > ⚠ 以前这里直接调 `smallAt`，于是灯杆牌写的是「和挂的方向垂直」那条路 —— 明明挂在南北向路的上方，牌上却是东西向那条路的名字。
- 快照现状（两个工程同一处）：
  ```java
  var s = com.hzy.lupai.data.SignContent.smallAt(
          be.getBlockPos().getX() + 0.5, be.getBlockPos().getZ() + 0.5, dir);
  ```
  应为 `roadNameAt(...)`。
- 用户可见影响：**红绿灯横杆上那块路名牌的路名是错的**（取到垂直方向的路）。

### D3 牌面纹理缓存签名缺 BUILD_VER（**1201 / 1211 都缺**）
- 判据：[4] 跨文件调用 —— `活源 SignRenderer` 引用 `SignContent.BUILD_VER`，快照完全没有引用
- 活源原文：
  > ⚠⚠ **逻辑版本必须进签名。** sig 里前面那几项（路名/cacheKey/朝向…）在「取数逻辑改了但 BE 内容还没更新」时是**完全不变**的，于是 sig 命中、LOC 里还是旧贴图，`bigTexture()` 本次会话一次都不会再调 —— 表现就是「改了逻辑、重启进游戏，牌面一个像素都没变」。加上版本号后，换代即重画。
  ```java
  + "|v" + SignContent.BUILD_VER;
  ```
- 用户可见影响：升 `BUILD_VER` 后旧图不重画（测试/发布时最容易被误判成「改动没生效」）。

### D4 大牌 LOD 粗模几何用旧估算（**1201 / 1211 都缺**）
- 判据：[2] 方法与 [4] 调用（`box()` 过载）+ 数值字面量
- 活源（注释写明是**逐顶点实测** big.obj 的结果）：
  ```java
  // 全部顶点 Y 取值只有两簇：-1.5 ~ -0.08 和 6.5 ~ 10.54
  //   → 中间 Y 0 ~ 6.5 一个顶点都没有，模型本来就没有立柱（eyecandies 风格）
  //   底座主体 Y -1.5 ~ -0.5（精确 XZ ±0.4232）；牌面 Y 6.5 ~ 10.54（X -6.75~0.58，Z ±0.32）
  box(m, vc, -6.75f, 6.5f, -0.32f, 0.58f, 10.54f, 0.32f, 27, 78, 169, 255, 138, 141, 146);
  box(m, vc, -0.4232f, -1.5f, -0.4232f, 0.4232f, -0.5f, 0.4232f, 150, 152, 158, 255);
  ```
- 快照（旧）：
  ```java
  box(m, vc, -6.75f, 6.5f, -0.32f, 0.58f, 11.0f, 0.32f, 27, 78, 169, 255);
  box(m, vc, -0.46f, -1.5f, -0.46f, 0.46f, 6.5f, 0.46f, 150, 152, 158, 255);   // 画成一根通到 6.5 的粗柱
  ```
- 附带：活源新增了 `box(...)` 的 **15 参过载**（正面色 + 背面色分开），快照只有 12 参
  ```java
  int r, int g, int b, int a, int br, int bg, int bb
  quad(m, vc, x1, y0, z0, x0, y0, z0, x0, y1, z0, x1, y1, z0, br, bg, bb, a);
  ```
- 用户可见影响：超视距时大牌粗模「多一根立柱、牌面偏高、底座偏宽、背面颜色不对」。

### D5 红绿灯 LOD 灯箱整箱刷信号色（**1201 / 1211 都缺**）
- 判据：[3] 数值字面量（颜色）
- 活源原文：
  > ⚠ 灯箱**外壳是黑的**，信号色只出现在正面那一小块灯面上。以前整个箱子都刷成信号色（红灯时整块红），远处看就像一排红盒子 —— 真实灯箱是深色外壳 + 一点亮着的灯面。
  ```java
  box(m, vc, cx - 0.35f, 8.5f - 0.55f, 0.20f, cx + 0.35f, 8.5f + 0.55f, 0.75f, 26, 28, 31, 255);
  ```
- 快照：`box(…, rgb[0], rgb[1], rgb[2], 255);`（整箱信号色）
- 用户可见影响：远处一排「红/绿盒子」。

---

## 3. 用户最近改动是否还有别的漏项（captain 指定抽查）

| 活源文件 | mtime | 结论 |
|---|---|---|
| `client/SignLodRenderer.java` | 00:34:01 | 除 D1/D4 外无其他方法/字段/日志字段差异；剩余差异全是平台适配（事件参数、`Refl`、`GameDirs`、VertexConsumer 换代） |
| `data/SignContent.java` | 00:42:23 | **不在快照里**（它是 `syncLiveSources` 每次都从活源取的文件之一）⇒ 结构上不可能漂移。实测 `src/1201`、`src/1211` 均无 `SignContent.java` |
| `client/TrafficLightRenderer.java` | 00:42:09 | D2（`smallAt`→`roadNameAt`）。方法签名 35/35 完全一致，其余无差异 |
| `client/TrafficLightLodRenderer.java` | 23:43 | D5（灯箱颜色）。方法签名 14/14，差异仅平台适配（事件参数） |
| `client/SignLodIndex.java` | 23:55 | 方法 17/17 一致；`purgeDead` 已在两个快照里（D1 只剩调用点问题） |
| `client/SignRenderer.java` | 18:02 | D3（缓存签名缺 BUILD_VER）。方法 15/15 一致 |
| `cache/SignCache.java` | 23:21 | 无漂移（方法/字段/日志/调用四类判据全一致） |

---

## 4. 有意平台适配（**不是缺陷**，列出来是为了说明「这些差异我看过了」）

| 现象 | 原因 |
|---|---|
| `onAngles/onFov`（活源）↔ `applyToCamera/applyFov`（快照） | Forge `ViewportEvent` → 平台中立钩子（Fabric 侧由 `CameraMixin` 调） |
| `onLogin(LoggingIn)/onLogout(LoggingOut)/onTick(ClientTickEvent)/onRenderStage(RenderLevelStageEvent)`（活源）↔ `onLogin()/onLogout()/onClientTick()/onRenderStage(Camera,PoseStack)`（快照） | Forge 事件 → 平台层（Forge 用 `ForgeClientHooks`，Fabric 用 `LevelRendererMixin`） |
| `register(RegisterCommandsEvent)`（活源）↔ `register(CommandDispatcher)`（快照） | 命令注册交给平台层 |
| `Lupai.MOD_ID` 出现在活源的 client 类（快照没有） | 活源用 `@Mod.EventBusSubscriber(modid = …)` 注解，快照无加载器注解 |
| `FMLPaths.*`（活源）↔ `GameDirs.*`（快照） | 平台无关游戏目录抽象 |
| `ObfuscationReflectionHelper`（活源）↔ `Refl.field/methodAny`（快照） | SRG 名 vs mojmap 名，多候选名兼容 |
| `vertex/color/uv/endVertex`（活源）↔ `addVertex/setColor/setUv`（快照，1.21.1） | VertexConsumer 换代（1.20.5+） |
| `mouseScrolled(double,double,double)`（活源）↔ 4 参（快照 1211） | 1.21.1 多加横向量 |
| `src/1211/api/{ItemNbt,MeshNormals}.java` 活源无对应 | 1.21.1 专用的兼容层（DataComponents / 法线矩阵） |

---

## 5. 建议

1. **D2、D3、D5 各一行**，建议在我这边（`src/1211`）立刻修，1201 由 fabric-1201 同步；
   D4 需要加 `box()` 15 参过载 + 改 2 处调用，约 15 行，同样可移植。
2. ~~`src/1201` 的 D1 调用点~~ 已在 00:50:41 由 fabric-1201 补上（D1 关闭）。
3. 建议把本体检的四类判据固化成脚本（方法/字段/日志字段/跨文件调用），
   在「活源改动 → 冻结」之间跑一次，成本约 1 分钟，能稳定抓到本轮这 5 类漂移。
4. 已确认**不是**问题的两处，避免下次重复排查：
   - `SignContent` 属活源同步文件，永远不会漂移；
   - `TrafficLightRenderer`/`SignRenderer` 等方法签名完全一致，差异只在方法体。


---

## 6. 修复落地记录（12-12 01:09，captain 批准后）

`src/1211`（1.21.1 双端）四项全部按**当前活源**移植，两端重编 + jar 字节码逐项核验：

| 项 | 落点（src/1211） | jar 内核验（javap） |
|---|---|---|
| D2 | `client/TrafficLightRenderer.java`：`smallAt` → `SignContent.roadNameAt`（连注释一起搬） | `invokestatic SignContent.roadNameAt:(DDI)Lcom/hzy/lupai/data/SignContent$Small;`；`smallAt` 已无 |
| D3 | `client/SignRenderer.java`：sig 末尾加 `+ "\|v" + SignContent.BUILD_VER` | 常量字符串 `…\|i\u0001\|v60`（javac 把 `static final int` 折进 recipe，值=构建时的 BUILD_VER） |
| D4 | `client/SignLodRenderer.java`：大牌/小牌几何换成 big.obj 实测值 + 新增 `box()` 15 参重载（单色版转发到它） | `float 10.54f` / `float 0.4232f` / `float -0.5f` 在；旧 `float 11.0f` / `0.46f` 已消失 |
| D5 | `client/TrafficLightLodRenderer.java`：灯箱外壳 `26,28,31,255` + 单独灯面 `…, 0.79f`（凸出防共面） | `bipush 26/28/31` + `float 0.79f` 在 |

### D2 语义的离线硬证据
写了个只读探针（`docs/test-evidence/RoadNameProbe.java`，拿 jar 里的 `data/` 类 + 路网 json 直接跑），
在真实路口 **(161, -604)** 四个朝向上对比两个 API：

```
facing=0=south   smallAt -> 高穗大道辅路      roadNameAt -> 东方红路      ← 相反
facing=1=west    smallAt -> 东方红路          roadNameAt -> 高穗大道辅路  ← 相反
facing=2=north   smallAt -> 高穗大道辅路      roadNameAt -> 东方红路      ← 相反
facing=3=east    smallAt -> 东方红路          roadNameAt -> 高穗大道辅路  ← 相反
```

⇒ 灯杆牌朝南/北时应写「东方红路」（顺路方向），修复前写的是「高穗大道辅路」（垂直方向）。
结果存档：`docs/test-evidence/dx-d2-roadname-probe.txt`。

### 复测
- 两端 `gradlew build`：**BUILD SUCCESSFUL**（forge 23s / fabric 32s），`verifyNoForgeSymbols` 干净
- 产物：`HRoadSIGN-0.1.0+mc1.21.1-forge.jar` 4,009,343 B @01:09:04 / `…-fabric.jar` 4,014,888 B @01:09:31
- 实机 1.21.1 Forge：进世界正常、灯杆/大牌渲染正常、`latest.log` 179 行 **ERROR=0 / FATAL=0**
  截图：`dx-01-灯杆渲染(1.21.1).png`、`dx-02-大牌+灯杆同框(1.21.1).png`，日志 `dx-03-latest.log`

### 一个必须知道的边界
`|v` 后面那个数字是**编译期常量**（javac 把 `static final int BUILD_VER` 折进字符串 recipe）。
所以：**用户每改一次 BUILD_VER，发布 jar 就得重编一次**，否则签名里的版本号还是旧的。
（活源写法相同，行为一致；这不是缺陷，但打包时容易漏。）

### 本轮遗留（不属 1.21.1）
- `src/1201` 的 D2/D3/D4/D5 由 fabric-1201 落地（同清单已转达）；`src/1192` 随 `gen-1192.mjs` 重生成。
---

## 7. 发布前必查判据：`|v<N>` 必须等于源码 `BUILD_VER`（六格通用）

D3 落地后，`SignRenderer` 的签名里带 `|v<BUILD_VER>`，而 `BUILD_VER` 是 `public static final int`
⇒ javac 把值**折成编译期常量**写进 `makeConcatWithConstants` 的 recipe 字符串。
后果：**用户每改一次 BUILD_VER，六个 jar 一起过期**；装上新版看到的还是旧牌面，D3 等于白做。

已做成一行可跑的脚本：`docs/test-evidence/check-buildver.ps1`
```powershell
powershell -File docs/test-evidence/check-buildver.ps1 -Jar <jar路径>
# 自动读活源 BUILD_VER 比对；PASS/FAIL/退出码 0/2/3
```
12-12 01:1x 实测六格全 PASS（活源 BUILD_VER = **60**）：

| 版本 | jar 内 | 判定 |
|---|---|---|
| 1.21.1 Forge | `|v60` | PASS |
| 1.21.1 Fabric | `|v60` | PASS |
| 1.20.1 Fabric | `|v60` | PASS |
| 1.19.2 Forge | `|v60` | PASS |
| 1.19.2 Fabric | `|v60` | PASS |
| 1.20.1 Forge | `|v60` | PASS |

⚠ 打包流程里应把它作为**硬门**：任一格 FAIL 就重编该格（而不是"看起来能跑就发"）。

## 8. 判据纠错（fabric-1201 提出、我复核认同）

**D4/D5 不能用字符串检索判断**：`10.54f` 是 float 常量、`26/28/31` 是 int 常量，
在 class 常量池里是**二进制数值**而不是字符串 ⇒ 字符串搜必然 False（会误报"缺失"）。
本轮我最早对 D4 就吃过一次这个假阴性（`SignLodRenderer.class` 里搜 `10.54` 得 False），
改用 `javap` 才确认：

| 项 | 正确判据 |
|---|---|
| D1 `purgeDead` 调用 / D2 `roadNameAt` / D3 `|v<N>` | 字符串可判（方法名/调用点/recipe 字符串） |
| D4 几何常量 | `javap -p -c` 看 `float 10.54f / 0.4232f`，并反向确认旧的 `11.0f / 0.46f` **不存在** |
| D4 `box()` 过载 | `javap -p` 看两个 `box`，15 参那个以 `int×7` 结尾 |
| D5 灯箱颜色 | `javap -c` 看 `bipush 26 / 28 / 31`（外加灯面 `float 0.79f`） |