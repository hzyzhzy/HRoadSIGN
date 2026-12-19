# -*- coding: utf-8 -*-
"""① 按 LabPBR 规范重写 _s 的 alpha：255=不发光，254=100% 发光（仅黄灯）；
② 重画诱导标箭头贴图（64x64，清晰的三重箭头），并把 7 个 chevron 模型的牌面正面
   改成单独材质 arrow + 整张 UV；③ 生成箭头贴图。

⚠ 已被取代，勿再运行：本脚本选中的是背面 f036（法线 -Z、z=0.031），玩家看不到；
   正面是 f038（+Z、z=0.062）。现在改由 tools/fix_chevron_front_face.py + gen_arrow_prism_pbr.py 处理。
"""
import io, os, json
import numpy as np
from PIL import Image, ImageDraw

T = r'src\main\resources\assets\lupai\textures\decor'
D = r'src\main\resources\assets\lupai\models\decor'

# ---------- ① _s alpha ----------
def fix_s(base_name, s_name, keep_yellow):
    base = np.asarray(Image.open(os.path.join(T, base_name)).convert('RGBA')).astype(int)
    s = np.asarray(Image.open(os.path.join(T, s_name)).convert('RGBA')).copy()
    h, w = s.shape[:2]
    alpha = np.full((h, w), 255, dtype=np.uint8)   # 255 = 不发光
    if keep_yellow:
        yel = (base[..., 0] > 100) & (base[..., 1] > 80) & (base[..., 2] < 80) & (base[..., 3] > 20)
        alpha[yel] = 254                            # 254 = 100% 发光
    s[..., 3] = alpha
    Image.fromarray(s.astype(np.uint8), 'RGBA').save(os.path.join(T, s_name))
    print('%-16s 发光像素: %d（alpha=254）' % (s_name, int((alpha == 254).sum())))


fix_s('langan.png', 'langan_s.png', True)
fix_s('langan10.png', 'langan10_s.png', False)
fix_s('langan11.png', 'langan11_s.png', False)
fix_s('lupai1.png', 'lupai1_s.png', False)
fix_s('lupai2.png', 'lupai2_s.png', False)


# ---------- ③ 箭头贴图 ----------
def make_arrow(name, bg, fg):
    im = Image.new('RGBA', (64, 64), bg + (255,))
    d = ImageDraw.Draw(im)
    # 三重箭头
    w = 7
    for i, x in enumerate((4, 21, 38)):
        if name.startswith('arrow_right'):
            pts = [(x, 8), (x + 14, 32), (x, 56)]
        else:
            pts = [(x + 14, 8), (x, 32), (x + 14, 56)]
        d.line(pts, fill=fg + (255,), width=w, joint='curve')
    im.save(os.path.join(T, name + '.png'))
    print('arrow tex', name)


GREEN = (6, 105, 55)
GOLD = (174, 141, 0)
make_arrow('arrow_right_green', GREEN, (245, 245, 245))
make_arrow('arrow_left_green', GREEN, (245, 245, 245))
make_arrow('arrow_right_gold', GOLD, (20, 20, 20))
make_arrow('arrow_left_gold', GOLD, (20, 20, 20))

# ---------- ② 修改 7 个诱导标 OBJ：正面牌面 → 材质 arrow + 整张图 UV ----------
# id → (arrow texture)
ARROW = {
    'chevron_bent_left': 'arrow_left_green',
    'chevron_bent_right': 'arrow_right_green',
    'chevron_straight_right': 'arrow_right_green',
    'chevron_straight_left': 'arrow_left_green',
    'chevron_bent_right_rev': 'arrow_right_green',
    'chevron_straight_left_s': 'arrow_left_gold',
    'chevron_straight_right_s': 'arrow_right_gold',
}

for mid, atex in ARROW.items():
    p = os.path.join(D, mid + '.obj')
    lines = io.open(p, encoding='utf-8', errors='replace').read().splitlines()
    V = []; VT = []
    for l in lines:
        if l.startswith('v '):
            a = l.split(); V.append((float(a[1]), float(a[2]), float(a[3])))
        elif l.startswith('vt '):
            a = l.split(); VT.append((float(a[1]), float(a[2])))
    # 找牌面正面：面积最大的面
    best = None; bestA = 0
    for i, l in enumerate(lines):
        if not l.startswith('f '): continue
        ids = [t.split('/') for t in l.split()[1:]]
        pts = [V[int(q[0]) - 1] for q in ids]
        # 用 XY 投影面积
        A = 0.0
        for k in range(1, len(pts) - 1):
            ax, ay = pts[k][0] - pts[0][0], pts[k][1] - pts[0][1]
            bx, by = pts[k + 1][0] - pts[0][0], pts[k + 1][1] - pts[0][1]
            A += abs(ax * by - ay * bx) * 0.5
        if A > bestA:
            bestA = A; best = i
    l = lines[best]
    ids = [t.split('/') for t in l.split()[1:]]
    pts = [V[int(q[0]) - 1] for q in ids]
    xs = [q[0] for q in pts]; ys = [q[1] for q in pts]
    xmin, xmax = min(xs), max(xs); ymin, ymax = min(ys), max(ys)
    # 新 vt：按顶点位置算 uv（u: 左0右1；v: 上0下1 → 贴图行 = v*H）
    new_ids = []
    for q in ids:
        x, y, z = V[int(q[0]) - 1]
        u = (x - xmin) / (xmax - xmin)
        v = (ymax - y) / (ymax - ymin)
        VT.append((u, v))
        new_ids.append('%s/%d/%s' % (q[0], len(VT), q[2]) if len(q) > 2 and q[2] else '%s/%d' % (q[0], len(VT)))
    lines[best] = 'f ' + ' '.join(new_ids)
    # 插入 usemtl arrow 行（在该面之前），并在面后恢复原材质
    lines.insert(best, 'usemtl arrow')
    # 恢复材质：找插入后的下一处 usemtl 之前 ... 简单：在面后插入 usemtl <原来的材质>
    # 原材质 = 该面前最近一个 usemtl
    orig = None
    for k in range(best - 1, -1, -1):
        if lines[k].startswith('usemtl'):
            orig = lines[k].split()[1]; break
    lines.insert(best + 2, 'usemtl ' + (orig if orig else 'none'))
    # 写回：追加新 vt 到 vt 块末尾（放在第一个 f 之前）
    # 找最后一行 vt 之后插入新 vt（新追加的从原 VT 数开始）
    # 重新构造：先拼原文本（不含新追加的 vt），再在最后一个 vt 行后插入新的 vt 行
    txt = io.open(p, encoding='utf-8', errors='replace').read()
    n_old = sum(1 for l2 in txt.splitlines() if l2.startswith('vt '))
    new_vt_lines = ['vt %.5f %.5f' % (VT[k][0], VT[k][1]) for k in range(n_old, len(VT))]
    out_lines = []
    inserted = False
    for l2 in lines:
        out_lines.append(l2)
    # 在最后一个 vt 行之后插入新 vt
    last_vt = max(i for i, l2 in enumerate(out_lines) if l2.startswith('vt '))
    out_lines[last_vt + 1:last_vt + 1] = new_vt_lines
    io.open(p, 'w', encoding='utf-8', newline='\n').write('\n'.join(out_lines) + '\n')
    print('%-26s 正面牌面 f#%d 面积 %.2f → arrow 材质 / %s' % (mid, best, bestA, atex))

# 记录映射给 Java 用
print('ARROWMAP', json.dumps(ARROW))
