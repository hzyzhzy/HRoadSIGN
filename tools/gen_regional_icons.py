# -*- coding: utf-8 -*-
"""Generate regional road-sign icon sets for Japan, Hong Kong, USA and old China.

Outputs are limited to:
  - new PNGs under textures/gantry_icons and textures/sign/sign_flag_icons/{0..3}
  - appended rows at the tail of both index.txt files
  - build/roadsign-check/regional_icons_preview.png
Existing PNGs are never overwritten; files written by this script carry a PNG
metadata marker so a deliberate regeneration can replace only its own outputs.
"""
from __future__ import annotations

import hashlib
import math
import os
from functools import lru_cache
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont, PngImagePlugin

ROOT = Path(__file__).resolve().parents[1]
TEX_DIR = ROOT / "src/main/resources/assets/lupai/textures"
ICON_DIR = TEX_DIR / "gantry_icons"
FLAG_DIR = TEX_DIR / "sign/sign_flag_icons"
FONT_PACK = ROOT / "src/main/resources/assets/lupai/font"
PREVIEW_PATH = ROOT / "build/roadsign-check/regional_icons_preview.png"
MARKER_KEY = "RegionalIconsGenerator"
MARKER_VAL = "v1"

REF_DIR = ROOT / "tools/regional_refs"

def reference(rel: str):
    return Image.open(REF_DIR / rel).convert("RGBA")

W = 1024
OUT = 256

# ---------------------------------------------------------------- fonts ----

def _first_existing(*candidates: Path) -> Path:
    for p in candidates:
        if p and p.exists():
            return p
    raise FileNotFoundError("required font not found: " + ", ".join(str(c) for c in candidates))


ROADGEEK = _first_existing(FONT_PACK / "roadgeek_d.ttf")
TRANSPORT = _first_existing(FONT_PACK / "transport_medium.ttf")
_LOCAL_FONTS = Path(os.environ.get("LOCALAPPDATA", "")) / "Microsoft/Windows/Fonts"
GD_HW = _first_existing(
    Path(os.environ["LUPAI_GD_FONT"]) if os.environ.get("LUPAI_GD_FONT") else None,
    _LOCAL_FONTS / "GdHighwaygothicjaOtf-7BGdR.otf",
    Path("C:/Windows/Fonts/GdHighwaygothicjaOtf-7BGdR.otf"),
)
_WIN_FONTS = Path("C:/Windows/Fonts")
SIMHEI = _first_existing(_WIN_FONTS / "simhei.ttf", _WIN_FONTS / "msyhbd.ttc")
SIMSUN = _first_existing(_WIN_FONTS / "simsun.ttc", _WIN_FONTS / "simhei.ttf")
MSJHBD = _first_existing(_WIN_FONTS / "msjhbd.ttc", _WIN_FONTS / "msjh.ttc", SIMHEI)


JP_TEXT = _first_existing(_WIN_FONTS / "YuGothB.ttc", _WIN_FONTS / "meiryob.ttc", MSJHBD)

@lru_cache(maxsize=512)
def font(path: str, size: int, index: int = 0) -> ImageFont.FreeTypeFont:
    return ImageFont.truetype(path, size, index=index)


# ---------------------------------------------------------------- colours ----

WHITE = (255, 255, 255, 255)
BLACK = (16, 16, 16, 255)
INK = (24, 24, 24, 255)
RED = (200, 16, 32, 255)
RED_DEEP = (181, 27, 36, 255)
JP_RED = (215, 25, 32, 255)
JP_BLUE = (11, 79, 156, 255)
JP_BLUE_DARK = (18, 80, 150, 255)
JP_YELLOW = (255, 211, 33, 255)
JP_DARK = (26, 38, 82, 255)
HK_BLUE = (0, 94, 184, 255)
HK_RED = (200, 16, 46, 255)
HK_GREEN = (0, 122, 64, 255)
HK_YELLOW = (246, 196, 0, 255)
US_BLUE = (27, 63, 139, 255)
US_RED = (200, 16, 46, 255)
US_YELLOW = (255, 204, 0, 255)
US_ORANGE = (242, 140, 0, 255)
OFF_WHITE = (246, 243, 234, 255)
OLD_BLUE = (11, 79, 156, 255)
OLD_RED = (179, 27, 36, 255)


# ---------------------------------------------------------------- helpers ----

def new_canvas():
    im = Image.new("RGBA", (W, W), (0, 0, 0, 0))
    return im, ImageDraw.Draw(im)


def scale_pts(pts, factor, center=(512.0, 512.0)):
    cx, cy = center
    return [(cx + (x - cx) * factor, cy + (y - cy) * factor) for x, y in pts]


def cubic(p0, p1, p2, p3, n=36):
    pts = []
    for i in range(n + 1):
        t = i / n
        u = 1 - t
        pts.append((
            u * u * u * p0[0] + 3 * u * u * t * p1[0] + 3 * u * t * t * p2[0] + t * t * t * p3[0],
            u * u * u * p0[1] + 3 * u * u * t * p1[1] + 3 * u * t * t * p2[1] + t * t * t * p3[1],
        ))
    return pts


def join_cubics(segments, n=36):
    pts = []
    for seg in segments:
        part = cubic(*seg, n=n)
        if pts:
            part = part[1:]
        pts.extend(part)
    return pts


def stroke(draw, pts, width, fill):
    draw.line(pts, fill=fill, width=width, joint="curve")
    r = width / 2
    for x, y in (pts[0], pts[-1]):
        draw.ellipse([x - r, y - r, x + r, y + r], fill=fill)


def paint_poly(draw, pts, fill):
    draw.polygon([(round(x), round(y)) for x, y in pts], fill=fill)


def ellipse(draw, cx, cy, rx, ry=None, fill=WHITE):
    ry = rx if ry is None else ry
    draw.ellipse([cx - rx, cy - ry, cx + rx, cy + ry], fill=fill)


def rounded(draw, box, radius, fill, outline=None, width=0):
    draw.rounded_rectangle(box, radius=radius, fill=fill, outline=outline, width=width)


def text_layer(text, fpath: Path, size: int, fill, *, stroke_width=0, stroke_fill=None,
               tracking=0.0, index=0, scale_x=1.0, scale_y=1.0):
    if not text:
        return None
    f = font(str(fpath), int(size), index)
    pad = int(max(32, size * 0.4 + stroke_width * 2 + tracking * len(text)))
    if tracking:
        widths = [f.getlength(ch) for ch in text]
        total = sum(widths) + tracking * (len(text) - 1)
        tmp = Image.new("RGBA", (int(total) + pad * 2 + int(size), int(size * 2.4) + pad * 2), (0, 0, 0, 0))
        td = ImageDraw.Draw(tmp)
        x = float(pad)
        y = pad
        for ch, adv in zip(text, widths):
            td.text((x, y), ch, font=f, fill=fill, stroke_width=stroke_width,
                    stroke_fill=stroke_fill if stroke_fill is not None else fill)
            x += adv + tracking
    else:
        min_w = int(f.getlength(text)) + pad * 2 + int(size)
        tmp = Image.new("RGBA", (max(min_w, 64), int(size * 2.4) + pad * 2), (0, 0, 0, 0))
        td = ImageDraw.Draw(tmp)
        td.text((pad, pad), text, font=f, fill=fill, stroke_width=stroke_width,
                stroke_fill=stroke_fill if stroke_fill is not None else fill)
    bbox = tmp.getbbox()
    if bbox is None:
        return None
    layer = tmp.crop(bbox)
    if abs(scale_x - 1.0) > 1e-6 or abs(scale_y - 1.0) > 1e-6:
        layer = layer.resize((max(1, round(layer.width * scale_x)), max(1, round(layer.height * scale_y))), Image.LANCZOS)
    return layer


def put_text(img, cx, cy, text, fpath: Path, size: int, fill, **kw):
    layer = text_layer(text, fpath, size, fill, **kw)
    if layer is None:
        return None
    x = round(cx - layer.width / 2)
    y = round(cy - layer.height / 2)
    img.alpha_composite(layer, (x, y))
    return (layer.width, layer.height)


def put_text_fit(img, cx, cy, text, fpath: Path, start_size: int, fill, max_w: float, max_h: float, **kw):
    size = int(start_size)
    while size > 8:
        layer = text_layer(text, fpath, size, fill, **kw)
        if layer is not None and layer.width <= max_w and layer.height <= max_h:
            img.alpha_composite(layer, (round(cx - layer.width / 2), round(cy - layer.height / 2)))
            return layer.width, layer.height, size
        size = max(8, int(size * 0.95))
    raise RuntimeError(f"text does not fit: {text!r}")


def circle_badge(inner_fill, rim_fill, rim_w=48, R=430):
    im, d = new_canvas()
    ellipse(d, 512, 512, R, fill=rim_fill)
    ellipse(d, 512, 512, R - rim_w, fill=inner_fill)
    return im, d


def octagon_pts(R=450, cx=512.0, cy=512.0):
    return [(cx + R * math.cos(math.radians(22.5 + 45 * k)),
             cy + R * math.sin(math.radians(22.5 + 45 * k))) for k in range(8)]


def octagon_badge(inner_fill, rim_fill, rim_w=30, R=450):
    im, d = new_canvas()
    paint_poly(d, octagon_pts(R), rim_fill)
    paint_poly(d, octagon_pts(R - rim_w), inner_fill)
    return im, d


TRI_UP = [(512, 92), (100, 908), (924, 908)]
TRI_UP_C = (512.0, 636.0)
TRI_DOWN = [(512, 928), (92, 166), (932, 166)]
TRI_DOWN_C = (512.0, 420.0)


def triangle_badge(up, inner_fill, rim_fill, rim_w=40):
    pts, c = (TRI_UP, TRI_UP_C) if up else (TRI_DOWN, TRI_DOWN_C)
    im, d = new_canvas()
    paint_poly(d, pts, rim_fill)
    # keep the model outline exactly on the filled triangle while making a clean rim
    inner = scale_pts(pts, 1.0 - rim_w * 2.0 / 840.0, c)
    paint_poly(d, inner, inner_fill)
    return im, d


# ------------------------------------------------------------ shields ----

def shield_interstate():
    return join_cubics([
        ((110, 250), (260, 118), (764, 118), (914, 250)),
        ((914, 250), (962, 432), (900, 710), (512, 926)),
        ((512, 926), (124, 710), (62, 432), (110, 250)),
    ], n=38)


def shield_us_route():
    return join_cubics([
        ((124, 196), (292, 108), (732, 108), (900, 196)),
        ((900, 196), (946, 424), (882, 720), (512, 924)),
        ((512, 924), (142, 720), (78, 424), (124, 196)),
    ], n=38)


def shield_hk():
    return join_cubics([
        ((122, 192), (300, 146), (724, 146), (902, 192)),
        ((902, 192), (922, 424), (864, 712), (512, 926)),
        ((512, 926), (160, 712), (102, 424), (122, 192)),
    ], n=38)


def badge_with_shield(outline, fill, border=WHITE, center=(512.0, 560.0), inner_f=0.94,
                      inner_line=None, inner_line_w=14, inner_line_f=0.875):
    im, d = new_canvas()
    paint_poly(d, outline, border)
    inner = scale_pts(outline, inner_f, center)
    paint_poly(d, inner, fill)
    if inner_line is not None:
        ring = scale_pts(outline, inner_line_f, center)
        d.line(ring + [ring[0], ring[1]], fill=inner_line, width=inner_line_w, joint="curve")
    return im, d, inner


# ============================================================= GANTRY =====

def draw_jp_doudo_305():
    im, d = new_canvas()
    hexagon = [(512, 72), (884, 246), (884, 778), (512, 952), (140, 778), (140, 246)]
    paint_poly(d, hexagon, WHITE)
    paint_poly(d, scale_pts(hexagon, 0.935), JP_BLUE)
    put_text_fit(im, 512, 338, "都道", GD_HW, 170, WHITE, max_w=330, max_h=140)
    put_text_fit(im, 512, 600, "305", GD_HW, 340, WHITE, max_w=520, max_h=300, stroke_width=3)
    return im


def draw_jp_parking():
    im, d = new_canvas()
    rounded(d, [100, 68, 924, 956], 84, WHITE)
    rounded(d, [128, 96, 896, 928], 60, JP_BLUE_DARK)
    put_text_fit(im, 512, 360, "P", ROADGEEK, 470, WHITE, max_w=450, max_h=400)
    put_text_fit(im, 512, 730, "駐車場", JP_TEXT, 175, WHITE, max_w=610, max_h=150)
    return im


def draw_jp_oneway():
    im, d = new_canvas()
    rounded(d, [66, 280, 958, 744], 72, WHITE)
    rounded(d, [94, 308, 930, 716], 48, JP_BLUE)
    put_text_fit(im, 512, 414, "一方通行", JP_TEXT, 190, WHITE, max_w=700, max_h=160)
    stroke(d, [(240, 610), (665, 610)], 50, WHITE)
    paint_poly(d, [(655, 558), (810, 610), (655, 662)], WHITE)
    return im


def draw_hk_route(n: int):
    return reference(f"hk/route{n}.png")


def draw_hk_tunnel():
    im, d = new_canvas()
    # Standard tunnel pictogram; no substitute Chinese typeface.
    rounded(d, [64, 232, 960, 792], 82, WHITE)
    rounded(d, [92, 260, 932, 764], 56, HK_GREEN)
    ellipse(d, 318, 414, 116, fill=WHITE)
    d.rectangle([202, 414, 434, 654], fill=WHITE)
    ellipse(d, 318, 402, 78, fill=HK_GREEN)
    d.rectangle([240, 402, 396, 642], fill=HK_GREEN)
    paint_poly(d, [(286, 650), (306, 500), (330, 500), (350, 650)], WHITE)
    put_text_fit(im, 668, 512, "TUNNEL", TRANSPORT, 136, WHITE, max_w=410, max_h=104, tracking=8)
    return im


def draw_hk_parking():
    return reference("hk/280.png")


def draw_us_interstate_95():
    im, d, inner = badge_with_shield(shield_interstate(), US_BLUE, WHITE, inner_f=0.945)
    # Red crown band, clipped to the inner shield so the white border stays intact.
    mask = Image.new("L", (W, W), 0)
    ImageDraw.Draw(mask).polygon([(round(x), round(y)) for x, y in inner], fill=255)
    band = im.copy()
    ImageDraw.Draw(band).rectangle([0, 0, W, 315], fill=US_RED)
    im.paste(band, (0, 0), mask)
    put_text_fit(im, 512, 242, "INTERSTATE", ROADGEEK, 100, WHITE, max_w=555, max_h=86, scale_x=0.85)
    put_text_fit(im, 512, 600, "95", ROADGEEK, 500, WHITE, max_w=600, max_h=400, scale_x=1.05, stroke_width=4, stroke_fill=WHITE)
    return im


def draw_us_route_66():
    im, d, inner = badge_with_shield(shield_us_route(), WHITE, BLACK, inner_f=0.938)
    ring = scale_pts(shield_us_route(), 0.862, (512.0, 560.0))
    d.line(ring + [ring[0], ring[1]], fill=BLACK, width=14, joint="curve")
    put_text_fit(im, 512, 292, "US ROUTE", ROADGEEK, 96, BLACK, max_w=330, max_h=68, scale_x=0.85)
    put_text_fit(im, 512, 600, "66", ROADGEEK, 480, BLACK, max_w=520, max_h=360)
    return im


def draw_us_speed_limit_65():
    im, d = new_canvas()
    rounded(d, [172, 44, 852, 956], 34, BLACK)
    rounded(d, [198, 70, 826, 930], 18, OFF_WHITE)
    put_text_fit(im, 512, 230, "SPEED", ROADGEEK, 182, BLACK, max_w=560, max_h=150)
    put_text_fit(im, 512, 414, "LIMIT", ROADGEEK, 182, BLACK, max_w=560, max_h=150)
    put_text_fit(im, 512, 690, "65", ROADGEEK, 470, BLACK, max_w=560, max_h=360, scale_x=1.04)
    return im


def draw_us_diamond_curve():
    im, d = new_canvas()
    dia = [(512, 80), (944, 512), (512, 944), (80, 512)]
    paint_poly(d, dia, BLACK)
    paint_poly(d, scale_pts(dia, 0.928), US_YELLOW)
    path = cubic((432, 755), (432, 470), (535, 352), (700, 418), n=52)
    stroke(d, path, 58, BLACK)
    # arrowhead along the end tangent of the curve
    (x0, y0), (x1, y1) = path[-5], path[-1]
    dx, dy = x1 - x0, y1 - y0
    L = math.hypot(dx, dy) or 1.0
    ux, uy = dx / L, dy / L
    px, py = -uy, ux
    tip = (x1 + ux * 88, y1 + uy * 88)
    b1 = (x1 - ux * 20 + px * 62, y1 - uy * 20 + py * 62)
    b2 = (x1 - ux * 20 - px * 62, y1 - uy * 20 - py * 62)
    paint_poly(d, [tip, b1, b2], BLACK)
    return im


def draw_us_diamond_road_work():
    im, d = new_canvas()
    dia = [(512, 80), (944, 512), (512, 944), (80, 512)]
    paint_poly(d, dia, BLACK)
    paint_poly(d, scale_pts(dia, 0.928), US_ORANGE)
    # Worker digging: simple black silhouette that stays inside the inner diamond.
    ellipse(d, 485, 372, 48, fill=BLACK)
    stroke(d, [(485, 436), (478, 578)], 50, BLACK)
    stroke(d, [(478, 578), (418, 708)], 38, BLACK)
    stroke(d, [(478, 578), (548, 706)], 38, BLACK)
    stroke(d, [(482, 462), (392, 546)], 34, BLACK)
    stroke(d, [(482, 462), (600, 512)], 34, BLACK)
    stroke(d, [(600, 512), (690, 632)], 26, BLACK)
    paint_poly(d, [(656, 592), (704, 566), (744, 650), (692, 676)], BLACK)
    paint_poly(d, [(610, 704), (680, 655), (744, 704)], BLACK)
    return im


def draw_cn_old_national_104():
    im, d = new_canvas()
    rounded(d, [214, 62, 810, 962], 26, WHITE)
    rounded(d, [240, 88, 784, 936], 14, OLD_BLUE)
    rounded(d, [264, 112, 760, 912], 8, OLD_BLUE, outline=WHITE, width=10)
    put_text_fit(im, 512, 250, "国道", SIMHEI, 230, WHITE, max_w=390, max_h=180, stroke_width=4, stroke_fill=WHITE)
    put_text_fit(im, 512, 565, "104", SIMHEI, 380, WHITE, max_w=430, max_h=290, stroke_width=3, stroke_fill=WHITE, scale_x=0.88)
    return im


def draw_cn_old_provincial_203():
    im, d = new_canvas()
    rounded(d, [214, 62, 810, 962], 26, OLD_RED)
    rounded(d, [240, 88, 784, 936], 14, OFF_WHITE)
    rounded(d, [264, 112, 760, 912], 8, OFF_WHITE, outline=OLD_RED, width=10)
    put_text_fit(im, 512, 250, "省道", SIMHEI, 230, OLD_RED, max_w=390, max_h=180, stroke_width=4, stroke_fill=OLD_RED)
    put_text_fit(im, 512, 565, "203", SIMHEI, 380, OLD_RED, max_w=430, max_h=290, stroke_width=3, stroke_fill=OLD_RED, scale_x=0.88)
    return im


# ============================================================== FLAGS =====

def draw_jp_limit_40():
    im, d = circle_badge(WHITE, JP_RED, rim_w=56, R=430)
    put_text_fit(im, 512, 520, "40", GD_HW, 500, JP_DARK, max_w=570, max_h=400, stroke_width=4, stroke_fill=JP_DARK)
    return im


def draw_jp_no_parking():
    im, d = circle_badge(JP_BLUE, JP_RED, rim_w=50, R=430)
    stroke(d, [(250, 250), (774, 774)], 40, JP_RED)
    put_text_fit(im, 512, 430, "駐車", JP_TEXT, 190, WHITE, max_w=450, max_h=150)
    put_text_fit(im, 512, 600, "禁止", JP_TEXT, 190, WHITE, max_w=450, max_h=150)
    return im


def draw_jp_warning_school():
    im, d = triangle_badge(True, JP_YELLOW, BLACK, rim_w=32)
    # Two children holding hands, old Japanese school warning pictogram.
    ellipse(d, 452, 470, 37, fill=BLACK)
    stroke(d, [(452, 515), (450, 658)], 40, BLACK)
    stroke(d, [(450, 658), (420, 772)], 32, BLACK)
    stroke(d, [(450, 658), (482, 772)], 32, BLACK)
    stroke(d, [(452, 552), (401, 594)], 30, BLACK)
    stroke(d, [(452, 552), (531, 578)], 30, BLACK)
    ellipse(d, 591, 496, 33, fill=BLACK)
    stroke(d, [(591, 538), (590, 658)], 36, BLACK)
    stroke(d, [(590, 658), (564, 756)], 28, BLACK)
    stroke(d, [(590, 658), (616, 756)], 28, BLACK)
    stroke(d, [(591, 562), (648, 600)], 26, BLACK)
    stroke(d, [(591, 562), (531, 578)], 26, BLACK)
    return im


def draw_jp_tomare():
    im, d = new_canvas()
    paint_poly(d, TRI_DOWN, JP_RED)
    paint_poly(d, scale_pts(TRI_DOWN, 0.902, TRI_DOWN_C), WHITE)
    paint_poly(d, scale_pts(TRI_DOWN, 0.84, TRI_DOWN_C), JP_RED)
    put_text_fit(im, 512, 425, "止まれ", GD_HW, 220, WHITE, max_w=455, max_h=155, stroke_width=2, stroke_fill=WHITE)
    return im


def draw_jp_kokudo_1():
    im, d = new_canvas()
    paint_poly(d, TRI_DOWN, WHITE)
    paint_poly(d, scale_pts(TRI_DOWN, 0.932, TRI_DOWN_C), JP_BLUE)
    put_text_fit(im, 512, 340, "国道", JP_TEXT, 150, WHITE, max_w=260, max_h=112)
    put_text_fit(im, 512, 575, "1", GD_HW, 430, WHITE, max_w=200, max_h=330, stroke_width=4, stroke_fill=WHITE)
    return im


def draw_hk_limit_50():
    return reference("hk/174.png")


def draw_hk_no_stopping():
    return reference("hk/183.png")


def draw_hk_warning_pedestrian():
    return reference("hk/461.png")


def draw_hk_give_way():
    return reference("hk/102.png")


def draw_hk_stop():
    return reference("hk/101.png")


def draw_us_do_not_enter():
    im, d = circle_badge(US_RED, WHITE, rim_w=26, R=430)
    rounded(d, [232, 354, 792, 514], 18, WHITE)
    put_text_fit(im, 512, 626, "DO NOT", ROADGEEK, 125, WHITE, max_w=500, max_h=96)
    put_text_fit(im, 512, 746, "ENTER", ROADGEEK, 125, WHITE, max_w=430, max_h=96)
    return im


def draw_us_no_parking():
    im, d = circle_badge(WHITE, US_RED, rim_w=48, R=430)
    put_text_fit(im, 512, 460, "P", ROADGEEK, 500, BLACK, max_w=330, max_h=360)
    stroke(d, [(252, 252), (772, 772)], 44, US_RED)
    return im


def draw_us_yield():
    im, d = triangle_badge(False, WHITE, US_RED, rim_w=44)
    put_text_fit(im, 512, 402, "YIELD", ROADGEEK, 230, US_RED, max_w=430, max_h=132, stroke_width=2, stroke_fill=US_RED)
    return im


def draw_us_stop():
    im, d = octagon_badge(US_RED, WHITE, rim_w=30, R=450)
    put_text_fit(im, 512, 520, "STOP", ROADGEEK, 380, WHITE, max_w=650, max_h=265, stroke_width=4, stroke_fill=WHITE)
    return im


def draw_cn_old_no_parking():
    im, d = circle_badge(WHITE, RED_DEEP, rim_w=50, R=430)
    stroke(d, [(250, 250), (774, 774)], 42, RED_DEEP)
    put_text_fit(im, 512, 420, "禁止", SIMHEI, 195, BLACK, max_w=430, max_h=155)
    put_text_fit(im, 512, 600, "停车", SIMHEI, 195, BLACK, max_w=430, max_h=155)
    return im


def draw_cn_old_warning_slow():
    im, d = triangle_badge(True, WHITE, RED_DEEP, rim_w=46)
    put_text_fit(im, 512, 618, "慢", SIMSUN, 330, BLACK, max_w=330, max_h=255, stroke_width=4, stroke_fill=BLACK)
    return im


def draw_cn_old_yield():
    im, d = triangle_badge(False, WHITE, RED_DEEP, rim_w=44)
    put_text_fit(im, 512, 400, "让", SIMSUN, 350, BLACK, max_w=300, max_h=250, stroke_width=4, stroke_fill=BLACK)
    return im


def draw_cn_old_stop():
    im, d = octagon_badge(RED_DEEP, WHITE, rim_w=30, R=450)
    put_text_fit(im, 512, 512, "停", SIMSUN, 380, WHITE, max_w=360, max_h=300, stroke_width=6, stroke_fill=WHITE)
    return im


# --------------------------------------------------------------- specs ----

GANTRY = [
    ("jp", "jp_doudo_305.png", "日本 · 都道305（都道府县道）", draw_jp_doudo_305),
    ("jp", "jp_parking.png", "日本 · 日式停车场（P 駐車場）", draw_jp_parking),
    ("jp", "jp_oneway.png", "日本 · 蓝色单行（一方通行）", draw_jp_oneway),
    ("hk", "hk_route_1.png", "香港 · 干线1号（黄盾）", lambda: draw_hk_route(1)),
    ("hk", "hk_route_2.png", "香港 · 干线2号（黄盾）", lambda: draw_hk_route(2)),
    ("hk", "hk_route_3.png", "香港 · 干线3号（黄盾）", lambda: draw_hk_route(3)),
    ("hk", "hk_tunnel.png", "香港 · 隧道（TUNNEL）", draw_hk_tunnel),
    ("hk", "hk_parking.png", "香港 · 停车场（P）", draw_hk_parking),
    ("us", "us_interstate_95.png", "美国 · 州际公路95号盾", draw_us_interstate_95),
    ("us", "us_us_route_66.png", "美国 · 国道66号盾（US Route）", draw_us_route_66),
    ("us", "us_speed_limit_65.png", "美国 · 限速矩形（SPEED LIMIT 65）", draw_us_speed_limit_65),
    ("us", "us_diamond_curve.png", "美国 · 黄菱形弯道警示", draw_us_diamond_curve),
    ("us", "us_diamond_road_work.png", "美国 · 橙菱形施工警示（ROAD WORK）", draw_us_diamond_road_work),
    ("cn_old", "cn_old_national_104.png", "中国上世纪 · 老式国道104", draw_cn_old_national_104),
    ("cn_old", "cn_old_provincial_203.png", "中国上世纪 · 老式省道203", draw_cn_old_provincial_203),
]

FLAGS = [
    ("jp", 0, "jp_limit_40.png", "日本 · 限速40（日式）", draw_jp_limit_40),
    ("jp", 0, "jp_no_parking.png", "日本 · 駐車禁止", draw_jp_no_parking),
    ("jp", 1, "jp_warning_school.png", "日本 · 学校/儿童注意", draw_jp_warning_school),
    ("jp", 2, "jp_tomare.png", "日本 · 止まれ（停车让行）", draw_jp_tomare),
    ("jp", 2, "jp_kokudo_1.png", "日本 · 国道1号", draw_jp_kokudo_1),
    ("hk", 0, "hk_limit_50.png", "香港 · 限速 50", draw_hk_limit_50),
    ("hk", 0, "hk_no_stopping.png", "香港 · 禁停（NO STOPPING）", draw_hk_no_stopping),
    ("hk", 1, "hk_warning_pedestrian.png", "香港 · 小心行人警告", draw_hk_warning_pedestrian),
    ("hk", 2, "hk_give_way.png", "香港 · 讓路 GIVE WAY", draw_hk_give_way),
    ("hk", 3, "hk_stop.png", "香港 · 停車 STOP", draw_hk_stop),
    ("us", 0, "us_do_not_enter.png", "美国 · DO NOT ENTER 禁入", draw_us_do_not_enter),
    ("us", 0, "us_no_parking.png", "美国 · NO PARKING 禁停", draw_us_no_parking),
    ("us", 2, "us_yield.png", "美国 · YIELD 让路", draw_us_yield),
    ("us", 3, "us_stop.png", "美国 · STOP 停车", draw_us_stop),
    ("cn_old", 0, "cn_old_no_parking.png", "中国上世纪 · 禁止停车", draw_cn_old_no_parking),
    ("cn_old", 1, "cn_old_warning_slow.png", "中国上世纪 · 红边警告「慢」", draw_cn_old_warning_slow),
    ("cn_old", 2, "cn_old_yield.png", "中国上世纪 · 老式让行「让」", draw_cn_old_yield),
    ("cn_old", 3, "cn_old_stop.png", "中国上世纪 · 老式停车「停」", draw_cn_old_stop),
]

REGIONS = [("jp", "日本"), ("hk", "香港"), ("us", "美国"), ("cn_old", "中国上世纪")]


def gantry_rows():
    return [f"{Path(name).stem}\t{OUT}\t{OUT}\t{label}" for _reg, name, label, _fn in GANTRY]


def flag_rows():
    return [f"{shape}\t{name}\t{label}" for _reg, shape, name, label, _fn in FLAGS]


def save_png(img, path: Path, marker: bool = True):
    if marker:
        info = PngImagePlugin.PngInfo()
        info.add_text(MARKER_KEY, MARKER_VAL)
        img.save(path, "PNG", pnginfo=info, optimize=True)
    else:
        img.save(path, "PNG", optimize=True)


def is_own_png(path: Path) -> bool:
    try:
        with Image.open(path) as im:
            return im.info.get(MARKER_KEY) == MARKER_VAL
    except Exception:
        return False


def append_rows(path: Path, rows, kind: str):
    """Append only missing rows at the tail; identical rows are a no-op, changed rows raise."""
    raw = path.read_bytes()
    orig_hash = hashlib.sha256(raw).hexdigest()
    existing_lines = raw.decode("utf-8").splitlines()
    if kind == "gantry":
        existing = {}
        for line in existing_lines:
            parts = line.split("\t")
            existing[parts[0]] = line
    else:
        existing = {}
        for line in existing_lines:
            parts = line.split("\t")
            if len(parts) >= 2:
                existing[(parts[0], parts[1])] = line
    add = []
    for row in rows:
        parts = row.split("\t")
        key = parts[0] if kind == "gantry" else (parts[0], parts[1])
        if key in existing:
            if existing[key] != row:
                raise RuntimeError(f"index 冲突（保留原索引不动）: {path.name} {key}")
            continue
        existing[key] = row
        add.append(row)
    if add:
        crlf = b"\r\n" if raw.endswith(b"\r\n") else (b"\n" if raw.endswith(b"\n") else b"\r\n")
        prefix = raw if raw.endswith((b"\r\n", b"\n")) else raw + crlf
        addition = crlf.join(r.encode("utf-8") for r in add) + crlf
        tmp = path.with_name(path.name + ".regional_tmp")
        tmp.write_bytes(prefix + addition)
        os.replace(tmp, path)
        after = path.read_bytes()
        if not after.startswith(prefix) or after[len(prefix):] != addition:
            raise RuntimeError(f"index 追加校验失败: {path}")
    after_raw = path.read_bytes()
    before_prefix_ok = after_raw.startswith(raw)
    return len(add), orig_hash, before_prefix_ok, len(raw), len(after_raw)


def build_preview(items_by_region):
    """1280-wide dark board, groups each region's new icons with their labels."""
    cols = 8
    cell_w, cell_h = 148, 164
    pad = 26
    title_h = 34
    head_h = 50
    region_rows = {}
    rows_total = 0
    for key, _cname in REGIONS:
        n = len(items_by_region[key])
        rr = max(1, math.ceil(n / cols))
        region_rows[key] = rr
        rows_total += rr
    width = pad * 2 + cols * cell_w
    height = head_h + rows_total * cell_h + len(REGIONS) * title_h + 26
    board = Image.new("RGBA", (width, height), (26, 32, 42, 255))
    d = ImageDraw.Draw(board)
    # soft card background + header
    rounded(d, [10, 8, width - 10, height - 10], 16, (30, 37, 49, 255), outline=(64, 76, 96, 255), width=2)
    title_font = font(str(SIMHEI), 24)
    d.text((pad, 15), "新增地区性图标 / 道路标牌  日本 · 香港 · 美国 · 中国上世纪", font=title_font, fill=(238, 242, 248, 255))
    y = head_h
    small_font = font(str(SIMHEI), 14)
    tiny_font = font(str(SIMHEI), 12)
    for key, cname in REGIONS:
        n = len(items_by_region[key])
        d.rounded_rectangle([pad - 8, y, width - pad + 8, y + title_h - 4], radius=7, fill=(42, 53, 71, 255))
        region_font = font(str(SIMHEI), 19)
        d.text((pad, y + 4), f"{cname}  ·  {n} 款", font=region_font, fill=(255, 210, 120, 255))
        y += title_h
        for i, item in enumerate(items_by_region[key]):
            c, r = i % cols, i // cols
            x = pad + c * cell_w
            cy = y + r * cell_h
            icon_path, label, source = item
            with Image.open(icon_path) as ic:
                ic = ic.convert("RGBA").resize((116, 116), Image.LANCZOS)
                d.rounded_rectangle([x + 12, cy + 4, x + 132, cy + 124], radius=10, fill=(44, 54, 72, 255), outline=(72, 87, 112, 255), width=1)
                board.alpha_composite(ic, (x + 14, cy + 6))
            # label truncated to cell by width; 2 lines: short label and source badge
            text = label
            while small_font.getlength(text) > cell_w - 8 and len(text) > 2:
                text = text[:-2] + "…"
            d.text((x + 2, cy + 126), text, font=small_font, fill=(237, 241, 247, 255))
            d.text((x + 2, cy + 144), source, font=tiny_font, fill=(152, 170, 198, 255))
        y += region_rows[key] * cell_h
    PREVIEW_PATH.parent.mkdir(parents=True, exist_ok=True)
    save_png(board.convert("RGB"), PREVIEW_PATH, marker=False)
    return width, height


def main():
    # Preflight: never overwrite an existing PNG that was not produced by this script.
    outputs = []
    for reg, name, label, fn in GANTRY:
        outputs.append((ICON_DIR / name, "gantry", fn))
    for reg, shape, name, label, fn in FLAGS:
        outputs.append((FLAG_DIR / str(shape) / name, "flag", fn))
    for path, _kind, _fn in outputs:
        if path.exists() and not is_own_png(path):
            raise SystemExit(f"[中止] 目标已存在且非本脚本产物，拒绝覆盖旧图: {path}")

    written = updated = 0
    for reg, name, label, fn in GANTRY:
        path = ICON_DIR / name
        existed = path.exists()
        big = fn().convert("RGBA")
        small = big.resize((OUT, OUT), Image.Resampling.LANCZOS)
        save_png(small, path)
        if existed:
            updated += 1
        else:
            written += 1
    for reg, shape, name, label, fn in FLAGS:
        path = FLAG_DIR / str(shape) / name
        existed = path.exists()
        big = fn().convert("RGBA")
        small = big.resize((OUT, OUT), Image.Resampling.LANCZOS)
        save_png(small, path)
        if existed:
            updated += 1
        else:
            written += 1

    g_add, g_hash, g_ok, g_before, g_after = append_rows(ICON_DIR / "index.txt", gantry_rows(), "gantry")
    f_add, f_hash, f_ok, f_before, f_after = append_rows(FLAG_DIR / "index.txt", flag_rows(), "flag")
    if not (g_ok and f_ok):
        raise RuntimeError("index 前缀哈希校验失败")

    # Build preview from the final PNGs.
    items_by_region = {k: [] for k, _ in REGIONS}
    for reg, name, label, _fn in GANTRY:
        items_by_region[reg].append((ICON_DIR / name, label, "通用库 GantryIconLibrary"))
    for reg, shape, name, label, _fn in FLAGS:
        shape_name = {0: "圆形", 1: "正三角", 2: "倒三角", 3: "八角形"}[shape]
        items_by_region[reg].append((FLAG_DIR / str(shape) / name, label, f"标牌库 shape{shape} · {shape_name}"))
    pw, ph = build_preview(items_by_region)

    # Counts for verification.
    g_lines = [l for l in (ICON_DIR / "index.txt").read_text(encoding="utf-8").splitlines() if l.strip()]
    f_lines = [l for l in (FLAG_DIR / "index.txt").read_text(encoding="utf-8").splitlines() if l.strip()]
    f_by_shape = {}
    for l in f_lines:
        ps = l.split("\t")
        f_by_shape[ps[0]] = f_by_shape.get(ps[0], 0) + 1
    region_counts = {k: len(v) for k, v in items_by_region.items()}
    print(f"PNGs: 新增 {written} 张，重写本脚本旧产物 {updated} 张（不碰原有旧图）")
    print(f"gantry index: 追加 {g_add} 行，{g_before} -> {g_after} bytes，前缀 sha256={g_hash[:16]} 未变")
    print(f"flag index:   追加 {f_add} 行，{f_before} -> {f_after} bytes，前缀 sha256={f_hash[:16]} 未变")
    print(f"gantry entries={len(g_lines)}，基础 PNG={len(list(ICON_DIR.glob('*.png')))}")
    print(f"flag entries={len(f_lines)}，shape counts={f_by_shape}，flag PNG={len(list(FLAG_DIR.glob('*/*.png')))}")
    print(f"region counts={region_counts}，合计={sum(region_counts.values())}")
    print(f"preview={PREVIEW_PATH} ({pw}x{ph})")


if __name__ == "__main__":
    main()
