# -*- coding: utf-8 -*-
import io

p = r'C:\Users\hzy\mcstudio\HZY Road Signs\src\main\java\com\hzy\lupai\block\SignBlock.java'
s = io.open(p, encoding='utf-8').read()
old = '''        com.hzy.lupai.Lupai.LOG.info("SignBlock.use: side={} pos={} kind={} be={} held={} tool={} mtr={}",
                level.isClientSide, pos, kind, (sbe != null),
                net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(held.getItem()),
                (held.getItem() instanceof ISignTool), isMtrTool(held));
'''
if old in s:
    s = s.replace(old, '', 1)
    io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
    print('diagnostic log removed')
else:
    print('already clean')
