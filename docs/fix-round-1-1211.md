# 修复轮 1 —— 1.21.1 双端（port-1211 / t10）

> 输入：`docs/test-report.md`（t6 第一轮）里归属 1.21.1 的条目
> 结论：**1.21.1 Forge / Fabric 都没有模块级失败项**。本轮唯一真问题（F1）是**测试世界没开作弊**
> 被误记成「探针命令通道失效」；F5（jar 陈旧）已重编。另外顺手排掉了一条**可能影响 1.19.2 判定**的
> 观察方法陷阱（见 §4）。

---

## 1. F1【工具缺陷 · 1.21.1 Forge 探针 command 通道失效】→ 已定性：**世界没开作弊，不是探针问题**

### 1.1 复现（照 t6 的记录）
t6 的日志：
```
[System] [CHAT] gamemode creative Dev<--[HERE]
[System] [CHAT] Unknown or incomplete command, see below for error
[System] [CHAT] fill 155 60 -600 167 60 -594 minecraft:smooth_stone<--[HERE]
```
表现就是「命令被当成聊天发出去」。t6 因此判定「探针 command 通道在 1.21.1 Forge 上失效」，
并注明与 t5 报告的「give 四件套 + setblock 三块成功」矛盾。

### 1.2 定位（真因）
读 `run/saves/FlatTest/level.dat`（gzip 后的 NBT）：
```
TAG_Byte allowCommands  value = 0
```
**世界没开作弊 ⇒ 客户端没有命令树 ⇒ 任何 `/xxx` 都被解析成「未知命令」**，
而 MC 在聊天框里回显的正是原文 + `<--[HERE]`，与「探针把命令当聊天发」在日志上一模一样。

旁证：t5 当时之所以成功，是因为我在 18:38 用「Open to LAN → Allow Commands: ON」临时开过作弊；
但那个开关**并不会写回 level.dat**（退出后复测仍是 0），所以 t6 复跑时就复现不了。

### 1.3 修复（测试环境，不动模组代码）
把 level.dat 里那一个 TAG_Byte 从 0 改成 1（原地改值，不触碰 NBT 结构）：
```powershell
powershell -ExecutionPolicy Bypass -File docs\test-evidence\enable-cheats.ps1 `
  -LevelDat "C:\Users\hzy\mcstudio\hrsign-1211-forge\run\saves\FlatTest\level.dat"
# before: allowCommands=0 → after: allowCommands=1（自动留 .bak-before-cheats）
```
脚本已放进 `docs/test-evidence/enable-cheats.ps1`，六版本都能用（1.20.1 的「Open to LAN」那套也可
省掉）。⚠ 注意：脚本会重写 gzip，**必须在客户端退出后**执行。

### 1.4 复测（两条注入通道都验）
改完后重启 1.21.1 Forge 客户端，`mcstudio_game` 探针端口 55735 就绪、进世界 fps 118：

| 通道 | 命令 | 游戏内回显 |
|---|---|---|
| `macro` 的 `{op:"cmd"}` | `time set day` | `Set the time to 1000` |
| `action=command` | `give @s lupai:sign_big` | `Gave 1 [Junction Guide Sign (Large)] to Dev` |
| `macro` | `fill 96 -51 96 112 -51 112 minecraft:smooth_stone` | `Successfully filled 289 block(s)` |
| `macro` | `give` ×3（扳手 / 小牌 / 红绿灯） | `Gave 1 [Sign Wrench] / [Road Name Sign (Small)] / [Light Pole] to Dev` |
| `macro` | `setblock` ×3 | `Changed the block at 102,-50,104` / `106,-50,104` / `110,-50,104` |

⇒ **F1 关闭：不是探针缺陷**。1.21.1 Forge 的 give/setblock 注入这一轮**真跑通了**
（t6 那张表里「⚠ 未注入」的格子可以升级成 ✅）。

### 1.5 给其它成员的一条提醒（重要）
`enable-cheats.ps1` 同样适用于 **1.19.2 / 1.20.1** 的测试世界。凡是「探针/命令注入后日志出现
`Unknown or incomplete command` + `[CHAT] xxx<--[HERE]`」的，先查 level.dat 的 `allowCommands`，
再怀疑探针。

---

## 2. F5【待确认 · 建议打包前重编】→ 已处理（本轮重编）

用户 19:2x 之后又改过活源（`SignContent 19:53:37`、`SignBlock 19:44:36`、`SignDataProvider 19:44:14`），
两个 1.21.1 工程都重跑了一遍 `gradlew build`（JAVA_HOME=jdk-21）：

| 版本 | 构建 | jar | 大小 | mtime |
|---|---|---|---|---|
| 1.21.1 Forge | BUILD SUCCESSFUL 26s | `HRoadSIGN-0.1.0+mc1.21.1-forge.jar` | 4,159,145 B | **21:00:37** |
| 1.21.1 Fabric | BUILD SUCCESSFUL 26s | `HRoadSIGN-0.1.0+mc1.21.1-fabric.jar` | 4,164,883 B | **21:01:56** |

（`syncLiveSources` 每次编译前同步活源，所以这两个 jar 含用户最新改动。）

---

## 3. 1.21.1 双端复测（重编之后）

### 3.1 1.21.1 Forge（PASS，本轮补齐命令注入）
```
[lupai] HZY Road Signs loaded (Forge / mc1.21.1 / BETA)
方块与物品已注册 / 路牌渲染器已注册
[lupai] 大牌数据 pos=BlockPos{x=102, y=-50, z=104} facing=0 本路=东方红路 菱形=沿江南路
        前方=御坂路/161 左=安岛路 右=中央北路
牌面已绘制并缓存: 102_104_m50_58af3e8c.png
[lupai] 红绿灯模型载入: 主杆=true 灯箱=true 灯面=12/12
```
- `latest.log`：268 行，**ERROR=0 / FATAL=0 / `at com.hzy.lupai`=0**
- 截图 `docs/test-evidence/d1211f-01-大牌正面-真实路网数据.png`：
  大牌正面「人民东路 (280m) / 沿江大道 370m / 安岛路 170m / 高穗大道 470m / 南浦大桥 370m」
  + 小牌「东方红路」+ 红绿灯杆
- 截图 `d1211f-02-背面-红绿灯灯箱+小牌.png`：背面机位能看到**红绿灯灯箱（灯面壳体）** 与小牌
- 日志存档 `d1211f-03-latest.log`

### 3.2 1.21.1 Fabric（PASS，重编后复验）
```
[lupai] HZY Road Signs loaded (Fabric / mc1.21.1 / BETA)
方块与物品已注册 / 路牌渲染器已注册
[lupai] CameraMixin 已生效：Camera.setup TAIL 注入成功
[lupai] LevelRendererMixin 已生效：renderLevel TAIL 注入成功
[lupai] 红绿灯模型载入: 主杆=true 灯箱=true 灯面=12/12
```
- `latest.log`：169 行，**ERROR=0 / FATAL=0 / `at com.hzy.lupai`=0**
- 截图 `docs/test-evidence/d1211fab-01-inworld.png`（PrintWindow，PID 取窗口句柄）：
  大牌「安岛路 An'dao Rd. (170m) / 中央北路 Zhongyangbei Rd. (160m) / 沿江南路」+ 小牌 + 红绿灯杆
- 日志存档 `d1211fab-02-latest.log`
- 端内 `/give` `/setblock` 仍未注入（探针是 Forge mod，Fabric 不 bind 端口）；本轮**没有新增**这条限制，
  它属于工具侧（与 t6 的判定一致）。可用的替代取证路径与 t6 相同：存档 + quickPlay / RCON。

---

## 4. 顺带发现：一条可能影响 1.19.2 判定的「观察陷阱」

本轮排 F1 时踩到一个纯视角问题，值得 port-1192 复核 F2（1.19.2 Forge 牌面板不渲染）时先排除：

- `sign_big` 的牌面是**单面板**：`facing=south` 时**只有南侧能看到牌面**，
  站在北侧（`z` 更小）看过去，杆子在、牌面**完全不可见**，和「牌面板不渲染」的截图一模一样。
- 我本轮先在北侧拍了一张（只有杆、没有牌面），后来把机位挪到 `facing` 的正前方才看到完整牌面
  （`d1211f-01` 与 `d1211f-02` 就是同一组方块的正面 / 背面两张）。
- 建议 F2 复核顺序：① 确认方块的 `facing` 属性（`/data get block <pos>`）；
  ② 站到那面的正前方（`facing=south` ⇒ 站在方块南侧、yaw≈180）；
  ③ 再判定「面板是否渲染」。

---

## 5. 本轮改动清单

| 文件 | 类型 | 说明 |
|---|---|---|
| `docs/test-evidence/enable-cheats.ps1` | 新增（工具） | 改 level.dat 的 allowCommands=1；带 .bak；纯测试环境 |
| `docs/test-evidence/d1211f-01/02/03-*` | 新增（证据） | 1.21.1 Forge 两张截图 + latest.log |
| `docs/test-evidence/d1211fab-01/02-*` | 新增（证据） | 1.21.1 Fabric 一张截图 + latest.log |
| `docs/fix-round-1-1211.md` | 新增（本文件） | —— |
| `hrsign-1211-forge/build/libs/*.jar` | 重编 | 21:00:37 / 4,159,145 B |
| `hrsign-1211-fabric/build/libs/*.jar` | 重编 | 21:01:56 / 4,164,883 B |
| `run/saves/FlatTest/level.dat`（两个 1.21.1 工程） | 测试环境 | allowCommands 0→1（备份 `.bak-before-cheats`） |

**没有改动任何 Java 源码**：1.21.1 双端在测试轮里没有任何模块级失败项。

---

## 6. 仍阻塞 / 移交给别人的

| 项 | 归属 | 说明 |
|---|---|---|
| F2 1.19.2 Forge 牌面板不渲染 | port-1192 | 建议先按 §4 排除「站背面」这一可能 |
| 1.21.1 Fabric 端内 give/setblock | 工具侧（探针） | 探针是 Forge mod；要补需 Fabric 版探针，或统一走 RCON |
| F4 LOD 5 秒一行诊断日志 | 用户代码 | 六版本共有，captain 已定性不计失败 |
