# -*- coding: utf-8 -*-
import io, shutil

p = r'C:\Users\hzy\mcstudio\probe-mod\src\main\java\com\example\mcdevprobe\ClientProbe.java'
s = io.open(p, encoding='utf-8').read()
shutil.copyfile(p, p + '.bak')

old = '''            net.minecraft.client.KeyMapping km =
                    (button == 0) ? mc.options.keyAttack : mc.options.keyUse;
            km.setDown(down);
            return null;'''
new = '''            net.minecraft.client.KeyMapping km =
                    (button == 0) ? mc.options.keyAttack : mc.options.keyUse;
            km.setDown(down);
            // 1.20 的主循环用 consumeClick() 取点击：只 setDown 不会产生一次"点击"，
            // 世界里右键/左键就是空操作。这里补一次 click()（clickCount++）。
            if (down) {
                net.minecraft.client.KeyMapping.click(km.getKey());
            } else {
                net.minecraft.client.KeyMapping.release(km.getKey());
            }
            return null;'''
assert old in s, 'pattern not found'
s = s.replace(old, new, 1)
io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('probe patched')
