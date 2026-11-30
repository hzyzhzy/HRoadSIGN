# -*- coding: utf-8 -*-
import io, sys, zipfile, os

p = r'C:\minecraftje\.minecraft\versions\HZYMTR\config\paxi\resourcepacks\[个人授权]§9§l现代城市系列追加包-交通装饰包v1.3-0.zip'
print('exists:', os.path.isfile(p), 'size:', os.path.getsize(p) if os.path.isfile(p) else -1)

try:
    z = zipfile.ZipFile(p)
except Exception as e:
    print('OPEN ERR:', type(e).__name__, e)
    sys.exit(0)

infos = z.infolist()
print('entries:', len(infos))
encrypted = [i for i in infos if i.flag_bits & 1]
print('encrypted entries:', len(encrypted))

for i in infos[:12]:
    print('  ', i.filename, i.file_size, 'enc' if (i.flag_bits & 1) else '')
