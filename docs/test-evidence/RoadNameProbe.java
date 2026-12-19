import com.hzy.lupai.data.RoadNet;
import com.hzy.lupai.data.SignContent;

import java.nio.file.Path;
import java.util.List;

/**
 * 离线对照：灯杆路名牌在两个取数 API 下的结果差异。
 * 用法：java -cp <副本class目录>:<slf4j> RoadNameProbe <roadnet.json> <x> <z>
 * 目的：给出 D2（smallAt → roadNameAt）在同一坐标/四个朝向上的**具体路名差异**，
 *      不依赖游戏内截图能不能看清那块小牌子。
 */
public final class RoadNameProbe {

    public static void main(String[] args) throws Exception {
        Path json = Path.of(args[0]);
        double x = Double.parseDouble(args[1]);
        double z = Double.parseDouble(args[2]);

        RoadNet net = RoadNet.load(json);
        Path root = json.getParent().getParent();   // …/config/howtogo
        boolean ok = SignContent.ensureLoaded(List.of(root), "probe");
        System.out.println("roadNet=" + (net != null) + "  ensureLoaded(roots)=" + ok);

        String[] face = {"0=south", "1=west", "2=north", "3=east"};
        for (int facing = 0; facing < 4; facing++) {
            SignContent.Small a = SignContent.smallAt(x, z, facing);
            SignContent.Small b = SignContent.roadNameAt(x, z, facing);
            System.out.printf("facing=%s%n    smallAt    -> %s / %s%n    roadNameAt -> %s / %s%n",
                    face[facing], a.cn, a.en, b.cn, b.en);
        }
    }
}
