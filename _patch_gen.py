# -*- coding: utf-8 -*-
import io, re

p = r'C:\Users\hzy\mcstudio\HZY Road Signs\_gen_roads_en.py'
s = io.open(p, encoding='utf-8').read()

old = "RING = re.compile(r'^([北南东西])([一二三四五六七八九十]+)环(辅路)?$')"
new = "RING = re.compile(r'^([北南东西])([一二三四五六七八九十]+)环(辅路|互通|环岛|枢纽)?$')"
assert old in s, s[s.index('RING ='):s.index('RING =') + 120]
s = s.replace(old, new, 1)

old2 = """        out = d + ' ' + ordinal(n) + ' Ring'
        if m.group(3):
            out += ' Aux. Rd.'
        return out"""
new2 = """        out = d + ' ' + ordinal(n) + ' Ring'
        extra = {'辅路': ' Aux. Rd.', '互通': ' Interchange', '枢纽': ' Hub', '环岛': ''}
        if m.group(3):
            out += extra.get(m.group(3), '')
        return out"""
if old2 in s:
    s = s.replace(old2, new2, 1)

io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('patched ok')
