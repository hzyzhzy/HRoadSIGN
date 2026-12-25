from pathlib import Path
from PIL import Image
import colorsys

ROOT = Path(__file__).resolve().parents[1]
DIR = ROOT / "src/main/resources/assets/lupai/textures/gantry_icons"
COLORS = {
    "black": (16, 16, 16), "white": (255, 255, 255),
    "orange": (243, 111, 33), "yellow": (255, 194, 10),
    "green": (46, 139, 87), "brown": (139, 90, 43),
}


def recolorable(im: Image.Image) -> bool:
    im = im.convert("RGBA")
    px = [(r, g, b) for r, g, b, a in im.getdata() if a > 64]
    if not px:
        return False
    gray = 0
    hue = [0] * 24
    exact: dict[tuple[int, int, int], int] = {}
    for r, g, b in px:
        mx, mn = max(r, g, b), min(r, g, b)
        exact[(r, g, b)] = exact.get((r, g, b), 0) + 1
        if mx - mn < 28:
            gray += 1
            continue
        h = colorsys.rgb_to_hsv(r / 255, g / 255, b / 255)[0] * 24
        hue[int(h) % 24] += 1
    n = len(px)
    return gray >= n * .95 or max(hue) >= n * .95 or max(exact.values()) >= n * .95


def main():
    # 清掉旧规则误生成的全部颜色变体，再按当前纯度规则重建。
    for p in DIR.glob("*.png"):
        stem = p.stem
        if any(stem.endswith("_" + c) for c in COLORS):
            p.unlink()
    bases = []
    for p in sorted(DIR.glob("*.png")):
        if any(p.stem.endswith("_" + c) for c in COLORS):
            continue
        im = Image.open(p)
        if recolorable(im):
            bases.append((p, im.convert("RGBA")))
    for p, im in bases:
        alpha = im.getchannel("A")
        for cname, rgb in COLORS.items():
            out = Image.new("RGBA", im.size, (*rgb, 255))
            out.putalpha(alpha)
            out.save(DIR / f"{p.stem}_{cname}.png")
    print("recolorable bases", len(bases), "variants", len(bases) * len(COLORS))
    print(", ".join(p.stem for p, _ in bases))


if __name__ == "__main__":
    main()
