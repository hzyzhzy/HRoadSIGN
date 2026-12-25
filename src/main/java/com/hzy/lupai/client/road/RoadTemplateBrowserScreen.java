package com.hzy.lupai.client.road;

import com.hzy.lupai.client.LupaiUi;
import com.hzy.lupai.road.RoadData.Cell;
import com.hzy.lupai.road.RoadData.Snapshot;
import com.hzy.lupai.road.RoadData.Template;
import com.hzy.lupai.road.RoadNet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.MapColor;
import org.lwjgl.glfw.GLFW;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/** 道路模板读取页：复用路牌读取预设的 LupaiUi 文件浏览与胶囊按钮，右侧加模板预览。 */
final class RoadTemplateBrowserScreen extends Screen {
    private static final String HEADING = "读取道路模板";
    private static final int ROW_Y = 40, ROW_H = 22, ROW_GAP = 4, MAX_PER_PAGE = 8;
    private static final int MAX_PREVIEW_COLUMNS = 1400;
    private static final float ISO_H = 0.72F;
    private static RoadTemplateBrowserScreen active;
    private static boolean pendingInstall;

    private final Screen parent;
    private final Snapshot snapshot;
    private final Consumer<String> onPick;
    private final List<Btn> buttons = new ArrayList<>();
    private final Path root;
    private final List<Path> history = new ArrayList<>();
    private final List<Path> entries = new ArrayList<>();
    private final Map<Path, Template> templates = new HashMap<>();
    private int hpos = -1, selected = 0, page = 0, perPage = 6, hoverRow = -1;
    private Path dir;
    private int listX, listW, previewX, previewW, previewTop, previewBottom, footerTop, footerY;
    private int canvasX, canvasY, canvasW, canvasH;
    private Preview preview;
    private EditBox input;
    private int promptMode = 0;
    private String message = "";
    private boolean submitting;

    private static final class Btn {
        final int x, y, w, h;
        final String label;
        final Runnable action;
        boolean primary;
        boolean danger;

        Btn(int x, int y, int w, int h, String label, Runnable action) {
            this.x = x;
            this.y = y;
            this.w = w;
            this.h = h;
            this.label = label;
            this.action = action;
        }
    }

    RoadTemplateBrowserScreen(Screen parent, Snapshot snapshot, Consumer<String> onPick) {
        this(parent, snapshot, onPick, RoadClient.selected);
    }

    RoadTemplateBrowserScreen(Screen parent, Snapshot snapshot, Consumer<String> onPick, String initialName) {
        super(Component.literal(HEADING));
        this.parent = parent;
        this.snapshot = snapshot;
        this.onPick = onPick;
        this.root = RoadTemplateLibrary.root();
        RoadTemplateLibrary.exportInitialTemplates(snapshot);
        go(root);
        this.selected = indexOfName(initialName);
    }

    static boolean hasPending() {
        return pendingInstall;
    }

    static void acceptInstalled(String name) {
        pendingInstall = false;
        if (active == null) return;
        RoadTemplateBrowserScreen browser = active;
        browser.submitting = false;
        active = null;
        if (browser.onPick != null) browser.onPick.accept(name);
        if (browser.minecraft != null) browser.minecraft.setScreen(browser.parent);
    }

    static void rejectInstall(String reason) {
        pendingInstall = false;
        if (active == null) return;
        active.submitting = false;
        active.message = reason == null ? "载入模板失败" : reason;
    }

    private void go(Path target) {
        if (target == null || !target.startsWith(root)) return;
        while (history.size() > hpos + 1) history.remove(history.size() - 1);
        history.add(target);
        hpos = history.size() - 1;
        dir = target;
        page = 0;
        reload();
    }

    private void reload() {
        entries.clear();
        templates.clear();
        if (dir == null || !Files.isDirectory(dir)) {
            dir = root;
        }
        try (var stream = Files.list(dir)) {
            List<Path> all = new ArrayList<>();
            stream.forEach(all::add);
            all.sort(Comparator.comparing((Path p) -> !Files.isDirectory(p))
                    .thenComparing(p -> p.getFileName().toString().toLowerCase()));
            for (Path path : all) {
                if (Files.isDirectory(path)) {
                    entries.add(path);
                } else if (RoadTemplateLibrary.isTemplateFile(path)) {
                    try {
                        Template template = RoadTemplateLibrary.read(path);
                        entries.add(path);
                        templates.put(path, template);
                    } catch (Throwable error) {
                        entries.add(path);
                        templates.put(path, null);
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        selected = Math.max(0, Math.min(selected, itemCount() - 1));
        page = Math.max(0, Math.min(page, pages() - 1));
        hoverRow = -1;
    }

    private int itemCount() {
        return entries.size() + 1;
    }

    private int pages() {
        return Math.max(1, (itemCount() + perPage - 1) / perPage);
    }

    private int indexOfName(String name) {
        if (name == null || name.isEmpty()) return 0;
        for (int i = 0; i < entries.size(); i++) {
            Template template = templates.get(entries.get(i));
            if (template != null && template.name().equals(name)) return i + 1;
        }
        return 0;
    }

    private Path selectedPath() {
        return selected > 0 && selected <= entries.size() ? entries.get(selected - 1) : null;
    }

    private Template selectedTemplate() {
        Path path = selectedPath();
        return path == null ? null : templates.get(path);
    }

    private String clip(String text, int maxWidth) {
        if (maxWidth <= 0) return "";
        if (font.width(text) <= maxWidth) return text;
        String dots = "…";
        int room = maxWidth - font.width(dots);
        return room <= 0 ? "" : font.plainSubstrByWidth(text, room) + dots;
    }

    @Override
    protected void init() {
        active = this;
        footerTop = height - 52;
        footerY = height - 26;
        int totalW = Math.min(width - 24, 640);
        int startX = Math.max(8, (width - totalW) / 2);
        listW = Math.max(120, Math.min(300, (totalW - 12) * 52 / 100));
        previewW = Math.max(120, totalW - listW - 12);
        listX = startX;
        previewX = startX + listW + 12;
        previewTop = ROW_Y;
        previewBottom = footerTop - 8;
        perPage = Math.max(1, Math.min(MAX_PER_PAGE,
                Math.max(1, (previewBottom - 8 - ROW_Y - ROW_H) / (ROW_H + ROW_GAP) + 1)));
        page = Math.max(0, Math.min(page, pages() - 1));
        hoverRow = -1;
        canvasX = previewX + 8;
        canvasW = Math.max(1, previewW - 16);
        canvasY = previewTop + 25;
        canvasH = Math.max(1, previewBottom - 48 - canvasY);

        buttons.clear();
        int navW = 56, fwdW = 56, upW = 56, folderW = 76, importW = 70, deleteW = 52, gap = 5;
        int navTotal = navW + fwdW + upW + folderW + importW + deleteW + gap * 5;
        int nx = Math.max(4, (width - navTotal) / 2);
        buttons.add(new Btn(nx, footerTop, navW, 20, "← 后退", () -> {
            if (hpos > 0) { hpos--; dir = history.get(hpos); page = 0; reload(); }
        }));
        nx += navW + gap;
        buttons.add(new Btn(nx, footerTop, fwdW, 20, "前进 →", () -> {
            if (hpos + 1 < history.size()) { hpos++; dir = history.get(hpos); page = 0; reload(); }
        }));
        nx += fwdW + gap;
        buttons.add(new Btn(nx, footerTop, upW, 20, "上一级", () -> {
            if (dir != null && dir.getParent() != null && dir.startsWith(root) && !dir.equals(root)) {
                selected = 0; go(dir.getParent());
            }
        }));
        nx += upW + gap;
        buttons.add(new Btn(nx, footerTop, folderW, 20, "新建文件夹", () -> startPrompt(1)));
        nx += folderW + gap;
        buttons.add(new Btn(nx, footerTop, importW, 20, "导入模板", () -> startPrompt(2)));
        nx += importW + gap;
        Btn deleteBtn = new Btn(nx, footerTop, deleteW, 20, "删除", this::deleteSelected);
        deleteBtn.danger = true;
        buttons.add(deleteBtn);

        int prevW = 56, nextW = 56, useW = 96, backW = 80, g = 6;
        int row2 = prevW + nextW + useW + backW + g * 3;
        int bx = Math.max(4, (width - row2) / 2);
        buttons.add(new Btn(bx, footerY, prevW, 20, "上一页", () -> turnPage(-1)));
        bx += prevW + g;
        buttons.add(new Btn(bx, footerY, nextW, 20, "下一页", () -> turnPage(1)));
        bx += nextW + g;
        Btn useBtn = new Btn(bx, footerY, useW, 20, "使用模板", this::confirmSelection);
        useBtn.primary = true;
        buttons.add(useBtn);
        bx += useW + g;
        buttons.add(new Btn(bx, footerY, backW, 20, "取消返回", this::onClose));

        input = new EditBox(font, width / 2 - 150, height - 78, 300, 18, Component.literal("输入"));
        input.setMaxLength(400);
        input.setVisible(false);
        addRenderableWidget(input);
        rebuildPreview();
    }

    private void startPrompt(int mode) {
        promptMode = mode;
        input.setValue("");
        input.setVisible(true);
        input.setFocused(true);
        message = mode == 1 ? "输入文件夹名称后按 Enter" : "输入本机 .lupai.road 模板路径后按 Enter";
    }

    private void confirmPrompt() {
        String value = input.getValue() == null ? "" : input.getValue().trim();
        if (value.isEmpty()) return;
        try {
            if (promptMode == 1) {
                String safe = value.replaceAll("[\\\\/:*?\"<>|]", "_");
                Files.createDirectories(dir.resolve(safe));
                message = "已新建文件夹";
            } else if (promptMode == 2) {
                Path imported = RoadTemplateLibrary.importFile(Paths.get(value), dir);
                Template template = RoadTemplateLibrary.read(imported);
                message = "已导入 " + template.name();
                selected = entries.size() + 1;
            }
        } catch (Throwable error) {
            message = "操作失败: " + (error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage());
        }
        promptMode = 0;
        input.setVisible(false);
        input.setFocused(false);
        reload();
        if (selected > 0 && selected < itemCount()) {
            String wanted = message.startsWith("已导入 ") ? message.substring(4) : null;
            if (wanted != null) selected = indexOfName(wanted);
        }
    }

    private void cancelPrompt() {
        promptMode = 0;
        input.setVisible(false);
        input.setFocused(false);
        message = "";
    }

    private void deleteSelected() {
        Path path = selectedPath();
        if (path == null) {
            message = "先点选一个模板文件";
            return;
        }
        if (Files.isDirectory(path)) {
            message = "请选择模板文件删除";
            return;
        }
        try {
            RoadTemplateLibrary.delete(path);
            selected = 0;
            message = "已删除模板预设";
            reload();
        } catch (Throwable error) {
            message = "删除失败: " + error.getMessage();
        }
    }

    private void confirmSelection() {
        if (submitting) return;
        if (selected == 0) {
            if (onPick != null) onPick.accept("");
            closeBrowser();
            return;
        }
        Path path = selectedPath();
        Template template = selectedTemplate();
        if (path == null || Files.isDirectory(path)) {
            message = "当前是文件夹，请进入后选择模板文件";
            return;
        }
        if (template == null) {
            message = "模板文件损坏或格式不支持";
            return;
        }
        pendingInstall = true;
        submitting = true;
        message = "正在载入模板到服务端…";
        RoadClient.beginWaiting();
        RoadNet.installTemplate(template);
    }

    private void closeBrowser() {
        pendingInstall = false;
        if (active == this) active = null;
        if (minecraft != null) minecraft.setScreen(parent);
    }

    private void turnPage(int delta) {
        int next = Math.max(0, Math.min(pages() - 1, page + delta));
        if (next != page) {
            page = next;
            hoverRow = -1;
        }
    }

    private int rowAt(double mouseX, double mouseY) {
        int base = page * perPage;
        for (int k = 0; k < perPage && base + k < itemCount(); k++) {
            if (LupaiUi.hit(mouseX, mouseY, listX, ROW_Y + k * (ROW_H + ROW_GAP), listW, ROW_H))
                return base + k;
        }
        return -1;
    }

    private void updateHover(int row) {
        if (row == hoverRow) return;
        hoverRow = row;
        if (row >= 0 && row != selected) {
            selected = row;
            rebuildPreview();
        }
    }

    private void rebuildPreview() {
        if (selected == 0) {
            preview = straightPreview(canvasW, canvasH);
            return;
        }
        Path path = selectedPath();
        if (path == null || Files.isDirectory(path)) {
            preview = null;
            return;
        }
        Template template = templates.get(path);
        preview = template == null ? null : buildPreview(template, canvasW, canvasH);
    }

    @Override
    public void onClose() {
        closeBrowser();
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (promptMode != 0 && input != null
                && LupaiUi.hit(mouseX, mouseY, input.getX(), input.getY(), input.getWidth(), input.getHeight())) {
            return super.mouseClicked(mouseX, mouseY, button);
        }
        if (button != GLFW.GLFW_MOUSE_BUTTON_LEFT) return super.mouseClicked(mouseX, mouseY, button);
        for (Btn b : buttons) {
            if (LupaiUi.hit(mouseX, mouseY, b.x, b.y, b.w, b.h)) {
                hoverRow = -1;
                b.action.run();
                return true;
            }
        }
        int index = rowAt(mouseX, mouseY);
        if (index >= 0) {
            if (selected != index) {
                selected = index;
                hoverRow = index;
                rebuildPreview();
            }
            if (index > 0) {
                Path path = entries.get(index - 1);
                if (Files.isDirectory(path)) {
                    selected = 0;
                    go(path);
                }
            }
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (promptMode != 0) {
            if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
                confirmPrompt();
                return true;
            }
            if (key == GLFW.GLFW_KEY_ESCAPE) {
                cancelPrompt();
                return true;
            }
            return super.keyPressed(key, scan, mods);
        }
        if (key == GLFW.GLFW_KEY_ESCAPE) {
            onClose();
            return true;
        }
        if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
            confirmSelection();
            return true;
        }
        if (key == GLFW.GLFW_KEY_PAGE_UP || key == GLFW.GLFW_KEY_PAGE_DOWN) {
            turnPage(key == GLFW.GLFW_KEY_PAGE_UP ? -1 : 1);
            return true;
        }
        return super.keyPressed(key, scan, mods);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        page = Math.max(0, Math.min(page, pages() - 1));
        if (promptMode == 0) updateHover(rowAt(mouseX, mouseY));
        g.fill(0, 0, width, height, 0xF2141416);
        g.drawString(font, title, 14, 11, 0xFFFFFFFF);
        String rel = "";
        try {
            rel = root.relativize(dir).toString().replace("\\", "/");
        } catch (Throwable ignored) {
        }
        int subX = 14 + font.width(HEADING) + 10;
        String sub = "§8/road_templates" + (rel.isEmpty() ? "" : "/" + rel)
                + "  §7共 " + entries.size() + " 项 · 第 " + (page + 1) + "/" + pages() + " 页";
        g.drawString(font, clip(sub, width - subX - 10), subX, 14, LupaiUi.SUB);
        if (!message.isEmpty()) g.drawString(font, clip(message, width - 24), 12, 26, 0xFF8ED4FF);
        drawList(g);
        drawPreview(g);
        for (Btn b : buttons) {
            boolean hover = LupaiUi.hit(mouseX, mouseY, b.x, b.y, b.w, b.h);
            LupaiUi.pillBg(g, b.x, b.y, b.w, b.h, hover, b.primary, true, b.danger);
            int tw = font.width(b.label);
            g.drawString(font, b.label, b.x + (b.w - tw) / 2, b.y + (b.h - 8) / 2, 0xFFFFFFFF);
        }
        super.render(g, mouseX, mouseY, partialTick);
    }

    private void drawList(GuiGraphics g) {
        int base = page * perPage;
        for (int k = 0; k < perPage && base + k < itemCount(); k++) {
            int index = base + k, y = ROW_Y + k * (ROW_H + ROW_GAP);
            boolean activeRow = index == selected;
            LupaiUi.rr(g, listX, y, listX + listW, y + ROW_H, ROW_H / 2,
                    activeRow ? LupaiUi.ELEV_HOVER : LupaiUi.CARD);
            if (activeRow) LupaiUi.outline(g, listX, y, listX + listW, y + ROW_H, ROW_H / 2, LupaiUi.BLUE);
            String dims, name;
            if (index == 0) {
                name = "仅显示走向";
                dims = "直连";
            } else {
                Path path = entries.get(index - 1);
                Template template = templates.get(path);
                if (Files.isDirectory(path)) {
                    name = "▸ " + path.getFileName();
                    dims = "文件夹";
                } else if (template == null) {
                    name = path.getFileName().toString();
                    dims = "读取失败";
                } else {
                    name = template.name();
                    dims = template.width() + "×" + template.height() + "×" + template.length();
                }
            }
            int dimsW = font.width(dims);
            int nameRoom = listW - 24 - (dimsW + 10);
            int ty = y + (ROW_H - 8) / 2;
            g.drawString(font, clip(name, nameRoom), listX + 12, ty, 0xFFFFFFFF);
            if (listW - 24 - dimsW > 24)
                g.drawString(font, dims, listX + listW - 12 - dimsW, ty,
                        activeRow ? LupaiUi.BLUE_HOVER : LupaiUi.SUB);
        }
    }

    private void drawPreview(GuiGraphics g) {
        LupaiUi.rr(g, previewX, previewTop, previewX + previewW, previewBottom, 12, LupaiUi.CARD);
        LupaiUi.outline(g, previewX, previewTop, previewX + previewW, previewBottom, 12, LupaiUi.SEP);
        String heading;
        if (selected == 0) heading = "仅显示走向";
        else {
            Path path = selectedPath();
            Template template = selectedTemplate();
            heading = path != null && Files.isDirectory(path) ? "文件夹：" + path.getFileName()
                    : template != null ? template.name() : "模板文件";
        }
        g.drawString(font, clip(heading, previewW - 24), previewX + 12, previewTop + 9, 0xFFFFFFFF);
        LupaiUi.rr(g, canvasX, canvasY, canvasX + canvasW, canvasY + canvasH, 8, 0xFF1C1C1E);
        LupaiUi.outline(g, canvasX, canvasY, canvasX + canvasW, canvasY + canvasH, 8, LupaiUi.SEP);
        if (preview != null) paint(g, preview, canvasX, canvasY);
        int dataY = canvasY + canvasH + 4;
        if (selected == 0) {
            g.drawCenteredString(font, "仅沿连线方向直铺，不套用方块模板",
                    canvasX + canvasW / 2, canvasY + canvasH - 15, LupaiUi.SUB);
            keyValue(g, previewX + 12, dataY, "模板", "仅显示走向");
            g.drawString(font, clip("方块数 0 · 连接时传空模板名", previewW - 24),
                    previewX + 12, dataY + 12, LupaiUi.SUB);
            return;
        }
        Path path = selectedPath();
        if (path != null && Files.isDirectory(path)) {
            g.drawCenteredString(font, "点选进入文件夹", canvasX + canvasW / 2,
                    canvasY + canvasH / 2 - 4, LupaiUi.SUB);
            return;
        }
        Template t = selectedTemplate();
        if (t == null) {
            g.drawCenteredString(font, "模板文件损坏或格式不支持", canvasX + canvasW / 2,
                    canvasY + canvasH / 2 - 4, 0xFFFF7B72);
            return;
        }
        if (preview != null) {
            if (preview.blockCount == 0) {
                g.drawCenteredString(font, "模板内没有可见方块", canvasX + canvasW / 2,
                        canvasY + canvasH / 2 - 4, LupaiUi.SUB);
            } else if (preview.drawnColumns < preview.totalColumns) {
                String note = "抽样预览 " + preview.drawnColumns + "/" + preview.totalColumns + " 列";
                int nx = canvasX + 7, ny = canvasY + 6;
                int nw = font.width(clip(note, canvasW - 14));
                g.fill(nx - 3, ny - 2, nx + nw + 3, ny + 10, 0xC0000000);
                g.drawString(font, clip(note, canvasW - 14), nx, ny, LupaiUi.BLUE_HOVER);
            }
        }
        keyValue(g, previewX + 12, dataY, "宽×高×长", t.width() + " × " + t.height() + " × " + t.length() + " 格");
        keyValue(g, previewX + 12, dataY + 12, "方块数", (preview == null ? 0 : preview.blockCount)
                + " 个 · 选区 " + t.cells().size() + " 格");
        String forward = "前向 " + RoadClient.directionName(t.forward());
        String right = "右向 " + RoadClient.directionName(t.forward().getClockWise());
        int rightW = font.width(right);
        if (previewW - 24 - font.width(forward) - rightW >= 8) {
            g.drawString(font, forward, previewX + 12, dataY + 24, LupaiUi.BLUE_HOVER);
            g.drawString(font, right, previewX + previewW - 12 - rightW, dataY + 24, LupaiUi.BLUE_HOVER);
        } else {
            g.drawString(font, clip(forward, previewW - 24), previewX + 12, dataY + 24, LupaiUi.BLUE_HOVER);
            g.drawString(font, clip(right, previewW - 24), previewX + 12, dataY + 36, LupaiUi.BLUE_HOVER);
        }
    }

    private void keyValue(GuiGraphics g, int x, int y, String key, String value) {
        g.drawString(font, key, x, y, LupaiUi.SUB);
        int vx = x + font.width(key) + 6;
        int room = previewX + previewW - 12 - vx;
        if (room > 0) g.drawString(font, clip(value, room), vx, y, LupaiUi.TXT);
    }

    private static void paint(GuiGraphics g, Preview p, int ox, int oy) {
        int[] pixels = p.pixels;
        for (int y = 0; y < p.height; y++) {
            int row = y * p.width, x = 0;
            while (x < p.width) {
                int color = pixels[row + x];
                if (color == 0) {
                    x++;
                    continue;
                }
                int end = x + 1;
                while (end < p.width && pixels[row + end] == color) end++;
                g.fill(ox + x, oy + y, ox + end, oy + y + 1, color);
                x = end;
            }
        }
    }

    private static final class Preview {
        final int width, height;
        final int[] pixels;
        final int blockCount, totalColumns, drawnColumns;

        Preview(int width, int height, int[] pixels, int blockCount, int totalColumns, int drawnColumns) {
            this.width = width;
            this.height = height;
            this.pixels = pixels;
            this.blockCount = blockCount;
            this.totalColumns = totalColumns;
            this.drawnColumns = drawnColumns;
        }
    }

    private static final class Column {
        final int x, z;
        int bottom, top;
        BlockState topState, bottomState;

        Column(int x, int z, int y, BlockState state) {
            this.x = x;
            this.z = z;
            this.bottom = this.top = y;
            this.topState = this.bottomState = state;
        }
    }

    private static int mapRgb(BlockState state) {
        MapColor color = state == null ? null : state.getBlock().defaultMapColor();
        int rgb = color == null ? 0x9AA8B0 : color.col & 0xFFFFFF;
        if (rgb == 0) rgb = 0x9DB9C9;
        int r = rgb >> 16 & 255, g = rgb >> 8 & 255, b = rgb & 255;
        int high = Math.max(r, Math.max(g, b));
        if (high < 72) {
            int lift = 72 - high;
            r += lift;
            g += lift;
            b += lift;
        }
        return 0xFF000000 | Math.min(255, r) << 16 | Math.min(255, g) << 8 | Math.min(255, b);
    }

    private static int shade(int argb, float factor) {
        int r = Math.round((argb >> 16 & 255) * factor);
        int g = Math.round((argb >> 8 & 255) * factor);
        int b = Math.round((argb & 255) * factor);
        return 0xFF000000 | Math.min(255, r) << 16 | Math.min(255, g) << 8 | Math.min(255, b);
    }

    private static Preview buildPreview(Template template, int cw, int ch) {
        Map<Long, Column> byColumn = new LinkedHashMap<>();
        int blockCount = 0;
        for (Cell cell : template.cells()) {
            BlockState state = cell.state();
            if (state == null || state.isAir()) continue;
            blockCount++;
            long key = ((long) cell.x() << 32) ^ (cell.z() & 0xFFFFFFFFL);
            Column column = byColumn.get(key);
            if (column == null) {
                byColumn.put(key, new Column(cell.x(), cell.z(), cell.y(), state));
                continue;
            }
            if (cell.y() < column.bottom) {
                column.bottom = cell.y();
                column.bottomState = state;
            }
            if (cell.y() > column.top) {
                column.top = cell.y();
                column.topState = state;
            }
        }
        List<Column> columns = new ArrayList<>(byColumn.values());
        columns.sort(Comparator.comparingInt((Column c) -> c.z).thenComparingInt(c -> c.x));
        int totalColumns = columns.size();
        if (totalColumns == 0) return new Preview(cw, ch, new int[cw * ch], 0, 0, 0);
        List<Column> drawing = new ArrayList<>();
        if (totalColumns > MAX_PREVIEW_COLUMNS) {
            for (int i = 0; i < MAX_PREVIEW_COLUMNS; i++)
                drawing.add(columns.get((int) ((long) i * totalColumns / MAX_PREVIEW_COLUMNS)));
        } else {
            drawing.addAll(columns);
        }
        drawing.sort(Comparator.comparingInt((Column c) -> c.x + c.z).thenComparingInt(c -> c.x));

        float uMin = Float.MAX_VALUE, uMax = -Float.MAX_VALUE, vMin = Float.MAX_VALUE, vMax = -Float.MAX_VALUE;
        for (Column c : drawing) {
            float lo = c.x - c.z - 1F, hi = c.x + 1F - c.z;
            float top = (c.x + c.z) * 0.5F - (c.top + 1) * ISO_H;
            float bottom = (c.x + c.z + 2) * 0.5F - c.bottom * ISO_H;
            uMin = Math.min(uMin, lo);
            uMax = Math.max(uMax, hi);
            vMin = Math.min(vMin, top);
            vMax = Math.max(vMax, bottom);
        }
        float pad = Math.min(11F, Math.min(cw, ch) * 0.12F);
        float a = Math.min((cw - 2 * pad) / Math.max(1e-4F, uMax - uMin),
                (ch - 2 * pad) / Math.max(1e-4F, vMax - vMin));
        if (!(a > 0F) || !Float.isFinite(a)) a = 1F;
        float ox = (cw - (uMax - uMin) * a) / 2F - uMin * a;
        float oy = (ch - (vMax - vMin) * a) / 2F - vMin * a;
        float half = a * 0.5F, rise = a * ISO_H;
        int[] pixels = new int[cw * ch];
        for (Column c : drawing) {
            int topColor = shade(mapRgb(c.topState), 1.08F);
            int bottomColor = mapRgb(c.bottomState);
            int rightColor = shade(bottomColor, 0.82F);
            int leftColor = shade(bottomColor, 0.62F);
            float bx = ox + (c.x - c.z) * a;
            float baseY = oy + (c.x + c.z) * half - c.bottom * rise;
            float topY = oy + (c.x + c.z) * half - (c.top + 1) * rise;
            fillQuad(pixels, cw, ch, bx - a, baseY + half, bx, baseY + 2 * half,
                    bx, topY + 2 * half, bx - a, topY + half, leftColor);
            fillQuad(pixels, cw, ch, bx + a, baseY + half, bx, baseY + 2 * half,
                    bx, topY + 2 * half, bx + a, topY + half, rightColor);
            fillQuad(pixels, cw, ch, bx, topY, bx + a, topY + half,
                    bx, topY + 2 * half, bx - a, topY + half, topColor);
        }
        return new Preview(cw, ch, pixels, blockCount, totalColumns, drawing.size());
    }

    private static void fillQuad(int[] pixels, int width, int height,
                                 float ax, float ay, float bx, float by, float cx, float cy, float dx, float dy, int color) {
        float minX = Math.min(Math.min(ax, bx), Math.min(cx, dx));
        float maxX = Math.max(Math.max(ax, bx), Math.max(cx, dx));
        float minY = Math.min(Math.min(ay, by), Math.min(cy, dy));
        float maxY = Math.max(Math.max(ay, by), Math.max(cy, dy));
        int x0 = Math.max(0, (int) Math.floor(minX)), x1 = Math.min(width - 1, (int) Math.ceil(maxX));
        int y0 = Math.max(0, (int) Math.floor(minY)), y1 = Math.min(height - 1, (int) Math.ceil(maxY));
        final float eps = 0.0001F;
        for (int y = y0; y <= y1; y++) {
            float qy = y + 0.5F;
            for (int x = x0; x <= x1; x++) {
                float qx = x + 0.5F;
                float c1 = (bx - ax) * (qy - ay) - (by - ay) * (qx - ax);
                float c2 = (cx - bx) * (qy - by) - (cy - by) * (qx - bx);
                float c3 = (dx - cx) * (qy - cy) - (dy - cy) * (qx - cx);
                float c4 = (ax - dx) * (qy - dy) - (ay - dy) * (qx - dx);
                boolean pos = c1 >= -eps && c2 >= -eps && c3 >= -eps && c4 >= -eps;
                boolean neg = c1 <= eps && c2 <= eps && c3 <= eps && c4 <= eps;
                if (pos || neg) pixels[y * width + x] = color;
            }
        }
    }

    private static void fillPolygon(int[] pixels, int width, int height, float[] xs, float[] ys, int color) {
        int n = xs.length;
        float minX = xs[0], maxX = xs[0], minY = ys[0], maxY = ys[0];
        for (int i = 1; i < n; i++) {
            minX = Math.min(minX, xs[i]);
            maxX = Math.max(maxX, xs[i]);
            minY = Math.min(minY, ys[i]);
            maxY = Math.max(maxY, ys[i]);
        }
        int x0 = Math.max(0, (int) Math.floor(minX)), x1 = Math.min(width - 1, (int) Math.ceil(maxX));
        int y0 = Math.max(0, (int) Math.floor(minY)), y1 = Math.min(height - 1, (int) Math.ceil(maxY));
        final float eps = 0.0001F;
        for (int y = y0; y <= y1; y++) {
            float qy = y + 0.5F;
            for (int x = x0; x <= x1; x++) {
                float qx = x + 0.5F;
                boolean pos = true, neg = true;
                for (int i = 0; i < n; i++) {
                    int j = (i + 1) % n;
                    float cross = (xs[j] - xs[i]) * (qy - ys[i]) - (ys[j] - ys[i]) * (qx - xs[i]);
                    if (cross < -eps) pos = false;
                    if (cross > eps) neg = false;
                }
                if (pos || neg) pixels[y * width + x] = color;
            }
        }
    }

    private static void fillRect(int[] pixels, int width, int height, float x0, float y0, float x1, float y1, int color) {
        fillPolygon(pixels, width, height, new float[]{x0, x1, x1, x0}, new float[]{y0, y0, y1, y1}, color);
    }

    private static Preview straightPreview(int w, int h) {
        int[] pixels = new int[w * h];
        float cx = w / 2F, cy = h / 2F - 5F;
        float halfLen = Math.max(16F, Math.min(w / 2F - 18F, 62F));
        float headLen = Math.max(9F, Math.min(22F, halfLen / 3F + 3F));
        float halfHead = Math.max(6F, Math.min(13F, h / 2F - 16F));
        float shaft = Math.max(3F, halfHead * 0.32F);
        float tail = cx - halfLen, tip = cx + halfLen, base = tip - headLen;
        int outline = 0xFF0B3A6A, blue = LupaiUi.BLUE, shine = 0xFF63B3FF;
        fillRect(pixels, w, h, tail - 2, cy - shaft - 2, base + 2, cy + shaft + 2, outline);
        fillPolygon(pixels, w, h, new float[]{tip + 3, base - 2, base - 2},
                new float[]{cy, cy - halfHead - 2, cy + halfHead + 2}, outline);
        fillRect(pixels, w, h, tail, cy - shaft, base + 1, cy + shaft, blue);
        fillPolygon(pixels, w, h, new float[]{tip, base, base}, new float[]{cy, cy - halfHead, cy + halfHead}, blue);
        fillRect(pixels, w, h, tail + 3, cy - shaft + 1, base - 6, cy - shaft + 2.4F, shine);
        fillPolygon(pixels, w, h, new float[]{tip - 8, base - 4, base - 4},
                new float[]{cy - 1.5F, cy - halfHead + 2, cy - halfHead + 4.2F}, shine);
        return new Preview(w, h, pixels, 0, 0, 0);
    }
}
