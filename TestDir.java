import com.hzy.lupai.render.LargeSignPainter;

import javax.imageio.ImageIO;
import java.awt.Font;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * 离线预览：直接把四个方位画到 big_base.png 上，不走游戏。
 * 调坐标只要改 LargeSignPainter 的 DIR_LAYOUT 再跑一次，几秒钟。
 */
public class TestDir {
    public static void main(String[] args) throws Exception {
        File root = new File(".");
        Font font = Font.createFont(Font.TRUETYPE_FONT,
                new File(root, "src/main/resources/assets/lupai/font/sign.ttf"));
        BufferedImage base = ImageIO.read(
                new File(root, "src/main/resources/assets/lupai/textures/sign/big_base.png"));
        LargeSignPainter painter = new LargeSignPainter(font);

        String[][] dirs = {{"北", "N"}, {"东", "E"}, {"南", "S"}, {"西", "W"}};
        int i = 0;
        for (String[] d : dirs) {
            List<LargeSignPainter.Text> texts = new ArrayList<>();
            texts.add(new LargeSignPainter.Text("north", d[0] + " " + d[1], null));
            BufferedImage out = painter.paint(base, texts);
            File dst = new File(root, "_test_dir_" + d[1] + ".png");
            ImageIO.write(out, "png", dst);
            System.out.println("写出 " + dst.getName());
            i++;
        }

        // 打印实际 ink 尺寸，用来算"整组居中于 161.5"的精确坐标
        System.out.println("--- 度量（白块 x 23~300，中心 161.5）---");
        for (String[] d : dirs) {
            java.awt.font.FontRenderContext frc =
                    new java.awt.font.FontRenderContext(null, true, true);
            float cnSize = 70f * 4f / 3f;
            float abSize = cnSize * 1.25f;      // 与 LargeSignPainter 保持一致
            java.awt.font.GlyphVector gCn = font.deriveFont(cnSize)
                    .layoutGlyphVector(frc, d[0].toCharArray(), 0, 1, Font.LAYOUT_LEFT_TO_RIGHT);
            java.awt.font.GlyphVector gAb = font.deriveFont(abSize)
                    .layoutGlyphVector(frc, d[1].toCharArray(), 0, 1, Font.LAYOUT_LEFT_TO_RIGHT);
            java.awt.geom.Rectangle2D bCn = gCn.getGlyphOutline(0).getBounds2D();
            java.awt.geom.Rectangle2D bAb = gAb.getGlyphOutline(0).getBounds2D();
            double gap = cnSize * 0.42;
            double total = bCn.getWidth() + gap + bAb.getWidth();
            double x0 = 161.5 - total / 2.0;
            double dyAb = bCn.getMaxY() - bAb.getMaxY();   // 底边齐平时字母要上的偏移
            System.out.printf("%s%s 汉字 y%.1f~%.1f w%.1f | 字母 y%.1f~%.1f w%.1f | 汉字x=%.0f 字母x=%.0f 字母dy=%.1f%n",
                    d[0], d[1], bCn.getMinY(), bCn.getMaxY(), bCn.getWidth(),
                    bAb.getMinY(), bAb.getMaxY(), bAb.getWidth(),
                    x0, x0 + bCn.getWidth() + gap, dyAb);
        }
        System.out.println("完成 " + i + " 张");
    }
}
