# t9 修复轮 1 —— 1.19.2 双端失败项（port-1192）

日期：2026-12-11 21:00~22:00
对应测试报告：`docs/test-report.md` 的 F2（FAIL）与 F3（环境限制）
结论一句话：**F2 不是模块缺陷，是测试机位/朝向误判；F3 已修好（服务端独立 run 目录）；两个 jar 已按最新活源重出。**

---

## 1. F2（1.19.2 Forge「牌面板不渲染」）→ **判伪，不改代码**

### 判据链

| 步骤 | 命令 / 证据 | 结果 |
|---|---|---|
| ① 查污染（captain 提示的 ManualEdit 陷阱） | rcon `data get block 161 59 -596` | `ManualEdit: 0b`、无 `CustomText`、`Facing: 2`、`RoadName: "东方红路"`、`Layout` 完整 ⇒ **世界没被 data merge 污染** |
| ② 查方块真实高度/朝向 | 同上 | 牌在 **y=59**（不是测试脚本以为的 61），`Facing: 2` = **south** ⇒ 单面板只朝 +z（南侧）可见 |
| ③ 复现 tester 机位 | `tp Dev 161.5 63 -586.5 180 14` + `shot-by-pid.ps1` | 与 tester 截图一致：「杆在、面板不见」（`t9-1192forge-04-wrong-vantage-repro.png`） |
| ④ 改成正面 + 略仰视 | `tp Dev 161.5 63 -583 180 -12` | **牌面完整、汉字清晰**：中央北路 290m / 黄远大道 400m / 黄远大道 1400m（`t9-1192forge-01-bigsign-face-FIXED.png`） |
| ⑤ 交叉验证几何体一直在 | 临时把面板材质强制换成金属贴图（`-Dlupai.dbg.metalpanel`），同机位 | 牌面变成一整块**灰板**（`t9-1192forge-03-metalpanel-experiment.png`）⇒ 几何体、矩阵、批次全部正常，之前只是没拍到 |
| ⑥ 小牌也验一遍 | `tp Dev 166.5 61 -590 180 0` | 双面「高薗大道 / Gaosui Ave. Rd.」正常（`t9-1192forge-02-smallsign-face.png`） |

### 真因（写进测试方法，不用改代码）
- `sign_big` 面板是**单面板**：`facing=south` 时只有南侧能看到，北侧看过去就是「杆在牌不在」；
- 牌方块在 **y=59**，面板占 y≈60~64，比 tester 的机位视线**高**，而 `tp ... 14` 的 pitch 是**向下 14°** ⇒ 面板整个落在画面**上方之外**；
- 三条 tester 截图（`forge1192-05/06/07`）的顶边都能看到「门架横梁 + 裁掉一半的牌」，就是被裁掉的证据。

### 复测机位（下轮直接照抄）
```
rcon: data get block 161 59 -596          # 先确认 Facing 与 y
# facing=south(2) ⇒ 站南侧；facing=north(0) ⇒ 站北侧
rcon: tp Dev 161.5 63 -583 180 -12        # yaw 180 朝 -z，pitch -12 = 略仰视
powershell -File docs/test-evidence/shot-by-pid.ps1 -Pid_ <clientPid> -Out x.png
```

---

## 2. F3（1.19.2 Fabric 服务端/客户端不能同时起）→ **已修**

- 真因：Fabric 的 `RuntimeModRemapper` 在 `run/.fabric/processedMods/*.jar` 上加独占锁 ⇒ 两个进程共用 `run/` 必撞。
- 修法：`hrsign-1192-fabric/build.gradle` 的 `loom.runs.server` 指定 `runDir 'run-server'`，端口与 Forge 端错开（客户端 25600 / RCON 25576）。
- 实测：`gradlew runServer` → `Done (3.534s)!` + `RCON running on 0.0.0.0:25576` ✓（与服务端同机同时起的客户端另见下条）
- 顺带修掉一个**新的真坑**：night-config 是普通库 jar（没有 `fabric.mod.json`），`modLocalRuntime` **无效** —— Loader 不认；必须把 Loom 处理过的 `build/processIncludeJars/*.jar`（已补 fabric.mod.json）拷进 `run/mods` **和** `run-server/mods`。为此加了 Gradle 任务 `stageIncludeJars`，`runClient`/`runServer` 自动依赖它。

---

## 3. 1.19.2 Fabric 进世界取证 → **环境已就绪，客户端卡在资产下载**

- 服务端已验证（上条）；世界用 Forge 端现成的 `run/FlatTest` 复制到 `run-server/FlatTest`（同存档同坐标）。
- 客户端 `gradlew runClient -Pjoin` 卡在 Gradle 的 `downloadAssets`（1.19.2 资产 ~3600 文件；本机下载极慢，10 分钟只补了 ~10 个）。已把 Forge 端完整的 `caches/forge_gradle/assets/objects`（4391 个对象 / 1.04 GB）**robocopy 补齐**到 `voxy\.gradle-home\caches\fabric-loom\assets\objects`（现 4397 个），下轮应能直接过。
- 下轮照抄：
  ```
  cd hrsign-1192-fabric
  set GRADLE_USER_HOME=...\voxy\.gradle-home & set JAVA_HOME=C:\Program Files\Java\jdk-21
  start gradlew runServer            # 独立 run-server，RCON 25576
  start gradlew runClient -Pjoin     # 直连 127.0.0.1:25600（1.19.2 没有 quickPlay）
  node docs\test-evidence\rcon.js 127.0.0.1 25576 luptest123 "tp Dev 161.5 63 -583 180 -12"
  ```

---

## 4. F5（打包前必须重出 jar）→ **已重出**

| 产物 | 大小 | 时间 |
|---|---|---|
| `hrsign-1192-forge/build/libs/HRoadSIGN-0.1.0+mc1.19.2-forge.jar` | 4,167,225 B | 21:57:07 |
| `hrsign-1192-fabric/build/libs/HRoadSIGN-0.1.0+mc1.19.2-fabric.jar` | 4,374,902 B | 21:26:41 |

两者都晚于用户最新活源改动（SignContent 19:53:37 / SignDataProvider 19:44:14）。
jar 内已确认**无**调试残留（`panel-dbg` / `metalpanel` 字符串均为 False）。

---

## 5. 过程中的临时改动与回收

- 为定位 F2，在 `hrsign-common/src/1192/.../SignRenderer.java` 里加过诊断日志与「面板换金属贴图」开关；**已整文件回滚**，现与 1201 版只差 joml/Matrix 那 12 行机械改写（`Compare-Object` 计数 12，全是类型名）。
- 服务端/客户端进程、端口（25575/25576/25599/25600）均已释放。
