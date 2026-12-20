package com.hzy.lupai.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import com.mojang.blaze3d.platform.NativeImage;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.HashMap;
import java.util.Map;

/**
 * 道路标牌「图案」贴图（透明底，居中画一个图标库图标）与「形状 → 可选图案」过滤规则。
 * 形状本身由 OcelotPlateModels（Ocelotsign 的模型）提供。
 */
public final class RoadSignTextures {
    private static final Map<String, ResourceLocation> CACHE = new HashMap<>();
    public static final int SIZE = 256;

    private RoadSignTextures() {
    }

    public static synchronized ResourceLocation getIcon(int icon) {
        String key = "icon|" + icon;
        ResourceLocation rl = CACHE.get(key);
        if (rl != null) return rl;
        try {
            BufferedImage img = new BufferedImage(SIZE, SIZE, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = img.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            BufferedImage ic = GantryIconLibrary.image(icon);
            if (ic != null) {
                double box = SIZE * 0.66;
                double k = Math.min(box / ic.getWidth(), box / ic.getHeight());
                int dw = Math.max(1, (int) Math.round(ic.getWidth() * k));
                int dh = Math.max(1, (int) Math.round(ic.getHeight() * k));
                g.drawImage(ic, (SIZE - dw) / 2, (SIZE - dh) / 2, dw, dh, null);
            }
            g.dispose();
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            javax.imageio.ImageIO.write(img, "png", bo);
            NativeImage ni = NativeImage.read(new ByteArrayInputStream(bo.toByteArray()));
            DynamicTexture tex = new DynamicTexture(ni);
            rl = Minecraft.getInstance().getTextureManager().register("roadsign_icon_" + icon, tex);
            CACHE.put(key, rl);
            return rl;
        } catch (Throwable t) {
            return null;
        }
    }

    /** 该形状是否允许选这个图标（圆牌 → 圆形标志；三角形 → 警告标志；倒三角 → 让行；八角 → 停车；矩形 → 其余） */
    public static boolean allowedForShape(int shape, int icon) {
        GantryIconLibrary.Icon ic = GantryIconLibrary.at(icon);
        if (ic == null) return false;
        String n = ic.name == null ? "" : ic.name.toLowerCase();
        String l = ic.label == null ? "" : ic.label;
        boolean round = n.contains("speed") || n.contains("unlimited") || n.contains("check") || n.contains("bus_lane")
                || n.contains("keep_distance") || l.contains("限速") || l.contains("检查") || l.contains("口岸")
                || l.contains("公交") || l.contains("车距");
        boolean tri = n.contains("school") || n.contains("tunnel") || l.contains("学校") || l.contains("隧道") || l.contains("警告");
        boolean yld = n.contains("yield") || l.contains("让行");
        boolean oct = n.contains("stop") || l.contains("停车");
        return switch (shape) {
            case 0 -> round;
            case 1 -> tri;
            case 2 -> yld;
            case 3 -> oct;
            case 4 -> !(round || tri || yld || oct);
            default -> false;
        };
    }
}
