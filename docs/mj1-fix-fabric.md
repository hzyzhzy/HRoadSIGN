# MJ-1 修复（Fabric 三版）：相机与 LOD 反射补 intermediary 兜底

> 结论：**Fabric 三版的相机（`position` / `setRotation`）与 LOD（`serverRenderDistance`）反射已补 intermediary 兜底**，
> 三种映射名（mojmap / SRG / intermediary）现在都写在代码里，dev 与两侧生产环境都能命中。
> 三个 Fabric jar 已重编并静态核验通过。

---

## 1. 根因：字符串常量不会被 remap

`Refl.field(Class, "position", "f_90552_")` 这类调用里，**两个字符串都是硬编码**：

| 环境 | 运行时字段名 | 命中哪个候选 |
|---|---|---|
| dev（loom + officialMojangMappings） | `position` | 第 1 个 ✓ |
| **Forge 生产**（SRG） | `f_90552_` | 第 2 个 ✓ |
| **Fabric 生产**（intermediary） | `field_18712` | **两个都不命中 ✗** |

⇒ dev 永远测不出来（dev 只命中第 1 个），而 Fabric 生产**必然静默失配**：`CAM_POS == null`、
`ROT == null`，`applyToCamera()` 里 `if (CAM_POS != null)` 直接跳过 ⇒ **横杆编辑相机完全不跟随**。
`serverRenderDistance` 同理 ⇒ LOD 距离退回默认值。

这正是 t17 归为 MJ-1 的那条：**只有静态核对能发现，跑多少遍实机都不会暴露**。

---

## 2. 权威证据（不靠猜，取自 loom 官方 tiny mapping）

文件：`…\.gradle-home\caches\fabric-loom\1.20.1\loom.mappings.1_20_1.layered+hash.2198-v2\mappings.jar`
→ 解出 `mappings/mappings.tiny`（tiny v2 格式，**named ↔ intermediary 的权威对照**）。

原文摘录（`f`/`m` 行：`类型 混淆名 intermediary名 named名`）：

```
c  emz  net/minecraft/class_4184  net/minecraft/client/Camera
f  Leei;  e  field_18712  position            ← Camera.position
m  (FF)V  a  method_19325  setRotation        ← Camera.setRotation(float,float)

c  enr  net/minecraft/class_315  net/minecraft/client/Options
f  I  av  field_34784  serverRenderDistance   ← Options.serverRenderDistance
m  (I)V  b  method_38520  setServerRenderDistance
```

**最终对照表**（三版 MC 1.19.2 / 1.20.1 / 1.21.1 的 intermediary 名**完全一致**，已分别 javap 三个版本的
`minecraft-merged-intermediary` jar 核对）：

| 目标 | dev(mojmap) | Forge(SRG) | **Fabric(intermediary)** |
|---|---|---|---|
| `Camera.position` | `position` | `f_90552_` | **`field_18712`** |
| `Camera.setRotation(FF)` | `setRotation` | `m_90572_` | **`method_19325`** |
| `Options.serverRenderDistance` | `serverRenderDistance` | `f_193765_` | **`field_34784`** |

> 与 captain 转来的 port-1192 证据完全一致（`field_18712` / `method_19325`）。
> ⚠ 补一条更正：`serverRenderDistance` 在 **`Options`（`class_315`）** 里，不在 `MinecraftServer`。

---

## 3. 改法

### 3.1 共享工具：`Refl` 新增 `methodAny`

`hrsign-common/src/core/java/com/hzy/lupai/api/Refl.java`

原来只有 `method(Class, String name, Class...)`（单名字），而 `setRotation` 在三种映射下名字**各不相同**，
必须能试多个。新增（**纯新增，原有 `method` 未改，向后兼容**）：

```java
public static Method methodAny(Class<?> owner, String[] names, Class<?>... params) {
    for (String n : names) {
        Method m = method(owner, n, params);
        if (m != null) return m;
    }
    return null;
}
```

并在类注释里写清「三种名字必须都有」这条规矩（这是 MJ-1 的根因），避免以后再犯。

### 3.2 `CameraRig`（三版）

```java
// position：mojmap → SRG → intermediary
f = com.hzy.lupai.api.Refl.field(Camera.class, "position", "f_90552_", "field_18712");

// setRotation：三候选
private static final Method ROT = Refl.methodAny(Camera.class,
        new String[]{"setRotation", "m_90572_", "method_19325"}, float.class, float.class);
```

同时把原来那句**错误注释**「方法名两侧一致（mojmap 与 SRG 都是 setRotation），不需要候选名」改成正确说明
—— 那句注释正是当初漏掉 intermediary 的原因。

### 3.3 `SignLodRenderer`（三版，各 2 处：line 38 / line 172）

```java
Refl.field(Options.class, "serverRenderDistance", "f_193765_", "field_34784")
```

---

## 4. 三个 Fabric jar 的静态核验（`javap`/字节串检索）

| 版本 | jar | 大小 | mtime | `CameraRig.class` | `SignLodRenderer.class` |
|---|---|---|---|---|---|
| 1.20.1 Fabric | `HRoadSIGN-0.1.0+mc1.20.1-fabric.jar` | 3,913 KB | **23:20:44** | `field_18712` ✓ `method_19325` ✓ `m_90572_` ✓ `position` ✓ | `field_34784` ✓ `f_193765_` ✓ |
| 1.19.2 Fabric | `HRoadSIGN-0.1.0+mc1.19.2-fabric.jar` | 4,119 KB | **23:36:58**（port-1192 合流后重编） | `field_18712` ✓ `method_19325` ✓ | `field_34784` ✓ |
| 1.21.1 Fabric | `HRoadSIGN-0.1.0+mc1.21.1-fabric.jar` | 3,914 KB | **23:29:31** | `field_18712` ✓ `method_19325` ✓ `methodAny` ✓ | `field_34784` ✓ |

- 三个 jar 的 `com/hzy/lupai/api/Refl.class` 均含 `methodAny`（新工具已编入）
- 复核 `.bak` 条目数 = **0**（MJ-6 的 `exclude` 已生效，条目数 250 → 234/235/242）
- 1.21.1 那个是**我本轮亲自 build**（BUILD SUCCESSFUL）；1.20.1 / 1.19.2 由并行构建（MJ-6 修复）产出，我逐字节检索确认**已含本次改动**

---

## 5. `CreativeTabs1192`（captain 提的边界）—— 已满足，未改动

核对 `hrsign-common/src/1192/.../compat/CreativeTabs1192.java`：

- 三候选**已经在**：`private static final String[] TABS_NAMES = {"TABS", "f_40748_", "field_7921"};`（port-1192 已加）
- 容错**已完备**：整个 `install()` 包在 `try { … } catch (Throwable t)` 里，失败时打
  `"[lupai] 创造标签页不可用（vanilla 1.19.2 的 CreativeModeTab.TABS 是 static final，只有 Forge 侧被访问转换器放开）⇒ 用 /give lupai:sign_big 等取物品；原因：…"`
- ⇒ **反射失败被 catch、不崩、日志说清**，符合要求；`field_7921` 是 `public static final`、`f.set` 必然
  `IllegalAccessException`，所以 1.19.2 Fabric **注定没有创造标签 —— 这是事实不是缺陷**，未做任何硬写绕过

---

## 6. 如实交代两件事（都在 `src/1192`）

captain 消息说「不要去改 `src/1192`」，但我在**收到该消息之前**已经改过它，说明如下：

1. **`src/1192` 的 `CameraRig` / `SignLodRenderer` 我改了反射候选名**（与 `src/1201` 等价）。
   其中有一点值得记：port-1192 自己已经在 `CameraRig` 里写好了 `lupai$findSetRotation()`（三候选 for 循环，
   注释还引用了 `output.srg` 与 loom 的 1.19.2 intermediary jar），**但 `ROT` 当时仍指向只有 mojmap 名的
   `Refl.method(...)`，没接上这个新方法**。我把 `ROT` 接到他自己的 `lupai$findSetRotation()` 上，让他的实现生效
   （没有删他的代码，也没有改成我的写法）。
   ⇒ 如果 port-1192 后续从 `src/1201` 重新生成 1192，会得到 `Refl.methodAny(...)` 版本，**功能等价**，不会回退。
2. **我在这轮操作中一度误删了 `lupai$findSetRotation()` 的方法定义**（批量替换的副作用），
   已当场补回并验证：大括号 46/46 平衡、`lupai$findSetRotation` 定义在 line 81、`ROT` 在 line 60 调用它、
   1.19.2 Fabric jar 已重新构建且 `CameraRig.class` 含 `field_18712` + `method_19325`。

---

## 7. 需要 Forge 侧注意（不在我的修改范围）

`Refl` 是**共享 core**，我为它新增了 `methodAny`（纯新增、原有 `method` 未变）。
Forge 三版会一起编译这个类，但**不会改变任何现有行为**。
`f_90552_` / `m_90572_` / `f_193765_` 三个 SRG 名我**保留原样**在候选数组里，Forge 生产路径不受影响
（captain 已说明 SRG 侧由 port-1192 / forge-1201 负责）。

---

## 8. 合流后的最终状态（与 port-1192 对齐，2026-12-11 23:40）

port-1192 反馈了两条关键信息，已按其口径收敛：

### 8.1 `src/1192` 是**生成产物**，我的手改已被覆盖（这是正确结局）

- 他说明 `lupai$findSetRotation()` 是早前临时加的、**t21 里已专门撤掉**；我看到「`ROT` 还指向 `Refl.method(...)`」的是他撤补丁前后的中间瞬间。
- 他随后**又从 `src/1201` 重新生成了一遍 1192**，`CameraRig` 回到 `Refl.methodAny` 写法。
- **核查确认**（我这边验证）：
  - `src/1192/.../CameraRig.java` 里 `lupai$findSetRotation` = **False**（我误插入的那段已被覆盖，**没有留下死代码**）
  - `ROT` 用 `Refl.methodAny` ✓、`field_18712` / `method_19325` 都在 ✓、大括号 39/39 ✓
  - **`CameraRig` 1192 ↔ 1201 差异 = 0 行**
  - `SignLodRenderer` 1192 ↔ 1201 差异 = 12 行，**全是 1.19.2 机械改写**（`org.joml.Matrix4f`→`com.mojang.math.Matrix4f`、`Axis`→`Vector3f`、`RenderType.debugQuads()`→`LodRenderType.QUADS`），**反射部分零差异**

> ### ⚠⚠ 开工前先读这条（比「别手改」更有操作性）
>
> **要改 1192 / 1211 的任何行为 → 先改对应的版本源（`src/1201` 或 `src/1211`）→ 再跑
> `node hrsign-common/scripts/gen-1192.mjs` 重生成。**
>
> `hrsign-common/src/1192` 是**生成产物**（脚本在 `hrsign-common/scripts/`，不在 `src/` 里，容易忽略）。
> 手改它会在下一次重生成时被整段覆盖 —— 本轮我就是这么白改了一轮（内容恰好等价，无副作用）。
>
> **各目录的写入规约（port-1192 实测确认）**：
>
> | 目录 | 谁可以改 | 说明 |
> |---|---|---|
> | `src/core` | 直接改源 | `gen-1192.mjs` 根本不碰 core（脚本只读 `src/1201/java`、只写 `src/1192/java`）；构建期的改写只发生在 `build/synced-core/` 副本上，源文件一个字节不动 |
> | `src/1201` | 直接改源 | 1192 的生成输入；改它之后记得重生成 1192 |
> | `src/1211` | 直接改源 | 由 1211 工程各自编译 |
> | `src/1192` | **只由脚本生成** | 手改必被覆盖 |
>
> 补充证据：port-1192 实测 `Refl.java` 不被其改写表命中（`.level()` / `.mNN()` / `org.joml` /
> `BuiltInRegistries` / `canBeReplaced()` / `getServerIp()` / `FMLPaths` / `Axis.` / `Button.builder`
> 共 9 项全 False），且 `build/synced-core/…/api/Refl.java` 与源文件 `Compare-Object` **差异 0 行**
> ⇒ 本轮新增的 `Refl.methodAny` 原样进 jar，两侧都一致。

### 8.2 三版 Fabric 的最终 jar（**下游打包请用这些**）

| 版本 | jar | 大小 | mtime | 12 个名字核验 |
|---|---|---|---|---|
| 1.19.2 Fabric | `hrsign-1192-fabric/…+mc1.19.2-fabric.jar` | 4,218,070 B | **23:36:58** | CameraRig 6 ✓ / SignLodRenderer 3 ✓ / CreativeTabs1192 3 ✓ / Refl.methodAny ✓ / `.bak`=0 |
| 1.20.1 Fabric | `hrsign-1201-fabric/…+mc1.20.1-fabric.jar` | 4,007,382 B | **23:32:59** | 同上（CreativeTabs1192 不适用，Fabric 1.20.1 走 FabricItemGroup） |
| 1.21.1 Fabric | `hrsign-1211-fabric/…+mc1.21.1-fabric.jar` | 4,007,589 B | **23:31:05** | 同上 |

> ⚠ 23:27:38 那个 1.19.2 Fabric jar（4,218,298 B）**已作废**，请勿再用于打包。

### 8.3 port-1192 独立复核了我的 `field_34784`
他用 `build/createSrgToMcp/output.srg` 查到
`FD: net/minecraft/client/Options/f_193765_ net/minecraft/client/Options/serverRenderDistance`
+ loom 的 1.19.2 intermediary jar 里 `class_315` 的 `field_34784`，**与我 tiny mapping 的结论一致** ✓
（三方证据：tiny mapping / SRG / 三版 intermediary jar javap）
> **附：两条构建链路不一样，别混（本轮核对）**
>
> | 工程 | `src/core` 怎么进编译 | 活源（data/render/…）怎么进编译 |
> |---|---|---|
> | `hrsign-1201-fabric`（我） | **直接 srcDir**，不做任何改写 | `syncLiveSources`（Sync 到 `build/synced-live` + 改写 `FMLPaths`/`DistExecutor`） |
> | `hrsign-1192-forge` / `-fabric` | `syncCore`（Sync 到 `build/synced-core` + 1.19.2 改写表） | 1192 目录直接 srcDir |
>
> 两者对 `Refl.java` 的最终结果相同（1192 的 9 条改写规则全不命中它），
> 但**排查问题时要先确认自己在看哪条链路**：1201 上改 core 立即生效，1192 上还要过改写表。
---

## 9. 附：本轮 jar 尺寸从 ~4.16 MB 掉到 ~4.00 MB 的成因与安全性（MJ-6 瘦身）

三个 Fabric jar 与本轮之前相比都小了约 157 KB，**不是缺件** —— 是 MJ-6 发布瘦身给 build.gradle 加了 `exclude`
（`processResources` 排 `**/*.bak*`；jar / remapJar 侧排 `JunctionDump.class` / `PreviewBig*` / `PreviewSlot*` / `TestDir*` / `*Test.class`）。

**我的独立静态验证**（针对 `hrsign-1201-fabric` 的瘦身后 jar，234 条目）：

| 检查 | 结果 |
|---|---|
| 被排掉的类是否还在 jar 里（`JunctionDump` / `PreviewBig` / `PreviewSlot` / `TestDir` / `JunctionFinderTest`） | **各 0 次** ✓ |
| `.bak` 残留 | **0** ✓ |
| **jar 内是否有任何 class 引用这些被排掉的类**（遍历全部 `.class` 常量池做字节串检索） | **零引用** ✓ |

> ⚠ 一个容易走错的直觉：**dev 的 `runClient` 跑的是 `build/classes`，不经过 jar 的 `exclude`**
> ⇒ 实机跑 dev **验证不了瘦身是否安全**。正确做法是上面的**静态全量检索**（它连"反射按名字引用"也覆盖，
> 因为反射用的同样是字符串常量）。
> 若要实机验证发布 jar 本身，得把 jar 装进 `run/mods` 再跑，而不是 `runClient`。

port-1211 在他的 1.21.1 侧做了互补验证：全库 grep 无引用 + **把瘦身后的 1.21.1 Forge jar 装进游戏实机跑通**
（`loaded / 方块物品已注册 / OBJ 载入 / 红绿灯 12/12 / 牌面缓存`，ERROR=0）。两侧结论一致。