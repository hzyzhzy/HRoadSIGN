# -*- coding: utf-8 -*-
"""出口编号小牌：贴图绘制（安全区压字）+ 渲染签名。"""
import io, sys

# ================= SignDataProvider =================
P = r'src\main\java\com\hzy\lupai\client\SignDataProvider.java'
s = io.open(P, encoding='utf-8').read()

if 'paintExitBadge' not in s:
    # 1) 字段
    old = '    private static BufferedImage smallTplEw, smallTplNs, bigBase;'
    new = old + '\n    /** 出口编号小牌底图（预制贴图：绿底白边 + 「出口」+ 白色椭圆，不带编号） */\n    private static BufferedImage exitBadge;'
    assert old in s, '字段锚点未匹配'
    s = s.replace(old, new, 1)

    # 2) ensureAssets 里加载
    old = '        bigBase = readRes("/assets/lupai/textures/sign/big_base.png");'
    new = old + '\n        exitBadge = readRes("/assets/lupai/textures/sign/exit_badge.png");'
    assert old in s, 'ensureAssets 锚点未匹配'
    s = s.replace(old, new, 1)

    # 3) posterTexture：key 带出口信息 + 画小牌
    old = '''        final PosterLibrary.Entry entry = e;
        String key = "poster|L1|" + entry.fileName + "|" + cw + "x" + ch;
        return SignCache.getOrCreate(be.getBlockPos(), key, () -> PosterLibrary.fitToCanvas(entry.index, cw, ch));
    }'''
    new = '''        // 出口编号小牌（每侧独立）：编号/位置也进缓存 key，改了要重画
        final String exitCode = side == 1 ? be.getExitCode2() : be.getExitCode();
        final int exitCorner = side == 1 ? be.getExitCorner2() : be.getExitCorner();
        final PosterLibrary.Entry entry = e;
        String key = "poster|L1|" + entry.fileName + "|" + cw + "x" + ch
                + "|x" + exitCorner + "|" + exitCode;
        return SignCache.getOrCreate(be.getBlockPos(), key, () -> {
            BufferedImage img = PosterLibrary.fitToCanvas(entry.index, cw, ch);
            if (img != null && exitCode != null && !exitCode.trim().isEmpty()) {
                paintExitBadge(img, exitCode.trim(), exitCorner);
            }
            return img;
        });
    }

    /** 安全区（相对小牌底图整幅，来自用户给的安全区示意图红框） */
    private static final float EXIT_SAFE_X0 = 0.464f;
    private static final float EXIT_SAFE_X1 = 0.870f;
    private static final float EXIT_SAFE_Y0 = 0.229f;
    private static final float EXIT_SAFE_Y1 = 0.774f;
    /** 小牌宽占牌面宽的比例（参考图里「出口189」小牌约占牌宽 4 成多） */
    private static final float EXIT_BADGE_W_RATIO = 0.42f;

    /**
     * 在牌面上画「出口编号小牌」：预制底图（出口 + 白椭圆）+ 编号数字。
     * 数字在安全区内：<b>高度顶满安全区</b>，超宽时<b>只横向压缩</b>（不缩高度）。
     *
     * @param corner 0=右上角 1=左上角
     */
    private static void paintExitBadge(BufferedImage img, String code, int corner) {
        if (img == null || code == null || code.trim().isEmpty()) return;
        BufferedImage badge = exitBadge;
        if (badge == null) return;
        int cw = img.getWidth(), ch = img.getHeight();
        int bw = Math.max(8, Math.round(cw * EXIT_BADGE_W_RATIO));
        int bh = Math.max(4, Math.round(bw * badge.getHeight() / (float) badge.getWidth()));
        int marginX = Math.round(cw * 0.015f);
        int marginY = Math.round(ch * 0.025f);
        int bx = corner == 1 ? marginX : cw - bw - marginX;
        int by = marginY;

        java.awt.Graphics2D g = img.createGraphics();
        g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION,
                java.awt.RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING,
                java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(java.awt.RenderingHints.KEY_TEXT_ANTIALIASING,
                java.awt.RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.drawImage(badge, bx, by, bw, bh, null);

        int sx = bx + Math.round(bw * EXIT_SAFE_X0);
        int sy = by + Math.round(bh * EXIT_SAFE_Y0);
        int sw = Math.max(1, Math.round(bw * (EXIT_SAFE_X1 - EXIT_SAFE_X0)));
        int sh = Math.max(1, Math.round(bh * (EXIT_SAFE_Y1 - EXIT_SAFE_Y0)));
        drawExitNumber(g, code.trim(), sx, sy, sw, sh);
        g.dispose();
    }

    /**
     * 把出口编号画进安全区（sx,sy,sw,sh）：
     * - 字高顶满安全区高度（sh）
     * - 宽度超过安全区 → 只压缩字宽（横向 scale），高度不变
     * - 字体用模组默认的 sign.ttf（fontFor("")）
     */
    private static void drawExitNumber(java.awt.Graphics2D g, String code,
                                       int sx, int sy, int sw, int sh) {
        java.awt.Font f = fontFor("");
        if (f == null) return;
        java.awt.font.FontRenderContext frc =
                new java.awt.font.FontRenderContext(null, true, true);
        java.awt.font.GlyphVector gv = f.deriveFont(200f).createGlyphVector(frc, code);
        java.awt.Shape outline = gv.getOutline();
        java.awt.geom.Rectangle2D b = outline.getBounds2D();
        if (b.getWidth() <= 0 || b.getHeight() <= 0) return;
        double sY = sh / b.getHeight();                      // 字高顶满
        double sX = sY;
        if (b.getWidth() * sX > sw) sX = sw / b.getWidth();  // 超宽只压字宽
        double drawW = b.getWidth() * sX;
        double drawH = b.getHeight() * sY;
        double dx = sx + (sw - drawW) / 2.0 - b.getX() * sX;
        double dy = sy + (sh - drawH) / 2.0 - b.getY() * sY;
        java.awt.Shape scaled = java.awt.geom.AffineTransform
                .getTranslateInstance(dx, dy)
                .createTransformedShape(
                        java.awt.geom.AffineTransform.getScaleInstance(sX, sY)
                                .createTransformedShape(outline));
        g.setColor(new java.awt.Color(0x007936));
        g.fill(scaled);
    }'''
    assert old in s, 'posterTexture 锚点未匹配'
    s = s.replace(old, new, 1)
    io.open(P, 'w', encoding='utf-8').write(s)
    print('SignDataProvider: 出口小牌绘制已加')
else:
    print('SignDataProvider: 已有 paintExitBadge，跳过')

# ================= SignRenderer 签名 =================
P2 = r'src\main\java\com\hzy\lupai\client\SignRenderer.java'
s2 = io.open(P2, encoding='utf-8').read()
if '|xc' not in s2:
    old = '''                + "|r" + be.getPosterRatio() + "|r2" + be.getPosterRatio2()'''
    new = old + '''
                // 出口编号小牌：编号/位置变了要重画（贴图 key 里也带了）
                + "|x" + be.getExitCode() + "|x2" + be.getExitCode2()
                + "|xc" + be.getExitCorner() + "|xc2" + be.getExitCorner2()'''
    assert old in s2, 'SignRenderer sig 锚点未匹配'
    s2 = s2.replace(old, new, 1)
    io.open(P2, 'w', encoding='utf-8').write(s2)
    print('SignRenderer: 签名加出口信息')
else:
    print('SignRenderer: 已有出口签名')

print('done (part 2)')
