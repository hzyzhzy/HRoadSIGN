package com.hzy.lupai.road;

import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;

/**
  * OBJ 道路构件的精确贴合器：把模板局部坐标（+X 行进右侧、+Y 向上、+Z 沿线）变换到
  * 曲线上的世界坐标与局部坐标系。顶点使用横断面 right/up 轴，因此超高时模型随路面一起倾斜，
  * 而不是恒用世界竖直方向。
 */
public final class RoadObjDeformer {
    private RoadObjDeformer() {
    }

    public record Placement(Vec3 position, Vec3 forward, Vec3 right, Vec3 up,
                            float yawDeg, float pitchDeg, float rollDeg) {
    }

    /** 路段沿线参数 t∈[0,1]，right/up 为相对路中线的水平横向与法向偏移。 */
    public static Placement at(RoadCurve curve, double t, double right, double up) {
        RoadCurve.Frame f = curve.frame(t, right, up);
        Vec3 p = f.position();
        // 跨过端点的护栏按切线延伸，夹到端点会把整段模型压成薄片。
        if (t < 0 || t > 1) p = p.add(f.forward().scale((t - Math.max(0, Math.min(1, t))) * curve.length()));
        return new Placement(p, f.forward(), f.right(), f.up(), f.yawDeg(), f.pitchDeg(), f.rollDeg());
    }

    /** 一个模板格内 OBJ 局部顶点 (vx,vy,vz) 的精确世界坐标（含平铺）。 */
    public static Vec3 vertex(RoadCurve curve, RoadData.Cell cell, RoadData.Template template,
                              double vx, double vy, double vz, int tile, int tiles) {
        return vertexPlacement(curve, cell, template, vx, vy, vz, tile, tiles).position();
    }

    /** 模板格中心（用于实体/渲染剔除与放置定位）。 */
    public static Placement cellCenter(RoadCurve curve, RoadData.Cell cell, RoadData.Template template, int tile, int tiles) {
        return vertexPlacement(curve, cell, template, .5, .5, .5, tile, tiles);
    }

    public static Placement vertexPlacement(RoadCurve curve, RoadData.Cell cell, RoadData.Template template,
                                            double vx, double vy, double vz, int tile, int tiles) {
        double right = (cell.x() + vx) - template.width() * 0.5 + curve.deckOffset(template.width());
        double t = (tile + (cell.z() + vz) / template.length()) / tiles;
        var frame=at(curve,t,right,cell.y()+vy);
        if (!curve.extendA && !curve.extendB) return frame;
        double station=tile*template.length()+cell.z()+vz;
        double end=tiles*template.length()-station;
        boolean start=curve.extendA && station<.5;
        if(!start && !(curve.extendB && end<.5))return frame;
        var axis=curve.frame(start?0:1,0,0).forward();
        double scale=Math.max(Math.abs(axis.x),Math.abs(axis.z));
        if(scale<1e-6)return frame;
        double shift=(start?-1:1)*Math.min(.5,.5-(start?station:end))/scale;
        double weight=Math.abs(shift)*scale*2;
        var up=frame.up().lerp(new Vec3(0,1,0),weight);
        var pos=frame.position().add(axis.x*shift,0,axis.z*shift).add(up.subtract(frame.up()).scale(cell.y()+vy));
        return new Placement(pos,frame.forward(),frame.right(),up,frame.yawDeg(),frame.pitchDeg(),frame.rollDeg());
    }

    public static double along(Direction axis, double x, double z) {
        return x * axis.getStepX() + z * axis.getStepZ();
    }

    public static java.util.Set<net.minecraft.core.BlockPos> joints(RoadData.Snapshot data) {
        var seen=new java.util.HashSet<net.minecraft.core.BlockPos>();var shared=new java.util.HashSet<net.minecraft.core.BlockPos>();
        for(var s:data.segments())if(!s.template().isEmpty()) {
            if(!seen.add(s.a()))shared.add(s.a());if(!seen.add(s.b()))shared.add(s.b());
        }
        return shared;
    }
    public static RoadCurve fitted(RoadData.Segment s, java.util.Set<net.minecraft.core.BlockPos> joints) {
        var curve=curve(s);
        if(s.rail()==null && s.singleCells()) {
            curve.extendA=!joints.contains(s.a());curve.extendB=!joints.contains(s.b());
        }
        return curve;
    }
    public static boolean sameEnds(RoadCurve a,RoadCurve b) {return a.extendA==b.extendA && a.extendB==b.extendB;}
    public static RoadCurve curve(RoadData.Segment s) {
        if(s.rail()!=null)return RoadCurve.follow(s.rail());
        var result = RoadCurve.between(Vec3.atBottomCenterOf(s.a()).add(0, 1.0, 0),
                Vec3.atBottomCenterOf(s.b()).add(0, 1.0, 0), s.dirA(), s.dirB(),
                s.bank(), s.radius(), s.gradeA(), s.gradeB());
        result.gridAligned = s.gridAligned();
        return result;
    }

    /** 沿路平铺数量。 */
    public static int tiles(RoadCurve curve, RoadData.Template template) {
        return Math.max(1, (int) Math.ceil(curve.length() / template.length() - 1e-9));
    }
}
