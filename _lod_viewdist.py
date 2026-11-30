# -*- coding: utf-8 -*-
"""高模范围改成跟随玩家视距（区块数×16），不再写死 96；低模=视距的 2 倍，开镜时都放大 4 倍。"""
import io

p = r'C:\Users\hzy\mcstudio\HZY Road Signs\src\main\java\com\hzy\lupai\client\SignRenderer.java'
s = io.open(p, encoding='utf-8').read()

old = '''    /** 高模距离：这个距离内画完整 OBJ 模型（2480 面 + 完整牌面贴图） */
    private static final int HIGH_DIST = 96;
    /** 低模距离：再远就只剩两个方块，超出就不画了 */
    private static final int LOW_DIST = 512;

    @Override
    public int getViewDistance() {
        // 方块实体默认只画 64~256 格。这里放到 LOW_DIST，
        // 视距外（区块还在的情况下）也能看到简化版的牌子；再远交给 voxy / DH 的地形 LOD。
        return LOW_DIST;
    }'''
new = '''    /** 直接取玩家的「有效视距」（区块数 × 16 格），高模不自己另定一套范围 */
    private static double viewDistanceBlocks() {
        try {
            Minecraft mc = Minecraft.getInstance();
            int chunks = Math.max(2, mc.options.getEffectiveRenderDistance());
            return chunks * 16.0;
        } catch (Throwable t) {
            return 192.0;
        }
    }

    @Override
    public int getViewDistance() {
        // 方块实体默认只画 64~256 格。这里放到视距的 2 倍（至少 512），
        // 视距外（区块还在的情况下）也能看到简化版的牌子；再远交给 voxy / DH 的地形 LOD。
        return (int) Math.max(512.0, viewDistanceBlocks() * 2.0);
    }'''
assert old in s, 'dist consts'
s = s.replace(old, new, 1)

old2 = '''        boolean zoom = zoomedIn();
        double highDist = zoom ? HIGH_DIST * 4.0 : HIGH_DIST;
        double lowDist = zoom ? LOW_DIST * 4.0 : LOW_DIST;'''
new2 = '''        boolean zoom = zoomedIn();
        double base = viewDistanceBlocks();
        // 高模 = 玩家自己设的视距；低模 = 视距的 2 倍（再远不画）。
        // 开镜 / 缩小 FOV 时两者都 ×4，远处的牌子立刻切回完整模型。
        double highDist = zoom ? base * 4.0 : base;
        double lowDist = zoom ? base * 8.0 : base * 2.0;'''
assert old2 in s, 'dist usage'
s = s.replace(old2, new2, 1)

io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('视距跟随:', 'viewDistanceBlocks' in s)
