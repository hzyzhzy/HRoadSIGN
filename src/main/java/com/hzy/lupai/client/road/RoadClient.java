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
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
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
    private static ClientLevel level;
    private static boolean wasHeld, attacking, using;
    private static int waiting;

    static boolean held(Minecraft mc) {
        return mc.level != null && mc.player != null && !mc.player.isSpectator()
                && mc.player.getMainHandItem().is(ModBlocks.ROAD_TOOL.get());
    }
    static BlockPos target(Minecraft mc) {
        return mc.hitResult instanceof BlockHitResult h && h.getType() == HitResult.Type.BLOCK ? h.getBlockPos() : null;
    }
    static Template template(String name) {
        for (Template t : data.templates()) if (t.name().equals(name)) return t;
        return null;
    }
    private static void reset(ClientLevel next) {
        if (level != null) com.hzy.lupai.road.RoadSurfaces.clear(level);
        level = next;
        data = EMPTY;
        draft.clear();
        selected = "";
        wasHeld = attacking = using = false;
        waiting = 0;
    }
    static ClientLevel levelOf() { return level; }
    static Snapshot dataOf() { return data; }
    @SubscribeEvent public static void disconnect(ClientPlayerNetworkEvent.LoggingOut e) { reset(null); }
    @SubscribeEvent public static void tick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != level) {
            reset(mc.level);
            if (mc.level != null) RoadNet.request(); // 不持工具也同步，供连续路面渲染与碰撞形状使用
        }
        boolean active = held(mc);
        if (active && !wasHeld) RoadNet.request();
        if (!active && wasHeld) draft.clear();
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

    public static void receive(ResourceLocation dimension, Snapshot snapshot, String action, String value) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || !mc.level.dimension().location().equals(dimension)) return;
        if (mc.level != level) reset(mc.level);
        if (snapshot.version() >= data.version()) {
            data = snapshot;
            com.hzy.lupai.road.RoadSurfaces.rebuild(mc.level, data);
        }
        if (template(selected) == null && !data.templates().isEmpty())
            selected = data.templates().get(data.templates().size() - 1).name();
        if (action.equals("sync")) return;
        waiting = 0;
        switch (action) {
            case "capture" -> {
                selected = value;
                draft.clear();
                message("已保存并选用：" + value);
            }
            case "connect" -> { draft.clear(); message("已连接道路节点，潜行右击节点可编辑"); }
            case "edit" -> {
                if (mc.screen instanceof RoadEditScreen editor) editor.saved();
                message("已保存道路参数");
            }
            case "undo" -> message("已撤回最近一次道路铺设，并恢复原方块");
            case "error" -> {
                if (mc.screen instanceof RoadEditScreen editor) editor.failed(value);
                else message(value);
            }
        }
    }

    @SubscribeEvent public static void click(InputEvent.InteractionKeyMappingTriggered e) {
        Minecraft mc = Minecraft.getInstance();
        if (!held(mc) || mc.screen != null) return;
        e.setCanceled(true);
        e.setSwingHand(false);
        if (e.getHand() != InteractionHand.MAIN_HAND || waiting > 0) return;
        if (e.isAttack()) { if (attacking) return; attacking = true; }
        if (e.isUseItem()) { if (using) return; using = true; }
        BlockPos p = target(mc);
        if (p == null) {
            if (e.isUseItem()) { draft.clear(); message("已取消当前操作"); }
            return;
        }
        if (e.isAttack()) {
            draft.begin(p, mc.player.getDirection());
            return;
        }
        if (e.isPickBlock()) {
            if (draft.first != null) draft.extend(p);
            else message("先左键选择模板第一个角点");
            return;
        }
        if (!e.isUseItem()) return;
        var state = mc.level.getBlockState(p);
        if (state.getBlock() instanceof RoadNodeBlock && mc.player.isShiftKeyDown()) {
            List<Segment> options = RoadDraft.facing(data.segments(), p, mc.player.getLookAngle(), mc.player.getDirection());
            if (options.isEmpty()) { RoadNet.request(); message("此节点暂无可编辑路段"); return; }
            draft.clear();
            mc.setScreen(new RoadEditScreen(p, options, data));
        } else if (draft.first != null) {
            draft.last = p.immutable();
        } else if (state.getBlock() instanceof RoadNodeBlock) {
            if (draft.start == null) draft.link(p, state.getValue(RoadNodeBlock.DIRECTION));
            else if (p.equals(draft.start)) { draft.clear(); message("已取消连线"); }
            else {
                waiting = 160;
                RoadNet.connect(draft.start, p, selected);
            }
        } else if (draft.start != null) message("请右击另一处道路节点");
        else message("左键开始选模板，或右击道路节点开始连线");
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
        if (e.getKey() != GLFW.GLFW_KEY_ENTER && e.getKey() != GLFW.GLFW_KEY_KP_ENTER) return;
        if (draft.first == null) return;
        if (draft.last == null) { message("请先右击第二个角点"); return; }
        waiting = 160;
        RoadNet.capture(draft.min(draft.last), draft.max(draft.last), draft.forward);
    }
}
