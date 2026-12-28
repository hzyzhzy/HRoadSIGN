package com.hzy.lupai.client;

import com.hzy.lupai.Lupai;
import com.hzy.lupai.block.TrafficLightBlockEntity;
import com.hzy.lupai.render.ObjModel;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.core.BlockPos;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;

import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;

/**
  * 交通信号杆渲染器。
  * <p>
  * 主杆直接用大路牌的模型：pole.obj 是从 big.obj 里裁出来的 ——
  * 底座 + 柱身 + 中间那根横档的转接头，牌面和上下两根横档都删掉了，柱子顶在 8.9。
  * 所以主杆的形状、UV、贴图（metal.png）和路牌完全一致。
  * <p>
  * 横杆从转接头末端（X = -0.75）接着往外伸，半径从 0.30 线性收到 0.20。
  * 挂件（红绿灯）竖直挂在横杆上：背面贴着横杆表面，贴的深度按该格处的实际半径算，
  * 不会陷进去也不会浮空。
 */
public class TrafficLightRenderer implements BlockEntityRenderer<TrafficLightBlockEntity> {

    /** 圆柱分段数。16 段在半影下能看出棱，提到 32 段 */
    /** 圆环/圆柱的分段数（八角柱）：扣件是小环、横杆是细圆柱，8 段视觉上够用 */
    private static final int SIDES = 8;

    /** 白边宽度 / 厚度 */
    private static final float FRAME_BW = 0.055f;
    private static final float FRAME_T = 0.020f;

    private static ObjModel poleModel;
    /** 立杆的细分副本（仅 shadow pass 用：长竖杆只有两端顶点时影子会被逐顶点畸变拉弯） */
    private static ObjModel poleModelSub;
    private static ObjModel bodyModel;
    /** 烘焙好的横式灯箱模型（主体已转 90°、遮光帽檐保持朝下）—— 横灯时直接用它，不再做 Z 轴旋转 */
    private static ObjModel bodyModelH;
    private static final Map<String, ObjModel> LAMPS = new HashMap<>();
    private static boolean modelsTried;
    private static ResourceLocation whiteTex;
    private static ResourceLocation lampTex;

    /** 灯箱的黑色金属贴图 */
    private static final ResourceLocation DARK_TEX =
            new ResourceLocation(Lupai.MOD_ID, "textures/sign/traffic_dark.png");
    /** 灯的 LED 点阵贴图（同目录还有 _s 发光 / _n 法线，供光影的 LabPBR 用） */
    private static final ResourceLocation DOTS_TEX =
            new ResourceLocation(Lupai.MOD_ID, "textures/sign/light_dots.png");
    /**
      * 灯面贴图：做旧白 + LabPBR 自发光。
      * <p>
      * albedo 是带噪点和污渍的白（做旧感），同目录 light_lamp_s.png 的 A 通道给满，
      * 光影（Oculus/Iris 走 LabPBR）会把整个灯面当自发光处理 —— 这才是亮度够的根因；
      * 光靠 uv2 给 FULL_BRIGHT 不够，那只是「被照亮」，不会被当成光源。
      * 必须是静态文件才能配 _s：动态贴图（DynamicTexture）没有同名 _s 可查。
     */
    private static final ResourceLocation LAMP_TEX =
            new ResourceLocation(Lupai.MOD_ID, "textures/sign/light_lamp.png");
    /**
      * 箭头灯面专用：纯白无噪点 + 同样带 _s 自发光。
      * <p>
      * 箭头比圆灯小得多，做旧贴图的随机暗点会让箭头边缘发毛、辨识度明显变低，
      * 所以箭头灯（左转 / 直行 / 右转）用这张干净的纯白；圆形灯（full）继续用 {@link #LAMP_TEX}。
     */
    /** 四种灯面拼成的一张图集（左上圆灯 / 右上左转 / 左下右转 / 右下直行）—— 共用一个 RenderType */
    private static final ResourceLocation FACE_ATLAS =
            new ResourceLocation(Lupai.MOD_ID, "textures/sign/light_face_atlas.png");

    private static final ResourceLocation ARROW_TEX =
            new ResourceLocation(Lupai.MOD_ID, "textures/sign/light_arrow.png");
    /** 右转箭头（左转的水平镜像） */
    private static final ResourceLocation ARROW_TEX_R =
            new ResourceLocation(Lupai.MOD_ID, "textures/sign/light_arrow_r.png");
    /** 直行箭头（左转旋转 90°） */
    private static final ResourceLocation ARROW_TEX_D =
            new ResourceLocation(Lupai.MOD_ID, "textures/sign/light_arrow_d.png");
    /**
      * 灯罩内壁的漆面（深灰 + 细颗粒）。
      * <p>
      * 同目录带 _s（LabPBR：R=168 弱光滑 → 有层薄薄的高光，G=0 电介质、
      * B=0、A=0 不自发光）和 _n（平法线）。
      * 光影下这圈内壁会把灯面的亮度映出来 —— 就是「灯罩里被灯照亮的那一圈」。
     */
    private static final ResourceLocation LAMP_INNER_TEX =
            new ResourceLocation(Lupai.MOD_ID, "textures/sign/light_inner.png");
    /**
      * 灭灯时那块反光片：PBR + 半透明。
      * 同目录带 _s（LabPBR：G=26 很光滑 → 强反射，B=0 非金属，A=0 不自发光）
      * 和 _n（平法线），光影会把这块渲染成光滑的暗玻璃而不是一片死黑。
     */
    private static final ResourceLocation OFF_LAMP_TEX =
            new ResourceLocation(Lupai.MOD_ID, "textures/sign/light_off.png");
    /**
      * 白框的圆角边框贴图（36×104，alpha 之外透明）。
      * <p>
      * 圆角靠这张图的 alpha 实现：cutout 会把透明像素丢掉，所以几何还是直角矩形、
      * 视觉上是圆角，零额外顶点。正面因此从「4 条边的四边形」合成 1 个面片。
     */
    private static final ResourceLocation FRAME_ROUND_TEX =
            new ResourceLocation(Lupai.MOD_ID, "textures/sign/frame_round.png");
    /** 横杆上可选的标志牌贴图（「违法抓拍」，196×246 竖版） */
    private static final ResourceLocation PLATE_TEX =
            new ResourceLocation(Lupai.MOD_ID, "textures/sign/violation_capture.png");
    /**
      * 牌子侧/背面用的金属贴图 —— 和大路牌同一张。
      * <p>
      * 关键在于 textures/sign/ 下有配套的 metal_n.png（法线）和
      * metal_s.png（LabPBR），MC 会自动按同名加载，所以和路牌一样有法线细节和金属反射。
     */
    private static final ResourceLocation PLATE_METAL_TEX =
            new ResourceLocation(Lupai.MOD_ID, "textures/sign/metal.png");
    // 涂层 F0 保持在电介质区间，避免仰视横杆时背光面失去漫反射。
    private static final ResourceLocation AGED_TEX =
            new ResourceLocation(Lupai.MOD_ID, "textures/sign/lamp_aged.png");

    public TrafficLightRenderer(BlockEntityRendererProvider.Context ctx) {
    }

    private static void ensureModels() {
        if (modelsTried) return;
        modelsTried = true;
        poleModel = loadTraffic("/assets/lupai/models/traffic/pole.obj");
        bodyModel = loadTraffic(System.getProperty("lupai.bodyObj", "/assets/lupai/models/traffic/light_body.obj"));
        // 横灯专用的烘焙模型：主体已绕灯箱中心转 90°、三个遮光帽檐位置跟转但朝向不变
        bodyModelH = loadTraffic("/assets/lupai/models/traffic/light_body_horizontal.obj");
        for (String type : new String[]{"left", "straight", "right", "full"}) {
            for (String c : new String[]{"r", "y", "g"}) {
                ObjModel m = loadTraffic("/assets/lupai/models/traffic/lamp_" + type + "_" + c + ".obj");
                if (m != null) LAMPS.put(type + "_" + c, m);
            }
        }
        Lupai.LOG.info("[lupai] 红绿灯模型载入: 主杆={} 灯箱={} 灯面={}/12",
                poleModel != null, bodyModel != null, LAMPS.size());
    }

    private static ObjModel loadTraffic(String path) {
        try (InputStream in = TrafficLightRenderer.class.getResourceAsStream(path)) {
            if (in == null) {
                Lupai.LOG.error("[lupai] 交通灯 OBJ 不存在: {}", path);
                return null;
            }
            return ObjModel.load(in);
        } catch (Exception e) {
            Lupai.LOG.error("[lupai] 交通灯 OBJ 载入失败: {}", path, e);
            return null;
        }
    }

    /**
      * 灯面专用的纯白贴图（16×16 无噪点）。
      * <p>
      * 不能直接用 {@link #whiteTex()} —— 那张是白框的做旧版，带噪点和暗斑，
      * 铺到灯面上会被放大成一片噪点，看着像脏了。
     */
    private static ResourceLocation lampTex() {
        if (lampTex != null) return lampTex;
        NativeImage ni = new NativeImage(NativeImage.Format.RGBA, 16, 16, false);
        for (int y = 0; y < 16; y++) {
            for (int x = 0; x < 16; x++) {
                ni.setPixelRGBA(x, y, 0xFFFFFFFF);
            }
        }
        lampTex = new ResourceLocation(Lupai.MOD_ID, "dynamic/traffic_lamp");
        Minecraft.getInstance().getTextureManager().register(lampTex, new DynamicTexture(ni));
        return lampTex;
    }

    /** 白框的动态贴图（含做旧痕迹） */
    private static ResourceLocation whiteTex() {
        if (whiteTex != null) return whiteTex;
        final int S = 32;
        NativeImage ni = new NativeImage(NativeImage.Format.RGBA, S, S, false);
        java.util.Random rnd = new java.util.Random(20241202L);
        for (int y = 0; y < S; y++) {
            for (int x = 0; x < S; x++) {
                int v = 238 + rnd.nextInt(18);          // 基础白 238~255
                if (rnd.nextInt(100) < 14) v -= 16 + rnd.nextInt(24);   // 细噪点
                if (rnd.nextInt(100) < 5) v -= 34 + rnd.nextInt(30);    // 零星暗斑
                if (rnd.nextInt(100) < 2) v -= 52;                      // 更重的一点污渍
                v = Math.max(146, Math.min(255, v));
                ni.setPixelRGBA(x, y, 0xFF000000 | (v << 16) | (v << 8) | v);
            }
        }
        whiteTex = new ResourceLocation(Lupai.MOD_ID, "dynamic/traffic_white");
        Minecraft.getInstance().getTextureManager().register(whiteTex, new DynamicTexture(ni));
        return whiteTex;
    }

    @Override
    public void render(TrafficLightBlockEntity be, float partialTick, PoseStack pose,
                       MultiBufferSource buf, int light, int overlay) {
        TrafficLightLodRenderer.remember(be);
        if (SignLodRenderer.outside(be.getBlockPos())) return;
        NearLodTracker.mark(NearLodTracker.Kind.SIGNAL, be.getBlockPos());
        ensureModels();

        int facing = be.getFacing();
        int len = be.getArmLength();

        long benchT0 = com.hzy.lupai.debug.BenchHarness.ENABLED ? System.nanoTime() : 0L;
        pose.pushPose();
        // 与路牌模型同一套对齐：先挪到方块中心，再按朝向转
        pose.translate(0.5, 0.0, 0.5);
        pose.mulPose(Axis.YP.rotationDegrees(180f - facing * 90f));

        PoseStack.Pose p = pose.last();

        // 光影的 shadow pass 只留杆子的影子。
        // 灯箱外壳在 shadow 里本来就没画（VBO 那条路在 shadow pass 被吞掉），
        // 所以竖杆/扣件/白框/灯面这些细节件在 shadow map 里画了也没有本体 ——
        // 实测 shadow pass 每秒要多跑一遍 slot 段（65~120 ms/秒 里的近一半），跳过是纯赚。
        if (inShadowPass()) {
            ObjModel sub = poleModel;
            if (sub != null && poleModelSub == null) poleModelSub = sub.subdivided(0.6f);
            if (sub != null) sub = poleModelSub;
            ObjModel bakedPole = sub;
            float sx0s = JOINT_RIGHT_X;
            float sx1s = -len + TrafficLightBlockEntity.ARM_ROOT_X;
            if (StaticObjMesh.drawParts(new PoleShadowKey(bakedPole, len, light), pose, target -> {
                PoseStack unit = new PoseStack();
                if (bakedPole != null) bakedPole.render(unit, target, 1.0f, light, m -> AGED_TEX);
                VertexConsumer shadow = target.getBuffer(cutout(AGED_TEX));
                capYn(unit.last(), shadow, 8.90f, 0.22f, 1f, 8, light);
                coneX(unit.last(), shadow, sx0s, sx1s, TrafficLightBlockEntity.ARM_Y,
                        TrafficLightBlockEntity.ARM_RADIUS_ROOT, TrafficLightBlockEntity.ARM_RADIUS_TIP, light);
                capXn(unit.last(), shadow, sx0s, TrafficLightBlockEntity.ARM_Y,
                        TrafficLightBlockEntity.ARM_RADIUS_ROOT, 1f, 8, light);
                capXn(unit.last(), shadow, sx1s, TrafficLightBlockEntity.ARM_Y,
                        TrafficLightBlockEntity.ARM_RADIUS_TIP, -1f, 8, light);
            })) {
                pose.popPose();
                if (benchT0 != 0L) {
                    com.hzy.lupai.debug.BenchStats.renderNs += System.nanoTime() - benchT0;
                    com.hzy.lupai.debug.BenchStats.renderCalls++;
                }
                return;
            }
            if (poleModel != null) {
                if (poleModelSub == null) poleModelSub = poleModel.subdivided(0.6f);
                poleModelSub.render(pose, buf, 1.0f, light, m -> AGED_TEX);
            }
            VertexConsumer vcShadow = buf.getBuffer(cutout(AGED_TEX));
            capYn(p, vcShadow, 8.90f, 0.22f, 1f, 8, light);
            float sx0 = JOINT_RIGHT_X;                                  // +0.58
            float sx1 = -len + TrafficLightBlockEntity.ARM_ROOT_X;      // -(len+1.31)
            coneX(p, vcShadow, sx0, sx1, TrafficLightBlockEntity.ARM_Y,
                    TrafficLightBlockEntity.ARM_RADIUS_ROOT,
                    TrafficLightBlockEntity.ARM_RADIUS_TIP, light);
            capXn(p, vcShadow, sx0, TrafficLightBlockEntity.ARM_Y,
                    TrafficLightBlockEntity.ARM_RADIUS_ROOT, 1f, 8, light);
            capXn(p, vcShadow, sx1, TrafficLightBlockEntity.ARM_Y,
                    TrafficLightBlockEntity.ARM_RADIUS_TIP, -1f, 8, light);
            pose.popPose();
            if (benchT0 != 0L) {
                com.hzy.lupai.debug.BenchStats.renderNs += System.nanoTime() - benchT0;
                com.hzy.lupai.debug.BenchStats.renderCalls++;
            }
            return;
        }
        if (POOL_ENABLED) {
            // 静态件（主杆/横杆/竖杆/扣件/白框/灯罩内壁/灰盘/灯箱模型）
            // 只登记本杆，顶点在世界空间池里，帧末 AFTER_BLOCK_ENTITIES 统一 draw。
            registerPool(be, light);
            // 每帧会变的只有：点阵灯面（颜色）+ 标志牌/路名牌（运行时贴图）
            for (int i = 0; i < len; i++) {
                int kind = be.getSlot(i);
                if (kind == TrafficLightBlockEntity.SLOT_EMPTY) continue;
                long _tSlot = benchAA ? System.nanoTime() : 0L;
                drawSlot(pose, buf, null, be, i, len, kind, light, true);
                if (_tSlot != 0L) com.hzy.lupai.debug.BenchStats.rectNs += System.nanoTime() - _tSlot;
            }
        } else {
            // 回退路径：完全逐顶点（含灯箱模型）。只在 pool 出问题时用，
            // 性能大约回到「灯箱 VBO 之前」的水平。
            float x0 = JOINT_RIGHT_X;
            float x1 = -len + TrafficLightBlockEntity.ARM_ROOT_X;
            if (!StaticObjMesh.drawParts(new PoleMainKey(poleModel, len, light), pose,
                    target -> drawPoleStatic(new PoseStack(), target, x0, x1, light))) {
                if (poleModel != null) {
                    // 不能用 renderCulled（按法线剔除）：这套 OBJ 绕序不统一，
                    // 主杆上可见的面也会被当成背面剔掉，杆子直接破洞。
                    poleModel.render(pose, buf, 1.0f, light, m -> AGED_TEX);
                }
                VertexConsumer vcPole = buf.getBuffer(cutout(AGED_TEX));
                capYn(p, vcPole, 8.90f, 0.22f, 1f, 8, light);
                VertexConsumer vc = buf.getBuffer(cutout(AGED_TEX));
                coneX(p, vc, x0, x1, TrafficLightBlockEntity.ARM_Y,
                        TrafficLightBlockEntity.ARM_RADIUS_ROOT,
                        TrafficLightBlockEntity.ARM_RADIUS_TIP, light);
                capXn(p, vc, x0, TrafficLightBlockEntity.ARM_Y,
                        TrafficLightBlockEntity.ARM_RADIUS_ROOT, 1f, 8, light);
                capXn(p, vc, x1, TrafficLightBlockEntity.ARM_Y,
                        TrafficLightBlockEntity.ARM_RADIUS_TIP, -1f, 8, light);
            }
            java.util.function.Function<ResourceLocation, VertexConsumer> vcOf =
                    tex -> buf.getBuffer(cutout(tex));
            for (int i = 0; i < len; i++) {
                int kind = be.getSlot(i);
                if (kind == TrafficLightBlockEntity.SLOT_EMPTY) continue;
                long _tSlot = benchAA ? System.nanoTime() : 0L;
                drawSlot(pose, buf, vcOf, be, i, len, kind, light, false);
                drawSlot(pose, buf, null, be, i, len, kind, light, true);
                if (_tSlot != 0L) com.hzy.lupai.debug.BenchStats.rectNs += System.nanoTime() - _tSlot;
            }
        }

        pose.popPose();
        if (benchT0 != 0L) {
            com.hzy.lupai.debug.BenchStats.renderNs += System.nanoTime() - benchT0;
            com.hzy.lupai.debug.BenchStats.renderCalls++;
        }
    }

    @Override
    public boolean shouldRenderOffScreen(TrafficLightBlockEntity be) {
        // 必须是 false。返回 true 会让视锥外的方块实体也提交渲染，
        // 配合下面的 getViewDistance 会把远处的灯箱全部画进缓冲 —— 这是掉帧的主要原因之一。
        return false;
    }

    @Override
    public int getViewDistance() {
        // 和路牌用同一个口径：max(512, 视距×2)。
        // 原来写死 96，结果同一个路口里"杆先没了、牌子还在"，看起来就像杆被砍掉了。
        // 面数开销由 lodDetailed() 兜着：超过 LOD 距离的槽位会退化成一个盒子，不是全模型。
        return (int) Math.max(512.0, SignRenderer.viewDistanceBlocks() * 2.0);
    }

    // 挂载件

    /** 接头段在 +X 侧的端面（big.obj Y=8.5 处横档接头的外缘） */
    private static final float JOINT_RIGHT_X = 0.58f;

    /** 横杆在第 i 格处的半径（线性过渡，和渲染用的是同一个公式） */
    static float armRadiusAt(int i, int len) {
        float total = Math.max(1e-4f, JOINT_RIGHT_X - TrafficLightBlockEntity.ARM_ROOT_X + len);
        float t = (JOINT_RIGHT_X + TrafficLightBlockEntity.SLOT_X_BASE + i) / total;
        t = Math.max(0.0f, Math.min(1.0f, t));
        return TrafficLightBlockEntity.ARM_RADIUS_ROOT
                + (TrafficLightBlockEntity.ARM_RADIUS_TIP - TrafficLightBlockEntity.ARM_RADIUS_ROOT) * t;
    }

    /**
      * 是否用高细节模型。
      * <p>
      * 阈值必须跟玩家视距走，不能写死一个 48 之类的小值 ——
      * 那样会在视距还很远的时候就换成粗盒子，玩家正对着路口就能看出切换。
      * 视距以内一律用真实模型，超出视距由 {@link TrafficLightLodRenderer} 接管，
      * 再远才交给 voxy 的 LOD 地形。
     */
    private static boolean lodDetailed(TrafficLightBlockEntity be) {
        var mc = Minecraft.getInstance();
        if (mc.player == null) return true;
        BlockPos p = be.getBlockPos();
        double dx = mc.player.getX() - (p.getX() + 0.5);
        double dy = mc.player.getY() - (p.getY() + TrafficLightBlockEntity.ARM_Y);
        double dz = mc.player.getZ() - (p.getZ() + 0.5);
        double vd = SignRenderer.viewDistanceBlocks();
        return dx * dx + dy * dy + dz * dz < vd * vd;
    }

    private static void drawSlot(PoseStack pose, MultiBufferSource buf,
                                 java.util.function.Function<ResourceLocation, VertexConsumer> vcOf,
                                 TrafficLightBlockEntity be, int i, int len, int kind, int light,
                                 boolean liveOnly) {
        if (bodyModel == null) return;
        // 标志牌走自己那条：它不是灯箱，没有 lamp_* 模型，固定方式复用下面的竖杆+扣件
        // （牌面贴图是运行时生成/可编辑的，不进静态池，所以只在 liveOnly 里画）
        if (kind == TrafficLightBlockEntity.SLOT_SIGN) {
            if (liveOnly) drawSignPlate(pose, buf, be, i, len, light);
            return;
        }
        // 路名牌（宽 2.7 / 高 1 格）：同一条挂法，内容是一张动态生成的牌面贴图
        if (kind == TrafficLightBlockEntity.SLOT_ROADNAME) {
            if (liveOnly) drawRoadNamePlate(pose, buf, be, i, len, light);
            return;
        }
        // 标志牌（圆 / 正三角 / 倒三角 / 八角）：挂在灯杆槽位上，背部竖杆 + 扣件连接横杆
        if (kind == TrafficLightBlockEntity.SLOT_ROUND) {
            if (liveOnly) drawRoundSign(pose, buf, be, i, len, light);
            return;
        }
        String type = lampType(kind);
        if (type == null) return;   // 交通标志等型号还没接

        // 每帧会变的部分：点阵灯面的颜色（红/黄/绿）与图集子区。
        // 一个灯箱只有 4 个顶点，留在逐顶点路径里最省事；
        // 其余静态件全部进世界空间池，整场景每帧只 draw 几次。
        if (liveOnly) {
            String liveColor = be.activeColorFor(kind);
            final float lu0, lv0, lu1, lv1;
            switch (type) {
                case "full"     -> { lu0 = 0f;   lv0 = 0f;   lu1 = 0.5f; lv1 = 0.5f; }
                case "straight" -> { lu0 = 0.5f; lv0 = 0.5f; lu1 = 1f;   lv1 = 1f;   }
                case "right"    -> { lu0 = 0f;   lv0 = 0.5f; lu1 = 0.5f; lv1 = 1f;   }
                default         -> { lu0 = 0.5f; lv0 = 0f;   lu1 = 1f;   lv1 = 0.5f; }
            }
            ObjModel liveRef = LAMPS.get("full_" + liveColor);
            if (liveRef != null) {
                float[] lfb = liveRef.bounds();
                float lcx = (lfb[0] + lfb[3]) * 0.5f;
                float lcy = (lfb[1] + lfb[4]) * 0.5f;
                float lrx = (lfb[3] - lfb[0]) * 0.5f;
                float lry = (lfb[4] - lfb[1]) * 0.5f;
                boolean lHoriz = be.isHorizontal();
                float lScale = lHoriz ? TrafficLightBlockEntity.LAMP_SCALE * 0.9f
                        : TrafficLightBlockEntity.LAMP_SCALE;
                float lBackHalf = (TrafficLightBlockEntity.LAMP_MODEL_Z_CENTER - (-0.110f)) * lScale;
                pose.pushPose();
                pose.translate(-(TrafficLightBlockEntity.SLOT_X_BASE + i),
                        TrafficLightBlockEntity.ARM_Y,
                        armRadiusAt(i, len) + 0.0125f * 2f + lBackHalf);
                pose.scale(lScale, lScale, lScale);
                // 横式灯箱：绕灯箱中心转 90°（必须在 translate(-中心) 之前）
                if (lHoriz) {
                    pose.mulPose(Axis.ZP.rotationDegrees(90f));
                }
                pose.translate(-LAMP_CX, -LAMP_CY, -LAMP_CZ);
                // 灯面（灰反光面 + 点阵灯珠）：留在每帧路径上（颜色随相位变，不能烘进静态池）。
                // 坐标与静态分支的灯罩完全同一套：横灯时 pushSlotPose 摆位置、几何转回竖直。
                float lpx = lHoriz ? 0f : lcx;
                float lpy = lHoriz ? 0f : lcy;
                if (lHoriz) {
                    pushSlotPose(pose, true, lcx, lcy);
                }
                discZ(pose.last(), buf.getBuffer(cutoutFace(OFF_LAMP_TEX)),
                        lfb[5] - 0.020f, lpx, lpy, lrx, lry, 12, LightTexture.FULL_BRIGHT,
                        0.78f, 0.78f, 0.78f);
                faceZ(pose.last(), buf.getBuffer(cutoutFace(FACE_ATLAS)), lfb[5] + 0.003f,
                        lpx - lrx, lpy - lry, lpx + lrx, lpy + lry,
                        lu0, lv0, lu1, lv1, lampColor(liveColor), LightTexture.FULL_BRIGHT);
                if (lHoriz) {
                    pose.popPose();
                }
                pose.popPose();
            }
            return;
        }

        float cx = -(TrafficLightBlockEntity.SLOT_X_BASE + i);
        boolean horiz = be.isHorizontal();
        // 竖灯保持 2.3 倍；只有横灯缩到 0.8（横过来宽度翻倍，不缩会和相邻挂载位叠）
        float scale = horiz ? TrafficLightBlockEntity.LAMP_SCALE * 0.9f
                : TrafficLightBlockEntity.LAMP_SCALE;
        float centerY = TrafficLightBlockEntity.ARM_Y;

        // 横放后灯箱在 Y 上的尺寸变成原来的 X 尺寸，竖杆高度要跟着改
        float[] bbBody = bodyModel.bounds();
        float lampH = horiz ? (bbBody[3] - bbBody[0]) : TrafficLightBlockEntity.LAMP_HEIGHT;
        float scaledH = lampH * scale;

        float radius = armRadiusAt(i, len);
        float backHalf = (TrafficLightBlockEntity.LAMP_MODEL_Z_CENTER - (-0.110f)) * scale;

        VertexConsumer vcM = vcOf.apply(AGED_TEX);
        VertexConsumer vcInner = vcOf.apply(LAMP_INNER_TEX);

        // 灯箱背后那根固定杆
        // 竖灯：薄竖长方杆（宽 0.10、厚 0.025），高度就是灯箱高度；
        // 横灯：同一根杆转成横杆，长度铺满灯箱宽度、粗细不变
        // （几何要跟着灯箱朝向走，不能留一根竖杆戳在横灯后面）
        final float barHalfW = 0.050f;    // 细杆半宽（竖灯的 X 半宽 / 横灯的 Y 半高）
        final float barHalfT = 0.0125f;   // Z 半厚（薄）
        // 灯箱、固定杆挂在横杆的 +Z 侧（模型正面朝 +Z）
        float barZ = radius + barHalfT;
        // 横放后灯箱在 X 上的尺寸 = 原模型的 Y 尺寸（LAMP_HEIGHT）× 缩放
        float barHalfX = horiz ? TrafficLightBlockEntity.LAMP_HEIGHT * scale * 0.5f : barHalfW;
        float barY0 = horiz ? centerY - barHalfW : centerY - scaledH * 0.5f;
        float barY1 = horiz ? centerY + barHalfW : centerY + scaledH * 0.5f;
        pose.pushPose();
        pose.translate(cx, 0f, barZ);
        boxLit(pose.last(), vcM,
                -barHalfX, barY0, -barHalfT,
                barHalfX, barY1, barHalfT,
                0f, 0f, 1f, light);
        pose.popPose();

        // 圆形扣件：套在横杆上的短环。
        // 侧面用 coneX，两端必须补环形端盖 —— 只画侧面就是一张没厚度的纸片。
        float collarR = radius * 1.35f;
        final float collarHalf = 0.085f;
        pose.pushPose();
        pose.translate(cx, centerY, 0f);
        coneX(pose.last(), vcM, -collarHalf, collarHalf, 0f, collarR, collarR, light);
        ringX(pose.last(), vcM, -collarHalf, 0f, radius, collarR, -1f, light);
        ringX(pose.last(), vcM, collarHalf, 0f, radius, collarR, 1f, light);
        pose.popPose();

        // 灯箱：贴在竖杆外侧（+Z，模型正面朝这一侧）
        float zCenterWorld = radius + barHalfT * 2f + backHalf;

        // 灯箱外壳 = DARK_TEX（traffic_dark.png，32×32 纯色近黑 (18,19,21)，没有白边），
        // 用 normalizeUV=true 让这张纯色图铺满整个模型；白边框不在这张贴图里，
        // 是下面 frameZ() 用 frame_round.png（78% 透明 + 20.6% 纯白，靠 cutout 抠出圆角框）
        // 单独画的一圈实体框 —— 见 :561 那段。
        // 历史（别再走回去）：以前是「同一个模型放大 1.012 铺一遍纯白、再盖正常尺寸的黑灯箱」，
        // 那个做法根本出不来白边：白模在外侧、深度更近，直接把黑模全遮住，整个灯箱变成纯白。
        // 同心双模型做不出描边，描边只能靠贴图或独立几何。
        // 横灯外壳：用烘焙模型 + 独立 pose（在灯箱块之前画，避免叠加灯箱块的 rotateZ）
        boolean bodyDrawnOutside = horiz && bodyModelH != null && lodDetailed(be);
        if (bodyDrawnOutside) {
            pose.pushPose();
            pose.translate(cx, centerY, zCenterWorld);
            pose.scale(scale, scale, scale);
            // 这里不加 rotateZ：模型自身已经是横式姿态（主体转了 90°、帽檐保持朝下）
            pose.translate(-LAMP_CX, -LAMP_CY, -LAMP_CZ);
            bodyModelH.renderTinted(pose, buf, 1.0f,
                    TrafficLightRenderer::bodyColor, m -> light, DARK_TEX, true);
            pose.popPose();
        }

        pose.pushPose();
        pose.translate(cx, centerY, zCenterWorld);
        pose.scale(scale, scale, scale);
        // 横式灯箱：绕灯箱中心转 90°（PoseStack 右乘，必须在 translate(-中心) 之前）
        if (horiz) {
            pose.mulPose(Axis.ZP.rotationDegrees(90f));
        }
        pose.translate(-LAMP_CX, -LAMP_CY, -LAMP_CZ);
        float[] bb = bbBody;          // minX,minY,minZ,maxX,maxY,maxZ

        // 灯箱外壳
        // 横灯时外壳已经在上面的独立 pose 里用烘焙模型画过了（bodyDrawnOutside），
        // 这个块只负责白框 / 灯位。
        if (bodyDrawnOutside) {
            // 跳过外壳
        } else if (lodDetailed(be)) {
            // 同上：灯箱也用不剔除的版本，否则正面黑板会整块消失
            long _tBody = benchAA ? System.nanoTime() : 0L;
            if (POOL_ENABLED) {
                // 顶点直接乘上世界变换烘进静态池：整场景每帧一次 draw，
                // 不再「每灯箱一次 drawWithShader」（36 次/帧 → 1 次）
                bodyModel.feedWorld(vcOf.apply(DARK_TEX), pose.last().pose(), VBO_LIGHT,
                        true, 1f, 1f, 1f, 1f);
            } else {
                ensureBodyBuffer();
                if (!queueBodyMatrix(pose)) {
                    bodyModel.renderTinted(pose, buf, 1.0f,
                            TrafficLightRenderer::bodyColor, m -> light, DARK_TEX, true);
                }
            }
            if (_tBody != 0L) com.hzy.lupai.debug.BenchStats.bodyNs += System.nanoTime() - _tBody;
        } else {
            // 远处（LOD_DIST 之外）才退化成 1 个盒子；那个距离上灯箱只有几个像素
            VertexConsumer vcL = vcOf.apply(DARK_TEX);
            boxLit(pose.last(), vcL, bb[0], bb[1], bb[2], bb[3], bb[4], bb[5], 0f, 0f, 1f, light);
        }


        // 白色实体框架：套在灯箱外沿（4 条实心矩形）
        // 参数来自 Blockbench 里手工调好的位置（bbmodel 的 白框 元素）：
        // X -2.97~2.85、Y -0.49~16.24、Z 1.57（像素 / 16 = 方块）
        VertexConsumer vcW = vcOf.apply(FRAME_ROUND_TEX);
        final float fx0 = -0.18563f, fx1 = 0.17813f;
        final float fy0 = -0.03063f, fy1 = 1.01500f;
        final float fz = 0.09813f;
        final float bw = (fy1 - fy0) * 0.032f;      // 白框宽度
        final float fw = 0.028f;                    // 白框厚度（Z 方向），做成有厚度的实体框
        // 白框用普通环境光（不是 FULL_BRIGHT）—— 它是金属件，亮度和主框一致才像实物；
        // 之前给满亮度，白框比灯还亮，整块糊成一片。
        final int wl = light;
        // 白框：改成「环形框」一次画完
        // 原来是 4 条边各画一个 6 面盒子（96 顶点），但框的内侧和背面都被灯箱挡住看不到；
        // 现在只画「前面 4 条 + 外侧面 4 条」= 8 个四边形 = 32 顶点（省 64/灯箱）。
        frameZ(pose.last(), vcW, vcOf.apply(whiteTex()), fx0, fy0, fx1, fy1, bw, fz, fz + fw, wl);

        String color = be.activeColorFor(kind);
        // 灭掉的灯位也要画，否则会露出灯箱内部的空腔（看着是三个洞）。
        // 只用 1 个面片 + OFF_LAMP_TEX（带 _s 的 PBR 灰），不用整套弧面模型 ——
        // 三个灯位都上弧面模型的话是 344×3 面/灯箱，实测帧率直接掉到 6。

        // 灯罩内壁（弱反光漆面）：亮的灯位和灭的灯位都要有，否则灭灯那格看着是个空洞

        for (String c : new String[]{"r", "y", "g"}) {
            if (c.equals(color)) continue;
            // 不要用 LAMPS.get(type + "_" + c) 来判断 —— 箭头灯（left/straight/right）
            // 对应的 *_y / *_g 模型不一定存在，一旦取到 null 整个灯位就直接跳过了，
            // 表现就是「箭头灯那格完全看不到圆盘，另外两格却有」。
            // 灯位本身永远是三个，尺寸也用标准灯位（full）的，所以直接按 full 取。
            ObjModel ref = LAMPS.get("full_" + c);
            if (ref == null) continue;
            float[] b = ref.bounds();
            // 和亮的灯同一个平面（灯面模型的最大 Z），别往外浮。
            // 用 discZ（垂直于 Z 轴，面朝观察者）而不是 capXn —— 后者是垂直于 X 轴的圆盘，
            // 摆出来方向是错的。
            final float discZ = b[5];
            final float cxLamp = (b[0] + b[3]) * 0.5f;
            final float cyLamp = (b[1] + b[4]) * 0.5f;
            // X/Y 半径分开取，盖满整个灯位。原来取 min 半径，箭头灯那种细长的就盖不住、露出灯罩内部。
            final float rxLamp = (b[3] - b[0]) * 0.5f;
            final float ryLamp = (b[4] - b[1]) * 0.5f;
            // 用 FULL_BRIGHT：灯罩凹槽里环境光基本为 0，跟着光照走的话这块灰盘会黑得跟内部一样，
            // 看起来就像「没有圆盘、直接看到灯内部」。
            // 横灯：位置跟随灯位横排、几何转回竖直；竖灯保持原写法
            float mpx = horiz ? 0f : cxLamp;
            float mpy = horiz ? 0f : cyLamp;
            if (horiz) {
                pushSlotPose(pose, true, cxLamp, cyLamp);
                // 横灯的灯罩再顺时针转 90°（让喇叭口的开口朝下）
                pose.mulPose(Axis.ZP.rotationDegrees(-90f));
            }
            // 灰盘（LAMP_INNER_TEX，discZ-0.010）已删：它和下面 discZ+0.001 那层灰色反光圆面
            // 是同一个圆同一个位置，且被反光面完全盖住 —— 白画 32 顶点/灯位。
            // 灭灯位的喇叭口内壁也已删：它比反光面更靠后（discZ-0.002 vs discZ+0.001），
            // 整圈被挡住永远看不见，白画 40 顶点 + 每帧一层 overdraw。
            // 灭灯位也加一层灰色反光圆灯面（和亮灯位同一张 light_off）
            discZ(pose.last(), vcOf.apply(OFF_LAMP_TEX), discZ + 0.001f,
                    mpx, mpy, rxLamp, ryLamp, 12, LightTexture.FULL_BRIGHT,
                    0.62f, 0.62f, 0.62f);
            if (horiz) {
                pose.popPose();
            }
        }

        // 四种灯面共用一张图集 → 同一个 RenderType，灯位之间不再切材质
        final ResourceLocation faceTex = FACE_ATLAS;
        final float u0, v0, u1, v1;
        switch (type) {
            case "full"     -> { u0 = 0f;    v0 = 0f;    u1 = 0.5f;  v1 = 0.5f; }
            case "straight" -> { u0 = 0.5f;  v0 = 0.5f;  u1 = 1f;    v1 = 1f;   }
            case "right"    -> { u0 = 0f;    v0 = 0.5f;  u1 = 0.5f;  v1 = 1f;   }
            default         -> { u0 = 0.5f;  v0 = 0f;    u1 = 1f;    v1 = 0.5f; }
        }
        // 灯面不再用 lamp_*.obj 渲染。
        // 那些 OBJ 的 vt 全部只有「一条 (0,1)」——整张脸只采样贴图的一个角像素，
        // 贴图内容根本出不来，印在脸上的其实是模型几何（一堆窄条），
        // 所以看起来又糊又小、不填满灯位。这里改成一张铺满灯位的 UV 0..1 面片。
        ObjModel refFull = LAMPS.get("full_" + color);
        if (refFull != null) {
            // 灯面一律按灯位（full 模型）的包围盒铺满 —— 三个灯位的凹槽尺寸本来就是一个规格，
            // 用箭头自己那份 OBJ 的包围盒会小一圈（0.20 × 0.19 vs 0.26 × 0.26），
            // 表现就是「箭头和灯面一起缩水」。
            float[] fb = refFull.bounds();
            float cxL = (fb[0] + fb[3]) * 0.5f;
            float cyL = (fb[1] + fb[4]) * 0.5f;
            float rxL = (fb[3] - fb[0]) * 0.5f;
            float ryL = (fb[4] - fb[1]) * 0.5f;
            // 灰底：灭灯位那套 PBR 灰盘，垫在点阵后面。
            // 点阵贴图是透明底，点与点之间的空隙会露出这层灰 —— 这就是「灰色灯面」。
            // 横灯时同样「位置跟随、几何转回竖直」；竖灯保持原写法
            float fpx = horiz ? 0f : cxL;
            float fpy = horiz ? 0f : cyL;
            if (horiz) {
                pushSlotPose(pose, true, cxL, cyL);
                // 灯罩单独再顺时针转 90°（开口朝下）；灯面不跟着转，箭头朝向不变
                pose.pushPose();
                pose.mulPose(Axis.ZP.rotationDegrees(-90f));
            }
            discZ(pose.last(), vcInner, fb[5] - 0.035f, fpx, fpy, rxL, ryL, 8,
                    LightTexture.FULL_BRIGHT);
            // 灯罩内壁：弱反光的漆面喇叭口，从灯面边缘往后退并向外扩。
            // 光影按 _s 的 R=168 给它一层薄高光，灯面的亮度会被映在这圈上。
            // z 和灯面拉开 1.4 cm：远处深度精度不足，贴太近会和灯面糊成一片。
            coneZ(pose.last(), vcInner, fb[5] - 0.010f, fb[5] - 0.060f,
                    fpx, fpy, rxL * 1.02f, ryL * 1.02f, rxL * 1.30f, ryL * 1.30f, 10,
                    LightTexture.FULL_BRIGHT);
            if (horiz) {
                pose.popPose();
            }
            // 灯面（灰反光面 + 点阵）已移到 liveOnly 每帧路径（颜色随相位变）。
            // 这里只保留静态的灰底与内壁。
            if (horiz) {
                pose.popPose();
            }
            // 点阵灯面：铺满整个灯位，emissive（不受光照、自己发亮）。
            // 每个灯珠本身就是柔和渐变的「光点」贴图，珠与珠之间自然形成发光感。
            //
            // 必须用 cutout（不透明、写深度），不能用 translucent：
            // translucent 不写深度，远处深度精度不够时灯面会和内壁/灰盘糊在一起
            // （表现就是「离太远灯珠和灯面重合」）。贴图是透明底 + 不透明点，
            // cutout 的 alpha test 正好把透明部分丢掉，外观一致还更省。

            // 点阵灯面不在这里画：它随红绿灯颜色变，已移到 drawSlot(liveOnly=true) 那条路径
            // （每灯箱 4 个顶点，每帧重提交；静态的灰底/内壁留在池里）
        }
        pose.popPose();
    }

    /**
      * 灯面用的 emissive RenderType —— 缓存住。
      * <p>
      * RenderType.entityTranslucentEmissive(tex) 每次调用都会重新拼一个
      * CompositeRenderType（构造 lambda + map 查找），而它每帧每个灯位都要取一次；
      * 缓存后同样的场景省掉这部分分配。
     */
    // 世界空间静态几何池
    /**
      * 静态几何池开关：true = 把静态件的顶点烘成世界坐标、每张纹理每帧只 draw 一次；
      * false = 回退到逐顶点（性能约等于「灯箱 VBO 之前」）。
     */
    static final boolean POOL_ENABLED = false;

    /**
      * 收集器：把几何函数写出的顶点搬进世界空间顶点缓冲。
      * <p>
      * 关键点：几何函数统一走 vc.vertex(M, x,y,z) 和 vc.normal(N, ...)，
      * 而这两个方法在 {@link VertexConsumer} 里的默认实现会先做矩阵变换再调无矩阵版本 ——
      * 所以这里只要接住变换后的世界坐标就够了，不需要自己乘矩阵。
     */
    private static final class WorldVC implements VertexConsumer {
        private final com.mojang.blaze3d.vertex.BufferBuilder bb;
        private float x, y, z, u, v;
        private float r = 1f, g = 1f, b = 1f, a = 1f;
        private float nx, ny = 1f, nz;
        private int ov = OverlayTexture.NO_OVERLAY, lt = LightTexture.FULL_BRIGHT;

        WorldVC(com.mojang.blaze3d.vertex.BufferBuilder bb) { this.bb = bb; }

        @Override public VertexConsumer vertex(double px, double py, double pz) {
            x = (float) px; y = (float) py; z = (float) pz; return this;
        }
        @Override public void defaultColor(int ir, int ig, int ib, int ia) { }
        @Override public void unsetDefaultColor() { }
        @Override public VertexConsumer color(int ir, int ig, int ib, int ia) {
            r = ir / 255f; g = ig / 255f; b = ib / 255f; a = ia / 255f; return this;
        }
        @Override public VertexConsumer color(float fr, float fg, float fb, float fa) {
            r = fr; g = fg; b = fb; a = fa; return this;
        }
        @Override public VertexConsumer uv(float fu, float fv) { u = fu; v = fv; return this; }
        @Override public VertexConsumer overlayCoords(int iu, int iv) {
            ov = (iu & 0xFFFF) | ((iv & 0xFFFF) << 16); return this;
        }
        @Override public VertexConsumer uv2(int iu, int iv) {
            lt = (iu & 0xFFFF) | ((iv & 0xFFFF) << 16); return this;
        }
        @Override public VertexConsumer normal(float fnx, float fny, float fnz) {
            nx = fnx; ny = fny; nz = fnz; return this;
        }
        @Override public void endVertex() {
            bb.vertex(x, y, z).color(r, g, b, a).uv(u, v)
                    .overlayCoords(ov).uv2(lt).normal(nx, ny, nz).endVertex();
        }
    }

    /** 一张纹理一组：世界空间顶点 + 它自己的 VBO */
    private static final class PoolGroup {
        final ResourceLocation tex;
        com.mojang.blaze3d.vertex.BufferBuilder bb;
        com.mojang.blaze3d.vertex.VertexBuffer vbo;
        WorldVC vc;
        int verts;
        PoolGroup(ResourceLocation tex) { this.tex = tex; }
    }

    /** 本帧参与的一根杆（BER 传进来的光照片进去，光照变了才重建） */
    private static final class PoolEntry {
        final TrafficLightBlockEntity be;
        final int light;
        PoolEntry(TrafficLightBlockEntity be, int light) { this.be = be; this.light = light; }
    }

    private static final java.util.LinkedHashMap<ResourceLocation, PoolGroup> POOL =
            new java.util.LinkedHashMap<>();
    private static final java.util.List<PoolEntry> POOL_ENTRIES = new java.util.ArrayList<>();
    private static final java.util.HashSet<Long> POOL_SEEN = new java.util.HashSet<>();
    private static long poolKey = Long.MIN_VALUE;
    private static boolean poolReady;
    /** 池属于哪个世界 / 哪种管线：换世界、开关光影（GL 上下文重建）都必须作废旧 VBO */
    private static Object poolLevel;
    private static boolean poolIris;

    /** 取（或新建）某张纹理的收集器 */
    private static VertexConsumer collectorFor(ResourceLocation tex) {
        PoolGroup gp = POOL.get(tex);
        if (gp == null) {
            gp = new PoolGroup(tex);
            gp.bb = new com.mojang.blaze3d.vertex.BufferBuilder(1 << 20);
            gp.bb.begin(com.mojang.blaze3d.vertex.VertexFormat.Mode.QUADS,
                    com.mojang.blaze3d.vertex.DefaultVertexFormat.NEW_ENTITY);
            gp.vc = new WorldVC(gp.bb);
            POOL.put(tex, gp);
        }
        return gp.vc;
    }

    /** BER 里调用：登记本杆（同一帧内同一杆只登记一次） */
    private static void registerPool(TrafficLightBlockEntity be, int light) {
        if (!POOL_ENABLED) return;
        if (!POOL_SEEN.add(be.getBlockPos().asLong())) return;
        POOL_ENTRIES.add(new PoolEntry(be, light));
    }

    /** 场景指纹：杆集合 / 朝向 / 长度 / 槽位 / 光照 / LOD 档，任一变化都要重建 */
    private static long sceneKey() {
        long h = -3750763034362895579L;
        for (PoolEntry en : POOL_ENTRIES) {
            TrafficLightBlockEntity be = en.be;
            int len = be.getArmLength();
            h = (h ^ be.getBlockPos().asLong()) * 1099511628211L;
            h = (h ^ be.getFacing()) * 1099511628211L;
            h = (h ^ len) * 1099511628211L;
            h = (h ^ en.light) * 1099511628211L;
            h = (h ^ (lodDetailed(be) ? 1L : 2L)) * 1099511628211L;
            for (int s = 0; s < len; s++) {
                h = (h ^ (be.getSlot(s) * 31L + s)) * 1099511628211L;
            }
        }
        return h;
    }

    /**
      * 把一杆的全部静态几何写进池。
      * <p>
      * 这里的 PoseStack 是自己构造的世界 pose，不含 view ——
      * 用 BER 那个 pose 会把 view 也乘进顶点，下一帧 view 一变就整体错位/重影。
     */
    private static void collectPole(PoolEntry en) {
        TrafficLightBlockEntity be = en.be;
        int light = en.light;
        int facing = be.getFacing();
        int len = be.getArmLength();
        net.minecraft.core.BlockPos bp = be.getBlockPos();

        PoseStack wp = new PoseStack();
        wp.translate(bp.getX(), bp.getY(), bp.getZ());
        wp.translate(0.5f, 0f, 0.5f);
        wp.mulPose(Axis.YP.rotationDegrees(180f - facing * 90f));
        PoseStack.Pose p = wp.last();

        // 主杆
        if (poleModel != null) {
            poleModel.feedWorld(collectorFor(AGED_TEX), p.pose(), light, false, 1f, 1f, 1f, 1f);
        }
        // 柱顶封口
        capYn(p, collectorFor(AGED_TEX), 8.90f, 0.22f, 1f, 8, light);
        // 横杆 + 两端封盖
        float x0 = JOINT_RIGHT_X;
        float x1 = -len + TrafficLightBlockEntity.ARM_ROOT_X;
        coneX(p, collectorFor(AGED_TEX), x0, x1, TrafficLightBlockEntity.ARM_Y,
                TrafficLightBlockEntity.ARM_RADIUS_ROOT,
                TrafficLightBlockEntity.ARM_RADIUS_TIP, light);
        capXn(p, collectorFor(AGED_TEX), x0, TrafficLightBlockEntity.ARM_Y,
                TrafficLightBlockEntity.ARM_RADIUS_ROOT, 1f, 8, light);
        capXn(p, collectorFor(AGED_TEX), x1, TrafficLightBlockEntity.ARM_Y,
                TrafficLightBlockEntity.ARM_RADIUS_TIP, -1f, 8, light);
        // 挂载位的静态部分
        for (int i = 0; i < len; i++) {
            int kind = be.getSlot(i);
            if (kind == TrafficLightBlockEntity.SLOT_EMPTY) continue;
            drawSlot(wp, null, TrafficLightRenderer::collectorFor, be, i, len, kind, light, false);
        }
    }

    /** 重建池：把本帧登记的杆全部重新烘一遍（只在场景指纹变化时发生） */
    private static void rebuildPool(long key) {
        for (PoolGroup gp : POOL.values()) {
            if (gp.vbo != null) {
                try { gp.vbo.close(); } catch (Throwable ignored) { }
            }
        }
        POOL.clear();
        long t0 = System.nanoTime();
        for (PoolEntry en : POOL_ENTRIES) {
            try {
                collectPole(en);
            } catch (Throwable t) {
                Lupai.LOG.warn("[lupai] 静态池烘焙单杆失败 pos={}: {}", en.be.getBlockPos(), t.toString());
            }
        }
        int faces = 0;
        for (PoolGroup gp : POOL.values()) {
            try {
                var rendered = gp.bb.end();
                if (rendered.isEmpty()) { rendered.release(); continue; }
                int n = rendered.drawState().vertexCount();
                if (n <= 0) { rendered.release(); continue; }
                gp.vbo = new com.mojang.blaze3d.vertex.VertexBuffer(
                        com.mojang.blaze3d.vertex.VertexBuffer.Usage.STATIC);
                gp.vbo.bind();
                gp.vbo.upload(rendered);
                com.mojang.blaze3d.vertex.VertexBuffer.unbind();
                gp.verts = n;
                faces += n / 4;
            } catch (Throwable t) {
                gp.vbo = null;
            }
        }
        poolKey = key;
        poolReady = true;
        Lupai.LOG.info("[lupai] 静态池重建: 杆={} 纹理组={} 面={} 用时={}ms",
                POOL_ENTRIES.size(), POOL.size(), faces,
                String.format("%.1f", (System.nanoTime() - t0) / 1_000_000.0));
    }

    /**
      * 帧末（AFTER_BLOCK_ENTITIES）统一绘制静态池。
      * <p>
      * 为什么必须在这个阶段：BER 在 AFTER_ENTITIES 之后才跑，
      * 更早的阶段画出来的是上一帧的矩阵（静止看不出、移动就重影、队列空就"外壳消失"）。
     */
    public static void drawStaticPool() {
        if (!POOL_ENABLED) return;
        try {
            if (shadowNow()) return;
            // 换世界 / 开关光影（Iris 会重建 GL 上下文）→ 旧 VBO 全部作废，
            // 否则会拿着上一个世界的缓冲区去画，表现是灯箱错位或整块消失。
            Object lv = Minecraft.getInstance().level;
            boolean iris = irisInUse();
            if (lv != poolLevel || iris != poolIris) {
                poolLevel = lv;
                poolIris = iris;
                poolReady = false;
            }
            if (POOL_ENTRIES.isEmpty()) return;
            POOL_ENTRIES.sort(java.util.Comparator.comparingLong(
                    (PoolEntry e) -> e.be.getBlockPos().asLong()));
            long key = sceneKey();
            if (!poolReady || key != poolKey) rebuildPool(key);
            if (!poolReady || POOL.isEmpty()) return;
            // 顶点已经是世界坐标 → modelview 直接用 view（不含方块变换）
            var view = com.mojang.blaze3d.systems.RenderSystem.getModelViewMatrix();
            var proj = com.mojang.blaze3d.systems.RenderSystem.getProjectionMatrix();
            var shader = net.minecraft.client.renderer.GameRenderer
                    .getRendertypeEntityCutoutNoCullShader();
            int draws = 0, verts = 0;
            for (PoolGroup gp : POOL.values()) {
                if (gp.vbo == null || gp.verts <= 0) continue;
                RenderType rt = cutout(gp.tex);
                rt.setupRenderState();
                gp.vbo.bind();
                gp.vbo.drawWithShader(view, proj, shader);
                com.mojang.blaze3d.vertex.VertexBuffer.unbind();
                rt.clearRenderState();
                draws++;
                verts += gp.verts;
            }
            if (benchAA) {
                com.hzy.lupai.debug.BenchStats.vboDraws += draws;
                com.hzy.lupai.debug.BenchStats.vboSize += verts;
            }
        } catch (Throwable t) {
            Lupai.LOG.warn("[lupai] 静态池绘制失败: {}", t.toString());
        } finally {
            POOL_ENTRIES.clear();
            POOL_SEEN.clear();
        }
    }

    // 静态 VBO
    /**
      * 灯箱模型的静态顶点缓冲。
      * <p>
      * 灯箱的 1501 面是世界坐标固定的（方块实体不会移动），所以可以上传一次，
      * 之后每个灯杆只做「换 modelview → drawWithShader」。实测这是这套模型唯一
      * 还剩下的 CPU 大头：一次 BER 4.4 ms 里 600 ms/秒 全花在逐顶点提交上。
     */
    private static com.mojang.blaze3d.vertex.VertexBuffer BODY_BUF;
    private static boolean bodyBufReady, bodyBufFailed;
    /** VBO 烘焙时写死的光照（灯箱在杆顶，取满亮度） */
    private static final int VBO_LIGHT = LightTexture.FULL_BRIGHT;
        /**
      * 灯箱静态 VBO 开关 —— 关闭。
      * <p>
      * 实测结论：在 MC 的 BER + Iris 下，drawWithShader 每次调用约 1 ms，
      * 12 个灯杆就是 12 ms/帧；而逐顶点提交（1501 面）约 24 ms/帧 —— 但 VBO 那条路
      * 还会和光影的多个 pass 抢状态，表现为「重影 / 天上虚影 / 帧率忽高忽低
      * （同样代码测到过 111、64、27、24）」。NTE 能靠 VBO 提速是因为它一次 draw
      * 画完整组部件，不受 MC 这个 per-block-entity 框架的约束。
      * 代码保留在这里，需要时把下面改成 true 再评估。
     */
    /**
      * 灯箱静态 VBO —— 关闭。
      * <p>
      * 12 次尝试的结论（都实测过）：
      * <ul>
      * <li>AFTER_ENTITIES 绘制：能画，但光影 TAA 的历史缓冲里没有它 → 晃动视角拖影（重影），
      * 开光影天上还有虚影</li>
      * <li>AFTER_CUTOUT_BLOCKS 绘制：帧率最高（134 fps），但外壳整块不显示</li>
      * <li>自构造矩阵 / 显式绑纹理 / 各种 shadow 判据 / 去重：都修不掉上面两条中的任何一条</li>
      * </ul>
      * 根因：Iris 只接管 RenderType 的 buffer 路径，延迟的 VertexBuffer.drawWithShader 绕开了它，
      * 和后处理（TAA/bloom）对不上。NTE 能做是因为它整套自研（sowcer：自管 shader + 实例化 + 合批），
      * 不走 MC 这条路径。
     */
    private static final boolean VBO_ENABLED = true;
    /** 灯箱走自管 shader 管线（NTE 路线第一步） */


    private static void ensureBodyBuffer() {
        if (bodyBufReady || bodyBufFailed || bodyModel == null) return;
        try {
            com.mojang.blaze3d.vertex.BufferBuilder bb =
                    new com.mojang.blaze3d.vertex.BufferBuilder(1 << 20);
            bb.begin(com.mojang.blaze3d.vertex.VertexFormat.Mode.QUADS,
                    com.mojang.blaze3d.vertex.DefaultVertexFormat.NEW_ENTITY);
            bodyModel.feedLocal(bb, VBO_LIGHT, true, 1f, 1f, 1f, 1f);
            Lupai.LOG.info("[lupai] VBO 烘焙: 面={} 队列={}", bodyModel.faceCount(), BODY_PENDING.size());
            BODY_BUF = new com.mojang.blaze3d.vertex.VertexBuffer(
                    com.mojang.blaze3d.vertex.VertexBuffer.Usage.STATIC);
            BODY_BUF.bind();
            BODY_BUF.upload(bb.end());
            com.mojang.blaze3d.vertex.VertexBuffer.unbind();
            bodyBufReady = true;
            Lupai.LOG.info("[lupai] 灯箱静态 VBO 已烘焙: {} 面", bodyModel.faceCount());
        } catch (Throwable t) {
            bodyBufFailed = true;
            Lupai.LOG.warn("[lupai] 灯箱 VBO 烘焙失败，回退逐顶点渲染: {}", t.toString());
        }
    }

    /**
      * 本帧要画的灯箱变换（延迟合批）。
      * <p>
      * NTE 的 VBO 之所以快，是因为它一个渲染入口就把整组部件画完，状态只切一次。
      * 我们每个灯杆都是一个 BER 调用，如果在这里就 draw，每次都要
      * setupRenderState / bind / draw / clear 一整套 —— 12 个灯杆就是 12 遍，
      * VBO 省下的顶点提交全被状态切换吃回去（实测 body 段 558 ms/秒，纹丝不动）。
      * 所以这里只登记矩阵，统一到 drawPendingBodies() 里画。
     */
    private static final java.util.List<org.joml.Matrix4f> BODY_PENDING = new java.util.ArrayList<>();
    /** 本帧参与的灯杆（坐标+朝向+长度），用来判断「集合有没有变」，变了才重建 VBO */
    private static final java.util.List<Long> BODY_KEYS = new java.util.ArrayList<>();
    /** 当前帧号（MC 每帧更新），用来保证队列里只有本帧的灯杆 */
    private static long bodyFrameNs = -1L;
    /** 本帧已登记的灯杆 key：重复出现 = 进入新的一帧（同帧不可能登记两次） */
    private static final java.util.HashSet<Long> BODY_SEEN = new java.util.HashSet<>();

    /** BER 里调用：登记灯箱矩阵；VBO 不可用时返回 false 走逐顶点老路 */
    /**
      * 自己构造灯箱的世界矩阵，完全不依赖 BER 的 PoseStack。
      * <p>
      * 这条链子和 drawSlot 里那段 pose 操作必须逐项对应（顺序不能变）：
      * <pre>
      * T(方块世界坐标) × T(0.5,0,0.5) × Ry(180 - facing*90)
      * × T(cx, centerY, zCenterWorld) × S(scale) × T(-LAMP_CX,-LAMP_CY,-LAMP_CZ)
      * </pre>
      * 为什么不用 pose：Iris 会把实体渲染跑多个 pass，BER 的 pose 里带着各 pass 自己的 view，
      * 拿它登记就会得到几份位置不同的矩阵（重影 / 天上虚影）。自己按方块坐标算，
      * 无论被调用几次都是同一个矩阵（NTE 也是这个路子：rawPose 只取一次，再乘方块 baseMatrix）。
     */
    private static org.joml.Matrix4f lampBlockMatrix(TrafficLightBlockEntity be, int i, int len) {
        int facing = be.getFacing();
        float cx = -(TrafficLightBlockEntity.SLOT_X_BASE + i);
        float scale = TrafficLightBlockEntity.LAMP_SCALE;
        float centerY = TrafficLightBlockEntity.ARM_Y;
        float radius = armRadiusAt(i, len);
        float backHalf = (TrafficLightBlockEntity.LAMP_MODEL_Z_CENTER - (-0.110f)) * scale;
        float zCenterWorld = radius + 0.0125f * 2f + backHalf;
        net.minecraft.core.BlockPos p = be.getBlockPos();
        org.joml.Matrix4f m = new org.joml.Matrix4f();
        m.translate(p.getX(), p.getY(), p.getZ());
        m.translate(0.5f, 0f, 0.5f);
        m.rotateY((float) Math.toRadians(180f - facing * 90f));
        m.translate(cx, centerY, zCenterWorld);
        m.scale(scale, scale, scale);
        m.translate(-LAMP_CX, -LAMP_CY, -LAMP_CZ);
        if (com.hzy.lupai.debug.BenchHarness.ENABLED) {
            // 诊断：三个灯箱的平移列必须依次差 1 格（否则就是矩阵没带上 cx）
            Lupai.LOG.info("[lupai] lampMatrix i={} pos={} t=({},{},{})",
                    i, p, String.format("%.3f", m.m30()),
                    String.format("%.3f", m.m31()), String.format("%.3f", m.m32()));
        }
        return m;
    }

    /** 登记一个灯箱（矩阵由 {@link #lampBlockMatrix} 构造，与 pass 无关） */
    /** 本帧（主 pass）的 view 矩阵：BER 期间捕获一次，绘制时用它 × 方块变换 */
    private static final org.joml.Matrix4f FRAME_VIEW = new org.joml.Matrix4f();

    private static boolean queueBodyMatrix(PoseStack pose) {
        if (!VBO_ENABLED) return false;
        // BER 期间判断 shadow pass：此时投影矩阵是当前 pass 的，m00 可靠
        // （主画面透视 ≈0.8，shadow 正交 ≈0.008）。
        if (Math.abs(com.mojang.blaze3d.systems.RenderSystem
                .getProjectionMatrix().m00()) < 0.1f) {
            return true;   // shadow pass：吞掉（阴影里没有灯箱外壳，可接受的取舍）
        }
        ensureBodyBuffer();
        if (!bodyBufReady) return false;
        BODY_PENDING.add(new org.joml.Matrix4f(pose.last().pose()));
        return true;
    }
    /** 灯箱外壳贴图（给自管 shader 管线在帧末统一绘制时用） */
    public static ResourceLocation lampBodyTex() {
        return DARK_TEX;
    }
    private static long keyOf(net.minecraft.core.BlockPos p, int facing, int len) {
        return ((long) p.asLong() * 31L + facing) * 31L + len;
    }

    private static boolean queueBody(PoseStack pose, net.minecraft.core.BlockPos pos, int facing, int len) {
        if (!VBO_ENABLED) return false;

        // 这里只做一次矩阵拷贝，别加别的：实测在 BER 里做 view⁻¹×pose 这种运算
        // 每个灯杆要多花 1 ms（body 段从 0.08 ms 涨到 355 ms），把 VBO 的收益全吃掉。
        // 这里只做登记 + 一个 shadow 判断，不要加别的（clear 会让外壳整块消失）。
        //
        // 重影的根因：Iris 开光影时会把实体渲染跑两遍（shadow map + 主画面），
        // 两个 pass 都会让 BER 登记一次，而矩阵里含各自的 view——
        // shadow pass 的相机是光源，位置完全不同，两份一起画就是错位的重影。
        // 所以：只有「开着光影 + 当前确实在 shadow pass」时才走逐顶点，其余一律 VBO。
        // 存「方块自己的变换」，不要存 BER 那一刻的完整 pose（那是 view × block）。
        // 完整 pose 里含各自 pass 的 view：Iris 会把实体渲染跑两遍（shadow + 主画面），
        // 两份矩阵的 view 不同 → 同一个灯箱错位画两次 = 晃动视角时的重影 + 天上虚影。
        // NTE 也是这么做的：commit 里只取一次 rawPose（view），再乘每个方块自己的 baseMatrix。
        org.joml.Matrix4f view = new org.joml.Matrix4f(
                com.mojang.blaze3d.systems.RenderSystem.getModelViewMatrix());
        view.invert().mul(pose.last().pose());
        BODY_PENDING.add(view);
        return true;
    }

    // 光影的阴影 pass 判定（Oculus / Iris，反射调用，不装光影时为 false）
    private static java.lang.reflect.Method irisInstance, irisShadowPass, irisShaderInUse;
    private static boolean irisProbed;

    /**
      * 当前是不是光影的 shadow pass。
      * <p>
      * Iris 会把实体渲染跑两遍（shadow map + 主画面）。VBO 用的矩阵是 BER 那一刻的
      * modelview（含 view 变换），如果拿去配 shadow pass 的正交投影，就会画到天上 ——
      * 也就是「天上出现灯箱虚影并跟着视角转」。所以 shadow pass 只清队列、不画。
     */
    private record PoleShadowKey(ObjModel model, int len, int light) {}
    private record PoleMainKey(ObjModel model, int len, int light) {}

    private static void drawPoleStatic(PoseStack unit, MultiBufferSource target, float x0, float x1, int light) {
        if (poleModel != null) poleModel.render(unit, target, 1.0f, light, m -> AGED_TEX);
        VertexConsumer v = target.getBuffer(cutout(AGED_TEX));
        PoseStack.Pose up = unit.last();
        capYn(up, v, 8.90f, 0.22f, 1f, 8, light);
        coneX(up, v, x0, x1, TrafficLightBlockEntity.ARM_Y,
                TrafficLightBlockEntity.ARM_RADIUS_ROOT,
                TrafficLightBlockEntity.ARM_RADIUS_TIP, light);
        capXn(up, v, x0, TrafficLightBlockEntity.ARM_Y,
                TrafficLightBlockEntity.ARM_RADIUS_ROOT, 1f, 8, light);
        capXn(up, v, x1, TrafficLightBlockEntity.ARM_Y,
                TrafficLightBlockEntity.ARM_RADIUS_TIP, -1f, 8, light);
    }

    private static boolean inShadowPass() {
        // 判据：投影矩阵的水平缩放。
        // 主画面透视：m00 ≈ 0.5~2（由 FOV/aspect 决定）
        // 光影 shadow pass 用正交投影覆盖几百格：m00 ≈ 0.005~0.02
        // 不要用 m33：实测 MC 主画面的 m33 也是 1，那个判据会把主 pass 也判成 shadow。
        // 也不要每帧去反射 IrisApi：getInstance() 实测约 1 ms/次，
        // 每个灯杆查一遍就是 9 ms/帧，比要省的东西还贵。
        return shadowPassNow();
    }

    /**
      * 当前是不是光影的 shadow pass：必须「光影包确实启用」+「投影是 shadow 正交」两条同时成立。
      * 不能只靠投影 m00：没有开光影时 RenderSystem 的投影可能取到 0（或未设置），
      * 会被误判成 shadow pass —— 装饰会走进简化影子盒分支、VBO 也不会绘制（关光影后整片变成白盒子）。
     */
    public static boolean shadowPassNow() {
        if (!irisInUse()) return false;
        try {
            return Math.abs(com.mojang.blaze3d.systems.RenderSystem.getProjectionMatrix().m00()) < 0.1f;
        } catch (Throwable t) {
            return false;
        }
    }
    /** 上一帧的帧时间戳（MC 每帧更新），用来保证「一帧只画一次」 */
    private static long lastFrameNs = -1L;

    public static void drawPendingBodies() {
        if (BODY_PENDING.isEmpty()) return;
        // 每帧只问一次「现在是不是 shadow pass」；没启用光影包时缓存里直接 false，零开销
        if (shadowNow()) { BODY_PENDING.clear(); return; }
        try {
            if (!bodyBufReady) { ensureBodyBuffer(); }
            if (!bodyBufReady) { BODY_PENDING.clear(); return; }
            RenderType rt = cutout(DARK_TEX);
            rt.setupRenderState();
            // 显式再绑一次 Sampler0。drawWithShader 只补 ModelViewMat / ProjectionMat，
            // 不补纹理 uniform；而这条管线是在「杆件（AGED_TEX，浅灰金属）」
            // 之后跑的，某些驱动 + 渲染优化 mod 的组合下 ShaderInstance.apply 会读到残留的 sampler，
            // 于是整个灯箱外壳采样到杆件那张浅灰图 —— 表现正是「外壳显示成灯杆的浅灰金属色」。
            // setupRenderState() 本该设好，这里再设一次是幂等的（同一个 ResourceLocation → 同一个 id），
            // 代价接近零，但能挡住这条环境相关的路径。
            com.mojang.blaze3d.systems.RenderSystem.setShaderTexture(0, lampBodyTex());

            BODY_BUF.bind();
            // 用原版 entity shader（14:09 那版实测开光影也能画出来）。
            // 不要换成 RenderSystem.getShader()：Iris 下拿到的是还没配置 uniform 的实例，
            // drawWithShader 不会补，结果是外壳一个像素都出不来。
            var shader = net.minecraft.client.renderer.GameRenderer.getRendertypeEntityCutoutNoCullShader();
            var proj = com.mojang.blaze3d.systems.RenderSystem.getProjectionMatrix();
            for (org.joml.Matrix4f m : BODY_PENDING) {
                BODY_BUF.drawWithShader(m, proj, shader);
            }
            com.mojang.blaze3d.vertex.VertexBuffer.unbind();
            rt.clearRenderState();
            if (com.hzy.lupai.debug.BenchHarness.ENABLED) {
                com.hzy.lupai.debug.BenchStats.vboDraws++;
                com.hzy.lupai.debug.BenchStats.vboSize += BODY_PENDING.size();
            }
        } catch (Throwable t) {
            bodyBufFailed = true;
            Lupai.LOG.warn("[lupai] 灯箱 VBO 绘制失败，回退逐顶点: {}", t.toString());
        }
        BODY_PENDING.clear();
    }

    // 光影判定：isShaderPackInUse 每秒最多查一次，没开光影就完全没有额外开销
    private static long irisCheckMs = Long.MIN_VALUE;
    /** 灯箱走自管 shader 管线：无光影时生效；有光影时 Iris 的 deferred 会让它不可见，自动退回逐顶点 */
    private static final boolean SELF_SHADER = Boolean.getBoolean("lupai.selfshader.on");

    private static boolean irisInUseCache;
    private static java.lang.reflect.Method mIrisInst, mShadow, mInUse;
    /** Oculus/Iris 自己的「光影包正在使用」快速判断（比 IrisApi.isShaderPackInUse 可靠，实测后者恒 false） */
    private static java.lang.reflect.Method mQuickPack, mGetPack;

    private static void probeIris() {
        try {
            Class<?> api = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
            mIrisInst = api.getMethod("getInstance");
            mShadow = api.getMethod("isRenderingShadowPass");
            mInUse = api.getMethod("isShaderPackInUse");
        } catch (Throwable ignored) {
            mIrisInst = null;
        }
        try {
            Class<?> iris = Class.forName("net.irisshaders.iris.Iris");
            mQuickPack = iris.getMethod("isPackInUseQuick");
            mGetPack = iris.getMethod("getCurrentPack");
        } catch (Throwable ignored) {
            mQuickPack = null;
            mGetPack = null;
        }
    }

    static boolean irisInUse() {
        if (!irisProbed) { irisProbed = true; probeIris(); Lupai.LOG.info("[lupai] IrisApi probe: {}", mIrisInst != null); }
        long now = System.currentTimeMillis();
        // irisCheckMs 初值 Long.MIN_VALUE：直接 now - Long.MIN_VALUE 会 long 溢出成负数，
        // 导致「距上次检查不足 1 秒」恒成立、永远返回初始缓存 false（光影永远检测不到）。
        if (irisCheckMs != Long.MIN_VALUE && now - irisCheckMs < 1000L) return irisInUseCache;
        irisCheckMs = now;
        boolean use = false;
        // 1) Oculus 自己的配置文件：运行时切换光影（O 键/设置界面）也会写回这里
        try {
            java.nio.file.Path p = Minecraft.getInstance().gameDirectory.toPath().resolve("config").resolve("oculus.properties");
            if (java.nio.file.Files.isRegularFile(p)) {
                boolean en = false, hasPack = false;
                for (String line : java.nio.file.Files.readAllLines(p)) {
                    String t = line.trim();
                    if (t.startsWith("enableShaders=")) {
                        en = "true".equalsIgnoreCase(t.substring("enableShaders=".length()).trim());
                    } else if (t.startsWith("shaderPack=")) {
                        hasPack = !t.substring("shaderPack=".length()).trim().isEmpty();
                    }
                }
                use = en && hasPack;
            }
        } catch (Throwable ignored) { }
        // 2) 反射 Iris 内部状态作为补充
        if (!use && irisProbed) {
            try {
                if (mGetPack != null) {
                    Object opt = mGetPack.invoke(null);
                    if (opt instanceof java.util.Optional<?> o && o.isPresent()) use = true;
                } else if (mQuickPack != null) {
                    use = Boolean.TRUE.equals(mQuickPack.invoke(null));
                } else if (mIrisInst != null) {
                    Object inst = mIrisInst.invoke(null);
                    use = mInUse != null && Boolean.TRUE.equals(mInUse.invoke(inst));
                }
            } catch (Throwable ignored) { }
        }
        if (use != irisInUseCache) Lupai.LOG.info("[lupai] irisInUse -> {}", use);
        irisInUseCache = use;
        return irisInUseCache;
    }

    private static boolean shadowNow() {
        // 这里不判断 shadow pass。14:09 那版（不做判断、用原版 shader）实测
        // 开光影是能画出灯箱的，只是重影；重影的根因是队列跨帧残留，已由按帧清空解决。
        // 后来加的 IrisApi / m00 两个判据都会误判，把主 pass 也拦成 shadow → 外壳整块消失。
        return false;
    }
    /** 当前帧的相机位置（背面剔除用；渲染是单线程，静态字段足够） */
    private static float CAM_X, CAM_Y, CAM_Z;
    /** bench 模式：分段计时开关（正常游玩为 false，零开销） */
    private static final boolean benchAA = com.hzy.lupai.debug.BenchHarness.ENABLED;

    private static final Map<ResourceLocation, RenderType> EMISSIVE = new HashMap<>();
    private static final Map<ResourceLocation, RenderType> CUTOUT_FACE = new HashMap<>();
    private static final Map<ResourceLocation, RenderType> CUTOUT_OPAQUE = new HashMap<>();

    /** 静态几何用的 cutout RenderType（每帧取很多次，缓存住别重建） */
    private static RenderType cutout(ResourceLocation tex) {
        return CUTOUT_OPAQUE.computeIfAbsent(tex, RenderType::entityCutoutNoCull);
    }

    private static RenderType emissive(ResourceLocation tex) {
        RenderType t = EMISSIVE.get(tex);
        if (t == null) {
            t = RenderType.entityTranslucentEmissive(tex);
            EMISSIVE.put(tex, t);
        }
        return t;
    }

    private static RenderType cutoutFace(ResourceLocation tex) {
        RenderType t = CUTOUT_FACE.get(tex);
        if (t == null) {
            t = RenderType.entityCutoutNoCull(tex);
            CUTOUT_FACE.put(tex, t);
        }
        return t;
    }

    /**
      * 白框（圆角版）：正面用一整张「圆角边框」贴图（alpha 之外丢弃），
      * 外侧面仍是 4 条窄条给厚度。
      * <p>
      * 顶点数：正面 1 个四边形(4) + 外侧 4 个(16) = 20，
      * 比原来「前面 4 + 背面 4 + 外侧 4 = 48」还省 58%，圆角是贴图免费的。
      * 背面省略 —— 它紧贴灯箱，永远看不到。
     */
    private static void frameZ(PoseStack.Pose p, VertexConsumer vc, VertexConsumer vcSide,
                               float x0, float y0, float x1, float y1, float t,
                               float z0, float z1, int light) {
        // 正面：一张图搞定四条边 + 四个圆角
        quadLitUv(p, vc, x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1,
                0f, 1f, 1f, 0f, 0f, 0f, 1f, light);
        // 外侧面：四条直边 + 四个斜角（角上倒角，跟着正面圆角走），
        // 否则从侧面看四个角还是直角。r = 圆角半径（和贴图 17/144×宽度 对应）。
        // 用纯白贴图：圆角图中间透明，侧面采样到那里会被 cutout 丢掉。
        // 圆角半径必须和正面贴图（frame_round.png，28/144 = 0.192 相对宽度）一致，
        // 否则侧面斜角的起点和正面圆弧对不上。白框宽 = 0.36376 格 → 0.192*0.36376 = 0.0699
        final float r = t * 2.09f;   // t≈0.03346 → 0.0699
        // 上 / 下（两端各缩 r）
        quadLit(p, vcSide, x0 + r, y1, z0, x1 - r, y1, z0, x1 - r, y1, z1, x0 + r, y1, z1, 0f, 1f, 0f, light);
        quadLit(p, vcSide, x0 + r, y0, z1, x1 - r, y0, z1, x1 - r, y0, z0, x0 + r, y0, z0, 0f, -1f, 0f, light);
        // 左 / 右（两端各缩 r）
        quadLit(p, vcSide, x0, y0 + r, z0, x0, y1 - r, z0, x0, y1 - r, z1, x0, y0 + r, z1, -1f, 0f, 0f, light);
        quadLit(p, vcSide, x1, y0 + r, z1, x1, y1 - r, z1, x1, y1 - r, z0, x1, y0 + r, z0, 1f, 0f, 0f, light);
        // 背面：同样用圆角贴图（1 个面片，法线朝 -Z）—— 从背后/斜角看不能是空的
        quadLitUv(p, vc, x0, y1, z0, x1, y1, z0, x1, y0, z0, x0, y0, z0,
                0f, 0f, 1f, 1f, 0f, 0f, -1f, light);
        // 内侧四面（朝灯箱，用纯白贴图；斜角省掉，被正面圆角盖住）
        final float inn = t;
        quadLit(p, vcSide, x0 + inn, y1 - inn, z0, x1 - inn, y1 - inn, z0,
                x1 - inn, y1 - inn, z1, x0 + inn, y1 - inn, z1, 0f, -1f, 0f, light);
        quadLit(p, vcSide, x0 + inn, y0 + inn, z1, x1 - inn, y0 + inn, z1,
                x1 - inn, y0 + inn, z0, x0 + inn, y0 + inn, z0, 0f, 1f, 0f, light);
        quadLit(p, vcSide, x0 + inn, y0 + inn, z0, x0 + inn, y1 - inn, z0,
                x0 + inn, y1 - inn, z1, x0 + inn, y0 + inn, z1, 1f, 0f, 0f, light);
        quadLit(p, vcSide, x1 - inn, y0 + inn, z1, x1 - inn, y1 - inn, z1,
                x1 - inn, y1 - inn, z0, x1 - inn, y0 + inn, z0, -1f, 0f, 0f, light);
        // 四个斜角：45° 倒角条
        // 左下
        quadLit(p, vcSide, x0, y0 + r, z0, x0 + r, y0, z0, x0 + r, y0, z1, x0, y0 + r, z1,
                -0.7071f, -0.7071f, 0f, light);
        // 右下
        quadLit(p, vcSide, x1 - r, y0, z1, x1, y0 + r, z1, x1, y0 + r, z0, x1 - r, y0, z0,
                0.7071f, -0.7071f, 0f, light);
        // 右上
        quadLit(p, vcSide, x1, y1 - r, z0, x1 - r, y1, z0, x1 - r, y1, z1, x1, y1 - r, z1,
                0.7071f, 0.7071f, 0f, light);
        // 左上
        quadLit(p, vcSide, x0 + r, y1, z1, x0, y1 - r, z1, x0, y1 - r, z0, x0 + r, y1, z0,
                -0.7071f, 0.7071f, 0f, light);
    }

    /** 带 UV 的四边形（圆角白框贴图专用） */
    private static void quadLitUv(PoseStack.Pose p, VertexConsumer vc,
                                  float ax, float ay, float az, float bx, float by, float bz,
                                  float cx, float cy, float cz, float dx, float dy, float dz,
                                  float u0, float v0, float u1, float v1,
                                  float nx, float ny, float nz, int light) {
        vc.vertex(p.pose(), ax, ay, az).color(1f, 1f, 1f, 1f).uv(u0, v1)
                .overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light).normal(p.normal(), nx, ny, nz).endVertex();
        vc.vertex(p.pose(), bx, by, bz).color(1f, 1f, 1f, 1f).uv(u1, v1)
                .overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light).normal(p.normal(), nx, ny, nz).endVertex();
        vc.vertex(p.pose(), cx, cy, cz).color(1f, 1f, 1f, 1f).uv(u1, v0)
                .overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light).normal(p.normal(), nx, ny, nz).endVertex();
        vc.vertex(p.pose(), dx, dy, dz).color(1f, 1f, 1f, 1f).uv(u0, v0)
                .overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light).normal(p.normal(), nx, ny, nz).endVertex();
    }

    /** 灯箱模型的包围盒中心（LAMP_CX/CY/CZ），环绕缩放要以它为基准 */
    private static final float LAMP_CX = -0.004f;
    private static final float LAMP_CY = 0.492f;
    private static final float LAMP_CZ = TrafficLightBlockEntity.LAMP_MODEL_Z_CENTER;

    /** 挂载类型 → 灯面模型前缀 */
    private static String lampType(int kind) {
        return switch (kind) {
            case TrafficLightBlockEntity.SLOT_LIGHT_FULL -> "full";
            case TrafficLightBlockEntity.SLOT_LIGHT_LEFT -> "left";
            case TrafficLightBlockEntity.SLOT_LIGHT_STRAIGHT -> "straight";
            case TrafficLightBlockEntity.SLOT_LIGHT_RIGHT -> "right";
            default -> null;
        };
    }

    /** 当前亮哪个灯。还没有信号配时逻辑，先统一红灯。 */
    private static String activeLampColor() {
        return "r";
    }

    /**
      * 灯箱材质色。
      * <p>
      * 灯箱外壳贴图是 {@link #DARK_TEX}（traffic_dark.png，32×32 纯色近黑 (18,19,21)），
      * 所以这里统一给满亮度系数，颜色完全由贴图决定（黑就是黑）。
      * <p>
      * 这里以前写「贴图是近黑底 + 边缘白线（lamp_body.png）」—— 那张图已经不存在
      * （`assets/lupai/textures/sign/lamp_body.png` 缺失，全仓库只在注释里出现过）。
      * 白边现在不是贴图内容，而是 frameZ() 用 frame_round.png 单独画的实体框；
      * 也正因为贴图是纯黑，之前按材质压暗的做法会把整块压得更死，所以改成给满。
     */
    private static int[] bodyColor(String mat) {
        return new int[]{255, 255, 255};
    }

    /** 亮着的灯面颜色（eyes 渲染下原样输出，给接近满值的饱和亮色才够亮） */
    private static int[] lampColor(String c) {
        return switch (c) {
            // 亮度由主通道拉满（红→R、黄→R+G、绿→G）来保证，饱和度靠压低其余通道；
            // 想更亮就去加光点贴图的实心芯（FocusScales），不要靠把颜色推白。
            case "y" -> new int[]{255, 232, 132};
            case "g" -> new int[]{100, 255, 135};
            default -> new int[]{255, 105, 85};
        };
    }

    /**
      * 灭掉的灯位：中性偏冷的灰，模拟红绿灯里那块暗反光片。
      * <p>
      * 不用纯黑 —— 纯黑在灯位凹槽里看起来就是个洞；给到 130 左右再乘环境光，
      * 白天是灰玻璃，夜里自己变暗，正好。
     */
    private static int[] offLampColor() {
        return new int[]{134, 138, 146};
    }

    // 几何

    /** 沿 X 轴的圆台（中心轴在本地 Y=yc / Z=0），x0 → x1 */
    private static void coneX(PoseStack.Pose p, VertexConsumer vc,
                              float x0, float x1, float yc, float r0, float r1, int light) {
        // 光影的 shadow pass 里，长杆只有两端顶点时阴影坐标的逐顶点畸变会把直杆的影子拉成弧线
        // （弯度还跟着玩家位置变）。shadow pass 下把横杆沿 X 细分成 ≤0.35 格的小段，每段独立顶点，
        // 影子就近似直线；主画面 segs=1，不加任何开销。
        int segs = 1;
        if (inShadowPass()) {
            segs = Math.max(1, Math.min(64, (int) Math.ceil(Math.abs(x1 - x0) / 0.35f)));
        }
        // UV：圆周 u=[0,1]，沿 X 的 v 也固定 [0,1] —— 贴图是纯色，不需要重复。
        for (int i = 0; i < SIDES; i++) {
            double a0 = i * 2.0 * Math.PI / SIDES;
            double a1 = (i + 1) * 2.0 * Math.PI / SIDES;
            float c0 = (float) Math.cos(a0), s0 = (float) Math.sin(a0);
            float c1 = (float) Math.cos(a1), s1 = (float) Math.sin(a1);
            float u0 = i / (float) SIDES, u1 = (i + 1) / (float) SIDES;
            // 顶点顺序必须是 x0 → x1 → x1 → x0（先沿轴向再绕圆周），
            // 否则三角形绕向反了，渲染器把外法线当背面翻转 → 每个面的明暗跳变，
            // 整根杆上排满「缝隙」（这就是之前那个查了很久的「横杆缝隙」）。
            for (int sg = 0; sg < segs; sg++) {
                float t0 = sg / (float) segs, t1 = (sg + 1) / (float) segs;
                float xa = x0 + (x1 - x0) * t0, xb = x0 + (x1 - x0) * t1;
                float ra = r0 + (r1 - r0) * t0, rb = r0 + (r1 - r0) * t1;
                vtx(p, vc, xa, yc + ra * c0, ra * s0, u0, t0, 0f, c0, s0, light);
                vtx(p, vc, xb, yc + rb * c0, rb * s0, u0, t1, 0f, c0, s0, light);
                vtx(p, vc, xb, yc + rb * c1, rb * s1, u1, t1, 0f, c1, s1, light);
                vtx(p, vc, xa, yc + ra * c1, ra * s1, u1, t0, 0f, c1, s1, light);
            }
        }
    }

    /** 沿 Y 的圆盘（朝 +Y / -Y）—— 柱顶要用它封上 */
    private static void capY(PoseStack.Pose p, VertexConsumer vc, float y, float r,
                             float dirSign, int light) {
        capYn(p, vc, y, r, dirSign, SIDES, light);
    }

    /** 指定分段数的 Y 向端盖。主杆是八角柱，顶盖给 8 段才对得上棱 */
    static void capYn(PoseStack.Pose p, VertexConsumer vc, float y, float r,
                      float dirSign, int sides, int light) {
        float ny = dirSign;
        for (int i = 0; i < sides; i++) {
            double a0 = i * 2.0 * Math.PI / sides;
            double a1 = (i + 1) * 2.0 * Math.PI / sides;
            float c0 = (float) Math.cos(a0), s0 = (float) Math.sin(a0);
            float c1 = (float) Math.cos(a1), s1 = (float) Math.sin(a1);
            float ax = r * c0, az = r * s0, bx = r * c1, bz = r * s1;
            if (dirSign > 0) {
                vtx(p, vc, 0f, y, 0f, 0.5f, 0.5f, 0f, ny, 0f, light);
                vtx(p, vc, ax, y, az, 0.5f + c0 * 0.5f, 0.5f + s0 * 0.5f, 0f, ny, 0f, light);
                vtx(p, vc, bx, y, bz, 0.5f + c1 * 0.5f, 0.5f + s1 * 0.5f, 0f, ny, 0f, light);
                vtx(p, vc, bx, y, bz, 0.5f + c1 * 0.5f, 0.5f + s1 * 0.5f, 0f, ny, 0f, light);
            } else {
                vtx(p, vc, 0f, y, 0f, 0.5f, 0.5f, 0f, ny, 0f, light);
                vtx(p, vc, bx, y, bz, 0.5f + c1 * 0.5f, 0.5f + s1 * 0.5f, 0f, ny, 0f, light);
                vtx(p, vc, ax, y, az, 0.5f + c0 * 0.5f, 0.5f + s0 * 0.5f, 0f, ny, 0f, light);
                vtx(p, vc, ax, y, az, 0.5f + c0 * 0.5f, 0.5f + s0 * 0.5f, 0f, ny, 0f, light);
            }
        }
    }

    /**
      * 沿 Z 的椭圆面片（面朝 +Z，在 XY 平面）—— 灭灯位用。
      * <p>
      * 半径 X/Y 分开传：灯位形状不都是正圆（箭头灯就是细长的），
      * 取 min 半径会盖不住、露出灯罩内部。
     */
    private static void discZ(PoseStack.Pose p, VertexConsumer vc,
                              float z, float xc, float yc, float rx, float ry, int sides, int light) {
        discZ(p, vc, z, xc, yc, rx, ry, sides, light, 1f, 1f, 1f);
    }
    /**
      * 把一个灯位摆到「灯箱中心坐标系」里的正确位置（调用方原点已是灯箱中心）。
      * <p>
      * 横式灯箱里三个灯位是横排的，但箭头/灯罩要保持竖直朝向，
      * 所以这里先把原点挪到旋转后的灯位位置，再反向转 90° 让几何转回原位。
      * 调用方负责 popPose。
      * <p>
      * 传的是模型绝对坐标，不是「相对灯箱中心」的偏移：
      * 调用方的 pose 里已经做过 translate(-LAMP_CX,-LAMP_CY,-LAMP_CZ)，
      * 这里再减一次中心就会整体偏出 0.492×缩放（实测正好偏 1.5 个灯位）。
     */
    private static void pushSlotPose(PoseStack pose, boolean horiz, float cxL, float cyL) {
        pose.pushPose();
        pose.translate(cxL, cyL, 0f);
        if (horiz) {
            // 父坐标系已含 R(90)（灯箱横放）：
            // 父 R(90) × T(cxL,cyL) × R(-90) × v  →  灯位在旋转后的位置、几何朝向原样
            pose.mulPose(Axis.ZP.rotationDegrees(-90f));
        }
    }

    /**
      * 带顶点色（tint）的圆盘。
      * <p>
      * 灰色反光灯面用它压亮度：光照仍给 FULL_BRIGHT（贴图本身是暗玻璃，
      * 跟环境光走会黑成一片），但顶点色乘一个 &lt;1 的灰，亮度就下来了。
     */
    private static void discZ(PoseStack.Pose p, VertexConsumer vc,
                              float z, float xc, float yc, float rx, float ry, int sides, int light,
                              float cr, float cg, float cb) {
        for (int i = 0; i < sides; i++) {
            double a0 = i * 2.0 * Math.PI / sides;
            double a1 = (i + 1) * 2.0 * Math.PI / sides;
            float c0 = (float) Math.cos(a0), s0 = (float) Math.sin(a0);
            float c1 = (float) Math.cos(a1), s1 = (float) Math.sin(a1);
            vtxC(p, vc, xc, yc, z, 0.5f, 0.5f, cr, cg, cb, 1f, 0f, 0f, 1f, light);
            vtxC(p, vc, xc + rx * c0, yc + ry * s0, z,
                    0.5f + c0 * 0.5f, 0.5f + s0 * 0.5f, cr, cg, cb, 1f, 0f, 0f, 1f, light);
            vtxC(p, vc, xc + rx * c1, yc + ry * s1, z,
                    0.5f + c1 * 0.5f, 0.5f + s1 * 0.5f, cr, cg, cb, 1f, 0f, 0f, 1f, light);
            vtxC(p, vc, xc + rx * c1, yc + ry * s1, z,
                    0.5f + c1 * 0.5f, 0.5f + s1 * 0.5f, cr, cg, cb, 1f, 0f, 0f, 1f, light);
        }
    }

    /** 沿 X 的环形端面（外径 rOut、内径 rIn），给扣件补厚度用 */
    private static void ringX(PoseStack.Pose p, VertexConsumer vc, float x, float yc,
                              float rIn, float rOut, float dirSign, int light) {
        float nx = dirSign;
        for (int i = 0; i < SIDES; i++) {
            double a0 = i * 2.0 * Math.PI / SIDES;
            double a1 = (i + 1) * 2.0 * Math.PI / SIDES;
            float c0 = (float) Math.cos(a0), s0 = (float) Math.sin(a0);
            float c1 = (float) Math.cos(a1), s1 = (float) Math.sin(a1);
            float iy0 = yc + rIn * c0, iz0 = rIn * s0;
            float iy1 = yc + rIn * c1, iz1 = rIn * s1;
            float oy0 = yc + rOut * c0, oz0 = rOut * s0;
            float oy1 = yc + rOut * c1, oz1 = rOut * s1;
            if (dirSign > 0) {
                vtx(p, vc, x, iy0, iz0, 0f, 0f, nx, 0f, 0f, light);
                vtx(p, vc, x, oy0, oz0, 1f, 0f, nx, 0f, 0f, light);
                vtx(p, vc, x, oy1, oz1, 1f, 1f, nx, 0f, 0f, light);
                vtx(p, vc, x, iy1, iz1, 0f, 1f, nx, 0f, 0f, light);
            } else {
                vtx(p, vc, x, iy0, iz0, 0f, 0f, nx, 0f, 0f, light);
                vtx(p, vc, x, iy1, iz1, 0f, 1f, nx, 0f, 0f, light);
                vtx(p, vc, x, oy1, oz1, 1f, 1f, nx, 0f, 0f, light);
                vtx(p, vc, x, oy0, oz0, 1f, 0f, nx, 0f, 0f, light);
            }
        }
    }

    /** 沿 X 的圆盘（朝 +X / -X），圆在 YZ 平面 */
    private static void capX(PoseStack.Pose p, VertexConsumer vc, float x, float yc, float r,
                             float dirSign, int light) {
        capXn(p, vc, x, yc, r, dirSign, SIDES, light);
    }

    /** 指定分段数的 X 向端盖。横杆末端给 8 段 = 八角盖 */
    static void capXn(PoseStack.Pose p, VertexConsumer vc, float x, float yc, float r,
                      float dirSign, int sides, int light) {
        float nx = dirSign;
        for (int i = 0; i < sides; i++) {
            double a0 = i * 2.0 * Math.PI / sides;
            double a1 = (i + 1) * 2.0 * Math.PI / sides;
            float c0 = (float) Math.cos(a0), s0 = (float) Math.sin(a0);
            float c1 = (float) Math.cos(a1), s1 = (float) Math.sin(a1);
            float ay = yc + r * c0, az = r * s0;
            float by = yc + r * c1, bz = r * s1;
            if (dirSign > 0) {
                vtx(p, vc, x, yc, 0f, 0.5f, 0.5f, nx, 0f, 0f, light);
                vtx(p, vc, x, ay, az, 0.5f + c0 * 0.5f, 0.5f + s0 * 0.5f, nx, 0f, 0f, light);
                vtx(p, vc, x, by, bz, 0.5f + c1 * 0.5f, 0.5f + s1 * 0.5f, nx, 0f, 0f, light);
                vtx(p, vc, x, by, bz, 0.5f + c1 * 0.5f, 0.5f + s1 * 0.5f, nx, 0f, 0f, light);
            } else {
                vtx(p, vc, x, yc, 0f, 0.5f, 0.5f, nx, 0f, 0f, light);
                vtx(p, vc, x, by, bz, 0.5f + c1 * 0.5f, 0.5f + s1 * 0.5f, nx, 0f, 0f, light);
                vtx(p, vc, x, ay, az, 0.5f + c0 * 0.5f, 0.5f + s0 * 0.5f, nx, 0f, 0f, light);
                vtx(p, vc, x, ay, az, 0.5f + c0 * 0.5f, 0.5f + s0 * 0.5f, nx, 0f, 0f, light);
            }
        }
    }

    /**
      * 横杆上的一块可选标志牌（目前是「违法抓拍」）。
      * <p>
      * 固定方式照抄灯箱那套：竖杆贴在横杆 +Z 面 → 圆形扣件套在横杆上 → 牌子贴在竖杆外侧。
      * 差别只在尺寸和内容：牌子高度取灯箱的一半
      * （LAMP_HEIGHT × LAMP_SCALE × 0.5），宽高比照贴图原始 196:246 走，图片不会被拉变形。
     */
    /** 灯杆上的「标志牌」（圆/正三角/倒三角/八角）：同路牌挂法，竖杆 + 扣件 + 按图标形状生成的牌体 */
    private static void drawRoundSign(PoseStack pose, MultiBufferSource buf,
                                      TrafficLightBlockEntity be, int i, int len, int light) {
        float cx = -(TrafficLightBlockEntity.SLOT_X_BASE + i) + roundSignOffsetX(be, i, len);
        float centerY = TrafficLightBlockEntity.ARM_Y;
        float radius = armRadiusAt(i, len);
        // 先确定本槽图标（决定轮廓形状与高度）
        int icon = be.getSlotRoundIcon(i);
        SignFlagLibrary.Entry e = SignFlagLibrary.at(icon);
        int shape = e == null ? 0 : e.shape;
        if (e == null) icon = SignFlagLibrary.firstOfShape(0);
        // 竖杆 + 扣件：与牌体背面同款金属材质（metal.png，自带 metal_n 法线 + metal_s PBR）
        VertexConsumer vcM = buf.getBuffer(cutout(PLATE_METAL_TEX));
        final float barHalfW = 0.050f;
        final float barHalfT = 0.0125f;
        // 与地面道路标牌方块同尺寸（半宽 PLATE_HALF_W = 0.5625，牌体直径约 1.125 格）
        final float halfW = RoadSignRenderer.PLATE_HALF_W;
        final float halfT = 0.015f;
        float collarR = radius * 1.35f;
        float zCenter = Math.max(radius + barHalfT * 2f + halfT, collarR + halfT + 0.008f);
        float zBack = zCenter - 0.0006f;   // 使正面 z = zBack + THICK = zCenter + 0.015，与路名牌正面（zCenter + halfT）齐平，远离横杆/扣件避免光影吃 AO
        // 背部竖杆：紧贴牌体背面，高度按该标志轮廓实际 y 范围（三角牌就只有三角那么高）
        float top = centerY + halfW, bot = centerY - halfW;
        float[] yr = RoadSignShapes.iconYRange(icon);
        if (yr != null) {
            top = centerY + yr[1] * 2f * halfW;
            bot = centerY + yr[0] * 2f * halfW;
        }
        pose.pushPose();
        pose.translate(cx, 0f, zBack - barHalfT);
        boxLit(pose.last(), vcM, -barHalfW, bot, -barHalfT, barHalfW, top, barHalfT, 0f, 0f, 1f, light);
        pose.popPose();
        // 扣件套在横杆上（同 drawSignPlate）
        final float collarHalf = 0.085f;
        pose.pushPose();
        pose.translate(cx, centerY, 0f);
        coneX(pose.last(), vcM, -collarHalf, collarHalf, 0f, collarR, collarR, light);
        ringX(pose.last(), vcM, -collarHalf, 0f, radius, collarR, -1f, light);
        ringX(pose.last(), vcM, collarHalf, 0f, radius, collarR, 1f, light);
        pose.popPose();
        pose.pushPose();
        pose.translate(cx, 0f, 0f);
        RoadSignShapes.renderPlate(pose, buf, light, shape, icon, centerY, zBack, halfW, be, i);
        pose.popPose();
    }

    /** 连续圆形标牌按整段中心向左右均匀错开，保持吊架在原槽位，避免直径 1.125 大于槽距 1 造成重叠。 */
    private static float roundSignOffsetX(TrafficLightBlockEntity be, int i, int len) {
        int start = i, end = i;
        while (start > 0 && be.getSlot(start - 1) == TrafficLightBlockEntity.SLOT_ROUND) start--;
        while (end + 1 < len && be.getSlot(end + 1) == TrafficLightBlockEntity.SLOT_ROUND) end++;
        int n = end - start + 1;
        if (n <= 1) return 0f;
        float extra = RoadSignRenderer.PLATE_HALF_W * 2f - 1f + 0.08f;
        return -((i - start) - (n - 1) * .5f) * extra;
    }

    private static void drawSignPlate(PoseStack pose, MultiBufferSource buf, TrafficLightBlockEntity be,
                                      int i, int len, int light) {
        float cx = -(TrafficLightBlockEntity.SLOT_X_BASE + i);
        float scaledH = TrafficLightBlockEntity.LAMP_HEIGHT * TrafficLightBlockEntity.LAMP_SCALE;
        float plateH = scaledH * 0.5f;               // 灯箱高度的一半
        float plateW = plateH * (196f / 246f);       // 贴图原始比例，避免拉伸
        float centerY = TrafficLightBlockEntity.ARM_Y;
        float radius = armRadiusAt(i, len);

        VertexConsumer vcM = buf.getBuffer(cutout(AGED_TEX));
        VertexConsumer vcInner = buf.getBuffer(cutout(LAMP_INNER_TEX));
        VertexConsumer vcOff = buf.getBuffer(cutout(OFF_LAMP_TEX));

        final float barHalfW = 0.050f;
        final float barHalfT = 0.0125f;
        float barZ = radius + barHalfT;
        float top = centerY + plateH * 0.5f;
        float bot = centerY - plateH * 0.5f;

        // 竖杆（和灯箱同一套）
        pose.pushPose();
        pose.translate(cx, 0f, barZ);
        boxLit(pose.last(), vcM, -barHalfW, bot, -barHalfT, barHalfW, top, barHalfT, 0f, 0f, 1f, light);
        pose.popPose();

        // 圆形扣件套在横杆上
        float collarR = radius * 1.35f;
        final float collarHalf = 0.085f;
        pose.pushPose();
        pose.translate(cx, centerY, 0f);
        coneX(pose.last(), vcM, -collarHalf, collarHalf, 0f, collarR, collarR, light);
        ringX(pose.last(), vcM, -collarHalf, 0f, radius, collarR, -1f, light);
        ringX(pose.last(), vcM, collarHalf, 0f, radius, collarR, 1f, light);
        pose.popPose();

        // 牌体：厚度 0.03（半厚 0.015）—— 大路牌板面的薄层在 Z≈±0.014~0.021，
        // 这里取它的一半左右，贴着横杆看不会鼓出一大块。
        // 侧/背面用大路牌同款 metal.png（同目录有 metal_n / metal_s，法线与 PBR 一致）。
        final float halfT = 0.015f;
        // 牌背面必须让开扣件：扣件外径是 radius×1.35，比 radius+2×barHalfT 更大，
        // 不让开就会从牌面里穿出来（用户看到的就是「扣件穿模」）。
        float zCenter = Math.max(radius + barHalfT * 2f + halfT, collarR + halfT + 0.008f);
        pose.pushPose();
        pose.translate(cx, centerY, zCenter);

        VertexConsumer vcPlate = buf.getBuffer(cutout(PLATE_METAL_TEX));
        // 用「不画 +Z 面」的版本：正面整块留给下面的贴图片。
        // 之前用 boxLit 画满 6 个面，它的 +Z 面和贴图片深度几乎相同，
        // 两片互相抢深度缓冲 —— 贴在牌子上看就是一格一格的闪烁。
        boxLitNoFront(pose.last(), vcPlate,
                -plateW * 0.5f, -plateH * 0.5f, -halfT,
                plateW * 0.5f, plateH * 0.5f, halfT,
                light);

        VertexConsumer vcP = buf.getBuffer(RenderType.entityCutoutNoCull(PlateFinish.face(be, i, PLATE_TEX)));
        float zFace = halfT;                        // 正好补在盒子缺掉的那个面上，不重合
        float x0 = -plateW * 0.5f, x1 = plateW * 0.5f;
        float y0 = -plateH * 0.5f, y1 = plateH * 0.5f;
        // 逆时针（从 +Z 看）：左下 → 右下 → 右上 → 左上；v 反着给，图才是正的
        vtx(pose.last(), vcP, x0, y0, zFace, 0f, 1f, 0f, 0f, 1f, light);
        vtx(pose.last(), vcP, x1, y0, zFace, 1f, 1f, 0f, 0f, 1f, light);
        vtx(pose.last(), vcP, x1, y1, zFace, 1f, 0f, 0f, 0f, 1f, light);
        vtx(pose.last(), vcP, x0, y1, zFace, 0f, 0f, 0f, 0f, 1f, light);
        pose.popPose();
    }

    /**
      * 和 {@link #boxLit} 一样，但跳过 +Z 那一面。
      * <p>
      * 那一面留给单独一片贴图（标志牌正面图案）。如果盒子也画 +Z 面，两片几乎同深度，
      * 会互相抢深度缓冲 —— 表现出来就是牌面一格一格地闪。
     */
    /** 路名牌贴图缓存：内容签名 → 已上传的纹理 */
    private static final java.util.Map<String, ResourceLocation> ROAD_TEX = new java.util.HashMap<>();

    /**
      * 「补算灯杆路名」的全局节流（见 {@link #ensureLoadedThrottled()}）。
     */
    private static final long ENSURE_RETRY_MS = 500L;
    private static long lastEnsureAt;

    /**
      * 灯杆路名取不到时，绝不能每帧都去 ensureLoaded()。
      * <p>
      * 实测证据（docs/test-evidence/2026-12-12-2.log）：
      * 「路网按世界匹配成功」在 12 分钟里刷了 2001 条，其中
      * 1990 条来自 Render thread、只有 11 条来自 Server thread，
      * 相邻两条的间隔中位数 33ms（1784/2000 条 ≤60ms）—— 正好是「每帧一次」。
      * <p>
      * 真因就是 {@link #roadNameTexture} 里那一行：灯杆的路名没手填时 cn/en 为空串，
      * 于是每一帧、每一根灯杆都要先调用一次 ensureLoaded
      * （→ SignContent.findDataFile 的 Files.walk 目录遍历），
      * 之后才轮到查 ROAD_TEX 贴图缓存。一个路口四五根灯杆 ⇒ 每帧几十趟目录遍历。
      * <p>
      * 改成全局 500ms 最多尝试一次：缓存命中路径完全不碰文件系统；
      * 而「路网异步读完 → 牌面自己补上路名」只需要最多晚 500ms，肉眼无感。
     */
    private static void ensureLoadedThrottled() {
        long now = System.currentTimeMillis();
        if (now - lastEnsureAt < ENSURE_RETRY_MS) return;
        lastEnsureAt = now;
        SignDataProvider.ensureLoaded();
    }

    /**
      * 灯杆路名牌（宽 2.7 / 高 1 格）。
      * <p>
      * 挂法和「违法抓拍」那块完全一样：1 根竖杆 + 1 个扣件，没有底座。
      * 区别是牌面不是静态贴图 —— 它按当前路名和方向现场画一张
      * （{@link com.hzy.lupai.render.RoadNamePainter}），再上传成纹理并缓存；
      * 路名/方向/自定义方向图都没变就直接复用，不会每帧重画。
     */
    private static void drawRoadNamePlate(PoseStack pose, MultiBufferSource buf,
                                          TrafficLightBlockEntity be, int i, int len, int light) {
        // 原设计 2.7 × 1.0 格，整体缩到 0.95 倍 → 2.565 × 0.95
        final float plateW = 2.7f * 0.95f, plateH = 1.0f * 0.95f;
        float halfW = plateW * 0.5f, halfH = plateH * 0.5f;
        final float halfT = 0.015f;
        float cx = -(TrafficLightBlockEntity.SLOT_X_BASE + i);
        float centerY = TrafficLightBlockEntity.ARM_Y;
        float radius = armRadiusAt(i, len);
        final float barHalfT = 0.0125f;

        VertexConsumer vcM = buf.getBuffer(cutout(AGED_TEX));
        VertexConsumer vcInner = buf.getBuffer(cutout(LAMP_INNER_TEX));
        VertexConsumer vcOff = buf.getBuffer(cutout(OFF_LAMP_TEX));

        // 竖杆
        pose.pushPose();
        pose.translate(cx, 0f, radius + barHalfT);
        boxLit(pose.last(), vcM, -0.050f, centerY - halfH, -barHalfT,
                0.050f, centerY + halfH, barHalfT, 0f, 0f, 1f, light);
        pose.popPose();

        // 圆形扣件
        float collarR = radius * 1.35f;
        final float collarHalf = 0.085f;
        pose.pushPose();
        pose.translate(cx, centerY, 0f);
        coneX(pose.last(), vcM, -collarHalf, collarHalf, 0f, collarR, collarR, light);
        ringX(pose.last(), vcM, -collarHalf, 0f, radius, collarR, -1f, light);
        ringX(pose.last(), vcM, collarHalf, 0f, radius, collarR, 1f, light);
        pose.popPose();

        // 牌体 + 正面贴图
        ResourceLocation tex = PlateFinish.face(be, i, roadNameTexture(be));
        pose.pushPose();
        // 同上：牌背面让开扣件外径，避免扣件从牌面穿出
        pose.translate(cx, centerY,
                Math.max(radius + barHalfT * 2f + halfT, collarR + halfT + 0.008f));
        // 牌体侧/背面用大路牌同款 metal.png —— 同目录有 metal_n / metal_s，
        // MC 会按同名自动加载，所以法线和 LabPBR 反射都和大路牌一致。
        VertexConsumer vcPlate = buf.getBuffer(cutout(PLATE_METAL_TEX));
        boxLitNoFront(pose.last(), vcPlate, -halfW, -halfH, -halfT, halfW, halfH, halfT, light);
        if (tex != null) {
            VertexConsumer vcP = buf.getBuffer(RenderType.entityCutoutNoCull(tex));
            float zFace = halfT;
            vtx(pose.last(), vcP, -halfW, -halfH, zFace, 0f, 1f, 0f, 0f, 1f, light);
            vtx(pose.last(), vcP, halfW, -halfH, zFace, 1f, 1f, 0f, 0f, 1f, light);
            vtx(pose.last(), vcP, halfW, halfH, zFace, 1f, 0f, 0f, 0f, 1f, light);
            vtx(pose.last(), vcP, -halfW, halfH, zFace, 0f, 0f, 0f, 0f, 1f, light);
        }
        pose.popPose();
    }

    /** 路名牌贴图：路名/方向/自定义图都没变就复用上次那张 */
    private static ResourceLocation roadNameTexture(TrafficLightBlockEntity be) {
        // 方向要取「玩家面对的方向」，不是方块朝向：
        // 放置时 FACING = getHorizontalDirection().getOpposite()，即方块是面向玩家的，
        // 所以牌面朝向和玩家朝向正好差 180°。用 getFacing() 直接取会让「面朝北看牌子、
        // 牌子写着南」—— 也就是之前的方向反了。这里 +2 转回来。
        int dir = (be.getFacing() + 2) & 3;
        String cn = be.getRoadCn();
        String en = be.getRoadEn();

        // 没手填就自动取：灯杆牌用自己的语义（和小路牌相反）。
        // 灯杆牌是顺着道路走向挂的 —— 牌面朝哪个方向就显示那个方向的本路名；
        // 而小路牌是侧立的，朝南北时取的是东西向那条路。之前这里错用了 smallAt。
        //
        // 这里以前是 `... && SignDataProvider.ensureLoaded()` —— 每帧每根灯杆都会
        // 先做一遍路网目录遍历（它跑在 ROAD_TEX 缓存检查之前）。
        // 现在改成：先用节流函数决定「这一轮要不要尝试补数据」，再看 isReady() 取路名。
        // 灯杆平时（路网已就绪）走的还是纯内存路径，一次文件系统都不碰。
        if (cn.isEmpty() && en.isEmpty()) {
            ensureLoadedThrottled();
            if (com.hzy.lupai.data.SignContent.isReady()) {
                var s = com.hzy.lupai.data.SignContent.roadNameAt(
                        be.getBlockPos().getX() + 0.5, be.getBlockPos().getZ() + 0.5, dir);
                if (s != null) {
                    cn = s.cn == null ? "" : s.cn;
                    en = s.en == null ? "" : s.en;
                }
            }
        }

        // 和小路牌同一条规则：一律不写「辅道 / 辅路」，英文也不写 Aux.
        cn = SignDataProvider.stripAux(cn);
        en = SignDataProvider.stripAuxEn(en);

        // 自定义方向图：海报库里的文件名，空 = 自动（箭头或彩蛋）
        final String dirName = be.getDirImage();
        final String kCn = cn;
        final String kEn = en;
        // 数据加载状态也进 key：路网是异步读的，第一帧没数据算出来的「未知道路」不能一直缓存着
        String key = dir + "|" + kCn + "|" + kEn + "|" + dirName
                + "|r" + com.hzy.lupai.data.SignContent.isReady();
        ResourceLocation cached = ROAD_TEX.get(key);
        if (cached != null) return cached;
        try {
            java.awt.Font f = SignDataProvider.fontFor("");
            java.awt.image.BufferedImage override = null;
            if (!dirName.isEmpty()) {
                var e = com.hzy.lupai.poster.PosterLibrary.byName(dirName);
                if (e != null) {
                    override = com.hzy.lupai.poster.PosterLibrary.full(e.index);
                }
            }
            java.awt.image.BufferedImage img = com.hzy.lupai.render.RoadNamePainter
                    .paint(f, f, dir, kCn, kEn, override);
            ResourceLocation loc = SignRenderer.uploadPublic("roadplate_" + key.hashCode(), img);
            ROAD_TEX.put(key, loc);
            return loc;
        } catch (Throwable t) {
            com.hzy.lupai.Lupai.LOG.error("[lupai] 路名牌贴图生成失败", t);
            return null;
        }
    }

    private static void boxLitNoFront(PoseStack.Pose p, VertexConsumer vc,
                                      float x0, float y0, float z0, float x1, float y1, float z1,
                                      int light) {
        // 背面 -Z
        quadLit(p, vc, x1, y0, z0, x0, y0, z0, x0, y1, z0, x1, y1, z0, 0f, 0f, -1f, light);
        // 左面 -X
        quadLit(p, vc, x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0, -1f, 0f, 0f, light);
        // 右面 +X
        quadLit(p, vc, x1, y0, z1, x1, y0, z0, x1, y1, z0, x1, y1, z1, 1f, 0f, 0f, light);
        // 顶面 +Y
        quadLit(p, vc, x0, y1, z1, x1, y1, z1, x1, y1, z0, x0, y1, z0, 0f, 1f, 0f, light);
        // 底面 -Y
        quadLit(p, vc, x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1, 0f, -1f, 0f, light);
    }

    /** 轴对齐盒子（6 个面），法线给一个近似方向 */
    private static void boxLit(PoseStack.Pose p, VertexConsumer vc,
                               float x0, float y0, float z0, float x1, float y1, float z1,
                               float nx, float ny, float nz, int light) {
        quadLit(p, vc, x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1, 0f, 0f, 1f, light);
        quadLit(p, vc, x1, y0, z0, x0, y0, z0, x0, y1, z0, x1, y1, z0, 0f, 0f, -1f, light);
        quadLit(p, vc, x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0, -1f, 0f, 0f, light);
        quadLit(p, vc, x1, y0, z1, x1, y0, z0, x1, y1, z0, x1, y1, z1, 1f, 0f, 0f, light);
        quadLit(p, vc, x0, y1, z1, x1, y1, z1, x1, y1, z0, x0, y1, z0, 0f, 1f, 0f, light);
        quadLit(p, vc, x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1, 0f, -1f, 0f, light);
    }

    private static void quadLit(PoseStack.Pose p, VertexConsumer vc,
                                float ax, float ay, float az, float bx, float by, float bz,
                                float cx, float cy, float cz, float dx, float dy, float dz,
                                float nx, float ny, float nz, int light) {
        vtx(p, vc, ax, ay, az, 0f, 0f, nx, ny, nz, light);
        vtx(p, vc, bx, by, bz, 1f, 0f, nx, ny, nz, light);
        vtx(p, vc, cx, cy, cz, 1f, 1f, nx, ny, nz, light);
        vtx(p, vc, dx, dy, dz, 0f, 1f, nx, ny, nz, light);
    }

    /** 沿 Z 的圆台侧面（喇叭口），用来做灯罩内壁；法线统一朝 +Z（朝观察者） */
    private static void coneZ(PoseStack.Pose p, VertexConsumer vc,
                              float z0, float z1, float xc, float yc,
                              float rx0, float ry0, float rx1, float ry1,
                              int sides, int light) {
        for (int i = 0; i < sides; i++) {
            double a0 = i * 2.0 * Math.PI / sides;
            double a1 = (i + 1) * 2.0 * Math.PI / sides;
            float c0 = (float) Math.cos(a0), s0 = (float) Math.sin(a0);
            float c1 = (float) Math.cos(a1), s1 = (float) Math.sin(a1);
            vtx(p, vc, xc + rx0 * c0, yc + ry0 * s0, z0, 0f, 0f, 0f, 0f, 1f, light);
            vtx(p, vc, xc + rx0 * c1, yc + ry0 * s1, z0, 1f, 0f, 0f, 0f, 1f, light);
            vtx(p, vc, xc + rx1 * c1, yc + ry1 * s1, z1, 1f, 1f, 0f, 0f, 1f, light);
            vtx(p, vc, xc + rx1 * c0, yc + ry1 * s0, z1, 0f, 1f, 0f, 0f, 1f, light);
        }
    }

    /**
      * 面向 +Z 的整块面片，UV 铺满 0..1 —— 灯面点阵贴图专用。
      * <p>
      * 用面片而不是 OBJ，是因为 lamp_*.obj 的 vt 只有一条 (0,1)，贴图根本贴不上去。
     */
    private static void faceZ(PoseStack.Pose p, VertexConsumer vc, float z,
                              float x0, float y0, float x1, float y1,
                              int[] c, int light) {
        faceZ(p, vc, z, x0, y0, x1, y1, 0f, 1f, 1f, 0f, c, light);
    }

    /** 带 UV 子区域的版本（图集用）：u0/v0 是左上角，u1/v1 是右下角 */
    private static void faceZ(PoseStack.Pose p, VertexConsumer vc, float z,
                              float x0, float y0, float x1, float y1,
                              float u0, float v0, float u1, float v1,
                              int[] c, int light) {
        float r = c[0] / 255f, g = c[1] / 255f, b = c[2] / 255f;
        vtxC(p, vc, x0, y0, z, u0, v1, r, g, b, 1f, 0f, 0f, 1f, light);
        vtxC(p, vc, x1, y0, z, u1, v1, r, g, b, 1f, 0f, 0f, 1f, light);
        vtxC(p, vc, x1, y1, z, u1, v0, r, g, b, 1f, 0f, 0f, 1f, light);
        vtxC(p, vc, x0, y1, z, u0, v0, r, g, b, 1f, 0f, 0f, 1f, light);
    }

    private static void vtxC(PoseStack.Pose p, VertexConsumer vc,
                             float x, float y, float z, float u, float v,
                             float r, float g, float b, float a,
                             float nx, float ny, float nz, int light) {
        vc.vertex(p.pose(), x, y, z)
                .color(r, g, b, a)
                .uv(u, v)
                .overlayCoords(OverlayTexture.NO_OVERLAY)
                .uv2(light)
                .normal(p.normal(), nx, ny, nz)
                .endVertex();
    }

    private static void vtx(PoseStack.Pose p, VertexConsumer vc,
                            float x, float y, float z, float u, float v,
                            float nx, float ny, float nz, int light) {
        vc.vertex(p.pose(), x, y, z)
                .color(1f, 1f, 1f, 1f)
                .uv(u, v)
                .overlayCoords(OverlayTexture.NO_OVERLAY)
                .uv2(light)
                .normal(p.normal(), nx, ny, nz)
                .endVertex();
    }
}
