package com.hzy.lupai.client;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Ocelotsign 模组里拿来的「预制路牌标志」图库（圆形禁令 / 警告三角 / 让行倒三角 / 停车八角），按形状分类。 */
public final class OcelotSignLibrary {
    public static final class Entry {
        public final int shape;
        public final String name, label;
        public final int w, h;

        Entry(int shape, String name, String label, int w, int h) {
            this.shape = shape; this.name = name; this.label = label; this.w = w; this.h = h;
        }

        public ResourceLocation rl() {
            return new ResourceLocation("lupai", "textures/sign/ocelot_icons/" + shape + "/" + name);
        }
    }

    private static final List<Entry> ALL = new ArrayList<>();
    private static final Map<Integer, ResourceLocation> THUMB = new HashMap<>();
    private static final Set<String> SEEN = new HashSet<>();
    private static boolean loaded;

    private OcelotSignLibrary() {
    }

    public static synchronized void ensure() {
        if (loaded) return;
        loaded = true;
        String base = "/assets/lupai/textures/sign/ocelot_icons/";
        try (BufferedReader br = new BufferedReader(new InputStreamReader(
                OcelotSignLibrary.class.getResourceAsStream(base + "index.txt"), StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) {
                String[] a = line.split("\t", -1);
                if (a.length < 3) continue;
                if (!SEEN.add(a[0] + "|" + a[1])) continue;
                int w = 64, h = 64;
                try (InputStream in = OcelotSignLibrary.class.getResourceAsStream(base + a[0] + "/" + a[1])) {
                    if (in != null) {
                        byte[] hd = in.readNBytes(24);
                        if (hd.length >= 24) {
                            w = ((hd[16] & 255) << 24) | ((hd[17] & 255) << 16) | ((hd[18] & 255) << 8) | (hd[19] & 255);
                            h = ((hd[20] & 255) << 24) | ((hd[21] & 255) << 16) | ((hd[22] & 255) << 8) | (hd[23] & 255);
                            if (w <= 0) w = 64;
                            if (h <= 0) h = 64;
                        }
                    }
                } catch (Throwable ignored) {
                }
                try {
                    ALL.add(new Entry(Integer.parseInt(a[0]), a[1], a[2], w, h));
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable ignored) {
        }
    }

    public static int size() { ensure(); return ALL.size(); }

    public static Entry at(int i) { ensure(); return i >= 0 && i < ALL.size() ? ALL.get(i) : null; }

    public static String label(int i) { Entry e = at(i); return e == null ? "" : e.label; }

    /** 渲染用贴图：统一用动态注册贴图（与 GUI 缩略图同一张），避免静态资源在 GUI/渲染里加载不一致 */
    public static ResourceLocation rl(int i) { return thumb(i); }

    public static int firstOfShape(int shape) {
        ensure();
        for (int i = 0; i < ALL.size(); i++) if (ALL.get(i).shape == shape) return i;
        return -1;
    }

    /** GUI 缩略图动态贴图（按 index 缓存） */
    public static synchronized ResourceLocation thumb(int i) {
        Entry e = at(i);
        if (e == null) return null;
        if (THUMB.containsKey(i)) return THUMB.get(i);
        try (InputStream in = OcelotSignLibrary.class.getResourceAsStream(
                "/assets/lupai/textures/sign/ocelot_icons/" + e.shape + "/" + e.name)) {
            if (in == null) { THUMB.put(i, null); return null; }
            NativeImage ni = NativeImage.read(in);
            net.minecraft.client.renderer.texture.DynamicTexture tex = new net.minecraft.client.renderer.texture.DynamicTexture(ni);
            ResourceLocation r = Minecraft.getInstance().getTextureManager().register("ocelot_icon_" + i, tex);
            THUMB.put(i, r);
            return r;
        } catch (Throwable t) {
            THUMB.put(i, null);
            return null;
        }
    }
}
