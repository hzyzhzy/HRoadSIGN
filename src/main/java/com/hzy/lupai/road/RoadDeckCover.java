package com.hzy.lupai.road;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.*;
import java.util.*;
import static com.hzy.lupai.road.RoadObjDeformer.*;

final class RoadDeckCover {
    private record Move(long id, BlockPos target, double cost) {}
    private static long column(BlockPos p){return ChunkPos.asLong(p.getX(),p.getZ());}
    private static double edge(Vec3 a, Vec3 b, double x, double z) {
        return (b.x-a.x)*(z-a.z)-(b.z-a.z)*(x-a.x);
    }
    private static boolean triangle(Vec3 a,Vec3 b,Vec3 c,double x,double z) {
        double u=edge(a,b,x,z),v=edge(b,c,x,z),w=edge(c,a,x,z);
        return Math.abs(u+v+w)>1e-9 && (u>=-1e-7 && v>=-1e-7 && w>=-1e-7 || u<=1e-7 && v<=1e-7 && w<=1e-7);
    }
    static void match(RoadData.Segment segment,RoadData.Template t,RoadCurve curve,int count,RoadTemplateView view,
                      Map<Long,BlockPos> carriers, Map<BlockPos,BlockState> states, Map<BlockPos,VoxelShape> shapes,Set<BlockPos> reserved) {
        var candidates=new HashMap<Long,List<Move>>();
        var counts=new HashMap<Long,Integer>();
        var deck=new LinkedHashSet<Long>();
        for(var cell:t.cells()) {
            var state=cell.state();
            if(cell.y()!=0 || state.isAir() || RoadSurfaces.isMaterialized(state) || !state.isSolidRender(view,view.pos(cell)))continue;
            for(int tile=0;tile<count;tile++) {
                long id=BlockPos.asLong(cell.x(),0,cell.z()+tile*t.length());
                BlockPos current=carriers.get(id);if(current==null)continue;
                counts.merge(column(current),1,Integer::sum);
                var frame=cellCenter(curve,cell,t,tile,count);var center=frame.position();
                var p=BlockPos.containing(center);
                if(segment.projectedDeck()) for(int side=0;side<2;side++) {
                    double z0=side*.5,z1=z0+.5;
                    var a=vertex(curve,cell,t,0,1,z0,tile,count);var b=vertex(curve,cell,t,1,1,z0,tile,count);
                    var c=vertex(curve,cell,t,1,1,z1,tile,count);var d=vertex(curve,cell,t,0,1,z1,tile,count);
                    for(int x=p.getX()-2;x<=p.getX()+2;x++)for(int z=p.getZ()-2;z<=p.getZ()+2;z++)
                        if(triangle(a,b,c,x+.5,z+.5)||triangle(c,d,a,x+.5,z+.5))deck.add(ChunkPos.asLong(x,z));
                }
                for(var q:BlockPos.betweenClosed(p.offset(-1,0,-1),p.offset(1,0,1))) {
                    long col=column(q);
                    if(!segment.projectedDeck()) {
                        double dx=q.getX()+.5-center.x,dz=q.getZ()+.5-center.z;
                        double lateral=dx*frame.right().x+dz*frame.right().z;
                        double along=dx*frame.forward().x+dz*frame.forward().z;
                        if(Math.abs(lateral)<=.51 && Math.abs(along)<=curve.length()/count/t.length()*.5+.02)deck.add(col);
                    }
                    if(col==column(current) || q.distToCenterSqr(center)>2.26 || reserved.contains(q) || q.equals(segment.a()) || q.equals(segment.b()))continue;
                    candidates.computeIfAbsent(col,k->new ArrayList<>()).add(new Move(id,q.immutable(),q.distToCenterSqr(center)));
                }
            }
        }
        for(var list:candidates.values())list.sort(Comparator.comparingDouble(Move::cost));

        var ordered=new ArrayList<>(deck);
        if(segment.projectedDeck()) ordered.removeIf(counts::containsKey);
        ordered.sort(Comparator.comparingInt(col->{
            int x=ChunkPos.getX(col),z=ChunkPos.getZ(col),inside=0;
            for(int i=-2;i<=2;i++)for(int j=-2;j<=2;j++)if(deck.contains(ChunkPos.asLong(x+i,z+j)))inside++;
            return -inside;
        }));
        for(long hole:ordered) {
            if(counts.containsKey(hole))continue;
            var queue=new ArrayDeque<Long>();queue.add(hole);
            var via=new HashMap<Long,Move>();via.put(hole,null);
            while(!queue.isEmpty() && via.size()<512) {
                long col=queue.remove();
                for(var step:candidates.getOrDefault(col,List.of())) {

                    var old=carriers.get(step.id);long source=column(old);
                    if(via.containsKey(source))continue;
                    Move parent=via.get(col);
                    if(states.containsKey(step.target) && (parent==null || !carriers.get(parent.id).equals(step.target)))continue;
                    via.put(source,step);
                    if(counts.get(source)>1 || !deck.contains(source)) {
                        var chain=new ArrayList<Move>();
                        for(Move m=step;m!=null;m=via.get(column(m.target)))chain.add(m);
                        Collections.reverse(chain);
                        for(var m:chain) {
                            var prev=carriers.put(m.id,m.target);
                            if(states.put(m.target,states.remove(prev))!=null)throw new IllegalStateException("路面投影重叠");
                            shapes.put(m.target,shapes.remove(prev));
                        }
                        counts.compute(source,(k,n)->n==1?null:n-1);counts.put(hole,1);queue.clear();break;
                    }
                    queue.add(source);
                }
            }
        }
    }
}
