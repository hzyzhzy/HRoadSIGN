package com.hzy.lupai.client;

import com.hzy.lupai.Lupai;
import com.hzy.lupai.block.GantryBlockEntity;
import com.hzy.lupai.block.SignBlockEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = Lupai.MOD_ID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class SignLodRenderer {
    private static OctaLod lod;
    private static long lastDiagMs;

    private SignLodRenderer() {}

    @SubscribeEvent
    public static void onLogin(ClientPlayerNetworkEvent.LoggingIn event) {
        SignLodIndex.load();
        DecorLodIndex.load();
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        SignLodIndex.logout();
        DecorLodIndex.logout();
        DecorVbo.logout();
        CityLampRenderer.clearPosters();
        NearLodTracker.clear();
    }

    static boolean outside(BlockPos pos) {
        var eye = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        double x = pos.getX() + .5 - eye.x, z = pos.getZ() + .5 - eye.z;
        double from = SignRenderer.viewDistanceBlocks();
        return x*x + z*z > from*from;
    }

    @SubscribeEvent
    public static void onRenderStage(RenderLevelStageEvent event) {
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_LEVEL && !TrafficLightRenderer.shadowPassNow())
            CityLampRenderer.finishFrame();
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || TrafficLightRenderer.shadowPassNow()) return;
        SignLodIndex.tickAutoSave();
        DecorLodIndex.tickAutoSave();
        if (lod == null) lod = new OctaLod();
        NearLodTracker.nextFrame();
        double from = SignRenderer.viewDistanceBlocks();
        double to = Math.max(Math.max(from * 6, 512), SignRenderer.lodDistanceBlocks() * .95);
        var eye = event.getCamera().getPosition();
        var stack = event.getPoseStack();
        long now = System.currentTimeMillis();
        boolean diag = now - lastDiagMs >= 5000;
        int purged = 0;
        if (diag) {
            purged = SignLodIndex.purgeDead(mc.level) + DecorLodIndex.purgeDead(mc.level);
        }
        int drawn = 0;
        if (SignLodIndex.size() > 0) {
        try {
        for (var e : SignLodIndex.all()) {

            double dx = e.x()+.5-eye.x, dz = e.z()+.5-eye.z;
            double d2 = dx*dx + dz*dz;
            if (d2 > to*to || d2 < 1e-6) continue;
            // 只有近景渲染器最近真的画过才跳过 LOD；后退时近景先停、区块稍后才卸载，
            // 用“BE 还在”判断会空出一秒真空期。
            var ep = e.pos();
            NearLodTracker.Kind nearKind = switch (e.kind()) {
                case GANTRY -> NearLodTracker.Kind.GANTRY;
                case SCREEN -> NearLodTracker.Kind.SCREEN;
                case SIGNAL -> NearLodTracker.Kind.SIGNAL;
                default -> NearLodTracker.Kind.SIGN;
            };
            // 只看近景上一帧是否真的画过；BE 还在但渲染器被剔除或超距时也要让粗模接管。
            if (NearLodTracker.active(nearKind, ep)) continue;
            int span = switch (e.kind()) {
                case SIGNAL, GANTRY -> e.slots().length + 5;
                case SCREEN -> (e.flags() & 255) + 2;
                default -> 8;
            };
            if (!event.getFrustum().isVisible(new AABB(e.x()-span, e.y()-2, e.z()-span,
                    e.x()+span+1, e.y()+13, e.z()+span+1))) continue;
            stack.pushPose();
            try {
                lod.worldLight(LightTexture.pack(0, Math.max(8, mc.level.getRawBrightness(e.pos(), 0))));
                lod.begin(stack, eye, e);
                switch (e.kind()) {
                    case SIGNAL -> TrafficLightLodRenderer.draw(lod, e, mc.level.getGameTime());
                    case GANTRY, SCREEN -> gantry(e);
                    case SMALL -> small(e);
                    default -> sign(e);
                }
            } finally {
                stack.popPose();
            }
            if (++drawn >= 2000) break;
        }
        } finally {
            lod.finish();
        }
        }
        int decorDrawn = DecorLodRenderer.draw(mc, event.getFrustum(), stack, eye, from, to);
        if (diag) {
            lastDiagMs = now;
            Lupai.LOG.info("[lupai] LOD: 索引={} 本帧画={} 装饰索引={} 装饰画={} from={} to={} 清理幽灵={} 相机=({},{},{})",
                    SignLodIndex.size(), drawn, DecorLodIndex.size(), decorDrawn, (int) from, (int) to, purged, (int) eye.x, (int) eye.y, (int) eye.z);
        }
    }

    private static void small(SignLodIndex.Entry e) {
        var s = com.hzy.lupai.block.RegionalSignBlock.Style.fromCode(e.flags() >>> 12);
        if (s == null) {
            lod.post(0, -.5f, 2f, .10f);
            lod.part(OctaLod.RAIL, 0, 1.89f, 0, 1.77f, .5f, .1f, (e.facing() & 1)==0 ? 0x2164b0 : 0x168865);
            return;
        }
        if (s.code == 2) {
            lod.post(-.66f, 0, s.y, .075f); lod.post(.66f, 0, s.y, .075f);
        } else lod.post(0, 0, s.code == 1 ? 2.66f : s.y, .10f);
        lod.part(OctaLod.RAIL, s.x, s.y, 0, s.width, s.height, .05f, s.rgb);
    }

    private static void sign(SignLodIndex.Entry e) {
        boolean dual = e.kind() == SignLodIndex.Kind.POSTER2;
        lod.post(0, -1.5f, 10.54f, .92f);
        for (int i = 0; i < (dual ? 2 : 1); i++) {
            int ratio = e.kind() == SignLodIndex.Kind.BIG ? 0 : e.flags() >> (2*i) & 3;
            float w = (float) SignBlockEntity.ratioWH(ratio) * 4;
            float x = i == 1 ? 1.25f + w/2 : -(dual ? 1.25f : .75f) - w/2;
            lod.rail(0, x, 8.5f, .32f);
            lod.part(OctaLod.PANEL, x, 8.5f, .16f, w, 4, .08f, BG_RGB[0]);
            int badge = e.flags() >> (4+2*i);
            if (e.kind() != SignLodIndex.Kind.BIG && (badge & 1) != 0) badge(x, w, 4, badge >> 1 & 1, .20f);
        }
    }

    private static void badge(float x, float w, float h, int corner, float frontZ) {
        float bw = Math.max(w, 1.5f*h)*.378f;
        lod.part(OctaLod.BADGE, x + (corner == 1 ? -1 : 1)*(w-bw)/2, 8.5f+h/2+bw/4, frontZ-.036f, bw, bw/2, .08f);
    }

    /** 牌面背景色（蓝/绿/黄/橙/白/棕），对应 GantrySignEditorScreen.BG */
    private static final int[] BG_RGB = {0x1B4EA9, 0x007A33, 0xFFC20E, 0xF36F21, 0xFFFFFF, 0xA36927};

    private static int slotBg(SignLodIndex.Entry e, int i) {
        if (e.bgs() == null || i < 0 || i >= e.bgs().length) return 0;
        return Math.floorMod(e.bgs()[i] & 255, BG_RGB.length);
    }

    private static void gantry(SignLodIndex.Entry e) {
        boolean screen = e.kind() == SignLodIndex.Kind.SCREEN;
        int len = screen ? e.flags() & 255 : e.slots().length;
        float span = len + .9f;
        lod.post(0, -.1f, 8.76f, .68f);
        lod.post(-span, -.1f, 8.76f, .68f);
        lod.rail(-span, 0, 8.5f, .28f);
        lod.rail(-span, 0, 7.15f, .24f);
        int n = Math.max(1, Math.round(span / 3.2f));
        for (int i = 0; i < n; i++) lod.part(OctaLod.TRUSS, -span*(i+.5f)/n, 7.825f, 0, span/n, 1.35f, 0);
        if (screen) {
            float w = .65f * len;
            lod.part(OctaLod.SCREEN, -span/2, 9.575f, .277f, w*5.07f/4.95f, 1.57f, .094f);
            if ((e.flags() & 1024) == 0) return;
            int color = switch (e.flags() >> 8 & 3) { case 1 -> 0xffdc28; case 2 -> 0x3cff64; default -> 0xff3c30; };
            lod.emit(OctaLod.SCREEN, -span/2, 9.575f, .334f, w, 1.45f, color);
            return;
        }
        for (int i = 0; i < len; i++) {
            int value = e.slots()[i], kind = value & 3;
            if (kind == GantryBlockEntity.KIND_EMPTY) continue;
            float x = -(1 + (i+.5f)*(len-.3f)/len);
            if (kind == GantryBlockEntity.KIND_CAPTURE) {
                lod.part(OctaLod.CAMERA, x, 7.15f, .185f, GantryRenderer.CAPTURE_W, GantryRenderer.CAPTURE_H, .03f);
            } else {
                int size = Math.min(value >> 2 & 7, GantryRenderer.PLATE_W.length - 1);
                float w = GantryRenderer.PLATE_W[size], h = GantryRenderer.PLATE_H[size];
                lod.part(OctaLod.PANEL, x, 8.5f, .237f, w, h, .08f, BG_RGB[slotBg(e, i)]);
                if (kind == GantryBlockEntity.KIND_POSTER_EXIT) badge(x, w, h, value >> 5 & 1, .20f + GantryRenderer.POSTER_Z_SHIFT);
            }
        }
    }
}
