package com.hzy.lupai.block;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;

/** 铜字方块的纯配置，客户端近景贴图、服务端存盘与远景低清图共用。 */
public record CopperTextConfig(String text, String font, int color, float thickness, float size, boolean glow,
                               float reflection, float highlightWidth, float brightness, boolean vertical) {
    public CopperTextConfig(String text, String font, int color, float thickness, float size, boolean glow,
                            float reflection, float highlightWidth, float brightness) {
        this(text, font, color, thickness, size, glow, reflection, highlightWidth, brightness, false);
    }
    public static final int MAX_TEXT = 32;

    public CopperTextConfig {
        text = text == null ? "铜字" : text.replace('\n', ' ').replace('\r', ' ').trim();
        if (text.isEmpty()) text = "铜字";
        if (text.codePointCount(0, text.length()) > MAX_TEXT)
            text = text.substring(0, text.offsetByCodePoints(0, MAX_TEXT));
        font = font == null ? "" : font.trim();
        if (font.length() > 64) font = font.substring(0, 64);
        color = (color & 0xFFFFFF);
        thickness = Math.max(0f, Math.min(8f, thickness));
        float units = Math.round(size * 2f) / 2f;
        size = Math.max(0.5f, Math.min(16f, units));
        reflection = Float.isFinite(reflection) ? Math.max(0f, Math.min(2f, reflection)) : 1f;
        highlightWidth = Float.isFinite(highlightWidth) ? Math.max(.25f, Math.min(3f, highlightWidth)) : 1f;
        brightness = Float.isFinite(brightness) ? Math.max(.5f, Math.min(1.5f, brightness)) : 1f;
    }

    public int argb() { return 0xFF000000 | color; }

    public String hash() {
        try {
            // 三个光照参数只影响动态合成，不改变静态贴图槽，避免拖滑杆时不断淘汰重建纹理。
            String key = text + "\u0001" + font + "\u0001" + color + "\u0001" + thickness
                    + "\u0001" + size + "\u0001" + (glow ? 1 : 0) + "\u0001" + (vertical ? 1 : 0);
            byte[] d = MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 8; i++) sb.append(String.format("%02x", d[i] & 255));
            return sb.toString();
        } catch (Throwable t) {
            return Integer.toHexString(keyHash());
        }
    }

    private int keyHash() {
        return (text + font + color + thickness + size + glow + vertical).hashCode();
    }

    public String extra() {
        Base64.Encoder b = Base64.getUrlEncoder().withoutPadding();
        return b.encodeToString(text.getBytes(StandardCharsets.UTF_8)) + ";"
                + b.encodeToString(font.getBytes(StandardCharsets.UTF_8)) + ";" + color + ";" + thickness
                + ";" + size + ";" + (glow ? 1 : 0) + ";" + reflection + ";" + highlightWidth + ";" + brightness
                + ";" + (vertical ? 1 : 0);
    }

    public static CopperTextConfig fromExtra(String extra) {
        try {
            String[] a = extra.split(";");
            Base64.Decoder b = Base64.getUrlDecoder();
            String text = new String(b.decode(a[0]), StandardCharsets.UTF_8);
            String font = new String(b.decode(a[1]), StandardCharsets.UTF_8);
            int color = Integer.parseInt(a[2]);
            float thickness = Float.parseFloat(a[3]);
            float size = Float.parseFloat(a[4]);
            boolean glow = "1".equals(a[5]);
            float reflection = a.length > 6 ? Float.parseFloat(a[6]) : 1f;
            float highlightWidth = a.length > 7 ? Float.parseFloat(a[7]) : 1f;
            float brightness = a.length > 8 ? Float.parseFloat(a[8]) : 1f;
            boolean vertical = a.length > 9 && ("1".equals(a[9]) || "true".equalsIgnoreCase(a[9]));
            return new CopperTextConfig(text, font, color, thickness, size, glow, reflection, highlightWidth, brightness, vertical);
        } catch (Throwable t) {
            return new CopperTextConfig("铜字", "", 0xB87333, 1f, 1.5f, false, 1f, 1f, 1f);
        }
    }
}
