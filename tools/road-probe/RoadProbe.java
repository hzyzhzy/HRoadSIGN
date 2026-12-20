import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.*;

import java.nio.file.Path;
import java.util.*;
import java.util.zip.ZipFile;
import static java.lang.Math.*;

/** 路面、标线和栏杆共用一个里程坐标。碰撞测试直接调用开发环境的原版形状库，不启动 MC。 */
public final class RoadProbe {
    static final double L=96, HALF=5.5;
    static final RoadBake.Arc ARC=new RoadBake.Arc(-49.125,63.875,-19.625,0,toRadians(30),L,.05,toRadians(-4));
    static final RoadBake.Part DECK=new RoadBake.Part("deck",List.of(new AABB(-HALF,-.375,0,HALF,0,L)));
    record Placement(RoadSamples.Model model,double station,double offset,double lift) {
        RoadBake.Part part(){return model.at(station,offset,lift);}
    }
    static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);}
    static void near(double a,double b,String what){check(abs(a-b)<1e-8,what+": "+a+" != "+b);}
    static int floorInt(double a){return (int)floor(a);}
    static boolean hit(RoadBake.Index index, Vec3 p){
        int x=floorInt(p.x),y=floorInt(p.y),z=floorInt(p.z);
        AABB q=AABB.ofSize(p.subtract(x,y,z),.001,.001,.001);
        return Shapes.joinIsNotEmpty(Shapes.create(q),index.get(x,y,z),BooleanOp.AND);
    }
    static RoadBake.Index build(int n,int deckN,List<Placement> placements){
        RoadBake bake=new RoadBake(n,deckN);bake.add(ARC,DECK);
        for(Placement placement:placements)bake.add(ARC,placement.part());
        return bake.finish();
    }
    static void same(RoadBake.Index a,RoadBake.Index b){
        check(a.cells==b.cells && a.sections.keySet().equals(b.sections.keySet()),"标线新增或移除了承重格");
        for(var page:a.sections.entrySet()){
            short[] l=page.getValue(),r=b.sections.get(page.getKey());
            for(int i=0;i<l.length;i++)if(l[i]!=0 || r[i]!=0){
                VoxelShape x=a.palette.get(Short.toUnsignedInt(l[i])), y=b.palette.get(Short.toUnsignedInt(r[i]));
                check(!Shapes.joinIsNotEmpty(x,y,BooleanOp.NOT_SAME),"标线改变了碰撞体");
            }
        }
    }
    static void controls(){
        var flat=new RoadBake.Arc(-16,0,-16,0,0,L,0,0);
        var upper=new RoadBake.Arc(-16,5,-16,0,0,L,0,0);
        var b=new RoadBake(4);b.add(flat,DECK);b.add(upper,DECK);var index=b.finish();
        check(hit(index,new Vec3(-.1,-.1,-16)) && hit(index,new Vec3(-.1,4.9,-16)),"跨区/立交缺层");
        check(!hit(index,new Vec3(-.1,2,-16)),"立交净空被填死");
        check(index.palette.size()==4,"直线应仅有三种非空气形状");
        for(String id:List.of("lupai:fishbone_line_a","lupai:fishbone_line_b")){
            check(new RoadBake.Part(id,DECK.boxes()).boxes().isEmpty(),"错误配置给鱼骨线加了碰撞");
        }
        System.out.printf("flat+overpass cells=%d shapes=%d%n",index.cells,index.palette.size()-1);
        for(double turn:new double[]{-PI/2,0,PI/2}){
            var a=new RoadBake.Arc(-4,64,14,.31,turn,32,-.05,copySign(.07,-turn));
            for(int i=0;i<=128;i++)for(double u:new double[]{-5,0,5}){
                double s=i*.25;Vec3 p=a.point(s,u,.37);
                near(a.along(p.x,p.z),s,"正反向里程");
                near(a.lateral(s,p.x,p.z),u*cos(a.roll(s))-.37*sin(a.roll(s)),"断面逆映射");
            }
        }
        near(ARC.point(L,0,0).y-ARC.y0(),4.8,"纵坡");
        near(ARC.point(48,-HALF,0).y-ARC.point(48,HALF,0).y,11*sin(toRadians(4)),"外侧必须更高");
        near(ARC.roll(0),0,"入弯");near(ARC.roll(L),0,"出弯");
        // 相邻端点分成两段独立烘焙，检测断面和跨格接缝（同一条直坡）。
        var c=new RoadBake.Arc(-17,64,-16,0,0,32,.05,0);
        var d=new RoadBake.Arc(15,65.6,-16,0,0,64,.05,0);
        var split=new RoadBake(4);split.add(c,new RoadBake.Part("a",List.of(new AABB(-5.5,-.375,0,5.5,0,32))));
        split.add(d,new RoadBake.Part("b",List.of(new AABB(-5.5,-.375,0,5.5,0,64))));
        var single=new RoadBake(4);single.add(new RoadBake.Arc(-17,64,-16,0,0,L,.05,0),DECK);
        same(single.finish(),split.finish());
    }
    static void checkSample(RoadSamples.Model m,int count,boolean atBottom,boolean atTop){
        check(m.boxes().size()==count,m.id()+" 碰撞数");
        RoadBake bake=new RoadBake(8);bake.add(ARC,m.at(48,0,0));var index=bake.finish();
        check((index.cells>0)==(count>0),m.id()+" 占格不符");
        check(hit(index,ARC.point(48,0,.15))==atBottom,m.id()+" 底部");
        check(hit(index,ARC.point(48,0,.88))==atTop,m.id()+" 上部");
    }
    static void thinRail(RoadSamples.Model iron){
        check(iron.boxes().size()==1,"铁栏杆中段碰撞数变化");
        var beam=iron.boxes().get(0);
        near(beam.getXsize(),2./16,"铁栏杆宽度");
        double u=4+beam.getCenter().x, v=beam.getCenter().y;
        for(int n:new int[]{8,16}){
            var bake=new RoadBake(n,4);
            for(int i=0;i<L;i++)bake.add(ARC,iron.at(i+.5,4,0));
            var index=bake.finish();int misses=0,tests=0;
            for(int j=1;j<L*16;j++){
                double s=j/16.;tests++;
                if(!hit(index,ARC.point(s,u,v)))misses++;
                check(!hit(index,ARC.point(s,u,.5)),"架空铁栏下方被填实");
            }
            System.out.printf("iron width=2px grid=1/%d misses=%d/%d filledBelow=0%n",n,misses,tests);
            if(n==16)check(misses==0,"铁栏杆细采样漏碰");
        }
    }
    static List<Vec3> section(Placement p,double z){
        return p.model.faces().stream().flatMap(Arrays::stream).filter(v->abs(v.z-z)<1e-6)
                .map(v->ARC.point(v.z+p.station,v.x+p.offset,v.y+p.lift)).distinct().toList();
    }
    static void mesh(List<Placement> solids,List<Placement> paint,List<RoadSamples.Model> samples) throws Exception {
        RoadMesh preview=new RoadMesh(ARC);preview.deck(HALF);
        solids.forEach(preview::place);paint.forEach(preview::place);
        check(preview.paintSamples>0 && preview.minClearance>.002 && preview.maxClearance<.006,"标线穿地或悬空");
        var pieces=solids.stream().filter(p->p.model.id().equals("lupai:guardrail_double_wave")).toList();
        double halfSpan=L/(2*pieces.size()), gap=0;
        for(int i=1;i<pieces.size();i++){
            var end=section(pieces.get(i-1),halfSpan);var start=section(pieces.get(i),-halfSpan);
            check(end.size()>=4 && end.size()==start.size(),"双波截面不匹配");
            for(Vec3 p:end)gap=max(gap,start.stream().mapToDouble(p::distanceTo).min().orElseThrow());
        }
        check(gap<1e-5,"双波栏板接缝超差");
        int sampleFaces=0;
        for(var sample:samples){
            RoadMesh isolated=new RoadMesh(ARC);isolated.place(new Placement(sample,48,2,0));
            check(isolated.triangles()>0,"样本未生成几何："+sample.id());sampleFaces+=isolated.triangles();
        }
        System.out.printf(Locale.ROOT,"mesh triangles=%d sections=%d groups=%d paintSamples=%d clearance=%.6f..%.6f waveJoints=%d maxGap=%.9f separateSampleTriangles=%d%n",
                preview.triangles(),preview.regions(),preview.groups.size(),preview.paintSamples,preview.minClearance,preview.maxClearance,pieces.size()-1,gap,sampleFaces);
        RoadPreview.save(preview);
    }
    static double landing(RoadBake.Index index,Vec3 p,double width){
        // 只做垂直扫掠；不是骑马运动控制器。初始底面高出理论路面 0.45 格。
        AABB probe=new AABB(p.x-width/2,p.y+.45,p.z-width/2,p.x+width/2,p.y+1,p.z+width/2);
        double dy=-1;
        for(int x=floorInt(probe.minX);x<=floorInt(probe.maxX);x++)
            for(int z=floorInt(probe.minZ);z<=floorInt(probe.maxZ);z++)
                for(int y=floorInt(p.y-.55);y<=floorInt(p.y+.45);y++){
                    VoxelShape shape=index.get(x,y,z);
                    if(!shape.isEmpty())dy=shape.collide(Direction.Axis.Y,probe.move(-x,-y,-z),dy);
                }
        check(dy>-.9,"承重断面漏空 "+p+" width="+width);
        return p.y+.45+dy;
    }
    // 简化扫掠：原版逐轴裁剪，水平遇阻时尝试抬脚再下落。不模拟骑乘控制、速度或网络纠正。
    static List<VoxelShape> nearby(RoadBake.Index index,AABB range){
        List<VoxelShape> list=new ArrayList<>();
        for(int x=floorInt(range.minX);x<=floorInt(range.maxX);x++)
            for(int z=floorInt(range.minZ);z<=floorInt(range.maxZ);z++)
                for(int y=floorInt(range.minY);y<=floorInt(range.maxY);y++){
                    VoxelShape shape=index.get(x,y,z);
                    if(!shape.isEmpty())list.add(shape.move(x,y,z));
                }
        return list;
    }
    static AABB horizontal(AABB box,List<VoxelShape> shapes,double dx,double dz){
        boolean zFirst=abs(dx)<abs(dz);
        if(zFirst)box=box.move(0,0,Shapes.collide(Direction.Axis.Z,box,shapes,dz));
        box=box.move(Shapes.collide(Direction.Axis.X,box,shapes,dx),0,0);
        if(!zFirst)box=box.move(0,0,Shapes.collide(Direction.Axis.Z,box,shapes,dz));
        return box;
    }
    static void drive(RoadBake.Index index){
        double maxRise=0;int moves=0,climbs=0,stops=0;
        for(double size:new double[]{.6,1.4})for(int dir:new int[]{1,-1})for(double side:new double[]{-2.5,2.5}){
            double step=size<1?.6:1, half=size/2;
            double first=dir==1?1:L-1;
            Vec3 p=ARC.point(first,side,0);double y=landing(index,p,size);
            AABB box=new AABB(p.x-half,y,p.z-half,p.x+half,y+1.8,p.z+half);
            for(int i=1;i<=(L-2)*4;i++){
                Vec3 next=ARC.point(first+dir*.25*i,side,0);
                double dx=next.x-p.x,dz=next.z-p.z;
                var shapes=nearby(index,box.expandTowards(dx,step,dz).expandTowards(0,-.3,0));
                AABB moved=horizontal(box,shapes,dx,dz);
                double up=0;
                if(moved.getCenter().distanceToSqr(next.x,box.getCenter().y,next.z)>1e-12){
                    up=Shapes.collide(Direction.Axis.Y,box,shapes,step);
                    moved=horizontal(box.move(0,up,0),shapes,dx,dz);climbs++;
                }
                near(next.x,moved.getCenter().x,"沿路 X 受阻");near(next.z,moved.getCenter().z,"沿路 Z 受阻");
                double down=Shapes.collide(Direction.Axis.Y,moved,shapes,-up-.3);
                moved=moved.move(0,down,0);
                near(moved.minY,landing(index,next,size),"行进与独立落点不符");
                maxRise=max(maxRise,abs(moved.minY-box.minY));moves++;box=moved;p=next;
            }
        }
        for(int s=2;s<L-1;s+=2)for(int sign:new int[]{-1,1}){
            Vec3 a=ARC.point(s,sign*3.6,.7),b=ARC.point(s,sign*5.4,.7);
            AABB wheel=AABB.ofSize(a,.35,.4,.35);
            var result=horizontal(wheel,nearby(index,wheel.expandTowards(b.subtract(a))),b.x-a.x,b.z-a.z);
            check(result.getCenter().distanceTo(b)>.05,"横穿护栏 "+s+" "+sign);stops++;
        }
        System.out.printf(Locale.ROOT,"bidirectional moves=%d stepAttempts=%d maxHeightDelta=%.6f lateralStops=%d%n",moves,climbs,maxRise,stops);
    }
    static void verify(RoadBake.Index index,String label){
        double maxError=0,maxStep=0,ivExtra=0,worstS=0,worstU=0;int tests=0,extra=0,ivHits=0,large=0;
        for(double u:new double[]{-3.4,-1.75,0,1.75,3.4}){
            double prev=Double.NaN;
            for(int i=8;i<=L*8-8;i++){
                Vec3 p=ARC.point(i/8.0,u,0);
                double point=landing(index,p,.002);
                maxError=max(maxError,abs(point-p.y));
                if(Double.isFinite(prev))maxStep=max(maxStep,abs(point-prev));
                prev=point;
                double wheelHeight=landing(index,p,.25);
                landing(index,p,.6);landing(index,p,1.4);
                tests+=4;
                // IV 24.0.0 updateBoundingBoxCollisions 向下、未限幅分支：整格命中后枚举全部子盒。
                // 与同一轮印只使用真正相交子盒的结果比较，数值不等同于最终车身位移。
                AABB wheel=new AABB(p.x-.125,p.y-.04,p.z-.125,p.x+.125,p.y+.22,p.z+.125);
                double all=0,touch=0;
                for(int x=floorInt(wheel.minX);x<=floorInt(wheel.maxX);x++)
                    for(int z=floorInt(wheel.minZ);z<=floorInt(wheel.maxZ);z++)
                        for(int y=floorInt(wheel.minY);y<=floorInt(wheel.maxY);y++){
                            VoxelShape shape=index.get(x,y,z);
                            AABB local=wheel.move(-x,-y,-z);
                            if(!Shapes.joinIsNotEmpty(Shapes.create(local),shape,BooleanOp.AND))continue;
                            for(AABB box:shape.toAabbs()){
                                all=max(all,box.maxY-local.minY);
                                if(box.intersects(local))touch=max(touch,box.maxY-local.minY);
                            }
                        }
                check(touch>0,"轮印没有接触路面");ivHits++;
                near(wheel.minY+touch,wheelHeight,"相交子盒与原版轮印落点");
                if(all>touch+1e-8)extra++;
                if(all-touch>.15)large++;
                if(all-touch>ivExtra){ivExtra=all-touch;worstS=i/8.;worstU=u;}
            }
        }
        check(maxError<.04 && maxStep<.06,"台阶或高度误差超限");
        int maxBoxes=0,boxes=0;long bytes=0;
        for(var page:index.sections.entrySet()){
            long k=page.getKey();short[] a=page.getValue();bytes+=a.length*2L;
            for(int i=0;i<a.length;i++)if(a[i]!=0){
                VoxelShape shape=index.get((SectionPos.x(k)<<4)+(i&15),(SectionPos.y(k)<<4)+(i>>8),(SectionPos.z(k)<<4)+((i>>4)&15));
                check(!shape.isEmpty() && shape==index.palette.get(Short.toUnsignedInt(a[i])),"区段回读不一致");
                var parts=shape.toAabbs();maxBoxes=max(maxBoxes,parts.size());boxes+=parts.size();
                for(AABB b:parts)check(b.minX>=0 && b.maxX<=1 && b.minY>=0 && b.maxY<=1 && b.minZ>=0 && b.maxZ<=1,"越格碰撞");
            }
        }
        System.out.printf(Locale.ROOT,"%s cells=%d sections=%d pageBytes=%d uniqueShapes=%d aabbs=%d maxPerCell=%d sweeps=%d maxPointError=%.6f maxStep=%.6f IVextra=%d/%d IVmaxExtra=%.6f at s=%.3f u=%.2f above0.15=%d%n",
                label,index.cells,index.sections.size(),bytes,index.palette.size()-1,boxes,maxBoxes,tests,maxError,maxStep,extra,ivHits,ivExtra,worstS,worstU,large);
    }
    public static void main(String[] args) throws Exception { run(args); }
    static RoadBake.Index run(String[] args) throws Exception {
        controls();
        RoadBake.Index mixed=null;
        Path folder=Path.of(args[1]);
        var longPaint=RoadSamples.decor(folder,"fishbone_line_a");
        var shortPaint=RoadSamples.decor(folder,"fishbone_line_b");
        int waveCount=(int)round(L/3.375);
        var wave=RoadSamples.decor(folder,"guardrail_double_wave").lengthScale(L/waveCount/3.375);
        List<Placement> solids=new ArrayList<>(), paint=new ArrayList<>();
        try(var zip=new ZipFile(args[0])){
            var data=new RoadSamples(zip);
            var rail=data.yuushya("road_fence","facing=east,pos=middle");
            var end=data.yuushya("road_fence","facing=east,pos=left");
            var start=data.yuushya("road_fence","facing=east,pos=right");
            var side=data.yuushya("sideway_road_fence","facing=east,pos=middle");
            var iron=data.yuushya("black_iron_fence","facing=east,pos=middle");
            thinRail(iron);
            var thin=data.yuushya("half_slab_yellow_wool","type=both,other=bottom");
            var arrow=data.yuushya("road_marking_arrow_forward","facing=north");
            var ramp=data.yuushya("ramp_marking_white_1","facing=north,form=0");
            var slab=data.yuushya("slab_yellow_wool","type=bottom");
            var cone=data.yuushya("cone","facing=east");
            var drain=data.yuushya("drainage_channel","facing=north");
            checkSample(rail,1,false,true);checkSample(end,1,true,true);checkSample(side,1,false,false);
            near(end.boxes().get(0).getZsize(),1,"端杆外伸裁剪");
            checkSample(thin,2,true,true);checkSample(slab,1,true,false);
            checkSample(arrow,0,false,false);checkSample(ramp,0,false,false);checkSample(drain,1,true,true);
            check(cone.boxes().size()==1 && cone.boxes().get(0).minY==0,"路锥底部裁剪");
            var gap=new RoadBake(8);gap.add(ARC,thin.at(48,0,0));gap.add(ARC,side.at(42,0,0));
            var g=gap.finish();check(!hit(g,ARC.point(48,0,.625)),"组合薄板中间被填死");
            check(hit(g,ARC.point(42,.375,.7)),"偏置栏杆丢失");
            for(int s=0;s<L;s++)solids.add(new Placement(s%4==0?start:s%4==3?end:rail,s+.5,4.94,0));
            for(int s=0;s<waveCount;s++)solids.add(new Placement(wave,(s+.5)*L/waveCount,-4.94,0));
            for(int s=4;s<92;s+=4)paint.add(new Placement(s%8==0?longPaint:shortPaint,s,0,0));
            for(int[] config:new int[][]{{4,4},{8,8},{4,8}}){
                int deckN=config[0],n=config[1];
                if(n==deckN)verify(build(n,deckN,List.of()),"deck="+deckN+" only");
                var before=build(n,deckN,solids);
                var full=new ArrayList<>(solids);full.addAll(paint);
                var after=build(n,deckN,full);same(before,after);
                verify(after,"deck="+deckN+" fence="+n+" fishboneXOR=0");
                int miss=0;
                for(int i=1;i<L*8;i++){
                    Vec3 p=ARC.point(i/8.,4.94,.75);
                    if(!hit(after,p))miss++;
                    check(hit(after,ARC.point(i/8.,-4.94,.75)),"波形护栏中线漏碰");
                }
                System.out.println("fence center misses at 1/"+n+" = "+miss+"/"+((int)L*8-1));
                if(n==8)check(miss==0,"细网格护栏中线仍有漏碰");
                if(n!=deckN){drive(after);mixed=after;}
            }
            mesh(solids,paint,List.of(rail,start,end,side,iron,thin,arrow,ramp,slab,cone,drain));
        }
        System.out.println("ROAD PASS");
        return Objects.requireNonNull(mixed);
    }
}
