# -*- coding: utf-8 -*-
"""按「到一定距离全部不显示」这个特征，先关掉两个最像的：
   1) Accelerated Rendering 的实体加速（把实体/方块实体烘成网格缓存，必然按距离裁剪）
   2) Entity Culling 的方块实体视锥剔除
   两个改动都可逆，原文留在文件里。"""
import io, re, shutil, time

c = r'C:\minecraftje\.minecraft\versions\HZYMTR\config'

# ---------------------------------------------------------------- 1) acceleratedrendering
f = c + r'\acceleratedrendering-client.toml'
s = io.open(f, encoding='utf-8').read()
shutil.copyfile(f, f + '.bak-' + time.strftime('%Y%m%d-%H%M%S'))

# 只在 [accelerated_entity_rendering] 段内替换 feature_status
m = re.search(r'(\[accelerated_entity_rendering\]\s*\n(?:.*?\n)*?\s*feature_status\s*=\s*)"ENABLED"', s)
if m:
    s = s[:m.start()] + m.group(1) + '"DISABLED"' + s[m.end():]
    io.open(f, 'w', encoding='utf-8', newline='\n').write(s)
    print('accelerated_entity_rendering -> DISABLED')
else:
    print('accelerated_entity_rendering 没匹配到')

# ---------------------------------------------------------------- 2) entityculling
f2 = c + r'\entityculling.json'
j = io.open(f2, encoding='utf-8').read()
shutil.copyfile(f2, f2 + '.bak')
if '"blockEntityFrustumCulling": true' in j:
    j = j.replace('"blockEntityFrustumCulling": true', '"blockEntityFrustumCulling": false')
    io.open(f2, 'w', encoding='utf-8', newline='\n').write(j)
    print('blockEntityFrustumCulling -> false')
else:
    print('entityculling 已经是 false 或没匹配到')

# 复查
s2 = io.open(f, encoding='utf-8').read()
seg = s2.split('[accelerated_entity_rendering]')[1].split('[')[0]
print('确认 accelerated_entity_rendering:', [l.strip() for l in seg.splitlines() if 'feature_status' in l])
