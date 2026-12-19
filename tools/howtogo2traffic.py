# -*- coding: utf-8 -*-
"""
把 howtogo 路网转成远景车流（TrafficPulse）的路网 json，
高度一律取自存档里区块的 MOTION_BLOCKING（= 最高的非空气方块 + 1，也就是"脚踩上去"的 y）。

howtogo 自带的 segment.y 不是世界高度（那套数据是 MTR 的路径层，和地形无关），
所以必须真的去读地形。
"""
import json
import math
import os
import struct
import sys
import zlib
from collections import defaultdict

SAVES = sys.argv[1]
SRC = sys.argv[2]
OUT = sys.argv[3]
WORLD = sys.argv[4]

REGION = os.path.join(SAVES, "region")

# ---------------------------------------------------------------- NBT

def _read_payload(data, pos, t):
    if t == 1:
        return struct.unpack_from(">b", data, pos)[0], pos + 1
    if t == 2:
        return struct.unpack_from(">h", data, pos)[0], pos + 2
    if t == 3:
        return struct.unpack_from(">i", data, pos)[0], pos + 4
    if t == 4:
        return struct.unpack_from(">q", data, pos)[0], pos + 8
    if t == 5:
        return struct.unpack_from(">f", data, pos)[0], pos + 4
    if t == 6:
        return struct.unpack_from(">d", data, pos)[0], pos + 8
    if t == 7:
        n = struct.unpack_from(">i", data, pos)[0]
        return bytes(data[pos + 4:pos + 4 + n]), pos + 4 + n
    if t == 8:
        n = struct.unpack_from(">H", data, pos)[0]
        return data[pos + 2:pos + 2 + n].decode("utf-8", "replace"), pos + 2 + n
    if t == 9:
        et = data[pos]
        n = struct.unpack_from(">i", data, pos + 1)[0]
        pos += 5
        out = []
        for _ in range(n):
            v, pos = _read_payload(data, pos, et)
            out.append(v)
        return out, pos
    if t == 10:
        out = {}
        while True:
            tt = data[pos]
            pos += 1
            if tt == 0:
                return out, pos
            nl = struct.unpack_from(">H", data, pos)[0]
            pos += 2
            name = data[pos:pos + nl].decode("utf-8", "replace")
            pos += nl
            v, pos = _read_payload(data, pos, tt)
            out[name] = v
    if t == 11:
        n = struct.unpack_from(">i", data, pos)[0]
        pos += 4
        return list(struct.unpack_from(">%di" % n, data, pos)), pos + 4 * n
    if t == 12:
        n = struct.unpack_from(">i", data, pos)[0]
        pos += 4
        return list(struct.unpack_from(">%dq" % n, data, pos)), pos + 8 * n
    raise ValueError("bad tag %d at %d" % (t, pos))


def parse_root(data):
    t = data[0]
    if t != 10:
        raise ValueError("root is not compound")
    pos = 1
    nl = struct.unpack_from(">H", data, pos)[0]
    pos += 2 + nl
    return _read_payload(data, pos, 10)[0]


# ---------------------------------------------------------------- region

_cache = {}


def load_chunk(cx, cz):
    """返回该区块根 compound（dict），没有返回 None"""
    rx, rz = cx >> 5, cz >> 5
    key = (rx, rz)
    if key not in _cache:
        path = os.path.join(REGION, "r.%d.%d.mca" % (rx, rz))
        _cache[key] = path if os.path.isfile(path) else None
    path = _cache[key]
    if path is None:
        return None

    idx = (cx & 31) + (cz & 31) * 32
    with open(path, "rb") as f:
        f.seek(idx * 4)
        off = struct.unpack(">I", f.read(4))[0]
        sector = off >> 8
        if sector == 0:
            return None
        f.seek(sector * 4096)
        head = f.read(5)
        if len(head) < 5:
            return None
        length = struct.unpack(">I", head[:4])[0]
        comp = head[4]
        blob = f.read(max(0, length - 1))

    if comp == 1:
        raw = zlib.decompress(blob, 16 + zlib.MAX_WBITS)
    elif comp == 2:
        raw = zlib.decompress(blob)
    elif comp == 3:
        raw = blob
    else:
        return None
    try:
        return parse_root(raw)
    except Exception:
        return None


def unpack_bits(longs, bits, count):
    """MC 的 SimpleBitStorage：每个 long 里塞 64//bits 个值，剩下的位直接丢掉。

    9 bit 时是 64//9 = 7 个/long（占 63 位，浪费 1 位），不是连续 9 位跨 long 紧排。
    按连续位解会整体错位，读出来的高度能到 500 多。
    """
    per = 64 // bits
    mask = (1 << bits) - 1
    out = [0] * count
    for i in range(count):
        v = longs[i // per] & 0xFFFFFFFFFFFFFFFF
        off = (i % per) * bits
        out[i] = (v >> off) & mask
    return out


def surface_y(cx, cz):
    """该区块 16x16 的 MOTION_BLOCKING 高度（含 1，即脚踩的 y）"""
    root = _root_cache.get((cx, cz), 0)
    if root == 0:
        root = load_chunk(cx, cz)
        _root_cache[(cx, cz)] = root
        if len(_root_cache) > 400:
            _root_cache.clear()
            _root_cache[(cx, cz)] = root
    if root is None:
        return None
    hm = root.get("Heightmaps")
    if not isinstance(hm, dict):
        return None
    mb = hm.get("MOTION_BLOCKING")
    if not mb:
        return None
    # 位宽由数组长度反推：256 个值 / (64//bits 个每 long)
    # 384 格高 -> 9 bit -> 37 个 long
    bits = 9
    for b in (9, 8, 10, 7, 11, 12):
        if -(-256 // (64 // b)) == len(mb):
            bits = b
            break
    vals = unpack_bits(mb, bits, 256)
    # 加上世界最低 y：1.20.1 是 yPos(-4) * 16 = -64
    min_y = root.get("yPos", -4) * 16
    return [v + min_y for v in vals]


_root_cache = {}


def _section_of(root, sy):
    """按 section Y 取 section（建一次索引，之后 O(1)）。

    原来每次查方块都要 `for s in root["sections"]` 线性扫 24 个 section ——
    一层一次还算快，但沥青层深扫要查几百层，线性扫会慢到不可用。
    索引挂在 root 上，同一区块只建一次。
    """
    smap = root.get("_lupai_smap")
    if smap is None:
        smap = {}
        for s in (root.get("sections") or []):
            yv = s.get("Y")
            if yv is not None:
                smap[yv] = s
        root["_lupai_smap"] = smap
    return smap.get(sy)


def _block_at(root, x, y, z):
    if root is None:
        return None
    s = _section_of(root, y >> 4)
    if s is not None:
        bs = s.get("block_states")
        if not bs:
            return "minecraft:air"
        pal = bs.get("palette") or []
        if not pal:
            return "minecraft:air"
        data = bs.get("data")
        if not data:
            return pal[0].get("Name", "?")
        bits = max(4, (len(pal) - 1).bit_length())
        idx = ((y & 15) << 8) | ((z & 15) << 4) | (x & 15)
        per = 64 // bits
        v = data[idx // per] & 0xFFFFFFFFFFFFFFFF
        off = (idx % per) * bits
        pi = (v >> off) & ((1 << bits) - 1)
        return pal[pi].get("Name", "?") if pi < len(pal) else "?"
    return "minecraft:air"


# 沥青路面：悠夏模组的 yuushya:asphalt + 各种标线
ROAD_PREFIX = ("yuushya:asphalt", "yuushya:road_marking")


def _roadish(name):
    return bool(name) and name.startswith(ROAD_PREFIX)


def _surface(x, z):
    h = surface_y(x >> 4, z >> 4)
    if h is None:
        return None
    return h[(z & 15) * 16 + (x & 15)]


def _asphalt_only(name):
    """只有真沥青算"路面高度基准"；标线不算。

    yuushya 的部分 road_marking 是带厚度/凸起的（占 y+1），如果把它当成路面来取高度，
    那一列就会比旁边的沥青高 1 格 —— 视觉上就是「同一条路某半边高了一格」。
    测宽时标线仍算路面的一部分（见 _roadish），但测高不能。
    """
    return bool(name) and name.startswith("yuushya:asphalt")


def _block_state_at(x, z, y):
    """返回该位置方块状态的 dict（含 Name / Properties），没有返回 None。

    和 _block_at 的区别是会带上 blockstate 属性 —— 车道箭头方块的朝向
    （road_marking_arrow_forward 的 facing=north/east/...）就存在 Properties 里，
    那是判断「这条路该往哪个方向开」最可靠的依据。
    """
    key = (x >> 4, z >> 4)
    root = _root_cache.get(key)
    if root is None:
        root = load_chunk(key[0], key[1])
        _root_cache[key] = root
    if root is None:
        return None
    sy = y >> 4
    s = _section_of(root, sy)
    if s is not None:
        bs = s.get("block_states")
        if not bs:
            return None
        pal = bs.get("palette") or []
        if not pal:
            return None
        data = bs.get("data")
        if not data:
            return pal[0]
        bits = max(4, (len(pal) - 1).bit_length())
        idx = ((y & 15) << 8) | ((z & 15) << 4) | (x & 15)
        per = 64 // bits
        v = data[idx // per] & 0xFFFFFFFFFFFFFFFF
        off = (idx % per) * bits
        pi = (v >> off) & ((1 << bits) - 1)
        return pal[pi] if pi < len(pal) else None
    return None


ARROW_BLOCKS = (
    "yuushya:road_marking_arrow_forward",
    "yuushya:road_marking_arrow_backward",
    "yuushya:road_marking_arrow_left",
    "yuushya:road_marking_arrow_right",
)
DIR_VEC = {"north": (0.0, -1.0), "south": (0.0, 1.0), "east": (1.0, 0.0), "west": (-1.0, 0.0)}


def lane_arrow_dirs(fx, fz, road_y):
    """读该位置路面上的车道箭头，返回 [(kind, 单位方向向量), ...]。

    箭头方块就在路面那一层（和 asphalt 同 y），带 facing 属性：
      road_marking_arrow_forward  facing=north  → 这条路往北开
    """
    out = []
    x, z = int(round(fx)), int(round(fz))
    for dx in (0, -1, 1):
        for dz in (0, -1, 1):
            st = _block_state_at(x + dx, z + dz, road_y)
            if not st:
                continue
            name = st.get("Name", "")
            if name not in ARROW_BLOCKS:
                continue
            props = st.get("Properties") or {}
            facing = props.get("facing", "")
            vec = DIR_VEC.get(facing)
            if vec is None:
                continue
            out.append((name.rsplit("_", 1)[-1], vec))
    return out


ASPHALT_SCAN_DEPTH = 384   # 见 column_asphalt_levels 的说明

# 「同一条路应该在同一层」的容差（格）。离本路中位层超过这个值的点会被拉回来。
# 6 而不是 4：真实匝道每 8 格爬 1~2 格，6 格容差不会误伤；而「跳层」动辄 13~70 格。
LAYER_TOL = 6.0

# 中心校准允许的最大横移（格）。
#
# ⚠ <b>这个上限就是「路都是歪的」的解药</b>。校准本身是拿「横穿扫到的标线 / 箭头范围中点」
#   去修正路段中线，可横穿一次要扫 ±32 格，会把<b>辅路、对面车道、路口横向路</b>的线
#   一起算进来，那个「范围中点」于是偏出十几格。以前上限给了 12 / 15，
#   等于允许整段中间被沿法线推走十几格 —— 端点钉在 howtogo 节点上、中间鼓出去，
#   在车流地图上整条路看着就是斜的。
#   实测 1119 条 route 里有 181 条偏离首尾连线超过 6 格，最大 16.4 格，而且带符号<b>全是负的</b>。
#   howtogo 自己的坐标是准的（它自带的地图上路就是正交通格），所以校准只该补个把格。
MAX_CENTER_SHIFT = 2.0


def column_asphalt_levels(fx, fz, top_y):
    """返回该列<b>所有</b>沥青层的 y，从高到低（连续几层只记顶面）。

    多层立交必须拿到全部层：只取最高会让下层车飞到最上面一层，
    只取最低又会让高架车掉到地面。拿到列表后由调用方按「和上一个点的层最接近」挑，
    这样一条路从头到尾都停在自己那一层上。

    ⚠ <b>下探深度曾经只有 96 格，这是高速车道数大面积错的真因</b>：
      扫描起点 top_y 是 MOTION_BLOCKING（该列<b>最高</b>方块）减一，
      而高速会穿山、下穿立交、进隧道 —— 这时地形顶可能在沥青顶上 100 多格。
      实测 G1 首都高速 id=49（长 1826 格）：沥青恒在 y=123，路线翻过一座
      雪山顶 244，96 格只够扫到 147，于是这一列返回「没有沥青」，
      整段被判成「测不到路面」，车道数退回等级默认值 HIGHWAY.lanes=3。
      175 段高速里 96 段是这么坏的（占 55%），表现为「高速一律 3 车道」。

      现在改成 384 格（24 个 section），并且<b>按 section 遍历</b>：
      先看该 section 的 palette 里有没有沥青方块，没有就整段跳过。
      绝大多数 section 都不含沥青，所以深扫反而比原来逐层逐格查更快。
    """
    x, z = int(round(fx)), int(round(fz))
    key = (x >> 4, z >> 4)
    root = _root_cache.get(key)
    if root is None:
        root = load_chunk(key[0], key[1])
        _root_cache[key] = root
    if root is None:
        return []

    floor_y = top_y - ASPHALT_SCAN_DEPTH
    sections = sorted((s for s in (root.get("sections") or []) if s.get("Y") is not None),
                      key=lambda s: s["Y"], reverse=True)

    levels = []
    prev = None
    for sec in sections:
        sy = sec["Y"]
        y_hi = sy * 16 + 15
        y_lo = sy * 16
        if y_hi < floor_y or y_lo > top_y:
            continue
        bs = sec.get("block_states")
        if not bs:
            continue
        pal = bs.get("palette") or []
        if not pal:
            continue
        # palette 里没有沥青 → 整个 section 跳过（这是速度的来源）
        hit_idx = set(i for i, p in enumerate(pal)
                      if str(p.get("Name", "")).startswith("yuushya:asphalt"))
        if not hit_idx:
            continue

        data = bs.get("data")
        bits = max(4, (len(pal) - 1).bit_length())
        per = 64 // bits
        col_z = (z & 15) << 4
        col_x = x & 15
        for y in range(min(y_hi, top_y), max(y_lo, floor_y) - 1, -1):
            if not data:
                pi = 0
            else:
                idx = ((y & 15) << 8) | col_z | col_x
                v = data[idx // per] & 0xFFFFFFFFFFFFFFFF
                pi = (v >> ((idx % per) * bits)) & ((1 << bits) - 1)
            if pi not in hit_idx:
                continue
            if prev is None or prev - y > 1:
                levels.append(y)
            prev = y
    return levels


def collect_arrow_dirs(fx, fz, nx, nz, road_y, half=14):
    """沿路段法线<b>横穿整个路面</b>扫描，返回 [(横向偏移 k, 方向向量), ...]。

    只扫中心几个点是不够的：双向路的两侧车道箭头方向相反，
    一边有箭头、另一边没箭头的情况也很常见。必须横向铺开看全。

    ⚠ 直行箭头方块画在<b>车道中心</b>上，所以：
      · 相邻箭头的横向间距 = 车道宽
      · 所有箭头的横向范围中点 = 这条路的真实中心线
    这两个信息比按「连续沥青宽度」反推准得多。
    """
    out = []
    for k in range(-half, half + 1):
        px = int(round(fx + nx * k))
        pz = int(round(fz + nz * k))
        # ⚠ 箭头方块比路面<b>高一层</b>（实测路面 asphalt/车道线在 y=70，
        #   road_marking_arrow_forward 在 y=71）。只扫路面那一层会一个都读不到 ——
        #   这正是之前「箭头校正完全没生效、单向数一点没变」的原因。
        for dy in (0, 1):
            st = _block_state_at(px, pz, road_y + dy)
            if not st:
                continue
            if st.get("Name", "") != "yuushya:road_marking_arrow_forward":
                continue
            facing = (st.get("Properties") or {}).get("facing", "")
            vec = DIR_VEC.get(facing)
            if vec is not None:
                out.append((k, vec))
                break
    return out


def scan_lane_marks(fx, fz, nx, nz, road_y, half=32, gap_stop=3):
    """横穿路面扫描所有车道划线，返回它们的横向位置列表。

    ⚠ <b>虚线和实线是同一批方块</b>（都是 yuushya:road_marking_*），
      区别只在于沿路方向的连续性（虚线隔几格一个、实线每格都有），
      所以不能按方块名去区分「车道线 / 中央线」—— 那是我之前的误解。
      正确做法：横穿一次，每条划线在横截面上只占 1 格，数个数就是线条数。
      箭头方块另算（road_marking_arrow_*），这里排除。

    ⚠⚠ <b>必须按「路面边界」截断，不能一路扫到 half。</b>
      主路和辅路常常只隔十几格 —— 实测「高穗大道」在 z=-610、
      「高穗大道辅路」在 z=-628，间距 18 格，中间是绿化带。
      一路扫 ±32 格的话，辅路这一扫会<b>把主路的车道线当成自己的</b>，
      数出来的线数翻倍 → 辅路被判成 6 车道（它只有 36 格宽，每向 18 格，
      6 车道要 24 格）→ 车流按 6 车道铺，直接铺到人行道上。

      所以：<b>从中心向两侧扩，连续 gap_stop 格既不踩在沥青上、也不踩在标线上，就认为
      越过了路面边界，立刻停。</b>绿化带、人行道、路缘石都会触发这个截断。

      为什么不用「按实测宽度算半径」：`measure_width` 本身会被中心偏移带偏
      （实测主路 44 格只量到 21 格），拿它定半径会形成循环依赖，
      实测把全路网 1 车道的比例从 367 推到 535。路面边界是硬事实，不受测量误差影响。
    """
    on_road = {}
    marks = []
    for k in range(-half, half + 1):
        px = int(round(fx + nx * k))
        pz = int(round(fz + nz * k))
        road = False
        for dy in (0, 1):
            st = _block_state_at(px, pz, road_y + dy)
            if not st:
                continue
            nm = st.get("Name", "")
            if nm.startswith("yuushya:asphalt") or nm.startswith("yuushya:road_marking"):
                road = True
                if nm.startswith("yuushya:road_marking_") and "arrow" not in nm:
                    marks.append(k)
                break
        # ⚠⚠ <b>必须往上再看一格：上方有实体方块就说明这格不可通行。</b>
        #
        # 中央绿化带 / 路缘石是<b>凸起</b>的：实测 (-516,35) 那一列
        #   y=65 是 yuushya:asphalt（沥青确实在）
        #   y=66 是 quark:oak_hedge（绿化带高出来一格）
        # 只看 road_y 的话这格完全像路面，于是绿化带被当成车道，
        # 车流把它算进路宽、还往上面铺车道 —— 就是「车开进绿化带」。
        #
        # measure_width 里早就有这个判断（above 不是空气就 break），
        # scan_lane_marks 一直没有，两边口径不一致。
        # 标线不算遮挡：yuushya 的部分 road_marking 是带厚度的，会占 y+1。
        if road:
            up = _block_state_at(px, pz, road_y + 1)
            if up:
                upn = up.get("Name", "")
                if upn and not upn.endswith("air") and "road_marking" not in upn:
                    road = False
        on_road[k] = road

    # 从中心往两侧扩，越过路面边界就停
    #
    # ⚠⚠ <b>必须先跳过中央分隔带。</b>
    #   howtogo 的路径点落在路中间，而双向主干道中间就是绿化带 ——
    #   实测 (-516,35) 的横截面：中心 k=0 是 oak_hedge，k=-1/-2 也是绿化带，
    #   真正的左车道从 k=-4 才开始。
    #   如果从中心直接数「连续非路面」，3 格就触发截断，<b>整条左车道全丢</b>，
    #   宽度只算到右侧 15 格（真实 33 格），车流于是按一半宽度铺车道。
    #
    #   所以分两个阶段：
    #     ① 还没踩到路面时（started=False）：允许连续跳过最多 CENTER_SKIP 格 ——
    #        这段就是中央分隔带 / 路口内部，跳过它是正常的；
    #     ② 已经踩到路面之后（started=True）：连续 gap_stop 格非路面才算是到了路缘。
    started = False
    keep = set()
    for sgn in (1, -1):
        gap = 0
        started = False
        k = 0
        while True:
            k += sgn
            if k < -half or k > half:
                break
            if on_road.get(k, False):
                gap = 0
                started = True
                keep.add(k)
            else:
                gap += 1
                if started:
                    if gap >= gap_stop:
                        break
                else:
                    if gap > CENTER_SKIP:
                        break
    return [m for m in marks if m in keep]


def classify_marks(fx, fz, nx, nz, tx, tz, road_y, marks, span=8):
    """把每条划线分类成「虚线 / 实线」。

    沿<b>切线</b>（路段走向）方向采样 ±span 格，统计那条线上有多少格有划线：
      · 出现率高（≥75%）→ 实线
      · 出现率低 → 虚线（隔几格一个）

    ⚠ 虚线和实线是<b>同一批方块</b>，区别只在纵向连续性，不能靠方块名分辨。
    这个分类的用途是判断「车道」和「应急车道」：
    两条实线之间的那条带（两侧全程实线）就是应急车道 / 非机动车道，不算行车道。
    """
    out = []
    for k in marks:
        px = int(round(fx + nx * k))
        pz = int(round(fz + nz * k))
        hits = 0
        for t in range(-span, span + 1):
            qx = int(round(px + tx * t))
            qz = int(round(pz + tz * t))
            for dy in (0, 1):
                st = _block_state_at(qx, qz, road_y + dy)
                if not st:
                    continue
                nm = st.get("Name", "")
                if nm.startswith("yuushya:road_marking_") and "arrow" not in nm:
                    hits += 1
                    break
        ratio = hits / (2.0 * span + 1.0)
        # 阈值放到 0.85：虚线在 ±8 格窗口里通常命中 40~60%，实线命中 100%。
        # 用 0.75 太松，会把长虚线段也判成实线 → 相邻两道都「实线」→ 整段车道数掉到 1。
        out.append((k, ratio >= 0.85))
    return out


def has_road_fence(fx, fz, nx, nz, road_y, half=20):
    """路面两侧有没有道路护栏（yuushya:road_fence）。

    <b>有护栏的一定不是单行道</b> —— 护栏就是用来把对向车流隔开的，
    所以只要探到护栏，就直接按双向处理，不再看方向字段。
    fence 通常立在路面上一层（road_y + 1），两层都要查。
    """
    for k in range(1, half + 1):
        for sgn in (1, -1):
            px = int(round(fx + nx * k * sgn))
            pz = int(round(fz + nz * k * sgn))
            for dy in (0, 1):
                st = _block_state_at(px, pz, road_y + dy)
                if st and "road_fence" in st.get("Name", ""):
                    return True
    return False


def _asphalt_at(x, z, top_y):
    """单列：从 top_y 往下找第一个沥青方块，返回其 y。"""
    key = (x >> 4, z >> 4)
    root = _root_cache.get(key)
    if root is None:
        root = load_chunk(key[0], key[1])
        _root_cache[key] = root
    if root is None:
        return None
    for y in range(top_y, top_y - 20, -1):
        if _asphalt_only(_block_at(root, x, y, z)):
            return y
    return None


def _is_asphalt_at(x, z, y):
    """该列 y 这一层是不是沥青方块。"""
    key = (x >> 4, z >> 4)
    root = _root_cache.get(key)
    if root is None:
        root = load_chunk(key[0], key[1])
        _root_cache[key] = root
    if root is None:
        return False
    return _asphalt_only(_block_at(root, x, y, z))


def road_surface_y(fx, fz, top_y, pick_low=False):
    """找路面所在 y。

    @param pick_low 立交分层用：True 取<b>最低</b>那层沥青（下穿通道 / 隧道），
                    False 取最高那层（地面、高架）。

    ⚠ 立交必须按 layer 取层，不能一律用最高的：
      下穿通道（layer=-1）上面还压着一条主路，MOTION_BLOCKING 给的是上层，
      车就会「飞过上面的十字路口」而不是从前面的通道穿过去。
    """
    x, z = int(round(fx)), int(round(fz))
    for radius in (0, 1, 2):
        levels = []
        for dx in range(-radius, radius + 1):
            for dz in range(-radius, radius + 1):
                if radius > 0 and abs(dx) != radius and abs(dz) != radius:
                    continue          # 只扫外圈
                cx, cz = x + dx, z + dz
                prev = None
                for y in range(top_y, top_y - 48, -1):
                    if not _is_asphalt_at(cx, cz, y):
                        continue
                    # 连续几层沥青只算同一层（记录该连续段的顶）
                    if prev is None or prev - y > 1:
                        levels.append(y)
                    prev = y
        if levels:
            return min(levels) if pick_low else max(levels)
    return None


# 中央隔离带最多允许跳过几格（绿化带 / 隔离栏 / 中央分隔带）。
# 城市主干道中间那条绿化带 + 护栏实测能到 8~12 格，之前设 4 太小 ——
# 宽隔离带的路会有一侧量不到路面，宽度少一半、中心偏移也跟着错。
# 这里放宽到 12：循环里一遇到路面就停，所以不会跳过真正的对向车道。
# ⚠ 从路径点往外「跳」多少格才认为踩到路面。路径点落在中央分隔带正中时，
#   这个值必须大于分隔带宽度的一半 —— 实测「高穗大道」的绿化带超过 12 格，
#   用 12 会导致对面那侧永远找不到路面（eb=0），宽度只剩单侧的一半
#   （36 格的主路被量成 22 格）。
CENTER_SKIP = 20


def _root_of(x, z):
    """取（或加载）该列所在区块的 NBT root。"""
    key = (x >> 4, z >> 4)
    root = _root_cache.get(key)
    if root is None:
        root = load_chunk(key[0], key[1])
        _root_cache[key] = root
    return root


def measure_width(x, z, nx, nz, span=30):
    """从路中心沿法线 (nx,nz) 两侧量铺装宽度（格）。

    路上有三种东西会让"从中心一直数连续沥青"失效：
      1. 车道标线 —— 单格，不是 asphalt，要跨过去；
      2. 中央隔离带 —— 有时候就是中央绿化带，中心点本身不是路面，
         所以得先往外跳过它，再开始量；
      3. 辅道 —— 主路和辅道之间隔绿化带，那是另一条路，不能算进本路宽度。
    因此：先跳到最近的一块路面，再往外数连续路面（只容忍 1 格标线），
    遇到绿化带就停。最后把两侧的"车道宽"相加，中央隔离带不计入 width。

    ⚠ <b>起点必须能自动下探</b>：原实现写死 `sy = _surface(x,z)`（该列最高方块），
      然后在 sy-1 找路面。可高速会穿山、会从高架下面过 —— 这时 sy-1 是山体/上层结构，
      一块沥青都没有，函数直接返回 None，整段退回等级默认宽度 prof["w"]=12。
      实测 175 段高速里有 96 段是这么坏的：27 格宽的路被当成 12 格，
      车流于是只在中间铺 12 格宽的车道 —— 这就是「车偏在车道一半」的直接原因。
      现在地表若不含路面，就往下找最近的一层沥青当作路面层。
    """
    sy = _surface(x, z)
    if sy is None:
        return None
    root = _root_of(x, z)
    if not _roadish(_block_at(root, x, sy - 1, z)):
        lv = column_asphalt_levels(x, z, sy)
        if not lv:
            return None
        sy = lv[0] + 1          # 最靠近地表的那层沥青

    def measure_side(sign):
        """返回 (start, end)：该侧第一块路面到最后一格连续路面的距离"""
        start = 0
        for k in range(1, CENTER_SKIP + 1):
            bx = int(round(x + nx * k * sign))
            bz = int(round(z + nz * k * sign))
            if _roadish(_block_at(_root_of(bx, bz), bx, sy - 1, bz)):
                start = k
                break
        if start == 0:
            return 0, 0

        last, gap = start, 0
        for k in range(start, span + 1):
            bx = int(round(x + nx * k * sign))
            bz = int(round(z + nz * k * sign))
            root2 = _root_of(bx, bz)
            # ⚠ 车道边界判定：看「路面正上方一格」有没有方块。
            #   路面本身在 sy-1，所以 sy 这一层就是贴着地面的那个空气位；
            #   一旦不是空气，说明到了路缘 / 隔离栏 / 绿化带 / 人行道 —— 立刻到头。
            #   但<b>标线不算</b>：yuushya 的部分 road_marking 是带厚度的（占 y+1），
            #   若把它当边界，宽度会截断在第一条车道线上（量出来只有几格），
            #   车道数随之偏小、车就压线跑。标线属于路面，必须跳过继续量。
            above = _block_at(root2, bx, sy, bz)
            if above and not above.endswith("air") and "road_marking" not in above:
                break
            name = _block_at(root2, bx, sy - 1, bz)
            if _roadish(name):
                last, gap = k, 0
            else:
                gap += 1
                if gap > 0:      # 标线已在 _roadish 内，真正的非路面一格就停
                    break
        return start, last

    sa, ea = measure_side(1)
    sb, eb = measure_side(-1)

    # ⚠⚠ <b>宽度必须是「从最左车道外缘到最右车道外缘」的全跨度，要含中央分隔带。</b>
    #
    # ⚠ measure_side 返回的 sa/ea/sb/eb 都是<b>离路径点的距离（正数）</b>，
    #   不是带符号的偏移 —— k 是从 1 数到 span 的。所以：
    #     全跨度 = ea（右侧最远）+ eb（左侧最远）+ 1（中心那一格）
    #   这个式子<b>自动包含</b>中间的中央分隔带（sa-1 + sb-1 那一段）。
    #
    # 以前写的是「两侧车道宽度之和」(ea-sa+1)+(eb-sb+1)，把中间那段漏掉了。
    # 而以中央绿化带为中心的双向路（本服主干道几乎都是这种）：
    #     实测 ea=10、eb=10、绿化带 6~8 格
    #     → 旧公式给 12（漏绿化带），车流按 12 格从路径点往两边铺，
    #       车道正好铺进绿化带 —— 这就是「车开进路中间绿化带」。
    #
    # （中途试过写成 ea - eb + 1，那是把 eb 当负偏移了，对称路会算出 1 格宽，错得离谱。）
    if not ea and not eb:
        return None
    width = ea + eb + 1
    if width <= 0:
        return None

    # 中心偏移：真实路面中点相对路径点的偏移。
    # 右侧铺到 ea、左侧铺到 eb（都是距离），所以中点偏移 = (ea - eb) / 2。
    shift = (ea - eb) / 2.0

    # 中央分隔带：两侧都要先跳过 2 格以上才踩到路面，说明中间那块不是车道
    # （绿化带 / 隔离墩 / 路缘）。调用方据此写 median_left_hand，
    # 车流拿到这个字段才会在中间留出分隔带，不往绿化带上铺车道。
    has_median = (sa > 2 or sb > 2)
    return width, shift, has_median


def _shift_pts_weighted(pts, dx, dz):
    """按位置加权地把整段点横移 (dx,dz)：<b>两端点权重 0，中间权重 1</b>。

    ⚠ 这是「车在路口内凭空消失」的直接成因，必须钉住端点：
      howtogo 的段首尾落在路口节点上，相邻两段共享同一个节点。
      中心校准（测宽中线 / 箭头中点 / 划线中点）如果把<b>整段</b>平移，
      端点就跟着走了，于是 A 段的尾点和 B 段的头点错开 ——
      实测 509/987 个节点的端点是错开的，最严重的差 25 格。
      车流按段生成车，A 段的车走到端头就消失，B 段的车在别处重新出现。

      改成端点权重 0 之后，端点永远等于 howtogo 节点坐标（x+0.5, z+0.5），
      相邻段天然严丝合缝；中间部分仍然被校准到真实路面中心。
    """
    n = len(pts)
    if n < 3:
        return          # 只有 2 个点时两端都是端点，整段不能动
    half = (n - 1) / 2.0
    for i, p in enumerate(pts):
        w = min(i, n - 1 - i) / half
        if w <= 0.0:
            continue
        p[0] = round(p[0] + dx * w, 2)
        p[2] = round(p[2] + dz * w, 2)

# ---------------------------------------------------------------- main

d = json.load(open(SRC, encoding="utf-8"))
# ⚠ 主循环里还有一个局部变量也叫 d（`d = math.hypot(...)`，用来算段长），
#   会把这里的 d 覆盖成 float。文件末尾的「节点级端点对齐」要重新用原始路网数据，
#   所以先存一个不会被覆盖的别名。
HTG = d

PROF = {
    # ⚠ HIGHWAY 的 lanes 是「测不到路面时」的兜底值。实测这个存档里的高速
    #   （G1/G2 首都高速、各条二环）是 <b>纯沥青、不画标线</b> 的铺装，
    #   横穿 68 格只见到 26~29 格连续沥青、零条 road_marking。
    #   27 格宽双向 = 每向 13.5 格 = 2 条行车道（各 4 格）+ 1 条应急车道 ✓
    #   所以兜底值必须是 2，不能是 3 —— 原来写 3，96 段高速全成了 3 车道。
    "HIGHWAY": dict(w=12, v=100, den=12, lanes=2),
    "ROAD": dict(w=8, v=50, den=8, lanes=2),
    "PATH": dict(w=3, v=20, den=4, lanes=1),
}

# ---------------------------------------- 合并「无名连接段」串起来的堆叠节点
#
# ⚠⚠ <b>这是「主路 + 辅路 + 横路 = 3 个路口 / 3 条停止线」的治本解法。</b>
#
# howtogo 会把垂直堆叠的几个路口节点用<b>无名连接段</b>串起来。实测 (160,-610)：
#
#     节点 280 (160,-591)  东方红路（南北）
#        ↕ seg377  无名段，19 格
#     节点 236 (160,-610)  高穗大道 主路（东西）
#        ↕ seg385  无名段，18 格
#     节点 283 (160,-628)  高穗大道辅路（东西）+ 东方红路（南北）
#
# 车流模组把<b>每条 route 当成一条路</b>算几何相交。那两条无名段本身也是 route，
# 于是「无名段 × 主路」「无名段 × 辅路」「东方红路 × 辅路」各成一个路口 ——
# 一个物理路口冒出 3 条停止线。而它的 Node 是 `Math.round(x*2)` 的整数，
# 靠「距离足够近」自动合并根本不可能（相距 18 格）。
#
# 解法：沿无名段找连通链，把链上所有节点的<b>坐标统一到锚点</b>
# （锚点 = 链上挂着最多「有名段」的那个节点，也就是真正的主路口），
# 然后删掉链内那些长度变成 0 的无名段。
#
# 形变都极小，肉眼看不出：
#   · 辅路 356 格长，西端挪 18 格 → 斜率 2.9°
#   · 东方红路北段 103 格，延长 19 格 → 10°
#   · 两条无名段两端重合 → 长度 0 → 直接删除
#
# MERGE_LINK_MAX 限制链的跨度：超过这个值的无名段是真正的连接道（不是路口内部
# 的短连接），合了会把路拽得很歪，所以不碰。
MERGE_LINK_MAX = 40.0
MERGE_LINKS = False   # ⚠ 已停用：实测会把辅路两端都拽到主路上（辅路 1 车道变 3 车道），见函数注释


def _merge_anonymous_links():
    nodes_by_id = {n["id"]: n for n in HTG["nodes"]}
    segs = HTG["segments"]
    anon = [s for s in segs if not (s.get("name") or "").strip()]
    if not anon:
        return

    # 无名段建图：<b>只有足够短的那些</b>才建边。
    #
    # ⚠ 不能先取「连通分量」再检查跨度 —— 实测会翻车：
    #   (160,-610) 那组是 236 ↔ 280（19 格）、236 ↔ 283（18 格），
    #   但 280 又通过另一条无名段连到 (164,-591)，再连到 (1,-591)（159 格）。
    #   整个分量跨度 159 格 → 超过上限 → <b>整组被跳过</b>，
    #   于是真正该合并的三连节点一个都没合（辅路端点还留在 -627.5）。
    #   所以改成「逐条短无名段」用并查集合并：长连接道本身不建边，
    #   也就不会把那头的远端节点拽进来。
    def _seg_len(s):
        return math.hypot(s["xs"][-1] - s["xs"][0], s["zs"][-1] - s["zs"][0])

    uf = {}

    def _find(a):
        uf.setdefault(a, a)
        while uf[a] != a:
            uf[a] = uf[uf[a]]
            a = uf[a]
        return a

    def _union(a, b):
        ra, rb = _find(a), _find(b)
        if ra != rb:
            uf[ra] = rb

    linked = 0
    for s in anon:
        L = _seg_len(s)
        if L <= MERGE_LINK_MAX:
            _union(s["from"], s["to"])
            linked += 1

    if not linked:
        return

    comps_map = {}
    for nid in list(uf.keys()):
        comps_map.setdefault(_find(nid), []).append(nid)
    comps = [c for c in comps_map.values() if len(c) >= 2]

    # 每个节点挂着多少「有名段」
    named_cnt = {}
    for s in segs:
        if not (s.get("name") or "").strip():
            continue
        named_cnt[s["from"]] = named_cnt.get(s["from"], 0) + 1
        named_cnt[s["to"]] = named_cnt.get(s["to"], 0) + 1

    moved = {}
    orig = {}
    merged = 0
    for comp in comps:
        pts = [nodes_by_id[n] for n in comp if n in nodes_by_id]
        if len(pts) < 2:
            continue
        # 锚点：挂着最多有名段的那个（真正的主路口）
        anchor = max(comp, key=lambda n: (named_cnt.get(n, 0), -n))
        a = nodes_by_id.get(anchor)
        if a is None:
            continue
        for nid in comp:
            if nid != anchor:
                nd = nodes_by_id.get(nid)
                if nd is None:
                    continue
                moved[nid] = (a["x"], a["z"])
                orig[nid] = (nd["x"], nd["z"])   # 原坐标，插过渡点要用
        merged += 1

    if not moved:
        return

    # 1) 节点坐标
    for nid, (nx, nz) in moved.items():
        nd = nodes_by_id.get(nid)
        if nd is not None:
            nd["x"], nd["z"] = nx, nz

    # 2) 段端点挪到锚点 —— <b>但必须在路口那端先插一个过渡点</b>。
    #
    # ⚠ 直接改端点会把整条路拽成斜线：howtogo 的段只有首尾两个点，
    #   实测辅路 356 格长、两端各偏 18 格，于是整条辅路斜着贴到主路上，
    #   车道数从 1 被扫成 5（扫描到主路的标线）。
    #
    #   正确做法：段变成 [新端点, 过渡点, …, 原另一端点]
    #   —— 只有前 20 格是斜的（一段很短的引道），其余保持原位不歪。
    TRANS_LEN = 20.0
    for s in segs:
        n = len(s["xs"])

        if s["from"] in moved:
            nx, nz = moved[s["from"]]
            ox, oz = orig.get(s["from"], (s["xs"][0], s["zs"][0]))
            qx, qz = s["xs"][min(1, n - 1)], s["zs"][min(1, n - 1)]
            vx, vz = qx - ox, qz - oz
            L = math.hypot(vx, vz)
            if L > TRANS_LEN:
                k = TRANS_LEN / L
                s["xs"].insert(1, int(round(ox + vx * k)))
                s["zs"].insert(1, int(round(oz + vz * k)))
            s["xs"][0], s["zs"][0] = nx, nz

        if s["to"] in moved:
            n = len(s["xs"])          # from 端可能刚插过点
            nx, nz = moved[s["to"]]
            ox, oz = orig.get(s["to"], (s["xs"][n - 1], s["zs"][n - 1]))
            qx, qz = s["xs"][max(0, n - 2)], s["zs"][max(0, n - 2)]
            vx, vz = qx - ox, qz - oz
            L = math.hypot(vx, vz)
            if L > TRANS_LEN:
                k = TRANS_LEN / L
                s["xs"].insert(n - 1, int(round(ox + vx * k)))
                s["zs"].insert(n - 1, int(round(oz + vz * k)))
            s["xs"][-1], s["zs"][-1] = nx, nz

    # 3) 删掉长度变成 0 的段（就是链内的无名连接段）
    before = len(segs)
    kept = []
    for s in segs:
        zero = (s["xs"][0] == s["xs"][-1] and s["zs"][0] == s["zs"][-1]
                and not (s.get("name") or "").strip())
        if not zero:
            kept.append(s)
    HTG["segments"] = kept
    print("合并堆叠节点：%d 组，挪动 %d 个节点，删除零长度段 %d 条"
          % (merged, len(moved), before - len(kept)))


if MERGE_LINKS:
    _merge_anonymous_links()


# 先把所有点用到的区块读一遍。
# ⚠ 必须按<b>加密采样点</b>收集，不能只收集 howtogo 的原始端点：
#   加密点会落在端点之间的其它区块，那些区块若没读，采样返回 None，
#   随后被前后点插值成一条假斜坡（实测某段 54 格长、实际路面恒为 70，
#   网里的 y 却被插成 69.43→68.76 一路下坡，车就陷进去了）。
needed = set()
SAMPLE_STEP_PRE = 8.0
for s in d["segments"]:
    for i in range(len(s["xs"])):
        needed.add((int(s["xs"][i]) >> 4, int(s["zs"][i]) >> 4))
    for i in range(len(s["xs"]) - 1):
        ax, az = s["xs"][i], s["zs"][i]
        bx, bz = s["xs"][i + 1], s["zs"][i + 1]
        dd = math.hypot(bx - ax, bz - az)
        st = max(1, int(math.ceil(dd / SAMPLE_STEP_PRE)))
        for k in range(st):
            t = k / st
            px = int(round(ax + (bx - ax) * t))
            pz = int(round(az + (bz - az) * t))
            needed.add((px >> 4, pz >> 4))
print("需要读取的区块:", len(needed))

heights = {}
hit = 0
for n, (cx, cz) in enumerate(sorted(needed)):
    h = surface_y(cx, cz)
    heights[(cx, cz)] = h
    if h is not None:
        hit += 1
    if (n + 1) % 200 == 0:
        print("  %d/%d" % (n + 1, len(needed)))
print("成功取到地形的区块:", hit, "/", len(needed))

routes = []
skipped = 0
for s in d["segments"]:
    prof = PROF.get(s["roadClass"], PROF["ROAD"])
    pts = []
    ok = True
    ys = []
    # ⚠ 沿路段加密采样：howtogo 每条路基本只给首末两个点，中间的地形起伏全丢了。
    #   车流按这两点直线插值高度 —— 坡道、起伏、立交引道上就会「悬空或陷进地里」。
    #   这里按 SAMPLE_STEP 格插点，每个点都去读真实地面高度，坡度就能贴合。
    #   点数变多会让 JSON 变大，但这是唯一能让车踩着地面的办法。
    SAMPLE_STEP = 8.0
    seg_pts = []
    for i in range(len(s["xs"]) - 1):
        ax, az = s["xs"][i], s["zs"][i]
        bx, bz = s["xs"][i + 1], s["zs"][i + 1]
        d = math.hypot(bx - ax, bz - az)
        steps = max(1, int(math.ceil(d / SAMPLE_STEP)))
        for k in range(steps):
            t = k / steps
            seg_pts.append((ax + (bx - ax) * t, az + (bz - az) * t))
    seg_pts.append((s["xs"][-1], s["zs"][-1]))

    # 逐点取高度：每列先收集<b>全部</b>沥青层，再按「与上一个点的层最接近」挑选。
    # ⚠ 多层立交只取最高会让下层车飞到最上面，只取最低会让高架掉到地面；
    #   只有按连续性选层，一条路才能从头到尾停在自己那一层上。
    #   （这也是取代「MOTION_BLOCKING + 单独精查」的做法 —— 那套只能拿到一层。）
    cols = []
    tops = []
    for (fx, fz) in seg_pts:
        x, z = int(round(fx)), int(round(fz))
        h = heights.get((x >> 4, z >> 4))
        if h is None:
            cols.append([])
            tops.append(None)
            continue
        top = h[(z & 15) * 16 + (x & 15)] - 1
        if top <= -50:
            cols.append([])
            tops.append(None)
            continue
        tops.append(top)
        # 该列扫不到沥青就先留空，交给后面的插值 ——
        # 绝不能拿 MOTION_BLOCKING 冒充「某一层」，那会破坏整段的层连续性
        # （实测会让相邻点落差从 29 涨到 192）。
        cols.append(column_asphalt_levels(fx, fz, top))

    # 整条路一条沥青都扫不到（混凝土 / 石砖铺装）：退回 MOTION_BLOCKING，
    # 否则这条路段会被整个跳过（实测 1162 → 709）。
    if not any(cols):
        cols = [[t] if t is not None else [] for t in tops]

    valid = [i for i, lv in enumerate(cols) if lv]
    if len(valid) < 2:
        skipped += 1
        continue

    ys = [None] * len(seg_pts)
    cur = None
    for i, lv in enumerate(cols):
        if not lv:
            continue
        if cur is None:
            cur = lv[0]
        else:
            cur = min(lv, key=lambda y: abs(y - cur))
        ys[i] = cur + 1        # 对齐 MOTION_BLOCKING 的语义（方块 y + 1）

    # 缺失点用前后有效点插值补齐
    for i in range(len(ys)):
        if ys[i] is not None:
            continue
        prev = None
        nxt = None
        for j in valid:
            if j < i:
                prev = j
            elif j > i:
                nxt = j
                break
        if prev is None:
            ys[i] = ys[nxt]
        elif nxt is None:
            ys[i] = ys[prev]
        else:
            t = (i - prev) / (nxt - prev)
            ys[i] = ys[prev] + (ys[nxt] - ys[prev]) * t

    # ⚠ 段内跳层的处理<b>不在这里做</b> —— 详见文件末尾「按路名统一层」。
    #   这里曾经试过「段内主层投票」（按 4 格分箱取本段出现最多的层，把离它 >4 的点
    #   拉回来），段内确实不再抖了，但它让<b>每一段各自锁层</b>：howtogo 把一条路
    #   拆成很多段，各段投票结果不同，于是路口两端一边 78 一边 148 ——
    #   实测路口处 y 落差 >2 的节点从 77 涨到 <b>133</b>，
    #   表现为「车在路口内凭空消失、又在十几格高的地方重新出现」。
    #   投票的正确粒度是<b>路名</b>而不是段，见文件末尾。

    # ⚠ 孤立 +1 格尖刺：MOTION_BLOCKING 相邻列差 1 格是常态（台阶 / 半砖 / 标线厚度），
    #   加密采样后会变成「单个点比前后都高 1 格」，车流按点插值时那一段就被抬起一格，
    #   视觉上像「某半边车道高了一格」。只削这种孤立尖刺（前后彼此相等或差 1），
    #   单调变化（真实坡道）不动。
    for i in range(1, len(ys) - 1):
        if ys[i] > ys[i - 1] and ys[i] > ys[i + 1] and abs(ys[i + 1] - ys[i - 1]) <= 1:
            ys[i] = max(ys[i - 1], ys[i + 1])

    # （原来这里有一段「对 layer==0 再做一次精查」的逻辑，已被上面的
    #  「收集全部沥青层 + 按连续性选层」完全取代 —— 那套只能拿到一层，
    #   而且每次都要重新 load 区块，现在统一在 cols 阶段一次做完。）

    # ⚠ 立交污染：Heightmaps.MOTION_BLOCKING 是<b>区块级</b>高度图，每列只给最高的方块。
    #   地面道路一旦走到高架正下方，那一列的高度就被抬到高架顶 ——
    #   表现为「下层车突然飞上去」。这里只对 layer==0（地面层）做压制：
    #   地面路应该是连续的，所以用整段中位数把明显突兀的点拉回来。
    #   layer>0 是高架本身，取最高正是它自己，不动。
    if int(s.get("layer", 0)) == 0 and len(ys) >= 2:
        # ① 单点突变：相邻落差 > 8 格的一律拉回邻点（真实坡度不会一步跳 8 格）
        for i in range(1, len(ys)):
            if abs(ys[i] - ys[i - 1]) > 8:
                ys[i] = ys[i - 1]
        for i in range(len(ys) - 2, -1, -1):
            if abs(ys[i] - ys[i + 1]) > 8:
                ys[i] = ys[i + 1]
        # ② 平滑后若仍有大落差（整段一半被高架压住时中位数也没用），
        #    以最低点为基准封顶：地面道路不会比它自己最低处高出一大截。
        lo = min(ys)
        if max(ys) - lo > 12:
            # ⚠ 只削掉离群的<b>高</b>点，绝不向下压：之前写的是 lo+2，
            #   一旦这段的最低点本身是个异常低值，整段会被压到地下，
            #   表现就是「部分车陷进地里」。削高不会低于原始值，所以安全。
            ys = [min(v, lo + 12) for v in ys]

    for i, (fx, fz) in enumerate(seg_pts):
        x, z = int(round(fx)), int(round(fz))
        pts.append([round(x + 0.5, 2), float(ys[i]) - 1.0, round(z + 0.5, 2)])

    # 路面宽度：沿路段中点、垂直于走向扫沥青铺装的连续宽度
    width = None
    mid_median = False         # 中点处是否有中央分隔带 → 决定要不要写 median_left_hand
    phys_width = None          # 物理宽度快照（只由 measure_width 决定），见下方说明
    lanes = None
    lane_from_marks = False    # lanes 是否来自车道线判定（True 时里面已扣过应急车道）
    applied_shift = 0.0        # 已经对 pts 施加过的横向平移量（后面箭头校准要在此基础上修正）
    if s["roadClass"] != "PATH":
        x0, z0 = s["xs"][0], s["zs"][0]
        x1, z1 = s["xs"][-1], s["zs"][-1]
        mx, mz = (x0 + x1) // 2, (z0 + z1) // 2
        dx, dz = x1 - x0, z1 - z0
        L = math.hypot(dx, dz)
        # ⚠ 路段太短就是路口内的连接段：它的中点在路口中心，
        #   沿法线横扫会把<b>横向那条马路</b>整条量进来。
        #   实测一段 4 格长的连接段被量成 30 格宽 → 4 车道 → 车流在那 4 格里
        #   铺出 31 格宽的 8 条车道，所有车并排挤成一坨。
        #   这种路段一律不采用实测宽度，退回该等级的默认值。
        if L > 1.0 and L < 12.0:
            L = 0.0
        if L > 1.0:
            nxp, nzp = -dz / L, dx / L
            # 沿路段取三处采样再取中位数：路口那一处会横向穿过别的路、
            # 量出来特别宽，单点会把整条路的车道数带跑。
            samples = []
            mid_shift = 0.0
            mid_median = False
            for t in (0.25, 0.5, 0.75):
                px = int(round(x0 + (x1 - x0) * t))
                pz = int(round(z0 + (z1 - z0) * t))
                wv = measure_width(px, pz, nxp, nzp)
                if wv is not None:
                    samples.append(wv[0])
                    if t == 0.5:
                        mid_shift = wv[1]       # 中心偏移只在路段中点取一次
                        mid_median = wv[2]      # 中央分隔带（中点处判定）

            # ⚠ 中央分隔带不能只看中点。实测「(-516,35)」那条主干道，
            #   绿化带只在 z≈35 那一段有，而它的<b>中点</b>在 z≈63（那里没绿化带），
            #   于是中点判定为「无分隔带」→ 车流照旧往绿化带上铺。
            #   所以沿整段多点复检：中心那一列<b>沥青上方一格</b>被实体方块挡住，
            #   就是分隔带（绿化带 / 隔离墩比路面高出来一格）。
            _med_hits = 0
            _med_total = 0
            # ⚠ 采样必须够密：绿化带常常只占整条路的一小段
            #   （机场大道 220 格长，绿化带只在 z≈35 附近十几格）。
            #   固定 7 个采样点会正好擦过去，判成「没有分隔带」。
            _med_steps = max(6, int(L / 8.0))
            for _i in range(_med_steps + 1):
                _t = _i / float(_med_steps)
                _px = int(round(x0 + (x1 - x0) * _t))
                _pz = int(round(z0 + (z1 - z0) * _t))
                _sy = _surface(_px, _pz)
                if _sy is None:
                    continue
                _lv = column_asphalt_levels(_px, _pz, _sy + 4)
                if not _lv:
                    continue
                _med_total += 1
                _up = _block_state_at(_px, _pz, _lv[0] + 1)
                if _up:
                    _upn = _up.get("Name", "")
                    if _upn and not _upn.endswith("air") and "road_marking" not in _upn:
                        _med_hits += 1
            if _med_total >= 3:
                # ⚠ 判据是「至少 2 个采样点有遮挡」，不是「半数以上」。
                #   实测「机场大道」（段 12，z 从 -158 到 62）只有 z≈35 那一段有绿化带，
                #   其余是普通双向路 —— 按半数算会被判成「没有分隔带」，
                #   而用户正好站在 z=35，看到的全是车压在绿化带上。
                #   车流的 median_left_hand 是<b>整条路</b>的属性，只能二选一；
                #   这条路确实有分隔带，标上才对，局部没有的那几段顶多多留一格空。
                mid_median = _med_hits >= 2

            if samples:
                samples.sort()
                # 路口那一处会横向穿过别的路、量出来偏大（宽度突变）。
                # 三处里取最小 = 用相邻段的宽度，避免整条路被路口带跑。
                # 再 -1：扫到的连续路面含最外侧那一格路缘/标线，实际车道少一格。
                width = samples[0] - 1
                width = max(3, min(60, width))
                # ⚠ 物理宽度快照。width 后面会被「划线跨度 span_w」覆盖，
                #   而划线扫描的半径又要拿宽度来定 —— 直接用 width 会形成循环依赖：
                #   半径小 → 扫到的线少 → span_w 小 → width 更小 → 半径更小。
                #   实测这样把全路网 1 车道的比例从 367 推到 468。
                #   所以这里存一份「只由 measure_width 决定」的值，专供定扫描半径。
                phys_width = width
                # ⚠ 宽度不可能远大于路段本身长度：路口连接段的中点在路口中央，
                #   沿法线横扫会把<b>横向那条马路</b>整条量进来。
                #   实测一段 34 格长的连接段被量成 39 格宽、5 车道，
                #   车流就在那儿铺满一整片，看起来像「车飞到上面的路口」。
                #   只拦「短于 12 格」不够 —— 20~40 格的路口段同样会被污染。
                #
                # ⚠ 但判据不能是「宽度 > 段长」：宽度现在算的是<b>含中央分隔带的全跨度</b>，
                #   宽路短段（40 格宽、20 格长）天然满足 width > L，会被误杀成 None、
                #   退回等级默认值 —— 实测一改就多出 124 条「变窄」。
                #   真正的路口污染是<b>成倍</b>超出（横扫到横向那条路整条宽度），
                #   所以放宽到「> 段长×2.5 且 > 30 格」才算污染。
                if width > max(L * 2.5, 30.0):
                    width = None
                    lanes = None
                else:
                    # 把中间部分平移到实测路面中心（端点钉住，见 _shift_pts_weighted）
                    if abs(mid_shift) > 0.5 and abs(mid_shift) < MAX_CENTER_SHIFT:
                        _shift_pts_weighted(pts, nxp * mid_shift, nzp * mid_shift)
                        applied_shift = mid_shift
                    # 单侧宽度 / 4 -> 每方向车道数。
                    # ⚠ 必须用 4 而不是 3.5：黑山车流的 RoadStandard 默认 laneWidth=3，
                    #   而它排车道时用的是 laneWidth+1 = 4 格一条，并且会用
                    #   width = (oneWay?lanes:2*lanes)*(laneWidth+1)-1 重新算宽度。
                    #   用 3.5 会把车道数算大，它铺出来比真实路面宽，车就偏到路面上/外。
                    #   （实测横截面里相邻车道线间距正好 4 格，与这个值一致。）
                    lanes = max(1, min(8, int(round((width / 2.0) / 4.0))))

    # ⚠ 单向判定必须看 direction，不能只看 oneWay！
    #   howtogo 的实际数据里 oneWay 全是 false，真正的单向后标志在 direction 上：
    #     TWO_WAY  双向
    #     FORWARD  只允许 from → to
    #     BACKWARD 只允许 to → from
    #   而且几何点（xs/zs）一律是 from→to 顺序存储（实测 1156 段首点靠 from、0 段靠 to），
    #   所以 BACKWARD 要把点序反过来，否则车会沿着"只能反着走"的路正向开 —— 就是逆行。
    direction = (s.get("direction") or "TWO_WAY").upper()
    one_way = bool(s.get("oneWay")) or direction in ("FORWARD", "BACKWARD")
    if direction == "BACKWARD":
        pts = list(reversed(pts))

    # ⚠ 方向判定按两条实地规则来，比 howtogo 的 oneWay / direction 可靠：
    #   ① <b>有道路护栏的一定不是单行道</b> —— 护栏就是隔对向车流的；
    #   ② 箭头方向有正有反 → 双向；只有一侧/全同向 → 单向，点序按箭头校正。
    #   （实测 howtogo 的 oneWay 全是 false，direction 也常和路面箭头不符。）
    if len(pts) >= 2:
        dx = pts[-1][0] - pts[0][0]
        dz = pts[-1][2] - pts[0][2]
        Lp = math.hypot(dx, dz)
        mid = len(seg_pts) // 2
        if Lp > 1.0:
            nx2, nz2 = -dz / Lp, dx / Lp
        else:
            nx2, nz2 = 1.0, 0.0
        road_y2 = int(round(ys[mid])) - 1

        # ⚠⚠ 横向扫描的「越界」问题<b>交给 scan_lane_marks 自己解决</b>，不在这里缩半径。
        #
        # 曾经试过「半径 = 实测半宽」，方向是错的：
        #   measure_width 本身会被中心偏移带偏（实测主路 44 格只量到 21 格），
        #   拿它定半径形成循环依赖 —— 半径小 → 扫到的线少 → span_w 小 → width 更小
        #   → 半径更小。实测把全路网 1 车道的比例从 367 推到 535，反向恶化。
        #
        # 现在半径保持原值，边界由 scan_lane_marks 内的「连续 3 格非路面就停」保证：
        # 主辅路之间隔着绿化带，扫到那里自然截断，不会把对面的车道线算进来。
        fence = has_road_fence(seg_pts[mid][0], seg_pts[mid][1], nx2, nz2, road_y2, half=20)
        arrows = collect_arrow_dirs(seg_pts[mid][0], seg_pts[mid][1], nx2, nz2, road_y2, half=14)
        marks = scan_lane_marks(seg_pts[mid][0], seg_pts[mid][1], nx2, nz2, road_y2, half=32)

        # ⚠⚠ <b>立交匝道不能套用「有护栏 → 双向」。</b>
        #
        # 匝道两侧<b>全是护栏</b>（高架桥面就是这么建的），而它现实中是<b>单向</b>。
        # 实测「高穗立交桥」在 (1158,-592) 这一带有两层：
        #     y=96  direction=FORWARD  → 输出单向 ✓
        #     y=89  direction=TWO_WAY  → 三条宽 8 / 2 车道的匝道（825/826/824）
        # 那三条被 howtogo 标成 TWO_WAY，再被「护栏 → 双向」这条规则锁死，
        # 于是车双向开上匝道 —— 迎面对撞就是<b>逆行</b>，
        # 多条匝道同时双向铺开、互相叠在本就不宽的高架面上，就是<b>乱穿</b>。
        #
        # 判据<b>只用宽度</b>：不看名字、也不看 direction。
        #   · howtogo 把匝道标成 TWO_WAY 本身就是错的，所以 direction 不可信；
        #   · 名字也不可靠 —— 主桥面同样叫「立交桥」，宽 21~23 的 823/827 就是它。
        #   · 但「整条路只有 10 格以内宽」是硬事实：那是单车道匝道，不可能双向。
        # direction=FORWARD/BACKWARD 的段，点序在上面已经按它调整过，直接沿用；
        # TWO_WAY 的段没有可用方向，就按 from→to 走单向 ——
        # 双向迎面对撞远比「方向可能反了」严重。
        # ⚠ 只用<b>实测宽度</b>判断，绝不能用 prof["w"]（等级默认值）。
        #   prof["w"] 对 ROAD 是 8 —— 拿它当宽度的话，所有「测不到宽度」的短段
        #   （路口内的连接段）都会被当成「宽 8 的匝道」强制单向，
        #   实测这样单向 route 从 384 暴涨到 923（82% 的路变成单向），
        #   大批正常双向路被误伤，比原来的问题严重得多。
        #   真正的长匝道能测出宽度，用实测值能正确判出来。
        _is_ramp = isinstance(width, (int, float)) and 0 < width <= 10

        if _is_ramp:
            one_way = True
        elif fence:
            one_way = False          # 有护栏 → 双向，不再看其他判据
        elif arrows:
            dirs_set = set((round(v[0]), round(v[1])) for k, v in arrows)
            ks = sorted(k for k, v in arrows)
            if len(dirs_set) >= 2:
                one_way = False      # 正反都有 → 双向
            else:
                one_way = True       # 全同向 → 单向
                d0 = arrows[0][1]
                if dx * d0[0] + dz * d0[1] < 0:
                    pts.reverse()    # 点序与箭头相反 → 反转

            # ⚠ 直行箭头方块画在<b>车道中心</b>上，所以：
            #   · 所有箭头的横向范围中点 = 这条路的真实中心线（用来校准平移）
            #   · 同一方向的箭头个数 = 每侧车道数（比按宽度反推准）
            center_k = (ks[0] + ks[-1]) / 2.0
            delta = center_k - applied_shift
            if abs(delta) > 0.5 and abs(delta) < MAX_CENTER_SHIFT:
                _shift_pts_weighted(pts, nx2 * delta, nz2 * delta)
                applied_shift = center_k

            # 箭头只用于<b>中心定位</b>，不用来定车道数：
            # 实测高速上常常只扫到 1 个箭头，按箭头数会判成 1 车道
            # （「黄远大道 宽46 却 L1」就是这么来的）。车道数交给宽度 + 物理上限。

        # ⚠ 车道线是判断车道数的<b>第一手依据</b>（虚线和实线是同一批方块，
        #   差别只在沿路方向连不连续，横穿时每条线只占 1 格）。
        #   高速的连续沥青会被中央绿化带 / 护栏截断，宽度法量出来只有 3~7 格，
        #   于是 169 段高速里有 45 段被判成 1 车道 —— 这正是不准的根源。
        #   规则：
        #     · 间距 < 3 格的相邻划线合并（只并真正的双线 / 边线，它们间距是 1~2 格）；
        #     · 中心 = 划线范围的几何中点；
        #     · 单向：车道数 = 线数 + 1；双向：车道数 = (线数 + 2) / 2（中间那条是中央线）。
        #
        # ⚠ 合并阈值原来是 4，太激进：实测「(-516,35)」那条主干道车道宽正好 4 格、
        #   标线间距 3~4 格，用 4 会把相邻两条<b>不同车道</b>的线并成一条，
        #   每向 3 车道被算成 2 车道（宽 34 格却只有 4 条车道）。3 只并真双线。
        if marks:
            merged = []
            for k in sorted(marks):
                if not merged or k - merged[-1] >= 3:
                    merged.append(k)
            if merged:
                # 沿切线方向把每条线分成虚/实
                tx2, tz2 = (dx / Lp, dz / Lp) if Lp > 1.0 else (0.0, 1.0)
                classified = classify_marks(seg_pts[mid][0], seg_pts[mid][1],
                                            nx2, nz2, tx2, tz2, road_y2, merged)
                div = (merged[0] + merged[-1]) / 2.0
                delta = div - applied_shift
                if abs(delta) > 0.5 and abs(delta) < MAX_CENTER_SHIFT:
                    _shift_pts_weighted(pts, nx2 * delta, nz2 * delta)
                    applied_shift = div
                span_w = merged[-1] - merged[0] + 4
                if span_w > (width if isinstance(width, (int, float)) else 0):
                    width = max(3, min(60, span_w))
                # ⚠ 相邻两条线之间算一个车道；<b>两侧都是实线</b>的那条带是
                #   应急车道 / 非机动车道，不计入行车道（高速最外侧那条就是它）。
                normal = 0
                for i in range(len(classified) - 1):
                    if not (classified[i][1] and classified[i + 1][1]):
                        normal += 1
                # normal==1 说明「只剩一条带不是全实线围起来的」——那是识别失败
                # （划线缺失 / 被判错），不能用，保留宽度法算出来的车道数。
                if normal >= 2:
                    lanes = max(1, min(8, normal if one_way else (normal + 1) // 2))
                    lane_from_marks = True

    # ⚠ 车道数的统一物理约束：每车道 4 格，车道数不能超过「单侧宽度 / 4」。
    #   箭头数和车道线数都可能因为扫到斑马线/密集标线而虚高
    #   （实测出现「宽 8 格却 6 车道」），这里统一收口一次。
    #   width 为 None（路口连接段被判定不可信）时，用该等级的默认宽度做基准，
    #   否则那些路段会完全绕过约束。
    #
    # ⚠ 上限用 <b>round</b> 而不是 int(x)+1：
    #   原来那个 +1 等于给每条路都多发一条车道 —— 实测单侧 4 格（正该 1 车道）会算出
    #   cap=2，于是 8 格宽的辅路被判成「双向 2 车道」，车流按 8 格铺 2 车道直接压到路肩。
    #   round 对余数才宽容：13 格 → 3 车道（12 格 + 1 格余量），4 格 → 1 车道。
    eff_w = width if isinstance(width, (int, float)) and width > 0 else prof["w"]

    # ⚠ 车道线判不出来时（辅路、纯沥青路面），按实测宽度反推，不要直接吃等级默认值。
    #   实测辅路 8 格宽、一条车道线都没扫到 → lanes=None → 用了 ROAD 的默认 2，
    #   而 8 格双向正好是每向 1 车道，多出来那条直接把车顶到路肩上。
    if lanes is None and isinstance(width, (int, float)) and width > 0:
        _single = width if one_way else width / 2.0
        lanes = max(1, min(8, int(round(_single / 4.0))))

    if lanes is not None and eff_w > 0:
        single = eff_w if one_way else eff_w / 2.0
        cap = max(1, int(round(single / 4.0)))
        lanes = max(1, min(8, min(lanes, cap)))

    # ⚠ 高速最外侧那条是<b>应急车道</b>，不算行车道。
    #   有车道线时 normal 那套已经把「两侧全程实线围起来的带」排除掉了，
    #   但高速在本存档里大多是<b>纯沥青不画线</b>，只能按宽度反推：
    #   双向 27 格 -> 每向 13.5 格 -> /4 = 3.375 -> 3。
    #   而那 3 条里最外面一条其实是应急车道 -> 真正行车道是 2 条。
    #   所以对「宽度反推出来的高速车道数」统一减 1，最少留 1。
    if (lanes is not None and lanes > 1 and not lane_from_marks
            and not one_way and s["roadClass"] == "HIGHWAY"):
        lanes -= 1

    routes.append({
        "id": "howtogo_%d" % s["id"],
        # ⚠ 临时字段（写文件前会被剔除），只用于「按路名统一层」那一步
        "_name": s.get("name") or "",
        "width": width if width is not None else prof["w"],
        "speed_kmh": prof["v"],
        "vehicles_per_km": prof["den"],
        "lanes_per_direction": lanes if lanes is not None else prof["lanes"],
        "one_way": one_way,
        # ⚠⚠ <b>中央分隔带标记 —— 这是「车开进路中间绿化带」的解药。</b>
        #   车流模组读 RoadDocument 时：`if (obj.has("median_left_hand")) medianRoutes.add(id)`，
        #   有这条记录的路，它铺车道时会在中间留出分隔带，不再从路径点连续铺过去。
        #   我们的路径点正好落在绿化带正中（howtogo 就是这么给的），
        #   没有这个标记时，车道会直接铺到绿化带上。
        #   值必须和全局「靠左行驶」设置一致（RoadStandard.left() 默认 false），
        #   否则它会把点序整个反转 —— 所以固定写 false。
        #   判据来自 measure_width：两侧都要先跳过 2 格以上才踩到路面。
        "median_left_hand": False if mid_median else None,
        # ⚠ 行人密度必须显式写，否则车流会用默认值 DEFAULT_PEDESTRIANS = 16（每公里 16 人）。
        #   而它的行人没有「人行道」概念 —— 沿车道法线偏移生成，结果人直接走在行车道上。
        #   那个位置算法在它的闭源部分，改不了；这里只能把密度设 0 关掉。
        #   想要行人的话：把下面改成 1~100 的任意值（数值即每公里人数），
        #   或者在游戏里「游戏人流」总开关 + 这个字段一起用。
        "pedestrians_per_km": 0,
        "points": pts,
    })
    # ⚠ 没有中央分隔带就<b>不能留这个键</b>：车流模组判断的是 `obj.has("median_left_hand")`，
    #   留一个 null 它照样认为「有分隔带」，会把全服的路都当成分隔式道路。
    if not mid_median:
        routes[-1].pop("median_left_hand", None)

print("写入路线:", len(routes), " 跳过(无地形/出界):", skipped)


# ---------------------------------------------------------------- 按路名统一层
#
# ⚠⚠ <b>这一步是「车在路口内凭空消失 / 又凭空出现」的解药</b>
#
# 车流是按<b>每条 route 自己的点</b>生成车的。相邻两条 route 在路口共享一个端点，
# 如果这两端的 y 对不上，A 段的车开到端头就没了，B 段的车在十几格高处重新冒出来 ——
# 就是「消失 / 出现」。
#
# 这个不一致的根源是<b>选层是逐点、逐段独立做的</b>：
#   · 逐点 —— 哪个沥青层离上一个点近就选哪个，遇到立交会来回跳（→「立交飞车」）；
#   · 逐段 —— 修跳层时如果只按本段投票，同一条路被 howtogo 拆成几段后
#     各段锁到不同的层（实测节点 464：S102 的段 678 锁 y=78、段 679 锁 y=148，差 70 格）。
#
# <b>一条路在哪一层，是这条路的属性，不是某一段的属性。</b>
# 所以投票粒度必须是「路名」：先按同名路把所有点合起来统计，取中位数作为该路的层，
# 再把同一条路里离它太远的点拉回来。这样同名路的所有段必然落在同一层，
# 路口两端天然对齐。
#
# 无名段（howtogo 用来表达路口内部 / 跨层连接的那种）没有名字可归组，
# 就跟随「同一节点上最多的那个有名路的层」。
if routes:
    # ① 每条路名的所有 y
    name_ys = defaultdict(list)
    for r in routes:
        if r["_name"]:
            for p in r["points"]:
                name_ys[r["_name"]].append(p[1])

    name_level = {}
    for nm, ys in name_ys.items():
        srt = sorted(ys)
        name_level[nm] = srt[len(srt) // 2]

    # ② 有名段：拉到本路的中位层
    fixed_pts = 0
    changed_routes = 0
    for r in routes:
        lv = name_level.get(r["_name"])
        if lv is None:
            continue
        touched = False
        for p in r["points"]:
            if abs(p[1] - lv) > LAYER_TOL:
                p[1] = float(lv)
                fixed_pts += 1
                touched = True
        if touched:
            changed_routes += 1

    print("按路名统一层：%d 条路，修正 %d 条 route 的 %d 个点"
          % (len(name_level), changed_routes, fixed_pts))

    # ③ 无名段：跟随「同端点附近有名段」的层
    #    先把每个坐标量化到一个格子，建成 name_level 的查找表
    named_by_pos = defaultdict(list)
    for r in routes:
        if r["_name"]:
            for p in (r["points"][0], r["points"][-1]):
                named_by_pos[(round(p[0] / 8.0), round(p[2] / 8.0))].append(name_level[r["_name"]])

    orphan = 0
    for r in routes:
        if r["_name"]:
            continue
        cand = []
        for p in (r["points"][0], r["points"][-1]):
            for dx in (0, -1, 1):
                for dz in (0, -1, 1):
                    cand.extend(named_by_pos.get(
                        (round(p[0] / 8.0) + dx, round(p[2] / 8.0) + dz), []))
        if not cand:
            continue
        lv = sorted(cand)[len(cand) // 2]
        touched = False
        for p in r["points"]:
            if abs(p[1] - lv) > LAYER_TOL:
                p[1] = float(lv)
                touched = True
        if touched:
            orphan += 1
    print("无名段跟随相邻有名层：修正 %d 条" % orphan)

# ------------------------------------------ id 改成「走廊/partN」（让主辅路合成一个路口）
#
# ⚠⚠ <b>这是「主路 + 辅路 + 横路 = 3 个路口」的解药</b>
#
# 车流模组判断「这两条是不是同一条走廊」用的是 <b>corridorId(route.id)</b>，
# 反编译出来的实现只有一件事：把名字里的 <b>「/partN」</b> 后缀砍掉（N 全为数字时）：
#
#     int i = name.lastIndexOf("/part");
#     if (i > 0 && i + 5 < name.length() && name.substring(i+5).chars().allMatch(isDigit))
#         return name.substring(0, i);
#     return name;
#
# 它的路网数据里<b>根本没有「路名」这个字段</b>（只有 id / points / width / lanes /
# density / speed / one_way / pedestrians），所以「是不是同一条路」<b>完全靠 id 命名</b>。
# 我们一直写 howtogo_123 这种 id，corridorId 原样返回 → 每一段都是独立走廊
# ⇒ 主路和辅路永远不认成一条 ⇒ 横路和它们各自相交，于是同一个路口冒出 3 个。
#
# 所以 id 改成它自己 RoadEditor 的命名约定：<b>&lt;基础名&gt;/part&lt;序号&gt;</b>。
# 「基础名」把「辅路 / 辅道」后缀去掉 —— 这样「高穗大道」和「高穗大道辅路」
# 归一成同一个走廊（实测本服有 6 条这种：黄远大道、高穗大道、东南西北二环），
# 主辅路被认成同一条走廊后，路口就合成一个。
#
# ⚠ 序号是<b>全局递增</b>而不是每个走廊从 1 开始：id 必须全局唯一，
#   而 corridorId 只取 /part 之前的部分，所以用全局号不影响分组。

def corridor_base(n):
    if not n:
        return ""
    return n.replace("辅路", "").replace("辅道", "").replace("/", "_").strip()


# ⚠ <b>已关闭</b>：这条路走不通，副作用比收益大。
#
# 实测把 id 改成「同走廊」之后，车流确实不再把它当两条路，但<b>它把辅路的宽度
# 改成和主路一样</b>（同一走廊取较大宽度），辅路的车道铺到人行道上去了。
# 而 3 个路口的问题<b>依旧存在</b> —— 说明 corridorId 不是 DividedJunctions
# 认「分隔式路口」的关键条件，那套逻辑另有判据（平行 25° + 交叉 45° + arms + 96 格走廊）。
#
# 所以这里保留代码但默认关闭，只在将来确认 corridorId 确实是必需条件时再打开。
CORRIDOR_RENAME = False

if CORRIDOR_RENAME:
    _part_seq = 0
    _renamed = 0
    for r in routes:
        base = corridor_base(r.get("_name") or "")
        if not base:
            continue          # 无名连接段保持原 id（它们不该和别人归成一条走廊）
        _part_seq += 1
        r["id"] = "%s/part%d" % (base, _part_seq)
        _renamed += 1

    print("route id 改为「走廊/partN」：%d 条（%d 条无名段保持原样）"
          % (_renamed, len(routes) - _renamed))
else:
    print("route id 保持 howtogo_<段id>（CORRIDOR_RENAME=false）")
_base_cnt = {}
for r in routes:
    b = r["id"].split("/part")[0]
    _base_cnt[b] = _base_cnt.get(b, 0) + 1
_multi = sum(1 for v in _base_cnt.values() if v > 1)
print("  走廊数 %d 个，其中多段走廊 %d 个（这些走廊的路口会被合并）"
      % (len(_base_cnt), _multi))
# 剔除临时字段
for r in routes:
    r.pop("_name", None)

# --------------------------------------------------- 节点级端点对齐（治「路口断开」）
#
# 上一步「按路名统一层」只保证<b>同一条路</b>内部一致。但在路口相接的往往是
# <b>两条不同的路</b>（G1 ↔ G2 互通、人民东路 ↔ 创业大道），它们各自锁在自己的层，
# 于是端点还差 20 多格；而无名连接段更是没有名字可归组（实测节点 802 上
# 三条无名段分别是 83 / 83 / 149）。
#
# 车流是按每条 route 自己生成车的，端点对不上 → A 段的车开到端头消失、
# B 段的车在十几格高的地方冒出来。所以必须在<b>节点</b>这一级强制对齐。
#
# 做法：同一个 howtogo 节点上，取所有 route 端点的 y 的中位数作为该节点的目标高度，
# 然后对每条 route 做<b>加权平移</b> —— 对应端点那个位置权重 1（精确落到目标），
# 向另一端线性衰减到 0。这样端点严丝合缝，段内也不会被突兀地整体搬走。
# 跑两轮：第一轮对齐起点侧会牵动终点侧，第二轮收敛。
route_by_id = {r["id"]: r for r in routes}
node_by_id = {n["id"]: n for n in HTG["nodes"]}

node_ends = defaultdict(list)      # nid -> [(route, 是否是首点)]
for s in HTG["segments"]:
    r = route_by_id.get("howtogo_%d" % s["id"])
    if r is None or len(r["points"]) < 2:
        continue
    for nid in (s["from"], s["to"]):
        n = node_by_id.get(nid)
        if n is None:
            continue
        pts = r["points"]
        da = (pts[0][0] - n["x"]) ** 2 + (pts[0][2] - n["z"]) ** 2
        db = (pts[-1][0] - n["x"]) ** 2 + (pts[-1][2] - n["z"]) ** 2
        node_ends[nid].append((r, da <= db))


def _align_end(route, at_start, target):
    """把 route 对应那一端的 y 精确挪到 target，中间按距离线性过渡。"""
    pts = route["points"]
    n = len(pts)
    cur = pts[0][1] if at_start else pts[-1][1]
    delta = target - cur
    if abs(delta) < 0.01:
        return False
    for i in range(n):
        w = (1.0 - i / (n - 1.0)) if at_start else (i / (n - 1.0))
        pts[i][1] = round(pts[i][1] + delta * w, 2)
    return True


aligned_nodes = 0
aligned_routes = set()
for _round in range(2):
    for nid, lst in node_ends.items():
        if len(lst) < 2:
            continue
        ys = [(r["points"][0][1] if st else r["points"][-1][1]) for r, st in lst]
        if max(ys) - min(ys) <= 1.0:
            continue
        target = sorted(ys)[len(ys) // 2]
        touched = False
        for r, st in lst:
            if _align_end(r, st, target):
                touched = True
                aligned_routes.add(r["id"])
        if touched and _round == 0:
            aligned_nodes += 1

print("节点级端点对齐：%d 个节点、%d 条 route 被调整"
      % (aligned_nodes, len(aligned_routes)))

json.dump({
    "format": "heishan-traffic",
    "version": 1,
    "world": WORLD,
    "dimension": "minecraft:overworld",
    "routes": routes,
}, open(OUT, "w", encoding="utf-8"), ensure_ascii=False, indent=1)

print("已写:", OUT, os.path.getsize(OUT) // 1024, "KB")
if routes:
    print("示例:", routes[0]["points"])
