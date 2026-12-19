# -*- coding: utf-8 -*-
"""注册龙门架：ModBlocks / ClientSetup / ClientScreens / Lupai / lang / 资源 json。"""
import io, json

# ---------- ClientScreens ----------
P = r'src\main\java\com\hzy\lupai\client\ClientScreens.java'
s = io.open(P, encoding='utf-8').read()
if 'openGantryEdit' not in s:
    idx = s.rstrip().rfind('}')
    s = s[:idx].rstrip() + '\n\n    /** 龙门架编辑界面（手持扳手右击） */\n    public static void openGantryEdit(BlockPos pos) {\n        Minecraft.getInstance().setScreen(new GantryEditScreen(pos));\n    }\n}\n'
    io.open(P, 'w', encoding='utf-8').write(s)
    print('ClientScreens openGantryEdit')

# ---------- ModBlocks ----------
P = r'src\main\java\com\hzy\lupai\block\ModBlocks.java'
s = io.open(P, encoding='utf-8').read()
if '"gantry"' not in s:
    anchor = '    /** 创造模式标签 */'
    add = '''    /** 龙门架：双主杆 + 桁架横梁，扳手编辑、每槽可单独挂标牌（GantryRenderer） */
    public static final RegistryObject<Block> GANTRY = BLOCKS.register("gantry",
            () -> new GantryBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.METAL).strength(2.0f).noOcclusion().dynamicShape().lightLevel(s -> 0)));
    public static final RegistryObject<Item> GANTRY_ITEM = ITEMS.register("gantry",
            () -> new BlockItem(GANTRY.get(), new Item.Properties()));
    public static final RegistryObject<BlockEntityType<GantryBlockEntity>> GANTRY_BE =
            BLOCK_ENTITIES.register("gantry",
                    () -> BlockEntityType.Builder.of(GantryBlockEntity::new, GANTRY.get()).build(null));

'''
    assert anchor in s
    s = s.replace(anchor, add + anchor, 1)
    s = s.replace('''                        output.accept(SIGN_WRENCH.get());''', '''                        output.accept(GANTRY_ITEM.get());
                        output.accept(SIGN_WRENCH.get());''')
    io.open(P, 'w', encoding='utf-8').write(s)
    print('ModBlocks gantry 注册')

# ---------- ClientSetup ----------
P = r'src\main\java\com\hzy\lupai\client\ClientSetup.java'
s = io.open(P, encoding='utf-8').read()
if 'GantryRenderer' not in s:
    old = '        event.registerBlockEntityRenderer(ModBlocks.DECOR_BE.get(), DecorRenderer::new);'
    s = s.replace(old, old + '\n        event.registerBlockEntityRenderer(ModBlocks.GANTRY_BE.get(), GantryRenderer::new);', 1)
    io.open(P, 'w', encoding='utf-8').write(s)
    print('ClientSetup gantry renderer')

# ---------- Lupai ----------
P = r'src\main\java\com\hzy\lupai\Lupai.java'
s = io.open(P, encoding='utf-8').read()
if 'GantryNet.register' not in s:
    old = '        com.hzy.lupai.net.ChevronNet.register();'
    s = s.replace(old, old + '\n        com.hzy.lupai.net.GantryNet.register();', 1)
    io.open(P, 'w', encoding='utf-8').write(s)
    print('Lupai GantryNet')

# ---------- lang ----------
for fn, nm in (('zh_cn.json', '龙门架'), ('en_us.json', 'Gantry')):
    p = r'src\main\resources\assets\lupai\lang' + '\\' + fn
    d = json.loads(io.open(p, encoding='utf-8-sig').read())
    d['block.lupai.gantry'] = nm
    io.open(p, 'w', encoding='utf-8').write(json.dumps(d, ensure_ascii=False, indent=2))

# ---------- 资源 json ----------
R = r'src\main\resources\assets\lupai'
json.dump({'variants': {'facing=' + f: {'model': 'lupai:block/decor/gantry'} for f in ('north', 'east', 'south', 'west')}},
          open(R + r'\blockstates\gantry.json', 'w'), indent=2)
json.dump({'textures': {'particle': 'lupai:sign/metal'}}, open(R + r'\models\block\decor\gantry.json', 'w'), indent=2)
json.dump({'parent': 'minecraft:item/generated', 'textures': {'layer0': 'lupai:item/gantry'}},
          open(R + r'\models\item\gantry.json', 'w'), indent=2)

from PIL import Image, ImageDraw
icon = Image.new('RGBA', (32, 32), (0, 0, 0, 0))
d = ImageDraw.Draw(icon)
d.rectangle([5, 6, 6, 30], fill=(90, 94, 100, 255)); d.rectangle([25, 6, 26, 30], fill=(90, 94, 100, 255))
d.rectangle([5, 6, 26, 7], fill=(150, 152, 158, 255)); d.rectangle([5, 11, 26, 12], fill=(120, 122, 128, 255))
d.rectangle([11, 8, 20, 14], fill=(20, 110, 50, 255)); d.rectangle([13, 9, 18, 10], fill=(245, 245, 245, 255))
icon.save(R + r'\textures\item\gantry.png')
print('gantry 资源 json / 图标 已写')
