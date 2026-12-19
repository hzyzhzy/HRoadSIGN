"""方向验证：左栏/右栏写的路名，几何上是否真在「菱形那条路往左/往右」的方向。

对每个面板：
  1. 找到该路口中心 (jx, jz) 和本路驶出方向 deg，以及牌面上左右栏写的「路名/距离」
  2. 该路名在路网里可能有多个段 —— 不能只看离路口最近的那一段：
     牌面写「东方红路 400m」指的是 400 米外的那个交叉，而最近的一段可能只有 12m
     （那是本路自己在本路口的延续段），拿它验证必然误判。
  3. 正确判据：在「距离与牌面距离接近」的候选里，只要存在一个端点/中点的方位
     落在该侧的扇区内（左 -140~-40 / 右 40~140，相对本路驶出方向），就算正确。
"""
import re, json, math, collections, sys

dump_path, net_path = sys.argv[1], sys.argv[2]
d = json.load(open(net_path, encoding='utf-8'))
nodes = {n['id']: n for n in d['nodes']}
segs = d['segments']


def degb(ax, az, bx, bz):
    return (math.degrees(math.atan2(bx - ax, -(bz - az))) + 360) % 360


def candidates(name, jx, jz):
    """该路名所有段的两端 + 中点，各自从路口看出去的 (方位角, 距离)"""
    out = []
    for s in segs:
        if (s.get('name') or '') != name:
            continue
        a, b = nodes.get(s['from']), nodes.get(s['to'])
        if not a or not b:
            continue
        for x, z in ((a['x'], a['z']), (b['x'], b['z']),
                     ((a['x'] + b['x']) / 2.0, (a['z'] + b['z']) / 2.0)):
            dd = math.hypot(x - jx, z - jz)
            out.append((degb(jx, jz, x, z), dd))
    return out


lines = open(dump_path, encoding='utf-8-sig', errors='replace').read().splitlines()
head_re = re.compile(r'=== 路口 \((-?\d+),(-?\d+)\)')
# ⚠ 路名可能带空格（「G1 首都高速」），\S+ 会截断成「G1」→ 假阳性
panel_re = re.compile(
    r'面板\[(.)\] deg=(-?\d+)\s+本路=(.*?)\s+菱形=(.*?)\s+左=(.*?)\s+右=(.*?)\s*$')

jx = jz = None
bad = []
total = 0
for ln in lines:
    hm = head_re.search(ln)
    if hm:
        jx, jz = int(hm.group(1)), int(hm.group(2))
        continue
    pm = panel_re.search(ln)
    if not pm or jx is None:
        continue
    total += 1
    hd, deg, cur, cross, left, right = pm.groups()
    deg = int(deg)

    def split(v):
        if v in ('(空)',):
            return '', 0
        if '/' in v:
            a, b = v.rsplit('/', 1)
            try:
                return a, int(b)
            except ValueError:
                return a, 0
        return v, 0

    for tag, raw, lo, hi in (('左', left, -140, -40), ('右', right, 40, 140)):
        name, want = split(raw)
        if not name:
            continue
        cands = candidates(name, jx, jz)
        if not cands:
            bad.append((f'({jx},{jz})', hd, deg, cur, f'{tag}={name}',
                        '路网中找不到该路名', '无法验证'))
            continue
        # 优先只看「和牌面距离对得上」的候选；找不到再退回全部。
        # ⚠ 容差给 ±100%：牌面距离是从路口中心起算的，而路网里同名的段可能有一大串，
        #   取到的那一段在距离上本来就会有偏差。只给 ±50% 会把「同一条路更近的那一段」
        #   排除掉，于是判成「该路段在反方向」—— 属于判据自己制造出来的假阳性。
        if want > 0:
            tol = max(want * 1.0, 150)
            near = [c for c in cands if abs(c[1] - want) <= tol]
            use = near if near else cands
        else:
            use = cands
        ok = False
        for sd, dist in use:
            rel = ((sd - deg + 180) % 360 + 360) % 360 - 180
            if lo <= rel <= hi:
                ok = True
                break
        if not ok:
            if want > 0:
                sd, dist = min(use, key=lambda c: abs(c[1] - want))
            else:
                sd, dist = min(use, key=lambda c: c[1])
            rel = ((sd - deg + 180) % 360 + 360) % 360 - 180
            bad.append((f'({jx},{jz})', hd, deg, cur, f'{tag}={name}/{want}',
                        f'最近候选方位{sd:.0f}° rel={rel:+.0f}° 距路口{dist:.0f}m',
                        '应在%s侧' % tag))

print('检查面板数: %d' % total)
print('方向错位: %d 处' % len(bad))
for b in bad[:15]:
    print('  ', b)
