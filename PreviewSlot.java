import com.hzy.lupai.render.LargeSignPainter;

import javax.imageio.ImageIO;
import java.awt.Font;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** 离线复现：直接把大牌画出来，看"路名槽位"到底画成什么样。只依赖 AWT。 */
public class PreviewSlot {
    public static void main(String[] args) throws Exception {
        Font font = Font.createFont(Font.TRUETYPE_FONT,
                new File("src/main/resources/assets/lupai/font/sign.ttf"));
        BufferedImage base = ImageIO.read(
                new File("src/main/resources/assets/lupai/textures/sign/big_base.png"));
        LargeSignPainter painter = new LargeSignPainter(font);

        String name = args.length > 0 ? args[0] : "测试用的一个很长很长的路名";
        String en = args.length > 1 ? args[1] : "Test Rd.";

        List<LargeSignPainter.Text> texts = new ArrayList<>();
        texts.add(new LargeSignPainter.Text("north", "南 S", null));
        texts.add(new LargeSignPainter.Text("top_name", name, en));
        texts.add(new LargeSignPainter.Text("top_dist", "(220m)", null));
        texts.add(new LargeSignPainter.Text("cross", "解放西路", null));
        texts.add(new LargeSignPainter.Text("left_name", "沿江北路", "Yanjiangbei Rd."));
        texts.add(new LargeSignPainter.Text("left_dist", "(430m)", null));
        texts.add(new LargeSignPainter.Text("right_name", "高穗大道", "Gaosui Ave."));
        texts.add(new LargeSignPainter.Text("right_dist", "(120m)", null));
        texts.add(new LargeSignPainter.Text("bottom", "人民东路 280m 中心街 810m", null));

        BufferedImage out = painter.paint(base, texts);
        String dst = args.length > 2 ? args[2] : "_preview_slot.png";
        ImageIO.write(out, "png", new File(dst));
        System.out.println("写出 " + dst + "   top_name=[" + name + "] / en=[" + en + "]");
    }
}
