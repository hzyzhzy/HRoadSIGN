package com.hzy.lupai.client;

import com.hzy.lupai.Lupai;
import com.hzy.lupai.block.CityLampBlockEntity;
import com.hzy.lupai.block.CityLampSpec;
import com.hzy.lupai.net.PosterNet;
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
  * 海报牌选图：游戏内的文件浏览器（照着 imamap 的 ImagePickerScreen 做的）。
  * <p>
  * 和原来那个「只扫 config/lupai/posters/ 的缩略图网格」的区别：
  * <ul>
  * <li>能逐级浏览任意目录 —— 双击目录进去、「上级」退回、路径框可以直接键入；</li>
  * <li>选中的图如果不在 posters/ 里，会先复制进来再上传，所以选哪儿的图都行；</li>
  * <li>缩略图异步读盘 + 缩放，不在渲染线程里 ImageIO，目录里几百张图也不会卡。</li>
  * </ul>
  * 选中之后走的仍是原有链路：复制 → {@link com.hzy.lupai.net.PosterNet.ClientSync#uploadAll}
  * 分块上传 → {@link com.hzy.lupai.net.PosterNet.SetPoster}。
  * 服务端在图片还没落盘时会把它排进待办（见 PosterNet.PENDING_SET），不会白牌。
 */
public class PosterSelectScreen extends Screen {

    private static final int COLS = 5;
    /** 行数 / 格子大小：由 init() 按屏幕大小重算（界面占屏比例可调） */
    private int VISIBLE_ROWS = 4;
    private int CELL = 46;
    /** 缩略图像素：原来 34 太糊看不清，提到 160（显示时再缩到格子尺寸） */
    private static final int THUMB_PX = 160;

    /** 认作图片的后缀 */
    private static final Set<String> IMAGE_EXT = Set.of("png", "jpg", "jpeg", "bmp", "gif", "webp");

    private final BlockPos pos;
    private float lampAspect;
    private String lampPoster;
    private boolean lampHidden;

    public static void openLamp(BlockPos pos) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || !(mc.level.getBlockEntity(pos) instanceof CityLampBlockEntity lamp)
                || !CityLampSpec.isAd(lamp.lampId())) return;
        PosterSelectScreen screen = new PosterSelectScreen(pos, null,
                name -> PosterNet.CHANNEL.sendToServer(new PosterNet.SetPoster(pos, name)));
        screen.lampAspect = CityLampSpec.panel(lamp.lampId()).aspect() > .65f ? .75f : 9f / 16;
        screen.lampPoster = lamp.getPosterName();
        screen.lampHidden = lamp.isAdHidden();
        mc.setScreen(screen);
    }

    private Path currentDirectory;
    private final List<Entry> entries = new ArrayList<>();
    private int scrollRow;

    private EditBox pathBox;
    private EditBox urlBox;
    private Button urlBtn;
    private String status = "";

    /** 选的是哪一块牌面：0=左侧，1=右侧（海报牌双面） */
    private int side = 0;
    private Button sideButton;
    /** 当前这一侧牌面的比例编码：0=6:4（默认） 1=5:4 2=4:3，左右各自独立 */
    private int ratio = 0;
    private Button ratioButton;

    /** 出口编号小牌（每侧独立）：编号文字（空 = 不显示）+ 位置 0=右上 1=左上 */
    private String exitCode = "";
    private int exitCorner = 0;
    private EditBox exitBox;
    private Button exitCornerButton;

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

    /** 带初始 side 的构造：从编辑器返回时保持原来编辑的那一面（0 左 / 1 右），避免两面互相串改 */
    public PosterSelectScreen(BlockPos pos, net.minecraft.client.gui.screens.Screen parent,
                              java.util.function.Consumer<String> onPick, int side) {
        this(pos, parent, onPick);
        this.side = side == 1 ? 1 : 0;
    }

    public PosterSelectScreen(BlockPos pos) {
        this(pos, null, null);
    }

    public PosterSelectScreen(BlockPos pos, net.minecraft.client.gui.screens.Screen parent,
                              java.util.function.Consumer<String> onPick) {
        super(Component.literal("选择图片"));
        this.pos = pos;
        this.parent = parent;
        this.onPick = onPick;
        this.currentDirectory = loadLastDir();
    }

    /** 上次选图时所在的目录（存在 config/lupai/ 下），下次打开直接回到那里 */
    private static Path lastDirFile() {
        return PosterLibrary.dir().getParent().resolve("poster_picker_last_dir.txt");
    }

    private static Path loadLastDir() {
        try {
            Path f = lastDirFile();
            if (Files.isRegularFile(f)) {
                String s = Files.readString(f, java.nio.charset.StandardCharsets.UTF_8).trim();
                if (!s.isEmpty()) {
                    Path p = Path.of(s);
                    if (Files.isDirectory(p)) return p;
                }
            }
        } catch (Throwable ignored) {
        }
        return PosterLibrary.dir();
    }

    private static void saveLastDir(Path dir) {
        try {
            if (dir == null) return;
            Files.writeString(lastDirFile(), dir.toString(), java.nio.charset.StandardCharsets.UTF_8);
        } catch (Throwable ignored) {
        }
    }

    @Override
    public void onClose() {
        if (parent != null) {
            Minecraft.getInstance().setScreen(parent);
            return;
        }
        super.onClose();
    }

    // 布局

    private int panelW() {
        return COLS * CELL + 12;
    }

    private int panelH() {
        return VISIBLE_ROWS * CELL + 142;
    }

    private int left() {
        return (this.width - panelW()) / 2;
    }

    private int top() {
        return (this.height - panelH()) / 2;
    }

    @Override
    protected void init() {
        // 界面占屏幕比例：宽约 86%、高约 88%（带上下限，随窗口自适应）。
        // 原来固定 5×4×46 = 242×280 像素，在大窗上只占中间很小一块。
        int targetW = Math.max(280, Math.min(Math.round(this.width * 0.86f), 1200));
        int targetH = Math.max(240, Math.min(Math.round(this.height * 0.88f), 900));
        this.CELL = Math.max(46, (targetW - 12) / COLS);
        if (lampAspect > 0) this.CELL = Math.min(this.CELL, Math.max(42, (targetH - 142) / 2));
        this.VISIBLE_ROWS = Math.max(2, (targetH - 142) / this.CELL);
        int l = left();
        int t = top();

        int rowAvail = Math.max(120, panelW() - 130);
        int pW = Math.max(70, (int) (rowAvail * 0.40));
        if (lampAspect > 0) pW = rowAvail;
        int uW = Math.max(80, rowAvail - pW - 6 - 4 - 86);
        this.pathBox = new EditBox(this.font, l + 6, t + 22, pW, 18,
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

        // 打开界面时读取当前这一侧已有的比例，保证按钮显示与方块实体一致（旧存档没有该字段 → 0）
        this.ratio = readBeRatio(this.side);

        // 底部要排三个按钮（取消 / 牌面 / 比例），整体居中，避免最小面板宽度下比例按钮溢出面板
        this.addRenderableWidget(Button.builder(Component.literal("取消"), b -> onClose())
                .bounds(lampAspect > 0 ? l + 6 : l + panelW() / 2 - 136, t + panelH() - 26, lampAspect > 0 ? 54 : 80, 20).build());

        // 海报牌双面：两张图分别选。点这个按钮在「左牌面 / 右牌面」之间切换
        this.sideButton = Button.builder(sideLabel(), b -> {
            this.side = this.side == 0 ? 1 : 0;
            this.sideButton.setMessage(sideLabel());
            // 左右牌面的比例各自独立：切侧后把该侧已存的比例读回来，比例按钮文字跟着刷新
            this.ratio = readBeRatio(this.side);
            if (this.ratioButton != null) this.ratioButton.setMessage(ratioLabel());
            // 出口编号小牌也每侧独立：切侧后重读该侧的编号/位置
            this.exitCode = readBeExitCode(this.side);
            this.exitCorner = readBeExitCorner(this.side);
            if (this.exitCornerButton != null) this.exitCornerButton.setMessage(exitCornerLabel());
            if (this.exitBox != null) this.exitBox.setValue(this.exitCode);
        }).bounds(l + panelW() / 2 - 52, t + panelH() - 26, 100, 20).build();
        this.addRenderableWidget(this.sideButton);

        // 比例按钮：点击在 0→1→2→0 之间循环，并把新比例发给服务端写进对应 side 的 BE
        this.ratioButton = Button.builder(ratioLabel(), b -> {
            this.ratio = (this.ratio + 1) % 3;
            this.ratioButton.setMessage(ratioLabel());
            com.hzy.lupai.net.PosterNet.CHANNEL.sendToServer(
                    new com.hzy.lupai.net.PosterNet.SetPosterRatio(pos, side, ratio));
        }).bounds(l + panelW() / 2 + 52, t + panelH() - 26, 84, 20).build();
        this.addRenderableWidget(this.ratioButton);

        // 出口编号小牌：编号输入框 + 位置（右上/左上）按钮，编号空 = 不显示小牌
        this.exitCode = readBeExitCode(this.side);
        this.exitCorner = readBeExitCorner(this.side);
        this.exitBox = new EditBox(this.font, l + 6, t + panelH() - 60, 130, 18,
                Component.literal("出口编号"));
        this.exitBox.setMaxLength(8);
        this.exitBox.setValue(this.exitCode);
        this.exitBox.setResponder(s -> {
            if (!s.equals(this.exitCode)) {
                this.exitCode = s;
                sendExitToServer();
            }
        });
        this.addRenderableWidget(this.exitBox);
        this.exitCornerButton = Button.builder(exitCornerLabel(), b -> {
            this.exitCorner = this.exitCorner == 0 ? 1 : 0;
            this.exitCornerButton.setMessage(exitCornerLabel());
            sendExitToServer();
        }).bounds(l + 140, t + panelH() - 62, 90, 20).build();
        this.addRenderableWidget(this.exitCornerButton);

        if (onPick != null) {
            // 「只选不设」模式（灯杆方向图 / 龙门架每槽图片）：只保留选图功能，
            // 隐藏牌面/比例/出口编号这些属于路牌 SignBlockEntity 的控件，避免误改到别的方块。
            this.sideButton.visible = false;
            this.ratioButton.visible = false;
            this.exitBox.setVisible(false);
            this.exitCornerButton.visible = false;
        }

        if (lampAspect > 0) {
            addRenderableWidget(Button.builder(Component.literal(lampHidden ? "显示广告牌" : "隐藏广告牌"), b -> {
                if (minecraft.level != null) PosterNet.CHANNEL.sendToServer(new PosterNet.LampVisibility(
                        pos, minecraft.level.dimension().location(), !lampHidden));
                onClose();
            }).bounds(l + panelW() - 90, t, 80, 18).build());
            addRenderableWidget(Button.builder(Component.literal("恢复默认"), b -> {
                onPick.accept("");
                onClose();
            }).bounds(l + panelW() / 2 - 34, t + panelH() - 26, 68, 20).build());
            addRenderableWidget(Button.builder(Component.literal("图文编辑"), b -> minecraft.setScreen(
                    GantrySignEditorScreen.forLamp(pos, lampAspect, lampPoster, onPick)))
                    .bounds(l + panelW() - 74, t + panelH() - 26, 68, 20).build());
            refresh();
            return;
        }

        // 网络直链图片：输入 URL → 后台下载 → 存进本地海报库 → 走正常选图回调
        // 直链输入框：直接放在路径框同一行右侧（不再压在缩略图/出口编号上）
        int ux = l + 6 + pW + 6;
        this.urlBox = new EditBox(this.font, ux, t + 22, uW, 18,
                Component.literal("网络图片直链 URL（http/https）"));
        this.urlBox.setMaxLength(2048);
        this.urlBox.setHint(Component.literal("图片直链 https://..."));
        this.addRenderableWidget(this.urlBox);
        this.urlBtn = Button.builder(Component.literal("应用在线图片"), b -> downloadUrl())
                .bounds(ux + uW + 4, t + 22, 86, 18).build();
        this.addRenderableWidget(this.urlBtn);
        if (onPick == null) {
            // 自定义路牌 / 双面自定义路牌：选图界面里直接进入类 PPT 牌面编辑器
            this.addRenderableWidget(Button.builder(Component.literal("牌面编辑"), b -> openSignEditor())
                    .bounds(l + panelW() / 2 - 226, t + panelH() - 26, 84, 20).build());
        }

        refresh();
    }

    /** 打开类 PPT 牌面编辑器（自定义路牌 / 双面自定义路牌）；保存后把生成的牌面图套到该侧 */
    private void openSignEditor() {
        Minecraft mc = Minecraft.getInstance();
        String name = "";
        int rc = this.ratio;
        if (mc.level != null && mc.level.getBlockEntity(pos) instanceof com.hzy.lupai.block.SignBlockEntity sbe) {
            name = this.side == 1 ? (sbe.getPosterName2() == null ? "" : sbe.getPosterName2()) : (sbe.getPosterName() == null ? "" : sbe.getPosterName());
            rc = sbe.getPosterRatio(this.side);
        }
        float aspect = rc == 0 ? 1.5f : (float) com.hzy.lupai.block.SignBlockEntity.ratioWH(rc);
        final int sendSide = this.side, sendRatio = rc;
        Minecraft.getInstance().setScreen(new GantrySignEditorScreen(pos, aspect, name, nm -> {
            com.hzy.lupai.net.PosterNet.CHANNEL.sendToServer(
                    new com.hzy.lupai.net.PosterNet.SetPoster(pos, nm, sendSide, sendRatio));
        }, true, this.side));
    }

    /** 网络直链图片：直接把 URL 作为图片名交给调用方（龙门架槽位），渲染端按 URL 在线加载并缓存，不再下载到本地。 */
    private void downloadUrl() {
        String u = this.urlBox == null || this.urlBox.getValue() == null ? "" : this.urlBox.getValue().trim();
        if (!u.startsWith("http://") && !u.startsWith("https://")) {
            status = "直链必须以 http:// 或 https:// 开头";
            return;
        }
        if (onPick == null) {
            try {
                com.hzy.lupai.net.PosterNet.CHANNEL.sendToServer(new com.hzy.lupai.net.PosterNet.SetPoster(pos, u, side, ratio));
                status = "已应用在线图片（直链）";
            } catch (Throwable t) {
                status = "应用失败：" + t.getMessage();
            }
            return;
        }
        try {
            onPick.accept(u);
            onClose();
        } catch (Throwable t) {
            status = "直链应用失败：" + t.getMessage();
        }
    }


    private Component sideLabel() {
        return Component.literal(side == 0 ? "牌面：左侧" : "牌面：右侧");
    }

    /** 比例按钮文字：编码 → 可读比例 */
    private Component ratioLabel() {
        String s = switch (ratio) {
            case 1 -> "5:4";
            case 2 -> "4:3";
            default -> "6:4";
        };
        return Component.literal("比例：" + s);
    }

    /** 从方块实体读某一侧已有的比例；盒子不存在（如「只选不设」的方向图模式）就按默认 6:4 */
    private int readBeRatio(int side) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != null
                && mc.level.getBlockEntity(pos) instanceof com.hzy.lupai.block.SignBlockEntity sbe) {
            return sbe.getPosterRatio(side);
        }
        return 0;
    }

    private Component exitCornerLabel() {
        return Component.literal(exitCorner == 1 ? "位置：左上" : "位置：右上");
    }

    private String readBeExitCode(int side) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != null
                && mc.level.getBlockEntity(pos) instanceof com.hzy.lupai.block.SignBlockEntity sbe) {
            return sbe.getExitCode(side);
        }
        return "";
    }

    private int readBeExitCorner(int side) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != null
                && mc.level.getBlockEntity(pos) instanceof com.hzy.lupai.block.SignBlockEntity sbe) {
            return sbe.getExitCorner(side);
        }
        return 0;
    }

    /** 把出口编号/位置发给服务端（编号空 = 关闭该侧小牌） */
    private void sendExitToServer() {
        if (onPick != null) return;
        com.hzy.lupai.net.PosterNet.CHANNEL.sendToServer(
                new com.hzy.lupai.net.PosterNet.SetExit(pos, side,
                        exitCode == null ? "" : exitCode.trim(), exitCorner));
    }

    // 目录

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
                    .filter(p -> lampAspect == 0 || !PosterNet.sanitize(p.getFileName().toString()).isEmpty())
                    .sorted(Comparator.comparing(p -> p.getFileName().toString().toLowerCase(Locale.ROOT)))
                    .forEach(p -> entries.add(new Entry(p, false)));
        } catch (Exception e) {
            status = "读不了这个目录：" + e.getMessage();
        }
        if (this.pathBox != null) this.pathBox.setValue(path.toString());
        saveLastDir(path);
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

    // 选中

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
            if (lampAspect > 0) {
                if (Files.size(file) > PosterNet.MAX_FILE_BYTES || Files.size(file) == 0) {
                    status = "请选择非空且不超过 16 MiB 的图片";
                    return;
                }
                if (Files.isRegularFile(target) && !Files.isSameFile(file, target) && Files.mismatch(file, target) != -1) {
                    name = "lamp_" + java.util.UUID.randomUUID() + name.substring(name.lastIndexOf('.'));
                    target = PosterLibrary.dir().resolve(name);
                }
            }
            if (!Files.isRegularFile(target)) {
                Files.copy(file, target);
                Lupai.LOG.info("[lupai] 已把 {} 复制进 posters/ 作为 {}", file, name);
            }
            // 这里刻意不调 PosterLibrary.rescan()：
            // 它会为了拿宽高把 posters/ 里每一张图完整 ImageIO 解码一遍，
            // 图一多就是几十秒的卡顿（旧界面「文件多了就翻不动」就是这么来的，不是翻不到而是卡死）。
            // 选图链路只用到文件名：uploadAll 直接按路径读字节，SetPoster 由服务端去查索引，
            // 所以本地库稍后由 rescanIfChanged 自己追上来就行。
            com.hzy.lupai.net.PosterNet.ClientSync.uploadAll(List.of(name));
            if (onPick != null) {
                // 「只选不设」模式：把文件名交给调用方（灯杆路名牌的方向图）
                Lupai.LOG.info("[lupai] 选中图片 {} → 回调给 {}", name, this);
                onPick.accept(name);
                onClose();
                return;
            }
            com.hzy.lupai.net.PosterNet.CHANNEL.sendToServer(
                    new com.hzy.lupai.net.PosterNet.SetPoster(pos, name, side, ratio));
            Lupai.LOG.info("[lupai] 选中牌面 {} → 牌子 {}", name, pos);
            onClose();
        } catch (Exception e) {
            status = "选图失败：" + e.getMessage();
            Lupai.LOG.error("[lupai] 选图失败 {}", file, e);
        }
    }

    // 交互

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
            Path typed;
            try { typed = Path.of(this.pathBox.getValue().trim()); }
            catch (java.nio.file.InvalidPathException e) { status = "路径无效，请检查目录名"; return true; }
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

    // 绘制

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        renderBackground(g);
        if (lampAspect == 0) super.render(g, mouseX, mouseY, partial);

        int l = left();
        int t = top();
        int pw = panelW();
        int ph = panelH();

        // 面板底
        g.fillGradient(l - 8, t - 8, l + pw + 8, t + ph + 8, 0x33000000, 0x66000000);
        g.fill(l - 6, t - 6, l + pw + 6, t + ph + 6, 0xE0101014);
        g.fill(l - 6, t - 6, l + pw + 6, t - 5, 0x66FFFFFF);

        if (lampAspect > 0) super.render(g, mouseX, mouseY, partial);
        g.drawString(this.font, lampAspect > 0 ? "路灯广告   " + (lampAspect == .75f ? "3:4" : "9:16") + "  竖屏" : "§f选择牌面图片", l + 6, t + 6, 0xFFFFFF);
        g.drawString(this.font, lampHidden ? "广告牌已隐藏，换图不改变显示状态" : lampAspect > 0 ? "点击图片应用 · 居中裁切 · PNG / JPG" : "§7双击目录进去 · 点图片直接用 · 路径框可键入后回车",
                l + 6, t + ph - 92, 0x909090);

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
                // 文件夹图标：用矩形拼一个黄色文件夹（别用字符 ▣ —— 默认字体没这个字形，
                // 显示出来就是一个点/小方块，看不出是文件夹）
                int fw = Math.min(30, Math.max(18, CELL / 3));
                int fh = Math.max(14, fw * 3 / 4);
                int ix = cx + (CELL - 4 - fw) / 2;
                int iy = cy + 8 + fw / 8;
                // 左上方凸起的标签
                g.fill(ix, iy - fw / 6, ix + fw * 2 / 5, iy, 0xFFD9A520);
                // 主体
                g.fill(ix, iy, ix + fw, iy + fh, 0xFFE8B93A);
                // 顶部高光 + 底部暗边，看着有厚度
                g.fill(ix, iy, ix + fw, iy + 1, 0xFFFFE08A);
                g.fill(ix, iy + fh - 1, ix + fw, iy + fh, 0xFFB78A1E);

                // 名字按格子宽度自动换行（最多 3 行）：原来硬截 6 个字，长名字全被截成
                // 「高速公路指示…」看不全
                java.util.List<net.minecraft.util.FormattedCharSequence> lines =
                        this.font.split(Component.literal(e.label()), CELL - 8);
                int ty = iy + fh + 5;
                for (int li = 0; li < lines.size() && li < 3 && (lampAspect == 0 || ty + 9 <= cy + CELL - 4); li++) {
                    g.drawString(this.font, lines.get(li), cx + 4, ty, 0xFFFFFF);
                    ty += 10;
                }
            } else {
                ResourceLocation tex = thumb(e.path(), lampAspect);
                if (tex != null) {
                    int tw = CELL - 8;
                    if (lampAspect > 0) {
                        int dw = Math.round(tw * lampAspect);
                        g.blit(tex, cx + (CELL - 4 - dw) / 2, cy + 2, dw, tw, 0, 0, THUMB_PX, THUMB_PX, THUMB_PX, THUMB_PX);
                    } else g.blit(tex, cx + 4, cy + 4, 0, 0, tw, tw, THUMB_PX, THUMB_PX);
                } else {
                    g.drawString(this.font, "§8…", cx + 12, cy + 14, 0x808080);
                }
            }
        }

        // 悬停文件名 + 状态
        int hoverIdx = indexAt(mouseX, mouseY);
        if (hoverIdx >= 0) {
            Entry e = entries.get(hoverIdx);
            g.drawString(this.font, "§e" + font.plainSubstrByWidth(e.label(), pw - 12), l + 6, t + ph - 76, 0xFFFF80);
        }
        if (!status.isBlank()) {
            g.drawString(this.font, "§c" + font.plainSubstrByWidth(status, pw - 12), l + 6, t + ph - (lampAspect > 0 ? 48 : 16), 0xFF6666);
        }
    }

    // 缩略图

    /** 取缩略图；第一次调用会排一次后台读取，返回 null 时先画占位 */
    private static ResourceLocation thumb(Path p, float aspect) {
        Path key = aspect == 0 ? p : p.resolve(aspect == .75f ? "lamp_34" : "lamp_916");
        if (FAILED.contains(key)) return null;
        ResourceLocation cached = THUMBS.get(key);
        if (cached != null) return cached;
        if (PENDING.add(key)) {
            CompletableFuture
                    .supplyAsync(() -> readScaled(p, aspect))
                    .thenAccept(img -> Minecraft.getInstance()
                            .execute(() -> install(key, img)));
        }
        return null;
    }

    /** 后台线程：读盘 + 缩到 THUMB_PX（保持比例、居中，不拉伸） */
    private static BufferedImage readScaled(Path p, float aspect) {
        try {
            BufferedImage src = ImageIO.read(p.toFile());
            if (src == null) return null;
            int w = src.getWidth(), h = src.getHeight();
            if (w <= 0 || h <= 0) return null;
            if (aspect > 0) {
                int cw = Math.max(1, Math.min(w, Math.round(h * aspect)));
                int ch = Math.max(1, Math.min(h, Math.round(w / aspect)));
                return scaledCrop(src, w, h, cw, ch);
            }
            BufferedImage out = new BufferedImage(THUMB_PX, THUMB_PX, BufferedImage.TYPE_INT_ARGB);
            java.awt.Graphics2D g2 = out.createGraphics();
            g2.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION,
                    java.awt.RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            double sc = Math.min((double) THUMB_PX / w, (double) THUMB_PX / h);
            int dw = Math.max(1, (int) Math.round(w * sc));
            int dh = Math.max(1, (int) Math.round(h * sc));
            g2.drawImage(src, (THUMB_PX - dw) / 2, (THUMB_PX - dh) / 2, dw, dh, null);
            g2.dispose();
            return out;
        } catch (Exception e) {
            return null;
        }
    }

    private static BufferedImage scaledCrop(BufferedImage src, int w, int h, int cw, int ch) {
        BufferedImage out = new BufferedImage(THUMB_PX, THUMB_PX, BufferedImage.TYPE_INT_ARGB);
        var g = out.createGraphics();
        g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        int x = (w - cw) / 2, y = (h - ch) / 2;
        g.drawImage(src, 0, 0, THUMB_PX, THUMB_PX, x, y, x + cw, y + ch, null);
        g.dispose();
        return out;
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
