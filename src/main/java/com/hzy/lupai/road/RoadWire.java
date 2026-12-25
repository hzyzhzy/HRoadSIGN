package com.hzy.lupai.road;

import com.hzy.lupai.Lupai;
import net.minecraft.core.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.RedstoneSide;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import java.util.*;

@Mod.EventBusSubscriber(modid=Lupai.MOD_ID)
public final class RoadWire {
    private static final Map<ServerLevel,LinkedHashSet<BlockPos>> pending=new WeakHashMap<>();
    public static void schedule(ServerLevel level,BlockPos pos,BlockState old,BlockState state) {
        if(!state.is(Blocks.REDSTONE_LAMP) && !old.is(Blocks.REDSTONE_WIRE) && !state.is(Blocks.REDSTONE_WIRE) && !old.isSignalSource() && !state.isSignalSource())return;
        if(RoadGeometry.support(level,pos)==null)return;
        var set=pending.computeIfAbsent(level,k->new LinkedHashSet<>());
        if(state.is(Blocks.REDSTONE_WIRE) || state.is(Blocks.REPEATER) || state.is(Blocks.REDSTONE_LAMP))set.add(pos.immutable());
        for(var d:Direction.Plane.HORIZONTAL) {
            var p=RoadGeometry.neighbor(level,pos,d);
            if(p!=null)set.add(p);
        }
    }
    public static int input(Level level,BlockPos pos,Direction d) {
        var q=RoadGeometry.neighbor(level,pos,d);
        if(q==null || !level.hasChunkAt(q))return 0;
        var other=level.getBlockState(q);
        return other.is(Blocks.REDSTONE_WIRE)?other.getValue(RedStoneWireBlock.POWER):other.getSignal(level,q,d);
    }
    public static void lamp(ServerLevel level,BlockPos pos,BlockState state,boolean scheduled) {
        boolean powered=false;
        for(var d:Direction.Plane.HORIZONTAL) if(input(level,pos,d)>0){powered=true;break;}
        if(powered==state.getValue(RedstoneLampBlock.LIT))return;
        if(!powered && !scheduled) {
            if(!level.getBlockTicks().hasScheduledTick(pos,Blocks.REDSTONE_LAMP))level.scheduleTick(pos,Blocks.REDSTONE_LAMP,4);
        } else level.setBlock(pos,state.setValue(RedstoneLampBlock.LIT,powered),Block.UPDATE_CLIENTS);
    }
    public static int strength(Level level,BlockPos pos) {
        int power=0;
        for(var d:Direction.Plane.HORIZONTAL) {
            var q=RoadGeometry.neighbor(level,pos,d);
            if(q==null || !level.hasChunkAt(q))continue;
            var other=level.getBlockState(q);
            if(other.is(Blocks.REDSTONE_WIRE))power=Math.max(power,other.getValue(RedStoneWireBlock.POWER)-1);
            else if(other.isSignalSource())power=Math.max(power,other.getSignal(level,q,d));
        }
        return Math.min(15,power);
    }
    @SubscribeEvent public static void tick(TickEvent.LevelTickEvent e) {
        if(e.phase!=TickEvent.Phase.END || !(e.level instanceof ServerLevel l))return;
        var queue=pending.get(l);if(queue==null)return;
        int budget=4096;
        while(!queue.isEmpty() && budget-->0) {
            var it=queue.iterator();var p=it.next();it.remove();
            if(!l.hasChunkAt(p))continue;
            var state=l.getBlockState(p);
            if(state.is(Blocks.REDSTONE_LAMP)){lamp(l,p,state,false);continue;}
            if(state.is(Blocks.REPEATER)) {
                state.neighborChanged(l,p,Blocks.REDSTONE_WIRE,p,false);
                continue;
            }
            if(!state.is(Blocks.REDSTONE_WIRE))continue;
            var base=RoadGeometry.support(l,p);if(base==null)continue;
            if(!state.canSurvive(l,p)) { l.destroyBlock(p,true);continue; }
            var next=state.setValue(RedStoneWireBlock.POWER,strength(l,p));
            for(var d:Direction.Plane.HORIZONTAL) {
                var q=RoadGeometry.neighbor(l,p,d);
                boolean connected=false;
                if(q!=null && l.hasChunkAt(q)) {
                    var neighbor=l.getBlockState(q);
                    connected=neighbor.is(Blocks.REDSTONE_LAMP) || neighbor.isSignalSource();
                    if(neighbor.getBlock() instanceof DiodeBlock) connected=neighbor.getValue(DiodeBlock.FACING).getAxis()==d.getAxis();
                }
                next=next.setValue(RedStoneWireBlock.PROPERTY_BY_DIRECTION.get(d),connected?RedstoneSide.SIDE:RedstoneSide.NONE);
            }
            if(next!=state) l.setBlock(p,next,Block.UPDATE_CLIENTS|Block.UPDATE_KNOWN_SHAPE);
        }
        if(queue.isEmpty())pending.remove(l);
    }
}
