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

    public static final class Icon {
        public final String name, label;
        public final int w, h;

        Icon(String name, int w, int h, String label) {
            this.name = name; this.w = w; this.h = h; this.label = label;
        }
    }

    private static final List<Icon> ICONS = new ArrayList<>();
    private static final Map<Integer, BufferedImage> CACHE = new HashMap<>();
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
        ensure();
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

    public static ResourceLocation rl(int idx) {
        Icon ic = at(idx);
        return new ResourceLocation("lupai", "textures/gantry_icons/" + (ic == null ? "index" : ic.name) + ".png");
    }
}
