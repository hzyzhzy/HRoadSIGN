package com.hzy.lupai.client;

import com.hzy.lupai.Lupai;
import com.hzy.lupai.block.SignBlock;
import com.hzy.lupai.block.SignBlockEntity;
import com.hzy.lupai.cache.SignCache;
import com.hzy.lupai.data.SignContent;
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
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.core.Direction;
import net.minecraft.core.BlockPos;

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
    /** 双面海报牌专用模型：整块牌外移 + 另一侧镜像一份（tools/gen_poster2_obj.py 生成） */
    private static ObjModel poster2Model;
    /** 出口编号小牌：面片 / 竖杆延伸 / 扣件 三个小模型（tools/gen_exit_models.py 生成） */
    static ObjModel exitBadgeModel;
    static ObjModel exitRibModel;
    private static ObjModel exitClampModel;
    private static boolean modelsTried;

    /** 金属件固定贴图（jar 内静态资源） */
    static final ResourceLocation METAL_TEX =
            new ResourceLocation(Lupai.MOD_ID, "textures/sign/metal.png");

    /** key -> 已注册的纹理位置 */
    private static final Map<String, ResourceLocation> TEX = new HashMap<>();
    /** 动态纹理上限：超了就整体清空（旧图重画一次，好过无上限泄漏显存） */
    private static final int TEX_CAP = 512;
    /** 方块位置 -> 内容签名 / 已上传纹理：每块牌只走一次生成+上传 */
    private static final Map<net.minecraft.core.BlockPos, String> SIG = new HashMap<>();
    private static final Map<net.minecraft.core.BlockPos, ResourceLocation> LOC = new HashMap<>();
    /** 双面海报牌：右侧牌面（m_panel_r）的签名与已上传纹理 */
    private static final Map<net.minecraft.core.BlockPos, String> SIG_R = new HashMap<>();
    private static final Map<net.minecraft.core.BlockPos, ResourceLocation> LOC_R = new HashMap<>();
    private static int texSeq = 0;

    /** 实时预览牌面：按方块坐标 + 槽位（0=左/单面，1=右侧镜像牌面）索引。 */
    private record LiveKey(long pos, int slot) { }

    private static final class LiveTex {
        final ResourceLocation location;
        final int width, height;

        LiveTex(ResourceLocation location, int width, int height) {
            this.location = location;
            this.width = width;
            this.height = height;
        }
    }

    private static final Map<LiveKey, LiveTex> LIVE_POSTERS = new HashMap<>();
    private static int livePosterSeq;
    private static Object liveLevel;

    public SignRenderer(BlockEntityRendererProvider.Context ctx) {
    }

    private static void ensureModels() {
        if (modelsTried) return;
        modelsTried = true;
        smallModel = loadObj("/assets/lupai/models/sign/small.obj");
        bigModel = loadObj("/assets/lupai/models/sign/big.obj");
        poster2Model = loadObj("/assets/lupai/models/sign/poster2.obj");
        exitBadgeModel = loadObj("/assets/lupai/models/sign/exit_badge.obj");
        exitRibModel = loadObj("/assets/lupai/models/sign/exit_rib.obj");
        exitClampModel = loadObj("/assets/lupai/models/sign/exit_clamp.obj");
    }

    /** 比例编码 → 文件名后缀：0=64（6:4）1=54（5:4）2=43（4:3） */
    private static String ratioTag(int r) {
        return r == 1 ? "54" : (r == 2 ? "43" : "64");
    }

    /** 按比例生成的模型缓存（big_54/big_43/poster2_<L>_<R>.obj） */
    private static final Map<String, ObjModel> RATIO_MODELS = new HashMap<>();

    private static ObjModel ratioModel(String name) {
        if (RATIO_MODELS.containsKey(name)) return RATIO_MODELS.get(name);
        ObjModel m = loadObj("/assets/lupai/models/sign/" + name);
        RATIO_MODELS.put(name, m);
        return m;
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

    /** shadow pass 专用的细分模型缓存（牌面大三角形在光影 shadow map 扭曲下会自阴影成弯曲条带，细分后消失） */
    private static final Map<ObjModel, ObjModel> SHADOW_SUB = new java.util.IdentityHashMap<>();

    static ObjModel shadowSub(ObjModel m) {
        if (m == null) return null;
        ObjModel s = SHADOW_SUB.get(m);
        if (s == null) {
            s = m.subdivided(0.55f);
            SHADOW_SUB.put(m, s);
        }
        return s;
    }

    /** 整块转换到 NativeImage 的 ABGR 像素，避开逐像素 ColorModel 转换。 */
    static void copyPixels(BufferedImage img, NativeImage ni) {
        int w = img.getWidth(), h = img.getHeight();
        int type = img.getType();
        if (type == BufferedImage.TYPE_4BYTE_ABGR
                && img.getRaster().getDataBuffer() instanceof java.awt.image.DataBufferByte db) {
            byte[] data = db.getData();
            if (data.length == w * h * 4) {
                int[] pos = {0};
                ni.applyToAllPixels(p -> {
                    int i = pos[0];
                    pos[0] = i + 4;
                    return (data[i] & 255) << 24 | (data[i + 1] & 255) << 16
                            | (data[i + 2] & 255) << 8 | (data[i + 3] & 255);
                });
                return;
            }
        }
        if ((type == BufferedImage.TYPE_INT_ARGB || type == BufferedImage.TYPE_INT_RGB)
                && img.getRaster().getDataBuffer() instanceof java.awt.image.DataBufferInt db) {
            int[] data = db.getData();
            if (data.length == w * h) {
                boolean alpha = type == BufferedImage.TYPE_INT_ARGB;
                int[] pos = {0};
                ni.applyToAllPixels(p -> {
                    int c = data[pos[0]++];
                    if (!alpha) c |= 0xFF000000;
                    return (c & 0xFF00FF00) | ((c & 0xFF) << 16) | ((c >>> 16) & 0xFF);
                });
                return;
            }
        }
        int[] src = img.getRGB(0, 0, w, h, null, 0, w);
        int[] pos = {0};
        ni.applyToAllPixels(p -> {
            int c = src[pos[0]++];
            return (c & 0xFF00FF00) | ((c & 0xFF) << 16) | ((c >>> 16) & 0xFF);
        });
    }

    /** BufferedImage -> 注册为动态纹理，返回 ResourceLocation */
    private static ResourceLocation upload(String key, BufferedImage img) {
        ResourceLocation cached = TEX.get(key);
        if (cached != null) return cached;
        if (TEX.size() > TEX_CAP) TEX.clear();
        try {
            int w = img.getWidth(), h = img.getHeight();
            NativeImage ni = new NativeImage(NativeImage.Format.RGBA, w, h, false);
            copyPixels(img, ni);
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
        syncLiveLevel();
        var region = com.hzy.lupai.block.RegionalSignBlock.style(be.getBlockState());
        // 记进远景索引：区块卸载后 afterEntities 那边还要靠它画低模
        SignLodIndex.remember(be);
        BlockState state = be.getBlockState();
        // 双面海报牌（POSTER2）用 poster2.obj（左右各一块牌）；普通海报牌/大牌仍用 big.obj
        boolean poster2Kind = state.getBlock() instanceof SignBlock sbp
                && sbp.kind() == SignBlock.Kind.POSTER2;
        boolean big = state.getBlock() instanceof SignBlock sb
                && (sb.kind() == SignBlock.Kind.BIG || sb.kind() == SignBlock.Kind.POSTER
                    || sb.kind() == SignBlock.Kind.POSTER2);
        // 牌面比例（每块牌各自，双面牌左右可以不同）：按比例选模型
        int ratioL = be.getPosterRatio();
        int ratioR = poster2Kind ? be.getPosterRatio2() : 0;
        boolean posterKind = state.getBlock() instanceof SignBlock sbk
                && sbk.kind() == SignBlock.Kind.POSTER;
        ObjModel model;
        if (poster2Kind) {
            // poster2_<左>_<右>.obj（9 种组合）；加载失败退回 6:4 的旧模型
            model = ratioModel("poster2_" + ratioTag(ratioL) + "_" + ratioTag(ratioR) + ".obj");
            if (model == null) model = poster2Model != null ? poster2Model : bigModel;
        } else if (posterKind) {
            // 单面海报牌：6:4 = big.obj（原样），5:4/4:3 = big_54/big_43.obj
            model = ratioL == 0 ? bigModel
                    : ratioModel("big_" + ratioTag(ratioL) + ".obj");
            if (model == null) model = bigModel;
        } else {
            model = big ? bigModel : smallModelFor(be);
        }
        if (model == null) return;

        // 自己做一次粗剔除：shouldRenderOffScreen=true 关掉了视锥剔除，
        // 背对着牌（甚至隔着几十格）也照样提交一千多个面 —— 实测这是卡顿的主因。
        // 门槛必须留够余量：站在牌子底下抬头看牌面时，方块本体在视野外、牌还在视野里，
        // 卡太紧就会「一抬头牌子就没了」。所以距离门槛放到 32、点积放到 -0.5。
        double wx = be.getBlockPos().getX() + 0.5;
        double wz = be.getBlockPos().getZ() + 0.5;
        var cam = Minecraft.getInstance().gameRenderer.getMainCamera();
        net.minecraft.world.phys.Vec3 camPos = cam.getPosition();
        double cx = wx - camPos.x;
        double cy = (be.getBlockPos().getY() + 5.5) - camPos.y;
        double cz = wz - camPos.z;
        // 距离只算水平（XZ）。之前用 3D 距离，站得高的时候垂直差随手就是十几格，
        // 水平还差 28 格时 dist 已经超过视距门槛 —— 表现就是「站越高牌子越早消失」。
        double dist = Math.sqrt(cx * cx + cz * cz);
        double dist3d = Math.sqrt(cx * cx + cy * cy + cz * cz);
        // 只在「明确在正后方」时才跳过：门槛放到 64 格、角度放到 -0.9（约 154°）。
        // 原来 32 格 + -0.5（120°）太激进，稍一偏头远处的牌就整块不画了。
        if (dist3d > 64.0) {
            org.joml.Vector3f look = cam.getLookVector();
            double dot = (cx * look.x() + cy * look.y() + cz * look.z()) / dist3d;
            if (dot < -0.9) return;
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

        // 完整模型严格止于游戏视距；放大只改变屏幕取样，不延长模型绘制距离。
        // 游戏视距外交给 SignLodRenderer，进入 voxy 区域后只剩低模，避免完整 OBJ
        // 在远景继续提交上千面、和 LOD 粗模重叠或造成帧率下降。
        double base = viewDistanceBlocks();
        double highDist = base;
        // 低模上限：至少视距×2，装了 voxy / DH 就跟它们的 LOD 半径走
        double lod = lodDistanceBlocks();
        double lowDist = Math.max(base * 2.0, lod > 0 ? lod * 0.95 : 0.0);
        // 诊断限频：每块牌独立比较距离，且全局 5 秒最多打一组；
        // 不能用一个 lastLoggedDist 给所有 BE 共用，否则每块牌距离不同会每帧互相覆盖、刷日志。
        if (LOG_RENDER_DISTANCE) {
            long now = System.currentTimeMillis();
            int roundedDist = (int) dist;
            int previousDist = LAST_LOGGED_DIST.getOrDefault(be.getBlockPos(), Integer.MIN_VALUE);
            if (now - lastDistanceLogAt >= 5000L && Math.abs(roundedDist - previousDist) > 10) {
                lastDistanceLogAt = now;
                LAST_LOGGED_DIST.put(be.getBlockPos().immutable(), roundedDist);
                Lupai.LOG.info("[lupai] 牌被渲染 dist={} high={} low={} base={}",
                        roundedDist, (int) highDist, (int) lowDist, (int) base);
            }
        }
        if (dist > lowDist) return;
        if (dist > highDist) {
            // 视距外一律交给 SignLodRenderer 的粗模。
            // 原来这里调 renderLowDetail()，但它要求 buf 是 BufferSource ——
            // 装了 acceleratedrendering 之后 Iris 传的是 IrisEntityAcceleratableBufferSource，
            // 那个 instanceof 直接失败 → 什么也不画，表现就是「稍微远一点牌子就没了」。
            // SignLodRenderer 走 afterEntities + 自己的 buffer，不看这个类型，所以统一交给它。
            return;
        }

        String theme = be.getTheme();
        // 内容优先用服务端算好的（BE 里），BE 为空时由 Provider 回退到本地推算
        // 每块牌只生成/上传一次：之后直接复用 ResourceLocation，不再走 bigTexture
        // 海报牌换图时前面几项都不变（路名固定"自定义图片"、cacheKey 空），
        // 所以图片序号/文件名必须进签名，否则换了图也不会重画。
        boolean usesPoster = (be.getPosterIndex() >= 0 || !be.getPosterName().isEmpty()
                || be.getPosterIndex2() >= 0 || !be.getPosterName2().isEmpty()
                || (state.getBlock() instanceof SignBlock sbk
                    && (sbk.kind() == SignBlock.Kind.POSTER || sbk.kind() == SignBlock.Kind.POSTER2)));
        long revision = usesPoster ? com.hzy.lupai.poster.PosterLibrary.revision() : -1L;
        int textHash = be.getCustomText().hashCode();
        String sig = be.textureSignature(revision, textHash);
        if (sig == null) {
            sig = (region != null ? region.id : big ? "big" : "small") + "|" + theme + "|" + be.getRoadName()
                    + "|" + be.getRoadEn() + "|" + be.getCacheKey() + "|" + facing
                    + "|p" + be.getPosterIndex() + "|" + be.getPosterName()
                    + "|p2" + be.getPosterIndex2() + "|" + be.getPosterName2()
                    // 牌面比例也进签名：改了比例 → 模型和贴图尺寸都变，必须重画
                    + "|r" + be.getPosterRatio() + "|r2" + be.getPosterRatio2()
                    // 出口编号小牌：编号/位置变了要重画（贴图 key 里也带了）
                    + "|x" + be.getExitCode() + "|x2" + be.getExitCode2()
                    + "|xc" + be.getExitCorner() + "|xc2" + be.getExitCorner2()
                    + "|m" + be.isManualEdit() + "|" + textHash
                    // 字体也必须进签名：换字体后要重新画贴图、重新上传，否则牌面还是旧字体
                    + "|f" + be.getFontFamily()
                    // 打烂再放的牌子，BlockPos 没变但 BE 是新的；把 BE 身份也放进签名，
                    // 否则会命中上一块牌留下的贴图缓存（表现为"还是上次改的内容"）
                    + "|i" + System.identityHashCode(be)
                    // 逻辑版本必须进签名。sig 里前面那几项（路名/cacheKey/朝向…）
                    // 在「取数逻辑改了但 BE 内容还没更新」时是完全不变的，
                    // 于是 sig 命中、LOC 里还是旧贴图，bigTexture() 本次会话一次都不会再调 ——
                    // 表现就是「改了逻辑、重启进游戏，牌面一个像素都没变」。
                    // 加上版本号后，换代即重画。
                    //
                    // 这里用 BUILD_VER（代码版本）而不是 cacheTag()（含 dataRev）：
                    // 玩家改一个路名会让 dataRev+1，若 sig 跟着变，视野里每一块牌
                    // 都要重新走 bigTexture → 重绘 2268×1513 → 重新上传 GPU —— 那正是
                    // 「改完路名又卡一次」的来源。改名只需要让被波及的那几块重画，
                    // 而它们的路名（be.getRoadName() 就在 sig 里）本身已经变了，sig 自然会变。
                    + "|v" + SignContent.BUILD_VER;
            if (usesPoster) sig += "|pr" + revision;
            be.rememberTextureSignature(revision, textHash, sig);
        }
        BlockPos bp = be.getBlockPos();
        // live 命中时直接使用实时纹理，不写普通 SIG/LOC/TEX 缓存与 SignCache，
        // 退出清理后原牌面按原签名恢复或按新内容重画。
        ResourceLocation loc = livePanel(bp, poster2Kind, 0);
        if (loc == null) {
            if (sig.equals(SIG.get(bp))) {
                loc = LOC.get(bp);
            }
            String contentKey = null;
            if (loc == null) {
                int idAt = sig.lastIndexOf("|i");
                contentKey = idAt > 0 ? sig.substring(0, idAt) : sig;
                loc = TEX.get(contentKey);
                if (loc != null) {
                    SIG.put(bp, sig);
                    LOC.put(bp, loc);
                }
            }
            if (loc == null) {
                BufferedImage tex = big ? SignDataProvider.bigTexture(be, theme)
                                        : SignDataProvider.smallTexture(be, theme);
                if (tex == null) {
                    // 没内容（howtogo 路网里找不到这个路口、或者牌还没配内容）：
                    // 不能直接 return —— 粗模是无条件画的，那样就成了「远处有牌子、走近整块消失」。
                    // 给一张占位牌面，至少让人看见这一格上确实有块牌。
                    loc = placeholderFace();
                    if (loc == null) return;
                } else {
                    // texKey 必须把「内容」也带上，否则编辑文字之后新画好的图会被 upload() 的
                    // TEX 缓存直接丢掉、继续复用第一次上传的旧纹理 —— 表现就是"改了不生效，
                    // 重启游戏又生效了"（TEX 是静态 Map，只有重启才清空）。
                    loc = upload(contentKey, tex);
                    if (loc == null) return;
                    SIG.put(bp, sig);
                    LOC.put(bp, loc);
                    SignCache.releaseLast();   // 已上传 GPU，丢掉 13MB 的 CPU 副本
                }
            }
        }

        final ResourceLocation panelLoc = PlateFinish.face(be, 0, loc);
        // 双面海报牌右侧牌面（m_panel_r）的贴图：没选图就回退成左图
        // 必须带 sig 缓存判断 —— 否则每帧都调 bigTexture（会刷「POSTER 诊断」日志、白算）
        ResourceLocation locR = null;
        if (poster2Kind) {
            locR = livePanel(bp, true, 1);
            if (locR == null) {
                if (sig.equals(SIG_R.get(bp))) {
                    locR = LOC_R.get(bp);
                }
                if (locR == null) {
                    try {
                        BufferedImage texR = SignDataProvider.bigTexture(be, theme, 1);
                        if (texR != null) {
                            locR = upload(sig + "|R", texR);
                            if (locR != null) {
                                SIG_R.put(bp, sig);
                                LOC_R.put(bp, locR);
                            }
                        }
                    } catch (Throwable t) {
                        Lupai.LOG.warn("海报右侧贴图失败: {}", t.toString());
                    }
                }
            }
        }
        final ResourceLocation panelLocR = poster2Kind ? PlateFinish.face(be, 1, locR != null ? locR : loc) : panelLoc;
        // VBO 优化（与红绿灯灯箱同一套）：整块路牌（模型 + 出口牌 + 竖杆延伸）烘成静态 VertexBuffer，
        // 帧末在 AFTER_BLOCK_ENTITIES 用 BER 的 pose（view×方块）矩阵 drawWithShader。
        // 贴图/比例/出口编号/光照任一变化 → 签名变 → 只重建这一块牌；异常自动走下面逐顶点。
        NearLodTracker.mark(NearLodTracker.Kind.SIGN, bp);
        if (SignVbo.trySubmit(be, light, pose, model, panelLoc, panelLocR,
                poster2Kind, posterKind, facing, ratioL, ratioR)) {
            return;
        }
        // 走到这里 = 光影 shadow pass（VBO 让路）或 VBO 不可用回退：shadow pass 用细分牌面（≤0.55 格）写 shadow map，
        // 否则靠近路牌时牌面会采到自己的深度，出现路牌自己的弯曲自阴影条带。
        if (TrafficLightRenderer.shadowPassNow()) model = shadowSub(model);
        pose.pushPose();
        // 把模型原点从方块中心对齐，并按朝向旋转
        pose.translate(0.5, 0.0, 0.5);
        pose.mulPose(com.mojang.math.Axis.YP.rotationDegrees(180f - facing * 90f));

        // m_metal 用金属灰贴图（大小牌都一样，小牌的柱/抱箍/底座已拆成 m_metal）；
        // m_panel 用动态绘制的牌面。
        // light 用真实世界光照（不要 FULL_BRIGHT，否则阴天/夜里也发亮）
        //
        // m_metal 用金属灰贴图（大小牌都一样，小牌的柱/抱箍/底座已拆成 m_metal）；
        // m_panel 用动态绘制的牌面。
        // light 用真实世界光照（不要 FULL_BRIGHT，否则阴天/夜里也发亮）
        ObjModel geometry = model;
        java.util.function.Function<String, ResourceLocation> texture = mat ->
                mat != null && mat.contains("metal") ? metalFor(be) :
                mat != null && mat.contains("panel_r") ? panelLocR : panelLoc;
        if (!TrafficLightRenderer.shadowPassNow() || !StaticObjMesh.draw(geometry, pose, light, false, panelLoc, panelLocR,
                target -> geometry.render(new PoseStack(), target, 1f, light, texture))) {
            geometry.render(pose, buf, 1f, light, texture);
        }

        // 出口编号小牌（立在牌顶上方，独立小牌 + 竖杆延伸 + 扣件）
        if (poster2Kind) {
            float wl = (float) (4.0 * com.hzy.lupai.block.SignBlockEntity.ratioWH(ratioL));
            float wr = (float) (4.0 * com.hzy.lupai.block.SignBlockEntity.ratioWH(ratioR));
            // 双面牌模型：左牌 x∈[-1.25-wl, -1.25]，右牌镜像 x∈[1.25, 1.25+wr]
            renderExitSide(pose, buf, light, be, 0, -1.25f - wl, -1.25f);
            renderExitSide(pose, buf, light, be, 1, 1.25f, 1.25f + wr);
        } else if (posterKind) {
            float wl = (float) (4.0 * com.hzy.lupai.block.SignBlockEntity.ratioWH(ratioL));
            renderExitSide(pose, buf, light, be, 0, -0.75f - wl, -0.75f);
        }

        pose.popPose();
    }

    /** 距离诊断默认关闭；逐牌日志在大场景会造成明显 I/O 和格式化开销。 */
    private static final boolean LOG_RENDER_DISTANCE = false;
    /** 手动开启诊断时，也按位置限频。 */
    private static final Map<net.minecraft.core.BlockPos, Integer> LAST_LOGGED_DIST = new HashMap<>();
    private static long lastDistanceLogAt;

    /**
      * 没内容时的占位牌面：一块深蓝底 + 浅色边框的牌子。
      * <p>
      * 比「什么都不画」强 —— 空牌在远处有粗模、走近却整块消失，看起来像幽灵。
      * 内容补上之后（路网加载 / 手填文字）签名变了，会自动换成真牌面。
     */
    private static ResourceLocation placeholderFace() {
        return upload("__lupai_placeholder_face", makePlaceholderFace());
    }

    private static BufferedImage makePlaceholderFace() {
        BufferedImage img = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        java.awt.Graphics2D g = img.createGraphics();
        g.setColor(new java.awt.Color(0x1B3350));
        g.fillRect(0, 0, 64, 64);
        g.setColor(new java.awt.Color(0x5C7FA8));
        g.drawRect(2, 2, 59, 59);
        g.setColor(new java.awt.Color(0x3A5A80));
        g.fillRect(8, 26, 48, 4);
        g.fillRect(8, 36, 36, 4);
        g.dispose();
        return img;
    }

    /**
      * 远景低模：一块牌面薄板 + 一根立柱，2 个 box（12 个面），顶点色、不加载牌面贴图。
      * 几百块牌的远景开销可以忽略。
     */
    private static void renderLowDetail(boolean big, PoseStack pose, MultiBufferSource buf) {
        org.joml.Matrix4f m = pose.last().pose();
        // 不能强转：acceleratedrendering + Iris 会传 IrisEntityAcceleratableBufferSource，
        // 它不是 BufferSource 的子类，强转必崩（视距设小以后牌子很快进低模，就必现）。
        if (!(buf instanceof net.minecraft.client.renderer.MultiBufferSource.BufferSource src)) {
            return;   // 不是 BufferSource 就不画低模，总比崩掉好
        }
        var vc = src.getBuffer(net.minecraft.client.renderer.RenderType.debugFilledBox());

        if (big) {
            // 牌面：x -6.75~-0.75, y 7~11, z 0.12~0.20；立柱 x/z ±0.22
            box(m, vc, -6.75f, 7.0f, 0.12f, -0.75f, 11.0f, 0.20f, 27, 78, 169, 255);
            box(m, vc, -0.22f, -0.5f, -0.22f, 0.22f, 8.0f, 0.22f, 150, 152, 158, 255);
        } else {
            box(m, vc, -0.9f, 0.0f, 0.0f, 0.9f, 2.7f, 0.12f, 27, 78, 169, 255);
            box(m, vc, -0.09f, -0.5f, -0.09f, 0.09f, 2.7f, 0.09f, 150, 152, 158, 255);
        }
        src.endBatch();
    }

    private static void box(org.joml.Matrix4f m, com.mojang.blaze3d.vertex.VertexConsumer vc,
                            float x0, float y0, float z0, float x1, float y1, float z1,
                            int r, int g, int b, int a) {
        quad(m, vc, x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1, r, g, b, a);
        quad(m, vc, x1, y0, z0, x0, y0, z0, x0, y1, z0, x1, y1, z0, r, g, b, a);
        quad(m, vc, x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0, r, g, b, a);
        quad(m, vc, x1, y0, z1, x1, y0, z0, x1, y1, z0, x1, y1, z1, r, g, b, a);
        quad(m, vc, x0, y1, z1, x1, y1, z1, x1, y1, z0, x0, y1, z0, r, g, b, a);
        quad(m, vc, x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1, r, g, b, a);
    }

    private static void quad(org.joml.Matrix4f m, com.mojang.blaze3d.vertex.VertexConsumer vc,
                             float ax, float ay, float az, float bx, float by, float bz,
                             float cx, float cy, float cz, float dx, float dy, float dz,
                             int r, int g, int b, int a) {
        vc.vertex(m, ax, ay, az).color(r, g, b, a).endVertex();
        vc.vertex(m, bx, by, bz).color(r, g, b, a).endVertex();
        vc.vertex(m, cx, cy, cz).color(r, g, b, a).endVertex();
        vc.vertex(m, dx, dy, dz).color(r, g, b, a).endVertex();
    }

    @Override
    public boolean shouldRenderOffScreen(SignBlockEntity be) {
        // 模型远超 1 格，不能靠方块包围盒剔除；但完全关掉剔除又会让背后的牌也提交顶点。
        // 这里返回 true（保留渲染）+ render() 里自己做背面剔除，两头都要。
        return true;
    }

    /**
      * 远景模组（voxy / Distant Horizons）自己的 LOD 半径（格）。
      * 低模最多画到这个距离，再远就交给它们的 LOD 地形。
      * 都没装就返回 0。
     */
    public static double lodDistanceBlocks() {
        // 必须缓存：这个方法每帧会被 LOD 渲染器调用，而它要读 config 文件 + 跑正则。
        // 不缓存等于每帧读一次磁盘，实测直接把帧率从 165 打到 10。
        long now = System.currentTimeMillis();
        if (lodCacheAt != 0L && now - lodCacheAt < 5000L) return lodCached;
        lodCacheAt = now;
        double result = 0.0;
        try {
            // voxy：config/voxy-config.json 里的 section_render_distance（单位是 voxy 的 section ≈ 32 格）
            java.nio.file.Path voxy = net.minecraftforge.fml.loading.FMLPaths.GAMEDIR.get()
                    .resolve("config").resolve("voxy-config.json");
            if (java.nio.file.Files.isRegularFile(voxy)) {
                String txt = new String(java.nio.file.Files.readAllBytes(voxy),
                        java.nio.charset.StandardCharsets.UTF_8);
                java.util.regex.Matcher m = java.util.regex.Pattern
                        .compile("\"section_render_distance\"\\s*:\\s*([0-9.]+)").matcher(txt);
                if (m.find()) {
                    double secs = Double.parseDouble(m.group(1));
                    result = secs * 32.0;
                }
            }
            if (result == 0.0) {
                // Distant Horizons：config/DistantHorizons.toml 里的 lodChunkRadius（区块）
                java.nio.file.Path dh = net.minecraftforge.fml.loading.FMLPaths.GAMEDIR.get()
                        .resolve("config").resolve("DistantHorizons.toml");
                if (java.nio.file.Files.isRegularFile(dh)) {
                    String txt = new String(java.nio.file.Files.readAllBytes(dh),
                            java.nio.charset.StandardCharsets.UTF_8);
                    java.util.regex.Matcher m = java.util.regex.Pattern
                            .compile("lodChunkRadius\\s*=\\s*(\\d+)").matcher(txt);
                    if (m.find()) result = Integer.parseInt(m.group(1)) * 16.0;
                }
            }
        } catch (Throwable ignored) {
        }
        lodCached = result;
        return result;
    }

    /** lodDistanceBlocks() 的缓存值与时间戳（5 秒刷新一次就够） */
    private static double lodCached = 0.0;
    private static long lodCacheAt = 0L;

    /** 直接取玩家的「有效视距」（区块数 × 16 格），高模不自己另定一套范围 */
    public static double viewDistanceBlocks() {
        try {
            Minecraft mc = Minecraft.getInstance();
            // 用玩家设置值 renderDistance()，不要用 getEffectiveRenderDistance()：
            // 后者是 Embeddium/Sodium 的「有效」值，光影或优化组件会把它砍掉一半，
            // 结果高模距离只有真实视距的一半（实测 12 区块 → 只画到 96 格）。
            int chunks = Math.max(2, mc.options.renderDistance().get());
            return chunks * 16.0;
        } catch (Throwable t) {
            return 192.0;
        }
    }

    /** 给编辑界面用：拿模型 / 金属贴图 / 上传贴图的手段 */
    /** 小牌宽占牌面宽的比例 */
    static final float EXIT_BADGE_W_RATIO = 0.378f;   // 0.42 × 0.9（用户要求缩到 0.9 倍）
    /** 牌面顶沿 Y（模型坐标） */
    static final float EXIT_PANEL_TOP = 10.5f;
    /** 竖杆在模型里的顶端 Y */
    static final float EXIT_RIB_TOP = 10.45f;

    /** 出口小牌贴图（按 pos+side+编号 缓存；编号没变不重画） */
    static ResourceLocation exitBadgeTex(SignBlockEntity be, int side, String code) {
        String key = "exitbadge|" + be.getBlockPos().asLong() + "|" + side + "|" + code;
        ResourceLocation cached = TEX.get(key);
        if (cached != null) return PlateFinish.face(be, 100 + side, cached);
        BufferedImage img = SignDataProvider.exitBadgeTexture(be, side);
        if (img == null) return null;
        ResourceLocation loc = upload(key, img);
        return PlateFinish.face(be, 100 + side, loc);
    }

    /**
      * 在一个牌面（panelLeft~panelRight）上方画「出口编号小牌」：
      * 小牌立在牌顶上方（高度按 2:1），盖住的竖杆向上延伸到小牌顶并加扣件。
     */
    private static void renderExitSide(PoseStack pose, MultiBufferSource buf, int light,
                                       SignBlockEntity be, int side,
                                       float panelLeft, float panelRight) {
        String code = side == 1 ? be.getExitCode2() : be.getExitCode();
        if (code == null) return;
        code = code.trim();
        if (code.isEmpty()) return;
        if (exitBadgeModel == null) return;
        ObjModel badgeM = TrafficLightRenderer.shadowPassNow() ? shadowSub(exitBadgeModel) : exitBadgeModel;
        ObjModel ribM = TrafficLightRenderer.shadowPassNow() ? shadowSub(exitRibModel) : exitRibModel;

        int corner = side == 1 ? be.getExitCorner2() : be.getExitCorner();
        float W = panelRight - panelLeft;
        float bw = Math.max(W, 6.0f) * EXIT_BADGE_W_RATIO;   // 高度 4 时 6:4 宽=6，小牌保持 6:4 下的大小
        float bh = bw * 0.5f;               // 小牌贴图 2:1
        float y0 = EXIT_PANEL_TOP;
        float y1 = y0 + bh;
        float x0 = corner == 1 ? panelLeft : (panelRight - bw);

        ResourceLocation tex = exitBadgeTex(be, side, code);

        // 1) 小牌面片（贴在牌面同向，z=0.20）
        pose.pushPose();
        pose.translate(x0, y0, 0.20f);
        pose.scale(bw / 2f, bh, 1f);        // 模型是 2.0 x 1.0
        // 正面 m_exit 用编号贴图；背面/四周 m_metal 用金属贴图
        badgeM.render(pose, buf, 1.0f, light,
                mat -> (mat != null && mat.contains("metal")) ? METAL_TEX : tex);
        pose.popPose();

        // 2) 竖杆延伸 + 扣件：小牌范围盖住的竖杆才延伸
        int n = Math.max(2, Math.round(W));
        for (int i = 0; i < n; i++) {
            float cx = panelLeft + 0.5f + i * (W - 1f) / (n - 1);
            if (cx < x0 - 0.05f || cx > x0 + bw + 0.05f) continue;
            if (ribM != null) {
                float len = y1 - EXIT_RIB_TOP;
                if (len > 0.01f) {
                    pose.pushPose();
                    pose.translate(cx, EXIT_RIB_TOP, 0f);
                    pose.scale(1f, len, 1f);
                    ribM.render(pose, buf, 1.0f, light, mat -> METAL_TEX);
                    pose.popPose();
                }
            }
        }
    }

    private static final ResourceLocation US_METAL = new ResourceLocation(Lupai.MOD_ID, "textures/sign/metal_us.png");
    static ResourceLocation metalFor(SignBlockEntity be) {
        return be.getBlockState().is(com.hzy.lupai.block.ModBlocks.SMALL_US.get()) ? US_METAL : METAL_TEX;
    }

    static ObjModel smallModelFor(SignBlockEntity be) {
        ensureModels();
        var style = com.hzy.lupai.block.RegionalSignBlock.style(be.getBlockState());
        return style == null ? smallModel : ratioModel(style.id + ".obj");
    }

    public static ObjModel modelFor(boolean big) {
        ensureModels();
        return big ? bigModel : smallModel;
    }

    public static ResourceLocation metalTex() {
        ensureModels();
        return METAL_TEX;
    }

    public static ResourceLocation uploadPublic(String key, BufferedImage img) {
        return upload(key, img);
    }

    @Override
    public int getViewDistance() {
        // 方块实体默认只画 64~256 格。这里放到视距的 2 倍（至少 512），
        // 视距外（区块还在的情况下）也能看到简化版的牌子；再远交给 voxy / DH 的地形 LOD。
        return (int) Math.max(512.0, viewDistanceBlocks() * 2.0);
    }

    /**
      * 玩家是否在「远程放大观看」。
      * <p>
      * 用 Camera#getFov()（voxy 里 getGameFoV 读的也是这个）——
      * 它是实际生效的 FOV，望远镜、缩放键、药水效果全算进去了；
      * 读 options.fov() 只是设置值，开镜时不会变。
     */
    public static boolean zoomedIn() {
        try {
            Minecraft mc = Minecraft.getInstance();
            if (mc.player != null && mc.player.isScoping()) return true;
            // 1.20.1 的 Camera 没有 getFov()，这里读 FOV 设置值；
            // 开镜（望远镜）另外用 isScoping() 兜住，两种放大方式都能识别。
            return mc.options.fov().get() <= 45;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * 实时预览牌面：同尺寸直接复用纹理对象并原地刷新像素（ResourceLocation 不变，SignVbo 不重烘）；
     * 尺寸变化时换新 ResourceLocation 注册，使 SignVbo 的签名失效并重新烘焙，同时释放旧纹理。
     * 当前 pos 只保留本次设置的槽位，另一侧自动清理，避免编辑器滑动切换槽位后残留旧预览。
     * 只在客户端渲染线程调用；img 为 null 等价于清除该槽位。
     */
    public static void setLivePoster(BlockPos pos, int slot, BufferedImage img) {
        if (pos == null) return;
        if (img == null) {
            clearLivePoster(pos, slot);
            return;
        }
        int w = img.getWidth(), h = img.getHeight();
        if (w <= 0 || h <= 0) return;
        int s = slot == 1 ? 1 : 0;
        LiveKey key = new LiveKey(pos.asLong(), s);
        NativeImage ni = null;
        try {
            syncLiveLevel();
            TextureManager tm = Minecraft.getInstance().getTextureManager();
            LiveTex cur = LIVE_POSTERS.get(key);
            if (cur != null && cur.width == w && cur.height == h
                    && tm.getTexture(cur.location) instanceof DynamicTexture dt) {
                NativeImage pixels = dt.getPixels();
                if (pixels != null && pixels.getWidth() == w && pixels.getHeight() == h) {
                    copyPixels(img, pixels);
                    dt.upload();
                    PlateFinish.changed(cur.location);
                    clearLivePoster(pos, 1 - s);
                    return;
                }
            }
            ni = new NativeImage(NativeImage.Format.RGBA, w, h, false);
            copyPixels(img, ni);
            ResourceLocation loc = new ResourceLocation(Lupai.MOD_ID, "sign_live_" + (livePosterSeq++));
            tm.register(loc, new DynamicTexture(ni));
            ni = null; // 像素所有权交给 DynamicTexture
            LiveTex old = LIVE_POSTERS.put(key, new LiveTex(loc, w, h));
            if (old != null) releaseLive(old.location);
            clearLivePoster(pos, 1 - s);
        } catch (Throwable t) {
            Lupai.LOG.warn("[lupai] 路牌实时预览贴图更新失败: {}", t.toString());
        } finally {
            if (ni != null) ni.close();
        }
    }

    /** 清除指定方块一侧的实时预览（0=左侧/单面，1=右侧牌面），并释放其动态纹理。 */
    public static void clearLivePoster(BlockPos pos, int slot) {
        if (pos == null) return;
        LiveTex old = LIVE_POSTERS.remove(new LiveKey(pos.asLong(), slot == 1 ? 1 : 0));
        if (old != null) releaseLive(old.location);
    }

    /** 清除该方块两侧的实时预览；编辑器退出时可直接调用，不必关心当前槽位。 */
    public static void clearLivePosters(BlockPos pos) {
        if (pos == null) return;
        clearLivePoster(pos, 0);
        clearLivePoster(pos, 1);
    }

    /** 世界切换 / 登出时释放全部实时预览纹理。 */
    public static void clearAllLivePosters() {
        if (LIVE_POSTERS.isEmpty()) return;
        for (LiveTex t : LIVE_POSTERS.values()) releaseLive(t.location);
        LIVE_POSTERS.clear();
    }

    /** 当前槽位的实时预览纹理；没有覆盖时返回 null。 */
    public static ResourceLocation livePoster(BlockPos pos, int slot) {
        if (pos == null) return null;
        LiveTex e = LIVE_POSTERS.get(new LiveKey(pos.asLong(), slot == 1 ? 1 : 0));
        return e == null ? null : e.location;
    }

    private static ResourceLocation livePanel(BlockPos pos, boolean poster2, int slot) {
        int s = slot == 1 ? 1 : 0;
        ResourceLocation loc = livePoster(pos, s);
        // 单面牌只有一块牌面：无论调用方传 0 还是 1 都取当前唯一覆盖。
        if (loc == null && !poster2) loc = livePoster(pos, 1 - s);
        return loc;
    }

    private static void releaseLive(ResourceLocation loc) {
        if (loc == null) return;
        try {
            Minecraft.getInstance().getTextureManager().release(loc);
        } catch (Throwable t) {
            Lupai.LOG.warn("[lupai] 释放路牌实时预览贴图失败: {}", t.toString());
        }
    }

    private static void syncLiveLevel() {
        Level level = Minecraft.getInstance().level;
        if (level == null) return;
        if (liveLevel == null) {
            liveLevel = level;
        } else if (liveLevel != level) {
            clearAllLivePosters();
            liveLevel = level;
        }
    }
}
