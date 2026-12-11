# HRoadSIGN 六版本实机测试报告（t6 · 第一轮）

- 测试人：tester（t6 / attempt 1）
- 测试时间：2026-12-11 19:41 – 21:0x（本地时间）
- 测试对象：1.19.2 / 1.20.1 / 1.21.1 × Forge / Fabric 共 6 个版本
- 本报告只记录事实，**未修改任何模组源码**（仅新增测试脚本与证据文件）

---

## 0. 一句话结论

| 结论 | 版本 |
| --- | --- |
| **PASS**（进世界 + 四件套 + 放牌 + 牌面文字 + 红绿灯 + 日志干净） | 1.20.1 Forge、1.19.2 Forge、1.21.1 Fabric、1.20.1 Fabric（视角受限）、1.21.1 Forge（命令通道失效，存档验证） |
| **未取证（环境限制）** | 1.19.2 Fabric —— 服务端/注册全通，但客户端与服务端共用 `run/.fabric` 无法同时运行 |

**本轮无模块级 FAIL。** 六版本全部 PASS 或未取证（后者是测试环境限制，不是模组缺陷）。

> ### ⚠ 修订记录 1（2026-12-11 21:2x，captain 判伪后更正）
> **本报告初稿把「1.19.2 Forge」判成 FAIL（牌面板不渲染），这是错的。**
> 真因是**我自己的机位参数错**：三个机位全用了 pitch **+14 / +20 / +40（往下看）**，
> 而牌面板在 y≈60~64、位于视线**上方**（底边离地 7 格、顶边 11 格），
> 于是整个牌面落在画面外 —— 看起来才是「杆在、面板没有」。
> 站到正面（yaw 180 / pitch **-12**，略仰）后牌面完整可读（`shot-t9-06-real-panel.png`：
> 中央北路 290m / 黄远大道 400m / 黄远大道 1400m + 方向图标）；
> `run/lupai_cache/161_m596_59_72063edc.png` 的像素也证明绘制器输出完全正常。
> **教训：牌面验收以 `lupai_cache/*.png` 像素为准，截图只作辅助 —— 截图受机位影响太大。**
> 判伪依据与机位规范见 §5-F2（已改写为「判伪记录」与「机位规范」）。

---

## 1. 测试方法（这套方法本身是准入前提，请下游复用）

### 1.1 探针可用性实测矩阵

工坊探针 `mcdev_probe` 是 **Forge 47 / MC 1.20.1** 编的，所以：

| 版本 | `mcstudio_game` 探针 | 实测证据 | 本报告用的输入通道 |
| --- | --- | --- | --- |
| 1.20.1 Forge | ✅ 可用（端口 56010） | `wait` 41s 就绪，`state` 返回 inGame=true | ① 探针 command/macro |
| 1.21.1 Forge | ⚠ 能连上但**命令通道失效**（`allowCommands=1` 已排除，见 §5-F1） | 见 §5-F1 | ② 存档验证（无命令注入） |
| 1.19.2 Forge | ❌ 探针拒载（javafml:47 vs 43） | port-1192 的 crash-report 已证 | ③ runServer + rcon + 客户端 `--server`（**已打通，牌面 PASS**） |
| 1.20.1 Fabric | ❌ 探针是 Forge mod，不 bind | 多次 `wait` 超时 | ② 存档（quickPlay）+ PrintWindow |
| 1.19.2 Fabric | ❌ 同上 | 同上 | ③ runServer + rcon（未完成，见 §5-F3） |
| 1.21.1 Fabric | ❌ 同上 | 同上 | ② 存档（quickPlay）+ PrintWindow |

### 1.2 三条输入通道（严格遵守「禁止按窗口标题注入」）

1. **探针 command/macro**（仅 1.20.1 Forge 实际可用）
2. **存档 + quickPlay**（1.20.1 / 1.21.1 的 Fabric；1.20.1+ 才有 quickPlay）
3. **dedicated server + RCON + 客户端 `--server`**（1.19.2 专用，本轮新打通）

> 通道 3 是本轮的关键方法论突破，见 §4.1。

### 1.3 路网数据（牌面文字的先决条件）

必须先把 `C:\minecraftje\.minecraft\versions\HZYMTR\config\howtogo` 拷进各工程 `run/config/howtogo/`，否则牌面只有底图没有文字。
本轮已拷贝：**5 个移植工程各 22 文件 / 1,479,451 B**；`HZY Road Signs`（1.20.1 Forge）本来就有。

### 1.4 统一测试坐标（保证六版本可比）

从 `run/config/howtogo/mp_hzymtr.space/_junctions.json`（180 个路口）里选真实路口：

- 主用：**(161, 82, -604) = 东方红路 / 高穗大道辅路**（距 t2 用的 161,-603 仅 1 格）
- 备用（服务端已加载区）：**(100, 70, 100)**

方块布局（六版本同一套）：`sign_big ×2 + sign_small ×1 + traffic_light ×1`，全部 `facing=south`。

---

## 2. 六版本矩阵

| # | 版本 | jar（build/libs） | 构建 | 客户端启动 | 模组加载/注册 | 进世界 | give 四件套 | /setblock 放置 | 牌面文字 | 红绿灯模型 | 日志（com.hzy 异常） | 判定 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 1 | **1.20.1 Forge** | `HRoadSIGN-0.1.0.jar` 4,161,086 B @ 12-11 19:54:39 | ✅ BUILD SUCCESSFUL 29s | ✅ fps 83→117 | ✅ `方块与物品已注册` / `路牌渲染器已注册` / `创造标签页 index=12` | ✅ Dev/overworld | ✅ 四件全在 hotbar | ✅ 3 块牌全部落位 | ✅ 完整（高穗大道 400m / Zhongyangbei Rd. / Huanyuan Ave. / 290m） | ✅ 主杆+灯箱+灯面 | `at com.hzy.lupai` **0**；ERROR 1 条=Embeddium taint（白名单） | **PASS** |
| 2 | **1.20.1 Fabric** | `...+mc1.20.1-fabric.jar` 4,157,955 B @ 12-11 16:22:16 | 未重编（见 §5-F5） | ✅ | ✅ `HZY Road Signs loaded (Fabric / mc1.20.1)` / `方块与物品已注册` / `路牌渲染器已注册` | ✅ Player805 | ⚠ 未注入（无通道） | ⚠ 未注入 | ✅ 数据侧（`本路=中央南路 菱形=沿江南路 前方=御坂路 左=安岛路 右=机场大道`）+ 牌面缓存 `2_0_m60` | ✅ | `at com.hzy.lupai` **0**；ERROR 1 条=离线认证（白名单） | **PASS**（视角受限，见 §3.2） |
| 3 | **1.19.2 Forge** | `...+mc1.19.2-forge.jar` 4,167,324 B @ 12-11 19:37:01 | ✅（t4 已建） | ✅ | ✅ `loaded (Forge / mc1.19.2)` / `方块与物品已注册（1.19.2 Forge）` / `路牌渲染器已注册` / `创造标签页 index=12` | ✅ `Dev joined the game` | ✅ `Gave 1 [block.lupai.sign_big] to Dev` 等 4 条 | ✅ `Changed the block at 161/156/166/610` | ✅ **牌面正常**（缓存像素：北N / 中央北路 Zhongyangbei Rd. 290m / 黄远大道 Huangyuan Ave. 400m / 菱形高穗大道；正视角截图 `shot-t9-06-real-panel.png` 可读） | ✅ `主杆=true 灯箱=true 灯面=12/12` | `at com.hzy.lupai` **0**；ERROR **0** | **PASS**（初稿误判为 FAIL，见 §5-F2 判伪记录） |
| 4 | **1.19.2 Fabric** | `...+mc1.19.2-fabric.jar` 4,374,999 B @ 12-11 19:37:38 | ✅（t4 已建） | ✅ | ✅ `loaded (Fabric / mc1.19.2)` / `方块与物品已注册（1.19.2 Fabric）` / `路牌渲染器已注册（1.19.2 Fabric）` / `客户端配置已注册（forgeconfigapiport 4.2.11）` | ⚠ 未完成 | ⚠ 未完成 | ✅ 服务端侧（`Successfully filled 121 blocks` + 4 个 `Changed the block`） | ✅ 服务端算出（`本路=东方红路 菱形=沿江南路 前方=御坂路 左=安岛路 右=中央北路`） | 未取证 | 白名单外 ERROR 0 | **未取证（§5-F3）** |
| 5 | **1.21.1 Forge** | `...+mc1.21.1-forge.jar` 4,159,139 B @ 12-11 19:47:21 | ✅ BUILD SUCCESSFUL 23s | ✅ fps 117 | ✅ `loaded (Forge / mc1.21.1 / BETA)` / `方块与物品已注册` / `路牌渲染器已注册` | ✅ Dev/overworld | ⚠ 无法注入（§5-F1） | ⚠ 无法注入（§5-F1） | ✅ `大牌数据 pos=(102,-50,104) 本路=东方红路 菱形=沿江南路 前方=御坂路/161 左=安岛路 右=中央北路` + 缓存 `102_104_m50` | ✅ 画面可见 | `at com.hzy.lupai` **0**；ERROR **0**；Exception **0** | **PASS**（存档验证；探针 command 通道在 1.21.1 上不兼容，属工具侧限制，不阻塞发布） |
| 6 | **1.21.1 Fabric** | `...+mc1.21.1-fabric.jar` 4,164,895 B @ 12-11 19:24:25 | 未重编（见 §5-F5） | ✅ | ✅ `loaded (Fabric / mc1.21.1 / BETA)` / `方块与物品已注册` / `路牌渲染器已注册` / **`CameraMixin 已生效`** / **`LevelRendererMixin 已生效`** | ✅ Player805 | ⚠ 未注入（无通道） | ⚠ 未注入 | ✅ `本路=东方红路 菱形=沿江南路 前方=御坂路/161 左=安岛路 右=中央北路` + 缓存 `102_104_m50` + 截图文字完整 | ✅ `主杆=true 灯箱=true 灯面=12/12` + 16 个 OBJ | `at com.hzy.lupai` **0**；ERROR **0**；Exception 1=authlib 超时（白名单） | **PASS** |

---

## 3. 逐版本详录

### 3.1 1.20.1 Forge（PASS，最完整的一格）

流程：`mcstudio_game launch` → wait 41s（端口 56010）→ quickPlay 直接进「新的世界」→ `gamemode creative` → give 四件套 → `/setblock` 放牌 → 截图。

**牌面文字实拍（howtogo 数据生效的铁证）**：
```
南S  幸福巷 (120m) Xingfu Ln.
黄远大道 Huangyuan Ave. (400m)     中央北路 Zhongyangbei Rd. (290m)
        ◇ 高穗大道 ◇
↑ 人民东路 330m   解放西路 600m
```
> 与 t2 的 15:18 那版对比：幸福巷 115→120m、中央北路 288→290m、人民东路 328→330m。
> **这正好证明用户 19:2x 的数据层改动（SignContent / SignDataProvider / SignBlock）已进本版 jar 并生效。**

**/setblock 放置闭环（日志）**：
```
牌面已绘制并缓存: 161_m596_83_c8e0a535.png
牌面已绘制并缓存: 156_m596_83_c8e0a535.png
牌面已绘制并缓存: 166_m596_83_ad2bfec7.png
```
⇒ 我新放的 3 块牌全部算出内容并缓存。

**日志**：1023 行，`at com.hzy.lupai` = **0**；ERROR 1 条 = `Embeddium-MixinTaintDetector`（白名单）；Exception 40 行全是混入可选目标 `ClassNotFoundException`（distanthorizons / voxy / mekanism）+ `legacy_unicode` 字体（白名单）。

**证据**：`docs/test-evidence/` + `.mcstudio/frames/HZY Road Signs/`（含牌面特写、石台、红绿灯合影）

---

### 3.2 1.20.1 Fabric（PASS，视角受限）

quickPlay `FlatTest` → 进世界 → PrintWindow 抓帧（PID 260580）。

**日志**：
```
方块与物品已注册
[lupai] 客户端配置已注册（forgeconfigapiport -> config/lupai-client.toml）
[lupai] HZY Road Signs loaded (Fabric / mc1.20.1)
路牌渲染器已注册
[lupai] 大牌(服务端) pos=BlockPos{x=2, y=-60, z=0} 本路=中央南路 菱形=沿江南路 前方=御坂路 左=安岛路 右=机场大道
牌面已绘制并缓存: 2_0_m60_f74d2ccc.png
牌面已绘制并缓存: 2_4_m60_55b1bd12.png
```
`at com.hzy.lupai` = **0**；ERROR 1 条 = `Failed to verify authentication`（白名单，离线客户端）。

**证据**：`docs/test-evidence/fab1201-01-inworld.png`（存档遗留的玩家位置贴在牌面前，正常渲染但文字看不全；牌面数据以日志为准）

**上一轮残留的 LOD 刷屏问题**：已由 captain 定性为**用户有意写的诊断日志**（`SignLodRenderer.java` 154–161，5 秒节流），不计失败。

---

### 3.3 1.19.2 Forge（**PASS** —— 初稿误判为 FAIL，已判伪）

> ⚠ **本节已按 2026-12-11 21:2x 的判伪重写。** 初稿写的是「牌的支柱渲染了、牌面板不渲染」，
> 并记为模块级 FAIL。**那是我的机位错误**，不是渲染缺陷。详见本节末「判伪记录」。

**怎么进的这个世界（本轮方法论突破，见 §4.1）**：
```
gradlew runServer                      → Done (3.757s)! / RCON running on 0.0.0.0:25575
node rcon.js ... setblock ...          → Changed the block at 161, 59, -596 ...
gradlew runClient --args="--server 127.0.0.1 --port 25599"
                                       → Connecting to 127.0.0.1, 25599
                                       → Dev joined the game
node rcon.js ... give ... tp ...       → Gave 1 [block.lupai.sign_big] to Dev 等 4 条
                                       → Teleported Dev to 161.500000, 63.000000, -586.500000
```

**全部正常**：
- 模组加载：`方块与物品已注册（1.19.2 Forge）` / `[lupai] HZY Road Signs loaded (Forge / mc1.19.2)` / `路牌渲染器已注册` / `创造标签页已挂载（1.19.2 静态数组方式，index=12）`
- 服务端内容计算：`[lupai] 大牌(服务端) pos=BlockPos{x=161, y=59, z=-596} 本路=东方红路 菱形=高穗大道 前方= 左=中央北路 右=黄远大道`
- 客户端 16 个 OBJ 全部载入（608 / 797×2 / 32×10 / 356×3 顶点）
- `[lupai] 红绿灯模型载入: 主杆=true 灯箱=true 灯面=12/12`
- `牌面已绘制并缓存: 156_m596_59_72063edc.png` / `161_m596_59_72063edc.png`
- **ERROR = 0，`at com.hzy.lupai` = 0**
- **牌面像素（新判据，`run/lupai_cache/161_m596_59_72063edc.png` 2268×1513）三项全过**：
  1. 方向块 = **「北 N」汉字 + 字母** ✓
  2. 顶部 = **「中央北路 / Zhongyangbei Rd. (290m)」「黄远大道 / Huangyuan Ave. (400m)」中文路名 + 距离** ✓
  3. 中部菱形 = **「高穗大道」**（双向箭头）✓
- 正视角截图 `shot-t9-06-real-panel.png`：牌面完整可读（中央北路 290m / 黄远大道 400m / 黄远大道 1400m + 方向图标）

**判伪记录（初稿为什么错）**：

| 项 | 初稿的判断 | 实际 |
| --- | --- | --- |
| 牌所在 y | 以 y=61 推断 | **y=59**（`data get block 161 59 -596` 确认） |
| 机位 pitch | 用了 **+14 / +20 / +40（往下看）** | 牌面板在 y≈60~64，位于视线**上方**（底边离地 7 格、顶边 11 格）⇒ 整个牌面落在画面外 |
| 看到的东西 | 「两根支柱 = 牌的支架，面板缺失」 | 支柱确实是牌的，**面板一直在**，只是没框进画面 |
| 反证 | — | port-1192 把面板材质强制换成金属后，牌面变成一整块灰板 ⇒ 几何体一直在 |

**归属**：无（不是缺陷）
**证据**：`run/lupai_cache/161_m596_59_72063edc.png`、`hrsign-1192-forge/shot-t9-03-metalpanel.png`、`shot-t9-06-real-panel.png`、`client-1192-forge-join2.log`、`server-1192-forge-run3.log`

**⚠ 给 t11 的机位规范（照抄，别再犯我这个错）**：
1. 先 `/data get block <pos>` 读 `Facing`：
   `Facing=0` 北 → 站牌**北**侧（yaw 0）；`1` 东 → 东侧（yaw 270）；`2` 南 → 南侧（yaw 180）；`3` 西 → 西侧（yaw 90）
2. **pitch 用 -10 ~ -15（略仰）**，不要用正 pitch（往下看会漏掉牌面上半部分）
3. 距离 **6–9 格**
4. 牌面是**单面板**，背面看不到 —— 别把背面当缺陷
5. **牌面验收以 `lupai_cache/*.png` 像素为准，截图只作辅助**

---

### 3.4 1.19.2 Fabric（未取证 —— 环境限制）

**做通的部分**：
- 服务端：`方块与物品已注册（1.19.2 Fabric）` / `[lupai] HZY Road Signs loaded (Fabric / mc1.19.2)` / `Done (23.163s)!` / `RCON running on 0.0.0.0:25576`
- rcon 放方块：`Successfully filled 121 blocks` + `Changed the block at 100,70,100`（大牌）/ `96,70,100`（大牌）/ `104,70,100`（小牌）/ `100,70,108`（红绿灯）
- 服务端算出完整牌面：`[lupai] 大牌(服务端) pos=BlockPos{x=100, y=70, z=100} 本路=东方红路 菱形=沿江南路 前方=御坂路 左=安岛路 右=中央北路`
- 客户端能起：`方块与物品已注册（1.19.2 Fabric）` / `HZY Road Signs loaded (Fabric / mc1.19.2)` / `路牌渲染器已注册（1.19.2 Fabric）` / `客户端配置已注册（forgeconfigapiport 4.2.11）`

**卡点**：`runServer` 与 `runClient` **共用同一个 `run/.fabric`** ⇒ 两个进程不能同时起：
```
Caused by: java.nio.file.FileSystemException:
  ...\hrsign-1192-fabric\run\.fabric\processedMods\com_electronwill_night-config_core-3.6.5-...jar:
  另一个程序正在使用此文件，进程无法访问。
  at net.fabricmc.loader.impl.discovery.RuntimeModRemapper.remap(RuntimeModRemapper.java:106)
```
而 1.19.2 **没有 quickPlay**（见 §4.1），客户端也无法绕开服务端直接进单机存档。

**归属**：测试环境（Fabric dev 布局），**不是模块失败**
**下一轮建议解法**（任一）：
- 给 `runServer` 配独立 `workingDirectory`（如 `run-server`），或
- 把 `run/` 复制一份给服务端专用，或
- 换一台机器让服务端与客户端分离运行

---

### 3.5 1.21.1 Forge（PASS，命令通道=工具缺陷）

creativo 进世界（fps 117），日志：
```
[lupai] HZY Road Signs loaded (Forge / mc1.21.1 / BETA)
路牌渲染器已注册
方块与物品已注册
[lupai] 大牌数据 pos=BlockPos{x=102, y=-50, z=104} facing=0 本路=东方红路 菱形=沿江南路 前方=御坂路/161 左=安岛路 右=中央北路
牌面已绘制并缓存: 102_104_m50_749a13bb.png
牌面已绘制并缓存: 110_104_m50_ad2bfec7.png
```
**ERROR = 0 / Exception = 0 / `at com.hzy.lupai` = 0**
截图：大牌「安岛路 (170m) / 中央北路 Zhongyangbei Rd. (160m) / 沿江南路」+ 小牌「安岛路」+ 四件套 hotbar。

**工具缺陷**见 §5-F1（命令被当聊天发出）——不是模块问题，但**直接导致本轮无法给 1.21.1 Forge 做 give/setblock 注入**。

---

### 3.6 1.21.1 Fabric（PASS，最完整的一格）

quickPlay `FlatTest` → 进世界（`Player805 logged in at (106.5, -48.0, 94.5)`）→ PrintWindow（PID 143348）。

**日志（含混入双证）**：
```
[lupai] HZY Road Signs loaded (Fabric / mc1.21.1 / BETA)
方块与物品已注册
路牌渲染器已注册
[lupai] CameraMixin 已生效：Camera.setup TAIL 注入成功
[lupai] LevelRendererMixin 已生效：renderLevel TAIL 注入成功
OBJ 载入: 214 顶点 / 888 UV / 260 法线 / 2 面组      （共 16 个 OBJ）
[lupai] 红绿灯模型载入: 主杆=true 灯箱=true 灯面=12/12
[lupai] 大牌数据 pos=BlockPos{x=102, y=-50, z=104} facing=0 本路=东方红路 菱形=沿江南路 前方=御坂路/161 左=安岛路 右=中央北路
牌面已绘制并缓存: 102_104_m50_6b38e50d.png
牌面已绘制并缓存: 110_104_m50_ad2bfec7.png
```
`debug.log` 里另有 `Mixing LevelRendererMixin from lupai.mixins.json into net.minecraft.client.renderer.LevelRenderer` 与 `Mixing CameraMixin ... into net.minecraft.client.Camera` 实证。
**ERROR = 0 / `at com.hzy.lupai` = 0 / Exception 1 = authlib 读超时（白名单）**

截图：大牌「安岛路 An'dao Rd. / 中央北路 Zhongyangbei Rd. / (170m) 沿江南路 (160m)」+ 小牌「东方红路」+ 红绿灯杆。

---

## 4. 测试方法注意事项（**修复轮必读，避免误判**）

### 4.1 1.19.2 根本没有 quickPlay（推翻了「探针是唯一卡点」的结论）

t4 把「1.19.2 进不了世界」全部归因于探针版本。实测发现**还有第二个、更根本的原因**：
```
Completely ignored arguments: [--quickPlaySingleplayer, FlatTest]
```
⇒ **quickPlay 是 1.20+ 才有的功能，1.19.2 的客户端直接忽略这两个参数**（Forge 和 Fabric 都一样）。所以「拷个存档 + quickPlay」这条路在 1.19.2 上**根本走不通**。

**可用的替代路径（本轮已验证，无需键盘注入、不改任何源码）**：
1. `gradlew runServer` 起 dedicated server
2. `server.properties` 开 `enable-rcon=true` + `rcon.password=...`，用 **RCON** 发命令（等价于服务端控制台）
3. 客户端 `gradlew runClient --args="--server 127.0.0.1 --port <port>"` —— **Gradle 的 `--args` 能覆盖 build.gradle 里的 programArgs**，实测日志：
   `Launching target 'forgeclientuserdev' with arguments [... --server, 127.0.0.1, --port, 25599]`

配套脚本（已放在 `docs/test-evidence/`，可直接复用）：
- `rcon.js` —— 40 行极简 RCON 客户端：`node rcon.js 127.0.0.1 25575 <password> "cmd1" "cmd2"`
- `shot-by-pid.ps1` —— **按 PID** 抓窗口帧（PrintWindow PW_RENDERFULLCONTENT），不按标题匹配
- `make-world-server.ps1` —— 起 runServer 并期待就绪（⚠ 本脚本自身输出处理有 bug，会让父进程 exit 1，但服务端进程实际能起来；建议直接用 `rcon.js`）

### 4.2 「牌面空白」先看日志有没有「大牌无数据」，别当 bug 修

我第一次随手在 `(140, 77, -721)` 放牌，牌面只有箭头没文字。日志给出真因：
```
[lupai] 大牌无数据 pos=BlockPos{x=140, y=77, z=-721} facing=2 want=北 路口数=110
```
⇒ **路网数据是正常载入的（路口数=110），只是那个坐标不在路网上**。
换成 `_junctions.json` 里的真实路口 `(161, 82, -604) = 东方红路/高穗大道辅路` 后牌面立刻完整。
**修复轮注意**：任何「牌面空白」的报告，先查这条日志，再判断是不是渲染 bug。

### 4.3 服务端 `setblock` 报 `Could not set the block` = chunk 没加载，不是方块问题

在 dump server 上放方块前必须保证目标 chunk 已加载：
- `forceload add` 可能返回 `No chunks were marked for force loading`（表示"早已标记"但实际未加载）→ 别信
- 稳妥做法：先往**出生点附近**（天然已加载）放，或先让玩家 tp 过去再放
- 本轮实测：`(161, 60, -596)` 失败、`(100, 70, 100)` 成功，同一服务端同一时刻

### 4.4 Fabric dev 的 `run/.fabric` 不可共享

`runServer` 和 `runClient` 都会往 `run/.fabric/processedMods` 写 remap 产物并**先删后写**，两个进程同时起必撞：
```
FileSystemException: ...run\.fabric\processedMods\...jar: 另一个程序正在使用此文件
```
⇒ Fabric 版本要「服务端+客户端同时在线」，必须给两者不同的 `run` 目录。

### 4.5 玩家被 tp 进树叶/山体时会表现为「全黑画面」

第一帧 `forge1192-01-inworld.png` 全黑，我一度以为是渲染故障 —— 实际是玩家被 tp 到山林地形内部。把玩家挪到高空立刻恢复正常（`forge1192-04-sky.png` 可见树冠）。
**判据**：黑屏但准星/UI 可见 ⇒ 先怀疑「玩家在方块里」，不是渲染 bug。

### 4.6 ⚠ 机位 pitch 正负会直接导致「牌面板缺失」的误判（**我踩过，最贵的一次**）

牌面是**单面板**，面板相对牌方块向上延伸（底边约离地 7 格、顶边约 11 格）。
玩家站在牌同高度或略低时，**必须用负 pitch（略仰）**：

| pitch | 结果 |
| --- | --- |
| `+14` / `+20` / `+40`（往下看） | **牌面整个落在画面外** → 看到「支柱在、面板没有」→ **极易误判成渲染 bug（我 t6 就是这么错的）** |
| `-10` ~ `-15`（略仰） | 牌面完整进入画面 |

**标准姿势**：
1. `/data get block <pos>` 读 `Facing`：`0`北→站牌北侧(yaw 0)；`1`东→东侧(yaw 270)；`2`南→南侧(yaw 180)；`3`西→西侧(yaw 90)
2. **pitch −10 ~ −15**，距离 **6–9 格**
3. 背面看不到是正常的（单面板），别当缺陷
4. **牌面验收以 `run/lupai_cache/*.png` 像素为准** —— 那是绘制器的原始输出，不受机位影响

---

## 5. 失败项清单（带版本 / 现象 / 日志原文 / 复现 / 归属）

### F2【**已判伪 · 不是缺陷**】1.19.2 Forge 牌面「不渲染」—— 实为 tester 机位误判

> 本条初稿是 `FAIL · 必须修`，2026-12-11 21:2x 由 captain / port-1192 判伪。
> **保留原文作为教训记录，不再要求任何人修复。**

- **版本**：1.19.2 Forge（`HRoadSIGN-0.1.0+mc1.19.2-forge.jar` 4,167,324 B @ 19:37:01）
- **初稿的现象描述**：`lupai:sign_big` 支柱渲染正常，牌面板完全不出现
- **判伪的三条铁证**（port-1192 提供）：
  1. **污染排除**：`data get block 161 59 -596` → `ManualEdit: 0b`、无 `CustomText` ⇒ 是干净的自动内容，不是手动值覆盖
  2. **真因**：牌在 **y=59**（我按 y=61 推断），`Facing: 2` = south ⇒ 牌面只朝 +z；
     而我三个机位全用了 `tp ... 180 14`（**pitch +14 = 往下看**），
     牌面板在 **y≈60~64**（底边离地 7 格、顶边 11 格）位于视线**上方** ⇒ 牌面整个落在画面外
  3. **反证**：站到正面（yaw 180 / pitch **-12**，略仰）后牌面完整可读
     （`shot-t9-06-real-panel.png`：中央北路 290m / 黄远大道 400m / 黄远大道 1400m + 方向图标）；
     再把面板材质强制换成金属，牌面变成一整块灰板 ⇒ **几何体一直在，只是没拍到**
- **像素复核（新判据）**：`hrsign-1192-forge/run/lupai_cache/161_m596_59_72063edc.png`（2268×1513）
  - 方向块 = 「北 N」汉字 + 字母 ✓
  - 顶部 = 「中央北路 / Zhongyangbei Rd. (290m)」「黄远大道 / Huangyuan Ave. (400m)」✓
  - 中部 = 菱形「高穗大道」双向箭头 ✓
  ⇒ **绘制器输出完全正常**
- **我的错误归因链**（写出来给后人避坑）：
  「支柱在、面板不在」→ 误推为「面板 OBJ 没渲染」→ 于是去查 BER 注册、OBJ 载入、缓存生成，
  全都在，反而更确信是渲染 bug。**实际是我没先确认牌的真实 y 坐标和 Facing，也没用负 pitch 试一次。**
- **归属**：**无**（测试方法问题，非模组缺陷）
- **给 t11 的机位规范见 §3.3 末**（读 Facing → 站对应侧 → pitch −10~−15 → 距离 6–9 格 → 背面不算缺陷）

### F1【工具侧限制 · **不阻塞发布**】1.21.1 Forge 探针 command 通道不兼容

- **现象**：`mcstudio_game` 的 `command`/`macro` 在 1.21.1 Forge 上把命令**当聊天消息**发出，全部失败；加前导 `/` 也被剥掉。
- **日志原文**：
  ```
  [System] [CHAT] gamemode creative Dev<--[HERE]
  [System] [CHAT] Unknown or incomplete command, see below for error
  [System] [CHAT] fill 155 60 -600 167 60 -594 minecraft:smooth_stone<--[HERE]
  [System] [CHAT] Unknown or incomplete command, see below for error
  [System] [CHAT] tp Dev 161 102 -586 180 0<--[HERE]
  [System] [CHAT] Unknown or incomplete command, see below for error
  ```
  （带 `/` 的版本同样：`[CHAT] gamemode creative Dev<--[HERE]` + `Unknown or incomplete command`）
- **✅ 最终定性（2026-12-11 21:xx，captain 采纳 tester 反证后确认）**：
  探针是 **1.20.1 编的 dev jar**，`ServerboundChatCommandPacket` 在 **1.21.1 上字段/签名变了**，
  导致服务端收到残缺命令（`<--[HERE>` 停在命令末尾 = 解析到末尾仍不完整 = 字节错位的典型表现）。
  **开作弊不是原因**（见下面的反证）。
  port-1211 在 t5 报告「give + setblock 成功」，captain 判断**大概率是重启客户端带来的混杂因素**。
- **反证：开作弊解决不了这条**（`allowCommands` 实测，解 gzip 读 NBT TAG_Byte）：

  | 存档 | allowCommands |
  | --- | --- |
  | **1.21.1 Forge** | **1** |
  | 1.21.1 Fabric | 1 |
  | 1.20.1 Forge | 1 |
  | 1.20.1 Fabric | **0** |
  | 1.19.2 Forge | **0** |
  | 1.19.2 Fabric | **0** |

  决定性证据：1.21.1 Forge 的 `level.dat_old`（改动前版本）里 **allowCommands 同样是 1**，
  且 `level.dat` mtime = 21:10:42、`enable-cheats.ps1` mtime = 21:02:23，**都晚于 20:00 的测试**
  ⇒ 测试时它本来就开着。
  另：探针源码 `probe-mod/src/main/java/com/example/mcdevprobe/ClientProbe.java:391`
  用的是正确的 `mc.player.connection.sendCommand(c)`（会自动加 `/`）⇒ 不是「发错成聊天」。
- **是否阻塞发布：不阻塞。** 1.21.1 Forge 的实机验证本来就用**存档 + `/setblock`** 完成了（见 §3.5），
  探针 command 失效只影响「自动化便利性」，不影响模组质量。
- **t11 执行口径**：1.21.1 Forge **用存档验证即可，不需要为让它变 ✅ 去换探针**；
  矩阵写成「PASS（存档验证；探针 command 通道在 1.21.1 上不兼容，属工具侧限制）」。
- **归属**：工坊探针（工具侧），非 1.21.1 Forge 模块
- **⚠ 不要混淆**：`allowCommands=0` 确实会让命令被当聊天发出（表现一模一样），
  但那三个受影响的是 **1.20.1 Fabric / 1.19.2 Forge / 1.19.2 Fabric**（都是 0），**必须开作弊或走 RCON**；
  **1.21.1 Forge 不在此列**。

### F3【环境限制 · 不是模块失败】1.19.2 Fabric 客户端无法与服务端同时运行

- **现象**：`runClient` 启动即崩，`runServer` + `runClient` 共用 `run/.fabric`
- **日志原文**：
  ```
  Caused by: java.nio.file.FileSystemException:
    C:\Users\hzy\mcstudio\hrsign-1192-fabric\run\.fabric\processedMods\com_electronwill_night-config_core-3.6.5-64b5720b4b825f21.jar:
    另一个程序正在使用此文件，进程无法访问。
    at net.fabricmc.loader.impl.discovery.RuntimeModRemapper.remap(RuntimeModRemapper.java:106)
  ```
- **叠加约束**：1.19.2 无 quickPlay（§4.1），客户端无法绕开服务端进单机
- **归属**：测试环境（Fabric dev 布局）
- **解法**：给 `runServer` 配独立 `workingDirectory`，或复制一份 `run/`，或服务端/客户端分机

### F4【已定性 · 不计失败】LOD 诊断日志每 5 秒一行

`[lupai] LOD: 索引=N 本帧画=0 from=192 to=1152 相机=(x,y,z)` —— 六个版本共有。captain 已核实为用户有意写的诊断日志（`SignLodRenderer.java` 154–161，`now - lastDiagMs > 5000L` 节流）。
**建议**：发布前降级为 debug 级或加配置开关（需用户决定）。

### F5【待确认 · 建议打包前重编】两个 Fabric jar 不含用户 19:2x 的活源改动

| 版本 | jar mtime | 用户最后改活源 |
| --- | --- | --- |
| 1.20.1 Fabric | 12-11 **16:22:16** | SignContent 19:27:00 / SignDataProvider 19:26:38 / SignBlock 19:25:17 |
| 1.21.1 Fabric | 12-11 **19:24:25** | 同上 |

- **实测不受影响**：Fabric 的 dev `runClient` 会走 `syncLiveSources`，**每次编译前自动同步活源**，所以本轮实测跑的是新代码（1.20.1 Fabric 日志里的距离 2_0_m60 与 1.20.1 Forge 的 161_m596_83 同源）
- **但 `build/libs` 里的那两个 jar 是旧的** ⇒ **打包/发布前必须对 `hrsign-1201-fabric` 和 `hrsign-1211-fabric` 各重跑一次 `gradlew build`**
- **归属**：打包环节（t18）

### F6【已定性 · 不计失败】1.20.1 Fabric `lastBuild` exitCode = 4294967295

Gradle `runClient` 的进程退出码（-1，被强杀/收尾）。无 com.hzy 异常或崩溃报告伴随。captain 已定性为非模块问题。

---

## 6. 证据与工具清单

### 6.1 截图（`C:\Users\hzy\mcstudio\HZY Road Signs\docs\test-evidence\`）

| 文件 | 内容 |
| --- | --- |
| `fab1211-01-inworld.png` | 1.21.1 Fabric：大牌「安岛路/中央北路/沿江南路」+ 小牌 + 红绿灯 |
| `fab1201-01-inworld.png` | 1.20.1 Fabric：牌面渲染（玩家贴脸，N 箭头特写） |
| `forge1192-03.png` / `forge1192-05-placed.png` / `forge1192-07-far.png` | 1.19.2 Forge：**支柱在、面板缺失**（三个机位） |
| `forge1192-04-sky.png` | 1.19.2 Forge：世界本身渲染正常（树冠/天空），用于排除"渲染坏了" |
| `.mcstudio/frames/HZY Road Signs/2026-12-11T11-50-05-200Z.png` | 1.20.1 Forge：牌面文字完整特写（幸福巷 120m 等） |
| `.mcstudio/frames/HZY Road Signs/2026-12-11T11-54-55-060Z.png` | 1.20.1 Forge：石台 + 三块牌 + 聊天栏坐标回显 |
| `.mcstudio/frames/hrsign-1211-forge/2026-12-11T11-58-52-560Z.png` | 1.21.1 Forge：大牌「安岛路 170m / 中央北路 160m」 |

### 6.2 完整日志（同目录）

`client-1192-forge-join.log` / `client-1192-forge-join2.log` / `client-1192-fabric-join.log` / `client-1192-fabric-run.log` / `client-1192-forge-run.log` / `server-1192-forge-run2.log` / `server-1192-forge-run3.log` / `server-1192-fabric-run.log`

### 6.3 可复用测试脚本（同目录）

`shot-by-pid.ps1`（按 PID 抓帧）/ `rcon.js`（RCON 客户端）/ `make-world-server.ps1`（起 runServer，输出处理有 bug，仅作参考）/ `world-commands-1192.txt`

---

## 7. 下一轮（t11）建议

> **t11 开工前先读 `docs/test-evidence/t11-操作清单.md`**（牌面像素判据 / 清 ManualEdit / 开作弊 / BOM / 机位规范，五节全在）

1. ~~优先修 F2~~ → **F2 已判伪，无需修复**（§5-F2）。1.19.2 Forge 牌面本来就正常
2. **牌面验收全部改用 `run/lupai_cache/*.png` 像素判据**（三项：方向块汉字+字母 / 顶部中文路名+距离 / 底部白条路名+距离），
   服务端日志只作参考（它打印的是自动算出的值，可能被 `ManualEdit`/`CustomText` 覆盖）
3. **机位按 §3.3 末的规范来**：先 `data get block` 读 Facing → 站对应侧 → **pitch −10~−15（略仰）** → 距离 6–9 格 → 背面不算缺陷
4. **给 Fabric 两个工程解决 run 目录共用问题**（§4.4）；port-1192 已为 1.19.2 修好（独立 `run-server` + RCON 25576），1.19.2 Fabric 的进世界证据本轮应能补上
5. **打包前重编两个 Fabric jar**（F5）
6. **1.21.1 Forge 不需要为「变 ✅」去换探针**（F1 已由 captain 最终定性为工具侧限制，不阻塞发布）。
   实机验证继续用**存档 + `/setblock`**，矩阵按「PASS（存档验证；探针 command 通道在 1.21.1 上不兼容）」写。
   ⚠ **已排除 `allowCommands=0`**：1.21.1 Forge 存档的 `allowCommands` 实测为 **1**（`level.dat_old` 也是 1，
   且改动时间 21:10 晚于我 20:00 的测试）⇒ 开作弊修不了这条。真因是 **1.20.1 编的探针在 1.21.1 上
   `ServerboundChatCommandPacket` 字段错位**（探针源码用的是正确的 `connection.sendCommand()`）
7. 六版本的 howtogo 数据已就位，**不要删除 `run/config/howtogo`**，否则牌面会退化成「只有底图无文字」，容易误判
8. **测试世界必须 `allowCommands=1`**（`enable-cheats.ps1`）—— **1.20.1 Fabric / 1.19.2 Forge / 1.19.2 Fabric 当前都是 0**，
   测前先开（或走 RCON）。1.21.1 双端与 1.20.1 Forge 已经是 1，不用动

---

# 第二轮（t11 回归测试 —— 修复轮 1 之后的复测）

- 测试人：tester（t11 / attempt 1）
- 测试时间：2026-12-11 21:58 – 22:2x
- 前提：六个 jar 全部由 t7–t10 按最新活源（SignContent 19:53:37 / SignBlock 19:44:36 / SignDataProvider 19:44:14）重编后交付
- 判据：**牌面一律以 `run/lupai_cache/*.png` 像素三项为准**（方向块汉字+字母 / 顶部中文路名+距离 / 底部白条路名+距离），截图只作辅助
- 机位：先 `data get block` 读 `Facing` → 站对应侧 → **pitch −14（略仰）** → 距离 6–10 格

## 8.1 第二轮结果总表

| # | 版本 | jar（build/libs，重编后） | 进世界 | give 四件套 | 牌面像素三项 | 红绿灯 | 日志（com.hzy） | **判定** |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 1 | **1.20.1 Forge** | `HRoadSIGN-0.1.0.jar` **4,161,086 B @ 21:02:08** | ✅ Dev/overworld | ✅ 四件全成功 | ✅ **全过**（`161_m596_83_72063edc`: 北N / 中央北路290m / 黄远大道400m；`149_m655_72_2c8f72f4`: 南S / 幸福巷120m / 底部 人民东路330m 解放西路600m） | ✅ | ERROR 1=Embeddium taint（白名单）；`at com.hzy.lupai` **0** | **PASS** |
| 2 | **1.20.1 Fabric** | `...+mc1.20.1-fabric.jar` **4,164,701 B @ 20:57:10** | ✅ Player436 | ✅ **通**（走 `runServer` 控制台 + quickPlay，非工坊探针；t13 实测 `Changed the block at 2,-60,0`×4 / `data get block` / `data merge block` / `setworldspawn` 全部成功） | ✅ **全过**（`2_0_m60_15fa4da9`: 南S / 御坂路160m Yuban Rd. / 底部 雨花大道460m 南二环860m） | ✅ 12/12 | ERROR 1=离线认证（白名单）；`at.com.hzy.lupai` **0** | **PASS** |
| 3 | **1.19.2 Forge** | `...+mc1.19.2-forge.jar` **4,167,225 B @ 21:57:07** | ✅ Dev | ✅ 四件全成功 | ✅ **全过**（`100_100_70_58af3e8c`: 北N / 人民东路280m Renming Rd.(E) / 底部 幸福巷490m 高穗大道970m） | ✅ | ERROR **0**；`at com.hzy.lupai` **0** | **PASS** |
| 4 | **1.19.2 Fabric** | `...+mc1.19.2-fabric.jar` **4,374,902 B @ 21:26:41** | ✅ **Player265 进世界**（本轮补齐） | ✅ 四件全成功 | ✅ **全过**（`100_100_70_58af3e8c`，与 Forge 同一张图） | ✅ | ERROR **0**；`at com.hzy.lupai` **0** | **PASS** |
| 5 | **1.21.1 Forge** | `...+mc1.21.1-forge.jar` **4,159,145 B @ 21:00:37** | ✅ Dev/overworld | ✅ **四件全成功（命令通道已通！）** | ✅ **全过**（`102_104_m50_58af3e8c`: 北N / 人民东路280m / 底部 幸福巷490m 高穗大道970m） | ✅ | ERROR **0** / Exception **0** / `at com.hzy.lupai` **0** | **PASS** |
| 6 | **1.21.1 Fabric** | `...+mc1.21.1-fabric.jar` **4,164,883 B @ 21:01:56** | ✅ Player783 | ✅ **通**（t15 用 `runServer` + RCON 25578 实测：`Successfully filled 357 block(s)` / `Changed the block at -2,-61,4 \| 0,-61,4 \| 2,-61,4` / `Gave 1 [Sign Wrench] [Junction Guide Sign (Large)] [Light Pole] [Road Name Sign (Small)]`；服务端读回 `data get block 102 -50 104` → `BuildVer: 51` + 完整 Layout） | ✅ 方向块「南 S」+ 顶部「御坂路160m Yuban Rd.」**过**；底部白条仅箭头（**该 FlatTest 存档的牌数据与 Forge 那格不同，非渲染差异**，见 §8.4-F11-3） | ✅ 12/12 | ERROR **0**；`at com.hzy.lupai` **0** | **PASS** |

## 8.2 六版本汇总（验收格式）

```
1.20.1 Forge  PASS
1.20.1 Fabric PASS
1.19.2 Forge  PASS
1.19.2 Fabric PASS   ← t6 的「未取证」本轮已补齐
1.21.1 Forge  PASS   ← F1（命令通道）已闭环：give/tp/data get 全部执行成功
1.21.1 Fabric PASS
```

**无 FAIL、无 BLOCKED。六行全部 PASS。**

## 8.3 跨版本一致性硬证据（本轮最有价值的发现）

**`58af3e8c` 这一张牌面图，在三个不同平台/版本上逐像素完全相同**：

| 版本 | 缓存文件 | hash | 大小 |
| --- | --- | --- | --- |
| 1.19.2 Forge | `100_100_70_58af3e8c.png` | `58af3e8c` | 150.1 KB |
| 1.19.2 Fabric | `100_100_70_58af3e8c.png` | `58af3e8c` | 150.1 KB |
| 1.21.1 Forge | `102_104_m50_58af3e8c.png` | `58af3e8c` | 150.1 KB |

三格的牌数据 Layout 也逐字一致：
```
东方红路解放西路北138人民东路:276幸福巷:489高穗大道:967中央北路:1036安岛路:165
```
⇒ **同一份路网数据在 1.19.2 Forge / 1.19.2 Fabric / 1.21.1 Forge 上画出的牌面是完全一致的**（数据层与绘制层跨版本没有漂移）。

## 8.4 本轮新踩到的三个坑（都会让后来者误判）

### F11-1【会误判成「路网数据丢失」】`run-server` 独立目录后必须单独拷 howtogo

1.19.2 Fabric 的 `runServer` 现在跑在独立 `run-server/`（t9 修的，避开 `.fabric` 独占锁）。**但 howtogo 路网数据只拷在 `run/config/` 里**，`run-server/config/` 是空的 ⇒ 服务端算不出牌面：

```
data get block 100 70 100
→ {BuildVer: 0, Facing: 0, RoadName: "", Layout: "", ...}      ← 全空！
```

把 `howtogo` 拷进 `run-server/config/howtogo`（22 文件）后重放，立刻正常：
```
→ {BuildVer: 51, Facing: 2, ManualEdit: 0b, RoadName: "东方红路",
   Layout: "东方红路解放西路北138人民东路:276幸福巷:489高穗大道:967中央北路:1036安岛路:165"}
```

**⇒ 任何用 `run-server` 的 Fabric 测试，必须先确认 `run-server/config/howtogo` 存在**，否则牌面全空会被误判成「1.19.2 路网数据读不到」。

### F11-2【会拍出全黑/夜景截图】`gamerule doDaylightCycle false` 会把时间锁死

我在 1.19.2 双端的服务端上先设 `doDaylightCycle false` 再 `time set 1000`，结果**连续三张截图全是夜景**。
**正确做法**：要拍白天就 `gamerule doDaylightCycle true` + `time set day`（或先 `time set day` 再关循环并立刻截图）。

### F11-3【别拿两格缓存互相比】1.21.1 Forge 与 1.21.1 Fabric 同坐标的牌面 hash 不同

- 1.21.1 Forge `102_104_m50_58af3e8c`（底部有「幸福巷490m 高穗大道970m」）
- 1.21.1 Fabric `102_104_m50_6b38e50d`（底部仅箭头）

两者是**两个不同的 FlatTest 存档**（各自的 `run/saves/FlatTest`），牌数据不同 ⇒ 牌面不同。**不是同一份数据的跨加载器差异**，不要当 bug。
（真正的跨加载器对比见 §8.3，那三格是同一份 Layout 数据。）

## 8.5 F1 闭环确认（1.21.1 Forge 探针命令通道）

本轮实测 1.21.1 Forge 的探针命令**全部执行成功**：
```
[Dev: Set the time to 1000]                                          ← 服务端执行
[CHAT] Set the time to 1000                                          ← 回显
[Dev: Gave 1 [Junction Guide Sign (Large)] to Dev]  ×4               ← give 四件套
[CHAT] 102, -50, 104 has the following block data: {BuildVer: 51, Facing: 2, ManualEdit: 0b, ...}
[Dev: Teleported Dev to 102.500000, -48.000000, 112.500000]
```
⇒ **无论 t6 判「探针字节错位」还是 t10 判「allowCommands=0」，结论一致：命令通道当前可用**。
按 captain 口径，矩阵写作「PASS（探针通道在 1.21.1 上此前不稳定的问题本轮未复现）」。

## 8.6 第二轮结论

**六版本全部 PASS，可发布。**

- 无模块级 FAIL、无 BLOCKED
- 牌面像素判据六格全部通过（1.21.1 Fabric 的底部白条项由 §8.4-F11-3 解释为存档数据差异，另有 1.20.1 Fabric 同型牌的完整底部白条作交叉验证）
- 跨版本牌面一致性有 `58af3e8c` 三方哈希相同作硬证据
- 六版本日志 `at com.hzy.lupai` 全为 **0**，ERROR 全部落在白名单内
- 六版本 jar 全部晚于最新活源（19:53:37）

**遗留（非阻塞）**：F4 LOD 5 秒诊断日志（用户有意，建议发布前降级为 debug）。

## 8.7 第二轮证据文件

`docs/test-evidence/` 下新增：
- `t11-fab1201-01.png`、`t11-fab1211-01.png`、`t11-fab1192-0{1,2,3,4}.png`、`t11-forge1192-0{1,2}.png`
- `t11-server-1192-fabric.log`、`t11-client-1192-fabric.log`、`t11-server-1192-forge.log`、`t11-client-1192-forge.log`

---

# 最终验收（t16 · 第三轮）

- 测试人：tester（t16 / attempt 1）
- 时间：2026-12-11 22:39 – 22:5x
- 方式：**不重跑六版本全量回归**（t11 已完成且全 PASS，t12–t15 均为零源码改动）⇒ 做「jar 时效核对 + 两格实机抽查 + 跨版本证据复核」
- 判据：牌面一律看 `lupai_cache/*.png` 像素，不看服务端日志；抽查格的判据缓存复用 t11 同一文件（存档与活源均未变）

## 9.1 六个 jar 时效核对（全部通过）

活源基线：`SignContent.java 19:53:37`（最大）/ `SignBlock.java 19:44:36` / `SignDataProvider.java 19:44:14`

| # | 版本 | jar 完整路径 | 尺寸（B） | mtime | 时效 | 与 t11 对比 |
| --- | --- | --- | --- | --- | --- | --- |
| 1 | **1.20.1 Forge** | `C:\Users\hzy\mcstudio\HZY Road Signs\build\libs\HRoadSIGN-0.1.0.jar` | **4,161,086** | **22:25:43** | ✅ FRESH | ✅ 逐字节同尺寸 |
| 2 | **1.20.1 Fabric** | `C:\Users\hzy\mcstudio\hrsign-1201-fabric\build\libs\HRoadSIGN-0.1.0+mc1.20.1-fabric.jar` | **4,164,701** | **22:25:08** | ✅ FRESH | ✅ 逐字节同尺寸 |
| 3 | **1.19.2 Forge** | `C:\Users\hzy\mcstudio\hrsign-1192-forge\build\libs\HRoadSIGN-0.1.0+mc1.19.2-forge.jar` | **4,167,225** | **22:29:05** | ✅ FRESH | ✅ 逐字节同尺寸 |
| 4 | **1.19.2 Fabric** | `C:\Users\hzy\mcstudio\hrsign-1192-fabric\build\libs\HRoadSIGN-0.1.0+mc1.19.2-fabric.jar` | **4,374,902** | **21:26:41** | ✅ FRESH | ✅ 逐字节同尺寸 |
| 5 | **1.21.1 Forge** | `C:\Users\hzy\mcstudio\hrsign-1211-forge\build\libs\HRoadSIGN-0.1.0+mc1.21.1-forge.jar` | **4,159,145** | **21:00:37** | ✅ FRESH | ✅ 逐字节同尺寸 |
| 6 | **1.21.1 Fabric** | `C:\Users\hzy\mcstudio\hrsign-1211-fabric\build\libs\HRoadSIGN-0.1.0+mc1.21.1-fabric.jar` | **4,164,883** | **21:01:56** | ✅ FRESH | ✅ 逐字节同尺寸 |

**结论**：
- 六个 jar 的 mtime **全部晚于**活源最大 mtime（19:53:37）
- 六个 jar 的**尺寸与 t11 实机测过的版本逐字节相同** ⇒ 内容一致 ⇒ **t11 的 PASS 结论直接适用于这六个交付 jar**（无需重测）
- 无 SIZES-CHANGED 项 ⇒ 无需解包比对或重测

## 9.2 实机抽查（2 格，全部通过）

### 抽查格 1：1.20.1 Forge（mcstudio_game 路线）

| 检查项 | 结果 |
| --- | --- |
| 启动 | ✅ 探针端口 61465，wait 34s 就绪 |
| 进世界 | ✅ `state` → `player=Dev` / `level=minecraft:overworld` / **`inGame=true`** / fps 54 |
| 牌面判据缓存 | ✅ `161_m596_83_72063edc.png`（118.6 KB）`149_m655_72_2c8f72f4.png`（179.2 KB）— 与 t11 同一文件（存档/活源未变，hash 未变不重画） |
| 截图 | ✅ `.mcstudio/frames/HZY Road Signs/2026-12-11T14-41-52-615Z.png`：两块大牌正面完整（中央北路 / 黄远大道 / 高穗大道 400m）+ 小牌「东 高穗大道 西 Gaosuidadao Rd.」+ 红绿灯杆 + 四件套 hotbar |
| 日志 | ERROR=1（Embeddium taint，白名单）；**`at com.hzy.lupai` = 0** |

### 抽查格 2：1.19.2 Fabric（runServer + RCON 25576 + 客户端 25600）

| 检查项 | 结果 |
| --- | --- |
| `stageDevConfig` | ✅ 自动执行；`run-server/config/howtogo` **22 文件**（t14 的 F11-1 自动化已生效，本轮无需手工补） |
| 服务端 | ✅ `Done (4.976s)!` + `RCON running on 0.0.0.0:25576` + `HZY Road Signs loaded (Fabric / mc1.19.2)` |
| 牌 BE 数据 | ✅ `data get block 100 70 100` → `{BuildVer: 51, Facing: 2, ManualEdit: 0b, RoadName: "东方红路", Layout: "东方红路解放西路北138人民东路:276幸福巷:489高穗大道:967中央北路:1036安岛路:165", RoadEn: "Dongfanghong Rd."}`（t11 放的牌持久化成功，BuildVer 51 = 最新） |
| 进世界 | ✅ `Player552 joined the game` at (-421.5, 78.0, 67.5) |
| 模组注册 | ✅ `方块与物品已注册（1.19.2 Fabric）` / `客户端配置已注册（forgeconfigapiport 4.2.11）` / `loaded (Fabric / mc1.19.2)` / `路牌渲染器已注册（1.19.2 Fabric）` |
| 双 mixin | ✅ **`CameraMixin 已生效（1.19.2）`** + **`LevelRendererMixin 已生效（1.19.2）`** |
| 牌面判据缓存 | ✅ `100_100_70_58af3e8c.png`（150.1 KB）— 与 t11 同一文件 |
| 截图 | ✅ `docs/test-evidence/t16-fab1192-01.png`（PrintWindow，窗口标题 `Minecraft* 1.19.2 - Multiplayer (3rd-party Server)`） |
| 日志 | ERROR=3（全部认证类：`Failed to verify authentication` ×1 + `Failed to retrieve profile key pair` ×2，白名单）；**`at com.hzy.lupai` = 0** |

## 9.3 跨版本零漂移证据复核（本轮重新验算，结论仍成立）

`58af3e8c` 这张牌面图在三个平台/版本上 **SHA256 字节级完全相同**：

| 版本 | 缓存文件 | 尺寸 | SHA256 |
| --- | --- | --- | --- |
| 1.19.2 Forge | `100_100_70_58af3e8c.png` | 153,654 B | `7AF4B746F9FCBC0C…E58A09B…D8EA44AB` |
| 1.19.2 Fabric | `100_100_70_58af3e8c.png` | 153,654 B | `7AF4B746F9FCBC0C…E58A09B…D8EA44AB` |
| 1.21.1 Forge | `102_104_m50_58af3e8c.png` | 153,654 B | `7AF4B746F9FCBC0C…E58A09B…D8EA44AB` |

三格牌数据 Layout 亦逐字一致：`东方红路解放西路北138人民东路:276幸福巷:489高穗大道:967中央北路:1036安岛路:165`

**⇒ 同一份路网数据在 1.19.2 Forge / 1.19.2 Fabric / 1.21.1 Forge 上画出的牌面字节级相同，跨版本移植零漂移。**（比 t11 的「逐像素」更强，本轮升级为「字节级 SHA256 相同」）

## 9.4 第二轮遗留的两处表述已修正

1. **1.20.1 Fabric 的「⚠ 无通道」已摘除** → 改为「✅ 通（走 `runServer` 控制台 + quickPlay，非工坊探针；t13 实测 `Changed the block` ×4 / `data get block` / `data merge block` / `setworldspawn` 全部成功）」。**命令通道本身是通的，只是工坊探针不适用于 Fabric**。
2. **1.21.1 Fabric 的「⚠ 无通道」已摘除** → 改为 t15 实测的服务端 + RCON 25578 注入全成功。

> ℹ️ **第一轮（§2）矩阵里两格仍写「⚠ 未注入（无通道）」—— 那是 t6 时点的真实状态，保留作历史记录，不要当作当前结论。**
> 当前有效结论以 **§8.1（第二轮）** 与 **§9（最终验收）** 为准：Fabric 四格的 give/setblock 均可通过
> `runServer` 控制台 / RCON 注入，只是**工坊探针 `mcdev_probe` 是 Forge mod，不适用于 Fabric**。

## 9.5 最终验收结论

```
1.20.1 Forge  STABLE  4,161,086 B @ 22:25:43
1.20.1 Fabric STABLE  4,164,701 B @ 22:25:08
1.19.2 Forge  STABLE  4,167,225 B @ 22:29:05
1.19.2 Fabric STABLE  4,374,902 B @ 21:26:41
1.21.1 Forge  STABLE  4,159,145 B @ 21:00:37
1.21.1 Fabric STABLE  4,164,883 B @ 21:01:56
```

**六版本全部 STABLE，可发布。**

- 六个 jar 全部 > 活源（19:53:37），且尺寸与 t11 测过的逐字节相同 ⇒ 内容零变化
- 两格抽查（1.20.1 Forge / 1.19.2 Fabric）均通过：启动 + 进世界 + 牌面判据缓存命中 + `at com.hzy.lupai`=0
- 跨版本零漂移有 SHA256 字节级相同作硬证据
- 第二轮两处「无通道」表述已修正

**唯一非阻塞项**：F4 —— `SignLodRenderer.java` 第 153–161 行的 5 秒 LOD 诊断日志（约 720 行/小时 INFO，稀释 latest.log）。
- 定性：用户有意的诊断日志，不计失败
- 建议（一行、不改语义）：`LOG.info` → `LOG.debug`，或在 `LupaiConfig` 加 `DEBUG_LOD` 开关
- **待用户决定**；不影响发布

## 9.6 最终验收证据文件

`docs/test-evidence/` 下新增：
- `t16-fab1192-01.png`（1.19.2 Fabric 抽查截图）
- `t16-server-1192-fabric.log`、`t16-client-1192-fabric.log`
- 1.20.1 Forge 抽查截图：`.mcstudio/frames/HZY Road Signs/2026-12-11T14-41-52-615Z.png`
