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

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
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

    public enum Kind {SMALL, BIG, POSTER}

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

    /** 服务端算内容 → 写进 BE → 同步客户端 */
    public static void fillContent(Level level, BlockPos pos, SignBlockEntity sbe, BlockState state) {

        // 海报牌不跟路网走：只把「默认第一张图」补上，其余交给工具切换
        if (state.getBlock() instanceof SignBlock sb0 && sb0.kind() == Kind.POSTER) {
            if (sbe.getPosterName().isEmpty()) {
                var first = com.hzy.lupai.poster.PosterLibrary.at(sbe.getPosterIndex() >= 0
                        ? sbe.getPosterIndex() : 0);
                if (first != null) {
                    sbe.setPosterIndex(sbe.getPosterIndex() >= 0 ? sbe.getPosterIndex() : 0);
                    sbe.setPosterName(first.fileName);
                }
            }
            sbe.setFacing(facingOf(state));
            sbe.setBuildVer(SignContent.BUILD_VER);
            sbe.setRoad("自定义图片", "Custom Image");
            sbe.setCacheKey("");
            sbe.sync();
            return;
        }

        List<Path> roots = new ArrayList<>();
        if (level instanceof ServerLevel sl) {
            roots.add(sl.getServer().getWorldPath(LevelResource.ROOT)
                    .resolve("config").resolve("howtogo"));
        }
        roots.add(FMLPaths.GAMEDIR.get().resolve("config").resolve("howtogo"));
        if (!SignContent.ensureLoaded(roots)) {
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
                && (sb.kind() == Kind.BIG || sb.kind() == Kind.POSTER);
        double cx = pos.getX() + 0.5, cz = pos.getZ() + 0.5;

        sbe.setFacing(facing);
        sbe.setBuildVer(SignContent.BUILD_VER);
        if (big) {
            // 服务端也算「来车方向」那一面，和客户端显示保持一致
            JunctionFinder.Panel p = SignContent.bigAt(cx, cz, Math.floorMod(facing + 2, 4));
            sbe.setLayoutJson(SignContent.encode(p));
            sbe.setRoad(p != null ? p.current : "未知道路",
                    p != null ? SignContent.en(p.current) : "Unknown Rd");
        } else {
            SignContent.Small s = SignContent.smallAt(cx, cz);
            sbe.setRoad(s.cn, s.en);
            sbe.setLayoutJson(s.eastWest ? "ew" : "ns");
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
            if (!(st.getBlock() instanceof SignBlock sb) || sb.kind() != Kind.POSTER) continue;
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
                    if (kind == Kind.POSTER) {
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
                if (kind == Kind.POSTER) {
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
            String kindName = (kind == Kind.SMALL) ? "§b小牌§r" : "§b大牌§r";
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
