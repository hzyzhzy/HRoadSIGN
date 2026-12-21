package com.hzy.lupai.block;

import java.util.Map;

public final class CityLampSpec {
    private CityLampSpec() {}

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

    public static int[][] lightOffsets(String id) {
        return switch (id) {
            case "lamp_crescent" -> new int[][]{{-3, 0, 0}, {-1, 0, 0}};
            case "lamp_solar", "lamp_knot", "lamp_ribbon" -> new int[][]{{3, 0, 0}, {1, 0, 0}};
            case "lamp_magnolia" -> new int[][]{{-2, 0, 0}, {2, 0, 0}, {0, 0, -2}, {0, 0, 2}};
            case "lamp_weather" -> new int[][]{{2, 0, 0}};
            case "lamp_ink" -> new int[][]{{-2, 0, 0}};
            default -> new int[0][];
        };
    }
}
