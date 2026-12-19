# -*- coding: utf-8 -*-
"""新增「双面海报牌」物品：Kind.POSTER2 + sign_poster2 方块/物品 + 渲染切换。

原 POSTER 保持不变（仍然单面，用 big.obj）。
"""
import io, sys

# ---------- 1) SignBlock.Kind 加 POSTER2 ----------
P = r'src\main\java\com\hzy\lupai\block\SignBlock.java'
s = io.open(P, encoding='utf-8').read()
if 'POSTER2' not in s:
    s = s.replace('public enum Kind {SMALL, BIG, POSTER}',
                  'public enum Kind {SMALL, BIG, POSTER, /** 双面海报牌：整块牌外移，另一侧镜像一份，左右可分别选图 */ POSTER2}')

    # 原 POSTER 判断处补上 POSTER2
    # use() 打开选图界面 / 潜行循环切图
    s = s.replace('''        if (sbe != null && holdsTool) {
            if (level.isClientSide) {
                if (!player.isShiftKeyDown()) {
                    if (kind == Kind.POSTER) {''',
'''        if (sbe != null && holdsTool) {
            if (level.isClientSide) {
                if (!player.isShiftKeyDown()) {
                    if (kind == Kind.POSTER || kind == Kind.POSTER2) {''', 1)

    s = s.replace('''        if (sbe != null && holdsTool) {
            if (level.isClientSide) {
                if (player.isShiftKeyDown()) {
                    if (kind == Kind.POSTER) {''',
'''        if (sbe != null && holdsTool) {
            if (level.isClientSide) {
                if (player.isShiftKeyDown()) {
                    if (kind == Kind.POSTER || kind == Kind.POSTER2) {''', 1)

    # 其它 Kind.POSTER 判断（fillContent 不走路网 / 大牌判定 / 找最近海报牌）
    s = s.replace('state.getBlock() instanceof SignBlock sb0 && sb0.kind() == Kind.POSTER',
                  'state.getBlock() instanceof SignBlock sb0 && (sb0.kind() == Kind.POSTER || sb0.kind() == Kind.POSTER2)')
    s = s.replace('&& (sb.kind() == Kind.BIG || sb.kind() == Kind.POSTER);',
                  '&& (sb.kind() == Kind.BIG || sb.kind() == Kind.POSTER || sb.kind() == Kind.POSTER2);')
    s = s.replace('if (!(st.getBlock() instanceof SignBlock sb) || sb.kind() != Kind.POSTER) continue;',
                  'if (!(st.getBlock() instanceof SignBlock sb) || (sb.kind() != Kind.POSTER && sb.kind() != Kind.POSTER2)) continue;')

    # 物品提示文字
    s = s.replace('String kindName = (kind == Kind.SMALL) ? "§b小牌§r" : "§b大牌§r";',
                  'String kindName = (kind == Kind.SMALL) ? "§b小牌§r" : (kind == Kind.POSTER2 ? "§b双面海报牌§r" : "§b大牌§r");')
    io.open(P, 'w', encoding='utf-8').write(s)
    print('SignBlock: 已加 Kind.POSTER2 并补全判断')
else:
    print('SignBlock: POSTER2 已存在')

# ---------- 2) ModBlocks 注册 ----------
P2 = r'src\main\java\com\hzy\lupai\block\ModBlocks.java'
s2 = io.open(P2, encoding='utf-8').read()
if 'POSTER_SIGN2' not in s2:
    anchor = '''    /** 海报牌（复用大牌模型，牌面换成自定义图片） */
    public static final RegistryObject<Block> POSTER_SIGN = BLOCKS.register("sign_poster",
            () -> new SignBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.METAL)
                    .strength(2.0f)
                    .noOcclusion()
                    .dynamicShape()
                    .lightLevel(s -> 0),
                    SignBlock.Kind.POSTER));'''
    add = anchor + '''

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
                    SignBlock.Kind.POSTER2));'''
    assert anchor in s2
    s2 = s2.replace(anchor, add, 1)

    anchor2 = '''    public static final RegistryObject<Item> POSTER_SIGN_ITEM = ITEMS.register("sign_poster",
            () -> new BlockItem(POSTER_SIGN.get(), new Item.Properties()));'''
    add2 = anchor2 + '''

    public static final RegistryObject<Item> POSTER_SIGN2_ITEM = ITEMS.register("sign_poster2",
            () -> new BlockItem(POSTER_SIGN2.get(), new Item.Properties()));'''
    assert anchor2 in s2
    s2 = s2.replace(anchor2, add2, 1)

    # 方块实体类型：把新方块加进 SignBlockEntity 的列表
    s2 = s2.replace('SMALL_SIGN.get(), BIG_SIGN.get(), POSTER_SIGN.get()).build(null));',
                    'SMALL_SIGN.get(), BIG_SIGN.get(), POSTER_SIGN.get(), POSTER_SIGN2.get()).build(null));')
    # 创造模式标签
    s2 = s2.replace('output.accept(POSTER_SIGN_ITEM.get());',
                    'output.accept(POSTER_SIGN_ITEM.get());\n                        output.accept(POSTER_SIGN2_ITEM.get());')
    io.open(P2, 'w', encoding='utf-8').write(s2)
    print('ModBlocks: 已注册 sign_poster2 方块/物品/方块实体')
else:
    print('ModBlocks: POSTER_SIGN2 已存在')

# ---------- 3) 语言 ----------
import json, os
for name, val in (('en_us', 'Double Poster Sign'), ('zh_cn', '双面海报路牌')):
    p = 'src/main/resources/assets/lupai/lang/%s.json' % name
    if not os.path.isfile(p):
        continue
    d = json.load(open(p, encoding='utf-8'))
    if d.get('block.lupai.sign_poster2') != val:
        d['block.lupai.sign_poster2'] = val
        json.dump(d, open(p, 'w', encoding='utf-8'), ensure_ascii=False, indent=2)
        print('语言已写', p)
