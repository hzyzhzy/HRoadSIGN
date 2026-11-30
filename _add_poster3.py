# -*- coding: utf-8 -*-
import io

ROOT = r'C:\Users\hzy\mcstudio\HZY Road Signs\src\main\java\com\hzy\lupai'

# ---------------------------------------------------------------- 1) PosterLibrary: 按文件名查找
p = ROOT + r'\poster\PosterLibrary.java'
s = io.open(p, encoding='utf-8').read()

if 'public static Entry byName' not in s:
    anchor = '''    /** 取整张图（带缓存）；失败返回 null */'''
    add = '''    /** 按文件名找（跨服同步用它，比序号稳：两边文件列表可能不同） */
    public static Entry byName(String fileName) {
        if (fileName == null || fileName.isEmpty()) return null;
        rescanIfChanged();
        for (Entry e : entries) {
            if (e.fileName.equalsIgnoreCase(fileName)) return e;
        }
        return null;
    }

    /** 文件名在库里的序号；找不到返回 -1 */
    public static int indexOfName(String fileName) {
        if (fileName == null || fileName.isEmpty()) return -1;
        rescanIfChanged();
        for (int i = 0; i < entries.size(); i++) {
            if (entries.get(i).fileName.equalsIgnoreCase(fileName)) return i;
        }
        return -1;
    }

    /** 取整张图（带缓存）；失败返回 null */'''
    assert anchor in s
    s = s.replace(anchor, add, 1)

io.open(p, 'w', encoding='utf-8').write(s)
print('PosterLibrary:', 'byName' in s, 'indexOfName' in s)


# ---------------------------------------------------------------- 2) SignDataProvider: poster 分支
p = ROOT + r'\client\SignDataProvider.java'
s = io.open(p, encoding='utf-8').read()

if 'posterTexture' not in s:
    s = s.replace('import com.hzy.lupai.data.SignContent;',
                  'import com.hzy.lupai.data.SignContent;\nimport com.hzy.lupai.poster.PosterLibrary;', 1)

    anchor = '''    /** 大牌贴图：内容优先取 BE（服务端 encode 的字符串），为空再本地算 */
    public static BufferedImage bigTexture(SignBlockEntity be, String theme) {
        ensureAssets();
        if (bigPainter == null || bigBase == null) return null;
'''
    new = '''    /** 大牌贴图：内容优先取 BE（服务端 encode 的字符串），为空再本地算 */
    public static BufferedImage bigTexture(SignBlockEntity be, String theme) {
        ensureAssets();
        if (bigPainter == null || bigBase == null) return null;

        // 海报牌：牌面就是自定义图片，不走路网逻辑
        if (be.getPosterIndex() >= 0 || !be.getPosterName().isEmpty()) {
            return posterTexture(be);
        }
'''
    assert anchor in s
    s = s.replace(anchor, new, 1)

    # 在 roundDist 前插入 posterTexture
    anchor2 = '''    /** 距离只精确到十位：143 → 140，165 → 170（路牌本来就不该报个位数） */'''
    add2 = '''    /**
     * 自定义图片牌面：优先按文件名找（跨服一致），找不到再按序号，最后退回第一张。
     * 画布尺寸跟大牌底图一致，缩放居中、留白填牌面蓝。
     */
    public static BufferedImage posterTexture(SignBlockEntity be) {
        ensureAssets();
        int cw = (bigBase != null) ? bigBase.getWidth() : 2268;
        int ch = (bigBase != null) ? bigBase.getHeight() : 1513;

        PosterLibrary.Entry e = PosterLibrary.byName(be.getPosterName());
        if (e == null) e = PosterLibrary.at(be.getPosterIndex());
        if (e == null) e = PosterLibrary.at(0);
        if (e == null) return null;

        final PosterLibrary.Entry entry = e;
        String key = "poster|L1|" + entry.fileName + "|" + cw + "x" + ch;
        return SignCache.getOrCreate(key, () -> PosterLibrary.fitToCanvas(entry.index, cw, ch));
    }

    /** 距离只精确到十位：143 → 140，165 → 170（路牌本来就不该报个位数） */'''
    assert anchor2 in s
    s = s.replace(anchor2, add2, 1)

io.open(p, 'w', encoding='utf-8').write(s)
print('SignDataProvider:', 'posterTexture' in s, 'getPosterName' in s)
