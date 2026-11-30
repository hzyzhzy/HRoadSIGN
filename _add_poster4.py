# -*- coding: utf-8 -*-
import io

ROOT = r'C:\Users\hzy\mcstudio\HZY Road Signs\src\main\java\com\hzy\lupai'

# ---------------------------------------------------------------- BE: posterName
p = ROOT + r'\block\SignBlockEntity.java'
s = io.open(p, encoding='utf-8').read()

if 'posterName' not in s:
    s = s.replace('    private int posterIndex = -1;',
                  '''    private int posterIndex = -1;      // 图片在库里的序号（切换时的游标 / 兜底）
    private String posterName = "";     // 图片文件名 —— 真正用来取图，跨服/跨客户端更稳''', 1)

    s = s.replace('    public void setPosterIndex(int i) { this.posterIndex = i; setChanged(); }',
                  '''    public void setPosterIndex(int i) { this.posterIndex = i; setChanged(); }

    public String getPosterName() { return posterName == null ? "" : posterName; }

    public void setPosterName(String n) { this.posterName = n == null ? "" : n; setChanged(); }''', 1)

    s = s.replace('        tag.putInt("PosterIndex", posterIndex);',
                  '''        tag.putInt("PosterIndex", posterIndex);
        tag.putString("PosterName", getPosterName());''', 1)

    s = s.replace('        posterIndex = tag.contains("PosterIndex") ? tag.getInt("PosterIndex") : -1;',
                  '''        posterIndex = tag.contains("PosterIndex") ? tag.getInt("PosterIndex") : -1;
        posterName = tag.contains("PosterName") ? tag.getString("PosterName") : "";''', 1)

io.open(p, 'w', encoding='utf-8').write(s)
print('BE:', s.count('posterName'), s.count('PosterName'))


# ---------------------------------------------------------------- SignBlock: 工具右击轮换图片
p = ROOT + r'\block\SignBlock.java'
s = io.open(p, encoding='utf-8').read()

if 'cyclePoster' not in s:
    anchor = '''        BlockEntity be = level.getBlockEntity(pos);
        SignBlockEntity sbe = (be instanceof SignBlockEntity s) ? s : null;

        // 1) 手持本模组工具 → 交给工具（换主题 / 改内容 / 重新绑定……）
        ItemStack held = player.getItemInHand(hand);'''
    new = '''        BlockEntity be = level.getBlockEntity(pos);
        SignBlockEntity sbe = (be instanceof SignBlockEntity s) ? s : null;
        ItemStack held = player.getItemInHand(hand);

        // 0) 海报牌：手持工具右击 → 换下一张图（潜行 → 上一张）
        //    图片选择逻辑照 image_map_builder：按文件名排序、全量不截断
        if (kind == Kind.POSTER && sbe != null
                && (held.getItem() instanceof ISignTool || isMtrTool(held))) {
            if (!level.isClientSide) {
                cyclePoster(player, sbe);
            }
            return InteractionResult.sidedSuccess(level.isClientSide);
        }

        // 1) 手持本模组工具 → 交给工具（换主题 / 改内容 / 重新绑定……）'''
    assert anchor in s
    s = s.replace(anchor, new, 1)

    # 在 use 方法之后插入 cyclePoster
    anchor2 = '''    @Override
    public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player,'''
    add2 = '''    /** 海报牌换图：右击下一张、潜行右击上一张（列表按文件名排序，全量） */
    private static void cyclePoster(Player player, SignBlockEntity sbe) {
        var list = com.hzy.lupai.poster.PosterLibrary.all();
        if (list.isEmpty()) {
            if (player != null) {
                player.displayClientMessage(net.minecraft.network.chat.Component.literal(
                        "§e图片库是空的：把 png/jpg 放进 config/lupai/posters/ 再试"), true);
            }
            return;
        }
        int n = list.size();
        int cur = com.hzy.lupai.poster.PosterLibrary.indexOfName(sbe.getPosterName());
        if (cur < 0) cur = sbe.getPosterIndex();
        int step = (player != null && player.isShiftKeyDown()) ? -1 : 1;
        int next = (cur < 0) ? 0 : Math.floorMod(cur + step, n);

        var entry = list.get(next);
        sbe.setPosterIndex(next);
        sbe.setPosterName(entry.fileName);
        sbe.setCacheKey("");
        sbe.sync();

        if (player != null) {
            player.displayClientMessage(net.minecraft.network.chat.Component.literal(
                    "§b图片 §f" + entry.displayName() + " §7(" + (next + 1) + "/" + n + ")"), true);
        }
    }

    @Override
    public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player,'''
    assert anchor2 in s
    s = s.replace(anchor2, add2, 1)

# 普通右击提示里显示图片名
s = s.replace('''                            kindName + " §7主题=" + sbe.getTheme()''',
              '''                            kindName + " §7主题=" + sbe.getTheme()
                                    + (sbe.getPosterName().isEmpty() ? "" : " 图片=" + sbe.getPosterName())''', 1)

io.open(p, 'w', encoding='utf-8').write(s)
print('SignBlock:', 'cyclePoster' in s)
