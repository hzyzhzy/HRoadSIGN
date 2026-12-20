import net.minecraft.world.phys.Vec3;
import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.Arrays;
import static java.lang.Math.*;

/** 不涉及 GPU 或游戏渲染器。把测试三角面直接做深度测试，供检查模型位置、贴合与拼接。 */
final class RoadPreview {
    private static final int AA=2;
    private record Screen(double x,double y,double depth){}
    private static BufferedImage view(RoadMesh mesh,boolean plan,int height){
        int w=1504*AA,h=height*AA;
        BufferedImage image=new BufferedImage(w,h,BufferedImage.TYPE_INT_RGB);
        Graphics2D bg=image.createGraphics();
        bg.setPaint(new GradientPaint(0,0,new Color(plan?0xe6eef0:0xb9d4df),0,h,new Color(plan?0xdce7e9:0xf5f7f2)));
        bg.fillRect(0,0,w,h);bg.dispose();
        double[] zbuf=new double[w*h];Arrays.fill(zbuf,Double.POSITIVE_INFINITY);
        var arc=RoadProbe.ARC;
        Vec3 target=plan?arc.point(48,2.9,0):arc.point(36,0,.4);
        Vec3 eye=plan?target.add(-sin(arc.turn()/2)*50,100,cos(arc.turn()/2)*50):arc.point(9,0,3.6);
        Vec3 forward=target.subtract(eye).normalize(),right=forward.cross(new Vec3(0,1,0)).normalize(),up=right.cross(forward);
        for(var batch:mesh.groups.entrySet()){
            String key=batch.getKey().material();
            int base=switch(key){
                case "deck" -> 0x485561;
                case "base" -> 0x263441;
                case "lupai:fishbone_line_a","lupai:fishbone_line_b" -> 0xfffdef;
                case "lupai:guardrail_double_wave" -> 0xf9ac4c;
                default -> 0x17a89c;
            };
            for(var tri:batch.getValue()){
                Vec3 a=tri.a(),b=tri.b(),c=tri.c();
                Vec3 normal=b.subtract(a).cross(c.subtract(a)).normalize();
                double light=.57+.43*abs(normal.dot(new Vec3(-.24,.91,.34)));
                if(key.startsWith("lupai:fishbone"))light=1;
                int rgb=((int)((base>>16)*light)<<16)|((int)(((base>>8)&255)*light)<<8)|(int)((base&255)*light);
                Screen[] pts=new Screen[3];int i=0;
                for(Vec3 p:new Vec3[]{a,b,c}){
                    Vec3 d=p.subtract(eye);double z=d.dot(forward);if(z<.1)break;
                    double scale=plan?w/101.0:w*.68/z;
                    pts[i++]=new Screen(w*.5+d.dot(right)*scale,h*(plan?.5:.36)-d.dot(up)*scale,plan?z:-1/z);
                }
                if(i==3)raster(image,zbuf,pts[0],pts[1],pts[2],rgb);
            }
        }
        return image;
    }
    private static void raster(BufferedImage im,double[] depth,Screen p,Screen q,Screen r,int rgb){
        int x0=max(0,(int)floor(min(p.x,min(q.x,r.x)))),x1=min(im.getWidth()-1,(int)ceil(max(p.x,max(q.x,r.x))));
        int y0=max(0,(int)floor(min(p.y,min(q.y,r.y)))),y1=min(im.getHeight()-1,(int)ceil(max(p.y,max(q.y,r.y))));
        double u=q.x-p.x,v=q.y-p.y,m=r.x-p.x,n=r.y-p.y,area=u*n-v*m;
        if(abs(area)<1e-10)return;
        for(int y=y0;y<=y1;y++)for(int x=x0;x<=x1;x++){
            double dx=x+.5-p.x,dy=y+.5-p.y,b=(dx*n-dy*m)/area,c=(dy*u-dx*v)/area;
            if(b<0||c<0||b+c>1)continue;
            int index=x+y*im.getWidth();double z=p.depth+b*(q.depth-p.depth)+c*(r.depth-p.depth);
            if(z<depth[index]){depth[index]=z;im.setRGB(x,y,rgb);}
        }
    }
    private static void text(Graphics2D g,String label,int x,int y,int size,int color,boolean bold){
        g.setColor(new Color(color));g.setFont(new Font("Microsoft YaHei",bold?Font.BOLD:Font.PLAIN,size));
        g.drawString(label,x,y);
    }
    static void save(RoadMesh mesh) throws Exception {
        ImageIO.setUseCache(false);
        BufferedImage image=new BufferedImage(1600,1000,BufferedImage.TYPE_INT_RGB);
        Graphics2D g=image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setColor(new Color(0xf8faf9));g.fillRect(0,0,1600,1000);
        text(g,"弯坡路段  /  零实体几何验证",48,61,34,0x203346,true);
        text(g,"长 96 格     宽 11 格     右弯 30°     纵坡 5%     外侧超高 0° → 4° → 0°",860,58,20,0x365465,false);
        g.drawImage(view(mesh,false,510),48,93,1504,510,null);
        g.drawImage(view(mesh,true,268),48,620,1504,268,null);
        text(g,"双波护栏",48,941,23,0xab5b0d,true);text(g,"悠夏道路栏杆",230,941,23,0x08766e,true);
        text(g,"长短鱼骨线  ·  仅贴面，无碰撞",460,941,23,0x304b60,true);
        text(g,"离线几何着色，非游戏截图  /  未加载材质和光影",1074,941,20,0x566e78,false);
        g.dispose();ImageIO.write(image,"png",new File("road-preview.png"));
    }
}
