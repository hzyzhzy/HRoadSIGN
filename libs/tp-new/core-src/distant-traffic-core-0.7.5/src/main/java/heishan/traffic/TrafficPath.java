package heishan.traffic;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import static heishan.traffic.TrafficNetwork.Point;

/** A lane centreline or a junction movement, measured in horizontal blocks. */
final class TrafficPath {
    final Point[] points;
    final double[] distances;
    final double length;

    static final class Pose {
        double x, y, z, fx, fz, slope;
    }

    private TrafficPath(List<Point> source) {
        var clean = new ArrayList<Point>(source.size());
        for (Point p : source) {
            if (clean.isEmpty() || clean.get(clean.size()-1).distance(p) > .00001) clean.add(p);
        }
        if (clean.size() == 1) clean.add(source.get(source.size()-1));
        points = clean.toArray(Point[]::new);
        distances = new double[points.length];
        for (int i=1; i<points.length; i++) distances[i] = distances[i-1] + points[i-1].distance(points[i]);
        length = distances[points.length-1];
    }

    static TrafficPath lane(List<Point> center, double offset) {
        var shifted = new ArrayList<Point>(center.size());
        for (int i=0; i<center.size(); i++) {
            Point p = center.get(i), a = center.get(Math.max(0,i-1)), b = center.get(Math.min(center.size()-1,i+1));
            double in = Math.max(.00001,a.distance(p)), out = Math.max(.00001,p.distance(b));
            double dx = (p.x()-a.x())/in + (b.x()-p.x())/out;
            double dz = (p.z()-a.z())/in + (b.z()-p.z())/out;
            double n = Math.hypot(dx,dz);
            if (n < .00001) { dx = (p.x()-a.x())/in; dz = (p.z()-a.z())/in; n = 1; }
            shifted.add(new Point(p.x()-offset*dz/n,p.y(),p.z()+offset*dx/n));
        }
        var curve = new ArrayList<Point>();
        curve.add(shifted.get(0));
        for (int i=1; i+1<shifted.size(); i++) {
            Point a = shifted.get(i-1), p = shifted.get(i), b = shifted.get(i+1);
            double in = a.distance(p), out = p.distance(b), radius = Math.min(6,.43*Math.min(in,out));
            if (radius < .01) { curve.add(p); continue; }
            Point start = mix(p,a,radius/in), end = mix(p,b,radius/out);
            curve.add(start);
            int samples = Math.max(2,(int)Math.ceil(radius));
            for (int j=1; j<=samples; j++) {
                double t = (double)j/samples;
                curve.add(mix(mix(start,p,t),mix(p,end,t),t));
            }
        }
        curve.add(shifted.get(shifted.size()-1));
        return new TrafficPath(curve);
    }

    TrafficPath trim(double start, double end) {
        if (start == 0 && end == 0) return this;
        start = Math.min(start,length*.30);
        end = length-Math.min(end,length*.30);
        var result = new ArrayList<Point>();
        result.add(point(start));
        for (int i=1; i+1<points.length; i++) {
            if (distances[i]>start && distances[i]<end) result.add(points[i]);
        }
        result.add(point(end));
        return new TrafficPath(result);
    }

    static TrafficPath connect(TrafficPath incoming, TrafficPath outgoing) {
        Point a = incoming.points[incoming.points.length-1], b = outgoing.points[0];
        Point before = incoming.points[incoming.points.length-2], after = outgoing.points[1];
        double span = a.distance(b);
        double dot = ((a.x()-before.x())*(after.x()-b.x())+(a.z()-before.z())*(after.z()-b.z()))
            / Math.max(.000001,a.distance(before)*b.distance(after));
        double handle = span*(.33+.19*(1-Math.max(-1,Math.min(1,dot))));
        Point c = mix(a,before,-handle/Math.max(.00001,a.distance(before)));
        Point d = mix(b,after,-handle/Math.max(.00001,b.distance(after)));
        int count = Math.max(4,Math.min(64,(int)Math.ceil(span/1.2)));
        var curve = new ArrayList<Point>(count+1);
        for (int i=0; i<=count; i++) {
            double t = (double)i/count;
            Point e = mix(c,d,t);
            curve.add(mix(mix(mix(a,c,t),e,t),mix(e,mix(d,b,t),t),t));
        }
        return new TrafficPath(curve);
    }

    /** Fit a circular fillet between the actual entry and exit lane tangents across a median. */
    static TrafficPath dividedTurn(TrafficPath incoming, TrafficPath outgoing) {
        Point a=incoming.points[incoming.points.length-1], b=outgoing.points[0];
        Point before=incoming.points[incoming.points.length-2], after=outgoing.points[1];
        double lenIn=before.distance(a), lenOut=b.distance(after);
        double ux=(a.x()-before.x())/lenIn, uz=(a.z()-before.z())/lenIn;
        double vx=(after.x()-b.x())/lenOut, vz=(after.z()-b.z())/lenOut;
        double cross=ux*vz-uz*vx, dot=ux*vx+uz*vz;
        double angle=Math.atan2(cross,dot);
        if (Math.abs(angle)<.22 || Math.abs(angle)>Math.PI-.35) return connect(incoming,outgoing);
        double dx=b.x()-a.x(), dz=b.z()-a.z();
        double entry=(dx*vz-dz*vx)/cross, exit=(ux*dz-uz*dx)/cross;
        double tangent=Math.min(entry,exit);
        if (tangent<.25) return connect(incoming,outgoing);
        double radius=tangent/Math.tan(Math.abs(angle)*.5);
        double lead=Math.max(0,entry-tangent), tail=Math.max(0,exit-tangent);
        double sign=Math.signum(cross), arc=radius*Math.abs(angle), total=lead+arc+tail;
        double startX=a.x()+lead*ux, startZ=a.z()+lead*uz;
        double cx=startX-sign*uz*radius, cz=startZ+sign*ux*radius;
        var points=new ArrayList<Point>();
        points.add(a);
        for (int part=0;part<3;part++) {
            double length=part==0 ? lead : part==1 ? arc : tail;
            if (length<.00001) continue;
            int samples=Math.max(1,(int)Math.ceil(length/1.2));
            if (part==1) samples=Math.max(samples,(int)Math.ceil(Math.abs(angle)/.09));
            for (int i=1;i<=samples;i++) {
                double t=(double)i/samples,x,z,station;
                if (part==0) {
                    x=a.x()+t*lead*ux; z=a.z()+t*lead*uz; station=t*lead;
                } else if (part==1) {
                    double sn=Math.sin(t*angle), cs=Math.cos(t*angle);
                    x=cx+sign*radius*(uz*cs+ux*sn);
                    z=cz+sign*radius*(uz*sn-ux*cs);
                    station=lead+t*arc;
                } else {
                    x=b.x()-(1-t)*tail*vx; z=b.z()-(1-t)*tail*vz; station=lead+arc+t*tail;
                }
                points.add(new Point(x,a.y()+(b.y()-a.y())*(station/total),z));
            }
        }
        points.set(points.size()-1,b);
        return new TrafficPath(points);
    }

    private static Point mix(Point a, Point b, double t) {
        return new Point(a.x()+(b.x()-a.x())*t,a.y()+(b.y()-a.y())*t,a.z()+(b.z()-a.z())*t);
    }

    private int segment(double s) {
        int index = Arrays.binarySearch(distances,s);
        return Math.min(points.length-2,Math.max(0,index>=0 ? index : -index-2));
    }

    private Point point(double s) {
        int i = segment(s);
        return mix(points[i],points[i+1],(s-distances[i])/Math.max(.00001,distances[i+1]-distances[i]));
    }

    void sample(double s, Pose pose) {
        int i = segment(s);
        Point a = points[i], b = points[i+1];
        double step = Math.max(.00001,distances[i+1]-distances[i]);
        double t = Math.max(0,Math.min(1,(s-distances[i])/step));
        pose.x = a.x()+(b.x()-a.x())*t;
        pose.y = a.y()+(b.y()-a.y())*t+1;
        pose.z = a.z()+(b.z()-a.z())*t;
        double dx = (b.x()-a.x())/step, dz = (b.z()-a.z())/step, dy = (b.y()-a.y())/step;
        // Blend headings over the neighbouring sample so occupants and headlights rotate continuously.
        int adjacent = t<.5 ? i-1 : i+1;
        if (adjacent>=0 && adjacent+1<points.length) {
            Point p = points[adjacent], q = points[adjacent+1];
            double other = Math.max(.00001,distances[adjacent+1]-distances[adjacent]);
            double blend = Math.max(0,.5-Math.min(t,1-t)*step/Math.min(step,other));
            dx += ((q.x()-p.x())/other-dx)*blend;
            dz += ((q.z()-p.z())/other-dz)*blend;
            dy += ((q.y()-p.y())/other-dy)*blend;
        }
        double n = Math.max(.00001,Math.hypot(dx,dz));
        pose.fx = dx/n;
        pose.fz = dz/n;
        pose.slope = Math.max(-.6,Math.min(.6,dy/n));
    }
}
