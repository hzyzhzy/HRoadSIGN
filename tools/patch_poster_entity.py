# -*- coding: utf-8 -*-
"""给 SignBlockEntity 加「右侧海报图」字段（posterIndex2 / posterName2）+ NBT。"""
import io, sys

P = r'src\main\java\com\hzy\lupai\block\SignBlockEntity.java'
s = io.open(P, encoding='utf-8').read()
if 'posterIndex2' in s:
    print('已加过，跳过'); sys.exit(0)

# 1) 字段
old = '    private String posterName = "";     // 图片文件名 —— 真正用来取图，跨服/跨客户端更稳'
new = old + '''
    /**

     * 海报牌<b>右侧</b>那张图（主杆另一侧镜像出来的那块牌面）。
     * <p>
     * 两张图各存各的：选图界面可以左右分别选，渲染时 m_panel 用左图、m_panel_r 用右图。
     */
    private int posterIndex2 = -1;
    private String posterName2 = "";'''
assert old in s
s = s.replace(old, new, 1)

# 2) getter/setter
old2 = '''    public String getPosterName() { return posterName == null ? "" : posterName; }

    public void setPosterName(String n) { this.posterName = n == null ? "" : n; setChanged(); }'''
new2 = old2 + '''

    public int getPosterIndex2() { return posterIndex2; }

    public void setPosterIndex2(int i) { this.posterIndex2 = i; setChanged(); }

    public String getPosterName2() { return posterName2 == null ? "" : posterName2; }

    public void setPosterName2(String n) { this.posterName2 = n == null ? "" : n; setChanged(); }

    /** 选图界面按 side 取/设：side=0 左，side=1 右 */
    public void setPosterName(int side, String n) {
        if (side == 1) setPosterName2(n); else setPosterName(n);
    }

    public String getPosterName(int side) { return side == 1 ? getPosterName2() : getPosterName(); }'''
assert old2 in s
s = s.replace(old2, new2, 1)

# 3) NBT 写
old3 = '''        tag.putString("PosterName", getPosterName());'''
new3 = '''        tag.putString("PosterName", getPosterName());
        tag.putInt("PosterIndex2", posterIndex2);
        tag.putString("PosterName2", getPosterName2());'''
assert old3 in s
s = s.replace(old3, new3, 1)

# 4) NBT 读
old4 = '''        posterName = tag.contains("PosterName") ? tag.getString("PosterName") : "";'''
new4 = old4 + '''
        posterIndex2 = tag.contains("PosterIndex2") ? tag.getInt("PosterIndex2") : -1;
        posterName2 = tag.contains("PosterName2") ? tag.getString("PosterName2") : "";'''
assert old4 in s
s = s.replace(old4, new4, 1)

io.open(P, 'w', encoding='utf-8').write(s)
print('SignBlockEntity 已加右侧海报字段')
