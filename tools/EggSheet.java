import com.hzy.lupai.render.RoadNamePainter;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;

/**
 * 离线渲染彩蛋牌面，用来核对效果（不开游戏）。
 * <p>
 * 直接调 {@link RoadNamePainter#paint}，和游戏里走的是同一段绘制代码，
 * 所以出来的就是玩家真正会看到的样子。
 * <p>
 * 运行：
 * <pre>
 *   javac -encoding UTF-8 -cp build/classes/java/main -d C:\Temp\eggout tools\EggSheet.java
 *   java -cp "build/classes/java/main;build/resources/main;C:\Temp\eggout" EggSheet
 * </pre>
 */
public class EggSheet {

    public static void main(String[] args) throws Exception {
        Font f = pickFont();
        if (f == null) {
            System.err.println("找不到可用中文字体");
            return;
        }
        System.out.println("使用字体: " + f.getFontName());

        // dir=0（朝北）才出彩蛋，这是原设计的限制
        String[][] cases = {
                {"御坂路",        "Misaka Rd",     "御坂美琴（原有，对照）"},
                {"高穗大道",      "Gaosui Ave",    "高坂穗乃果（原有 + 高穗简称）"},
                {"初音路",        "Miku Rd",       "初音未来（新增）"},
                {"初音未来大街",  "Hatsune Miku Ave", "初音未来（新增，全名）"},
                {"洛天依路",      "Luo Tianyi Rd", "洛天依（新增）"},
                {"天依巷",        "Tianyi Ln",     "洛天依（新增，简称）"},
                {"人民东路",      "Renmin Rd E",   "普通路（对照组，不该出彩蛋）"},
        };

        BufferedImage first = null;
        BufferedImage sheet = null;
        int y = 0;
        int pad = 8;
        int cols = 1;

        for (int i = 0; i < cases.length; i++) {
            BufferedImage img = RoadNamePainter.paint(f, f, 0, cases[i][0], cases[i][1], null);
            if (img == null) {
                System.out.println("  跳过（paint 返回 null）: " + cases[i][0]);
                continue;
            }
            if (first == null) {
                first = img;
                sheet = new BufferedImage(img.getWidth() + 2 * pad,
                        (img.getHeight() + pad) * cases.length + pad,
                        BufferedImage.TYPE_INT_ARGB);
            }
            Graphics2D g = sheet.createGraphics();
            g.drawImage(img, pad, pad + y, null);
            // 标注
            g.setColor(new Color(255, 0, 0, 200));
            g.setFont(new Font(Font.MONOSPACED, Font.BOLD, 22));
            g.drawString((i + 1) + ". " + cases[i][2], pad + 6, pad + y + 26);
            g.dispose();
            y += img.getHeight() + pad;
            System.out.println("  已渲染: " + cases[i][0] + " / " + cases[i][1] + "  -> " + cases[i][2]);
        }

        if (sheet != null) {
            File out = new File("C:\\Temp\\egg_sheet.png");
            ImageIO.write(sheet, "PNG", out);
            System.out.println("已保存: " + out.getAbsolutePath() + "  " + sheet.getWidth() + "x" + sheet.getHeight());
        }
    }

    private static Font pickFont() {
        String[] wanted = {"Microsoft YaHei", "微软雅黑", "SimHei", "Noto Sans CJK SC", "SansSerif"};
        for (String n : wanted) {
            Font f = new Font(n, Font.BOLD, 48);
            if (f.getFamily() != null && !f.getFamily().equalsIgnoreCase("Dialog")) {
                return f;
            }
        }
        return new Font(Font.SANS_SERIF, Font.BOLD, 48);
    }
}
