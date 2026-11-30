# -*- coding: utf-8 -*-
import io

p = r'C:\Users\hzy\mcstudio\HZY Road Signs\src\main\java\com\hzy\lupai\client\SignDataProvider.java'
s = io.open(p, encoding='utf-8').read()

old_big = '"big|L20|' 
assert old_big in s
s = s.replace(old_big, '"big|L21|', 1)

old_small = 'String key = "small|L4|" + theme + "\\u0001" + fCn + "\\u0001" + eastWest;'
new_small = 'String key = "small|L5|" + theme + "\\u0001" + fCn + "\\u0001" + fEn + "\\u0001" + eastWest;'
assert old_small in s, 'small key pattern not found'
s = s.replace(old_small, new_small, 1)

io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('big L21:', '"big|L21|' in s)
print('small L5 + en:', '"small|L5|' in s and 'fEn + "\\u0001"' in s)
