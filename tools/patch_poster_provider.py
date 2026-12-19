# -*- coding: utf-8 -*-
"""SignDataProvider：posterTexture / bigTexture 加 side（0=左 1=右）。"""
import io, sys

P = r'src\main\java\com\hzy\lupai\client\SignDataProvider.java'
s = io.open(P, encoding='utf-8').read()
if 'posterTexture(SignBlockEntity be, int side)' in s:
    print('已改过'); sys.exit(0)

# 1) bigTexture 加 side 参数（保留原单参方法做转发）
old = '    public static BufferedImage bigTexture(SignBlockEntity be, String theme) {\n        ensureAssets();'
new = '''    public static BufferedImage bigTexture(SignBlockEntity be, String theme) {
        return bigTexture(be, theme, 0);
    }

    /** @param side 0=左侧牌面 1=右侧镜像牌面（海报牌双面用） */
    public static BufferedImage bigTexture(SignBlockEntity be, String theme, int side) {
        ensureAssets();'''
assert old in s, 'bigTexture 未匹配'
s = s.replace(old, new, 1)

# 2) poster 分支传 side
old2 = '''        if (isPoster || be.getPosterIndex() >= 0 || !be.getPosterName().isEmpty()) {
            Lupai.LOG.info("POSTER 诊断: isPoster={} block={} kind={} idx={} name='{}' lib={}",
                    isPoster, be.getBlockState().getBlock(),
                    (be.getBlockState().getBlock() instanceof com.hzy.lupai.block.SignBlock s2
                            ? s2.kind() : "N/A"),
                    be.getPosterIndex(), be.getPosterName(), PosterLibrary.size());
            return posterTexture(be);
        }'''
new2 = '''        if (isPoster || be.getPosterIndex() >= 0 || !be.getPosterName().isEmpty()) {
            Lupai.LOG.info("POSTER 诊断: isPoster={} block={} kind={} idx={} name='{}' lib={}",
                    isPoster, be.getBlockState().getBlock(),
                    (be.getBlockState().getBlock() instanceof com.hzy.lupai.block.SignBlock s2
                            ? s2.kind() : "N/A"),
                    be.getPosterIndex(), be.getPosterName(), PosterLibrary.size());
            return posterTexture(be, side);
        }'''
assert old2 in s, 'poster 分支未匹配'
s = s.replace(old2, new2, 1)

# 3) posterTexture 加 side
old3 = '''    public static BufferedImage posterTexture(SignBlockEntity be) {
        ensureAssets();
        int cw = (bigBase != null) ? bigBase.getWidth() : 2268;
        int ch = (bigBase != null) ? bigBase.getHeight() : 1513;

        // ⚠ 不要回落到 at(0)：那会让「没选过图」的牌也显示库里第一张 ——
        //   表现出来就是「每放一块新海报牌都是之前的图片」。
        //   只有明确指定了名字或序号才取图，否则走占位牌面。
        PosterLibrary.Entry e = PosterLibrary.byName(be.getPosterName());
        if (e == null && be.getPosterIndex() >= 0) e = PosterLibrary.at(be.getPosterIndex());
        if (e == null) {
            // 图片库是空的：给一张占位牌面，别让整块牌子（连铁架）都不渲染
            String emptyKey = "poster|empty|" + cw + "x" + ch;
            final int fw = cw, fh = ch;
            return SignCache.getOrCreate(be.getBlockPos(), emptyKey, () -> emptyPoster(fw, fh));
        }

        final PosterLibrary.Entry entry = e;
        String key = "poster|L1|" + entry.fileName + "|" + cw + "x" + ch;
        return SignCache.getOrCreate(be.getBlockPos(), key, () -> PosterLibrary.fitToCanvas(entry.index, cw, ch));
    }'''
new3 = '''    public static BufferedImage posterTexture(SignBlockEntity be) {
        return posterTexture(be, 0);
    }

    /**
     * 海报牌贴图。
     * @param side 0=左侧牌面（posterName），1=右侧镜像牌面（posterName2）
     * <p>
     * 右侧没选图（posterName2 为空）时返回 <b>null</b>，调用方会回退成左图 ——
     * 这样只选了左图的牌两面显示同一张，而不是右边空着/蓝底。
     */
    public static BufferedImage posterTexture(SignBlockEntity be, int side) {
        ensureAssets();
        int cw = (bigBase != null) ? bigBase.getWidth() : 2268;
        int ch = (bigBase != null) ? bigBase.getHeight() : 1513;

        String name = side == 1 ? be.getPosterName2() : be.getPosterName();
        int idx = side == 1 ? be.getPosterIndex2() : be.getPosterIndex();
        if (side == 1 && name.isEmpty() && idx < 0) return null;

        // ⚠ 不要回落到 at(0)：那会让「没选过图」的牌也显示库里第一张 ——
        //   表现出来就是「每放一块新海报牌都是之前的图片」。
        //   只有明确指定了名字或序号才取图，否则走占位牌面。
        PosterLibrary.Entry e = PosterLibrary.byName(name);
        if (e == null && idx >= 0) e = PosterLibrary.at(idx);
        if (e == null) {
            // 图片库是空的：给一张占位牌面，别让整块牌子（连铁架）都不渲染
            String emptyKey = "poster|empty|" + cw + "x" + ch;
            final int fw = cw, fh = ch;
            return SignCache.getOrCreate(be.getBlockPos(), emptyKey, () -> emptyPoster(fw, fh));
        }

        final PosterLibrary.Entry entry = e;
        String key = "poster|L1|" + entry.fileName + "|" + cw + "x" + ch;
        return SignCache.getOrCreate(be.getBlockPos(), key, () -> PosterLibrary.fitToCanvas(entry.index, cw, ch));
    }'''
assert old3 in s, 'posterTexture 未匹配'
s = s.replace(old3, new3, 1)

io.open(P, 'w', encoding='utf-8').write(s)
print('SignDataProvider 已改：posterTexture/bigTexture 支持左右')
