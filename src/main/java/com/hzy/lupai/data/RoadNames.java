package com.hzy.lupai.data;

import com.hzy.lupai.Lupai;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraftforge.fml.loading.FMLPaths;

import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

/**
 * 中文路名 → 英文。
 * <p>
 * 三层来源，先命中先用：
 * <ol>
 *   <li>{@code config/lupai/roads_en.json} —— 服主/玩家自己覆盖，最优先；</li>
 *   <li>{@link SignContent} 里的人工表 —— 老规矩，译得最讲究；</li>
 *   <li>{@code assets/lupai/roads_en.json} —— 内置拼音兜底（由 howtogo 全部路名批量生成），
 *       保证任何路名都有英文行，不会再出现「英文行还是中文」。</li>
 * </ol>
 * 内置表在构建期生成：`_gen_roads_en.py`（pypinyin 逐字拼 + 道路类型后缀英译）。
 */
public final class RoadNames {

    private static final Map<String, String> AUTO = new HashMap<>();
    private static final Map<String, String> USER = new HashMap<>();
    private static boolean loaded;

    private RoadNames() {
    }

    public static synchronized void load() {
        if (loaded) return;
        loaded = true;

        // 内置（classpath）
        try (var in = RoadNames.class.getResourceAsStream("/assets/lupai/roads_en.json")) {
            if (in != null) {
                try (Reader r = new InputStreamReader(in, StandardCharsets.UTF_8)) {
                    readInto(r, AUTO);
                }
            }
        } catch (Exception e) {
            Lupai.LOG.warn("读取内置英文路名表失败", e);
        }

        // 用户覆盖（游戏目录）；离线预览（无 Forge 环境）时这一步会失败，忽略即可
        try {
            Path user = FMLPaths.GAMEDIR.get().resolve("config").resolve("lupai").resolve("roads_en.json");
            if (Files.isRegularFile(user)) {
                try (Reader r = Files.newBufferedReader(user, StandardCharsets.UTF_8)) {
                    readInto(r, USER);
                }
            }
        } catch (Throwable ignored) {
        }
        Lupai.LOG.info("英文路名: 内置 {} 条 / 自定义 {} 条", AUTO.size(), USER.size());
    }

    private static void readInto(Reader r, Map<String, String> target) {
        JsonObject o = JsonParser.parseReader(r).getAsJsonObject();
        for (Map.Entry<String, JsonElement> e : o.entrySet()) {
            if (e.getValue().isJsonPrimitive()) {
                target.put(e.getKey(), e.getValue().getAsString());
            }
        }
    }

    /** 查表；没有就返回 null（调用方自己兜底） */
    public static String lookup(String cn) {
        load();
        String s = USER.get(cn);
        if (s != null && !s.isEmpty()) return s;
        s = AUTO.get(cn);
        return (s != null && !s.isEmpty()) ? s : null;
    }
}
