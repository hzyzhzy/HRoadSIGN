package com.hzy.lupai.data;

import com.hzy.lupai.block.RoadSignBlockEntity;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** 每个玩家上一次编辑过的道路标牌整组参数，随存档保存，新放标牌时自动套用。 */
public final class LastRoadSign extends SavedData {
    private final Map<UUID, CompoundTag> last = new HashMap<>();

    public CompoundTag get(UUID player) {
        CompoundTag tag = last.get(player);
        return tag == null ? null : tag.copy();
    }

    public void put(UUID player, CompoundTag data) {
        CompoundTag copy = data.copy();
        CompoundTag old = last.get(player);
        if (old == null || !old.equals(copy)) {
            last.put(player, copy);
            setDirty();
        }
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        CompoundTag all = new CompoundTag();
        for (Map.Entry<UUID, CompoundTag> e : last.entrySet()) all.put(e.getKey().toString(), e.getValue().copy());
        tag.put("Players", all);
        return tag;
    }

    public static LastRoadSign load(CompoundTag tag) {
        LastRoadSign d = new LastRoadSign();
        CompoundTag all = tag.getCompound("Players");
        for (String key : all.getAllKeys()) {
            try { d.last.put(UUID.fromString(key), all.getCompound(key).copy()); } catch (Throwable ignored) { }
        }
        return d;
    }

    public static LastRoadSign of(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(LastRoadSign::load, LastRoadSign::new, "lupai_last_road_sign");
    }

    public static CompoundTag pick(ServerLevel level, UUID player) {
        return level == null || player == null ? null : of(level).get(player);
    }

    public static void record(ServerLevel level, UUID player, RoadSignBlockEntity be) {
        if (level == null || player == null || be == null) return;
        of(level).put(player, be.saveWithoutMetadata());
    }
}
