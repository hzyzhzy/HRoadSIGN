package com.hzy.lupai.client;

import com.hzy.lupai.Lupai;
import com.hzy.lupai.data.SignContent;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraftforge.registries.ForgeRegistries;

import java.awt.image.BufferedImage;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/** 智慧气象路灯的近景动态读数。所有数据取自客户端同步的世界状态，不需要服务端封包。 */
public final class WeatherDisplay {
    private WeatherDisplay() {}

    private static final int MAX_CACHE = 8;
    private static final Map<String, ResourceLocation> CACHE = new LinkedHashMap<>(16, 0.75f, true);
    private static final Deque<ResourceLocation> PENDING_FREE = new ArrayDeque<>();
    private static long lastRoadProbeMs;
    private static final String[] WINDS = {"北风", "东北风", "东风", "东南风", "南风", "西南风", "西风", "西北风"};
    private static final String[] MOONS = {"满月", "亏凸月", "下弦月", "残月", "新月", "娥眉月", "上弦月", "盈凸月"};
    private static final double[] BEAUFORT = {0.3, 1.6, 3.4, 5.5, 8.0, 10.8, 13.9, 17.2, 20.8, 24.5, 28.5, 32.7};

    static void clear() {
        var textures = Minecraft.getInstance().getTextureManager();
        CACHE.values().forEach(textures::release);
        CACHE.clear();
        while (!PENDING_FREE.isEmpty()) textures.release(PENDING_FREE.poll());
    }

    /** 帧末才释放淘汰的贴图，避免本帧已排队的屏幕缺纹理。 */
    static void finishFrame() {
        if (PENDING_FREE.isEmpty()) return;
        var textures = Minecraft.getInstance().getTextureManager();
        while (!PENDING_FREE.isEmpty()) textures.release(PENDING_FREE.poll());
    }

    /** 返回当前读数的动态贴图；绘制失败返回 null，由调用方退回静态天气图。 */
    static ResourceLocation texture(Level level, BlockPos pos) {
        WeatherPainter.Model model = sample(level, pos);
        String key = String.join("|", model.state(), Boolean.toString(model.night()), Boolean.toString(model.noSky()),
                model.time(), model.dayText(), model.temp(), model.cond(), model.desc(), model.location(),
                model.windName(), Integer.toString(model.deg()), model.speed(), Integer.toString(model.precip()),
                model.tip(), model.tipStyle(), Long.toString(Math.round(model.frac() * 1_000_000)));
        ResourceLocation cached = CACHE.get(key);
        if (cached != null) return cached;
        try {
            BufferedImage img = WeatherPainter.paint(model);
            ResourceLocation loc = GantryRenderer.upload("weather", img);
            CACHE.put(key, loc);
            while (CACHE.size() > MAX_CACHE) {
                var it = CACHE.entrySet().iterator();
                Map.Entry<String, ResourceLocation> oldest = it.next();
                it.remove();
                PENDING_FREE.add(oldest.getValue());
            }
            return loc;
        } catch (Throwable t) {
            // AWT 不可用或字体绘制出错时不影响游戏渲染；没有缓存失败结果，后续仍会重试。
            Lupai.LOG.error("智慧气象屏动态贴图生成失败，改用静态天气图", t);
            return null;
        }
    }

    private static WeatherPainter.Model sample(Level level, BlockPos pos) {
        long rawTime = level.getDayTime();
        long dayTime = Math.floorMod(rawTime, 24000L);
        long day = Math.floorDiv(rawTime, 24000L) + 1L;
        int hour = (int) ((dayTime / 1000L + 6L) % 24L);
        int minute = (int) ((dayTime % 1000L) * 60L / 1000L);
        String time = String.format(Locale.ROOT, "%02d:%02d", hour, minute);

        boolean sky = level.dimensionType().hasSkyLight() && !level.dimensionType().hasCeiling();
        boolean dayLight = level.isDay();
        boolean night = !dayLight;
        String state = CityLampRenderer.weather(level, pos);
        Biome biome = level.getBiome(pos).value();
        ResourceLocation biomeKey = ForgeRegistries.BIOMES.getKey(biome);
        String biomeName = biomeKey == null ? "未知群系"
                : Component.translatable("biome." + biomeKey.getNamespace() + "." + biomeKey.getPath()).getString();
        // 路网异步加载；最多每秒检查一次，也让游戏内改名能及时反映到天气屏。
        long nowMs = System.currentTimeMillis();
        if (nowMs - lastRoadProbeMs >= 1000L) {
            lastRoadProbeMs = nowMs;
            try { SignDataProvider.ensureLoaded(); } catch (Throwable ignored) {}
        }
        String road = "";
        if (SignContent.isReady()) {
            try {
                road = SignDataProvider.stripAux(SignContent.nearestRoadName(pos.getX() + 0.5, pos.getZ() + 0.5));
            } catch (Throwable ignored) {}
        }
        String location = road == null || road.isBlank() ? "群系 · " + biomeName : "道路 · " + road.trim();
        String dayText = sky ? "第 " + day + " 天 · " + MOONS[Math.floorMod(level.dimensionType().moonPhase(rawTime), 8)] : "第 " + day + " 天";

        double tempC = -4 + 22 * biome.getBaseTemperature() + (dayLight ? 4 : -4);
        if (state.equals("rain")) tempC -= 2;
        else if (state.equals("storm")) tempC -= 3;
        else if (state.equals("snow")) tempC -= 2;
        String temp = Math.round(tempC) + "°C";

        // 与灯顶风向标相同的相位与文字读数；按秒取值，避免界面度数逐帧跳动。
        long tick = Math.floorDiv(level.getGameTime(), 20L) * 20L;
        double wt = tick * 0.05;
        double rain = level.getRainLevel(1f);
        double thunder = level.getThunderLevel(1f);
        double gust = 4 + 9 * rain + 11 * thunder;
        double angle = 126 * Math.sin(wt * 0.084) + 47 * Math.sin(wt * 0.22) + gust * Math.sin(wt * 1.62);
        // 风向标模型静止指向 +X（东），绕 Y 轴转 angle 后的世界方位为 90° - angle。
        int deg = (int) Math.floorMod(Math.round(90 - angle), 360L);
        String windName = WINDS[Math.floorMod((int) Math.round(deg / 45.0), 8)];
        double speed = Math.max(0, 1.2 + 0.42 * gust + 0.18 * gust * Math.sin(wt * 1.62 + 0.8));
        int force = 0;
        while (force < BEAUFORT.length && speed >= BEAUFORT[force]) force++;
        String speedText = String.format(Locale.ROOT, "%.1f m/s · %d 级", speed, force);

        double intensity = 0;
        if (sky && rain > 0) {
            intensity = Math.max(0, Math.min(1, rain * (0.72 + 0.12 * Math.sin(wt * 0.37)
                    + 0.08 * Math.sin(wt * 0.83 + 1.1) + 0.17 * thunder)));
        }
        int precip = (int) Math.round(intensity * 100);

        String cond, desc, tip, style;
        switch (state) {
            case "sun" -> { cond = "晴"; desc = "阳光充足 · 空气清爽"; tip = "晴朗 · 能见度良好"; style = "good"; }
            case "night" -> { cond = "晴夜"; desc = "夜空明朗 · 星光相伴"; tip = "晴朗夜间 · 出行注意安全"; style = "good"; }
            case "rain" -> { cond = "雨"; desc = "阴凉湿润 · 路面湿滑"; tip = "雨天路滑 · 注意慢行"; style = "rain"; }
            case "snow" -> { cond = "雪"; desc = "寒冷风雪 · 注意保暖"; tip = "降雪 · 路面可能结冰"; style = "snow"; }
            case "storm" -> { cond = "雷雨"; desc = "雷暴活跃 · 注意避险"; tip = "雷暴预警 · 远离空旷高处"; style = "warn"; }
            case "dry" -> {
                cond = "干燥";
                desc = dayLight ? "干燥少雨 · 注意补水" : "夜空干爽 · 凉意渐浓";
                tip = dayLight ? "干燥 · 注意防晒补水" : "干燥 · 昼夜温差较大";
                style = "dry";
            }
            default -> { cond = "无天空"; desc = "当前维度无天空观测"; tip = "无天空观测 · 仅显示基础信息"; style = "none"; }
        }
        double frac = (hour * 60 + minute) / 1440.0;
        return new WeatherPainter.Model(state, night, !sky, time, dayText, temp, cond, desc, location, windName,
                deg, speedText, precip, tip, style, frac);
    }
}
