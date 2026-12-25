package com.hzy.lupai.client.road;

import com.hzy.lupai.road.*;
import com.hzy.lupai.road.RoadData.*;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import java.util.*;

public final class RoadAttachmentView {
    private static final Map<BlockPos,RoadGeometry.Layer> layers=new HashMap<>();
    private static final Map<BlockPos, Block> placed = new HashMap<>();
    private static volatile Map<BlockPos, Mount> mounts = Map.of();
    record Mount(BlockPos pos, Block block, Segment segment, Cell base, int tile, int count,
                 RoadCurve curve, Template template, double height, boolean added) {}
    private static final Map<BlockPos, Mount> supports = new HashMap<>();
    private static final Map<BlockPos, Mount> dynamic = new HashMap<>();
    private static final Map<Segment,List<Mount>> groups = new HashMap<>();
    private static final Map<Template,RoadTemplateView> views = new IdentityHashMap<>();
    static void clear() { predicted.clear();layers.clear();supports.clear(); dynamic.clear(); groups.clear(); views.clear(); placed.clear(); mounts = Map.of(); RoadSurfaces.attached(Map.of()); }
    private static final Set<BlockPos> predicted=new HashSet<>();
    public static void predict(BlockPos pos,BlockState state,RoadGeometry.Layer layer) {
        if(!supports.containsKey(layer.base()) || !Minecraft.getInstance().isSameThread())return;
        predicted.add(pos);placed.put(pos,state.getBlock());
        if(layer.height()>1)layers.put(pos,layer);
        update();
    }
    public static void rollback(BlockPos pos,BlockState state) {
        if(!predicted.contains(pos) || state.is(placed.get(pos)))return;
        predicted.remove(pos);placed.remove(pos);layers.remove(pos);
        RoadGeometry.bind(Minecraft.getInstance().level,pos,null);update();
    }
    public static void receive(CompoundTag tag, boolean full) {
        var level=Minecraft.getInstance().level;if(level==null)return;
        if (full) {
            for(var p:layers.keySet())RoadGeometry.bind(level,p,null);
            predicted.clear();layers.clear();placed.clear();
        }
        for(long raw:tag.getLongArray("remove")) {
            var p=BlockPos.of(raw);predicted.remove(p);layers.remove(p);RoadGeometry.bind(level,p,null);
        }
        var incoming=RoadAttachments.readLayers(tag);layers.putAll(incoming);
        incoming.forEach((p,layer)->RoadGeometry.bind(level,p,layer));
        for (String name : tag.getAllKeys()) {
            if(name.equals("layers"))continue;
            if (name.equals("remove")) { for (long p : tag.getLongArray(name)) placed.remove(BlockPos.of(p)); continue; }
            var id = net.minecraft.resources.ResourceLocation.tryParse(name);
            if (id != null) BuiltInRegistries.BLOCK.getOptional(id).ifPresent(b -> {
                for (long p : tag.getLongArray(name)) {var pos=BlockPos.of(p);predicted.remove(pos);placed.put(pos,b);}
            });
        }
        update();
    }
    static void rebuild() {
        var level = Minecraft.getInstance().level;
        if (level == null) return;
        layers.forEach((p,layer)->RoadGeometry.bind(level,p,layer));
        supports.clear(); dynamic.clear(); views.clear();
        var shared=RoadObjDeformer.joints(RoadClient.dataOf());
        for (Segment s : RoadClient.dataOf().segments()) {
            Template t = RoadClient.template(s.template());
            if (t == null) continue;
            var curve = RoadObjDeformer.fitted(s,shared);
            int count = RoadObjDeformer.tiles(curve, t);
            views.put(t,new RoadTemplateView(t));
            for (Cell c : t.cells()) {
                var state = c.state();
                if (state.isAir()) continue;
                for (int i = 0; i < count; i++) {
                    var p = RoadSurfaces.clientCarrier(s, curve, c, t, i, count);
                    if (p == null) continue;
                    var expected = RoadSurfaces.originalState(level, p);
                    if (expected == null || !expected.is(state.getBlock())) continue;
                    var m = new Mount(p, state.getBlock(), s, c, i, count, curve, t, 0, false);
                    supports.putIfAbsent(p,m);
                    if (state.hasBlockEntity()) dynamic.putIfAbsent(p,m);
                }
            }
        }
        update();
    }
    private static void update() {
        var level = Minecraft.getInstance().level;
        if (level == null) return;
        Map<BlockPos, Mount> next = new HashMap<>(dynamic);
        Map<BlockPos, Block> hidden = new HashMap<>();
        groups.clear();
        placed.forEach((top, b) -> {
            var base=RoadGeometry.support(level,top);
            var m = supports.get(base==null?top.below():base);
            if (m == null) return;
            var view = views.get(m.template);
            var c = m.base;
            double h = c.state().getCollisionShape(view, view.pos(c)).max(Direction.Axis.Y, .5, .5);
            if (!Double.isFinite(h)) return;
            var mount = new Mount(top, b, m.segment, c, m.tile, m.count, m.curve, m.template, h + view.supportOffset(c) + RoadGeometry.extra(level,top), true);
            next.put(top,mount);
            groups.computeIfAbsent(m.segment, k -> new ArrayList<>()).add(mount);
            hidden.put(top,b);
        });
        var old = mounts;
        mounts = Map.copyOf(next);
        RoadSurfaces.attached(Map.copyOf(hidden));
        Set<BlockPos> changed = new HashSet<>(old.keySet());
        changed.addAll(next.keySet());
        Set<SectionPos> sections = new HashSet<>();
        for (var p : changed) {
            var a = old.get(p); var b = next.get(p);
            if ((a == null || !a.added) && (b == null || !b.added)) continue;
            if (a != null && b != null && a.block == b.block && a.segment.equals(b.segment) && a.base.equals(b.base) && a.tile == b.tile && a.height==b.height) continue;
            com.hzy.lupai.road.RoadGeometry.changed(level,p);
            sections.add(SectionPos.of(p));
            RoadSurfaceRenderer.attachmentChanged(a);
            RoadSurfaceRenderer.attachmentChanged(b);
        }
        for (var section : sections) level.setSectionDirtyWithNeighbors(section.x(),section.y(),section.z());
    }
    private static final class Reach {
        static final java.lang.reflect.Method method=find();
        private static java.lang.reflect.Method find() {
            try { return Class.forName("nl.requios.effortlessbuilding.capability.CapabilityHandler").getMethod("getPlacementReach",net.minecraft.world.entity.player.Player.class,boolean.class); }
            catch(ReflectiveOperationException ex) { return null; }
        }
    }
    public static net.minecraft.world.phys.BlockHitResult farHit(net.minecraft.world.entity.player.Player player) {
        if(Reach.method==null)return null;
        try {
            int distance=(Integer)Reach.method.invoke(null,player,false);
            return player.pick(distance,1f,false) instanceof net.minecraft.world.phys.BlockHitResult hit?hit:null;
        } catch(ReflectiveOperationException ex) {return null;}
    }
    public static List<BlockPos> line(BlockPos start, BlockPos end) {
        var level = Minecraft.getInstance().level;
        if(level==null)return null;
        Mount a = supports.get(start);
        int lift = 0;
        if (a == null) { a = supports.get(RoadGeometry.support(level,start)); lift = 1; }
        if (a == null || !a.segment.singleCells()) return null;
        Mount b = supports.get(lift==0?end:RoadGeometry.support(level,end));
        if (b == null || !a.segment.equals(b.segment)) return null;
        int length = a.template.length();
        int z = a.tile * length + a.base.z(), last = b.tile * length + b.base.z();
        boolean along = Math.abs(last-z) >= Math.abs(b.base.x()-a.base.x());
        int first = along ? z : a.base.x(), stop = along ? last : b.base.x();
        int step = Integer.compare(stop,first);
        List<BlockPos> result = new ArrayList<>();
        for (int i=first; ; i+=step) {
            int station = along ? i : z;
            var p = RoadSurfaces.lookup(a.segment, along ? a.base.x() : i, a.base.y(), station);
            if (p == null || !level.hasChunkAt(p) || level.getBlockState(p).isAir()) break;
            var dest=lift==0?p:RoadGeometry.target(level,p);
            if(dest==null) break;
            result.add(dest);
            if (i == stop) break;
        }
        return result;
    }
    public static void changed(BlockPos p) { RoadSurfaceRenderer.attachmentChanged(mounts.get(p)); }
    static List<Mount> in(Segment s) { return groups.getOrDefault(s,List.of()); }
    public static PoseStack pose(PoseStack input, BlockPos pos, BlockState state) {
        Mount m = mounts.get(pos);
        if (m == null || !state.is(m.block)) return input;
        var frame = RoadObjDeformer.vertexPlacement(m.curve, m.base, m.template, .5, m.height, .5, m.tile, m.count);
        Direction f = m.template.forward(), r = f.getClockWise();
        Vec3 x = frame.right().scale(r.getStepX()).add(frame.forward().scale(f.getStepX()));
        Vec3 z = frame.right().scale(r.getStepZ()).add(frame.forward().scale(f.getStepZ()));
        var rot = new org.joml.Matrix3f().setColumn(0,x.toVector3f()).setColumn(1,frame.up().toVector3f()).setColumn(2,z.toVector3f());
        var stack = new PoseStack();
        stack.last().pose().set(input.last().pose()); stack.last().normal().set(input.last().normal());
        Vec3 d = frame.position().subtract(Vec3.atLowerCornerOf(pos));
        stack.translate(d.x,d.y,d.z);
        stack.mulPose(new org.joml.Quaternionf().setFromNormalized(rot));
        stack.translate(-.5,0,-.5);
        return stack;
    }
}
