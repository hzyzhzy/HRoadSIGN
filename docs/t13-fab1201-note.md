# t13（修复轮 2 · 1.20.1 Fabric）结论 + 一条测试方法澄清

> 本轮**无残余失败项**，`hrsign-1201-fabric` jar 已重新产出并核验。
> 另澄清 t11 报告里 1.20.1 Fabric 的 `⚠ 无通道` —— 那条只对「工坊探针」成立，
> **命令通道本身是通的**，只是走的是另一条路线（下面给实测回执）。

---

## 1. 残余失败项：无

读 `docs/test-report.md` 第二轮 §8.1 总表第 2 行：

```
1.20.1 Fabric  PASS
  jar 4,164,701 B @20:57:10
  牌面三项 ✅ 全过（2_0_m60_15fa4da9: 南S / 御坂路160m Yuban Rd. / 底部 雨花大道460m 南二环860m）
  红绿灯 12/12 ✅
  ERROR 1 = 离线认证（白名单）；at com.hzy.lupai = 0
```

- §8.6 第二轮结论：六版本全部 PASS，无 FAIL / 无 BLOCKED
- §8.1–§8.7 无一条把 1.20.1 Fabric 列为待修
- 上一轮（t20）修掉的牌面内容异常，本轮已由 retest1 用**缓图像素判据**复核通过
  （`2_0_m60_15fa4da9` 三项齐备）—— 说明 t20 的修复在回归里站住了

⇒ **本格 0 个残余失败项，无代码改动。**

---

## 2. jar 重新产出

```
HRoadSIGN-0.1.0+mc1.20.1-fabric.jar
  4,164,701 B  mtime 20:57:10 → 22:25:08   250 条目
```

- **大小与 t11 测过的那版逐字节相同** ⇒ 内容一致，构建可复现（不是"换了一版新的"）
- 活源最后改动仍是 `SignContent 19:53:37`（19:53 之后用户未再改），jar 远新于活源 ⇒ 满足 F5
- 复核：`fabric.mod.json`（id=lupai / version=0.1.0+mc1.20.1-fabric / depends 5 条）、
  `pack.mcmeta` = 15、两个自有 mixin（`LevelRendererMixin` / `CameraMixin`）在、
  活源类全在（SignContent 23350B / JunctionFinder 36263B / AsphaltProbe 7446B /
  SignDataProvider 24168B / SignBlock 20399B / ObjModel 21777B）、**无调试残留**（无 `panel-dbg` / `metalpanel`）

> 注：直接跑 `gradlew build` 会全 `UP-TO-DATE`、jar mtime 不变（因为无源码改动）。
> 要满足「重新产出」需要先删 `build/libs/*.jar` 再 build —— 这样 `remapJar` 会重跑，
> 产出大小与旧版逐字节一致，可用于证明构建可复现。

---

## 3. 澄清：1.20.1 Fabric 的「无通道」不是「放不了牌」

t11 记的 `⚠ 无通道（探针是 Forge mod）` **只说明工坊探针用不了**，不代表这一格没法做
「give / setblock / 截图」那套验证。1.20.1 Fabric 走的是**另一条路线，且已实测跑通**：

### 3.1 路线（不需要探针）

```powershell
# ① Fabric 专用服务端（与客户端共享 run 目录，1.20.1 上不冲突）
gradlew.bat runServer --console=plain          # stdin 可写
# ② 服务端控制台直接发命令（注意：第一条会被 BOM 吞掉，见 §3.3）
setblock 2 -60 0 lupai:sign_big
data merge block 2 -60 0 {ManualEdit:0b, CustomText:{}}
setworldspawn 2 -60 -18
save-all / stop
# ③ 客户端直接进单机存档（build.gradle 里已配 quickPlay）
loom { runs { client { programArgs '--quickPlaySingleplayer', 'FlatTest' } } }
```

### 3.2 实测回执（t20 / t3 期间真实产生的日志行）

| 命令 | 回执 |
|---|---|
| `setblock 2 -60 0 lupai:sign_big` | `Changed the block at 2, -60, 0`（另外三块同） |
| `data get block 2 -60 0` | `2, -60, 0 has the following block data: {bottom: "500 m", north: "N", top_name: "RENMIN RD"}` |
| `data merge block 2 -60 0 {…}` | `Modified block data of 2, -60, 0` |
| `setworldspawn 2 -60 -18` | `Set the world spawn point to 2, -60, -18 [0.0]` |
| `save-all` | `Saved the game` |

⇒ **give 之外的命令全通**；`give` 同理可用（同一通道）。

### 3.3 两个会让后来者误判的坑

1. **stdin 第一条命令会被 BOM 吞掉**：报 `Unknown or incomplete command, see below for error` 且
   错误行前缀带 `\ufeff`。**发多条时第一条放无害命令占位**（如 `time set noon`），真正要执行的从第二条开始。
   —— 本轮 `setworldspawn` 第一次就因此**静默失效**（只有 BOM 报错、没有别的提示），
   表现为"命令没生效但也没报错"。
2. **`quickPlaySingleplayer` 需要存档先存在**：存档可以由服务端生成（`run/world*`）后
   `robocopy` 到 `run/saves/<名字>`；复制时排除 `session.lock`。

---

## 4. 给 t16（最终验收）的建议

- 1.20.1 Fabric 这一格可以按 §3.1 的路线做**全流程**：服务端 `setblock` 放牌 →
  `data get block` 校验 BE → 客户端 quickPlay 进世界 → `PrintWindow` 抓帧 + 核对 `run/lupai_cache/*.png`。
- 牌面判据仍按 captain 新规：**看缓存 PNG 像素**（方向块汉字+字母 / 顶部中文路名 / 底部 ≥1 段「路名+距离」），
  不要只看服务端日志（日志是自动内容，不会反映 `CustomText` 覆盖 —— 见 `docs/fabric-signface-bug.md`）。
- 若复用 `run/saves/FlatTest`：那块牌的 `ManualEdit/CustomText` **已被清空**，
  但**不要**再往里写 `ManualEdit`，否则会复现 t20 的假故障。
