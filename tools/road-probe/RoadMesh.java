import net.minecraft.core.SectionPos;
import net.minecraft.world.phys.Vec3;
import java.util.*;
import static java.lang.Math.*;

/** 几何验证网格。每个面片只有一个区段所有者；跨界时包围盒可外伸，正式剔除不能按区段硬截断。 */
final class RoadMesh {
    record Batch(long section,String material){}
    record Triangle(Vec3 a,Vec3 b,Vec3 c){
        double height(Vec3 p){
            double ux=b.x-a.x,uz=b.z-a.z,vx=c.x-a.x,vz=c.z-a.z;
            double det=ux*vz-uz*vx;
            double u=((p.x-a.x)*vz-(p.z-a.z)*vx)/det;
            double v=(ux*(p.z-a.z)-uz*(p.x-a.x))/det;
            if(u< -1e-9 || v< -1e-9 || u+v>1+1e-9)return Double.NaN;
            return a.y+u*(b.y-a.y)+v*(c.y-a.y);
        }
    }
    final Map<Batch,List<Triangle>> groups=new LinkedHashMap<>();
    private final List<Triangle> pavement=new ArrayList<>();
    private final RoadBake.Arc arc;
    int paintSamples;
    double minClearance=Double.POSITIVE_INFINITY,maxClearance=Double.NEGATIVE_INFINITY;
    RoadMesh(RoadBake.Arc arc){this.arc=arc;}
    private Vec3 bend(Vec3 p){return arc.point(p.z,p.x,p.y);}
    private static Vec3 mix(Vec3[] q,double t,double r){
        return q[0].lerp(q[1],t).lerp(q[3].lerp(q[2],t),r);
    }
    private void triangle(String key,Vec3 a,Vec3 b,Vec3 c){
        if(b.subtract(a).cross(c.subtract(a)).lengthSqr()<1e-18)return;
        Vec3 m=a.add(b).add(c).scale(1./3);
        long section=SectionPos.asLong(((int)floor(m.x))>>4,((int)floor(m.y))>>4,((int)floor(m.z))>>4);
        var tri=new Triangle(a,b,c);
        groups.computeIfAbsent(new Batch(section,key),k->new ArrayList<>()).add(tri);
        if(key.equals("deck"))pavement.add(tri);
        if(key.startsWith("lupai:fishbone_line_")){
            for(Vec3 p:List.of(a,b,c,m,a.lerp(b,.5),b.lerp(c,.5),c.lerp(a,.5))){
                double y=Double.NaN;
                for(Triangle top:pavement){
                    y=top.height(p);
                    if(Double.isFinite(y))break;
                }
                if(!Double.isFinite(y))throw new AssertionError("标线悬出路面");
                double gap=p.y-y;
                minClearance=min(minClearance,gap);maxClearance=max(maxClearance,gap);paintSamples++;
            }
        }
    }
    // 四边形两组对边都检查里程跨度，长边不能只把两个端点移过去，否则栏杆在弯内切弦。
    private void quad(String key,Vec3... q){
        int n=max(1,(int)ceil(max(abs(q[0].z-q[1].z),abs(q[3].z-q[2].z))*4));
        int m=max(1,(int)ceil(max(abs(q[0].z-q[3].z),abs(q[1].z-q[2].z))*4));
        for(int i=0;i<n;i++)for(int j=0;j<m;j++){
            Vec3 a=bend(mix(q,(double)i/n,(double)j/m));
            Vec3 b=bend(mix(q,(i+1.)/n,(double)j/m));
            Vec3 c=bend(mix(q,(i+1.)/n,(j+1.)/m));
            Vec3 d=bend(mix(q,(double)i/n,(j+1.)/m));
            triangle(key,a,b,c);triangle(key,a,c,d);
        }
    }
    void deck(double half){
        for(double s=0;s<arc.length();s++){
            double t=min(arc.length(),s+1);
            for(double u=-half;u<half;u+=.5){
                double w=min(half,u+.5);
                quad("deck",new Vec3(u,0,s),new Vec3(w,0,s),new Vec3(w,0,t),new Vec3(u,0,t));
                quad("base",new Vec3(u,-.375,s),new Vec3(w,-.375,s),new Vec3(w,-.375,t),new Vec3(u,-.375,t));
            }
            for(double u:new double[]{-half,half})quad("base",new Vec3(u,-.375,s),new Vec3(u,0,s),new Vec3(u,0,t),new Vec3(u,-.375,t));
        }
        for(double s:new double[]{0,arc.length()})quad("base",new Vec3(-half,-.375,s),new Vec3(-half,0,s),new Vec3(half,0,s),new Vec3(half,-.375,s));
    }
    void place(RoadProbe.Placement p){
        for(Vec3[] face:p.model().faces()){
            Vec3[] q=new Vec3[4];
            for(int i=0;i<4;i++)q[i]=face[i].add(p.offset(),p.lift(),p.station());
            quad(p.model().id(),q);
        }
    }
    int triangles(){return groups.values().stream().mapToInt(List::size).sum();}
    int regions(){return (int)groups.keySet().stream().map(Batch::section).distinct().count();}
}
