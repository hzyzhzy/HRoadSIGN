package com.hzy.lupai.client;

import com.hzy.lupai.Lupai;
import com.hzy.lupai.block.SignBlockEntity;
import com.hzy.lupai.render.LargeSignPainter;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

import java.awt.image.BufferedImage;
import java.util.LinkedHashMap;
import java.util.Map;

/**
  * 路牌文字编辑界面。
  * <p>
  * 中间是当前牌面的实时预览，每个文字槽位都能直接点；点中之后镜头会
  * 非线性地放大 2 倍并聚焦到那个位置（缓出三次曲线，约 0.2 秒），
  * 然后在下面打字、回车生效，世界里的牌子立刻重画。
  * <p>
  * 顶部有「手动编辑」开关：
  * <ul>
  * <li>关闭（默认）：内容跟着路网自动算，和以前一样；</li>
  * <li>打开：先按自动内容算一遍，之后不再自动更新，全按这里编辑的文字来。</li>
  * </ul>
 */
public class SignEditScreen extends Screen {

    /** 大牌画布 */
    private static final double CANVAS_W = 2268.0;
    private static final double CANVAS_H = 1513.0;
    /** 小牌模板（正方形 UV） */
    private static final double SMALL_W = 2048.0;
    private static final double SMALL_H = 2048.0;
    /** 聚焦放大倍数 */
    private static final float ZOOM_MAX = 2.0f;
    /** 每帧推进的归一化时间（≈12 帧走完，60fps 下 0.2 秒） */
    private static final float ANIM_STEP = 0.085f;

    /** 槽位 → 中文名（顺序即预览上的叠放顺序） */
    private static final Map<String, String> LABELS = new LinkedHashMap<>();

    static {
        LABELS.put("north", "方位（北 N）");
        LABELS.put("top_name", "顶部主路名");
        LABELS.put("top_dist", "顶部距离");
        LABELS.put("left_name", "左侧路名");
        LABELS.put("left_dist", "左侧距离");
        LABELS.put("right_name", "右侧路名");
        LABELS.put("right_dist", "右侧距离");
        LABELS.put("cross", "中央交叉路");
        LABELS.put("bottom", "底部白条");
    }

    private final BlockPos pos;
    private String selected = null;
    /** 最近一次真正选中的槽位：点空白/换焦点之后仍然记得，避免「应用」变成空操作 */
    private String lastSelected = null;

    private EditBox input;
    private Button modeButton;
    /** 标题栏上的字体按钮（显示当前字体名，点开系统字体选择器） */
    private Button fontButton;
    /** 小牌当前编辑哪一面：0 = 正面（朝 facing），1 = 背面 */
    private int smallSide = 0;
    /** 小牌的「编辑：正面 / 背面」切换按钮（要改文字，所以留个引用） */
    private Button sideButton;

    /** 小牌 3D 预览：推近程度、模型绕 Y 轴的角度（切面时转 180°） */
    private float smallZoom = 1f, smallZoomTo = 1f;
    /** 180° = 看正面（渲染时是 180 + smallYaw，所以这个值要反过来配） */
    private float smallYaw = 180f, smallYawTo = 180f;

    private ResourceLocation previewTex;
    private int previewW, previewH;
    private int uploadedFor = Integer.MIN_VALUE;

    // 镜头（预览视口）：zoom + 聚焦中心（画布坐标）
    private float zoom = 1f;
    private float cx = (float) (CANVAS_W / 2), cy = (float) (CANVAS_H / 2);
    private float zoomFrom = 1f, zoomTo = 1f;
    private float cxFrom, cyFrom, cxTo, cyTo;
    private float animT = 1f;

    // 3D 倾斜（跟随鼠标）
    private float tiltX, tiltY;          // 当前角度
    private float tiltXTo, tiltYTo;      // 目标角度
    /** 最大倾斜角（度） */
    private static final float TILT_MAX = 10.0f;

    public SignEditScreen(BlockPos pos) {
        super(Component.literal("编辑路牌文字"));
        this.pos = pos;
        this.cxFrom = this.cxTo = this.cx;
        this.cyFrom = this.cyTo = this.cy;
    }

    /** 这块牌是不是小牌 */
    private boolean isSmall() {
        var level = Minecraft.getInstance().level;
        if (level == null) return false;
        return level.getBlockState(pos).getBlock() instanceof com.hzy.lupai.block.SignBlock sb
                && sb.kind() == com.hzy.lupai.block.SignBlock.Kind.SMALL;
    }

    private double canvasW() {
        return isSmall() ? SMALL_W : CANVAS_W;
    }

    private double canvasH() {
        return isSmall() ? SMALL_H : CANVAS_H;
    }

    private SignBlockEntity be() {
        var level = Minecraft.getInstance().level;
        return (level != null && level.getBlockEntity(pos) instanceof SignBlockEntity sbe) ? sbe : null;
    }

    // 布局

    private int pvX() {
        return (this.width - previewW) / 2;
    }

    private int pvY() {
        return Math.max(28, (this.height - previewH) / 2 - 16);
    }

    @Override
    protected void init() {
        SignBlockEntity sbe = be();
        int maxW = (int) (this.width * 0.72);
        previewW = maxW;
        if (isSmall()) {
            // 小牌是竖的（2.7 高 × 1.8 宽），预览区也给竖版，别用正方形浪费屏幕
            previewH = (int) (maxW * 1.35);
        } else {
            previewH = (int) (maxW * canvasH() / canvasW());
        }
        // 底部要放 [自动获取][输入框][切面][应用][关闭]，留 64px
        if (pvY() + previewH > this.height - 104) {
            previewH = this.height - 104 - pvY();
            previewW = isSmall()
                    ? (int) (previewH / 1.35)
                    : (int) (previewH * canvasW() / canvasH());
        }

        if (isSmall()) previewW = Math.min(width - 24, Math.max(284, previewW));

        // 操作区两行：
        // 第一行 [自动获取] [编辑：正面/背面]
        // 第二行 [输入框 ............] [应用]
        // 关闭挪到标题栏右侧。一行塞四个一定挤爆（previewW 只有 330 左右）。
        int barY = pvY() + previewH + 6;

        modeButton = Button.builder(modeText(sbe), b -> {
            SignBlockEntity s0 = be();
            if (s0 == null) return;
            send("", "", !s0.isManualEdit());
            uploadedFor = Integer.MIN_VALUE;
            modeButton.setMessage(modeText(be()));
        }).bounds(pvX(), barY, 112, 18).build();
        addRenderableWidget(modeButton);

        if (isSmall()) {
            sideButton = Button.builder(
                            Component.literal(smallSide == 0 ? "编辑：正面" : "编辑：背面"),
                            b -> {
                                smallSide = 1 - smallSide;
                                smallZoomTo = 1.25f;
                                // 渲染时角度是 180 + smallYaw：正面要 180（合起来 360=0），
                                // 背面要 0（合起来 180）。原来写反了，正反面正好颠倒。
                                smallYawTo = smallSide == 0 ? 180f : 0f;
                                if (sideButton != null) {
                                    sideButton.setMessage(Component.literal(
                                            smallSide == 0 ? "编辑：正面" : "编辑：背面"));
                                }
                                if (input != null) {
                                    input.setValue(currentText(smallSide == 0 ? "small_front" : "small_back"));
                                }
                            })
                    .bounds(pvX() + 118, barY, 104, 18).build();
            addRenderableWidget(sideButton);
        }

        if (sbe != null && sbe.getBlockState().getBlock() instanceof com.hzy.lupai.block.SignBlock sbk
                && (sbk.kind() == com.hzy.lupai.block.SignBlock.Kind.POSTER || sbk.kind() == com.hzy.lupai.block.SignBlock.Kind.POSTER2)) {
            addRenderableWidget(Button.builder(Component.literal("在线图片"), b ->
                    Minecraft.getInstance().setScreen(new PosterSelectScreen(pos, this, null)))
                    .bounds(pvX() + 118, barY, 84, 18).build());
            addRenderableWidget(Button.builder(Component.literal("牌面编辑"), b -> {
                final int ratioCode = sbe.getPosterRatio(0);
                float aspect = ratioCode == 0 ? 1.5f : (float) com.hzy.lupai.block.SignBlockEntity.ratioWH(ratioCode);
                Minecraft.getInstance().setScreen(new GantrySignEditorScreen(pos, aspect, sbe.getPosterName(), nm -> {
                    com.hzy.lupai.net.PosterNet.CHANNEL.sendToServer(
                            new com.hzy.lupai.net.PosterNet.SetPoster(pos, nm, 0, ratioCode));
                }, true));
            }).bounds(pvX() + 206, barY, 84, 18).build());
        }

        EditBox previous = input;
        input = new EditBox(this.font, pvX(), barY + 22,
                Math.max(80, previewW - 108), 18, Component.literal("文字"));
        input.setMaxLength(120);
        if (previous != null) {
            input.setValue(previous.getValue());
            input.moveCursorTo(previous.getCursorPosition());
        } else if (isSmall() && sbe != null && sbe.isManualEdit()) {
            input.setValue(currentText(smallSide == 0 ? "small_front" : "small_back"));
        }
        input.setHint(Component.literal("输入文字后按回车"));
        addRenderableWidget(input);

        // 粘贴走的是剪贴板字符串，不经过 GLFW 的 char 回调，中文原样保留。
        addRenderableWidget(Button.builder(Component.literal("粘贴"), b -> {
            try {
                String clip = Minecraft.getInstance().keyboardHandler.getClipboard();
                if (clip != null && !clip.isEmpty()) {
                    input.setValue(clip);
                    input.setFocused(true);
                    setFocused(input);
                }
            } catch (Throwable ignored) {
            }
        }).bounds(pvX() + previewW - 104, barY + 22, 50, 18).build());

        addRenderableWidget(Button.builder(Component.literal("应用"), b -> applyInput())
                .bounds(pvX() + previewW - 50, barY + 22, 50, 18).build());

        // 关闭放标题栏右边，不再跟操作区抢位置
        addRenderableWidget(Button.builder(Component.literal("关闭"), b -> onClose())
                .bounds(pvX() + previewW - 52, pvY() - 30, 52, 16).build());

        // 字体：放在标题栏，不跟下面两行操作区抢位置。
        // 默认是「内置」——就是模组自带的那套交通字（sign.ttf），不选就不会变。
        FontLibrary.warmUp();
        fontButton = Button.builder(fontText(sbe), b -> openFontPicker())
                .bounds(pvX() + previewW - 160, pvY() - 30, 104, 16).build();
        addRenderableWidget(fontButton);

        uploadPreview(sbe);
    }

    /** 字体按钮上显示的字：内置就写「内置」，否则截断显示字体名 */
    private Component fontText(SignBlockEntity sbe) {
        String f = sbe == null ? "" : sbe.getFontFamily();
        if (FontLibrary.isBuiltin(f)) return Component.literal(sbe != null && sbe.getBlockState().getBlock() instanceof com.hzy.lupai.block.RegionalSignBlock
                ? "选择字体：地区默认" : "选择字体：内置");
        String shortName = f.length() > 5 ? f.substring(0, 5) + "…" : f;
        return Component.literal((FontLibrary.exists(f) ? "字体：" : "§c字体：") + shortName);
    }

    /** 打开系统字体选择器；选完立刻写进方块实体并发包同步给所有人 */
    private void openFontPicker() {
        SignBlockEntity sbe = be();
        String cur = sbe == null ? "" : sbe.getFontFamily();
        Minecraft.getInstance().setScreen(new FontPickScreen(this, cur, family -> {
            SignBlockEntity t = be();
            if (t != null) {
                t.setFontFamily(family);
                // 立刻重画预览：uploadPreview 的签名已经含字体，这一下就会真的重绘
                uploadPreview(t);
            }
            com.hzy.lupai.net.PosterNet.CHANNEL.sendToServer(
                    new com.hzy.lupai.net.PosterNet.SetFont(pos, family));
            if (fontButton != null) fontButton.setMessage(fontText(be()));
        }));
    }

    private Component modeText(SignBlockEntity sbe) {
        boolean manual = sbe != null && sbe.isManualEdit();
        return Component.literal(manual ? "手动编辑：开" : "自动获取");
    }

    private void send(String slot, String text, boolean manual) {
        com.hzy.lupai.net.PosterNet.CHANNEL.sendToServer(
                new com.hzy.lupai.net.PosterNet.SetSignText(pos, slot, text, manual));
    }

    /** 提示文字（几秒后自动消失），用来解释"为什么没反应" */
    private String flash = "";
    private long flashUntil = 0;

    private void say(String msg) {
        flash = msg;
        flashUntil = System.currentTimeMillis() + 2500;
    }

    /**
      * 某个槽位「此刻牌面上显示的文字」：自定义过就是自定义的，否则按服务端存的版面算出来。
      * 编辑时用它预填输入框，点开就能直接改。
     */
    private String currentText(String slot) {
        SignBlockEntity sbe = be();
        if (sbe == null) return "";
        String custom = sbe.getCustomText().get(slot);
        if (custom != null && !custom.isEmpty()) return custom;

        if (slot.startsWith("small_")) {
            double x = sbe.getBlockPos().getX() + 0.5;
            double z = sbe.getBlockPos().getZ() + 0.5;
            var sm = com.hzy.lupai.data.SignContent.smallAt(x, z, sbe.getFacing());
            return "small_front".equals(slot) ? sm.cn : sm.cnBack;
        }

        var panel = com.hzy.lupai.data.SignContent.decode(sbe.getLayoutJson());
        if (panel == null) return "";
        int dirIdx = Math.floorMod(sbe.getFacing() + 2, 4);
        switch (slot) {
            case "north":
                return com.hzy.lupai.data.SignContent.DIR_CN[dirIdx] + " "
                        + com.hzy.lupai.data.SignContent.DIR_EN[dirIdx];
            case "top_name":
                return panel.ahead.isEmpty() ? panel.cross : panel.ahead.get(0).name;
            case "top_dist":
                return panel.ahead.isEmpty() ? ""
                        : "(" + SignDataProvider.roundDist(panel.ahead.get(0).dist) + "m)";
            case "cross":
                return panel.cross;
            case "left_name":
                return panel.left.isEmpty() ? "" : panel.left.get(0).name;
            case "left_dist":
                return panel.left.isEmpty() ? ""
                        : "(" + SignDataProvider.roundDist(panel.left.get(0).dist) + "m)";
            case "right_name":
                return panel.right.isEmpty() ? "" : panel.right.get(0).name;
            case "right_dist":
                return panel.right.isEmpty() ? ""
                        : "(" + SignDataProvider.roundDist(panel.right.get(0).dist) + "m)";
            case "bottom": {
                StringBuilder sb = new StringBuilder();
                for (int i = 1; i <= 2 && i < panel.ahead.size(); i++) {
                    if (sb.length() > 0) sb.append(' ');
                    sb.append(panel.ahead.get(i).name).append(' ')
                            .append(SignDataProvider.roundDist(panel.ahead.get(i).dist)).append('m');
                }
                return sb.toString();
            }
            default:
                return "";
        }
    }

    private void applyInput() {
        if (!isSmall() && selected == null) selected = lastSelected;
        if (isSmall()) {
            String slot = smallSide == 0 ? "small_front" : "small_back";
            send(slot, input.getValue(), true);
            uploadedFor = Integer.MIN_VALUE;
            say("已应用：" + (smallSide == 0 ? "正面路名" : "背面路名"));
            return;
        }
        if (selected == null) {
            say("先点一下牌面上的文字框，再输入");
            return;
        }
        send(selected, input.getValue(), true);
        uploadedFor = Integer.MIN_VALUE;
        say("已应用：" + LABELS.get(selected));
    }

    // 镜头动画

    private void flyTo(double tx, double ty, float tz) {
        zoomFrom = zoom;
        cxFrom = cx;
        cyFrom = cy;
        zoomTo = tz;
        cxTo = (float) clamp(tx, 0, CANVAS_W);
        cyTo = (float) clamp(ty, 0, CANVAS_H);
        animT = 0f;
    }

    private void release() {
        selected = null;
        flyTo(CANVAS_W / 2, CANVAS_H / 2, 1f);
    }

    private static double clamp(double v, double lo, double hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }

    /** 缓出三次：起步快、收尾慢，是明确的非线性曲线 */
    private static float easeOutCubic(float t) {
        float u = 1f - t;
        return 1f - u * u * u;
    }

    private void stepAnim() {
        if (animT >= 1f) return;
        animT = Math.min(1f, animT + ANIM_STEP);
        float e = easeOutCubic(animT);
        zoom = zoomFrom + (zoomTo - zoomFrom) * e;
        cx = cxFrom + (cxTo - cxFrom) * e;
        cy = cyFrom + (cyTo - cyFrom) * e;
    }

    /** 当前可见的画布窗口：{左上 u0, 左上 v0, 可见宽, 可见高} */
    private double[] viewport() {
        double cw = canvasW(), ch = canvasH();
        double vw = cw / zoom;
        double vh = ch / zoom;
        double u0 = clamp(cx - vw / 2, 0, cw - vw);
        double v0 = clamp(cy - vh / 2, 0, ch - vh);
        return new double[]{u0, v0, vw, vh};
    }

    /** 英文槽位（xxx_en）复用中文槽位的矩形 */
    private static LargeSignPainter.Slot slotOf(String key) {
        String base = key.endsWith("_en") ? key.substring(0, key.length() - 3) : key;
        return LargeSignPainter.SLOTS.get(base);
    }

    private int[] screenRect(LargeSignPainter.Slot s, double[] vp) {
        double u0 = vp[0], v0 = vp[1], vw = vp[2], vh = vp[3];
        int sx = pvX() + (int) Math.round((s.L - u0) / vw * previewW);
        int sy = pvY() + (int) Math.round((s.T - v0) / vh * previewH);
        int sw = Math.max(4, (int) Math.round(s.W / vw * previewW));
        int sh = Math.max(4, (int) Math.round(s.H / vh * previewH));
        return new int[]{sx, sy, sw, sh};
    }

    // 预览贴图

    private void uploadPreview(SignBlockEntity sbe) {
        if (sbe == null) return;
        // 签名必须覆盖所有会影响贴图的字段。
        // 之前只算了 manualEdit / customText / roadName / facing，漏掉字体（还有主题、海报）——
        // 于是改字体时 hash 不变，函数当场 return，预览一直停在旧字体上，
        // 非得像用户说的那样"再改一个字"才因为 customText 变了而重画。
        int hash = (sbe.isManualEdit() + "|" + sbe.getCustomText() + "|" + sbe.getFontFamily()
                + "|" + sbe.getTheme() + "|" + sbe.getPosterName() + "|" + sbe.getCacheKey()
                + "|" + sbe.getRoadName() + "|" + sbe.getRoadEn()).hashCode()
                + sbe.getFacing() * 17 + sbe.getPosterIndex() * 13;
        if (hash == uploadedFor) return;
        uploadedFor = hash;

        BufferedImage img = isSmall()
                ? SignDataProvider.smallTexture(sbe, sbe.getTheme())
                : SignDataProvider.bigTexture(sbe, sbe.getTheme());
        if (img == null) return;
        try {
            int w = img.getWidth(), h = img.getHeight();
            com.mojang.blaze3d.platform.NativeImage ni =
                    new com.mojang.blaze3d.platform.NativeImage(
                            com.mojang.blaze3d.platform.NativeImage.Format.RGBA, w, h, false);
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    int argb = img.getRGB(x, y);
                    int a = (argb >>> 24) & 0xFF;
                    int r = (argb >> 16) & 0xFF, g = (argb >> 8) & 0xFF, b = argb & 0xFF;
                    ni.setPixelRGBA(x, y, (a << 24) | (b << 16) | (g << 8) | r);
                }
            }
            ResourceLocation loc = new ResourceLocation(Lupai.MOD_ID, "edit_preview_" + pos.asLong());
            Minecraft.getInstance().getTextureManager().register(loc, new DynamicTexture(ni));
            previewTex = loc;
            com.hzy.lupai.cache.SignCache.releaseLast();
        } catch (Exception e) {
            Lupai.LOG.error("编辑预览上传失败", e);
        }
    }

    /**
      * 小牌预览：直接把整块模型（牌面 + 立柱）画进界面。
      * 切「正面 / 背面」时模型绕 Y 轴真的转 180°（不是换一张贴图），
      * 同时非线性推近一点，手感和大牌点槽位那套一致。
     */
    private void renderSmall3D(GuiGraphics g, SignBlockEntity sbe, int x, int y,
                               int mouseX, int mouseY) {
        if (sbe == null) return;

        // 平滑收敛（指数逼近，起步快收尾慢）
        smallZoom += (smallZoomTo - smallZoom) * 0.22f;
        smallYaw += (smallYawTo - smallYaw) * 0.22f;

        // 跟随鼠标的轻微倾斜
        float tyTo = (float) ((mouseX - (x + previewW / 2.0)) / (previewW / 2.0)) * TILT_MAX;
        float txTo = (float) (-(mouseY - (y + previewH / 2.0)) / (previewH / 2.0)) * TILT_MAX;
        tiltY += (Math.max(-TILT_MAX, Math.min(TILT_MAX, tyTo)) - tiltY) * 0.22f;
        tiltX += (Math.max(-TILT_MAX, Math.min(TILT_MAX, txTo)) - tiltX) * 0.22f;

        var style = com.hzy.lupai.block.RegionalSignBlock.style(sbe.getBlockState());
        var model = SignRenderer.smallModelFor(sbe);
        if (model == null) return;
        if (previewTex == null) return;
        net.minecraft.resources.ResourceLocation panel = previewTex;
        net.minecraft.resources.ResourceLocation metal = SignRenderer.metalFor(sbe);

        Minecraft mc = Minecraft.getInstance();
        // 小牌模型包围盒：宽 1.8、高 3.2（含底座）、深 0.4 —— 按高度铺满 85% 的预览区
        float scale = style == null ? (float) (previewH * 0.85 / 3.2) * smallZoom
                : Math.min(previewH * .86f / 2.8f, previewW * .87f / 2.1f) * Math.min(1.09f, smallZoom);

        var pose = new com.mojang.blaze3d.vertex.PoseStack();
        pose.translate(x + previewW / 2.0, y + previewH / 2.0, 200.0);
        // 用负 Y 缩放把「Y 朝上」的模型塞进「Y 朝下」的界面。
        // 别改成 rotateX(180)：那是纯旋转，会把牌子的正面转到背面去，文字就镜像了。
        pose.scale(scale, -scale, scale);

        var rot = new org.joml.Quaternionf();
        rot.rotationY((float) Math.toRadians(180.0 + smallYaw + tiltY));
        var rotX = new org.joml.Quaternionf().rotationX((float) Math.toRadians(tiltX));
        rot.mul(rotX);
        pose.mulPose(rot);
        // 小牌模型原点在底部中心：把包围盒中心 (0, 1.1, 0) 挪到原点
        // 负 Y 缩放已经把模型上下翻过来了：模型中心 y=1.1 会跑到屏幕上方，
        // 所以要再减 1.1 把它拉回预览区正中（写 +1.1 会把整块牌顶出屏幕上沿，
        // 只剩底座留在画面里 —— 实测就是这个现象）。
        if (style == null) pose.translate(0f, -1.1f, 0f);
        else pose.translate(-style.x, -1.34f, 0f);

        // 关键：把模型裁在预览区里，否则它会盖到下面的按钮条上
        g.enableScissor(x, y, x + previewW, y + previewH);
        try {
            var buf = mc.renderBuffers().bufferSource();
            model.render(pose, buf, 1.0f, 0xF000F0,
                    mat -> (mat != null && mat.contains("metal")) ? metal : panel);
            buf.endBatch();
        } catch (Throwable ignored) {
        } finally {
            g.disableScissor();
        }
    }

    // 渲染

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        // 毛玻璃背景：把游戏画面模糊掉当底，再压一层很淡的暗色
        renderBackground(g);

        SignBlockEntity sbe = be();
        uploadPreview(sbe);
        stepAnim();

        int x = pvX(), y = pvY();
        double[] vp = viewport();

        // 鼠标位置 → 目标倾斜角（牌子朝鼠标方向转一点）
        tiltYTo = (float) ((mouseX - (x + previewW / 2.0)) / (previewW / 2.0)) * TILT_MAX;
        tiltXTo = (float) (-(mouseY - (y + previewH / 2.0)) / (previewH / 2.0)) * TILT_MAX;
        tiltXTo = Math.max(-TILT_MAX, Math.min(TILT_MAX, tiltXTo));
        tiltYTo = Math.max(-TILT_MAX, Math.min(TILT_MAX, tiltYTo));
        tiltX += (tiltXTo - tiltX) * 0.22f;
        tiltY += (tiltYTo - tiltY) * 0.22f;

        float rx = (float) Math.toRadians(tiltX);
        float ry = (float) Math.toRadians(tiltY);
        // 正交投影下的 3D 旋转（GUI 没有透视，用仿射矩阵近似出倾斜感）
        org.joml.Matrix4f tilt = new org.joml.Matrix4f(
                (float) Math.cos(ry), (float) (Math.sin(rx) * Math.sin(ry)), 0f, 0f,
                0f, (float) Math.cos(rx), 0f, 0f,
                (float) Math.sin(ry), (float) (-Math.sin(rx) * Math.cos(ry)), 1f, 0f,
                0f, 0f, 0f, 1f);

        var ps = g.pose();
        // 牌面外的一圈「卡座」：外发光 + 逐层加深，做出一点厚度/悬浮感
        g.fillGradient(x - 12, y - 12, x + previewW + 12, y + previewH + 12,
                0x33FFFFFF, 0x11FFFFFF);
        g.fill(x - 8, y - 8, x + previewW + 8, y + previewH + 8, 0xAA0A0A0A);

        ps.pushPose();
        ps.translate(x + previewW / 2.0, y + previewH / 2.0, 0);
        ps.mulPoseMatrix(tilt);
        ps.translate(-previewW / 2.0, -previewH / 2.0, 0);

        // 牌面衬底（做出一点厚度感）
        g.fill(-5, -5, previewW + 5, previewH + 5, 0xFF1A1D22);
        if (previewTex != null && !isSmall()) {
            // 按视口裁 UV：放大 2 倍时只画画布的 1/4
            g.blit(previewTex, 0, 0, previewW, previewH,
                    (float) vp[0], (float) vp[1], (int) vp[2], (int) vp[3],
                    (int) canvasW(), (int) canvasH());
        }

        // 先选出「唯一一个」悬停槽位：重叠的矩形（top_name 盖住 top_dist）原来会
        // 同时命中、各画一个标签，两条提示就叠在一起了。这里取面积最小的那个（最精确）。
        double[] mapped = untransform(mouseX, mouseY);
        double ux = mapped[0], uy = mapped[1];
        boolean inPv = ux >= pvX() && ux < pvX() + previewW
                && uy >= pvY() && uy < pvY() + previewH;
        String hoverKey = null;
        long hoverArea = Long.MAX_VALUE;
        if (inPv && !isSmall()) {
            for (Map.Entry<String, String> en : LABELS.entrySet()) {
                LargeSignPainter.Slot sl = slotOf(en.getKey());
                if (sl == null) continue;
                int[] r = screenRect(sl, vp);
                if (ux >= r[0] - 3 && ux < r[0] + r[2] + 3
                        && uy >= r[1] - 3 && uy < r[1] + r[3] + 3) {
                    long area = (long) r[2] * r[3];
                    if (area < hoverArea) {
                        hoverArea = area;
                        hoverKey = en.getKey();
                    }
                }
            }
        }

        for (Map.Entry<String, String> en : LABELS.entrySet()) {
            if (isSmall()) break;      // 小牌没有大牌那套槽位，别乱画框
            LargeSignPainter.Slot sl = slotOf(en.getKey());
            if (sl == null) continue;
            int[] r = screenRect(sl, vp);
            int sx = r[0] - x, sy = r[1] - y, sw = r[2], sh = r[3];
            if (sx + sw < 0 || sx > previewW || sy + sh < 0 || sy > previewH) continue;

            boolean hover = en.getKey().equals(hoverKey);
            boolean sel = en.getKey().equals(selected);
            int color = sel ? 0xFFFF8000 : (hover ? 0xFFFFFF00 : 0x40FFFFFF);
            if (sel || hover) g.fill(sx, sy, sx + sw, sy + sh, 0x30FFFFFF);
            g.fill(sx, sy, sx + sw, sy + 1, color);
            g.fill(sx, sy + sh - 1, sx + sw, sy + sh, color);
            g.fill(sx, sy, sx + 1, sy + sh, color);
            g.fill(sx + sw - 1, sy, sx + sw, sy + sh, color);

            // 牌面上一个字都不画：槽位名统一走标题栏右侧，避免和牌面里的中英文互相压
        }
        ps.popPose();

        // 小牌：整块模型画在面板底之上，这样不会被底色盖掉
        if (isSmall()) {
            renderSmall3D(g, sbe, x, y, mouseX, mouseY);
        }

        // 悬停提示

        // 标题栏
        int barTop = y - 34;
        g.fillGradient(x - 12, barTop, x + previewW + 12, barTop + 22, 0xCC000000, 0x33000000);
        g.fill(x - 12, barTop + 22, x + previewW + 12, barTop + 23, 0x66FFFFFF);
        g.drawString(this.font, "编辑路牌文字", x - 4, barTop + 7, 0xFFFFFF);
        String right = selected != null ? LABELS.get(selected) : "";
        if (right.isEmpty()) {
            double[] vp2 = viewport();
            for (Map.Entry<String, String> en2 : LABELS.entrySet()) {
                LargeSignPainter.Slot sl2 = slotOf(en2.getKey());
                if (sl2 == null) continue;
                int[] r2 = screenRect(sl2, vp2);
                if (mouseX >= r2[0] - 3 && mouseX < r2[0] + r2[2] + 3
                        && mouseY >= r2[1] - 3 && mouseY < r2[1] + r2[3] + 3) {
                    right = en2.getValue();
                    break;
                }
            }
        }
        if (!right.isEmpty()) {
            int rw = this.font.width(right);
            g.drawString(this.font, right, x + previewW - rw + 4, barTop + 7, 0xBFC8D8FF);
        }

        if (flashUntil > System.currentTimeMillis() && !flash.isEmpty()) {
            int w = this.font.width(flash);
            g.fill(x - 12, barTop + 26, x + previewW + 12, barTop + 42, 0xB0102030);
            g.drawString(this.font, flash, x + (previewW - w) / 2, barTop + 30, 0x9EFF9E);
        }

        String tip;
        if (isSmall()) {
            var style = sbe == null ? null : com.hzy.lupai.block.RegionalSignBlock.style(sbe.getBlockState());
            tip = style == null ? "先选正反面，输入 中文|English" : switch (style) {
                case JP -> "路名|罗马字|都道编号（可省略）";
                case HK -> "路名|英文|左门牌段|右门牌段";
                case US -> "英文街名，例如 Madison Ave";
                case SH -> "路名，方向按牌面自动确定";
            };
        } else {
            tip = selected == null ? "点牌面上的文字框选中槽位"
                    : "已选中：" + LABELS.get(selected) + "   （点空白处取消）";
        }
        boolean manual = sbe != null && sbe.isManualEdit();
        String status = "手动：不跟随路网";
        int statusWidth = manual ? font.width(status) + 8 : 0;
        g.drawString(font, font.plainSubstrByWidth(tip, previewW - statusWidth), x, y - 10, 0xBFD7FF);
        if (manual) g.drawString(font, status, x + previewW - font.width(status), y - 10, 0xFFC24B);

        // 底部操作条衬底
        int barY = y + previewH + 8;
        g.fillGradient(x - 12, barY - 6, x + previewW + 12, barY + 52, 0x22000000, 0xAA000000);

        super.render(g, mouseX, mouseY, partial);
    }

    /**
      * 把屏幕点按当前的倾斜矩阵逆变换回「未倾斜的 2D 坐标」。
      * 仿射矩阵是 x' = cos(ry)·dx、y' = sin(rx)sin(ry)·dx + cos(rx)·dy，直接解回来即可。
     */
    private double[] untransform(double mx, double my) {
        double ox = pvX() + previewW / 2.0;
        double oy = pvY() + previewH / 2.0;
        double xp = mx - ox, yp = my - oy;
        double rx = Math.toRadians(tiltX), ry = Math.toRadians(tiltY);
        double cosY = Math.cos(ry);
        if (Math.abs(cosY) < 1e-4) cosY = 1e-4;
        double cosX = Math.cos(rx);
        if (Math.abs(cosX) < 1e-4) cosX = 1e-4;
        // 倾斜矩阵是 x' = cos(ry)·dx + sin(rx)sin(ry)·dy、y' = cos(rx)·dy
        // 反解必须先解 dy 再解 dx（之前把 dx 先算了，倾斜时命中框最多偏 9px）
        double dy = yp / cosX;
        double dx = (xp - Math.sin(rx) * Math.sin(ry) * dy) / cosY;
        return new double[]{ox + dx, oy + dy};
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        double[] mapped = untransform(mx, my);
        double ux = mapped[0], uy = mapped[1];

        // 只有落在预览区里才去判槽位 —— 否则放大后槽位的屏幕矩形会伸到
        // 下面的按钮条上，点「应用 / 关闭」会被槽位先吃掉（实测就是这么误触的）。
        boolean inPreview = ux >= pvX() && ux < pvX() + previewW
                && uy >= pvY() && uy < pvY() + previewH;
        if (inPreview && !isSmall()) {
            double[] vp = viewport();
            for (Map.Entry<String, String> en : LABELS.entrySet()) {
                LargeSignPainter.Slot s = slotOf(en.getKey());
                if (s == null) continue;
                int[] r = screenRect(s, vp);
                // 外扩 3px 容错，免得差一点点就选不中
                if (ux >= r[0] - 3 && ux < r[0] + r[2] + 3
                        && uy >= r[1] - 3 && uy < r[1] + r[3] + 3) {
                    selected = en.getKey();
                    lastSelected = selected;
                    flyTo(s.L + s.W / 2.0, s.T + s.H / 2.0, ZOOM_MAX);
                    input.setValue(currentText(selected));
                    setFocused(input);
                    return true;
                }
            }
            // 点到没有槽位覆盖的空白：不能清掉选中 —— 之前就是这里把 selected 弄成 null，
            // 用户点完槽位再在牌面上点一下查看，接着点「应用」就什么都不会发生了。
            // 兜底选一个最近的槽位，点偏一点也有反应。
            String nearest = null;
            double best = Double.MAX_VALUE;
            for (Map.Entry<String, String> en : LABELS.entrySet()) {
                LargeSignPainter.Slot sl = slotOf(en.getKey());
                if (sl == null) continue;
                int[] r = screenRect(sl, vp);
                double dx = ux - (r[0] + r[2] / 2.0);
                double dy = uy - (r[1] + r[3] / 2.0);
                double d = dx * dx + dy * dy;
                if (d < best) {
                    best = d;
                    nearest = en.getKey();
                }
            }
            if (nearest != null) {
                selected = nearest;
                lastSelected = nearest;
                input.setValue(currentText(nearest));
                setFocused(input);
            } else {
                setFocused(null);
            }
            return true;
        }
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == 257 && input != null && input.isFocused()) {   // 回车 = 应用
            applyInput();
            return true;
        }
        if (keyCode == 256 && selected != null) {                     // ESC = 先退出聚焦
            release();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
