# -*- coding: utf-8 -*-
"""检查 jar 里复制工具 tooltip 相关的内容是否齐全。

用法: python tools/check_tooltip.py <jar>
"""
import sys
import zipfile

z = zipfile.ZipFile(sys.argv[1])

print("=== TrafficLightCopierItem.class 里的 tooltip 键 ===")
data = z.read("com/hzy/lupai/item/TrafficLightCopierItem.class")
keys = [
    "tooltip.lupai.traffic_light_copier.copy",
    "tooltip.lupai.traffic_light_copier.place",
    "tooltip.lupai.traffic_light_copier.clear",
    "tooltip.lupai.traffic_light_copier.loaded",
    "tooltip.lupai.traffic_light_copier.empty",
]
for k in keys:
    print("  %-46s %s" % (k, "✓" if k.encode("utf-8") in data else "✗ 缺失"))
print("  appendHoverText 方法名                      %s"
      % ("✓" if b"appendHoverText" in data else "✗ 缺失"))

print()
print("=== jar 内语言文件 ===")
for lang in ("zh_cn", "en_us"):
    name = "assets/lupai/lang/%s.json" % lang
    if name not in z.namelist():
        print("  %-34s ✗ 不存在" % name)
        continue
    txt = z.read(name).decode("utf-8")
    hit = txt.count("tooltip.lupai.traffic_light_copier.")
    print("  %-34s tooltip 键 %d/5  %s" % (name, hit, "✓" if hit == 5 else "✗"))
    for line in txt.splitlines():
        if "traffic_light_copier" in line:
            print("      " + line.strip())
