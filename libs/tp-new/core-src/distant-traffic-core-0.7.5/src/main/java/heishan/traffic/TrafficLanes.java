package heishan.traffic;

import java.util.*;
import static heishan.traffic.TrafficNetwork.*;

/** Directed lane bodies and the drivable curve for each legal exit at their ends. */
final class TrafficLanes {
    private static final int GREEN_TICKS = 300, AMBER_TICKS = 60, PHASE_TICKS = GREEN_TICKS+AMBER_TICKS+40;
    enum Signal { GREEN, AMBER, RED }
    final List<Lane> lanes = new ArrayList<>();
    final List<Group> groups = new ArrayList<>();
    final Map<Node,Junction> junctions = new LinkedHashMap<>();

    static final class Group {
        final List<Lane> lanes = new ArrayList<>(), sources = new ArrayList<>();
        double population;
        int count, target;
    }

    static final class Junction {
        final List<Lane> incoming = new ArrayList<>(), outgoing = new ArrayList<>();
        final List<Movement> movements = new ArrayList<>();
        final List<TrafficSimulation.Reservation> crossing = new ArrayList<>();
        final Node node;
        final int arms;
        final DividedJunctions.Pair divided;
        double width;
        int phases, offset;
        private long lastTick = Long.MIN_VALUE;
        private int activeAxis;
        private Signal activeSignal;
        Group group;
        private long cycle = Long.MIN_VALUE;
        private int[] phaseEnds;

        Junction(Node node, int arms, DividedJunctions.Pair divided) {
            this.node = node; this.arms = arms; this.divided = divided;
        }

        double trim(double dx,double dz) {
            if (arms<3) return arms==1 ? 0 : 3;
            return Math.max(5,width*.5+2)+(divided==null ? 0 : divided.approachRoom(dx,dz,width));
        }

        Signal signal(long worldTick, int axis) {
            if (phases==0) return Signal.GREEN;
            if (worldTick!=lastTick) {
                int duration = phases*PHASE_TICKS;
                long currentCycle = Math.floorDiv(worldTick+offset,duration);
                if (cycle!=currentCycle) {
                    cycle = currentCycle;
                    allocateGreen();
                }
                int beat = Math.floorMod(worldTick+offset,duration);
                activeAxis = 0;
                while (beat>=phaseEnds[activeAxis]) activeAxis++;
                int remaining = phaseEnds[activeAxis]-beat;
                activeSignal = remaining>AMBER_TICKS+40 ? Signal.GREEN :
                    remaining>40 ? Signal.AMBER : Signal.RED;
                lastTick = worldTick;
            }
            return axis==activeAxis ? activeSignal : Signal.RED;
        }

        // Redistribute only green time at a cycle boundary. Every axis keeps at least seven seconds.
        private void allocateGreen() {
            if (phaseEnds==null) phaseEnds = new int[phases];
            Arrays.fill(phaseEnds,1);
            for (Lane lane : incoming) {
                phaseEnds[lane.axis] = Math.max(phaseEnds[lane.axis],1+Math.min(12,lane.queued));
            }
            int total = 0;
            for (int pressure : phaseEnds) total += pressure;
            int cumulative = 0, flexible = (GREEN_TICKS-140)*phases;
            for (int i=0; i<phases; i++) {
                cumulative += phaseEnds[i];
                phaseEnds[i] = (i+1)*(140+AMBER_TICKS+40)+flexible*cumulative/total;
            }
        }
    }

    private record Section(Road road, List<Point> points, Junction start, Junction end) {}

    static final class Lane {
        final Road road;
        final Junction start, end;
        final int section, band;
        final boolean reverse;
        final TrafficPath path;
        final double speed, population;
        final List<Movement> exits = new ArrayList<>();
        final List<TrafficSimulation.Car> cars = new ArrayList<>();
        final double inX, inZ, outX, outZ;
        int axis, queued;
        final boolean leftHand;
        final Node startPort,endPort;
        final List<Movement> predecessors = new ArrayList<>();
        Set<TrafficVehicle> trapped;
        boolean source;

        Lane(Section s, int section, List<Point> points, boolean reverse, int band, RoadStandard standard) {
            road = s.road;
            leftHand = standard.left();
            start = reverse ? s.end : s.start;
            end = reverse ? s.start : s.end;
            this.section = section;
            this.reverse = reverse;
            this.band = band;
            int bands = road.lanes();
            double offset = standard.offset(road.oneWay(),bands,(band+.5)/bands);
            TrafficPath full = TrafficPath.lane(points,offset);

            speed = bands==1 ? (road.minSpeed()+road.maxSpeed())*.5 :
                road.maxSpeed()-(road.maxSpeed()-road.minSpeed())*band/(bands-1);
            population = full.length*road.density()/(1000*bands);
            Point startPoint = points.get(0), after = points.get(1);
            Point endPoint = points.get(points.size()-1), before = points.get(points.size()-2);
            double firstLength = Math.max(.00001,startPoint.distance(after));
            double lastLength = Math.max(.00001,before.distance(endPoint));
            outX = (after.x()-startPoint.x())/firstLength;
            outZ = (after.z()-startPoint.z())/firstLength;
            inX = (endPoint.x()-before.x())/lastLength;
            inZ = (endPoint.z()-before.z())/lastLength;
            startPort=Node.of(startPoint);
            endPort=Node.of(endPoint);
            path = full.trim(start.trim(outX,outZ),end.trim(inX,inZ));
        }

        boolean admits(TrafficVehicle vehicle) {
            return TrafficLanes.admits(road,vehicle);
        }

        Set<TrafficVehicle> modelRules;

        boolean usableBy(TrafficVehicle vehicle) {
            return admits(vehicle) && (trapped==null || !trapped.contains(modelRules.contains(vehicle) ? vehicle : null));
        }

        boolean opposite(Lane other) { return section==other.section && reverse!=other.reverse; }

        Movement choose(TrafficVehicle vehicle, double random) {
            double total = 0;
            Movement reverseExit = null;
            for (Movement m : exits) {
                if (!m.usableBy(vehicle)) continue;
                if (m.uturn) reverseExit = m;
                else total += m.preference();
            }
            if (total==0) return reverseExit;
            double pick = random*total;
            Movement last = null;
            for (Movement m : exits) if (!m.uturn && m.usableBy(vehicle)) {
                last = m;
                if ((pick-=m.preference())<0) break;
            }
            return last;
        }
    }

    static final class Movement {
        final int index;
        final Lane from, to;
        final TrafficPath path;
        final boolean uturn;
        final List<Road> bridge;
        final double weight, speed;
        double[] lastOverlap;

        Movement(int index, Lane from, Lane to) {
            this.index = index;
            this.from = from;
            this.to = to;
            var pair=from.end.divided;
            bridge=pair!=null && !from.endPort.equals(to.startPort) ? pair.bridge : List.of();
            path = pair==null || from.opposite(to) ? TrafficPath.connect(from.path,to.path)
                                                   : TrafficPath.dividedTurn(from.path,to.path);
            uturn = from.opposite(to);
            double dot = Math.max(-1,Math.min(1,from.inX*to.outX+from.inZ*to.outZ));
            // Prefer through traffic and distribute branch traffic using the exported flow per lane.
            weight = (dot>.75 ? 3 : 1)*Math.sqrt(to.road.density()*to.speed/to.road.lanes());
            double limit = Math.min(from.speed,to.speed);
            for (Road road:bridge) limit=Math.min(limit,road.maxSpeed());
            double angle = Math.acos(dot);
            speed = angle<.18 ? limit : Math.min(limit,Math.max(3,Math.sqrt(3.2*path.length/angle)));
        }

        boolean allowsMedian(TrafficVehicle vehicle) {
            for (Road road:bridge) if (!admits(road,vehicle)) return false;
            return true;
        }

        boolean usableBy(TrafficVehicle vehicle) { return to.usableBy(vehicle) && allowsMedian(vehicle); }

        double preference() { return weight/(1+to.queued); }

        void measureOverlap(Movement other) {
            double here = -1, there = -1;
            if (to==other.to) {
                here = path.length;
                there = other.path.length;
            } else {
                for (int i=0; i<path.points.length; i++) for (int k=0; k<other.path.points.length; k++) {
                    Point a = path.points[i], b = other.path.points[k];
                    double dx = a.x()-b.x(), dz = a.z()-b.z();
                    if (dx*dx+dz*dz<3.5*3.5) {
                        here = Math.max(here,path.distances[Math.min(i+1,path.points.length-1)]);
                        there = Math.max(there,other.path.distances[Math.min(k+1,other.path.points.length-1)]);
                    }
                }
            }
            lastOverlap[other.index] = here;
            other.lastOverlap[index] = there;
        }

    }

    private static boolean admits(Road road,TrafficVehicle vehicle) {
        return road.pool().isEmpty() ? vehicle!=TrafficVehicle.FORKLIFT && vehicle!=TrafficVehicle.RIPLEY
                                     : vehicle!=null && road.pool().contains(vehicle);
    }

    TrafficLanes(List<RoadTopology.Leg> legs, Set<Node> ramps, Set<Node> unsignaled, RoadStandard standard, DividedJunctions layout) {
        var neighbors = new HashMap<Node,Set<Node>>();
        var ends = new HashSet<Node>();
        Road previous = null;
        for (var leg : legs) {
            Road road = leg.road();
            if (road.density()<=0) continue;
            if (road!=previous) {
                ends.add(Node.of(road.points().get(0)));
                ends.add(Node.of(road.points().get(road.points().size()-1)));
                previous = road;
            }
            Node a = Node.of(leg.a()), b = Node.of(leg.b());
            if (a.equals(b)) continue;
            neighbors.computeIfAbsent(a,k->new HashSet<>()).add(b);
            neighbors.computeIfAbsent(b,k->new HashSet<>()).add(a);
        }
        var sections = new ArrayList<Section>();
        var points = new ArrayList<Point>();
        previous = null;
        for (var leg : legs) {
            if (leg.road().density()<=0 || Node.of(leg.a()).equals(Node.of(leg.b()))) continue;
            Node a = Node.of(leg.a());
            if (previous!=leg.road() || ends.contains(a) || neighbors.get(a).size()!=2
                || !Node.of(points.get(points.size()-1)).equals(a)) {
                addSection(sections,previous,points,neighbors,layout);
                points = new ArrayList<>();
            }
            if (points.isEmpty()) points.add(leg.a());
            points.add(leg.b());
            previous = leg.road();
        }
        addSection(sections,previous,points,neighbors,layout);
        for (int i=0; i<sections.size(); i++) {
            Section s = sections.get(i);
            addDirection(s,i,s.points,false,standard);
            if (!s.road.oneWay()) {
                var reversed = new ArrayList<>(s.points);
                Collections.reverse(reversed);
                addDirection(s,i,reversed,true,standard);
            }
        }
        for (var j : junctions.values()) connect(j,unsignaled.contains(j.node) || (j.divided==null ? ramps.contains(j.node)
            : unsignaled.contains(j.divided.a) || unsignaled.contains(j.divided.b)));
        for (var j : junctions.values()) if (j.group==null) group(j);
        var models = new LinkedHashSet<TrafficVehicle>();
        models.add(null); // All ordinary models share the same restrictions except explicitly listed ones.
        for (Lane lane : lanes) models.addAll(lane.road.pool());
        for (var pair:layout.ports.values()) for (Road road:pair.bridge) models.addAll(road.pool());
        for (TrafficVehicle vehicle : models) markDeadLanes(vehicle,models);
    }

    // Peel lanes that cannot reach a road end or a legal cycle for this vehicle class.
    private void markDeadLanes(TrafficVehicle vehicle, Set<TrafficVehicle> rules) {
        var degree = new IdentityHashMap<Lane,Integer>();
        var dead = new ArrayDeque<Lane>();
        for (Lane lane : lanes) {
            lane.modelRules = rules;
            if (!lane.admits(vehicle) || lane.end.arms==1) continue;
            int exits = 0;
            for (Movement m : lane.exits) if (m.to.admits(vehicle) && m.allowsMedian(vehicle)) exits++;
            degree.put(lane,exits);
            if (exits==0) dead.add(lane);
        }
        while (!dead.isEmpty()) {
            Lane lane = dead.remove();
            if (lane.trapped==null) lane.trapped = new HashSet<>();
            lane.trapped.add(vehicle);
            for (Movement movement : lane.predecessors) {
                if (!movement.allowsMedian(vehicle)) continue;
                Lane previous=movement.from;
                Integer n = degree.get(previous);
                if (n!=null && n>0) {
                    degree.put(previous,n-1);
                    if (n==1) dead.add(previous);
                }
            }
        }
    }

    private void addSection(List<Section> sections, Road road, List<Point> points, Map<Node,Set<Node>> neighbors, DividedJunctions layout) {
        if (points.size()<2) return;
        Node a = Node.of(points.get(0)), b = Node.of(points.get(points.size()-1));
        if (layout.internal(a,Node.of(points.get(1)))) return;
        Junction start = junction(a,neighbors,layout);
        Junction end = junction(b,neighbors,layout);
        start.width = Math.max(start.width,road.width());
        end.width = Math.max(end.width,road.width());
        sections.add(new Section(road,points,start,end));
    }

    private Junction junction(Node port, Map<Node,Set<Node>> neighbors, DividedJunctions layout) {
        var pair=layout.ports.get(port);
        // Key by a physical port so an unrelated road at the midpoint cannot acquire this junction.
        if (pair!=null) return junctions.computeIfAbsent(pair.a,k->new Junction(Node.of(pair.center),pair.arms,pair));
        return junctions.computeIfAbsent(port,k->new Junction(k,neighbors.get(k).size(),null));
    }

    private void addDirection(Section s, int index, List<Point> points, boolean reverse, RoadStandard standard) {
        for (int band=0; band<s.road.lanes(); band++) {
            Lane lane = new Lane(s,index,points,reverse,band,standard);
            lanes.add(lane);
            lane.start.outgoing.add(lane);
            lane.end.incoming.add(lane);
        }
    }

    private static void connect(Junction j, boolean ramp) {
        var axes = new ArrayList<TrafficPath.Pose>();
        for (Lane in : j.incoming) {
            var heading = new TrafficPath.Pose();
            in.path.sample(in.path.length,heading);
            int axis = 0;
            while (axis<axes.size() && Math.abs(axes.get(axis).fx*heading.fx+axes.get(axis).fz*heading.fz)<.78) axis++;
            if (axis==axes.size()) axes.add(heading);
            in.axis = axis;
            Lane straight = throughArm(j,in);
            for (Lane out : j.outgoing) {
                if (!connects(in,out,j.arms,straight)) continue;
                var move = new Movement(j.movements.size(),in,out);
                in.exits.add(move);
                out.predecessors.add(move);
                j.movements.add(move);
            }
        }
        // A fork/merge of one-way ramps has no crossing approaches to signal.
        if (j.arms>=3 && axes.size()>1 && !ramp) {
            boolean merge = j.incoming.stream().allMatch(l->l.road.oneWay()) &&
                (j.incoming.stream().filter(l->l.band==0).count()<=1 || j.outgoing.stream().filter(l->l.band==0).count()<=1);
            if (!merge) j.phases = axes.size();
        }
        j.offset = (int)(TrafficNetwork.fraction(j.node.x()*73856093L ^ j.node.z()*19349663L ^ j.node.y()*83492791L)*j.phases*PHASE_TICKS);
        for (Movement m : j.movements) {
            m.lastOverlap = new double[j.movements.size()];
            for (int i=0; i<m.index; i++) m.measureOverlap(j.movements.get(i));
        }
        for (Lane out : j.outgoing) {
            out.source = j.incoming.stream().noneMatch(in -> !in.opposite(out));
        }
    }

    private static Lane throughArm(Junction j, Lane in) {
        Lane closest = null, runnerUp = null;
        double best = Math.cos(Math.PI/6), second = -1;
        for (Lane out : j.outgoing) {
            if (out.band!=0 || in.opposite(out)) continue;
            double dot = in.inX*out.outX+in.inZ*out.outZ;
            if (dot>=best) {
                if (closest!=null) { runnerUp = closest; second = best; }
                closest = out; best = dot;
            } else if (dot>second) { runnerUp = out; second = dot; }
        }
        if (closest==null || runnerUp==null || best-second>.001) return closest;
        // At a shallow fork retain a continuous main road. A symmetric fork has two turn sides.
        if (closest.road==in.road) return closest;
        return runnerUp.road==in.road ? runnerUp : null;
    }

    private static boolean connects(Lane in, Lane out, int arms, Lane straight) {
        int fromCount = in.road.lanes(), toCount = out.road.lanes();
        var pair=in.end.divided;
        if (pair!=null && !in.endPort.equals(out.startPort)
            && (!pair.mayCross(in.endPort) || in.inX*out.outX+in.inZ*out.outZ<-.85)) return false;
        if (in.opposite(out)) return arms>=2 && in.band==0 && out.band==0;
        double cross = in.inX*out.outZ-in.inZ*out.outX;
        // A two-arm bend is a continuation. At a fork even a shallow side branch has a turn side.
        boolean through = arms<3 || straight!=null && out.section==straight.section && out.reverse==straight.reverse;
        if (!through) {
            boolean outer = (cross>0)!=in.leftHand;
            return in.band==(outer ? fromCount-1 : 0) && out.band==(outer ? toCount-1 : 0);
        }
        return toCount>fromCount ? out.band*fromCount/toCount==in.band :
            out.band==(int)((in.band+.5)*toCount/fromCount);
    }

    private void group(Junction first) {
        Group g = new Group();
        groups.add(g);
        var todo = new ArrayDeque<Junction>();
        first.group = g;
        todo.add(first);
        while (!todo.isEmpty()) {
            Junction j = todo.remove();
            for (Lane lane : j.outgoing) {
                g.lanes.add(lane);
                g.population += lane.population;
                if (lane.source) g.sources.add(lane);
                if (lane.end.group==null) { lane.end.group = g; todo.add(lane.end); }
            }
            for (Lane lane : j.incoming) {
                if (lane.start.group==null) { lane.start.group = g; todo.add(lane.start); }
            }
        }
    }
}
