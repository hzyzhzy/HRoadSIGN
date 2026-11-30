# -*- coding: utf-8 -*-
import io, os, shutil, time

p = r'C:\Users\hzy\mcstudio\HZY Road Signs\src\main\java\com\hzy\lupai\client\SignDataProvider.java'
shutil.copyfile(p, p + '.bak')
s = io.open(p, encoding='utf-8').read()

old = '''        if (isPoster || be.getPosterIndex() >= 0 || !be.getPosterName().isEmpty()) {
            return posterTexture(be);
        }'''
new = '''        if (isPoster || be.getPosterIndex() >= 0 || !be.getPosterName().isEmpty()) {
            Lupai.LOG.info("POSTER 诊断: isPoster={} block={} kind={} idx={} name='{}' lib={}",
                    isPoster, be.getBlockState().getBlock(),
                    (be.getBlockState().getBlock() instanceof com.hzy.lupai.block.SignBlock s2
                            ? s2.kind() : "N/A"),
                    be.getPosterIndex(), be.getPosterName(), PosterLibrary.size());
            return posterTexture(be);
        }'''
assert old in s
s = s.replace(old, new, 1)
io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('ok')
