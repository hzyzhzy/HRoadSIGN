package com.hzy.lupai.client;

import com.hzy.lupai.Lupai;
import com.hzy.lupai.poster.PosterLibrary;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 海报牌选图界面：缩略图网格 + 分页。
 * <p>
 * 参考 image_map_builder 的文件浏览器，但去掉了它的 {@code .limit(80)} ——
 * 那个上限正是「文件夹里图一多，后面的就不显示」的原因。这里库是全量的，
 * 界面才按页翻（每页 {@link PosterLibrary#PAGE_SIZE} 张）。
 */
public class PosterSelectScreen extends Screen {

    private static final int COLS = 8;
    private static final int ROWS = 6;
    private static final int CELL = 26;
    private static final int PER_PAGE = COLS * ROWS;

    private final BlockPos pos;
    private int page;

    /** 文件名 → 已上传的缩略图纹理 */
    private static final Map<String, ResourceLocation> THUMBS = new HashMap<>();
    private static int texSeq;

    public PosterSelectScreen(BlockPos pos) {
        super(Component.literal("选择牌面图片"));
        this.pos = pos;
    }

    private int gridW() {
        return COLS * CELL;
    }

    private int gridH() {
        return ROWS * CELL;
    }

    private int left() {
        return (this.width - gridW()) / 2;
    }

    private int top() {
        return (this.height - gridH()) / 2 - 10;
    }

    @Override
    protected void init() {
        int l = left();
        int t = top() + gridH() + 8;
        int totalPages = Math.max(1, (PosterLibrary.size() + PER_PAGE - 1) / PER_PAGE);
        if (page >= totalPages) page = totalPages - 1;
        if (page < 0) page = 0;

        addRenderableWidget(Button.builder(Component.literal("<"), b -> {
            if (page > 0) page--;
            rebuildWidgets();
        }).bounds(l, t, 40, 20).build());

        addRenderableWidget(Button.builder(Component.literal(">"), b -> {
            if (page + 1 < totalPages) page++;
            rebuildWidgets();
        }).bounds(l + gridW() - 40, t, 40, 20).build());

        addRenderableWidget(Button.builder(Component.literal("关闭"),
                        b -> onClose())
                .bounds(l + gridW() / 2 - 40, t, 80, 20).build());
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        renderBackground(g);
        super.render(g, mouseX, mouseY, partial);

        int l = left(), t = top();
        // 面板：外发光 + 渐变底 + 细边
        g.fillGradient(l - 10, t - 28, l + gridW() + 10, t + gridH() + 42, 0x33FFFFFF, 0x0AFFFFFF);
        g.fillGradient(l - 6, t - 24, l + gridW() + 6, t + gridH() + 38, 0xE0101014, 0xE01A1D22);
        g.fill(l - 6, t - 24, l + gridW() + 6, t - 23, 0x66FFFFFF);
        g.fill(l - 6, t + gridH() + 37, l + gridW() + 6, t + gridH() + 38, 0x33FFFFFF);

        List<PosterLibrary.Entry> all = PosterLibrary.all();
        int totalPages = Math.max(1, (all.size() + PER_PAGE - 1) / PER_PAGE);
        g.drawString(this.font, "图片 " + all.size() + " 张　第 " + (page + 1) + "/" + totalPages + " 页",
                l, t - 18, 0xFFFFFF);

        if (all.isEmpty()) {
            g.drawString(this.font, "config/lupai/posters/ 里还没有图片",
                    l + 8, t + gridH() / 2, 0xFFAA00);
            return;
        }

        int from = page * PER_PAGE;
        for (int i = 0; i < PER_PAGE && from + i < all.size(); i++) {
            PosterLibrary.Entry e = all.get(from + i);
            int cx = l + (i % COLS) * CELL;
            int cy = t + (i / COLS) * CELL;

            boolean hover = mouseX >= cx && mouseX < cx + CELL - 2
                    && mouseY >= cy && mouseY < cy + CELL - 2;
            g.fill(cx, cy, cx + CELL - 2, cy + CELL - 2, hover ? 0xFF4C8CFF : 0xFF2A2A2A);

            ResourceLocation tex = thumb(e);
            if (tex != null) {
                g.blit(tex, cx + 3, cy + 3, 0, 0, 18, 18, 18, 18);
            }
        }

        // 悬停显示文件名
        int idx = cellIndex(mouseX, mouseY);
        if (idx >= 0 && from + idx < all.size()) {
            PosterLibrary.Entry e = all.get(from + idx);
            g.drawString(this.font, e.displayName() + "  (" + e.width + "×" + e.height + ")",
                    l, t + gridH() + 4, 0xFFFF80);
        }
    }

    private int cellIndex(int mx, int my) {
        int l = left(), t = top();
        if (mx < l || my < t || mx >= l + gridW() || my >= t + gridH()) return -1;
        int col = (mx - l) / CELL;
        int row = (my - t) / CELL;
        return row * COLS + col;
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        int idx = cellIndex((int) mx, (int) my);
        if (idx >= 0) {
            List<PosterLibrary.Entry> all = PosterLibrary.all();
            int real = page * PER_PAGE + idx;
            if (real < all.size()) {
                PosterLibrary.Entry e = all.get(real);
                com.hzy.lupai.net.PosterNet.CHANNEL.sendToServer(
                        new com.hzy.lupai.net.PosterNet.SetPoster(pos, e.fileName));
                onClose();
                return true;
            }
        }
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ------------------------------------------------------------ 缩略图

    private static ResourceLocation thumb(PosterLibrary.Entry e) {
        ResourceLocation cached = THUMBS.get(e.fileName);
        if (cached != null) return cached;
        BufferedImage img = PosterLibrary.thumbnail(e);
        if (img == null) return null;
        try {
            int w = img.getWidth(), h = img.getHeight();
            com.mojang.blaze3d.platform.NativeImage ni =
                    new com.mojang.blaze3d.platform.NativeImage(
                            com.mojang.blaze3d.platform.NativeImage.Format.RGBA, w, h, false);
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    int argb = img.getRGB(x, y);
                    int a = (argb >>> 24) & 0xFF;
                    int r = (argb >> 16) & 0xFF, gg = (argb >> 8) & 0xFF, b = argb & 0xFF;
                    ni.setPixelRGBA(x, y, (a << 24) | (b << 16) | (gg << 8) | r);
                }
            }
            ResourceLocation loc = new ResourceLocation(Lupai.MOD_ID, "poster_thumb_" + (texSeq++));
            Minecraft.getInstance().getTextureManager().register(loc, new DynamicTexture(ni));
            THUMBS.put(e.fileName, loc);
            return loc;
        } catch (Exception ex) {
            Lupai.LOG.error("缩略图上传失败 {}", e.fileName, ex);
            return null;
        }
    }
}
