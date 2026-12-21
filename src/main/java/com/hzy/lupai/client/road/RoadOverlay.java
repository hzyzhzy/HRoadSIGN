package com.hzy.lupai.client.road;

import com.hzy.lupai.Lupai;
import com.hzy.lupai.road.RoadCurve;
import com.hzy.lupai.road.RoadData.Segment;
import com.hzy.lupai.road.RoadData.Snapshot;
import com.hzy.lupai.road.RoadNodeBlock;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;
import org.joml.Vector4f;

import java.util.IdentityHashMap;
import java.util.Map;

import static com.hzy.lupai.client.road.RoadClient.draft;
import static com.hzy.lupai.client.road.RoadDraft.center;

/** 世界阶段仅取相机与投影；轮廓走光影合成之后的 GUI 批次，不修改深度状态。 */
@Mod.EventBusSubscriber(modid = Lupai.MOD_ID, value = Dist.CLIENT)
public final class RoadOverlay {
    private static final int AQUA = 0xFF59EBE0, GOLD = 0xFFFFBD55, WHITE = 0xFFF4FCFF;
    private static final Matrix4f clip = new Matrix4f();
    private static final Map<Segment, RoadCurve> paths = new IdentityHashMap<>();
    private static Snapshot cached;
    private static Vec3 eye;
    private static boolean ready;

    @SubscribeEvent public static void camera(RenderLevelStageEvent e) {
        if (e.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL) return;
        ready = RoadClient.held(Minecraft.getInstance());
        if (!ready) {
            paths.clear(); cached = null;
            return;
        }
        var camera = e.getCamera();
        eye = camera.getPosition();
        // Forge 1.20.1 AFTER_LEVEL 的 PoseStack 是投影栈，不是视图栈，不能再乘一次投影。
        clip.set(e.getProjectionMatrix()).rotateX((float)Math.toRadians(camera.getXRot()))
                .rotateY((float)Math.toRadians(camera.getYRot() + 180));
    }

    @SubscribeEvent public static void render(RenderGuiEvent.Post e) {
        Minecraft mc = Minecraft.getInstance();
        if (!ready || !RoadClient.held(mc) || mc.options.hideGui) return;
        ready = false;
        RoadEditScreen editor = mc.screen instanceof RoadEditScreen r ? r : null;
        if (mc.screen != null && editor == null) return;
        GuiGraphics g = e.getGuiGraphics();
        if (cached != RoadClient.data) { paths.clear(); cached = RoadClient.data; }
        Pen pen = new Pen(g);
        for (Segment s : cached.segments()) {
            if (editor != null && editor.original().equals(s)) continue;
            if (Vec3.atCenterOf(s.a()).lerp(Vec3.atCenterOf(s.b()), .5).distanceTo(eye)
                    > 112 + Math.sqrt(s.a().distSqr(s.b())) * .75) continue;
            pen.road(paths.computeIfAbsent(s, RoadDraft::curve), s.template(), false);
        }
        if (editor != null) {
            Segment current = editor.preview();
            pen.road(RoadDraft.curve(current), current.template(), true);
            g.flush();
            return;
        }
        BlockPos hit = RoadClient.target(mc);
        var state = hit == null ? null : mc.level.getBlockState(hit);
        boolean node = state != null && state.getBlock() instanceof RoadNodeBlock;
        String hint;
        if (draft.first != null) {
            BlockPos cursor = hit == null ? draft.first : hit;
            BlockPos lo = draft.min(cursor), hi = draft.max(cursor);
            pen.box(lo, hi, AQUA);
            pen.box(draft.first, draft.first, GOLD);
            if (draft.last != null && !draft.first.equals(draft.last)) pen.box(draft.last, draft.last, WHITE);
            int x = hi.getX() - lo.getX() + 1, z = hi.getZ() - lo.getZ() + 1;
            boolean alongX = draft.forward.getAxis() == Direction.Axis.X;
            String size = (alongX ? z : x) + "×" + (hi.getY() - lo.getY() + 1) + "×" + (alongX ? x : z);
            String pick = mc.options.keyPickItem.getTranslatedKeyMessage().getString();
            hint = "宽高长 " + size + "   " + pick + " 延展   " + (draft.last == null ? "右键定角" : "回车保存") + "   退格取消";
        } else if (draft.start != null) {
            Vec3 a = center(draft.start);
            Vec3 b = node ? center(hit) : hit != null ? mc.hitResult.getLocation()
                    : mc.player.getEyePosition().add(mc.player.getLookAngle().scale(20));
            pen.box(draft.start, draft.start, GOLD);
            if (Math.hypot(b.x - a.x, b.z - a.z) > .05) {
                int dir = node ? state.getValue(RoadNodeBlock.DIRECTION)
                        : RoadCurve.snap((float)Math.toDegrees(Math.atan2(a.x - b.x, b.z - a.z)));
                RoadCurve c = RoadCurve.between(a, b, draft.dir, dir, 0, 0, grade(draft.start), node ? grade(hit) : 0);
                pen.road(c, RoadClient.selected, true);
                hint = "预览 " + Math.round(c.length() * 10) / 10.0 + " 格   右键另一节点确认   退格取消";
            } else hint = "移动准星预览走向   右键另一节点确认   退格取消";
        } else if (node) {
            int dir = state.getValue(RoadNodeBlock.DIRECTION);
            if (mc.player.isShiftKeyDown()) {
                var options = RoadDraft.facing(cached.segments(), hit, mc.player.getLookAngle(), mc.player.getDirection());
                if (!options.isEmpty()) {
                    Segment s = options.get(0);
                    pen.road(paths.computeIfAbsent(s, RoadDraft::curve), s.template(), true);
                }
            }
            hint = "节点 " + dir * 15 + "°   右键连线   潜行右键编辑所朝路段";
        } else hint = "左键框选模板   右键连接节点   Ctrl+Z 撤回铺设" + (RoadClient.selected.isEmpty() ? "" : "   当前：" + RoadClient.selected);
        if (node) pen.arrow(center(hit), RoadCurve.direction(state.getValue(RoadNodeBlock.DIRECTION)));
        g.flush();
        hint = mc.font.plainSubstrByWidth(hint, g.guiWidth() - 18);
        int x = (g.guiWidth() - mc.font.width(hint)) / 2;
        g.fill(x - 6, 6, g.guiWidth() - x + 6, 23, 0xD0111B20);
        g.drawString(mc.font, hint, x, 10, 0xF1FAFF);
    }

    private static double grade(BlockPos p) {
        for (Segment s : cached.segments()) {
            if (p.equals(s.a())) return s.gradeA();
            if (p.equals(s.b())) return s.gradeB();
        }
        return 0;
    }

    private static final class Pen {
        final VertexConsumer out;
        final Matrix4f pose;
        final float hw, hh;
        final Vector4f a = new Vector4f(), b = new Vector4f();
        Pen(GuiGraphics g) {
            out = g.bufferSource().getBuffer(RenderType.gui());
            pose = g.pose().last().pose();
            hw = g.guiWidth() * .5f; hh = g.guiHeight() * .5f;
        }
        void arrow(Vec3 p, Vec3 d) {
            Vec3 tip = p.add(d.scale(1.5));
            Vec3 base = tip.subtract(d.scale(.36));
            line(p, tip, GOLD, 2);
            line(tip, base.add(-d.z * .18, 0, d.x * .18), GOLD, 2);
            line(tip, base.add(d.z * .18, 0, -d.x * .18), GOLD, 2);
        }
        void box(BlockPos lo, BlockPos hi, int color) {
            Vec3[] corners = new Vec3[8];
            for (int i = 0; i < 8; i++) {
                corners[i] = new Vec3((i & 1) == 0 ? lo.getX() : hi.getX() + 1,
                        (i & 2) == 0 ? lo.getY() : hi.getY() + 1, (i & 4) == 0 ? lo.getZ() : hi.getZ() + 1);
                for (int bit = 1; bit <= 4; bit *= 2) if ((i & bit) != 0) line(corners[i ^ bit], corners[i], color, 1.45f);
            }
        }
        void road(RoadCurve c, String template, boolean active) {
            var t = RoadClient.template(template);
            double half = t == null ? 1.5 : t.width() * .5;
            int n = Math.max(8, Math.min(active ? 128 : 64, (int)Math.ceil(c.length() / (active ? 1.25 : 3))));
            int edge = active ? AQUA : 0xA27CB9C5;
            Vec3 l = c.point(0, -half), r = c.point(0, half), m = c.point(0, 0);
            for (int i = 1; i <= n; i++) {
                double f = (double)i / n;
                Vec3 nl = c.point(f, -half), nr = c.point(f, half), nm = c.point(f, 0);
                line(l, nl, edge, active ? 1.45f : .9f);
                line(r, nr, edge, active ? 1.45f : .9f);
                if (active && (i & 1) == 1) line(m, nm, GOLD, 1.25f);
                if (active && (i % 5 == 0 || i == n)) line(nl, nr, 0x9993D2D2, .8f);
                l = nl; r = nr; m = nm;
            }
        }
        void line(Vec3 p, Vec3 q, int color, float width) {
            clip.transform(a.set((float)(p.x - eye.x), (float)(p.y - eye.y), (float)(p.z - eye.z), 1));
            clip.transform(b.set((float)(q.x - eye.x), (float)(q.y - eye.y), (float)(q.z - eye.z), 1));
            // 齐次空间先裁近面与四条屏幕边；近距离绕过角点时不会翻到身后或爆出长线。
            if (!clipPlane(a.w + a.z, b.w + b.z) || !clipPlane(a.w + a.x, b.w + b.x)
                    || !clipPlane(a.w - a.x, b.w - b.x) || !clipPlane(a.w + a.y, b.w + b.y)
                    || !clipPlane(a.w - a.y, b.w - b.y) || a.w <= 0 || b.w <= 0) return;
            float x = hw * (1 + a.x / a.w), y = hh * (1 - a.y / a.w);
            float u = hw * (1 + b.x / b.w), v = hh * (1 - b.y / b.w);
            float length = (float)Math.hypot(v - y, u - x);
            if (!(length > .05f)) return;
            float nx = (y - v) / length, ny = (u - x) / length;
            if (width > 1) stroke(x, y, u, v, nx, ny, width + 1.5f, 0xB009171C);
            stroke(x, y, u, v, nx, ny, width, color);
        }
        boolean clipPlane(float x, float y) {
            if (x < 0 && y < 0) return false;
            if (x < 0) a.lerp(b, x / (x - y));
            else if (y < 0) b.lerp(a, y / (y - x));
            return true;
        }
        void stroke(float x, float y, float u, float v, float nx, float ny, float width, int rgba) {
            float dx = nx * width * .5f, dy = ny * width * .5f;
            out.vertex(pose, x + dx, y + dy, 0).color(rgba).endVertex();
            out.vertex(pose, u + dx, v + dy, 0).color(rgba).endVertex();
            out.vertex(pose, u - dx, v - dy, 0).color(rgba).endVertex();
            out.vertex(pose, x - dx, y - dy, 0).color(rgba).endVertex();
        }
    }
}
