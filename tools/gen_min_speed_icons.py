from pathlib import Path
from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / "src/main/resources/assets/lupai/textures/sign/sign_flag_icons/0"
BLUE = (27, 78, 169, 255)

FAMILIES = {
    "limit": {
        "font": str(ROOT / "src/main/resources/assets/lupai/font/jtbz.ttf"),
        "variation": None,
        "two": {"70": (163, 112), "80": (164, 113), "90": (164, 113)},
        "three": {"100": (188, 98), "110": (184, 98), "120": (187, 99)},
    },
    "daobiao": {
        "font": r"C:\Users\hzy\AppData\Local\Microsoft\Windows\Fonts\daobiao-unicode.otf",
        "variation": None,
        "two": {"70": (152, 108), "80": (152, 108), "90": (152, 108)},
        "three": {"100": (177, 94), "110": (170, 94), "120": (181, 94)},
    },
}


def clean_base(family: str) -> Image.Image:
    im = Image.open(OUT / f"{family}_min_60.png").convert("RGBA")
    pix = im.load()
    for y in range(55, 197):
        for x in range(16, 240):
            r, g, b, a = pix[x, y]
            if a > 0:
                pix[x, y] = BLUE
    return im


def digit_mask(family: str, text: str, size: tuple[int, int]) -> Image.Image:
    cfg = FAMILIES[family]
    font = ImageFont.truetype(cfg["font"], 220)
    if cfg["variation"]:
        try:
            font.set_variation_by_name(cfg["variation"])
        except Exception:
            pass
    tmp = Image.new("L", (800, 420), 0)
    draw = ImageDraw.Draw(tmp)
    # 与 SignDataProvider 的交通 B 型数字一致：填色后再描边加粗，描边宽≈字高×0.028。
    stroke = 0
    if family == "limit":
        probe = Image.new("L", (800, 420), 0)
        ImageDraw.Draw(probe).text((40, 40), text, font=font, fill=255)
        pb = probe.getbbox()
        stroke = max(1, round((pb[3] - pb[1]) * 0.028))
    draw.text((40, 40), text, font=font, fill=255, stroke_width=stroke, stroke_fill=255)
    box = tmp.getbbox()
    return tmp.crop(box).resize(size, Image.Resampling.LANCZOS)


def build():
    for family, cfg in FAMILIES.items():
        base = clean_base(family)
        for group in ("two", "three"):
            for text, size in cfg[group].items():
                im = base.copy()
                mask = digit_mask(family, text, size)
                white = Image.new("RGBA", mask.size, (255, 255, 255, 255))
                x = round(128 - mask.width / 2)
                y = round(127 - mask.height / 2)
                im.paste(white, (x, y), mask)
                im.save(OUT / f"{family}_min_{text}.png")
        print(family, "generated", list(cfg["two"]) + list(cfg["three"]))


def preview():
    families = ["limit", "daobiao"]
    nums = ["60", "70", "80", "90", "100", "110", "120"]
    sheet = Image.new("RGBA", (256 * len(nums), 256 * len(families)), (30, 30, 30, 255))
    for row, fam in enumerate(families):
        for col, n in enumerate(nums):
            p = OUT / f"{fam}_min_{n}.png"
            if p.exists():
                sheet.alpha_composite(Image.open(p).convert("RGBA"), (col * 256, row * 256))
    preview_path = ROOT / "tools/_min_preview_new.png"
    sheet.save(preview_path)
    print(preview_path)


if __name__ == "__main__":
    build()
    preview()
