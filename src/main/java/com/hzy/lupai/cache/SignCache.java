package com.hzy.lupai.cache;

import com.hzy.lupai.Lupai;
import net.minecraftforge.fml.loading.FMLPaths;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Supplier;

/**
 * 牌面贴图磁盘缓存。
 * <p>
 * 策略（按需求）：
 * <ul>
 *   <li>路牌首次生成时绘制一次；</li>
 *   <li>howtogo 数据（文件大小 + 修改时间）变化时，旧缓存整体失效；</li>
 *   <li>其余情况直接读缓存 PNG，不重复绘制。</li>
 * </ul>
 */
public final class SignCache {

    private static final String DIR_NAME = "lupai_cache";
    private static final String INDEX = "_index.json";

    private static Path dir;
    /** 当前数据指纹 */
    private static String dataHash = "";
    /** key -> png 路径 */
    private static final Map<String, Path> memo = new HashMap<>();
    /**
     * key -> 已解码的图。<b>必须有这一层</b>：getOrCreate 每帧都会被渲染器调用，
     * 只靠磁盘的话就是每帧每块牌 ImageIO.read 一张 2268×1513 的 PNG —— 实测这就是
     * 视角里有牌子就掉帧的元凶（跟模型面数关系不大）。
     */
    private static final Map<String, BufferedImage> IMG = new HashMap<>();

    /** 最近一次返回的 key：渲染器把图上传到 GPU 后调 releaseLast() 释放 CPU 副本 */
    private static String LAST_KEY;

    /** 上传 GPU 之后调用：丢掉刚用过的那张 BufferedImage（13 MB/张），避免内存无限涨 */
    public static void releaseLast() {
        if (LAST_KEY != null) {
            IMG.remove(LAST_KEY);
            LAST_KEY = null;
        }
    }

    private SignCache() {
    }

    public static Path dir() {
        if (dir == null) {
            dir = FMLPaths.GAMEDIR.get().resolve(DIR_NAME);
            try {
                Files.createDirectories(dir);
            } catch (IOException e) {
                Lupai.LOG.error("无法创建缓存目录 {}", dir, e);
            }
        }
        return dir;
    }

    /** 计算数据指纹：文件大小 + 修改时间（避免全量哈希大文件） */
    public static String fingerprint(Path dataFile) {
        if (dataFile == null || !Files.exists(dataFile)) return "none";
        try {
            long size = Files.size(dataFile);
            long mtime = Files.getLastModifiedTime(dataFile).toMillis();
            return size + "-" + mtime;
        } catch (IOException e) {
            return "err";
        }
    }

    /**
     * 数据变化时清空缓存。
     *
     * @return true 表示确实清理过（缓存失效）
     */
    public static boolean syncDataVersion(Path dataFile) {
        String fp = fingerprint(dataFile);
        if (fp.equals(dataHash)) return false;
        dataHash = fp;
        memo.clear();
        IMG.clear();
        Path d = dir();
        try {
            if (Files.isDirectory(d)) {
                try (var s = Files.list(d)) {
                    s.filter(p -> p.getFileName().toString().endsWith(".png")).forEach(p -> {
                        try {
                            Files.deleteIfExists(p);
                        } catch (IOException ignored) {
                        }
                    });
                }
            }
            try (Writer w = Files.newBufferedWriter(d.resolve(INDEX), StandardCharsets.UTF_8)) {
                w.write("{\"source\":\"" + fp + "\"}");
            }
            Lupai.LOG.info("howtogo 数据已变化（{}），牌面缓存已清空", fp);
        } catch (IOException e) {
            Lupai.LOG.error("清理缓存失败", e);
        }
        return true;
    }

    private static String safeName(String key) {
        StringBuilder sb = new StringBuilder();
        for (char c : key.toCharArray()) {
            if (Character.isLetterOrDigit(c) || c == '_' || c == '-') sb.append(c);
            else sb.append('_');
        }
        if (sb.length() > 80) sb.setLength(80);
        // 加短哈希防碰撞
        return sb + "_" + shortHash(key);
    }

    private static String shortHash(String s) {
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");
            byte[] d = md.digest(s.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 4; i++) sb.append(String.format("%02x", d[i]));
            return sb.toString();
        } catch (Exception e) {
            return Integer.toHexString(s.hashCode());
        }
    }

    /** 缓存文件路径（不保证已生成） */
    public static Path pathFor(String key) {
        Path p = memo.get(key);
        if (p == null) {
            p = dir().resolve(safeName(key) + ".png");
            memo.put(key, p);
        }
        return p;
    }

    /**
     * 取贴图：内存命中直接返回；否则读缓存 PNG，没有才调用 painter 画一次并存盘。
     */
    public static BufferedImage getOrCreate(String key, Supplier<BufferedImage> painter) {
        BufferedImage hit = IMG.get(key);
        if (hit != null) return hit;

        Path p = pathFor(key);
        BufferedImage img = null;
        if (Files.exists(p)) {
            try {
                img = ImageIO.read(p.toFile());
            } catch (IOException e) {
                Lupai.LOG.warn("读取缓存失败，重新绘制: {}", p, e);
            }
        }
        if (img == null) {
            img = painter.get();
            if (img == null) return null;
            try {
                ImageIO.write(img, "png", p.toFile());
                Lupai.LOG.info("牌面已绘制并缓存: {}", p.getFileName());
            } catch (IOException e) {
                Lupai.LOG.error("写入缓存失败: {}", p, e);
            }
        }
        IMG.put(key, img);
        LAST_KEY = key;
        return img;
    }
}
