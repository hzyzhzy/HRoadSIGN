package com.hzy.lupai.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

/**
  * 模板浏览器：文件夹导航（前进/后退/上级）、新建文件夹、导入模板（输入本机路径）、删除模板、载入模板。
  * 只显示目录和 *.lupai.txt 模板。Apple 风格自绘。
 */
public class GantryTemplateBrowserScreen extends Screen {

    private static final int PER = 7;
    private final Screen parent;
    private final Path root;
    private final Consumer<Path> onLoad;
    private final List<Path> history = new ArrayList<>();
    private int hpos = -1;
    private Path dir;
    private final List<Path> entries = new ArrayList<>();
    private final Map<Path, String> aspectLabels = new HashMap<>();
    private int page = 0, selected = -1;
    private EditBox input;
    /** 0=无；1=新建文件夹名称；2=导入模板的本机路径 */
    private int promptMode = 0;
    private String msg = "";

    private final class Btn {
        int x, y, w, h; String label; Runnable act; boolean primary, danger;
        Btn(int x, int y, int w, int h, String label, Runnable act) { this.x = x; this.y = y; this.w = w; this.h = h; this.label = label; this.act = act; }
    }
    private final List<Btn> btns = new ArrayList<>();
    private int rowX, rowY, rowW, rowH;

    public GantryTemplateBrowserScreen(Screen parent, Path root, Consumer<Path> onLoad) {
        super(Component.literal("读取模板"));
        this.parent = parent;
        this.root = root;
        this.onLoad = onLoad;
    }

    private void go(Path d) {
        if (d == null) return;
        while (history.size() > hpos + 1) history.remove(history.size() - 1);
        history.add(d);
        hpos = history.size() - 1;
        dir = d;
        reload();
    }

    private void reload() {
        entries.clear();
        aspectLabels.clear();
        try (var st = Files.list(dir)) {
            List<Path> all = new ArrayList<>();
            st.forEach(all::add);
            all.sort(Comparator.comparing((Path p) -> !Files.isDirectory(p)).thenComparing(p -> p.getFileName().toString().toLowerCase()));
            for (Path p : all) {
                if (Files.isDirectory(p)) entries.add(p);
                else if (p.getFileName().toString().endsWith(".lupai.txt")) {
                    entries.add(p);
                    aspectLabels.put(p, readAspectLabel(p));
                }
            }
        } catch (Throwable ignored) {
        }
        page = Math.min(page, Math.max(0, pages() - 1));
        selected = -1;
    }

    private int pages() { return Math.max(1, (entries.size() + PER - 1) / PER); }

    /** 每条模板直接显示保存的牌面宽高比；旧模板没有 A 字段时标明默认比例。 */
    private static String readAspectLabel(Path file) {
        String result = "默认比例";
        try {
            for (String line : Files.readAllLines(file, java.nio.charset.StandardCharsets.UTF_8)) {
                if (!line.startsWith("A\t")) continue;
                float a = Float.parseFloat(line.substring(2).trim());
                if (!Float.isFinite(a) || a <= 0f) break;
                int bestW = 1, bestH = 1;
                double bestErr = Double.MAX_VALUE;
                for (int h = 1; h <= 64; h++) {
                    int w = Math.max(1, Math.round(a * h));
                    double err = Math.abs(a - (double) w / h);
                    if (err < bestErr - 1e-9) { bestErr = err; bestW = w; bestH = h; }
                }
                result = bestErr <= 0.0015 ? "比例 " + bestW + ":" + bestH
                        : String.format(Locale.ROOT, "比例 %.3f:1", a);
                break;
            }
        } catch (Throwable ignored) { }
        return result;
    }

    @Override
    protected void init() {
        btns.clear();
        if (dir == null) go(root);
        rowW = Math.min(this.width - 28, 420);
        rowX = (this.width - rowW) / 2;
        rowY = 34;
        rowH = 20;
        int cx = this.width / 2;
        int y1 = this.height - 52, y2 = this.height - 26;
        btns.add(new Btn(cx - 232, y1, 56, 18, "← 后退", () -> { if (hpos > 0) { hpos--; dir = history.get(hpos); reload(); } }));
        btns.add(new Btn(cx - 172, y1, 56, 18, "前进 →", () -> { if (hpos + 1 < history.size()) { hpos++; dir = history.get(hpos); reload(); } }));
        btns.add(new Btn(cx - 112, y1, 56, 18, "上一级", () -> { if (dir != null && dir.getParent() != null && dir.startsWith(root)) go(dir.getParent()); }));
        btns.add(new Btn(cx - 52, y1, 76, 18, "新建文件夹", () -> startPrompt(1, "")));
        btns.add(new Btn(cx + 28, y1, 70, 18, "导入模板", () -> startPrompt(2, "")));
        btns.add(new Btn(cx - 150, y2, 52, 18, "上页", () -> page = Math.max(0, page - 1)));
        btns.add(new Btn(cx - 94, y2, 52, 18, "下页", () -> page = Math.min(pages() - 1, page + 1)));
        Btn open = new Btn(cx - 38, y2, 60, 18, "载入", this::loadSelected);
        open.primary = true;
        btns.add(open);
        Btn del = new Btn(cx + 26, y2, 52, 18, "删除", this::deleteSelected);
        del.danger = true;
        btns.add(del);
        btns.add(new Btn(cx + 82, y2, 72, 18, "返回编辑器", () -> Minecraft.getInstance().setScreen(parent)));

        input = new EditBox(this.font, cx - 150, this.height - 80, 240, 18, Component.literal("输入"));
        input.setMaxLength(260);
        input.setVisible(false);
        addRenderableWidget(input);
    }

    private void startPrompt(int mode, String def) {
        promptMode = mode;
        input.setValue(def);
        input.setVisible(true);
        input.setFocused(true);
        input.setHint(Component.literal(mode == 1 ? "文件夹名称" : "本机模板文件路径，如 E:\\x\\tpl.lupai.txt"));
        msg = mode == 1 ? "输入文件夹名后按 Enter" : "输入本机 .lupai.txt 路径后按 Enter";
    }

    private void confirmPrompt() {
        String v = input.getValue() == null ? "" : input.getValue().trim();
        if (v.isEmpty()) return;
        try {
            if (promptMode == 1) {
                Files.createDirectories(dir.resolve(v.replaceAll("[\\\\/:*?\"<>|]", "_")));
                msg = "已新建文件夹";
            } else if (promptMode == 2) {
                Path src = Paths.get(v);
                if (!Files.isRegularFile(src)) { msg = "找不到文件: " + v; return; }
                String fn = src.getFileName().toString();
                if (!fn.endsWith(".lupai.txt")) fn = fn + ".lupai.txt";
                Files.copy(src, dir.resolve(fn), StandardCopyOption.REPLACE_EXISTING);
                msg = "已导入 " + fn;
            }
        } catch (Throwable t) {
            msg = "操作失败: " + t.getMessage();
        }
        promptMode = 0;
        input.setVisible(false);
        input.setFocused(false);
        reload();
    }

    private void loadSelected() {
        if (selected >= 0 && selected < entries.size() && Files.isRegularFile(entries.get(selected))) {
            if (onLoad != null) onLoad.accept(entries.get(selected));
            Minecraft.getInstance().setScreen(parent);
        } else {
            msg = "先点选一个模板文件";
        }
    }

    private void deleteSelected() {
        if (selected >= 0 && selected < entries.size() && Files.isRegularFile(entries.get(selected))) {
            try {
                Files.delete(entries.get(selected));
                msg = "已删除模板";
                reload();
            } catch (Throwable t) {
                msg = "删除失败: " + t.getMessage();
            }
        } else {
            msg = "先点选一个模板文件";
        }
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (promptMode != 0) {
            if (keyCode == 257 || keyCode == 335) { confirmPrompt(); return true; }
            if (keyCode == 256) { promptMode = 0; input.setVisible(false); input.setFocused(false); return true; }
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        g.fill(0, 0, this.width, this.height, 0xF2141416);
        g.drawString(this.font, "读取模板", 12, 10, 0xFFFFFF);
        String rel = "";
        try { rel = root.relativize(dir).toString().replace("\\", "/"); } catch (Throwable ignored) { }
        g.drawString(this.font, "§8/templates" + (rel.isEmpty() ? "" : "/" + rel) + "  §7共 " + entries.size() + " 项 · " + (page + 1) + "/" + pages() + " 页", 12, 21, 0xFFFFFF);
        if (entries.isEmpty()) g.drawCenteredString(this.font, "§7这个文件夹里还没有模板", this.width / 2, this.height / 2 - 10, 0xFFFFFF);
        int base = page * PER;
        for (int k = 0; k < PER && base + k < entries.size(); k++) {
            int idx = base + k;
            Path p = entries.get(idx);
            int y = rowY + k * (rowH + 3);
            boolean hov = LupaiUi.hit(mouseX, mouseY, rowX, y, rowW, rowH);
            boolean sel = idx == selected;
            LupaiUi.rr(g, rowX, y, rowX + rowW, y + rowH, rowH / 2, sel ? 0xFF224A7A : (hov ? LupaiUi.ELEV_HOVER : LupaiUi.CARD));
            String nm = p.getFileName().toString();
            boolean isDir = Files.isDirectory(p);
            int ty = y + (rowH - 8) / 2;
            if (isDir) {
                g.drawString(this.font, "§b▸ " + nm, rowX + 10, ty, 0xFFFFFFFF);
            } else {
                String ratio = aspectLabels.getOrDefault(p, "默认比例");
                int ratioW = this.font.width(ratio);
                int nameSpace = Math.max(24, rowW - 34 - ratioW - 8);
                String shown = this.font.width(nm) > nameSpace
                        ? this.font.plainSubstrByWidth(nm, Math.max(12, nameSpace - 8)) + "…" : nm;
                g.drawString(this.font, "§f  " + shown, rowX + 10, ty, 0xFFFFFFFF);
                g.drawString(this.font, "§b" + ratio, rowX + rowW - 10 - ratioW, ty, 0xFFFFFFFF);
            }
        }
        if (!msg.isEmpty()) g.drawString(this.font, msg, 12, this.height - 70, 0xFF8ED4FF);
        for (Btn b : btns) {
            boolean hov = LupaiUi.hit(mouseX, mouseY, b.x, b.y, b.w, b.h);
            LupaiUi.pillBg(g, b.x, b.y, b.w, b.h, hov, b.primary, true, b.danger);
            int tw = this.font.width(b.label);
            g.drawString(this.font, b.label, b.x + (b.w - tw) / 2, b.y + (b.h - 8) / 2, 0xFFFFFFFF);
        }
        super.render(g, mouseX, mouseY, partial);
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (promptMode != 0) {
            // 输入框/按钮点选：按钮照常处理；点在输入框外不关闭 prompt
        }
        for (Btn b : btns) {
            if (LupaiUi.hit(mx, my, b.x, b.y, b.w, b.h)) { b.act.run(); return true; }
        }
        int base = page * PER;
        for (int k = 0; k < PER && base + k < entries.size(); k++) {
            int y = rowY + k * (rowH + 3);
            if (LupaiUi.hit(mx, my, rowX, y, rowW, rowH)) {
                Path p = entries.get(base + k);
                if (Files.isDirectory(p)) { go(p); page = 0; }
                else selected = base + k;
                return true;
            }
        }
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public boolean isPauseScreen() { return false; }
}
