package com.hzy.lupai.client;

import com.hzy.lupai.Lupai;
import com.hzy.lupai.block.SignBlock;
import com.hzy.lupai.block.SignBlockEntity;
import com.hzy.lupai.cache.SignCache;
import com.hzy.lupai.render.ObjModel;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.core.Direction;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;

/**
 * 路牌方块实体渲染器（客户端）。
 * <p>
 * 贴图来源：{@link SignDataProvider} 动态绘制 → 磁盘缓存 → 这里转成 GPU 纹理并注册。
 * 同一张牌只在第一次渲染时上传纹理，之后复用 {@link ResourceLocation}。
 */
public class SignRenderer implements BlockEntityRenderer<SignBlockEntity> {

    private static ObjModel smallModel;
    private static ObjModel bigModel;
    private static boolean modelsTried;

    /** 金属件固定贴图（jar 内静态资源） */
    private static final ResourceLocation METAL_TEX =
            new ResourceLocation(Lupai.MOD_ID, "textures/sign/metal.png");

    /** key -> 已注册的纹理位置 */
    private static final Map<String, ResourceLocation> TEX = new HashMap<>();
    /** 方块位置 -> 内容签名 / 已上传纹理：每块牌只走一次生成+上传 */
    private static final Map<net.minecraft.core.BlockPos, String> SIG = new HashMap<>();
    private static final Map<net.minecraft.core.BlockPos, ResourceLocation> LOC = new HashMap<>();
    private static int texSeq = 0;

    public SignRenderer(BlockEntityRendererProvider.Context ctx) {
    }

    private static void ensureModels() {
        if (modelsTried) return;
        modelsTried = true;
        smallModel = loadObj("/assets/lupai/models/sign/small.obj");
        bigModel = loadObj("/assets/lupai/models/sign/big.obj");
    }

    private static ObjModel loadObj(String path) {
        try (InputStream in = SignRenderer.class.getResourceAsStream(path)) {
            if (in == null) {
                Lupai.LOG.error("OBJ 不存在: {}", path);
                return null;
            }
            return ObjModel.load(in);
        } catch (Exception e) {
            Lupai.LOG.error("OBJ 载入失败: {}", path, e);
            return null;
        }
    }

    /** BufferedImage -> 注册为动态纹理，返回 ResourceLocation */
    private static ResourceLocation upload(String key, BufferedImage img) {
        ResourceLocation cached = TEX.get(key);
        if (cached != null) return cached;
        try {
            int w = img.getWidth(), h = img.getHeight();
            NativeImage ni = new NativeImage(NativeImage.Format.RGBA, w, h, false);
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    int argb = img.getRGB(x, y);
                    int a = (argb >>> 24) & 0xFF;
                    int r = (argb >> 16) & 0xFF;
                    int g = (argb >> 8) & 0xFF;
                    int b = argb & 0xFF;
                    // NativeImage 用 ABGR 打包
                    ni.setPixelRGBA(x, y, (a << 24) | (b << 16) | (g << 8) | r);
                }
            }
            ResourceLocation loc = new ResourceLocation(Lupai.MOD_ID, "dynamic/sign_" + (texSeq++));
            TextureManager tm = Minecraft.getInstance().getTextureManager();
            tm.register(loc, new DynamicTexture(ni));
            TEX.put(key, loc);
            return loc;
        } catch (Exception e) {
            Lupai.LOG.error("纹理上传失败: {}", key, e);
            return null;
        }
    }

    @Override
    public void render(SignBlockEntity be, float partialTick, PoseStack pose,
                       MultiBufferSource buf, int light, int overlay) {
        ensureModels();
        BlockState state = be.getBlockState();
        boolean big = state.getBlock() instanceof SignBlock sb
                && (sb.kind() == SignBlock.Kind.BIG || sb.kind() == SignBlock.Kind.POSTER);
        ObjModel model = big ? bigModel : smallModel;
        if (model == null) return;

        // 自己做一次粗剔除：shouldRenderOffScreen=true 关掉了视锥剔除，
        // 背对着牌（甚至隔着几十格）也照样提交一千多个面 —— 实测这是卡顿的主因。
        // ⚠ 门槛必须留够余量：站在牌子底下抬头看牌面时，方块本体在视野外、牌还在视野里，
        //   卡太紧就会「一抬头牌子就没了」。所以距离门槛放到 32、点积放到 -0.5。
        double wx = be.getBlockPos().getX() + 0.5;
        double wz = be.getBlockPos().getZ() + 0.5;
        var cam = Minecraft.getInstance().gameRenderer.getMainCamera();
        net.minecraft.world.phys.Vec3 camPos = cam.getPosition();
        double cx = wx - camPos.x;
        double cy = (be.getBlockPos().getY() + 5.5) - camPos.y;
        double cz = wz - camPos.z;
        double dist = Math.sqrt(cx * cx + cy * cy + cz * cz);
        if (dist > 32.0) {
            org.joml.Vector3f look = cam.getLookVector();
            double dot = (cx * look.x() + cy * look.y() + cz * look.z()) / dist;
            if (dot < -0.5) return;             // 明确在相机后方，直接跳过
        }

        // 朝向
        Direction dir = state.hasProperty(SignBlock.FACING)
                ? state.getValue(SignBlock.FACING) : Direction.NORTH;
        int facing = switch (dir) {
            case EAST -> 1;
            case SOUTH -> 2;
            case WEST -> 3;
            default -> 0;
        };

        String theme = be.getTheme();
        // 内容优先用服务端算好的（BE 里），BE 为空时由 Provider 回退到本地推算
        // 每块牌只生成/上传一次：之后直接复用 ResourceLocation，不再走 bigTexture
        // 海报牌换图时前面几项都不变（路名固定"自定义图片"、cacheKey 空），
        // 所以图片序号/文件名必须进签名，否则换了图也不会重画。
        String sig = (big ? "big" : "small") + "|" + theme + "|" + be.getRoadName()
                + "|" + be.getRoadEn() + "|" + be.getCacheKey() + "|" + facing
                + "|p" + be.getPosterIndex() + "|" + be.getPosterName();
        net.minecraft.core.BlockPos bp = be.getBlockPos();
        ResourceLocation loc = null;
        if (sig.equals(SIG.get(bp))) {
            loc = LOC.get(bp);
        }
        if (loc == null) {
            BufferedImage tex = big ? SignDataProvider.bigTexture(be, theme)
                                    : SignDataProvider.smallTexture(be, theme);
            if (tex == null) return;
            String texKey = (big ? "big" : "small") + "|" + theme + "|" + wx + "|" + wz + "|" + facing
                    + "|p" + be.getPosterIndex() + "|" + be.getPosterName();
            loc = upload(texKey, tex);
            if (loc == null) return;
            SIG.put(bp, sig);
            LOC.put(bp, loc);
            SignCache.releaseLast();   // 已上传 GPU，丢掉 13MB 的 CPU 副本
        }

        // 光影的阴影渲染阶段直接跳过整块牌：
        //   牌面是 6×4 格的双面大平面，横梁又贴在牌面背后 0.1 格 —— 两者在 shadow map 里
        //   深度几乎相同，牌面就会收到「横梁 + 自己」的影子，表现就是靠近时牌面上一块怪影子、
        //   走远（超出阴影覆盖范围）就没了。单面渲染只能解决自遮挡，挡不住横梁投上来，
        //   所以整块牌不参与阴影投射。代价：地面上不再有牌子自己的影子。
        if (inShadowPass()) return;

        final ResourceLocation panelLoc = loc;
        pose.pushPose();
        // 把模型原点从方块中心对齐，并按朝向旋转
        pose.translate(0.5, 0.0, 0.5);
        pose.mulPose(com.mojang.math.Axis.YP.rotationDegrees(180f - facing * 90f));

        // m_metal 用金属灰贴图（大小牌都一样，小牌的柱/抱箍/底座已拆成 m_metal）；
        // m_panel 用动态绘制的牌面。
        // light 用真实世界光照（不要 FULL_BRIGHT，否则阴天/夜里也发亮）
        model.render(pose, buf, 1.0f, light,
                mat -> (mat != null && mat.contains("metal")) ? METAL_TEX : panelLoc);

        pose.popPose();
    }

    /** 当前是否在光影的阴影渲染阶段（没装光影时恒 false） */
    private static java.lang.reflect.Method SHADOW_CHECK;

    private static boolean inShadowPass() {
        try {
            if (SHADOW_CHECK == null) {
                Class<?> c = Class.forName("net.irisshaders.iris.shadows.ShadowRenderingState");
                SHADOW_CHECK = c.getMethod("areShadowsCurrentlyBeingRendered");
            }
            return (Boolean) SHADOW_CHECK.invoke(null);
        } catch (Throwable ignored) {
            return false;
        }
    }

    @Override
    public boolean shouldRenderOffScreen(SignBlockEntity be) {
        // 模型远超 1 格，不能靠方块包围盒剔除；但完全关掉剔除又会让背后的牌也提交顶点。
        // 这里返回 true（保留渲染）+ render() 里自己做背面剔除，两头都要。
        return true;
    }

    @Override
    public int getViewDistance() {
        return 256;
    }
}
