# -*- coding: utf-8 -*-
"""点击命中要考虑 3D 倾斜：把鼠标点逆变换回未倾斜的 2D 坐标再判定。"""
import io

p = r'C:\Users\hzy\mcstudio\HZY Road Signs\src\main\java\com\hzy\lupai\client\SignEditScreen.java'
s = io.open(p, encoding='utf-8').read()

old = '''    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        double[] vp = viewport();'''
new = '''    /**
     * 把屏幕点按当前的倾斜矩阵逆变换回「未倾斜的 2D 坐标」。
     * 仿射矩阵是 x' = cos(ry)·dx、y' = sin(rx)sin(ry)·dx + cos(rx)·dy，直接解回来即可。
     */
    private double[] untransform(double mx, double my) {
        double ox = pvX() + previewW / 2.0;
        double oy = pvY() + previewH / 2.0;
        double xp = mx - ox, yp = my - oy;
        double rx = Math.toRadians(tiltX), ry = Math.toRadians(tiltY);
        double cosY = Math.cos(ry);
        if (Math.abs(cosY) < 1e-4) cosY = 1e-4;
        double dx = xp / cosY;
        double cosX = Math.cos(rx);
        if (Math.abs(cosX) < 1e-4) cosX = 1e-4;
        double dy = (yp - Math.sin(rx) * Math.sin(ry) * dx) / cosX;
        return new double[]{ox + dx, oy + dy};
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        double[] mapped = untransform(mx, my);
        mx = mapped[0];
        my = mapped[1];
        double[] vp = viewport();'''
assert old in s
s = s.replace(old, new, 1)

io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('untransform ok:', 'untransform' in s)
