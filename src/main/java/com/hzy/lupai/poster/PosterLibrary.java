package com.hzy.lupai.poster;

import com.hzy.lupai.Lupai;
import net.minecraftforge.fml.loading.FMLPaths;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;

/**
  * 自定义图片牌面库：扫描 config/lupai/posters/ 下的 png/jpg。
  * <p>
  * 参考项目 image_map_builder 的 CanvasManager 用 .limit(MAX_ENTRIES=256) 发列表，
  * 文件一多就不显示第 257 个之后 —— 这里不设任何条数上限，只按路径排序。
  * 列表对外分页（每页 {@link #PAGE_SIZE} 条），但那是给 UI 用的，库本身是全量的。
 */
public final class PosterLibrary {

    /** UI 一页展示多少条（库本身不限量，只是界面分页） */
    public static final int PAGE_SIZE = 64;

    public static final class Entry {
        public final int index;          // 全库里的序号，稳定不变
        public final String fileName;
        public final Path path;
        public final int width, height;
        public BufferedImage thumbnail;  // 懒加载
        volatile boolean pending;        // 保存写盘期间的占位：full() 不读未完成文件

        Entry(int index, String fileName, Path path, int w, int h) {
            this.index = index;
            this.fileName = fileName;
            this.path = path;
            this.width = w;
            this.height = h;
        }

        public String displayName() {
            int dot = fileName.lastIndexOf('.');
            return dot > 0 ? fileName.substring(0, dot) : fileName;
        }
    }

    private static List<Entry> entries = new ArrayList<>();
    private static final Map<String, Long> FILE_STAMPS = new HashMap<>();
    private static long scannedStamp = -1L;
    /**
      * 本地图库版本号：每次 {@link #rescan()} 都会自增。
      * <p>
      * 跨玩家同步需要它：其他玩家收到服务端推来的图片、写盘并重扫后，本地的
      * 文件列表才真正多出这一张；渲染器把版本号拼进贴图签名，签名一变才会
      * 重新画「之前停在占位牌面」的那块牌。没有它的话签名不变，bigTexture
      * 不会再被调用，牌面会一直卡在占位图直到重启游戏。
     */
    private static volatile long revision = 0L;
    private static final Map<String, BufferedImage> FULL_CACHE = new HashMap<>();
    private static final Map<String, Entry> PENDING = new java.util.concurrent.ConcurrentHashMap<>();

    private PosterLibrary() {
    }

    public static Path dir() {
        Path d = FMLPaths.GAMEDIR.get().resolve("config").resolve("lupai").resolve("posters");
        try {
            Files.createDirectories(d);
        } catch (IOException e) {
            Lupai.LOG.error("无法创建图片牌面目录 {}", d, e);
        }
        return d;
    }

    /** 目录 mtime 变了才重扫（避免每帧 stat 一堆文件） */
    public static void rescanIfChanged() {
        if (!PENDING.isEmpty()) return;
        Path d = dir();
        long stamp;
        try {
            stamp = Files.getLastModifiedTime(d).toMillis();
        } catch (IOException e) {
            return;
        }
        if (stamp == scannedStamp) return;
        scannedStamp = stamp;
        rescan();
    }

    public static void rescan() {
        List<Entry> list = new ArrayList<>();
        Map<String, Long> newStamps = new HashMap<>();
        Path d = dir();
        boolean changed = false;
        int oldCount = entries.size();
        try (Stream<Path> s = Files.list(d)) {
            List<Path> files = s.filter(Files::isRegularFile)
                    .filter(p -> {
                        String n = p.getFileName().toString().toLowerCase(Locale.ROOT);
                        return n.endsWith(".png") || n.endsWith(".jpg") || n.endsWith(".jpeg");
                    })
                    .sorted(Comparator.comparing(p -> p.getFileName().toString().toLowerCase(Locale.ROOT)))
                    .toList();
            int i = 0;
            for (Path p : files) {
                String fileName = p.getFileName().toString();
                int w = 0, h = 0;
                long stamp;
                try {
                    stamp = Files.getLastModifiedTime(p).toMillis() * 31L + Files.size(p);
                } catch (IOException e) {
                    continue;
                }
                Entry old = null;
                for (Entry e : entries) {
                    if (e.fileName.equalsIgnoreCase(fileName)) { old = e; break; }
                }
                if (old != null && old.width > 0 && old.height > 0 && Long.valueOf(stamp).equals(FILE_STAMPS.get(fileName))) {
                    w = old.width; h = old.height;
                } else {
                    try (var in = Files.newInputStream(p)) {
                        BufferedImage probe = ImageIO.read(in);
                        if (probe != null) {
                            w = probe.getWidth();
                            h = probe.getHeight();
                        }
                    } catch (IOException ignored) {
                    }
                }
                if (w <= 0 || h <= 0) continue;
                if (old == null || old.width != w || old.height != h) changed = true;
                newStamps.put(fileName, stamp);
                list.add(new Entry(i++, fileName, p, w, h));
            }
        } catch (IOException e) {
            Lupai.LOG.error("扫描图片牌面目录失败", e);
        }
        for (Entry pe : PENDING.values()) {
            boolean present = false;
            for (Entry e : list) {
                if (e.fileName.equalsIgnoreCase(pe.fileName)) { present = true; break; }
            }
            if (!present) {
                Entry pending = new Entry(list.size(), pe.fileName, pe.path, pe.width, pe.height);
                pending.pending = true;
                list.add(pending);
            }
        }
        if (oldCount != list.size()) changed = true;
        if (!newStamps.keySet().equals(FILE_STAMPS.keySet())) changed = true;
        FILE_STAMPS.clear();
        FILE_STAMPS.putAll(newStamps);
        entries = list;
        if (changed) {
            FULL_CACHE.clear();
            // 只有图库确实变化才改版本，避免每次同步都强制重载贴图/VBO。
            revision++;
        }
        Lupai.LOG.info("图片牌面库: {} 张（{}）", entries.size(), d);
    }

    /** 保存牌面时先登记占位条目：新图在后台编码写盘期间按名字可查，不触发全库重扫。 */
    public static void registerPending(String fileName, Path path, int width, int height) {
        if (fileName == null || fileName.isEmpty() || path == null || width <= 0 || height <= 0) return;
        Entry pe = new Entry(0, fileName, path, width, height);
        pe.pending = true;
        PENDING.put(fileName, pe);
        List<Entry> list = new ArrayList<>(entries);
        boolean replaced = false;
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).fileName.equalsIgnoreCase(fileName)) {
                Entry e = new Entry(i, fileName, path, width, height);
                e.pending = true;
                e.thumbnail = list.get(i).thumbnail;
                list.set(i, e);
                replaced = true;
                break;
            }
        }
        if (!replaced) {
            Entry e = new Entry(list.size(), fileName, path, width, height);
            e.pending = true;
            list.add(e);
        }
        entries = list;
        FULL_CACHE.remove(fileName);
    }

    /** 后台写完牌面后回主线程放行，revision 自增让所有贴图签名重新解析到新图。 */
    public static void finishPending(String fileName) {
        if (fileName == null || fileName.isEmpty()) return;
        Entry info = PENDING.remove(fileName);
        boolean present = false;
        for (Entry e : entries) {
            if (e.fileName.equalsIgnoreCase(fileName)) {
                e.pending = false;
                present = true;
                break;
            }
        }
        if (!present && info != null) {
            List<Entry> list = new ArrayList<>(entries);
            list.add(new Entry(list.size(), info.fileName, info.path, info.width, info.height));
            entries = list;
        }
        FULL_CACHE.remove(fileName);
        revision++;
        touchDirStamp();
    }

    /** 写盘失败时撤回占位条目，避免它一直停在不可读状态。 */
    public static void dropPending(String fileName) {
        if (fileName == null || fileName.isEmpty()) return;
        PENDING.remove(fileName);
        List<Entry> list = new ArrayList<>(entries);
        boolean removed = false;
        for (int i = list.size() - 1; i >= 0; i--) {
            if (list.get(i).fileName.equalsIgnoreCase(fileName)) {
                list.remove(i);
                removed = true;
            }
        }
        if (removed) {
            List<Entry> rebuilt = new ArrayList<>(list.size());
            for (int i = 0; i < list.size(); i++) {
                Entry o = list.get(i);
                Entry e = new Entry(i, o.fileName, o.path, o.width, o.height);
                e.pending = o.pending;
                e.thumbnail = o.thumbnail;
                rebuilt.add(e);
            }
            entries = rebuilt;
            FULL_CACHE.remove(fileName);
            revision++;
        }
        touchDirStamp();
    }

    private static void touchDirStamp() {
        try {
            scannedStamp = Files.getLastModifiedTime(dir()).toMillis();
        } catch (IOException ignored) {
        }
    }

    /** 本地图库版本号（每次 rescan 自增），供渲染器做贴图签名失效用 */
    public static long revision() {
        return revision;
    }

    public static List<Entry> all() {
        rescanIfChanged();
        return entries;
    }

    public static int size() {
        rescanIfChanged();
        return entries.size();
    }

    public static Entry at(int index) {
        rescanIfChanged();
        if (entries.isEmpty()) return null;
        int i = Math.floorMod(index, entries.size());
        return entries.get(i);
    }

    /** 按文件名找（跨服同步用它，比序号稳：两边文件列表可能不同） */
    public static Entry byName(String fileName) {
        if (fileName == null || fileName.isEmpty()) return null;
        rescanIfChanged();
        for (Entry e : entries) {
            if (e.fileName.equalsIgnoreCase(fileName)) return e;
        }
        return null;
    }

    /** 文件名在库里的序号；找不到返回 -1 */
    public static int indexOfName(String fileName) {
        if (fileName == null || fileName.isEmpty()) return -1;
        rescanIfChanged();
        for (int i = 0; i < entries.size(); i++) {
            if (entries.get(i).fileName.equalsIgnoreCase(fileName)) return i;
        }
        return -1;
    }

    /** 取整张图（带缓存）；失败返回 null */
    public static BufferedImage full(int index) {
        Entry e = at(index);
        if (e == null || e.pending || PENDING.containsKey(e.fileName)) return null;
        BufferedImage hit = FULL_CACHE.get(e.fileName);
        if (hit != null) return hit;
        try (var in = Files.newInputStream(e.path)) {
            BufferedImage img = ImageIO.read(in);
            if (img != null) {
                FULL_CACHE.put(e.fileName, img);
                return img;
            }
        } catch (IOException ex) {
            Lupai.LOG.error("读取图片失败 {}", e.path, ex);
        }
        return null;
    }

    /**
      * 把图片铺到牌面画布上。
      * <p>
      * 按「裁切铺满」（cover）取比例：短边铺满、长边居中裁掉，牌面不留蓝边。
      * 想改回留白居中版就把 max 换回 min。
     */
    public static BufferedImage fitToCanvas(int index, int canvasW, int canvasH) {
        BufferedImage src = full(index);
        if (src == null) return null;
        BufferedImage out = new BufferedImage(canvasW, canvasH, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setColor(new java.awt.Color(27, 78, 169));
        g.fillRect(0, 0, canvasW, canvasH);
        double scale = Math.max((double) canvasW / src.getWidth(), (double) canvasH / src.getHeight());
        int w = Math.max(1, (int) Math.round(src.getWidth() * scale));
        int h = Math.max(1, (int) Math.round(src.getHeight() * scale));
        g.drawImage(src, (canvasW - w) / 2, (canvasH - h) / 2, w, h, null);
        g.dispose();
        return out;
    }

    /** 列表缩略图（懒生成，64×64） */
    public static BufferedImage thumbnail(Entry e) {
        if (e.thumbnail != null) return e.thumbnail;
        BufferedImage src = full(e.index);
        if (src == null) return null;
        BufferedImage t = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = t.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        double scale = Math.min(64.0 / src.getWidth(), 64.0 / src.getHeight());
        int w = Math.max(1, (int) Math.round(src.getWidth() * scale));
        int h = Math.max(1, (int) Math.round(src.getHeight() * scale));
        g.drawImage(src, (64 - w) / 2, (64 - h) / 2, w, h, null);
        g.dispose();
        e.thumbnail = t;
        return t;
    }
}
