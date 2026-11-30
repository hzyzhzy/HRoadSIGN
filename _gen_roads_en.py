# -*- coding: utf-8 -*-
"""从 howtogo 数据里提取全部路名，生成英文名表（写进 mod 资源）。

规则（优先级从高到低）：
  1. 环线：<方位><数字>环[辅路]  -> North 2nd Ring / East 5th Ring Aux. Rd.
  2. 其它：拼音连写 + 道路类型后缀
输出：src/main/resources/assets/lupai/roads_en.json
"""
import io, json, re

from pypinyin import lazy_pinyin

SRC = r'C:\minecraftje\.minecraft\versions\HZYMTR\config\howtogo\mp_hzymtr.space\minecraft_overworld.json'
OUT = r'C:\Users\hzy\mcstudio\HZY Road Signs\src\main\resources\assets\lupai\roads_en.json'

raw = io.open(SRC, encoding='utf-8').read()
names = {n.strip() for n in re.findall(r'"name"\s*:\s*"([^"]+)"', raw) if n.strip()}
print('路名总数', len(names))

DIR = {'北': 'North', '南': 'South', '东': 'East', '西': 'West'}
CN_NUM = {'一': 1, '二': 2, '三': 3, '四': 4, '五': 5,
          '六': 6, '七': 7, '八': 8, '九': 9, '十': 10}
RING = re.compile(r'^([北南东西])([一二三四五六七八九十]+)环(辅路|互通|环岛|枢纽)?$')

SUFFIX = [
    ('大道', 'Ave.'),
    ('环岛', 'Ring'),
    ('辅路', 'Aux. Rd.'),
    ('高速', 'Expy.'),
    ('广场', 'Sq.'),
    ('公园', 'Park'),
    ('隧道', 'Tunnel'),
    ('大桥', 'Bridge'),
    ('大路', 'Rd.'),
    ('路', 'Rd.'),
    ('街', 'St.'),
    ('巷', 'Ln.'),
    ('弄', 'Ln.'),
    ('桥', 'Bridge'),
    ('道', 'Rd.'),
]

ORD = {1: 'st', 2: 'nd', 3: 'rd'}


def ordinal(n: int) -> str:
    if 11 <= n % 100 <= 13:
        return str(n) + 'th'
    return str(n) + ORD.get(n % 10, 'th')


def to_en(cn: str) -> str:
    m = RING.match(cn)
    if m:
        d = DIR[m.group(1)]
        digits = m.group(2)
        if len(digits) == 1:
            n = CN_NUM[digits]
        else:
            # 「十二」这种：十X 或 XY
            n = 0
            for c in digits:
                v = CN_NUM.get(c, 0)
                n = n * 10 + v if v < 10 else n + 10
        out = d + ' ' + ordinal(n) + ' Ring'
        extra = {'辅路': ' Aux. Rd.', '互通': ' Interchange', '枢纽': ' Hub', '环岛': ''}
        if m.group(3):
            out += extra.get(m.group(3), '')
        return out

    suf_en = ''
    body = cn
    for suf, en in SUFFIX:
        if cn.endswith(suf):
            suf_en = en
            body = cn[: -len(suf)]
            break
    if not body:
        body = cn
        suf_en = ''
    joined = ''.join(lazy_pinyin(body)).capitalize()
    if not joined:
        return cn
    return joined + (' ' + suf_en if suf_en else '')


out = {}
for n in sorted(names):
    if re.search(r'[A-Za-z0-9]', n):
        continue
    out[n] = to_en(n)

io.open(OUT, 'w', encoding='utf-8', newline='\n').write(
    json.dumps(out, ensure_ascii=False, indent=1, sort_keys=True) + '\n')
print('写入', OUT, len(out), '条')
for k in ['北二环辅路', '东方红路', '沿江北路', '车站路', '中央北路', '高穗大道',
          '南三环', '西四环', '东五环辅路']:
    print(' ', k, '->', out.get(k, '(数据里没有)'))
