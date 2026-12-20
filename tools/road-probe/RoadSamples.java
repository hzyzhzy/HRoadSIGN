import com.google.gson.*;
import com.hzy.lupai.render.ObjModel;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.zip.ZipFile;
import static java.lang.Math.*;

/** 本机样本适配，仅读几何。正式客户端应使用加载后的 BakedQuad，服务端用实际 getCollisionShape。 */
final class RoadSamples {
    static final double LIFT=1.0/256;
    record Model(String id,List<Vec3[]> faces,List<AABB> boxes) {
        Model lengthScale(double factor){
            return new Model(id,faces.stream().map(q->Arrays.stream(q)
                    .map(p->p.multiply(1,1,factor)).toArray(Vec3[]::new)).toList(),
                    boxes.stream().map(b->new AABB(b.minX,b.minY,b.minZ*factor,b.maxX,b.maxY,b.maxZ*factor)).toList());
        }
        RoadBake.Part at(double s,double u,double v) {
            return new RoadBake.Part(id,boxes.stream().map(b->b.move(u,v,s)).toList());
        }
    }
    private static final class ObjSink implements VertexConsumer {
        final List<Vec3[]> faces=new ArrayList<>();
        Vec3[] face=new Vec3[4];
        int i;
        final boolean paint;
        ObjSink(boolean paint){this.paint=paint;}
        public VertexConsumer vertex(double x,double y,double z){
            // 鱼骨线沿用原渲染器的 180° 翻转，再把局部 -Z 变为正里程。
            face[i]=paint?new Vec3(-x,y,z):new Vec3(x,y,-z); return this;
        }
        public void endVertex(){
            if(++i<4)return;
            if(!paint)faces.add(face);
            else if(Arrays.stream(face).allMatch(p->p.y>0)) {
                for(int j=0;j<4;j++) face[j]=new Vec3(face[j].x,LIFT,face[j].z);
                faces.add(face);
            }
            i=0;face=new Vec3[4];
        }
        public VertexConsumer color(int r,int g,int b,int a){return this;}
        public VertexConsumer uv(float u,float v){return this;}
        public VertexConsumer overlayCoords(int u,int v){return this;}
        public VertexConsumer uv2(int u,int v){return this;}
        public VertexConsumer normal(float x,float y,float z){return this;}
        public void defaultColor(int r,int g,int b,int a){}
        public void unsetDefaultColor(){}
    }
    static Model decor(Path folder,String name) throws IOException {
        boolean paint=name.equals("fishbone_line_a") || name.equals("fishbone_line_b");
        if(!paint && !name.equals("guardrail_double_wave"))throw new IllegalArgumentException(name);
        ObjSink sink=new ObjSink(paint);
        try(InputStream in=Files.newInputStream(folder.resolve(name+".obj"))){
            ObjModel obj=ObjModel.load(in);
            System.out.println(name+" bounds="+Arrays.toString(obj.bounds()));
            obj.feedLocal(sink,0,false,1,1,1,1);
        }
        if(sink.i!=0 || sink.faces.isEmpty() || (paint && sink.faces.size()!=2))throw new AssertionError(name);
        // 碰撞宽高与 DecorBlock.DIMS 一致。纵向按实测模型拼接面截断，避免两片重叠。
        return new Model("lupai:"+name,sink.faces,paint?List.of():List.of(new AABB(-.24,0,-1.6875,.24,1,1.6875)));
    }
    private static JsonObject read(ZipFile zip,String path) throws IOException {
        var entry=zip.getEntry(path+".json");
        if(entry==null) throw new IOException("找不到样本 "+path);
        try(Reader reader=new InputStreamReader(zip.getInputStream(entry), StandardCharsets.UTF_8)){
            return JsonParser.parseReader(reader).getAsJsonObject();
        }
    }
    private static Vec3 vector(JsonObject obj,String key){
        JsonArray a=obj.getAsJsonArray(key);
        return new Vec3(a.get(0).getAsDouble()/16,a.get(1).getAsDouble()/16,a.get(2).getAsDouble()/16);
    }
    private static Vec3 local(Vec3 p){return new Vec3(p.x-.5,p.y,.5-p.z);}
    private static Vec3 rotate(Vec3 p,Vec3 center,String axis,double angle){
        Vec3 q=p.subtract(center);double c=cos(angle),s=sin(angle);
        return center.add(switch(axis){
            case "x"->new Vec3(q.x,c*q.y-s*q.z,s*q.y+c*q.z);
            case "y"->new Vec3(c*q.x+s*q.z,q.y,-s*q.x+c*q.z);
            case "z"->new Vec3(c*q.x-s*q.y,s*q.x+c*q.y,q.z);
            default->throw new IllegalArgumentException(axis);
        });
    }
    private static final Map<String,int[]> SIDES=Map.of("west",new int[]{0,4,6,2},"east",new int[]{1,3,7,5},
            "down",new int[]{0,1,5,4},"up",new int[]{2,6,7,3},"north",new int[]{0,2,3,1},"south",new int[]{4,5,7,6});
    private final ZipFile zip;
    private final Map<String,JsonObject> registry=new HashMap<>();
    RoadSamples(ZipFile zip) throws IOException {
        this.zip=zip;
        for(String file:List.of("_class","template","block_extra_shape","block_traffic","block_infrastructure")){
            for(JsonElement e:read(zip,"data/yuushya/register/"+file).getAsJsonArray("block")){
                JsonObject row=e.getAsJsonObject();
                if(row.has("name"))registry.put(row.get("name").getAsString(),row);
            }
        }
    }
    private boolean enabled(String id) throws IOException {
        String base=switch(id){
            case "half_slab_yellow_wool" -> "half_slab";
            case "slab_yellow_wool" -> "slab";
            default -> id;
        };
        JsonObject row=registry.get(base);
        for(int i=0;i<2 && row!=null;i++){
            JsonObject props=row.getAsJsonObject("properties");
            if(props!=null && props.has("has_collision"))return props.get("has_collision").getAsBoolean();
            row=registry.get(row.get("class_type").getAsString());
        }
        throw new IOException("缺少碰撞开关："+id);
    }
    Model yuushya(String id,String state) throws IOException {
        var variants=read(zip,"assets/yuushya/blockstates/"+id).getAsJsonObject("variants");
        JsonObject model=variants.getAsJsonObject(state);
        if(model==null || model.has("x"))throw new IOException("实验不支持的变体 "+id+" "+state);
        double yaw=model.has("y")?-toRadians(model.get("y").getAsDouble()):0;
        String ref=model.get("model").getAsString();
        Set<String> seen=new HashSet<>();
        do {
            if(!ref.startsWith("yuushya:") || !seen.add(ref))throw new IOException("未解析的父模型 "+ref);
            model=read(zip,"assets/yuushya/models/"+ref.substring(8));
            if(model.has("elements"))break;
            ref=model.get("parent").getAsString();
        }while(true);
        List<Vec3[]> faces=new ArrayList<>();
        for(JsonElement el:model.getAsJsonArray("elements")){
            JsonObject cube=el.getAsJsonObject(), rot=cube.getAsJsonObject("rotation");
            Vec3 lo=vector(cube,"from"),hi=vector(cube,"to");
            Vec3[] corners=new Vec3[8];
            for(int i=0;i<8;i++){
                Vec3 p=new Vec3((i&1)==0?lo.x:hi.x,(i&2)==0?lo.y:hi.y,(i&4)==0?lo.z:hi.z);
                if(rot!=null){
                    if(rot.has("rescale")&&rot.get("rescale").getAsBoolean())throw new IOException("不支持旋转缩放");
                    p=rotate(p,vector(rot,"origin"),rot.get("axis").getAsString(),toRadians(rot.get("angle").getAsDouble()));
                }
                corners[i]=local(rotate(p,new Vec3(.5,.5,.5),"y",yaw));
            }
            for(String side:cube.getAsJsonObject("faces").keySet()){
                Vec3[] f=Arrays.stream(SIDES.get(side)).mapToObj(i->corners[i]).toArray(Vec3[]::new);
                if(f[1].subtract(f[0]).cross(f[3].subtract(f[0])).lengthSqr()>1e-14) faces.add(f);
            }
        }
        List<AABB> boxes=new ArrayList<>();boolean found=false, enabled=enabled(id);
        for(JsonElement row:read(zip,"data/yuushya/collision/"+id).getAsJsonArray("blockstates")){
            if(!state.equals(row.getAsJsonObject().get("variant").getAsString()))continue;
            found=true;
            if(!enabled)break;
            // 数据表已经按 facing 展开，不能再次旋转。零厚样本不能扩大为碰撞。
            for(JsonElement item:row.getAsJsonObject().getAsJsonArray("collision")){
                JsonObject b=item.getAsJsonObject();AABB box=new AABB(local(vector(b,"from")),local(vector(b,"to")));
                // 默认 restrictShape：只裁承重盒，不裁模型。不能用 AABB.intersect 把两个不相交的盒子反向构造出来。
                AABB limit=new AABB(-.5,0,-.5,.5,1.5,.5);
                if(box.getXsize()>0 && box.getYsize()>0 && box.getZsize()>0 && box.intersects(limit))boxes.add(box.intersect(limit));
            }
        }
        if(!found||faces.isEmpty())throw new IOException("缺样本数据："+id+" "+state);
        System.out.printf("yuushya:%s[%s] faces=%d boxes=%d%n",id,state,faces.size(),boxes.size());
        return new Model("yuushya:"+id+"["+state+"]",faces,boxes);
    }
}
