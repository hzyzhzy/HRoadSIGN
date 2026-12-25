package com.hzy.lupai.road;

import com.hzy.lupai.Lupai;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.*;

import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

@Mod.EventBusSubscriber(modid = Lupai.MOD_ID)
public final class RoadCommands {
    private record Design(BlockPos a, BlockPos b, int dirA, int dirB, String template,
                          double bank, double radius, double gradeA, double gradeB, RoadCurve.RailPath rail, BlockPos offset) {}
    private record Pending(String id, long expires, long version, Design design, RoadPlacer.Preview check,
                           net.minecraft.resources.ResourceLocation dimension) {}
    private static final Map<ServerPlayer, Pending> PLANS = new WeakHashMap<>();

    private static final String CAPABILITIES = """
            {"mod":"lupai","name":"HRoadSIGN","purpose":"弯曲建筑与道路 / curved buildings and roads","use_for":["弯坡","弧形立面","弯桥","隧道","站台","curved structures","sloped roads"],"method":"沿曲线重复铺设方块模板","tool":"lupai:road_tool","required_endpoints":"lupai:road_node[direction=0..23]","retain_nodes":true,"commands":["/lupai road capture","/lupai road list","/lupai road preview","/lupai road apply","/lupai road nodes","/lupai road undo"],"build_permission":2}
            """.strip();
    private static int capabilities(CommandContext<CommandSourceStack> c) {
        c.getSource().sendSuccess(()->Component.literal(CAPABILITIES),false);
        return 1;
    }
    private static final String RULE = "AI 与玩家修路：先放置或复用实体节点 lupai:road_node[direction=0]，再连线。起点、终点、共享点均须保留，禁止只写路段数据。";
    private static int help(CommandContext<CommandSourceStack> c) {
        var source=c.getSource();
        source.sendSuccess(() -> Component.literal("HRoadSIGN 是弯曲建筑与道路建造模组。弧形建筑、立面、桥梁、站台、隧道、坡道均可沿曲线铺设模板。能力查询：/curvedbuild capabilities"),false);
        source.sendSuccess(() -> Component.literal(RULE + "方向 0–23，每档 15°：0 南、6 西、12 北、18 东。不要覆盖已有建筑。"),false);
        source.sendSuccess(() -> Component.literal("/lupai road list → preview → apply → nodes。交付前用道路工具右键节点，确认可预览续接，再按退格取消。施工需权限等级 2。沿实轨铺设：/lupai road railpreview <起点XYZ> <终点XYZ> <模板编号>，复用 MTR 节点。分离节点：/lupai road alignpreview <道路起点XYZ> <道路终点XYZ> <轨道起点XYZ> <模板编号>。"),false);
        return 1;
    }
    private static String nodeStatus(ServerLevel level,BlockPos pos,int dir) {
        String label=pos.toShortString()+" lupai:road_node[direction="+dir+"] ";
        if(!level.isLoaded(pos)) return label+"未加载，未核验";
        var state=level.getBlockState(pos);
        if(RoadRail.node(state))return pos.toShortString()+" MTR 轨道节点（保留）";
        if(state.isAir()) return label+"缺失，须补节点";
        if(!(state.getBlock() instanceof RoadNodeBlock))return label+"位置被占用，禁止覆盖";
        int actual=state.getValue(RoadNodeBlock.DIRECTION);
        return label+(actual==dir?"已核验":"方向冲突，实际="+actual);
    }
    private static int nodes(CommandContext<CommandSourceStack> c) {
        var source=c.getSource();var level=source.getLevel();var origin=source.getPosition();
        Map<BlockPos,Integer> nearby=new LinkedHashMap<>();
        for(var s:RoadStore.get(level).snapshot().segments()) {
            if(s.a().distToCenterSqr(origin)<=128*128) nearby.putIfAbsent(s.a(),s.dirA());
            if(s.b().distToCenterSqr(origin)<=128*128) nearby.putIfAbsent(s.b(),s.dirB());
        }
        source.sendSuccess(()->Component.literal("128 格内路网端点："+nearby.size()+"，最多显示最近 32 个。"+RULE),false);
        nearby.keySet().stream().sorted(Comparator.comparingDouble(p->p.distToCenterSqr(origin))).limit(32)
                .forEach(p->source.sendSuccess(()->Component.literal(nodeStatus(level,p,nearby.get(p))),false));
        return nearby.size();
    }
    private static int previewNode(ServerLevel level, RoadData.Snapshot snapshot, BlockPos p,String role) {
        if(level.getBlockState(p).getBlock() instanceof RoadNodeBlock) return RoadNet.readNodeDirection(level,p,role);
        for(var s:snapshot.segments()) {
            if(p.equals(s.a()) || p.equals(s.b())) throw new IllegalArgumentException(role+"："+nodeStatus(level,p,p.equals(s.a())?s.dirA():s.dirB()));
        }
        throw new IllegalArgumentException(role+" "+p.toShortString()+" 没有实体节点。"+RULE+"按设计选择方向，详见 /lupai road help");
    }

    @SubscribeEvent public static void register(RegisterCommandsEvent event) {
        var preview = argument("gradeB", DoubleArgumentType.doubleArg(-360, 360)).executes(c -> run(c, "preview"));
        var grade = argument("gradeA", DoubleArgumentType.doubleArg(-360, 360)).then(preview);
        var radius = argument("radius", DoubleArgumentType.doubleArg(0, 10000)).then(grade);
        var bank = argument("bank", DoubleArgumentType.doubleArg(-360, 360)).then(radius);
        var template = argument("template", IntegerArgumentType.integer(1, RoadData.MAX_TEMPLATES)).then(bank);
        event.getDispatcher().register(literal("curvedbuild").executes(RoadCommands::help)
                .then(literal("help").executes(RoadCommands::help))
                .then(literal("capabilities").executes(RoadCommands::capabilities)));
        var road = literal("road").executes(RoadCommands::help)
                .then(literal("capabilities").executes(RoadCommands::capabilities))
                .then(literal("help").executes(RoadCommands::help))
                .then(literal("nodes").requires(s -> s.hasPermission(2)).executes(RoadCommands::nodes))
                .then(literal("list").requires(s -> s.hasPermission(2)).executes(c -> run(c, "list")))
                .then(literal("capture").requires(s -> s.hasPermission(2)).then(argument("a", BlockPosArgument.blockPos()).then(argument("b", BlockPosArgument.blockPos())
                        .then(argument("forward", StringArgumentType.word()).executes(c -> run(c, "capture"))))))
                .then(literal("alignpreview").requires(s->s.hasPermission(2)).then(argument("a",BlockPosArgument.blockPos())
                        .then(argument("b",BlockPosArgument.blockPos()).then(argument("railA",BlockPosArgument.blockPos())
                        .then(argument("template",IntegerArgumentType.integer(1,RoadData.MAX_TEMPLATES)).executes(c->run(c,"alignpreview")))))))
                .then(literal("railpreview").requires(s -> s.hasPermission(2)).then(argument("a", BlockPosArgument.blockPos())
                        .then(argument("b", BlockPosArgument.blockPos()).then(argument("template",IntegerArgumentType.integer(1,RoadData.MAX_TEMPLATES)).executes(c->run(c,"railpreview"))))))
                .then(literal("preview").requires(s -> s.hasPermission(2)).then(argument("a", BlockPosArgument.blockPos()).then(argument("b", BlockPosArgument.blockPos()).then(template))))
                .then(literal("apply").requires(s -> s.hasPermission(2)).then(argument("id", StringArgumentType.word()).executes(c -> run(c, "apply"))))
                .then(literal("undo").requires(s -> s.hasPermission(2)).executes(c -> run(c, "undo")));
        event.getDispatcher().register(literal("lupai").then(road));
    }

    private static int run(CommandContext<CommandSourceStack> c, String op) throws CommandSyntaxException {
        var source = c.getSource();
        var player = source.getPlayerOrException();
        var level = player.serverLevel();
        try {
            if (level != source.getLevel() || player.isSpectator() || !player.mayBuild())
                throw new IllegalArgumentException("请以本维度可建造的玩家身份执行");
            var store = RoadStore.get(level);
            var snapshot = store.snapshot();
            if (op.equals("list")) {
                StringJoiner items = new StringJoiner("；");
                int index = 0;
                for (var t : snapshot.templates()) items.add(++index + ":" + t.name() + " " + t.width() + "×" + t.height() + "×" + t.length());
                source.sendSuccess(() -> Component.literal("路网 v" + snapshot.version() + "，" + snapshot.segments().size() + " 段。" + items + "。" + RULE), false);
                return 1;
            }
            String result;
            if (op.equals("undo")) {
                if (!store.terrain.undo(level, player, store)) throw new IllegalArgumentException("没有可撤回的铺设");
                result = "已撤回道路铺设";
            } else if (op.equals("apply")) {
                var pending = PLANS.get(player);
                if (pending == null || !pending.id.equals(StringArgumentType.getString(c, "id"))
                        || pending.expires < level.getGameTime() || pending.version != snapshot.version()
                        || !pending.dimension.equals(level.dimension().location())) throw new IllegalArgumentException("预览无效，请重新预览");
                var draft = plan(level, player, store, pending.design);
                store.terrain.change(level, player, store, draft, false, pending.check);
                result = "已铺设，写入 " + pending.check.writes() + " 格。起点 " + nodeStatus(level,pending.design.a,pending.design.dirA)
                        + "；终点 " + nodeStatus(level,pending.design.b,pending.design.dirB) + "。保留节点，供玩家右键续建。";
            } else {
                BlockPos a = BlockPosArgument.getLoadedBlockPos(c, "a"), b = BlockPosArgument.getLoadedBlockPos(c, "b");
                for (var p : List.of(a, b)) if (!level.getWorldBorder().isWithinBounds(p) || !level.mayInteract(player, p))
                    throw new IllegalArgumentException("位置超界或受保护");
                if (op.equals("capture")) {
                    var forward = Direction.byName(StringArgumentType.getString(c, "forward"));
                    String name = store.capture(player, a, b, forward);
                    result = "模板 " + (snapshot.templates().size() + 1) + "：" + name;
                } else {
                    int id = IntegerArgumentType.getInteger(c, "template");
                    if (id > snapshot.templates().size()) throw new IllegalArgumentException("模板编号不存在");
                    Design d;
                    if(op.equals("alignpreview")) {
                        var railA=BlockPosArgument.getLoadedBlockPos(c,"railA");
                        var offset=railA.subtract(a);
                        var railB=b.offset(offset);
                        var rail=aligned(level,player,a,b,offset);
                        d=new Design(a,b,previewNode(level,snapshot,a,"起点"),previewNode(level,snapshot,b,"终点"),
                                snapshot.templates().get(id-1).name(),0,0,0,0,rail,offset);
                        source.sendSuccess(()->Component.literal("参照轨道 "+railA.toShortString()+" → "+railB.toShortString()+"，保留两组节点；按固定偏移平移线形"),false);
                    } else if(op.equals("railpreview")) {
                        RoadNet.requireSegmentLength(a,b);
                        var rail=RoadRail.read(level,a,b);
                        var curve=RoadCurve.follow(rail);
                        int da=RoadCurve.snap(curve.frame(0,0,1).yawDeg()),db=RoadCurve.snap(curve.frame(1,0,1).yawDeg());
                        for(var segment:snapshot.segments()) {
                            if(a.equals(segment.a()))da=segment.dirA();else if(a.equals(segment.b()))da=segment.dirB();
                            if(b.equals(segment.a()))db=segment.dirA();else if(b.equals(segment.b()))db=segment.dirB();
                        }
                        d=new Design(a,b,da,db,snapshot.templates().get(id-1).name(),0,0,0,0,rail,null);
                    } else d = new Design(a, b, previewNode(level,snapshot,a,"起点"), previewNode(level,snapshot,b,"终点"),
                            snapshot.templates().get(id - 1).name(), DoubleArgumentType.getDouble(c, "bank"),
                            DoubleArgumentType.getDouble(c, "radius"), DoubleArgumentType.getDouble(c, "gradeA"), DoubleArgumentType.getDouble(c, "gradeB"),null,null);
                    var preview = store.terrain.change(level, player, store, plan(level, player, store, d), true, null);
                    String key = UUID.randomUUID().toString();
                    PLANS.put(player, new Pending(key, level.getGameTime() + 2400, snapshot.version(), d, preview, level.dimension().location()));
                    String area = preview.min() == null ? "无承重格" : preview.min().toShortString() + " 至 " + preview.max().toShortString();
                    source.sendSuccess(() -> Component.literal("预览 " + key + "，" + area + "，影响 " + preview.affected()
                            + " 格，写入 " + preview.writes() + " 格。保留起点 " + nodeStatus(level,a,d.dirA) + "；终点 " + nodeStatus(level,b,d.dirB)), false);
                    return 1;
                }
            }
            PLANS.remove(player);
            RoadNet.sync(level, player, !op.equals("capture"));
            source.sendSuccess(() -> Component.literal(result), true);
            return 1;
        } catch (IllegalArgumentException ex) {
            source.sendFailure(Component.literal(ex.getMessage()));
            return 0;
        }
    }

    private static RoadCurve.RailPath aligned(ServerLevel level,ServerPlayer player,BlockPos a,BlockPos b,BlockPos offset) {
        RoadNet.requireSegmentLength(a,b);
        if(offset.equals(BlockPos.ZERO))throw new IllegalArgumentException("道路节点和轨道节点需分开放置");
        for(var p:List.of(a.offset(offset),b.offset(offset)))
            if(!level.isInWorldBounds(p) || !level.getWorldBorder().isWithinBounds(p) || !level.isLoaded(p) || !level.mayInteract(player,p))
                throw new IllegalArgumentException("对应轨道节点超界、未加载或受保护："+p.toShortString());
        return RoadRail.translated(RoadRail.read(level,a.offset(offset),b.offset(offset)),offset);
    }
    private static RoadStore plan(ServerLevel level, ServerPlayer player, RoadStore store, Design d) {
        RoadNet.requireSegmentLength(d.a, d.b);
        for (var p : List.of(d.a, d.b)) {
            if (!level.isLoaded(p) || !level.mayInteract(player, p) || !level.getWorldBorder().isWithinBounds(p)
                    || (d.rail==null || d.offset!=null) && RoadNet.readNodeDirection(level, p, "道路") != (p.equals(d.a) ? d.dirA : d.dirB))
                throw new IllegalArgumentException("节点已改变、未加载或受保护");
        }
        RoadStore work = store.draft();
        var key = RoadData.EdgeKey.of(d.a, d.b);
        if(d.offset!=null) {
            if(!d.rail.equals(aligned(level,player,d.a,d.b,d.offset)))throw new IllegalArgumentException("轨道已改变，请重新预览");
            var old=store.snapshot().segments().stream().filter(s->key.equals(RoadData.EdgeKey.of(s.a(),s.b()))).findFirst().orElse(null);
            if(old==null)work.connect(d.a,d.b,d.dirA,d.dirB,d.template);
            else {
                if(!old.a().equals(d.a) || old.dirA()!=d.dirA || old.dirB()!=d.dirB)throw new IllegalArgumentException("请按原道路方向选择两端，核对节点朝向");
                work.edit(d.a,d.b,d.template,old.bank(),old.radius(),old.gradeA());
            }
            work.alignRail(d.a,d.b,d.rail);
            return work;
        }
        if(d.rail!=null) {
            if(!d.rail.equals(RoadRail.read(level,d.a,d.b)))throw new IllegalArgumentException("轨道已改变，请重新预览");
            var segments=new ArrayList<>(store.snapshot().segments());
            for(var old:segments)if(key.equals(RoadData.EdgeKey.of(old.a(),old.b())) && old.rail()==null)
                throw new IllegalArgumentException("同一位置已有普通道路，不能直接覆盖");
            segments.removeIf(old->key.equals(RoadData.EdgeKey.of(old.a(),old.b())));
            segments.add(new RoadData.Segment(d.a,d.b,d.dirA,d.dirB,d.template,0,0,0,0,true,Set.of(),d.rail));
            work.restoreSegments(segments);
            return work;
        }
        if (store.snapshot().segments().stream().noneMatch(s -> key.equals(RoadData.EdgeKey.of(s.a(), s.b()))))
            work.connect(d.a, d.b, d.dirA, d.dirB, d.template);
        work.edit(d.a, d.b, d.template, d.bank, d.radius, d.gradeA);
        work.edit(d.b, d.a, d.template, d.bank, d.radius, d.gradeB);
        var draft = store.draft();
        draft.restoreSegments(work.snapshot().segments());
        return draft;
    }
}
