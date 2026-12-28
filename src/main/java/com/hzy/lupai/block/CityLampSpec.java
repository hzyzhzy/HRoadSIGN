package com.hzy.lupai.block;

import net.minecraft.core.Direction;
import java.util.Map;

public final class CityLampSpec {
    private CityLampSpec() {}

    /** 批量摆放工具可选的全部路灯：七款城市路灯 + 旧道路路灯 + 中国结节庆灯杆。 */
    public static final String[] PLACER_LAMP_IDS = {
            "lamp_crescent", "lamp_solar", "lamp_magnolia", "lamp_weather", "lamp_knot", "lamp_ribbon", "lamp_ink",
            "street_lamp", "festival_pole"
    };

    // 南向模型，以灯座中心为原点。渲染、射线和模型生成共用可视窗口，不包括外框。
    public record Panel(float x, float y, float width, float height, float z) {
        public float aspect() { return width / height; }
    }

    private static final Map<String, Panel> PANELS = Map.of(
            "lamp_crescent", new Panel(1.16f, 7.16f, 1.80f, 2.40f, 0.149f),
            "lamp_solar", new Panel(1.07f, 7.31f, 1.50f, 2.00f, 0.149f),
            "lamp_weather", new Panel(-1.02f, 7.90f, 1.32f, 3.30f, 0.149f),
            "lamp_knot", new Panel(-1.33f, 7.66f, 2.025f, 3.60f, 0.149f),
            "lamp_ribbon", new Panel(-1.17f, 8.50f, 1.80f, 3.20f, 0.149f));

    public static Panel panel(String id) { return PANELS.get(id); }
    public static boolean isAd(String id) { return !"lamp_weather".equals(id) && PANELS.containsKey(id); }
    public static boolean isLamp(String id) {
        return id != null && (PANELS.containsKey(id) || id.equals("lamp_magnolia") || id.equals("lamp_ink"));
    }

    /** 模型局部灯头所在的 X 侧：-1 左、+1 右、0 对称花冠。 */
    public static int headSide(String id) {
        return switch (id == null ? "" : id) {
            case "lamp_crescent", "lamp_ink" -> -1;
            case "lamp_magnolia" -> 0;
            default -> 1;
        };
    }

    /**
     * 把世界中的灯头指向换算成方块的 FACING 状态。模型局部 +X 在 FACING=SOUTH 时朝东，
     * 所以 +X 灯头需要逆时针转一个档，-X 灯头需要顺时针转一个档。
     */
    public static Direction facingForHead(String id, Direction headDir) {
        return headSide(id) < 0 ? headDir.getCounterClockWise() : headDir.getClockWise();
    }

    /** 默认摆放：灯头朝玩家左侧；对称花冠保持自然朝向，旧双臂灯杆不在七款之列。 */
    public static Direction defaultFacing(String id, Direction playerDir) {
        Direction left = playerDir.getCounterClockWise();
        return headSide(id) == 0 ? playerDir : facingForHead(id, left);
    }

    /** 由世界灯头指向反推给定 FACING 下模型灯头实际指向（供界面显示）。 */
    public static Direction headDirection(String id, Direction facing) {
        return headSide(id) < 0 ? facing.getClockWise() : facing.getCounterClockWise();
    }

    public static int[][] lightOffsets(String id) {
        return switch (id == null ? "" : id) {
            case "lamp_crescent" -> forwardFan(-2.8f, -1);
            case "lamp_solar" -> forwardFan(2.8f, 1);
            case "lamp_magnolia" -> magnoliaFan();
            case "lamp_weather" -> forwardFan(2.4f, 1);
            case "lamp_knot" -> forwardFan(2.9f, 1);
            case "lamp_ribbon" -> forwardFan(3.1f, 1);
            case "lamp_ink" -> forwardFan(-2.5f, -1);
            default -> new int[0][];
        };
    }

    /** 单臂灯：从灯头投影开始，沿灯头指向向前铺开并在远处横向扩散的光锥。 */
    private static int[][] forwardFan(float headX, int side) {
        java.util.ArrayList<int[]> out = new java.util.ArrayList<>();
        out.add(new int[]{Math.round(headX), 0, 0});
        for (int d : new int[]{3, 6, 9, 12}) {
            int x = Math.round(headX + side * d);
            out.add(new int[]{x, 0, 0});
            if (d >= 6) {
                int lat = d >= 12 ? 3 : d >= 9 ? 2 : 1;
                out.add(new int[]{x, 0, lat});
                out.add(new int[]{x, 0, -lat});
            }
        }
        return out.toArray(new int[0][]);
    }

    /** 玉兰灯四向灯头：沿四个灯头指向分别向前铺开，覆盖四周更大范围。 */
    private static int[][] magnoliaFan() {
        java.util.ArrayList<int[]> out = new java.util.ArrayList<>();
        int[] ds = {3, 6, 9, 12};
        for (int dir = 0; dir < 4; dir++) {
            int dx = dir == 0 ? 1 : dir == 1 ? -1 : 0;
            int dz = dir == 2 ? 1 : dir == 3 ? -1 : 0;
            for (int d : ds) {
                int dist = 2 + d;
                out.add(new int[]{dx * dist, 0, dz * dist});
            }
        }
        return out.toArray(new int[0][]);
    }
}
