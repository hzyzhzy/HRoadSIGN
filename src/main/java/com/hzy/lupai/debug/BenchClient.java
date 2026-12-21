package com.hzy.lupai.debug;

import com.hzy.lupai.Lupai;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;

/**
  * 基准的客户端一半：两段采样，自动退出。
  * <p>
  * 进世界后第 8~16 秒采「空场景」基线，第 30~38 秒采「标准路口」帧率
  * （服务端在进服 24 秒时搭好场景），结果写进 latest.log：
  * <pre>
  * [lupai] BENCH_EMPTY fps=...
  * [lupai] BENCH_SCENE fps=...
  * </pre>
  * 两者的差就是这套模型+渲染器实际吃掉的帧时间。
 */
@Mod.EventBusSubscriber(modid = Lupai.MOD_ID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class BenchClient {

    private static final long EMPTY_AT = 8000L;
    private static final long WINDOW = 8000L;
    private static final long SCENE_AT = 30000L;

    private static long joinMs = -1L;
    private static long lastStatMs;
    /** true = 采完不退出，把实例留在原地让人进去看外观 */
    private static final boolean HOLD = Boolean.getBoolean("lupai.bench.hold");
    // 之前用「tick 计数 / 秒」当帧率 —— ClientTickEvent 固定 20/秒，永远输出 20.0，
    // 那其实是 TPS 不是 FPS。改成每秒采一次 Minecraft.getFps() 再平均。
    private static double fpsSum;
    private static int fpsSamples;
    private static long lastFpsMs;
    private static boolean shotTaken;
    /** 固定相机：光影的 TAA 在相机移动时会拖影，截图就看不清灯箱了 */
    private static double lockX, lockY, lockZ;
    private static boolean locked;
    private static long stageStart;
    private static int stage;          // 0 等待 / 1 空场景采样 / 2 等场景 / 3 场景采样 / 4 完成
    private static int frames;

    private BenchClient() {
    }

    @SubscribeEvent
    public static void onClientSetup(FMLClientSetupEvent e) {
        if (!BenchHarness.ENABLED && !BenchHarness.CLEAN_ONLY) return;
        net.minecraftforge.common.MinecraftForge.EVENT_BUS.addListener(BenchClient::onClientTick);
        Lupai.LOG.info("[lupai] BENCH client armed");
    }

    private static void onClientTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END || stage >= 4) return;
        if (!BenchHarness.ENABLED && !BenchHarness.CLEAN_ONLY) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;

        long now = System.currentTimeMillis();
        if (joinMs < 0) {
            joinMs = now;
            mc.player.setYRot(135.0f);
            mc.player.setXRot(12.0f);
            mc.options.renderDistance().set(8);
            mc.options.framerateLimit().set(260);
            // 垂直同步会把帧率锁成 60/30/20 这种档位，测不出真实差异
            mc.options.enableVsync().set(false);
            // 窗口失焦时 MC 会自动暂停 → 渲染停止、帧率虚高（实测出现过 436 fps 的假数据）
            mc.options.pauseOnLostFocus = false;
            // 窗口在后台时 MC 仍会弹暂停菜单，截图就拍到菜单：进了世界就强行关掉
            if (mc.screen != null) mc.setScreen(null);
            Lupai.LOG.info("[lupai] BENCH joined, fps cap {}, vsync {}, render distance {}",
                    mc.options.framerateLimit().get(), mc.options.enableVsync().get(),
                    mc.options.renderDistance().get());
            return;
        }
        long t = now - joinMs;
        // 窗口在后台时 MC 会反复弹暂停菜单，截图就拍到菜单：每 tick 关掉
        if (mc.screen instanceof net.minecraft.client.gui.screens.PauseScreen) mc.setScreen(null);
        if (!locked) {
            locked = true;
            lockX = mc.player.getX();
            lockY = mc.player.getY();
            lockZ = mc.player.getZ();
        } else {
            mc.player.setPos(lockX, lockY, lockZ);
            mc.player.setDeltaMovement(0.0, 0.0, 0.0);
        }
        if (BenchHarness.CLEAN_ONLY) {
            // 清理模式：等服务端扫完并 halt，这里兜底 25 秒后自己退出
            if (t > 25000L) {
                Lupai.LOG.info("[lupai] BENCH_CLEAN client exit");
                stage = 4;
                mc.stop();
            }
            return;
        }

        // 每秒吐一次「我们这套渲染器的 CPU 耗时」，这是优化效果的直接指标
        if (stage >= 1 && stage <= 3 && now - lastStatMs >= 1000L) {
            lastStatMs = now;
            if (BenchStats.renderCalls > 0) {
                Lupai.LOG.info("[lupai] BENCH_STATS stage={} calls={} avgUs={} totalMs={} pole={} body={} slot={} vboDraws={} vboAvg={} flush={}",
                        stage, BenchStats.renderCalls,
                        String.format("%.1f", BenchStats.renderNs / 1000.0 / BenchStats.renderCalls),
                        String.format("%.2f", BenchStats.renderNs / 1_000_000.0),
                        String.format("%.2f", BenchStats.poleNs / 1_000_000.0),
                        String.format("%.2f", BenchStats.bodyNs / 1_000_000.0),
                        String.format("%.2f", BenchStats.rectNs / 1_000_000.0),
                        BenchStats.vboDraws,
                        BenchStats.vboDraws == 0 ? "0" : String.format("%.1f", (double) BenchStats.vboSize / BenchStats.vboDraws),
                        BenchStats.flushCalls);
            }
            BenchStats.reset();
        }

        switch (stage) {
            case 0 -> {
                if (t >= EMPTY_AT) {
                    stage = 1;
                    frames = 0;
                    fpsSum = 0;
                    fpsSamples = 0;
                    lastFpsMs = now;
                    stageStart = now;
                }
            }
            case 1 -> {
                frames++;
                if (now - lastFpsMs >= 1000L) { lastFpsMs = now; fpsSum += mc.getFps(); fpsSamples++; }
                if (now - stageStart >= WINDOW) {
                    Lupai.LOG.info("[lupai] BENCH_EMPTY fps={} samples={}",
                            String.format("%.1f", fpsSamples == 0 ? 0 : fpsSum / fpsSamples), fpsSamples, irisOn());
                    stage = 2;
                }
            }
            case 2 -> {
                if (t >= SCENE_AT) {
                    stage = 3;
                    frames = 0;
                    fpsSum = 0;
                    fpsSamples = 0;
                    lastFpsMs = now;
                    stageStart = now;
                }
            }
            case 3 -> {
                frames++;
                // 采样过半时抓一张图，用来肉眼确认灯箱/灯面是否画对（VBO 与逐顶点两条路对比）
                if (!shotTaken && now - stageStart > WINDOW / 2) {
                    shotTaken = true;
                    try {
                        net.minecraft.client.Screenshot.grab(mc.gameDirectory, mc.getMainRenderTarget(),
                                c -> Lupai.LOG.info("[lupai] BENCH_SCREENSHOT {}", c.getString()));
                    } catch (Throwable t2) {
                        Lupai.LOG.warn("[lupai] BENCH 截图失败: {}", t2.toString());
                    }
                }
                if (now - lastFpsMs >= 1000L) { lastFpsMs = now; fpsSum += mc.getFps(); fpsSamples++; }
                if (now - stageStart >= WINDOW) {
                    Lupai.LOG.info("[lupai] BENCH_SCENE fps={} samples={} iris={}",
                            String.format("%.1f", fpsSamples == 0 ? 0 : fpsSum / fpsSamples), fpsSamples, irisOn());
                    stage = 4;
                    if (!HOLD) mc.stop();
                }
            }
            default -> {
            }
        }
    }

    /** 光影是否真的启用（Iris 反射） */
    private static boolean irisOn() {
        try {
            Class<?> api = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
            Object inst = api.getMethod("getInstance").invoke(null);
            return Boolean.TRUE.equals(api.getMethod("isShaderPackInUse").invoke(inst));
        } catch (Throwable t) {
            return false;
        }
    }
}