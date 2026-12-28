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
    private static boolean ready;

    @SubscribeEvent public static void camera(RenderLevelStageEvent e) {
        if (e.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL) return;
        // 光影的 shadow pass 也走 AFTER_LEVEL，投影是正交阴影矩阵，不能拿来当主画面投影。
        if (com.hzy.lupai.client.TrafficLightRenderer.shadowPassNow()) return;
        // 只缓存主画面投影。相机位置与旋转在 GUI 阶段实时读取，避免光影下镜头与选框差一帧。
        clip.set(e.getProjectionMatrix());
        ready = RoadClient.held(Minecraft.getInstance());
        if (!ready) {
            paths.clear(); cached = null;
        }
    }

    @SubscribeEvent public static void render(RenderGuiEvent.Post e) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.options.hideGui) return;
        GuiGraphics g = e.getGuiGraphics();
        net.minecraft.client.Camera camera = mc.gameRenderer.getMainCamera();
        Vec3 eye = camera.getPosition();
        Matrix4f liveClip = new Matrix4f(clip)
                .rotateX((float)Math.toRadians(camera.getXRot()))
                .rotateY((float)Math.toRadians(camera.getYRot() + 180));
        renderRailHighlights(mc, g, eye, liveClip);
        if (!RoadClient.held(mc)) {
            BlockPos p=RoadClient.target(mc);
            if(mc.level!=null && mc.screen==null && p!=null && mc.level.getBlockState(p).getBlock() instanceof RoadNodeBlock) {
                int angle=mc.level.getBlockState(p).getValue(RoadNodeBlock.DIRECTION)*15;
                g.drawCenteredString(mc.font,"节点 "+angle+"°  ·  右键 +15°  ·  空手潜行右键 −15°",g.guiWidth()/2,g.guiHeight()/2+16,GOLD);
            }
            return;
        }
        if(!ready) return;
        ready = false;
        RoadEditScreen editor = mc.screen instanceof RoadEditScreen r ? r : null;
        if (mc.screen != null && editor == null) return;
        if (cached != RoadClient.data) { paths.clear(); cached = RoadClient.data; }
        Pen pen = new Pen(g, eye, liveClip);
        var marked = new java.util.HashSet<BlockPos>();
        for (Segment s : cached.segments()) {
            if (editor != null && editor.original().equals(s)) continue;
            if (Vec3.atCenterOf(s.a()).lerp(Vec3.atCenterOf(s.b()), .5).distanceTo(eye)
                    > 112 + Math.sqrt(s.a().distSqr(s.b())) * .75) continue;
            pen.road(paths.computeIfAbsent(s, RoadDraft::curve), s.template(), false);
            for (var p : java.util.List.of(s.a(), s.b())) {
                if (!marked.add(p) || p.distToCenterSqr(eye) > 96 * 96 || !mc.level.hasChunkAt(p)) continue;
                boolean present = mc.level.getBlockState(p).getBlock() instanceof RoadNodeBlock;
                pen.box(p, p, present ? GOLD : 0xFFFF534A);
                pen.arrow(center(p), RoadCurve.direction(p.equals(s.a()) ? s.dirA() : s.dirB()));
            }
        }
        if (editor != null) {
            Segment current = editor.preview();
            pen.road(RoadDraft.curve(current), current.template(), true);
            g.flush();
            return;
        }
        var beam=draft.first == null ? RoadBeams.pick(mc) : null;
        for (var p:RoadBeams.columns()) pen.beam(p,mc.level.getMaxBuildHeight(),AQUA,false);
        if(draft.start!=null) pen.beam(draft.start,mc.level.getMaxBuildHeight(),0xFF65FF91,true);
        if(beam!=null) {
            pen.beam(beam,mc.level.getMaxBuildHeight(),GOLD,true);
            pen.box(beam,beam,GOLD);
        }
        BlockPos hit = draft.first != null ? RoadClient.selectionTarget(mc) : beam!=null?beam:RoadClient.target(mc);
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
            Vec3 arrowStart = new Vec3((lo.getX() + hi.getX() + 1) * .5, hi.getY() + 1.9, (lo.getZ() + hi.getZ() + 1) * .5);
            Vec3 forward = new Vec3(draft.forward.getStepX(), 0, draft.forward.getStepZ());
            // 主方向箭头放大加亮，右侧方向箭头稍小但仍保持清晰可辨。
            pen.arrow(arrowStart, forward, 6.5, 9.0f);
            Vec3 rightDir = new Vec3(draft.forward.getClockWise().getStepX(), 0, draft.forward.getClockWise().getStepZ());
            pen.arrow(arrowStart.add(0, -.25, 0), rightDir, 3.8, 6.0f);
            String pick = mc.options.keyPickItem.getTranslatedKeyMessage().getString();
            hint = "保存朝向 " + RoadClient.directionName(draft.forward)
                    + "  右→" + RoadClient.directionName(draft.forward.getClockWise()) + "  宽高长 " + size
                    + "  Ctrl+R 旋转  " + pick + " 延展  " + (draft.last == null ? "右键定角" : "回车保存") + "  退格取消";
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
            hint = "节点 " + hit.toShortString() + " · " + dir * 15 + "°   右键连线   潜行右键编辑所朝路段";
        } else hint = "左键框选/点路面拆路   右键节点连线/点路面编辑   潜行右键设置   Ctrl+Z 撤回"
                + (RoadClient.selected.isEmpty() ? "" : "   当前：" + RoadClient.selected);
        if (node) pen.arrow(center(hit), RoadCurve.direction(state.getValue(RoadNodeBlock.DIRECTION)));
        if(beam!=null && draft.start!=null) hint="节点 "+beam.toShortString()+" · "+hint;
        g.flush();
        hint = mc.font.plainSubstrByWidth(hint, g.guiWidth() - 18);
        int x = (g.guiWidth() - mc.font.width(hint)) / 2;
        g.fill(x - 6, 6, g.guiWidth() - x + 6, 23, 0xD0111B20);
        g.drawString(mc.font, hint, x, 10, 0xF1FAFF);
    }

    private static void renderRailHighlights(Minecraft mc, GuiGraphics g, Vec3 eye, Matrix4f liveClip) {
        if (mc.level == null) return;
        var highlights = RoadClient.railHighlights();
        if (highlights.isEmpty()) return;
        net.minecraft.resources.ResourceLocation dim = RoadClient.railHighlightDim();
        if (dim != null && !dim.equals(mc.level.dimension().location())) return;
        long now = System.currentTimeMillis();
        Pen pen = new Pen(g, eye, liveClip);
        boolean drew = false;
        for (var entry : highlights.entrySet()) {
            long remain = entry.getValue() - now;
            if (remain <= 0) continue;
            float pulse = (float)(0.5 + 0.5 * Math.sin(now * 0.011));
            int color = pulse > .5f ? 0xFFFF3B30 : 0xFFFFB020;
            float width = 4.4f + pulse * 1.8f;
            pen.alertBox(entry.getKey(), color, width);
            pen.alertPillar(entry.getKey(), color, width * .8f);
            drew = true;
        }
        if (drew) g.flush();
        int labels = 0;
        java.util.List<int[]> placed = new java.util.ArrayList<>();
        for (var entry : highlights.entrySet()) {
            if (labels >= 16) break;
            long remain = entry.getValue() - now;
            if (remain <= 0) continue;
            BlockPos p = entry.getKey();
            float[] xy = pen.project(new Vec3(p.getX() + .5, p.getY() + 1.8, p.getZ() + .5));
            if (xy == null || xy[0] < -80 || xy[0] > g.guiWidth() + 80 || xy[1] < -40 || xy[1] > g.guiHeight() + 40) continue;
            String label = "MTR 轨道节点 · 高亮 " + Math.max(1, (int) Math.ceil(remain / 1000.0)) + "s";
            int lw = mc.font.width(label);
            int tx = (int) xy[0], ty = (int) xy[1];
            int lx = tx - lw / 2 - 5, rx = tx + lw / 2 + 5, y0 = ty - 11, y1 = ty + 4;
            // 相邻节点投影位置接近时纵向错开，避免文字重叠看不清。
            for (int guard = 0; guard < 8; guard++) {
                boolean hit = false;
                for (int[] b : placed) {
                    if (lx < b[2] && rx > b[0] && y0 < b[3] && y1 > b[1]) { hit = true; break; }
                }
                if (!hit) break;
                ty += 16; y0 = ty - 11; y1 = ty + 4;
            }
            placed.add(new int[]{lx, y0, rx, y1});
            g.fill(lx, y0, rx, y1, 0xC0120808);
            g.drawCenteredString(mc.font, label, tx, ty - 8, 0xFFFF6B5E);
            labels++;
        }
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
        final Vec3 eye;
        final Matrix4f clip;
        final float hw, hh;
        final Vector4f a = new Vector4f(), b = new Vector4f();
        Pen(GuiGraphics g, Vec3 eye, Matrix4f clip) {
            out = g.bufferSource().getBuffer(RenderType.gui());
            pose = g.pose().last().pose();
            this.eye = eye;
            this.clip = clip;
            hw = g.guiWidth() * .5f; hh = g.guiHeight() * .5f;
        }
        void beam(BlockPos p,int top,int tint,boolean active) {
            Vec3 base=Vec3.atBottomCenterOf(p).add(0,1,0);
            line(base,new Vec3(base.x,top,base.z),tint,active?4f:2f,true);
        }
        void arrow(Vec3 p, Vec3 d) { arrow(p, d, 4.2, 5.0f); }
        void arrow(Vec3 p, Vec3 d, double length, float width) {
            if (d.lengthSqr() < 1e-9) return;
            Vec3 dir = d.normalize();
            Vec3 tip = p.add(dir.scale(length));
            double head = length * .34;
            Vec3 base = tip.subtract(dir.scale(head));
            Vec3 side = new Vec3(-dir.z, 0, dir.x).normalize().scale(head * .48);
            // 用与路桩柱同样的外发光/白芯描边，远处和明亮背景上也能一眼看到。
            line(p, tip, GOLD, width, true);
            line(tip, base.add(side), GOLD, width, true);
            line(tip, base.subtract(side), GOLD, width, true);
        }
        float[] project(Vec3 p) {
            Vector4f v = new Vector4f((float)(p.x - eye.x), (float)(p.y - eye.y), (float)(p.z - eye.z), 1);
            clip.transform(v);
            if (v.w <= .001f) return null;
            return new float[]{hw * (1 + v.x / v.w), hh * (1 - v.y / v.w)};
        }
        void alertBox(BlockPos p, int color, float width) {
            Vec3[] c = new Vec3[8];
            for (int i = 0; i < 8; i++) c[i] = new Vec3(
                    p.getX() + ((i & 1) == 0 ? -.08 : 1.08),
                    p.getY() + ((i & 2) == 0 ? -.08 : 1.08),
                    p.getZ() + ((i & 4) == 0 ? -.08 : 1.08));
            for (int i = 0; i < 8; i++) for (int bit = 1; bit <= 4; bit <<= 1)
                if ((i & bit) != 0) line(c[i ^ bit], c[i], color, width, true);
        }
        void alertPillar(BlockPos p, int color, float width) {
            Vec3 a = new Vec3(p.getX() + .5, p.getY() + 1.12, p.getZ() + .5);
            Vec3 b = new Vec3(p.getX() + .5, p.getY() + 5.0, p.getZ() + .5);
            line(a, b, color, width, true);
            line(b.add(-.55, 0, 0), b.add(.55, 0, 0), color, width, true);
            line(b.add(0, 0, -.55), b.add(0, 0, .55), color, width, true);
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
            double offset = t == null ? 0 : c.deckOffset(t.width());
            int n = Math.max(8, Math.min(active ? 128 : 64, (int)Math.ceil(c.length() / (active ? 1.25 : 3))));
            int edge = active ? AQUA : 0xA27CB9C5;
            Vec3 l = c.frame(0, offset-half, 0).position(), r = c.frame(0, offset+half, 0).position(), m = c.point(0, 0);
            for (int i = 1; i <= n; i++) {
                double f = (double)i / n;
                Vec3 nl = c.frame(f, offset-half, 0).position(), nr = c.frame(f, offset+half, 0).position(), nm = c.point(f, 0);
                line(l, nl, edge, active ? 1.45f : .9f);
                line(r, nr, edge, active ? 1.45f : .9f);
                if (active && (i & 1) == 1) line(m, nm, GOLD, 1.25f);
                if (active && (i % 5 == 0 || i == n)) line(nl, nr, 0x9993D2D2, .8f);
                l = nl; r = nr; m = nm;
            }
        }
        void line(Vec3 p, Vec3 q, int color, float width) {line(p,q,color,width,false);}
        void line(Vec3 p, Vec3 q, int color, float width, boolean beam) {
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
            if (beam) {
                int rgb=color & 0xffffff;
                stroke(x,y,u,v,nx,ny,width*4,0x22000000 | rgb);
                stroke(x,y,u,v,nx,ny,width*2,0x55000000 | rgb);
                stroke(x,y,u,v,nx,ny,width,color);
                stroke(x,y,u,v,nx,ny,width*.36f,0xDEFFFFFF);
                return;
            }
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
