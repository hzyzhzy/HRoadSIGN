package com.hzy.lupai.road;

import net.minecraft.core.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.*;
import net.minecraft.world.phys.shapes.*;
import java.util.*;
import static com.hzy.lupai.road.RoadObjDeformer.*;
import static com.hzy.lupai.road.RoadData.*;

public final class RoadGeometry {
    private record Frame(RoadCurve curve, Template t, Cell c, int tile, int count, double seat, RoadSurfaces.Section section) {
        Placement at(double z) { return vertexPlacement(curve,c,t,.5,seat,z,tile,count); }
    }
    private record Piece(BlockPos owner, BlockState state, Map<BlockPos,VoxelShape> slices, VoxelShape full, VoxelShape source, double lift) {}
    private static final Map<Level,RoadGeometry> levels = Collections.synchronizedMap(new WeakHashMap<>());
    private final Map<BlockPos,Frame> frames = new LinkedHashMap<>();
    private final Map<BlockPos,BlockPos> targets=new HashMap<>(), bases=new HashMap<>();
    public record Layer(BlockPos base,int height) {}
    private final Map<BlockPos,Layer> stacked=new HashMap<>();
    private final Map<Layer,BlockPos> slots=new HashMap<>();
    private final Map<BlockPos,Layer> pending=new HashMap<>();
    private long pendingTick=Long.MIN_VALUE;
    private final Map<BlockPos,BlockState> justPlaced=new HashMap<>();
    public static int extra(Level level,BlockPos pos) {
        var g=levels.get(level);var layer=g==null?null:g.stacked.get(pos);return layer==null?0:layer.height-1;
    }
    public static void bind(Level level,BlockPos pos,Layer layer) {
        var g=levels.get(level);if(g==null)return;
        var prior=g.stacked.get(pos);
        if(Objects.equals(prior,layer))return;
        if(prior!=null) {
            changed(level,pos);g.indexLayer(pos,prior,false);g.slots.remove(prior);g.stacked.remove(pos);g.bases.remove(pos);
        }
        if(layer==null || layer.height<2 || layer.height>level.getHeight() || !g.frames.containsKey(layer.base)
                || g.frames.containsKey(pos) || g.bases.containsKey(pos) || g.slots.containsKey(layer))return;
        g.stacked.put(pos,layer);g.slots.put(layer,pos);g.bases.put(pos,layer.base);
        g.indexLayer(pos,layer,true);changed(level,pos);
    }
    private BlockPos center(Layer layer) {
        var a=frames.get(layer.base).at(.5);
        return BlockPos.containing(a.position().add(a.up().scale(layer.height+.5)));
    }
    private void indexLayer(BlockPos pos,Layer layer,boolean add) {
        var c=center(layer);
        for(var q:BlockPos.betweenClosed(c.offset(-1,-2,-1),c.offset(1,2,1))) {
            if(add)nearby.computeIfAbsent(q.immutable(),k->new ArrayList<>()).add(pos);
            else {var list=nearby.get(q);if(list!=null){list.remove(pos);if(list.isEmpty())nearby.remove(q);}}
            merged.remove(q);
        }
    }
    public static void written(Level level,BlockPos p,BlockState state) {
        var g=levels.get(level);if(g==null)return;
        if(g.pendingTick!=level.getGameTime())return;
        var layer=g.pending.remove(p);
        if(layer!=null && !state.isAir()) {
            if(layer.height>1)bind(level,p.immutable(),layer);
            g.justPlaced.put(p.immutable(),state);
            if(level.isClientSide)com.hzy.lupai.client.road.RoadAttachmentView.predict(p.immutable(),state,layer);
        }
    }
    static Layer layer(Level level,BlockPos p) {
        var g=levels.get(level);return g==null?null:g.stacked.get(p);
    }
    public static BlockPos placement(Level level,BlockPos clicked,Direction face) {
        var g=levels.get(level);if(g==null)return null;
        var base=g.bases.get(clicked);
        if(base==null) {
            var q=face==Direction.UP?g.targets.get(clicked):null;
            if(q!=null)g.remember(level,q,new Layer(clicked.immutable(),1));
            return q;
        }
        if(!(level instanceof net.minecraft.server.level.ServerLevel sl?RoadAttachments.get(sl).matches(clicked,level.getBlockState(clicked)):RoadSurfaces.isAttached(clicked)) && !g.stacked.containsKey(clicked) && !(g.pendingTick==level.getGameTime() && g.justPlaced.get(clicked)==level.getBlockState(clicked)))return null;
        int height=1+extra(level,clicked)+face.getStepY();
        if(height<=0)return base;
        if(face.getAxis().isHorizontal()) {
            var f=g.frames.get(base);var frame=f.at(.5);var v=Vec3.atLowerCornerOf(face.getNormal());
            var local=Math.abs(v.dot(frame.right()))>Math.abs(v.dot(frame.forward()))?f.t.forward().getClockWise():f.t.forward();
            if(v.dot(local==f.t.forward()?frame.forward():frame.right())<0)local=local.getOpposite();
            var adjacent=neighbor(level,g.targets.get(base),local);
            if(adjacent==null)return clicked;
            base=g.bases.get(adjacent);
        }
        if(height==1) {
            var q=g.targets.get(base);
            if(q!=null)g.remember(level,q,new Layer(base,1));
            return q;
        }
        var layer=new Layer(base,height);var slot=g.slots.get(layer);if(slot!=null)return slot;
        var first=g.targets.get(base);if(first==null)return clicked;
        var q=first.above(height-1);
        if(!level.isInWorldBounds(q)||!level.hasChunkAt(q))return clicked;
        if(!g.frames.containsKey(q) && !g.bases.containsKey(q) && !g.claimed(level,q,layer)) {
            if(!level.getBlockState(q).canBeReplaced())return clicked;
        } else {
            var center=g.center(layer);
            BlockPos best=null;double bestDistance=Double.POSITIVE_INFINITY;
            for(var candidate:BlockPos.betweenClosed(center.offset(-1,-1,-1),center.offset(1,1,1))) {
                if(!level.isInWorldBounds(candidate) || !level.hasChunkAt(candidate) || g.frames.containsKey(candidate)
                        || g.bases.containsKey(candidate) || g.claimed(level,candidate,layer) || !level.isEmptyBlock(candidate))continue;
                double distance=candidate.distSqr(center)+.125*candidate.distSqr(q);
                if(distance<bestDistance){best=candidate.immutable();bestDistance=distance;}
            }
            if(best==null)return clicked;
            q=best;
        }
        g.remember(level,q,layer);return q;
    }
    private boolean claimed(Level level,BlockPos p,Layer layer) {
        var claim=pendingTick==level.getGameTime()?pending.get(p):null;
        return claim!=null && !claim.equals(layer);
    }
    private void remember(Level level,BlockPos q,Layer layer) {
        if(pendingTick!=level.getGameTime() || pending.size()>1024){pending.clear();justPlaced.clear();}
        pendingTick=level.getGameTime();pending.put(q.immutable(),layer);
    }
    public static BlockPos target(Level level,BlockPos p) {
        var g=levels.get(level);return g==null?null:g.targets.get(p);
    }
    public static BlockPos support(Level level,BlockPos p) {
        var g=levels.get(level);return g==null?null:g.bases.get(p);
    }
    public static Vec3 localLook(net.minecraft.world.item.context.BlockPlaceContext ctx,boolean horizontal) {
        var player=ctx.getPlayer();var g=levels.get(ctx.getLevel());
        if(player==null || g==null)return null;
        var pos=ctx.getClickedPos();var base=g.bases.get(pos);
        if(base==null && g.pending.containsKey(pos))base=g.pending.get(pos).base;
        if(base==null || !ctx.getLevel().hasChunkAt(base))return null;
        var f=g.frames.get(base);
        if(f==null || !ctx.getLevel().getBlockState(base).is(f.c.state().getBlock()))return null;
        var at=f.at(.5);var forward=f.t.forward();var right=forward.getClockWise();
        var look=horizontal?Vec3.directionFromRotation(0,player.getYRot()):player.getLookAngle();
        double z=look.dot(at.forward()),x=look.dot(at.right());
        return new Vec3(x*right.getStepX()+z*forward.getStepX(),horizontal?0:look.dot(at.up()),
                x*right.getStepZ()+z*forward.getStepZ());
    }
    public static BlockPos neighbor(Level level,BlockPos pos,Direction direction) {
        var g=levels.get(level);if(g==null)return null;
        var base=g.bases.get(pos);if(base==null)return null;
        var f=g.frames.get(base);if(f==null)return null;
        Direction forward=f.t.forward();
        int x=f.c.x()+(int)along(forward.getClockWise(),direction.getStepX(),direction.getStepZ());
        int z=f.tile*f.t.length()+f.c.z()+(int)along(forward,direction.getStepX(),direction.getStepZ());
        var q=f.section.carriers().get(BlockPos.asLong(x,f.c.y(),z));
        return q==null?null:g.targets.get(q);
    }
    public record LampRow(List<BlockPos> positions, Direction facing) {}
    private final Map<RoadSurfaces.Section,Segment> roads = new IdentityHashMap<>();
    private final Map<Segment,Frame> roadFrames = new HashMap<>();

    private Frame continuation(Frame frame, int sign) {
        Segment segment = roads.get(frame.section);
        if (segment == null) return null;
        BlockPos end = sign > 0 ? segment.b() : segment.a();
        Frame next = null;
        for (var e : roadFrames.entrySet()) {
            Segment s = e.getKey();
            if (!(sign > 0 ? s.a() : s.b()).equals(end)) continue;
            if (next != null || !s.template().equals(segment.template())) return null;
            next = e.getValue();
        }
        return next;
    }

    public static LampRow lamps(Level level, BlockPos anchor, Direction travel, Direction facing, int spacing, int limit) {
        if (level instanceof net.minecraft.server.level.ServerLevel server) RoadSurfaces.current(server);
        var g = levels.get(level);
        var empty = new LampRow(List.of(), facing);
        if (g == null) return RoadSurfaces.originalState(level,anchor.below()) == null ? null : empty;
        BlockPos start = g.frames.containsKey(anchor) ? anchor : g.bases.get(anchor);
        if (start == null && g.frames.containsKey(anchor.below())) start = anchor.below();
        Frame f = g.frames.get(start);
        if (f == null) return RoadSurfaces.originalState(level,anchor.below()) == null ? null : empty;
        var tangent = f.at(.5).forward();
        int sign = tangent.x * travel.getStepX() + tangent.z * travel.getStepZ() < 0 ? -1 : 1;
        Direction local = sign > 0 ? f.t.forward() : f.t.forward().getOpposite();
        int turns = Math.floorMod(facing.get2DDataValue() - travel.get2DDataValue(), 4);
        Direction head = Direction.from2DDataValue(local.get2DDataValue() + turns);
        int x = f.c.x(), y = f.c.y(), length = f.t.length();
        double step = f.curve.length() / (f.count * length);
        double station = (f.tile * length + f.c.z() + .5) * step;
        Set<BlockPos> result = new LinkedHashSet<>();
        Set<RoadSurfaces.Section> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        seen.add(f.section);
        for (int i = 0; i < limit; i++, station += sign * spacing) {
            while (station < 0 || station >= f.curve.length()) {
                if (sign > 0) station -= f.curve.length();
                f = g.continuation(f,sign);
                if (f == null || !seen.add(f.section)) return new LampRow(List.copyOf(result),head);
                if (sign < 0) station += f.curve.length();
                step = f.curve.length() / (f.count * length);
            }
            var base = f.section.carriers().get(BlockPos.asLong(x,y,(int)Math.floor(station / step)));
            var support = g.frames.get(base);
            if (support == null || support.section != f.section || !level.isLoaded(base)
                    || !level.getBlockState(base).is(support.c.state().getBlock())) break;
            var pos = g.targets.get(base);
            if (pos == null || !level.isLoaded(pos) || !level.isEmptyBlock(pos) || !result.add(pos)) break;
        }
        return new LampRow(List.copyOf(result),head);
    }
    private void reserve(BlockPos p,BlockPos q) {targets.put(p,q);bases.put(q,p);}

    private final Map<BlockPos,List<BlockPos>> nearby = new HashMap<>();
    private final Map<BlockPos,Piece> physics = new HashMap<>(), outlines = new HashMap<>();
    private final Map<BlockPos,VoxelShape> merged = new HashMap<>();
    static void clear(Level level) { levels.remove(level); }
    static void install(Level level, Snapshot data, RoadSurfaces.Index index) {
        RoadGeometry g = new RoadGeometry();
        Map<String,Template> templates = new HashMap<>();
        for (var t:data.templates()) templates.put(t.name(),t);
        var shared=joints(data);
        index.sections().forEach((s,section)->{
            if (!s.singleCells()) return;
            var t=templates.get(s.template());var curve=fitted(s,shared);int count=tiles(curve,t);
            var view=new RoadTemplateView(t);
            for(var c:t.cells()) {
                if(c.state()==null || c.state().isAir()) continue;
                double seat=view.supportOffset(c);
                for(int i=0;i<count;i++) {
                    var p=section.carriers().get(BlockPos.asLong(c.x(),c.y(),c.z()+i*t.length()));
                    if(p==null) continue;
                    var f=new Frame(curve,t,c,i,count,seat,section);
                    g.frames.put(p,f);
                    if (g.roadFrames.putIfAbsent(s,f)==null) g.roads.put(section,s);
                    var center=BlockPos.containing(f.at(.5).position().add(f.at(.5).up().scale(.5)));
                    for(var q:BlockPos.betweenClosed(center.offset(-1,-1,-1),center.offset(1,2,1)))
                        g.nearby.computeIfAbsent(q.immutable(),k->new ArrayList<>()).add(p);
                }
            }
        });
        for(var p:g.frames.keySet()) if(!index.originals().containsKey(p.above())) g.reserve(p,p.above());
        for(var e:g.frames.entrySet()) {
            var p=e.getKey(); var f=e.getValue();
            if(g.targets.containsKey(p)) continue;
            var upper=f.section;
            if(upper!=null && upper.carriers().containsKey(BlockPos.asLong(f.c.x(),f.c.y()+1,f.tile*f.t.length()+f.c.z()))) continue;
            var at=f.at(.5);var wanted=at.position().add(at.up().scale(1.5));
            double best=4.01;BlockPos slot=null;
            for(var q:BlockPos.betweenClosed(p.offset(-1,1,-1),p.offset(1,3,1))) {
                double d=q.distToCenterSqr(wanted);
                if(d<best && !index.originals().containsKey(q) && !g.bases.containsKey(q)) {slot=q.immutable();best=d;}
            }
            if(slot!=null) g.reserve(p,slot);
        }
        if(g.frames.isEmpty()) levels.remove(level); else {
            levels.put(level,g);
            if(level instanceof net.minecraft.server.level.ServerLevel sl)RoadAttachments.get(sl).restore(sl);
        }
    }
    public static void changed(Level level,BlockPos p) {
        var g=levels.get(level); if(g==null) return;
        var f=g.frames.get(p); if(f==null) f=g.frames.get(g.bases.get(p));
        if(f==null) return;
        g.physics.remove(p);g.outlines.remove(p);g.physics.remove(g.targets.get(p));g.outlines.remove(g.targets.get(p));
        var center=g.stacked.containsKey(p)?g.center(g.stacked.get(p)):BlockPos.containing(f.at(.5).position());
        for(var q:BlockPos.betweenClosed(center.offset(-2,-2,-2),center.offset(2,3,2))) g.merged.remove(q);
    }
    private static final ThreadLocal<Boolean> busy=ThreadLocal.withInitial(()->false);
    private static boolean solid(Level level,Frame f,int x,int y,int station) {
        if(station<0 || station>=f.count*f.t.length())return false;
        var q=f.section.carriers().get(BlockPos.asLong(x,y,station));
        return q!=null && level.hasChunkAt(q) && level.getBlockState(q).isSolidRender(level,q);
    }
    private Piece piece(Level level,BlockPos owner,boolean outline) {
        if(!level.hasChunkAt(owner)) return null;
        var state=level.getBlockState(owner); if(state.isAir()) return null;
        var f=frames.get(owner);
        if(f!=null && !state.is(f.c.state().getBlock())) f=null;
        boolean added=f==null;
        if(added) {
            if(!(level instanceof net.minecraft.server.level.ServerLevel sl ? RoadAttachments.get(sl).matches(owner,state) : RoadSurfaces.isAttached(owner))) return null;
            f=frames.get(bases.get(owner));if(f==null) return null;
        }
        var cache=outline?outlines:physics;var prev=cache.get(owner);
        if(prev!=null && prev.state==state && !state.hasBlockEntity()) return prev;
        double lift=0;
        if(added) {
            var base=level.getBlockState(bases.get(owner));
            lift=base.getCollisionShape(level,bases.get(owner)).max(Direction.Axis.Y,.5,.5);
            if(!Double.isFinite(lift)) return null;
            lift+=extra(level,owner);
        }
        var raw=outline?state.getShape(level,owner):state.getCollisionShape(level,owner);
        // 带方块实体的轮廓仍需逐次询问；形状和支撑未变时才省去体素化。
        if (outline && prev != null && prev.state == state && prev.source == raw && prev.lift == lift) return prev;
        int station=f.tile*f.t.length()+f.c.z();
        // 顶板下缘向外取整会吃掉斜向通道的头部净空；墙体保持全厚。
        boolean roof=!outline && !added && f.c.y()>=3 && raw==Shapes.block()
                && !solid(level,f,f.c.x(),f.c.y()-1,station);
        var masks=new HashMap<BlockPos,long[]>();
        Direction forward=f.t.forward(), right=forward.getClockWise();
        int n=RoadSurfaces.N;
        for(var b:raw.toAabbs()) {
            double x=along(right,b.getCenter().x-.5,b.getCenter().z-.5);
            double z=along(forward,b.getCenter().x-.5,b.getCenter().z-.5)+.5;
            double w=right.getAxis()==Direction.Axis.X?b.getXsize():b.getZsize();
            double d=forward.getAxis()==Direction.Axis.X?b.getXsize():b.getZsize();
            int nx=Math.max(1,(int)Math.ceil(w*n*1.5)),ny=Math.max(1,(int)Math.ceil(b.getYsize()*n*1.5)),nz=Math.max(1,(int)Math.ceil(d*n*1.5));
            if(nx>96||ny>96||nz>96) continue;
            if ((f.curve.extendA && station==0) || (f.curve.extendB && station==f.count*f.t.length()-1)) nz*=3;
            for(int k=0;k<nz;k++) {
                var a=f.at(z+((k+.5)/nz-.5)*d);
                for(int i=0;i<nx;i++) {
                    double side=x+((i+.5)/nx-.5)*w;
                    var v=a.position().add(a.right().scale(side));
                    for(int j=roof?1:0;j<ny;j++) {
                        var pt=v.add(a.up().scale(lift+b.minY+(j+.5)*b.getYsize()/ny));
                        var q=BlockPos.containing(pt);
                        int ix=(int)((pt.x-q.getX())*n),iy=(int)((pt.y-q.getY())*n),iz=(int)((pt.z-q.getZ())*n);
                        masks.computeIfAbsent(q,k0->new long[n])[iz]|=1L<<(ix+n*iy);
                    }
                }
            }
        }
        Map<BlockPos,VoxelShape> slices=new HashMap<>(); VoxelShape full=Shapes.empty();
        for(var e:masks.entrySet()) {
            var shape=new RoadSmoothShape(e.getValue());slices.put(e.getKey(),shape);
            if(outline) {var delta=e.getKey().subtract(owner);full=Shapes.joinUnoptimized(full,shape.move(delta.getX(),delta.getY(),delta.getZ()),BooleanOp.OR);}
        }
        var result=new Piece(owner,state,slices,full,outline ? raw : null,lift);cache.put(owner,result);return result;
    }
    public static BlockHitResult pick(BlockGetter world, ClipContext context, BlockHitResult original) {
        if (!(world instanceof Level level) || busy.get() || level instanceof net.minecraft.server.level.ServerLevel server && !server.getServer().isSameThread()) return original;
        var g=levels.get(level); if(g==null) return original;
        Vec3 from=context.getFrom(), to=context.getTo();
        if(from.distanceToSqr(to)>256*256) return original;
        busy.set(true);
        try {
            var seen=new HashSet<BlockPos>();
            BlockHitResult[] best={original};
            BlockGetter.traverseBlocks(from,to,context,(ctx,q)->{
                var possible=g.nearby.get(q);
                if(possible==null) return null;
                for(var base:possible) for(int h=0;h<=1;h++) {
                    var p=h==0?base:g.targets.get(base);if(p==null) continue;
                    if(!seen.add(p) || !level.hasChunkAt(p)) continue;
                    var state=level.getBlockState(p);
                    if(state.isAir()) continue;
                    var raw=ctx.getBlockShape(state,level,p);
                    if(raw.isEmpty()) continue;
                    var piece=g.piece(level,p,true); if(piece==null) continue;
                    if (piece.full.isEmpty()) continue;
                    var bounds=piece.full.bounds().move(p).inflate(1e-6);
                    if (!bounds.contains(from) && bounds.clip(from,to).isEmpty()) continue;
                    var hit=piece.full.clip(from,to,p);
                    if(hit!=null && (best[0].getType()==HitResult.Type.MISS || hit.getLocation().distanceToSqr(from)<best[0].getLocation().distanceToSqr(from))) best[0]=hit;
                }
                return null;
            },ctx->null);
            return best[0];
        } finally {busy.set(false);}
    }
    public static boolean vehicleAir(Level level, BlockPos pos) {
        if (!level.isEmptyBlock(pos)) return false;
        var g = levels.get(level);
        return g == null || !g.nearby.containsKey(pos) || level.getBlockState(pos).getCollisionShape(level,pos,net.minecraft.world.phys.shapes.CollisionContext.empty()).isEmpty();
    }

    public static VoxelShape vehicleShape(BlockState state, BlockGetter level, BlockPos pos, net.minecraft.world.phys.AABB box) {
        var g = levels.get(level);
        if (g == null || !g.nearby.containsKey(pos)) return state.getCollisionShape(level,pos);
        var shape = state.getCollisionShape(level,pos,net.minecraft.world.phys.shapes.CollisionContext.empty());
        if (box == null || !(shape instanceof RoadSmoothShape road)) return shape;
        return road.contact(box.move(-pos.getX(),-pos.getY(),-pos.getZ()));
    }

    public static VoxelShape shape(BlockGetter world,BlockPos p,BlockState state,boolean outline,VoxelShape original) {
        if(!(world instanceof Level level) || busy.get() || level instanceof net.minecraft.server.level.ServerLevel server && !server.getServer().isSameThread()) return null;
        var g=levels.get(level); if(g==null) return null;
        var candidates=g.nearby.get(p);
        var f=g.frames.get(p);
        boolean own=f!=null && state.is(f.c.state().getBlock()) || g.bases.containsKey(p) && (level instanceof net.minecraft.server.level.ServerLevel sl ? RoadAttachments.get(sl).matches(p,state) : RoadSurfaces.isAttached(p));
        if(outline && !own || !own && candidates==null) return null;
        busy.set(true);
        try {
            if(outline) {var piece=g.piece(level,p.immutable(),true);return piece==null?null:piece.full;}
            var result=g.merged.get(p);
            if(result==null) {
                long[] bits=new long[8];boolean any=false;
                if(candidates!=null) for(var base:candidates) for(int h=0;h<=1;h++) {
                    var owner=h==0?base:g.targets.get(base);if(owner==null) continue;
                    if(h==1 && g.frames.containsKey(owner)) continue;
                    var piece=g.piece(level,owner,false);if(piece==null) continue;
                    if(piece.slices.get(p) instanceof RoadSmoothShape shape) {shape.accumulate(bits);any=true;}
                }
                result=any?new RoadSmoothShape(bits):Shapes.empty();g.merged.put(p.immutable(),result);
            }
            if(own || original.isEmpty()) return result;
            return result.isEmpty()?null:Shapes.or(original,result);
        } finally {busy.set(false);}
    }
}
