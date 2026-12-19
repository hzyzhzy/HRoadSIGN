# -*- coding: utf-8 -*-
"""在 jar 的所有 class 里搜字符串常量，列出命中的类。

用法: python tools/find_string.py <jar> <要搜的字符串> [更多...]
"""
import sys
import zipfile

jar = sys.argv[1]
needles = sys.argv[2:]

z = zipfile.ZipFile(jar)
for needle in needles:
    nb = needle.encode("utf-8")
    print("=== 搜 %r ===" % needle)
    hits = 0
    for n in z.namelist():
        if not n.endswith(".class"):
            continue
        data = z.read(n)
        if nb in data:
            hits += 1
            print("   %s" % n)
    if hits == 0:
        print("   (没有命中)")
    print()
