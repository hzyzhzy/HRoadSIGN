package com.hzy.lupai.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.fml.loading.FMLPaths;
import com.hzy.lupai.data.SignContent;
import com.hzy.lupai.data.JunctionFinder;
import com.hzy.lupai.data.AsphaltProbe;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * 路牌方块。两种规格：
 * <ul>
 *   <li>{@link Kind#SMALL} 小牌：约 1.8 宽 × 2.7 高（模型自身尺寸）</li>
 *   <li>{@link Kind#BIG} 大牌：牌面 6×4、总高 11 格</li>
 * </ul>
 * 方块本身只占 1×1×1 的格子，模型远超这个范围 —— 用 {@link net.minecraftforge.client.model.} 之外的
 * 自定义 TER 渲染，碰撞箱按需放大。
 */
public class SignBlock extends HorizontalDirectionalBlock implements EntityBlock {

    public enum Kind {SMALL, BIG, POSTER, /** 双面海报牌：整块牌外移，另一侧镜像一份，左右可分别选图 */ POSTER2}

    /** 最近一次算牌面时所在的世界，供静态探针使用 */
    private static Level currentLevel;

    /**
     * 路面高度探针：把「这个世界 + 沥青层」包成 {@link JunctionFinder.SurfaceProbe}。
     * <p>
     * ⚠ 必须是<b>唯一的静态实例</b>：{@code SignContent} 拿它判断「探针有没有换」，
     * 换了会强制重建整个路网。每次 new 一个 lambda 会导致每次算牌面都重载路网。
     */
    private static final JunctionFinder.SurfaceProbe PROBE = new JunctionFinder.SurfaceProbe() {
        @Override
        public boolean usable() {
            return currentLevel != null;
        }

        @Override
        public double roadY(int x, int z, double refY, int radius) {
            Level lv = currentLevel;
            return lv == null ? Double.NaN : AsphaltProbe.nearestLevel(lv, x, z, refY, 128, radius);
        }

        @Override
        public double groundY(int x, int z, double refY, int radius) {
            Level lv = currentLevel;
            return lv == null ? Double.NaN : AsphaltProbe.lowestLevel(lv, x, z, refY, 128, radius);
        }
    };

    /** 诊断用：探针状态和第一块牌的数据各只打一次（否则这么多牌会刷屏） */
    private static boolean PROBE_LOGGED;
    private static boolean PANEL_LOGGED;

    /**
     * 「这次没算出内容」的牌子 → 允许下次重试的 gameTime（失败退避）。
     * <p>
     * ⚠⚠ 为什么需要它：{@code fillContent} 在 {@code bigAt} 返回 null 时<b>故意不写</b>
     * {@code buildVer}（见那里的注释：算失败就写满版本，会把牌永久锁死在旧内容上）。
     * 代价是这块牌的 {@code getBuildVer() < BUILD_VER} 会<b>一直成立</b>，于是 ticker
     * 每 64 tick 就重跑一遍完整的最贵路径：
     * <ul>
     *   <li>{@code AsphaltProbe.nearestLevel(…,128,10)} —— 最坏 441 列 × 128 层 ≈ 5.6 万次读方块</li>
     *   <li>{@code SignContent.ensureLoaded} —— 目录遍历</li>
     *   <li>{@code bigAt} —— 遍历全部路口</li>
     *   <li>再加一次 {@code sbe.sync()} 发包</li>
     * </ul>
     * 一块「永远算不出来」的牌（区块没加载 / 附近没沥青 / 不在任何路口）＝ 每秒一次全量重算，
     * 世界里几十块这样的牌就是几十次/秒的尖峰。而全程只有一条 {@code PANEL_LOGGED} 日志，
     * 所以外部看起来是「日志很干净，帧时间却莫名爆炸」。
     * <p>
     * 退避 60 秒：既保住「区块加载后牌面能自愈」这条路，又不会一直烧 CPU。
     * 用静态 Map 而不是 BlockEntity 字段，是为了<b>不动存档格式</b>（BUILD_VER 那边还有别的任务在用）。
     */
    private static final Map<BlockPos, long[]> FAIL_BACKOFF = new ConcurrentHashMap<>();

    /** 第一次失败后等多久再试（tick）：10 秒 —— 玩家走回来时牌面不至于等太久 */
    private static final long FAIL_BACKOFF_TICKS = 200L;
    /** 退避上限（tick）：160 秒。长期算不出来的牌稳定在每 2~3 分钟试一次 */
    private static final long FAIL_BACKOFF_MAX_TICKS = 3200L;

    /**
     * 记一次「没算出内容」，失败次数越多等得越久（指数退避）。
     * <p>
     * 为什么要指数退避而不是固定间隔：
     * <ul>
     *   <li>固定短间隔（比如 10 秒）⇒ 长期算不出来的牌仍然周期性烧 CPU；</li>
     *   <li>固定长间隔（比如 60 秒）⇒ 玩家刚放牌/刚走近时，牌面要干等一分钟才出现。</li>
     * </ul>
     * 指数退避两者都要：首次失败 10 秒后就重试（保证"区块加载好 → 牌面自己出现"够快），
     * 连续失败则 20/40/80/160 秒逐步拉长，把长期无用功压到可以忽略。
     */
    private static void markFail(BlockPos pos, long gameTime) {
        if (FAIL_BACKOFF.size() > 4096) FAIL_BACKOFF.clear();
        BlockPos key = pos.immutable();
        long[] v = FAIL_BACKOFF.get(key);
        int strikes = v == null ? 1 : (int) v[1] + 1;
        long wait = Math.min(FAIL_BACKOFF_TICKS << Math.min(strikes - 1, 5), FAIL_BACKOFF_MAX_TICKS);
        FAIL_BACKOFF.put(key, new long[]{gameTime + wait, strikes});
    }

    public static final DirectionProperty FACING = HorizontalDirectionalBlock.FACING;

    private final Kind kind;

    public SignBlock(Properties props, Kind kind) {
        super(props);
        this.kind = kind;
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH));
    }

    public Kind kind() {
        return kind;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> b) {
        b.add(FACING);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        // 牌面朝向玩家（背对玩家视线方向）
        return defaultBlockState().setValue(FACING, ctx.getHorizontalDirection().getOpposite());
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new SignBlockEntity(pos, state);
    }

    /**
     * 放下路牌时（仅在服务端执行）把牌面内容算好写进 BlockEntity。
     * <p>
     * 这样多人游戏里所有客户端拿到的是同一份内容（服务端是唯一权威），
     * 客户端只负责按内容画图，不会出现「A 看到人民东路、B 看到旧数据」。
     */
    @Override
    public void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean moving) {
        super.onPlace(state, level, pos, oldState, moving);
        if (level.isClientSide) return;
        BlockEntity be = level.getBlockEntity(pos);
        if (be instanceof SignBlockEntity sbe) {
            // 只有「换成另一类方块」才算新牌子，清掉手动编辑回到自动内容；
            // 同类型方块的状态变化（改朝向、活塞推动、隔壁更新）不能擦掉用户编辑。
            if (oldState.getBlock() != state.getBlock()) {
                sbe.setManualEdit(false);
                sbe.clearCustomText();
            }
            fillContent(level, pos, sbe, state);
        }
    }

    /**
     * ⚠⚠ <b>旧牌自检重算 —— 这条是「改了取数逻辑，世界里已有的牌子却一点变化都没有」的根治。</b>
     * <p>
     * {@code fillContent} 只在 {@link #onPlace}（放置方块）时调用，也就是说
     * <b>已经放在世界里的牌子永远不会再走一遍服务端重算</b>。
     * 于是 `BUILD_VER` 明明 +1 了、缓存 key 也换代了，玩家看到的还是旧内容 ——
     * 因为 BlockEntity 里存的 {@code layoutJson} 一直是当年放置时算的那份。
     * <p>
     * 有了这个 ticker：每 tick 只做一次 int 比较，发现 {@code buildVer} 落后就重算并同步；
     * 算完 {@code buildVer} 被写成当前版本，之后再也不会重复。
     */
    @Override
    public <T extends net.minecraft.world.level.block.entity.BlockEntity>
    net.minecraft.world.level.block.entity.BlockEntityTicker<T> getTicker(
            Level level, BlockState state, net.minecraft.world.level.block.entity.BlockEntityType<T> type) {
        if (level.isClientSide) return null;
        return (lvl, pos, st, be) -> {
            if (lvl.isClientSide) return;
            // ★ 消费「渲染线程挂起的重载」。
            //   渲染线程发现路网文件变了之后<b>不敢就地重载</b>（实测会把主线程占死 45 秒，
            //   见 SignContent.PENDING_RELOAD 的注释），只留一个标记；
            //   这里在 Server thread 上把它做掉。
            //   ⚠ 间隔从 128 tick 收到 <b>8 tick（约 0.4 秒）</b>：128 tick 是 6.4 秒，
            //     玩家改完路名要干等 6 秒才看到新名字，体验很差。
            //   consumePendingReload() 是原子消费，几百块牌同一 tick 一起问也只有一个拿到 true，
            //   抢不到的那几个立刻返回，成本只有一次 CAS。
            if (((lvl.getGameTime() + pos.hashCode()) & 7L) == 0L
                    && SignContent.consumePendingReload()) {
                reloadRoadNet(lvl);
            }
            // ★★ 定期「嗅探」路网文件是否变了。
            //   ⚠⚠ 这一步以前没有，导致<b>改名后大牌永远不同步，必须打掉重放</b>：
            //     只有 fillContent 会调 ensureLoaded，而 fillContent 只在「牌面需要重算」时才跑；
            //     改名并不改 BUILD_VER，牌面都认为自己是新的 ⇒ 没人去检测文件变化 ⇒ 死锁。
            //   ensureLoaded 内部有 2 秒 TTL + fingerprint 缓存，平时就是几次 stat，很便宜。
            //   每 16 tick（约 0.8 秒）问一次，配合 pending 的 8 tick 消费，改名后 1 秒内就能生效。
            if (((lvl.getGameTime() + pos.hashCode()) & 15L) == 0L && SignContent.probeGate()) {
                List<Path> r2 = new ArrayList<>();
                String[] w2 = {null};
                collectDataRoots(lvl, r2, w2);
                currentLevel = lvl;
                SignContent.setSurfaceProbe(PROBE);
                SignContent.ensureLoadedForDimension(r2, w2[0], dimensionIdOf(lvl));
            }
            // 节流：每 64 tick 检查一次，并带上位置偏移，避免同一 tick 里几百块牌一起重算造成尖峰
            if (((lvl.getGameTime() + pos.hashCode()) & 63L) != 0L) return;
            if (be instanceof SignBlockEntity sbe && sbe.getBuildVer() < SignContent.cacheTag()) {
                // ★ 失败退避：上次没算出内容就先别急着重跑（详见 FAIL_BACKOFF 的注释）。
                //   没有这一道的话，「算不出来」的牌每 64 tick 就会重跑一次最贵路径，
                //   而且它永远不会自己变成「算得出来」以外的状态 —— 是持续性的 CPU 黑洞。
                long[] fb = FAIL_BACKOFF.get(pos);
                if (fb != null && lvl.getGameTime() < fb[0]) return;
                fillContent(lvl, pos, sbe, st);
            }
        };
    }

    /** 方块朝向 → 0北 1东 2南 3西 */
    public static int facingOf(BlockState state) {
        Direction dir = state.hasProperty(FACING) ? state.getValue(FACING) : Direction.NORTH;
        return switch (dir) {
            case EAST -> 1;
            case SOUTH -> 2;
            case WEST -> 3;
            default -> 0;
        };
    }

    /**
     * 收集路网候选目录；{@code worldKey[0]} 回填当前世界标识（null = 不做世界匹配）。
     * <p>
     * 抽出来是因为「算牌面」和「消费挂起重载」两处都要用同一套口径 ——
     * 一边按世界名匹配、另一边退回「最新一份」，就会出现两边选中不同目录、
     * 互相顶掉 {@code loadedFp} 然后反复重载的老问题。
     */
    private static void collectDataRoots(Level level, List<Path> roots, String[] worldKey) {
        if (level instanceof ServerLevel sl) {
            roots.add(sl.getServer().getWorldPath(LevelResource.ROOT)
                    .resolve("config").resolve("howtogo"));
            // ⚠ 服务端也必须按<b>世界名</b>匹配路网 —— 以前只传 roots，于是取「mtime 最新那份」，
            //   可能和客户端（带 worldKey）选到不同的目录。两边落点不同就会互相顶掉 loadedFp，
            //   反复重载；落点相同则「谁先算谁永久生效」，另一边的重算永远不生效。
            try {
                // 单人局：howtogo 的目录名是 sp_<世界名>，和客户端用同一套规则
                if (sl.getServer().isSingleplayer()) {
                    String ln = sl.getServer().getWorldData().getLevelName();
                    if (ln != null && !ln.isEmpty()) worldKey[0] = "sp_" + ln;
                }
                // 专用服务器保持 worldKey=null（退回「最新一份」）—— howtogo 那边目录名是
                // mp_<服务器IP>，在服务端拿不到可靠的外网 IP，硬拼反而选不中。
            } catch (Throwable ignored) {
                // 取不到就退回「最新一份」
            }
        }
        roots.add(FMLPaths.GAMEDIR.get().resolve("config").resolve("howtogo"));
    }

    /** 当前 Level 的维度 id（如 minecraft:overworld）；howtogo-connect 的内存路网按维度存（t13）。 */
    private static String dimensionIdOf(Level level) {
        try {
            return level == null ? null : level.dimension().location().toString();
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * 在 <b>Server thread</b> 上真正重载路网。
     * <p>
     * 由 {@link #getTicker} 在检测到 {@code SignContent.consumePendingReload()} 时调用 ——
     * 渲染线程只负责「发现变了」，重活在这里做（见 PENDING_RELOAD 的注释）。
     */
    private static void reloadRoadNet(Level level) {
        List<Path> roots = new ArrayList<>();
        String[] wk = {null};
        collectDataRoots(level, roots, wk);
        currentLevel = level;
        SignContent.setSurfaceProbe(PROBE);
        // ★ 计时：改名卡顿如果还出现，看这行就知道重载本身占了多少毫秒。
        //   这个值应该远小于 1000ms；如果几百毫秒以上，说明 findAll 里还有未缓存的热点。
        long t0 = System.nanoTime();
        boolean ok = SignContent.ensureLoadedForDimension(roots, wk[0], dimensionIdOf(level));
        long ms = (System.nanoTime() - t0) / 1_000_000L;
        if (ok) {
            com.hzy.lupai.Lupai.LOG.info(
                    "[lupai] 路网重载完成（服务端线程，耗时 {} ms，未阻塞渲染线程）", ms);
        }
    }

    /** 服务端算内容 → 写进 BE → 同步客户端 */
    public static void fillContent(Level level, BlockPos pos, SignBlockEntity sbe, BlockState state) {

        // 海报牌不跟路网走。
        // ⚠ 新放置的牌<b>不预填</b>「库里第一张」：原来这里取 PosterLibrary.at(0)，
        //   结果每放一块新牌都显示同一张图，看着像「继承了上一块的图片」。
        //   现在留空，等玩家用扳手自己选；牌面显示「未选择图片」占位。
        if (state.getBlock() instanceof SignBlock sb0 && (sb0.kind() == Kind.POSTER || sb0.kind() == Kind.POSTER2)) {
            sbe.setFacing(facingOf(state));
            sbe.setBuildVer(SignContent.cacheTag());
            sbe.setRoad("自定义图片", "Custom Image");
            sbe.setCacheKey("");
            sbe.sync();
            return;
        }

        List<Path> roots = new ArrayList<>();
        String[] wk = {null};
        collectDataRoots(level, roots, wk);
        String worldKey = wk[0];
        // ⚠ 探针必须是<b>同一个实例</b>（下面的静态 PROBE），不能每次 new 一个 lambda ——
        //   SignContent 用它判断「探针换了没有」，换了就会强制重载整个路网。
        currentLevel = level;
        SignContent.setSurfaceProbe(PROBE);
        if (!SignContent.ensureLoadedForDimension(roots, worldKey, dimensionIdOf(level))) {
            return;
        }

        Direction dir = state.hasProperty(FACING) ? state.getValue(FACING) : Direction.NORTH;
        int facing = switch (dir) {
            case EAST -> 1;
            case SOUTH -> 2;
            case WEST -> 3;
            default -> 0;
        };
        boolean big = state.getBlock() instanceof SignBlock sb
                && (sb.kind() == Kind.BIG || sb.kind() == Kind.POSTER || sb.kind() == Kind.POSTER2);
        double cx = pos.getX() + 0.5, cz = pos.getZ() + 0.5;

        sbe.setFacing(facing);
        // ⚠⚠ <b>BUILD_VER 必须等「真的算出来了」再写。</b>
        //   原来这一行在算牌面<b>之前</b>执行，于是一次算失败（探针没就绪 / 区块没加载 /
        //   层对不上返回 null）就会把 buildVer 标成最新版 ——
        //   服务端 ticker 从此不再触发、客户端也认为 BE 里的串是最新的，
        //   这块牌就此永久锁死在旧内容上，之后再怎么改逻辑都不会重算。
        //   现在：只有 bigAt 真的返回了内容才写满，返回 null 就保持过期，让 ticker 下次重试。
        if (big) {
            // ⚠ 层不能再拿「牌子自己的 y」去判 —— 路网里的 segment.y <b>根本不是世界高度</b>
            //   （tools/howtogo2traffic.py 开头就写明：那套数据是 MTR 的路径层，和地形无关）。
            //   本服实测：G1 首都高速在市区实际路面只有 84，数据里标成 96/137；
            //   机场大道同一条路标成 92/130/137/148；而 x=-516 那段「机场大道」
            //   实际是<b>地铁高架</b>，压根没有沥青。拿它当层判据，
            //   地面上的牌子就会读出头顶高架路口的数据（右栏写成几百米外的高架路名）。
            //   正确做法与车流转换脚本一致：<b>直接探这一列的沥青层</b>，取离牌子最近的那层。
            double roadY = AsphaltProbe.nearestLevel(level, pos.getX(), pos.getZ(), pos.getY(), 128);
            // 诊断：只打第一块牌，一次看清「探针装没装上 / 沥青探没探到 / 两边 y 差多少」。
            // 没有这条日志就说明 bigAt 那条路根本没走到。
            if (!PROBE_LOGGED) {
                PROBE_LOGGED = true;
                com.hzy.lupai.Lupai.LOG.info(
                        "[lupai] 路面探针 已装={} 沥青可用={} {}| 牌子y={} 沥青y={} → 用于选层的y={}",
                        SignContent.hasSurfaceProbe(), AsphaltProbe.active(), AsphaltProbe.whyInactive(),
                        pos.getY(), roadY, Double.isNaN(roadY) ? pos.getY() : roadY);
            }
            JunctionFinder.Panel p = SignContent.bigAt(cx, cz, Math.floorMod(facing + 2, 4),
                    Double.isNaN(roadY) ? pos.getY() : roadY
            );
            if (!PANEL_LOGGED) {
                PANEL_LOGGED = true;
                com.hzy.lupai.Lupai.LOG.info(
                        "[lupai] 大牌(服务端) pos={} 本路={} 菱形={} 前方={} 左={} 右={}",
                        pos, p == null ? "(无)" : p.current, p == null ? "" : p.cross,
                        p == null || p.ahead.isEmpty() ? "" : p.ahead.get(0).name,
                        p == null || p.left.isEmpty() ? "" : p.left.get(0).name,
                        p == null || p.right.isEmpty() ? "" : p.right.get(0).name);
            }
            sbe.setLayoutJson(SignContent.encode(p));
            sbe.setRoad(p != null ? p.current : "未知道路",
                    p != null ? SignContent.en(p.current) : "Unknown Rd");
            // 算到了内容才写满版本；返回 null 保持过期，交给 ticker 下次再试
            // （区块可能还没加载、探针可能这一刻拿不到值）
            if (p != null) {
                sbe.setBuildVer(SignContent.cacheTag());
                FAIL_BACKOFF.remove(pos);      // 这次成功了，撤掉退避标记
            } else {
                // ★ 没算出内容 → 记一次退避。
                //   不这样做的话「getBuildVer() < BUILD_VER」会一直成立，
                //   ticker 每 64 tick 就把这条最贵路径（沥青 128 层扫描 + 目录遍历 + bigAt）再跑一遍。
                markFail(pos, level.getGameTime());
            }
        } else {
            // ⚠⚠ <b>必须传 facing。</b>之前这里是 {@code smallAt(cx, cz)} 两参版本，
            //   facing 缺省成 0（朝北），于是<b>服务端永远按「南北向」去找路名</b> ——
            //   站在丁字路口放一块朝东西的牌子，它也会拿到南北向那条路的名字。
            //   而客户端画牌时用的是牌子真实朝向 {@code be.getFacing()}，
            //   于是同一位置一蓝一绿两块牌，一块写「←东 中山路 西→」、一块写「←北 中山路 南→」，
            //   其中一块必然和真实路走向垂直。
            SignContent.Small s = SignContent.smallAt(cx, cz, facing);
            sbe.setRoad(s.cn, s.en);
            // 布局同样按<b>牌子物理朝向</b>：朝南北 → 左右是东西 → "ew"
            // （和客户端 smallTexture 必须用同一个判断，否则两边画出来不一样）
            sbe.setLayoutJson((facing == 0 || facing == 2) ? "ew" : "ns");
            sbe.setBuildVer(SignContent.cacheTag());
            FAIL_BACKOFF.remove(pos);          // 小牌一定算得出内容，顺手撤掉退避标记
        }
        sbe.setCacheKey("");     // 内容变了 → 客户端重画
        sbe.sync();
    }

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.ENTITYBLOCK_ANIMATED;   // 完全由 TER 渲染
    }

    // ------------------------------------------------------------ 碰撞箱

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return shapeFor(state);
    }

    @Override
    public VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos,
                                        CollisionContext ctx) {
        return shapeFor(state);
    }

    private VoxelShape shapeFor(BlockState state) {
        // 交互/碰撞盒就是方块自己这一整格。
        // ⚠️ 不能用越界的形状去贴合模型（模型高 11 格、宽 3.5 格）：VoxelShape 一旦
        // 超出 [0,1]，ClientLevel.clip 的射线会完全命中不到（实测直接 MISS）。
        // 玩家看向柱子底部这一格，用手持工具右击即可换图/换主题。
        return Shapes.block();
    }

    /**
     * 判断是不是 MTR 模组的工具类物品（刷 / 轨道刷 / 信号刷 / 仪表盘 / 节点修改器等）。
     * <p>
     * 按「注册名」判断而不是 instanceof：不依赖 MTR 的编译期 API，
     * MTR 没装时这段也不会 NoClassDefFoundError。
     */
    public static boolean isMtrTool(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        try {
            var id = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem());
            if (id == null || !"mtr".equals(id.getNamespace())) return false;
            String p = id.getPath();
            return p.equals("brush")
                    || p.contains("rail_data_editor")
                    || p.contains("dashboard")
                    || p.contains("rail_modifier")
                    || p.contains("signal_modifier")
                    || p.contains("lift_refresher")
                    || p.contains("lift_buttons_link");
        } catch (Throwable t) {
            return false;
        }
    }

    /** 海报牌换图：右击下一张、潜行右击上一张（列表按文件名排序，全量） */
    public static void cyclePosterForward(Player player, SignBlockEntity sbe) {
        cyclePoster(player, sbe, 1);
    }

    /**
     * 找玩家视线真正穿过的最近一块海报牌。
     * <p>
     * 牌面比方块本身高得多（模型 11 格高），手持工具对着牌面右击时射线打在空气上，
     * 所以这里用「牌面高度区间的包围盒」自己打一条射线 —— 单看点积太容易漏
     * （站在牌子前抬头，到牌面中心的点积往往只有 0.9）。
     */
    public static SignBlockEntity findNearbyPoster(Level level, Player player, int radius) {
        if (level == null || player == null) return null;
        var eye = player.getEyePosition(1.0f);
        var look = player.getViewVector(1.0f);
        var end = eye.add(look.scale(radius));
        BlockPos base = player.blockPosition();
        SignBlockEntity best = null;
        double bestDist = Double.MAX_VALUE;
        for (BlockPos p : BlockPos.betweenClosed(base.offset(-radius, -radius, -radius),
                base.offset(radius, radius, radius))) {
            BlockState st = level.getBlockState(p);
            if (!(st.getBlock() instanceof SignBlock sb) || (sb.kind() != Kind.POSTER && sb.kind() != Kind.POSTER2)) continue;
            if (!(level.getBlockEntity(p) instanceof SignBlockEntity sbe)) continue;
            // 牌面大致在方块上方 5~11 格、水平 ±4 格的范围
            net.minecraft.world.phys.AABB box = new net.minecraft.world.phys.AABB(
                    p.getX() - 4.0, p.getY() + 5.0, p.getZ() - 4.0,
                    p.getX() + 5.0, p.getY() + 11.0, p.getZ() + 5.0);
            var hit = box.clip(eye, end);
            if (hit.isEmpty()) continue;
            double d = hit.get().distanceToSqr(eye);
            if (d < bestDist) {
                bestDist = d;
                best = sbe;
            }
        }
        return best;
    }

    public static void cyclePosterBackward(Player player, SignBlockEntity sbe) {
        cyclePoster(player, sbe, -1);
    }

    public static void cyclePoster(Player player, SignBlockEntity sbe, int step) {
        var list = com.hzy.lupai.poster.PosterLibrary.all();
        if (list.isEmpty()) {
            if (player != null) {
                player.displayClientMessage(net.minecraft.network.chat.Component.literal(
                        "§e图片库是空的：把 png/jpg 放进 config/lupai/posters/ 再试"), true);
            }
            return;
        }
        int n = list.size();
        int cur = com.hzy.lupai.poster.PosterLibrary.indexOfName(sbe.getPosterName());
        if (cur < 0) cur = sbe.getPosterIndex();
        int next = (cur < 0) ? 0 : Math.floorMod(cur + step, n);

        var entry = list.get(next);
        sbe.setPosterIndex(next);
        sbe.setPosterName(entry.fileName);
        sbe.setCacheKey("");
        sbe.sync();

        if (player != null) {
            player.displayClientMessage(net.minecraft.network.chat.Component.literal(
                    "§b图片 §f" + entry.displayName() + " §7(" + (next + 1) + "/" + n + ")"), true);
        }
    }

    @Override
    public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player,
                                 InteractionHand hand, BlockHitResult hit) {
        BlockEntity be = level.getBlockEntity(pos);
        SignBlockEntity sbe = (be instanceof SignBlockEntity s) ? s : null;
        ItemStack held = player.getItemInHand(hand);

        // 0) 手持工具右击路牌 → 打开图形界面（海报牌是选图，普通牌是文字编辑）；
        //    潜行右击 = 原来的快速操作（海报牌上一张 / 普通牌重置主题）。
        //    图片选择逻辑照 image_map_builder：按文件名排序、全量不截断。
        boolean holdsTool = held.getItem() instanceof ISignTool || isMtrTool(held);
        if (sbe != null && holdsTool) {
            if (level.isClientSide) {
                if (!player.isShiftKeyDown()) {
                    if (kind == Kind.POSTER || kind == Kind.POSTER2) {
                        net.minecraftforge.fml.DistExecutor.unsafeRunWhenOn(
                                net.minecraftforge.api.distmarker.Dist.CLIENT,
                                () -> () -> com.hzy.lupai.client.ClientScreens.openPoster(pos));
                    } else {
                        net.minecraftforge.fml.DistExecutor.unsafeRunWhenOn(
                                net.minecraftforge.api.distmarker.Dist.CLIENT,
                                () -> () -> com.hzy.lupai.client.ClientScreens.openSignEdit(pos));
                    }
                }
            } else if (player.isShiftKeyDown()) {
                if (kind == Kind.POSTER || kind == Kind.POSTER2) {
                    cyclePoster(player, sbe, -1);
                } else {
                    com.hzy.lupai.item.SignWrenchItem.resetTheme(player, level, pos, sbe);
                }
            }
            return InteractionResult.sidedSuccess(level.isClientSide);
        }

        // 1) 手持本模组工具 → 交给工具（换主题 / 改内容 / 重新绑定……）
        if (held.getItem() instanceof ISignTool tool) {
            boolean handled = player.isShiftKeyDown()
                    ? tool.onShiftUseOnSign(held, player, level, pos, sbe)
                    : tool.onUseOnSign(held, player, level, pos, sbe);
            if (handled) {
                return InteractionResult.sidedSuccess(level.isClientSide);
            }
        }

        // 2) 手持 MTR 的工具（轨道刷 / 信号刷 / 仪表盘等）→ 同样响应，行为与扳手一致
        //    用类名前缀判断，避免编译期依赖 MTR；MTR 未安装时这段不会命中
        if (isMtrTool(held)) {
            boolean handled = player.isShiftKeyDown()
                    ? com.hzy.lupai.item.SignWrenchItem.resetTheme(player, level, pos, sbe)
                    : com.hzy.lupai.item.SignWrenchItem.cycleTheme(player, level, pos, sbe);
            if (handled) {
                return InteractionResult.sidedSuccess(level.isClientSide);
            }
        }

        // 2) 普通右击 → 显示当前牌面信息
        if (!level.isClientSide && sbe != null) {
            String kindName = (kind == Kind.SMALL) ? "§b小牌§r" : (kind == Kind.POSTER2 ? "§b双面海报牌§r" : "§b大牌§r");
            player.displayClientMessage(
                    net.minecraft.network.chat.Component.literal(
                            kindName + " §7主题=" + sbe.getTheme()
                                    + (sbe.getPosterName().isEmpty() ? "" : " 图片=" + sbe.getPosterName())
                                    + " 路名=" + sbe.getRoadName()
                                    + (sbe.getCacheKey().isEmpty() ? " §c(待生成)" : " §a(已生成)")),
                    true);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
