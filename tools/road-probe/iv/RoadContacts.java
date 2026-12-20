import net.minecraft.core.Direction;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import java.util.ArrayList;
import java.util.List;

/** 不改变全局碰撞形状。只在 IV 深度收集点调用，两个输入都已是世界坐标。 */
final class RoadContacts {
    private static final Direction.Axis[] AXES=Direction.Axis.values();
    static List<AABB> boxes(VoxelShape moved, AABB query, boolean road) {
        if(!road)return moved.toAabbs();
        List<AABB> hits=new ArrayList<>(4);
        // 仅筛选，保留完整的接触盒。裁成相交部分会把浅轮印/深穿透的深度算错。
        moved.forAllBoxes((x0,y0,z0,x1,y1,z1)->{
            if(query.intersects(x0,y0,z0,x1,y1,z1))hits.add(new AABB(x0,y0,z0,x1,y1,z1));
        });
        return hits;
    }

    /** 独立的连续探测实验：轴对齐查询盒只平移不旋转。仅供已知真实位移的移动路径使用。 */
    static double firstContact(AABB start, Vec3 delta, Iterable<VoxelShape> nearby){
        double first=Double.POSITIVE_INFINITY;
        for(VoxelShape shape:nearby)for(AABB box:shape.toAabbs()){
            first=Math.min(first,entry(start,delta,box));
            if(first==0)return 0;
        }
        return first;
    }
    private static double entry(AABB start,Vec3 delta,AABB obstacle){
        double enter=0,leave=1;
        for(Direction.Axis axis:AXES){
            double speed=delta.get(axis);
            double low=obstacle.min(axis)-start.max(axis), high=obstacle.max(axis)-start.min(axis);
            if(speed==0){
                if(low>=0 || high<=0)return Double.POSITIVE_INFINITY;
                continue;
            }
            double a=low/speed,b=high/speed;
            enter=Math.max(enter,Math.min(a,b));
            leave=Math.min(leave,Math.max(a,b));
            // 要有正长度的重叠区间。只擦边或只在终点相切不算穿入。
            if(enter>=leave)return Double.POSITIVE_INFINITY;
        }
        return enter;
    }
}
