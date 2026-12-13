# 灯箱/遮光罩贴图异常 —— 定性报告（t6）

> 对象：1.20.1-Forge，用户主实例 `C:\minecraftje\.minecraft\versions\HZYMTR\mods\HRoadSIGN-0.1.0-1.20.1forge.jar`
> 用户反馈：外延遮光罩与灯箱正面贴图都不对，显示成灯杆的浅灰金属色。**用户已确认为「C：灯箱外壳整体浅灰」**。
> 日期：2026-12-13　定性人：fabric-1201
> **§11 起是「确认 C」之后做的修复与验证**。

---

## 1. 结论（先给答案）

**不是旧版 jar。** 用户装的就是我们**当前源码的最新构建**，与 release 包只差 14 字节的版本号字符串。

**但「正面贴图错误」这一条我没能 100% 证实**，因为 dev 客户端当前只有**背面视角**可用。
现有证据指向：用户看到的「浅灰金属色」很可能是 **12-12 提交引入的三处设计元素**（白框 + 灭灯圆盘），
而不是「贴图丢失 / 用错了贴图」。详见 §5 待确认项。

---

## 2. 定性证据：用户 jar ≡ 当前代码（可复现）

### 2.1 尺寸 / 哈希

| 对象 | 尺寸 | mtime | md5 |
| --- | --- | --- | --- |
| 用户 HZYMTR 的 jar | 4,081,709 B | 2026-12-13 03:19:06 | `88CBA2B57EBF8EB5CCB75FC46DE42B58` |
| **工程最新构建** `HZY Road Signs/build/libs/HRoadSIGN-0.1.0-1.20.1forge.jar` | **4,081,709 B** | **2026-12-13 03:19:06** | **`88CBA2B5…`（同一文件）** |
| release 包 `release/1.20.1-forge/HRoadSIGN-0.1.0+mc1.20.1-forge.jar` | 4,081,723 B | 2026-12-12 07:34:05 | — |

⇒ 用户 jar **逐字节等于工程 build 产物**；与 release 包只差 14 B。

### 2.2 那 14 字节是什么（逐条目对比，227 vs 227 条目）

| 条目 | 用户版 | release 版 |
| --- | --- | --- |
| `META-INF/mods.toml` | 468 B | 480 B |
| `META-INF/MANIFEST.MF` | 249 B | 261 B |
| 其余 225 个条目（含所有 class 与资源） | **完全相同** | 同左 |

差的 12 B 就是 `+mc1.20.1-forge` 这个版本字符串（`Implementation-Version` / `version=`）。
`com/hzy/lupai/client/TrafficLightRenderer.class` 两边都是 **50,653 B** —— 未变。

### 2.3 常量池：确实是新逻辑（不是旧 jar）

```
javap -p -v -cp <用户jar> com.hzy.lupai.client.TrafficLightRenderer

#1577 = Utf8   textures/sign/traffic_dark.png     ← DARK_TEX 在
#1578 = String #1577
字段: private static final ResourceLocation DARK_TEX;
字段: private static final ResourceLocation AGED_TEX;
```

⇒ **`traffic_dark.png` 与 `DARK_TEX`/`AGED_TEX` 两个字段都在**，是 12-12 之后的新逻辑，不是「旧版没有 DARK_TEX」那种情况。

### 2.4 资源齐全

```
jar 内（用户版）：
assets/lupai/models/traffic/light_body.obj                38,438 B
assets/lupai/models/traffic/light_body_horizontal.obj     38,364 B
assets/lupai/models/traffic/light_body_895.obj            38,438 B
assets/lupai/models/traffic/light_body_box.obj               448 B
assets/lupai/textures/sign/traffic_dark.png                  154 B
assets/lupai/textures/sign/metal_aged.png                  4,951 B
```

---

## 3. 贴图/资源实测（自己量的，不采信注释）

| 文件 | 尺寸 | 实测内容 |
| --- | --- | --- |
| `traffic_dark.png` | 32×32 | **100% 单一颜色 (18,19,21,255) 近黑**，四角与中心同色，**没有白边框** |
| `metal_aged.png` | 64×64 | 236~240 的**浅灰白**（4 个最频色占 25%），做旧金属 |
| `frame_round.png` | 144×416 | **78.3% 全透明** + **20.6% 纯白 (255,255,255)** —— 圆角边框（靠 cutout 抠） |
| `light_inner.png` | 128×128 | 86.9% 深灰 (24,25,28) |
| `light_off.png` | 32×32 | 100% 灰蓝 (68,72,80) —— 灭灯反光片 |

**关键事实**：`traffic_dark.png` 是**纯黑**。所以「灯箱外壳用 DARK_TEX」时，**无论 UV 怎么算、normUV 怎么归一化，结果必然是全黑**。
⇒ 只要代码真的用 DARK_TEX，灯箱就不会是浅灰。

---

## 4. 实机复现（dev 客户端，同一份代码）

### 4.1 怎么拍的

- 启动 `HZY Road Signs` 的 `runClient`（Forge dev，直接进「新的世界」，该世界已有测试路口 + 红绿灯）
- 探针（`mcdev_probe-dev.jar`）未就绪 ⇒ 用 **PrintWindow 后台截窗口**（写了个不抢焦点的脚本，**只对 dev 客户端那个 PID 截图，没碰用户正在玩的那个实例**）
- 截图：`tmp-t6/t6-dev-current.png`（1707×960）
- 放大：`tmp-t6/t6-lamp-crop.png`（把灯箱区域裁出来放大 4 倍，最近邻插值）

### 4.2 看到什么

放大图里那排 5 个灯箱（背面/侧后视角）：

| 部位 | 实际颜色 | 判定 |
| --- | --- | --- |
| 灯箱本体（圆角矩形） | **深黑 / 深灰** | ✅ DARK_TEX 正常，**没有变成浅灰** |
| 三个圆形灯位（灭灯） | 灰蓝圆盘 | 设计如此（`light_off.png` = 68,72,80） |
| **灯箱外沿一圈** | **浅灰白**（明显亮于本体） | 见 §5 分析 |
| 灯箱顶部帽檐内侧 | 红色弧线 | 红灯的帽檐内壁反光 |

⇒ **「灯箱本体变浅灰」不成立**；浅灰白只出现在**外沿一圈**和**灭灯圆盘**上。

---

## 5. 浅灰白是哪儿来的（几何核对，全部算过）

三处来源，**都是 12-12 提交 `e427909` 设计的**：

### 5.1 `frameZ` 白框（主因）

`TrafficLightRenderer:561-576`：

```java
VertexConsumer vcW = vcOf.apply(FRAME_ROUND_TEX);      // frame_round.png（20.6% 纯白）
final float fx0 = -0.18563f, fx1 = 0.17813f;
final float fy0 = -0.03063f, fy1 = 1.01500f;
final float fz = 0.09813f;
final float bw = (fy1 - fy0) * 0.032f;                 // ≈ 0.0335
final float fw = 0.028f;
frameZ(pose.last(), vcW, vcOf.apply(whiteTex()), fx0, fy0, fx1, fy1, bw, fz, fz + fw, wl);
```

`vcOf = tex -> buf.getBuffer(cutout(tex))` —— **是 cutout** ✔，
所以 `frame_round.png` 的 78% 透明区被丢掉，正面只留**一圈白边框**（`frameZ:1254` 画的是整块矩形，靠 alpha 抠出框）。
侧面/内侧用 `whiteTex()`（动态做旧白，238~255，`TrafficLightRenderer:196-214`）—— 从侧后看就是**实心白**。

### 5.2 几何：白框会盖住正面吗？**不会**（算过）

灯箱模型 `light_body.obj` 的顶点包围盒（797 顶点实测）：

```
X: -0.1689 ..  0.1491   span 0.3180
Y:  0.0009 ..  0.9835   span 0.9826
Z: -0.1102 ..  0.3518   span 0.4620   ← 前表面 0.3518
```

白框的 Z 范围：`0.09813 .. 0.12613`。

⇒ **灯箱前表面（0.3518）白框（0.12613）之外**，白框在灯箱**后面**，是「外沿一圈边框」，
**不遮挡正面**。白框的 X/Y 范围（-0.186..0.178 / -0.031..1.015）比灯箱（-0.169..0.149 / 0.001..0.984）
每边各多出约 0.017~0.031 —— 正好是一圈 **~1 像素宽的边**。

### 5.3 灭灯圆盘

`OFF_LAMP_TEX = light_off.png` = (68,72,80) 灰蓝，`offLampColor()` 再乘 (134,138,146)。
注释明确写了「不用纯黑 —— 纯黑在灯位凹槽里看起来就是个洞」。

### 5.4 灯杆/扣件（AGED_TEX，设计如此）

`vcM = vcOf.apply(AGED_TEX)`（`:468`）只用于两处，都是**金属杆件**：
- `:471-489` 灯箱背后的固定杆（`boxLit`）
- `:491-500` 套在横杆上的圆形扣件（`coneX` + `ringX`）

⇒ 这两处**本来就该是浅灰金属**，不是 bug。

---

## 6. 12-12 那次提交做了什么（为什么"以前不这样"）

`git log`：`e427909  2026-12-12 05:56  release 0.1.0: 六版本 + 警示立牌 + 临时文件清理 + 快照漂移修复`

该提交对本主题的改动：

```
.../client/TrafficLightRenderer.java        |  333 +-
.../models/traffic/light_body.obj           | 3866 +++++---------------
.../models/traffic/light_body_895.obj       | 1694 +++++++++
.../models/traffic/light_body_box.obj       |   23 +
.../models/traffic/light_body_horizontal.obj| 1696 +++++++++
.../models/traffic/light_body_horizontal_897.obj | 1696 +++++++++
.../textures/sign/frame_round.png           |  Bin 0 -> 2907 bytes
```

- commit message 自述其中一项是「修复 5 项 B 桶快照漂移：… **灯箱黑壳**」
- 纹理相关的 diff 只有两处：
  ```
  + bodyModelH.renderTinted(pose, buf, 1.0f, TrafficLightRenderer::bodyColor, m -> light, DARK_TEX, true);
  - VertexConsumer vcW = vcOf.apply(whiteTex());
  + frameZ(pose.last(), vcW, vcOf.apply(whiteTex()), fx0, fy0, fx1, fy1, bw, fz, fz + fw, wl);
  ```
  **没有**任何「把 DARK_TEX 改成 AGED_TEX」的改动。

对比时间线：
- 12-11 的 `docs/smoke-evidence/t19-04-独立红绿灯.png`（**旧模型**，1501 面）：灯箱是一团**全黑**，看不出白框
- 12-12 之后的构建（用户装的）：**黑本体 + 一圈白框 + 灰圆盘**

⇒ 外观确实变了，来源就是这次提交，**属于有意改动，不是"贴图丢了"**。

⚠ 附带：12-12 之后 `light_body.obj` 变成 **797 顶点 / 895 面 / `vt=0` / `vn=0` / 无 `usemtl`**
（导出时丢了 UV 和法线）。渲染靠 `normalizeUV=true` 用局部包围盒现算 UV
（`ObjModel:480-481`），贴图又是纯黑 ⇒ 依然全黑，不影响颜色。
但 `vn=0` 意味着**无法线**，光照只用顶点位置算 —— 这一步没法从静态判断观感影响，需要正面截图核对。

---

## 7. 待确认（我拿不到正面视角）

**我没能确认**用户说的「灯箱**正面**贴图不对」，因为：
- 探针 `mcdev_probe-dev.jar` 在 Forge dev 里没起来（`mcdev_status` fetch failed），**无法传送/转视角**
- 我能截到的视角是**背面/侧后**，看不到 +Z 正面

现有证据（背面视角 + 几何推导）**倾向于「正面是正常的」**：
正面 = 纯黑灯箱本体 + 外沿一圈白边框，白框被灯箱本体挡在后面。

**请用户提供一张正面截图**（站到灯箱 +Z 侧，白天、无光影），或者告诉我下面哪一项是他说的「不对」：

| 编号 | 现象 | 是不是设计 |
| --- | --- | --- |
| A | 灯箱外沿有一圈**白边**（约 1 像素宽） | 是（`frame_round` 白框，12-12 新加） |
| B | 灭掉的灯位是**灰蓝圆盘**（不是纯黑） | 是（`light_off.png` + `offLampColor`） |
| C | 灯箱外壳**整体**是浅灰金属色 | ❌ **不该发生**（DARK_TEX 是纯黑）；若真如此就是 bug，见 §8 |
| D | 灯箱背面的固定杆 / 圆形扣件是浅灰 | 是（`AGED_TEX`，杆件） |

---

## 8. 若是 C（外壳整体浅灰），下一步怎么查

按优先级：

1. **看 `log/latest.log` 里有没有 `[lupai] 灯箱 VBO 烘焙失败，回退逐顶点渲染` 或 `灯箱 VBO 绘制失败`**
   —— `VBO_ENABLED = true`（`:987`），正常走 VBO；若 VBO 失败会回退，两条路径的 normalizeUV 都是 true，
   但失败回退时 `bodyModel` 可能为 null（`:992`），此时灯箱会**整块不画**而不是变灰。
2. **`light_body.obj` 若被资源包/其它 mod 覆盖**：检查用户的 `resourcepacks/` 里有没有覆盖
   `assets/lupai/models/traffic/*` 或 `assets/lupai/textures/sign/*` 的包。
3. **无光影确认**：`irisInUse()` 为真时 `shadowNow()` 会吞掉灯箱（`:1142`），
   但那是「不画」不是「变灰」。
4. 若以上都排除，则在 `drawPendingBodies` 的 `rt.setupRenderState()` 之后打印
   `RenderSystem.getShaderTexture(0)`，确认绑的是 `traffic_dark`（这是唯一能让纯黑贴图变灰的路径：
   sampler 绑错）。

---

## 9. 顺带发现（不修，记录）

两处**过时注释**（不影响运行，但会误导后来人）：

1. `TrafficLightRenderer:505`：「黑底 + 白边框**直接画在贴图上**（traffic_dark.png），用 normalizeUV=true」
   —— 实际 `traffic_dark.png` 是**纯黑**，白边是靠 `frameZ` 的独立几何做的。
2. `TrafficLightRenderer:1336`：「贴图本身就是近黑底 + 边缘白线（**lamp_body.png**）」
   —— **该文件已不存在**（`assets/lupai/textures/sign/lamp_body.png` 缺失），全仓库只在注释里出现。

建议后续把这两段注释改成与现状一致（本次未动代码，只做定性）。

---

## 10. 复现命令清单

```powershell
# 1. 用户 jar ≡ 工程构建
Get-FileHash 'C:\minecraftje\.minecraft\versions\HZYMTR\mods\HRoadSIGN-0.1.0-1.20.1forge.jar' -Algorithm MD5
Get-FileHash 'C:\Users\hzy\mcstudio\HZY Road Signs\build\libs\HRoadSIGN-0.1.0-1.20.1forge.jar' -Algorithm MD5
# 两者都应是 88CBA2B57EBF8EB5CCB75FC46DE42B58

# 2. 常量池里有 traffic_dark / DARK_TEX
& 'C:\Program Files\Java\jdk-21\bin\javap.exe' -p -v -cp <jar> com.hzy.lupai.client.TrafficLightRenderer |
  Select-String 'traffic_dark|DARK_TEX|AGED_TEX'

# 3. 贴图像素（traffic_dark 必须是纯黑 18,19,21）
Add-Type -AssemblyName System.Drawing
$b=[System.Drawing.Bitmap]::FromFile('...\textures\sign\traffic_dark.png')
$b.GetPixel(0,0); $b.GetPixel(16,16)   # 都是 18,19,21

# 4. obj 无 UV/法线/材质组
Select-String -Path '...\light_body.obj' -Pattern '^(vt|vn|usemtl|mtllib)' | Measure-Object
# 0 条

# 5. 灯箱模型 Z 包围盒（前表面 0.3518 > 白框 0.12613）
```

---

## 11. 修复（用户确认 C 之后，2026-12-13 16:3x）

### 11.1 vn 实测：灯箱模型**确实没有法线**

解包用户 jar 的 `assets/lupai/models/traffic/light_body.obj`：

```
v  797 / vt  0 / vn  0 / f  895 / usemtl 0 / mtllib 0
面格式：f 696 683 682 697          ← 纯顶点索引
对比 pole.obj：f 1/1/1 2/2/1 3/3/1 4/4/1
```

`ObjModel.load` 里 `ni = part.length > 2 ? parse-1 : -1` ⇒ 全部 `-1`。
而 `bake()` 原本的兜底是：

```java
float nx = 0, ny = 1, nz = 0;      // ← 默认 (0,1,0)：朝上
```

⇒ **整个灯箱外壳所有顶点法线都是「朝上」**，不管面朝哪。
`feedLocal`（VBO 路径，:384）与 `renderTinted`（:349）都读这同一份 `baked`，**两条路径同样受影响**。

> ⚠ 与 captain 推断有一处偏差：默认值是 `(0,1,0)`，**不是零向量**，所以不会 `normalize(0)` → NaN。
> 而 MC 的 `minecraft_mix_light` 是 `lightAccum = min(1,(dot(L0,N)+dot(L1,N))*0.6+0.4)`，
> 法线朝上时 ≈ 1.0（最亮档）。所以 **vn 修复能修好「光照层次错误」，但数学上不能把纯黑贴图变浅灰** ——
> `(18,19,21)/255 × [0.4,1.0]` 恒在 (7,8,8)~(18,19,21) 之间。见 §12。

### 11.2 修法：面缺 vn 时用叉积算面法线（+ 朝外修正）

改 `render/ObjModel.java` 的 `bake()`，新增 `faceNormal(...)`：

1. 每面先判「本面所有顶点都缺 vn」→ 取面内前 3 个**不重合**顶点算叉积，4 个顶点共用（平面着色）；
2. 退化面（共线 / 顶点不足 / 越界）仍回退 `(0,1,0)` —— **算不出来时行为与改动前完全一致**，不会改坏别的模型；
3. **朝外修正**：用「面中心 − 模型包围盒中心」判朝向，反向则翻转法线。

第 3 条是离线实测得出的必要步骤：对 `light_body.obj` 的 895 个面跑裸叉积，**52.9%（471/890）朝内**
（这批 obj 由脚本/手工拼，绕序不统一）。不修正的话这些面被压到最暗档，壳上必然**一块亮一块暗的花斑**。

**离线验证**（PowerShell 逐面复现同一算法，不依赖游戏）：

| 指标 | 裸叉积 | 加朝外修正后 |
| --- | --- | --- |
| 可算面 | 890 / 895（5 个退化） | 同 |
| NaN | 0 | 0 |
| 主轴分布 | +X 120 / -X 124 / +Y 114 / -Y 121 / +Z 284 / -Z 127 | 同（**6 方向都有**，不再全朝上） |
| 朝内占比 | **52.9%** | **0%（翻转 471 面后 100% 朝外）** |

### 11.3 附带加固：VBO 绘制显式重绑 Sampler0

`TrafficLightRenderer.drawPendingBodies()`，`rt.setupRenderState()` 之后补一行：

```java
com.mojang.blaze3d.systems.RenderSystem.setShaderTexture(0, lampBodyTex());   // lampBodyTex() == DARK_TEX
```

理由：`drawWithShader` 只补 `ModelViewMat` / `ProjectionMat`，**不补纹理 uniform**；
而这条管线跑在「杆件（`AGED_TEX` / metal_aged.png，浅灰金属）」之后。
若某些驱动 / 渲染优化 mod 组合下 `ShaderInstance.apply` 读到残留 sampler，
整个灯箱外壳就会采样到杆件那张浅灰图 —— **这是目前唯一能严格解释「纯黑变浅灰」的路径**。
显式再绑幂等（同一 ResourceLocation → 同一 texture id），代价接近零。

### 11.4 两处过时注释已改

| 位置 | 原内容 | 改成 |
| --- | --- | --- |
| `TrafficLightRenderer:505` | 「黑底 + 白边框**直接画在贴图上**（traffic_dark.png）」 | 贴图是**纯色近黑**、白边不在这张图里，是 `frameZ()` 用 `frame_round.png` 单独画的实体框 |
| `bodyColor`（约 :1336） | 「贴图本身就是近黑底 + 边缘白线（**lamp_body.png**）」 | `lamp_body.png` **已不存在**（只在注释里出现过），白边来自独立几何 |

### 11.5 构建

```
cd "HZY Road Signs"
.\gradlew.bat build --console=plain      # 离线会缺 Forge 依赖（fmlearlydisplay 等），需联网
```

**BUILD SUCCESSFUL**（5m38s）。产物：

| 项 | 值 |
| --- | --- |
| 文件 | `build/libs/HRoadSIGN-0.1.0-1.20.1forge.jar` |
| 尺寸 | **4,093,986 B** |
| mtime | **2026-12-13 16:34:49** |
| md5 | **D215DD2146ABB3588A08D3A92B1C724D** |
| 校验 | `javap` 里 `private float[] faceNormal(ObjModel$Face, float[])` 已在（实例方法，能取 `minX/maxX` 做朝外修正） |

> 尺寸比用户那份（4,081,709 B）大 **12,277 B**：只有几百字节是本次改动，其余来自
> **工作区里本来就有的未提交改动**（`git status`：`build.gradle`、`gradle.properties`、`PosterCommand`、
> `LupaiConfig`、`TrainServerSignalMixin`、`MtrSignalRegistry`、`lupai-mtr.mixins.json`，
> 以及新增的 `TrainStopLineMixin`、`MtrStopLine`、`TestPainter`）。本格按工程当前源码构建，没有回退它们。

### 11.6 实机截图：**本次未完成**（如实记录）

三次尝试都没拿到改后的灯箱特写：

1. `mcdev_prepare` 等探针 → 420 s 超时：游戏起来了，但探针端口不响应（`mcdev_status` fetch failed），无法传送/转视角；
2. 16:34 那次 `gradlew runClient --offline` → **1m7s 就 BUILD FAILED**，`run/logs/latest.log` 的 mtime 仍是
   15:55:48（**没写新日志**，说明 MC 没启动）；离线缺 Forge 依赖是已知原因（同上，要联网）；
3. **内存不够**：用户实例（PID 31628）占 **15 GB / 31.7 GB**，系统仅剩 **1.8 GB**；
   再起 dev 客户端有把它压崩的实际风险，因此主动放弃（**全程没有碰用户的窗口**）。

**复跑命令**（等用户实例退出后一条命令）：

```
cd "C:\Users\hzy\mcstudio\HZY Road Signs"
$env:GRADLE_USER_HOME='<…>\.gradle-home'; $env:JAVA_HOME='C:\Program Files\Java\jdk-21'
.\gradlew.bat runClient --console=plain        # 不要 --offline
powershell -ExecutionPolicy Bypass -File tmp-t6\shot-nofocus.ps1 -ProcId <dev客户端PID> -Out <png>
```

**判据**：外壳（含帽檐/外延）应为近黑（RGB 各分量 ≤ 40），且**没有明显花斑**（说明朝外修正生效）。

---

## 12. 一条必须说清的数学限制（给后续排查的人）

**vn 修复不是「变浅灰」的充分解释。**
`traffic_dark.png` 实测 32×32 **单一颜色 (18,19,21)**（四角与中心同色）。
`minecraft_mix_light` 里光照是**乘性**的（系数 ∈ [0.4, 1.0]）：

```
最终颜色 = 贴图色 × 顶点色(255,255,255) × lightAccum[0.4~1.0]
         ∈ (7,8,8) ~ (18,19,21)        ← 怎么算都还是黑
```

⇒ 要出现「浅灰（≈240）」，**只能是采样到的贴图不是 traffic_dark.png**，或贴图没加载成功。
按可能性排序，下一步该查（本次都没动）：

1. **Sampler 残留** → §11.3 已加加固，但**需要在有问题的环境实测**才能证明；
2. **用户的 `texturescaler`**：`options.txt` 的 `resourcePacks` 里有 `"texturescaler_overlay"`，
   mod 是 `texturescaler-1.20.1-forge-2.0.3.jar`。这类贴图缩放器会重建纹理，
   **154 B 的 32×32 纯色 PNG 正是它最容易出错的输入**。禁用它可以立刻验伪；
3. **Oculus / 光影**：装了 `mekalus-mc1.20.1-1.8.0.1.jar`（= Oculus）与一堆 shaderpack。
   用户说没开光影；但 `irisInUse()` 为真时 `shadowNow()` 会**吞掉**灯箱（不画，不是变灰），
   而 LabPBR 会因 `traffic_dark.png` **没有配套 `_s`/`_n`** 按默认电介质算，观感可能偏亮；
4. **`fusion`（连接纹理）/ `moreculling` / `ImmediatelyFast` / `acceleratedrendering`** 等渲染优化组合。

**最快的验伪**：让用户临时把 `texturescaler-*.jar` 改后缀、并删掉 `options.txt` 里
`texturescaler_overlay` 那一项，进游戏看灯箱是否变黑 —— 比继续读代码快得多。