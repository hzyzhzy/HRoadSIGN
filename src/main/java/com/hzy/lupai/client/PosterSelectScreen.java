package com.hzy.lupai.client;

import com.hzy.lupai.Lupai;
import com.hzy.lupai.poster.PosterLibrary;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 海报牌选图：游戏内的文件浏览器（照着 imamap 的 {@code ImagePickerScreen} 做的）。
 * <p>
 * 和原来那个「只扫 config/lupai/posters/ 的缩略图网格」的区别：
 * <ul>
 *   <li>能<b>逐级浏览</b>任意目录 —— 双击目录进去、「上级」退回、路径框可以直接键入；</li>
 *   <li>选中的图如果不在 posters/ 里，会先<b>复制</b>进来再上传，所以选哪儿的图都行；</li>
 *   <li>缩略图<b>异步</b>读盘 + 缩放，不在渲染线程里 ImageIO，目录里几百张图也不会卡。</li>
 * </ul>
 * 选中之后走的仍是原有链路：复制 → {@link com.hzy.lupai.net.PosterNet.ClientSync#uploadAll}
 * 分块上传 → {@link com.hzy.lupai.net.PosterNet.SetPoster}。
 * 服务端在图片还没落盘时会把它排进待办（见 PosterNet.PENDING_SET），不会白牌。
 */
public class PosterSelectScreen extends Screen {

    private static final int COLS = 5;
    private static final int VISIBLE_ROWS = 4;
    private static final int CELL = 46;

    /** 认作图片的后缀 */
    private static final Set<String> IMAGE_EXT = Set.of("png", "jpg", "jpeg", "bmp", "gif", "webp");

    private final BlockPos pos;

    private Path currentDirectory;
    private final List<Entry> entries = new ArrayList<>();
    private int scrollRow;

    private EditBox pathBox;
    private String status = "";

    /** 一条列表项：目录或图片 */
    private record Entry(Path path, boolean directory) {
        String label() {
            return path.getFileName() == null ? path.toString() : path.getFileName().toString();
        }
    }

    // 缩略图缓存：Path → 纹理；PENDING 防止同一张图重复排队；FAILED 防止反复重试
    private static final Map<Path, ResourceLocation> THUMBS = new HashMap<>();
    private static final Set<Path> PENDING = ConcurrentHashMap.newKeySet();
    private static final Set<Path> FAILED = ConcurrentHashMap.newKeySet();
    private static int texSeq;

    /** 非 null 时只「选」不「设」：把文件名回调给调用方（灯杆路名牌的方向图走这条） */
    private final java.util.function.Consumer<String> onPick;
    /** 选完要返回的上一屏；null = 直接关掉回游戏 */
    private final net.minecraft.client.gui.screens.Screen parent;

    public PosterSelectScreen(BlockPos pos) {
        this(pos, null, null);
    }

    public PosterSelectScreen(BlockPos pos, net.minecraft.client.gui.screens.Screen parent,
                              java.util.function.Consumer<String> onPick) {
        super(Component.literal("选择图片"));
        this.pos = pos;
        this.parent = parent;
        this.onPick = onPick;
        this.currentDirectory = PosterLibrary.dir();
    }

    @Override
    public void onClose() {
        if (parent != null) {
            Minecraft.getInstance().setScreen(parent);
            return;
        }
        super.onClose();
    }

    // ------------------------------------------------------------------ 布局

    private int panelW() {
        return COLS * CELL + 12;
    }

    private int panelH() {
        return VISIBLE_ROWS * CELL + 96;
    }

    private int left() {
        return (this.width - panelW()) / 2;
    }

    private int top() {
        return (this.height - panelH()) / 2;
    }

    @Override
    protected void init() {
        int l = left();
        int t = top();

        this.pathBox = new EditBox(this.font, l + 6, t + 22, panelW() - 130, 18,
                Component.literal("路径"));
        this.pathBox.setMaxLength(512);
        this.pathBox.setValue(currentDirectory.toString());
        this.pathBox.setResponder(s -> {
        });
        this.addRenderableWidget(this.pathBox);

        this.addRenderableWidget(Button.builder(Component.literal("上级"), b -> goParent())
                .bounds(l + panelW() - 118, t + 22, 52, 18).build());
        this.addRenderableWidget(Button.builder(Component.literal("刷新"), b -> refresh())
                .bounds(l + panelW() - 62, t + 22, 52, 18).build());

        this.addRenderableWidget(Button.builder(Component.literal("取消"), b -> onClose())
                .bounds(l + panelW() / 2 - 40, t + panelH() - 26, 80, 20).build());

        refresh();
    }

    // ------------------------------------------------------------------ 目录

    private void goParent() {
        Path parent = currentDirectory.getParent();
        if (parent != null) {
            currentDirectory = parent;
            scrollRow = 0;
            refresh();
        }
    }

    /** 按当前 currentDirectory 重新列目录 */
    private void refresh() {
        entries.clear();
        Path path = currentDirectory;
        // 路径框里手输的路径可能不合法，回退到 posters/
        if (path == null || !Files.isDirectory(path)) {
            path = PosterLibrary.dir();
            currentDirectory = path;
            status = "路径无效，已回到 posters/";
        }
        try (var stream = Files.list(path)) {
            List<Path> all = stream.toList();
            // 目录在前、图片在后，各自按名字排
            all.stream()
                    .filter(Files::isDirectory)
                    .sorted(Comparator.comparing(p -> p.getFileName().toString().toLowerCase(Locale.ROOT)))
                    .forEach(p -> entries.add(new Entry(p, true)));
            all.stream()
                    .filter(Files::isRegularFile)
                    .filter(PosterSelectScreen::isImageFile)
                    .sorted(Comparator.comparing(p -> p.getFileName().toString().toLowerCase(Locale.ROOT)))
                    .forEach(p -> entries.add(new Entry(p, false)));
        } catch (Exception e) {
            status = "读不了这个目录：" + e.getMessage();
        }
        if (this.pathBox != null) this.pathBox.setValue(path.toString());
        int rows = Math.max(1, (entries.size() + COLS - 1) / COLS);
        scrollRow = Math.max(0, Math.min(scrollRow, Math.max(0, rows - VISIBLE_ROWS)));
        if (status.isBlank() || status.startsWith("路径无效")) {
            status = entries.isEmpty() ? "这个目录里没有子目录和图片" : "";
        }
    }

    private static boolean isImageFile(Path p) {
        String n = p.getFileName().toString();
        int dot = n.lastIndexOf('.');
        if (dot < 0 || dot == n.length() - 1) return false;
        return IMAGE_EXT.contains(n.substring(dot + 1).toLowerCase(Locale.ROOT));
    }

    // ------------------------------------------------------------------ 选中

    /**
     * 选中一张图：不在 posters/ 里就先复制进去，再上传、再设置。
     * <p>
     * 复制这一步必须做 —— 服务端只认自己 posters/ 目录里的文件名，
     * 浏览器能翻到任意路径，但最终落到牌子上的永远是「posters/ 里的某个文件名」。
     */
    private void pick(Path file) {
        String name = com.hzy.lupai.net.PosterNet.sanitize(file.getFileName().toString());
        if (name.isEmpty()) {
            status = "这个文件名不合法";
            return;
        }
        try {
            Path target = PosterLibrary.dir().resolve(name);
            if (!Files.isRegularFile(target)) {
                Files.copy(file, target);
                Lupai.LOG.info("[lupai] 已把 {} 复制进 posters/ 作为 {}", file, name);
            }
            // ⚠ 这里刻意不调 PosterLibrary.rescan()：
            //   它会为了拿宽高把 posters/ 里**每一张图**完整 ImageIO 解码一遍，
            //   图一多就是几十秒的卡顿（旧界面「文件多了就翻不动」就是这么来的，不是翻不到而是卡死）。
            //   选图链路只用到文件名：uploadAll 直接按路径读字节，SetPoster 由服务端去查索引，
            //   所以本地库稍后由 rescanIfChanged 自己追上来就行。
            com.hzy.lupai.net.PosterNet.ClientSync.uploadAll(List.of(name));
            if (onPick != null) {
                // 「只选不设」模式：把文件名交给调用方（灯杆路名牌的方向图）
                Lupai.LOG.info("[lupai] 选中图片 {} → 回调给 {}", name, this);
                onPick.accept(name);
                onClose();
                return;
            }
            com.hzy.lupai.net.PosterNet.CHANNEL.sendToServer(
                    new com.hzy.lupai.net.PosterNet.SetPoster(pos, name));
            Lupai.LOG.info("[lupai] 选中牌面 {} → 牌子 {}", name, pos);
            onClose();
        } catch (Exception e) {
            status = "选图失败：" + e.getMessage();
            Lupai.LOG.error("[lupai] 选图失败 {}", file, e);
        }
    }

    // ------------------------------------------------------------------ 交互

    /** 鼠标落在第几条上（含滚动） */
    private int indexAt(double mx, double my) {
        int l = left() + 6;
        int t = top() + 48;
        int gw = COLS * CELL;
        int gh = VISIBLE_ROWS * CELL;
        if (mx < l || my < t || mx >= l + gw || my >= t + gh) return -1;
        int col = (int) ((mx - l) / CELL);
        int row = (int) ((my - t) / CELL);
        int idx = (scrollRow + row) * COLS + col;
        return idx >= 0 && idx < entries.size() ? idx : -1;
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        int idx = indexAt(mx, my);
        if (idx >= 0) {
            Entry e = entries.get(idx);
            if (e.directory()) {
                currentDirectory = e.path();
                scrollRow = 0;
                refresh();
            } else {
                pick(e.path());
            }
            return true;
        }
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double delta) {
        int rows = Math.max(1, (entries.size() + COLS - 1) / COLS);
        int max = Math.max(0, rows - VISIBLE_ROWS);
        scrollRow = Math.max(0, Math.min(max, scrollRow - (int) Math.signum(delta)));
        return true;
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        // 路径框里按回车 = 跳到这个目录
        if (this.pathBox != null && this.pathBox.isFocused()
                && (key == 257 || key == 335)) {
            Path typed = Path.of(this.pathBox.getValue().trim());
            if (Files.isDirectory(typed)) {
                currentDirectory = typed;
                scrollRow = 0;
                refresh();
            } else {
                status = "没有这个目录";
            }
            return true;
        }
        return super.keyPressed(key, scan, mods);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ------------------------------------------------------------------ 绘制

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        renderBackground(g);
        super.render(g, mouseX, mouseY, partial);

        int l = left();
        int t = top();
        int pw = panelW();
        int ph = panelH();

        // 面板底
        g.fillGradient(l - 8, t - 8, l + pw + 8, t + ph + 8, 0x33000000, 0x66000000);
        g.fill(l - 6, t - 6, l + pw + 6, t + ph + 6, 0xE0101014);
        g.fill(l - 6, t - 6, l + pw + 6, t - 5, 0x66FFFFFF);

        g.drawString(this.font, "§f选择牌面图片", l + 6, t + 6, 0xFFFFFF);
        g.drawString(this.font, "§7双击目录进去 · 点图片直接用 · 路径框可键入后回车",
                l + 6, t + ph - 40, 0x909090);

        int gx = l + 6;
        int gy = t + 48;
        int from = scrollRow * COLS;
        for (int i = 0; i < COLS * VISIBLE_ROWS; i++) {
            int idx = from + i;
            int cx = gx + (i % COLS) * CELL;
            int cy = gy + (i / COLS) * CELL;
            if (idx >= entries.size()) {
                g.fill(cx, cy, cx + CELL - 4, cy + CELL - 4, 0x14FFFFFF);
                continue;
            }
            Entry e = entries.get(idx);
            boolean hover = mouseX >= cx && mouseX < cx + CELL - 4
                    && mouseY >= cy && mouseY < cy + CELL - 4;
            g.fill(cx, cy, cx + CELL - 4, cy + CELL - 4,
                    hover ? 0xFF3A5FA8 : (e.directory() ? 0xFF2A3444 : 0xFF2A2A2A));

            if (e.directory()) {
                g.drawString(this.font, "§e▣", cx + 5, cy + 6, 0xFFCC55);
                String nm = e.label();
                if (nm.length() > 6) nm = nm.substring(0, 6) + "…";
                g.drawString(this.font, "§f" + nm, cx + 3, cy + 26, 0xFFFFFF);
            } else {
                ResourceLocation tex = thumb(e.path());
                if (tex != null) {
                    g.blit(tex, cx + 4, cy + 4, 0, 0, 34, 34, 34, 34);
                } else {
                    g.drawString(this.font, "§8…", cx + 12, cy + 14, 0x808080);
                }
            }
        }

        // 悬停文件名 + 状态
        int hoverIdx = indexAt(mouseX, mouseY);
        if (hoverIdx >= 0) {
            Entry e = entries.get(hoverIdx);
            g.drawString(this.font, "§e" + e.label(), l + 6, t + ph - 52, 0xFFFF80);
        }
        if (!status.isBlank()) {
            g.drawString(this.font, "§c" + status, l + 6, t + ph - 16, 0xFF6666);
        }
    }

    // ------------------------------------------------------------------ 缩略图

    /** 取缩略图；第一次调用会排一次后台读取，返回 null 时先画占位 */
    private static ResourceLocation thumb(Path p) {
        if (FAILED.contains(p)) return null;
        ResourceLocation cached = THUMBS.get(p);
        if (cached != null) return cached;
        if (PENDING.add(p)) {
            CompletableFuture
                    .supplyAsync(() -> readScaled(p))
                    .thenAccept(img -> Minecraft.getInstance()
                            .execute(() -> install(p, img)));
        }
        return null;
    }

    /** 后台线程：读盘 + 缩到 34×34 */
    private static BufferedImage readScaled(Path p) {
        try {
            BufferedImage src = ImageIO.read(p.toFile());
            if (src == null) return null;
            int w = src.getWidth(), h = src.getHeight();
            if (w <= 0 || h <= 0) return null;
            BufferedImage out = new BufferedImage(34, 34, BufferedImage.TYPE_INT_ARGB);
            java.awt.Graphics2D g2 = out.createGraphics();
            g2.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION,
                    java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g2.drawImage(src, 0, 0, 34, 34, null);
            g2.dispose();
            return out;
        } catch (Exception e) {
            return null;
        }
    }

    /** 主线程：BufferedImage → NativeImage → 纹理 */
    private static void install(Path p, BufferedImage img) {
        PENDING.remove(p);
        if (img == null) {
            FAILED.add(p);
            return;
        }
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
            ResourceLocation loc = new ResourceLocation(Lupai.MOD_ID, "picker_thumb_" + (texSeq++));
            Minecraft.getInstance().getTextureManager().register(loc, new DynamicTexture(ni));
            THUMBS.put(p, loc);
        } catch (Exception e) {
            FAILED.add(p);
            Lupai.LOG.error("[lupai] 缩略图上传失败 {}", p, e);
        }
    }
}
