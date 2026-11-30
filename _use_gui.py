# -*- coding: utf-8 -*-
"""工具右击 = 打开图形界面（潜行才是原来的快速操作），顺手删掉重复分支。"""
import io

p = r'C:\Users\hzy\mcstudio\HZY Road Signs\src\main\java\com\hzy\lupai\block\SignBlock.java'
s = io.open(p, encoding='utf-8').read()

start = s.index('        // 0) 海报牌：手持工具右击 → 下一张图；潜行右击 → 打开选图界面')
end = s.index('        // 1) 手持本模组工具 → 交给工具（换主题 / 改内容 / 重新绑定……）')
old = s[start:end]

new = '''        // 0) 手持工具右击路牌 → 打开图形界面（海报牌是选图，普通牌是文字编辑）；
        //    潜行右击 = 原来的快速操作（海报牌上一张 / 普通牌重置主题）。
        //    图片选择逻辑照 image_map_builder：按文件名排序、全量不截断。
        boolean tool = held.getItem() instanceof ISignTool || isMtrTool(held);
        if (sbe != null && tool) {
            if (level.isClientSide) {
                if (!player.isShiftKeyDown()) {
                    if (kind == Kind.POSTER) {
                        net.minecraftforge.fml.DistExecutor.unsafeRunWhenOn(
                                net.minecraftforge.api.distmarker.Dist.CLIENT,
                                () -> () -> com.hzy.lupai.client.ClientScreens.openPoster(pos));
                    } else {
                        net.minecraftforge.fml.DistExecutor.unsafeRunWhenOn(
                                net.minecraftforge.api.distmarker.Dist.CLIENT,
                                () -> () -> com.hzy.lupai.client.ClientScreens.openSignEdit(pos));
                    }
                }
            } else if (player.isShiftKeyDown()) {
                if (kind == Kind.POSTER) {
                    cyclePoster(player, sbe, -1);
                } else {
                    com.hzy.lupai.item.SignWrenchItem.resetTheme(player, level, pos, sbe);
                }
            }
            return InteractionResult.sidedSuccess(level.isClientSide);
        }

'''

s = s[:start] + new + s[end:]

# 原本 1) 里的 ISignTool 分支和 2) MTR 分支现在只会在「没有 BE」时走到，留着无害
io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('use rewritten, openPoster:', 'openPoster' in s, 'openSignEdit:', 'openSignEdit' in s)
