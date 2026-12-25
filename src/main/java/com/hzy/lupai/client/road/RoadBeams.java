package com.hzy.lupai.client.road;

import com.hzy.lupai.Lupai;
import com.hzy.lupai.road.RoadBeam;
import com.hzy.lupai.road.RoadNodeBlock;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.level.ChunkEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import java.util.*;

@Mod.EventBusSubscriber(modid=Lupai.MOD_ID,value=Dist.CLIENT)
public final class RoadBeams {
    private static final Map<Long,Set<BlockPos>> chunks=new HashMap<>();
    private static final Set<BlockPos> nodes=new HashSet<>();
    private static ClientLevel world;
    private static final Map<Long,BlockPos> columns=new HashMap<>();
    private static boolean dirty;

    static void reset(ClientLevel next) {
        if (world==next) return;
        chunks.clear();nodes.clear();columns.clear();dirty=false;world=next;
    }
    private static void drop(long key) {
        var old=chunks.remove(key);
        if (old!=null) {nodes.removeAll(old);dirty=true;}
    }
    @SubscribeEvent public static void unload(ChunkEvent.Unload e) {
        if(e.getLevel()==world) drop(e.getChunk().getPos().toLong());
    }
    public static void reload(LevelChunk chunk) {
        if (!(chunk.getLevel() instanceof ClientLevel level) || level!=Minecraft.getInstance().level) return;
        reset(level);
        drop(chunk.getPos().toLong());
        chunk.findBlocks(s->s.getBlock() instanceof RoadNodeBlock,(p,s)->changed(level,p,s));
    }
    public static void changed(ClientLevel level,BlockPos pos,BlockState state) {
        if(level!=Minecraft.getInstance().level) return;
        reset(level);
        dirty=true;
        long key=ChunkPos.asLong(pos);
        if(state.getBlock() instanceof RoadNodeBlock) {
            var p=pos.immutable();
            chunks.computeIfAbsent(key,k->new HashSet<>()).add(p);nodes.add(p);
        } else {
            nodes.remove(pos);
            var list=chunks.get(key);
            if(list!=null && list.remove(pos) && list.isEmpty()) chunks.remove(key);
        }
    }
    static Collection<BlockPos> columns() {
        if(dirty) {
            columns.clear();
            for(var p:nodes) columns.merge(ChunkPos.asLong(p.getX(),p.getZ()),p,(a,b)->a.getY()<b.getY()?a:b);
            dirty=false;
        }
        return columns.values();
    }
    static BlockPos pick(Minecraft mc) {
        if (world!=mc.level || mc.player==null || world==null || RoadClient.draft.first!=null) return null;
        return RoadBeam.pick(nodes,mc.player.position(),mc.player.getEyePosition(),mc.player.getLookAngle(),world.getMaxBuildHeight());
    }
}
