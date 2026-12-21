"""生成中国结灯杆装饰资产：复制交通灯杆底模，另生成挂架/灯臂 OBJ、中国结贴图和物品图标。"""
from pathlib import Path
import math
from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parents[1]
A = ROOT / 'src/main/resources/assets/lupai'
MODELS = A / 'models/decor'
TEX = A / 'textures/decor'
ITEM = A / 'textures/item'


def make_knot():
    ss = 4
    W, H = 256, 512
    im = Image.new('RGBA', (W * ss, H * ss), (0, 0, 0, 0))
    d = ImageDraw.Draw(im)
    red = (198, 28, 36, 255); dark = (124, 12, 22, 255); hi = (250, 74, 76, 255); gold = (231, 176, 72, 255)

    def pts(seq):
        return [(int(x * ss), int(y * ss)) for x, y in seq]

    def line(seq, fill, width, closed=False):
        p = pts(seq + ([seq[0]] if closed else []))
        d.line(p, fill=fill, width=int(width * ss), joint='curve')
        r = width * ss / 2
        for x, y in p:
            d.ellipse((x - r, y - r, x + r, y + r), fill=fill)

    def ring(cx, cy, rx, ry, fill, width):
        box = [(cx - rx) * ss, (cy - ry) * ss, (cx + rx) * ss, (cy + ry) * ss]
        d.ellipse(box, outline=fill, width=int(width * ss))

    def rrect(x0, y0, x1, y1, r, fill):
        d.rounded_rectangle((x0 * ss, y0 * ss, x1 * ss, y1 * ss), r * ss, fill=fill)

    # 顶部挂环与束口
    ring(128, 20, 11, 12, dark, 8); ring(128, 20, 11, 12, red, 6)
    rrect(119, 29, 137, 49, 4, dark); rrect(121, 31, 135, 47, 3, red)
    line([(122, 34), (122, 44)], hi, 2)
    # 两侧耳环
    for cx in (34, 222):
        ring(cx, 140, 26, 19, dark, 11); ring(cx, 140, 26, 19, red, 8)
        d.arc(((cx - 22) * ss, (140 - 15) * ss, (cx + 22) * ss, (140 + 15) * ss), 200, 330, fill=hi, width=2 * ss)
    # 主体盘长结：三层菱形轮廓 + 中央交织方格
    for r, col, w in [(72, dark, 12), (72, red, 8), (57, dark, 10), (57, red, 7), (42, dark, 9), (42, red, 6)]:
        poly = [(128, 140 - r), (128 + r * 1.04, 140), (128, 140 + r), (128 - r * 1.04, 140)]
        line(poly, col, w, True)
    # 中心菱形交叉线（上下穿织）
    for k in (-1, 1):
        line([(128 - 42, 140 - k * 0), (128, 140)], red, 5)
    for dy in (-32, -16, 0, 16, 32):
        w = 36 - abs(dy) * 0.55
        for x in (108, 118, 128, 138, 148):
            if abs(x - 128) <= w:
                yy0 = 140 - max(8, 30 - abs(dy) * 0.35)
                rrect(x - 3, yy0, x + 3, 140 + (30 - abs(dy) * 0.35), 2, dark)
    for i, x in enumerate((108, 118, 128, 138, 148)):
        rrect(x - 3, 111 + (i % 2) * 2, x + 3, 169 - (i % 2) * 2, 3, red)
        line([(x - 1, 116), (x - 1, 164)], hi if i in (1, 3) else (228, 48, 54, 255), 1.6)
    for j, y in enumerate((112, 126, 140, 154, 168)):
        half = max(12, 34 - abs(y - 140) * 0.55)
        rrect(128 - half, y - 3, 128 + half, y + 3, 3, dark)
        rrect(128 - half + 2, y - 2, 128 + half - 2, y + 1, 2, red)
        line([(114, y - 1), (142, y - 1)], hi, 1.3)
    # 中央小结
    ring(128, 150, 8, 8, dark, 6); ring(128, 150, 8, 8, gold, 3)
    # 下方双环与束口
    ring(114, 247, 21, 16, dark, 10); ring(114, 247, 21, 16, red, 7)
    ring(142, 247, 21, 16, dark, 10); ring(142, 247, 21, 16, red, 7)
    rrect(118, 274, 138, 294, 4, dark); rrect(120, 276, 136, 291, 3, red)
    line([(122, 280), (122, 288)], hi, 2)
    # 双排流苏，每侧两条粗红穗，末端金线束口
    for cx in (90, 108, 148, 166):
        rrect(cx - 7, 292, cx + 7, 482, 5, dark)
        rrect(cx - 5, 294, cx + 5, 480, 4, red)
        line([(cx - 2, 300), (cx - 2, 472)], hi, 2.0)
        line([(cx + 3, 300), (cx + 3, 472)], (225, 43, 52, 255), 1.6)
        rrect(cx - 7, 470, cx + 7, 480, 2, gold)
        rrect(cx - 5, 480, cx + 5, 490, 3, red)
    # 顶部挂绳与底部小结连接线
    line([(128, 50), (128, 68)], red, 5)
    line([(128, 212), (128, 232)], red, 6)
    line([(128, 262), (128, 274)], red, 6)
    # 收尾轻微暗角描边
    im = im.resize((W, H), Image.Resampling.LANCZOS)
    im.save(TEX / 'festival_knot.png')


def make_lamp_mask():
    src = Image.open(A / 'textures/sign/light_lamp.png').convert('RGBA')
    import numpy as np
    a = np.asarray(src).copy()
    lum = a[..., :3].max(axis=2)
    out = np.zeros_like(a)
    out[..., :3] = (255, 240, 205)
    out[..., 3] = np.where(lum > 24, np.clip(lum * 1.4, 0, 255), 0).astype(np.uint8)
    Image.fromarray(out, 'RGBA').save(TEX / 'festival_lamp.png')


def make_icon():
    ss = 4
    im = Image.new('RGBA', (32 * ss, 32 * ss), (0, 0, 0, 0)); d = ImageDraw.Draw(im)
    def R(x0, y0, x1, y1, c, r=0):
        box = [x0 * ss, y0 * ss, x1 * ss, y1 * ss]
        if r: d.rounded_rectangle(box, r * ss, fill=c)
        else: d.rectangle(box, fill=c)
    R(14, 2, 18, 30, (150, 156, 161, 255)); R(15, 2, 16, 30, (205, 209, 213, 255))
    R(5, 8, 13, 16, (196, 28, 36, 255), 2); R(19, 8, 27, 16, (196, 28, 36, 255), 2)
    R(8, 10, 10, 14, (250, 74, 76, 255)); R(22, 10, 24, 14, (250, 74, 76, 255))
    R(6, 16, 8, 27, (196, 28, 36, 255), 1); R(10, 16, 12, 26, (160, 22, 30, 255), 1)
    R(20, 16, 22, 26, (160, 22, 30, 255), 1); R(24, 16, 26, 27, (196, 28, 36, 255), 1)
    R(1, 9, 31, 10, (120, 126, 132, 255)); R(28, 2, 31, 5, (255, 226, 160, 255))
    im.resize((32, 32), Image.Resampling.LANCZOS).save(ITEM / 'festival_pole.png')


class Obj:
    def __init__(self):
        self.v = []; self.vt = []; self.faces = []; self.cur = 'metal'

    def face(self, ps, uvs, mat):
        self.faces.append((mat, list(ps), list(uvs)))

    def box(self, x0, y0, z0, x1, y1, z1, mat='metal'):
        c = [(x0,y0,z0),(x1,y0,z0),(x1,y0,z1),(x0,y0,z1),(x0,y1,z0),(x1,y1,z0),(x1,y1,z1),(x0,y1,z1)]
        for f in [(0,3,2,1),(4,5,6,7),(0,1,5,4),(2,3,7,6),(1,2,6,5),(3,0,4,7)]:
            self.face([c[i] for i in f], [(0,1),(1,1),(1,0),(0,0)], mat)

    def plane(self, x0, y0, x1, y1, z, mat):
        p = [(x0,y0,z),(x1,y0,z),(x1,y1,z),(x0,y1,z)]
        self.face(p, [(0,1),(1,1),(1,0),(0,0)], mat)

    def text(self):
        out = ['# festival pole decorations']
        for p in self.faces:
            pass
        for mat, ps, uvs in self.faces:
            for (x,y,z) in ps: out.append(f'v {x:.5f} {y:.5f} {z:.5f}')
            for (u,v) in uvs: out.append(f'vt {u:.4f} {v:.4f}')
        vi = 1
        for mat, ps, uvs in self.faces:
            out.append(f'usemtl {mat}')
            out.append('f ' + ' '.join(f'{vi+i}/{vi+i}' for i in range(4)))
            vi += 4
        return '\n'.join(out) + '\n'


def make_decor():
    o = Obj()
    DY = 3.2
    # 左右中国结（前后两面）
    for cx in (-1.58, 1.58):
        for z in (0.62, -0.62):
            o.plane(cx - 1.075, 4.02 + DY, cx + 1.075, 8.32 + DY, z, 'knot')
    # 灰色挂架：只保留靠近灯杆的内侧横档，不在中国结左右外侧加框。
    for x0, x1, y in [(-2.15, 2.15, 8.30), (-2.15, 2.15, 6.04), (-2.05, 2.05, 4.02)]:
        o.box(x0, y + DY, -0.10, x1, y + 0.11 + DY, 0.10)
    for x in (-1.52, 1.44):
        o.box(x, 6.04 + DY, -0.08, x + 0.08, 8.30 + DY, 0.08)
    for x in (-2.0, 1.92):
        o.box(x, 4.02 + DY, -0.08, x + 0.08, 6.04 + DY, 0.08)
    # 挂架小回纹格子（上下各一对）
    for sx in (-1, 1):
        for y in (6.24, 6.58):
            o.box(sx * 0.72, y + DY, -0.07, sx * 1.35, y + 0.08 + DY, 0.07)
        o.box(sx * 1.28, 6.24 + DY, -0.07, sx * 1.36, 6.66 + DY, 0.07)
    (MODELS / 'festival_pole_decor.obj').write_text(o.text(), encoding='utf8')


def main():
    MODELS.mkdir(parents=True, exist_ok=True); TEX.mkdir(parents=True, exist_ok=True); ITEM.mkdir(parents=True, exist_ok=True)
    src = A / 'models/decor/street_lamp.obj'
    (MODELS / 'festival_pole.obj').write_bytes(src.read_bytes())
    make_knot(); make_lamp_mask(); make_icon(); make_decor()
    print('festival pole assets generated')


if __name__ == '__main__':
    main()
