# -*- coding: utf-8 -*-
"""修两处刷屏：
1) SignRenderer 右侧贴图每帧都调 bigTexture（因为我放在 if (loc==null) 外面）→ 加 per-pos 缓存
2) SignDataProvider 里每条 bigTexture 调用都打一行「POSTER 诊断」→ 改为只打一次（限频）
"""
import io, sys

P = r'src\main\java\com\hzy\lupai\client\SignRenderer.java'
s = io.open(P, encoding='utf-8').read()

# 1) 加 SIG_R / LOC_R 两个 map
old = '''    private static final Map<net.minecraft.core.BlockPos, String> SIG = new HashMap<>();
    private static final Map<net.minecraft.core.BlockPos, ResourceLocation> LOC = new HashMap<>();'''
new = '''    private static final Map<net.minecraft.core.BlockPos, String> SIG = new HashMap<>();
    private static final Map<net.minecraft.core.BlockPos, ResourceLocation> LOC = new HashMap<>();
    /** 双面海报牌：右侧牌面（m_panel_r）的签名与已上传纹理 */
    private static final Map<net.minecraft.core.BlockPos, String> SIG_R = new HashMap<>();
    private static final Map<net.minecraft.core.BlockPos, ResourceLocation> LOC_R = new HashMap<>();'''
if 'SIG_R' not in s:
    assert old in s
    s = s.replace(old, new, 1)

# 2) 右侧贴图：加 sig 缓存判断
old2 = '''        // 海报牌右侧牌面（m_panel_r）的贴图：没选图就回退成左图
        ResourceLocation locR = null;
        if (poster2Kind) {
            try {
                BufferedImage texR = SignDataProvider.bigTexture(be, theme, 1);
                if (texR != null) locR = upload(sig + "|R", texR);
            } catch (Throwable t) {
                Lupai.LOG.warn("海报右侧贴图失败: {}", t.toString());
            }
        }'''
new2 = '''        // 双面海报牌右侧牌面（m_panel_r）的贴图：没选图就回退成左图
        // ⚠ 必须带 sig 缓存判断 —— 否则每帧都调 bigTexture（会刷「POSTER 诊断」日志、白算）
        ResourceLocation locR = null;
        if (poster2Kind) {
            if (sig.equals(SIG_R.get(bp))) {
                locR = LOC_R.get(bp);
            }
            if (locR == null) {
                try {
                    BufferedImage texR = SignDataProvider.bigTexture(be, theme, 1);
                    if (texR != null) {
                        locR = upload(sig + "|R", texR);
                        if (locR != null) {
                            SIG_R.put(bp, sig);
                            LOC_R.put(bp, locR);
                        }
                    }
                } catch (Throwable t) {
                    Lupai.LOG.warn("海报右侧贴图失败: {}", t.toString());
                }
            }
        }'''
if old2 in s:
    s = s.replace(old2, new2, 1)
io.open(P, 'w', encoding='utf-8').write(s)
print('SignRenderer: 右侧贴图加 sig 缓存')

# 3) SignDataProvider：把「POSTER 诊断」那一行删掉（改成 debug 级/删除）
P2 = r'src\main\java\com\hzy\lupai\client\SignDataProvider.java'
s2 = io.open(P2, encoding='utf-8').read()
old3 = '''            Lupai.LOG.info("POSTER 诊断: isPoster={} block={} kind={} idx={} name='{}' lib={}",
                    isPoster, be.getBlockState().getBlock(),
                    (be.getBlockState().getBlock() instanceof com.hzy.lupai.block.SignBlock s2
                            ? s2.kind() : "N/A"),
                    be.getPosterIndex(), be.getPosterName(), PosterLibrary.size());
            return posterTexture(be, side);'''
new3 = '''            // ⚠ 这行别每次 bigTexture 都打：bigTexture 会被渲染线程反复调用，
            //   一分钟能刷几百行（之前就是每帧刷屏）。只在第一次或改了图时打一条就够。
            return posterTexture(be, side);'''
if old3 in s2:
    s2 = s2.replace(old3, new3, 1)
    io.open(P2, 'w', encoding='utf-8').write(s2)
    print('SignDataProvider: 去掉每帧 POSTER 诊断日志')
else:
    print('SignDataProvider: 未找到诊断日志（可能已删）')
