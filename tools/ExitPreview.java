import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.font.FontRenderContext;
import java.awt.font.GlyphVector;
import java.awt.geom.AffineTransform;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.File;

/** 离线验证 B 型字体 + 描边加粗 + 安全区缩放（与 SignDataProvider.drawExitNumber 同逻辑）。 */
public class ExitPreview {
    static final float SX0 = 0.464f, SX1 = 0.870f, SY0 = 0.229f, SY1 = 0.774f;

    public static void main(String[] args) throws Exception {
        Font b = Font.createFont(Font.TRUETYPE_FONT,
                new File("src/main/resources/assets/lupai/font/jtbz.ttf")).deriveFont(100f);
        BufferedImage badge = ImageIO.read(new File("src/main/resources/assets/lupai/textures/sign/exit_badge.png"));
        for (String code : new String[]{"01", "189", "123456"}) {
            BufferedImage img = new BufferedImage(badge.getWidth(), badge.getHeight(), BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = img.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.drawImage(badge, 0, 0, null);
            int sx = Math.round(badge.getWidth() * SX0), sy = Math.round(badge.getHeight() * SY0);
            int sw = Math.round(badge.getWidth() * (SX1 - SX0)), sh = Math.round(badge.getHeight() * (SY1 - SY0));
            drawExitNumber(g, b, code, sx, sy, sw, sh);
            g.dispose();
            ImageIO.write(img, "PNG", new File("C:\\Temp\\exit_b_" + code + ".png"));
            System.out.println("输出 C:\\Temp\\exit_b_" + code + ".png");
        }
    }

    static void drawExitNumber(Graphics2D g, Font f, String code, int sx, int sy, int sw, int sh) {
        FontRenderContext frc = new FontRenderContext(null, true, true);
        GlyphVector gv = f.deriveFont(200f).createGlyphVector(frc, code);
        Shape outline = gv.getOutline();
        Rectangle2D b = outline.getBounds2D();
        float strokeW = Math.max(1f, sh * 0.055f);
        double sY = (sh - strokeW) / b.getHeight();
        double sX = sY;
        double maxW = Math.max(1.0, sw - strokeW);
        if (b.getWidth() * sX > maxW) sX = maxW / b.getWidth();
        double drawW = b.getWidth() * sX, drawH = b.getHeight() * sY;
        double dx = sx + (sw - drawW) / 2.0 - b.getX() * sX;
        double dy = sy + (sh - (drawH + strokeW)) / 2.0 - b.getY() * sY;
        Shape scaled = AffineTransform.getTranslateInstance(dx, dy)
                .createTransformedShape(AffineTransform.getScaleInstance(sX, sY).createTransformedShape(outline));
        g.setColor(new Color(0x007936));
        g.fill(scaled);
        g.setStroke(new BasicStroke(strokeW, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(scaled);
    }
}
