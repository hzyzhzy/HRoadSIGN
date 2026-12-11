# HRoadSIGN（模组 id：`lupai`）

Minecraft **1.20.1 Forge** 的路牌模组：读取 [howtogo] 的路网数据，自动算出「这个位置的路牌该写什么」，把牌面画成贴图并缓存，再用自定义 OBJ 模型渲染出来。

做这个东西的出发点很简单：手摆一排排路牌太麻烦了，城市路网本来就有一份数据，路牌应该自己从数据里长出来。

---

## 一、三块牌子

| 方块 | 说明 |
|---|---|
| `lupai:sign_big` 路口指路牌（大） | 门架式，**牌面 6×4 格、底边距地 7 格**，总高 11 格。内容按「来车方向」推算 |
| `lupai:sign_small` 路名牌（小） | 两块牌式的街名指示牌，东西走向 / 南北走向用两套模板 |
| `lupai:sign_poster` 自定义图片牌（大） | 复用大牌模型，牌面换成 `config/lupai/posters/` 里的任意图片 |

### 大牌版面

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

几个已经定死的规则：

- **方向字**按「看牌的人在往哪走」来定：牌面朝北 → 来车向南 → 标「南 S」
- 中文路名 / 英文行 / 距离 **各自字号统一**，放不下时**先压字宽**，压到 35% 还放不下才缩字号
- 左右两侧的路名**互为镜像**（左边距 = 右边距）
- 底部白条放**两个**路口，中间只隔一个空格
- 小牌一律**不写「辅道 / 辅路」**，英文对应去掉 `Aux.`

## 二、数据来自 where

读 `config/howtogo/` 下的文件：

```
config/howtogo/
  map_filter.json
  mtr_overlay_toggles.json
  mp_hzymtr.space/
    minecraft_overworld.json   ← 节点 / 路段（主要是它的 name 字段）
    place_details.json
    _junctions.json            ← 路口聚类
```

内容在**服务端**算好（`SignContent.bigAt / smallAt`），写进方块实体的 NBT 再同步给客户端 —— 多人游戏里所有人看到的是同一块牌。

客户端拿到内容后自己画图，`SignCache` 负责写盘缓存（`run/lupai_cache/*.png`），**只在首次生成或内容变化时重画**，之后直接读缓存。

## 三、路名 → 英文

三层来源，先命中先用：

1. `config/lupai/roads_en.json` —— 你自己维护的覆盖表，优先级最高
2. 代码里的人工表（`SignContent.EN`）—— 译得最讲究的那些
3. `assets/lupai/roads_en.json` —— 内置拼音表，由 howtogo 里的全部路名批量生成，保证任何路名都有英文行

环线单独处理：`北二环辅路` → `North 2nd Ring Aux. Rd.`、`西二环互通` → `West 2nd Ring Interchange`。

字体方面，`sign.ttf` 只覆盖路牌常用字，缺字时会依次回退到系统黑体 / 雅黑，最后一级回到原字体（画 `.notdef` 而不是空白）。

## 四、图形界面

手持**路牌扳手**（或 MTR 的刷子）**右击路牌**打开：

| 牌子 | 界面 |
|---|---|
| 海报牌 | 缩略图网格 + 分页，点一下换图 |
| 大牌 / 小牌 | 牌面实时预览 + 文字编辑 |

细节：

- **点牌面上的文字框**选中槽位，**镜头会非线性放大 2 倍聚焦过去**（缓出三次，约 0.2 秒）
- 牌面会**跟随鼠标做轻微 3D 倾斜**（±10°），点空白处取消聚焦
- 输入框会**预填该槽位当前显示的文字**，点开直接改，不用重打
- 输入 `中文|English` 可以同时指定中英两行；只写中文时英文按新中文重新转写
- **手动编辑开关**：关着就跟着路网自动更新；打开后锁住，全按你改的来
- 小牌是**真 3D 模型**预览，切「正面 / 背面」时模型绕 Y 轴真的转过去

> ⚠ MC 1.20.1 的 `EditBox` 在 Windows 下拿不到中文输入法的字符（逐字变成 `?`）。
> 所以界面上有个 **「粘贴」按钮**，从系统剪贴板读文字，中文原样保留。

潜行右击 = 原来的快速操作（海报牌上一张 / 普通牌重置主题）。

## 五、命令

```
/lupai poster next | prev | list | set <文件名>
/lupai sign text <槽位> <文字>
```

`sign text` 直接改视线内那块牌的一个槽位，绕过界面输入，布景时很好用。

## 六、远景 LOD

| 距离 | 画什么 |
|---|---|
| ≤ 玩家视距（`getEffectiveRenderDistance() × 16`） | 完整 OBJ（2480 面）+ 完整牌面贴图 |
| 视距 ~ 视距×2 | 极简低模：牌面薄板 + 立柱，12 个面、顶点色、不加载贴图 |
| 视距×1.05 ~ 视距×6 | 由 `SignLodRenderer` 在 `AFTER_ENTITIES` 阶段画（`SignLodIndex` 记住见过的牌子位置，区块卸载后仍然能画） |
| 更远 | 不画，交给 voxy / Distant Horizons 的地形 LOD |

**开镜（望远镜）或把 FOV 调到 45 以下**时，上面两个阈值都 ×4 —— 远处那块牌子会切回完整模型和贴图，能看清牌面上的字。

## 七、构建

```bash
./gradlew build
# 产物：build/libs/lupai-0.1.0.jar
```

- JDK **17**
- 运行时可选：Embeddium / Oculus（光影下会自动跳过牌面的阴影投射，避免 shadow acne）

> ⚠ 仓库里**不包含** `libs/oculus-prod-1.0.jar` 和 `libs/embeddium-prod-1.0.jar` ——
> 它们是第三方模组本体，不适合放进公开仓库。`build.gradle` 用 `fg.deobf('local:...')` 引用它们，
> 所以自己构建前需要把这两个 jar 放进 `libs/` 并改名成上面那两个名字（从本地 mods 目录里拷即可）。
> 不装光影、不需要 PBR 那部分的话，把 `build.gradle` 里对应的两行依赖去掉也能正常构建主 jar。

## 八、目录

```
src/main/java/com/hzy/lupai/
  block/     方块、方块实体、工具接口
  client/    渲染器、贴图生成、编辑界面、远景 LOD
  data/      路网解析、内容推算、英文转写
  render/    OBJ 模型加载与绘制、大牌 / 小牌排版
  cache/     牌面贴图磁盘缓存
  poster/    自定义图片库
  net/       上传 / 下发的自定义包
  command/   指令
  item/      路牌扳手

src/main/resources/assets/lupai/
  font/sign.ttf              牌面字体
  textures/sign/*.png        大小牌底图
  models/sign/*.obj|mtl      自定义模型
  roads_en.json              内置英文路名表
```

## 九、许可

本项目采用**代码 / 资源分离**的双许可：

| 部分 | 许可 | 说明 |
|---|---|---|
| **代码**（`.java`、Gradle 脚本、文档等） | **AGPL-3.0** | GNU Affero General Public License v3.0，全文见 [`LICENSE`](LICENSE) |
| **视觉 / 音频 / 美术资源**（贴图、模型、方块状态、字体、截图等） | **ARR（All Rights Reserved）** | 保留所有权利，见 [`LICENSE-ASSETS.md`](LICENSE-ASSETS.md) |

- 想二次开发代码 → 遵守 AGPL-3.0（包括通过网络提供服务时公开修改后源码的义务）。
- 想使用贴图 / 模型 / 字体 → 需要作者书面许可；未经许可不得提取、修改、再分发或商用。
- 整合包整体收录**未修改的官方 jar** 是允许的。
