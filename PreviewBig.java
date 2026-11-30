import com.hzy.lupai.data.JunctionFinder;
import com.hzy.lupai.data.SignContent;
import com.hzy.lupai.render.LargeSignPainter;

import javax.imageio.ImageIO;
import java.awt.Font;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * 离线预览一张大牌：直接用 howtogo 数据 + 真实坐标画牌面，不进游戏。
 * <p>
 * 用法：{@code java -cp ... PreviewBig <x> <z> <dirIdx>}
 * dirIdx：0 北 1 东 2 南 3 西（= 牌面给来车看的方向）。
 */
public class PreviewBig {

    private static final String DATA =
            "C:/minecraftje/.minecraft/versions/HZYMTR/config/howtogo";

    private static int rd(int m) { return Math.max(10, Math.round(m / 10.0f) * 10); }

    public static void main(String[] args) throws Exception {
        double x = args.length > 0 ? Double.parseDouble(args[0]) : 908.5;
        double z = args.length > 1 ? Double.parseDouble(args[1]) : -635.5;
        int dirIdx = args.length > 2 ? Integer.parseInt(args[2]) : 3;

        List<Path> roots = new ArrayList<>();
        roots.add(Path.of(DATA));
        roots.add(Path.of("run/config/howtogo"));
        if (!SignContent.ensureLoaded(roots)) {
            System.out.println("路网没加载上");
            return;
        }

        File root = new File(".");
        Font font = Font.createFont(Font.TRUETYPE_FONT,
                new File(root, "src/main/resources/assets/lupai/font/sign.ttf"));
        BufferedImage base = ImageIO.read(
                new File(root, "src/main/resources/assets/lupai/textures/sign/big_base.png"));
        LargeSignPainter painter = new LargeSignPainter(font);

        JunctionFinder.Panel p = SignContent.bigAt(x, z, dirIdx);
        if (p == null) {
            System.out.println("这个坐标 200m 内没有路口");
            return;
        }

        List<LargeSignPainter.Text> texts = new ArrayList<>();
        texts.add(new LargeSignPainter.Text("north",
                SignContent.DIR_CN[dirIdx] + " " + SignContent.DIR_EN[dirIdx], null));

        if (!p.ahead.isEmpty()) {
            JunctionFinder.Hit h0 = p.ahead.get(0);
            texts.add(new LargeSignPainter.Text("top_name", h0.name, SignContent.en(h0.name)));
            texts.add(new LargeSignPainter.Text("top_dist", "(" + rd(h0.dist) + "m)", null));
        } else {
            texts.add(new LargeSignPainter.Text("top_name", p.cross, SignContent.en(p.cross)));
        }
        texts.add(new LargeSignPainter.Text("cross", p.cross, null));
        if (!p.left.isEmpty()) {
            JunctionFinder.Hit h = p.left.get(0);
            texts.add(new LargeSignPainter.Text("left_name", h.name, SignContent.en(h.name)));
            texts.add(new LargeSignPainter.Text("left_dist", "(" + rd(h.dist) + "m)", null));
        }
        if (!p.right.isEmpty()) {
            JunctionFinder.Hit h = p.right.get(0);
            texts.add(new LargeSignPainter.Text("right_name", h.name, SignContent.en(h.name)));
            texts.add(new LargeSignPainter.Text("right_dist", "(" + rd(h.dist) + "m)", null));
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 1; i <= 2 && i < p.ahead.size(); i++) {
            JunctionFinder.Hit h = p.ahead.get(i);
            if (sb.length() > 0) sb.append(' ');
            sb.append(h.name).append(' ').append(rd(h.dist)).append('m');
        }
        if (sb.length() > 0) texts.add(new LargeSignPainter.Text("bottom", sb.toString(), null));

        BufferedImage out = painter.paint(base, texts);
        File dst = new File("_preview_big.png");
        ImageIO.write(out, "png", dst);
        System.out.println("写出 " + dst.getAbsolutePath());
        System.out.println("当前路 " + p.current + " / 交叉 " + p.cross + " / 方位 " + p.heading
                + " / ahead=" + p.ahead.size() + " / left=" + p.left.size() + " / right=" + p.right.size());
        for (int i = 0; i < Math.min(4, p.ahead.size()); i++) {
            JunctionFinder.Hit h = p.ahead.get(i);
            System.out.println("  ahead[" + i + "] " + h.name + " " + h.dist + "m -> "
                    + SignContent.en(h.name));
        }
    }
}
