package com.hzy.lupai.mtr;

import com.hzy.lupai.block.TrafficLightBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import java.util.*;

@Mod.EventBusSubscriber(modid = "lupai")
public final class MtrSignalRegistry {
    private MtrSignalRegistry() {}
    private static final Map<Level, State> LEVELS = new IdentityHashMap<>();
    private static long blocked, skipped, failures, stops;
    private static final class State {
        final Map<BlockPos, TrafficLightBlockEntity> lights = new HashMap<>();
        final Map<Object, Approach> approaches = new WeakHashMap<>();
        long tick = Long.MIN_VALUE;
        List<Head> raw = List.of(), heads = List.of();
    }
    record Head(TrafficLightBlockEntity light, int facing, double x, double y, double z,
                double arm, int kinds, double back) {
        boolean has(int kind) { return (kinds & (1 << kind)) != 0; }
    }
    private record Approach(long tick, BlockPos light, double lane, double remaining,
                            double length, boolean passing, boolean held) {}
    public static void register(TrafficLightBlockEntity be) {
        Level level = be.getLevel();
        if (level == null || level.isClientSide) return;
        State s = LEVELS.computeIfAbsent(level, l -> new State());
        s.lights.put(be.getBlockPos(), be);
        s.tick = Long.MIN_VALUE;
    }
    public static void unregister(TrafficLightBlockEntity be) {
        Level level = be.getLevel();
        if (level == null || level.isClientSide) return;
        State s = LEVELS.get(level);
        if (s != null && s.lights.remove(be.getBlockPos(), be)) s.tick = Long.MIN_VALUE;
    }
    @SubscribeEvent public static void unload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof Level level && !level.isClientSide) LEVELS.remove(level);
    }
    static List<Head> heads(Level level) {
        State s = LEVELS.get(level);
        if (s == null) return List.of();
        long now = level.getGameTime();
        if (s.tick == now) return s.heads;
        s.approaches.values().removeIf(a -> now - a.tick > 2 || now < a.tick);
        List<Head> heads = new ArrayList<>();
        for (var be : s.lights.values()) {
            if (be.isRemoved() || be.getLevel() != level || !level.hasChunkAt(be.getBlockPos())) continue;
            int kinds = 0;
            for (int i = 0; i < be.getArmLength(); i++) {
                int k = be.getSlot(i);
                if (k >= 1 && k <= 4) kinds |= 1 << k;
            }
            if (kinds == 0) continue;
            BlockPos p = be.getBlockPos();
            heads.add(new Head(be, be.getFacing(), p.getX()+.5, p.getY(), p.getZ()+.5,
                    be.getArmLength()+1, kinds, 0));
        }
        heads.sort(Comparator.comparingLong(h -> h.light.getBlockPos().asLong()));
        if (heads.equals(s.raw) && now % 20 != 0) { s.tick = now; return s.heads; }
        s.raw = heads;
        s.heads = heads.stream().map(h -> new Head(h.light,h.facing,h.x,h.y,h.z,h.arm,h.kinds,
                MtrStopLine.setback(h,heads))).toList();
        s.tick = now;
        return s.heads;
    }
    static boolean passing(Level level, Object train, Head head) {
        Approach a = LEVELS.get(level).approaches.get(train);
        return a != null && a.passing && a.light.equals(head.light.getBlockPos());
    }
    static void clear(Level level, Object train) {
        State s = LEVELS.get(level);
        if (s != null) s.approaches.remove(train);
    }
    static double queue(Level level, Object train, Head head, double lane, double remaining,
                        double length, boolean passing, boolean stop) {
        State s = LEVELS.get(level);
        BlockPos key = head.light.getBlockPos();
        double gap = Double.POSITIVE_INFINITY;
        for (var entry : s.approaches.entrySet()) {
            Approach a = entry.getValue();
            if (entry.getKey() == train || !a.light.equals(key) || Math.abs(a.lane-lane) > 1.5) continue;
            double ahead = remaining - a.remaining;
            if (ahead > 0) gap = Math.min(gap, ahead - a.length - 1.5);
        }
        double target = Math.min(stop ? remaining : Double.POSITIVE_INFINITY, gap);
        boolean held = target <= .01;
        if (held) stops++;
        s.approaches.put(train, new Approach(level.getGameTime(), key, lane, remaining, length, passing, held));
        return target;
    }
    public static int size() { return LEVELS.values().stream().mapToInt(s -> s.lights.size()).sum(); }
    public static int redCount() { return (int)LEVELS.keySet().stream().flatMap(l -> heads(l).stream())
            .filter(h -> "r".equals(h.light.activeColorFor(1))).count(); }
    public static int holdingCount() { return (int)LEVELS.values().stream().flatMap(s -> s.approaches.values().stream()).filter(Approach::held).count(); }
    public static void nativeBlock() { blocked++; }
    public static void heightSkip() { skipped++; }
    public static void failure(Exception e) {
        if (++failures == 1) com.mojang.logging.LogUtils.getLogger().warn("MTR 信号限速失败，保留原生速度", e);
    }
    public static String stopStats() { return "限停步数=" + stops + " 高差跳过=" + skipped + " 原生闭塞=" + blocked + " 异常=" + failures; }
}
