# 车流相位：客户端上报 → 服务端缓存（PhaseReport）

2026-12-13 / 针对 `hrsign-common` 共享源（1.20.1 Fabric 先接线，Forge 与 1.21.1 见 §6）

---

## 1. 要解决什么

黑山车流（TrafficPulse）的**路口相位是客户端算的**：

```java
TrafficLanes$Junction.signal(long worldTick, int axis)   // 只被「有车要过路口」时调用
```

服务端 `JunctionSignals` 只有一份静态 JSON 配置，**没有运行时相位**。于是：

| 场景 | 客户端（车流相位） | 服务端（灯 BE / MTR 列车） | 结果 |
|---|---|---|---|
| 单人 / 集成服务器 | 有 | 同进程，`TrafficPulseSignals` 静态表读得到 | 一致 |
| **专用服 / 跨进程局域网** | 有 | 读不到 ⇒ 退回本模组四相位 | **灯显示绿、列车却在等红** |

而 MTR 列车的拦停判定走 `MtrSignalRegistry.blocked() → TrafficLightBlockEntity.activeColorFor(SLOT_LIGHT_FULL)`
—— 也就是说**列车的红绿灯和玩家看到的红绿灯来自同一个函数**，只是那个函数在服务端拿不到车流数据。

修法：**客户端每秒把「路口 + 轴 + 颜色」报给服务端，服务端存一份，查询时优先用它。**

---

## 2. 包结构

| 文件 | 位置 | 职责 |
|---|---|---|
| `data/TrafficPhaseCache.java` | `src/core/java`（新增） | 服务端缓存：`report(...)` / `lookup(...)` / `describe()` / `clear()` |
| `net/PhaseReportNet.java` | `src/core/java`（新增） | C2S 包 `Report`：`double x/z` + `boolean northSouth` + `byte color` + `varLong gameTime` |
| `client/traffic/PhaseReporter.java` | `src/core/java`（新增） | 客户端节流上报：每 20 tick 一次；没装车流直接返回 |
| `client/traffic/TrafficPulseSignals.java` | `src/core/java`（改） | 新增 `forEachActive(worldTick, maxAgeTicks, visitor)`：遍历「2 秒内还在更新」的路口 |
| `block/TrafficLightBlockEntity.java` | `src/core/java`（改） | `activeColorFor` 服务端分支先查缓存 |
| `LupaiMod.java` / `FabricClientHooks.java` | `hrsign-1201-fabric/src/main/java` | 注册网络包；客户端 tick 调 `PhaseReporter.tick(level)`；退世界清缓存 |
| `command/PosterCommand.java` | `src/1201/java` | `/lupai signal` 与 `/lupai mtr` 多打一行「相位来源」 |

### 数据形状

```java
// 服务端缓存
Map<Long key, Entry>            // key = (路口x, 路口z, 轴) 的哈希，末位 0=南北 1=东西
Entry { double x, z; boolean northSouth; int color; long gameTime; volatile long lastSeenMs; }
```

包体里**只有基本类型**：不引用 `heishan.traffic.*`，也不引用任何客户端类 ——
所以**专用服务器不装车流也能正常解码**，`PhaseReportNet` 在服务端只是一个空壳接收器。

### 灯色查询顺序（`activeColorFor`）

```
① 服务端 && 缓存命中   → 用缓存        （专用服上唯一正确的来源）
② TrafficPulseSignals.resolve(...)     （同进程/客户端：直接算，最准）
③ 本模组四相位                          （最后的兜底，行为与以前完全一致）
```

`①` 在**单人也生效**（同进程），但 `②` 排在它后面并不冲突：单人时两者本来就是同一套相位。

---

## 3. 过期策略

- **TTL = 5 秒**（`TrafficPhaseCache.TTL_MS`）：`now - lastSeenMs > 5000` 即作废。
  - 客户端退世界 / 关掉车流 / 掉线 / 卡死 5 秒后，服务端自动退回 `②`/`③`，不会永久用一份陈旧相位。
- **上报频率 = 20 tick（1 秒）**：`PhaseReporter.PERIOD_TICKS`。一个路口两条轴 = 每秒最多 2 个包，
  每个包 ~30 字节。整座城市同时有车的路口通常个位数，**每秒个位数包**，可忽略。
- **只报「最近有车流」的路口**：`forEachActive(now, 40, ...)` 只取 `updatedAt` 在 2 秒内的格子。
  车流那张表本来就是「有车要过路口才被动写入」，所以这个过滤天然等于「只报真的在跑的路口」，
  不会把几百个路口的相位每秒推一遍。
- **退世界清空**：`FabricClientHooks` 的 DISCONNECT 里 `TrafficPhaseCache.clear()` +
  `PhaseReporter.reset()` —— 否则会把上个存档/上个服的相位带进新世界（前 5 秒）。

---

## 4. 多客户端冲突

一个问题：两个玩家在同一条线两边看同一个路口，上报的相位**应该一致**（同一份车流数据 + 同一个
`worldTick`），但网络延迟不同。处理规则是**「最近看到的赢，逐路口独立」**：

```java
Entry old = CACHE.get(key);
if (old == null || now >= old.lastSeenMs) CACHE.put(key, newEntry);   // 只按 lastSeenMs 比
```

- **不按 UUID 分组**：同一个路口的所有上报都写同一格，谁的包最后到就覆盖谁——因为数据本身是同源的，
  差异只来自延迟（几十 ms），**取最新的一定比取最旧的更接近真值**。
- **不投票/不取平均**：相位是「离散状态 + 连续性」，取平均会把「绿」和「红」变成「黄」。
- **玩家离开不影响**：另一个玩家还在报，`lastSeenMs` 继续刷新；全走了 5 秒后自然过期。
- **轴独立**：`key` 末位区分南北/东西，两轴的条目互不覆盖（否则南北向会拿到东西向的绿灯）。

### 坐标对不上的兜底

客户端上报的是车流自己的路口坐标（`double`），服务端查的是 `SignContent.nearestJunction(...)`
算出来的路口坐标，两者**可能差一两格**（不同的路网数据版本 / y 过滤）。所以：

1. 先按 `round(x), round(z)` 精确查 key；
2. 未命中则**线性扫一遍缓存**，找 20 格内、**同轴**、且未过期的最近条目。

缓存条目数是个位数量级，线性扫只在「精确查未命中」时发生，代价可忽略。

---

## 5. 零影响验证（不装车流）

| 环节 | 不装车流时的行为 |
|---|---|
| 客户端 | `TrafficPulseSignals.available()` == false → `PhaseReporter` 直接 return，**一个包都不发** |
| 服务端 | 缓存永远是空的 → `lookup` 立刻返回 -1 → 走四相位 |
| 日志 | `PhaseReporter` 的调试行只在**真的发过包**时打 3 条；没装车流一条都没有 |

---

## 6. 接线状态（2026-12-14 01:20 更新：三格全部接完）

| 目标 | 状态 | 接线点 |
|---|---|---|
| `hrsign-1201-fabric`（Fabric 1.20.1） | ✅ 已接 | `LupaiMod` → `PhaseReportNet.register()`；`FabricClientHooks` END_CLIENT_TICK → `PhaseReporter.tick`，DISCONNECT → 清缓存 |
| `HZY Road Signs`（Forge 1.20.1 活源） | ✅ 已接 | **另写一份 Forge 版 `net/PhaseReportNet`（SimpleChannel，不走 `api.Net`）**，`send(...)` 签名与共享源一致所以 `PhaseReporter` 直接复用；`Lupai.java` 注册；`ClientSetup` 静态块挂 tick + `ClientPlayerNetworkEvent.LoggingOut` 清缓存 |
| `hrsign-1211-forge` | ✅ 已接 | `LupaiMod` → `PhaseReportNet.register()`；`ForgeClientHooks` tick + LoggingOut |
| `hrsign-1211-fabric` | ✅ 已接 | `LupaiMod` → `PhaseReportNet.register()`；`FabricClientHooks` tick + DISCONNECT |

### ⚠ 接线时踩到的坑（别再踩）

1. **`syncLiveSources` 会和 core 撞重复类**。活源的 `data/` 被同步进各移植工程的 `build/synced-live/`，
   而 `TrafficPhaseCache` 的**唯一来源是 `hrsign-common/src/core`**。
   把活源那份也同步过去 ⇒ `compileJava` 报 `类重复: com.hzy.lupai.data.TrafficPhaseCache`。
   已在 `hrsign-1211-sources.gradle` 与 `hrsign-1201-fabric/build.gradle` 的
   `from("$liveModSrc/data")` 里加 `exclude 'TrafficPhaseCache.java'`。
   **注意这个 exclude 的模式是相对 `from` 根（= 活源 `data/`）的，写全包路径不生效**（本轮第一次就写错了）。
2. **活源 Forge 没有 `api.Net`**。`hrsign-common/src/core/.../api/Net` 那几个类只存在于共享源；
   活源的 `PosterNet`/`ArmNet` 是直接的 `SimpleChannel`。所以 Forge 版 `PhaseReportNet` 必须另写，
   只保证对外 `send(double,double,boolean,int,long)` 签名一致，`PhaseReporter` 才能原样复用。

---

## 8. 实机验证记录（2026-12-14 01:21，dev 客户端 + 单人 `新的世界`）

用 `mcstudio_game` 起 1.20.1 Forge dev 客户端（`run/mods` 里有 `trafficpulse-deobf.jar`、`MTR-deobf.jar`），
进单人世界后执行 `/lupai mtr` 与 `/lupai signal`，截图 + `run/logs/debug.log` 双份证据：

**① 两个 MTR mixin 确实织入了**（这是 t5 悬案的关键证据）

```
[01:14:21] [Render thread/DEBUG] [mixin/]: Mixing TrainStopLineMixin from lupai-mtr.mixins.json into mtr.data.Train
[01:14:44] [Server thread/DEBUG] [mixin/]: Mixing TrainServerSignalMixin from lupai-mtr.mixins.json into mtr.data.TrainServer
```

`Server thread` 那一条证明 **`TrainServer` 在集成服务器里会被加载并织入** —— 之前「客户端联通机所以不加载」的推断是错的，
真实情况是那几次会话里没有触发到（没有已发车列车）。

**② `/lupai mtr` 自检（游戏内实拍）**

```
[lupai] MTR 自检
  服务端登记的红绿灯: 17 盏（此刻红: 17，正被拦的列车: 0）
  相位来源: 四相位（没有客户端上报）
  mtr.data.Train: 已注入
    (handler$zzd000$lupai$planStopAtSignal, handler$zzd000$lupai$clampAtSignal)
  mtr.data.TrainServer: 已注入
    (handler$zze000$lupai$blockAtRedLight)
  配置: enable=true precise_stop=true perp=14.0 lookahead=24.0
```

⚠ **自检探测的正确写法**：Mixin 会给注入方法加 `handler$xxx$` 前缀，所以判据必须是
`name.contains("lupai")`，**不能**用 `startsWith("lupai$")` —— 本轮第一次就是因此误报「没挂上」。

**③ `相位来源` 行**：dev 测试世界没有车流车辆 ⇒ 车流桥是空的 ⇒ 显示
`四相位（没有客户端上报）`，这正是「无车流数据」分支的预期输出（缓存空 → 退回四相位）。

**仍未验的**：「车流真的有数据 → 服务端收到上报并采用」这一支。
dev 测试世界里车流桥永远是空的（`桥内有效路口=0`），要验必须在**用户那个有车流的存档**里跑
（`/lupai signal` 应显示 `车流上报（缓存 N 条，TTL 5s）`）。