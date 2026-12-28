package com.hzy.lupai.client;

import com.hzy.lupai.Lupai;
import com.hzy.lupai.block.CopperTextConfig;
import java.util.concurrent.CompletableFuture;
import net.minecraft.core.BlockPos;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.repository.FolderRepositorySource;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.PackSource;
import net.minecraft.network.chat.Component;
import net.minecraftforge.event.AddPackFindersEvent;
import net.minecraftforge.fml.loading.FMLPaths;

import javax.imageio.ImageIO;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.font.FontRenderContext;
import java.awt.font.GlyphVector;
import java.awt.geom.Area;
import java.awt.geom.AffineTransform;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/** 铜字逐方块动态生成反照率、法线与 LabPBR 图，并写入运行时资源包供光影加载。 */
public final class CopperTextTextures {
    private CopperTextTextures() {}

    public record Layout(int texW, int texH, float widthBlocks, float heightBlocks, float strokePx) {}
    public record Tex(ResourceLocation loc, Layout layout, String hash, int slot, boolean shaders) {}
    public record LodTex(ResourceLocation loc, float widthBlocks, float heightBlocks, String hash) {}

    /** 近景主贴图的可变视角高光：法线场和底色只算一次，视角变化时逐像素合成后直接上传。 */
    private static final class Live {
        final int w, h, slot;
        final boolean shaders;
        final int[] base, pixels, indices;
        CompletableFuture<Void> pending;
        final byte[] nx, ny, cover, edge;
        final NativeImage image;
        final DynamicTexture texture;
        final float[] last = new float[7];
        boolean hasLast;
        BlockPos owner;
        long lastNs;

        Live(int w, int h, int slot, boolean shaders, int[] base, byte[] nx, byte[] ny, byte[] cover, byte[] edge,
             NativeImage image, DynamicTexture texture) {
            this.w = w; this.h = h; this.slot = slot; this.shaders = shaders;
            this.base = base; this.nx = nx; this.ny = ny; this.cover = cover; this.edge = edge;
            int count = 0;
            for (byte c : cover) if (c != 0) count++;
            indices = new int[count];
            pixels = new int[count];
            for (int i = 0, j = 0; i < cover.length; i++) if (cover[i] != 0) indices[j++] = i;
            this.image = image; this.texture = texture;
        }
    }

    private static final int GLYPH_HEIGHT_PX = 512, MAX_NEAR_WIDTH = 8192, MAX_LOD_H = 96, SLOT_COUNT = 128;
    private static final String TEX_VERSION = "v13";
    /** nh 查表；视角方向本身连续参与计算，查表只压缩 pow 成本，不量化视角。 */
    private static final float[] SPEC_LUT = new float[1025];
    static {
        for (int i = 0; i <= 1024; i++) {
            float nh = i / 1024f;
            SPEC_LUT[i] = (float) Math.min(1.0, Math.pow(nh, 100) * 1.35 + Math.pow(nh, 32) * .20);
        }
    }
    private static final float VIEW_STEP_COS = (float) Math.cos(Math.toRadians(.22));
    private static final long LIVE_MIN_GAP_NS = 33_000_000L;

    private static boolean shaderSurface;
    private static boolean packEnsured;
    private static final java.util.Set<String> PENDING = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private static final java.util.concurrent.ExecutorService GEN = java.util.concurrent.Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "lupai-copper-gen");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY + 1);
        return t;
    });
    private static ResourceLocation placeholderLoc;
    private static final Map<String, Integer> SLOT_OF_HASH = new LinkedHashMap<>();
    private static final Map<Integer, String> HASH_OF_SLOT = new LinkedHashMap<>();
    private static boolean slotsLoaded;
    private static int nextSlot;
    private static final Map<String, Layout> LAYOUTS = new LinkedHashMap<>(64, .75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Layout> e) { return size() > 256; }
    };
    private static final Map<String, Tex> NEAR = new LinkedHashMap<>(64, .75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Tex> e) { return size() > 160; }
    };
    private static final Map<String, Live> LIVE = new LinkedHashMap<>(16, .75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Live> e) { return size() > 12; }
    };
    private record CopyKey(String hash, BlockPos pos) {}
    private record Copy(ResourceLocation loc, Live live) {}
    private static final Map<CopyKey, Copy> COPIES = new LinkedHashMap<>(16, .75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<CopyKey, Copy> entry) {
            if (size() <= 12) return false;
            Minecraft.getInstance().getTextureManager().release(entry.getValue().loc());
            return true;
        }
    };
    private static final Map<String, LodTex> LOD = new LinkedHashMap<>(64, .75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, LodTex> e) { return size() > 320; }
    };

    public static Path packRoot() {
        return FMLPaths.CONFIGDIR.get().resolve("lupai").resolve("dynamic_packs").resolve("copper_runtime");
    }

    public static Path texDir() {
        return packRoot().resolve("assets").resolve("lupai").resolve("textures").resolve("copper_dyn");
    }

    public static Path slotsFile() {
        return packRoot().resolve("copper_slots.txt");
    }

    public static void ensurePack() {
        if (packEnsured) return;
        packEnsured = true;
        try {
            Files.createDirectories(texDir());
            Path meta = packRoot().resolve("pack.mcmeta");
            if (!Files.isRegularFile(meta)) Files.writeString(meta,
                    "{\"pack\":{\"pack_format\":15,\"description\":\"HZY Road Signs copper runtime textures\"}}");
            loadSlots();
        } catch (Throwable t) {
            Lupai.LOG.warn("[lupai] 创建铜字动态资源包失败", t);
        }
    }

    private static ResourceLocation placeholderLoc() {
        if (placeholderLoc != null) return placeholderLoc;
        ResourceLocation loc = new ResourceLocation(Lupai.MOD_ID, "textures/copper_dyn/loading.png");
        try {
            BufferedImage im = new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB);
            for (int y = 0; y < 8; y++) for (int x = 0; x < 8; x++) im.setRGB(x, y, 0xFFB87333);
            uploadDynamic(loc, im);
        } catch (Throwable ignored) { }
        placeholderLoc = loc;
        return loc;
    }

    private static byte[] dummyPng() {
        try {
            BufferedImage im = new BufferedImage(2, 2, BufferedImage.TYPE_INT_ARGB);
            int px = 0xFFB87333;
            for (int y = 0; y < 2; y++) for (int x = 0; x < 2; x++) im.setRGB(x, y, px);
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            ImageIO.write(im, "png", out);
            return out.toByteArray();
        } catch (Throwable t) { return new byte[0]; }
    }

    private static String slotStem(int slot) { return String.format("slot_%03d", slot); }

    private static synchronized void loadSlots() {
        if (slotsLoaded) return;
        slotsLoaded = true;
        Path f = slotsFile();
        try {
            if (Files.isRegularFile(f)) for (String line : Files.readAllLines(f)) {
                String[] a = line.split("=");
                if (a.length != 2) continue;
                int slot = Integer.parseInt(a[1].trim());
                if (slot < 0 || slot >= SLOT_COUNT) continue;
                String key = a[0].trim();
                // 只保留当前版本/当前哈希格式的槽映射；旧版滑杆参数化哈希不再占用槽位。
                if (!key.endsWith(TEX_VERSION + "b") && !key.endsWith(TEX_VERSION + "s")) continue;
                if (key.length() != 16 + TEX_VERSION.length() + 1) continue;
                SLOT_OF_HASH.put(key, slot);
                HASH_OF_SLOT.put(slot, key);
            }
        } catch (Throwable ignored) { }
    }

    private static synchronized void saveSlots() {
        try {
            Files.createDirectories(packRoot());
            StringBuilder sb = new StringBuilder();
            for (Map.Entry<String, Integer> e : SLOT_OF_HASH.entrySet())
                sb.append(e.getKey()).append('=').append(e.getValue()).append('\n');
            Files.writeString(slotsFile(), sb.toString());
        } catch (Throwable ignored) { }
    }

    private static synchronized int slotFor(String hash) {
        loadSlots();
        Integer old = SLOT_OF_HASH.get(hash);
        if (old != null) return old;
        int slot = -1;
        for (int i = 0; i < SLOT_COUNT; i++) if (!HASH_OF_SLOT.containsKey(i)) { slot = i; break; }
        if (slot < 0) {
            slot = Math.floorMod(nextSlot++, SLOT_COUNT);
            String evicted = HASH_OF_SLOT.remove(slot);
            if (evicted != null) {
                SLOT_OF_HASH.remove(evicted);
                evictCaches(evicted);
            }
        }
        SLOT_OF_HASH.put(hash, slot);
        HASH_OF_SLOT.put(slot, hash);
        // 新配置拿到一个曾被别的配置用过的槽：旧 PNG 必须丢弃，ensure 才会按新配置重画。
        try {
            String stem = slotStem(slot);
            Files.deleteIfExists(texDir().resolve(stem + ".png"));
            Files.deleteIfExists(texDir().resolve(stem + "_n.png"));
            Files.deleteIfExists(texDir().resolve(stem + "_s.png"));
        } catch (Throwable ignored) { }
        saveSlots();
        return slot;
    }

    private static void evictCaches(String slotKey) {
        if (slotKey == null || slotKey.length() <= TEX_VERSION.length() + 1) return;
        String raw = slotKey.substring(0, slotKey.length() - TEX_VERSION.length() - 1);
        NEAR.remove(raw);
        LIVE.remove(raw);
        LOD.remove(raw);
        var it = COPIES.entrySet().iterator();
        while (it.hasNext()) {
            var e = it.next();
            if (raw.equals(e.getKey().hash())) {
                Minecraft.getInstance().getTextureManager().release(e.getValue().loc());
                it.remove();
            }
        }
    }

    public static void addPackFinder(AddPackFindersEvent event) {
        if (event.getPackType() != PackType.CLIENT_RESOURCES) return;
        ensurePack();
        event.addRepositorySource(sink -> {
            Pack.ResourcesSupplier supplier = FolderRepositorySource.detectPackResources(packRoot(), false);
            Pack pack = Pack.readMetaAndCreate("lupai_copper_runtime", Component.literal("HZY Road Signs copper runtime"),
                    true, supplier, PackType.CLIENT_RESOURCES, Pack.Position.TOP, PackSource.BUILT_IN);
            if (pack != null) sink.accept(pack);
        });
    }

    public static Layout layout(CopperTextConfig cfg) {
        String key = cfg.text() + "|" + cfg.font() + "|" + cfg.size() + "|" + cfg.thickness() + "|" + (cfg.vertical() ? "v" : "h");
        Layout old = LAYOUTS.get(key);
        if (old != null) return old;
        Font base = SignDataProvider.fontFor(cfg.font()).deriveFont(96f);
        BufferedImage tmp = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = tmp.createGraphics();
        FontMetrics fm = g.getFontMetrics(base);
        float adv = fm.stringWidth(cfg.text());
        int chars = Math.max(1, cfg.text().codePointCount(0, cfg.text().length()));
        g.dispose();
        float stroke = cfg.thickness() * 1.6f;
        float logicalW, logicalH;
        if (cfg.vertical()) {
            float maxAdv = 0f;
            for (int off = 0, n = cfg.text().length(); off < n; ) {
                int cp = cfg.text().codePointAt(off);
                off += Character.charCount(cp);
                maxAdv = Math.max(maxAdv, fm.stringWidth(new String(Character.toChars(cp))));
            }
            logicalW = Math.max(24f, maxAdv + stroke + 4f);
            logicalH = Math.max(24f, chars * 96f * 1.12f + stroke + 4f);
        } else {
            logicalW = Math.max(24f, adv + stroke + 4f);
            logicalH = 96f + stroke + 4f;
        }
        // 每个字保持相同的 512px 像素高度，沿横向按字数延展；仅超长文本受最大宽度约束。
        float scale = GLYPH_HEIGHT_PX / 96f;
        scale = Math.min(scale, Math.min(MAX_NEAR_WIDTH / logicalW, MAX_NEAR_WIDTH / logicalH));
        int W = Math.max(8, Math.round(logicalW * scale)), H = Math.max(8, Math.round(logicalH * scale));
        float wb = logicalW / 96f * cfg.size(), hb = logicalH / 96f * cfg.size();
        Layout l = new Layout(W, H, wb, hb, stroke);
        LAYOUTS.put(key, l);
        return l;
    }

    public static Tex ensure(CopperTextConfig cfg) {
        boolean shaders = TrafficLightRenderer.irisInUse();
        boolean modeChanged = shaderSurface != shaders;
        if (modeChanged) {
            NEAR.clear();
            LIVE.clear();
            for (Copy copy : COPIES.values()) Minecraft.getInstance().getTextureManager().release(copy.loc());
            COPIES.clear();
            shaderSurface = shaders;
        }
        String hash = cfg.hash();
        int slot = slotFor(hash + TEX_VERSION + (shaders ? "s" : "b"));
        Tex old = NEAR.get(hash);
        if (!modeChanged && old != null && old.slot() == slot && old.shaders() == shaders) return old;
        Layout layout = layout(cfg);
        String stem = slotStem(slot);
        ResourceLocation loc = new ResourceLocation(Lupai.MOD_ID, "textures/copper_dyn/" + stem + ".png");
        ResourceLocation nloc = new ResourceLocation(Lupai.MOD_ID, "textures/copper_dyn/" + stem + "_n.png");
        ResourceLocation sloc = new ResourceLocation(Lupai.MOD_ID, "textures/copper_dyn/" + stem + "_s.png");
        Tex placeholder = new Tex(placeholderLoc(), layout, hash, slot, shaders);
        NEAR.put(hash, placeholder);
        final String pkey = hash + (shaders ? "s" : "b");
        if (!PENDING.add(pkey)) return placeholder;
        final CopperTextConfig fcfg = cfg;
        final Layout flayout = layout;
        final int fslot = slot;
        final boolean fshaders = shaders;
        final String fhash = hash, fstem = stem;
        GEN.submit(() -> generateAsync(fcfg, flayout, fhash, pkey, fslot, fshaders, loc, nloc, sloc, fstem));
        return placeholder;
    }

    private record LiveData(int w, int h, int[] base, byte[] nx, byte[] ny, byte[] cover, byte[] edge) {}

    private static void generateAsync(CopperTextConfig cfg, Layout layout, String hash, String pkey, int slot, boolean shaders,
                                      ResourceLocation loc, ResourceLocation nloc, ResourceLocation sloc, String stem) {
        try {
            Path dir = texDir();
            Path base = dir.resolve(stem + ".png"), np = dir.resolve(stem + "_n.png"), sp = dir.resolve(stem + "_s.png");
            BufferedImage albedo = null, normal = null, spec = null;
            float[] mask;
            boolean reusable = Files.isRegularFile(base) && Files.isRegularFile(np) && Files.isRegularFile(sp)
                    && Files.size(base) > 256 && Files.size(np) > 256 && Files.size(sp) > 100;
            if (reusable) {
                albedo = ImageIO.read(base.toFile());
                normal = ImageIO.read(np.toFile());
                spec = ImageIO.read(sp.toFile());
                reusable = albedo != null && normal != null && spec != null
                        && albedo.getWidth() == layout.texW() && albedo.getHeight() == layout.texH();
            }
            if (!reusable) {
                mask = renderMask(cfg, layout, layout.texW(), layout.texH());
                Surface surface = surface(mask, layout, cfg, shaders);
                albedo = surface.albedo(); normal = surface.normal(); spec = surface.spec();
                Files.createDirectories(dir);
                ImageIO.write(albedo, "png", base.toFile());
                ImageIO.write(normal, "png", np.toFile());
                ImageIO.write(spec, "png", sp.toFile());
            } else {
                mask = renderMask(cfg, layout, layout.texW(), layout.texH());
            }
            LiveData data = prepareLiveData(cfg, layout, albedo, mask);
            final BufferedImage falbedo = albedo, fnormal = normal, fspec = spec;
            Minecraft.getInstance().execute(() -> finishAsync(cfg, layout, hash, pkey, slot, shaders, loc, nloc, sloc, falbedo, fnormal, fspec, data));
        } catch (Throwable t) {
            Lupai.LOG.warn("[lupai] 铜字后台生成失败 {}: {}", cfg.text(), t.toString());
            Minecraft.getInstance().execute(() -> {
                PENDING.remove(pkey);
                if (shaderSurface == shaders) NEAR.remove(hash);
            });
        }
    }

    private static void finishAsync(CopperTextConfig cfg, Layout layout, String hash, String pkey, int slot, boolean shaders,
                                    ResourceLocation loc, ResourceLocation nloc, ResourceLocation sloc,
                                    BufferedImage albedo, BufferedImage normal, BufferedImage spec, LiveData data) {
        PENDING.remove(pkey);
        if (shaderSurface != shaders) return;
        try {
            DynamicTexture baseTex = uploadDynamic(loc, albedo);
            uploadDynamic(nloc, normal);
            uploadDynamic(sloc, spec);
            LIVE.remove(hash);
            if (baseTex != null) {
                Live live = new Live(data.w, data.h, slot, shaders, data.base, data.nx, data.ny, data.cover, data.edge, baseTex.getPixels(), baseTex);
                LIVE.put(hash, live);
            }
            Tex tex = new Tex(loc, layout, hash, slot, shaders);
            NEAR.put(hash, tex);
        } catch (Throwable t) {
            Lupai.LOG.warn("[lupai] 铜字纹理注册失败 {}: {}", cfg.text(), t.toString());
        }
    }

    public static LodTex lod(CopperTextConfig cfg) {
        String hash = cfg.hash();
        LodTex old = LOD.get(hash);
        if (old != null) return old;
        Layout l = layout(cfg);
        int H = MAX_LOD_H;
        int W = Math.max(16, Math.min(512, Math.round(H * l.widthBlocks() / Math.max(.01f, l.heightBlocks()))));
        BufferedImage img = new BufferedImage(W, H, BufferedImage.TYPE_INT_ARGB);
        try {
            float[] mask = renderMaskAt(cfg, l, W, H);
            int r = (cfg.color() >> 16) & 255, gg = (cfg.color() >> 8) & 255, b = cfg.color() & 255;
            for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) {
                int a = Math.max(0, Math.min(255, Math.round(mask[y * W + x] * 255f)));
                // 透明像素仍保留铜色 RGB，避免低清贴图线性过滤时把透明黑混成粗黑边。
                img.setRGB(x, y, (a << 24) | (r << 16) | (gg << 8) | b);
            }
            ResourceLocation loc = new ResourceLocation(Lupai.MOD_ID, "textures/copper_dyn/lod_" + hash + ".png");
            uploadDynamic(loc, img);
            LodTex tex = new LodTex(loc, l.widthBlocks(), l.heightBlocks(), hash);
            LOD.put(hash, tex);
            return tex;
        } catch (Throwable t) {
            ResourceLocation loc = new ResourceLocation(Lupai.MOD_ID, "textures/copper_dyn/lod_missing.png");
            LodTex tex = new LodTex(loc, l.widthBlocks(), l.heightBlocks(), hash);
            LOD.put(hash, tex);
            return tex;
        }
    }

    /**
     * 每帧在近景渲染前调用：相机局部坐标经正/背面切线基换算为纹理空间视线，
     * 把连续法线高光写入主 albedo。主层 entityCutout 在开/关光影下走同一条可见路径，
     * 不再依赖光影是否采样动态 _n/_s 或是否保留半透明叠加层。
     */
    public static ResourceLocation applyView(CopperTextConfig cfg, Tex tex, BlockPos pos,
                                             float lx, float ly, float lz, boolean front) {
        if (PENDING.contains(tex.hash() + (tex.shaders() ? "s" : "b"))) return tex.loc();
        Live live = LIVE.get(tex.hash());
        if (live == null || live.slot != tex.slot() || live.shaders != tex.shaders()) {
            live = rebuildLive(cfg, tex);
            if (live == null) return tex.loc();
        }
        if (live.owner == null) live.owner = pos.immutable();
        ResourceLocation loc = tex.loc();
        // 同款字共享不可变材质，不共享视点或待上传的像素。
        if (!live.owner.equals(pos)) {
            CopyKey key = new CopyKey(tex.hash(), pos.immutable());
            Copy copy = COPIES.get(key);
            if (copy == null || copy.live().base != live.base) {
                var tm = Minecraft.getInstance().getTextureManager();
                if (copy != null) tm.release(copy.loc());
                NativeImage image = new NativeImage(live.w, live.h, false);
                image.copyFrom(live.image);
                DynamicTexture texture = new DynamicTexture(image);
                Live instance = new Live(live.w, live.h, live.slot, live.shaders, live.base,
                        live.nx, live.ny, live.cover, live.edge, image, texture);
                copy = new Copy(tm.register("lupai_copper", texture), instance);
                COPIES.put(key, copy);
            }
            loc = copy.loc();
            live = copy.live();
        }
        updateView(live, cfg, tex, lx, ly, lz, front);
        return loc;
    }

    private static void updateView(Live live, CopperTextConfig cfg, Tex tex, float lx, float ly, float lz, boolean front) {
        if (live.pending != null) {
            if (!live.pending.isDone()) return;
            live.pending.join();
            live.pending = null;
            if (live.texture.getPixels() != live.image) {
                LIVE.remove(tex.hash());
                return;
            }
            for (int j = 0; j < live.indices.length; j++) {
                int i = live.indices[j];
                live.image.setPixelRGBA(i % live.w, i / live.w, live.pixels[j]);
            }
            live.texture.upload();
        }
        // 背面 UV 水平镜像，切线基为 (-x, +y, -z)：x 与 z 分量都要取反，否则背面的高光运动方向相反。
        float sx = front ? lx : -lx;
        float sy = ly;
        float sz = front ? lz : -lz;
        if (sz < .0001f) sz = .0001f;
        float inv = 1f / (float) Math.sqrt(sx * sx + sy * sy + sz * sz);
        float vx = sx * inv, vy = sy * inv, vz = sz * inv;
        boolean paramsChanged = !live.hasLast || live.last[4] != cfg.reflection()
                || live.last[5] != cfg.highlightWidth() || live.last[6] != cfg.brightness();
        if (live.hasLast && !paramsChanged) {
            float dot = live.last[0] * vx + live.last[1] * vy + live.last[2] * vz;
            if (dot >= VIEW_STEP_COS && Math.abs(live.last[3] - inv) < .005f * inv) return;
        }
        long now = System.nanoTime();
        if (now - live.lastNs < LIVE_MIN_GAP_NS) return;
        live.lastNs = now;
        live.hasLast = true;
        live.last[0] = vx; live.last[1] = vy; live.last[2] = vz;
        live.last[3] = inv;
        live.last[4] = cfg.reflection(); live.last[5] = cfg.highlightWidth(); live.last[6] = cfg.brightness();
        // 工作线程只写 Java 数组，纹理重载或淘汰时不会访问已释放的 NativeImage。
        Live target = live;
        float distance = sz;
        live.pending = CompletableFuture.runAsync(() -> compose(target, tex.layout(), sx, sy, distance, cfg));
    }

    private static Live rebuildLive(CopperTextConfig cfg, Tex tex) {
        try {
            Layout layout = tex.layout();
            BufferedImage albedo = ImageIO.read(texDir().resolve(slotStem(tex.slot()) + ".png").toFile());
            if (albedo == null) {
                float[] mask = renderMask(cfg, layout, layout.texW(), layout.texH());
                albedo = surface(mask, layout, cfg, tex.shaders()).albedo();
            }
            DynamicTexture dt = uploadDynamic(tex.loc(), albedo);
            if (dt == null) return null;
            Live live = buildLive(cfg, layout, tex.slot(), tex.shaders(), albedo, dt);
            if (live != null) LIVE.put(tex.hash(), live);
            return live;
        } catch (Throwable t) {
            return null;
        }
    }

    private static Live buildLive(CopperTextConfig cfg, Layout layout, int slot, boolean shaders,
                                  BufferedImage albedo, DynamicTexture texture) {
        int w = layout.texW(), h = layout.texH();
        if (albedo.getWidth() != w || albedo.getHeight() != h || texture.getPixels() == null) return null;
        LiveData d = prepareLiveData(cfg, layout, albedo, renderMask(cfg, layout, layout.texW(), layout.texH()));
        return new Live(d.w, d.h, slot, shaders, d.base, d.nx, d.ny, d.cover, d.edge, texture.getPixels(), texture);
    }

    /** 纯CPU数组计算，可在后台线程运行；不触碰OpenGL纹理。 */
    private static LiveData prepareLiveData(CopperTextConfig cfg, Layout layout, BufferedImage albedo, float[] mask) {
        int w = layout.texW(), h = layout.texH();
        int n = w * h;
        float glyphPx = glyphPixelHeight(layout, cfg);
        float refPx = cfg.vertical() ? glyphPx * 1.06f : h;
        int r = Math.max(1, Math.round(refPx * (.010f + .0015f * cfg.thickness())));
        float[] height = blur(blur(blur(mask, w, h, r), w, h, r), w, h, r);
        int crownRadius = r * 4;
        float[] crown = blur(blur(mask, w, h, crownRadius), w, h, crownRadius);
        for (int i = 0; i < height.length; i++) height[i] += .19f * crown[i];
        float depth = (r + .5f) * (2.35f + .09f * cfg.thickness());
        int[] base = new int[n];
        byte[] nx = new byte[n], ny = new byte[n], cover = new byte[n];
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int i = y * w + x;
            base[i] = albedo.getRGB(x, y);
            float m = Math.max(0f, Math.min(1f, mask[i]));
            cover[i] = (byte) Math.round(m * 127f);
            if (m <= .001f) continue;
            float dx = height[Math.max(0, i - 1)] - height[Math.min(n - 1, i + 1)];
            float dy = height[Math.min(n - 1, i + w)] - height[Math.max(0, i - w)];
            float nz = 1f / (float) Math.sqrt(1 + depth * depth * (dx * dx + dy * dy));
            nx[i] = (byte) Math.round(dx * depth * nz * 127f);
            ny[i] = (byte) Math.round(dy * depth * nz * 127f);
        }
        // 用真实笔画内侧距离生成边缘权重：限制定向光在平面上的响应。
        float[] dist = new float[n];
        float far = 1e6f, diag = 1.41421356f;
        for (int i = 0; i < n; i++) dist[i] = mask[i] > .05f ? far : 0f;
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int i = y * w + x;
            if (dist[i] <= 0f) continue;
            float v = dist[i];
            if (x > 0) v = Math.min(v, dist[i - 1] + 1f);
            if (y > 0) {
                v = Math.min(v, dist[i - w] + 1f);
                if (x > 0) v = Math.min(v, dist[i - w - 1] + diag);
                if (x + 1 < w) v = Math.min(v, dist[i - w + 1] + diag);
            }
            dist[i] = v;
        }
        for (int y = h - 1; y >= 0; y--) for (int x = w - 1; x >= 0; x--) {
            int i = y * w + x;
            if (dist[i] <= 0f) continue;
            float v = dist[i];
            if (x + 1 < w) v = Math.min(v, dist[i + 1] + 1f);
            if (y + 1 < h) {
                v = Math.min(v, dist[i + w] + 1f);
                if (x + 1 < w) v = Math.min(v, dist[i + w + 1] + diag);
                if (x > 0) v = Math.min(v, dist[i + w - 1] + diag);
            }
            dist[i] = v;
        }
        byte[] edge = new byte[n];
        float edgeRadius = Math.max(4f, r * 2.4f);
        for (int i = 0; i < n; i++) {
            if (mask[i] <= .001f) continue;
            float t = Math.max(0f, Math.min(1f, 1f - dist[i] / edgeRadius));
            float s = t * t * (3f - 2f * t);
            edge[i] = (byte) Math.round(s * 127f);
        }
        return new LiveData(w, h, base, nx, ny, cover, edge);
    }

    private static float glyphPixelHeight(Layout l, CopperTextConfig cfg) {
        return Math.max(1f, l.texW() * cfg.size() / Math.max(1e-4f, l.widthBlocks()));
    }

    private static void compose(Live live, Layout layout, float sx, float sy, float sz, CopperTextConfig cfg) {
        int w = live.w, h = live.h;
        boolean silver = cfg.color() == 0xCED2D6;
        // 默认 1 保持原观感，向 3 只温和加宽，避免三条反光合并成整片白色。
        float highlightWidth = 1f / Math.max(.35f, 1f + (cfg.highlightWidth() - 1f) * .55f);
        float dx = layout.widthBlocks() / w, dy = layout.heightBlocks() / h;
        int[] base = live.base;
        byte[] nx = live.nx, ny = live.ny, cover = live.cover;
        for (int j = 0; j < live.indices.length; j++) {
            int i = live.indices[j], x = i % w, y = i / w;
            int c = cover[i] & 255;
            float fx = nx[i] * (1f / 127f), fy = ny[i] * (1f / 127f);
            float fz = (float) Math.sqrt(Math.max(0f, 1f - fx * fx - fy * fy));
            float vx = sx - (x + .5f - w * .5f) * dx;
            float vy = sy + (y + .5f - h * .5f) * dy;
            float inv = 1f / (float) Math.sqrt(vx * vx + vy * vy + sz * sz);
            vx *= inv; vy *= inv;
            float vz = sz * inv;
            float nv = fx * vx + fy * vy + fz * vz;
            // 镜面方向采样斜向条形光源，平面上的反光也有透视视差。
            float rx = 2 * nv * fx - vx, ry = 2 * nv * fy - vy;
            float strip = rx + .38f * ry;
            float reflection = .76f * peak(strip - .07f, 23f / highlightWidth) + .43f * peak(strip + .48f, 31f / highlightWidth)
                    + .45f * peak(strip - .58f, 31f / highlightWidth);
            float hx = vx - .42f, hy = vy + .62f, hz = vz + .67f;
            float nh = (fx * hx + fy * hy + fz * hz) / (float) Math.sqrt(hx * hx + hy * hy + hz * hz);
            float key = nh <= 0f ? 0f : SPEC_LUT[Math.min(1024, (int) (nh * 1024f))];
            float edge = (live.edge[i] & 255) / 127f;
            float sp = nv <= 0 ? 0 : Math.min(1f, reflection + key * edge * 1.7f) * c / 127f;
            assert sp >= 0 && sp <= 1;
            int argb = base[i];
            int a = argb >>> 24;
            int r0 = (argb >> 16) & 255, g0 = (argb >> 8) & 255, b0 = argb & 255;
            if (silver) {
                // 银白底色给镜面亮带留出动态范围，暗带模拟地面反射。
                float tone = .87f - .24f * peak(ry + .28f * rx - .15f, 8f);
                r0 = Math.round(r0 * tone);
                g0 = Math.round(g0 * tone);
                b0 = Math.round(b0 * tone);
                sp = Math.min(1f, sp * 1.65f);
            }
            sp = Math.min(1f, sp * cfg.reflection());
            float brightnessScale = cfg.brightness();
            r0 = Math.min(255, Math.round(r0 * brightnessScale));
            g0 = Math.min(255, Math.round(g0 * brightnessScale));
            b0 = Math.min(255, Math.round(b0 * brightnessScale));
            // 底色明暗只缩放底色，镜面反射独立叠加，改亮度不会连带改变反射强弱。
            int r = Math.min(255, r0 + Math.round(255 * sp));
            int g = Math.min(255, g0 + Math.round(255 * sp));
            int b = Math.min(255, b0 + Math.round(255 * sp));
            live.pixels[j] = (a << 24) | (b << 16) | (g << 8) | r;
        }
    }

    public static void tick(Minecraft mc) { }
    public static void deferReloadAfterEditor() { }

    private static float[] renderMask(CopperTextConfig cfg, Layout l, int W, int H) {
        return renderMaskAt(cfg, l, W, H);
    }

    private static float[] renderMaskAt(CopperTextConfig cfg, Layout l, int W, int H) {
        BufferedImage m = new BufferedImage(W, H, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = m.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        float logicalH = l.heightBlocks() * 96f / cfg.size();
        float sc = H / logicalH;
        float fontPx = 96f * sc;
        Font f = SignDataProvider.fontFor(cfg.font()).deriveFont(fontPx);
        String text = cfg.text();
        float strokePx = cfg.thickness() * 1.6f * sc;
        Area area = new Area();
        if (cfg.vertical()) {
            float step = fontPx * 1.12f, cursor = 0f;
            for (int off = 0, len = text.length(); off < len; ) {
                int cp = text.codePointAt(off);
                off += Character.charCount(cp);
                String ch = new String(Character.toChars(cp));
                GlyphVector gv = f.createGlyphVector(g.getFontRenderContext(), ch);
                Shape outline = gv.getOutline();
                Rectangle2D gb = outline.getBounds2D();
                if (gb.getWidth() > 0 && gb.getHeight() > 0) {
                    Shape placed = AffineTransform.getTranslateInstance(-gb.getCenterX(), step * .5f - gb.getCenterY()).createTransformedShape(outline);
                    Area cell = new Area(placed);
                    if (strokePx > .1f) cell.add(new Area(new BasicStroke(strokePx, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND).createStrokedShape(placed)));
                    cell.transform(AffineTransform.getTranslateInstance(0, cursor));
                    area.add(cell);
                }
                cursor += step;
            }
        } else {
            GlyphVector gv = f.createGlyphVector(g.getFontRenderContext(), text);
            Shape outline = gv.getOutline();
            area = new Area(outline);
            if (strokePx > .1f) area.add(new Area(new BasicStroke(strokePx, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND).createStrokedShape(outline)));
        }
        Rectangle2D bb = area.getBounds2D();
        // 长行远景有宽度上限，按实际墨迹缩放，避免首尾和下伸笔画被裁掉。
        double fit = Math.min(1, Math.min((W - 2) / bb.getWidth(), (H - 2) / bb.getHeight()));
        AffineTransform center = AffineTransform.getTranslateInstance(W * .5, H * .5);
        center.scale(fit, fit);
        center.translate(-bb.getCenterX(), -bb.getCenterY());
        area.transform(center);
        g.setColor(Color.WHITE);
        g.fill(area);
        g.dispose();
        float[] mask = new float[W * H];
        for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) mask[y * W + x] = ((m.getRGB(x, y) >>> 24) & 255) / 255f;
        return mask;
    }

    private static float[] blur(float[] src, int W, int H, int r) {
        float[] tmp = new float[src.length], out = new float[src.length];
        int n = r * 2 + 1;
        for (int y = 0; y < H; y++) {
            float sum = 0;
            for (int x = -r; x <= r; x++) sum += src[y * W + clamp(x, 0, W - 1)];
            for (int x = 0; x < W; x++) {
                tmp[y * W + x] = sum / n;
                int add = clamp(x + r + 1, 0, W - 1), rem = clamp(x - r, 0, W - 1);
                sum += src[y * W + add] - src[y * W + rem];
            }
        }
        for (int x = 0; x < W; x++) {
            float sum = 0;
            for (int y = -r; y <= r; y++) sum += tmp[clamp(y, 0, H - 1) * W + x];
            for (int y = 0; y < H; y++) {
                out[y * W + x] = sum / n;
                int add = clamp(y + r + 1, 0, H - 1), rem = clamp(y - r, 0, H - 1);
                sum += tmp[add * W + x] - tmp[rem * W + x];
            }
        }
        return out;
    }

    private record Surface(BufferedImage albedo, BufferedImage normal, BufferedImage spec) {}

    private static Surface surface(float[] mask, Layout l, CopperTextConfig cfg, boolean shaders) {
        int w = l.texW(), h = l.texH();
        BufferedImage albedo = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        BufferedImage normal = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        BufferedImage spec = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        float glyphPx = glyphPixelHeight(l, cfg);
        float refPx = cfg.vertical() ? glyphPx * 1.06f : h;
        float patternPx = cfg.vertical() ? glyphPx * 1.06f : h;
        int r = Math.max(1, Math.round(refPx * (.010f + .0015f * cfg.thickness())));
        float[] height = blur(blur(blur(mask, w, h, r), w, h, r), w, h, r);
        // 宽面保留微弧，移动视角时反射能扫过笔画中心。
        int crownRadius = r * 4;
        float[] crown = blur(blur(mask, w, h, crownRadius), w, h, crownRadius);
        for (int i = 0; i < height.length; i++) height[i] += .19f * crown[i];
        float depth = (r + .5f) * (2.35f + .09f * cfg.thickness());
        int red = cfg.color() >> 16 & 255, green = cfg.color() >> 8 & 255, blue = cfg.color() & 255;
        // LabPBR：G=255 用反照率决定金属颜色，A=255 保留给无自发光材质。
        int emission = cfg.glow() ? 254 : 0;
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int i = y * w + x;
            if (mask[i] == 0) {
                normal.setRGB(x, y, 0xFF8080FF);
                spec.setRGB(x, y, 0x00CEFF00);
                continue;
            }
            float dx = height[Math.max(0, i - 1)] - height[Math.min(mask.length - 1, i + 1)];
            float dy = height[Math.min(mask.length - 1, i + w)] - height[Math.max(0, i - w)];
            float nz = 1f / (float) Math.sqrt(1 + depth * depth * (dx * dx + dy * dy));
            float nx = dx * depth * nz, ny = dy * depth * nz;
            // 图像行向下，切线空间的 +Y 向上。B 是环境遮蔽，不是法线 Z。
            int nr = Math.round((1 + nx) * 127.5f), ng = Math.round((1 + ny) * 127.5f);
            normal.setRGB(x, y, 0xFF0000FF | nr << 16 | ng << 8);

            float bevel = 1 - nz;
            float key = -.58f * nx + .81f * ny;
            float u = (float) x / patternPx, v = (float) y / patternPx;
            float sweep = v + .26f * u + .05f * (float) Math.sin(6 * u);
            float band = (float) Math.cos(8 * sweep - 2.2f);
            float brush = noise(x / 32, y) * .024f + noise(x, y) * .012f;
            float shade = 1.05f + .14f * band + brush + .31f * key - .73f * bevel;
            float shine = .14f + .11f * band + (.62f + .74f * key) * peak(nz - .79f, 8f)
                    + .24f * peak(nz - .49f, 25f) * Math.max(0, -key);
            if (shaders) {
                shade = 1.04f + .045f * band + brush - .13f * bevel + .12f * key;
                shine = .12f + .10f * band + (.30f + .48f * key) * peak(nz - .80f, 8f)
                        + .12f * peak(nz - .50f, 25f) * Math.max(0, -key);
            }
            int cr = polish(red, shade, shine), cg = polish(green, shade, shine), cb = polish(blue, shade, shine);
            albedo.setRGB(x, y, Math.round(mask[i] * 255) << 24 | cr << 16 | cg << 8 | cb);
            int smooth = Math.round(193 + 28 * bevel + 240 * brush);
            spec.setRGB(x, y, emission << 24 | smooth << 16 | 0xFF00);
        }
        return new Surface(albedo, normal, spec);
    }

    private static float peak(float offset, float sharpness) {
        float d = offset * sharpness;
        return 1 / (1 + d * d);
    }

    private static int polish(int channel, float shade, float shine) {
        float value = channel * shade;
        return clamp255(Math.round(value + (255 - value) * shine));
    }

    private static float noise(int x, int y) {
        int n = x * 0x1f123bb5 + y * 0x5f356495;
        n = (n ^ n >>> 16) * 0x7feb352d;
        return n / 2147483648f;
    }

    private static DynamicTexture uploadDynamic(ResourceLocation loc, BufferedImage img) {
        try {
            var tm = Minecraft.getInstance().getTextureManager();
            tm.release(loc);
            int w = img.getWidth(), h = img.getHeight();
            NativeImage ni = new NativeImage(NativeImage.Format.RGBA, w, h, false);
            for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
                int argb = img.getRGB(x, y);
                int a = argb >>> 24, r = (argb >> 16) & 255, g = (argb >> 8) & 255, b = argb & 255;
                ni.setPixelRGBA(x, y, (a << 24) | (b << 16) | (g << 8) | r);
            }
            DynamicTexture tex = new MipDynamicTexture(ni);
            tm.register(loc, tex);
            return tex;
        } catch (Throwable ignored) { return null; }
    }

    /**
     * 铜字贴图会随视角频繁重传；每次上传后刷新 mipmap 并设为线性过滤，
     * 否则缩小采样仍是最近邻/旧 mip，稍远就会闪烁。
     */
    private static final class MipDynamicTexture extends DynamicTexture {
        MipDynamicTexture(NativeImage image) {
            super(image);
        }

        @Override
        public void upload() {
            super.upload();
            if (getPixels() == null) return;
            com.mojang.blaze3d.platform.GlStateManager._bindTexture(getId());
            com.mojang.blaze3d.platform.GlStateManager._texParameter(
                    org.lwjgl.opengl.GL11.GL_TEXTURE_2D, org.lwjgl.opengl.GL11.GL_TEXTURE_MIN_FILTER,
                    org.lwjgl.opengl.GL11.GL_LINEAR_MIPMAP_LINEAR);
            com.mojang.blaze3d.platform.GlStateManager._texParameter(
                    org.lwjgl.opengl.GL11.GL_TEXTURE_2D, org.lwjgl.opengl.GL11.GL_TEXTURE_MAG_FILTER,
                    org.lwjgl.opengl.GL11.GL_LINEAR);
            org.lwjgl.opengl.GL30.glGenerateMipmap(org.lwjgl.opengl.GL11.GL_TEXTURE_2D);
        }
    }

    private static int clamp(int v, int lo, int hi) { return v < lo ? lo : Math.min(v, hi); }
    private static int clamp255(int v) { return Math.max(0, Math.min(255, v)); }
}
