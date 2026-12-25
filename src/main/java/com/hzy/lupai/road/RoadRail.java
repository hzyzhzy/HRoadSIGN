package com.hzy.lupai.road;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.fml.ModList;
import java.util.ArrayList;
import java.lang.reflect.Method;

final class RoadRail {
    static boolean node(BlockState state) {
        return ModList.get().isLoaded("mtr") && Bridge.node(state);
    }
    static RoadCurve.RailPath read(ServerLevel level, BlockPos a, BlockPos b) {
        if (!node(level.getBlockState(a)) || !node(level.getBlockState(b)))
            throw new IllegalArgumentException("请选择两个已连接的 MTR 轨道节点");
        return Bridge.read(level,a,b);
    }
    static RoadCurve.RailPath above(ServerLevel level, BlockPos a, BlockPos b) {
        var x=a.above(2); var y=b.above(2);
        if(!level.isInWorldBounds(x) || !level.isInWorldBounds(y) || !node(level.getBlockState(x)) || !node(level.getBlockState(y))) return null;
        return Bridge.connected(level,x,y) ? read(level,x,y) : null;
    }
    static RoadCurve.RailPath translated(RoadCurve.RailPath path,BlockPos delta) {
        if(delta.equals(new BlockPos(0,2,0)))return path;
        var shift=new Vec3(-delta.getX(),2-delta.getY(),-delta.getZ());
        var samples=path.samples().stream().map(v->new RoadCurve.RailSample(v.pos().add(shift),v.roll())).toList();
        return new RoadCurve.RailPath(path.distance(),samples);
    }
    private static final class Bridge {
        static boolean connected(ServerLevel level,BlockPos a,BlockPos b) {
            var data=mtr.data.RailwayData.getInstance(level);
            if(data==null)return false;
            var edges=data.getRailsMap().get(a);
            return edges!=null && edges.containsKey(b);
        }
        static boolean node(BlockState state) { return state.getBlock() instanceof mtr.block.BlockNode; }
        static RoadCurve.RailPath read(ServerLevel level,BlockPos a,BlockPos b) {
            var data=mtr.data.RailwayData.getInstance(level);
            if(data==null)throw new IllegalArgumentException("轨道数据尚未加载");
            var edges=data.getRailsMap().get(a);
            var rail=edges==null?null:edges.get(b);
            if(rail==null || !rail.isValid())throw new IllegalArgumentException("节点间没有有效直连轨道，请逐段选择");
            return sample(rail,a,b);
        }
        static RoadCurve.RailPath sample(mtr.data.Rail rail,BlockPos a,BlockPos b) {
            double length=rail.getLength();
            if(!(length>0 && length<=4096))throw new IllegalArgumentException("轨道过长或长度无效");
            int count=Math.max(2,(int)Math.ceil(length*4));
            var points=new ArrayList<RoadCurve.RailSample>(count+1);
            Method roll=null;
            for(var api:rail.getClass().getInterfaces()) {
                try { roll=api.getMethod("getRollAngle",mtr.data.Rail.class,double.class);break; }
                catch(NoSuchMethodException ignored) { }
            }
            boolean reversed=rail.getPosition(0).distanceToSqr(Vec3.atBottomCenterOf(b))<rail.getPosition(0).distanceToSqr(Vec3.atBottomCenterOf(a));
            for(int i=0;i<=count;i++) {
                double d=length*((reversed?count-i:i)/(double)count);
                var v=rail.getPosition(d);double angle=0;
                if(roll!=null)try { angle=((Number)roll.invoke(null,rail,d)).doubleValue()*(reversed?-1:1); }
                catch(ReflectiveOperationException ex) { throw new IllegalArgumentException("读取轨道超高失败",ex); }
                points.add(new RoadCurve.RailSample(v,angle));
            }
            if(points.get(0).pos().distanceToSqr(Vec3.atBottomCenterOf(a))>1 || points.get(count).pos().distanceToSqr(Vec3.atBottomCenterOf(b))>1)
                throw new IllegalArgumentException("轨道端点与所选节点不一致");
            return new RoadCurve.RailPath(length,points);
        }
    }
}
