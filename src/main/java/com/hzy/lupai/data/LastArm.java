package com.hzy.lupai.data;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * 「上次设置的横杆长度」记录（每个世界一份，随存档保存：world/data/lupai_last_arm.dat）。
 * 三类可调横杆长度的方块各记一个：红绿灯杆 / 龙门架 / 高速公路信息屏。
 * 放置新方块时 {@code Block#setPlacedBy} 读取对应类型的上次长度；玩家在编辑界面保存 / 复制工具设置后更新。
 */
public class LastArm extends SavedData {

    public static final int TRAFFIC = 0;   // 交通信号杆 TrafficLightBlockEntity
    public static final int GANTRY = 1;    // 龙门架 GantryBlockEntity
    public static final int INFO = 2;      // 高速公路信息屏 HighwayInfoScreenBlockEntity

    private final int[] last = new int[3];

    public int get(int type) {
        return (type >= 0 && type < 3) ? last[type] : 0;
    }

    public void put(int type, int len) {
        if (type < 0 || type >= 3 || len <= 0) return;
        if (last[type] != len) {
            last[type] = len;
            setDirty();
        }
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        tag.putInt("Traffic", last[TRAFFIC]);
        tag.putInt("Gantry", last[GANTRY]);
        tag.putInt("Info", last[INFO]);
        return tag;
    }

    public static LastArm load(CompoundTag tag) {
        LastArm d = new LastArm();
        d.last[TRAFFIC] = tag.getInt("Traffic");
        d.last[GANTRY] = tag.getInt("Gantry");
        d.last[INFO] = tag.getInt("Info");
        return d;
    }

    public static LastArm of(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(LastArm::load, LastArm::new, "lupai_last_arm");
    }

    /** 放置新方块时的默认长度：取上次记录；没有记录返回 0（调用方保持原默认）。 */
    public static int pick(ServerLevel level, int type) {
        return level == null ? 0 : of(level).get(type);
    }

    /** 玩家设置横杆长度后记录（仅服务端）。 */
    public static void record(ServerLevel level, int type, int len) {
        if (level == null || len <= 0) return;
        of(level).put(type, len);
    }
}
