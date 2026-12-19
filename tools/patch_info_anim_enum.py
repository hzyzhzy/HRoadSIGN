# -*- coding: utf-8 -*-
"""信息屏 BE：更多动画种类。"""
import io

P = r'src\main\java\com\hzy\lupai\block\HighwayInfoScreenBlockEntity.java'
s = io.open(P, encoding='utf-8').read()

old = '''    /** 翻页动画 */
    public static final int ANIM_NONE = 0;
    public static final int ANIM_FADE = 1;
    public static final int ANIM_SLIDE = 2;
    public static final int ANIM_TYPE = 3;
    public static final String[] ANIM_NAMES = {"无动画", "淡入淡出", "上滑", "打字机"};'''
new = '''    /** 翻页动画 */
    public static final int ANIM_NONE = 0;
    public static final int ANIM_FADE = 1;
    public static final int ANIM_SLIDE = 2;         // 上滑
    public static final int ANIM_SLIDE_DOWN = 3;
    public static final int ANIM_SLIDE_LEFT = 4;
    public static final int ANIM_SLIDE_RIGHT = 5;
    public static final int ANIM_TYPE = 6;          // 打字机
    public static final int ANIM_SCALE = 7;
    public static final int ANIM_BLINK = 8;
    public static final String[] ANIM_NAMES = {
            "无动画", "淡入", "上滑", "下滑", "左滑", "右滑", "打字机", "缩放", "闪烁"};'''
assert old in s, 'ANIM 锚点未匹配'
s = s.replace(old, new, 1)

old = '''    public int getAnim() { return anim < 0 || anim > 3 ? ANIM_FADE : anim; }

    public void setAnim(int a) { anim = a < 0 || a > 3 ? ANIM_FADE : a; setChanged(); }'''
new = '''    public int getAnim() {
        return anim < 0 || anim >= ANIM_NAMES.length ? ANIM_FADE : anim;
    }

    public void setAnim(int a) {
        anim = a < 0 || a >= ANIM_NAMES.length ? ANIM_FADE : a;
        setChanged();
    }'''
assert old in s, 'getAnim 锚点未匹配'
s = s.replace(old, new, 1)

io.open(P, 'w', encoding='utf-8').write(s)
print('BE: 动画种类已扩到 9 种')
