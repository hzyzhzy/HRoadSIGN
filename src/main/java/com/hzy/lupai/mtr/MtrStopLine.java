package com.hzy.lupai.mtr;

import com.hzy.lupai.block.TrafficLightBlockEntity;
import com.hzy.lupai.config.LupaiConfig;
import com.hzy.lupai.data.SignContent;
import com.hzy.lupai.mtr.MtrSignalRegistry.Head;
import mtr.path.PathData;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import java.util.List;
import static com.hzy.lupai.block.TrafficLightBlockEntity.*;

public final class MtrStopLine {
    private MtrStopLine() {}
    private static final double CLEARANCE = 1.5;
    private static final int[] DX = {0,-1,0,1}, DZ = {1,0,-1,0};
    private record Hit(Head head, double line, double lane, int kind, double score) {}

    // MTR distances[i] 是第 i 段终点；Rail.getPosition 接收从本段起点量起的弧长。
    static int index(List<Double> ends, double s) {
        int lo = 0, hi = ends.size()-1;
        while (lo < hi) {
            int mid = (lo+hi) >>> 1;
            if (ends.get(mid) <= s) lo = mid+1; else hi = mid;
        }
        return lo;
    }
    static Vec3 point(List<PathData> path, List<Double> ends, double s) {
        s = Math.max(0, Math.min(s, ends.get(ends.size()-1)));
        int i = index(ends, s);
        return path.get(i).rail.getPosition(s - (i == 0 ? 0 : ends.get(i-1)));
    }
    static double setback(Head h, List<Head> heads) {
        int f = h.facing(), dx = DX[f], dz = DZ[f];
        double best = Double.POSITIVE_INFINITY;
        for (Head other : heads) {
            if (other.facing() != (f^2) || Math.abs(h.y()-other.y()) > LupaiConfig.mtrMaxDy()) continue;
            double x = h.x()-other.x(), z = h.z()-other.z();
            double depth = x*dx+z*dz, width = z*dx-x*dz;
            if (depth >= 5 && depth <= 36 && width >= 2 && width <= h.arm()+other.arm()+5)
                best = Math.min(best, depth);
        }
        if (Double.isFinite(best)) return best;
        double[] j = SignContent.nearestJunction(h.x(), h.z(), f, h.y());
        if (j == null) return 0;
        double depth = (h.x()-j[0])*dx+(h.z()-j[1])*dz;
        double side = (h.z()-j[1])*dx-(h.x()-j[0])*dz;
        return depth >= 2 && depth <= 18 && side >= -1 && side <= h.arm()+3 ? depth*2 : 0;
    }
    private static Hit find(List<PathData> path, List<Double> ends, List<Head> heads, double front, double range) {
        double end = Math.min(ends.get(ends.size()-1), front+range);
        double s = Math.max(0,front), tol = LupaiConfig.mtrPerp();
        Vec3 a = point(path,ends,s);
        List<Head> nearby = new java.util.ArrayList<>();
        for (Head h : heads) {
            double radius = range + tol + h.back() + 2;
            if (Math.abs(h.x()-a.x) <= radius && Math.abs(h.z()-a.z) <= radius) nearby.add(h);
        }
        if (nearby.isEmpty()) return null;
        heads = nearby;
        Hit best = null;
        while (s < end && (best == null || s <= best.line+0.5)) {
            double next = Math.min(Math.min(s+1,end), ends.get(index(ends,s)));
            if (next <= s) break;
            Vec3 b = point(path,ends,next);
            double vx = b.x-a.x, vz = b.z-a.z, len = Math.hypot(vx,vz);
            for (Head h : heads) {
                int f = h.facing(), dx = DX[f], dz = DZ[f];
                double along = vx*dx+vz*dz;
                if (along <= 0 || along < len*.71) continue;
                double ahead = (h.x()-a.x)*dx+(h.z()-a.z)*dz-h.back();
                if (ahead < 0 || ahead > along) continue;
                double t = ahead/along, line = s+t*(next-s);
                double lane = (a.x+t*vx-h.x())*dz-(a.z+t*vz-h.z())*dx;
                if (lane < -1 || lane > Math.min(tol,h.arm()+2)) continue;
                if (Math.abs(h.y()-(a.y+t*(b.y-a.y))) > LupaiConfig.mtrMaxDy()) {
                    MtrSignalRegistry.heightSkip(); continue;
                }
                Vec3 out = point(path,ends,line+Math.max(8,h.back()+3));
                double cross = dx*(out.z-a.z)-dz*(out.x-a.x);
                double forward = dx*(out.x-a.x)+dz*(out.z-a.z);
                int kind = Math.abs(cross) < Math.max(2,forward*.35) ? SLOT_LIGHT_STRAIGHT
                        : cross < 0 ? SLOT_LIGHT_LEFT : SLOT_LIGHT_RIGHT;
                if (!h.has(kind)) {
                    if (!h.has(SLOT_LIGHT_FULL)) continue;
                    kind = SLOT_LIGHT_FULL;
                }
                double score = Double.POSITIVE_INFINITY;
                TrafficLightBlockEntity be = h.light();
                for (int i=0; i<be.getArmLength(); i++) if (be.getSlot(i) == kind) {
                    double[] c = be.slotCenterXZ(i);
                    score = Math.min(score,Math.abs(lane-((c[0]-h.x())*dz-(c[1]-h.z())*dx)));
                }
                if (score > 5) continue;
                if (best == null || line < best.line-.5 || (Math.abs(line-best.line)<=.5 && score < best.score))
                    best = new Hit(h,line,lane,kind,score);
            }
            a = b; s = next;
        }
        return best;
    }
    static double brake(double remaining, double decel, double delta, double margin) {
        if (remaining <= .001) return 0;
        double reserve = decel * (delta + margin);
        return Math.min(remaining/delta, Math.sqrt(reserve*reserve+2*decel*remaining)-reserve);
    }
    public static double speedLimit(Level level, Object train, List<PathData> path, List<Double> ends,
                                    double progress, double offset, double speed, double delta, double decel,
                                    double nativeStop, double length) {
        List<Head> heads = MtrSignalRegistry.heads(level);
        if (heads.isEmpty() || path.isEmpty() || path.size()!=ends.size() || !(decel > 0)
                || !Double.isFinite(progress+offset+speed+delta+decel)) return speed;
        double front = progress-offset, margin = LupaiConfig.mtrBrakeTicks();
        double needed = speed*speed/(2*decel)+speed*(delta+margin);
        double range = Math.max(LupaiConfig.mtrLookahead(),needed+CLEARANCE+2);
        Hit hit = find(path,ends,heads,front,range);
        if (hit == null) { MtrSignalRegistry.clear(level,train); return speed; }
        double remaining = hit.line-front-CLEARANCE;
        String color = hit.head.light().activeColorFor(hit.kind);
        boolean pass = !"g".equals(color) && (MtrSignalRegistry.passing(level,train,hit.head)
                || ("y".equals(color) && speed > .01 && needed > remaining));
        boolean stop = !pass && ("r".equals(color) || "y".equals(color));
        double target = MtrSignalRegistry.queue(level,train,hit.head,hit.lane,remaining,length,pass,stop);
        if (!Double.isFinite(target) || nativeStop <= progress+target+.01) return speed;
        return Math.min(speed,brake(target,decel,delta,margin));
    }
}
