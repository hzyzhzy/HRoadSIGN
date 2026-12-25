"""把道路标牌原模型拆成底座 / 杆身 / 顶盖 / 单扣环 / 单层背杆，供动态布局复用原贴图。"""
from pathlib import Path
from collections import defaultdict
import sys

ROOT = Path(__file__).resolve().parents[1]
DIR = ROOT / 'src/main/resources/assets/lupai/models/road_sign'


def read_obj(path):
    verts, vts, vns = [], [], []
    faces = []
    for line in path.read_text(encoding='utf8').splitlines():
        a = line.split()
        if not a:
            continue
        if a[0] == 'v':
            verts.append(tuple(float(x) for x in a[1:4]))
        elif a[0] == 'vt':
            vts.append(tuple(float(x) for x in a[1:3]))
        elif a[0] == 'vn':
            vns.append(tuple(float(x) for x in a[1:4]))
        elif a[0] == 'f':
            f = []
            for t in a[1:]:
                p = t.split('/')
                f.append((int(p[0]) - 1, int(p[1]) - 1 if len(p) > 1 and p[1] else -1,
                          int(p[2]) - 1 if len(p) > 2 and p[2] else -1))
            faces.append(f)
    return verts, vts, vns, faces


def write_obj(path, src, selected, shift=(0, 0, 0), title='split'):
    verts, vts, vns, _ = src
    vm, tm, nm = {}, {}, {}
    out = [f'# {title} (extracted from ylupai2, keep original UV/normals)']
    body = []

    def remap(table, pool, idx, values):
        if idx < 0:
            return -1
        if idx not in table:
            table[idx] = len(table)
            pool.append(tuple(x + d for x, d in zip(values[idx], shift))) if pool is verts_pool else pool.append(values[idx])
        return table[idx] + 1

    verts_pool, vt_pool, vn_pool = [], [], []
    for fi in selected:
        face = []
        for v, t, n in src[3][fi]:
            vi = remap(vm, verts_pool, v, verts)
            ti = remap(tm, vt_pool, t, vts)
            ni = remap(nm, vn_pool, n, vns)
            face.append(f'{vi}/{ti}/{ni}')
        body.append('f ' + ' '.join(face))
    for p in verts_pool:
        out.append('v %.6f %.6f %.6f' % p)
    for p in vt_pool:
        out.append('vt %.6f %.6f' % p)
    for p in vn_pool:
        out.append('vn %.6f %.6f %.6f' % p)
    out.append('usemtl body')
    out.extend(body)
    path.write_text('\n'.join(out) + '\n', encoding='ascii')
    print(path.name, len(selected), 'faces', len(verts_pool), 'vertices')


def main():
    sk = read_obj(DIR / 'ylupai2_skeleton.obj')
    verts, _, _, faces = sk
    base, shaft, cap = [], [], []
    clamp_groups = []
    for i, f in enumerate(faces):
        pts = [verts[v] for v, _, _ in f]
        ys = [p[1] for p in pts]
        if max(ys) <= 0.32:
            base.append(i)
        elif min(ys) <= 0.001 and max(ys) >= 3.20:
            shaft.append(i)
        elif min(ys) >= 3.18:
            cap.append(i)
    # 扣环按共享顶点连成的 52 面整体取，不能把同高度的单面背杆碎片一起搬走。
    parent = {}

    def root(x):
        parent.setdefault(x, x)
        while parent[x] != x:
            parent[x] = parent[parent[x]]
            x = parent[x]
        return x

    for f in faces:
        a = root(f[0][0])
        for v, _, _ in f[1:]:
            parent[root(v)] = a
    groups = defaultdict(list)
    for i, f in enumerate(faces):
        groups[root(f[0][0])].append(i)
    clamps = [ids for ids in groups.values() if len(ids) == 52
              and 3.07 <= min(verts[v][1] for i in ids for v, _, _ in faces[i])]
    assert len(clamps) == 1
    clamp = max(clamps, key=lambda ids: min(verts[v][1] for i in ids for v, _, _ in faces[i]))
    assert len(base) == 78 and len(shaft) == 36 and len(cap) == 18, (len(base), len(shaft), len(cap))
    cy = (min(verts[v][1] for f in faces_for(clamp, faces) for v, _, _ in f) +
          max(verts[v][1] for f in faces_for(clamp, faces) for v, _, _ in f)) / 2
    write_obj(DIR / 'ylupai2_base.obj', sk, base, title='base')
    write_obj(DIR / 'ylupai2_shaft.obj', sk, shaft, title='shaft')
    write_obj(DIR / 'ylupai2_cap.obj', sk, cap, title='cap')
    write_obj(DIR / 'ylupai2_clamp.obj', sk, clamp, shift=(0, -cy, 0), title='clamp centered at y=0')
    bars = read_obj(DIR / 'ylupai2_bars.obj')
    # 原模型最上面一层背杆：两个盒体共 8 面，居中后可按牌宽横向缩放。
    bv = bars[0]
    top = [i for i, f in enumerate(bars[3]) if min(bv[v][1] for v, _, _ in f) >= 3.09]
    assert len(top) == 8, len(top)
    pts = [bv[v] for i in top for v, _, _ in bars[3][i]]
    cx = (min(p[0] for p in pts) + max(p[0] for p in pts)) / 2
    rcy = (min(p[1] for p in pts) + max(p[1] for p in pts)) / 2
    write_obj(DIR / 'ylupai2_rail.obj', bars, top, shift=(-cx, -rcy, 0), title='single rail centered')
    print('clamp center', cy, 'rail center', cx, rcy)


def faces_for(indices, faces):
    return [faces[i] for i in indices]


if __name__ == '__main__':
    main()
