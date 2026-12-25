package com.hzy.lupai.road;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

public final class RoadBeam {
    private RoadBeam() {}

    public static double distance(Vec3 eye, Vec3 look, BlockPos p, int maxY, double tolerance) {
        double dx=p.getX()+.5-eye.x, dz=p.getZ()+.5-eye.z;
        double horizontal=look.x*look.x+look.z*look.z;
        double height=p.getY()+1.0;
        double t;
        if (horizontal<1e-9) {
            if (look.y>=0 || eye.y<=height) return Double.POSITIVE_INFINITY;
            t=(height-eye.y)/look.y;
        } else {
            t=(dx*look.x+dz*look.z)/horizontal;
            if (t<0 || (dx*dx+dz*dz<.09 && look.y>-.95)) return Double.POSITIVE_INFINITY;
            if (Math.abs(look.y)>1e-9) {
                double a=(height-eye.y)/look.y,b=(maxY-eye.y)/look.y;
                t=Math.max(Math.min(a,b),Math.min(Math.max(a,b),t));
            }
        }
        if (t<0 || eye.y+look.y*t<height-1e-6 || eye.y+look.y*t>maxY+1e-6) return Double.POSITIVE_INFINITY;
        double r=.23+Math.min(.55,t*.003)+tolerance;
        dx-=t*look.x;dz-=t*look.z;
        return dx*dx+dz*dz<=r*r?t:Double.POSITIVE_INFINITY;
    }

    public static BlockPos pick(Iterable<BlockPos> nodes,Vec3 player,Vec3 eye,Vec3 look,int maxY) {
        BlockPos column=null;
        double depth=Double.POSITIVE_INFINITY;
        for (var p:nodes) {
            double t=distance(eye,look,p,maxY,0);
            if (!Double.isFinite(t)) continue;
            if(t<depth || t==depth && column!=null && p.compareTo(column)<0) {depth=t;column=p;}
        }
        if(column==null)return null;
        BlockPos best=column;
        double nearest=column.distToCenterSqr(player);
        for (var p:nodes) {
            if (p.getX()!=column.getX() || p.getZ()!=column.getZ() || !Double.isFinite(distance(eye,look,p,maxY,0))) continue;
            double d=p.distToCenterSqr(player);
            if (d<nearest || d==nearest && p.getY()<best.getY()) {nearest=d;best=p;}
        }
        return best;
    }
}
