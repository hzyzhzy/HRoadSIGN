package com.hzy.lupai.road;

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
        RoadCurve.Frame f = curve.frame(t, 0, 0);
        Vec3 p = f.position().add(f.right().scale(right)).add(f.up().scale(up));
        return new Placement(p, f.forward(), f.right(), f.up(), f.yawDeg(), f.pitchDeg(), f.rollDeg());
    }

    /** 一个模板格内 OBJ 局部顶点 (vx,vy,vz) 的精确世界坐标（含平铺）。 */
    public static Vec3 vertex(RoadCurve curve, RoadData.Cell cell, RoadData.Template template,
                              double vx, double vy, double vz, int tile, int tiles) {
        double right = (cell.x() + vx) - template.width() * 0.5;
        double t = (tile + (cell.z() + vz) / template.length()) / tiles;
        return at(curve, t, right, cell.y() + vy).position();
    }

    /** 模板格中心（用于实体/渲染剔除与放置定位）。 */
    public static Placement cellCenter(RoadCurve curve, RoadData.Cell cell, RoadData.Template template, int tile, int tiles) {
        return vertexPlacement(curve, cell, template, .5, .5, .5, tile, tiles);
    }

    public static Placement vertexPlacement(RoadCurve curve, RoadData.Cell cell, RoadData.Template template,
                                            double vx, double vy, double vz, int tile, int tiles) {
        double right = (cell.x() + vx) - template.width() * 0.5;
        double t = (tile + (cell.z() + vz) / template.length()) / tiles;
        return at(curve, t, right, cell.y() + vy);
    }

    /** 沿路平铺数量。 */
    public static int tiles(RoadCurve curve, RoadData.Template template) {
        return Math.max(1, (int) Math.ceil(curve.length() / Math.max(1, template.length())));
    }
}
