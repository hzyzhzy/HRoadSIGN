package com.hzy.lupai.client;

import com.hzy.lupai.Lupai;
import com.hzy.lupai.poster.PosterLibrary;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
  * 龙门架「类 PPT」牌面编辑器（Apple 风格自绘界面）。
  * 元素：文字（数字自动用交通 B 型加粗）、图标库图标、基本图形（矩形/三角形/平行四边形/圆形，可拖顶点、改色）、动态文字（howtogo 路网数据）。
  * 全部元素在牌面边框内裁剪显示；出口警示区例外：底部 1/4 亮黄区铺到外框外沿 + 黑色外框与其相接。
 */
public class GantrySignEditorScreen extends Screen {

    private static final int[] BG = {0xFF1B4EA9, 0xFF007A33, 0xFFFFC20E, 0xFFF36F21, 0xFFFFFFFF, 0xFFA36927};
    private static final String[] BG_NAMES = {"蓝 · 一般道路指路", "绿 · 高速指路", "黄 · 警告", "橙 · 作业区", "白 · 辅助/补充", "棕 · 旅游区指路"};
    private static final int FG_LIGHT = 0xFFFFFFFF, FG_DARK = 0xFF101010;
    private static final int PREVIEW_W = 800;
    private static final String[] SHAPE_NAMES = {"矩形", "三角形", "平行四边形", "圆形", "圆角矩形"};
    private static final float[] CORNER_STEPS = {0.05f, 0.10f, 0.16f, 0.24f, 0.33f, 0.42f, 0.50f};
    private static final int[] BORDER_PRESETS = {0, 4, 6, 8, 12, 16, 20, 24, 32, 40, 48};
    private static final int[] SHAPE_COLORS = {0, 0xFF101010, 0xFFFFFFFF, 0xFFD7263D, 0xFF0054A6, 0xFF007A33, 0xFFFFC20E, 0xFFF36F21, 0xFF8E8E93};
    private static final String[] SHAPE_COLOR_NAMES = {"自动", "黑", "白", "红", "蓝", "绿", "黄", "橙", "灰"};
    private static final String[] DYN_NAMES = {"前方路名", "左侧路名", "右侧路名", "当前路名", "方向字"};
    private static final int[] TEXT_COLORS = {0, 0xFFFFFFFF, 0xFF101010, 0xFFD7263D, 0xFF0054A6, 0xFF007A33, 0xFFFFC20E, 0xFFF36F21};
    private static final String[] TEXT_COLOR_NAMES = {"自动", "白", "黑", "红", "蓝", "绿", "黄", "橙"};

    private static final class Item {
        String text = "";
        int icon = -1;      // >=0 图标库下标（仅当 shape<0 且 dyn<0）
        int iconColor = 0;  // 图标颜色：0 原色，1黑 2白 3橙 4黄 5绿 6棕
        int shape = -1;     // >=0: 0 矩形 1 三角形 2 平行四边形 3 圆形 4 圆角矩形
        int dyn = -1;       // >=0 动态文字种类
        int color = 0;   // 0 = 自动：文字/动态文字跟随边框色；图形在 addShape 里显式设默认色
        float x = 0.5f, y = 0.5f, size = 0.24f;
        float rot = 0f;       // 图标/基本图形旋转角度(度，顺时针)；手柄每次 +15
        boolean vertical;     // 普通文字是否竖排（逐字向下排列）
        float[] poly;       // 多边形（0..2）：绝对归一化坐标 [x0,y0,...]
        float[] circ;       // 圆形：绝对归一化包围盒 [x0,y0,x1,y1]
        float corner = .16f; // 圆角矩形圆角半径（占短边比例 0..0.5）
        float cornerBorder = -1f; // 圆角矩形描边粗细，1600 基准像素；-1=跟随牌面边框默认，可单独调整
    }

    private final class Btn {
        int x, y, w, h;
        Supplier<String> label;
        Runnable act;
        boolean primary, danger, visible = true;
        Btn(int x, int y, int w, int h, Supplier<String> label, Runnable act) {
            this.x = x; this.y = y; this.w = w; this.h = h; this.label = label; this.act = act;
        }
    }

    private final BlockPos gantryPos;
    private final boolean signMode;
    private final boolean roadSignMode;
    private final int roadSignSlot;
    private boolean lampMode;
    private BufferedImage lampBackground;
    private String lampBackgroundName = "";

    static GantrySignEditorScreen forLamp(BlockPos pos, float aspect, String name, Consumer<String> onPick) {
        var editor = new GantrySignEditorScreen(pos, aspect, name, onPick);
        editor.lampMode = true;
        return editor;
    }

    /** 道路标牌矩形槽专用：按任意宽高比出图，保存后回到道路标牌编辑界面并回填该槽。 */
    static GantrySignEditorScreen forRoadSign(BlockPos pos, int slot, float aspect, String name, Consumer<String> onPick) {
        return new GantrySignEditorScreen(pos, aspect, name, onPick, false, slot == 1 ? 1 : 0, true);
    }
    private final int signSide;
    private float aspect;
    private final String initialName;
    private final Consumer<String> onPick;
    private final List<Item> items = new ArrayList<>();
    private final List<Btn> btns = new ArrayList<>();
    private int bg = 0;
    private static int lastSavedBg = 0;
    static int lastSavedBg() { return lastSavedBg; }
    private String fontFamily = "";
    private boolean warn = false, warnTop = false;
    /** 边框粗细（以最长边 1600px 为基准的像素）；-1 = 自动。 */
    private int borderWidth = -1;
    private int selected = 0;
    /** 当前多选集合；selected 始终是主选项（属性栏、文字输入、颜色按钮作用对象）。 */
    private final LinkedHashSet<Integer> selection = new LinkedHashSet<>();
    private boolean loaded = false;

    private int lx, ly, lw, lh, rx, ry, rw, rh;
    private int px, py, pw, ph;
    private int chipX, chipY, chipS, chipGap;
    private EditBox textBox;
    private Btn bSave, bCancel, bDel, bAddShape, bAddDyn, bColor, bCorner, bCornerBorderDec, bCornerBorderInc, bWarn, bWarnTop, bBorderDec, bBorderInc;

    private boolean dragging;
    private boolean rotating;
    private double rotCenterX, rotCenterY, rotStartAngle;
    private float rotStartRot;
    private int dragIdx = -1;
    private double dragOffX, dragOffY;
    private float dragAnchorStartX, dragAnchorStartY;
    private final Map<Integer, TransformStart> dragStarts = new HashMap<>();
    private final Map<Integer, TransformStart> rotStarts = new HashMap<>();
    private boolean groupRotate;
    private int vertexDrag = -1;
    private double pressX, pressY;
    private boolean moved;
    private float[] vStartPoly, vStartCirc;
    private int layerDragFrom = -1, layerDragTo = -1;
    private int layerX, layerY, layerW, layerRowH = 13;
    private boolean guideV, guideH;
    private float guideVx, guideHy;
    private String templateMsg = "";

    /** 拖动/旋转开始时每个已选项的局部快照，用于每帧从原始位置重新计算，避免累积误差。 */
    private record TransformStart(float x, float y, float rot, float[] poly, float[] circ) {
        static TransformStart of(Item it) {
            return new TransformStart(it.x, it.y, it.rot,
                    it.poly == null ? null : it.poly.clone(), it.circ == null ? null : it.circ.clone());
        }
    }

    /** 弹出菜单：0 无；1 图形类型；2 动态文字类型 */
    private int popup = 0;
    private int popupX, popupY;

    private static String CLIP = "";
    private final java.util.ArrayDeque<String> undoStack = new java.util.ArrayDeque<>();
    private final java.util.ArrayDeque<String> redoStack = new java.util.ArrayDeque<>();
    private boolean textEditSnap;
    private DynamicTexture previewTex;
    private ResourceLocation previewId;
    private int previewW = PREVIEW_W, previewH = 1;
    private boolean previewDirty = true;
    private BufferedImage lastPreviewImage;
    private int lastDynTag = Integer.MIN_VALUE;
    private int lastCamW = -1, lastCamH = -1;
    private long openTimeNs = System.nanoTime();
    private boolean cameraPreview;
    private boolean cameraEntered;
    private boolean childScreenOpen;
    private int previewKind; // 1=道路标牌 2=灯箱 3=龙门架
    private boolean saving;
    private String savingName;
    private static final Map<String, Runnable> PENDING_LIVE_CLEAR = new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.concurrent.ScheduledExecutorService SAVE_WRITER =
            java.util.concurrent.Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "lupai-poster-save");
                t.setDaemon(true);
                t.setPriority(Thread.MIN_PRIORITY + 1);
                return t;
            });
    static {
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            SAVE_WRITER.shutdown();
            try {
                if (!SAVE_WRITER.awaitTermination(15, java.util.concurrent.TimeUnit.SECONDS))
                    SAVE_WRITER.shutdownNow();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }, "lupai-poster-save-flush"));
    }

    public GantrySignEditorScreen(BlockPos gantryPos, float aspect, String currentName, Consumer<String> onPick) {
        this(gantryPos, aspect, currentName, onPick, false);
    }

    public GantrySignEditorScreen(BlockPos gantryPos, float aspect, String currentName, Consumer<String> onPick, boolean signMode) {
        this(gantryPos, aspect, currentName, onPick, signMode, 0);
    }

    public GantrySignEditorScreen(BlockPos gantryPos, float aspect, String currentName, Consumer<String> onPick, boolean signMode, int signSide) {
        this(gantryPos, aspect, currentName, onPick, signMode, signSide, false);
    }

    private GantrySignEditorScreen(BlockPos gantryPos, float aspect, String currentName, Consumer<String> onPick,
                                   boolean signMode, int signSide, boolean roadSignMode) {
        super(Component.literal("牌面编辑器"));
        this.gantryPos = gantryPos;
        this.signMode = signMode;
        this.roadSignMode = roadSignMode;
        this.roadSignSlot = signSide == 1 ? 1 : 0;
        this.signSide = Math.max(0, Math.min(23, signSide));
        this.aspect = Float.isFinite(aspect) ? Math.max(roadSignMode ? 0.1f : 0.5f, Math.min(12f, aspect)) : 1f;
        this.initialName = currentName == null ? "" : currentName;
        this.onPick = onPick;
    }

    /** 以最长边为限的输出尺寸，避免极宽或极高矩形生成过大的位图。 */
    private static int[] boundedSize(int maxSide, float aspect) {
        if (aspect >= 1f) return new int[]{maxSide, Math.max(1, Math.round(maxSide / aspect))};
        return new int[]{Math.max(1, Math.round(maxSide * aspect)), maxSide};
    }

    private static boolean lightBg(int b) { return b == 0 || b == 1 || b == 5; }
    private int fgColor() { return lightBg(bg) ? FG_LIGHT : FG_DARK; }
    private static boolean lightColor(int argb) {
        int r = (argb >> 16) & 255, g = (argb >> 8) & 255, b = argb & 255;
        return 0.2126 * r + 0.7152 * g + 0.0722 * b > 140;
    }
    private int shapeBorderColor(Item it) {
        int fill = it.color == 0 ? fgColor() : it.color;
        return lightColor(fill) ? FG_DARK : FG_LIGHT;
    }
    private float plateBorderUpstream() {
        return borderWidth < 0 ? autoBorderAt1600() : borderWidth;
    }

    // 数据

    private static Path dataPath(String pngName) {
        String base = pngName.endsWith(".png") ? pngName.substring(0, pngName.length() - 4) : pngName;
        return PosterLibrary.dir().resolve(base + ".lupai.txt");
    }

    private Path dataFile(String pngName) { return dataPath(pngName); }

    private static Loaded readSideData(String name) {
        if (name == null || !name.startsWith("ppt_")) return null;
        try {
            Path f = dataPath(name);
            if (!Files.isRegularFile(f)) return null;
            Loaded ld = new Loaded();
            parseInto(ld, Files.readAllLines(f, StandardCharsets.UTF_8));
            return ld.items.isEmpty() ? null : ld;
        } catch (Throwable t) {
            return null;
        }
    }

    public static boolean hasDynamicText(String name) {
        Loaded ld = readSideData(name);
        if (ld == null) return false;
        for (Item it : ld.items) if (it.dyn >= 0) return true;
        return false;
    }

    /** 按当前路网数据和方块朝向重画带动态文字的路牌牌面。 */
    public static BufferedImage renderRuntime(BlockPos pos, float aspect, String name, int width, int slot) {
        Loaded ld = readSideData(name);
        if (ld == null) return null;
        boolean dyn = false;
        for (Item it : ld.items) if (it.dyn >= 0) { dyn = true; break; }
        if (!dyn) return null;
        try {
            GantryIconLibrary.ensure();
            GantrySignEditorScreen ed = new GantrySignEditorScreen(pos, aspect, name, null, false, slot, true);
            ed.bg = ld.bg; ed.fontFamily = ld.font; ed.warn = ld.warn; ed.warnTop = ld.warnTop; ed.borderWidth = ld.borderWidth;
            ed.items.clear(); ed.items.addAll(ld.items);
            return ed.renderImage(width);
        } catch (Throwable t) {
            Lupai.LOG.warn("[lupai] 重画动态文字牌面失败 {}: {}", name, t.toString());
            return null;
        }
    }

    private static final class Loaded {
        String background = "";
        int bg = 0; String font = ""; boolean warn = false, warnTop = false; int borderWidth = -1; List<Item> items = new ArrayList<>();
    }

    private static void parseInto(Loaded ld, List<String> lines) {
        for (String line : lines) {
            String[] a = line.split("\t", -1);
            if (a.length == 0) continue;
            try {
                switch (a[0]) {
                    case "B" -> { if (a.length == 2) ld.background = a[1]; }
                    case "L" -> {
                        if (a.length >= 3) {
                            ld.bg = Math.floorMod(Integer.parseInt(a[1]), BG.length);
                            ld.font = a[2];
                        }
                        if (a.length >= 4) ld.warn = "1".equals(a[3]);
                        if (a.length >= 5) { try {
                            int bwv = Integer.parseInt(a[4]);
                            ld.borderWidth = bwv < 0 ? -1 : Math.min(48, bwv);
                        } catch (Throwable ignored) { } }
                        if (a.length >= 6) ld.warnTop = "1".equals(a[5]);
                    }
                    case "T" -> {
                        if (a.length < 5) break;
                        Item it = new Item();
                        it.x = Float.parseFloat(a[1]); it.y = Float.parseFloat(a[2]); it.size = Float.parseFloat(a[3]);
                        it.text = a[4];
                        if (a.length >= 6) { try { it.color = Integer.parseInt(a[5]); } catch (Throwable ignored) { } }
                        if (a.length >= 7) { try { it.rot = Float.parseFloat(a[6]); } catch (Throwable ignored) { } }
                        if (a.length >= 8) it.vertical = "1".equals(a[7]);
                        ld.items.add(it);
                    }
                    case "I" -> {
                        if (a.length < 5) break;
                        Item it = new Item();
                        it.x = Float.parseFloat(a[1]); it.y = Float.parseFloat(a[2]); it.size = Float.parseFloat(a[3]);
                        it.icon = Math.max(0, Math.min(GantryIconLibrary.size() - 1, Integer.parseInt(a[4])));
                        if (a.length >= 6) { try { it.rot = Float.parseFloat(a[5]); } catch (Throwable ignored) { } }
                        if (a.length >= 7) {
                            try { it.iconColor = Math.max(0, Math.min(GantryIconLibrary.COLOR_NAMES.length - 1, Integer.parseInt(a[6]))); }
                            catch (Throwable ignored) { }
                        }
                        ld.items.add(it);
                    }
                    case "R" -> {
                        if (a.length < 8) break;
                        Item it = new Item(); it.shape = 4;
                        it.color = (int) Long.parseLong(a[1].replace("0x", ""), 16);
                        it.circ = new float[]{Float.parseFloat(a[2]), Float.parseFloat(a[3]), Float.parseFloat(a[4]), Float.parseFloat(a[5])};
                        it.corner = Math.max(0f, Math.min(.5f, Float.parseFloat(a[6])));
                        it.rot = Float.parseFloat(a[7]);
                        if (a.length >= 9) { try { it.cornerBorder = Math.max(-1f, Math.min(48f, Float.parseFloat(a[8]))); } catch (Throwable ignored) { } }
                        ld.items.add(it);
                    }
                    case "D" -> {
                        if (a.length < 5) break;
                        Item it = new Item();
                        it.x = Float.parseFloat(a[1]); it.y = Float.parseFloat(a[2]); it.size = Float.parseFloat(a[3]);
                        it.dyn = Math.max(0, Integer.parseInt(a[4]));
                        if (a.length >= 6) { try { it.color = Integer.parseInt(a[5]); } catch (Throwable ignored) { } }
                        if (a.length >= 7) { try { it.rot = Float.parseFloat(a[6]); } catch (Throwable ignored) { } }
                        ld.items.add(it);
                    }
                    case "S" -> {
                        if (a.length < 4) break;
                        Item it = new Item();
                        it.shape = Integer.parseInt(a[1]);
                        it.color = (int) Long.parseLong(a[2].replace("0x", ""), 16);
                        int n = Integer.parseInt(a[3]);
                        if (a.length < 4 + 2 * n) break;
                        it.poly = new float[2 * n];
                        for (int k = 0; k < 2 * n; k++) it.poly[k] = Float.parseFloat(a[4 + k]);
                        if (a.length > 4 + 2 * n) { try { it.rot = Float.parseFloat(a[4 + 2 * n]); } catch (Throwable ignored) { } }
                        centerOf(it);
                        ld.items.add(it);
                    }
                    case "C" -> {
                        if (a.length < 7) break;
                        Item it = new Item();
                        it.shape = 3;
                        it.color = (int) Long.parseLong(a[1].replace("0x", ""), 16);
                        it.circ = new float[]{Float.parseFloat(a[2]), Float.parseFloat(a[3]), Float.parseFloat(a[4]), Float.parseFloat(a[5])};
                        try { it.rot = Float.parseFloat(a[6]); } catch (Throwable ignored) { }
                        centerOf(it);
                        ld.items.add(it);
                    }
                    default -> { }
                }
            } catch (Throwable ignored) {
            }
        }
    }

    private void load() {
        loaded = true;
        GantryIconLibrary.ensure();
        Loaded ld = new Loaded();
        boolean got = false;
        if (initialName.startsWith("ppt_")) {
            try {
                Path f = dataFile(initialName);
                if (Files.isRegularFile(f)) {
                    parseInto(ld, Files.readAllLines(f, StandardCharsets.UTF_8));
                    got = !ld.items.isEmpty();
                }
            } catch (Throwable t) {
                Lupai.LOG.warn("[lupai] 读牌面编辑数据失败: {}", t.toString());
            }
        }
        if (got) {
            bg = ld.bg; fontFamily = ld.font; warn = ld.warn; warnTop = ld.warnTop; borderWidth = ld.borderWidth;
            items.clear(); items.addAll(ld.items);
        } else {
            Item it = new Item(); it.text = "新文字"; it.x = 0.5f; it.y = 0.40f; it.size = defaultTextSize(.22f);
            items.add(it);
        }
        if (lampMode) setBackgroundPhoto(got ? ld.background : initialName);
        selectOnly(Math.max(0, Math.min(selected, items.size() - 1)));
    }

    private void setBackgroundPhoto(String name) {
        if (lampBackgroundName.equals(name)) return;
        lampBackgroundName = name;
        var photo = PosterLibrary.byName(name);
        lampBackground = photo == null ? null : PosterLibrary.fitToCanvas(photo.index, Math.round(1600 * aspect), 1600);
    }

    private String serializeData() {
        StringBuilder sb = new StringBuilder();
        if (lampMode && lampBackground != null) sb.append("B\t").append(lampBackgroundName).append('\n');
        sb.append("L\t").append(bg).append('\t').append(fontFamily).append('\t').append(warn ? 1 : 0)
                .append('\t').append(borderWidth).append('\t').append(warnTop ? 1 : 0).append('\n');
        for (Item it : items) {
            if (it.shape >= 0) {
                if (it.shape == 3 && it.circ != null) {
                    sb.append("C\t0x").append(Integer.toHexString(it.color)).append('\t')
                            .append(it.circ[0]).append('\t').append(it.circ[1]).append('\t').append(it.circ[2]).append('\t').append(it.circ[3]).append('\t').append(it.rot).append('\n');
                } else if (it.shape == 4 && it.circ != null) {
                    sb.append("R\t0x").append(Integer.toHexString(it.color)).append('\t')
                            .append(it.circ[0]).append('\t').append(it.circ[1]).append('\t').append(it.circ[2]).append('\t').append(it.circ[3])
                            .append('\t').append(it.corner).append('\t').append(it.rot).append('\t').append(it.cornerBorder).append('\n');
                } else if (it.poly != null) {
                    sb.append("S\t").append(it.shape).append("\t0x").append(Integer.toHexString(it.color)).append('\t').append(it.poly.length / 2);
                    for (float v : it.poly) sb.append('\t').append(v);
                    sb.append('\t').append(it.rot);
                    sb.append('\n');
                }
            } else if (it.dyn >= 0) {
                sb.append("D\t").append(it.x).append('\t').append(it.y).append('\t').append(it.size).append('\t').append(it.dyn).append('\t').append(it.color).append('\t').append(it.rot).append('\n');
            } else if (it.icon >= 0) {
                sb.append("I\t").append(it.x).append('\t').append(it.y).append('\t').append(it.size).append('\t').append(it.icon).append('\t').append(it.rot)
                        .append('\t').append(it.iconColor).append('\n');
            } else {
                String txt = it.text == null ? "" : it.text.replace("\t", " ").replace("\n", " ");
                sb.append("T\t").append(it.x).append('\t').append(it.y).append('\t').append(it.size).append('\t').append(txt)
                        .append('\t').append(it.color).append('\t').append(it.rot).append('\t').append(it.vertical ? 1 : 0).append('\n');
            }
        }
        return sb.toString();
    }

    private String serializeItem(Item it) {
        StringBuilder sb = new StringBuilder();
            if (it.shape >= 0) {
                if (it.shape == 3 && it.circ != null) {
                    sb.append("C\t0x").append(Integer.toHexString(it.color)).append('\t')
                            .append(it.circ[0]).append('\t').append(it.circ[1]).append('\t').append(it.circ[2]).append('\t').append(it.circ[3]).append('\t').append(it.rot).append('\n');
                } else if (it.shape == 4 && it.circ != null) {
                    sb.append("R\t0x").append(Integer.toHexString(it.color)).append('\t')
                            .append(it.circ[0]).append('\t').append(it.circ[1]).append('\t').append(it.circ[2]).append('\t').append(it.circ[3])
                            .append('\t').append(it.corner).append('\t').append(it.rot).append('\t').append(it.cornerBorder).append('\n');
                } else if (it.poly != null) {
                sb.append("S\t").append(it.shape).append("\t0x").append(Integer.toHexString(it.color)).append('\t').append(it.poly.length / 2);
                for (float v : it.poly) sb.append('\t').append(v);
                sb.append('\t').append(it.rot);
                sb.append('\n');
            }
        } else if (it.dyn >= 0) {
            sb.append("D\t").append(it.x).append('\t').append(it.y).append('\t').append(it.size).append('\t').append(it.dyn).append('\t').append(it.color).append('\t').append(it.rot).append('\n');
        } else if (it.icon >= 0) {
            sb.append("I\t").append(it.x).append('\t').append(it.y).append('\t').append(it.size).append('\t').append(it.icon).append('\t').append(it.rot)
                    .append('\t').append(it.iconColor).append('\n');
        } else {
            String txt = it.text == null ? "" : it.text.replace("\t", " ").replace("\n", " ");
            sb.append("T\t").append(it.x).append('\t').append(it.y).append('\t').append(it.size).append('\t').append(txt)
                    .append('\t').append(it.color).append('\t').append(it.rot).append('\t').append(it.vertical ? 1 : 0).append('\n');
        }
        return sb.toString();
    }

    private void restoreFrom(String state) {
        try {
            Loaded ld = new Loaded();
            parseInto(ld, java.util.Arrays.asList(state.split("\n")));
            if (ld.items.isEmpty()) return;
            if (lampMode) setBackgroundPhoto(ld.background);
            items.clear(); items.addAll(ld.items);
            bg = ld.bg; fontFamily = ld.font; warn = ld.warn; warnTop = ld.warnTop; borderWidth = ld.borderWidth;
            selectOnly(Math.max(0, Math.min(selected, items.size() - 1)));
            previewDirty = true;
            syncControls();
        } catch (Throwable ignored) {
        }
    }

    private void pushUndo() {
        String cur = serializeData();
        if (undoStack.isEmpty() || !undoStack.peek().equals(cur)) {
            undoStack.push(cur);
            if (undoStack.size() > 80) undoStack.removeLast();
            redoStack.clear();
        }
        textEditSnap = false;
    }

    private void undo() {
        if (undoStack.isEmpty()) return;
        redoStack.push(serializeData());
        restoreFrom(undoStack.pop());
    }

    private void redo() {
        if (redoStack.isEmpty()) return;
        undoStack.push(serializeData());
        restoreFrom(redoStack.pop());
    }

    private void copySelected() {
        if (selected >= 0 && selected < items.size()) {
            CLIP = serializeItem(items.get(selected));
            templateMsg = "已复制选中元素";
        }
    }

    private void pasteClip() {
        if (CLIP == null || CLIP.isEmpty()) return;
        try {
            Loaded ld = new Loaded();
            parseInto(ld, java.util.Arrays.asList(CLIP.split("\n")));
            if (ld.items.isEmpty()) return;
            pushUndo();
            Item it = ld.items.get(0);
            if (it.shape >= 0) {
                if ((it.shape == 3 || it.shape == 4) && it.circ != null) {
                    it.circ[0] += 0.03f; it.circ[2] += 0.03f; it.circ[1] += 0.03f; it.circ[3] += 0.03f;
                } else if (it.poly != null) {
                    for (int i = 0; i + 1 < it.poly.length; i += 2) { it.poly[i] += 0.03f; it.poly[i + 1] += 0.03f; }
                }
                centerOf(it);
            } else {
                it.x += 0.03f; it.y += 0.03f;
            }
            items.add(it);
            selectOnly(items.size() - 1);
            previewDirty = true;
            syncControls();
            templateMsg = "已粘贴";
        } catch (Throwable ignored) {
        }
    }

    private void saveData(String pngName) {
        try {
            Files.writeString(dataFile(pngName), serializeData(), StandardCharsets.UTF_8);
        } catch (Throwable t) {
            Lupai.LOG.warn("[lupai] 写牌面编辑数据失败: {}", t.toString());
        }
    }

    // 图形几何

    private static void centerOf(Item it) {
        if ((it.shape == 3 || it.shape == 4) && it.circ != null) {
            it.x = (it.circ[0] + it.circ[2]) / 2f; it.y = (it.circ[1] + it.circ[3]) / 2f;
        } else if (it.poly != null && it.poly.length >= 4) {
            float minx = Float.MAX_VALUE, maxx = -Float.MAX_VALUE, miny = Float.MAX_VALUE, maxy = -Float.MAX_VALUE;
            for (int i = 0; i + 1 < it.poly.length; i += 2) {
                minx = Math.min(minx, it.poly[i]); maxx = Math.max(maxx, it.poly[i]);
                miny = Math.min(miny, it.poly[i + 1]); maxy = Math.max(maxy, it.poly[i + 1]);
            }
            it.x = (minx + maxx) / 2f; it.y = (miny + maxy) / 2f;
        }
    }

    private static float[] bboxOf(Item it) {
        if ((it.shape == 3 || it.shape == 4) && it.circ != null) return new float[]{it.circ[0], it.circ[1], it.circ[2], it.circ[3]};
        if (it.poly == null) return new float[]{it.x, it.y, it.x, it.y};
        float minx = Float.MAX_VALUE, maxx = -Float.MAX_VALUE, miny = Float.MAX_VALUE, maxy = -Float.MAX_VALUE;
        for (int i = 0; i + 1 < it.poly.length; i += 2) {
            minx = Math.min(minx, it.poly[i]); maxx = Math.max(maxx, it.poly[i]);
            miny = Math.min(miny, it.poly[i + 1]); maxy = Math.max(maxy, it.poly[i + 1]);
        }
        return new float[]{minx, miny, maxx, maxy};
    }

    private void addShape(int type) {
        pushUndo();
        Item it = new Item();
        it.shape = type;
        it.color = SHAPE_COLORS[0];
        float w = 0.18f, h = w * aspect;
        float x = 0.5f, y = 0.5f;
        if (type == 3 || type == 4) {
            it.circ = new float[]{x - w / 2, y - h / 2, x + w / 2, y + h / 2};
            if (type == 4) { it.corner = .16f; it.cornerBorder = plateBorderUpstream(); }
        } else if (type == 0) {
            it.poly = new float[]{x - w / 2, y - h / 2, x + w / 2, y - h / 2, x + w / 2, y + h / 2, x - w / 2, y + h / 2};
        } else if (type == 1) {
            it.poly = new float[]{x, y - h / 2, x + w / 2, y + h / 2, x - w / 2, y + h / 2};
        } else {
            float sk = w * 0.28f;
            it.poly = new float[]{x - w / 2 + sk, y - h / 2, x + w / 2 + sk, y - h / 2, x + w / 2 - sk, y + h / 2, x - w / 2 - sk, y + h / 2};
        }
        centerOf(it);
        items.add(it);
        selectOnly(items.size() - 1);
        previewDirty = true;
        syncControls();
    }

    private void addDynamic(int kind) {
        pushUndo();
        Item it = new Item();
        it.dyn = kind; it.x = 0.5f; it.y = 0.5f; it.size = 0.20f;
        items.add(it);
        selectOnly(items.size() - 1);
        previewDirty = true;
        syncControls();
    }

    // 动态文字（howtogo 路网：SignContent.bigAt）

    private String dynText(int kind) {
        try {
            Minecraft mc = Minecraft.getInstance();
            if (mc.level == null) return "—";
            var st = mc.level.getBlockState(gantryPos);
            Direction d = st.hasProperty(com.hzy.lupai.block.GantryBlock.FACING) ? st.getValue(com.hzy.lupai.block.GantryBlock.FACING) : Direction.NORTH;
            int fid = Math.max(0, d.get2DDataValue());
            int x = gantryPos.getX(), z = gantryPos.getZ();
            double roadY = com.hzy.lupai.data.AsphaltProbe.nearestLevel(mc.level, x, z, gantryPos.getY(), 128, 10);
            var p = com.hzy.lupai.data.SignContent.bigAt(x + 0.5, z + 0.5, Math.floorMod(fid + 2, 4),
                    Double.isNaN(roadY) ? gantryPos.getY() : roadY);
            if (p == null) return "—";
            String s = switch (kind) {
                case 0 -> (p.ahead != null && !p.ahead.isEmpty() && p.ahead.get(0) != null) ? p.ahead.get(0).name : "";
                case 1 -> (p.left != null && !p.left.isEmpty() && p.left.get(0) != null) ? p.left.get(0).name : "";
                case 2 -> (p.right != null && !p.right.isEmpty() && p.right.get(0) != null) ? p.right.get(0).name : "";
                case 3 -> p.current == null ? "" : p.current;
                default -> com.hzy.lupai.data.SignContent.DIR_CN[Math.floorMod(fid + 2, 4)];
            };
            return (s == null || s.isEmpty()) ? "—" : s;
        } catch (Throwable t) {
            return "—";
        }
    }

    // 牌面渲染（Java2D → PNG）

    private int autoBorderAt1600() {
        if (!roadSignMode) return 13;
        float minSide = aspect >= 1f ? 1600f / aspect : 1600f * aspect;
        // 道路标牌矩形牌使用更明显的自动边框；窄条按短边同步收敛，避免吃掉牌面内容。
        return Math.max(8, Math.min(32, Math.round(minSide * 0.026f)));
    }

    /** 当前输出尺寸下的边框像素：可调值按最长边 1600 归一，自动档保留原有规则。 */
    private int effectiveBorder(int W, int H) {
        if (lampMode) return 0;
        if (borderWidth >= 0) return Math.max(0, Math.round(borderWidth * (Math.max(W, H) / 1600f)));
        return roadSignMode ? Math.max(8, Math.min(32, Math.round(Math.min(W, H) * 0.026f))) : 13;
    }

    private void drawWarnZone(java.awt.Graphics2D g, int W, int H, int bw, int outer, int rr, boolean top) {
        int y0 = top ? 0 : Math.round(H * 0.75f);
        int y1 = top ? Math.round(H * 0.25f) : H;
        g.setColor(top ? java.awt.Color.WHITE : new java.awt.Color(0xFFFF00));
        g.fillRect(0, y0, W, Math.max(1, y1 - y0));
        java.awt.Shape old = g.getClip();
        g.clipRect(0, y0, W, Math.max(1, y1 - y0));
        if (bw > 0) {
            g.setColor(java.awt.Color.BLACK);
            g.setStroke(new java.awt.BasicStroke(bw, java.awt.BasicStroke.CAP_ROUND, java.awt.BasicStroke.JOIN_ROUND));
            g.drawRoundRect(outer + bw / 2, outer + bw / 2, W - bw - 2 * outer, H - bw - 2 * outer, rr, rr);
        }
        g.setClip(old);
    }

    private String borderLabel() {
        return borderWidth < 0 ? "自动" : borderWidth + "px";
    }

    private void stepBorder(int delta) {
        // 档位包含 0px：便于直接关闭边框占位与元素裁剪。
        int cur = borderWidth < 0 ? autoBorderAt1600() : borderWidth;
        int next = Math.max(0, Math.min(48, cur + delta * 8));
        if (delta > 0) {
            next = 48;
            for (int p : BORDER_PRESETS) if (p > cur) { next = p; break; }
        } else if (delta < 0) {
            next = 0;
            for (int i = BORDER_PRESETS.length - 1; i >= 0; i--) if (BORDER_PRESETS[i] < cur) { next = BORDER_PRESETS[i]; break; }
        }
        borderWidth = next;
        previewDirty = true;
    }

    private BufferedImage renderImage(int W) {
        int H = Math.round(W / aspect);
        BufferedImage img = new BufferedImage(W, H, BufferedImage.TYPE_INT_ARGB);
        java.awt.Graphics2D g = img.createGraphics();
        g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(java.awt.RenderingHints.KEY_TEXT_ANTIALIASING, java.awt.RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(java.awt.RenderingHints.KEY_FRACTIONALMETRICS, java.awt.RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        java.awt.Color fg = new java.awt.Color(fgColor(), true);
        g.setColor(new java.awt.Color(BG[bg], true));
        g.fillRect(0, 0, W, H);
        if (lampMode && lampBackground != null) g.drawImage(lampBackground, 0, 0, W, H, null);
        // 边框：大路牌底图 big_base 的样式（贴外沿的圆角细框），内收 3 个预览像素
        int bw = effectiveBorder(W, H);
        int m = Math.max(1, Math.round(W * 0.004f)) + Math.max(3, Math.round(W * 0.006f));
        // 边框外沿距牌面真实外边界恒等于当前边框厚度；0px 时不绘制边框。
        int outer = bw > 0 ? bw : 0;
        int rr = Math.round(W * 0.024f);
        if (!lampMode && bw > 0) {
            g.setColor(fg);
            g.setStroke(new java.awt.BasicStroke(bw, java.awt.BasicStroke.CAP_ROUND, java.awt.BasicStroke.JOIN_ROUND));
            g.drawRoundRect(outer + bw / 2, outer + bw / 2, W - bw - 2 * outer, H - bw - 2 * outer, rr, rr);
        }

        if (!lampMode && (warn || warnTop)) {
            // 出口警示区：底部黄、顶部白，可同时显示，均铺到外沿并压黑色外框。
            if (warn) drawWarnZone(g, W, H, bw, outer, rr, false);
            if (warnTop) drawWarnZone(g, W, H, bw, outer, rr, true);
        }

        // 所有添加的元素都裁剪到边框内（不越出图形边框）
        java.awt.Shape oldClip = g.getClip();
        if (lampMode || bw > 0) {
            int clipPad = lampMode ? m + 13 : outer + bw;
            g.clipRect(clipPad, clipPad, Math.max(1, W - 2 * clipPad), Math.max(1, H - 2 * clipPad));
        }

        for (Item it : items) {
            if (it.shape >= 0) {
                g.setColor(new java.awt.Color(it.color == 0 ? fgColor() : it.color, true));   // 0=自动跟随边框色
                java.awt.geom.AffineTransform oldAt0 = null;
                if (it.rot != 0f) { oldAt0 = g.getTransform(); g.rotate(Math.toRadians(it.rot), it.x * W, it.y * H); }
                if (it.shape == 3 && it.circ != null) {
                    double x0 = it.circ[0] * W, y0 = it.circ[1] * H, x1 = it.circ[2] * W, y1 = it.circ[3] * H;
                    g.fill(new java.awt.geom.Ellipse2D.Double(Math.min(x0, x1), Math.min(y0, y1), Math.abs(x1 - x0), Math.abs(y1 - y0)));
                } else if (it.shape == 4 && it.circ != null) {
                    double x0 = it.circ[0] * W, y0 = it.circ[1] * H, x1 = it.circ[2] * W, y1 = it.circ[3] * H;
                    double rx = Math.abs(x1 - x0), ry = Math.abs(y1 - y0);
                    double arc = 2.0 * Math.max(0, Math.min(.5, it.corner)) * Math.min(rx, ry);
                    g.fill(new java.awt.geom.RoundRectangle2D.Double(Math.min(x0, x1), Math.min(y0, y1), rx, ry, arc, arc));
                    float rawBorder = it.cornerBorder < 0 ? plateBorderUpstream() : it.cornerBorder;
                    float bw2 = rawBorder * Math.max(W, H) / 1600f;
                    if (bw2 > .2f) {
                        double inset = bw2 * .5;
                        g.setColor(new java.awt.Color(shapeBorderColor(it), true));
                        g.setStroke(new java.awt.BasicStroke(bw2, java.awt.BasicStroke.CAP_ROUND, java.awt.BasicStroke.JOIN_ROUND));
                        double rrStroke = Math.max(0, arc * Math.max(0, 1 - bw2 / Math.max(1, Math.min(rx, ry))));
                        g.draw(new java.awt.geom.RoundRectangle2D.Double(Math.min(x0, x1) + inset, Math.min(y0, y1) + inset,
                                Math.max(0, rx - bw2), Math.max(0, ry - bw2), rrStroke, rrStroke));
                    }
                } else if (it.poly != null && it.poly.length >= 6) {
                    java.awt.Polygon pg = new java.awt.Polygon();
                    for (int i = 0; i + 1 < it.poly.length; i += 2) pg.addPoint(Math.round(it.poly[i] * W), Math.round(it.poly[i + 1] * H));
                    g.fillPolygon(pg);
                }
                if (oldAt0 != null) g.setTransform(oldAt0);
            } else if (it.icon >= 0) {
                BufferedImage icon = GantryIconLibrary.image(it.icon, it.iconColor);
                if (icon == null) continue;
                float th = it.size * H;
                float tw = th * icon.getWidth() / Math.max(1, icon.getHeight());
                if (it.rot != 0f) {
                    java.awt.geom.AffineTransform oldAt = g.getTransform();
                    g.rotate(Math.toRadians(it.rot), it.x * W, it.y * H);
                    g.drawImage(icon, Math.round(it.x * W - tw / 2f), Math.round(it.y * H - th / 2f),
                            Math.max(1, Math.round(tw)), Math.max(1, Math.round(th)), null);
                    g.setTransform(oldAt);
                } else {
                    g.drawImage(icon, Math.round(it.x * W - tw / 2f), Math.round(it.y * H - th / 2f),
                            Math.max(1, Math.round(tw)), Math.max(1, Math.round(th)), null);
                }
            } else {
                String txt = it.dyn >= 0 ? dynText(it.dyn) : (it.text == null ? "" : it.text);
                if (txt.isEmpty()) continue;
                java.awt.geom.AffineTransform oldAt = null;
                if (it.rot != 0f) {
                    oldAt = g.getTransform();
                    g.rotate(Math.toRadians(it.rot), it.x * W, it.y * H);
                }
                float pxs = (float) (it.size * H);
                java.awt.Font f = SignDataProvider.fontFor(fontFamily).deriveFont(pxs);
                java.awt.Font fb = SignDataProvider.bTypeFont();
                java.awt.Font fn = fb != null ? fb.deriveFont(pxs) : f.deriveFont(java.awt.Font.BOLD);
                java.awt.FontMetrics fm = g.getFontMetrics(f);
                java.awt.Color tcol = it.color == 0 ? fg : new java.awt.Color(it.color, true);
                if (it.vertical && it.dyn < 0) {
                    // 竖排：逐字向下堆叠，整体以 (x,y) 为视觉中心；数字仍使用交通 B 型加粗效果。
                    int n = txt.length();
                    float lineH = Math.max(1f, pxs * 1.14f);
                    float topCenter = it.y * H - (n - 1) * lineH / 2f;
                    for (int k = 0; k < n; k++) {
                        float baseY = topCenter + k * lineH + (fm.getAscent() - fm.getDescent()) / 2f;
                        drawMixedText(g, txt.substring(k, k + 1), f, fn, W, it, tcol, baseY, pxs);
                    }
                } else {
                    float baseY = it.y * H + (fm.getAscent() - fm.getDescent()) / 2f;
                    drawMixedText(g, txt, f, fn, W, it, tcol, baseY, pxs);
                }
                if (oldAt != null) g.setTransform(oldAt);
            }
        }
        g.setClip(oldClip);
        g.dispose();
        return img;
    }

    private static boolean isDigitChar(char c) { return c >= '0' && c <= '9'; }

    /** 混排绘制：数字 run 用交通 B 型字体并描边加粗；其它字符用当前字体。整体水平居中于 it.x*W。 */
    private static void drawMixedText(java.awt.Graphics2D g, String txt, java.awt.Font f, java.awt.Font fn,
                                      int W, Item it, java.awt.Color fg, float baseY, float px) {
        int n = txt.length();
        List<int[]> runs = new ArrayList<>();
        int i = 0;
        while (i < n) {
            boolean dig = isDigitChar(txt.charAt(i));
            int j = i + 1;
            while (j < n && isDigitChar(txt.charAt(j)) == dig) j++;
            runs.add(new int[]{i, j, dig ? 1 : 0});
            i = j;
        }
        float total = 0f;
        for (int[] r : runs) {
            java.awt.Font ff = r[2] == 1 ? fn : f;
            total += g.getFontMetrics(ff).stringWidth(txt.substring(r[0], r[1]));
        }
        float x = it.x * W - total / 2f;
        g.setColor(fg);
        for (int[] r : runs) {
            String sub = txt.substring(r[0], r[1]);
            java.awt.Font ff = r[2] == 1 ? fn : f;
            g.setFont(ff);
            if (r[2] == 1) {
                java.awt.font.GlyphVector gv = ff.createGlyphVector(g.getFontRenderContext(), sub);
                java.awt.Shape shp = gv.getOutline(x, baseY);
                g.fill(shp);
                g.setStroke(new java.awt.BasicStroke(Math.max(0.5f, px * 0.016f), java.awt.BasicStroke.CAP_ROUND, java.awt.BasicStroke.JOIN_ROUND));
                g.draw(shp);
            } else {
                g.drawString(sub, x, baseY);
            }
            x += g.getFontMetrics(ff).stringWidth(sub);
        }
    }

    private void updatePreviewTexture() {
        try {
            if (cameraPreview) {
                int guiScale = Math.max(1, Math.round((float) Minecraft.getInstance().getWindow().getGuiScale()));
                int W = Math.max(512, Math.min(1600, Math.round(pw * guiScale)));
                int H = Math.max(1, Math.round(W / aspect));
                BufferedImage liveImg = renderImage(W);
                lastPreviewImage = liveImg;
                if (previewKind == 1) RoadSignRenderer.setLivePoster(gantryPos, roadSignSlot, liveImg);
                else if (previewKind == 2) CityLampRenderer.setLivePoster(gantryPos, liveImg);
                else if (previewKind == 3) GantryRenderer.setLivePoster(gantryPos, signSide, liveImg);
                else if (previewKind == 4) SignRenderer.setLivePoster(gantryPos, signSide, liveImg);
                previewW = W; previewH = H;
                return;
            }
            // 预览纹理按游戏窗口实际像素密度生成，保证与游戏分辨率一致。
            int guiScale = Math.max(1, Math.round((float) Minecraft.getInstance().getWindow().getGuiScale()));
            int W = Math.max(64, Math.round(pw * guiScale));
            int H = Math.max(1, Math.round(W / aspect));
            BufferedImage img = renderImage(W);
            lastPreviewImage = img;
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            javax.imageio.ImageIO.write(img, "png", bo);
            NativeImage ni = NativeImage.read(new ByteArrayInputStream(bo.toByteArray()));
            if (previewTex == null) {
                previewTex = new DynamicTexture(ni);
                previewId = Minecraft.getInstance().getTextureManager().register("lupai_gui_sign_editor_preview", previewTex);
            } else {
                previewTex.setPixels(ni);
                previewTex.upload();
            }
            previewW = W; previewH = H;
        } catch (Throwable t) {
            Lupai.LOG.warn("[lupai] 生成牌面预览失败: {}", t.toString());
        }
    }

    private void updateRoadSignCamera() {
        var mc = Minecraft.getInstance();
        if (mc.level == null) return;
        net.minecraft.world.phys.Vec3 eye;
        float yaw, pitch, fov;
        if (previewKind == 1) {
            var fit = RoadSignRenderer.computeForEditor(gantryPos, roadSignSlot, px, py, pw, ph, width, height);
            if (fit == null) return;
            var p = fit.pose();
            eye = new net.minecraft.world.phys.Vec3(p.eyeX(), p.eyeY(), p.eyeZ());
            yaw = p.yawDeg(); pitch = p.pitchDeg(); fov = p.fovDeg();
        } else if (previewKind == 2) {
            var v = LampPreviewCamera.computeForEditor(gantryPos, width, height, px, py, pw, ph);
            if (v == null) return;
            eye = v.eye(); yaw = v.yaw(); pitch = v.pitch(); fov = v.fov();
        } else if (previewKind == 3) {
            if (!(mc.level.getBlockEntity(gantryPos) instanceof com.hzy.lupai.block.GantryBlockEntity gbe)) return;
            var v = GantryPreviewCamera.computeForEditor(gbe, signSide, width, height, px, py, pw, ph);
            if (v == null) return;
            eye = v.eye(); yaw = v.yaw(); pitch = v.pitch(); fov = v.fov();
        } else if (previewKind == 4) {
            var v = CustomSignPreviewCamera.computeForEditor(gantryPos, signSide, width, height, px, py, pw, ph);
            if (v == null) return;
            eye = v.eye(); yaw = v.yaw(); pitch = v.pitch(); fov = v.fov();
        } else return;
        if (!cameraEntered) {
            cameraEntered = true;
            openTimeNs = System.nanoTime();
            if (CameraRig.isActive()) CameraRig.retarget(eye, yaw, pitch, fov, CameraRig.ENTER_MS);
            else CameraRig.enter(eye, yaw, pitch, fov);
        } else if (CameraRig.isActive()) {
            CameraRig.retarget(eye, yaw, pitch, fov);
        } else {
            CameraRig.enter(eye, yaw, pitch, fov);
        }
    }

    // 界面布局

    private Btn addBtn(int x, int y, int w, int h, Supplier<String> label, Runnable act) {
        Btn b = new Btn(x, y, w, h, label, act);
        btns.add(b);
        return b;
    }

    @Override
    protected void init() {
        childScreenOpen = false;
        btns.clear();
        popup = 0;
        if (!loaded) load();
        previewDirty = true;
        previewKind = roadSignMode ? 1 : lampMode ? 2
                : (Minecraft.getInstance().level != null && Minecraft.getInstance().level.getBlockEntity(gantryPos) instanceof com.hzy.lupai.block.GantryBlockEntity ? 3 : 0);
        if (previewKind == 0 && Minecraft.getInstance().level != null
                && Minecraft.getInstance().level.getBlockState(gantryPos).getBlock() instanceof com.hzy.lupai.block.SignBlock)
            previewKind = 4;
        cameraPreview = previewKind != 0;
        // 从图标选择器等子界面返回会再次 init；已进入过镜头时不要重置，否则会重播镜头动画。
        if (!cameraEntered) { lastCamW = -1; lastCamH = -1; }
        int m = 14, top = 44;
        int contentH = this.height - top - m;
        lh = contentH;
        lx = m; ly = top;
        // 右侧属性区做成独立的悬浮圆角窗口，与左侧预览/世界镜头分离。
        rw = Math.round(Math.min(370, Math.max(270, this.width * 0.25f)));
        rx = this.width - rw - 16;
        lw = Math.max(160, rx - lx - 14);
        rh = Math.min(contentH, 660);
        // 贴右上方，不做屏幕居中，避免遮住左侧牌面。
        ry = top;

        int pad = 12;
        int availW = lw - pad * 2, availH = lh - pad * 2 - 16;
        if (roadSignMode) {
            float fitAspect = (float) availW / Math.max(1, availH);
            if (aspect >= fitAspect) {
                pw = availW; ph = Math.max(1, Math.round(pw / aspect));
            } else {
                ph = availH; pw = Math.max(1, Math.round(ph * aspect));
            }
        } else {
            pw = Math.max(lampMode ? 1 : 100, Math.min(availW, Math.round(availH * aspect)));
            ph = Math.round(pw / aspect);
        }
        px = lx + (lw - pw) / 2;
        py = ly + (lh - ph) / 2 - 4;

        int sx = rx + 9, sw = Math.max(80, rw - 18);
        int y = ry + 26;
        addBtn(sx, y, sw, 18, this::fontBtnText, () -> openChildScreen(fontPicker()));
        y += 22;
        addBtn(sx, y, (sw - 5) / 2, 18, () -> "缩小−", () -> stepSize(-1f));
        addBtn(sx + (sw - 5) / 2 + 5, y, (sw - 5) / 2, 18, () -> "放大＋", () -> stepSize(1f));
        y += 22;
        int textHalf = (sw - 5) / 2;
        addBtn(sx, y, textHalf, 18, () -> "＋ 横排文字", () -> addText(false));
        addBtn(sx + textHalf + 5, y, sw - textHalf - 5, 18, () -> "＋ 竖排文字", () -> addText(true));
        y += 22;
        bAddDyn = addBtn(sx, y, sw, 18, () -> "＋ 动态文字", () -> openPopup(2));
        y += 22;
        bAddShape = addBtn(sx, y, sw, 18, () -> "＋ 基本图形", () -> openPopup(1));
        y += 22;
        bColor = addBtn(sx, y, sw, 18, this::colorBtnText, this::cycleColorBtn);
        y += 22;
        bCorner = addBtn(sx, y, sw, 18, this::cornerBtnText, this::cycleCorner);
        y += 22;
        int cornerHalf = (sw - 5) / 2;
        bCornerBorderDec = addBtn(sx, y, cornerHalf, 18, this::cornerBorderDecText, () -> stepCornerBorder(-1));
        bCornerBorderInc = addBtn(sx + cornerHalf + 5, y, sw - cornerHalf - 5, 18, () -> "圆角边框＋", () -> stepCornerBorder(1));
        y += 22;
        addBtn(sx, y, sw, 18, () -> "＋ 图标…", this::openIconPicker);
        y += 22;
        bDel = addBtn(sx, y, sw, 18, () -> "删除所选", this::delItem);
        bDel.danger = true;
        y += 22;
        bWarn = addBtn(sx, y, sw, 18, () -> "出口警示·底部黄：" + (warn ? "开" : "关"), () -> { warn = !warn; previewDirty = true; });
        y += 22;
        bWarnTop = addBtn(sx, y, sw, 18, () -> "出口警示·顶部白：" + (warnTop ? "开" : "关"), () -> { warnTop = !warnTop; previewDirty = true; });
        y += 22;
        int bHalf = (sw - 5) / 2;
        bBorderDec = addBtn(sx, y, bHalf, 18, () -> "边框 −", () -> stepBorder(-1));
        bBorderInc = addBtn(sx + bHalf + 5, y, sw - bHalf - 5, 18, () -> "边框 ＋ " + borderLabel(), () -> stepBorder(1));
        y += 24;
        if (lampMode) {
            bWarn.visible = bWarnTop.visible = bAddDyn.visible = bBorderDec.visible = bBorderInc.visible = false;
            int half = (sw - 4) / 2;
            int row = ry + 23;
            for (int i = 0; i < 3; i++) btns.get(i).y = row + (i == 0 ? 0 : 21);
            int count = 0;
            for (int i = 3; i < btns.size(); i++) {
                Btn b = btns.get(i);
                if (!b.visible) continue;
                b.w = b == bDel ? sw : half;
                b.x = sx + (count % 2) * (half + 4);
                b.y = row + (2 + count / 2) * 21;
                count++;
            }
            y = row + 5 * 21;
        } else if (roadSignMode) {
            bWarn.visible = bWarnTop.visible = false;
        }
        chipS = Math.max(10, Math.min(22, (sw - 20) / 6));
        chipGap = sw > 6 * chipS ? (sw - 6 * chipS) / 5 : 2;
        chipX = sx; chipY = y;
        layerX = sx; layerY = chipY + chipS + 16; layerW = sw; layerRowH = 13;

        bCancel = addBtn(this.width - m - 50, 12, 50, 22, () -> "取消", this::backToGantry);
        bSave = addBtn(this.width - m - 50 - 6 - 58, 12, 58, 22, () -> "保存", this::save);
        bSave.primary = true;
        int tx = bSave.x - 6;
        addBtn(tx - 50, 12, 50, 22, () -> "存模板", this::openTemplateName);
        addBtn(tx - 50 - 5 - 50, 12, 50, 22, () -> "读模板", this::openTemplateBrowser);

        textBox = new EditBox(this.font, px, py, 120, 18, Component.literal("文字内容"));
        textBox.setBordered(false);
        textBox.setMaxLength(80);
        textBox.setResponder(s -> {
            if (selected >= 0 && selected < items.size()) {
                Item it = items.get(selected);
                if (isTextItem(it)) { it.text = s; previewDirty = true; }
            }
        });
        addRenderableWidget(textBox);
        syncControls();
    }

    private int layerRows() {
        return lampMode ? Math.max(0, Math.min(10, (ry + rh - 28 - layerY) / layerRowH)) : 10;
    }

    private static boolean isTextItem(Item it) { return it != null && it.icon < 0 && it.shape < 0 && it.dyn < 0; }

    private void openPopup(int kind) {
        popup = kind;
        Btn anchor = kind == 1 ? bAddShape : bAddDyn;
        if (anchor != null) {
            popupX = Math.max(4, Math.min(anchor.x, this.width - 120));
            popupY = anchor.y - 4 - (kind == 1 ? SHAPE_NAMES.length : DYN_NAMES.length) * 16;
            if (popupY < 4) popupY = anchor.y + anchor.h + 4;
        }
    }

    FontPickScreen fontPicker() {
        if (!loaded) load();
        return new FontPickScreen(this, fontFamily, fam -> {
            fontFamily = FontLibrary.isBuiltin(fam) ? "" : fam;
            previewDirty = true;
            lastPreviewImage = null;
        });
    }

    private String fontBtnText() {
        if (FontLibrary.isBuiltin(fontFamily)) return "选择字体：交通体";
        String f = fontFamily == null ? "" : fontFamily;
        return "字体：" + (f.length() > 5 ? f.substring(0, 4) + "…" : f);
    }

    private String shapeColorText() {
        if (selected < 0 || selected >= items.size() || items.get(selected).shape < 0) return "图形颜色";
        int c = items.get(selected).color;
        int idx = 0;
        for (int i = 0; i < SHAPE_COLORS.length; i++) if (SHAPE_COLORS[i] == c) { idx = i; break; }
        return "颜色：" + SHAPE_COLOR_NAMES[idx] + " ↻";
    }

    /** 合并后的「颜色」按钮：图形 → 图形颜色；文字/动态文字 → 文字颜色 */
    private String colorBtnText() {
        if (selected < 0 || selected >= items.size()) return "颜色";
        Item it = items.get(selected);
        if (it.shape >= 0) return shapeColorText();
        if (it.icon >= 0) {
            if (!GantryIconLibrary.isRecolorable(it.icon)) return "图标颜色：原色（不换色）";
            int c = Math.max(0, Math.min(GantryIconLibrary.COLOR_NAMES.length - 1, it.iconColor));
            return "图标颜色：" + GantryIconLibrary.COLOR_NAMES[c] + " ↻";
        }
        if (it.icon < 0) return textColorText();
        return "颜色";
    }

    private void cycleColorBtn() {
        if (selected < 0 || selected >= items.size()) return;
        Item it = items.get(selected);
        if (it.shape >= 0) cycleShapeColor();
        else if (it.icon >= 0) {
            pushUndo();
            it.iconColor = (Math.max(0, it.iconColor) + 1) % GantryIconLibrary.COLOR_NAMES.length;
            previewDirty = true;
        } else cycleTextColor();
    }

    private String cornerBtnText() {
        if (selected < 0 || selected >= items.size()) return "圆角";
        Item it = items.get(selected);
        return "圆角：" + Math.round(it.corner * 100) + "% ↻";
    }

    private String cornerBorderDecText() {
        if (selected < 0 || selected >= items.size()) return "圆角边框−";
        Item it = items.get(selected);
        if (it.cornerBorder < 0) return "边框：同牌面−";
        return "边框：" + Math.round(it.cornerBorder) + "px−";
    }

    private void cycleCorner() {
        if (selected < 0 || selected >= items.size()) return;
        Item it = items.get(selected);
        if (it.shape != 4) return;
        pushUndo();
        int idx = 0;
        for (int i = 0; i < CORNER_STEPS.length; i++) if (Math.abs(CORNER_STEPS[i] - it.corner) < .01f) { idx = i; break; }
        it.corner = CORNER_STEPS[(idx + 1) % CORNER_STEPS.length];
        previewDirty = true;
    }

    private void stepCornerBorder(int delta) {
        if (selected < 0 || selected >= items.size()) return;
        Item it = items.get(selected);
        if (it.shape != 4) return;
        pushUndo();
        float cur = it.cornerBorder < 0 ? plateBorderUpstream() : it.cornerBorder;
        float next = delta > 0 ? 48f : 0f;
        if (delta > 0) { for (int p : BORDER_PRESETS) if (p > cur + .1f) { next = p; break; } }
        else { for (int i = BORDER_PRESETS.length - 1; i >= 0; i--) if (BORDER_PRESETS[i] < cur - .1f) { next = BORDER_PRESETS[i]; break; } }
        it.cornerBorder = next;
        previewDirty = true;
    }

    private String textColorText() {
        if (selected < 0 || selected >= items.size()) return "文字颜色";
        Item it = items.get(selected);
        if (it.icon >= 0 || it.shape >= 0) return "文字颜色";
        int idx = 0;
        for (int i = 0; i < TEXT_COLORS.length; i++) if (TEXT_COLORS[i] == it.color) { idx = i; break; }
        return "文字颜色：" + TEXT_COLOR_NAMES[idx] + " ↻";
    }

    private void cycleTextColor() {
        if (selected < 0 || selected >= items.size()) return;
        Item it = items.get(selected);
        if (it.icon >= 0 || it.shape >= 0) return;
        pushUndo();
        int idx = 0;
        for (int i = 0; i < TEXT_COLORS.length; i++) if (TEXT_COLORS[i] == it.color) { idx = i; break; }
        it.color = TEXT_COLORS[(idx + 1) % TEXT_COLORS.length];
        previewDirty = true;
    }

    private void cycleShapeColor() {
        if (selected < 0 || selected >= items.size()) return;
        Item it = items.get(selected);
        if (it.shape < 0) return;
        pushUndo();
        int idx = 0;
        for (int i = 0; i < SHAPE_COLORS.length; i++) if (SHAPE_COLORS[i] == it.color) { idx = i; break; }
        it.color = SHAPE_COLORS[(idx + 1) % SHAPE_COLORS.length];
        previewDirty = true;
    }

    private void stepSize(float d) {
        if (selected < 0 || selected >= items.size()) return;
        pushUndo();
        Item it = items.get(selected);
        if (it.shape >= 0) {
            // 图形缩放：围绕中心按比例缩放所有顶点/包围盒
            float k = d > 0 ? 1.12f : 1f / 1.12f;
            if ((it.shape == 3 || it.shape == 4) && it.circ != null) {
                float cx = (it.circ[0] + it.circ[2]) / 2, cy = (it.circ[1] + it.circ[3]) / 2;
                it.circ[0] = cx + (it.circ[0] - cx) * k; it.circ[2] = cx + (it.circ[2] - cx) * k;
                it.circ[1] = cy + (it.circ[1] - cy) * k; it.circ[3] = cy + (it.circ[3] - cy) * k;
            } else if (it.poly != null) {
                float cx = it.x, cy = it.y;
                for (int i = 0; i + 1 < it.poly.length; i += 2) {
                    it.poly[i] = cx + (it.poly[i] - cx) * k; it.poly[i + 1] = cy + (it.poly[i + 1] - cy) * k;
                }
            }
            centerOf(it);
            previewDirty = true;
            return;
        }
        it.size = Math.max(0.05f, Math.min(0.92f, it.size * (d > 0 ? 1.14f : 1f / 1.14f)));
        previewDirty = true;
    }

    private void addText(boolean vertical) {
        pushUndo();
        Item it = new Item();
        it.x = 0.5f; it.y = 0.5f; it.size = defaultTextSize(0.2f);
        it.text = "新文字";
        it.vertical = vertical;
        items.add(it);
        selectOnly(items.size() - 1);
        previewDirty = true;
        syncControls();
    }

    /** 窄高牌面按宽度收敛默认字号，避免新文字一出现就超出牌宽。 */
    private float defaultTextSize(float base) {
        if (lampMode) return .105f;
        return roadSignMode ? Math.max(.035f, Math.min(base, .18f * aspect)) : base;
    }

    private void openIconPicker() {
        openChildScreen(new GantryIconPickerScreen(this, lib -> {
            Item it = new Item();
            it.icon = lib; it.iconColor = GantryIconLibrary.takeChosenColor();
            it.x = 0.5f; it.y = 0.5f; it.size = 0.26f;
            items.add(it);
            selectOnly(items.size() - 1);
            previewDirty = true;
            syncControls();
        }));
    }

    private void delItem() {
        pushUndo();
        if (items.size() > 1 && selected >= 0 && selected < items.size()) {
            int removed = selected;
            items.remove(removed);
            selection.remove(removed);
            LinkedHashSet<Integer> shifted = new LinkedHashSet<>();
            for (int i : selection) shifted.add(i > removed ? i - 1 : i);
            selection.clear();
            selection.addAll(shifted);
            selection.removeIf(i -> !validIndex(i));
            if (selection.isEmpty()) {
                selectOnly(Math.max(0, Math.min(removed - 1, items.size() - 1)));
            } else if (!selection.contains(selected)) {
                selected = selection.iterator().next();
            }
            previewDirty = true;
            syncControls();
        }
    }

    private void syncControls() {
        if (textBox == null) return;
        boolean has = selected >= 0 && selected < items.size();
        Item it = has ? items.get(selected) : null;
        // 多选时隐藏文字输入框，避免输入框抢占牌面拖动与组旋转手柄的鼠标事件。
        boolean isText = selection.size() <= 1 && isTextItem(it);
        textBox.setVisible(isText);
        textBox.active = isText;
        if (isText) {
            if (!textBox.getValue().equals(it.text == null ? "" : it.text)) textBox.setValue(it.text == null ? "" : it.text);
            placeTextBox(it);
            // 选中文字即聚焦（单击就能直接打字）；删除项请点侧栏「删除所选」或选中其它元素后按 Del
            textBox.setFocused(true);
            this.setFocused(textBox);
            textBox.setCursorPosition(it.text == null ? 0 : it.text.length());
        } else {
            if (this.getFocused() == textBox) this.setFocused(null);
            textBox.setFocused(false);
        }
        boolean isRounded = it != null && it.shape == 4;
        if (bColor != null) bColor.visible = it != null;
        if (bCorner != null) bCorner.visible = isRounded;
        if (bCornerBorderDec != null) bCornerBorderDec.visible = isRounded;
        if (bCornerBorderInc != null) bCornerBorderInc.visible = isRounded;
    }

    private void placeTextBox(Item it) {
        if (it == null) return;
        int w = Math.min(170, Math.max(70, (int) (pw * 0.32)));
        int x = Math.round(px + it.x * pw - w / 2f);
        int y = Math.round(py + it.y * ph - 9);
        x = Math.max(px + 2, Math.min(px + pw - w - 2, x));
        y = Math.max(py + 2, Math.min(py + ph - 20, y));
        textBox.setX(x); textBox.setY(y); textBox.setWidth(w);
    }

    // 模板

    private Path templateDir() {
        try {
            Path d = PosterLibrary.dir().getParent().resolve("sign_templates");
            Files.createDirectories(d);
            return d;
        } catch (Throwable t) {
            return PosterLibrary.dir();
        }
    }

    private void openTemplateName() {
        openChildScreen(new GantryTemplateNameScreen(this, "模板_" + System.currentTimeMillis() % 100000, name -> {
            try {
                String fn = name.replaceAll("[\\\\/:*?\"<>|]", "_");
                if (fn.endsWith(".lupai.txt")) fn = fn.substring(0, fn.length() - 10);
                fn = fn + ".lupai.txt";
                Files.writeString(templateDir().resolve(fn), "A\t" + aspect + "\n" + serializeData(), StandardCharsets.UTF_8);
                templateMsg = "已存模板 " + fn;
            } catch (Throwable t) {
                templateMsg = "存模板失败: " + t;
            }
        }));
    }

    private void openTemplateBrowser() {
        openChildScreen(new GantryTemplateBrowserScreen(this, templateDir(), this::loadTemplateFrom));
    }

    private void openChildScreen(Screen child) {
        childScreenOpen = true;
        Minecraft.getInstance().setScreen(child);
    }

    private void loadTemplateFrom(Path f) {
        try {
            Loaded ld = new Loaded();
            List<String> lines = Files.readAllLines(f, StandardCharsets.UTF_8);
            float savedAspect = 0f;
            for (String line : lines) {
                if (!line.startsWith("A\t")) continue;
                try {
                    savedAspect = Float.parseFloat(line.substring(2).trim());
                } catch (Throwable ignored) { }
            }
            parseInto(ld, lines);
            if (!ld.items.isEmpty()) {
                if (lampMode) setBackgroundPhoto(ld.background);
                items.clear(); items.addAll(ld.items);
                bg = ld.bg; fontFamily = ld.font; warn = ld.warn; warnTop = ld.warnTop; borderWidth = ld.borderWidth;
                selectOnly(0);
                boolean ratioApplied = applyTemplateAspect(savedAspect);
                previewDirty = true;
                templateMsg = "已读取模板 " + f.getFileName() + " · 比例 " + String.format(java.util.Locale.ROOT, "%.3f:1", aspect)
                        + (ratioApplied ? "（已应用）" : (savedAspect > 0f ? "（当前牌面不可改比例）" : ""));
                syncControls();
            } else {
                templateMsg = "模板是空的";
            }
        } catch (Throwable t) {
            templateMsg = "读模板失败: " + t;
        }
    }

    private boolean applyTemplateAspect(float savedAspect) {
        if (!Float.isFinite(savedAspect) || savedAspect <= 0f) return false;
        float target = Math.max(0.1f, Math.min(12f, savedAspect));
        if (!roadSignMode || Minecraft.getInstance().level == null) return false;
        if (!(Minecraft.getInstance().level.getBlockEntity(gantryPos) instanceof com.hzy.lupai.block.RoadSignBlockEntity be)) return false;
        float w = be.getRectW(roadSignSlot), h = w / target;
        if (h > com.hzy.lupai.block.RoadSignLayout.MAX_HEIGHT) {
            h = com.hzy.lupai.block.RoadSignLayout.MAX_HEIGHT; w = h * target;
        }
        if (h < com.hzy.lupai.block.RoadSignLayout.MIN_HEIGHT) {
            h = com.hzy.lupai.block.RoadSignLayout.MIN_HEIGHT; w = h * target;
        }
        if (w > com.hzy.lupai.block.RoadSignLayout.MAX_WIDTH) {
            w = com.hzy.lupai.block.RoadSignLayout.MAX_WIDTH; h = w / target;
        }
        if (w < com.hzy.lupai.block.RoadSignLayout.MIN_WIDTH) {
            w = com.hzy.lupai.block.RoadSignLayout.MIN_WIDTH; h = w / target;
        }
        w = com.hzy.lupai.block.RoadSignLayout.clampWidth(w);
        h = com.hzy.lupai.block.RoadSignLayout.clampHeight(h);
        be.setRectSize(roadSignSlot, w, h);
        com.hzy.lupai.net.PosterNet.CHANNEL.sendToServer(new com.hzy.lupai.net.PosterNet.RoadSignSet(gantryPos,
                be.getShape(0), be.getShape(1), be.getIcon(0), be.getIcon(1), be.getColor(0), be.getColor(1),
                be.isEnabled(0), be.isEnabled(1), be.getRectW(0), be.getRectW(1), be.getRectH(0), be.getRectH(1),
                be.getPosterName(0), be.getPosterName(1)));
        aspect = be.getRectW(roadSignSlot) / be.getRectH(roadSignSlot);
        lastCamW = -1; lastCamH = -1;
        if (Minecraft.getInstance().screen == this) init();
        return true;
    }

    // 交互

    private boolean validIndex(int idx) { return idx >= 0 && idx < items.size(); }

    private boolean isSelected(int idx) { return selection.contains(idx); }

    private void selectOnly(int idx) {
        selection.clear();
        if (validIndex(idx)) {
            selection.add(idx);
            selected = idx;
        } else {
            selected = -1;
        }
    }

    private void normalizeSelection() {
        selection.removeIf(i -> !validIndex(i));
        if (selection.isEmpty()) selectOnly(validIndex(selected) ? selected : (items.isEmpty() ? -1 : 0));
        else if (!selection.contains(selected)) selected = selection.iterator().next();
    }

    private void toggleSelection(int idx) {
        if (!validIndex(idx)) return;
        if (selection.contains(idx)) {
            if (selection.size() > 1) selection.remove(idx);
            selected = selection.contains(idx) ? idx : selection.iterator().next();
        } else {
            selection.add(idx);
            selected = idx;
        }
        ensureSelectionInitialized();
        syncControls();
    }

    private void ensureSelectionInitialized() {
        if (selection.isEmpty() && validIndex(selected)) selection.add(selected);
    }

    private void clearGuides() { guideV = guideH = false; }

    private static float normalizeDeg(float r) {
        r %= 360f;
        if (r < 0f) r += 360f;
        return r;
    }

    /** 从快照恢复单个元素的几何并整体平移 ddx/ddy（归一化牌面坐标）。 */
    private static void applyTranslation(Item it, TransformStart s, float ddx, float ddy, float rot) {
        if (s.circ != null) {
            it.circ = new float[]{s.circ[0] + ddx, s.circ[1] + ddy, s.circ[2] + ddx, s.circ[3] + ddy};
        } else if (s.poly != null) {
            it.poly = s.poly.clone();
            for (int i = 0; i + 1 < it.poly.length; i += 2) {
                it.poly[i] += ddx;
                it.poly[i + 1] += ddy;
            }
        }
        it.x = s.x + ddx;
        it.y = s.y + ddy;
        it.rot = rot;
    }

    /** 该元素当前旋转后的屏幕包围盒 {cx, cy, halfW, halfH}。 */
    private double[] rotatedSelBox(Item it) {
        double[] b = selBox(it);
        if (b == null) return null;
        if (it.rot == 0f) return b;
        double rad = Math.toRadians(it.rot), cs = Math.abs(Math.cos(rad)), sn = Math.abs(Math.sin(rad));
        return new double[]{b[0], b[1], b[2] * cs + b[3] * sn, b[2] * sn + b[3] * cs};
    }

    /** 多选组的外接屏幕包围盒 {cx, cy, halfW, halfH}。 */
    private double[] groupSelBox() {
        double minx = Double.MAX_VALUE, maxx = -Double.MAX_VALUE, miny = Double.MAX_VALUE, maxy = -Double.MAX_VALUE;
        boolean any = false;
        for (int idx : selection) {
            if (!validIndex(idx)) continue;
            double[] b = rotatedSelBox(items.get(idx));
            if (b == null) continue;
            any = true;
            minx = Math.min(minx, b[0] - b[2]); maxx = Math.max(maxx, b[0] + b[2]);
            miny = Math.min(miny, b[1] - b[3]); maxy = Math.max(maxy, b[1] + b[3]);
        }
        return any ? new double[]{(minx + maxx) / 2, (miny + maxy) / 2, (maxx - minx) / 2, (maxy - miny) / 2} : null;
    }

    private double[] groupRotHandlePos() {
        double[] b = groupSelBox();
        return b == null ? null : new double[]{b[0], b[1] - b[3] - 18};
    }

    /** 拖动吸附候选：排除当前选中的全部元素，吸附阈值与旧版一致。 */
    private float snapMove(float v, boolean isX, java.util.Set<Integer> excluded) {
        float thr = 0.022f, best = v, bd = thr;
        boolean found = false;
        float[] fixed = isX ? new float[]{0.5f, 0.06f, 0.94f} : new float[]{0.5f, 0.07f, 0.93f};
        for (float c : fixed) if (Math.abs(v - c) <= bd) { bd = Math.abs(v - c); best = c; found = true; }
        for (int j = 0; j < items.size(); j++) {
            if (excluded.contains(j)) continue;
            Item o = items.get(j);
            float c0 = isX ? o.x : o.y;
            for (float c : new float[]{c0, 1f - c0}) {
                if (Math.abs(v - c) < bd) { bd = Math.abs(v - c); best = c; found = true; }
            }
        }
        if (found) {
            if (isX) { guideV = true; guideVx = best; } else { guideH = true; guideHy = best; }
        }
        return best;
    }

    /** 未旋转（图形本地坐标系）的屏幕像素顶点，供旋转态选中框绘制用 */
    private double[][] handlesRawOf(Item it) {
        List<double[]> out = new ArrayList<>();
        if (it.shape >= 0) {
            if ((it.shape == 3 || it.shape == 4) && it.circ != null) {
                float ccx = (it.circ[0] + it.circ[2]) / 2, ccy = (it.circ[1] + it.circ[3]) / 2;
                out.add(new double[]{px + it.circ[0] * pw, py + ccy * ph});
                out.add(new double[]{px + it.circ[2] * pw, py + ccy * ph});
                out.add(new double[]{px + ccx * pw, py + it.circ[1] * ph});
                out.add(new double[]{px + ccx * pw, py + it.circ[3] * ph});
            } else if (it.poly != null) {
                for (int i = 0; i + 1 < it.poly.length; i += 2) out.add(new double[]{px + it.poly[i] * pw, py + it.poly[i + 1] * ph});
            }
        }
        return out.toArray(new double[0][]);
    }

    /** 选中框（未旋转屏幕像素）：{中心x, 中心y, 半宽, 半高} */
    private double[] selBox(Item it) {
        if (it.shape >= 0) {
            double[][] hs = handlesRawOf(it);
            if (hs.length == 0) return null;
            double minx = 1e9, maxx = -1e9, miny = 1e9, maxy = -1e9;
            for (double[] h : hs) { minx = Math.min(minx, h[0]); maxx = Math.max(maxx, h[0]); miny = Math.min(miny, h[1]); maxy = Math.max(maxy, h[1]); }
            return new double[]{(minx + maxx) / 2.0, (miny + maxy) / 2.0, (maxx - minx) / 2.0 + 4, (maxy - miny) / 2.0 + 4};
        }
        float targetH = it.size * ph;
        int cx = Math.round(px + it.x * pw), cy = Math.round(py + it.y * ph);
        int bw;
        if (it.icon >= 0) {
            GantryIconLibrary.Icon ic = GantryIconLibrary.at(it.icon);
            bw = Math.max(10, Math.round(targetH * (ic == null ? 1f : (float) ic.w / Math.max(1, ic.h)) / 2f)) + 4;
        } else {
            float s = Math.max(0.25f, targetH / 9f);
            String txt = it.dyn >= 0 ? dynText(it.dyn) : (it.text == null ? "" : it.text);
            if (it.vertical && it.dyn < 0) {
                int maxCharW = 0;
                for (int k = 0; k < txt.length(); k++) maxCharW = Math.max(maxCharW, this.font.width(txt.substring(k, k + 1)));
                bw = Math.max(9, Math.round(maxCharW * s / 2f)) + 4;
                int n = Math.max(1, txt.length());
                return new double[]{cx, cy, bw, Math.max(10, Math.round(targetH * (1f + (n - 1) * 1.14f) / 2f)) + 4};
            }
            bw = Math.max(10, Math.round(this.font.width(txt) * s / 2f)) + 4;
        }
        int bh = Math.max(8, Math.round(targetH / 2f)) + 4;
        return new double[]{cx, cy, bw, bh};
    }

    /** 旋转手柄屏幕坐标：未旋转时在选中框上边中点上方 18px，随 rot 绕中心旋转 */
    private double[] rotHandlePos(Item it) {
        double[] b = selBox(it);
        double rad = Math.toRadians(it.rot), cs = Math.cos(rad), sn = Math.sin(rad);
        double dy = -(b[3] + 18);
        return new double[]{b[0] - dy * sn, b[1] + dy * cs};
    }

    /** 屏幕像素下的选中项顶点（供顶点拖动命中测试）：返回 [x,y] 数组 */
    private double[][] handlesOf(Item it) {
        List<double[]> out = new ArrayList<>();
        if (it.shape >= 0) {
            if ((it.shape == 3 || it.shape == 4) && it.circ != null) {
                float cx = (it.circ[0] + it.circ[2]) / 2, cy = (it.circ[1] + it.circ[3]) / 2;
                out.add(new double[]{px + it.circ[0] * pw, py + cy * ph});
                out.add(new double[]{px + it.circ[2] * pw, py + cy * ph});
                out.add(new double[]{px + cx * pw, py + it.circ[1] * ph});
                out.add(new double[]{px + cx * pw, py + it.circ[3] * ph});
            } else if (it.poly != null) {
                for (int i = 0; i + 1 < it.poly.length; i += 2) out.add(new double[]{px + it.poly[i] * pw, py + it.poly[i + 1] * ph});
            }
        }
        if (it.shape >= 0 && it.rot != 0f) {
            double ccx = px + it.x * pw, ccy = py + it.y * ph;
            double rad = Math.toRadians(it.rot), cs = Math.cos(rad), sn = Math.sin(rad);
            for (double[] pt : out) {
                double dx = pt[0] - ccx, dy = pt[1] - ccy;
                pt[0] = ccx + dx * cs - dy * sn;
                pt[1] = ccy + dx * sn + dy * cs;
            }
        }
        return out.toArray(new double[0][]);
    }

    /** 点是否落在某元素上（按包围盒 + 一点余量） */
    private boolean hitItem(Item it, float nx, float ny) {
        if (it.shape >= 0) {
            float[] bb = bboxOf(it);
            return nx >= bb[0] - 0.012f && nx <= bb[2] + 0.012f && ny >= bb[1] - 0.012f && ny <= bb[3] + 0.012f;
        }
        if (it.vertical && isTextItem(it)) {
            double[] b = selBox(it);
            if (b != null) {
                double sx = px + nx * pw - b[0], sy = py + ny * ph - b[1];
                if (it.rot != 0f) {
                    double rad = Math.toRadians(-it.rot), cs = Math.cos(rad), sn = Math.sin(rad);
                    double rx = sx * cs - sy * sn, ry = sx * sn + sy * cs;
                    sx = rx; sy = ry;
                }
                if (Math.abs(sx) <= b[2] + 1 && Math.abs(sy) <= b[3] + 1) return true;
            }
        }
        double dx = (it.x - nx) * aspect, dy = it.y - ny;
        double rad = Math.max(0.16, it.size * 0.95);
        return dx * dx + dy * dy < rad * rad;
    }

    /** 顶点坐标吸附：中线 / 安全边距 / 其他元素边界与中心 / 关于中线镜像 */
    private float snapCoord(float v, boolean isX, int skipIdx) {
        float thr = 0.02f, best = v, bd = thr, gv = 0; boolean found = false;
        float[] fixed = isX ? new float[]{0.5f, 0.06f, 0.94f} : new float[]{0.5f, 0.07f, 0.93f};
        for (float c : fixed) if (Math.abs(v - c) <= bd) { bd = Math.abs(v - c); best = c; found = true; gv = c; }
        for (int j = 0; j < items.size(); j++) {
            if (j == skipIdx) continue;
            Item o = items.get(j);
            float[] cs;
            if (o.shape >= 0) {
                float[] bb = bboxOf(o);
                cs = isX ? new float[]{bb[0], bb[2], (bb[0] + bb[2]) / 2f} : new float[]{bb[1], bb[3], (bb[1] + bb[3]) / 2f};
            } else {
                cs = new float[]{isX ? o.x : o.y};
            }
            for (float c0 : cs) for (float c : new float[]{c0, 1f - c0}) {
                if (Math.abs(v - c) < bd) { bd = Math.abs(v - c); best = c; found = true; gv = c; }
            }
        }
        if (found) { if (isX) { guideV = true; guideVx = gv; } else { guideH = true; guideHy = gv; } }
        return best;
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        boolean ctrl = Screen.hasControlDown();
        // 层级栏：点选并可以拖动重排
        {
            int ln = items.size();
            for (int r = 0; r < ln && r < layerRows(); r++) {
                int yy = layerY + r * layerRowH;
                if (mx >= layerX - 2 && mx < layerX + layerW && my >= yy && my < yy + layerRowH) {
                    int idx = ln - 1 - r;
                    if (ctrl) {
                        toggleSelection(idx);
                        layerDragFrom = layerDragTo = -1;
                        return true;
                    }
                    selectOnly(idx);
                    layerDragFrom = idx; layerDragTo = r;
                    syncControls();
                    return true;
                }
            }
        }
        // 弹出菜单
        if (popup != 0) {
            String[] names = popup == 1 ? SHAPE_NAMES : DYN_NAMES;
            for (int i = 0; i < names.length; i++) {
                int yy = popupY + i * 16;
                if (mx >= popupX && mx < popupX + 112 && my >= yy && my < yy + 16) {
                    if (popup == 1) addShape(i); else addDynamic(i);
                    popup = 0;
                    return true;
                }
            }
            popup = 0;
        }
        for (Btn b : btns) {
            if (b.visible && LupaiUi.hit(mx, my, b.x, b.y, b.w, b.h)) {
                b.act.run();
                return true;
            }
        }
        for (int i = 0; i < BG.length; i++) {
            int cx = chipX + i * (chipS + chipGap);
            if (LupaiUi.hit(mx, my, cx, chipY, chipS, chipS)) {
                pushUndo();
                if (lampMode) setBackgroundPhoto("");
                bg = i; previewDirty = true; return true;
            }
        }
        if (mx >= px && mx < px + pw && my >= py && my < py + ph) {
            ensureSelectionInitialized();
            double[] rh = selection.size() > 1 ? groupRotHandlePos()
                    : (validIndex(selected) ? rotHandlePos(items.get(selected)) : null);
            if (rh != null && Math.hypot(mx - rh[0], my - rh[1]) <= 10) {
                pushUndo();
                rotating = true;
                groupRotate = selection.size() > 1;
                rotStarts.clear();
                for (int idx : selection) if (validIndex(idx)) rotStarts.put(idx, TransformStart.of(items.get(idx)));
                if (groupRotate) {
                    double[] gb = groupSelBox();
                    rotCenterX = gb == null ? mx : gb[0];
                    rotCenterY = gb == null ? my : gb[1];
                } else {
                    Item selIt = items.get(selected);
                    rotCenterX = px + selIt.x * pw;
                    rotCenterY = py + selIt.y * ph;
                }
                rotStartAngle = Math.atan2(my - rotCenterY, mx - rotCenterX);
                rotStartRot = validIndex(selected) ? items.get(selected).rot : 0f;
                return true;
            }
            // 选中图形 → 先看顶点手柄
            if (selection.size() == 1 && validIndex(selected) && items.get(selected).shape >= 0) {
                double[][] hs = handlesOf(items.get(selected));
                for (int k = 0; k < hs.length; k++) {
                    if (Math.abs(mx - hs[k][0]) <= 6 && Math.abs(my - hs[k][1]) <= 6) {
                        vertexDrag = k;
                        pushUndo();
                        Item sit = items.get(selected);
                        vStartPoly = sit.poly == null ? null : sit.poly.clone();
                        vStartCirc = sit.circ == null ? null : sit.circ.clone();
                        return true;
                    }
                }
            }
            float nx = (float) ((mx - px) / pw), ny = (float) ((my - py) / ph);
            int best = -1;
            // 已选组优先：点击其中任一项都拖动整组；空白处再按层级选最上层元素
            for (int i = items.size() - 1; i >= 0; i--) {
                if (selection.contains(i) && hitItem(items.get(i), nx, ny)) { best = i; break; }
            }
            if (best < 0) {
                for (int i = items.size() - 1; i >= 0; i--) {
                    if (hitItem(items.get(i), nx, ny)) { best = i; break; }
                }
            }
            if (best >= 0) {
                if (ctrl) {
                    toggleSelection(best);
                    return true;
                }
                if (!selection.contains(best)) selectOnly(best);
                selected = best;
                ensureSelectionInitialized();
                syncControls();
                dragging = true;
                dragIdx = best;
                pressX = mx; pressY = my; moved = false;
                Item it = items.get(best);
                float ax, ay;
                if (it.shape >= 0) {
                    float[] bb = bboxOf(it);
                    ax = (bb[0] + bb[2]) / 2f;
                    ay = (bb[1] + bb[3]) / 2f;
                } else {
                    ax = it.x;
                    ay = it.y;
                }
                dragOffX = ax - nx;
                dragOffY = ay - ny;
                dragAnchorStartX = ax;
                dragAnchorStartY = ay;
                dragStarts.clear();
                for (int idx : selection) if (validIndex(idx)) dragStarts.put(idx, TransformStart.of(items.get(idx)));
                clearGuides();
                return true;
            }
        }
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        if (rotating && !rotStarts.isEmpty()) {
            double ang = Math.atan2(my - rotCenterY, mx - rotCenterX);
            double rawDeg = Math.toDegrees(ang - rotStartAngle);
            boolean snapEnabled = !Screen.hasShiftDown();
            float delta;
            if (rotStarts.size() == 1) {
                TransformStart only = rotStarts.values().iterator().next();
                float nr = snapEnabled ? Math.round((only.rot + (float) rawDeg) / 15f) * 15f : only.rot + (float) rawDeg;
                delta = nr - only.rot;
            } else {
                delta = snapEnabled ? Math.round((float) rawDeg / 15f) * 15f : (float) rawDeg;
            }
            double cs = Math.cos(Math.toRadians(delta)), sn = Math.sin(Math.toRadians(delta));
            for (Map.Entry<Integer, TransformStart> en : rotStarts.entrySet()) {
                int idx = en.getKey();
                if (!validIndex(idx)) continue;
                Item it = items.get(idx);
                TransformStart s = en.getValue();
                if (rotStarts.size() == 1) {
                    it.rot = normalizeDeg(s.rot + delta);
                    continue;
                }
                double sx = px + s.x * pw, sy = py + s.y * ph;
                double rx = rotCenterX + (sx - rotCenterX) * cs - (sy - rotCenterY) * sn;
                double ry = rotCenterY + (sx - rotCenterX) * sn + (sy - rotCenterY) * cs;
                float ddx = (float) ((rx - px) / pw - s.x), ddy = (float) ((ry - py) / ph - s.y);
                applyTranslation(it, s, ddx, ddy, normalizeDeg(s.rot + delta));
            }
            previewDirty = true;
            return true;
        }
        // 拖动图层行重排
        if (layerDragFrom >= 0) {
            int n = items.size();
            int r = (int) Math.round((my - layerY - layerRowH / 2.0) / layerRowH);
            layerDragTo = Math.max(0, Math.min(n - 1, r));
            return true;
        }
        // 选中后先超过 4px 才真正开始拖动（避免选中那一下被吸附/抖动瞬移）
        if (!dragging && vertexDrag < 0) return super.mouseDragged(mx, my, button, dx, dy);
        if (!moved) {
            if (Math.abs(mx - pressX) < 4 && Math.abs(my - pressY) < 4) return true;
            moved = true;
            pushUndo();
        }
        guideV = guideH = false;
        // 顶点拖动（图形可编辑顶点）
        if (vertexDrag >= 0 && selection.size() == 1 && validIndex(selected) && items.get(selected).shape >= 0) {
            Item it = items.get(selected);
            float nx = (float) Math.max(0.01, Math.min(0.99, (mx - px) / pw));
            float ny = (float) Math.max(0.01, Math.min(0.99, (my - py) / ph));
            if (it.rot != 0f) {
                double ccx = px + it.x * pw, ccy = py + it.y * ph;
                double sx = px + nx * pw, sy = py + ny * ph;
                double rad = Math.toRadians(-it.rot), cs = Math.cos(rad), sn = Math.sin(rad);
                double rx = (sx - ccx) * cs - (sy - ccy) * sn + ccx;
                double ry = (sx - ccx) * sn + (sy - ccy) * cs + ccy;
                nx = (float) Math.max(0.01, Math.min(0.99, (rx - px) / pw));
                ny = (float) Math.max(0.01, Math.min(0.99, (ry - py) / ph));
            }
            if (!Screen.hasShiftDown()) {
                nx = snapCoord(nx, true, selected);
                ny = snapCoord(ny, false, selected);
            } else {
                clearGuides();
            }
            if ((it.shape == 3 || it.shape == 4) && vStartCirc != null) {
                float[] c = vStartCirc.clone();
                switch (vertexDrag) {
                    case 0 -> c[0] = nx;
                    case 1 -> c[2] = nx;
                    case 2 -> c[1] = ny;
                    case 3 -> c[3] = ny;
                    default -> { }
                }
                if (c[0] > c[2]) { float t = c[0]; c[0] = c[2]; c[2] = t; }
                if (c[1] > c[3]) { float t = c[1]; c[1] = c[3]; c[3] = t; }
                it.circ = c;
            } else if (vStartPoly != null && it.poly != null && vStartPoly.length == it.poly.length) {
                int n = it.poly.length / 2;
                if (it.shape == 0 && n == 4) {
                    // 矩形：对角顶点不动 → 只改变长宽
                    int o = (vertexDrag + 2) % 4;
                    float ox = vStartPoly[o * 2], oy = vStartPoly[o * 2 + 1];
                    float x0 = Math.min(ox, nx), x1 = Math.max(ox, nx), y0 = Math.min(oy, ny), y1 = Math.max(oy, ny);
                    it.poly = new float[]{x0, y0, x1, y0, x1, y1, x0, y1};
                } else if (it.shape == 2 && n == 4) {
                    // 平行四边形：保持平行四边形（对角顶点 = 两邻点之和 − 被拖点）
                    int a = (vertexDrag + 1) % 4, b = (vertexDrag + 3) % 4, o = (vertexDrag + 2) % 4;
                    it.poly = vStartPoly.clone();
                    it.poly[vertexDrag * 2] = nx; it.poly[vertexDrag * 2 + 1] = ny;
                    it.poly[o * 2] = vStartPoly[a * 2] + vStartPoly[b * 2] - nx;
                    it.poly[o * 2 + 1] = vStartPoly[a * 2 + 1] + vStartPoly[b * 2 + 1] - ny;
                } else {
                    it.poly = vStartPoly.clone();
                    it.poly[vertexDrag * 2] = nx; it.poly[vertexDrag * 2 + 1] = ny;
                }
            } else {
                return true;
            }
            centerOf(it);
            previewDirty = true;
            return true;
        }
        if (dragging && dragIdx >= 0 && validIndex(dragIdx) && !dragStarts.isEmpty()) {
            float nx = Math.max(0.03f, Math.min(0.97f, (float) ((mx - px) / pw - dragOffX)));
            float ny = Math.max(0.04f, Math.min(0.96f, (float) ((my - py) / ph - dragOffY)));
            clearGuides();
            // Shift 临时关闭吸附；开启时排除整组，只让主锚点吸附参考线，其余成员保持相对位移。
            if (!Screen.hasShiftDown()) {
                nx = snapMove(nx, true, dragStarts.keySet());
                ny = snapMove(ny, false, dragStarts.keySet());
            }
            float ddx = nx - dragAnchorStartX, ddy = ny - dragAnchorStartY;
            for (Map.Entry<Integer, TransformStart> en : dragStarts.entrySet()) {
                int idx = en.getKey();
                if (!validIndex(idx)) continue;
                Item it = items.get(idx);
                TransformStart s = en.getValue();
                applyTranslation(it, s, ddx, ddy, s.rot);
            }
            previewDirty = true;
            return true;
        }
        return super.mouseDragged(mx, my, button, dx, dy);
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        if (rotating) { rotating = false; groupRotate = false; rotStarts.clear(); clearGuides(); return true; }
        if (layerDragFrom >= 0 && layerDragTo >= 0) {
            pushUndo();
            int n = items.size();
            int from = layerDragFrom;
            int toRow = Math.max(0, Math.min(n - 1, layerDragTo));
            int toIdx = n - 1 - toRow;
            Item it = items.remove(from);
            if (toIdx > items.size()) toIdx = items.size();
            items.add(toIdx, it);
            selectOnly(toIdx);
            previewDirty = true;
            syncControls();
        }
        layerDragFrom = -1; layerDragTo = -1; moved = false;
        dragging = false; dragIdx = -1; dragStarts.clear(); rotStarts.clear(); groupRotate = false;
        vertexDrag = -1; vStartPoly = null; vStartCirc = null; guideV = guideH = false;
        return super.mouseReleased(mx, my, button);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if ((modifiers & 2) != 0) {  // Ctrl
            if (keyCode == 67) { copySelected(); return true; }          // Ctrl+C
            if (keyCode == 88) { copySelected(); pushUndo(); delItem(); return true; }  // Ctrl+X
            if (keyCode == 86) { pasteClip(); return true; }            // Ctrl+V
            if (keyCode == 90) { undo(); return true; }                 // Ctrl+Z
            if (keyCode == 89) { redo(); return true; }                 // Ctrl+Y
        }
        if (keyCode == 261 && (textBox == null || !textBox.isFocused())) { delItem(); return true; }
        if (keyCode == 259 && textBox != null && textBox.isFocused() && !textEditSnap) { pushUndo(); textEditSnap = true; }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean charTyped(char codePoint, int modifiers) {
        if (textBox != null && textBox.isFocused() && !textEditSnap) {
            pushUndo();
            textEditSnap = true;
        }
        return super.charTyped(codePoint, modifiers);
    }

    // 绘制

    private void chip(GuiGraphics g, int x, int y, int s, int i, boolean sel, boolean hover) {
        LupaiUi.rr(g, x, y, x + s, y + s, 6, BG[i]);
        if (BG[i] == 0xFFFFFFFF) LupaiUi.outline(g, x, y, x + s, y + s, 6, 0x66FFFFFF);
        if (sel) {
            LupaiUi.rr(g, x - 2, y - 2, x + s + 2, y + s + 2, 7, 0xFFFFFFFF);
            LupaiUi.rr(g, x, y, x + s, y + s, 5, BG[i]);
        } else if (hover) {
            LupaiUi.outline(g, x - 1, y - 1, x + s + 1, y + s + 1, 6, 0x99FFFFFF);
        }
    }

    private static String layerLabel(Item it) {
        String s;
        if (it.shape >= 0) s = "图形 " + SHAPE_NAMES[Math.min(it.shape, SHAPE_NAMES.length - 1)];
        else if (it.dyn >= 0) s = "动态 " + DYN_NAMES[Math.min(it.dyn, DYN_NAMES.length - 1)];
        else if (it.icon >= 0) s = "图标 " + trunc(GantryIconLibrary.label(it.icon));
        else s = (it.vertical ? "竖排 " : "文字 ") + (it.text == null ? "" : it.text);
        return s.length() > 12 ? s.substring(0, 11) + "…" : s;
    }

    private static String trunc(String s) {
        if (s == null) return "";
        return s.length() > 5 ? s.substring(0, 5) + "…" : s;
    }

    private static int mixWhite(int c, float k) {
        int r = (c >> 16) & 0xFF, g2 = (c >> 8) & 0xFF, b = c & 0xFF;
        r = Math.round(r + (255 - r) * k); g2 = Math.round(g2 + (255 - g2) * k); b = Math.round(b + (255 - b) * k);
        return 0xFF000000 | (r << 16) | (g2 << 8) | b;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        if (cameraPreview) g.fill(0, 0, this.width, 28, 0x80101216);
        else g.fill(0, 0, this.width, this.height, 0xD8101012);
        if (cameraPreview && (lastCamW != this.width || lastCamH != this.height)) {
            lastCamW = this.width; lastCamH = this.height;
            updateRoadSignCamera();
        }
        float openT = Math.min(1f, (System.nanoTime() - openTimeNs) / 1_000_000_000f);
        float openEase = openT < .5f ? 4f * openT * openT * openT : 1f - (float) Math.pow(-2f * openT + 2f, 3) / 2f;
        g.drawString(this.font, lampMode ? "广告编辑" : "牌面编辑", 14, 13, 0xFFFFFF);
        if (!lampMode || width >= 560) g.drawString(this.font, "Ctrl+点击多选 · Shift 临时关闭吸附 · 拖动/旋转批量操作", 14 + this.font.width("牌面编辑") + 10, 17, LupaiUi.SUB);
        if (!cameraPreview) LupaiUi.rr(g, lx, ly, lx + lw, ly + lh, 12, LupaiUi.CARD);

        boolean hasDyn = false;
        for (Item it : items) if (it.dyn >= 0) { hasDyn = true; break; }
        if (hasDyn) {
            SignDataProvider.ensureLoaded();
            int tag = com.hzy.lupai.data.SignContent.cacheTag();
            if (tag != lastDynTag) { lastDynTag = tag; previewDirty = true; }
        }
        if (previewDirty) { previewDirty = false; updatePreviewTexture(); }
        if (cameraPreview) {
            LupaiUi.outline(g, px - 2, py - 2, px + pw + 2, py + ph + 2, 4, 0x8056717B);
        } else {
            LupaiUi.rr(g, px - 2, py - 2, px + pw + 2, py + ph + 2, 4, 0xFF1A1A1C);
        }
        if (!cameraPreview && previewId != null) {
            g.blit(previewId, px, py, pw, ph, 0f, 0f, previewW, previewH, previewW, previewH);
        }

        // 多选：每个成员画蓝色细框 + 橙色组选框/组旋转手柄；单选保留顶点手柄与旋转手柄
        if (selection.size() > 1) {
            for (int idx : selection) {
                if (!validIndex(idx)) continue;
                Item it = items.get(idx);
                double[] sb = selBox(it);
                if (sb == null) continue;
                g.pose().pushPose();
                if (it.rot != 0f) {
                    g.pose().translate(sb[0], sb[1], 0);
                    g.pose().mulPose(com.mojang.math.Axis.ZP.rotationDegrees(it.rot));
                    g.pose().translate(-sb[0], -sb[1], 0);
                }
                LupaiUi.outline(g, (int) Math.round(sb[0] - sb[2]), (int) Math.round(sb[1] - sb[3]),
                        (int) Math.round(sb[0] + sb[2]), (int) Math.round(sb[1] + sb[3]), 3, 0xFF58C8FF);
                g.pose().popPose();
            }
            double[] gb = groupSelBox();
            if (gb != null) {
                int gx0 = (int) Math.round(gb[0] - gb[2]), gx1 = (int) Math.round(gb[0] + gb[2]);
                int gy0 = (int) Math.round(gb[1] - gb[3]), gy1 = (int) Math.round(gb[1] + gb[3]);
                LupaiUi.outline(g, gx0, gy0, gx1, gy1, 3, 0xFFFF9F0A);
                int rhx = (int) Math.round(gb[0]), rhy = (int) Math.round(gb[1] - gb[3] - 18);
                g.fill(rhx - 1, gy0 - 2, rhx + 1, rhy, 0xFFFF9F0A);
                g.fill(rhx - 5, rhy - 5, rhx + 5, rhy + 5, 0xFFFF9F0A);
                g.fill(rhx - 2, rhy - 2, rhx + 2, rhy + 2, 0xFFFFFFFF);
                g.drawString(this.font, "已选 " + selection.size() + " 项", gx0, Math.max(py + 2, gy0 - 11), 0xFFFFC56B);
            }
        } else if (selected >= 0 && selected < items.size()) {
            Item it = items.get(selected);
            boolean isShape = it.shape >= 0, isIcon = it.icon >= 0;
            double[] sbx = selBox(it);
            if (sbx != null) {
                double cx0 = sbx[0], cy0 = sbx[1], bw0 = sbx[2], bh0 = sbx[3];
                g.pose().pushPose();
                if (it.rot != 0f) {
                    g.pose().translate(cx0, cy0, 0);
                    g.pose().mulPose(com.mojang.math.Axis.ZP.rotationDegrees(it.rot));
                    g.pose().translate(-cx0, -cy0, 0);
                }
                if (isShape) {
                    for (double[] h : handlesRawOf(it)) {
                        int hx = (int) Math.round(h[0]), hy = (int) Math.round(h[1]);
                        g.fill(hx - 3, hy - 3, hx + 3, hy + 3, 0xFFFF9F0A);
                        g.fill(hx - 1, hy - 1, hx + 1, hy + 1, 0xFFFFFFFF);
                    }
                }
                int bx0 = (int) Math.round(cx0 - bw0), bx1 = (int) Math.round(cx0 + bw0);
                int by0 = (int) Math.round(cy0 - bh0), by1 = (int) Math.round(cy0 + bh0);
                LupaiUi.outline(g, bx0, by0, bx1, by1, 3, 0xFFFF9F0A);
                int rhx = (int) Math.round(cx0), rhy = (int) Math.round(cy0 - bh0 - 18);
                g.fill(rhx - 1, by0 - 2, rhx + 1, rhy, 0xFFFF9F0A);
                g.fill(rhx - 5, rhy - 5, rhx + 5, rhy + 5, 0xFFFF9F0A);
                g.fill(rhx - 2, rhy - 2, rhx + 2, rhy + 2, 0xFFFFFFFF);
                g.pose().popPose();
            }
        }
        if (dragging && guideV) {
            int gx = Math.round(px + guideVx * pw);
            g.fill(gx - 1, py - 6, gx + 1, py + ph + 6, 0xFFFF9F0A);
        }
        if (dragging && guideH) {
            int gy = Math.round(py + guideHy * ph);
            g.fill(px - 6, gy - 1, px + pw + 6, gy + 1, 0xFFFF9F0A);
        }
        // 只让右侧悬浮窗口与控件滑动；世界预览与编辑选框保持静止对齐。
        g.pose().pushPose();
        g.pose().translate((1f - openEase) * (rw + 60f), 0f, 0f);
        LupaiUi.rr(g, rx, ry, rx + rw, ry + rh, 16, 0xEE141A22);
        LupaiUi.outline(g, rx, ry, rx + rw, ry + rh, 16, 0x8056717B);
        String footer;
        if (lampMode) footer = Math.round(1600 * aspect) + " × 1600 px";
        else if (roadSignMode) {
            int[] dim = boundedSize(1600, aspect);
            footer = "牌面 " + Math.round(pw) + "×" + Math.round(ph) + " px（导出 " + dim[0] + " × " + dim[1]
                    + " px）· " + BG_NAMES[bg];
        } else footer = "牌面 " + Math.round(pw) + "×" + Math.round(ph) + " px（导出 1600 宽）· " + BG_NAMES[bg] + (warn ? " · 底部警示" : "") + (warnTop ? " · 顶部警示" : "");
        g.drawString(this.font, footer, lx + 12, ly + lh - 13, LupaiUi.SUB);

        g.drawString(this.font, "属性", rx + 9, ry + 8, LupaiUi.TXT);
        for (int i = 0; i < BG.length; i++) {
            int cxx = chipX + i * (chipS + chipGap);
            chip(g, cxx, chipY, chipS, i, lampBackground == null && bg == i, LupaiUi.hit(mouseX, mouseY, cxx, chipY, chipS, chipS));
        }
        if ((!lampMode || chipY + chipS < ry + rh - 15) && selected >= 0 && selected < items.size()) {
            Item it = items.get(selected);
            String info = selection.size() > 1 ? "已选 " + selection.size() + " 项 · 拖动或旋转批量操作"
                    : "x " + Math.round(it.x * 100) + "%  y " + Math.round(it.y * 100) + "%";
            g.drawString(this.font, info, rx + 9, ry + rh - 13, LupaiUi.SUB);
        }
        if (!templateMsg.isEmpty()) {
            String m = templateMsg.length() > 20 ? templateMsg.substring(templateMsg.length() - 20) : templateMsg;
            if (lampMode) m = font.plainSubstrByWidth(m, rw - 18);
            g.drawString(this.font, m, rx + 9, ry + rh - 25, 0xFF8ED4FF);
        }
        // 元素层级栏（上面 = 顶层 / 后画 / 优先被选中）
        int ln = items.size();
        if (layerRows() > 0) g.drawString(this.font, "层级（上=顶层，可拖动）", layerX, layerY - 12, LupaiUi.SUB);
        for (int r = 0; r < ln && r < layerRows(); r++) {
            int idx = ln - 1 - r;
            int yy = layerY + r * layerRowH;
            boolean selr = selection.contains(idx);
            boolean hovr = LupaiUi.hit(mouseX, mouseY, layerX, yy, layerW, layerRowH);
            int lbg = (layerDragFrom >= 0 && idx == layerDragFrom) ? 0xFF8A5A00 : (selr ? 0xFF2F5E9E : (hovr ? LupaiUi.ELEV_HOVER : 0xFF262629));
            LupaiUi.rr(g, layerX, yy + 1, layerX + layerW, yy + layerRowH, 4, lbg);
            if (layerDragFrom >= 0 && r == layerDragTo && idx != layerDragFrom) LupaiUi.outline(g, layerX, yy + 1, layerX + layerW, yy + layerRowH, 4, 0xFFFF9F0A);
            g.drawString(this.font, layerLabel(items.get(idx)), layerX + 3, yy + 3, 0xFFFFFFFF);
        }
        for (Btn b : btns) {
            if (!b.visible) continue;
            boolean hov = LupaiUi.hit(mouseX, mouseY, b.x, b.y, b.w, b.h);
            boolean dis = (b == bDel && items.size() <= 1);
            if (b == bSave) {
                int c = BG[bg];
                if (hov) c = mixWhite(c, 0.18f);
                LupaiUi.rr(g, b.x, b.y, b.x + b.w, b.y + b.h, b.h / 2, c);
                if (BG[bg] == 0xFFFFFFFF) LupaiUi.outline(g, b.x, b.y, b.x + b.w, b.y + b.h, b.h / 2, 0x55FFFFFF);
            } else {
                LupaiUi.pillBg(g, b.x, b.y, b.w, b.h, hov, b.primary, !dis, b.danger);
            }
            String lab = b.label.get();
            if (lampMode) lab = font.plainSubstrByWidth(lab, b.w - 4);
            int tw = this.font.width(lab);
            int col = dis ? LupaiUi.SUB : (b == bSave ? fgColor() : (b.primary ? 0xFFFFFFFF : (b.danger ? 0xFFFF6961 : LupaiUi.TXT)));
            g.drawString(this.font, lab, b.x + (b.w - tw) / 2, b.y + (b.h - 8) / 2, col);
        }
        // 弹出菜单
        if (popup != 0) {
            String[] names = popup == 1 ? SHAPE_NAMES : DYN_NAMES;
            int h = names.length * 16;
            LupaiUi.rr(g, popupX - 2, popupY - 2, popupX + 116, popupY + h + 2, 6, 0xF0101418);
            for (int i = 0; i < names.length; i++) {
                int yy = popupY + i * 16;
                if (LupaiUi.hit(mouseX, mouseY, popupX, yy, 112, 16)) g.fill(popupX, yy, popupX + 112, yy + 16, 0x40FFFFFF);
                g.drawString(this.font, names[i], popupX + 5, yy + 4, 0xFFFFFFFF);
            }
        }
        super.render(g, mouseX, mouseY, partial);
        g.pose().popPose();
    }

    @Override public void removed() {
        // 进入图标库等子界面时保留相机和实时牌面，返回时只刷新界面不重播镜头。
        if (!childScreenOpen) {
            // 保存中先保留实时覆盖，等后台新牌面写完再撤，避免过渡期回退成占位/别的图。
            if (!saving || savingName == null) clearLiveForEditor();
            if (cameraPreview) CameraRig.leave();
        }
        if (lampMode && previewId != null) {
            Minecraft.getInstance().getTextureManager().release(previewId);
            previewId = null;
            previewTex = null;
        }
        super.removed();
    }

    private void save() {
        if (saving) return;
        saving = true;
        String name = null;
        try {
            name = "ppt_" + System.currentTimeMillis() + ".png";
            int W = roadSignMode ? boundedSize(1600, aspect)[0] : lampMode ? Math.round(1600 * aspect) : 1600;
            String data = serializeData();
            // 复用编辑时已渲染的预览图，避免退出瞬间主线程再跑一次大型 Java2D 绘制。
            BufferedImage img = lastPreviewImage != null ? lastPreviewImage : renderImage(W);
            Path out = PosterLibrary.dir().resolve(name);
            // 先局部登记占位：退出与新界面 init 立即进行，期间渲染器按名字可查且不触发全库 rescan。
            PosterLibrary.registerPending(name, out, img.getWidth(), img.getHeight());
            lastSavedBg = bg;
            if (onPick != null) onPick.accept(name);
            final String savedName = name;
            savingName = savedName;
            PENDING_LIVE_CLEAR.put(savedName, this::clearLiveForEditor);
            final Path savedOut = out;
            backToGantry();
            // 立即在低优先级后台线程用快速PNG档写盘，避免延迟写入在退出道路标牌界面时撞上渲染。
            SAVE_WRITER.execute(() -> writePosterFiles(savedName, savedOut, img, data));
        } catch (Throwable t) {
            saving = false;
            if (name != null) PosterLibrary.dropPending(name);
            Lupai.LOG.error("[lupai] 牌面编辑器保存失败", t);
        }
    }

    private static void writePosterFiles(String name, Path out, BufferedImage img, String data) {
        Path tmp = out.resolveSibling(out.getFileName().toString() + ".writing");
        try {
            try (java.io.OutputStream os = Files.newOutputStream(tmp)) {
                writePngFast(img, os);
            }
            Files.move(tmp, out, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            Files.writeString(dataPath(name), data, StandardCharsets.UTF_8);
        } catch (Throwable t) {
            try { Files.deleteIfExists(tmp); } catch (Throwable ignored) { }
            Lupai.LOG.warn("[lupai] 写牌面文件失败 {}: {}", name, t.toString());
            Minecraft.getInstance().execute(() -> {
                PosterLibrary.dropPending(name);
                Runnable clear = PENDING_LIVE_CLEAR.remove(name);
                if (clear != null) clear.run();
            });
            return;
        }
        Minecraft.getInstance().execute(() -> {
            PosterLibrary.finishPending(name);
            // 保留已上传的实时贴图作为当前显示，避免主线程重新解码 PNG/重烘模型造成卡顿；
            // 切世界或下次编辑再由渲染器的 live 生命周期清理/替换。
            PENDING_LIVE_CLEAR.remove(name);
            // 读整张 PNG 并分块发送放到后台，避免退出动画期间主线程掉帧。
            SAVE_WRITER.execute(() -> {
                try {
                com.hzy.lupai.net.PosterNet.ClientSync.uploadAll(List.of(name));
                } catch (Throwable t) {
                Lupai.LOG.warn("[lupai] 上传牌面图失败: {}", t.toString());
                }
            });
            Lupai.LOG.info("[lupai] 牌面编辑器已保存 {} → {}", name, out);
        });
    }

    private static void writePngFast(BufferedImage img, java.io.OutputStream os) throws java.io.IOException {
        java.util.Iterator<javax.imageio.ImageWriter> it = javax.imageio.ImageIO.getImageWritersByFormatName("png");
        if (!it.hasNext()) throw new java.io.IOException("PNG writer unavailable");
        javax.imageio.ImageWriter writer = it.next();
        try (javax.imageio.stream.ImageOutputStream ios = javax.imageio.ImageIO.createImageOutputStream(os)) {
            writer.setOutput(ios);
            javax.imageio.ImageWriteParam p = writer.getDefaultWriteParam();
            if (p.canWriteCompressed()) {
                p.setCompressionMode(javax.imageio.ImageWriteParam.MODE_EXPLICIT);
                p.setCompressionQuality(0.25f);
            }
            writer.write(null, new javax.imageio.IIOImage(img, null, null), p);
        } finally {
            writer.dispose();
        }
    }

    private void clearLiveForEditor() {
        if (previewKind == 1) RoadSignRenderer.clearLivePoster(gantryPos, roadSignSlot);
        else if (previewKind == 2) CityLampRenderer.clearLivePoster(gantryPos);
        else if (previewKind == 3) GantryRenderer.clearLivePoster(gantryPos, signSide);
        else if (previewKind == 4) SignRenderer.clearLivePosters(gantryPos);
    }

    private void backToGantry() {
        if (roadSignMode) {
            Minecraft.getInstance().setScreen(new RoadSignEditScreen(gantryPos, roadSignSlot));
            return;
        }
        if (lampMode) {
            Minecraft.getInstance().setScreen(null);
            return;
        }
        // 退出编辑器 → 回到龙门架编辑界面（真正退出世界由它的「完成」/Esc 的 CameraRig.leave 负责，另有客户端 tick 兜底）
        Minecraft.getInstance().setScreen(signMode ? new PosterSelectScreen(gantryPos, null, null, signSide) : new GantryEditScreen(gantryPos));
    }

    @Override
    public boolean isPauseScreen() { return false; }

    @Override
    public void onClose() {
        if (roadSignMode) {
            save();
            return;
        }
        if (lampMode) {
            Minecraft.getInstance().setScreen(null);
            PosterSelectScreen.openLamp(gantryPos);
            return;
        }
        // 意外退出（Esc/关闭界面）：自动保存当前牌面并回填槽位/路牌，不丢编辑
        save();
    }
}
