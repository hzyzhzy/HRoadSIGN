package heishan.traffic;

import java.util.*;
import static heishan.traffic.TrafficNetwork.*;

/** Logical intersections over two opposing carriageways. Physical road coordinates stay intact. */
final class DividedJunctions {
    private static final double PARALLEL = Math.cos(Math.toRadians(25));
    private static final double MAX_CROSS_DOT = Math.cos(Math.toRadians(45));
    private static final double MAX_WALK = 96;
    final Map<Node,Pair> ports = new HashMap<>();
    private final Set<Link> internal = new HashSet<>();
    final List<Point> markers;
    final Set<Node> physical = new HashSet<>();

    private record Link(Node a, Node b) {}
    private static final class Vertex {
        final Point point;
        final Node node;
        final Map<Vertex,Edge> edges = new LinkedHashMap<>();
        boolean ambiguous;
        Vertex(Point p) { point=p; node=Node.of(p); }
    }
    private record Edge(Vertex from, Vertex to, Road road) {
        Vertex other(Vertex v) { return from==v ? to : from; }
    }
    private record Axis(double x,double z) {
        static Axis toward(Point a,Point b) {
            double n=a.distance(b);
            return new Axis((b.x()-a.x())/n,(b.z()-a.z())/n);
        }
        Axis between(Axis other) {
            double dx=x+other.x,dz=z+other.z,n=Math.hypot(dx,dz);
            return new Axis(dx/n,dz/n);
        }
        double dot(Axis other) { return x*other.x+z*other.z; }
    }
    private record Side(Axis heading, double width, boolean incoming, boolean outgoing, boolean exterior,String road) {}
    private record Corridor(String a,String b) {
        static Corridor of(String a,String b) { return a.compareTo(b)<=0 ? new Corridor(a,b) : new Corridor(b,a); }
    }

    // Studio splits a surveyed road into ID/part2, ID/part3, ... at junctions.
    private static String corridorId(String id) {
        int part=id.lastIndexOf("/part");
        return part>0 && part+5<id.length() && id.substring(part+5).chars().allMatch(Character::isDigit)
            ? id.substring(0,part) : id;
    }

    static final class Pair {
        final Node a,b;
        final Point center;
        final int arms;
        final double spacing;
        final Axis axis;
        final boolean forward,reverse;
        final List<Road> bridge;

        Pair(Vertex first,Vertex last,Axis axis,int arms,double spacing,List<Edge> path) {
            a=first.node; b=last.node;
            Point p=first.point, q=last.point;
            center=new Point((p.x()+q.x())*.5,(p.y()+q.y())*.5,(p.z()+q.z())*.5);
            this.arms=arms; this.spacing=spacing; this.axis=axis;
            boolean ab=true, ba=true;
            var roads=new ArrayList<Road>();
            Vertex here=first;
            for (Edge edge:path) {
                if (edge.road.oneWay()) {
                    if (edge.from==here) ba=false; else ab=false;
                }
                if (roads.isEmpty() || roads.get(roads.size()-1)!=edge.road) roads.add(edge.road);
                here=edge.other(here);
            }
            forward=ab; reverse=ba; bridge=List.copyOf(roads);
        }

        boolean mayCross(Node entry) { return a.equals(entry) ? forward : reverse; }

        double approachRoom(double dx,double dz,double width) {
            return Math.abs(dx*axis.x+dz*axis.z)>=PARALLEL ? width*spacing/(width+spacing) : 0;
        }
    }
    private record Candidate(Pair pair,List<Edge> path,Corridor corridor,boolean wide) {}

    DividedJunctions(List<RoadTopology.Leg> legs,Set<Node> ramps) {
        var vertices=new LinkedHashMap<Node,Vertex>();
        var retraced=Collections.newSetFromMap(new IdentityHashMap<Edge,Boolean>());
        for (var leg:legs) {
            Vertex a=vertices.computeIfAbsent(Node.of(leg.a()),k->new Vertex(leg.a()));
            Vertex b=vertices.computeIfAbsent(Node.of(leg.b()),k->new Vertex(leg.b()));
            if (a==b) continue;
            if (a.point.distance(b.point)<.00001) { a.ambiguous=true; b.ambiguous=true; }
            var edge=new Edge(a,b,leg.road());
            Edge previous=a.edges.putIfAbsent(b,edge);
            if (previous==null) b.edges.put(a,edge);
            else if (previous.from!=b || previous.road!=leg.road() || a.point.distance(b.point)>2
                || !retraced.add(previous)) { a.ambiguous=true; b.ambiguous=true; }
        }
        // Some surveys double back a block at a crossing before continuing. Only discard
        // a retraced dead-end on the very same road; a real branch still participates.
        for (Edge e:retraced) {
            if (!e.from.ambiguous && !e.to.ambiguous && (e.from.edges.size()==1 || e.to.edges.size()==1)) {
                e.from.edges.remove(e.to); e.to.edges.remove(e.from);
            } else { e.from.ambiguous=true; e.to.ambiguous=true; }
        }
        var candidates=new ArrayList<Candidate>();
        var evidence=new HashMap<Corridor,Set<Node>>();
        var visited=new HashSet<Vertex>();
        for (Vertex start:vertices.values()) {
            if (!port(start) || ramps.contains(start.node)) continue;
            visited.add(start);
            for (Edge edge:start.edges.values()) {
                Side side=side(start,edge);
                if (side==null) continue;
                Candidate c=trace(start,edge,side,visited,ramps);
                if (c==null) continue;
                candidates.add(c);
                var crossings=evidence.computeIfAbsent(c.corridor,k->new HashSet<>());
                crossings.add(c.pair.a); crossings.add(c.pair.b);
            }
        }
        // A wide grass median can exceed both carriageways combined. Require the same
        // opposing roads at another, disjoint crossing before accepting that wider span.
        candidates.removeIf(c->c.wide && evidence.get(c.corridor).size()<4);
        var counts=new HashMap<Node,Integer>();
        for (Candidate c:candidates) {
            counts.merge(c.pair.a,1,Integer::sum);
            counts.merge(c.pair.b,1,Integer::sum);
        }
        for (Candidate c:candidates) {
            Pair p=c.pair;
            // With more than one plausible partner there is no unique median to cross.
            if (counts.get(p.a)!=1 || counts.get(p.b)!=1) continue;
            ports.put(p.a,p); ports.put(p.b,p);
            for (Edge e:c.path) {
                internal.add(new Link(e.from.node,e.to.node));
                internal.add(new Link(e.to.node,e.from.node));
            }
        }
        for (Edge e:retraced) if (ports.containsKey(e.from.node) || ports.containsKey(e.to.node)) {
            internal.add(new Link(e.from.node,e.to.node));
            internal.add(new Link(e.to.node,e.from.node));
        }
        var icons=new ArrayList<Point>();
        for (Vertex v:vertices.values()) if (v.edges.size()>2) {
            physical.add(v.node);
            Pair pair=ports.get(v.node);
            if (pair==null) icons.add(v.point);
            else if (pair.a.equals(v.node)) icons.add(pair.center);
        }
        markers=List.copyOf(icons);
    }

    boolean internal(Node a,Node b) { return internal.contains(new Link(a,b)); }

    private static boolean port(Vertex v) { return !v.ambiguous && (v.edges.size()==3 || v.edges.size()==4); }

    private static Side side(Vertex v,Edge median) {
        Axis cross=Axis.toward(v.point,median.other(v).point);
        Axis heading=null;
        boolean incoming=false,outgoing=false,exterior=false;
        double width=0;
        String roadId=null;
        for (Edge e:v.edges.values()) {
            if (e==median) continue;
            Axis arm=Axis.toward(v.point,e.other(v).point);
            double dot=cross.dot(arm);
            if (dot < -MAX_CROSS_DOT && !exterior) { exterior=true; continue; }
            if (!e.road.oneWay() || Math.abs(dot)>MAX_CROSS_DOT) return null;
            boolean exits=e.from==v;
            if (exits ? outgoing : incoming) return null;
            Axis travel=exits ? arm : new Axis(-arm.x,-arm.z);
            if (heading!=null && heading.dot(travel)<PARALLEL) return null;
            heading=heading==null ? travel : heading.between(travel);
            String family=corridorId(e.road.id());
            if (roadId==null || family.compareTo(roadId)<0) roadId=family;
            incoming|=!exits; outgoing|=exits;
            width=Math.max(width,e.road.width());
        }
        return heading==null ? null : new Side(heading,width,incoming,outgoing,exterior,roadId);
    }

    private static Candidate trace(Vertex start,Edge edge,Side first,Set<Vertex> visited,Set<Node> ramps) {
        var path=new ArrayList<Edge>();
        Vertex here=start;
        double length=0;
        while (true) {
            Vertex next=edge.other(here);
            length+=here.point.distance(next.point);
            if (length>MAX_WALK || next==start || next.ambiguous || ramps.contains(next.node)) return null;
            path.add(edge);
            here=next;
            if (here.edges.size()!=2) break;
            for (Edge onward:here.edges.values()) if (onward!=edge) { edge=onward; break; }
        }
        if (!port(here) || visited.contains(here)) return null;
        Side last=side(here,edge);
        if (last==null || first.heading.dot(last.heading)>-PARALLEL ||
            !(first.incoming && last.outgoing || first.outgoing && last.incoming)) return null;
        int arms=(first.incoming || last.outgoing ? 1:0)+(first.outgoing || last.incoming ? 1:0)
            +(first.exterior ? 1:0)+(last.exterior ? 1:0);
        if (arms<3) return null;
        Point a=start.point,b=here.point;
        double chord=a.distance(b);
        Axis axis=first.heading.between(new Axis(-last.heading.x,-last.heading.z));
        double spacing=Math.abs((b.z()-a.z())*axis.x-(b.x()-a.x())*axis.z);
        double halfWidths=(first.width+last.width)*.5;
        if (length>chord*1.08 || spacing<.70*chord || spacing>halfWidths+32
            || Math.abs(a.y()-b.y())>Math.max(1.25,.10*chord)) return null;
        double lo=Math.min(a.y(),b.y())-1.25,hi=Math.max(a.y(),b.y())+1.25;
        for (Edge step:path) {
            Point p=step.from.point;
            Point q=step.to.point;
            if (Math.min(p.y(),q.y())<lo || Math.max(p.y(),q.y())>hi) return null;
        }
        Pair pair=new Pair(start,here,axis,arms,spacing,path);
        boolean wide=spacing>halfWidths+Math.min(20,Math.max(12,halfWidths));
        if (wide && first.road.equals(last.road)) return null;
        return pair.forward || pair.reverse ? new Candidate(pair,path,Corridor.of(first.road,last.road),wide) : null;
    }
}
