package com.hzy.lupai.net;

import com.hzy.lupai.Lupai;
import com.hzy.lupai.block.CityLampBlock;
import com.hzy.lupai.block.CityLampBlockEntity;
import com.hzy.lupai.block.CityLampSpec;
import com.hzy.lupai.block.DecorBlock;
import com.hzy.lupai.block.FestivalPoleBlock;
import com.hzy.lupai.block.ModBlocks;
import com.hzy.lupai.item.LampPlacerItem;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.simple.SimpleChannel;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.Map;
import java.util.LinkedHashMap;
import java.util.UUID;

/** 路灯批量摆放工具的客户端配置提交与服务端成排施工。 */
public final class LampPlacerNet {
    private LampPlacerNet() {}

    private static final String PROTOCOL = "3";
    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation(Lupai.MOD_ID, "lamp_placer"), () -> PROTOCOL, PROTOCOL::equals, PROTOCOL::equals);
    public static final int MAX_BATCH = 32;
    private static final double MAX_DISTANCE = 64.0;
    private record SavedBlock(BlockState state, CompoundTag tag) {}
    private record UndoRecord(String dimension, Map<BlockPos, SavedBlock> originals) {}
    private static final Map<UUID, UndoRecord> LAST_BATCH = new java.util.concurrent.ConcurrentHashMap<>();

    /** 本地模型坐标包围盒：xmin,ymin,zmin,xmax,ymax,zmax（格）。 */
    private static final Map<String, float[]> BOUNDS = Map.ofEntries(
            Map.entry("lamp_crescent", new float[]{-3.08f, 0f, -.58f, 2.20f, 15.68f, .58f}),
            Map.entry("lamp_solar", new float[]{-1.37f, 0f, -1.06f, 3.30f, 15.90f, 1.06f}),
            Map.entry("lamp_magnolia", new float[]{-2.76f, 0f, -2.76f, 2.76f, 19.68f, 2.76f}),
            Map.entry("lamp_weather", new float[]{-1.82f, 0f, -.52f, 2.76f, 15.38f, .52f}),
            Map.entry("lamp_knot", new float[]{-2.48f, 0f, -.46f, 3.51f, 15.70f, .46f}),
            Map.entry("lamp_ribbon", new float[]{-2.66f, 0f, -.47f, 3.70f, 15.84f, .47f}),
            Map.entry("lamp_ink", new float[]{-2.71f, 0f, -.74f, .98f, 12.44f, .74f}),
            Map.entry("street_lamp", new float[]{-3.95f, 0f, -.60f, 3.95f, 16.01f, .54f}),
            Map.entry("festival_pole", new float[]{-3.95f, 0f, -.60f, 3.95f, 16.01f, .54f})
    );

    public static void register() {
        CHANNEL.messageBuilder(PlaceRow.class, 0, net.minecraftforge.network.NetworkDirection.PLAY_TO_SERVER)
                .encoder(PlaceRow::encode).decoder(PlaceRow::new)
                .consumerMainThread(PlaceRow::handle).add();
        CHANNEL.messageBuilder(UndoLast.class, 1, net.minecraftforge.network.NetworkDirection.PLAY_TO_SERVER)
                .encoder((m, buf) -> {}).decoder(UndoLast::new)
                .consumerMainThread(UndoLast::handle).add();
    }

    public static final class UndoLast {
        public UndoLast() {}
        UndoLast(FriendlyByteBuf buf) {}
        static void handle(UndoLast m, java.util.function.Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context c = ctx.get(); ServerPlayer sp = c.getSender();
            c.enqueueWork(() -> undoLast(sp));
            c.setPacketHandled(true);
        }
    }

    public static float[] localBounds(String id) { return BOUNDS.get(id); }

    /** 与各渲染器一致的 Y 轴朝向角（度）。 */
    public static float yawDegrees(String id, Direction facing) {
        if ("street_lamp".equals(id)) return 180f - facing.toYRot();
        if ("festival_pole".equals(id)) {
            int f = switch (facing) {
                case EAST -> 1;
                case SOUTH -> 2;
                case WEST -> 3;
                default -> 0;
            };
            return 180f - f * 90f;
        }
        return -facing.toYRot();
    }

    /** 工具清理“路灯包围盒”用的世界方块范围（含两端）。 */
    public static int[] worldBlockBounds(String id, BlockPos base, Direction facing) {
        float[] b = BOUNDS.get(id);
        if (b == null) b = new float[]{-.5f, 0f, -.5f, .5f, 3f, .5f};
        double yaw = Math.toRadians(yawDegrees(id, facing));
        double cs = Math.cos(yaw), sn = Math.sin(yaw);
        double minX = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, minZ = Double.MAX_VALUE, maxZ = -Double.MAX_VALUE;
        for (float x : new float[]{b[0], b[3]}) for (float z : new float[]{b[2], b[5]}) {
            double rx = x * cs + z * sn;
            double rz = -x * sn + z * cs;
            minX = Math.min(minX, rx); maxX = Math.max(maxX, rx);
            minZ = Math.min(minZ, rz); maxZ = Math.max(maxZ, rz);
        }
        double worldMinX = base.getX() + .5 + minX, worldMaxX = base.getX() + .5 + maxX;
        double worldMinZ = base.getZ() + .5 + minZ, worldMaxZ = base.getZ() + .5 + maxZ;
        int x0 = (int) Math.floor(worldMinX + 1e-4), x1 = (int) Math.floor(worldMaxX - 1e-4);
        int z0 = (int) Math.floor(worldMinZ + 1e-4), z1 = (int) Math.floor(worldMaxZ - 1e-4);
        int y0 = base.getY() + (int) Math.floor(b[1] + 1e-4);
        int y1 = base.getY() + (int) Math.floor(b[4] - 1e-4);
        return new int[]{x0, y0, z0, x1, y1, z1};
    }

    public static final class PlaceRow {
        final BlockPos anchor;
        final String lampId;
        final Direction facing, travel;
        final int spacing, count;
        final boolean clearBox, hideAd;
        final String poster;

        public PlaceRow(BlockPos anchor, String lampId, Direction facing, Direction travel, int spacing, int count,
                        boolean clearBox, String poster, boolean hideAd) {
            this.anchor = anchor;
            this.lampId = lampId == null ? "" : lampId;
            this.facing = facing == null ? Direction.SOUTH : facing;
            this.travel = travel == null ? Direction.NORTH : travel;
            this.spacing = spacing;
            this.count = count;
            this.clearBox = clearBox;
            this.poster = poster == null ? "" : poster;
            this.hideAd = hideAd;
        }

        PlaceRow(FriendlyByteBuf buf) {
            this(buf.readBlockPos(), buf.readUtf(64), Direction.from3DDataValue(buf.readUnsignedByte()),
                    Direction.from3DDataValue(buf.readUnsignedByte()), buf.readUnsignedByte(), buf.readUnsignedByte(),
                    buf.readBoolean(), buf.readUtf(200), buf.readBoolean());
        }

        void encode(FriendlyByteBuf buf) {
            buf.writeBlockPos(anchor);
            buf.writeUtf(lampId, 64);
            buf.writeByte(facing.get3DDataValue());
            buf.writeByte(travel.get3DDataValue());
            buf.writeByte(spacing);
            buf.writeByte(count);
            buf.writeBoolean(clearBox);
            buf.writeUtf(poster, 200);
            buf.writeBoolean(hideAd);
        }

        static void handle(PlaceRow m, java.util.function.Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context c = ctx.get();
            ServerPlayer sp = c.getSender();
            c.enqueueWork(() -> placeRow(sp, m));
            c.setPacketHandled(true);
        }
    }

    private static boolean holdsPlacer(ServerPlayer sp) {
        return sp.getMainHandItem().getItem() instanceof LampPlacerItem
                || sp.getOffhandItem().getItem() instanceof LampPlacerItem;
    }

    private static boolean isLampBlock(BlockState st) {
        Block b = st.getBlock();
        return b instanceof CityLampBlock || b instanceof FestivalPoleBlock
                || b instanceof DecorBlock d && "street_lamp".equals(d.getModelId())
                || b == ModBlocks.LAMP_LIGHT.get();
    }

    /** 只清当前方块、不触发掉落物；保护其他路灯/灯珠与不可破坏方块，避免整排施工互拆。 */
    private static void record(Level level, BlockPos pos, Map<BlockPos, SavedBlock> originals) {
        if (originals.containsKey(pos)) return;
        BlockState old = level.getBlockState(pos);
        CompoundTag tag = null;
        BlockEntity be = level.getBlockEntity(pos);
        if (be != null) tag = be.saveWithFullMetadata();
        originals.put(pos.immutable(), new SavedBlock(old, tag));
    }

    private static void clearBoundingBox(Level level, String id, BlockPos base, Direction facing,
                                         Map<BlockPos, SavedBlock> originals) {
        int[] r = worldBlockBounds(id, base, facing);
        for (int x = r[0]; x <= r[3]; x++) for (int z = r[2]; z <= r[5]; z++) for (int y = r[1]; y <= r[4]; y++) {
            BlockPos p = new BlockPos(x, y, z);
            if (!level.isInWorldBounds(p) || !level.isLoaded(p)) continue;
            BlockState st = level.getBlockState(p);
            if (st.isAir() || isLampBlock(st) || st.getDestroySpeed(level, p) < 0f) continue;
            record(level, p, originals);
            level.setBlock(p, Blocks.AIR.defaultBlockState(), 3);
        }
    }

    private static void placeRow(ServerPlayer sp, PlaceRow m) {
        if (sp == null || sp.isSpectator() || !sp.mayBuild() || !holdsPlacer(sp)) return;
        Level level = sp.serverLevel();
        int idx = java.util.Arrays.asList(CityLampSpec.PLACER_LAMP_IDS).indexOf(m.lampId);
        if (idx < 0) return;
        if (m.facing.getAxis() == Direction.Axis.Y || m.travel.getAxis() == Direction.Axis.Y) return;
        if (!level.isInWorldBounds(m.anchor) || !level.isLoaded(m.anchor)
                || !level.getWorldBorder().isWithinBounds(m.anchor)
                || sp.distanceToSqr(net.minecraft.world.phys.Vec3.atCenterOf(m.anchor)) > MAX_DISTANCE * MAX_DISTANCE) return;
        int spacing = Math.max(1, Math.min(64, m.spacing));
        int count = Math.max(1, Math.min(MAX_BATCH, m.count));
        boolean ad = CityLampSpec.isAd(m.lampId);
        String poster = ad && m.poster.equals(PosterNet.sanitize(m.poster)) ? m.poster : "";
        boolean hide = ad && m.hideAd;
        Block cityBlock = ForgeRegistries.BLOCKS.getValue(new ResourceLocation(Lupai.MOD_ID, m.lampId));
        if (cityBlock == null) return;
        ItemStack held = sp.getMainHandItem().getItem() instanceof LampPlacerItem ? sp.getMainHandItem() : sp.getOffhandItem();
        var row=com.hzy.lupai.road.RoadGeometry.lamps(level,m.anchor,m.travel,m.facing,spacing,count);
        Direction head=row==null?m.facing:row.facing();
        int placed = 0;
        Map<BlockPos, SavedBlock> originals = new LinkedHashMap<>();
        for (int i = 0; i < count; i++) {
            if(row!=null && i>=row.positions().size()) break;
            BlockPos pos = row!=null ? row.positions().get(i) : m.anchor.offset(m.travel.getStepX() * spacing * i, 0, m.travel.getStepZ() * spacing * i);
            if (!level.isInWorldBounds(pos) || !level.isLoaded(pos) || !level.getWorldBorder().isWithinBounds(pos)) break;
            if (!sp.mayInteract(level, pos)) break;
            if (m.clearBox && row==null) {
                clearBoundingBox(level, m.lampId, pos, m.facing, originals);
            } else if (!level.getBlockState(pos).canBeReplaced()) {
                break;
            }
            BlockState state = cityBlock.defaultBlockState();
            if (state.hasProperty(CityLampBlock.FACING)) state = state.setValue(CityLampBlock.FACING, head);
            else if (state.hasProperty(HorizontalDirectionalBlock.FACING))
                state = state.setValue(HorizontalDirectionalBlock.FACING, head);
            record(level, pos, originals);
            if (!level.setBlock(pos, state, 3)) break;
            state.getBlock().setPlacedBy(level, pos, state, sp, held);
            if (ad && level.getBlockEntity(pos) instanceof CityLampBlockEntity be) {
                if (!poster.isEmpty()) be.setPosterName(poster);
                if (hide) be.setAdHidden(true);
                be.sync();
            }
            placed++;
        }
        if (placed == 0) {
            if (!originals.isEmpty()) LAST_BATCH.put(sp.getUUID(), new UndoRecord(level.dimension().location().toString(), originals));
            sp.displayClientMessage(Component.literal("§e没有可摆放的位置（被阻挡、未加载或超出保护区）"), true);
        } else {
            LAST_BATCH.put(sp.getUUID(), new UndoRecord(level.dimension().location().toString(), originals));
            sp.displayClientMessage(Component.literal("§b已批量摆放 " + placed + " 盏路灯" + (row!=null ? "（沿道路，保留既有方块）" : m.clearBox ? "（已清理各自包围盒）" : "") + "，可用路灯工具撤销"), true);
        }
    }

    private static void undoLast(ServerPlayer sp) {
        if (sp == null || sp.isSpectator() || !sp.mayBuild() || !holdsPlacer(sp)) return;
        UndoRecord rec = LAST_BATCH.get(sp.getUUID());
        if (rec == null) { sp.displayClientMessage(Component.literal("§e没有可撤销的批量摆放记录"), true); return; }
        Level level = sp.serverLevel();
        if (!rec.dimension.equals(level.dimension().location().toString())) {
            sp.displayClientMessage(Component.literal("§e上次批量摆放在其他维度，请回到原维度撤销"), true);
            return;
        }
        LAST_BATCH.remove(sp.getUUID());
        int restored = 0, skipped = 0;
        for (Map.Entry<BlockPos, SavedBlock> en : rec.originals.entrySet()) {
            BlockPos pos = en.getKey();
            if (!level.isInWorldBounds(pos) || !level.isLoaded(pos) || !level.getWorldBorder().isWithinBounds(pos)) { skipped++; continue; }
            SavedBlock sb = en.getValue();
            try {
                level.setBlock(pos, sb.state, 3);
                if (sb.tag != null) {
                    BlockEntity be = level.getBlockEntity(pos);
                    if (be != null) { be.load(sb.tag); be.setChanged(); }
                    else {
                        BlockEntity created = BlockEntity.loadStatic(pos, sb.state, sb.tag);
                        if (created != null) level.setBlockEntity(created);
                    }
                }
                restored++;
            } catch (Throwable t) {
                skipped++;
                Lupai.LOG.warn("[lupai] 撤销路灯批次方块失败 {}: {}", pos, t.toString());
            }
        }
        sp.displayClientMessage(Component.literal("§a已撤销上次批量摆放：恢复 " + restored + " 个方块" + (skipped > 0 ? "，跳过 " + skipped + " 个未加载/不可恢复位置" : "")), true);
    }
}
