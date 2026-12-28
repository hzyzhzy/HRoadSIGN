package com.hzy.lupai.block;

import com.hzy.lupai.Lupai;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/**
  * 方块 / 物品 / 方块实体 注册。
 */
public final class ModBlocks {

    public static final DeferredRegister<Block> BLOCKS =
            DeferredRegister.create(ForgeRegistries.BLOCKS, Lupai.MOD_ID);
    public static final DeferredRegister<Item> ITEMS =
            DeferredRegister.create(ForgeRegistries.ITEMS, Lupai.MOD_ID);
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(ForgeRegistries.BLOCK_ENTITY_TYPES, Lupai.MOD_ID);
    public static final DeferredRegister<CreativeModeTab> TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, Lupai.MOD_ID);

    /** 小牌（两块牌式路名牌） */
    public static final RegistryObject<Block> SMALL_SIGN = BLOCKS.register("sign_small",
            () -> new SignBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.METAL)
                    .strength(1.5f)
                    .noOcclusion()
                    .dynamicShape()
                    .lightLevel(s -> 0),
                    SignBlock.Kind.SMALL));

    public static final RegistryObject<Block> SMALL_JP = BLOCKS.register("sign_small_jp", () -> new RegionalSignBlock(RegionalSignBlock.Style.JP));
    public static final RegistryObject<Block> SMALL_HK = BLOCKS.register("sign_small_hk", () -> new RegionalSignBlock(RegionalSignBlock.Style.HK));
    public static final RegistryObject<Block> SMALL_US = BLOCKS.register("sign_small_us", () -> new RegionalSignBlock(RegionalSignBlock.Style.US));
    public static final RegistryObject<Block> SMALL_SH = BLOCKS.register("sign_small_sh", () -> new RegionalSignBlock(RegionalSignBlock.Style.SH));

    /** 大牌（门架式路口指路牌 6×4） */
    public static final RegistryObject<Block> BIG_SIGN = BLOCKS.register("sign_big",
            () -> new SignBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.METAL)
                    .strength(2.0f)
                    .noOcclusion()
                    .dynamicShape()
                    .lightLevel(s -> 0),
                    SignBlock.Kind.BIG));

    /** 海报牌（复用大牌模型，牌面换成自定义图片） */
    public static final RegistryObject<Block> POSTER_SIGN = BLOCKS.register("sign_poster",
            () -> new SignBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.METAL)
                    .strength(2.0f)
                    .noOcclusion()
                    .dynamicShape()
                    .lightLevel(s -> 0),
                    SignBlock.Kind.POSTER));

    /**
      * 双面海报牌：主杆两侧各一块牌面（整块牌外移 + 镜像），左右可以分别选图。
      * 用单独的 poster2.obj（在 big.obj 基础上镜像生成），原海报牌不受影响。
     */
    public static final RegistryObject<Block> POSTER_SIGN2 = BLOCKS.register("sign_poster2",
            () -> new SignBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.METAL)
                    .strength(2.0f)
                    .noOcclusion()
                    .dynamicShape()
                    .lightLevel(s -> 0),
                    SignBlock.Kind.POSTER2));

    /**
      * 施工警示立牌（2 格高，画面由 WarningSignRenderer 绘制）。
      * 贴图是抠过背景的透明 PNG，渲染用 cutout，透明区会被丢弃 —— 所以看到的是角色轮廓。
     */
    public static final RegistryObject<Block> WARNING_SIGN = BLOCKS.register("warning_sign",
            () -> new WarningSignBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_ORANGE)
                    .strength(1.0f)
                    .noOcclusion()
                    .dynamicShape()
                    .lightLevel(s -> 0)));

    public static final RegistryObject<Item> SMALL_SIGN_ITEM = ITEMS.register("sign_small",
            () -> new BlockItem(SMALL_SIGN.get(), new Item.Properties()));

    public static final RegistryObject<Item> SMALL_JP_ITEM = ITEMS.register("sign_small_jp", () -> new BlockItem(SMALL_JP.get(), new Item.Properties()));
    public static final RegistryObject<Item> SMALL_HK_ITEM = ITEMS.register("sign_small_hk", () -> new BlockItem(SMALL_HK.get(), new Item.Properties()));
    public static final RegistryObject<Item> SMALL_US_ITEM = ITEMS.register("sign_small_us", () -> new BlockItem(SMALL_US.get(), new Item.Properties()));
    public static final RegistryObject<Item> SMALL_SH_ITEM = ITEMS.register("sign_small_sh", () -> new BlockItem(SMALL_SH.get(), new Item.Properties()));

    public static final RegistryObject<Item> BIG_SIGN_ITEM = ITEMS.register("sign_big",
            () -> new BlockItem(BIG_SIGN.get(), new Item.Properties()));

    public static final RegistryObject<Item> POSTER_SIGN_ITEM = ITEMS.register("sign_poster",
            () -> new BlockItem(POSTER_SIGN.get(), new Item.Properties()));

    public static final RegistryObject<Item> POSTER_SIGN2_ITEM = ITEMS.register("sign_poster2",
            () -> new BlockItem(POSTER_SIGN2.get(), new Item.Properties()));

    public static final RegistryObject<Item> WARNING_SIGN_ITEM = ITEMS.register("warning_sign",
            () -> new BlockItem(WARNING_SIGN.get(), new Item.Properties()));
    /** 道路标牌方块（单柱上下双槽，模型 ylupai2） */
    public static final RegistryObject<Block> ROAD_SIGN = BLOCKS.register("road_sign",
            () -> new RoadSignBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.METAL)
                    .strength(1.5f)
                    .noOcclusion()));
    public static final RegistryObject<Item> ROAD_SIGN_ITEM = ITEMS.register("road_sign",
            () -> new com.hzy.lupai.item.RoadSignItem(ROAD_SIGN.get(), new Item.Properties()));

    /** 铜字方块：双面铜质文字，动态 PBR/法线贴图与逐方块远景低清图。 */
    public static final RegistryObject<Block> COPPER_TEXT = BLOCKS.register("copper_text",
            () -> new CopperTextBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_ORANGE).strength(1.5f).noOcclusion().dynamicShape()
                    .lightLevel(state -> 0)));
    public static final RegistryObject<Item> COPPER_TEXT_ITEM = ITEMS.register("copper_text",
            () -> new BlockItem(COPPER_TEXT.get(), new Item.Properties()));

    /** 路牌扳手：右击路牌切换主题，潜行右击重置并清缓存 */
    public static final RegistryObject<Item> SIGN_WRENCH = ITEMS.register("sign_wrench",
            () -> new com.hzy.lupai.item.SignWrenchItem(new Item.Properties().stacksTo(1)));

    /**
      * 道路测绘工具：客户端由 Forge 交互事件分发，物品本身不发包、不挖方块、不触发原版方块交互。
      * 创造栏与 /give 都通过这个物品注册项取得。
     */
    public static final RegistryObject<Item> ROAD_TOOL = ITEMS.register("road_tool",
            () -> new com.hzy.lupai.road.RoadToolItem(new Item.Properties().stacksTo(1)));

    /**
      * 整格桥梁支座；24 个方向共用支座模型，只切换顶面标记。
     */
    public static final RegistryObject<Block> ROAD_NODE = BLOCKS.register("road_node",
            () -> new com.hzy.lupai.road.RoadNodeBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_BLACK)
                    .strength(0.4f)
                    .noOcclusion()
                    .dynamicShape()
                    .lightLevel(state -> 0)));
    public static final RegistryObject<Item> ROAD_NODE_ITEM = ITEMS.register("road_node",
            () -> new BlockItem(ROAD_NODE.get(), new Item.Properties()));

    /** 裁剪路面承重方块：无方块实体、无 tick，形状由 RoadSurfaces 按路段实时查询。 */
    public static final RegistryObject<Block> ROAD_SURFACE = BLOCKS.register("road_surface",
            () -> new com.hzy.lupai.road.RoadSurfaceBlock(BlockBehaviour.Properties.of()
                    .strength(0.5f)
                    .noCollission()
                    .noOcclusion()
                    .dynamicShape()
                    .noLootTable()
                    .lightLevel(state -> 0)));

    public static final RegistryObject<BlockEntityType<SignBlockEntity>> SIGN_BE =
            BLOCK_ENTITIES.register("sign",
                    () -> BlockEntityType.Builder.of(SignBlockEntity::new,
                            SMALL_SIGN.get(), SMALL_JP.get(), SMALL_HK.get(), SMALL_US.get(), SMALL_SH.get(),
                            BIG_SIGN.get(), POSTER_SIGN.get(), POSTER_SIGN2.get()).build(null));

    /**
      * 交通信号杆（红绿灯）。
      * <p>
      * 主杆和横杆都由 com.hzy.lupai.client.TrafficLightRenderer 自绘，方块只占放下那一格。
      * 横杆长度可编辑（扳手右击 → 界面），长度存在 BE 里、由服务端下发，所有客户端看到的一致。
     */
    public static final RegistryObject<Block> TRAFFIC_LIGHT = BLOCKS.register("traffic_light",
            () -> new TrafficLightBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.METAL)
                    .strength(2.0f)
                    .noOcclusion()
                    .dynamicShape()
                    // lightLevel 必须压到很低（3）。
                    // 之前给 13，等于把这根杆当成火把：方块光把杆身自己也照亮，
                    // 米白的金属贴图直接泛白，和周围差出一大截 —— 就是「灯杆和周围不是一个亮度」。
                    // 灯面现在靠 emissive 自己发亮，不再需要靠方块光；给 3 只是留一点
                    // 地面/墙面的照明感，不至于整根杆发光。
                    .lightLevel(state -> 3)));

    public static final RegistryObject<Item> TRAFFIC_LIGHT_ITEM = ITEMS.register("traffic_light",
            () -> new BlockItem(TRAFFIC_LIGHT.get(), new Item.Properties()));

    /**
      * 灯杆复制工具：右键灯杆取配置，右键别处摆一根一样的。
      * 手动填的路名会搬过去，自动算出来的到新位置重新取。
     */
    public static final RegistryObject<Item> TRAFFIC_LIGHT_COPIER = ITEMS.register("traffic_light_copier",
            () -> new com.hzy.lupai.item.TrafficLightCopierItem(new Item.Properties().stacksTo(1)));
    /** 路灯批量摆放工具：右键目标位置打开设置界面，按配置成排施工。 */
    public static final RegistryObject<Item> LAMP_PLACER = ITEMS.register("lamp_placer",
            () -> new com.hzy.lupai.item.LampPlacerItem(new Item.Properties().stacksTo(1)));

    public static final RegistryObject<BlockEntityType<WarningSignBlockEntity>> WARNING_SIGN_BE =
            BLOCK_ENTITIES.register("warning_sign",
                    () -> BlockEntityType.Builder.of(WarningSignBlockEntity::new,
                            WARNING_SIGN.get()).build(null));
    public static final RegistryObject<BlockEntityType<RoadSignBlockEntity>> ROAD_SIGN_BE =
            BLOCK_ENTITIES.register("road_sign",
                    () -> BlockEntityType.Builder.of(RoadSignBlockEntity::new,
                            ROAD_SIGN.get()).build(null));
    public static final RegistryObject<BlockEntityType<CopperTextBlockEntity>> COPPER_TEXT_BE =
            BLOCK_ENTITIES.register("copper_text",
                    () -> BlockEntityType.Builder.of(CopperTextBlockEntity::new,
                            COPPER_TEXT.get()).build(null));

    public static final RegistryObject<BlockEntityType<TrafficLightBlockEntity>> TRAFFIC_LIGHT_BE =
            BLOCK_ENTITIES.register("traffic_light",
                    () -> BlockEntityType.Builder.of(TrafficLightBlockEntity::new,
                            TRAFFIC_LIGHT.get()).build(null));

    /**
      * 高速公路信息屏：主杆 + 横杆 + LED 点阵屏（渲染/几何在 HighwayInfoScreenRenderer）。
      * 横杆长度用扳手右击编辑；屏幕长度随横杆变化；每块屏可编辑每页文字 / 翻页动画 / 颜色。
     */
    public static final RegistryObject<Block> HIGHWAY_INFO_SCREEN = BLOCKS.register("highway_info_screen",
            () -> new HighwayInfoScreenBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.METAL)
                    .strength(2.0f)
                    .noOcclusion()
                    .dynamicShape()
                    .lightLevel(state -> 4)));

    public static final RegistryObject<Item> HIGHWAY_INFO_SCREEN_ITEM = ITEMS.register("highway_info_screen",
            () -> new BlockItem(HIGHWAY_INFO_SCREEN.get(), new Item.Properties()));

    public static final RegistryObject<BlockEntityType<HighwayInfoScreenBlockEntity>> HIGHWAY_INFO_SCREEN_BE =
            BLOCK_ENTITIES.register("highway_info_screen",
                    () -> BlockEntityType.Builder.of(HighwayInfoScreenBlockEntity::new,
                            HIGHWAY_INFO_SCREEN.get()).build(null));

    // 道路装饰（NTE 交通与道路资源包）

    /** 装饰方块（顺序 = 物品栏顺序） */
    public static final String[] DECOR_IDS = {
            "delineator_post",
            "fishbone_line_a", "fishbone_line_b",
            "guardrail_double_wave", "guardrail_triple_wave",
            "highway_median",
            "divider_barrier_1", "divider_barrier_2", "divider_barrier_3",
            "guardrail_concrete_side", "guardrail_concrete_center",
            "guardrail_bridge_1", "guardrail_bridge_2",
            "divider_barrier_miku",
            "chevron_bent_left", "chevron_bent_right", "chevron_bent_right_rev",
            "chevron_straight_left", "chevron_straight_right",
            "chevron_straight_left_s", "chevron_straight_right_s",
            "road_stud",
            "street_lamp",
    };
    public static final java.util.List<RegistryObject<Block>> DECOR_BLOCKS = new java.util.ArrayList<>();
    public static final java.util.List<RegistryObject<Item>> DECOR_ITEMS = new java.util.ArrayList<>();

    static {
        for (String id : DECOR_IDS) {
            RegistryObject<Block> b = BLOCKS.register(id, () -> {
                BlockBehaviour.Properties p = BlockBehaviour.Properties.of()
                        .mapColor(MapColor.METAL).strength(1.0f).noOcclusion().dynamicShape();
                if (id.startsWith("fishbone")) p = p.noCollission();   // 鱼骨线：无碰撞
                // 初音式隔离栏：真实光源等级（照亮周围环境；颜色由光影包对该光源的着色/泛光决定）
                if ("divider_barrier_miku".equals(id)) p = p.lightLevel(state -> 10);
                if ("road_stud".equals(id)) return new RoadStudBlock(p);  // 道钉：可贴顶/侧/底面，6 向
                return new DecorBlock(p, id);
            });
            DECOR_BLOCKS.add(b);
            DECOR_ITEMS.add(ITEMS.register(id, () -> new BlockItem(b.get(), new Item.Properties())));
        }
    }

    public static final RegistryObject<BlockEntityType<DecorBlockEntity>> DECOR_BE =
            BLOCK_ENTITIES.register("decor",
                    () -> BlockEntityType.Builder.of(DecorBlockEntity::new,
                            DECOR_BLOCKS.stream().map(RegistryObject::get).toArray(Block[]::new)).build(null));

    /** 路灯用的不可见光源方块（lightLevel 15），由 street_lamp 自动在灯头位置放置/清除；不给物品、不进物品栏 */
    public static final RegistryObject<Block> LAMP_LIGHT = BLOCKS.register("lamp_light",
            () -> new LampLightBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.NONE)
                    .strength(-1.0f, 3600000.0f)
                    .noOcclusion().noCollission().dynamicShape()
                    .lightLevel(st -> 15)));

    /** 中国结节庆灯杆：复制灯杆杆体，加装左右塑料灯箱中国结、挂架和顶部灯臂。 */
    public static final RegistryObject<Block> FESTIVAL_POLE = BLOCKS.register("festival_pole",
            () -> new FestivalPoleBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.METAL)
                    .strength(1.5f)
                    .noOcclusion()
                    .dynamicShape()
                    .lightLevel(state -> 8)));
    public static final RegistryObject<Item> FESTIVAL_POLE_ITEM = ITEMS.register("festival_pole",
            () -> new BlockItem(FESTIVAL_POLE.get(), new Item.Properties()));
    public static final RegistryObject<BlockEntityType<FestivalPoleBlockEntity>> FESTIVAL_POLE_BE =
            BLOCK_ENTITIES.register("festival_pole",
                    () -> BlockEntityType.Builder.of(FestivalPoleBlockEntity::new, FESTIVAL_POLE.get()).build(null));

    /** 七款独立路灯：ID 顺序即“道路护栏与标线”栏顺序，全部共用 CITY_LAMP_BE。 */
    public static final String[] CITY_LAMP_IDS = {
            "lamp_crescent", "lamp_solar", "lamp_magnolia", "lamp_weather",
            "lamp_knot", "lamp_ribbon", "lamp_ink",
    };
    public static final java.util.List<RegistryObject<Block>> CITY_LAMP_BLOCKS = new java.util.ArrayList<>();
    public static final java.util.List<RegistryObject<Item>> CITY_LAMP_ITEMS = new java.util.ArrayList<>();

    static {
        for (String id : CITY_LAMP_IDS) {
            RegistryObject<Block> b = BLOCKS.register(id, () -> new CityLampBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.METAL)
                    .strength(1.5f)
                    .noOcclusion()
                    .dynamicShape()
                    .lightLevel(state -> 0), id));
            CITY_LAMP_BLOCKS.add(b);
            CITY_LAMP_ITEMS.add(ITEMS.register(id, () -> new BlockItem(b.get(), new Item.Properties())));
        }
    }

    public static final RegistryObject<BlockEntityType<CityLampBlockEntity>> CITY_LAMP_BE =
            BLOCK_ENTITIES.register("city_lamp",
                    () -> BlockEntityType.Builder.of(CityLampBlockEntity::new,
                            CITY_LAMP_BLOCKS.stream().map(RegistryObject::get).toArray(Block[]::new)).build(null));

    /** 道路护栏/隔离设施 —— 和路牌分开的独立创造模式物品栏 */
    public static final RegistryObject<CreativeModeTab> DECOR_TAB = TABS.register("decor",
            () -> CreativeModeTab.builder()
                    .title(Component.translatable("itemGroup.lupai.decor"))
                    .icon(() -> new ItemStack(DECOR_ITEMS.get(0).get()))
                    .displayItems((params, output) -> {
                        for (RegistryObject<Item> it : DECOR_ITEMS) output.accept(it.get());
                        output.accept(FESTIVAL_POLE_ITEM.get());
                        for (RegistryObject<Item> it : CITY_LAMP_ITEMS) output.accept(it.get());
                        output.accept(LAMP_PLACER.get());
                    })
                    .build());

    /** 龙门架：双主杆 + 桁架横梁，扳手编辑、每槽可单独挂标牌（GantryRenderer） */
    public static final RegistryObject<Block> GANTRY = BLOCKS.register("gantry",
            () -> new GantryBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.METAL).strength(2.0f).noOcclusion().dynamicShape().lightLevel(s -> 0)));
    public static final RegistryObject<Item> GANTRY_ITEM = ITEMS.register("gantry",
            () -> new BlockItem(GANTRY.get(), new Item.Properties()));
    public static final RegistryObject<BlockEntityType<GantryBlockEntity>> GANTRY_BE =
            BLOCK_ENTITIES.register("gantry",
                    () -> BlockEntityType.Builder.of(GantryBlockEntity::new, GANTRY.get()).build(null));

    /** 创造模式标签 */
    public static final RegistryObject<CreativeModeTab> TAB = TABS.register("main",
            () -> CreativeModeTab.builder()
                    .title(Component.translatable("itemGroup.lupai"))
                    .icon(() -> new ItemStack(SMALL_SIGN_ITEM.get()))
                    .displayItems((params, output) -> {
                        output.accept(SMALL_SIGN_ITEM.get());
                        output.accept(SMALL_JP_ITEM.get());
                        output.accept(SMALL_HK_ITEM.get());
                        output.accept(SMALL_US_ITEM.get());
                        output.accept(SMALL_SH_ITEM.get());
                        output.accept(BIG_SIGN_ITEM.get());
                        output.accept(POSTER_SIGN_ITEM.get());
                        output.accept(POSTER_SIGN2_ITEM.get());
                        output.accept(TRAFFIC_LIGHT_ITEM.get());
                        output.accept(HIGHWAY_INFO_SCREEN_ITEM.get());
                        output.accept(TRAFFIC_LIGHT_COPIER.get());
                        output.accept(WARNING_SIGN_ITEM.get());
                        output.accept(ROAD_SIGN_ITEM.get());
                        output.accept(COPPER_TEXT_ITEM.get());
                        output.accept(GANTRY_ITEM.get());
                        output.accept(ROAD_TOOL.get());
                        output.accept(ROAD_NODE_ITEM.get());
                        output.accept(SIGN_WRENCH.get());
                    })
                    .build());

    private ModBlocks() {
    }

    public static void register(IEventBus bus) {
        BLOCKS.register(bus);
        ITEMS.register(bus);
        BLOCK_ENTITIES.register(bus);
        TABS.register(bus);
        Lupai.LOG.info("方块与物品已注册");
    }
}
