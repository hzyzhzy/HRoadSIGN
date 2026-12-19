"""按 AGENTS.md 第 5 节的语义，对全部路口做规则核对。

语义（第 2/3 节）：
  cross(菱形)  = 本路口横穿过去那条路，不能是本路
  left/right   = 沿菱形那条路往左/往右，遇到的第一个交叉（不能是本路/菱形）
  front        = 沿本路往前，第一个交叉，距离 >= 50
"""
import re, json, math, collections, sys

dump_path = sys.argv[1]
net_path = sys.argv[2]

# ---- 路网 ----
d = json.load(open(net_path, encoding='utf-8'))
nodes = {n['id']: n for n in d['nodes']}
segs = d['segments']

def base(n):
    s = (n or '').strip()
    for c in "东西南北中":
        s = s.replace(c, "")
    s = s.replace("辅路", "").replace("辅道", "")
    for suf in ("大道", "大街", "公路", "道路", "路", "街", "道", "桥", "巷", "胡同"):
        if s.endswith(suf):
            s = s[:-len(suf)]
            break
    return s.strip()

# ---- 解析 dump ----
# ⚠ 路名里可能带空格（实测「G1 首都高速」「G2 首都高速」），用 \S+ 会把名字截成「G1」，
#   于是「路名在路网中不存在」全部变成假阳性。这里一律用非贪婪 .*? 吃到下一个字段标记前。
lines = open(dump_path, encoding='utf-8-sig', errors='replace').read().splitlines()
panel_re = re.compile(
    r'面板\[(.)\] deg=(-?\d+)\s+本路=(.*?)\s+菱形=(.*?)\s+左=(.*?)\s+右=(.*?)\s*$')
sub_re = re.compile(r'前方=(.*?)\s*\|\s*底部白条=(.*)$')

panels = []
i = 0
while i < len(lines):
    m = panel_re.search(lines[i])
    if m:
        hd, deg, cur, cross, left, right = m.groups()
        front = '(空)'
        if i + 1 < len(lines):
            s2 = sub_re.search(lines[i + 1])
            if s2:
                front = s2.group(1)
        def clean(v):
            return '' if v in ('(空)', None) else v
        def name_of(v):
            return clean(v).split('/')[0]
        panels.append({
            'heading': hd, 'deg': int(deg),
            'cur': clean(cur), 'cross': name_of(cross),
            'left': name_of(left), 'right': name_of(right),
            'front': name_of(front), 'front_dist': (front.split('/')[1] if '/' in front else None),
        })
    i += 1

print('面板总数: %d' % len(panels))
issues = collections.defaultdict(list)

for p in panels:
    cur, cross, left, right, front = p['cur'], p['cross'], p['left'], p['right'], p['front']
    # 1) 菱形不能是本路
    if cross and base(cross) == base(cur):
        issues['菱形=本路'].append((p['heading'], cur, cross))
    # 2) 左/右不能是本路
    for tag, v in (('左', left), ('右', right)):
        if v and base(v) == base(cur):
            issues['%s=本路' % tag].append((p['heading'], cur, v))
        if v and cross and base(v) == base(cross):
            issues['%s=菱形' % tag].append((p['heading'], cur, cross, v))
    # 3) 左/右栏不应有自己的名字在区段外（只做存在性检查）
    for tag, v in (('左', left), ('右', right)):
        if v and not any((s.get('name') or '') == v for s in segs):
            issues['%s栏路名在路网中不存在' % tag].append((p['heading'], cur, v))
    # 4) 前方距离 < 50
    if p['front_dist'] and p['front_dist'].lstrip('-').isdigit() and int(p['front_dist']) < 50:
        issues['前方距离<50'].append((p['heading'], cur, front, p['front_dist']))
    # 5) 同一面板内路名重复
    vals = [v for v in (cur, cross, left, right, front) if v]
    c = collections.Counter(base(v) for v in vals)
    for k, n in c.items():
        if n > 1:
            issues['同面板重复'].append((p['heading'], cur, k, n))

if not issues:
    print('\n未发现违反语义的项')
for k, v in issues.items():
    print('\n【%s】%d 处' % (k, len(v)))
    for item in v[:8]:
        print('   ', item)
