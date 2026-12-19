"""施工警示立牌 —— 等比例预览（Blender 离线渲染，非游戏内实拍）。

设计原则：**不要再手算 UV**。
  Blender 的 plane 天生带 0~1 的 UV，配一张「未补白」的原图（128×370）就能正确显示。
  之前用 cube + 自定义 UV，在 v 方向上反复打转，浪费时间。

游戏里的实现是另一套（贴图补到 2 的幂 + UV 只取内容区），两者互不影响。

尺寸按 Java 端定义：
  板：宽 0.69 × 厚 0.22 × 高 2.00（底面贴地）
  正面贴 warning_sign（透明，角色轮廓）
  背面 + 两根竖杆 + 顶横撑 + 底脚：金属灰（对应 metal.png）
"""
import bpy
import math
from mathutils import Vector

TEX = r"C:\Temp\warning_sign_370.png"   # 未补白的原图（128×370）

W = 0.69      # 板宽
T = 0.22      # 板厚
H = 2.00      # 板高
LEG_X = 0.22
LEG_R = 0.032
LEG_Y = -T / 2 - LEG_R          # 竖杆贴着牌背面

bpy.ops.wm.read_factory_settings(use_empty=True)

# ---------- 地板 ----------
bpy.ops.mesh.primitive_plane_add(size=12, location=(0, 0, 0))
floor = bpy.context.object
mfloor = bpy.data.materials.new("floor")
mfloor.use_nodes = True
mfloor.node_tree.nodes["Principled BSDF"].inputs["Base Color"].default_value = (0.32, 0.34, 0.36, 1)
mfloor.node_tree.nodes["Principled BSDF"].inputs["Roughness"].default_value = 0.85
floor.data.materials.append(mfloor)

# ---------- 金属材质 ----------
mmetal = bpy.data.materials.new("metal")
mmetal.use_nodes = True
mm = mmetal.node_tree.nodes["Principled BSDF"]
mm.inputs["Base Color"].default_value = (0.55, 0.57, 0.60, 1)
mm.inputs["Metallic"].default_value = 0.85
mm.inputs["Roughness"].default_value = 0.38

# ---------- 牌面：plane（天生 UV 0~1），立起来朝 +Y ----------
bpy.ops.mesh.primitive_plane_add(size=1, location=(0, 0, H / 2))
face = bpy.context.object
face.name = "face"
face.scale = (W / 2, H / 2, 1)
face.rotation_euler = (math.radians(-90), 0, 0)
bpy.ops.object.transform_apply(location=False, rotation=True, scale=True)

mf = bpy.data.materials.new("panel")
mf.use_nodes = True
nt = mf.node_tree
bsdf = nt.nodes["Principled BSDF"]
tex = nt.nodes.new("ShaderNodeTexImage")
tex.image = bpy.data.images.load(TEX)
tex.image.alpha_mode = 'STRAIGHT'
nt.links.new(tex.outputs["Color"], bsdf.inputs["Base Color"])
nt.links.new(tex.outputs["Alpha"], bsdf.inputs["Alpha"])
mf.blend_method = 'CLIP'
bsdf.inputs["Roughness"].default_value = 0.6
# ⚠ plane 绕 X 转 -90° 立起来之后，UV 也跟着转成了上下颠倒 —— 必须手动翻回来。
#   （这就是前几轮怎么调都在 v 方向上打转的原因：改的是 cube 的自定义 UV，
#     而这次用的是 plane 自带的 UV，方向又不一样。）
_uv = face.data.uv_layers[0]
for _d in _uv.data:
    _d.uv[0] = 1.0 - _d.uv[0]      # 水平镜像：从 +Y 看到的是 plane 的背面
    _d.uv[1] = 1.0 - _d.uv[1]

face.data.materials.append(mf)

# ---------- 背板（金属） ----------
bpy.ops.mesh.primitive_cube_add(size=1, location=(0, -T / 2 - 0.004, H / 2))
back = bpy.context.object
back.scale = (W / 2, 0.004, H / 2)
bpy.ops.object.transform_apply(location=False, rotation=False, scale=True)
back.data.materials.append(mmetal)


def add_post(p0, p1, r, name):
    dx, dy, dz = (p1[0] - p0[0], p1[1] - p0[1], p1[2] - p0[2])
    length = math.sqrt(dx * dx + dy * dy + dz * dz)
    bpy.ops.mesh.primitive_cylinder_add(radius=r, depth=length,
                                        location=((p0[0] + p1[0]) / 2,
                                                  (p0[1] + p1[1]) / 2,
                                                  (p0[2] + p1[2]) / 2))
    ob = bpy.context.object
    ob.name = name
    q = Vector((0, 0, 1)).rotation_difference(Vector((dx, dy, dz)).normalized())
    ob.rotation_mode = 'QUATERNION'
    ob.rotation_quaternion = q
    ob.data.materials.append(mmetal)
    return ob


# ---------- 按 bbmodel 定稿的支架 ----------
U = 1.0 / 16.0
for s in (-1, 1):
    x0 = (3.008 if s > 0 else -4.032) * U
    x1 = (4.032 if s > 0 else -3.008) * U
    cx = (x0 + x1) / 2
    r  = (x1 - x0) / 2
    # 竖杆：y 0 ~ 17 单位
    add_post((cx, LEG_Y, 0.0), (cx, LEG_Y, 17 * U), r, "pole_%d" % s)
    # 底脚：y 0~1，向后伸到 z=-8.224
    add_post((cx, LEG_Y, 0.03), (cx, LEG_Y - 0.34, 0.03), r, "foot_%d" % s)
# 顶横撑 y 14.2~15.7
add_post((-3.52*U, LEG_Y, 14.95*U), (3.52*U, LEG_Y, 14.95*U), 0.75*U, "topbar")
# 底部横撑 y 1.2~2.7
add_post((-3.52*U, LEG_Y, 1.95*U), (3.52*U, LEG_Y, 1.95*U), 0.75*U, "lowbar")

# 背板（宽 11.04，y 0.2~17.95，贴牌背）
bpy.ops.mesh.primitive_cube_add(size=1, location=(0, -1.272*U, (0.2+17.95)/2*U))
bp = bpy.context.object
bp.name = "backplate"
bp.scale = (5.52*U, 0.512*U, (17.95-0.2)/2*U)
bpy.ops.object.transform_apply(location=False, rotation=False, scale=True)
bp.data.materials.append(mmetal)

# 两根斜撑：绕 X 轴 -45°，各自 origin
for ox, sgn in ((0.0, -1), (7.0, 1)):
    x0 = (-4.032 if sgn < 0 else 2.968) * U
    x1 = (-3.008 if sgn < 0 else 3.992) * U
    cx = (x0 + x1) / 2
    ob = add_post((cx, -8.974*U, 6.5*U), (cx, -2.51*U, 6.5*U), 0.512*U, "brace_%d" % sgn)
    ob.rotation_mode = 'XYZ'

# ---------- 灯光 ----------
bpy.ops.object.light_add(type='SUN', location=(3, 4, 6))
sun = bpy.context.object
sun.data.energy = 3.0
sun.rotation_euler = (math.radians(50), 0, math.radians(215))

bpy.ops.object.light_add(type='AREA', location=(-2.2, 3.2, 2.6))
fill = bpy.context.object
fill.data.energy = 120
fill.data.size = 4
fill.rotation_euler = (math.radians(70), 0, math.radians(140))

world = bpy.data.worlds.new("w")
bpy.context.scene.world = world
world.use_nodes = True
world.node_tree.nodes["Background"].inputs["Color"].default_value = (0.55, 0.65, 0.85, 1)
world.node_tree.nodes["Background"].inputs["Strength"].default_value = 0.8

# ---------- 相机 ----------
bpy.ops.object.camera_add(location=(0.85, 2.85, 1.55))
cam = bpy.context.object
cam.data.lens = 50
direction = Vector((0, 0, 1.0)) - cam.location
cam.rotation_euler = direction.to_track_quat('-Z', 'Y').to_euler()
bpy.context.scene.camera = cam

scene = bpy.context.scene
try:
    scene.render.engine = 'BLENDER_EEVEE_NEXT'
except Exception:
    scene.render.engine = 'BLENDER_EEVEE'
scene.render.resolution_x = 900
scene.render.resolution_y = 1300
out = r"C:\Temp\warning_sign_preview.png"
scene.render.filepath = out
bpy.ops.render.render(write_still=True)
print("HEADLESS done")
