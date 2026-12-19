package heishan.traffic;

import java.util.*;
import static heishan.traffic.TrafficLanes.*;
import static heishan.traffic.TrafficNetwork.Point;

/** Client-side vehicles retain their identity, model and occupants across lane changes at junctions. */
final class TrafficSimulation {
    static final double STEP = .05;
    private static final double ACCELERATION = 2.8, BRAKING = 3.5, GAP = 1.8;
    private static final double BRAKE_RESPONSE = -Math.expm1(-STEP/.35);
    static final int DEFAULT_SETBACK_HALF_BLOCKS = 6;
    private static final int QUEUE_LIMIT = 4;
    private static final int MAX_CARS = 8192;
    private static final long SEQUENCE = 0x9e3779b97f4a7c15L;

    static final class Car {
        final long id;
        final TrafficVehicle vehicle;
        final boolean warm;
        final MillenniumCollision.Length size;
        final TrafficPath.Pose previous = new TrafficPath.Pose(), current = new TrafficPath.Pose(), render = new TrafficPath.Pose();
        Lane lane;
        Movement next;
        boolean turning, committed, removed, held;
        double position, travelled, speed, brake, frontGap, leaderSpeed;
        double obstacleLimit = Double.POSITIVE_INFINITY, obstacleUntil;
        long decisions;
        double greenWait;
        float strength = 1;

        Car(long id, TrafficVehicle vehicle, Lane lane, double position) {
            this.id = id;
            this.vehicle = vehicle;
            this.lane = lane;
            this.position = position;
            this.warm = TrafficNetwork.fraction(id ^ 0xd1b54a32d192ed03L)<.5;
            size = MillenniumCollision.length(vehicle);
            selectExit();
            lane.path.sample(position,current);
            blend(current,current,1,previous);
            blend(current,current,1,render);
        }

        private void selectExit() {
            next = lane.choose(vehicle,TrafficNetwork.fraction(id+(++decisions)*SEQUENCE));
            turning = false;
            committed = false;
        }

        double progress() { return turning ? lane.path.length+position : position; }
        boolean sink() { return next==null && lane.end.arms==1; }
        void obstacle(double speedLimit, double now) {
            obstacleLimit = speedLimit;
            obstacleUntil = now+.25;
        }
    }

    record Reservation(Car car, Movement move, double tailClearsAt) {
        boolean blocks(Movement other) {
            if (move==other || car.removed) return false;
            double overlap = move.lastOverlap[other.index];
            return overlap>=0 && car.travelled<tailClearsAt-(move.path.length-overlap);
        }
    }

    final TrafficLanes graph;
    final List<Car> cars = new ArrayList<>();
    double stopSetback = DEFAULT_SETBACK_HALF_BLOCKS*.5;
    private long sequence;

    double stopPosition(Car car) {
        Lane lane = car.lane;
        double setback = lane.end.arms>=3 ? stopSetback : .35;
        return Math.max(0,lane.path.length-car.size.front()-setback);
    }

    private double last = Double.NaN, density = -1, acc, nextSupply;

    TrafficSimulation(TrafficLanes graph) { this.graph = graph; }

    void advance(double now, long worldTick, double scale, Point camera) {
        double dt = Double.isNaN(last) ? 0 : Math.max(0,Math.min(.1,now-last));
        last = now;
        if (scale<=0) return;
        if (scale!=density) {
            setPopulation(scale);
            density = scale;
        }
        acc += dt;
        while (acc+1e-9>=STEP) {
            acc = Math.max(0,acc-STEP);
            step(now-acc,worldTick);
        }
        if (now>=nextSupply) {
            replenish(camera);
            nextSupply = now+.5;
        }
        double fraction = acc/STEP;
        for (Car car : cars) blend(car.previous,car.current,fraction,car.render);
    }

    private static void blend(TrafficPath.Pose a, TrafficPath.Pose b, double t, TrafficPath.Pose dst) {
        dst.x = a.x+(b.x-a.x)*t;
        dst.y = a.y+(b.y-a.y)*t;
        dst.z = a.z+(b.z-a.z)*t;
        double dx = a.fx+(b.fx-a.fx)*t, dz = a.fz+(b.fz-a.fz)*t;
        double n = Math.max(.00001,Math.hypot(dx,dz));
        dst.fx = dx/n;
        dst.fz = dz/n;
        dst.slope = a.slope+(b.slope-a.slope)*t;
    }

    private void setPopulation(double scale) {
        double requested = 0;
        for (Group g : graph.groups) requested += Math.max(1,g.population*scale);
        double factor = Math.min(1,MAX_CARS/Math.max(1,requested)), carry = .5;
        for (Group g : graph.groups) {
            carry += Math.max(1,g.population*scale)*factor;
            g.target = (int)carry;
            carry -= g.target;
        }
        // Changes to density keep the vehicles that still fit the requested population.
        for (int i=cars.size()-1; i>=0; i--) {
            Car car = cars.get(i);
            Group g = car.lane.start.group;
            if (g.count>g.target && !car.held) { retire(car); cars.remove(i); }
        }
        for (Group g : graph.groups) {
            int missing = g.target-g.count;
            if (missing<=0) continue;
            double part = .5;
            for (Lane lane : g.lanes) {
                part += missing*lane.population/g.population;
                int number = Math.min(4096,(int)part);
                part -= (int)part;
                for (int i=0; i<number; i++) {
                    double f = (i+.18+.64*TrafficNetwork.fraction(sequence+SEQUENCE))/number;
                    spawn(lane,lane.path.length*f,false);
                }
            }
        }
    }

    private void replenish(Point camera) {
        for (Group g : graph.groups) {
            int missing = Math.min(12,g.target-g.count);
            if (missing<=0) continue;
            boolean boundary = !g.sources.isEmpty();
            var candidates = boundary ? g.sources : g.lanes;
            int start = (int)(random()*candidates.size());
            for (int i=0; i<candidates.size() && missing>0; i++) {
                Lane lane = candidates.get((start+i)%candidates.size());
                double s = boundary ? 0 : lane.path.length*(.25+.5*random());
                if (!boundary) {
                    var pose = new TrafficPath.Pose();
                    lane.path.sample(s,pose);
                    if (Math.hypot(pose.x-camera.x(),pose.z-camera.z())<96 || lane.path.length<20) continue;
                }
                if (spawn(lane,s,true)) missing--;
            }
        }
    }

    private double random() { return TrafficNetwork.fraction(sequence+=SEQUENCE); }

    private boolean spawn(Lane lane, double position, boolean entering) {
        if (lane.queued>=QUEUE_LIMIT) return false;
        double choice = random();
        var pool = lane.road.pool();
        TrafficVehicle vehicle = pool.isEmpty() ? CustomVehicles.select(TrafficVehicle.street(choice),random())
                                                : pool.get((int)(choice*pool.size()));
        if (!lane.usableBy(vehicle)) return false;
        var car = new Car(sequence,vehicle,lane,position);
        if (car.next==null && !car.sink()) return false;
        // An initial snapshot may already contain a red-light queue. Keep noses before its stop line.
        position = Math.min(position,stopPosition(car));
        int index = 0;
        while (index<lane.cars.size() && lane.cars.get(index).progress()<position) index++;
        double ahead = Double.POSITIVE_INFINITY;
        if (index<lane.cars.size()) {
            Car leader = lane.cars.get(index);
            ahead = leader.progress()-position-car.size.front()-leader.size.rear();
            if (ahead<GAP) return false;
        }
        if (index>0) {
            Car behind = lane.cars.get(index-1);
            if (position-behind.progress()-car.size.rear()-behind.size.front()<GAP+behind.speed*.7) return false;
        }
        car.position = position;
        car.speed = Math.min(lane.speed,safeSpeed(ahead,0,GAP));
        if (car.next!=null)
            car.speed = Math.min(car.speed,safeSpeed(stopPosition(car)-position,0,0));
        if (entering) car.strength = 0;
        lane.path.sample(position,car.current);
        blend(car.current,car.current,1,car.previous);
        blend(car.current,car.current,1,car.render);
        lane.cars.add(index,car);
        lane.start.group.count++;
        cars.add(car);
        return true;
    }

    private void step(double now, long worldTick) {
        // Snapshot the ordered occupants once. Transfers later in this step cannot make a follower overtake.
        for (Lane lane : graph.lanes) {
            lane.queued = 0;
            Car leader = null;
            for (int i=lane.cars.size()-1; i>=0; i--) {
                Car car = lane.cars.get(i);
                if (!car.turning && car.speed<2 && lane.end.arms>=3) lane.queued++;
                car.frontGap = leader==null ? Double.POSITIVE_INFINITY :
                    leader.progress()-car.progress()-leader.size.rear()-car.size.front();
                car.leaderSpeed = leader==null ? 0 : leader.speed;
                leader = car;
            }
        }
        for (Car car : cars) {
            blend(car.current,car.current,1,car.previous);
            if (!car.held) drive(car,now,worldTick);
        }
        cars.removeIf(car->car.removed);
    }

    private static double safeSpeed(double distance, double frontSpeed, double margin) {
        // Stopping distance plus a time headway, including the leader's own braking distance.
        double room = Math.max(0,distance-margin);
        double reaction = BRAKING*.65;
        return Math.max(0,Math.sqrt(reaction*reaction+frontSpeed*frontSpeed+2*BRAKING*room)-reaction);
    }

    private void drive(Car car, double now, long worldTick) {
        Lane lane = car.lane;
        Movement move = car.next;
        double desired = car.turning ? move.speed : lane.speed;
        double room = Math.max(0,car.frontGap-GAP);
        desired = Math.min(desired,safeSpeed(car.frontGap,car.leaderSpeed,GAP));
        if (now<=car.obstacleUntil) desired = Math.min(desired,car.obstacleLimit);
        if (!car.turning && move!=null) {
            double remaining = lane.path.length-car.position;
            double stop = stopPosition(car)-car.position;
            desired = Math.min(desired,Math.sqrt(move.speed*move.speed+2*BRAKING*Math.max(0,stop)));
            if (!car.committed && stop < lane.speed*lane.speed/(2*BRAKING)+lane.speed+8) {
                boolean clear = canEnter(car,move,worldTick,stop);
                if (!clear && stop<.5 && car.speed<1 && lane.queued>=2
                    && lane.end.signal(worldTick,lane.axis)==Signal.GREEN) {
                    car.greenWait += STEP;
                } else car.greenWait = 0;
                if (car.greenWait>=2) {
                    car.greenWait = 0;
                    Movement best = null;
                    for (Movement alternative : lane.exits) {
                        if (alternative!=move && !alternative.uturn && alternative.usableBy(car.vehicle)
                            && (best==null || alternative.preference()>best.preference())
                            && canEnter(car,alternative,worldTick,stop)) best = alternative;
                    }
                    if (best!=null) { car.next = move = best; clear = true; }
                }
                if (!clear) {
                    room = Math.min(room,Math.max(0,stop));
                    desired = Math.min(desired,safeSpeed(stop,0,0));
                } else if (stop<=car.speed*STEP+.08 && room>0 && desired>0) {
                    car.committed = true;
                    lane.end.crossing.add(new Reservation(car,move,car.travelled+remaining+move.path.length+car.size.rear()+.4));
                }
            }
        } else if (car.turning) {
            // A queue may form after entry, before the rear of this car clears the junction.
            Car first = firstOther(move.to,car);
            if (first!=null) {
                double gap = move.path.length-car.position+first.progress()-first.size.rear()-car.size.front();
                room = Math.min(room,Math.max(0,gap-GAP));
                desired = Math.min(desired,safeSpeed(gap,first.speed,GAP));
            }
        } else if (!car.sink()) {
            double stop = Math.max(0,stopPosition(car)-car.position);
            room = Math.min(room,stop);
            desired = Math.min(desired,safeSpeed(stop,0,0));
        }

        double wantedBrake = Math.min(6,Math.max(0,(car.speed-desired)/.35));
        car.brake += (wantedBrake-car.brake)*BRAKE_RESPONSE;
        double nextSpeed = desired<car.speed ? Math.max(desired,car.speed-car.brake*STEP)
                                             : Math.min(desired,car.speed+ACCELERATION*STEP);
        double step = Math.min(room,(nextSpeed+car.speed)*.5*STEP);
        car.speed = Math.min(nextSpeed,step/STEP+.5*ACCELERATION*STEP);
        if (step<.00001 && desired<.005) car.speed = 0;
        move(car,step);
        if (car.removed) return;
        (car.turning ? car.next.path : car.lane.path).sample(car.position,car.current);
        car.strength = Math.min(1,car.strength+(float)(STEP*1.7));
        if (car.sink()) car.strength = (float)Math.min(car.strength,(car.lane.path.length-car.position)/Math.max(2,car.speed*.65));
    }

    private static Car firstOther(Lane lane, Car car) {
        for (Car first : lane.cars) if (first!=car) return first;
        return null;
    }

    private static boolean canEnter(Car car, Movement move, long worldTick, double stop) {
        Junction j = move.from.end;
        Signal signal = j.signal(worldTick,move.from.axis);
        if (signal==Signal.RED || signal==Signal.AMBER && stop>car.speed*car.speed/(2*BRAKING)) return false;
        double promised = 0;
        for (int i=j.crossing.size()-1; i>=0; i--) {
            Reservation occupied = j.crossing.get(i);
            Car other = occupied.car;
            if (other.removed || other.travelled>=occupied.tailClearsAt) j.crossing.remove(i);
            else if (other!=car) {
                if (occupied.blocks(move)) return false;
                if (occupied.move.to==move.to && other.committed && other.lane==occupied.move.from && other.next==occupied.move)
                    promised += other.size.front()+other.size.rear()+GAP;
            }
        }
        Car first = firstOther(move.to,car);
        if (move.to.queued>=QUEUE_LIMIT) return false;
        double available = first==null ? move.to.path.length : first.progress()-first.size.rear();
        // A short empty link can carry one long vehicle through. Never promise the same space twice.
        if (first==null && promised==0) return true;
        return available-promised>=car.size.front()+car.size.rear()+GAP;
    }

    private void move(Car car, double blocks) {
        while (blocks>0) {
            double length = car.turning ? car.next.path.length : car.lane.path.length;
            double travel = Math.min(blocks,Math.max(0,length-car.position));
            car.travelled += travel;
            car.position += travel;
            blocks -= travel;
            if (car.position<length) return;
            if (car.turning) {
                car.lane.cars.remove(car);
                car.lane = car.next.to;
                car.position = 0;
                car.lane.cars.add(0,car);
                car.selectExit();
            } else if (car.committed) {
                car.turning = true;
                car.position = 0;
            } else {
                // Never recycle an identity at an intersection. Only the physical network boundary is a sink.
                if (car.sink()) retire(car);
                else car.speed = 0;
                return;
            }
        }
    }

    void hold(long id, boolean held, boolean replace) {
        for (int i=0; i<cars.size(); i++) {
            Car car = cars.get(i);
            if (car.id!=id) continue;
            car.held = held;
            if (replace) { retire(car); cars.remove(i); }
            else if (held) {
                car.speed = 0;
                blend(car.render,car.render,1,car.current);
                blend(car.render,car.render,1,car.previous);
            }
            return;
        }
    }

    private static void retire(Car car) {
        car.removed = true;
        car.lane.cars.remove(car);
        car.lane.start.group.count--;
    }
}
