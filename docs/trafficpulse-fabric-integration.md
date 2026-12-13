# 黑山车流（TrafficPulse Heishan）Fabric 集成（1.20.1 + 1.21.1）

> 状态：**两格都已实现、构建通过、dev 实机验证 mixin 应用**（1.20.1-Fabric 由 t1 交付，1.21.1-Fabric 由 t2 交付）。
> 目标：玩家**装官方车流 jar 即可**，本模组**不改第三方 jar**、不打包第三方 jar。
> 1.21.1 的具体差异与验证记录见 **§8**；两版车流 jar 的类结构**逐字相同**，所以主体实现共用。

---

## 0. 先更正一处事实错误：黑山车流**不只有 1.20.1-Forge**

旧文档（`port-matrix.md` §1.1/§4.6/§5.3、`arch-plan.md` §5.3/§7-R2/§9、`fabric-platform-notes.md` §2、
`release-audit.md` 的「黑山车流」行）反复写「第三方（黑山车流）只有 forge 1.20.1」
「车流仅 1.20.1-Forge」「1.20.1-Fabric 也没有」。**这条是错的。**

官方实际发布（本机 `libs/` 三份，均已核对 SHA256）：

| 文件 | 大小 | SHA256（前 16 位） | 说明 |
| --- | --- | --- | --- |
| `trafficpulse-heishan-fabric-0.8.1-1.20.1.jar` | 4,337,773 B | `ca79ca936fa3fec6` | **Fabric 1.20.1**（t1 已接，§1–§7） |
| `trafficpulse-heishan-fabric-0.8.1-1.21.1.jar` | 4,337,700 B | `b8fd9075c398e9ba` | **Fabric 1.21.1**（t2 已接，§8） |
| `trafficpulse-heishan-forge-0.8.0-1.20.1.jar` | 4,334,865 B | `5079828345688205` | Forge 1.20.1（**版本号落后一格：0.8.0**） |

所以正确的说法是：**Fabric 侧 0.8.1 比 Forge 侧的 0.8.0 还新一格**，两条线都在维护。
下游要改的文档：

- `docs/port-matrix.md`：§1.1 第 59 行「只有 1.20.1-Forge 这一格带第三方桥接」、第 79 行、第 113 行、
  第 137 行（`LupaiBridge` 只在 1201-forge 编）、第 223 行、**第 296 行依赖表**
- `docs/arch-plan.md`：第 469 行（能力矩阵「黑山车流相位桥」那一列 **1.20.1-Fabric 与 1.21.1-Fabric
  两列都**应从 ❌ 改 ✅）、第 490 行 R2、**第 517 行「发布页必写：黑山车流仅 1.20.1-Forge」**
- `docs/fabric-platform-notes.md`：第 224 行（「第三方 jar 只有 forge 1.20.1」）
- `docs/release-audit.md`：第 157 行（「只有 forge 1.20.1 有」判为 ✅ 一致 —— 该结论本身要改）
- `docs/port1211-notes.md`：第 118 行（「上游只有 forge 1.20.1」）
- `release/RELEASE.md` / `release/DEPLOY-1.20.1-Forge.md`：发布页必写内容里的同一句
- 另：`hrsign-1211-fabric/src/main/resources/fabric.mod.json` 的 description 里
  「the third-party traffic mod integration are disabled on this version」**已由 t2 改掉**（§8.2）

---

## 1. 结论先行：三处 hook，其中任务书里的「渲染时序」**不需要做**

任务书第 3 条要求「用 LevelRenderer mixin 挂 `TrafficClient.beginWorldFrame` /
`drawAfterWorldComposite`」。**实测 0.8.1-Fabric 自己已经接好了整条渲染时序**，再挂一次会重复提交同一帧。

证据（`javap -p -c heishan.traffic.FabricTraffic`，即它的 `ClientModInitializer`）：

```
onInitializeClient()
  TrafficWire.client()
  new TrafficClient().initialize()
  ClientTickEvents.END_CLIENT_TICK  -> TrafficClient.tick(mc, k1, k2)
  HudRenderCallback.EVENT           -> TrafficClient.drawMapHud(guiGraphics)
  WorldRenderEvents.START           -> TrafficClient.beginFrame(projectionMatrix, FabricFrame.viewMatrix(ctx))
  WorldRenderEvents.AFTER_ENTITIES  -> TrafficClient.drawWorldVehicles(new VehicleRenderContext(...), ctx.camera())
  ResourceManagerHelper.registerReloadListener(...)
```

它自带的 mixin 配置 `heishan_traffic.mixins.json`（`required: true`，`plugin: LodMixinPlugin`）里有
`WorldCompositeMixin`，注入体就是一句 `TrafficClient.drawAfterWorldComposite()`；
`FabricFrame.viewMatrix(ctx)` 负责从 fabric 的 `WorldRenderContext.matrixStack()` 取视图矩阵
（`WorldRenderContext.matrixStack().last().pose()`）。也就是说
**`beginFrame` / `drawWorldVehicles` / `drawAfterWorldComposite` 三条路径全部由车流自己按 fabric-api 事件驱动**。

`TrafficClient.beginWorldFrame(Matrix4f, Matrix4f)` / `drawAfterWorldComposite()` 这两个 public static
在 0.8.1 里是**给外部 mod（DH/Voxy/Iris 兼容层）用的入口**，不是「必需由宿主驱动」的缺口。
本模组**一行渲染时序代码都没加**，这是有意的：多挂一次会把同一批车在 `AFTER_ENTITIES` 与
`renderLevel TAIL` 各画一遍（重影），并且 `beginFrame` 会把 `worldMatrix` 覆盖成非车流期望的值。

任务书第 4 条（`trafficRange` ×4）仍然要做，见 §3.2。

---

## 2. 0.8.1-Fabric 与 0.8.0-Forge 的**接口不同构**（最容易踩错的地方）

任务书说「与 Forge 版同构」，包名/类名层面成立（`heishan.traffic.*`），但**车辆循环的入口签名变了**，
所以 Forge 侧那份 ASM patch 不能照搬。逐字对比如下（`javap -p`）：

| | Forge 0.8.0 | Fabric 0.8.1 |
| --- | --- | --- |
| 车辆遍历入口 | `TrafficNetwork.vehicles(Point center, double r1, double r2, Vehicles cb)` | **`TrafficNetwork.visit(Point center, double radius, Visitor v)`** |
| 回调接口 | `TrafficNetwork$Vehicles.car(double x, double y, double z, double fx, double fz, double slope, double dist, float strength, TrafficVehicle v, boolean warm)` | **`TrafficNetwork$Visitor.car(TrafficSimulation$Car car, double distance)`** |
| 坐标来源 | 回调参数里直接给 | 自己读 **`Car.render`（`TrafficPath$Pose{x,y,z,fx,fz,slope}`）** |
| 视距 | 由两个 `double` 参数控制 | 内部按 `settings.startChunks*16` / `renderDistance*16` 定；远景剪影走 `trafficRange(double)` |
| 包私有面 | `TrafficNetwork` / `Vehicles` / `Point` / `TrafficVehicle` | 同样全包私有，且新增 `TrafficSimulation$Car`、`TrafficPath$Pose` 也是包私有 |

`TrafficNetwork.visit` 的字节码（0.8.1，逐行核对过）：

```
for (Car car : this.simulation.cars) {
    Pose p = car.render;
    dx = p.x - center.x;  dz = p.z - center.z;  d2 = dx*dx + dz*dz;
    if (d2 <= radius*radius && car.strength > 0.005f)  v.car(car, sqrt(d2));
}
```

`WorldVehicleRenderer.draw(...)` 里那一处调用（偏移 184–202）：

```
aload_2 / aload_3 / dload 9 / aload_0 ... invokedynamic #2:car  ->  TrafficNetwork$Visitor
invokevirtual heishan/traffic/TrafficNetwork.visit:(Lheishan/traffic/TrafficNetwork$Point;DLheishan/traffic/TrafficNetwork$Visitor;)V
```

⇒ **Forge 版那一句「把 `network.vehicles(...)` 的 INVOKEINTERFACE 换成 INVOKESTATIC」在 0.8.1 上无处可换**：
`Visitor.car` 的第二个参数只有一个 `distance`，没有任何坐标参数可以改。这也是本模组 Fabric 侧
改用「临时改写 `Car.render`」的**唯一原因**，不是为了耍花样。

---

## 3. 实现：3 个 mixin + 1 个 plugin + 1 份独立配置

新增文件全部在 `hrsign-1201-fabric/`：

| 文件 | 作用 |
| --- | --- |
| `src/main/java/com/hzy/lupai/client/traffic/LupaiStopSignals.java` | 灯杆快照 + 「该不该停/压回几格」判定（纯数据，零反射） |
| `src/main/java/com/hzy/lupai/mixin/HeishanVehicleStopMixin.java` | `@Redirect` 车辆遍历调用：压回 `Car.render` → 原样调用 → 恢复 |
| `src/main/java/com/hzy/lupai/mixin/HeishanTrafficRangeMixin.java` | `@Inject` at RETURN：`TrafficClient.trafficRange` 返回值 ×4（上限 1024 格） |
| `src/main/java/com/hzy/lupai/mixin/HeishanMixinPlugin.java` | `IMixinConfigPlugin` 守门：车流不在 classpath ⇒ 整份配置一条都不应用 |
| `src/main/resources/lupai-heishan.mixins.json` | 独立配置：`required:false` + `plugin` + `defaultRequire:0` |
| `src/main/resources/fabric.mod.json` | `mixins` 里追加该配置；`suggests.heishan_traffic >= 0.8.1`（**用 suggests 不用 recommends**，见 §5.4 噪音那段） |
| `src/main/java/com/hzy/lupai/client/FabricClientHooks.java` | 客户端 tick 里 `LupaiStopSignals.refresh()`（一行） |
| `build.gradle` | `compileOnly files('libs/trafficpulse-heishan-fabric-0.8.1-1.20.1.jar')`（不进产物） |

### 3.1 红灯拦车（`HeishanVehicleStopMixin`）

挂在 `WorldVehicleRenderer.draw` 里那次 `TrafficNetwork.visit` 调用上：

```java
@Mixin(targets = "heishan.traffic.WorldVehicleRenderer", remap = false)
...
@Redirect(method = "draw",
          at = @At(value = "INVOKE",
                   target = "Lheishan/traffic/TrafficNetwork;visit"
                          + "(Lheishan/traffic/TrafficNetwork$Point;D"
                          + "Lheishan/traffic/TrafficNetwork$Visitor;)V"),
          remap = false, require = 0)
private void lupai$visitWithStop(@Coerce Object network, @Coerce Object center,
                                 double radius, @Coerce Object visitor) { ... }
```

执行流程（`try/finally`，异常也恢复）：

1. `LupaiStopSignals.stopBack(x, z, fx, fz)` 逐车算出「沿车头方向该往后压几格」（0 = 不停）；
2. 该停的车：记录原 `render.x/z`，写成 `x - fx*back`、`z - fz*back`；
3. 反射回调 `network.visit(center, radius, visitor)`（visitor 原样透传，**不做动态代理**）；
4. `finally` 把记下的 `render.x/z` 原样写回。

为什么**不改仿真状态**：`Car.position / speed / brake / frontGap` 是 tick 里算好的、被
`NearTraffic`（近距车流）、碰撞、`VehicleOccupants`（驾驶员/乘客）共用；改它们等于改游戏逻辑。
`render` 只是这一帧的采样姿态，下一 tick 由 `TrafficPath.sample` 重算，**改它只影响这一趟绘制** ——
语义与 Forge 版「改回调参数」严格等价。

为什么**全反射 + `@Coerce`**：`TrafficNetwork` / `TrafficNetwork$Point` / `TrafficNetwork$Visitor` /
`TrafficSimulation` / `TrafficSimulation$Car` / `TrafficPath$Pose` **全部包私有**（`javap` 输出里连
`public` 都没有），跨包编译期引不到，`@Shadow` 也要求类型精确匹配。所以：
- `@Coerce` 让 handler 参数写成 `Object`（Mixin 生成 `CHECKCAST`）；
- 字段/方法句柄**懒加载一次后缓存**（`simulation` → `cars` → `render` → `x/z/fx/fz`，外加 `visit` 方法），
  逐车循环里只剩 `Field.getDouble`；
- `visit` 的参数类型拿不到 class 字面量，按「名字 + 3 个参数」在 `getDeclaredMethods()` 里找。
- 任何一步失败 ⇒ 打一条 warn 并**永久停用**（`lupai$ok=false`），车流照常画，绝不因这里抛异常而消失。

**停机线口径**（`LupaiStopSignals.stopBack`，与 Forge 版 `LupaiStopFilter.adjust` 逐条对齐）：
- 只看同轴的灯（车在南北向车道 ⇒ 只管 `facing 0/2` 的灯），东西向绿灯时南北车不会被东边的红杆拦住；
- `ahead = -(dx*fx + dz*fz)`：`<=0` 已过线放行、`>4` 还没到停止线不管；只有 `0 < ahead <= 4` 才压回；
- 多灯命中取最近的一盏；
- 水平距离 64 格内才算（`SEARCH_RADIUS`）。

### 3.2 视距 ×4（`HeishanTrafficRangeMixin`）

```java
@Mixin(targets = "heishan.traffic.TrafficClient", remap = false)
@Inject(method = "trafficRange", at = @At("RETURN"), cancellable = true, remap = false, require = 0)
```

`trafficRange(double)` 的真实字节码是个 3 分支的 `lookupswitch`：
`DH` → `DhBackend.range(d)`、`VOXY` → `VoxyBackend.range(d, drawDepth)`、默认 → 原值直接返回。
所以**放大必须放在 RETURN**（改参数等于改「取整逻辑」，改分支等于只放大某一种后端）。
返回值 ×4、硬上限 1024 格：再往外一辆车不到 2 像素，纯属把 CPU 花在看不见的地方。

### 3.3 相位桥（`JunctionSignalMixin`，复用共享源）

`hrsign-common/src/1201/java/com/hzy/lupai/mixin/JunctionSignalMixin.java` 本来就在 1201 桶里
（Forge 侧一直在用），Fabric 侧**只是此前没在配置里声明**。本次把它加进 `lupai-heishan.mixins.json`
（与停车 mixin 同一份配置、同一个 plugin），于是：

```
车流 TrafficLanes$Junction.signal(tick, axis) RETURN
   → 反射导出 phases / offset / phaseEnds[] / 各轴方向
   → TrafficPulseSignals.put(...)
   → TrafficLightBlockEntity.activeColorFor(kind) 里 TrafficPulseSignals.resolve(...) 命中
   → 灯杆颜色跟随车流放行相位
```

`heishan.traffic.TrafficLanes$Junction` 是**进世界后**才加载的类，而它挂的是 `@Pseudo`。
按本项目在 Forge 侧踩过的坑（`AGENTS.md`：「@Pseudo + 目标类晚加载 ⇒ 永久跳过」），
这条**必须在实机里确认**（见 §5 验证清单第 3 项）。若实测不生效，替代方案已在 §6 列出。

### 3.4 可选依赖：车流没装时**完全安静**

三层保险，缺一层都会留下噪音或崩溃风险：

1. **独立配置** `lupai-heishan.mixins.json`，`"required": false`
   —— 车流不在时不会被当成「必需配置」抛错；
2. **`IMixinConfigPlugin`（`HeishanMixinPlugin`）**：`shouldApplyMixin` 先判
   `Class.forName("heishan.traffic.TrafficClient", false, loader)` 能否解析，不能就返回 `false`
   —— Mixin 连解析都不做，debug.log 里不会刷 `Mixin target ... was not found`；
3. **`"injectors": {"defaultRequire": 0}` + 每个注入 `require = 0`**
   —— 万一车流以后改了签名（0.8.2 之类），注入失败只是**少一个功能**，不是启动崩溃。

另外 `HeishanMixinPlugin.present()` 是 `static` 且带缓存，`LupaiStopSignals.heishanPresent()`
可直接复用同一份结论。

### 3.5 构建：不打包第三方 jar

```gradle
if (file('libs/trafficpulse-heishan-fabric-0.8.1-1.20.1.jar').exists()) {
    compileOnly files('libs/trafficpulse-heishan-fabric-0.8.1-1.20.1.jar')
}
```

- **`compileOnly`**：只是 classpath，产物 jar 里**没有任何 `heishan/**` 条目**（已逐条核对，见 §5）；
- 代码对车流**零编译期引用**（三个 mixin 全走 `targets` 字符串 + 反射），所以这个依赖其实是「显式声明意图」，
  不给也能编译 —— 这正是「玩家装官方车流即可」的机制保证；
- 绝不用 `implementation/api`，那是二次分发第三方 jar；
- 产物只多出：`lupai-heishan.mixins.json`、`HeishanVehicleStopMixin`、`HeishanTrafficRangeMixin`、
  `HeishanMixinPlugin`、`JunctionSignalMixin`、`LupaiStopSignals`（`fabric.mod.json` 多一条 `mixins` 与 `suggests`）。

**⚠ dev 实机联调不要走 `modImplementation`**：车流 jar 是 **loom 1.17.21** 构建的，本工程 loom 1.13.6
在<u>配置阶段</u>直接拒绝：

```
Mod was built with a newer version of Loom (1.17.21), you are using Loom (1.13.6)
```

**但也不需要手工 remap** —— 把**官方原 jar 直接丢进 `run/mods`** 即可：
Fabric Loader 在 dev 环境会用 loom 传过去的 `-Dfabric.remapClasspathFile` 自己做
intermediary → named remap，产物缓存到 `run/.fabric/processedMods/`。实测这样能正常进世界。
（第 1 版实现曾为此手写过 tiny-remapper 脚本，结论是**完全多余**，已删除；
 顺便记一个坑：手工 remap 时 classpath 必须给 **intermediary 版 MC jar**，
 给 named 版会出现「类名转了、方法名还是 `method_12829`」→ `NoSuchMethodError`。）

---

## 4. 一个坑：`LampRendererGuardMixin` 在 Fabric 侧**不能直接注册**

`hrsign-common/src/1201/java/.../mixin/LampRendererGuardMixin.java` 是 Forge 侧的护栏
（挡 NVIDIA 驱动 `glTexImage2D` 越界）。它的目标方法描述符写的是
`...Lcom/mojang/blaze3d/pipeline/RenderTarget;...`，而 **Fabric 生产环境里这个类是 intermediary 名
`class_276`**，所以在 Fabric 侧注册它会「注入点找不到」；`required:false` 时是静默失效，
如果哪份配置把它标成 `require=1` 就是启动崩溃。

现状：它**和 `TrainServerSignalMixin` 一起躺在 1201-fabric 产物里，但两份 mixins.json 都没声明**
⇒ 运行期不会应用，行为与旧版本一致。**别顺手把它加进 `lupai-heishan.mixins.json`**
（它不是车流功能，且签名在 Fabric 下对不上）。构建日志里那条
`Cannot remap draw because it does not exists in any of the targets [heishan/traffic/LampRenderer]`
就是 loom 在 remap 阶段扫到这个类时的提示，**属已知噪音、不影响产物**。

---

## 5. 验证

（命令一律：`$env:GRADLE_USER_HOME='<voxy 工程>/.gradle-home'`、`$env:JAVA_HOME='C:\Program Files\Java\jdk-21'`）

### 5.1 构建

```
cd hrsign-1201-fabric
.\gradlew.bat build --offline --console=plain
```

结果：**BUILD SUCCESSFUL**（10 actionable tasks）。产物
`build/libs/HRoadSIGN-0.1.0+mc1.20.1-fabric.jar`（4,099,181 B）。

### 5.2 产物核对（`javap -v` / 解包逐条看）

| 判据 | 结果 |
| --- | --- |
| jar 内含 `lupai-heishan.mixins.json` | ✅ |
| jar 内含 `HeishanVehicleStopMixin` / `HeishanTrafficRangeMixin` / `HeishanMixinPlugin` / `JunctionSignalMixin` / `LupaiStopSignals` | ✅ |
| `fabric.mod.json.mixins` = `["lupai.mixins.json","lupai-heishan.mixins.json"]` | ✅ |
| `@Mixin(targets="heishan/traffic/WorldVehicleRenderer", remap=false)` 未被 loom 改写 | ✅ 常量池仍是 `heishan/traffic/...` |
| `@Redirect(target="...visit(Lheishan/traffic/TrafficNetwork$Point;DLheishan/traffic/TrafficNetwork$Visitor;)V")` 未被改写 | ✅ |
| `@Mixin(targets="heishan/traffic/TrafficClient")` + `method="trafficRange(D)D"` | ✅ |
| jar 内**不含** `heishan/**`（第三方类一个都没打进去） | ✅ |
| 车流 jar 未被修改（SHA256 与下载时一致 `ca79ca93…`） | ✅ |

### 5.3 实机

| 场景 | 期望 | 结果 |
| --- | --- | --- |
| **不装车流** 启动 | 无报错、无 `Mixin target ... not found`、日志无 `[lupai] 车流…` 字样 | 见 §5.4 |
| 装车流 0.8.1 + 本模组 | 进世界后日志出现 `[lupai] 车流红灯拦车已挂上`；放红绿灯 + 车流路网后，红灯方向的车停在停止线前 | 见 §5.4 |
| 相位跟随 | 灯杆颜色跟随车流放行相位（`TrafficPulseSignals` 有数据写入） | 见 §5.4 |
| 视距 | 日志 `[lupai] 车流视距已放大：N → M 格`（M ≈ 4N，≤1024） | 见 §5.4 |

### 5.4 实机记录（dev 客户端 `runClient`，2026-12-12 实测）

dev 客户端准备：`run/mods` 放**官方原 jar**（Loader 自己 remap，见 §3.5）；
`assets` 需要先联网跑一次 `gradlew downloadAssets`（离线时 `caches/fabric-loom/assets/objects` 不全）。

**A. 不装车流（`run/mods` 空）**

| 项 | 结果 |
| --- | --- |
| 启动 / 进世界（FlatTest） | ✅ 正常（`[lupai] LOD: 索引=3 …` 持续输出） |
| `debug.log` 里 `Selecting config lupai-heishan.mixins.json` / `Preparing ... (3)` | ✅ 有，说明配置被载入（3 条各自被 plugin 拦下） |
| `Mixing … into heishan` / `Mixin target ... was not found` / 任何 `heishan` 字样 | ✅ **零**（`HeishanMixinPlugin` 用资源探测直接跳过整份配置） |
| 「建议安装 heishan_traffic」之类启动警告 | ✅ **零**（`suggests` 不产生警告） |
| `lupai` 自己的渲染（LOD / 灯箱 / 路牌） | ✅ 与改动前一致 |

> 一处**已修**的噪音：第 1 版把车流写进 `fabric.mod.json` 的 `recommends`，
> FabricLoader 于是每次启动都打印「模组 'HRoadSIGN' 建议安装 heishan_traffic 的 0.8.1 及以上版本，但没有安装它！」
> 并归入启动警告。改成 `suggests` 后这条消失 —— 可选依赖就该**完全安静**。

**B. 装官方车流 0.8.1（`run/mods/trafficpulse-heishan-0.8.1.jar`）**

`debug.log` 里两条注入记录（这是「mixin 真的挂上了」的硬证据）：

```
Mixing HeishanTrafficRangeMixin from lupai-heishan.mixins.json into heishan.traffic.TrafficClient
Mixing HeishanVehicleStopMixin from lupai-heishan.mixins.json into heishan.traffic.WorldVehicleRenderer
```

| 项 | 结果 |
| --- | --- |
| 两条 mixin apply（含 `@Redirect` + `@Coerce` 的参数校验） | ✅ 见上面两行；无 `InvalidInjectionException` / `loaded too early` |
| 进入世界 + 渲染 | ✅ `[lupai] LOD: 索引=3 …` 持续输出，相机在动 |
| 灯杆快照 | ✅ `[lupai] 灯杆快照已建立：1 盏（供车流红灯拦车）`（FlatTest 里有 1 盏灯） |
| 车流自身报错 | ❌ 无（只有它的 `LodMixinPlugin` 探测 DH/Voxy 的 `ClassNotFoundException` 警告，属它的正常噪音） |
| **红灯拦车实景（车停在停止线）** | ⚠ **未能在 dev 里复现** —— 见下 |

关于最后一项：`WorldVehicleRenderer.draw` → `TrafficNetwork.visit` 这条链**只有车流加载了路网**才会跑
（`TrafficClient.canDraw()` 为假时 `drawWorldVehicles` 直接 return），而 FlatTest 存档里没有车流路网
（车流的路网要它自己的编辑器铺，或从别的世界带过来）。所以：
- 「mixin 挂上」已证明（上面两行 `Mixing`）；
- 「拦车判定真的生效」需要在**有车流路网**的世界复核，步骤见下面的玩家侧复现。

**踩到并已修的坑（留给后续 / 1.21.1）**：`HeishanMixinPlugin` 第 1 版用
`Class.forName("heishan.traffic.TrafficClient")` 判「车流在不在」，结果把目标类提前加载了，Mixin 报

```
Critical problem: lupai-heishan.mixins.json:HeishanTrafficRangeMixin from mod lupai
target heishan.traffic.TrafficClient was loaded too early.
```

改成 `getResource("heishan/traffic/TrafficClient.class")`（只读 jar 目录项、不加载类）后两条都正常。
**可选依赖的 plugin 里永远不要 `Class.forName` 目标类本身。**

**玩家侧实机复现步骤**（不依赖 dev 环境，2 分钟）：

1. 装 fabric-loader ≥0.16 + fabric-api，`mods/` 放
   `HRoadSIGN-0.1.0+mc1.20.1-fabric.jar` + `trafficpulse-heishan-fabric-0.8.1-1.20.1.jar`；
2. 进世界，`F3` 确认两边都在（`heishan_traffic` 出现在 mod 列表）；
3. 摆一个路口 + lupai 红绿灯（facing 决定管南北还是东西），车流那边用它的编辑器铺路；
4. 看 `logs/latest.log`：应有 `[lupai] 车流红灯拦车已挂上`、`[lupai] 灯杆快照已建立：N 盏`；
5. 站位观察：红灯方向的车压到停止线前 4 格停住，绿灯方向照常通行；灯色与车流相位一致。
6. 想确认「没装车流也安静」：把车流 jar 移出 `mods/`，重启，日志里不应出现任何 `heishan` 字样。

---

## 6. 若相位桥在实机不生效（@Pseudo 坑）的替代方案

`JunctionSignalMixin` 依赖 `@Pseudo` + 目标类晚加载，是最可能失效的一环。若 §5 第 3 项失败：

**方案 A（推荐）**：把 mixin 里的 `@Pseudo` 去掉，改由 `HeishanMixinPlugin.shouldApplyMixin`
返回 true 后**让 Mixin 主动 `Class.forName` 加载目标类**（Mixin 默认就是主动 findClass，
`@Pseudo` 反而把它变成「找不到就永久放弃」）。注意：改的是 `hrsign-common/src/1201/` 的共享源，
会影响 Forge 侧，需两边一起验。

**方案 B（零 mixin）**：在客户端 tick 里**反射轮询** `TrafficLanes` 的路口集合
（`TrafficLanes$Junction` 的 `phases/offset/phaseEnds/incoming` 四个字段与 `signal` 无关，
只在 `allocateGreen` 时变），把快照写进 `TrafficPulseSignals.put(...)`。
前提是能拿到「当前世界的 TrafficLanes 实例」—— 可从 `TrafficClient.active` 的字段链反射取，
或用 `worldVehicles`/`renderer` 上的字段反查（需先 `javap` 确认车流把 lanes 挂在哪）。

**方案 C（放弃相位跟车流）**：只保留红灯拦车 + 视距，灯继续用本模组四相位。
此时会出现「灯色与车流相位不同步」，但**拦车仍正确**（拦车用的是同一个 `resolve`，
`resolve` 返回 -1 时两处都退回本地四相位，所以灯和车始终一致，只是不跟车流）。

---

## 7. 边界与未做的事

- **不碰** `hrsign-1192-*` / `hrsign-1201-*` 工程（t2 只动 `hrsign-common/src/1211` 与 `hrsign-1211-fabric`）。
  `hrsign-1211-forge` 用的是同一份 `src/1211` 桶，所以它也会编进这五个新类
  （`HeishanVehicleStopMixin` / `HeishanTrafficRangeMixin` / `HeishanMixinPlugin` / `JunctionSignalMixin` /
  `LupaiStopSignals`，合计约 30 KB）。它**既没有 `mixins.json` 也不声明 `MixinConfigs`**
  （相机/渲染走 Forge 原生事件），所以这五个类在 Forge 侧是纯死代码、零运行期影响；
  已实测 `hrsign-1211-forge` 仍 `BUILD SUCCESSFUL`。要它更干净，可在它的 `build.gradle` 里
  `exclude 'com/hzy/lupai/mixin/Heishan*'` 等 —— **未做**（超出本任务范围，且它本来就没声明 mixin 配置）。
- 1.21.1-Fabric 已完成，见 §8。
- 车流的 `LampRenderer` 崩溃护栏（Forge 侧 `LampRendererGuardMixin`）**Fabric 侧没接**：
  该崩溃是 NVIDIA 驱动层 `glTexImage2D` 越界，与本任务无关；要接得先按 §4 把描述符换成
  intermediary（1.20.1 是 `class_276`）或在 Fabric 侧另写一份。**现状：夜间车灯光斑有崩溃风险，
  真遇到了再单独立项。**（1.21.1 的对应 intermediary 名要重新查，别照抄 `class_276`。）

---

## 8. 1.21.1-Fabric（t2 交付）

### 8.1 结论：车流 jar 的两版**逐字同形**，主体实现可以共用

`javap` 逐类对比 `trafficpulse-heishan-fabric-0.8.1-{1.20.1,1.21.1}.jar`：

| 对比项 | 1.20.1 | 1.21.1 | 可否共用 |
| --- | --- | --- | --- |
| `WorldVehicleRenderer` 字段/方法表 | 8 字段 7 方法 | **完全相同** | ✅ |
| `draw` 里 `TrafficNetwork.visit` 调用点 | 仅一处（偏移 202） | **仅一处（偏移 202）** | ✅ |
| `TrafficNetwork.visit(Point,double,Visitor)` | 同 | **同** | ✅ |
| `TrafficNetwork$Visitor.car(Car,double)` | 同 | **同** | ✅ |
| `TrafficSimulation$Car.render` / `TrafficPath$Pose{x,y,z,fx,fz,slope}` | 同 | **同** | ✅ |
| `TrafficClient.trafficRange(double)` / `beginFrame` / `drawWorldVehicles` | 同 | **同** | ✅ |
| `VehicleRenderContext`（record 4 字段） | 同 | **同** | ✅ |
| `FabricTraffic.onInitializeClient` 的事件注册 | 同 | **同**（仍自己接渲染时序 ⇒ §1 的结论同样适用） | ✅ |

⇒ 两版**唯一的差别只在 MC 侧 API**，而本方案的 mixin 全部是「字符串 target + 反射」，
一处 MC 类型引用都没有，所以源码可以逐字复制。

### 8.2 落点：mixins 放共享桶 `src/1211`，工程侧只放配置与一行钩子

| 文件 | 桶 | 说明 |
| --- | --- | --- |
| `hrsign-common/src/1211/java/com/hzy/lupai/mixin/HeishanVehicleStopMixin.java` | 1211（共享） | 与 1201 版逐字相同 |
| `hrsign-common/src/1211/java/com/hzy/lupai/mixin/HeishanTrafficRangeMixin.java` | 1211 | 同上 |
| `hrsign-common/src/1211/java/com/hzy/lupai/mixin/HeishanMixinPlugin.java` | 1211 | 同上；探测用 `getResource`（§5.4 那个坑） |
| `hrsign-common/src/1211/java/com/hzy/lupai/mixin/JunctionSignalMixin.java` | 1211 | **1.21.1 的 1211 桶原本没有这个类**（相位桥只有 1201 有），本次从 1201 桶复制 |
| `hrsign-common/src/1211/java/com/hzy/lupai/client/traffic/LupaiStopSignals.java` | 1211 | 判定逻辑；只用到 `Minecraft.getInstance().level` 的 `dimension()/getGameTime()`（两版同名） |
| `hrsign-1211-fabric/src/main/resources/lupai-heishan.mixins.json` | 工程 | `required:false` + plugin + `defaultRequire:0`，**`compatibilityLevel: JAVA_21`**（1201 是 JAVA_17） |
| `hrsign-1211-fabric/src/main/resources/fabric.mod.json` | 工程 | `mixins` 追加；`suggests.heishan_traffic >= 0.8.1`；description 去掉「第三方车流集成已禁用」 |
| `hrsign-1211-fabric/src/main/java/.../FabricClientHooks.java` | 工程 | tick 里加一行 `LupaiStopSignals.refresh()` |
| `hrsign-1211-fabric/build.gradle` | 工程 | `compileOnly files('libs/trafficpulse-heishan-fabric-0.8.1-1.21.1.jar')` |

`fabric.mod.json` 原文里那句 *"MTR bridge and the third-party traffic mod integration are disabled on this version"*
**已经改掉**（这是和 §0 同源的事实错误：1.21.1-Fabric 现在装上官方车流就有联动）。

### 8.3 构建

```
cd hrsign-1211-fabric
.\gradlew.bat build --offline --console=plain
```

**BUILD SUCCESSFUL**（12 actionable tasks）。产物 `build/libs/HRoadSIGN-0.1.0+mc1.21.1-fabric.jar`（4,102,263 B）。

产物核对：`lupai-heishan.mixins.json` + `HeishanVehicleStopMixin` / `HeishanTrafficRangeMixin` /
`HeishanMixinPlugin` / `JunctionSignalMixin` / `LupaiStopSignals` 全在；`fabric.mod.json` 的
`mixins` 为两份、`suggests` 有 `heishan_traffic`；**jar 内 `heishan/**` 条目 = 0**；
车流 1.21.1 jar 的 SHA256 仍是 `b8fd9075…`（未改第三方）。

### 8.4 实机记录（dev `runClient`，2026-12-12）

实机前要先联网跑一次 `gradlew downloadAssets`（1.21.1 的 assets index 之前没缓存）。

**A. 不装车流**

| 项 | 结果 |
| --- | --- |
| `Selecting/Preparing lupai-heishan.mixins.json (3)` | ✅ 配置载入，3 条各自被 plugin 拦下 |
| `Mixing … into heishan` / `heishan` 字样 / `Mixin target ... was not found` | ✅ **零** |
| 「建议安装 heishan_traffic」警告 | ✅ **零**（`suggests` 不产警告） |
| 进世界 | ✅ 正常（`[lupai] LOD: 索引=2 …` 持续输出） |
| `灯杆快照已建立：1 盏` | ✅ 有（快照系统在 1.21.1 同样工作，说明 1211 桶的 `TrafficLightLodRenderer.Entry` 与 1201 同构） |

**B. 装官方车流 0.8.1（1.21.1 版，`run/mods` 放原 jar，Loader 自己 remap）**

```
Mixing HeishanTrafficRangeMixin from lupai-heishan.mixins.json into heishan.traffic.TrafficClient
Mixing HeishanVehicleStopMixin from lupai-heishan.mixins.json into heishan.traffic.WorldVehicleRenderer
```

| 项 | 结果 |
| --- | --- |
| 两条 mixin apply（含 `@Redirect` + `@Coerce` 参数校验） | ✅ 见上面两行；无 `InvalidInjectionException` / `loaded too early` |
| 进世界 + 渲染 | ✅ `[lupai] LOD: 索引=2 …` 持续输出 |
| 灯杆快照 | ✅ `[lupai] 灯杆快照已建立：1 盏（供车流红灯拦车）` |
| 车流自身报错 | ❌ 无（只有它的 `LodMixinPlugin` 探测 DH/Voxy 的 `ClassNotFoundException` 警告） |
| **红灯拦车实景 / 相位跟随** | ⚠ 与 1.20.1 同因未复现：FlatTest 存档没有车流路网 ⇒ `canDraw()` 为假 ⇒ `visit` 链与 `TrafficLanes$Junction` 都不加载。`JunctionSignalMixin` 因此没有 `Mixing` 记录（它是进世界后按需加载的类，属预期）。 |

复现步骤同 §5.4 的「玩家侧」那一段，把 jar 换成 `trafficpulse-heishan-fabric-0.8.1-1.21.1.jar` 即可。

### 8.5 移植时**不需要**再踩一遍的坑

1. §3.5 那条（车流 jar 是 loom 1.17.21、loader 1.13.6 拒绝）与「原 jar 直接放 run/mods 让 Loader remap」完全适用 1.21.1。
2. §5.4 那条（plugin 里不能 `Class.forName` 目标类，否则 `loaded too early`）同样适用 —— 1211 桶那份已经是修好的版本。
3. `compatibilityLevel` 必须从 `JAVA_17` 改 `JAVA_21`，否则 Mixin 在 1.21.1 上会按 Java 17 语义处理（本工程 `options.release = 21`）。
4. `fabric.mod.json` 里 `suggests` 而不是 `recommends`，否则又多一条「建议安装」噪音。
