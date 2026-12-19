package heishan.traffic;

import java.util.*;
import static heishan.traffic.TrafficNetwork.Point;

final class RoadTopology {
    private static final double HEIGHT_TOLERANCE=1.25;
    record Leg(TrafficNetwork.Road road,Point a,Point b) {}
    private record Cut(double t,Point point) {}
    private static final class Span {
        final TrafficNetwork.Road road;
        final Point a,b;
        final List<Cut> cuts=new ArrayList<>();

        Span(TrafficNetwork.Road road,Point a,Point b) {
            this.road=road; this.a=a; this.b=b;
            cuts.add(new Cut(0,a));
            cuts.add(new Cut(1,b));
        }

        double minX() { return Math.min(a.x(),b.x()); }
        double maxX() { return Math.max(a.x(),b.x()); }
        double minZ() { return Math.min(a.z(),b.z()); }
        double maxZ() { return Math.max(a.z(),b.z()); }

        void cut(double t,Point p) {
            for (int i=0;i<cuts.size();i++) {
                if (Math.abs(cuts.get(i).t-t)<1e-6) {
                    cuts.set(i,new Cut(t,p));
                    return;
                }
            }
            cuts.add(new Cut(t,p));
        }
    }

    static List<Leg> split(List<TrafficNetwork.Road> roads) {
        var spans=cutSpans(roads);
        var legs=new ArrayList<Leg>();
        for (Span span:spans) {
            span.cuts.sort(Comparator.comparingDouble(Cut::t));
            for (int i=1;i<span.cuts.size();i++) {
                Point a=span.cuts.get(i-1).point,b=span.cuts.get(i).point;
                if (a.distance(b)>.0001) legs.add(new Leg(span.road,a,b));
            }
        }
        return legs;
    }

    private static List<Span> cutSpans(List<TrafficNetwork.Road> roads) {
        var spans=new ArrayList<Span>();
        for (var road:roads) {
            var points=road.points();
            for (int i=1;i<points.size();i++) spans.add(new Span(road,points.get(i-1),points.get(i)));
        }
        var ordered=new ArrayList<>(spans);
        ordered.sort(Comparator.comparingDouble(Span::minX));
        var active=new ArrayList<Span>();
        for (Span span:ordered) {
            active.removeIf(other->other.maxX()<span.minX()-1e-6);
            for (Span other:active) {
                if (other.maxZ()>=span.minZ()-1e-6 && other.minZ()<=span.maxZ()+1e-6) intersect(other,span);
            }
            active.add(span);
        }
        return spans;
    }

    private static void intersect(Span first,Span second) {
        double ax=first.b.x()-first.a.x(),az=first.b.z()-first.a.z();
        double bx=second.b.x()-second.a.x(),bz=second.b.z()-second.a.z();
        double dx=second.a.x()-first.a.x(),dz=second.a.z()-first.a.z();
        double cross=ax*bz-az*bx;
        if (Math.abs(cross)<1e-9) return;
        double ta=(dx*bz-dz*bx)/cross,tb=(dx*az-dz*ax)/cross;
        if (ta< -1e-7 || ta>1+1e-7 || tb< -1e-7 || tb>1+1e-7) return;
        double y=first.a.y()+Math.max(0,Math.min(1,ta))*(first.b.y()-first.a.y());
        double other=second.a.y()+Math.max(0,Math.min(1,tb))*(second.b.y()-second.a.y());
        if (Math.abs(y-other)>HEIGHT_TOLERANCE) return;
        if (first.road==second.road &&
            (first.a.equals(second.a) || first.a.equals(second.b) || first.b.equals(second.a) || first.b.equals(second.b))) return;
        double level=Math.abs(y-other)<1e-6?y:Math.rint((y+other))*.5;
        var shared=new Point(first.a.x()+ta*ax,level,first.a.z()+ta*az);
        first.cut(Math.max(0,Math.min(1,ta)),shared);
        second.cut(Math.max(0,Math.min(1,tb)),shared);
    }
}
