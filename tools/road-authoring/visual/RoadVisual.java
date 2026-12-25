package com.hzy.lupai.road;

import com.hzy.lupai.block.DecorBlock;
import com.hzy.lupai.block.ModBlocks;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid="lupai", value=Dist.CLIENT)
public class RoadVisual {
    private static int tick, age;
    @SubscribeEvent public static void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        var mc = Minecraft.getInstance();
        if (!mc.gameDirectory.getAbsolutePath().contains("visual-")) throw new IllegalStateException("非隔离目录");
        mc.options.pauseOnLostFocus = false;
        if (++age > 2400) { mc.stop(); return; }
        if (mc.player == null || mc.getSingleplayerServer() == null) return;
        if (mc.screen instanceof net.minecraft.client.gui.screens.PauseScreen) mc.setScreen(null);
        var server = mc.getSingleplayerServer();
        var id = mc.player.getUUID();
        mc.options.hideGui = true;
        tick++;
        if (tick == 10) mc.options.renderDistance().set(12);
        if (tick == 10) server.execute(() -> {
            var p = server.getPlayerList().getPlayer(id);
            p.setGameMode(GameType.SPECTATOR);
            server.getPlayerList().setViewDistance(12);
            p.connection.teleport(475, 130, 520, 31, 25);
            p.serverLevel().setDayTime(5000);
        });
        if (tick == 145) server.execute(() -> build(server.getPlayerList().getPlayer(id)));
        if (tick == 160) server.execute(() -> server.getPlayerList().getPlayer(id).connection.teleport(513, 126, 491, 31, 25));
        if (tick == 175) RoadNet.request();
        if (tick == 210 || tick == 295 || tick == 375) Screenshot.grab(mc.gameDirectory,
                tick == 210 ? "road.png" : tick == 295 ? "near.png" : "bridge.png",
                mc.getMainRenderTarget(), c -> System.out.println("ROAD_SCREEN " + c.getString()));
        if (tick == 235) server.execute(() -> server.getPlayerList().getPlayer(id).connection.teleport(500.5, 114.5, 501, 9, 12));
        if (tick == 315) server.execute(() -> server.getPlayerList().getPlayer(id).connection.teleport(457, 121, 505, -48, 15));
        if (tick == 395) {
            mc.options.renderDistance().set(8);
            server.execute(() -> {
                server.getPlayerList().setViewDistance(6);
                var p = server.getPlayerList().getPlayer(id);
                p.connection.teleport(295, 190, 398, -54, 18);
            });
        }
        if (tick == 555 || tick == 700) {
            System.out.println("ROAD_DISTANCE voxy=" + net.minecraftforge.fml.ModList.get().isLoaded("voxy")
                    + " far=" + mc.gameRenderer.getDepthFar() + " nearChunks=" + mc.options.renderDistance().get()
                    + " loaded=" + mc.level.hasChunkAt(new BlockPos(491,113,534))
                    + " serverLoaded=" + server.overworld().hasChunkAt(new BlockPos(491,113,534))
                    + " player=" + mc.player.blockPosition() + " view=" + server.getPlayerList().getViewDistance());
            Screenshot.grab(mc.gameDirectory, tick == 555 ? "far.png" : "return.png", mc.getMainRenderTarget(),
                    c -> System.out.println("ROAD_SCREEN " + c.getString()));
        }
        if (tick == 565) server.execute(() -> {
            server.getPlayerList().setViewDistance(10);
            var p = server.getPlayerList().getPlayer(id);
            p.connection.teleport(498.5, 116.5, 513, 20, 16);
        });
        if (tick == 730) mc.stop();
    }

    private static BlockState material(String name, Direction facing) {
        var block = BuiltInRegistries.BLOCK.getOptional(new ResourceLocation("yuushya", name)).orElseThrow();
        var state = block.defaultBlockState();
        if (state.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) state = state.setValue(BlockStateProperties.HORIZONTAL_FACING, facing);
        System.out.println("ROAD_MATERIAL " + state);
        return state;
    }

    private static <T extends Comparable<T>> BlockState property(BlockState s, net.minecraft.world.level.block.state.properties.Property<T> prop, String value) {
        return s.setValue(prop, prop.getValue(value).orElseThrow());
    }

    private static String coords(BlockPos p) { return p.getX()+" "+p.getY()+" "+p.getZ(); }
    private static String command(ServerPlayer p, String args) {
        StringBuilder result = new StringBuilder();
        var source = p.createCommandSourceStack().withPermission(2).withSource(new net.minecraft.commands.CommandSource() {
            public void sendSystemMessage(net.minecraft.network.chat.Component text) { result.append(text.getString()); }
            public boolean acceptsSuccess() { return true; }
            public boolean acceptsFailure() { return true; }
            public boolean shouldInformAdmins() { return false; }
        });
        int code = p.server.getCommands().performPrefixedCommand(source, "lupai road " + args);
        System.out.println("ROAD_CMD " + args + " -> " + result);
        if (code != 1) throw new IllegalStateException(result.toString());
        return result.toString();
    }

    private static void build(ServerPlayer p) {
        var level = p.serverLevel();
        p.setGameMode(GameType.CREATIVE);
        BlockPos a = new BlockPos(500, 110, 500), b = new BlockPos(491, 113, 534), c = new BlockPos(466, 116, 559), src = a.east(42).above(36);
        var road = material("asphalt", Direction.NORTH);
        var white = material("road_marking_1", Direction.NORTH);
        var left = material("road_marking_0", Direction.NORTH);
        var right = material("road_marking_0", Direction.SOUTH);
        var arrow = material("road_marking_arrow_forward", Direction.SOUTH);
        var strip = material("ramp_marking_white_1", Direction.NORTH);
        var slab = material("half_slab_light_gray_concrete", Direction.NORTH);
        for (var prop : slab.getProperties()) if (prop.getName().equals("type") || prop.getName().equals("other")) slab = property(slab, prop, "top");
        var side = material("half_side_slab_light_gray_concrete", Direction.EAST);
        System.out.println("ROAD_BOX top=" + slab.getCollisionShape(level,src).bounds() + " side=" + side.getCollisionShape(level,src).bounds());
        for (int x = 0; x < 11; x++) for (int z = 0; z < 18; z++) {
            var deck = x == 1 ? road : x == 9 ? right : x == 5 && z % 9 < 3 ? white : road;
            level.setBlockAndUpdate(src.offset(x, 1, z), deck);
            level.setBlockAndUpdate(src.offset(x, 0, z), x == 0 || x == 10 ? slab : x == 1 ? side : Blocks.LIGHT_GRAY_CONCRETE.defaultBlockState());
            if ((x == 0 || x == 10) && z % 3 == 1) level.setBlockAndUpdate(src.offset(x, 2, z),
                    ModBlocks.DECOR_BLOCKS.get(3).get().defaultBlockState().setValue(DecorBlock.FACING, x == 0 ? Direction.SOUTH : Direction.NORTH));
            if (x == 3 && z == 8) level.setBlockAndUpdate(src.offset(x, 2, z), arrow);
            if (x == 1) level.setBlockAndUpdate(src.offset(x, 2, z), strip);
        }
        BlockPos[] nodes = {a.north(36).below(4), a, b, c, c.offset(-31, -4, 18)};
        int[] dirs = {0,0,2,4,4}, grades = {0,8,8,0,0};
        for (int i = 0; i < nodes.length; i++) level.setBlockAndUpdate(nodes[i], ModBlocks.ROAD_NODE.get().defaultBlockState().setValue(RoadNodeBlock.DIRECTION, dirs[i]));
        var store = RoadStore.get(level);
        command(p, "capture " + coords(src) + " " + coords(src.offset(10, 3, 17)) + " south");
        command(p, "list");
        for (int i = 0; i < 4; i++) {
            var cmd = "preview " + coords(nodes[i]) + " " + coords(nodes[i+1]) + " " + store.snapshot().templates().size() + " 5 250 " + grades[i] + " " + grades[i+1];
            var before = store.snapshot();
            String token = command(p, cmd).split("[ ，]")[1];
            if (!before.equals(store.snapshot())) throw new IllegalStateException("preview changed graph");
            command(p, "apply " + token);
            if (i == 0) {
                command(p, "undo");
                if (!before.segments().equals(store.snapshot().segments())) throw new IllegalStateException("command undo");
                command(p, "apply " + command(p, cmd).split("[ ，]")[1]);
            }
        }
        p.setGameMode(GameType.SPECTATOR);
        int samples = 0, failures = 0;
        double max = 0;
        for (var s : store.snapshot().segments()) {
            var curve = RoadObjDeformer.curve(s);
            for (int i = 0; i < 2; i++) {
                Vec3 top = curve.frame((i+.5) / 2., 0, 0).position();
                BlockPos base = BlockPos.containing(top);
                for (double w = -3.5; w <= 3.5; w += .4) for (int j=-1;j<=1;j++) {
                    var frame = curve.frame((i+.5)/2., w, 0);
                    BlockPos cap = BlockPos.containing(frame.position().add(frame.forward().scale(j)));
                    for (int y = base.getY()-2; y <= cap.getY(); y++) {
                        BlockPos at = new BlockPos(cap.getX(),y,cap.getZ());
                        if (level.getBlockState(at).isAir()) level.setBlockAndUpdate(at, Blocks.LIGHT_GRAY_CONCRETE.defaultBlockState());
                    }
                }
                for (int y = base.getY() - 1; y >= 55; y--) for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) {
                    BlockPos at = new BlockPos(base.getX() + x, y, base.getZ() + z);
                    if (level.getBlockState(at).isAir()) level.setBlockAndUpdate(at, Blocks.LIGHT_GRAY_CONCRETE.defaultBlockState());
                }
            }
            for (int i = 1; i < 144; i++) for (int lane : new int[]{-2, 0, 2}) {
                Vec3 foot = curve.frame(i / 144., lane, 2).position();
                AABB box = new AABB(foot.x - .3, foot.y + .45, foot.z - .3, foot.x + .3, foot.y + 2.25, foot.z + .3);
                double offset = Shapes.collide(Direction.Axis.Y, box, level.getBlockCollisions(null, box.expandTowards(0, -1, 0)), -1) + .45;
                max = Math.max(max, Math.abs(offset));
                if (Math.abs(offset) > .25) failures++;
                samples++;
            }
        }
        System.out.println("ROAD_CONTACT samples=" + samples + " failures=" + failures + " max=" + max);
        for (int lane : new int[]{-2,2}) {
            var entity = new net.minecraft.world.entity.decoration.ArmorStand(level, 0,0,0);
            entity.setMaxUpStep(.6f);
            int moves = 0, blocked = 0;
            double worst = 0;
            for (var segment : store.snapshot().segments()) {
                var path = RoadObjDeformer.curve(segment);
                for (int j=1; j<=240; j++) {
                    Vec3 desired = path.frame(j/240.,lane,2).position();
                    if (moves==0) entity.setPos(desired.add(0,.4,0));
                    entity.move(net.minecraft.world.entity.MoverType.SELF,
                            new Vec3(desired.x-entity.getX(),moves==0 ? -.9 : -.15,desired.z-entity.getZ()));
                    double error = desired.distanceTo(entity.position());
                    if (error>.4) { blocked++; entity.setPos(desired.add(0,.15,0)); }
                    worst = Math.max(worst,error); moves++;
                }
            }
            System.out.println("ROAD_MOVE lane="+lane+" moves="+moves+" blocked="+blocked+" max="+worst);
        }
        System.out.println("ROAD_VISUAL_READY " + store.snapshot().segments());
    }
}
