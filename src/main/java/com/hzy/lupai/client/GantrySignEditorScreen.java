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
import java.util.List;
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
    private static final String[] SHAPE_NAMES = {"矩形", "三角形", "平行四边形", "圆形"};
    private static final int[] SHAPE_COLORS = {0, 0xFF101010, 0xFFFFFFFF, 0xFFD7263D, 0xFF0054A6, 0xFF007A33, 0xFFFFC20E, 0xFFF36F21, 0xFF8E8E93};
    private static final String[] SHAPE_COLOR_NAMES = {"自动", "黑", "白", "红", "蓝", "绿", "黄", "橙", "灰"};
    private static final String[] DYN_NAMES = {"前方路名", "左侧路名", "右侧路名", "当前路名", "方向字"};
    private static final int[] TEXT_COLORS = {0, 0xFFFFFFFF, 0xFF101010, 0xFFD7263D, 0xFF0054A6, 0xFF007A33, 0xFFFFC20E, 0xFFF36F21};
    private static final String[] TEXT_COLOR_NAMES = {"自动", "白", "黑", "红", "蓝", "绿", "黄", "橙"};

    private static final class Item {
        String text = "";
        int icon = -1;      // >=0 图标库下标（仅当 shape<0 且 dyn<0）
        int shape = -1;     // >=0: 0 矩形 1 三角形 2 平行四边形 3 圆形
        int dyn = -1;       // >=0 动态文字种类
        int color = 0;   // 0 = 自动：文字/动态文字跟随边框色；图形在 addShape 里显式设默认色
        float x = 0.5f, y = 0.5f, size = 0.24f;
        float rot = 0f;       // 图标/基本图形旋转角度(度，顺时针)；手柄每次 +15
        float[] poly;       // 多边形（0..2）：绝对归一化坐标 [x0,y0,...]
        float[] circ;       // 圆形：绝对归一化包围盒 [x0,y0,x1,y1]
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
    private boolean lampMode;
    private BufferedImage lampBackground;
    private String lampBackgroundName = "";

    static GantrySignEditorScreen forLamp(BlockPos pos, float aspect, String name, Consumer<String> onPick) {
        var editor = new GantrySignEditorScreen(pos, aspect, name, onPick);
        editor.lampMode = true;
        return editor;
    }
    private final int signSide;
    private final float aspect;
    private final String initialName;
    private final Consumer<String> onPick;
    private final List<Item> items = new ArrayList<>();
    private final List<Btn> btns = new ArrayList<>();
    private int bg = 0;
    private String fontFamily = "";
    private boolean warn = false;
    private int selected = 0;
    private boolean loaded = false;

    private int lx, ly, lw, lh, rx, ry, rw, rh;
    private int px, py, pw, ph;
    private int chipX, chipY, chipS, chipGap;
    private EditBox textBox;
    private Btn bSave, bCancel, bDel, bAddShape, bAddDyn, bColor, bWarn;

    private boolean dragging;
    private boolean rotating;
    private double rotCenterX, rotCenterY, rotStartAngle;
    private float rotStartRot;
    private int dragIdx = -1;
    private double dragOffX, dragOffY;
    private int vertexDrag = -1;
    private double pressX, pressY;
    private boolean moved;
    private float[] vStartPoly, vStartCirc;
    private int layerDragFrom = -1, layerDragTo = -1;
    private int layerX, layerY, layerW, layerRowH = 13;
    private boolean guideV, guideH;
    private float guideVx, guideHy;
    private String templateMsg = "";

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

    public GantrySignEditorScreen(BlockPos gantryPos, float aspect, String currentName, Consumer<String> onPick) {
        this(gantryPos, aspect, currentName, onPick, false);
    }

    public GantrySignEditorScreen(BlockPos gantryPos, float aspect, String currentName, Consumer<String> onPick, boolean signMode) {
        this(gantryPos, aspect, currentName, onPick, signMode, 0);
    }

    public GantrySignEditorScreen(BlockPos gantryPos, float aspect, String currentName, Consumer<String> onPick, boolean signMode, int signSide) {
        super(Component.literal("牌面编辑器"));
        this.gantryPos = gantryPos;
        this.signMode = signMode;
        this.signSide = signSide == 1 ? 1 : 0;
        this.aspect = Math.max(0.5f, aspect);
        this.initialName = currentName == null ? "" : currentName;
        this.onPick = onPick;
    }

    private static boolean lightBg(int b) { return b == 0 || b == 1 || b == 5; }
    private int fgColor() { return lightBg(bg) ? FG_LIGHT : FG_DARK; }

    // 数据

    private Path dataFile(String pngName) {
        String base = pngName.endsWith(".png") ? pngName.substring(0, pngName.length() - 4) : pngName;
        return PosterLibrary.dir().resolve(base + ".lupai.txt");
    }

    private static final class Loaded {
        String background = "";
        int bg = 0; String font = ""; boolean warn = false; List<Item> items = new ArrayList<>();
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
                    }
                    case "T" -> {
                        if (a.length < 5) break;
                        Item it = new Item();
                        it.x = Float.parseFloat(a[1]); it.y = Float.parseFloat(a[2]); it.size = Float.parseFloat(a[3]);
                        it.text = a[4];
                        if (a.length >= 6) { try { it.color = Integer.parseInt(a[5]); } catch (Throwable ignored) { } }
                        ld.items.add(it);
                    }
                    case "I" -> {
                        if (a.length < 5) break;
                        Item it = new Item();
                        it.x = Float.parseFloat(a[1]); it.y = Float.parseFloat(a[2]); it.size = Float.parseFloat(a[3]);
                        it.icon = Math.max(0, Math.min(GantryIconLibrary.size() - 1, Integer.parseInt(a[4])));
                        if (a.length >= 6) { try { it.rot = Float.parseFloat(a[5]); } catch (Throwable ignored) { } }
                        ld.items.add(it);
                    }
                    case "D" -> {
                        if (a.length < 5) break;
                        Item it = new Item();
                        it.x = Float.parseFloat(a[1]); it.y = Float.parseFloat(a[2]); it.size = Float.parseFloat(a[3]);
                        it.dyn = Math.max(0, Integer.parseInt(a[4]));
                        if (a.length >= 6) { try { it.color = Integer.parseInt(a[5]); } catch (Throwable ignored) { } }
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
            bg = ld.bg; fontFamily = ld.font; warn = ld.warn;
            items.clear(); items.addAll(ld.items);
        } else {
            Item it = new Item(); it.text = "新文字"; it.x = 0.5f; it.y = 0.40f; it.size = lampMode ? .105f : .22f;
            items.add(it);
        }
        if (lampMode) setBackgroundPhoto(got ? ld.background : initialName);
        selected = Math.max(0, Math.min(selected, items.size() - 1));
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
        sb.append("L\t").append(bg).append('\t').append(fontFamily).append('\t').append(warn ? 1 : 0).append('\n');
        for (Item it : items) {
            if (it.shape >= 0) {
                if (it.shape == 3 && it.circ != null) {
                    sb.append("C\t0x").append(Integer.toHexString(it.color)).append('\t')
                            .append(it.circ[0]).append('\t').append(it.circ[1]).append('\t').append(it.circ[2]).append('\t').append(it.circ[3]).append('\t').append(it.rot).append('\n');
                } else if (it.poly != null) {
                    sb.append("S\t").append(it.shape).append("\t0x").append(Integer.toHexString(it.color)).append('\t').append(it.poly.length / 2);
                    for (float v : it.poly) sb.append('\t').append(v);
                    sb.append('\t').append(it.rot);
                    sb.append('\n');
                }
            } else if (it.dyn >= 0) {
                sb.append("D\t").append(it.x).append('\t').append(it.y).append('\t').append(it.size).append('\t').append(it.dyn).append('\t').append(it.color).append('\n');
            } else if (it.icon >= 0) {
                sb.append("I\t").append(it.x).append('\t').append(it.y).append('\t').append(it.size).append('\t').append(it.icon).append('\t').append(it.rot).append('\n');
            } else {
                String txt = it.text == null ? "" : it.text.replace("\t", " ").replace("\n", " ");
                sb.append("T\t").append(it.x).append('\t').append(it.y).append('\t').append(it.size).append('\t').append(txt).append('\t').append(it.color).append('\n');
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
            } else if (it.poly != null) {
                sb.append("S\t").append(it.shape).append("\t0x").append(Integer.toHexString(it.color)).append('\t').append(it.poly.length / 2);
                for (float v : it.poly) sb.append('\t').append(v);
                sb.append('\t').append(it.rot);
                sb.append('\n');
            }
        } else if (it.dyn >= 0) {
            sb.append("D\t").append(it.x).append('\t').append(it.y).append('\t').append(it.size).append('\t').append(it.dyn).append('\t').append(it.color).append('\n');
        } else if (it.icon >= 0) {
            sb.append("I\t").append(it.x).append('\t').append(it.y).append('\t').append(it.size).append('\t').append(it.icon).append('\t').append(it.rot).append('\n');
        } else {
            String txt = it.text == null ? "" : it.text.replace("\t", " ").replace("\n", " ");
            sb.append("T\t").append(it.x).append('\t').append(it.y).append('\t').append(it.size).append('\t').append(txt).append('\t').append(it.color).append('\n');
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
            bg = ld.bg; fontFamily = ld.font; warn = ld.warn;
            selected = Math.max(0, Math.min(selected, items.size() - 1));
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
                if (it.shape == 3 && it.circ != null) {
                    it.circ[0] += 0.03f; it.circ[2] += 0.03f; it.circ[1] += 0.03f; it.circ[3] += 0.03f;
                } else if (it.poly != null) {
                    for (int i = 0; i + 1 < it.poly.length; i += 2) { it.poly[i] += 0.03f; it.poly[i + 1] += 0.03f; }
                }
                centerOf(it);
            } else {
                it.x += 0.03f; it.y += 0.03f;
            }
            items.add(it);
            selected = items.size() - 1;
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
        if (it.shape == 3 && it.circ != null) {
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
        if (it.shape == 3 && it.circ != null) return new float[]{it.circ[0], it.circ[1], it.circ[2], it.circ[3]};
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
        if (type == 3) {
            it.circ = new float[]{x - w / 2, y - h / 2, x + w / 2, y + h / 2};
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
        selected = items.size() - 1;
        previewDirty = true;
        syncControls();
    }

    private void addDynamic(int kind) {
        pushUndo();
        Item it = new Item();
        it.dyn = kind; it.x = 0.5f; it.y = 0.5f; it.size = 0.20f;
        items.add(it);
        selected = items.size() - 1;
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
        int bw = 13;   // 固定边框宽度：不随牌面大小缩放，统一取最宽时的宽度（原 1600 宽导出 0.008*1600≈13）
        int m = Math.max(1, Math.round(W * 0.004f)) + Math.max(3, Math.round(W * 0.006f));
        int rr = Math.round(W * 0.024f);
        g.setColor(fg);
        g.setStroke(new java.awt.BasicStroke(bw, java.awt.BasicStroke.CAP_ROUND, java.awt.BasicStroke.JOIN_ROUND));
        if (!lampMode) g.drawRoundRect(m + bw / 2, m + bw / 2, W - bw - 2 * m, H - bw - 2 * m, rr, rr);

        if (!lampMode && warn) {
            // 出口警示区：底部 1/4 亮黄，黄色一直铺到牌面外框外沿，黑色外框盖在黄区外沿并与牌面原边框相接
            int y0 = Math.round(H * 0.75f);
            g.setColor(new java.awt.Color(0xFFFF00));
            g.fillRect(0, y0, W, H - y0);   // 黄色铺到牌面最外缘（到画布边缘），黑色外框再压在黄区外沿
            java.awt.Shape oldClipW = g.getClip();
            g.clipRect(0, y0, W, H - y0);
            g.setColor(java.awt.Color.BLACK);
            g.setStroke(new java.awt.BasicStroke(bw, java.awt.BasicStroke.CAP_ROUND, java.awt.BasicStroke.JOIN_ROUND));
            g.drawRoundRect(m + bw / 2, m + bw / 2, W - bw - 2 * m, H - bw - 2 * m, rr, rr);
            g.setClip(oldClipW);
        }

        // 所有添加的元素都裁剪到边框内（不越出图形边框）
        java.awt.Shape oldClip = g.getClip();
        g.clipRect(m + bw, m + bw, Math.max(1, W - 2 * (m + bw)), Math.max(1, H - 2 * (m + bw)));

        for (Item it : items) {
            if (it.shape >= 0) {
                g.setColor(new java.awt.Color(it.color == 0 ? fgColor() : it.color, true));   // 0=自动跟随边框色
                java.awt.geom.AffineTransform oldAt0 = null;
                if (it.rot != 0f) { oldAt0 = g.getTransform(); g.rotate(Math.toRadians(it.rot), it.x * W, it.y * H); }
                if (it.shape == 3 && it.circ != null) {
                    double x0 = it.circ[0] * W, y0 = it.circ[1] * H, x1 = it.circ[2] * W, y1 = it.circ[3] * H;
                    g.fill(new java.awt.geom.Ellipse2D.Double(Math.min(x0, x1), Math.min(y0, y1), Math.abs(x1 - x0), Math.abs(y1 - y0)));
                } else if (it.poly != null && it.poly.length >= 6) {
                    java.awt.Polygon pg = new java.awt.Polygon();
                    for (int i = 0; i + 1 < it.poly.length; i += 2) pg.addPoint(Math.round(it.poly[i] * W), Math.round(it.poly[i + 1] * H));
                    g.fillPolygon(pg);
                }
                if (oldAt0 != null) g.setTransform(oldAt0);
            } else if (it.icon >= 0) {
                BufferedImage icon = GantryIconLibrary.image(it.icon);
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
                float pxs = (float) (it.size * H);
                java.awt.Font f = SignDataProvider.fontFor(fontFamily).deriveFont(pxs);
                java.awt.Font fb = SignDataProvider.bTypeFont();
                java.awt.Font fn = fb != null ? fb.deriveFont(pxs) : f.deriveFont(java.awt.Font.BOLD);
                java.awt.FontMetrics fm = g.getFontMetrics(f);
                float baseY = it.y * H + (fm.getAscent() - fm.getDescent()) / 2f;
                java.awt.Color tcol = it.color == 0 ? fg : new java.awt.Color(it.color, true);
                drawMixedText(g, txt, f, fn, W, it, tcol, baseY, pxs);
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
            int W = lampMode ? Math.round(768 * aspect) : PREVIEW_W, H = Math.round(W / aspect);
            BufferedImage img = renderImage(W);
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

    // 界面布局

    private Btn addBtn(int x, int y, int w, int h, Supplier<String> label, Runnable act) {
        Btn b = new Btn(x, y, w, h, label, act);
        btns.add(b);
        return b;
    }

    @Override
    protected void init() {
        btns.clear();
        popup = 0;
        if (!loaded) load();
        previewDirty = true;
        int m = 14, top = 44;
        int contentH = this.height - top - m;
        lw = Math.round((this.width - 2 * m - 12) * 0.74f);
        if (lampMode) lw = this.width - 2 * m - 12 - Math.min(220, Math.max(156, this.width / 3));
        lh = contentH;
        lx = m; ly = top;
        rx = lx + lw + 12; ry = top; rw = Math.max(96, this.width - rx - m); rh = contentH;

        int pad = 12;
        int availW = lw - pad * 2, availH = lh - pad * 2 - 16;
        pw = Math.max(lampMode ? 1 : 100, Math.min(availW, Math.round(availH * aspect)));
        ph = Math.round(pw / aspect);
        px = lx + (lw - pw) / 2;
        py = ly + (lh - ph) / 2 - 4;

        int sx = rx + 9, sw = Math.max(80, rw - 18);
        int y = ry + 26;
        addBtn(sx, y, sw, 18, this::fontBtnText, () -> Minecraft.getInstance().setScreen(
                new FontPickScreen(this, fontFamily, fam -> fontFamily = fam == null ? "" : fam)));
        y += 22;
        addBtn(sx, y, (sw - 5) / 2, 18, () -> "缩小−", () -> stepSize(-1f));
        addBtn(sx + (sw - 5) / 2 + 5, y, (sw - 5) / 2, 18, () -> "放大＋", () -> stepSize(1f));
        y += 22;
        addBtn(sx, y, sw, 18, () -> "＋ 文字", () -> addItem(false));
        y += 22;
        bAddDyn = addBtn(sx, y, sw, 18, () -> "＋ 动态文字", () -> openPopup(2));
        y += 22;
        bAddShape = addBtn(sx, y, sw, 18, () -> "＋ 基本图形", () -> openPopup(1));
        y += 22;
        bColor = addBtn(sx, y, sw, 18, this::colorBtnText, this::cycleColorBtn);
        y += 22;
        addBtn(sx, y, sw, 18, () -> "＋ 图标…", this::openIconPicker);
        y += 22;
        bDel = addBtn(sx, y, sw, 18, () -> "删除所选", this::delItem);
        bDel.danger = true;
        y += 22;
        bWarn = addBtn(sx, y, sw, 18, () -> "出口警示：" + (warn ? "开" : "关"), () -> { warn = !warn; previewDirty = true; });
        y += 26;
        if (lampMode) {
            bWarn.visible = bAddDyn.visible = false;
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

    private String fontBtnText() {
        if (FontLibrary.isBuiltin(fontFamily)) return "字体：交通体";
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
        if (it.icon < 0) return textColorText();
        return "颜色";
    }

    private void cycleColorBtn() {
        if (selected < 0 || selected >= items.size()) return;
        Item it = items.get(selected);
        if (it.shape >= 0) cycleShapeColor(); else cycleTextColor();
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
            if (it.shape == 3 && it.circ != null) {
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

    private void addItem(boolean icon) {
        pushUndo();
        Item it = new Item();
        it.x = 0.5f; it.y = 0.5f; it.size = lampMode ? .105f : 0.2f;
        it.text = "新文字";
        items.add(it);
        selected = items.size() - 1;
        previewDirty = true;
        syncControls();
    }

    private void openIconPicker() {
        Minecraft.getInstance().setScreen(new GantryIconPickerScreen(this, lib -> {
            Item it = new Item();
            it.icon = lib; it.x = 0.5f; it.y = 0.5f; it.size = 0.26f;
            items.add(it);
            selected = items.size() - 1;
            previewDirty = true;
            syncControls();
        }));
    }

    private void delItem() {
        pushUndo();
        if (items.size() > 1 && selected >= 0 && selected < items.size()) {
            items.remove(selected);
            selected = Math.max(0, selected - 1);
            previewDirty = true;
            syncControls();
        }
    }

    private void syncControls() {
        if (textBox == null) return;
        boolean has = selected >= 0 && selected < items.size();
        Item it = has ? items.get(selected) : null;
        boolean isText = isTextItem(it);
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
        if (bColor != null) bColor.visible = it != null && (it.shape >= 0 || it.icon < 0);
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
        Minecraft.getInstance().setScreen(new GantryTemplateNameScreen(this, "模板_" + System.currentTimeMillis() % 100000, name -> {
            try {
                String fn = name.replaceAll("[\\\\/:*?\"<>|]", "_");
                if (fn.endsWith(".lupai.txt")) fn = fn.substring(0, fn.length() - 10);
                fn = fn + ".lupai.txt";
                Files.writeString(templateDir().resolve(fn), serializeData(), StandardCharsets.UTF_8);
                templateMsg = "已存模板 " + fn;
            } catch (Throwable t) {
                templateMsg = "存模板失败: " + t;
            }
        }));
    }

    private void openTemplateBrowser() {
        Minecraft.getInstance().setScreen(new GantryTemplateBrowserScreen(this, templateDir(), this::loadTemplateFrom));
    }

    private void loadTemplateFrom(Path f) {
        try {
            Loaded ld = new Loaded();
            parseInto(ld, Files.readAllLines(f, StandardCharsets.UTF_8));
            if (!ld.items.isEmpty()) {
                if (lampMode) setBackgroundPhoto(ld.background);
                items.clear(); items.addAll(ld.items);
                bg = ld.bg; fontFamily = ld.font; warn = ld.warn;
                selected = 0;
                previewDirty = true;
                templateMsg = "已读取模板 " + f.getFileName();
                syncControls();
            } else {
                templateMsg = "模板是空的";
            }
        } catch (Throwable t) {
            templateMsg = "读模板失败: " + t;
        }
    }

    // 交互

    /** 未旋转（图形本地坐标系）的屏幕像素顶点，供旋转态选中框绘制用 */
    private double[][] handlesRawOf(Item it) {
        List<double[]> out = new ArrayList<>();
        if (it.shape >= 0) {
            if (it.shape == 3 && it.circ != null) {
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
            if (it.shape == 3 && it.circ != null) {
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
        // 层级栏：点选并可以拖动重排
        {
            int ln = items.size();
            for (int r = 0; r < ln && r < layerRows(); r++) {
                int yy = layerY + r * layerRowH;
                if (mx >= layerX - 2 && mx < layerX + layerW && my >= yy && my < yy + layerRowH) {
                    int idx = ln - 1 - r;
                    selected = idx;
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
            if (selected >= 0 && selected < items.size()) {
                Item selIt = items.get(selected);
                if (selIt.shape >= 0 || selIt.icon >= 0) {
                    double[] rh = rotHandlePos(selIt);
                    if (Math.hypot(mx - rh[0], my - rh[1]) <= 10) {
                        pushUndo();
                        rotating = true;
                        rotCenterX = px + selIt.x * pw;
                        rotCenterY = py + selIt.y * ph;
                        rotStartAngle = Math.atan2(my - rotCenterY, mx - rotCenterX);
                        rotStartRot = selIt.rot;
                        return true;
                    }
                }
            }
            // 选中图形 → 先看顶点手柄
            if (selected >= 0 && selected < items.size() && items.get(selected).shape >= 0) {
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
            // 优先：已选中的元素（只要沾边就还是它）；否则从最上层（列表末尾）往下找第一个命中的
            if (selected >= 0 && selected < items.size() && hitItem(items.get(selected), nx, ny)) {
                best = selected;
            } else {
                for (int i = items.size() - 1; i >= 0; i--) {
                    if (hitItem(items.get(i), nx, ny)) { best = i; break; }
                }
            }
            if (best >= 0) {
                selected = best;
                syncControls();
                dragging = true;
                dragIdx = best;
                pressX = mx; pressY = my; moved = false;
                Item it = items.get(best);
                if (it.shape >= 0) {
                    float[] bb = bboxOf(it);
                    dragOffX = ((bb[0] + bb[2]) / 2) - nx;
                    dragOffY = ((bb[1] + bb[3]) / 2) - ny;
                } else {
                    dragOffX = it.x - nx;
                    dragOffY = it.y - ny;
                }
                return true;
            }
        }
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        if (rotating && selected >= 0 && selected < items.size()) {
            Item it = items.get(selected);
            double ang = Math.atan2(my - rotCenterY, mx - rotCenterX);
            float deg = (float) Math.toDegrees(ang - rotStartAngle);
            float nr = Math.round((rotStartRot + deg) / 15f) * 15f;
            it.rot = ((nr % 360f) + 360f) % 360f;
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
        if (!moved) {
            if (Math.abs(mx - pressX) < 4 && Math.abs(my - pressY) < 4) return true;
            moved = true;
            pushUndo();
        }
        guideV = guideH = false;
        // 顶点拖动（图形可编辑顶点）
        if (vertexDrag >= 0 && selected >= 0 && selected < items.size() && items.get(selected).shape >= 0) {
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
            nx = snapCoord(nx, true, selected);
            ny = snapCoord(ny, false, selected);
            if (it.shape == 3 && vStartCirc != null) {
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
        if (dragging && dragIdx >= 0 && dragIdx < items.size()) {
            Item it = items.get(dragIdx);
            float nx = (float) ((mx - px) / pw - dragOffX);
            float ny = (float) ((my - py) / ph - dragOffY);
            nx = Math.max(0.03f, Math.min(0.97f, nx));
            ny = Math.max(0.04f, Math.min(0.96f, ny));
            // PPT 式智能参考线吸附：牌面中线 / 安全边距 / 与其它元素同轴对齐 / 关于牌面中线镜像对称
            float thr = 0.022f;
            guideV = guideH = false;
            float bx = nx, bd = thr;
            if (Math.abs(nx - 0.5f) <= bd) { bd = Math.abs(nx - 0.5f); bx = 0.5f; guideV = true; guideVx = 0.5f; }
            for (float c : new float[]{0.06f, 0.94f}) {
                if (Math.abs(nx - c) < bd) { bd = Math.abs(nx - c); bx = c; guideV = true; guideVx = c; }
            }
            for (int j = 0; j < items.size(); j++) {
                if (j == dragIdx) continue;
                float ox = items.get(j).x;
                for (float c : new float[]{ox, 1f - ox}) {
                    if (Math.abs(nx - c) < bd) { bd = Math.abs(nx - c); bx = c; guideV = true; guideVx = c; }
                }
            }
            float byy = ny; bd = thr;
            if (Math.abs(ny - 0.5f) <= bd) { bd = Math.abs(ny - 0.5f); byy = 0.5f; guideH = true; guideHy = 0.5f; }
            for (float c : new float[]{0.07f, 0.93f}) {
                if (Math.abs(ny - c) < bd) { bd = Math.abs(ny - c); byy = c; guideH = true; guideHy = c; }
            }
            for (int j = 0; j < items.size(); j++) {
                if (j == dragIdx) continue;
                float oy = items.get(j).y;
                for (float c : new float[]{oy, 1f - oy}) {
                    if (Math.abs(ny - c) < bd) { bd = Math.abs(ny - c); byy = c; guideH = true; guideHy = c; }
                }
            }
            if (it.shape >= 0) {
                float ddx = bx - it.x, ddy = byy - it.y;
                if (it.shape == 3 && it.circ != null) {
                    it.circ[0] += ddx; it.circ[2] += ddx; it.circ[1] += ddy; it.circ[3] += ddy;
                } else if (it.poly != null) {
                    for (int i = 0; i + 1 < it.poly.length; i += 2) { it.poly[i] += ddx; it.poly[i + 1] += ddy; }
                }
            }
            it.x = bx; it.y = byy;
            previewDirty = true;
            return true;
        }
        return super.mouseDragged(mx, my, button, dx, dy);
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        if (rotating) { rotating = false; return true; }
        if (layerDragFrom >= 0 && layerDragTo >= 0) {
            pushUndo();
            int n = items.size();
            int from = layerDragFrom;
            int toRow = Math.max(0, Math.min(n - 1, layerDragTo));
            int toIdx = n - 1 - toRow;
            Item it = items.remove(from);
            if (toIdx > items.size()) toIdx = items.size();
            items.add(toIdx, it);
            selected = toIdx;
            previewDirty = true;
            syncControls();
        }
        layerDragFrom = -1; layerDragTo = -1; moved = false;
        dragging = false; dragIdx = -1; vertexDrag = -1; vStartPoly = null; vStartCirc = null; guideV = guideH = false;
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
        else s = "文字 " + (it.text == null ? "" : it.text);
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
        g.fill(0, 0, this.width, this.height, 0xD8101012);
        g.drawString(this.font, lampMode ? "广告编辑" : "牌面编辑", 14, 13, 0xFFFFFF);
        if (!lampMode || width >= 560) g.drawString(this.font, "单击文字直接改 · 拖动吸附 · 图形可拖顶点 · Del 删除", 14 + this.font.width("牌面编辑") + 10, 17, LupaiUi.SUB);
        LupaiUi.rr(g, lx, ly, lx + lw, ly + lh, 12, LupaiUi.CARD);

        if (previewDirty) { previewDirty = false; updatePreviewTexture(); }
        LupaiUi.rr(g, px - 2, py - 2, px + pw + 2, py + ph + 2, 4, 0xFF1A1A1C);
        if (previewId != null) {
            g.blit(previewId, px, py, pw, ph, 0f, 0f, previewW, previewH, previewW, previewH);
        }

        // 选中项轮廓 + 图形顶点手柄：整组（选框/手柄/旋转手柄）随图形绕中心一起旋转
        if (selected >= 0 && selected < items.size()) {
            Item it = items.get(selected);
            boolean isShape = it.shape >= 0, isIcon = it.icon >= 0;
            double[] sbx = selBox(it);
            if (sbx != null) {
                double cx0 = sbx[0], cy0 = sbx[1], bw0 = sbx[2], bh0 = sbx[3];
                g.pose().pushPose();
                if ((isShape || isIcon) && it.rot != 0f) {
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
                if (isShape || isIcon) {
                    int rhx = (int) Math.round(cx0), rhy = (int) Math.round(cy0 - bh0 - 18);
                    g.fill(rhx - 1, by0 - 2, rhx + 1, rhy, 0xFFFF9F0A);
                    g.fill(rhx - 5, rhy - 5, rhx + 5, rhy + 5, 0xFFFF9F0A);
                    g.fill(rhx - 2, rhy - 2, rhx + 2, rhy + 2, 0xFFFFFFFF);
                }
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
        g.drawString(this.font, lampMode ? Math.round(1600 * aspect) + " × 1600 px" : "牌面 " + Math.round(pw) + "×" + Math.round(ph) + " px（导出 1600 宽）· " + BG_NAMES[bg] + (warn ? " · 出口警示" : ""), lx + 12, ly + lh - 13, LupaiUi.SUB);

        LupaiUi.rr(g, rx, ry, rx + rw, ry + rh, 12, LupaiUi.CARD);
        g.drawString(this.font, "属性", rx + 9, ry + 8, LupaiUi.TXT);
        for (int i = 0; i < BG.length; i++) {
            int cxx = chipX + i * (chipS + chipGap);
            chip(g, cxx, chipY, chipS, i, lampBackground == null && bg == i, LupaiUi.hit(mouseX, mouseY, cxx, chipY, chipS, chipS));
        }
        if ((!lampMode || chipY + chipS < ry + rh - 15) && selected >= 0 && selected < items.size()) {
            Item it = items.get(selected);
            String info = "x " + Math.round(it.x * 100) + "%  y " + Math.round(it.y * 100) + "%";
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
            boolean selr = idx == selected;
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
    }

    @Override public void removed() {
        if (lampMode && previewId != null) {
            Minecraft.getInstance().getTextureManager().release(previewId);
            previewId = null;
            previewTex = null;
        }
        super.removed();
    }

    private void save() {
        try {
            String name = "ppt_" + System.currentTimeMillis() + ".png";
            BufferedImage img = renderImage(lampMode ? Math.round(1600 * aspect) : 1600);
            Path out = PosterLibrary.dir().resolve(name);
            javax.imageio.ImageIO.write(img, "png", out.toFile());
            saveData(name);
            try {
                com.hzy.lupai.net.PosterNet.ClientSync.uploadAll(List.of(name));
            } catch (Throwable t) {
                Lupai.LOG.warn("[lupai] 上传牌面图失败: {}", t.toString());
            }
            if (onPick != null) onPick.accept(name);
            Lupai.LOG.info("[lupai] 牌面编辑器已保存 {} → {}", name, out);
            backToGantry();
        } catch (Throwable t) {
            Lupai.LOG.error("[lupai] 牌面编辑器保存失败", t);
        }
    }

    private void backToGantry() {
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
        if (lampMode) {
            Minecraft.getInstance().setScreen(null);
            PosterSelectScreen.openLamp(gantryPos);
            return;
        }
        // 意外退出（Esc/关闭界面）：自动保存当前牌面并回填槽位/路牌，不丢编辑
        save();
    }
}
