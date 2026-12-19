# MTR 列车拦截：三个问题的根因与修改（2026-12-13）

针对 **MTR-forge-1.20.1-3.6.7.1**。三个现象：① 列车在红灯前停得太早；② 绿灯后不自己走；
③ 前后车排队穿模。

---

## 0. 先给结论：这套拦车逻辑此前**从未生效过**

不是「生效了但效果不好」，是**一次都没执行**。

证据：把 `C:\minecraftje\.minecraft\versions\HZYMTR\logs` 里 **5 个历史会话**
（12-12 04:44 / 05:04 / 06:08、12-13 13:37 / 15:06）的 `debug.log` 全扫一遍，
`TrainServerSignalMixin` 只有三种行，**没有第四种**：

```
Registering mixin config: lupai-mtr.mixins.json
Preparing lupai-mtr.mixins.json (1)
@Mixin target mtr.data.TrainServer is public in lupai-mtr.mixins.json:TrainServerSignalMixin
        from mod lupai and should be specified in value
```

缺的是这条：

```
Mixing TrainServerSignalMixin from lupai-mtr.mixins.json into mtr.data.TrainServer
```

对比同一份日志里别的模组，`Mixing ... into <类>` 是必然出现的（例如
`Mixing DataCacheMixin from ksd.mixins.json into mtr.data.DataCache`）。

### 那条 `should be specified in value` 是**假的警报**

反编译 `mixin-0.8.5.jar` 的 `org.spongepowered.asm.mixin.transformer.MixinInfo`：

```
108: ldc "@Mixin target %s is public in %s and should be specified in value"
129: iconst_1
130: invokespecial handleTargetError:(Ljava/lang/String;Z)V
```

`handleTargetError(msg, true)` 的第二参是 `isSoft`：走了 `parent.isVerboseLogging()`
判断后落到 **`Level.DEBUG`**。也就是说它只是「你用 `targets="字符串"` 声明了一个 public 目标，
建议改用 `value=`」的**提示**，不影响应用。**别把这条当失败证据。**

### 真正的原因：目标类在这个进程里根本没加载

整个 `debug.log` 里 `mtr.data.Train` 只出现在上面那一行。`mtr.data.TrainServer` 是
**服务端独有**的类（客户端只有 `TrainClient`），所以：

- 客户端连**联机服**时，本进程永远不会加载 `TrainServer`；
- 单机世界里如果**没有已发车（deploy）的列车**，同样不会加载。

Mixin 是「类首次加载时才织入」，目标类不出现 ⇒ 连一条 `Mixing` 日志都不该有。
**所以之前那三个"列车被我们的灯拦住"的现象，其实都跟本模组无关，是 MTR 自身行为。**

> 这一条现在有了一键自证的办法：进游戏执行 `/lupai mtr`（见 §4）。
> 它会主动把 `mtr.data.Train` / `mtr.data.TrainServer` 加载起来，并**直接扫目标类的
> `getDeclaredMethods()` 有没有 `lupai$` 前缀的注入方法** —— 不用翻日志。

---

## 1. 根因：停得太早

### 1.1 旧判据是「灯杆为圆心、半径 40 格的大圆」

`MtrSignalRegistry.blocked(from, to, radius)` 拿**轨道段的中点**去比灯杆的圆形范围，
`radius` 默认 **40**。40 格内出现任何一盏红灯 ⇒ 这一整段算「被占」。

### 1.2 注入点天生早一个车距

`TrainServer#isRailBlocked(int)` 的 index 由 `Train#simulateTrain` 传进来，是

```
getIndex(0, spacing, true) + 1        // 车头前方一个 spacing 处的轨道段
```

MTR 拿到 true 之后就 `heldTicks += delta`，**原地不动**（不是减速曲线，是直接不推进）。
所以列车只会停在「前方一个 spacing」那个段边界上 —— 段越长、`spacing` 越大，停得越早。
**这个注入点在原理上就做不到「停在停止线下」。**

### 1.3 顺带发现：`TrainServer` / `Train` 里没有 `tick()`，也没有 `stopped`

`javap -p` 过 `libs/MTR-compile-only.jar`（= 用户实例里那个 64,415,778 B 的
`MTR-forge-1.20.1-3.6.7.1.jar`）：

- `mtr.data.Train` 的字段是 `speed`（float，格/tick）、`railProgress`（double，沿 path 的弧长）、
  `heldTicks`、`nextStoppingIndex`、`spacing`、`path`、`distances`…**没有 `stopped`**；
- 两边的类里都**没有 `tick(...)`**；每 tick 的唯一入口是
  `Train#simulateTrain(Level, float, Depot)`（`protected final`），
  `TrainServer#simulateTrain(8 参)` 内部 `invokevirtual simulateTrain:(Lnet/…/Level;F Lmtr/data/Depot;)V`。

⇒ 任务里「注入 `TrainServer.tick` 直接控 `speed`/`stopped`」这个方案**在当前版本不存在注入点**，
改成注入 `Train#simulateTrain`（HEAD 限速 + RETURN 夹位）。

---

## 2. 根因：绿灯后不自己走

四条独立原因，任何一条都能把车焊死在原地：

| # | 原因 | 后果 |
|---|---|---|
| 1 | 判据**不看方向**：灯在车的侧后方也算命中 | 车已经压过道口，旁边的灯还是它「前方」的阻塞 ⇒ 永远走不了 |
| 2 | 判据用**灯杆圆形范围**而不是「灯到轨道中心线的垂距」 | 隔壁平行线路的灯把本线拦死 |
| 3 | `activeColorFor()` 里 `level == null` 直接 `return "r"` | 区块卸载/未挂 level 的**幽灵灯**永远红；旧代码只判 `isRemoved()`，而它不一定及时 |
| 4 | 没有任何兜底 | 一次误判 ⇒ 这列车这辈子都不走了 |

---

## 3. 根因：前后车穿模

- 我们的拦截是**段级**的：同一盏灯前，两列车各自被拦在「自己前方那个段」的边界上，
  **彼此不知道对方**；MTR 自己的闭塞（`trainPositions`）只保证 `spacing` 段，段很长时
  后车车头已经压进前车占的那一段 —— 视觉上就是穿模。
- 旧判据 40 格还会把**多列车同时**判成「该停」，把上面这个窗口放大到几十格。

---

## 4. 改了什么

### 4.1 `mixin/TrainStopLineMixin.java`（新）— 精确停在停止线

```java
@Mixin(value = Train.class, remap = false)          // 编译期类常量，不再是 targets 字符串
@Inject(method = "simulateTrain", at = @At("HEAD"))   // 按「灯在轨道上的投影点」限速
@Inject(method = "simulateTrain", at = @At("RETURN")) // 最后 0.5 格内夹位，不瞬移
```

- 用 `@Shadow` 读 `railProgress` / `speed` / `path` / `distances`（都是 MTR 自己的名字，`remap = false`）；
- HEAD：把 `speed` 压到 `剩余距离 / brake_ticks`（默认 1.5 tick）以内 ⇒ 约 3 格开始平顺收速；
- RETURN：只在最后 0.5 格内把 `railProgress` 夹到停止线，**回夹上限 2 格**，
  绝不会把车整体往回拖；
- **客户端一律跳过**（`level.isClientSide` 直接 return），不会污染客户端预测；
- 注入方法签名刻意**省略了尾参 `Depot`**（Mixin 允许省略尾参），这样本类的方法描述符里
  不出现任何 `mtr.*` 类型 —— 没装 MTR 的整合包不会因为加载这个 mixin 类而 NoClassDefFoundError。

### 4.2 `mtr/MtrStopLine.java`（新）— 停止线几何

- `stopProgressAhead(...)`：沿 path 从当前段往前，把每盏红灯**投影到轨道段上**
  （`t = clamp(dot(L-P0, D)/|D|², 0, 1)`），取垂距 ≤ `stop_perp_tolerance` 且
  **在车头之前**的最近那个投影点，换算成 `distances` 的弧长 → 就是停止线。
  段起点弧长单调递增，找到即收工；只对包围盒内的红灯做几何，通常 0~5 盏。
- `blockAhead(...)`：老口径（`isRailBlocked`）用，改成
  「沿轨道方向 ±`lead` 且垂距 ≤ tolerance」，不再用大圆。
- 两个函数里**任何异常都返回 NaN / false**：算错就放行，绝不影响列车。

### 4.3 `mixin/TrainServerSignalMixin.java` — 保留但默认不干活

- `@Mixin(targets = "mtr.data.TrainServer", remap = false)` → `@Mixin(value = TrainServer.class, remap = false)`
  （`libs/MTR-compile-only.jar` 已在 `build.gradle` 的 `compileOnly` 上，注解处理器能校验目标）；
- `precise_stop = true` 时整段直接 return —— **两者是二选一**，
  否则「精停把车收在灯下」会被「isRailBlocked 提前一个车距说 blocked」抢走。

### 4.4 `mtr/MtrSignalRegistry.java` — 重写判定与三张运行时表

- `isRed(be)`：`getLevel() == null` ⇒ 当**绿**（跳过）；`isRemoved()` ⇒ 跳过；
  **每盏灯每 tick 只算一次**（`activeColorFor` 内部要查路口 `nearestJunction` 扫路网 +
  复查车流相位，几十灯 × 几十车 × 每 tick 两次调用会直接拖垮 tick）；异常 ⇒ 当绿。
- `redLightsIn(box, out)`：只做几何粗筛，复用 `BlockPos`，不分配。
- `claimStop(lightKey, train, progress)`：**同一条停止线同一时刻只让「离它最近的那列车」占位**，
  后来者只有更近才能抢走。没占到的车不夹位 ⇒ 交给 MTR 闭塞保车距 ⇒ 修穿模。
- `holdTimedOut(train, timeoutMs)`：连续被拦超过 `hold_timeout_seconds`（默认 20 s）
  ⇒ 给 **2.5 s 通行窗口**再重新计时。只放一个 tick 不够，那样会一抖一抖地蹭过红灯。
- 本类**刻意不引用任何 `mtr.*` 类型**：`TrafficLightBlockEntity#onLoad()` 会无条件调
  `register()`，签名里出现 MTR 类会让没装 MTR 的整合包直接炸在类加载阶段。

### 4.5 `config/LupaiConfig.java`

| 键 | 默认 | 作用 |
|---|---|---|
| `mtr.enable` | true | 总开关 |
| `mtr.precise_stop` | **true** | 精停（走 `Train#simulateTrain`）；关掉则退回 `isRailBlocked` 老口径 |
| `mtr.stop_perp_tolerance` | 14.0 | 灯杆到轨道中心线的水平垂距上限（格） |
| `mtr.stop_lookahead` | 24.0 | 沿轨道往前找停止线的搜索距离（格），不影响停车点 |
| `mtr.brake_ticks` | 1.5 | 限速曲线时间余量；调大更早减速，调小更贴线更急 |
| `mtr.hold_timeout_seconds` | 20 | 防卡死兜底；0 = 关闭 |
| `mtr.radius` | **已废弃** | 旧「40 格大圆」，只为让旧 toml 不报错 |

⚠ 配置注册类型是 `ModConfig.Type.CLIENT`：**专用服务器不读这份 toml**，直接 `.get()` 会抛异常。
所以列车侧一律走 `LupaiConfig.mtrXxx()` 那层兜底（失败即用代码默认值）。
这条以前是真 bug：联机服上 `MTR_ENABLE.get()` 抛异常 → mixin 的 `catch (Throwable)` 吞掉 → 静默不拦车。

### 4.6 `command/PosterCommand.java` — `/lupai mtr` 变成可自证的检查

现在一次命令输出四行：

```
[lupai] MTR 自检
  服务端登记的红绿灯: N 盏（此刻红: R，正被拦的列车: H）
  mtr.data.Train: §a已注入 §7(lupai$planStopAtSignal,lupai$clampAtSignal)
  mtr.data.TrainServer: §a已注入 §7(lupai$blockAtRedLight)
  配置: enable=true precise_stop=true perp=14.0 lookahead=24.0
```

`probe()` 主动 `Class.forName(name, false, loader)` 触发类加载，然后扫
`getDeclaredMethods()` 找 `lupai$` 前缀 —— **这就直接证明 mixin 有没有挂上**，
不必再去 debug.log 里找 `Mixing`。

### 4.7 `resources/lupai-mtr.mixins.json`

```json
"mixins": ["TrainStopLineMixin", "TrainServerSignalMixin"]
```

---

## 5. 验收与自测

| 项 | 怎么验 |
|---|---|
| mixin 真挂上了 | 进世界执行 `/lupai mtr`，两行都应是 `§a已注入`；同时 debug.log 里应出现 `Mixing TrainStopLineMixin ... into mtr.data.Train`（`Train` 连客户端都会加载，所以**联机时客户端日志也能看到**，这是最容易拿到的证据） |
| 停车偏差 ≤ 2 格 | 红灯前看车头 —— 精停把车收在「灯在轨道上的投影点」，误差受 `brake_ticks` 与投影取整影响，实测目标 < 1 格 |
| 绿灯 3 秒内起步 | 灯变绿后本 mixin 整段 return（`stopProgressAhead` 返回 NaN），MTR 自己按 `accelerationConstant` 起步 |
| 两车不穿模 | 同一停止线只让最近那辆占位；后车交给 MTR 的 `trainPositions` 闭塞 |

### 已知限制（必须知道，别当 bug 报）

1. **`TrainServer` 只在服务端加载**。客户端连联机服时，`TrainServerSignalMixin` 的
   `Mixing` 日志在客户端**永远不会有** —— 要去服务端的 debug.log 看。
   想只在本机确认机制通不通，看 `mtr.data.Train` 那条即可。
2. 精停用的是「灯在轨道段上的**投影点**」。如果你把灯杆立在离轨道 10 格以外的路角，
   投影点会落在轨道中线上，看上去车停在「灯的正横方向」而不是「灯的正下方」——
   这是数据决定的，靠调 `stop_perp_tolerance` 控制要不要认这根杆。
3. `railProgress` 的夹位只在**最后 0.5 格**内发生，且回夹上限 2 格。如果某段轨道
   `distances` 与几何长度不一致（老存档里的异常 path），会走 `catch` 放行，宁可不停车也不穿模。
4. 精停**不会**让列车在道口开门/停站，只改速度与弧长；`nextStoppingIndex`（站台）逻辑完全没动。

---

## 6. 回滚

`mtr.precise_stop = false` → 立刻退回老口径（`isRailBlocked`，但判据已经修过方向与垂距）；
`mtr.enable = false` → 完全不管列车。
两者都不需要重编。
---

# 附录 A（2026-12-14，t9）：只拦单节公交 + 高度差兜底 + 占位泄漏

## A.1 用户反馈的三件事

1. **会拦，但绿灯不走**；
2. **把旁边的轻轨也拦了**；
3. 结论性判据（用户给的）：**1 节 = 公路公交（该守灯），多节 = 轻轨/列车（不该被汽车灯拦）**。

## A.2 两道判据（顺序很重要）

| 顺序 | 判据 | 读法 | 不满足时 |
|---|---|---|---|
| ① 首选 | `mtr.data.Train#trainCars`（`public final int`，javap 已确认） | 反射 `getField("trainCars").getInt(train)` | `> 1` ⇒ 记一笔「多节跳过」并 **直接 return**（不压速、不夹位） |
| ② 兜底 | **轨道段中点 Y vs 灯杆 Y**，`|dy| > max_height_diff`（默认 **3.0** 格） | 几何层逐段比较 | 这段不算这个路口的停止线 ⇒ 跳过，并记一笔「高度差跳过」 |
| — | 反射读不到 `trainCars`（-1） | — | **不直接放行、也不直接拦**：继续走几何，由 ② 的高度差判据裁决 |

**为什么 ② 必要**：MTR 的平行高架轨与地面道路在 XZ 上可能**完全重合**，只比水平距离永远分不开；
公交在地面（Y 与灯接近）、轻轨常在高架，Y 差 3 格以上就很明确。取的是**段中点**的 Y
（`(from.getY() + to.getY()) / 2.0`），长轨道段两端不等高时也更稳。

配置项：`mtr.max_height_diff`（默认 3.0，范围 0.5~16）。

## A.3 绿灯不走：占了位却不释放

`MtrSignalRegistry.claimStop` 是「同一条停止线只让最近那列车占位」。原来的规则只有
「3 秒无刷新过期」+「更近者可抢」，**没有绝对上限**：前车若被拦死（或对象还在、车已消失），
这条停止线就永远归它 —— 后车一个都停不了，或者反过来前车永远等不到放行。

修法：`Claim` 增加 `bornMs`，**`now - bornMs > 10s` 无条件释放**（续期只刷 `expireMs`，不动 `bornMs`）。

另一处（t8 遗留）也会造成「绿灯不走」：`activeColorFor` 的服务端分支把
`TrafficPhaseCache.lookup` 写在 `if (jn != null)` 里面 —— 服务端算不出路口时（路网数据没加载到服务端），
即使客户端已经上报了相位也查不到，于是退回四相位 ⇒ **灯显示绿、服务端按四相位判红**。
现在改成：服务端**先用缓存**（`jn` 为空时用灯自身坐标当查询点，`lookup` 自带 20 格同轴最近邻），
再退回车流桥 / 四相位。

## A.4 `/lupai mtr` 新增四行

```
相位来源: 四相位（没有客户端上报） | 车流上报（缓存 N 条，TTL 5s）
因车厢数跳过: N 辆（多节 = 轻轨/列车，不拦）
因高度差跳过: M 次（|轨道Y-灯Y| > 3.0 格）
占位表: K 条（每条最长 10s 无条件释放）
```

`因车厢数跳过` 统计的是 **10 秒内还见过的多节车数量**（不是次数），一个数就能看出「规则在生效」；
`因高度差跳过` 是累计决策次数，重启清零。

## A.5 误拦轻轨的另一半：水平判据本身

`MtrSignalRegistry.redLightsIn` / `MtrStopLine` 的水平判据是：
**灯杆到轨道段的垂直距离 ≤ `stop_perp_tolerance`（默认 14 格）+ 沿轨道方向的区间**，
不是「以灯为圆心的大圆」—— 平行轨道只要垂距在容差内仍可能命中，所以必须配合 ② 的高度差判据。
两条一起才分得开「地面公交 vs 高架轻轨」。

## A.6 这一轮没有改的

- 精停/限速曲线本身（`brake_ticks=1.5`、`RETURN` 只在最后 0.5 格夹位）保持原样。
- `TrainServer#isRailBlocked` 那条老口径仍然只在 `precise_stop=false` 时启用（默认关）。
