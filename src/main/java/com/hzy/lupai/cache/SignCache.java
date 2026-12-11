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
        // ⚠ 这里不能整批删缓存。
        //    每块牌的缓存 key 里已经带了完整的内容签名：
        //    theme / 当前路名 / 交叉路名 / 朝向 / 路口距离 / 三个方向的路名距离 /
        //    是否手动编辑 / 手动文字的哈希。
        //    路网改动之后，没被影响到的牌算出来的 key 一模一样，重新渲染时直接命中旧 PNG；
        //    只有内容真的变了的牌才会算出新 key、生成新图。
        //    唯一必须清掉的是内存里解码好的 BufferedImage —— panel 是现算的，
        //    旧图的 CPU 副本没有意义（视频内存里那张在重启后本来也要重传）。
        IMG.clear();
        LAST_KEY = null;
        Path d = dir();
        try {
            try (Writer w = Files.newBufferedWriter(d.resolve(INDEX), StandardCharsets.UTF_8)) {
                w.write("{\"source\":\"" + fp + "\"}");
            }
            Lupai.LOG.info("howtogo 数据已变化（{}）：按内容签名逐块复用，不清空已有牌面", fp);
            pruneOld();
        } catch (IOException e) {
            Lupai.LOG.error("更新缓存索引失败", e);
        }
        return true;
    }

    /** 缓存文件上限；超了删最旧的，避免路网反复调整时无限堆积 */
    private static final int MAX_FILES = 600;

    private static void pruneOld() {
        Path d = dir();
        try {
            if (!Files.isDirectory(d)) return;
            java.util.List<Path> pngs;
            try (var s = Files.list(d)) {
                pngs = s.filter(p -> p.getFileName().toString().endsWith(".png"))
                        .collect(java.util.stream.Collectors.toList());
            }
            if (pngs.size() <= MAX_FILES) return;
            pngs.sort(java.util.Comparator.comparingLong(p -> {
                try {
                    return Files.getLastModifiedTime(p).toMillis();
                } catch (IOException e) {
                    return 0L;
                }
            }));
            int remove = pngs.size() - MAX_FILES;
            for (int i = 0; i < remove; i++) {
                try {
                    Files.deleteIfExists(pngs.get(i));
                } catch (IOException ignored) {
                }
            }
            Lupai.LOG.info("牌面缓存超过 {} 张，清掉最旧的 {} 张", MAX_FILES, remove);
        } catch (IOException ignored) {
        }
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

    /**
     * 后台落盘用的单线程。路牌贴图写盘是纯 IO，不该占主线程；
     * 单线程 + 队列也保证不会同时写爆磁盘。
     */
    private static final java.util.concurrent.ExecutorService WRITER =
            java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "lupai-signcache-writer");
                t.setDaemon(true);
                return t;
            });

    /**
     * 快速写 PNG：<b>压缩级别调到最低</b>。
     * <p>
     * {@code ImageIO.write} 默认用最高压缩，2268×1513 一张要几百毫秒到两秒；
     * 路牌贴图是「画一次、之后一直从磁盘读」，文件大一点完全无所谓，
     * 换成最快压缩能把首次生成的时间砍掉一大半。
     */
    private static void writeFastPng(BufferedImage img, Path target) throws IOException {
        try (var out = Files.newOutputStream(target)) {
            var writers = ImageIO.getImageWritersByFormatName("png");
            if (!writers.hasNext()) {
                ImageIO.write(img, "png", target.toFile());
                return;
            }
            var writer = writers.next();
            try (var ios = ImageIO.createImageOutputStream(out)) {
                writer.setOutput(ios);
                var param = writer.getDefaultWriteParam();
                if (param.canWriteCompressed()) {
                    param.setCompressionMode(javax.imageio.ImageWriteParam.MODE_EXPLICIT);
                    param.setCompressionQuality(0.0f);      // 0 = 最快
                }
                writer.write(null, new javax.imageio.IIOImage(img, null, null), param);
            } finally {
                writer.dispose();
            }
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

    /** 位置的稳定标识，用作文件名前缀（负号换成 m，避免和分隔符冲突） */
    private static String ownerPrefix(net.minecraft.core.BlockPos pos) {
        if (pos == null) return "global";
        return Integer.toString(pos.getX()).replace('-', 'm')
                + "_" + Integer.toString(pos.getZ()).replace('-', 'm')
                + "_" + Integer.toString(pos.getY()).replace('-', 'm');
    }

    /**
     * 同一块牌只保留最新一张图。
     * <p>
     * 文件名是「位置前缀 + 内容哈希」，所以内容一变就会生成新文件；
     * 不清理的话，反复调路网会把同一块牌的每个历史版本都留下来
     * （实测一块牌堆过 7 个）。
     */
    private static void deleteOtherVersions(String prefix, Path keep) {
        Path d = dir();
        try (var s = Files.list(d)) {
            s.filter(p -> {
                String n = p.getFileName().toString();
                return n.startsWith(prefix + "_") && n.endsWith(".png") && !p.equals(keep);
            }).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (IOException ignored) {
                }
            });
        } catch (IOException ignored) {
        }
    }

    /**
     * 取贴图：内存命中直接返回；否则读缓存 PNG，没有才调用 painter 画一次并存盘。
     * <p>
     * {@code owner} 是这块牌的位置，用来保证「同一块牌只留最新一版」；
     * 传 null 表示不参与去重（全局图除外）。
     */
    public static BufferedImage getOrCreate(net.minecraft.core.BlockPos owner, String key,
                                            Supplier<BufferedImage> painter) {
        BufferedImage hit = IMG.get(key);
        if (hit != null) return hit;

        // ⚠⚠ <b>文件名只用「内容哈希」，绝不能再带位置前缀。</b>
        //   以前是 `位置前缀 + 内容哈希`，于是「内容和上一块完全一样、只是位置差几格」
        //   也会被当成新图：重新绘制 2268×1513 → ImageIO.write 落盘 → 再扫目录删旧版本。
        //   这就是「每放一块牌都卡一下」的真正来源（跟沥青探测无关，
        //   在没有沥青逻辑之前它就一直存在）。
        //   内容相同 ⇒ key 相同 ⇒ 同一个文件名 ⇒ 直接命中已有 PNG，零绘制零写盘。
        Path p = memo.get(key);
        if (p == null) {
            p = dir().resolve(shortHash(key) + ".png");
            memo.put(key, p);
        }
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
            // ⚠ 落盘<b>不占主线程</b>：2268×1513 的 PNG 用默认（最高）压缩写一次要几百毫秒
            //   到两秒，全压在主线程上就是「第一次放牌卡死」的主因。
            //   这里改成：画完立刻返回图片给渲染器，写盘丢到后台单线程，
            //   并且先写 .tmp 再原子改名 —— 否则后台还在写、这边就可能读到半截文件。
            final BufferedImage toWrite = img;
            final Path target = p;
            WRITER.execute(() -> {
                Path tmp = target.resolveSibling(target.getFileName() + ".tmp");
                try {
                    writeFastPng(toWrite, tmp);
                    try {
                        Files.move(tmp, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                                java.nio.file.StandardCopyOption.ATOMIC_MOVE);
                    } catch (Exception atomicFail) {
                        Files.move(tmp, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                    }
                    Lupai.LOG.info("牌面已绘制并缓存: {}", target.getFileName());
                } catch (Exception e) {
                    Lupai.LOG.warn("写入缓存失败: {}", target, e);
                    try {
                        Files.deleteIfExists(tmp);
                    } catch (Exception ignored) {
                    }
                }
            });
        }
        IMG.put(key, img);
        LAST_KEY = key;
        return img;
    }
}
