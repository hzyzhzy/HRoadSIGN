package com.hzy.lupai.debug;

import com.hzy.lupai.Lupai;
import com.hzy.lupai.block.ModBlocks;
import com.hzy.lupai.block.SignBlock;
import com.hzy.lupai.block.TrafficLightBlock;
import com.hzy.lupai.block.TrafficLightBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.server.ServerLifecycleHooks;

/**
 * 性能基准场景：一个「标准路口」。
 * <p>
 * 只有加了 JVM 参数 {@code -Dlupai.bench=true} 才会启动（构建时用 {@code gradlew runClient -Pbench}）。
 * 服务端侧在玩家附近一次性搭好：
 * <ul>
 *   <li>4 根灯柱，每根横杆上挂 <b>3 个灯箱</b>（圆形 + 左转箭头 + 直行箭头）</li>
 *   <li>4 块大牌（门架式指路牌）</li>
 *   <li>4 块小牌</li>
 * </ul>
 * 客户端侧由 {@link BenchClient} 采样帧率并自动退出游戏，结果写进 latest.log 的
 * {@code BENCH_RESULT} 一行。
 */
public final class BenchHarness {

    public static final boolean ENABLED = Boolean.getBoolean("lupai.bench");
    /** 只清理：把玩家附近本模组的方块全删掉，然后存档退出（清除历次基准留下的路口） */
    public static final boolean CLEAN_ONLY = Boolean.getBoolean("lupai.bench.clean");

    private static int waitTicks;
    private static boolean built;

    private BenchHarness() {
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        if (!ENABLED && !CLEAN_ONLY) return;
        if (built) return;
        MinecraftServer srv = ServerLifecycleHooks.getCurrentServer();
        if (srv == null) return;
        if (srv.getPlayerList().getPlayers().isEmpty()) return;
        ServerPlayer player = srv.getPlayerList().getPlayers().get(0);
        ServerLevel lv = player.serverLevel();

        if (CLEAN_ONLY) {
            if (++waitTicks < 40) return;
            clean(lv, player.blockPosition(), 96);
            srv.saveAllChunks(true, true, true);
            Lupai.LOG.info("[lupai] BENCH_CLEAN done");
            built = true;
            // ⚠ 不要 srv.halt(false)：那会把客户端踢成「连接已丢失 ClosedChannelException」窗口。
            //   交给 BenchClient 到点自己 mc.stop()，走正常退出流程。
            return;
        }

        // ⚠ 清理必须<b>提前</b>做：空场景基线采样在进服后 8~16 秒，
        //   如果等 24 秒才清，那一段测的其实是上一次留下的场景（实测 calls 100+）。
        if (++waitTicks == 40) {
            clean(lv, player.blockPosition(), 96);
            return;
        }
        // 服务端在进服 24s 后才搭场景，客户端 30s 后测「有场景」。
        if (waitTicks < 480) return;
        build(lv, player.blockPosition());
        built = true;
        Lupai.LOG.info("[lupai] BENCH_SCENE_BUILT at {}", player.blockPosition());
    }

    /** 删掉附近所有本模组的方块（基准场景反复搭建会累积，先清一遍） */
    private static void clean(ServerLevel lv, BlockPos c, int r) {
        java.util.Set<net.minecraft.world.level.block.Block> ids = java.util.Set.of(
                ModBlocks.SMALL_SIGN.get(), ModBlocks.BIG_SIGN.get(),
                ModBlocks.POSTER_SIGN.get(), ModBlocks.TRAFFIC_LIGHT.get());
        int n = 0, chunks = 0;
        // ⚠ 不要用 "遍历每个坐标再 isLoaded" 的写法：区块没加载时全返回空气，
        //   实测会一个都删不掉（removed 0）。直接遍历<b>已加载区块的方块实体表</b>，
        //   本模组的每一件都是 BE，覆盖得到、也快得多。
        int cx = c.getX() >> 4, cz = c.getZ() >> 4;
        int rc = Math.max(1, r >> 4);
        for (int x = cx - rc; x <= cx + rc; x++) {
            for (int z = cz - rc; z <= cz + rc; z++) {
                net.minecraft.world.level.chunk.LevelChunk chunk =
                        lv.getChunk(x, z);
                if (chunk == null) continue;
                chunks++;
                for (BlockPos p : new java.util.ArrayList<>(chunk.getBlockEntities().keySet())) {
                    if (ids.contains(lv.getBlockState(p).getBlock())) {
                        lv.setBlockAndUpdate(p, Blocks.AIR.defaultBlockState());
                        n++;
                    }
                }
            }
        }
        Lupai.LOG.info("[lupai] BENCH_CLEAN removed {} blocks in {} chunks (r={})", n, chunks, r);
    }

    private static void build(ServerLevel lv, BlockPos c) {
        // 平整地面，避免地形起伏遮住视角
        BlockState ground = Blocks.SMOOTH_STONE.defaultBlockState();
        for (int dx = -24; dx <= 24; dx++) {
            for (int dz = -24; dz <= 24; dz++) {
                lv.setBlockAndUpdate(c.offset(dx, -1, dz), ground);
                for (int dy = 0; dy <= 10; dy++) {
                    BlockPos q = c.offset(dx, dy, dz);
                    if (!lv.getBlockState(q).isAir()) lv.setBlockAndUpdate(q, Blocks.AIR.defaultBlockState());
                }
            }
        }

        int[][] corners = {{-9, -9}, {9, -9}, {9, 9}, {-9, 9}};
        for (int i = 0; i < 4; i++) {
            Direction facing = Direction.from2DDataValue(i);
            BlockPos pole = c.offset(corners[i][0], 0, corners[i][1]);
            lv.setBlockAndUpdate(pole, ModBlocks.TRAFFIC_LIGHT.get().defaultBlockState()
                    .setValue(TrafficLightBlock.FACING, facing));
            if (lv.getBlockEntity(pole) instanceof TrafficLightBlockEntity be) {
                be.setArmLength(3);
                be.setSlot(0, TrafficLightBlockEntity.SLOT_LIGHT_FULL);
                be.setSlot(1, TrafficLightBlockEntity.SLOT_LIGHT_LEFT);
                be.setSlot(2, TrafficLightBlockEntity.SLOT_LIGHT_STRAIGHT);
                be.sync();
            }

            // 大牌：贴着柱子外侧
            BlockPos big = pole.offset(corners[i][0] > 0 ? 4 : -4, 0, 0);
            lv.setBlockAndUpdate(big, ModBlocks.BIG_SIGN.get().defaultBlockState()
                    .setValue(SignBlock.FACING, facing));
            if (lv.getBlockEntity(big) instanceof com.hzy.lupai.block.SignBlockEntity sbe) {
                // 大牌的内容不是「手填路名」，而是按位置从路网数据算出来的
                // （SignContent.bigAt）；基准点通常不在路口上，所以直接把一份
                // 编好的 Panel 灌进去，保证测试里有字可看、也有真正的绘制量。
                fillBigPanel(sbe, i);
            }

            // 小牌：贴着柱子另一侧
            BlockPos small = pole.offset(0, 0, corners[i][1] > 0 ? 4 : -4);
            lv.setBlockAndUpdate(small, ModBlocks.SMALL_SIGN.get().defaultBlockState()
                    .setValue(SignBlock.FACING, facing));
            if (lv.getBlockEntity(small) instanceof com.hzy.lupai.block.SignBlockEntity sbe) {
                sbe.setRoad(ROADS[(i + 2) & 3][0], ROADS[(i + 2) & 3][1]);
                sbe.setManualEdit(true);
                sbe.sync();
            }
        }
    }

    /** 注入四条真实路名：测试实例的 howtogo 数据不一定覆盖到基准点 */
    private static final String[][] ROADS = {
            {"北二环路", "North 2nd Ring Rd"},
            {"和平东街", "Heping East St"},
            {"学院南路", "Xueyuan South Rd"},
            {"建国门外大街", "Jianguomenwai Ave"},
    };

    private static final String[] DIR_CN = {"北", "东", "南", "西"};

    /** 给大牌灌一份 Panel：顶部主路名 / 中间横跨路 / 左右转弯去向 */
    private static void fillBigPanel(com.hzy.lupai.block.SignBlockEntity sbe, int i) {
        var p = new com.hzy.lupai.data.JunctionFinder.Panel();
        p.heading = DIR_CN[i & 3];
        p.deg = (i & 3) * 90;
        p.current = ROADS[i & 3][0];
        p.cross = ROADS[(i + 1) & 3][0];
        p.junctionDist = 120 + i * 40;
        p.ahead.add(new com.hzy.lupai.data.JunctionFinder.Hit(ROADS[(i + 2) & 3][0], 300 + i * 100));
        p.ahead.add(new com.hzy.lupai.data.JunctionFinder.Hit(ROADS[(i + 3) & 3][0], 600 + i * 100));
        p.left.add(new com.hzy.lupai.data.JunctionFinder.Hit(ROADS[(i + 1) & 3][0], 200));
        p.right.add(new com.hzy.lupai.data.JunctionFinder.Hit(ROADS[(i + 2) & 3][0], 250));
        sbe.setLayoutJson(com.hzy.lupai.data.SignContent.encode(p));
        sbe.setBuildVer(com.hzy.lupai.data.SignContent.BUILD_VER);
        sbe.setManualEdit(true);
        sbe.sync();
    }
}
