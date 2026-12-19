# -*- coding: utf-8 -*-
"""检查灯杆复制工具在 jar 里是否完整。

用法: python tools/check_copier.py <jar 路径>
"""
import sys
import zipfile

jar = sys.argv[1]
z = zipfile.ZipFile(jar)

name = "com/hzy/lupai/item/TrafficLightCopierItem.class"
print("=== 类文件 ===")
if name in z.namelist():
    data = z.read(name)
    print("  大小: %d 字节" % len(data))
    probes = [
        (b"[copier]", "日志前缀 [copier]"),
        ("已复制灯杆".encode("utf-8"), "复制成功提示"),
        ("尝试放置".encode("utf-8"), "放置调试日志"),
        ("灯杆已摆放".encode("utf-8"), "放置成功提示"),
        (b"useOn", "useOn 方法名"),
        (b"Copied", "NBT key Copied"),
        (b"ArmLength", "NBT key ArmLength"),
        (b"Slots", "NBT key Slots"),
        (b"Horizontal", "NBT key Horizontal"),
        (b"RoadManual", "NBT key RoadManual"),
    ]
    for probe, label in probes:
        print("  %-22s %s" % (label, "✓" if probe in data else "✗ 缺失"))
else:
    print("  ✗ 类不存在！")

print()
print("=== copier 相关资源 ===")
found = False
for n in z.namelist():
    if "copier" in n:
        found = True
        print("  %-58s %d 字节" % (n, z.getinfo(n).file_size))
if not found:
    print("  ✗ 一个都没有")

print()
print("=== 注册名 / 语言键 ===")
mb = z.read("com/hzy/lupai/block/ModBlocks.class")
print("  ModBlocks 含 traffic_light_copier:", b"traffic_light_copier" in mb)
print("  ModBlocks 含 register(bus) 调用链:", b"ITEMS" in mb)
for lang in ("zh_cn", "en_us"):
    key = ("assets/lupai/lang/%s.json" % lang)
    if key in z.namelist():
        txt = z.read(key).decode("utf-8")
        hit = "traffic_light_copier" in txt
        print("  %-28s 含 copier 键: %s" % (key, "✓" if hit else "✗ 缺"))
    else:
        print("  %-28s ✗ 文件不存在" % key)

print()
print("=== lua/客户端 override ===")
cs = "com/hzy/lupai/client/ClientSetup.class"
if cs in z.namelist():
    d = z.read(cs)
    print("  ClientSetup 含 TrafficLightCopierItem:", b"TrafficLightCopierItem" in d)
    print("  ClientSetup 含 loaded 谓词:", b"loaded" in d)
