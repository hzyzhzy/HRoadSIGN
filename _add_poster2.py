# -*- coding: utf-8 -*-
import io, os

p = r'C:\Users\hzy\mcstudio\HZY Road Signs\src\main\java\com\hzy\lupai\block\ModBlocks.java'
s = io.open(p, encoding='utf-8').read()

if 'sign_poster' not in s:
    old = '''    public static final RegistryObject<Item> SMALL_SIGN_ITEM = ITEMS.register("sign_small",'''
    new = '''    /** 海报牌（复用大牌模型，牌面换成自定义图片） */
    public static final RegistryObject<Block> POSTER_SIGN = BLOCKS.register("sign_poster",
            () -> new SignBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.METAL)
                    .strength(2.0f)
                    .noOcclusion()
                    .dynamicShape()
                    .lightLevel(s -> 0),
                    SignBlock.Kind.POSTER));

    public static final RegistryObject<Item> SMALL_SIGN_ITEM = ITEMS.register("sign_small",'''
    assert old in s
    s = s.replace(old, new, 1)

if 'POSTER_SIGN_ITEM' not in s:
    old = '''    public static final RegistryObject<Item> BIG_SIGN_ITEM = ITEMS.register("sign_big",
            () -> new BlockItem(BIG_SIGN.get(), new Item.Properties()));'''
    assert old in s
    s = s.replace(old, old + '''

    public static final RegistryObject<Item> POSTER_SIGN_ITEM = ITEMS.register("sign_poster",
            () -> new BlockItem(POSTER_SIGN.get(), new Item.Properties()));''', 1)

old = '''                            SMALL_SIGN.get(), BIG_SIGN.get()).build(null));'''
if old in s:
    s = s.replace(old, '''                            SMALL_SIGN.get(), BIG_SIGN.get(), POSTER_SIGN.get()).build(null));''', 1)

old = '''                        output.accept(BIG_SIGN_ITEM.get());'''
if old in s and 'output.accept(POSTER_SIGN_ITEM.get());' not in s:
    s = s.replace(old, old + '''
                        output.accept(POSTER_SIGN_ITEM.get());''', 1)

io.open(p, 'w', encoding='utf-8').write(s)
print('ModBlocks ok:', 'sign_poster' in s, 'POSTER_SIGN_ITEM' in s, 'POSTER_SIGN.get()).build' in s)
