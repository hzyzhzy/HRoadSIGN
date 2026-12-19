# -*- coding: utf-8 -*-
"""检查 jar 里若干个类是否存在、大小多少、含哪些关键字。

用法: python tools/check_jar.py <jar> <类名=关键字1,关键字2> [...]
例:   python tools/check_jar.py x.jar com/hzy/lupai/data/JunctionFinder.class=LEVEL_FILTER_ENABLED
类名用 / 分隔的路径（不带 .class 也行）。
"""
import sys
import zipfile

jar = sys.argv[1]
z = zipfile.ZipFile(jar)
names = set(z.namelist())

for spec in sys.argv[2:]:
    if "=" in spec:
        cls, keys = spec.split("=", 1)
        keys = [k for k in keys.split(",") if k]
    else:
        cls, keys = spec, []
    cls = cls.replace(".class", "") + ".class"
    if cls not in names:
        print("%-55s ✗ 不存在" % cls)
        continue
    data = z.read(cls)
    line = "%-55s %6d 字节" % (cls, len(data))
    if keys:
        parts = []
        for k in keys:
            ok = k.encode("utf-8") in data
            parts.append("%s:%s" % (k, "✓" if ok else "✗"))
        line += "  " + "  ".join(parts)
    print(line)
