# Fabric 1.20.1 牌面内容异常 —— 结案报告

> 结论先说：**这不是模组缺陷，是测试数据污染**。
> 污染物是 **t3 阶段为了「让截图有内容」而手写进牌方块实体 NBT 的三个值**，
> 它们在客户端绘制时被 `applyCustomText` 原样覆盖到三个槽位上。
> 活源（`HZY Road Signs/src/main/java`）**一行未改**，模块代码无需修复。

---

## 1. 症状与污染值逐字对应（铁证）

用服务端 `data get block` 读出的原始 NBT：

```
2, -60, 0 has the following block data: {bottom: "500 m", north: "N", top_name: "RENMIN RD"}
```

| 用户报告的症状 | NBT 里对应的键值 | 是否一字不差 |
|---|---|---|
| 方向块只有 "N"、没有「北」 | `north: "N"` | ✅ |
| 顶部显示 "RENMIN RD"（英文大写，不是中文路名） | `top_name: "RENMIN RD"` | ✅ |
| 底部只有 "500 m"、没有路名 | `bottom: "500 m"` | ✅ |

这三条正是 t3 阶段为凑截图执行的：

```
data merge block 2 -60 0 {ManualEdit:1b, Theme:"classic",
                          CustomText:{"top_name":"RENMIN RD","north":"N","bottom":"500 m"}}
```

> 连带证据：同一批里给小牌 `2 -60 4` 也写了 `{"top_name":"JIEFANG RD",...}`，
> 但小牌缓存图显示的是真实的「中央北路」—— 因为小牌走 `SmallSignPainter` 的槽位名
> 与这三个键不匹配，`applyCustomText` 找不到对应槽位就没生效。
> 这恰好解释了「为什么同一张牌里有的中文正常、有的缺失」。

---

## 2. 根因机制（代码位置）

`HZY Road Signs/src/main/java/com/hzy/lupai/client/SignDataProvider.java`

```java
441:  private static List<LargeSignPainter.Text> applyCustomText(
442:          SignBlockEntity be, List<LargeSignPainter.Text> in) {
443:      if (!be.isManualEdit()) return in;        // ← 我写了 ManualEdit:1b，这行放行
444:      var ct = be.getCustomText();
445:      if (ct.isEmpty()) return in;              // ← CustomText 非空
...
451:          String over = ct.get(t.slot);         // ← "top_name" 命中 "RENMIN RD"
...
469:          out.add(new LargeSignPainter.Text(t.slot, se[0], se[1]));   // ← 覆盖自动值
```

因为 `ManualEdit=1` 且 `CustomText` 非空，自动算出的正确内容（日志里明明有
`本路=中央南路 菱形=沿江南路 前方=御坂路 左=安岛路 右=机场大道`）被这三个手写值
**按槽位覆盖**。所以：

- **服务端日志是对的**（它算的是自动内容，不经过 `applyCustomText`）
- **牌面是错的**（客户端绘制时被覆盖）

这也是「日志说御坂路、牌面写 RENMIN RD」这个矛盾的来源 —— 不是数据错位，是绘制前被覆盖。

---

## 3. 排除的假说（都查过，都不是）

| 假说 | 验证方法 | 结论 |
|---|---|---|
| **Gradle `syncLiveSources` 的 `filter` 破坏了 UTF-8 中文** | 逐行对比活源与 `build/synced-live`：`SignDataProvider` 555 行对 555 行、大小一致，只有预期的 2 处差异（删 `FMLPaths` import、`GameDirs` 替换）；`SignContent` 647 行**零差异** | ❌ 排除 |
| **javac 编译丢了中文常量** | `SignContent.class` 二进制里 `含'北'=True / 含'东'=True`，`javap -c` 有 `ldc_w // String 北`；`SignDataProvider.class` 里 20 个中文片段完好 | ❌ 排除 |
| **字体缺字**（用户已排除，本次复核一致） | 牌面上「安岛路」「机场大道」「沿江南路」「御坂路」全部正常渲染 | ❌ 排除 |
| **绘制器版本不一致** | `synced-live/render/LargeSignPainter.java` 21425 B，与活源同大小（活源 mtime 12-08，未被修改） | ❌ 排除 |
| **数据层没算出内容** | 日志有完整 `大牌(服务端) … 本路=中央南路 …` | ❌ 排除 |
| **`DIR_CN` 数组为空/索引错** | `SignContent.java:65` = `{"北","东","南","西"}`；class 里也在 | ❌ 排除 |

---

## 4. 修复动作

只清掉测试数据，**不改任何源码**：

```mcfunction
# 服务端控制台
data merge block 2 -60 0 {ManualEdit:0b, CustomText:{}}
data merge block 2 -60 4 {ManualEdit:0b, CustomText:{}}
save-all
```

同时删掉 `run/lupai_cache/` 下旧 PNG（`ManualEdit` 从 1 变 0 会让 cacheKey 变、本来就会重画，
手动删只是为了让证据干净）。

---

## 5. 修复验证（三项全过）

### 5.1 服务端日志（自动内容正确）

```
[lupai] 大牌层兜底 pos=(2,0) signY=-60 命中路口y=137 距=198 跳过同层路口=2 个
[lupai] 大牌(服务端) pos=BlockPos{x=2, y=-60, z=0} 本路=中央南路 菱形=沿江南路
        前方=御坂路 左=安岛路 右=机场大道
牌面已绘制并缓存: 2_0_m60_15fa4da9.png
```

⚠ 注意缓存文件名从 `2_0_m60_f74d2ccc.png` 变成了 `2_0_m60_15fa4da9.png` ——
因为 cacheKey 里含 `|m<ManualEdit>|` 与 `customText.hashCode()`，清空后 key 必然变 ⇒ 强制重画。

### 5.2 成品牌面（`hrsign-1201-fabric/run/lupai_cache/2_0_m60_15fa4da9.png`，2268×1513）

| 验收项 | 修复前 | 修复后 |
|---|---|---|
| 方向块 | 只有 `N` | **「南 S」汉字 + 字母 + 箭头** ✅ |
| 顶部路名 | `RENMIN RD (160m)`（手写值）+ `Yuban Rd.` | **「御坂路 (160m)」中文 + `Yuban Rd.`** ✅ |
| 底部 | `500 m` | **「雨花大道 460m　南二环 860m」两段「路名 + 距离」** ✅ |
| 其他槽位 | 安岛路 / 机场大道 / 沿江南路 | 不变（本来就没被覆盖） |

文件大小也从 150 KB → 177 KB（内容变多），可作旁证。

### 5.3 实机（`shot-31-fixed-full-sign.png`，1280×745）

把出生点改到牌正南方 18 格（`setworldspawn 2 -60 -18`）后重进世界，一帧拍下整块牌：

| 验收项 | 实机画面所见 |
|---|---|
| 方向块 | **「南 S」+ 向上箭头**（左上角） ✅ |
| 顶部路名 | **「御坂路 (160m)」** + 小字 `Yuban Rd.` ✅ |
| 左栏 / 右栏 | 安岛路 / `Andao Rd.` / (320m)；机场大道 / `Jichang Ave.` / (580m) |
| 中央菱形 | 沿江南路 |
| 底部白条 | **「雨花大道 460m　南二环 860m」两段「路名 + 距离」** ✅ |

同一画面里还能看到信号杆（主杆 + 横杆）、右侧小牌（「南 中央北路」）、下方海报牌，
说明整条渲染链路（BER + LOD 粗模 + 灯箱池）都在正常工作。

补充证据 `shot-30-fixed-inworld.png`：近距离视角，小牌清晰显示 **「南 中央北路」+「E Zhongyangbeilu」**。

> ⚠ 操作提示（本机实测）：`mcstudio_game` 的 stdin 第一条命令会被 BOM 吞掉并报
> `Unknown or incomplete command`。要发多条命令时，**第一条放一条无害命令占位**（如 `time set noon`），
> 真正要执行的从第二条开始 —— 本轮的 `setworldspawn` 第一次就是因为放在第一条而静默失效（无报错、只报 BOM 行）。

---

## 6. 为什么 t6 会判 PASS（测试方法漏洞）

t6 对 1.20.1 Fabric 的判据是：
- 服务端日志里的 `本路/菱形/前方/左/右` —— **这是自动内容，不受 customText 影响，所以是对的**
- 截图 `fab1201-01-inworld.png` —— 玩家贴在牌面前，**文字看不全**

⇒ 两个证据都绕开了「牌面真实文字」这一层，于是被污染的牌面被判成 PASS。

**建议加进测试方法**（给 t11 / 后续回归）：
> 牌面验收不看截图、也不只看服务端日志，而是**直接打开 `run/lupai_cache/*.png` 成品纹理**核对三件事：
> ① 方向块是否「汉字 + 字母」都有；② 顶部是否中文路名；③ 底部是否 ≥1 段「路名 + 距离」。
> 判定依据是 PNG 里的像素，不是日志。

---

## 7. 给其他版本 / 后续的提醒

1. **同一套测试存档被复用过**：`hrsign-1201-fabric/run/saves/FlatTest` 这块被污染的牌，
   如果被 port-1192 / port-1211 复制去当测试世界，会**原样复现**这个假故障。
   已在本次修复中清干净（`run/worldflat` 与 `run/saves/FlatTest` 都是干净的）。
2. **测试世界不要写 `ManualEdit`**：要验证「自动牌面」，就不能给 BE 塞 `CustomText`；
   要验证「手动编辑牌面」，就用另一个独立世界，别混。
3. 活源未改动 —— 若后续有人再看到类似「部分槽位内容不对、日志却是对的」，
   第一件事是 `data get block <pos>` 看有没有 `ManualEdit/CustomText` 残留。
