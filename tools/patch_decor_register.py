# -*- coding: utf-8 -*-
"""注册道路装饰方块（护栏等）到 ModBlocks + ClientSetup + lang。"""
import io, json

# ---------------- ModBlocks ----------------
P = r'src\main\java\com\hzy\lupai\block\ModBlocks.java'
s = io.open(P, encoding='utf-8').read()
anchor = '    /** 创造模式标签 */'
assert anchor in s
block = '''    // ------------------------------------------------------------------ 道路装饰（NTE 交通与道路资源包）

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
    };
    public static final java.util.List<RegistryObject<Block>> DECOR_BLOCKS = new java.util.ArrayList<>();
    public static final java.util.List<RegistryObject<Item>> DECOR_ITEMS = new java.util.ArrayList<>();

    static {
        for (String id : DECOR_IDS) {
            RegistryObject<Block> b = BLOCKS.register(id, () -> {
                BlockBehaviour.Properties p = BlockBehaviour.Properties.of()
                        .mapColor(MapColor.METAL).strength(1.0f).noOcclusion().dynamicShape();
                if (id.startsWith("fishbone")) p = p.noCollission();   // 鱼骨线：无碰撞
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

    /** 道路护栏/隔离设施 —— 和路牌分开的独立创造模式物品栏 */
    public static final RegistryObject<CreativeModeTab> DECOR_TAB = TABS.register("decor",
            () -> CreativeModeTab.builder()
                    .title(Component.translatable("itemGroup.lupai.decor"))
                    .icon(() -> new ItemStack(DECOR_ITEMS.get(0).get()))
                    .displayItems((params, output) -> {
                        for (RegistryObject<Item> it : DECOR_ITEMS) output.accept(it.get());
                    })
                    .build());

'''
s = s.replace(anchor, block + anchor, 1)
io.open(P, 'w', encoding='utf-8').write(s)
print('ModBlocks 已加装饰方块')

# ---------------- ClientSetup ----------------
P = r'src\main\java\com\hzy\lupai\client\ClientSetup.java'
s = io.open(P, encoding='utf-8').read()
old = '        event.registerBlockEntityRenderer(ModBlocks.WARNING_SIGN_BE.get(), WarningSignRenderer::new);'
new = old + '\n        event.registerBlockEntityRenderer(ModBlocks.DECOR_BE.get(), DecorRenderer::new);'
assert old in s
s = s.replace(old, new, 1)
io.open(P, 'w', encoding='utf-8').write(s)
print('ClientSetup 已注册 DecorRenderer')

# ---------------- lang ----------------
NAMES_ZH = {
    'delineator_post': '道路轮廓桩',
    'fishbone_line_a': '道路划线鱼骨线（长）',
    'fishbone_line_b': '道路划线鱼骨线（短）',
    'guardrail_double_wave': '道路双波护栏',
    'guardrail_triple_wave': '道路三波护栏',
    'highway_median': '道路高速隔离带',
    'divider_barrier_1': '道路隔离栏1',
    'divider_barrier_2': '道路隔离栏2',
    'divider_barrier_3': '道路隔离栏3',
    'guardrail_concrete_side': '道路混凝土护栏（侧边式）',
    'guardrail_concrete_center': '道路混凝土护栏（中央式）',
    'guardrail_bridge_1': '道路桥梁护栏1',
    'guardrail_bridge_2': '道路桥梁护栏2',
    'divider_barrier_miku': '道路隔离栏（初音式）',
}
NAMES_EN = {
    'delineator_post': 'Road Delineator Post',
    'fishbone_line_a': 'Road Fishbone Marking (Long)',
    'fishbone_line_b': 'Road Fishbone Marking (Short)',
    'guardrail_double_wave': 'Double-Wave Guardrail',
    'guardrail_triple_wave': 'Triple-Wave Guardrail',
    'highway_median': 'Highway Median Barrier',
    'divider_barrier_1': 'Road Divider 1',
    'divider_barrier_2': 'Road Divider 2',
    'divider_barrier_3': 'Road Divider 3',
    'guardrail_concrete_side': 'Concrete Guardrail (Side)',
    'guardrail_concrete_center': 'Concrete Guardrail (Center)',
    'guardrail_bridge_1': 'Bridge Guardrail 1',
    'guardrail_bridge_2': 'Bridge Guardrail 2',
    'divider_barrier_miku': 'Road Divider (Miku Style)',
}
for fn, names, grp in (('zh_cn.json', NAMES_ZH, '道路护栏与标线'), ('en_us.json', NAMES_EN, 'Road Guardrails & Markings')):
    p = r'src\main\resources\assets\lupai\lang' + '\\' + fn
    raw = io.open(p, encoding='utf-8-sig').read()
    d = json.loads(raw)
    d['itemGroup.lupai.decor'] = grp
    for k, v in names.items():
        d['block.lupai.' + k] = v
    io.open(p, 'w', encoding='utf-8').write(json.dumps(d, ensure_ascii=False, indent=2))
    print('lang', fn, 'entries', len(d))
