package com.hzy.lupai.client;

import com.hzy.lupai.block.CopperTextBlock;
import com.hzy.lupai.block.CopperTextBlockEntity;
import com.hzy.lupai.block.CopperTextConfig;
import com.hzy.lupai.net.CopperTextNet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** 铜字编辑器：世界相机直接对准铜字，距离随文字实际宽高等比变化。 */
public class CopperTextEditScreen extends Screen {
    private static final int[] COLORS = {0xB87333, 0xD4AF37, 0xA23A22, 0x8C6A3F, 0xCED2D6, 0x2F2A26, 0xC62F2F, 0x2D6CDF, 0x2B8A57};
    private static final String[] COLOR_NAMES = {"古铜", "黄铜", "红铜", "青铜", "白铜", "黑铜", "朱红", "群青", "铜绿"};
    private final BlockPos pos;
    private boolean first = true;
    private String text = "铜字", fontName = "", color = "古铜";
    private int colorValue = COLORS[0];
    private float thickness = 1f, size = 1.5f;
    private boolean glow;
    private boolean vertical;
    private float reflection = 1f, highlightWidth = 1f, brightness = 1f;
    private int dragSlider = -1;
    private static final String[] SLIDER_LABELS = {"镜面反射度", "高光宽度", "底色明暗"};
    private static final float[] SLIDER_MIN = {0f, .25f, .5f};
    private static final float[] SLIDER_MAX = {2f, 3f, 1.5f};
    private EditBox textBox;
    private EditBox fontSearch;
    private Button bFontDrop, bColorPrev, bColorNext, bThickMinus, bThickPlus, bSizeMinus, bSizePlus, bGlow, bVertical;
    private boolean fontMenuOpen;
    private boolean fontDragging;
    private int fontScroll;
    private final List<String> fonts = new ArrayList<>();
    private int panelX, panelY, panelW, panelH;

    public CopperTextEditScreen(BlockPos pos) {
        super(Component.literal("铜字编辑器"));
        this.pos = pos;
    }

    private CopperTextBlockEntity be() {
        var mc = Minecraft.getInstance();
        return mc.level != null && mc.level.getBlockEntity(pos) instanceof CopperTextBlockEntity b ? b : null;
    }

    private CopperTextConfig cfg() {
        return new CopperTextConfig(text, fontName, colorValue, thickness, size, glow, reflection, highlightWidth, brightness, vertical);
    }

    @Override
    protected void init() {
        CopperTextBlockEntity e = be();
        if (first && e != null) {
            first = false;
            CopperTextConfig c = e.config();
            text = c.text(); fontName = c.font(); colorValue = c.color(); thickness = c.thickness(); size = c.size(); glow = c.glow();
            reflection = c.reflection(); highlightWidth = c.highlightWidth(); brightness = c.brightness(); vertical = c.vertical();
        }
        fonts.clear();
        FontLibrary.warmUp();
        fonts.addAll(FontLibrary.families());
        if (fonts.isEmpty()) fonts.add(FontLibrary.BUILTIN);
        if (!fonts.contains(fontName)) fonts.add(fontName == null ? "" : fontName);

        panelW = Math.min(620, Math.max(460, this.width - 24));
        panelH = 196;
        panelX = (this.width - panelW) / 2;
        panelY = this.height - panelH - 8;
        int x = panelX + 12, y = panelY + 26;
        int right = panelX + panelW - 12;
        textBox = new EditBox(this.font, x + 44, y, 230, 18, Component.literal("铜字文字"));
        textBox.setMaxLength(CopperTextConfig.MAX_TEXT);
        textBox.setValue(text);
        textBox.setResponder(s -> { text = s; apply(); });
        addRenderableWidget(textBox);
        bFontDrop = addRenderableWidget(Button.builder(Component.literal(""), b -> toggleFontMenu())
                .bounds(x + 296, y, right - 296 - x, 18).build());
        fontSearch = new EditBox(this.font, panelX + 10, panelY - 170, panelW - 20, 18, Component.literal("搜索字体"));
        fontSearch.setMaxLength(48);
        fontSearch.setHint(Component.literal("搜索字体…"));
        fontSearch.setVisible(false);
        fontSearch.setResponder(s -> fontScroll = 0);
        addRenderableWidget(fontSearch);
        y += 28;
        bColorPrev = addRenderableWidget(Button.builder(Component.literal("‹"), b -> cycleColor(-1)).bounds(x + 52, y, 26, 18).build());
        bColorNext = addRenderableWidget(Button.builder(Component.literal("›"), b -> cycleColor(1)).bounds(x + 176, y, 26, 18).build());
        bThickMinus = addRenderableWidget(Button.builder(Component.literal("−0.5"), b -> stepThickness(-.5f)).bounds(x + 310, y, 42, 18).build());
        bThickPlus = addRenderableWidget(Button.builder(Component.literal("＋0.5"), b -> stepThickness(.5f)).bounds(x + 358, y, 42, 18).build());
        bVertical = addRenderableWidget(Button.builder(Component.literal(""), b -> { vertical = !vertical; apply(); })
                .bounds(x + 404, y, Math.max(1, right - (x + 404)), 18).build());
        y += 28;
        bSizeMinus = addRenderableWidget(Button.builder(Component.literal("−0.5格"), b -> stepSize(-.5f)).bounds(x + 92, y, 58, 18).build());
        bSizePlus = addRenderableWidget(Button.builder(Component.literal("＋0.5格"), b -> stepSize(.5f)).bounds(x + 156, y, 58, 18).build());
        bGlow = addRenderableWidget(Button.builder(Component.literal(""), b -> { glow = !glow; apply(); }).bounds(x + 250, y, 150, 20).build());
        addRenderableWidget(Button.builder(Component.literal("完成"), b -> onClose()).bounds(right - 86, y, 86, 20).build());
        refresh();
        updateCamera();
    }

    private void toggleFontMenu() {
        fontMenuOpen = !fontMenuOpen;
        fontScroll = 0;
        if (fontMenuOpen) {
            fontSearch.setValue("");
            fontSearch.setVisible(true);
            if (textBox != null) textBox.setFocused(false);
            // 只设 EditBox 自己的 focused 标志不够：Screen 的分发入口必须把它当成当前焦点，键盘/字符才会直达搜索框。
            this.setFocused(fontSearch);
            fontSearch.setFocused(true);
        } else {
            fontSearch.setVisible(false);
            releaseFontFocus();
        }
    }

    private void releaseFontFocus() {
        if (this.getFocused() == fontSearch) this.setFocused(null);
        fontSearch.setFocused(false);
    }

    private List<String> filteredFonts() {
        String q = fontMenuOpen && fontSearch != null ? fontSearch.getValue().trim().toLowerCase(Locale.ROOT) : "";
        if (q.isEmpty()) return fonts;
        List<String> out = new ArrayList<>();
        for (String f : fonts) if (f.toLowerCase(Locale.ROOT).contains(q)) out.add(f);
        return out;
    }

    private int fontTrackX() { return panelX + panelW - 12; }
    private int fontTrackY() { return panelY - 196 + 48; }
    private int fontTrackH() { return 126; }
    private int fontKnobH(int count) { return Math.max(18, Math.round(fontTrackH() * 8f / Math.max(8, count))); }
    private int fontKnobY(int count) {
        int max = Math.max(0, count - 8);
        if (max == 0) return fontTrackY();
        return fontTrackY() + Math.round((fontTrackH() - fontKnobH(count)) * (float) fontScroll / max);
    }
    private void fontScrollFromMouse(double my, int count) {
        int max = Math.max(0, count - 8);
        if (max == 0) { fontScroll = 0; return; }
        int kh = fontKnobH(count);
        float frac = (float) ((my - fontTrackY() - kh * .5) / Math.max(1, fontTrackH() - kh));
        fontScroll = Math.max(0, Math.min(max, Math.round(frac * max)));
    }

    private void cycleColor(int d) {
        int i = 0;
        for (int k = 0; k < COLORS.length; k++) if (COLORS[k] == colorValue) i = k;
        i = Math.floorMod(i + d, COLORS.length);
        colorValue = COLORS[i]; color = COLOR_NAMES[i];
        apply();
    }

    private void stepThickness(float d) { thickness = Math.max(0f, Math.min(8f, Math.round((thickness + d) * 4f) / 4f)); apply(); }
    private void stepSize(float d) { size = Math.max(.5f, Math.min(16f, Math.round((size + d) * 2f) / 2f)); apply(); }

    private void apply() {
        CopperTextBlockEntity e = be();
        if (e == null) return;
        CopperTextConfig c = cfg();
        e.apply(c);
        CopperTextNet.send(new CopperTextNet.Set(pos, c.text(), c.font(), c.color(), c.thickness(), c.size(), c.glow(),
                c.reflection(), c.highlightWidth(), c.brightness(), c.vertical()));
        CopperTextTextures.ensure(c);
        refresh();
        updateCamera();
    }

    private void refresh() {
        if (bGlow != null) bGlow.setMessage(Component.literal("夜间发光：" + (glow ? "开" : "关")));
        if (bVertical != null) bVertical.setMessage(Component.literal("文字方向：" + (vertical ? "竖排" : "横排")));
        if (bFontDrop != null) {
            String f = fontName == null || fontName.isEmpty() ? FontLibrary.BUILTIN : fontName;
            bFontDrop.setMessage(Component.literal("字体：" + this.font.plainSubstrByWidth(f, 130) + " ▾"));
        }
    }

    private void updateCamera() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        Direction facing = mc.level.getBlockState(pos).hasProperty(CopperTextBlock.FACING)
                ? mc.level.getBlockState(pos).getValue(CopperTextBlock.FACING) : Direction.NORTH;
        int rot = mc.level.getBlockState(pos).hasProperty(CopperTextBlock.ROT)
                ? mc.level.getBlockState(pos).getValue(CopperTextBlock.ROT) : 0;
        CopperTextTextures.Layout l = CopperTextTextures.layout(cfg());
        double w = l.widthBlocks(), h = l.heightBlocks();
        double aspect = Math.max(.25, (double) this.width / Math.max(1, this.height));
        double tanV = Math.tan(Math.toRadians(CameraRig.PREVIEW_FOV * .5));
        double tanH = tanV * aspect;
        // 底部面板占去下方区域：可用取景区是面板上方，文字在可用区垂直居中，距离仍随文字宽高自动变化。
        double usableFrac = Math.max(.35, Math.min(.92, (panelY - 4) / (double) Math.max(1, this.height)));
        double dist = Math.max(w / (2.0 * tanH), h / (2.0 * tanV * usableFrac)) * 1.35 + .55 + Math.max(0, thickness) * .018;
        double cx = pos.getX() + .5, cy = pos.getY() + .5, cz = pos.getZ() + .5;
        double ux = 0, uz = 0;
        if (facing.getAxis().isVertical()) {
            if ((rot & 3) == 0) uz = 1;
            else if ((rot & 3) == 1) ux = -1;
            else if ((rot & 3) == 2) uz = -1;
            else ux = 1;
        }
        double ex = cx + facing.getStepX() * dist + ux * .10;
        double ey = cy + facing.getStepY() * dist + (facing.getAxis().isVertical() ? 0 : .10);
        double ez = cz + facing.getStepZ() * dist + uz * .10;
        double dx = cx - ex, dz = cz - ez;
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float pitch = (float) Math.toDegrees(Math.atan2(ey - cy, Math.max(1e-4, Math.hypot(dx, dz))));
        // 让文字上移避开底部面板：沿屏幕下方向平移眼位（朝向不变），文字在画面中上移到可用区中心。
        double yawR = Math.toRadians(yaw), pitchR = Math.toRadians(pitch);
        double upX = -Math.sin(yawR) * Math.sin(pitchR);
        double upY = Math.cos(pitchR);
        double upZ = Math.cos(yawR) * Math.sin(pitchR);
        double shift = (1.0 - usableFrac) * dist * tanV;
        ex -= upX * shift; ey -= upY * shift; ez -= upZ * shift;
        CameraRig.retarget(new Vec3(ex, ey, ez), yaw, pitch, CameraRig.PREVIEW_FOV);
    }

    private int sliderX1() { return panelX + 12 + 132; }
    private int sliderX2() { return panelX + panelW - 12 - 56; }
    private int sliderY(int i) { return panelY + 26 + 28 * (3 + i) + 3; }
    private float sliderValue(int i) { return i == 0 ? reflection : i == 1 ? highlightWidth : brightness; }
    private void setSliderValue(int i, float v) {
        float q = Math.round(v / .05f) * .05f;
        v = Math.max(SLIDER_MIN[i], Math.min(SLIDER_MAX[i], q));
        if (i == 0) reflection = v; else if (i == 1) highlightWidth = v; else brightness = v;
        apply();
    }
    private void sliderFromMouse(int i, double mx) {
        int a = sliderX1(), b = sliderX2();
        float f = (float) Math.max(0, Math.min(1, (mx - a) / Math.max(1, b - a)));
        setSliderValue(i, SLIDER_MIN[i] + (SLIDER_MAX[i] - SLIDER_MIN[i]) * f);
    }
    private int sliderAt(double mx, double my) {
        if (mx < sliderX1() - 6 || mx > sliderX2() + 6) return -1;
        for (int i = 0; i < 3; i++) if (my >= sliderY(i) - 3 && my <= sliderY(i) + 21) return i;
        return -1;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        g.fill(panelX, panelY, panelX + panelW, panelY + panelH, 0xC8101216);
        g.drawString(this.font, "§6铜字方块编辑  §7文字 / 字体 / 颜色 / 粗细 / 字号 / 夜间发光 / 光照", panelX + 12, panelY + 8, 0xFFFFFF);
        int x = panelX + 12, y = panelY + 26;
        g.drawString(this.font, "文字", x, y + 5, 0xCCCCCC);
        y += 28;
        g.drawString(this.font, "颜色", x, y + 5, 0xCCCCCC);
        g.fill(x + 82, y + 3, x + 100, y + 15, 0xFF000000 | colorValue);
        g.drawString(this.font, "§f" + color, x + 104, y + 5, 0xFFFFFF);
        g.drawString(this.font, "§7粗细 §f" + String.format(Locale.ROOT, "%.1f", thickness), x + 232, y + 5, 0xFFFFFF);
        y += 28;
        g.drawString(this.font, "§7字号 §f" + String.format(Locale.ROOT, "%.1f", size) + " 格/字", x, y + 5, 0xFFFFFF);
        int popupY = panelY - 196;
        if (fontMenuOpen) {
            g.fill(panelX, popupY, panelX + panelW, panelY - 4, 0xF416191F);
            g.drawString(this.font, "§b选择字体  §7输入关键词搜索，滚轮翻阅，点击应用", panelX + 10, popupY + 7, 0xFFFFFF);
        }
        super.render(g, mouseX, mouseY, partial);
        if (!fontMenuOpen) {
            for (int i = 0; i < 3; i++) {
                int sy = sliderY(i), a = sliderX1(), b = sliderX2();
                float v = sliderValue(i);
                float f = (v - SLIDER_MIN[i]) / (SLIDER_MAX[i] - SLIDER_MIN[i]);
                g.drawString(this.font, SLIDER_LABELS[i], x, sy + 2, 0xCCCCCC);
                g.fill(a, sy + 5, b, sy + 13, 0xFF0A0C10);
                int kx = a + Math.round((b - a) * f);
                g.fill(a, sy + 8, kx, sy + 10, 0xFF4A78A8);
                g.fill(kx - 3, sy + 2, kx + 3, sy + 16, dragSlider == i ? 0xFFFFD080 : 0xFF7FB8FF);
                g.drawString(this.font, String.format(Locale.ROOT, "%.2f", v), b + 10, sy + 2, 0xFFFFFF);
            }
        }
        if (fontMenuOpen) {
            List<String> list = filteredFonts();
            int maxScroll = Math.max(0, list.size() - 8);
            fontScroll = Math.max(0, Math.min(fontScroll, maxScroll));
            int ry = popupY + 48;
            if (list.isEmpty()) g.drawString(this.font, "§7没有匹配的字体", panelX + 12, ry + 4, 0xFFFFFF);
            for (int i = 0; i < 8 && fontScroll + i < list.size(); i++) {
                String n = list.get(fontScroll + i);
                boolean hov = mouseX >= panelX + 6 && mouseX < panelX + panelW - 20 && mouseY >= ry && mouseY < ry + 16;
                boolean cur = n.equals(fontName) || (FontLibrary.isBuiltin(fontName) && FontLibrary.isBuiltin(n));
                if (hov || cur) g.fill(panelX + 6, ry, panelX + panelW - 20, ry + 16, hov ? 0xFF2C4058 : 0xFF22303E);
                g.drawString(this.font, (cur ? "§b● " : "§f  ") + this.font.plainSubstrByWidth(n, panelW - 46), panelX + 10, ry + 4, 0xFFFFFF);
                ry += 16;
            }
            int tx = fontTrackX(), ty = fontTrackY(), th = fontTrackH();
            g.fill(tx, ty, tx + 6, ty + th, 0xFF0A0C10);
            int kh = fontKnobH(list.size()), ky = fontKnobY(list.size());
            g.fill(tx, ky, tx + 6, ky + kh, fontDragging ? 0xFF7FB8FF : 0xFF4A78A8);
        }
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (fontMenuOpen) {
            if (fontSearch.isMouseOver(mx, my)) return super.mouseClicked(mx, my, button);
            List<String> list0 = filteredFonts();
            if (mx >= fontTrackX() - 3 && mx < fontTrackX() + 9
                    && my >= fontTrackY() && my <= fontTrackY() + fontTrackH()) {
                fontDragging = true;
                fontScrollFromMouse(my, list0.size());
                return true;
            }
            int popupY = panelY - 196, ry = popupY + 48;
            List<String> list = list0;
            for (int i = 0; i < 8 && fontScroll + i < list.size(); i++) {
                if (mx >= panelX + 6 && mx < panelX + panelW - 20 && my >= ry && my < ry + 16) {
                    fontName = list.get(fontScroll + i);
                    cycleFontApply();
                    return true;
                }
                ry += 16;
            }
            if (mx < panelX || mx > panelX + panelW || my < popupY || my > panelY) {
                fontMenuOpen = false;
                fontSearch.setVisible(false);
                releaseFontFocus();
                return true;
            }
            return true;
        }
        int sl = sliderAt(mx, my);
        if (sl >= 0) {
            dragSlider = sl;
            sliderFromMouse(sl, mx);
            return true;
        }
        return super.mouseClicked(mx, my, button);
    }

    private void cycleFontApply() {
        fontMenuOpen = false;
        fontSearch.setVisible(false);
        releaseFontFocus();
        apply();
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double delta) {
        if (fontMenuOpen) {
            int max = Math.max(0, filteredFonts().size() - 8);
            fontScroll = Math.max(0, Math.min(max, fontScroll + (delta < 0 ? 1 : -1) * Math.max(1, (int) Math.abs(delta))));
            return true;
        }
        return super.mouseScrolled(mx, my, delta);
    }

    @Override
    public boolean mouseDragged(double mx, double my, int button, double dragX, double dragY) {
        if (dragSlider >= 0) {
            sliderFromMouse(dragSlider, mx);
            return true;
        }
        if (fontMenuOpen && fontDragging) {
            fontScrollFromMouse(my, filteredFonts().size());
            return true;
        }
        return super.mouseDragged(mx, my, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        if (dragSlider >= 0) {
            dragSlider = -1;
            return true;
        }
        if (fontDragging) {
            fontDragging = false;
            return true;
        }
        return super.mouseReleased(mx, my, button);
    }

    @Override public boolean isPauseScreen() { return false; }

    @Override
    public void onClose() {
        CameraRig.leave();
        super.onClose();
    }
}
