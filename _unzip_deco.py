# -*- coding: utf-8 -*-
"""这个包其实没加密（159 个条目 flag_bits 全不带加密位），
   .NET 打不开只是因为带 Zip64/多卷标志。用 python 直接解出来。"""
import os, zipfile, io

src = r'C:\minecraftje\.minecraft\versions\HZYMTR\config\paxi\resourcepacks\[个人授权]§9§l现代城市系列追加包-交通装饰包v1.3-0.zip'
dst = r'C:\Users\hzy\OneDrive - yijia\文档\voxy\traffic_deco_v1.3'

z = zipfile.ZipFile(src)
infos = z.infolist()
enc = [i for i in infos if i.flag_bits & 1]
print('entries:', len(infos), 'encrypted:', len(enc))

os.makedirs(dst, exist_ok=True)
ok = 0
fail = []
for i in infos:
    try:
        z.extract(i, dst)
        ok += 1
    except Exception as e:
        fail.append((i.filename, repr(e)))
z.close()
print('extracted:', ok, 'failed:', len(fail))
for f in fail[:5]:
    print('  FAIL', f)

# 汇总目录结构
print('\n=== 顶层 ===')
for n in sorted(os.listdir(dst)):
    print(' ', n)

root = os.path.join(dst, 'assets', 'mtrsteamloco')
print('\n=== mtrsteamloco 下 ===')
if os.path.isdir(root):
    for n in sorted(os.listdir(root)):
        sub = os.path.join(root, n)
        cnt = sum(len(fs) for _, _, fs in os.walk(sub)) if os.path.isdir(sub) else 0
        print(f'  {n}/  ({cnt} files)' if os.path.isdir(sub) else f'  {n}')

# 红绿灯相关
print('\n=== 红绿灯相关文件 ===')
hits = []
for dirpath, _, files in os.walk(root):
    for f in files:
        low = f.lower()
        if 'light' in low or 'signal' in low or 'traffic' in low:
            hits.append(os.path.join(dirpath, f).replace(dst + os.sep, ''))
for h in hits[:40]:
    print(' ', h)
print('  合计', len(hits))
