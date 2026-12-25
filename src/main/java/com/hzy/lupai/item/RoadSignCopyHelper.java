package com.hzy.lupai.item;

import com.hzy.lupai.block.CityLampBlock;
import com.hzy.lupai.block.DecorBlock;
import com.hzy.lupai.block.FestivalPoleBlock;
import com.hzy.lupai.block.GantryBlock;
import com.hzy.lupai.block.GantryBlockEntity;
import com.hzy.lupai.block.HighwayInfoScreenBlock;
import com.hzy.lupai.block.HighwayInfoScreenBlockEntity;
import com.hzy.lupai.block.ModBlocks;
import com.hzy.lupai.block.RoadSignBlock;
import com.hzy.lupai.block.RoadSignBlockEntity;
import com.hzy.lupai.block.TrafficLightBlock;
import com.hzy.lupai.block.TrafficLightBlockEntity;
import com.hzy.lupai.net.LampPlacerNet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;

/** 复制工具携带附着在龙门架、信息屏与各类灯杆包围盒内的道路标牌。 */
public final class RoadSignCopyHelper {
    private RoadSignCopyHelper() {}
    public static final String TAG_SIGNS = "ContainedRoadSigns";
    public static final String TAG_SRC_FACING = "ContainedSourceFacing";

    /** 以宿主模型真实朝向与局部包围盒收集位于其中的 road_sign 方块及完整 NBT。 */
    public static void captureInto(Level level, BlockPos host, Direction sourceFacing, float[] localBounds,
                                   float yawDegrees, CompoundTag destination) {
        ListTag out = new ListTag();
        double yaw = Math.toRadians(yawDegrees), cs = Math.cos(yaw), sn = Math.sin(yaw);
        double minX = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, minZ = Double.MAX_VALUE, maxZ = -Double.MAX_VALUE;
        for (float lx : new float[]{localBounds[0], localBounds[3]}) for (float lz : new float[]{localBounds[2], localBounds[5]}) {
            double rx = lx * cs + lz * sn, rz = -lx * sn + lz * cs;
            minX = Math.min(minX, rx); maxX = Math.max(maxX, rx); minZ = Math.min(minZ, rz); maxZ = Math.max(maxZ, rz);
        }
        int x0 = (int) Math.floor(host.getX() + .5 + minX), x1 = (int) Math.floor(host.getX() + .5 + maxX);
        int z0 = (int) Math.floor(host.getZ() + .5 + minZ), z1 = (int) Math.floor(host.getZ() + .5 + maxZ);
        int y0 = host.getY() + (int) Math.floor(localBounds[1]), y1 = host.getY() + (int) Math.floor(localBounds[4]);
        for (int x = x0; x <= x1; x++) for (int z = z0; z <= z1; z++) for (int y = y0; y <= y1; y++) {
            BlockPos p = new BlockPos(x, y, z);
            if (!level.isInWorldBounds(p) || !level.isLoaded(p)) continue;
            BlockState st = level.getBlockState(p);
            if (st.getBlock() != ModBlocks.ROAD_SIGN.get()) continue;
            // 用道路标牌方块中心反算到宿主局部坐标，排除仅落在旋转后世界 AABB 角落、实际不在模型盒内的方块。
            double dx = x + .5 - (host.getX() + .5), dz = z + .5 - (host.getZ() + .5);
            double lx = dx * cs - dz * sn, lz = dx * sn + dz * cs, ly = y + .5 - host.getY();
            if (lx < localBounds[0] || lx > localBounds[3] || ly < localBounds[1] || ly > localBounds[4]
                    || lz < localBounds[2] || lz > localBounds[5]) continue;
            if (!(level.getBlockEntity(p) instanceof RoadSignBlockEntity be)) continue;
            CompoundTag entry = new CompoundTag();
            entry.putInt("dx", x - host.getX());
            entry.putInt("dy", y - host.getY());
            entry.putInt("dz", z - host.getZ());
            Direction facing = st.hasProperty(RoadSignBlock.FACING) ? st.getValue(RoadSignBlock.FACING) : Direction.NORTH;
            entry.putInt("Facing", facing.get2DDataValue());
            entry.put("Data", be.saveWithoutMetadata().copy());
            out.add(entry);
        }
        if (!out.isEmpty()) {
            destination.put(TAG_SIGNS, out);
            destination.putInt(TAG_SRC_FACING, sourceFacing.get2DDataValue());
        } else {
            destination.remove(TAG_SIGNS);
            destination.remove(TAG_SRC_FACING);
        }
    }

    /** 识别宿主类型并写入其包围盒内的道路标牌；返回复制的标牌数量。 */
    public static int captureHost(Level level, BlockPos host, BlockState state, Direction sourceFacing, CompoundTag dest) {
        Object[] hb = hostBounds(state, host, level);
        if (hb == null) return 0;
        captureInto(level, host, sourceFacing, (float[]) hb[0], (Float) hb[1], dest);
        return dest.contains(TAG_SIGNS, Tag.TAG_LIST) ? dest.getList(TAG_SIGNS, Tag.TAG_COMPOUND).size() : 0;
    }

    /** 按宿主新旧朝向旋转相对坐标与标牌朝向，再把每个 road_sign 及其配置放回世界。 */
    public static int paste(Level level, BlockPos host, Direction sourceFacing, Direction targetFacing,
                            CompoundTag source, LivingEntity placer) {
        if (source == null || !source.contains(TAG_SIGNS, Tag.TAG_LIST)) return 0;
        ListTag signs = source.getList(TAG_SIGNS, Tag.TAG_COMPOUND);
        if (signs.isEmpty()) return 0;
        if (source.contains(TAG_SRC_FACING)) {
            try { sourceFacing = Direction.from2DDataValue(source.getInt(TAG_SRC_FACING)); } catch (Throwable ignored) { }
        }
        double delta = Math.toRadians(sourceFacing.toYRot() - targetFacing.toYRot());
        double cs = Math.cos(delta), sn = Math.sin(delta);
        int placed = 0;
        for (int i = 0; i < signs.size(); i++) {
            CompoundTag e = signs.getCompound(i);
            int dx = e.getInt("dx"), dz = e.getInt("dz"), dy = e.getInt("dy");
            int rx = (int) Math.round(dx * cs + dz * sn);
            int rz = (int) Math.round(-dx * sn + dz * cs);
            BlockPos pos = host.offset(rx, dy, rz);
            if (!level.isInWorldBounds(pos) || !level.isLoaded(pos)) continue;
            BlockState old = level.getBlockState(pos);
            if (!old.canBeReplaced() && old.getBlock() != ModBlocks.ROAD_SIGN.get()) continue;
            Direction facing = rotateDir(Direction.from2DDataValue(e.getInt("Facing")), cs, sn);
            BlockState state = ModBlocks.ROAD_SIGN.get().defaultBlockState().setValue(RoadSignBlock.FACING, facing);
            if (!level.setBlock(pos, state, 3)) continue;
            if (level.getBlockEntity(pos) instanceof RoadSignBlockEntity be) {
                be.load(e.getCompound("Data").copy());
                be.sync();
            }
            placed++;
        }
        return placed;
    }

    private static Direction rotateDir(Direction d, double cs, double sn) {
        double x = d.getStepX(), z = d.getStepZ();
        double rx = x * cs + z * sn, rz = -x * sn + z * cs;
        if (rx > .5) return Direction.EAST;
        if (rx < -.5) return Direction.WEST;
        if (rz > .5) return Direction.SOUTH;
        return Direction.NORTH;
    }

    /** 计算宿主模型局部包围盒[和渲染 yaw]；无法识别返回 null。 */
    public static Object[] hostBounds(BlockState state, BlockPos pos, Level level) {
        Block block = state.getBlock();
        if (block instanceof GantryBlock && level.getBlockEntity(pos) instanceof GantryBlockEntity be) {
            int len = be.getArmLength();
            Direction d = state.getValue(GantryBlock.FACING);
            return new Object[]{new float[]{-len - 1.22f, -.2f, -.46f, .42f, 8.92f, .46f}, -d.toYRot()};
        }
        if (block instanceof HighwayInfoScreenBlock && level.getBlockEntity(pos) instanceof HighwayInfoScreenBlockEntity be) {
            int len = be.getArmLength();
            Direction d = state.getValue(HighwayInfoScreenBlock.FACING);
            return new Object[]{new float[]{-len - 1.24f, -.2f, -.66f, .42f, 10.45f, .86f}, -d.toYRot()};
        }
        if (block instanceof TrafficLightBlock && level.getBlockEntity(pos) instanceof TrafficLightBlockEntity be) {
            int len = be.getArmLength();
            Direction d = state.getValue(TrafficLightBlock.FACING);
            return new Object[]{new float[]{-len - 1.75f, -.2f, -.8f, .98f, 9.72f, .8f}, -d.toYRot()};
        }
        if (block instanceof CityLampBlock lamp) {
            Direction d = state.getValue(CityLampBlock.FACING);
            return new Object[]{LampPlacerNet.localBounds(lamp.lampId()), LampPlacerNet.yawDegrees(lamp.lampId(), d)};
        }
        if (block instanceof FestivalPoleBlock) {
            Direction d = state.getValue(FestivalPoleBlock.FACING);
            return new Object[]{LampPlacerNet.localBounds("festival_pole"), LampPlacerNet.yawDegrees("festival_pole", d)};
        }
        if (block instanceof DecorBlock db && "street_lamp".equals(db.getModelId())) {
            Direction d = state.getValue(DecorBlock.FACING);
            return new Object[]{LampPlacerNet.localBounds("street_lamp"), LampPlacerNet.yawDegrees("street_lamp", d)};
        }
        return null;
    }

    public static Direction facingOf(BlockState state) {
        return state.hasProperty(HorizontalDirectionalBlock.FACING) ? state.getValue(HorizontalDirectionalBlock.FACING) : Direction.NORTH;
    }
}
