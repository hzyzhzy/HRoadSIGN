# HZY Road Signs（lupai）—— 给 agent 的约定

Forge 1.20.1 路名牌模组。主杆/横杆复用大路牌模型，红绿灯和交通标志共用同一根杆。

---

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
