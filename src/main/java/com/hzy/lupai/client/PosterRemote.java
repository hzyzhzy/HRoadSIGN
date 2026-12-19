package com.hzy.lupai.client;

import com.hzy.lupai.Lupai;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** 龙门架海报直链图片：直接用 URL 在线加载（内存缓存 + 后台线程），不下载到海报库。 */
public final class PosterRemote {
    private static final Map<String, BufferedImage> CACHE = new ConcurrentHashMap<>();
    private static final Set<String> PENDING = ConcurrentHashMap.newKeySet();
    private static final Set<String> FAILED = ConcurrentHashMap.newKeySet();

    private PosterRemote() {
    }

    public static BufferedImage get(String url) {
        if (url == null) return null;
        BufferedImage im = CACHE.get(url);
        if (im != null) return im;
        if (FAILED.contains(url) || PENDING.contains(url)) return null;
        PENDING.add(url);
        Thread t = new Thread(() -> {
            try {
                HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
                c.setConnectTimeout(8000);
                c.setReadTimeout(15000);
                c.setInstanceFollowRedirects(true);
                c.setRequestProperty("User-Agent", "Mozilla/5.0 lupai");
                c.setRequestProperty("Accept", "image/*");
                int code = c.getResponseCode();
                if (code != 200) throw new IOException("HTTP " + code);
                byte[] data;
                try (InputStream in = c.getInputStream()) {
                    ByteArrayOutputStream bo = new ByteArrayOutputStream();
                    byte[] buf = new byte[8192];
                    int n, total = 0;
                    while ((n = in.read(buf)) > 0) {
                        total += n;
                        if (total > 16 * 1024 * 1024) throw new IOException("image > 16MB");
                        bo.write(buf, 0, n);
                    }
                    data = bo.toByteArray();
                }
                BufferedImage img = javax.imageio.ImageIO.read(new ByteArrayInputStream(data));
                if (img == null) throw new IOException("not an image");
                CACHE.put(url, img);
            } catch (Throwable e) {
                FAILED.add(url);
                Lupai.LOG.warn("[lupai] 直链图片加载失败 {}: {}", url, e.toString());
            } finally {
                PENDING.remove(url);
            }
        }, "lupai-url-poster");
        t.setDaemon(true);
        t.start();
        return null;
    }
}
