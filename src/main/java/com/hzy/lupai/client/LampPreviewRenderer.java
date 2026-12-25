package com.hzy.lupai.client;

import com.hzy.lupai.Lupai;
import com.hzy.lupai.render.ObjModel;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;

/** 设置界面中的路灯静态预览，统一七款城市灯与两款旧灯杆的模型、贴图和朝向。 */
public final class LampPreviewRenderer {
    private LampPreviewRenderer() {}
    private static final ResourceLocation OLD_LAMP_TEX = new ResourceLocation(Lupai.MOD_ID, "textures/decor/lamp_satin.png");

    public static float previewHeight(String id) {
        if ("lamp_magnolia".equals(id)) return 20.2f;
        if ("lamp_ink".equals(id)) return 12.9f;
        if ("street_lamp".equals(id) || "festival_pole".equals(id)) return 16.4f;
        return 16.2f;
    }

    public static float previewWidth(String id) {
        return switch (id) {
            case "lamp_crescent" -> 5.8f;
            case "lamp_solar" -> 5.1f;
            case "lamp_magnolia" -> 6.1f;
            case "lamp_weather" -> 5.0f;
            case "lamp_knot" -> 6.4f;
            case "lamp_ribbon" -> 6.8f;
            case "lamp_ink" -> 4.1f;
            default -> 8.3f;
        };
    }

    public static void render(PoseStack pose, MultiBufferSource buf, int light, String id, Direction facing,
                              String poster, boolean hideAd) {
        if (id == null) return;
        if (id.startsWith("lamp_")) {
            CityLampRenderer.renderPreview(pose, buf, light, id, facing, poster, hideAd);
        } else if ("street_lamp".equals(id)) {
            ObjModel m = DecorRenderer.model("street_lamp");
            if (m == null) return;
            pose.pushPose();
            pose.translate(0.5, 0, 0.5);
            pose.mulPose(Axis.YP.rotationDegrees(180f - facing.toYRot()));
            m.renderWithEmissive(pose, buf, 1f, light, mat -> OLD_LAMP_TEX, mat -> mat.startsWith("glow"));
            pose.popPose();
        } else if ("festival_pole".equals(id)) {
            FestivalPoleRenderer.renderPreview(pose, buf, light, facing);
        }
    }
}
