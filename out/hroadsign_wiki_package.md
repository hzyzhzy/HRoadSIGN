# HRoadSign Wiki 文档资料包（供 HZYMTR Wiki 录入）

> 资料依据：GitHub 仓库 `hzyzhzy/HRoadSIGN`（正式分支 `main`，本地工作分支 `master`）；最新正式版 `v0.1.1` → commit `cdb3d080064d432b944c28e64437fa6caec3a27a`；`v0.1.0` → commit `e4279096aaea8bd2272ea014e8f99b3b502f2924`。GitHub Releases API（全部 2 个 release）与六个发布资产的 SHA-256 已逐一核对；源码与模组元数据以 v0.1.1 发布 jar 为准。核验日期：**2026-12-20（北京时间）**。
> 归属口径：HRoadSIGN（模组 id：`lupai`）是 HZYMTR 城市配套的 Minecraft 路牌 / 交通设施模组，作者 hzy（GitHub `hzyzhzy`）。**没有证据**表明它与 ANTE、hANTE、MTR 或其他模组存在继承、分支或依赖关系；MTR、黑山车流仅作可选联动对象，详见正文。仓库未写明「归 HZYMTR 工作室所有」的正式声明（待确认）。
> 状态标签说明：`已确认`＝发布资产 / 源码 / 元数据直接证实；`已验证`＝有实机或构建实测记录；`未验证`＝只有构建元数据下限或未实测；`不适用`；`待确认`＝资料缺口；`开发中`＝仓库工作区有改动但**未发布**。

---

## 1. 资料索引与页面映射

### 1.1 来源索引

| 现有资料 / 来源 | 主题 | 建议 Wiki 页面 / 章节 | 状态 | 适配说明 |
| --- | --- | --- | --- | --- |
| GitHub 仓库 `hzyzhzy/HRoadSIGN`（public，默认分支 `main`） | 全部 | 全站 | 已确认 | 仓库地址以 GitHub API 实测为准；当前 commit `cdb3d08`（v0.1.1） |
| GitHub Releases：`v0.1.0`、`v0.1.1` | 版本、资产、校验值 | 获取与安装 / 版本记录 | 已确认 | 仅此两个 release 是正式发布；0.1.2 未发布 |
| `README.md`（v0.1.0 时代撰写） | 大牌版面、界面、LOD、数据来源 | 功能与使用 | 已确认（部分过时） | 「1.20.1 Forge」口径已过时（现有六格）；「`/lupai sign text`」命令在 v0.1.1 中不存在（按源码为准） |
| `LICENSE`（AGPL-3.0 全文）、`LICENSE-ASSETS.md`（资源 ARR） | 许可 | 首页 / 下载页 / 基本信息 | 已确认 | 代码 AGPL-3.0、资源 ARR 分离许可；v0.1.0 release body 的「All Rights Reserved」与 jar 元数据冲突（见 §7） |
| `release/RELEASE.md`（仓库根 `RELEASE.md` 为 0.1.1 版） | 当前版本、变更记录、装哪里、回滚 | 版本记录 / 获取与安装 | 已确认 | 仓库根 `RELEASE.md` 还停在 0.1.1；0.1.2 未写入 |
| `docs/`（29 个开发者文档） | 实现细节、测试记录、移植笔记、MTR/车流集成设计 | 兼容与迁移 / 已知限制（只取结论） | 遗留 | 内部工程文档，不适合直接搬上 Wiki；只引用其中已确认结论 |
| `AGENTS.md` 的「📦 项目状态（2026-12-14 · 0.1.1）」节 | 六格矩阵、第三方集成状态、已知限制 | 兼容与迁移 / 已知限制 | 已确认 | 该节自述「当前现状的唯一权威」 |
| 六个发布 jar 的 `mods.toml` / `fabric.mod.json` / `zh_cn.json` | 版本、作者、依赖、界面名称 | 基本信息 / 配置 / 命令 | 已确认 | 最高可信度，逐项从 v0.1.1 发布 jar 读取 |
| 源码：`LupaiConfig.java`、`PosterCommand.java`、`Lupai.java`、`ModBlocks` 等 | 配置键、命令、注册名 | 配置参考 / 命令与权限 | 已确认 | 默认值与范围取自配置类；0.1.1 发布 jar 中不含 0.1.2 的 `max_height_diff` 等新增项 |
| GitHub `Releases v0.1.0 body` | 0.1.0 功能与限知 | 版本记录 | 已确认 | 0.1.0 body 有旧错误（车流矩阵已被 0.1.1 说明纠正） |
| CurseForge 项目（`authors.curseforge.com` 项目 1883636，HRoadSIGN） | 分发渠道 | 获取与安装 | 待确认 | 2026-12-18 已提交 6 个 0.1.0 文件，状态 Under Review / Scanning；页面 403 未能复核当前审核状态 |
| Modrinth 搜索 `hroadsign` | 分发渠道 | 获取与安装 | 不适用（无结果） | Modrinth API 搜索返回 0 条，尚未上线 |
| 维护者提供的信息（对话：0.1.2 进行中、1.21.1 改 NeoForge、1.19.2 无创造标签等） | 规划 | 版本记录 / §7 | 待确认 | 均为**未发布**，不写进正式文档，只见 §7 |

### 1.2 建议 Wiki 页面清单

| 页面 | 内容 | 状态 |
| --- | --- | --- |
| 概览 | 简介、归属、六格矩阵、状态 | 新增 |
| 功能与使用 | 三块牌子 + 警示立牌 + 红绿灯 + 界面 / LOD / 路网数据 | 新增（README 适配） |
| 获取与安装 | 六格下载表、SHA-256、前置、客户端 / 服务端、升级回退 | 新增 |
| 配置参考 | `lupai-client.toml` 全部配置项 | 新增 |
| 命令与权限 | `/lupai` 子命令 | 新增 |
| 数据与开发 | 路网数据、`roads_en.json`、内部网络包（无公开 API） | 新增（资料有限） |
| 兼容与迁移 | 已验证 / 未验证 / 不支持、旧版迁移、备份 | 新增 |
| 已知限制 | 限制清单 | 新增 |
| 版本记录 | v0.1.0、v0.1.1 | 新增 |
| FAQ | 常见问题 | 新增 |

---

## 2. 可直接使用的简介与基本信息

### 2.1 正式简介（约 210 字）

HRoadSIGN（模组 ID：`lupai`）是 HZYMTR 城市配套的 Minecraft 公路标识与交通设施模组。它读取 howtogo 路网数据，自动推算路口指路牌、路名牌、自定义图片牌、施工警示立牌等牌面的中英文内容与距离，绘制成贴图并缓存，再以自定义 OBJ 模型渲染。模组另提供可编辑红绿灯杆：支持模组自带四相位循环，可跟随黑山车流相位，并在 1.20.1 Forge 上与 MTR 3.x 联动、让列车红灯停驶。当前六格构建覆盖 Minecraft 1.19.2 / 1.20.1 / 1.21.1 的 Forge 与 Fabric。

### 2.2 基本信息表

| 项 | 值 |
| --- | --- |
| 名称 / 显示名 | **HRoadSIGN**（客户端「HZY 路名牌」物品组） |
| 简称 / 模组 ID | `lupai`（**不可改**：方块、物品注册名都由它决定，改了存档会丢牌） |
| 类型 | Minecraft 模组（路牌 / 交通设施 / 红绿灯 / 城市装饰） |
| 归属 / 作者 | hzy（GitHub `hzyzhzy`）；模组元数据作者字段：1.19.2 双端 `hzy`，其余四格 `DSH`（冲突见 §7） |
| 当前版本 | **0.1.1**（GitHub 最新 release，北京时间 2026-12-14 03:25:49 发布） |
| 适用 Minecraft | 1.19.2 / 1.20.1 / 1.21.1（各两条加载器，共六格） |
| 加载器 | Forge / Fabric |
| 运行前置 | Forge 端：仅对应版本 Forge（无额外必需前置）。Fabric 端：Fabric Loader、Fabric API、Forge Config API Port（版本见 §3.3）。可选：MTR 3.x（仅 1.20.1-Forge）、黑山车流 TrafficPulse（1.20.1-Forge / 1.20.1-Fabric / 1.21.1-Fabric） |
| Java 要求 | 1.19.2 / 1.20.1：Java 17+；1.21.1：Java 21+（来自 Fabric 元数据） |
| 当前状态 | 正式（1.21.1-Forge 在 mods.toml 描述中自标 **BETA**） |
| 仓库 | https://github.com/hzyzhzy/HRoadSIGN （分支 `main`） |
| 官方下载渠道 | GitHub Releases：https://github.com/hzyzhzy/HRoadSIGN/releases |
| 许可证 | 代码 **AGPL-3.0**；视觉 / 音频 / 美术资源 **ARR（All Rights Reserved）**，见 `LICENSE` 与 `LICENSE-ASSETS.md` |
| 维护者 | hzy（hzyzhzy） |
| 发布日期（最新） | 2026-12-14 03:25:49（北京时间） |

### 2.3 与 HZYMTR 工作室及已有产品的关系

- 这是 HZYMTR 城市配套模组：路网数据放在 `config/howtogo/…/mp_hzymtr.space/` 之类的服务器目录下（README、运行日志），作者 hzy 即 HZYMTR 作者。它服务于 HZYMTR 的路牌与交通设施建设。
- **没有任何证据**表明 HRoadSIGN 与 ANTE、hANTE、MTR 等模组存在继承、分支、依赖关系；MTR 与黑山车流是**可选联动对象**，不装也能正常使用。
- 仓库没有「归 HZYMTR 工作室所有」的正式书面声明 → `待确认`（Wiki 可以先写「HZYMTR 配套模组，作者 hzy」）。

### 2.4 重要提醒 / 风险声明（建议原文，放首页、下载页、迁移页显著位置）

1. **先备份存档**：模组的方块（`lupai:*`）写入存档；升级、回退、更换加载器 / 版本前请备份。
2. **模组 id `lupai` 不能改**，也不能与其它模组重名；同名冲突会导致存档里的路牌变成未知方块。
3. **MTR 必须是 3.x**（1.20.1 建议 `3.6.7.1`）。MTR 4.x 把包名迁到 `org.mtr.*`，本模组的桥接会**静默失效**（不报错，只是红灯不拦车）。
4. **MTR 联动只在 1.20.1-Forge 构建里**，其余五格完全没有 MTR 集成。
5. **黑山车流是可选依赖**：不装时红绿灯按本模组四相位工作（功能完整，只是不与车流同步）。
6. 1.19.2-Fabric **没有创造标签页**，只能 `/give` 取物品（见 §3.3）。
7. **资源为 All Rights Reserved**：贴图、模型、字体等未经作者书面许可不得复制、修改、再分发或商用；整合包整体收录未修改的官方 jar 允许。
8. **不要拿仓库未提交的 0.1.2 工作区自行构建当作正式版**：当前工作区是开发中状态（BUILD_VER 69，未打 tag、未发布）。

---

## 3. 按 Wiki 页面整理的完整正文

### 3.1 概览

HRoadSIGN 解决的是「城市路网里大量路牌手工摆放太麻烦」的问题：城市本来就有一份 howtogo 路网数据，模组在**服务端**按牌的位置和朝向推算每块牌该写什么（路口、路名、距离、方向），写入方块实体 NBT 再同步给客户端；客户端把牌面画成贴图并缓存（`lupai_cache` 目录），之后只在内容变化时重画。多人游戏里所有玩家看到的是同一块牌。

除了路牌，还提供可编辑的红绿灯杆（相位、横杆长度等），1.20.1 Forge 上可让 MTR ③.x 的列车在红灯前停驶，也可让红绿灯相位跟随黑山车流（TrafficPulse）。

### 3.2 功能与使用

#### 3.2.1 方块与物品（v0.1.1 发布 jar 的语言文件 + 源码为证）

| 注册名 | 中文名（语言文件） | 说明 |
| --- | --- | --- |
| `lupai:sign_big` | 路口指路牌（大） | 门架式，牌面 6×4 格、底边距地 7 格、总高 11 格；内容按来车方向推算 |
| `lupai:sign_small` | 路名牌（小） | 两块牌式的街名指示牌；东西 / 南北走向两套模板 |
| `lupai:sign_poster` | 自定义图片牌（大） | 复用大牌模型，牌面换成 `config/lupai/posters/` 里的任意图片 |
| `lupai:traffic_light` | 灯杆 | 可编辑红绿灯杆 |
| `lupai:warning_sign` | 施工警示立牌 | 0.1.0 新增的警示立牌 |
| `lupai:sign_wrench`（物品） | 路牌扳手 | 右击路牌切换主题；潜行右击重置并清缓存；手持它右击灯杆可编辑横杆长度 |
| `lupai:traffic_light_copier`（物品） | 灯杆复制工具 | 右击灯杆复制全部配置；右击其他方块在旁边复制一根；潜行右击清空 |

#### 3.2.2 大牌版面（README）

```
┌─────────────────────────────┐
│ 南S   顶部主路名 (距离)        │  ← 下一个路口相交的路名
│      English                │
│                             │
│ 左侧路名      中央菱形      右侧路名 │  ← 左转 / 当前路口 / 右转之后第一个交叉路
│ English                     │
│ (距离)        [箭头]        (距离) │
├─────────────────────────────┤
│ ↑ 下下一个路口 距离  下下下一个路口 距离 │  ← 底部白条
└─────────────────────────────┘
```

- 方向字按「看牌的人在往哪走」定：牌面朝北 → 来车向南 → 标「南 S」。
- 中文路名 / 英文行 / 距离各自字号统一；放不下先压字宽，压到 35% 仍放不下才缩字号。
- 左右两侧路名互为镜像；底部白条放两个路口。
- 小牌一律不写「辅道 / 辅路」，英文去掉 `Aux.`。

#### 3.2.3 数据来源（howtogo）

读取 `config/howtogo/` 下的文件：

```
config/howtogo/
  map_filter.json
  mtr_overlay_toggles.json
  <服务器目录>/
    minecraft_overworld.json   ← 节点 / 路段（主要用 name 字段）
    place_details.json
    _junctions.json            ← 路口聚类
```

#### 3.2.4 路名 → 英文（三层来源，先命中先用）

1. `config/lupai/roads_en.json` —— 自己维护的覆盖表（优先级最高）
2. 代码里的人工表（`SignContent.EN`）
3. `assets/lupai/roads_en.json` —— 内置拼音表（保证任何路名都有英文行）

环线单独处理：`北二环辅路` → `North 2nd Ring Aux. Rd.`，`西二环互通` → `West 2nd Ring Interchange`。

字体：`sign.ttf` 只覆盖路牌常用字，缺字依次回退到系统黑体 / 雅黑，最后回原字体。

#### 3.2.5 图形界面

手持**路牌扳手**（或 MTR 的刷子）**右击路牌**打开：

| 牌子 | 界面 |
| --- | --- |
| 海报牌 | 缩略图网格 + 分页，点一下换图 |
| 大牌 / 小牌 | 牌面实时预览 + 文字编辑 |

- 点牌面上的文字框选中槽位，镜头会放大 2 倍聚焦（缓出三次，约 0.2 秒）
- 牌面跟随鼠标轻微 3D 倾斜（±10°），点空白处取消聚焦
- 输入框预填当前显示文字
- 输入 `中文|English` 同时指定中英两行；只写中文时英文按新中文重新转写
- 手动编辑开关：关着跟随路网自动更新；打开后锁住，全按你改的来
- 小牌是真 3D 模型预览，切「正面 / 背面」时模型绕 Y 轴转过去
- ⚠ MC 1.20.1 的 `EditBox` 在 Windows 下拿不到中文输入法的字符（逐字变成 `?`）→ 界面上有**「粘贴」按钮**从系统剪贴板读文字

潜行右击 = 原来的快速操作（海报牌上一张 / 普通牌重置主题）。

#### 3.2.6 红绿灯（0.1.1）

- 灯杆方块 `lupai:traffic_light`：手持扳手右击可编辑横杆长度；潜行右击重置。
- 相位来源（配置 `signal.source`）：
  - `AUTO`（默认）：检测到黑山车流就跟随其放行相位，否则用本模组四相位
  - `VANILLA`：始终用本模组四相位（72 秒循环：南北直行 20 → 黄 3 → 南北左转 10 → 黄 3 → 东西直行 20 → 黄 3 → 东西左转 10 → 黄 3）
  - `TRAFFIC_PULSE`：强制跟随黑山车流（未安装时自动退回四相位）
- 客户端上报的相位会被服务端缓存 5 秒（TTL），用于服务端灯色判定（MTR 列车与灯同源）。
- `/lupai signal` 可在游戏内查看相位桥状态与相位来源。

#### 3.2.7 MTR 列车拦截（仅 1.20.1-Forge + MTR 3.x，0.1.1）

- 注入了 MTR 3.6.7.1 的 `TrainServer` / `Train`；`/lupai mtr` 可自检是否注入成功。
- 精确停车：注入 `Train#simulateTrain`，按「灯在轨道上的投影点」限速并夹位；关掉 `precise_stop` 会退回旧的 `isRailBlocked` 粗停（误差取决于铺轨节点间距）。
- 同一停止线只让最近的列车占位（`claimStop`），防止前后车穿模。
- 同一列车连续被拦超过 `hold_timeout_seconds`（默认 20 秒）会放行一次，防卡死。
- 配置为 CLIENT 类型，专用服务器上不读该 toml，列车逻辑走代码默认值（1 秒缓存）。

#### 3.2.8 黑山车流（TrafficPulse Heishan）联动

- 可联动构建：**1.20.1-Forge、1.20.1-Fabric、1.21.1-Fabric**。
- Fabric 端用 mixin 注入（`lupai-heishan.mixins.json`），**不改车流 jar、不打包车流类**；车流是**可选**依赖（`suggests`），没装时零噪音。
- 车流没装或没有车流过路口时，红绿灯按本模组四相位工作。

#### 3.2.9 远景 LOD（README）

| 距离 | 画什么 |
| --- | --- |
| ≤ 玩家视距（`getEffectiveRenderDistance() × 16`） | 完整 OBJ + 完整牌面贴图 |
| 视距 ~ 视距×2 | 极简低模（牌面薄板 + 立柱，12 面、顶点色、不加载贴图） |
| 视距×1.05 ~ 视距×6 | `SignLodRenderer` 在 AFTER_ENTITIES 阶段画（区块卸载后仍可画） |
| 更远 | 不画，交给 voxy / Distant Horizons 地形 LOD |

开镜（望远镜）或 FOV 调到 45 以下时，上面两个阈值 ×4。

### 3.3 获取与安装

#### 3.3.1 正式下载渠道

- **GitHub Releases（唯一已确认的正式渠道）**：https://github.com/hzyzhzy/HRoadSIGN/releases
- CurseForge 项目 `HRoadSIGN`（authors 项目 1883636）：2026-12-18 已提交 0.1.0 六格文件，提交时状态 **Under Review / Scanning For Malware**；截至核验时页面被 Cloudflare 验证拦截，当前审核状态 `待确认`（尚未确认上线，不列为正式渠道）。
- Modrinth：API 搜索 `hroadsign` 返回 0 条，**尚无公开页面**。

#### 3.3.2 v0.1.1 资产表（全部为 Release，非预发布）

| 文件 | 平台 | 大小（字节） | SHA-256 |
| --- | --- | ---: | --- |
| `HRoadSIGN-0.1.1+mc1.19.2-forge.jar` | 1.19.2 Forge | 4,101,636 | `42f619f3874a78cf1faa565d2a57663a7093ddd725fd919a6157d2fef7f5696e` |
| `HRoadSIGN-0.1.1+mc1.19.2-fabric.jar` | 1.19.2 Fabric | 4,309,374 | `131ae99b99d3fb0ff8b32b125d4b5001e3e639af96ff9f1db6953fd34c209480` |
| `HRoadSIGN-0.1.1-1.20.1forge.jar` | 1.20.1 Forge | 4,988,727 | `99e294aa2c5dd2f51d4e3396d8687394217d5b89114360fc6bb87bebb5b3e46d` |
| `HRoadSIGN-0.1.1+mc1.20.1-fabric.jar` | 1.20.1 Fabric | 4,110,116 | `27fe40e82f28f4fc4042433d2c6a35fdc058978e3136be57967e6fc295b3b68f` |
| `HRoadSIGN-0.1.1+mc1.21.1-forge.jar` | 1.21.1 Forge（BETA） | 4,093,847 | `ebe00cc55103037f01469991c4c071f97386d1f8a50fd0c5d32b6caa4b744ee1` |
| `HRoadSIGN-0.1.1+mc1.21.1-fabric.jar` | 1.21.1 Fabric | 4,113,098 | `0b7e2be309764c46bc765d560cb5fdca75e9095b0c5013b51b55019011e6e647` |

下载链接格式：`https://github.com/hzyzhzy/HRoadSIGN/releases/download/v0.1.1/<文件名>`（文件名中的 `+` 需 URL 编码为 `%2B`）。

#### 3.3.3 前置要求（来自各发布 jar 元数据）

| 构建 | 元数据中的依赖 | 备注 |
| --- | --- | --- |
| 1.19.2 Forge | forge `[43,)`；minecraft `[1.19.2,1.20)` | loaderVersion `[43,)`；构建基线 Forge 1.19.2 43.5.2 |
| 1.20.1 Forge | forge `[47,)`；minecraft `[1.20.1,1.21)` | loaderVersion `[47,)`；构建基线 Forge 47.4.15 |
| 1.21.1 Forge | forge `[52,)`；minecraft `[1.21.1,1.22)` | loaderVersion `[52,)`；描述带 **(BETA)** |
| 1.19.2 Fabric | fabricloader `>=0.16.0`；fabric-api `>=0.76.0`；minecraft `~1.19.2`；java `>=17`；forgeconfigapiport `>=4.2.11` | 内嵌 config 库 `core-3.6.5.jar`、`toml-3.6.5.jar` |
| 1.20.1 Fabric | fabricloader `>=0.16.0`；fabric-api `>=0.92.0`；minecraft `~1.20.1`；java `>=17`；forgeconfigapiport `>=8.0.3` | suggests `heishan_traffic >=0.8.1` |
| 1.21.1 Fabric | fabricloader `>=0.16.0`；fabric-api `>=0.116.0`；minecraft `~1.21.1`；java `>=21`；forgeconfigapiport `>=21.1.6` | suggests `heishan_traffic >=0.8.1` |

⚠ 上表的版本范围是**构建元数据下限，不是已验证范围**；已验证情况见 §3.7。

#### 3.3.4 安装步骤

1. 确认游戏版本与加载器，从 §3.3.2 下载对应的一只 jar（**不要混装多个 HRoadSIGN 版本**）。
2. 客户端：放入 `mods/`；Fabric 端还需安装 Fabric API 与 Forge Config API Port（版本见上表）。
3. 服务端：**服务端也需安装同一只 jar**（模组 `environment: "*"`，路网数据在服务端计算）。
4. 启动游戏，检查 `mods` 列表里 HRoadSIGN 载入，日志无 `at com.hzy.lupai` 异常。
5. 取物品：创造模式标签页（HZY 路名牌）或 `/give @s lupai:sign_big` 等。

#### 3.3.5 升级 / 卸载 / 回退

- **升级**：删除 `mods/` 里旧的 `HRoadSIGN-*.jar`，放入新 jar；模组 id 未变，存档保留。
- **回退**：换回旧 jar 即可；如果新版写过新方块，回退后这些方块会变成未知方块 —— 先备份。
- **卸载**：删 jar；存档里已放置的 `lupai:*` 方块会变成未知方块。
- **不要同时装两个版本**（重复加载）。

#### 3.3.6 多人要求

- 客户端与服务端都要装；所有玩家内容一致（服务端算内容、客户端渲染）。
- 黑山车流的相位上报需要**装了车流的客户端**在服务器上在线；服务端不要求装车流。
- MTR 联动只在 1.20.1-Forge 服务端生效（同一 jar）。

### 3.4 配置参考

配置文件：`config/lupai-client.toml`（`Lupai.java` 注册 `ModConfig.Type.CLIENT`，文件名 `lupai-client.toml`）。

| 分组 | 配置键（完整） | 默认值 | 取值范围 | 说明 | 生效方式 |
| --- | --- | --- | --- | --- | --- |
| `signal` | `signal.source` | `AUTO` | `AUTO` / `VANILLA` / `TRAFFIC_PULSE` | 红绿灯相位来源：AUTO＝检测到黑山车流就跟随，否则本模组四相位；VANILLA＝固定四相位；TRAFFIC_PULSE＝强制跟随车流（没装车流退回四相位） | 保存后配置热重载；下一次取相位时生效 |
| `mtr` | `mtr.enable` | `true` | 布尔 | 红灯时让 MTR 列车在路口前停车（只对装了 MTR 的 1.20.1-Forge 有效） | 列车逻辑每 1 秒缓存刷新 |
| `mtr` | `mtr.radius` | `40.0` | `4.0` ~ `200.0` | **已废弃，不再参与判定**；仅为兼容旧 toml 保留 | 不生效 |
| `mtr` | `mtr.precise_stop` | `true` | 布尔 | 精确停到停止线（注入 `Train#simulateTrain`）；`false` 退回旧 `isRailBlocked` 粗停（误差取决于铺轨节点间距，通常 10~40 格） | 1 秒缓存刷新 |
| `mtr` | `mtr.stop_perp_tolerance` | `14.0` | `2.0` ~ `40.0` | 灯杆到轨道中心线的水平垂距容差（格）；道口灯杆通常距轨道中心 6~14 格 | 1 秒缓存刷新 |
| `mtr` | `mtr.stop_lookahead` | `24.0` | `4.0` ~ `96.0` | 沿轨道向前搜索停止线的距离（格） | 1 秒缓存刷新 |
| `mtr` | `mtr.brake_ticks` | `1.5` | `1.05` ~ `4.0` | 限速曲线时间余量：每 tick 把速度压到「剩余距离 / brake_ticks」以内 | 1 秒缓存刷新 |
| `mtr` | `mtr.hold_timeout_seconds` | `20` | `0` ~ `600` | 同一列车连续被拦超过此秒数就放行一次（防卡死）；`0` 或负数＝关闭兜底（不建议） | 1 秒缓存刷新 |

**说明**：
- 以上为 **v0.1.1 发布 jar** 的配置项与默认值（从 `LupaiConfig` 类与发布 jar 常量核对）。0.1.2 开发版新增的 `mtr.max_height_diff`、车厢数跳过等**不在发布版内**，不写入本表。
- 配置为 CLIENT 类型：专用服务器不会读这份 toml，服务端列车逻辑使用上表默认值（1 秒缓存）。
- 配置迁移：旧 toml 的键会被 Forge 配置系统自动补齐缺失；`mtr.radius` 保留但不参与判定。
- 截图中的数值只能当示例，不能当默认值。

### 3.5 命令与权限

命令根：`/lupai`（v0.1.1 发布 jar 的 `PosterCommand` 注册；**未设置 `requires` 权限等级** → 所有玩家可执行）。

| 命令 | 作用 | 说明 |
| --- | --- | --- |
| `/lupai poster next` | 当前指向的海报牌切换到下一张 | 目标牌＝玩家视线指着的牌，或 24 格内视线最正的一块 |
| `/lupai poster prev` | 上一张 | |
| `/lupai poster list` | 列出海报库图片 | 图片目录 `config/lupai/posters/` |
| `/lupai poster set <file>` | 把指向的海报牌设为指定文件 | `<file>` 为 greedString（可含空格） |
| `/lupai poster text <slot> <text>` | 直接改指向牌的某槽位文字 | 绕过界面输入，布景时用；`<text>` 可为 `中文|English` |
| `/lupai mtr` | MTR 自检 | 打印服务端登记的红绿灯数、当前被拦列车数、相位来源、注入探针结果、MTR 配置值；**需游戏内玩家执行** |
| `/lupai signal` | 车流相位桥自检 | 打印南北 / 东西向相位桥 dump 与相位来源；**需游戏内执行** |
| `/lupai junction` | 路口自检 | 列出 150 格内路口与牌面生成情况；**需游戏内执行** |

⚠ **与 README 的差异**：README §五写的 `/lupai sign text <槽位> <文字>` 在 v0.1.1 发布 jar 中**不存在**；实际命令是 `/lupai poster text <slot> <text>`（以源码 / 发布 jar 为准）。仓库 README 是 0.1.0 时代撰写，未随 0.1.1 更新。

常见错误：
- 在控制台执行 `mtr` / `signal` / `junction` → 提示「§c需要在游戏内执行」。
- `poster set` 时找不到牌 → 提示「没找到路牌：看着它或者站近一点」。

### 3.6 资源 / 开发文档

- 本模组**没有公开的资源包格式、模型、脚本、API 文档**。
- 唯一的公开可配置数据是 `config/lupai/roads_en.json`（路名英文覆盖表）与 `config/lupai/posters/`（海报图片目录）、`config/howtogo/`（外部路网数据）。
- 内部网络包（`PosterNet`、`ArmNet`、`PhaseReportNet`）为模组内部协议，**不是公开 API**，两端版本必须一致。
- 源码以 AGPL-3.0 开源，二次开发需遵守 AGPL-3.0（网络服务亦需提供修改后的源码）；资源文件 ARR，不得随意复用。

### 3.7 兼容与迁移

#### 已实际测试并验证的环境

| 构建 | 验证情况 |
| --- | --- |
| 1.19.2 Forge | 已实机进世界、放牌、牌面验证；有创造标签页 |
| 1.19.2 Fabric | 已实机进世界；无创造标签页（`field_7921` 为 static final），用 `/give` |
| 1.20.1 Forge | 已实机进世界、四件套、牌面、红绿灯；MTR 3.6.7.1 联动（mixin 已织入；列车停准 / 绿灯起步 / 不穿模三项仍需在真实存档确认） |
| 1.20.1 Fabric | 已实机进世界、牌面；黑山车流 0.8.1 联动（dev 与实机验证） |
| 1.21.1 Forge（BETA） | 已实机进世界、四件套、牌面；无车流、无 MTR |
| 1.21.1 Fabric | 已实机进世界、牌面；黑山车流 0.8.1 联动（dev 与实机验证） |

第三方集成矩阵（AGENTS「项目状态」表，2026-12-14 核实）：

| 集成 | 1.19.2-F | 1.19.2-Fab | 1.20.1-F | 1.20.1-Fab | 1.21.1-F | 1.21.1-Fab |
|---|---|---|---|---|---|---|
| MTR 桥接 | ❌ | ❌ | ✅ 3.x | ❌ | ❌ | ❌ |
| 黑山车流 | ❌ | ❌ | ✅ | ✅ | ❌ | ✅ |

#### 未验证 / 仅来自构建元数据下限

- 除上述已验证环境外，其它 Minecraft 版本、其它加载器均**未验证**；元数据里的 `forge [47,)`、`minecraft [1.20.1,1.21)` 等只是构建下限。
- 1.21.1 Forge 构建仅自标 BETA。

#### 明确不支持

- **MTR 4.x**（包名迁到 `org.mtr.*`，`mtr.data.TrainServer` 不存在）→ 桥接静默失效。
- **1.19.2 双端**：没有 MTR 集成、没有黑山车流联动（黑山车流无 1.19.2 版本）。
- **1.21.1-Forge**：没有黑山车流联动（车流 1.21.1 只发 Fabric / NeoForge 版，无 Forge 版）。
- 其余四格没有 MTR 集成。

#### 迁移与回退

- 从 0.1.0 升级到 0.1.1：直接换 jar；模组 id 不变、存档兼容。
- 回退：换回旧 jar；**先备份存档**，因为 0.1.1 新增了 `warning_sign` 方块，回退后这些方块会变未知方块。
- 从其它路牌方案迁移：无内置迁移工具，`/lupai poster text` 可批量布景，但需手动放置。

#### 已知冲突

- 不要同时安装两个 HRoadSIGN 版本。
- 与光影模组（Oculus / Embeddium）：README 提到运行时可选择安装；自建构建需要本地 `libs/` 里有 oculus / embeddium 的 deobf jar（仓库不含，见 README §七）。

### 3.8 已知限制

1. **1.19.2-Fabric 无创造标签页** → 用 `/give`（发布说明明确）。
2. **1.21.1-Forge 标 BETA**。
3. **MTR 4.x 不兼容**（静默失效）。
4. **1.19.2 双端无 MTR / 车流集成**；**1.21.1-Forge 无车流集成**。
5. **MTR 精确停车的「停准 / 绿灯起步 / 不穿模」三项**在 v0.1.1 发布时仍需真实存档确认（dev 环境没有轨道/列车）。
6. **MC 1.20.1 的 EditBox 在 Windows 下无法接收中文输入法字符** → 用界面上的「粘贴」按钮。
7. **临时文件**：MTR 的字体缓存曾导致系统临时目录（`C:\Temp`）堆积大量字体缓存文件；0.1.1 已做治理（字体改 File 加载、按量清理、退出清理、60 秒重设），仍建议定期检查临时目录。
8. **0.1.2 未发布**：仓库工作区（未提交）包含装饰方块、龙门架、高速公路信息屏、路灯、道钉、导向标等大量新内容，属于**开发中**，不进正式文档。

### 3.9 版本记录

（日期均为北京时间）

#### v0.1.1 — 2026-12-14 03:25:49 发布（正式）

- **MTR 列车拦截重写**：注入 `Train#simulateTrain`（MTR 3.6.7.1 没有 `tick()`/`stopped`），停车点改为灯在轨道段上的投影、绿灯自动恢复、`claimStop` 防前后车穿模。
- **灯箱贴图修复**：`drawPendingBodies` 补 `setShaderTexture`（`drawWithShader` 不设纹理 uniform，灯箱曾拿到杆件的浅灰贴图）；`ObjModel.bake` 面缺 `vn` 时用叉积算法线 + 朝外修正。
- **车流相位上报**：装了黑山车流的客户端每 20 tick 上报路口相位，服务端缓存 TTL 5s；红绿灯与 MTR 列车现在与车流同源。
- 1.19.2 双端修复 `TrafficPhaseCache` 类重复。
- 新增两张彩蛋贴图。

资产：六格（见 §3.3.2）。

#### v0.1.0 — 2026-12-12 06:00:58 发布（正式）

- 六格首发：Minecraft 1.19.2 / 1.20.1 / 1.21.1 × Forge / Fabric。
- 本版内容：施工警示立牌（`warning_sign`）；黑山车流 Fabric 集成（1.20.1-Fabric / 1.21.1-Fabric）。
- 此前未发布的内部改进：快照漂移修复（幽灵清理、灯杆路名、缓存签名 `|v`、LOD 粗模包围盒、灯箱黑壳）、临时文件治理。

#### 0.1.2 — 开发中，**未发布**

- 仓库工作区（未提交）改动：新增装饰方块 / 龙门架 / 高速公路信息屏 / 路灯 / 道钉 / 导向标等 20 余个类与 111 个资源，BUILD_VER 69。
- **不要写进正式 Wiki**；仅在 §7 标注开发状态。

### 3.10 FAQ

**Q：需要同时装 MTR 或黑山车流吗？**
A：不需要。MTR 与黑山车流都是可选联动对象，不装也能使用路牌和红绿灯（红绿灯用自带四相位）。

**Q：为什么红绿灯不跟车流同步？**
A：只有 1.20.1-Forge / 1.20.1-Fabric / 1.21.1-Fabric 三格支持车流联动；其它格没有车流模组可挂，或者不包含集成。另外需要服务器上有装了车流的客户端在线并上报相位。

**Q：为什么 1.19.2-Fabric 创造模式找不到物品？**
A：该构建没有创造标签页（`field_7921` 是 final，反射赋值会抛异常），请用 `/give @s lupai:sign_big` 等命令。

**Q：装了 MTR 4.x 会怎样？**
A：桥接静默失效（不崩溃、不报错，只是红灯不拦车）。请用 MTR 3.x。

**Q：如何换海报图片？**
A：把图片放到 `config/lupai/posters/`，或用海报牌界面 / `/lupai poster set <file>`。

**Q：路牌内容不自动更新了？**
A：查看牌面界面里的「手动编辑开关」是否被打开（打开后锁住内容）；也可以 `/lupai poster text` 改回，或潜行右击重置。

**Q：为什么在控制台执行 `/lupai mtr` 提示「需要在游戏内执行」？**
A：`mtr` / `signal` / `junction` 自检需要玩家实体上下文。

**Q：可以从源码自行构建吗？**
A：可以，但需遵守 AGPL-3.0；README 提示自建需要把第三方 oculus / embeddium jar 放进 `libs/`（仓库不含）。

---

## 5. 状态与来源汇总

| 页面 / 章节 | 关键信息 | 确认状态 | 来源 |
| --- | --- | --- | --- |
| 概览 / 基本信息 | 版本 0.1.1、六格、作者、许可 | 已确认 | GitHub Releases API、发布 jar 元数据、LICENSE |
| 获取与安装 | 六格资产 + SHA-256 | 已确认 | GitHub Releases API（digest 与 `SHA256SUMS.txt` 完全一致） |
| 获取与安装 | CurseForge 上线状态 | 待确认 | 2026-12-18 作者后台提交（Under Review），当前页面 403 |
| 获取与安装 | Modrinth 无条目 | 已确认（无结果） | Modrinth API 搜索 |
| 功能与使用 | 三块牌子、界面、LOD、路网数据 | 已确认 | README、发布 jar lang |
| 功能与使用 | 红绿灯、警示立牌、灯杆复制工具 | 已确认 | 发布 jar lang 与源码 |
| 配置参考 | 8 个配置项与默认值 | 已确认 | `LupaiConfig.java` + v0.1.1 jar 常量 |
| 命令与权限 | `/lupai` 8 个子命令、无 `requires` | 已确认 | v0.1.1 jar `PosterCommand` + 源码 |
| 兼容与迁移 | 已验证 / 未验证 / 不支持 | 已确认 | 发布说明、AGENTS 项目状态 |
| 版本记录 | v0.1.0 / v0.1.1 内容与日期 | 已确认 | GitHub Releases API、tag |
| 已知限制 | BETA、无标签、MTR 4.x、临时文件 | 已确认 | 发布说明、AGENTS |
| 0.1.2 | 未发布开发状态 | 开发中 | 工作区 git diff、RELEASE.md（0.1.1） |

---

## 6. 图片、图标与素材

| 素材 | 位置 | 建议放置 | 授权状态 |
| --- | --- | --- | --- |
| 项目 Logo（绿色安全帽卡通人物） | 由维护者本人在 CurseForge 项目页面上传；仓库内未找到单独文件 | 首页 / 基本信息 | 维护者上传，可用于 Wiki（建议保留原图） |
| 车流联动测试截图（无 / 有车流对比） | `docs/img/trafficpulse-test/1201-no-heishan.png`、`1201-with-heishan-road.png`、`1201-with-heishan-vehicle.png`、`1211-no-heishan.png`、`1211-with-heishan-vehicles.png` | 功能与使用 / 车流联动 | 仓库开发截图，**未确认可公开用于 Wiki** |
| 大牌 / 红绿灯 / 全景截图 | `docs/smoke-evidence/01-大牌牌面-编辑界面.png`、`02-大牌全景.png`、`03-红绿灯+大牌+小牌-光影下FPS79.png`、`t19-01…` ~ `t19-04…` | 功能与使用 / 首页 | 仓库开发截图，**未确认可公开用于 Wiki** |
| 牌面示例 | 用模组在游戏内实拍 | 功能与使用 | 需维护者确认 |

说明：仓库内所有贴图、模型、字体与截图的许可均为 **ARR**（All Rights Reserved，见 `LICENSE-ASSETS.md`），**只有维护者明确同意 Wiki 使用的图片才能上 Wiki**；本资料包只列出候选，不代替授权。

---

## 7. 待确认问题与产品状态

### 技术资料缺口

1. **CurseForge 项目当前审核状态**：2026-12-18 提交的 0.1.0 六格文件当时为 Under Review / Scanning；页面现被 Cloudflare 拦截，是否已上线、是否存在 0.1.1 上传，待维护者确认。
2. **Modrinth**：尚无条目（API 搜索 0 条）。
3. **许可冲突**：v0.1.0 的 release body 写「许可：All Rights Reserved」，但 v0.1.0 / v0.1.1 六个 jar 的元数据均为 `license="AGPL-3.0"`，仓库与 README 为「代码 AGPL-3.0 + 资源 ARR」——**以 jar 与仓库为准**，建议维护者修正 v0.1.0 release body。
4. **作者字段不一致**：1.19.2 双端 mods.toml / fabric.mod.json 的 authors 是 `hzy`，1.20.1 与 1.21.1 四格是 `DSH`——以哪个为准（文档建议写「作者 hzy（GitHub hzyzhzy）」）。
5. **归属声明**：仓库未写「归 HZYMTR 工作室所有」的正式声明。
6. **v0.1.1 发布版与 0.1.2 开发版的差异**：0.1.2 工作区包含 t9 的 MTR 判据（车厢数 >1 跳过、轨道与灯杆高度差 >3 格不拦）、绿灯不走修复、claimStop 10 秒无条件释放等，**均未随 0.1.1 发布**。Wiki 提到这些时必须标注「未发布」或直接不写。
7. **1.20.1 Forge v0.1.1 的 MTR 三问题**（停准、绿灯起步、不穿模）没有真实存档的验证记录（发布说明已标注需确认）。
8. **Fabric 端配置文件路径**：Forge Config API Port 是否生成完全相同的 `config/lupai-client.toml`（待确认）。

### 产品状态

- GitHub Release **v0.1.1** 为最新正式版（2026-12-14 03:25:49 北京时间）。
- CurseForge 项目 1883636（HRoadSIGN）已创建，0.1.0 六文件提交后处于审核流程（状态待确认）。
- Modrinth 尚无公开页面。
- 已知开发中：**0.1.2**（新增装饰 / 龙门架 / 情报板 / 路灯 / 道钉 / 导向标等，未提交、未发布）；**1.21.1 计划从 Forge 改为 NeoForge**（未发布）——都只在开发计划里，不写入正式文档。

### 建议后续补充的截图 / 教程

- 大牌 / 小牌 / 海报牌 / 警示立牌各自近景与编辑界面（维护者授权后放入）。
- 红绿灯四相位与 `/lupai signal` 自检输出示例。
- MTR 列车在道口停车的实拍。
- 路网数据目录（`config/howtogo/`）的配置教程。

---

## 8. 录入前自检

- [x] 版本、发布日期、资产、校验值与下载链接已核对：v0.1.1 的 6 个资产已在 GitHub Releases API 中与 `SHA256SUMS.txt` 逐条对齐（SHA-256 一致）。
- [x] 命令与配置键已对照源码注册：`/lupai` 8 个子命令对 v0.1.1 jar 的 `PosterCommand` 核对；8 个配置键对 `LupaiConfig.java` 与 v0.1.1 jar 常量核对；README 中 `/lupai sign text` 已按实际（`/lupai poster text`）修正。
- [x] 默认值与截图示例已区分：配置表全部取自配置类默认值，不取截图。
- [x] 已验证、未验证、计划中、不适用均已标注：见 §3.7 / §7；元数据版本范围明确标为「构建下限，不是已验证范围」。
- [x] 重要风险、备份或免责声明已保留：见 §2.4（备份、modId 不可改、MTR 3.x、许可 ARR、勿拿 0.1.2 工作区当正式版）。
- [x] 所有已确认资料均已写入正文，不仅停留在索引或摘要。
- [x] 未假设与 ANTE / hANTE / MTR 的继承或分支关系。
- [x] 未修改 Wiki 仓库、主题、侧边栏或部署（本次只生成资料包文件）。
