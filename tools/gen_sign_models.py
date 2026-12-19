# -*- coding: utf-8 -*-
"""按牌面比例生成路牌/海报牌模型（big_54 / big_43 / poster2_<L>_<R>）。

用户 2026-12-15 需求：
  - 每块海报牌（双面牌左右两侧可不同）各自有一个比例：6:4（默认）/5:4/4:3
  - **牌面高度不变**，比例变了只改牌面的长度（X 方向宽度）
  - 背面的**竖杆和扣件数量**、**横杆长度**要随之变化

原模型 big.obj 的牌面：X ∈ [-6.75, -0.75]（宽 6.0），Y ∈ [6.5, 10.5]（高 4.0） → 6:4 ✓

分类（用面来分，避免上一版按顶点平移把长面拉断的坑）：
  - pole   : Y <= 6（底座 + 主杆下半）→ 原样
  - other  : 牌区右侧 X >= -0.6（主杆、加劲板等）→ 原样
  - slab   : 牌板本体（6 面：m_panel + 背面/上下/左右侧面）→ X 按宽度缩放（高不变）
  - bar    : 横杆（X 跨 > 2 的 48 面，分两段右端 R=-0.11 与 R=0.58）→ 右端不动、左端跟着牌左沿走
  - cap    : 横杆左端端盖（X 恒 = -6.62 的 24 面）→ 跟左沿走
  - station: 竖杆 + 3 个扣件（X 中心在 -6.25…-1.25，共 6 组，每组 66 面）→ 数量随宽度 N=round(W) 重排
"""
import io
import math

SRC = r'src\main\resources\assets\lupai\models\sign\big.obj'
OUTDIR = r'src\main\resources\assets\lupai\models\sign'

W0 = 6.0        # 原牌面宽
RIGHT = -0.75   # 牌面右沿（靠主杆一侧，固定不动）
H_TOP, H_BOT = 10.5, 6.5
STATION_C0 = -6.25   # 模板竖杆中心（6 个里的最左一个）
BAR_LEFT0 = -6.62    # 横杆/端盖最左端
BAR_RIGHTS = (-0.11, 0.58)   # 横杆两段的右端（不动）
SHIFT_DOUBLE = -0.5  # 双面牌：整块牌再往外挪 0.5（和原 poster2 一致）

# ---------------- 解析原模型 ----------------
vs, vts, vns, faces = [], [], [], []
mtl = None
for line in io.open(SRC, encoding='utf-8', errors='replace'):
    if line.startswith('v '):
        a = line.split(); vs.append((float(a[1]), float(a[2]), float(a[3])))
    elif line.startswith('vt '):
        a = line.split(); vts.append((float(a[1]), float(a[2])))
    elif line.startswith('vn '):
        a = line.split(); vns.append((float(a[1]), float(a[2]), float(a[3])))
    elif line.startswith('usemtl '):
        mtl = line.split()[1]
    elif line.startswith('f '):
        idx = []
        for tok in line.split()[1:]:
            p = tok.split('/')
            vi = int(p[0]) - 1
            ti = int(p[1]) - 1 if len(p) > 1 and p[1] else -1
            ni = int(p[2]) - 1 if len(p) > 2 and p[2] else -1
            idx.append((vi, ti, ni))
        faces.append((mtl, idx))

print('模板: v=%d vt=%d vn=%d f=%d' % (len(vs), len(vts), len(vns), len(faces)))


def classify(m, idx):
    """返回面类型：pole/other/slab/bar/cap/station"""
    xs = [vs[vi][0] for vi, ti, ni in idx]
    ys = [vs[vi][1] for vi, ti, ni in idx]
    zs = [vs[vi][2] for vi, ti, ni in idx]
    if max(ys) <= 6.0:
        return 'pole'
    mn, mx = min(xs), max(xs)
    if mn >= -0.6:
        return 'other'
    if min(zs) >= 0.119:
        return 'slab'
    if mx - mn > 2.0:
        return 'bar'
    if abs(mx - mn) < 1e-6 and abs(mx - BAR_LEFT0) < 0.05:
        return 'cap'
    return 'station'


# 预先分类
CLS = [classify(m, idx) for m, idx in faces]
from collections import Counter
print('分类:', dict(Counter(CLS)))

# 模板站（竖杆+扣件）的局部几何：相对 STATION_C0 的 X 偏移
station_faces = [faces[i] for i, c in enumerate(CLS) if c == 'station']
# 校验：6 组 → 396 面 / 66
print('station 面数:', len(station_faces), '（应为 6×66=396）')


def body_faces(W):
    """返回某个宽度 W 的「牌体」面列表：[(mtl, [(pos(x,y,z), uv(u,v), nrm)])]"""
    new_left = RIGHT - W
    k = W / W0
    out = []

    def emit(m, idx, xform):
        arr = []
        for vi, ti, ni in idx:
            p = vs[vi]
            np_ = xform(p)
            uv = vts[ti] if ti >= 0 else (0.0, 0.0)
            nn = vns[ni] if ni >= 0 else (0.0, 0.0, 0.0)
            arr.append((np_, uv, nn))
        out.append((m, arr))

    # 站位置：N = round(W)，从 新左沿+0.5 到 右沿-0.5 等距
    N = max(2, int(round(W)))
    centers = [new_left + 0.5 + i * (W - 1.0) / (N - 1) for i in range(N)]

    for i, (m, idx) in enumerate(faces):
        c = CLS[i]
        if c in ('pole', 'other'):
            continue                      # 固定件单独拼
        if c == 'slab':
            # 牌板：X 按宽度缩放（相对右沿），Y/Z 不变
            emit(m, idx, lambda p, kk=k: (RIGHT + (p[0] - RIGHT) * kk, p[1], p[2]))
        elif c == 'bar':
            xs = [vs[vi][0] for vi, ti, ni in idx]
            R = max(xs)
            # 右端 R 不动，左端从 BAR_LEFT0 移到 新左沿+0.13
            left_new = new_left + 0.13
            f = (left_new - R) / (BAR_LEFT0 - R)
            emit(m, idx, lambda p, RR=R, ff=f: (RR + (p[0] - RR) * ff, p[1], p[2]))
        elif c == 'cap':
            emit(m, idx, lambda p: (new_left + 0.13, p[1], p[2]))
        elif c == 'station':
            # 模板：只取中心在 STATION_C0 的那一组，其余组丢掉（用模板重排）
            xs = [vs[vi][0] for vi, ti, ni in idx]
            if not (STATION_C0 - 0.15) <= min(xs) and max(xs) <= (STATION_C0 + 0.15):
                continue
            # ⚠ 上面条件写错了也要稳妥：直接用中心判断
            c0 = (min(xs) + max(xs)) / 2.0
            if abs(c0 - STATION_C0) > 0.05:
                continue
            for ctr in centers:
                dx = ctr - STATION_C0
                emit(m, idx, lambda p, d=dx: (p[0] + d, p[1], p[2]))
    return out


def write_obj(path, faces_list, header_lines):
    """faces_list: [(mtl, [(pos, uv, nrm)])]；顶点去重（按坐标/uv/normal 四舍五入）"""
    vmap, tmap, nmap = {}, {}, {}
    vlist, tlist, nlist = [], [], []
    out_faces = []
    for m, arr in faces_list:
        ids = []
        for (p, uv, n) in arr:
            key = (round(p[0], 5), round(p[1], 5), round(p[2], 5))
            if key not in vmap:
                vmap[key] = len(vlist) + 1
                vlist.append(p)
            ki = vmap[key]
            tk = (round(uv[0], 5), round(uv[1], 5))
            if tk not in tmap:
                tmap[tk] = len(tlist) + 1
                tlist.append(uv)
            ti = tmap[tk]
            nk = (round(n[0], 4), round(n[1], 4), round(n[2], 4))
            if nk not in nmap:
                nmap[nk] = len(nlist) + 1
                nlist.append(n)
            ni = nmap[nk]
            ids.append((ki, ti, ni))
        out_faces.append((m, ids))

    lines = list(header_lines)
    lines.append('mtllib lupai_big.mtl')
    for p in vlist:
        lines.append('v %.5f %.5f %.5f' % (p[0], p[1], p[2]))
    for uv in tlist:
        lines.append('vt %.5f %.5f' % (uv[0], uv[1]))
    for n in nlist:
        lines.append('vn %.5f %.5f %.5f' % (n[0], n[1], n[2]))
    cur = None
    for m, ids in out_faces:
        if m != cur:
            lines.append('usemtl %s' % m); cur = m
        parts = []
        for vi, ti, ni in ids:
            parts.append('%d/%d/%d' % (vi, ti, ni))
        lines.append('f ' + ' '.join(parts))
    io.open(path, 'w', encoding='utf-8').write('\n'.join(lines) + '\n')
    return len(vlist), len(out_faces)


def fixed_faces():
    """主杆/底座/加劲板：原样（不含牌体）"""
    out = []
    for i, (m, idx) in enumerate(faces):
        if CLS[i] in ('pole', 'other'):
            arr = []
            for vi, ti, ni in idx:
                arr.append((vs[vi], vts[ti] if ti >= 0 else (0.0, 0.0),
                            vns[ni] if ni >= 0 else (0.0, 0.0, 0.0)))
            out.append((m, arr))
    return out


def shift_x(faces_list, dx):
    return [(m, [((p[0] + dx, p[1], p[2]), uv, n) for p, uv, n in arr])
            for m, arr in faces_list]


def mirror_x(faces_list):
    """X -> -X 镜像：法线 x 取反、UV u -> 1-u、面顶点顺序反转、m_panel -> m_panel_r"""
    out = []
    for m, arr in faces_list:
        a2 = [((-p[0], p[1], p[2]), (1.0 - uv[0], uv[1]), (-n[0], n[1], n[2]))
              for p, uv, n in arr]
        a2.reverse()
        out.append(('m_panel_r' if m == 'm_panel' else m, a2))
    return out


RATIOS = [(0, '64', 6.0), (1, '54', 5.0), (2, '43', 4.0 * 4.0 / 3.0)]
# 4:3 → 宽:高 = 4:3 → 高 4.0 宽 16/3 ≈ 5.3333

# ---------------- 单面：big(64 已有) / big_54 / big_43 ----------------
fixed = fixed_faces()
for code, tag, W in RATIOS:
    if tag == '64':
        continue  # big.obj 已经是 6:4
    faces_list = fixed + body_faces(W)
    nv, nf = write_obj('%s\\big_%s.obj' % (OUTDIR, tag), faces_list,
                       ['# 单面路牌/海报牌 %.1f:4 变体（高 4.0 不变，宽 %.3f）' % (W * 4 / 4, W),
                        '# 由 big.obj 按比例生成，见 tools/gen_sign_models.py'])
    print('big_%s.obj: 顶点 %d 面 %d' % (tag, nv, nf))

# ---------------- 双面：poster2_<L>_<R>.obj（9 种组合） ----------------
for codeL, tagL, WL in RATIOS:
    for codeR, tagR, WR in RATIOS:
        left = shift_x(body_faces(WL), SHIFT_DOUBLE)
        right = mirror_x(shift_x(body_faces(WR), SHIFT_DOUBLE))
        faces_list = fixed + left + right
        name = 'poster2_%s_%s.obj' % (tagL, tagR)
        nv, nf = write_obj('%s\\%s' % (OUTDIR, name), faces_list,
                           ['# 双面海报牌 左 %s 右 %s（整块牌外移 %.1f 格，镜像另一半）' % (tagL, tagR, SHIFT_DOUBLE),
                            '# 由 big.obj 按比例生成，见 tools/gen_sign_models.py'])
        print('%s: 顶点 %d 面 %d' % (name, nv, nf))

print('完成')
