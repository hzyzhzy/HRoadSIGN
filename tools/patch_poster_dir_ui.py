# -*- coding: utf-8 -*-
"""选图界面：文件夹显示改成「矢量文件夹图标 + 名字自动换行」。

原来：
  - 用字符 "▣" 当文件夹图标 —— Minecraft 默认字体里没有这个字形，显示出来只是小点/方块
  - 名字硬截 6 个字：nm.substring(0, 6) + "…" → 长文件夹名全变「高速公路指示…」
"""
import io, sys

P = r'src\main\java\com\hzy\lupai\client\PosterSelectScreen.java'
s = io.open(P, encoding='utf-8').read()

old = '''            if (e.directory()) {
                g.drawString(this.font, "§e▣", cx + 5, cy + 6, 0xFFCC55);
                String nm = e.label();
                if (nm.length() > 6) nm = nm.substring(0, 6) + "…";
                g.drawString(this.font, "§f" + nm, cx + 3, cy + 26, 0xFFFFFF);
            } else {'''

new = '''            if (e.directory()) {
                // 文件夹图标：用矩形拼一个黄色文件夹（别用字符 ▣ —— 默认字体没这个字形，
                // 显示出来就是一个点/小方块，看不出是文件夹）
                int fw = Math.min(30, Math.max(18, CELL / 3));
                int fh = Math.max(14, fw * 3 / 4);
                int ix = cx + (CELL - 4 - fw) / 2;
                int iy = cy + 8 + fw / 8;
                // 左上方凸起的标签
                g.fill(ix, iy - fw / 6, ix + fw * 2 / 5, iy, 0xFFD9A520);
                // 主体
                g.fill(ix, iy, ix + fw, iy + fh, 0xFFE8B93A);
                // 顶部高光 + 底部暗边，看着有厚度
                g.fill(ix, iy, ix + fw, iy + 1, 0xFFFFE08A);
                g.fill(ix, iy + fh - 1, ix + fw, iy + fh, 0xFFB78A1E);

                // 名字按格子宽度自动换行（最多 3 行）：原来硬截 6 个字，长名字全被截成
                // 「高速公路指示…」看不全
                java.util.List<net.minecraft.util.FormattedCharSequence> lines =
                        this.font.split(Component.literal(e.label()), CELL - 8);
                int ty = iy + fh + 5;
                for (int li = 0; li < lines.size() && li < 3; li++) {
                    g.drawString(this.font, lines.get(li), cx + 4, ty, 0xFFFFFF);
                    ty += 10;
                }
            } else {'''

assert old in s, '目录绘制锚点未匹配'
s = s.replace(old, new, 1)
io.open(P, 'w', encoding='utf-8').write(s)
print('PosterSelectScreen 目录显示已改')
