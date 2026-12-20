import minecrafttransportsimulator.baseclasses.BoundingBox;
import minecrafttransportsimulator.baseclasses.Point3D;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.*;

/** 只替代世界查询及标签；轮印、位置、形状、相交和深度计算使用真实类。 */
abstract class IvWorld {
    final List<AABB> mutableCollidingAABBs = new ArrayList<>();
    final Set<BlockPos> knownAirBlocks = new HashSet<>();
    final Level world = new Level();
    abstract void updateBoundingBoxCollisions(BoundingBox box, Point3D motion, boolean clamp);
    abstract boolean checkForCollisions(BoundingBox box, Point3D motion, boolean clear, boolean breakLeaves);

    static final class Tags { static final Object LEAVES = new Object(); }
    record State(VoxelShape shape, boolean leaf, boolean liquid, boolean road) {
        boolean is(Object tag){return tag==Tags.LEAVES && leaf;}
        VoxelShape getCollisionShape(Level level, BlockPos pos){return shape;}
    }
    static final class Level {
        RoadBake.Index road = new RoadBake.Index();
        final Map<BlockPos,State> other = new HashMap<>();
        final Set<BlockPos> unloaded = new HashSet<>();
        boolean isLoaded(BlockPos pos){return !unloaded.contains(pos);}
        VoxelShape roadAt(BlockPos p){return road.get(p.getX(),p.getY(),p.getZ());}
        boolean isEmptyBlock(BlockPos p){return !other.containsKey(p) && roadAt(p).isEmpty();}
        State getBlockState(BlockPos p){
            State state=other.get(p);
            if(state!=null)return state;
            VoxelShape shape=roadAt(p);
            return new State(shape,false,false,!shape.isEmpty());
        }
        boolean destroyBlock(BlockPos p,boolean drop){return other.remove(p)!=null;}
    }
    // 缓存未命中不增加访问；命中后再看同维度已发布的道路索引，不能强加载区块。
    static boolean cachedAir(Set<?> air,Object key,Level level){
        if(!air.contains(key))return false;
        if(!(key instanceof BlockPos p) || !level.isLoaded(p))return true;
        return level.other.containsKey(p) || level.roadAt(p).isEmpty();
    }
}
