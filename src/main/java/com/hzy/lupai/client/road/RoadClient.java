package com.hzy.lupai.client.road;

import com.hzy.lupai.Lupai;
import com.hzy.lupai.block.ModBlocks;
import com.hzy.lupai.road.RoadData.Segment;
import com.hzy.lupai.road.RoadData.Snapshot;
import com.hzy.lupai.road.RoadData.Template;
import com.hzy.lupai.road.RoadNet;
import com.hzy.lupai.road.RoadNodeBlock;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.glfw.GLFW;

import java.util.List;

/** 只有完成选择才发包。输入草稿在客户端，模板内容与连接关系以服务端回执为准。 */
@Mod.EventBusSubscriber(modid = Lupai.MOD_ID, value = Dist.CLIENT)
public final class RoadClient {
    static final RoadDraft draft = new RoadDraft();
    private static final Snapshot EMPTY = new Snapshot(0, List.of(), List.of());
    static Snapshot data = EMPTY;
    static String selected = "";
    static double toolBank, toolRadius, toolGradeA, toolGradeB;
    static com.hzy.lupai.road.RoadReplaceMode toolReplace = com.hzy.lupai.road.RoadReplaceMode.ALL;
    private static ClientLevel level;
    private static boolean wasHeld, attacking, using;
    private static int waiting;
    private static final long RAIL_HIGHLIGHT_MS = 30_000L;
    private static final java.util.Map<BlockPos, Long> RAIL_HIGHLIGHTS = new java.util.LinkedHashMap<>();
    private static ResourceLocation railHighlightDim;

    /** 建造被范围内 MTR 轨道节点拦下后，记录这些节点位置做 30 秒高亮。 */
    public static void highlightRailNodes(ResourceLocation dimension, List<BlockPos> nodes) {
        railHighlightDim = dimension;
        RAIL_HIGHLIGHTS.clear();
        long until = System.currentTimeMillis() + RAIL_HIGHLIGHT_MS;
        for (BlockPos p : nodes) if (p != null) RAIL_HIGHLIGHTS.put(p.immutable(), until);
    }

    static java.util.Map<BlockPos, Long> railHighlights() {
        long now = System.currentTimeMillis();
        var it = RAIL_HIGHLIGHTS.entrySet().iterator();
        while (it.hasNext()) if (it.next().getValue() <= now) it.remove();
        return RAIL_HIGHLIGHTS;
    }

    static ResourceLocation railHighlightDim() { return railHighlightDim; }

    static boolean held(Minecraft mc) {
        return mc.level != null && mc.player != null && !mc.player.isSpectator()
                && mc.player.getMainHandItem().is(ModBlocks.ROAD_TOOL.get());
    }
    static BlockPos target(Minecraft mc) {
        return mc.hitResult instanceof BlockHitResult h && h.getType() == HitResult.Type.BLOCK ? h.getBlockPos() : null;
    }
    static BlockPos selectionTarget(Minecraft mc) {
        Vec3 start = mc.player.getEyePosition(), dir = mc.player.getLookAngle();
        var ctx = net.minecraft.world.phys.shapes.CollisionContext.of(mc.player);
        // 分段仅用于控制浮点精度；遇到未加载区块就停，不能穿过未知地形。
        while (true) {
            Vec3 from = start, to = from.add(dir.scale(128));
            BlockPos result = net.minecraft.world.level.BlockGetter.traverseBlocks(from, to, mc.level, (world, p) -> {
                if (!world.hasChunkAt(p) || world.isOutsideBuildHeight(p) || !world.getWorldBorder().isWithinBounds(p))
                    return BlockPos.ZERO;
                var state = world.getBlockState(p);
                if (state.isAir()) return null;
                var shape = state.getShape(world, p, ctx);
                return shape.clip(from, to, p) == null ? null : p.immutable();
            }, world -> null);
            if (result != null) return result == BlockPos.ZERO ? null : result;
            start = to;
        }
    }
    static Template template(String name) {
        for (Template t : data.templates()) if (t.name().equals(name)) return t;
        return null;
    }
    private static void reset(ClientLevel next) {
        RoadBeams.reset(next);
        RoadAttachmentView.clear();
        RoadSurfaceRenderer.clear();
        if (level != null) com.hzy.lupai.road.RoadSurfaces.clear(level);
        level = next;
        data = EMPTY;
        draft.clear();
        selected = "";
        wasHeld = attacking = using = false;
        waiting = 0;
        RAIL_HIGHLIGHTS.clear();
        railHighlightDim = null;
    }
    static ClientLevel levelOf() { return level; }
    static Snapshot dataOf() { return data; }
    static void saveToolSettings(String template, double bank, double radius, double gradeA, double gradeB) {
        saveToolSettings(template, bank, radius, gradeA, gradeB, com.hzy.lupai.road.RoadReplaceMode.ALL);
    }
    static void saveToolSettings(String template, double bank, double radius, double gradeA, double gradeB,
                                 com.hzy.lupai.road.RoadReplaceMode replace) {
        selected = template == null ? "" : template;
        toolBank = bank;
        toolRadius = radius;
        toolGradeA = gradeA;
        toolGradeB = gradeB;
        toolReplace = replace == null ? com.hzy.lupai.road.RoadReplaceMode.ALL : replace;
    }
    static void beginWaiting() {
        waiting = 160;
    }
    static String directionName(Direction direction) {
        return switch (direction) {
            case NORTH -> "北 (-Z)";
            case EAST -> "东 (+X)";
            case SOUTH -> "南 (+Z)";
            default -> "西 (-X)";
        };
    }
    @SubscribeEvent public static void disconnect(ClientPlayerNetworkEvent.LoggingOut e) { reset(null); }
    @SubscribeEvent public static void tick(TickEvent.ClientTickEvent e) {
        Minecraft mc = Minecraft.getInstance();
        if (e.phase == TickEvent.Phase.START) {
            // 原版 pickBlock 在 MISS 时不派发 InteractionKeyMappingTriggered。
            if (mc.level == level && held(mc) && mc.screen == null && draft.first != null && waiting == 0) {
                while (mc.options.keyPickItem.consumeClick()) {
                    BlockPos point = selectionTarget(mc);
                    if (point != null) draft.extend(point);
                }
            }
            return;
        }
        if (mc.level != level) {
            reset(mc.level);
            if (mc.level != null) RoadNet.request(); // 不持工具也同步，供连续路面渲染与碰撞形状使用
        }
        boolean active = held(mc);
        if (active && !wasHeld) RoadNet.request();
        if(active && draft.start!=null && mc.level.hasChunkAt(draft.start)) {
            var node=mc.level.getBlockState(draft.start);
            if(node.getBlock() instanceof RoadNodeBlock) draft.dir=node.getValue(RoadNodeBlock.DIRECTION);
            else {draft.clear();message("起点节点已移除，已取消连线");}
        }
        wasHeld = active;
        if (!mc.options.keyAttack.isDown()) attacking = false;
        if (!mc.options.keyUse.isDown()) using = false;
        if (waiting > 0 && --waiting == 0) {
            if (active) RoadNet.request();
            message("未收到道路操作回执，请核对后重试");
        }
    }
    private static void message(String text) {
        var p = Minecraft.getInstance().player;
        if (p != null) p.displayClientMessage(Component.literal(text), true);
    }

    public static void invalidateSurface(ResourceLocation dimension) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != null && mc.level.dimension().location().equals(dimension)) RoadSurfaceRenderer.invalidate();
    }

    public static void receive(ResourceLocation dimension, Snapshot snapshot, String action, String value) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || !mc.level.dimension().location().equals(dimension)) return;
        if (mc.level != level) reset(mc.level);
        if (data == EMPTY || snapshot.version() > data.version()) {
            HowToGoWriter.accept(data, snapshot, action);
            var previous = com.hzy.lupai.road.RoadSurfaces.originalPositions(mc.level);
            data = snapshot;
            com.hzy.lupai.road.RoadSurfaces.rebuild(mc.level, data);
            RoadAttachmentView.rebuild();
            java.util.Set<Long> sections = new java.util.HashSet<>();
            for (BlockPos p : previous) sections.add(net.minecraft.core.SectionPos.asLong(p));
            for (BlockPos p : com.hzy.lupai.road.RoadSurfaces.originalPositions(mc.level))
                sections.add(net.minecraft.core.SectionPos.asLong(p));
            for (long k : sections) {
                var section = net.minecraft.core.SectionPos.of(k);
                mc.level.setSectionDirtyWithNeighbors(section.x(), section.y(), section.z());
            }
        }
        if (template(selected) == null && !data.templates().isEmpty())
            selected = data.templates().get(data.templates().size() - 1).name();
        if (action.equals("sync")) return;
        waiting = 0;
        switch (action) {
            case "capture" -> {
                selected = value;
                draft.clear();
                Template saved = template(value);
                RoadTemplateLibrary.rememberCaptured(saved);
                message("已保存并选用：" + value + (saved == null ? "" : "  保存朝向：" + directionName(saved.forward())));
            }
            case "template" -> {
                selected = value;
                message("已载入并选用模板：" + value);
                RoadTemplateBrowserScreen.acceptInstalled(value);
            }
            case "connect" -> { draft.clear(); message("已连接道路节点，潜行右击节点可编辑"); }
            case "remove" -> { draft.clear(); message(value.isEmpty() ? "已拆除两节点之间的路段" : value); }
            case "edit" -> {
                if (mc.screen instanceof RoadEditScreen editor) editor.saved();
                message("已保存道路参数");
            }
            case "undo" -> message("已撤回最近一次道路铺设，并恢复原方块");
            case "error" -> {
                if (RoadTemplateBrowserScreen.hasPending()) {
                    RoadTemplateBrowserScreen.rejectInstall(value);
                } else if (mc.screen instanceof RoadEditScreen editor) editor.failed(value);
                else message(value);
            }
        }
    }

    private record RoadHit(BlockPos pos, Vec3 loc, Segment segment) { }

    private static RoadHit roadHit(Minecraft mc) {
        BlockPos p = target(mc);
        Vec3 eye = mc.player.getEyePosition();
        double limit = mc.player.isCreative() ? 5.5 : 4.5;
        if (p != null && mc.hitResult instanceof BlockHitResult bhr) {
            limit = Math.min(limit, bhr.getLocation().distanceTo(eye) + 0.01);
            if (mc.level.getBlockState(p).getBlock() instanceof RoadNodeBlock)
                return new RoadHit(p, bhr.getLocation(), null);
            Segment s = com.hzy.lupai.road.RoadSurfaces.clientSegment(p);
            if (s == null) s = RoadDraft.segmentAt(data, RoadClient::template, bhr.getLocation(), p);
            if (s != null) return new RoadHit(p, bhr.getLocation(), s);
        }
        Vec3 dir = mc.player.getLookAngle();
        for (double t = 0.05; t <= limit; t += 0.05) {
            Vec3 pt = eye.add(dir.scale(t));
            BlockPos pp = BlockPos.containing(pt);
            var st = mc.level.getBlockState(pp);
            if (st.getBlock() instanceof RoadNodeBlock) return new RoadHit(pp, pt, null);
            Segment s = RoadDraft.segmentAt(data, RoadClient::template, pt, pp);
            if (s != null) return new RoadHit(pp, pt, s);
        }
        return p == null ? null : new RoadHit(p, ((BlockHitResult) mc.hitResult).getLocation(), null);
    }

    @SubscribeEvent public static void click(InputEvent.InteractionKeyMappingTriggered e) {
        Minecraft mc = Minecraft.getInstance();
        if (!held(mc) || mc.screen != null) return;
        e.setCanceled(true);
        e.setSwingHand(false);
        if (e.getHand() != InteractionHand.MAIN_HAND || waiting > 0) return;
        if (e.isAttack()) { if (attacking) return; attacking = true; }
        if (e.isUseItem()) { if (using) return; using = true; }
        if (draft.first != null && (e.isAttack() || e.isPickBlock() || (e.isUseItem() && !mc.player.isShiftKeyDown()))) {
            BlockPos point = selectionTarget(mc);
            if (point == null) { message("未瞄准已加载的方块，退格取消框选"); return; }
            if (e.isAttack()) draft.begin(point, mc.player.getDirection());
            else if (e.isPickBlock()) draft.extend(point);
            else draft.last = point;
            return;
        }
        BlockPos beam=e.isUseItem()?RoadBeams.pick(mc):null;
        RoadHit hit = beam==null ? roadHit(mc) : new RoadHit(beam,Vec3.atCenterOf(beam),null);
        BlockPos p = hit == null ? null : hit.pos;
        Vec3 hitLoc = hit == null ? null : hit.loc;
        Segment hitSeg = hit == null ? null : hit.segment;
        if (e.isUseItem() && mc.player.isShiftKeyDown()) {
            if (p != null) {
                var state = mc.level.getBlockState(p);
                if (state.getBlock() instanceof RoadNodeBlock) {
                    List<Segment> options = RoadDraft.facing(data.segments(), p, mc.player.getLookAngle(), mc.player.getDirection());
                    if (!options.isEmpty()) {
                        draft.clear();
                        mc.setScreen(new RoadEditScreen(p, options, data, p));
                        return;
                    }
                } else if (hitSeg != null) {
                    openSegment(mc, hitSeg, hitLoc, p);
                    return;
                }
            }
            mc.setScreen(new RoadSettingsScreen(data));
            return;
        }
        if (p == null && e.isAttack()) {
            BlockPos point = selectionTarget(mc);
            if (point != null) {
                draft.begin(point, mc.player.getDirection());
                message("保存朝向：" + directionName(draft.forward) + "   Ctrl+R 旋转");
            }
            return;
        }
        if (p == null) {
            if (e.isUseItem()) { draft.clear(); message("已取消当前操作"); }
            return;
        }
        if (e.isAttack()) {
            if (draft.first == null && draft.start == null) {
                if (hitSeg != null) {
                    draft.clear();
                    waiting = 160;
                    RoadNet.remove(hitSeg.a(), hitSeg.b(), p);
                    message("正在拆除两节点之间的路段…");
                    return;
                }
            }
            draft.begin(p, mc.player.getDirection());
            message("保存朝向：" + directionName(draft.forward) + "   Ctrl+R 旋转");
            return;
        }
        if (e.isPickBlock()) {
            if (draft.first != null) draft.extend(p);
            else message("先左键选择模板第一个角点");
            return;
        }
        if (!e.isUseItem()) return;
        var state = mc.level.getBlockState(p);

        if (draft.start != null) {
            if (state.getBlock() instanceof RoadNodeBlock) {
                if (p.equals(draft.start)) { draft.clear(); message("已取消连线"); }
                else {
                    waiting = 160;
                    RoadNet.connect(draft.start, p, selected, toolBank, toolRadius, toolGradeA, toolGradeB, toolReplace);
                }
            } else message("请右击另一处道路节点");
            return;
        }
        if (state.getBlock() instanceof RoadNodeBlock) {
            draft.link(p, state.getValue(RoadNodeBlock.DIRECTION));
            message("已选择节点，右键另一节点连接；切换物品后仍保留");
            return;
        }
        if (hitSeg != null) {
            openSegment(mc, hitSeg, hitLoc, p);
            return;
        }
        message("左键框选模板，或右键道路节点开始连线");
    }

    private static void openSegment(Minecraft mc, Segment segment, Vec3 hit, BlockPos pos) {
        BlockPos node = RoadDraft.nearestEnd(segment, hit);
        draft.clear();
        mc.setScreen(new RoadEditScreen(node, List.of(segment), data, pos));
    }

    @SubscribeEvent public static void key(InputEvent.Key e) {
        Minecraft mc = Minecraft.getInstance();
        if (e.getAction() != GLFW.GLFW_PRESS || mc.screen != null || !held(mc)) return;
        // Ctrl+Z：撤回最近一次道路铺设，恢复原方块及方块实体数据。
        if (e.getKey() == GLFW.GLFW_KEY_Z && (e.getModifiers() & GLFW.GLFW_MOD_CONTROL) != 0) {
            RoadNet.undo();
            return;
        }
        if (waiting > 0) return;
        if (e.getKey() == GLFW.GLFW_KEY_BACKSPACE) { draft.clear(); return; }
        if (e.getKey() == GLFW.GLFW_KEY_R && (e.getModifiers() & GLFW.GLFW_MOD_CONTROL) != 0 && draft.first != null) {
            draft.rotateForward();
            message("保存后道路朝向：" + directionName(draft.forward));
            return;
        }
        if (e.getKey() != GLFW.GLFW_KEY_ENTER && e.getKey() != GLFW.GLFW_KEY_KP_ENTER) return;
        if (draft.first == null) return;
        if (draft.last == null) { message("请先右击第二个角点"); return; }
        waiting = 160;
        RoadNet.capture(draft.min(draft.last), draft.max(draft.last), draft.forward);
    }
}
