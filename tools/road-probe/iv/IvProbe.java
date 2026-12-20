import minecrafttransportsimulator.baseclasses.BoundingBox;
import minecrafttransportsimulator.baseclasses.Point3D;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import java.util.List;
import java.util.Locale;

/** 先验证未修正路径能复现上轮的两个反例，再运行同输入对照。 */
public final class IvProbe {
    private static BoundingBox box(Vec3 p,double x,double y,double z){
        return new BoundingBox(new Point3D(p.x,p.y,p.z),x/2,y/2,z/2);
    }
    static void wheels(IvWorld replay,boolean fixed){
        int count=0,wrong=0,large=0,boxes=0;double max=0;
        for(double u:new double[]{-3.4,-1.75,0,1.75,3.4})for(int i=8;i<=RoadProbe.L*8-8;i++){
            Vec3 p=RoadProbe.ARC.point(i/8.,u,0);
            double expected=RoadProbe.landing(replay.world.road,p,.25)-(p.y-.04);
            BoundingBox wheel=box(p.add(0,.09,0),.25,.26,.25);
            replay.updateBoundingBoxCollisions(wheel,new Point3D(0,-.125,0),false);
            boxes+=replay.mutableCollidingAABBs.size();
            RoadProbe.check(!wheel.collidingBlockPositions.isEmpty(),"IV 轮印落空");
            double error=Math.abs(-wheel.currentCollisionDepth.y-expected);
            if(error>1e-8)wrong++;
            if(error>.15)large++;
            max=Math.max(max,error);count++;
        }
        System.out.printf(Locale.ROOT,"%s wrong=%d/%d above0.15=%d max=%.9f depthBoxes=%d%n",replay.getClass().getName(),wrong,count,large,max,boxes);
        RoadProbe.check(count==3765,"基准轮印数量错误");
        if(fixed)RoadProbe.check(wrong==0,"修正后仍有轮印偏差");
        else {
            RoadProbe.check(wrong==3308 && large==9,"基线应复现同格误算");
            RoadProbe.near(max,.96875,"基线误差");
        }
    }
    static void cache(IvWorld replay,boolean fixed){
        RoadBake bake=new RoadBake(8);
        var flat=new RoadBake.Arc(0,0,0,0,0,1,0,0);
        bake.add(flat,new RoadBake.Part("test:edge",java.util.List.of(new AABB(.75,0,0,1,1,1))));
        replay.world.road=bake.finish();
        BoundingBox wheel=box(new Vec3(.5,.5,.25),.2,.2,.2);
        boolean miss=replay.checkForCollisions(wheel,new Point3D(),true,false);
        boolean reuse=replay.checkForCollisions(wheel,new Point3D(0,0,.6),false,false);
        boolean fresh=replay.checkForCollisions(wheel,new Point3D(0,0,.6),true,false);
        System.out.printf("%s empty=%s sameCellOffset=%s cleared=%s%n",replay.getClass().getName(),miss,reuse,fresh);
        RoadProbe.check(!miss && reuse==fixed && fresh,"同格查询缓存不符合预期");
        replay.world.unloaded.add(BlockPos.ZERO);
        RoadProbe.check(!replay.checkForCollisions(wheel,new Point3D(0,0,.6),true,false),"查询强加载了区段");
        replay.world.unloaded.clear();
        var road=replay.world.road;
        replay.world.road=new RoadBake.Index();
        RoadProbe.check(!replay.checkForCollisions(wheel,new Point3D(0,0,.6),true,false),"卸载后残留路面");
        replay.world.road=road;
        RoadProbe.check(replay.checkForCollisions(wheel,new Point3D(0,0,.6),false,false)==fixed,"道路替换后的旧空气缓存");
    }
    static void walls(IvWorld replay){
        int samples=0;
        for(int s=1;s<RoadProbe.L;s++)for(int side:new int[]{-1,1}){
            Vec3 p=RoadProbe.ARC.point(s,side*4.94,.75);
            var contact=box(p,.25,.25,.25);
            double angle=RoadProbe.ARC.turn()*s/RoadProbe.L;
            Point3D motion=new Point3D(-side*Math.sin(angle)*.16,0,side*Math.cos(angle)*.16);
            RoadProbe.check(replay.checkForCollisions(contact,new Point3D(),false,false),"真实栏杆漏碰");
            replay.updateBoundingBoxCollisions(contact,motion,false);
            RoadProbe.check(side*contact.currentCollisionDepth.z>0,"护栏深度方向错误");
            RoadProbe.near(contact.currentCollisionDepth.y,0,"横撞产生额外抬升");
            RoadProbe.check(!contact.collidingBlockPositions.isEmpty(),"护栏未记录命中位置");
            AABB footprint=AABB.ofSize(p,.25,.25,.25);
            for(AABB b:replay.mutableCollidingAABBs)RoadProbe.check(b.intersects(footprint),"带入未接触栏杆子盒");
            samples++;
        }
        System.out.println("rail contacts="+samples);
    }
    static void fourWheels(IvWorld original,IvWorld adjusted){
        var arc=RoadProbe.ARC;
        int frames=0,contacts=0,wrong=0;double max=0;
        for(double lane:new double[]{-1.75,1.75})for(int dir:new int[]{-1,1}){
            for(int j=0;j<=176;j++){
                double s=dir>0?4+j*.5:92-j*.5;
                Vec3 center=arc.point(s,lane,0);
                double a=arc.yaw()+arc.turn()*s/arc.length();
                Vec3 forward=new Vec3(Math.cos(a)*dir,0,Math.sin(a)*dir);
                Vec3 right=new Vec3(-forward.z,0,forward.x);
                for(double axle:new double[]{-1.35,1.35})for(double side:new double[]{-.85,.85}){
                    // 用同一刚性矩形摆轮位，而非四条互不相干的平行车道；竖向按路面做静态探针。
                    Vec3 q=center.add(forward.scale(axle)).add(right.scale(side));
                    double t=arc.along(q.x,q.z);
                    double y=arc.elevation(t)+arc.lateral(t,q.x,q.z)*Math.tan(arc.roll(t));
                    var p=new Vec3(q.x,y,q.z);
                    var wheel=box(p.add(0,.10,0),.375,.30,.375);
                    double expected=RoadProbe.landing(adjusted.world.road,p,.375)-(y-.05);
                    var motion=new Point3D(forward.x*.5,-.125,forward.z*.5);
                    original.updateBoundingBoxCollisions(wheel,motion,false);
                    if(Math.abs(-wheel.currentCollisionDepth.y-expected)>1e-8)wrong++;
                    adjusted.updateBoundingBoxCollisions(wheel,motion,false);
                    max=Math.max(max,Math.abs(-wheel.currentCollisionDepth.y-expected));
                    RoadProbe.check(!wheel.collidingBlockPositions.isEmpty(),"四轮布局中有悬空轮位");
                    contacts++;
                }
                frames++;
            }
        }
        RoadProbe.near(max,0,"四轮接地与原版不一致");
        System.out.printf(Locale.ROOT,"four-wheel poses=%d contacts=%d baselineWrong=%d adjustedMax=%.9f%n",frames,contacts,wrong,max);
    }
    static void boundary(){
        var wall=List.of(Shapes.block());
        AABB face=new AABB(-.5,.25,.25,0,.75,.75);
        Vec3 inward=new Vec3(.25,0,0);
        RoadProbe.near(RoadContacts.firstContact(face,inward,wall),0,"贴边向内不能漏碰");
        RoadProbe.check(Double.isInfinite(RoadContacts.firstContact(face,inward.scale(-1),wall)),"贴边退离不应粘住");
        RoadProbe.check(Double.isInfinite(RoadContacts.firstContact(face,new Vec3(0,0,1),wall)),"沿表面切向滑动");
        RoadProbe.check(Double.isInfinite(RoadContacts.firstContact(face.move(0,0,-1),new Vec3(0,0,2),wall)),"平行擦边误报");
        RoadProbe.check(Double.isInfinite(RoadContacts.firstContact(face.move(-.25,0,0),inward,wall)),"终点仅相切不应算穿入");
        RoadProbe.check(Double.isInfinite(RoadContacts.firstContact(face,Vec3.ZERO,wall)),"静止相切误报");
        RoadProbe.near(RoadContacts.firstContact(face.move(.25,0,0),Vec3.ZERO,wall),0,"初始重叠");
        RoadProbe.near(RoadContacts.firstContact(face.move(-1,0,0),new Vec3(4,0,0),List.of(Shapes.block().move(1,0,0),Shapes.block())),.25,"必须返回最近遮挡");
        System.out.println("sweep boundaries=8");
    }
    static void crossing(IvWorld replay){
        int missed=0,detected=0,clear=0;
        for(int s=3;s<=93;s+=2)for(int side:new int[]{-1,1})for(int dir:new int[]{1,-1}){
            Vec3 a=RoadProbe.ARC.point(s,(4.94-dir*.82)*side,.73);
            Vec3 b=RoadProbe.ARC.point(s,(4.94+dir*.82)*side,.73);
            Vec3 d=b.subtract(a); AABB start=AABB.ofSize(a,.30,.30,.30);
            var wheel=box(a,.30,.30,.30);
            RoadProbe.check(!replay.checkForCollisions(wheel,new Point3D(),true,false),"起点碰到了栏杆");
            if(!replay.checkForCollisions(wheel,new Point3D(d.x,d.y,d.z),false,false))missed++;
            var candidates=RoadProbe.nearby(replay.world.road,start.expandTowards(d));
            double t=RoadContacts.firstContact(start,d,candidates);
            RoadProbe.check(t>0 && t<1,"跨栏未检测到中途接触");
            // 用 IV 自身分别查首次接触的前后，避免把扫掠外框当作真实相交。
            for(int step:new int[]{-1,1}){
                Vec3 off=d.scale(t+step*.0001);
                boolean hit=replay.checkForCollisions(wheel,new Point3D(off.x,off.y,off.z),false,false);
                RoadProbe.check(hit==(step==1),"扫掠首次接触前后与 IV 不符");
            }
            detected++;
            Vec3 inside=RoadProbe.ARC.point(s,side*3.4,.73);
            Vec3 along=RoadProbe.ARC.point(s+dir*1.64,side*3.4,.73).subtract(inside);
            AABB air=AABB.ofSize(inside,.30,.30,.30);
            RoadProbe.check(!Double.isFinite(RoadContacts.firstContact(air,along,RoadProbe.nearby(replay.world.road,air.expandTowards(along)))),"沿栏移动误报");
            clear++;
        }
        System.out.printf("crossing endpointMiss=%d sweptHits=%d parallelClear=%d%n",missed,detected,clear);
        RoadProbe.check(missed==detected,"跨栏反例缺失");
    }
    static void stacked(IvWorld replay){
        // 同格两层板，分别从上、下、侧面及层间空隙接近。位于负坐标、跨区边界附近。
        RoadBake bake=new RoadBake(8);
        var flat=new RoadBake.Arc(-16,64,-1,0,0,1,0,0);
        bake.add(flat,new RoadBake.Part("test:layers",List.of(new AABB(0,0,0,1,.25,1),new AABB(0,.75,0,1,1,1))));
        replay.world.road=bake.finish();
        Vec3 p=new Vec3(-15.5,64.5,-.5);
        var q=box(p,.25,.25,.25);
        RoadProbe.check(!replay.checkForCollisions(q,new Point3D(),true,false),"层间空气被封死");
        for(int dir:new int[]{-1,1}){
            Point3D offset=new Point3D(0,dir*.1875,0);
            RoadProbe.check(replay.checkForCollisions(q,offset,false,false),"层间位移漏判");
            var at=box(p.add(0,offset.y,0),.25,.25,.25);
            for(boolean clamp:new boolean[]{false,true}){
                replay.updateBoundingBoxCollisions(at,new Point3D(0,dir*.025,0),clamp);
                RoadProbe.near(at.currentCollisionDepth.y,dir*(clamp?.025:.0625),"分层竖向深度");
                RoadProbe.check(replay.mutableCollidingAABBs.size()==1,"错误引入另一层");
            }
        }
        for(int sign:new int[]{-1,1})for(boolean alongX:new boolean[]{false,true}){
            Vec3 center=p.add(alongX?-sign*.5625:0,-.375,alongX?0:-sign*.5625);
            var at=box(center,.25,.125,.25);
            replay.updateBoundingBoxCollisions(at,new Point3D(alongX?sign*.2:0,0,alongX?0:sign*.2),false);
            RoadProbe.near(alongX?at.currentCollisionDepth.x:at.currentCollisionDepth.z,sign*.0625,"分层横向深度");
        }
    }
    static void nonRoad(IvWorld a,IvWorld b){
        // 普通多盒故意保留 IV 既有行为，防止把所有楼梯、栅栏和流体一起改掉。
        var shape=Shapes.or(Shapes.box(0,0,0,1,.25,1),Shapes.box(.75,.25,.75,1,1,1));
        var plain=new IvWorld.State(shape,false,false,false);
        int tests=0;
        for(var state:List.of(plain,new IvWorld.State(Shapes.block(),true,false,false),
                new IvWorld.State(Shapes.empty(),false,true,false),new IvWorld.State(Shapes.block(),false,false,false))){
            for(boolean clamp:new boolean[]{false,true}){
                var p=new Point3D(.25,.3125,.25);
                var direction=new Point3D(.05,-.04,-.05);
                var left=new BoundingBox(new Point3D(),p,.125,.125,.125,true,null);
                var right=new BoundingBox(new Point3D(),p,.125,.125,.125,true,null);
                for(var w:List.of(a,b)){
                    w.world.road=new RoadBake.Index();w.world.other.put(BlockPos.ZERO,state);
                    w.updateBoundingBoxCollisions(w==a?left:right,direction,clamp);
                }
                RoadProbe.check(a.mutableCollidingAABBs.equals(b.mutableCollidingAABBs),"改动了普通方块子盒");
                RoadProbe.check(left.collidingBlockPositions.equals(right.collidingBlockPositions),"改动了普通方块位置");
                for(double diff:new double[]{left.currentCollisionDepth.x-right.currentCollisionDepth.x,
                    left.currentCollisionDepth.y-right.currentCollisionDepth.y,left.currentCollisionDepth.z-right.currentCollisionDepth.z})
                    RoadProbe.near(diff,0,"改动了普通方块深度");
                for(boolean clear:new boolean[]{true,false}){
                    boolean l=a.checkForCollisions(left,new Point3D(),clear,false),r=b.checkForCollisions(right,new Point3D(),clear,false);
                    RoadProbe.check(l==r && a.knownAirBlocks.equals(b.knownAirBlocks),"改动了非道路缓存");
                }
                tests++;
            }
        }
        System.out.println("non-road controls="+tests);
    }
    public static void main(String[] args) throws Exception {
        boundary();
        IvWorld original=IvReplay.create(false),adjusted=IvReplay.create(true);
        cache(original,false);cache(adjusted,true);
        original.world.road=adjusted.world.road=RoadProbe.run(args);
        wheels(original,false);wheels(adjusted,true);walls(adjusted);
        fourWheels(original,adjusted);crossing(adjusted);
        stacked(adjusted);nonRoad(original,adjusted);
        System.out.println("IV REPLAY PASS");
    }
}
