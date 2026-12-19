import com.hzy.lupai.render.LargeSignPainter;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * 离线复现牌面绘制：用来判断「汉字方向字没画出来」是绘制层问题还是游戏环境问题。
 * 直接调用 LargeSignPainter.paint()，输入和 SignDataProvider 里一样的槽位文本。
 */
public class TestPainter {
    public static void main(String[] args) throws Exception {
        String root = args.length > 0 ? args[0] : ".";
        File baseFile = new File(root, "src/main/resources/assets/lupai/textures/sign/big_base.png");
        File ttf = new File(root, "src/main/resources/assets/lupai/font/sign.ttf");
        System.out.println("base exists=" + baseFile.exists() + " size=" + baseFile.length());
        System.out.println("ttf  exists=" + ttf.exists() + " size=" + ttf.length());

        BufferedImage base = ImageIO.read(baseFile);
        Font font;
        try {
            font = Font.createFont(Font.TRUETYPE_FONT, ttf).deriveFont(64f);
        } catch (Throwable t) {
            System.out.println("sign.ttf 加载失败: " + t);
            font = new Font("Dialog", Font.PLAIN, 64);
        }

        LargeSignPainter p = new LargeSignPainter(font);
        List<LargeSignPainter.Text> texts = new ArrayList<>();
        texts.add(new LargeSignPainter.Text("north", "北 N", null));
        texts.add(new LargeSignPainter.Text("top_name", "人民东路", "Renmin E Rd."));
        texts.add(new LargeSignPainter.Text("top_dist", "(220m)", null));
        texts.add(new LargeSignPainter.Text("left_name", "黄远大道", "Huangyuan Ave."));
        texts.add(new LargeSignPainter.Text("left_dist", "(400m)", null));
        texts.add(new LargeSignPainter.Text("right_name", "中央北路", "Zhongyangbei Rd."));
        texts.add(new LargeSignPainter.Text("right_dist", "(290m)", null));
        texts.add(new LargeSignPainter.Text("cross", "高穗大道", null));
        // 注意：不要传 "bottom" —— 该槽位会触发 LargeSignPainter 里的 Lupai.LOG 诊断日志，
        // 而 Lupai 类静态链接到 Forge 配置接口，纯离线环境会 NoClassDefFoundError。

        BufferedImage out = p.paint(base, texts);
        File dst = new File(root, "tools/_test_painter_out.png");
        ImageIO.write(out, "png", dst);
        System.out.println("written " + dst.getAbsolutePath() + " " + out.getWidth() + "x" + out.getHeight());
    }
}
