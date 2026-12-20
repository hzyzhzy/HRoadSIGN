import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.*;

import java.util.*;
import static java.lang.Math.*;

/** 独立验证内核。局部坐标 x=横向 u（右正），y=断面高 v，z=平面里程 s。 */
final class RoadBake {
    // 仅验证直线和短圆弧；断面保持铅垂平面，纵坡来自标高变化。角度均用弧度。
    record Arc(double x0, double y0, double z0, double yaw, double turn, double length,
               double grade, double bank) {
        Arc {
            if (!(length > 0) || abs(turn) >= PI || abs(bank) >= PI/3) throw new IllegalArgumentException();
        }
        double roll(double s) {
            double t = min(1, max(0, min(s, length - s) / (length / 4)));
            return bank * t*t*(3-2*t);
        }
        double elevation(double s) { return y0 + grade * s; }
        Vec3 point(double s, double u, double v) {
            double k = turn/length, a = yaw + k*s, b = roll(s);
            double d = u*cos(b) - v*sin(b);
            // 中点方向 × 弦长；小转角时避免两个接近的余弦作差。
            double chord = k == 0 ? s : 2*sin(k*s/2)/k;
            return new Vec3(x0 + chord*cos((yaw+a)/2) - d*sin(a),
                    elevation(s) + u*sin(b) + v*cos(b), z0 + chord*sin((yaw+a)/2) + d*cos(a));
        }
        double along(double x, double z) {
            double l = (x-x0)*cos(yaw) + (z-z0)*sin(yaw);
            double r = (z-z0)*cos(yaw) - (x-x0)*sin(yaw);
            double k = turn/length;
            return k == 0 ? l : atan2(k*l, 1-k*r)/k;
        }
        double lateral(double s, double x, double z) {
            Vec3 c = point(s,0,0);
            double a = yaw + turn*s/length;
            return (z-c.z)*cos(a) - (x-c.x)*sin(a);
        }
    }

    record Part(String id, List<AABB> boxes) {
        Part {
            // 鱼骨线永远不进入碰撞索引，即使错误的模板提供了实心框。
            boxes = switch (id) {
                case "lupai:fishbone_line_a", "lupai:fishbone_line_b" -> List.of();
                default -> List.copyOf(boxes);
            };
        }
    }

    // 每条子列一个 64 位占用掩码。不把两层间的空气填实，也不生成越过所在格的碰撞盒。
    private record Mask(long[] columns) {
        @Override public int hashCode() { return Arrays.hashCode(columns); }
        @Override public boolean equals(Object o) { return o instanceof Mask m && Arrays.equals(columns,m.columns); }
    }
    private static final class GridShape extends ArrayVoxelShape {
        GridShape(BitSetDiscreteVoxelShape bits, double[] horizontal, double[] vertical) {
            super(bits, horizontal, vertical, horizontal);
        }
    }
    static final class Index {
        final Map<Long, short[]> sections = new HashMap<>();
        final List<VoxelShape> palette = new ArrayList<>(List.of(Shapes.empty()));
        int cells;
        VoxelShape get(int x, int y, int z) {
            short[] page = sections.get(SectionPos.asLong(x>>4,y>>4,z>>4));
            return page == null ? Shapes.empty() : palette.get(Short.toUnsignedInt(page[key(x,y,z)]));
        }
        private static int key(int x,int y,int z) { return (y&15)<<8 | (z&15)<<4 | (x&15); }
        private void put(BlockPos pos, int id) {
            if (id > 65535) throw new IllegalStateException("实验调色板已满");
            short[] page = sections.computeIfAbsent(SectionPos.asLong(pos), k -> new short[4096]);
            page[key(pos.getX(),pos.getY(),pos.getZ())] = (short)id;
            cells++;
        }
    }
    private final int n, deckN;
    private final double[] h, deckH, v = divisions(64);
    private final Map<BlockPos,Mask> pending = new HashMap<>();
    RoadBake(int n) { this(n,n); }
    RoadBake(int n,int deckN) {
        if ((n!=4 && n!=8 && n!=16) || (deckN!=4 && deckN!=n)) throw new IllegalArgumentException();
        this.n=n; this.deckN=deckN; h=divisions(n); deckH=divisions(deckN);
    }
    private static double[] divisions(int n) {
        double[] points=new double[n+1];
        for (int i=0;i<=n;i++) points[i]=(double)i/n;
        return points;
    }
    void add(Arc arc, Part part) {
        for (AABB box : part.boxes) project(arc,box,part.id.equals("deck")?deckN:n);
    }
    // 断面包围盒只用于筛选候选列。真正相交在道路坐标系里逐个原形状子盒判断。
    private void project(Arc a, AABB box,int samples) {
        if (box.getXsize()<=0 || box.getYsize()<=0 || box.getZsize()<=0) return;
        double extent = max(abs(box.minX),abs(box.maxX)) + max(abs(box.minY),abs(box.maxY));
        if (abs(a.turn)*extent >= a.length) throw new IllegalArgumentException("弯道内侧反折");
        int pieces = max(1,(int)ceil(box.getZsize()));
        double left=Double.POSITIVE_INFINITY, back=left, right=-left, front=-left;
        for (int i=0;i<=pieces;i++) {
            double s = box.minZ+box.getZsize()*i/pieces;
            Vec3 c=a.point(s,0,0);
            left=min(left,c.x); right=max(right,c.x); back=min(back,c.z); front=max(front,c.z);
        }
        // 至多半格到最近采样点，另加横向最大外伸。
        double pad=extent+0.501;
        int scale=n/samples;
        for(int ix=(int)floor((left-pad)*samples);ix<ceil((right+pad)*samples);ix++) {
            for(int iz=(int)floor((back-pad)*samples);iz<ceil((front+pad)*samples);iz++) {
                double x=(ix+0.5)/samples,z=(iz+0.5)/samples,s=a.along(x,z);
                if(s<box.minZ || s>=box.maxZ) continue;
                double d=a.lateral(s,x,z), sin=sin(a.roll(s)), cos=cos(a.roll(s));
                double lo=box.minY, hi=box.maxY;
                // d = u*cos - v*sin。沿世界竖线裁出这一个盒子真正覆盖的 v 区间。
                if(abs(sin)<1e-10) {
                    if(d<box.minX || d>=box.maxX) continue;
                } else {
                    double v1=(box.minX*cos-d)/sin,v2=(box.maxX*cos-d)/sin;
                    lo=max(lo,min(v1,v2)); hi=min(hi,max(v1,v2));
                }
                if(hi<=lo) continue;
                double base=a.elevation(s)+d*sin/cos;
                int low=(int)round((base+lo/cos)*64), high=(int)round((base+hi/cos)*64);
                for(int by=floorDiv(low,64);by<=floorDiv(high-1,64);by++) {
                    int y1=max(0,low-64*by),y2=min(64,high-64*by);
                    if(y1>=y2) continue;
                    BlockPos pos=new BlockPos(floorDiv(ix,samples),by,floorDiv(iz,samples));
                    Mask m=pending.computeIfAbsent(pos,k->new Mask(new long[n*n]));
                    int start=scale*(floorMod(ix,samples)+n*floorMod(iz,samples));
                    long mask=(-1L<<y1) & (-1L>>>(64-y2));
                    for(int z1=0;z1<scale;z1++) for(int x1=0;x1<scale;x1++)m.columns[start+x1+n*z1]|=mask;
                }
            }
        }
    }
    private VoxelShape shape(Mask mask) {
        long[] cols=mask.columns;
        long bits=cols[0];
        if(bits!=0 && Arrays.stream(cols).allMatch(l->l==bits)) {
            int lo=Long.numberOfTrailingZeros(bits), hi=64-Long.numberOfLeadingZeros(bits);
            if(hi-lo==Long.bitCount(bits)) return Shapes.box(0,lo/64.0,0,1,hi/64.0,1);
        }
        int stride=n/deckN;
        if(stride>1) for(int i=0;i<cols.length;i++){
            if(cols[i]!=cols[i/n/stride*stride*n+i%n/stride*stride]){stride=1;break;}
        }
        int size=n/stride;
        BitSetDiscreteVoxelShape grid=new BitSetDiscreteVoxelShape(size,64,size);
        for(int z=0;z<size;z++)for(int x=0;x<size;x++) {
            for(long b=cols[(z*n+x)*stride];b!=0;b&=b-1)grid.fill(x,Long.numberOfTrailingZeros(b),z);
        }
        return new GridShape(grid,stride==1?h:deckH,v);
    }
    Index finish() {
        Index out=new Index();
        Map<Mask,Integer> ids=new HashMap<>();
        pending.forEach((pos,mask)->out.put(pos,ids.computeIfAbsent(mask,m->{
            out.palette.add(shape(m)); return out.palette.size()-1;
        })));
        return out;
    }
}
