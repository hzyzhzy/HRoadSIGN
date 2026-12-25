package com.hzy.lupai.client;

import net.minecraft.resources.ResourceLocation;

import java.awt.image.BufferedImage;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
  * 牌面编辑器内置图标库（资源来自 assets/lupai/textures/gantry_icons 及其 index.txt）。
  * 包括：从「高速公路指示牌」PPT 里提取的 54 张素材（ppt_xx）、限速/最低限速圆圈、高速/国道/省道编号牌、
  * 白/黑两套各类箭头。
 */
public final class GantryIconLibrary {

    public static final String[] COLOR_NAMES = {"原色", "黑", "白", "橙", "黄", "绿", "棕"};
    public static final int[] COLOR_RGB = {0, 0x101010, 0xFFFFFF, 0xF36F21, 0xFFC20E, 0x2E8B57, 0x8B5A2B};

    public static final class Icon {
        public final String name, label;
        public final int w, h;

        Icon(String name, int w, int h, String label) {
            this.name = name; this.w = w; this.h = h; this.label = label;
        }
    }

    private static final List<Icon> ICONS = new ArrayList<>();
    private static final Map<Integer, BufferedImage> CACHE = new HashMap<>();
    private static final Map<Long, BufferedImage> COLOR_CACHE = new HashMap<>();
    private static final Map<Integer, Boolean> RECOLORABLE = new HashMap<>();
    private static final Map<Long, ResourceLocation> COLOR_RL = new HashMap<>();
    private static List<Integer> VISIBLE;
    private static int chosenColor;
    private static boolean loaded;

    private GantryIconLibrary() {
    }

    public static synchronized void ensure() {
        if (loaded) return;
        loaded = true;
        try (InputStream in = GantryIconLibrary.class.getResourceAsStream("/assets/lupai/textures/gantry_icons/index.txt")) {
            if (in == null) return;
            try (BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) {
                    if (line.isBlank()) continue;
                    String[] a = line.split("\t", -1);
                    if (a.length < 4) continue;
                    try {
                        ICONS.add(new Icon(a[0], Integer.parseInt(a[1]), Integer.parseInt(a[2]), a[3]));
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        loadCustom();
    }

    /** 自定义图标目录：config/lupai/custom_icons（用户导入的本地图标） */
    public static java.nio.file.Path customDir() {
        try {
            return com.hzy.lupai.poster.PosterLibrary.dir().getParent().resolve("custom_icons");
        } catch (Throwable t) {
            return com.hzy.lupai.poster.PosterLibrary.dir();
        }
    }

    private static void loadCustom() {
        try {
            java.nio.file.Path d = customDir();
            if (!java.nio.file.Files.isDirectory(d)) return;
            try (var st = java.nio.file.Files.list(d)) {
                st.filter(java.nio.file.Files::isRegularFile)
                        .filter(p -> {
                            String n = p.getFileName().toString().toLowerCase();
                            return n.endsWith(".png") || n.endsWith(".jpg") || n.endsWith(".jpeg");
                        })
                        .sorted()
                        .forEach(p -> {
                            String fn = p.getFileName().toString();
                            int w = 64, h = 64;
                            try (var in = java.nio.file.Files.newInputStream(p)) {
                                BufferedImage im = javax.imageio.ImageIO.read(in);
                                if (im != null) { w = im.getWidth(); h = im.getHeight(); }
                            } catch (Throwable ignored) {
                            }
                            String label = fn.contains(".") ? fn.substring(0, fn.lastIndexOf('.')) : fn;
                            ICONS.add(new Icon("custom|" + fn, w, h, label));
                        });
            }
        } catch (Throwable ignored) {
        }
    }

    /** 重新扫描 index.txt + custom_icons（导入新图标后调用）。 */
    public static synchronized void reloadCustom() {
        loaded = false;
        ICONS.clear();
        CACHE.clear();
        COLOR_CACHE.clear();
        RECOLORABLE.clear();
        COLOR_RL.clear();
        VISIBLE = null;
        ensure();
    }

    public static void rememberChosenColor(int color) { chosenColor = color; }

    public static int takeChosenColor() {
        int c = chosenColor;
        chosenColor = 0;
        return c;
    }

    /** 图标选择器展示用的去重列表：arr_b_* 与 arr_w_* 同形，只保留一份，颜色由颜色选项决定。 */
    public static synchronized int visibleSize() {
        ensure();
        if (VISIBLE == null) {
            VISIBLE = new ArrayList<>();
            for (int i = 0; i < ICONS.size(); i++) {
                String n = ICONS.get(i).name;
                if (n.startsWith("arr_b_")) continue;
                VISIBLE.add(i);
            }
        }
        return VISIBLE.size();
    }

    public static int visibleAt(int k) {
        visibleSize();
        return k >= 0 && k < VISIBLE.size() ? VISIBLE.get(k) : -1;
    }

    public static boolean isCustom(int idx) {
        Icon ic = at(idx);
        return ic != null && ic.name.startsWith("custom|");
    }

    public static int size() {
        ensure();
        return ICONS.size();
    }

    public static Icon at(int i) {
        ensure();
        return (i >= 0 && i < ICONS.size()) ? ICONS.get(i) : null;
    }

    public static String label(int i) {
        Icon ic = at(i);
        return ic == null ? "?" : ic.label;
    }

    /** 按资源名查图标下标（找不到返回 -1）。 */
    public static int indexOf(String name) {
        ensure();
        if (name == null) return -1;
        for (int i = 0; i < ICONS.size(); i++) {
            if (ICONS.get(i).name.equals(name)) return i;
        }
        return -1;
    }

    /** 该图标的 BufferedImage（首次读取后缓存）。找不到返回 null。 */
    public static synchronized BufferedImage image(int idx) {
        Icon ic = at(idx);
        if (ic == null) return null;
        if (CACHE.containsKey(idx)) return CACHE.get(idx);
        BufferedImage img = null;
        if (ic.name.startsWith("custom|")) {
            try {
                img = javax.imageio.ImageIO.read(customDir().resolve(ic.name.substring(7)).toFile());
            } catch (Throwable ignored) {
            }
        } else {
            try (InputStream in = GantryIconLibrary.class.getResourceAsStream(
                    "/assets/lupai/textures/gantry_icons/" + ic.name + ".png")) {
                if (in != null) img = javax.imageio.ImageIO.read(in);
            } catch (Throwable ignored) {
            }
        }
        CACHE.put(idx, img);
        return img;
    }

    /** 图标是否为可着色的单色/单色相图形；彩色照片式图标不提供颜色替换。 */
    public static synchronized boolean isRecolorable(int idx) {
        ensure();
        Boolean old = RECOLORABLE.get(idx);
        if (old != null) return old;
        Icon ic = at(idx);
        BufferedImage img = image(idx);
        boolean ok = false;
        if (ic != null && img != null && !ic.name.startsWith("custom|")) {
            int step = Math.max(1, (img.getWidth() * img.getHeight()) / 12000);
            int total = 0, gray = 0;
            int[] hue = new int[24];
            java.util.HashMap<Integer, Integer> exact = new java.util.HashMap<>();
            for (int y = 0; y < img.getHeight(); y++) for (int x = 0; x < img.getWidth(); x++) {
                if (((x + y) & 1) != 0) continue;
                int argb = img.getRGB(x, y);
                int a = argb >>> 24;
                if (a < 64) continue;
                total++;
                int r = (argb >> 16) & 255, g = (argb >> 8) & 255, b = argb & 255;
                int keyRgb = (r << 16) | (g << 8) | b;
                exact.merge(keyRgb, 1, Integer::sum);
                int mx = Math.max(r, Math.max(g, b)), mn = Math.min(r, Math.min(g, b));
                if (mx - mn < 28) { gray++; continue; }
                float hTime = 0f;
                if (mx == r) hTime = ((g - b) / (float) (mx - mn) + 6f) % 6f;
                else if (mx == g) hTime = (b - r) / (float) (mx - mn) + 2f;
                else hTime = (r - g) / (float) (mx - mn) + 4f;
                int bucket = Math.min(23, Math.max(0, Math.round(hTime / 6f * 24f) % 24));
                hue[bucket]++;
            }
            int maxHue = 0;
            for (int v : hue) maxHue = Math.max(maxHue, v);
            int maxExact = 0;
            for (int v : exact.values()) maxExact = Math.max(maxExact, v);
            ok = total > 0 && (gray >= total * .95f || maxHue >= total * .95f || maxExact >= total * .95f);
        }
        RECOLORABLE.put(idx, ok);
        return ok;
    }

    public static synchronized BufferedImage image(int idx, int color) {
        if (color <= 0 || color >= COLOR_RGB.length || !isRecolorable(idx)) return image(idx);
        long key = ((long) idx << 8) | color;
        BufferedImage hit = COLOR_CACHE.get(key);
        if (hit != null) return hit;
        BufferedImage src = image(idx);
        if (src == null) return null;
        int rgb = COLOR_RGB[color];
        BufferedImage out = new BufferedImage(src.getWidth(), src.getHeight(), BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < src.getHeight(); y++) for (int x = 0; x < src.getWidth(); x++) {
            int a = src.getRGB(x, y) >>> 24;
            out.setRGB(x, y, (a << 24) | rgb);
        }
        COLOR_CACHE.put(key, out);
        return out;
    }

    public static synchronized ResourceLocation rl(int idx, int color) {
        if (color <= 0 || color >= COLOR_RGB.length || !isRecolorable(idx)) return rl(idx);
        long key = ((long) idx << 8) | color;
        ResourceLocation old = COLOR_RL.get(key);
        if (old != null) return old;
        BufferedImage img = image(idx, color);
        if (img == null) return rl(idx);
        try {
            var ni = new com.mojang.blaze3d.platform.NativeImage(
                    com.mojang.blaze3d.platform.NativeImage.Format.RGBA, img.getWidth(), img.getHeight(), false);
            for (int y = 0; y < img.getHeight(); y++) for (int x = 0; x < img.getWidth(); x++) {
                int argb = img.getRGB(x, y);
                ni.setPixelRGBA(x, y, (argb & 0xFF00FF00) | ((argb & 0xFF) << 16) | ((argb >>> 16) & 0xFF));
            }
            ResourceLocation loc = net.minecraft.resources.ResourceLocation.tryParse(
                    "lupai:dyn_icon_" + idx + "_" + color + "_" + COLOR_RL.size());
            net.minecraft.client.Minecraft.getInstance().getTextureManager().register(loc,
                    new net.minecraft.client.renderer.texture.DynamicTexture(ni));
            COLOR_RL.put(key, loc);
            return loc;
        } catch (Throwable t) {
            return rl(idx);
        }
    }

    public static ResourceLocation rl(int idx) {
        Icon ic = at(idx);
        return new ResourceLocation("lupai", "textures/gantry_icons/" + (ic == null ? "index" : ic.name) + ".png");
    }
}
