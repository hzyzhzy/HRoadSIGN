# -*- coding: utf-8 -*-
"""把高速公路信息屏接进 ModBlocks / ClientSetup / ClientScreens / Lupai / 资源。"""
import io, json, os

# ---------------- ModBlocks ----------------
P = r'src\main\java\com\hzy\lupai\block\ModBlocks.java'
s = io.open(P, encoding='utf-8').read()
if 'HIGHWAY_INFO_SCREEN' not in s:
    old = '''    public static final RegistryObject<BlockEntityType<TrafficLightBlockEntity>> TRAFFIC_LIGHT_BE =
            BLOCK_ENTITIES.register("traffic_light",
                    () -> BlockEntityType.Builder.of(TrafficLightBlockEntity::new,
                            TRAFFIC_LIGHT.get()).build(null));'''
    new = old + '''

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
                            HIGHWAY_INFO_SCREEN.get()).build(null));'''
    assert old in s, 'ModBlocks TRAFFIC_LIGHT_BE 锚点未匹配'
    s = s.replace(old, new, 1)

    old = '''                        output.accept(TRAFFIC_LIGHT_ITEM.get());'''
    new = old + '''
                        output.accept(HIGHWAY_INFO_SCREEN_ITEM.get());'''
    assert old in s, 'TAB 锚点未匹配'
    s = s.replace(old, new, 1)
    io.open(P, 'w', encoding='utf-8').write(s)
    print('ModBlocks: 已注册 highway_info_screen')
else:
    print('ModBlocks: 已有 HIGHWAY_INFO_SCREEN')

# ---------------- ClientSetup ----------------
P2 = r'src\main\java\com\hzy\lupai\client\ClientSetup.java'
s2 = io.open(P2, encoding='utf-8').read()
if 'HighwayInfoScreenRenderer' not in s2:
    old = '''        event.registerBlockEntityRenderer(ModBlocks.TRAFFIC_LIGHT_BE.get(), TrafficLightRenderer::new);'''
    new = old + '''
        event.registerBlockEntityRenderer(ModBlocks.HIGHWAY_INFO_SCREEN_BE.get(), HighwayInfoScreenRenderer::new);'''
    assert old in s2, 'ClientSetup 锚点未匹配'
    s2 = s2.replace(old, new, 1)
    io.open(P2, 'w', encoding='utf-8').write(s2)
    print('ClientSetup: 已注册 HighwayInfoScreenRenderer')
else:
    print('ClientSetup: 已有')

# ---------------- ClientScreens ----------------
P3 = r'src\main\java\com\hzy\lupai\client\ClientScreens.java'
s3 = io.open(P3, encoding='utf-8').read()
if 'openInfoScreenEdit' not in s3:
    old = '''    public static void openArmEdit(BlockPos pos) {
        Minecraft.getInstance().setScreen(new ArmEditScreen(pos));
    }'''
    new = old + '''

    /** 高速公路信息屏的编辑界面（横杆长度 / 页文字 / 翻页动画 / 颜色） */
    public static void openInfoScreenEdit(BlockPos pos) {
        Minecraft.getInstance().setScreen(new InfoScreenEditScreen(pos));
    }'''
    assert old in s3, 'ClientScreens 锚点未匹配'
    s3 = s3.replace(old, new, 1)
    io.open(P3, 'w', encoding='utf-8').write(s3)
    print('ClientScreens: 已加 openInfoScreenEdit')
else:
    print('ClientScreens: 已有')

# ---------------- Lupai ----------------
P4 = r'src\main\java\com\hzy\lupai\Lupai.java'
s4 = io.open(P4, encoding='utf-8').read()
if 'InfoScreenNet' not in s4:
    old = '''        com.hzy.lupai.net.ArmNet.register();'''
    new = old + '''
        com.hzy.lupai.net.InfoScreenNet.register();'''
    assert old in s4, 'Lupai 注册锚点未匹配'
    s4 = s4.replace(old, new, 1)
    io.open(P4, 'w', encoding='utf-8').write(s4)
    print('Lupai: 已注册 InfoScreenNet')
else:
    print('Lupai: 已有')

# ---------------- 资源 ----------------
res = r'src\main\resources\assets\lupai'
# blockstate
bs = {
    "variants": {
        "facing=north": {"model": "lupai:block/highway_info_screen"},
        "facing=east": {"model": "lupai:block/highway_info_screen", "y": 90},
        "facing=south": {"model": "lupai:block/highway_info_screen", "y": 180},
        "facing=west": {"model": "lupai:block/highway_info_screen", "y": 270}
    }
}
io.open(os.path.join(res, r'blockstates\highway_info_screen.json'), 'w', encoding='utf-8').write(json.dumps(bs))
io.open(os.path.join(res, r'models\block\highway_info_screen.json'), 'w', encoding='utf-8').write(
    json.dumps({"textures": {"particle": "lupai:item/highway_info_screen"}}))
io.open(os.path.join(res, r'models\item\highway_info_screen.json'), 'w', encoding='utf-8').write(
    json.dumps({"parent": "item/generated", "textures": {"layer0": "lupai:item/highway_info_screen"}}))
print('资源 JSON 已写')

# 物品图标：复制 traffic_light.png 作为占位（16x16）
src_png = os.path.join(res, r'textures\item\traffic_light.png')
dst_png = os.path.join(res, r'textures\item\highway_info_screen.png')
if os.path.isfile(src_png):
    import shutil
    shutil.copyfile(src_png, dst_png)
    print('已复制物品图标')

# 语言
for name, val in (('zh_cn', '高速公路信息屏'), ('en_us', 'Highway Information Screen')):
    p = os.path.join(res, 'lang', name + '.json')
    d = json.load(open(p, encoding='utf-8'))
    d['block.lupai.highway_info_screen'] = val
    d['item.lupai.highway_info_screen'] = val
    d['tooltip.lupai.highway_info_screen.use'] = '手持扳手右击：编辑横杆长度 / 每页文字 / 翻页动画'
    d['tooltip.lupai.highway_info_screen.shift'] = '潜行右击：重置'
    json.dump(d, open(p, 'w', encoding='utf-8'), ensure_ascii=False, indent=2)
    print('语言已写', p)
