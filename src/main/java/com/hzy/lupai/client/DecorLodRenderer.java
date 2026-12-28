package com.hzy.lupai.client;

import com.hzy.lupai.block.CityLampSpec;
import com.hzy.lupai.block.CopperTextConfig;
import com.hzy.lupai.block.CopperTextBlockEntity;
import com.hzy.lupai.render.ObjModel;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** 超视距装饰：高面数护栏与路灯用少面数盒体/图集替身，小件沿用同一贴图的轻量模型。 */
final class DecorLodRenderer {
    private static final int MAX_DRAW = 1500;
    private static OctaLod lod;

    private DecorLodRenderer() {}

    static int draw(Minecraft mc, net.minecraft.client.renderer.culling.Frustum frustum,
                    PoseStack stack, Vec3 eye, double from, double to) {
        var entries = DecorLodIndex.all();
        if (entries.isEmpty()) return 0;
        String curDim = mc.level.dimension().location().toString();
        MultiBufferSource.BufferSource buf = mc.renderBuffers().bufferSource();
        int drawn = 0;
        boolean bufUsed = false;
        boolean lodUsed = false;
        try {
            for (DecorLodIndex.Entry e : entries) {
                if (!curDim.equals(e.dim())) continue;
                double dx = e.x() + .5 - eye.x, dz = e.z() + .5 - eye.z;
                double d2 = dx * dx + dz * dz;
                if (d2 > to * to || d2 < 1e-6) continue;
                var pos = e.pos();
                if (!e.id().startsWith("copper_text:") && (com.hzy.lupai.road.RoadSurfaces.isAttached(pos)
                        || com.hzy.lupai.road.RoadSurfaces.originalState(mc.level,pos) != null)) continue;
                boolean cityLamp = CityLampSpec.isLamp(e.id());
                NearLodTracker.Kind nearKind = cityLamp
                        ? NearLodTracker.Kind.CITY_LAMP
                        : "festival_pole".equals(e.id())
                        ? NearLodTracker.Kind.FESTIVAL : NearLodTracker.Kind.DECOR;
                if (NearLodTracker.active(nearKind, pos)) continue;
                if (e.id().startsWith("copper_text:")) {
                    CopperTextConfig cfg = CopperTextConfig.fromExtra(e.extra());
                    AABB cullBox = CopperTextBlockEntity.renderBounds(pos, cfg);
                    if (!frustum.isVisible(cullBox)) continue;
                    if (lod == null) lod = new OctaLod();
                    Direction d = Direction.from3DDataValue(e.facing());
                    stack.pushPose();
                    try {
                        lod.beginCopper(stack, eye, e.x(), e.y(), e.z(), d, e.rot());
                        lod.copper(cfg);
                    } finally {
                        stack.popPose();
                    }
                    lodUsed = true;
                    if (++drawn >= MAX_DRAW) break;
                    continue;
                }
                boolean tallLamp = cityLamp && "lamp_magnolia".equals(e.id());
                double lampHalf = tallLamp ? 5.1 : 4.01;
                double lampTop = tallLamp ? 20.51 : 16.01;
                AABB cullBox = cityLamp
                        ? new AABB(e.x() + .5 - lampHalf, e.y() - .01, e.z() + .5 - lampHalf,
                        e.x() + .5 + lampHalf, e.y() + lampTop, e.z() + .5 + lampHalf)
                        : new AABB(e.x() - 8, e.y() - 2, e.z() - 8,
                        e.x() + 9, e.y() + 17, e.z() + 9);
                if (!frustum.isVisible(cullBox)) continue;
                if (cityLamp) {
                    if (lod == null) lod = new OctaLod();
                    Direction d = Direction.from3DDataValue(e.facing());
                    float cy = switch (d) {
                        case EAST -> 90f;
                        case SOUTH -> 0f;
                        case WEST -> -90f;
                        default -> 180f;
                    };
                    stack.pushPose();
                    try {
                        lod.beginAt(stack, eye, e.x(), e.y(), e.z(), cy);
                        lod.cityLamp(e.rot() == 1 && CityLampSpec.isAd(e.id()) ? e.id() + "_bare" : e.id());
                    } finally {
                        stack.popPose();
                    }
                    lodUsed = true;
                    if (++drawn >= MAX_DRAW) break;
                    continue;
                }
                boolean heavy = simplified(e.id());
                ObjModel model = heavy ? null : DecorRenderer.model(e.id());
                if (!heavy && model == null) continue;
                int light = LightTexture.pack(0, Math.max(8, mc.level.getRawBrightness(e.pos(), 0)));
                stack.pushPose();
                try {
                    if (heavy) {
                        if (lod == null) lod = new OctaLod();
                        float yaw = 180f - Direction.from3DDataValue(e.facing()).toYRot();
                        lod.worldLight(light);
                        stack.pushPose();
                        try {
                            if ("festival_pole".equals(e.id())) {
                                Direction d = Direction.from3DDataValue(e.facing());
                                float fy = switch (d) {
                                    case EAST -> 90f;
                                    case SOUTH -> 0f;
                                    case WEST -> -90f;
                                    default -> 180f;
                                };
                                lod.beginAt(stack, eye, e.x(), e.y(), e.z(), fy);
                                festival(lod);
                            } else if ("street_lamp".equals(e.id())) {
                                lod.beginAt(stack, eye, e.x(), e.y(), e.z(), yaw);
                                lamp(lod);
                            } else {
                                // 护栏的长度轴在模型局部 Z 轴，转 90° 后按横向盒体提交。
                                lod.beginAt(stack, eye, e.x(), e.y(), e.z(), yaw + 90f);
                                rail(lod, e.id());
                            }
                        } finally {
                            stack.popPose();
                        }
                        lodUsed = true;
                        if (emits(e.id())) {
                            ObjModel source = DecorRenderer.model(e.id());
                            if (source != null) {
                                stack.pushPose();
                                try {
                                    stack.translate(dx, e.y() - eye.y, dz);
                                    stack.mulPose(Axis.YP.rotationDegrees(yaw));
                                    float sc = DecorRenderer.SCALE.getOrDefault(e.id(), 1f);
                                    if (sc != 1f) stack.scale(sc, sc, sc);
                                    glow(source, stack, buf, light, e.id());
                                    bufUsed = true;
                                } finally {
                                    stack.popPose();
                                }
                            }
                        }
                    } else {
                        stack.translate(dx, e.y() - eye.y, dz);
                        applyLocal(stack, e);
                        drawModel(model, stack, buf, light, e.id(), e);
                        bufUsed = true;
                    }
                } finally {
                    stack.popPose();
                }
                if (++drawn >= MAX_DRAW) break;
            }
        } finally {
            if (lodUsed) lod.finish();
            if (bufUsed) buf.endBatch();
        }
        return drawn;
    }

    private static boolean simplified(String id) {
        return "festival_pole".equals(id) || "street_lamp".equals(id) || "highway_median".equals(id)
                || id.startsWith("guardrail_") || id.startsWith("divider_barrier_");
    }

    private static boolean emits(String id) {
        return "highway_median".equals(id)
                || "divider_barrier_miku".equals(id)
                || "guardrail_double_wave".equals(id) || "guardrail_triple_wave".equals(id);
    }

    /** 只提交原模型里会发光的材质/亮像素面，位置不变。 */
    private static void glow(ObjModel source, PoseStack pose, MultiBufferSource buf, int light, String id) {
        switch (id) {
            case "divider_barrier_miku" -> {
                ObjModel sub = DecorRenderer.emissiveSubsetModel(id, "/assets/lupai/textures/decor/langan7_e.png");
                if (sub != null) sub.renderEmissiveOverlay(pose, buf, 1f, mat -> DecorRenderer.MIKU_E);
            }
            case "guardrail_double_wave", "guardrail_triple_wave", "highway_median" -> {
                ObjModel sub = DecorRenderer.emissiveLampModel(id);
                if (sub != null) sub.renderEmissiveOverlay(pose, buf, 1f, mat -> DecorRenderer.LAMP_E);
            }
            default -> { }
        }
    }

    private static void lamp(OctaLod lod) {
        lod.brightAll(true);
        lod.post(0f, 0f, 16.0f, .24f);
        lod.rail(-3.72f, 3.72f, 13.36f, .20f);
        for (float x : new float[]{-3.38f, 3.38f}) {
            lod.rail(x - .62f, x + .62f, 13.34f, .30f);
            lod.emit(OctaLod.LENS, x, 13.21f, .20f, .62f, .22f, 0xffe3a6);
        }
        lod.brightAll(false);
    }

    private static void festival(OctaLod lod) {
        lamp(lod);
        // 左右两个中国结灯箱的远景减面替身：只保留红色主体/流苏的竖直贴片。
        for (float cx : new float[]{-1.3925f, 1.3925f}) {
            lod.knot(cx, 9.40f, 0f, 1.65f, 3.74f);
        }
    }

    private static void rail(OctaLod lod, String id) {
        float len, y0, y1, depth;
        switch (id) {
            case "guardrail_double_wave" -> { len = 3.376f; y0 = -.053f; y1 = 1f; depth = .36f; }
            case "guardrail_triple_wave" -> { len = 3.376f; y0 = -.053f; y1 = 1.177f; depth = .36f; }
            case "highway_median" -> { len = 3.376f; y0 = 0f; y1 = 2.5f; depth = .40f; }
            case "guardrail_bridge_1" -> { len = 3f; y0 = 0f; y1 = 1.781f; depth = .32f; }
            case "guardrail_bridge_2" -> { len = 3f; y0 = 0f; y1 = 1.453f; depth = .36f; }
            case "guardrail_concrete_center", "guardrail_concrete_side" -> { len = 3.1f; y0 = 0f; y1 = 1.388f; depth = .42f; }
            case "divider_barrier_1" -> { len = 3f; y0 = -.062f; y1 = 1.581f; depth = .28f; }
            case "divider_barrier_2" -> { len = 3f; y0 = 0f; y1 = 1.281f; depth = .22f; }
            case "divider_barrier_3" -> { len = 3.052f; y0 = 0f; y1 = 1.281f; depth = .26f; }
            case "divider_barrier_miku" -> { len = 3.052f; y0 = 0f; y1 = 1.406f; depth = .26f; }
            default -> { len = 3f; y0 = 0f; y1 = 1.3f; depth = .26f; }
        }
        float sc = DecorRenderer.SCALE.getOrDefault(id, 1f);
        float height = (y1 - y0) * sc;
        int row = switch (id) {
            case "highway_median" -> OctaLod.MEDIAN_GREEN;
            case "guardrail_double_wave" -> OctaLod.WAVE_DOUBLE;
            case "guardrail_triple_wave", "guardrail_bridge_1" -> OctaLod.WAVE_TRIPLE;
            case "divider_barrier_2" -> OctaLod.FENCE;
            case "divider_barrier_1" -> 16;
            case "divider_barrier_3" -> 17;
            case "divider_barrier_miku" -> 18;
            case "guardrail_bridge_2" -> 19;
            default -> OctaLod.RAIL;
        };
        lod.part(row, 0f, (y0 + y1) * .5f * sc, 0f, len * sc, height, depth * sc);
    }

    private static void applyLocal(PoseStack pose, DecorLodIndex.Entry e) {
        if ("road_stud".equals(e.id())) {
            switch (Direction.values()[e.face()]) {
                case UP -> { }
                case DOWN -> { pose.translate(0, 1, 0); pose.mulPose(Axis.XP.rotationDegrees(180f)); }
                case NORTH -> { pose.translate(0, .5, .5); pose.mulPose(Axis.XP.rotationDegrees(-90f)); }
                case SOUTH -> { pose.translate(0, .5, -.5); pose.mulPose(Axis.XP.rotationDegrees(90f)); }
                case EAST -> { pose.translate(-.5, .5, 0); pose.mulPose(Axis.ZP.rotationDegrees(-90f)); }
                case WEST -> { pose.translate(.5, .5, 0); pose.mulPose(Axis.ZP.rotationDegrees(90f)); }
            }
            pose.mulPose(Axis.YP.rotationDegrees(e.rot() * 90f));
            return;
        }
        Direction dir = Direction.from3DDataValue(e.facing());
        boolean marking = e.id().startsWith("fishbone");
        boolean chevron = e.id().startsWith("chevron");
        float yaw = 180f - dir.toYRot() + ((marking || chevron || "delineator_post".equals(e.id())) ? 180f : 0f);
        pose.mulPose(Axis.YP.rotationDegrees(yaw));
        float scale = DecorRenderer.SCALE.getOrDefault(e.id(), 1f);
        if (scale != 1f) pose.scale(scale, scale, scale);
        if (chevron) pose.mulPose(Axis.YP.rotationDegrees(e.angle()));
    }

    private static void drawModel(ObjModel m, PoseStack pose, MultiBufferSource buf, int light, String id, DecorLodIndex.Entry e) {
        switch (id) {
            case "road_stud" -> {
                m.render(pose, buf, 1f, light, mat -> "m_lens".equals(mat)
                        ? DecorRenderer.ROAD_STUD_LENS : DecorRenderer.tex(id));
                m.renderEmissiveOverlay(pose, buf, 1f,
                        mat -> "m_lens".equals(mat) ? DecorRenderer.ROAD_STUD_LENS_E : null);
            }
            case "street_lamp" -> m.renderWithEmissive(pose, buf, 1f, light,
                    mat -> DecorRenderer.tex(id), mat -> mat.startsWith("glow"));
            case "divider_barrier_miku" -> {
                m.render(pose, buf, 1f, light, mat -> DecorRenderer.tex(id));
                m.renderEmissiveOverlay(pose, buf, 1f, mat -> DecorRenderer.MIKU_E);
            }
            case "guardrail_double_wave", "guardrail_triple_wave", "highway_median" -> {
                m.render(pose, buf, 1f, light, mat -> DecorRenderer.tex(id));
                DecorRenderer.emissiveLampModel(id).renderEmissiveOverlay(pose, buf, 1f, mat -> DecorRenderer.LAMP_E);
            }
            default -> {
                if (id.startsWith("chevron")) {
                    m.renderTranslucentOverlay(pose, buf, 1f, light,
                            mat -> "film".equals(mat) ? DecorRenderer.FILM_OVERLAY : DecorRenderer.tex(id),
                            mat -> "film".equals(mat), PlateFinish.mix(net.minecraft.core.BlockPos.asLong(e.x(), e.y(), e.z())+1));
                } else {
                    m.render(pose, buf, 1f, light,
                            mat -> "arrow".equals(mat) ? DecorRenderer.arrowTex(id) : DecorRenderer.tex(id));
                }
            }
        }
    }
}
