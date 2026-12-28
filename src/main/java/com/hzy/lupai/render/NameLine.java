package com.hzy.lupai.render;

import java.awt.*;
import java.awt.font.FontRenderContext;
import java.awt.geom.AffineTransform;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.util.function.IntFunction;

final class NameLine {
    static final FontRenderContext FRC = new FontRenderContext(null, true, true);
    private record Ink(Shape path, BufferedImage image, double w, double h, double height) {}

    static Shape outline(int cp, Font... fonts) {
        String value = Character.toString(cp);
        for (Font f : fonts) {
            if (f == null || !f.canDisplay(cp)) continue;
            Shape path = f.deriveFont(120f).createGlyphVector(FRC, value).getOutline();
            if (!path.getBounds2D().isEmpty()) return path;
        }
        return new Font(Font.DIALOG, Font.PLAIN, 120).createGlyphVector(FRC, value).getOutline();
    }

    // 字距遵循旧小牌；窄字和缺字回退不能改变整行的横向缩放系数。
    static void draw(Graphics2D parent, String value, double center, double top, double width, double height,
                     IntFunction<BufferedImage> originals, Font... fonts) {
        int[] chars = value.codePoints().filter(c -> !Character.isWhitespace(c)).toArray();
        int n = chars.length;
        if (n == 0) return;
        double pitch = Math.min((width-height)/Math.max(1,n-1), (n == 3 ? 1.66 : 1.37)*height);
        if (pitch <= 0) pitch = width/n;
        Ink[] ink = new Ink[n]; double widest = 0;
        for (int i=0; i<n; i++) {
            BufferedImage im = originals == null ? null : originals.apply(chars[i]);
            Shape shape = im == null ? outline(chars[i], fonts) : null;
            Rectangle2D b = im == null ? shape.getBounds2D() : new Rectangle(0,0,im.getWidth(),im.getHeight());
            if (b.isEmpty()) continue;
            // 一、二等扁字保留原字面比例，不能把一横放大成方块。
            double h = height * Math.min(1, b.getHeight()/Math.max(1,b.getWidth()*.68));
            double w = h*b.getWidth()/b.getHeight();
            widest = Math.max(widest, w);
            ink[i] = new Ink(shape, im, w, b.getHeight(), h);
        }
        double sx = Math.min(1, Math.min(width-pitch*(n-1),n==1?width:pitch*.95)/Math.max(1,widest));
        Graphics2D g = (Graphics2D)parent.create();
        g.clip(new Rectangle2D.Double(center-width/2,top,width,height));
        for (int i=0;i<n;i++) {
            Ink a=ink[i]; if (a==null) continue;
            double x=center+pitch*(i-(n-1)*.5)-a.w*sx/2, y=top+(height-a.height)/2;
            AffineTransform t=AffineTransform.getTranslateInstance(x,y);
            t.scale(a.height/a.h*sx,a.height/a.h);
            if (a.image!=null) g.drawImage(a.image,t,null);
            else {
                Rectangle2D b=a.path.getBounds2D(); t.translate(-b.getX(),-b.getY());
                g.fill(t.createTransformedShape(a.path));
            }
        }
        g.dispose();
    }
}
