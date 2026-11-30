# -*- coding: utf-8 -*-
import io

ROOT = r'C:\Users\hzy\mcstudio\HZY Road Signs\src\main\java\com\hzy\lupai'

# ---------------------------------------------------------------- 1) Lupai: 注册网络通道
p = ROOT + r'\Lupai.java'
s = io.open(p, encoding='utf-8').read()
if 'PosterNet.register' not in s:
    s = s.replace('        ModBlocks.register(bus);',
                  '''        ModBlocks.register(bus);
        com.hzy.lupai.net.PosterNet.register();''', 1)
io.open(p, 'w', encoding='utf-8').write(s)
print('Lupai:', 'PosterNet.register' in s)


# ---------------------------------------------------------------- 2) fillContent: POSTER 分支
p = ROOT + r'\block\SignBlock.java'
s = io.open(p, encoding='utf-8').read()

old = '''    public static void fillContent(Level level, BlockPos pos, SignBlockEntity sbe, BlockState state) {
        List<Path> roots = new ArrayList<>();'''
new = '''    public static void fillContent(Level level, BlockPos pos, SignBlockEntity sbe, BlockState state) {
        // 海报牌不跟路网走：只把「默认第一张图」补上，其余交给工具切换
        if (state.getBlock() instanceof SignBlock sb0 && sb0.kind() == Kind.POSTER) {
            if (sbe.getPosterName().isEmpty()) {
                var first = com.hzy.lupai.poster.PosterLibrary.at(sbe.getPosterIndex() >= 0
                        ? sbe.getPosterIndex() : 0);
                if (first != null) {
                    sbe.setPosterIndex(sbe.getPosterIndex() >= 0 ? sbe.getPosterIndex() : 0);
                    sbe.setPosterName(first.fileName);
                }
            }
            sbe.setFacing(facingOf(state));
            sbe.setBuildVer(SignContent.BUILD_VER);
            sbe.setRoad("自定义图片", "Custom Image");
            sbe.setCacheKey("");
            sbe.sync();
            return;
        }

        List<Path> roots = new ArrayList<>();'''
assert old in s
s = s.replace(old, new, 1)

# 抽一个 facingOf，供两处复用
if 'static int facingOf(' not in s:
    anchor = '''    /** 服务端算内容 → 写进 BE → 同步客户端 */'''
    add = '''    /** 方块朝向 → 0北 1东 2南 3西 */
    public static int facingOf(BlockState state) {
        Direction dir = state.hasProperty(FACING) ? state.getValue(FACING) : Direction.NORTH;
        return switch (dir) {
            case EAST -> 1;
            case SOUTH -> 2;
            case WEST -> 3;
            default -> 0;
        };
    }

    /** 服务端算内容 → 写进 BE → 同步客户端 */'''
    assert anchor in s
    s = s.replace(anchor, add, 1)

io.open(p, 'w', encoding='utf-8').write(s)
print('SignBlock fillContent:', 'sb0.kind() == Kind.POSTER' in s)


# ---------------------------------------------------------------- 3) bigTexture: 按方块类型判断
p = ROOT + r'\client\SignDataProvider.java'
s = io.open(p, encoding='utf-8').read()
old = '''        // 海报牌：牌面就是自定义图片，不走路网逻辑
        if (be.getPosterIndex() >= 0 || !be.getPosterName().isEmpty()) {
            return posterTexture(be);
        }'''
new = '''        // 海报牌：牌面就是自定义图片，不走路网逻辑
        boolean isPoster = be.getBlockState().getBlock() instanceof com.hzy.lupai.block.SignBlock sb
                && sb.kind() == com.hzy.lupai.block.SignBlock.Kind.POSTER;
        if (isPoster || be.getPosterIndex() >= 0 || !be.getPosterName().isEmpty()) {
            return posterTexture(be);
        }'''
assert old in s
s = s.replace(old, new, 1)
io.open(p, 'w', encoding='utf-8').write(s)
print('bigTexture:', 'isPoster' in s)
