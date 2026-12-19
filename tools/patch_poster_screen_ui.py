# -*- coding: utf-8 -*-
"""选图界面优化（PosterSelectScreen）：
1) 界面占屏比例放大（按窗口自适应：宽 86% / 高 88%）
2) 缩略图分辨率 34 → 160（原来太糊看不清），保持比例不拉伸
3) 上次输入的目录路径存盘（下次打开回到那个目录）
"""
import io, sys

P = r'src\main\java\com\hzy\lupai\client\PosterSelectScreen.java'
s = io.open(P, encoding='utf-8').read()

if 'THUMB_PX' in s:
    print('已改过'); sys.exit(0)

# 1) 常量 -> 实例字段（由 init 按屏幕大小重算）+ 缩略图常量
old = '''    private static final int COLS = 5;
    private static final int VISIBLE_ROWS = 4;
    private static final int CELL = 46;'''
new = '''    private static final int COLS = 5;
    /** 行数 / 格子大小：由 init() 按屏幕大小重算（界面占屏比例可调） */
    private int VISIBLE_ROWS = 4;
    private int CELL = 46;
    /** 缩略图像素：原来 34 太糊看不清，提到 160（显示时再缩到格子尺寸） */
    private static final int THUMB_PX = 160;'''
assert old in s, '常量锚点未匹配'
s = s.replace(old, new, 1)

# 2) init 里按屏幕大小算格子/行数
old = '''    @Override
    protected void init() {
        int l = left();
        int t = top();'''
new = '''    @Override
    protected void init() {
        // ⚠ 界面占屏幕比例：宽约 86%、高约 88%（带上下限，随窗口自适应）。
        //   原来固定 5×4×46 = 242×280 像素，在大窗上只占中间很小一块。
        int targetW = Math.max(280, Math.min(Math.round(this.width * 0.86f), 1200));
        int targetH = Math.max(240, Math.min(Math.round(this.height * 0.88f), 900));
        this.CELL = Math.max(46, (targetW - 12) / COLS);
        this.VISIBLE_ROWS = Math.max(2, (targetH - 96) / this.CELL);
        int l = left();
        int t = top();'''
assert old in s, 'init 锚点未匹配'
s = s.replace(old, new, 1)

# 3) 缩略图 blit 用格子大小 + THUMB_PX
old = '''                ResourceLocation tex = thumb(e.path());
                if (tex != null) {
                    g.blit(tex, cx + 4, cy + 4, 0, 0, 34, 34, 34, 34);
                } else {'''
new = '''                ResourceLocation tex = thumb(e.path());
                if (tex != null) {
                    int tw = CELL - 8;
                    g.blit(tex, cx + 4, cy + 4, 0, 0, tw, tw, THUMB_PX, THUMB_PX);
                } else {'''
assert old in s, 'blit 锚点未匹配'
s = s.replace(old, new, 1)

# 4) readScaled 用 THUMB_PX 并保持比例（原来直接拉伸到 34×34）
old = '''    /** 后台线程：读盘 + 缩到 34×34 */
    private static BufferedImage readScaled(Path p) {
        try {
            BufferedImage src = ImageIO.read(p.toFile());
            if (src == null) return null;
            int w = src.getWidth(), h = src.getHeight();
            if (w <= 0 || h <= 0) return null;
            BufferedImage out = new BufferedImage(34, 34, BufferedImage.TYPE_INT_ARGB);
            java.awt.Graphics2D g2 = out.createGraphics();
            g2.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION,
                    java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g2.drawImage(src, 0, 0, 34, 34, null);
            g2.dispose();
            return out;
        } catch (Exception e) {
            return null;
        }
    }'''
new = '''    /** 后台线程：读盘 + 缩到 THUMB_PX（保持比例、居中，不拉伸） */
    private static BufferedImage readScaled(Path p) {
        try {
            BufferedImage src = ImageIO.read(p.toFile());
            if (src == null) return null;
            int w = src.getWidth(), h = src.getHeight();
            if (w <= 0 || h <= 0) return null;
            BufferedImage out = new BufferedImage(THUMB_PX, THUMB_PX, BufferedImage.TYPE_INT_ARGB);
            java.awt.Graphics2D g2 = out.createGraphics();
            g2.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION,
                    java.awt.RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            double sc = Math.min((double) THUMB_PX / w, (double) THUMB_PX / h);
            int dw = Math.max(1, (int) Math.round(w * sc));
            int dh = Math.max(1, (int) Math.round(h * sc));
            g2.drawImage(src, (THUMB_PX - dw) / 2, (THUMB_PX - dh) / 2, dw, dh, null);
            g2.dispose();
            return out;
        } catch (Exception e) {
            return null;
        }
    }'''
assert old in s, 'readScaled 锚点未匹配'
s = s.replace(old, new, 1)

# 5) 路径持久化：构造器里读上次目录
old = '''        this.currentDirectory = PosterLibrary.dir();
    }'''
new = '''        this.currentDirectory = loadLastDir();
    }

    /** 上次选图时所在的目录（存在 config/lupai/ 下），下次打开直接回到那里 */
    private static Path lastDirFile() {
        return PosterLibrary.dir().getParent().resolve("poster_picker_last_dir.txt");
    }

    private static Path loadLastDir() {
        try {
            Path f = lastDirFile();
            if (Files.isRegularFile(f)) {
                String s = Files.readString(f, java.nio.charset.StandardCharsets.UTF_8).trim();
                if (!s.isEmpty()) {
                    Path p = Path.of(s);
                    if (Files.isDirectory(p)) return p;
                }
            }
        } catch (Throwable ignored) {
        }
        return PosterLibrary.dir();
    }

    private static void saveLastDir(Path dir) {
        try {
            if (dir == null) return;
            Files.writeString(lastDirFile(), dir.toString(), java.nio.charset.StandardCharsets.UTF_8);
        } catch (Throwable ignored) {
        }
    }'''
assert old in s, '构造器锚点未匹配'
s = s.replace(old, new, 1)

# 6) refresh() 里每次目录确定后写盘
old = '''        if (this.pathBox != null) this.pathBox.setValue(path.toString());
        int rows = Math.max(1, (entries.size() + COLS - 1) / COLS);'''
new = '''        if (this.pathBox != null) this.pathBox.setValue(path.toString());
        saveLastDir(path);
        int rows = Math.max(1, (entries.size() + COLS - 1) / COLS);'''
assert old in s, 'refresh 锚点未匹配'
s = s.replace(old, new, 1)

io.open(P, 'w', encoding='utf-8').write(s)
print('PosterSelectScreen 已改：界面放大 / 缩略图 160px / 目录持久化')
