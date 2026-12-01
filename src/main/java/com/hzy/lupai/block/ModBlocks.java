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

    public static final RegistryObject<Item> SMALL_SIGN_ITEM = ITEMS.register("sign_small",
            () -> new BlockItem(SMALL_SIGN.get(), new Item.Properties()));

    public static final RegistryObject<Item> BIG_SIGN_ITEM = ITEMS.register("sign_big",
            () -> new BlockItem(BIG_SIGN.get(), new Item.Properties()));

    public static final RegistryObject<Item> POSTER_SIGN_ITEM = ITEMS.register("sign_poster",
            () -> new BlockItem(POSTER_SIGN.get(), new Item.Properties()));

    /** 路牌扳手：右击路牌切换主题，潜行右击重置并清缓存 */
    public static final RegistryObject<Item> SIGN_WRENCH = ITEMS.register("sign_wrench",
            () -> new com.hzy.lupai.item.SignWrenchItem(new Item.Properties().stacksTo(1)));

    public static final RegistryObject<BlockEntityType<SignBlockEntity>> SIGN_BE =
            BLOCK_ENTITIES.register("sign",
                    () -> BlockEntityType.Builder.of(SignBlockEntity::new,
                            SMALL_SIGN.get(), BIG_SIGN.get(), POSTER_SIGN.get()).build(null));

    /**
     * 交通信号杆（红绿灯）。
     * <p>
     * 主杆和横杆都由 {@code com.hzy.lupai.client.TrafficLightRenderer} 自绘，方块只占放下那一格。
     * 横杆长度可编辑（扳手右击 → 界面），长度存在 BE 里、由服务端下发，所有客户端看到的一致。
     */
    public static final RegistryObject<Block> TRAFFIC_LIGHT = BLOCKS.register("traffic_light",
            () -> new TrafficLightBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.METAL)
                    .strength(2.0f)
                    .noOcclusion()
                    .dynamicShape()));

    public static final RegistryObject<Item> TRAFFIC_LIGHT_ITEM = ITEMS.register("traffic_light",
            () -> new BlockItem(TRAFFIC_LIGHT.get(), new Item.Properties()));

    public static final RegistryObject<BlockEntityType<TrafficLightBlockEntity>> TRAFFIC_LIGHT_BE =
            BLOCK_ENTITIES.register("traffic_light",
                    () -> BlockEntityType.Builder.of(TrafficLightBlockEntity::new,
                            TRAFFIC_LIGHT.get()).build(null));

    /** 创造模式标签 */
    public static final RegistryObject<CreativeModeTab> TAB = TABS.register("main",
            () -> CreativeModeTab.builder()
                    .title(Component.translatable("itemGroup.lupai"))
                    .icon(() -> new ItemStack(SMALL_SIGN_ITEM.get()))
                    .displayItems((params, output) -> {
                        output.accept(SMALL_SIGN_ITEM.get());
                        output.accept(BIG_SIGN_ITEM.get());
                        output.accept(POSTER_SIGN_ITEM.get());
                        output.accept(TRAFFIC_LIGHT_ITEM.get());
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
