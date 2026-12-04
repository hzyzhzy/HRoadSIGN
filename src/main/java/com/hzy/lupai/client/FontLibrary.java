package com.hzy.lupai.client;

import com.hzy.lupai.Lupai;

import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 系统字体库：把本机装的所有字体列出来供路牌使用。
 * <p>
 * <b>为什么存在这里而不是画牌的时候现查</b>：{@code GraphicsEnvironment} 第一次枚举要扫整个字体目录，
 * 几十到几百毫秒，放到渲染线程里会卡帧。这里只在后台做一次，之后全是纯内存查表。
 * <p>
 * <b>跨玩家一致性</b>：路牌上存的只是<b>字体族名</b>。A 玩家选了「微软雅黑」，名字随方块实体同步到
 * 服务端再广播出去，B 玩家收到后去<b>自己</b>系统里找同名字体渲染 —— 所以大家看到的是同一种字体，
 * 前提是两边都装了它。B 那边没有时 {@link #get} 返回 null，绘制端回退到内置 sign.ttf，
 * 并在界面上明确标出来，不会静默变成别的样子。
 */
public final class FontLibrary {

    /** 空串表示用模组自带的 sign.ttf；界面上给它一个好认的名字 */
    public static final String BUILTIN = "内置（随模组）";

    private static volatile List<String> all;
    private static volatile boolean warming;

    private static final Map<String, Font> LOOKUP = new ConcurrentHashMap<>();
    /** 哨兵：查过但系统里没有。ConcurrentHashMap 不允许 null value，用它占位 */
    private static final Font MISSING = new Font(Font.DIALOG, Font.PLAIN, 1);

    private FontLibrary() {
    }

    /** 提前在后台把字体列表读出来（编辑器打开时调，等用户点字体按钮时通常已经好了） */
    public static void warmUp() {
        if (all != null || warming) return;
        warming = true;
        CompletableFuture.runAsync(FontLibrary::systemFamilies);
    }

    /** 是否已经读完了 */
    public static boolean ready() {
        return all != null;
    }

    /** 全部可选字体名，首项是 {@link #BUILTIN} */
    public static List<String> families() {
        return systemFamilies();
    }

    private static List<String> systemFamilies() {
        List<String> f = all;
        if (f != null) return f;
        synchronized (FontLibrary.class) {
            if (all == null) {
                List<String> list = new ArrayList<>();
                list.add(BUILTIN);
                try {
                    String[] names = GraphicsEnvironment.getLocalGraphicsEnvironment()
                            .getAvailableFontFamilyNames();
                    List<String> sys = new ArrayList<>(names.length);
                    for (String n : names) {
                        if (n != null && !n.isBlank()) sys.add(n);
                    }
                    sys.sort(String.CASE_INSENSITIVE_ORDER);
                    list.addAll(sys);
                } catch (Throwable t) {
                    Lupai.LOG.warn("[lupai] 枚举系统字体失败，只能用内置字体", t);
                }
                all = list;
                Lupai.LOG.info("[lupai] 系统字体共 {} 个（含内置）", list.size());
            }
            return all;
        }
    }

    /** 这个字体名在本机能不能用（内置恒为 true） */
    public static boolean exists(String family) {
        if (isBuiltin(family)) return true;
        return get(family) != null;
    }

    public static boolean isBuiltin(String family) {
        return family == null || family.isBlank() || BUILTIN.equals(family);
    }

    /**
     * 按名字取 {@link Font}（64pt，调用方自己 {@code deriveFont} 到需要的字号）。
     *
     * @return null 表示用内置字体（名字为空）或系统里没有这个字体
     */
    public static Font get(String family) {
        if (isBuiltin(family)) return null;
        Font cached = LOOKUP.computeIfAbsent(family, k -> {
            for (String n : systemFamilies()) {
                if (n.equalsIgnoreCase(k)) return new Font(n, Font.PLAIN, 64);
            }
            return MISSING;
        });
        return cached == MISSING ? null : cached;
    }
}
