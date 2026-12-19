# -*- coding: utf-8 -*-
"""给灯杆复制工具补 tooltip 语言键（在 item.lupai.traffic_light_copier 后面插入）。

⚠ 只做字符串插入、不 json.dump 重排，保持文件原格式；
  写完立刻用 json.load 校验一遍，不合法就不覆盖。
"""
import io
import json
import sys

KEYS = {
    "zh_cn": [
        ("tooltip.lupai.traffic_light_copier.copy", "右击灯杆：复制这根灯杆的全部配置"),
        ("tooltip.lupai.traffic_light_copier.place", "右击其他方块：在旁边摆一根一模一样的"),
        ("tooltip.lupai.traffic_light_copier.clear", "潜行右击：清空已复制的数据"),
        ("tooltip.lupai.traffic_light_copier.loaded", "已装填 · 找地方放下去"),
        ("tooltip.lupai.traffic_light_copier.empty", "空 · 先右击一根灯杆取配置"),
    ],
    "en_us": [
        ("tooltip.lupai.traffic_light_copier.copy", "Right-click a light pole: copy its whole setup"),
        ("tooltip.lupai.traffic_light_copier.place", "Right-click a block: place an identical pole next to it"),
        ("tooltip.lupai.traffic_light_copier.clear", "Sneak + right-click: clear the copied data"),
        ("tooltip.lupai.traffic_light_copier.loaded", "Loaded - find a spot to place it"),
        ("tooltip.lupai.traffic_light_copier.empty", "Empty - right-click a light pole first"),
    ],
}

BASE = r"C:\Users\hzy\mcstudio\HZY Road Signs\src\main\resources\assets\lupai\lang"
ANCHOR = '"item.lupai.traffic_light_copier"'

for lang, items in KEYS.items():
    path = "%s\\%s.json" % (BASE, lang)
    with io.open(path, "r", encoding="utf-8") as f:
        text = f.read()

    if any(k for k, _ in items if ('"%s"' % k) in text):
        print("%-8s 已存在 tooltip 键，跳过" % lang)
        continue

    lines = text.splitlines(True)
    idx = -1
    for i, ln in enumerate(lines):
        if ANCHOR in ln:
            idx = i
            break
    if idx < 0:
        print("%-8s ✗ 找不到锚点 %s" % (lang, ANCHOR))
        continue

    anchor_line = lines[idx]
    # 锚点行原本有没有结尾逗号
    stripped = anchor_line.rstrip()
    had_comma = stripped.endswith(",")
    indent = anchor_line[: len(anchor_line) - len(anchor_line.lstrip())]

    new_lines = []
    for j, (k, v) in enumerate(items):
        last = (j == len(items) - 1)
        comma = "" if (last and not had_comma) else ","
        new_lines.append('%s"%s": "%s"%s\n' % (indent, k, v, comma))

    if not had_comma:
        # 锚点原本是最后一项 → 它自己也要补逗号
        lines[idx] = stripped + ",\n"

    lines[idx + 1: idx + 1] = new_lines
    out = "".join(lines)

    # 校验
    try:
        json.loads(out)
    except Exception as e:
        print("%-8s ✗ 插入后 JSON 不合法，放弃写入: %s" % (lang, e))
        continue

    with io.open(path, "w", encoding="utf-8", newline="\n") as f:
        f.write(out)
    print("%-8s ✓ 插入 %d 条，JSON 校验通过" % (lang, len(items)))
