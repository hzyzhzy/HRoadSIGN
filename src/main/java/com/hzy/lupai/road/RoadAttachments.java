package com.hzy.lupai.road;

import com.hzy.lupai.Lupai;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import java.util.*;

@Mod.EventBusSubscriber(modid = Lupai.MOD_ID)
public final class RoadAttachments extends SavedData {
    private final Map<BlockPos, Block> placed = new HashMap<>();
    private final Map<BlockPos,RoadGeometry.Layer> layers=new HashMap<>();
    void restore(ServerLevel level) { layers.forEach((p,layer)->RoadGeometry.bind(level,p,layer)); }
    public static Map<BlockPos,RoadGeometry.Layer> readLayers(CompoundTag tag) {
        var result=new HashMap<BlockPos,RoadGeometry.Layer>();var raw=tag.getLongArray("layers");
        for(int i=0;i+2<raw.length;i+=3)result.put(BlockPos.of(raw[i]),new RoadGeometry.Layer(BlockPos.of(raw[i+1]),(int)raw[i+2]));
        return result;
    }
    boolean matches(BlockPos p,net.minecraft.world.level.block.state.BlockState state) { return placed.get(p)==state.getBlock(); }
    static RoadAttachments get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(RoadAttachments::load, RoadAttachments::new, "lupai_road_attachments");
    }
    private static RoadAttachments load(CompoundTag tag) {
        var data = new RoadAttachments();
        data.layers.putAll(readLayers(tag));
        for (String name : tag.getAllKeys()) {
            if(name.equals("layers"))continue;
            var id = net.minecraft.resources.ResourceLocation.tryParse(name);
            if (id != null) BuiltInRegistries.BLOCK.getOptional(id).ifPresent(block -> {
                for (long pos : tag.getLongArray(name)) data.placed.put(BlockPos.of(pos), block);
            });
        }
        return data;
    }
    @Override public CompoundTag save(CompoundTag tag) {
        Map<Block, List<Long>> groups = new HashMap<>();
        placed.forEach((p, b) -> groups.computeIfAbsent(b, k -> new ArrayList<>()).add(p.asLong()));
        groups.forEach((b, ps) -> tag.putLongArray(BuiltInRegistries.BLOCK.getKey(b).toString(), ps));
        if(!layers.isEmpty()) {
            long[] raw=new long[layers.size()*3];int i=0;
            for(var e:layers.entrySet()){raw[i++]=e.getKey().asLong();raw[i++]=e.getValue().base().asLong();raw[i++]=e.getValue().height();}
            tag.putLongArray("layers",raw);
        }
        return tag;
    }
    void sync(ServerPlayer player) {
        RoadNet.attachments(player.serverLevel(), player, save(new CompoundTag()), true);
    }
    private transient RoadSurfaces.Index indexed;
    private final Map<Long,List<BlockPos>> byChunk = new HashMap<>();
    public static void chunkChanged(ServerLevel level,int x,int z) {
        var index = RoadSurfaces.installed(level);
        if (index == null || index.originals().isEmpty() || !level.getServer().isSameThread()) return;
        var data = get(level);
        if (data.indexed != index) {
            data.byChunk.clear();
            for (var p : index.originals().keySet()) data.byChunk.computeIfAbsent(
                    net.minecraft.world.level.ChunkPos.asLong(p), k -> new ArrayList<>()).add(p.above());
            data.indexed = index;
        }
        var positions = data.byChunk.get(net.minecraft.world.level.ChunkPos.asLong(x,z));
        if (positions != null) changes.computeIfAbsent(level,k -> new LinkedHashSet<>()).addAll(positions);
    }
    static int writing;
    private static final Map<ServerLevel, Set<BlockPos>> changes = new WeakHashMap<>();
    public static void changed(ServerLevel level, BlockPos pos) {
        if (writing != 0) return;
        RoadGeometry.changed(level,pos);
        var index = RoadSurfaces.installed(level);
        if (index == null || index.originals().isEmpty()) return;
        var target=RoadGeometry.target(level,pos);
        var base=RoadGeometry.support(level,pos);
        if(target==null && base==null && index.realState(pos.below())==null) return;
        var dirty=changes.computeIfAbsent(level,k->new LinkedHashSet<>());
        if(target!=null) dirty.add(target);
        if(base!=null || index.realState(pos.below())!=null) dirty.add(pos.immutable());
    }
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void flush(TickEvent.LevelTickEvent e) {
        if (e.phase != TickEvent.Phase.END || !(e.level instanceof ServerLevel level)) return;
        var dirty = changes.remove(level);
        if (dirty == null) return;
        var index = RoadSurfaces.installed(level);
        if (index == null) return;
        var data = get(level);
        var delta = new RoadAttachments();
        List<Long> removed = new ArrayList<>();
        for (var pos : dirty) {
            if (!level.isLoaded(pos)) continue;
            RoadGeometry.changed(level,pos);
            var live = level.getBlockState(pos);
            var below=RoadGeometry.support(level,pos);
            if(below==null) below=pos.below();
            var base = index.realState(below);
            var expected = index.realState(pos);
            boolean onRoad = base != null && level.getBlockState(below).is(base.getBlock());
            if (!onRoad || live.isAir() || live.getBlock() instanceof RoadNodeBlock || live.getBlock() instanceof RoadSurfaceBlock
                    || expected != null && live.is(expected.getBlock())) {
                if (data.placed.remove(pos) != null) removed.add(pos.asLong());
                data.layers.remove(pos);RoadGeometry.bind(level,pos,null);
            } else {
                var layer=RoadGeometry.layer(level,pos);
                boolean changed=data.placed.put(pos, live.getBlock()) != live.getBlock();
                if(layer!=null) {
                    changed|=!layer.equals(data.layers.put(pos,layer));
                    if(changed)delta.layers.put(pos,layer);
                }
                if(changed)delta.placed.put(pos,live.getBlock());
            }
        }
        if (removed.isEmpty() && delta.placed.isEmpty()) return;
        data.setDirty();
        var tag = delta.save(new CompoundTag());
        if (!removed.isEmpty()) tag.putLongArray("remove", removed);
        RoadNet.attachments(level,null,tag,false);
    }
}
