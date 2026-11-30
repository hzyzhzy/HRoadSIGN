# -*- coding: utf-8 -*-
"""这个包的中央目录写的是小写路径，本地文件头里是大写 —— python zipfile 的严格校验会拒解，
   但数据本身是好的。这里按 header_offset 手工读本地头 + raw deflate 解压，绕开校验。"""
import os, zlib, zipfile

src = r'C:\minecraftje\.minecraft\versions\HZYMTR\config\paxi\resourcepacks\[个人授权]§9§l现代城市系列追加包-交通装饰包v1.3-0.zip'
dst = r'C:\Users\hzy\OneDrive - yijia\文档\voxy\traffic_deco_v1.3'

z = zipfile.ZipFile(src)
infos = z.infolist()
os.makedirs(dst, exist_ok=True)

fp = open(src, 'rb')
ok = 0
fail = []
for info in infos:
    try:
        fp.seek(info.header_offset)
        hdr = fp.read(30)
        if hdr[:4] != b'PK\x03\x04':
            raise ValueError('bad local header')
        nlen = int.from_bytes(hdr[26:28], 'little')
        elen = int.from_bytes(hdr[28:30], 'little')
        fp.seek(info.header_offset + 30 + nlen + elen)
        data = fp.read(info.compress_size)

        if info.compress_type == 0:
            raw = data
        elif info.compress_type == 8:
            raw = zlib.decompress(data, -15)
        else:
            raise ValueError('compress_type %d' % info.compress_type)

        path = os.path.join(dst, info.filename.replace('/', os.sep))
        os.makedirs(os.path.dirname(path), exist_ok=True)
        with open(path, 'wb') as o:
            o.write(raw)
        ok += 1
    except Exception as e:
        fail.append((info.filename, repr(e)))
fp.close()

print('extracted:', ok, '/', len(infos), 'failed:', len(fail))
for f in fail[:5]:
    print('  FAIL', f)

root = os.path.join(dst, 'assets', 'mtrsteamloco')
print('\n=== mtrsteamloco 结构 ===')
for sub in sorted(os.listdir(root)) if os.path.isdir(root) else []:
    p = os.path.join(root, sub)
    if os.path.isdir(p):
        print(f'  {sub}/')
        for s2 in sorted(os.listdir(p))[:12]:
            print(f'     {s2}')

print('\n=== 红绿灯/信号 相关 ===')
hits = []
for dirpath, _, files in os.walk(root):
    for f in files:
        low = f.lower()
        if any(k in low for k in ('light', 'signal', 'traffic')):
            hits.append(os.path.join(dirpath, f).replace(dst + os.sep, ''))
for h in hits[:40]:
    print(' ', h)
print('  合计', len(hits))
