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
 * <b>主杆直接用大路牌的模型</b>：{@code pole.obj} 是从 {@code big.obj} 里裁出来的 ——
 * 底座 + 柱身 + 中间那根横档的转接头，牌面和上下两根横档都删掉了，柱子顶在 8.9。
 * 所以主杆的形状、UV、贴图（metal.png）和路牌完全一致。
 * <p>
 * 横杆从转接头末端（X = -0.75）接着往外伸，半径从 {@code 0.30} 线性收到 {@code 0.20}。
 * 挂件（红绿灯）竖直挂在横杆上：背面贴着横杆表面，贴的深度按该格处的实际半径算，
 * 不会陷进去也不会浮空。
 */
public class TrafficLightRenderer implements BlockEntityRenderer<TrafficLightBlockEntity> {

    /** 圆柱分段数。16 段在半影下能看出棱，提到 32 段 */
    private static final int SIDES = 32;

    /** 白边宽度 / 厚度 */
    private static final float FRAME_BW = 0.055f;
    private static final float FRAME_T = 0.020f;

    private static ObjModel poleModel;
    private static ObjModel bodyModel;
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
     * albedo 是带噪点和污渍的白（做旧感），同目录 {@code light_lamp_s.png} 的 A 通道给满，
     * 光影（Oculus/Iris 走 LabPBR）会把整个灯面当<b>自发光</b>处理 —— 这才是亮度够的根因；
     * 光靠 uv2 给 FULL_BRIGHT 不够，那只是「被照亮」，不会被当成光源。
     * 必须是<b>静态文件</b>才能配 _s：动态贴图（DynamicTexture）没有同名 _s 可查。
     */
    private static final ResourceLocation LAMP_TEX =
            new ResourceLocation(Lupai.MOD_ID, "textures/sign/light_lamp.png");
    /**
     * 箭头灯面专用：<b>纯白无噪点</b> + 同样带 _s 自发光。
     * <p>
     * 箭头比圆灯小得多，做旧贴图的随机暗点会让箭头边缘发毛、辨识度明显变低，
     * 所以箭头灯（左转 / 直行 / 右转）用这张干净的纯白；圆形灯（full）继续用 {@link #LAMP_TEX}。
     */
    private static final ResourceLocation ARROW_TEX =
            new ResourceLocation(Lupai.MOD_ID, "textures/sign/light_arrow.png");
    /**
     * 灭灯时那块反光片：PBR + 半透明。
     * 同目录带 {@code _s}（LabPBR：G=26 很光滑 → 强反射，B=0 非金属，A=0 不自发光）
     * 和 {@code _n}（平法线），光影会把这块渲染成光滑的暗玻璃而不是一片死黑。
     */
    private static final ResourceLocation OFF_LAMP_TEX =
            new ResourceLocation(Lupai.MOD_ID, "textures/sign/light_off.png");
    /**
     * 横杆 / 竖杆 / 扣件专用贴图。
     * <p>
     * 和 metal.png 像素完全一样，但<b>故意不带 _s / _n</b>：带了的话光影会按 LabPBR
     * 把它当金属（metalness 由 _s 的 G 通道决定），纯金属的漫反射被乘 0，
     * 而横杆在 8.5 米高、玩家只能看到朝下的面 —— 天空光和太阳光都照不到，直接纯黑。
     * 不带 _s 就走默认电介质，漫反射正常。
     */
    /**
     * 交通灯杆件专用贴图：做旧金属（主杆、横杆、扣件、竖杆都用它）。
     * <p>
     * 和路牌共用的 metal.png 分开，是因为路牌那边是崭新招牌，交通杆要带点风吹日晒的痕迹。
     * 故意<b>不带 _s / _n</b>：带了的话光影会按 LabPBR 判成纯金属，漫反射被乘 0，
     * 而横杆在 8.5 米高、玩家只能看到朝下的面 —— 天空光和太阳光都照不到，直接纯黑。
     */
    private static final ResourceLocation AGED_TEX =
            new ResourceLocation(Lupai.MOD_ID, "textures/sign/metal_aged.png");

    public TrafficLightRenderer(BlockEntityRendererProvider.Context ctx) {
    }

    private static void ensureModels() {
        if (modelsTried) return;
        modelsTried = true;
        poleModel = loadTraffic("/assets/lupai/models/traffic/pole.obj");
        bodyModel = loadTraffic("/assets/lupai/models/traffic/light_body.obj");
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
        ensureModels();
        // 登记到 LOD 索引：区块卸载、方块实体对象没了之后，远处由 TrafficLightLodRenderer 画粗模
        TrafficLightLodRenderer.remember(be);

        // ---- 远景 LOD：视距内画完整模型，视距外交给粗模（和 SignRenderer 同一套口径）
        double dist;
        {
            var mc = Minecraft.getInstance();
            BlockPos bp = be.getBlockPos();
            double px = mc.player == null ? bp.getX() : mc.player.getX();
            double pz = mc.player == null ? bp.getZ() : mc.player.getZ();
            double dx = (bp.getX() + 0.5) - px;
            double dz = (bp.getZ() + 0.5) - pz;
            dist = Math.sqrt(dx * dx + dz * dz);
        }
        double highDist = SignRenderer.zoomedIn()
                ? SignRenderer.viewDistanceBlocks() * 4.0
                : SignRenderer.viewDistanceBlocks();
        if (dist > highDist) return;   // 超视距：粗模接管

        int facing = be.getFacing();
        int len = be.getArmLength();

        pose.pushPose();
        // 与路牌模型同一套对齐：先挪到方块中心，再按朝向转
        pose.translate(0.5, 0.0, 0.5);
        pose.mulPose(Axis.YP.rotationDegrees(180f - facing * 90f));

        PoseStack.Pose p = pose.last();

        // ---- 主杆：大路牌裁出来的模型，用大路牌的金属贴图
        if (poleModel != null) {
            poleModel.render(pose, buf, 1.0f, light, m -> AGED_TEX);
        }

        // ---- 封口：柱顶（八角柱半径 0.22，柱顶压到 8.90）—— 顶盖也用八角，和柱身棱对得上
        VertexConsumer vcPole = buf.getBuffer(RenderType.entityCutoutNoCull(AGED_TEX));
        capYn(p, vcPole, 8.90f, 0.22f, 1f, 8, light);

        // ---- 横杆：从接头右端（+0.58）穿进去，穿过接头和主杆，再从接头左端往外伸 len 格
        // pole.obj 里已经烘进了 big.obj 在 Y=8.5 处的整段接头（横档 + 两侧加强板 + 环箍），
        // 所以这里只画横杆本体。
        VertexConsumer vc = buf.getBuffer(RenderType.entityCutoutNoCull(AGED_TEX));
        float x0 = JOINT_RIGHT_X;                                    // +0.58
        float x1 = -len + TrafficLightBlockEntity.ARM_ROOT_X;        // -(len+1.31)
        coneX(p, vc, x0, x1, TrafficLightBlockEntity.ARM_Y,
                TrafficLightBlockEntity.ARM_RADIUS_ROOT,
                TrafficLightBlockEntity.ARM_RADIUS_TIP, light);
        // 两端都要封盖：之前只封了远端，柱子背面那端（+X）是敞口的，能看到管内
        capXn(p, vc, x0, TrafficLightBlockEntity.ARM_Y,
                TrafficLightBlockEntity.ARM_RADIUS_ROOT, 1f, 8, light);
        capXn(p, vc, x1, TrafficLightBlockEntity.ARM_Y,
                TrafficLightBlockEntity.ARM_RADIUS_TIP, -1f, 8, light);

        // ---- 每格挂载位（红绿灯 / 交通标志）。初始全空 = 就是一条光横杆。
        for (int i = 0; i < len; i++) {
            int kind = be.getSlot(i);
            if (kind == TrafficLightBlockEntity.SLOT_EMPTY) continue;
            drawSlot(pose, buf, be, i, len, kind, light);
        }

        pose.popPose();
    }

    @Override
    public boolean shouldRenderOffScreen(TrafficLightBlockEntity be) {
        // ⚠ 必须是 false。返回 true 会让视锥外的方块实体也提交渲染，
        // 配合下面的 getViewDistance 会把远处的灯箱全部画进缓冲 —— 这是掉帧的主要原因之一。
        return false;
    }

    @Override
    public int getViewDistance() {
        // 灯箱模型本身有 1600+ 面，每个方块最多 9 个槽位，视距开太大开销是平方级增长。
        // 96 格足够看清路口，再远就只是几个像素了。
        return 96;
    }

    // ------------------------------------------------------------------ 挂载件

    /** 接头段在 +X 侧的端面（big.obj Y=8.5 处横档接头的外缘） */
    private static final float JOINT_RIGHT_X = 0.58f;

    /** 横杆在第 i 格处的半径（线性过渡，和渲染用的是同一个公式） */
    private static float armRadiusAt(int i, int len) {
        float total = Math.max(1e-4f, JOINT_RIGHT_X - TrafficLightBlockEntity.ARM_ROOT_X + len);
        float t = (JOINT_RIGHT_X + TrafficLightBlockEntity.SLOT_X_BASE + i) / total;
        t = Math.max(0.0f, Math.min(1.0f, t));
        return TrafficLightBlockEntity.ARM_RADIUS_ROOT
                + (TrafficLightBlockEntity.ARM_RADIUS_TIP - TrafficLightBlockEntity.ARM_RADIUS_ROOT) * t;
    }

    /**
     * 是否用高细节模型。
     * <p>
     * ⚠ 阈值必须跟玩家视距走，不能写死一个 48 之类的小值 ——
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

    private static void drawSlot(PoseStack pose, MultiBufferSource buf, TrafficLightBlockEntity be,
                                 int i, int len, int kind, int light) {
        if (bodyModel == null) return;
        String type = lampType(kind);
        if (type == null) return;   // 交通标志等型号还没接

        float cx = -(TrafficLightBlockEntity.SLOT_X_BASE + i);
        float scale = TrafficLightBlockEntity.LAMP_SCALE;
        float scaledH = TrafficLightBlockEntity.LAMP_HEIGHT * scale;
        float centerY = TrafficLightBlockEntity.ARM_Y;

        float radius = armRadiusAt(i, len);
        // 灯箱模型后半深（原模型 Z 最小 -0.110）× 缩放
        float backHalf = (TrafficLightBlockEntity.LAMP_MODEL_Z_CENTER - (-0.110f)) * scale;

        VertexConsumer vcM = buf.getBuffer(RenderType.entityCutoutNoCull(AGED_TEX));

        // ---- 灯箱背后那根竖杆：薄长方杆（宽 0.10、厚 0.025），高度就是灯箱高度
        final float barHalfW = 0.050f;    // X 半宽
        final float barHalfT = 0.0125f;   // Z 半厚（薄）
        // 灯箱、竖杆挂在横杆的 +Z 侧（模型正面朝 +Z）
        float barZ = radius + barHalfT;
        float barTop = centerY + scaledH * 0.5f, barBot = centerY - scaledH * 0.5f;
        pose.pushPose();
        pose.translate(cx, 0f, barZ);
        boxLit(pose.last(), vcM,
                -barHalfW, barBot, -barHalfT,
                barHalfW, barTop, barHalfT,
                0f, 0f, 1f, light);
        pose.popPose();

        // ---- 圆形扣件：套在横杆上的短环。
        //      侧面用 coneX，两端必须补<b>环形</b>端盖 —— 只画侧面就是一张没厚度的纸片。
        float collarR = radius * 1.35f;
        final float collarHalf = 0.085f;
        pose.pushPose();
        pose.translate(cx, centerY, 0f);
        coneX(pose.last(), vcM, -collarHalf, collarHalf, 0f, collarR, collarR, light);
        ringX(pose.last(), vcM, -collarHalf, 0f, radius, collarR, -1f, light);
        ringX(pose.last(), vcM, collarHalf, 0f, radius, collarR, 1f, light);
        pose.popPose();

        // ---- 灯箱：贴在竖杆外侧（+Z，模型正面朝这一侧）
        float zCenterWorld = radius + barHalfT * 2f + backHalf;

        // 黑底 + 白边框<b>直接画在贴图上</b>（traffic_dark.png），用 normalizeUV=true
        // 让贴图正好铺满模型的一个面。
        // ⚠ 以前这里是「同一个模型放大 1.012 铺一遍纯白、再盖正常尺寸的黑灯箱」——
        //   那个做法根本出不来白边：白模在外侧、深度更近，直接把黑模全遮住，整个灯箱变成纯白。
        //   同心双模型做不出描边，描边只能靠贴图。
        pose.pushPose();
        pose.translate(cx, centerY, zCenterWorld);
        pose.scale(scale, scale, scale);
        pose.translate(-LAMP_CX, -LAMP_CY, -LAMP_CZ);
        float[] bb = bodyModel.bounds();          // minX,minY,minZ,maxX,maxY,maxZ
        // ---- 灯箱：用 light_body.obj 的真实模型（形状是红绿灯的样子，不能简化成盒子）
        if (lodDetailed(be)) {
            bodyModel.renderTinted(pose, buf, 1.0f,
                    TrafficLightRenderer::bodyColor, m -> light, DARK_TEX, true);
        } else {
            // 远处（LOD_DIST 之外）才退化成 1 个盒子；那个距离上灯箱只有几个像素
            VertexConsumer vcL = buf.getBuffer(RenderType.entityCutoutNoCull(DARK_TEX));
            boxLit(pose.last(), vcL, bb[0], bb[1], bb[2], bb[3], bb[4], bb[5], 0f, 0f, 1f, light);
        }

        // ---- 白色实体框架：套在灯箱外沿（4 条实心矩形）
        // 参数来自 Blockbench 里手工调好的位置（bbmodel 的 白框 元素）：
        //   X -2.97~2.85、Y -0.49~16.24、Z 1.57（像素 / 16 = 方块）
        VertexConsumer vcW = buf.getBuffer(RenderType.entityCutoutNoCull(whiteTex()));
        final float fx0 = -0.18563f, fx1 = 0.17813f;
        final float fy0 = -0.03063f, fy1 = 1.01500f;
        final float fz = 0.09813f;
        final float bw = (fy1 - fy0) * 0.032f;      // 白框宽度
        final float fw = 0.028f;                    // 白框厚度（Z 方向），做成有厚度的实体框
        // 白框用普通环境光（不是 FULL_BRIGHT）—— 它是金属件，亮度和主杆一致才像实物；
        // 之前给满亮度，白框比灯还亮，整块糊成一片。
        final int wl = light;
        // 四条边都是有厚度的盒子（boxLit 画 6 个面），不再是单张平面片
        // 上
        boxLit(pose.last(), vcW, fx0, fy1 - bw, fz, fx1, fy1, fz + fw, 0f, 0f, 1f, wl);
        // 下
        boxLit(pose.last(), vcW, fx0, fy0, fz, fx1, fy0 + bw, fz + fw, 0f, 0f, 1f, wl);
        // 左
        boxLit(pose.last(), vcW, fx0, fy0 + bw, fz, fx0 + bw, fy1 - bw, fz + fw, 0f, 0f, 1f, wl);
        // 右
        boxLit(pose.last(), vcW, fx1 - bw, fy0 + bw, fz, fx1, fy1 - bw, fz + fw, 0f, 0f, 1f, wl);

        String color = be.activeColorFor(kind);
        // ---- 灭掉的灯位也要画，否则会露出灯箱内部的空腔（看着是三个洞）。
        // 只用 1 个面片 + OFF_LAMP_TEX（带 _s 的 PBR 灰），不用整套弧面模型 ——
        // 三个灯位都上弧面模型的话是 344×3 面/灯箱，实测帧率直接掉到 6。
        VertexConsumer vcOff = buf.getBuffer(RenderType.entityCutoutNoCull(OFF_LAMP_TEX));
        for (String c : new String[]{"r", "y", "g"}) {
            if (c.equals(color)) continue;
            // ⚠ 不要用 LAMPS.get(type + "_" + c) 来判断 —— 箭头灯（left/straight/right）
            //   对应的 *_y / *_g 模型不一定存在，一旦取到 null 整个灯位就直接跳过了，
            //   表现就是「箭头灯那格完全看不到圆盘，另外两格却有」。
            //   灯位本身永远是三个，尺寸也用标准灯位（full）的，所以直接按 full 取。
            ObjModel ref = LAMPS.get("full_" + c);
            if (ref == null) continue;
            float[] b = ref.bounds();
            // 和亮的灯同一个平面（灯面模型的最大 Z），别往外浮。
            // ⚠ 用 discZ（垂直于 Z 轴，面朝观察者）而不是 capXn —— 后者是垂直于 X 轴的圆盘，
            //   摆出来方向是错的。
            final float discZ = b[5];
            final float cxLamp = (b[0] + b[3]) * 0.5f;
            final float cyLamp = (b[1] + b[4]) * 0.5f;
            // X/Y 半径分开取，盖满整个灯位。原来取 min 半径，箭头灯那种细长的就盖不住、露出灯罩内部。
            final float rxLamp = (b[3] - b[0]) * 0.5f;
            final float ryLamp = (b[4] - b[1]) * 0.5f;
            // 用 FULL_BRIGHT：灯罩凹槽里环境光基本为 0，跟着光照走的话这块灰盘会黑得跟内部一样，
            // 看起来就像「没有圆盘、直接看到灯内部」。
            discZ(pose.last(), vcOff, discZ, cxLamp, cyLamp, rxLamp, ryLamp, 16,
                    LightTexture.FULL_BRIGHT);
        }

        // 箭头灯用纯白贴图（做旧噪点会降低箭头辨识度），圆形灯用做旧白
        ResourceLocation faceTex = "full".equals(type) ? LAMP_TEX : ARROW_TEX;
        ObjModel lamp = LAMPS.get(type + "_" + color);
        if (lamp != null) {
            // ⚠ 亮的灯位也要先垫一层圆盘，用的是<b>灭灯位那套</b>（vcOff / OFF_LAMP_TEX），
            //   不再单独做一个。箭头灯是「红箭头 + 透明背景」的模型，底下不垫就透出灯箱内部。
            //   Z 必须比箭头更靠里：箭头模型的 maxZ 和 full 的不一定一样，
            //   取两者的较小值再退 0.02，保证箭头一定画在圆盘前面、不被挡住。
            ObjModel refFull = LAMPS.get("full_" + color);
            if (refFull != null) {
                float[] fb = refFull.bounds();
                float baseZ = Math.min(fb[5], lamp.bounds()[5]) - 0.02f;
                discZ(pose.last(), vcOff, baseZ,
                        (fb[0] + fb[3]) * 0.5f, (fb[1] + fb[4]) * 0.5f,
                        (fb[3] - fb[0]) * 0.5f, (fb[4] - fb[1]) * 0.5f,
                        16, LightTexture.FULL_BRIGHT);
            }
            // 灯面发光：照 MTR 的做法。
            // MTR 的 RenderSignalBase 用自家 MoreRenderLayers.getLight(tex, bool)，
            // 那个方法内部就是 MC 原生的 RenderType.entityTranslucentEmissive(ResourceLocation, boolean)
            // （SRG m_110460_）—— 贴图原样输出、完全不参与光照，才是「灯自己会亮」。
            // 配套要求：贴图必须是<b>透明底 + 纯白点</b>，emissive 下深灰底会整片发雾光。
            //
            // 灯面：只画一层不透明的 cutout（translucent 每帧排序，两层实测把帧率打到 12）。
            // 位置和灯箱共用同一个 pose，不加偏移。
            lamp.renderTinted(pose, buf, 1.0f,
                    m -> lampColor(color), m -> LightTexture.FULL_BRIGHT, faceTex, true,
                    RenderType.entityCutoutNoCull(faceTex));
        }
        pose.popPose();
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
     * 贴图本身就是近黑底 + 边缘白线（lamp_body.png），所以这里统一给满亮度系数，
     * 让贴图的对比原样出来 —— 之前按材质压暗，白边也会被一起压成灰的。
     */
    private static int[] bodyColor(String mat) {
        return new int[]{255, 255, 255};
    }

    /** 亮着的灯面颜色（eyes 渲染下原样输出，给接近满值的饱和亮色才够亮） */
    private static int[] lampColor(String c) {
        return switch (c) {
            case "y" -> new int[]{255, 232, 120};
            case "g" -> new int[]{110, 255, 160};
            default -> new int[]{255, 96, 72};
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

    // ------------------------------------------------------------------ 几何

    /** 沿 X 轴的圆台（中心轴在本地 Y=yc / Z=0），x0 → x1 */
    private static void coneX(PoseStack.Pose p, VertexConsumer vc,
                              float x0, float x1, float yc, float r0, float r1, int light) {
        // UV：圆周 u=[0,1]，沿 X 的 v 也固定 [0,1] —— 贴图是纯色，不需要重复。
        for (int i = 0; i < SIDES; i++) {
            double a0 = i * 2.0 * Math.PI / SIDES;
            double a1 = (i + 1) * 2.0 * Math.PI / SIDES;
            float c0 = (float) Math.cos(a0), s0 = (float) Math.sin(a0);
            float c1 = (float) Math.cos(a1), s1 = (float) Math.sin(a1);
            float u0 = i / (float) SIDES, u1 = (i + 1) / (float) SIDES;
            // ⚠ 顶点顺序必须是 x0 → x1 → x1 → x0（先沿轴向再绕圆周），
            //   否则三角形绕向反了，渲染器把外法线当背面翻转 → 每个面的明暗跳变，
            //   整根杆上排满「缝隙」（这就是之前那个查了很久的「横杆缝隙」）。
            vtx(p, vc, x0, yc + r0 * c0, r0 * s0, u0, 0f, 0f, c0, s0, light);
            vtx(p, vc, x1, yc + r1 * c0, r1 * s0, u0, 1f, 0f, c0, s0, light);
            vtx(p, vc, x1, yc + r1 * c1, r1 * s1, u1, 1f, 0f, c1, s1, light);
            vtx(p, vc, x0, yc + r0 * c1, r0 * s1, u1, 0f, 0f, c1, s1, light);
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
        for (int i = 0; i < sides; i++) {
            double a0 = i * 2.0 * Math.PI / sides;
            double a1 = (i + 1) * 2.0 * Math.PI / sides;
            float c0 = (float) Math.cos(a0), s0 = (float) Math.sin(a0);
            float c1 = (float) Math.cos(a1), s1 = (float) Math.sin(a1);
            vtx(p, vc, xc, yc, z, 0.5f, 0.5f, 0f, 0f, 1f, light);
            vtx(p, vc, xc + rx * c0, yc + ry * s0, z,
                    0.5f + c0 * 0.5f, 0.5f + s0 * 0.5f, 0f, 0f, 1f, light);
            vtx(p, vc, xc + rx * c1, yc + ry * s1, z,
                    0.5f + c1 * 0.5f, 0.5f + s1 * 0.5f, 0f, 0f, 1f, light);
            vtx(p, vc, xc + rx * c1, yc + ry * s1, z,
                    0.5f + c1 * 0.5f, 0.5f + s1 * 0.5f, 0f, 0f, 1f, light);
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
