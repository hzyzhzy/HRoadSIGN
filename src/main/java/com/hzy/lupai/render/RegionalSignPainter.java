package com.hzy.lupai.render;

import com.hzy.lupai.block.RegionalSignBlock.Style;
import com.hzy.lupai.client.FontLibrary;
import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public final class RegionalSignPainter {
    private RegionalSignPainter() {}
    private static final Color WHITE = new Color(0xfcfcf9), BLACK = new Color(0x101519), NAVY = new Color(0x263b50);
    private static final Font JP = new Font("Yu Gothic",Font.BOLD,64), HK = new Font("Microsoft JhengHei",Font.PLAIN,64),
            SH = new Font("SimHei",Font.PLAIN,64), FALLBACK = new Font(Font.SANS_SERIF,Font.PLAIN,64);
    private static final Map<String,BufferedImage> GLYPHS = new ConcurrentHashMap<>();
    private static BufferedImage glyph(Style s,int cp) {
        String letters = switch (s) { case HK -> "德輔道中"; case SH -> "复兴西路"; case JP -> "明治通り"; default -> ""; };
        if (letters.indexOf(cp)<0) return null;
        String file=s.name().toLowerCase(Locale.ROOT)+"_"+Integer.toHexString(cp);
        return GLYPHS.computeIfAbsent(file,k -> {
            try (var in=RegionalSignPainter.class.getResourceAsStream("/assets/lupai/textures/sign/regional/"+k+".png")) {
                if (in==null) return null;
                var mask=ImageIO.read(in); var out=new BufferedImage(mask.getWidth(),mask.getHeight(),BufferedImage.TYPE_INT_ARGB);
                int color=(s==Style.JP ? WHITE : s==Style.SH ? new Color(0x221f1a) : BLACK).getRGB()&0xffffff;
                for(int y=0;y<out.getHeight();y++) for(int x=0;x<out.getWidth();x++) out.setRGB(x,y,mask.getRaster().getSample(x,y,0)<<24|color);
                return out;
            } catch(java.io.IOException ignored) { return null; }
        });
    }
    private record Face(String name,String latin,String left,String right) {}
    private static Face parse(Style style,String raw,Face base) {
        if (raw.isBlank()) return base;
        String[] a=raw.strip().split("\\|",-1);
        String en=a.length>1?a[1].trim():style==Style.US?raw.trim():base.latin;
        return new Face(a[0].trim(),en,a.length>2?a[2].trim():"",a.length>3?a[3].trim():"");
    }
    public static BufferedImage paint(Style s,String cn,String en,String front,String back,int facing,Font selected) {
        int w=1024,h=Math.round(w*s.height/s.width);
        var out=new BufferedImage(w,h*2,BufferedImage.TYPE_INT_ARGB);
        Face a=parse(s,front,new Face(cn,en,"",""));
        Face b=parse(s,back,new Face(a.name,a.latin,s==Style.HK?a.right:a.left,s==Style.HK?a.left:a.right));
        for (int i=0;i<2;i++) {
            Graphics2D g=out.createGraphics();g.translate(0,i*h);g.clipRect(0,0,w,h);
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            int tw=switch(s){case JP->1800;case HK->2000;case US->1980;case SH->1780;};
            int th=switch(s){case JP->480;case US->380;default->464;};
            g.scale((double)w/tw,(double)h/th);g.setColor(new Color(s.rgb));g.fillRect(0,0,tw,th);
            Face f=i==0?a:b; Font jp=FontLibrary.get(FontLibrary.JP),us=FontLibrary.get(FontLibrary.USA),hk=FontLibrary.get(FontLibrary.HK);
            switch(s) {
                case JP -> {
                    g.setColor(new Color(0x00479b));g.fillRect(0,0,tw,th);g.setColor(WHITE);g.setStroke(new BasicStroke(11,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND));g.drawRoundRect(18,18,1764,444,68,68);
                    boolean code=!f.left.isBlank();
                    if(code){g.drawPolygon(new int[]{252,416,416,252,88,88},new int[]{64,150,330,416,330,150},6);
                        line(g,"都道",167,116,170,63,jp,JP);line(g,f.left,112,196,280,123,jp,us);}
                    NameLine.draw(g,f.name,code?1103:900,62,code?1230:1620,211,selected==null?cp->glyph(s,cp):null,selected,jp,JP,SH,FALLBACK);
                    line(g,f.latin,code?490:95,308,code?1225:1610,102,selected,jp,us);
                }
                case HK -> {
                    g.setColor(BLACK);g.fillRect(0,0,tw,th);g.setColor(WHITE);
                    g.fillPolygon(new int[]{36,187,1813,1964,1813,187},new int[]{232,17,17,232,447,447},6);g.setColor(BLACK);
                    line(g,f.latin,204,56,1592,109,selected,hk,HK);
                    boolean nums=!f.left.isEmpty()||!f.right.isEmpty();
                    NameLine.draw(g,f.name,1000,247,nums?752:1550,154,selected==null?cp->glyph(s,cp):null,selected,HK,SH,FALLBACK);
                    line(g,f.left.replace('-', '◆'),195,276,390,78,hk,HK);line(g,f.right.replace('-', '◆'),1415,276,390,78,hk,HK);
                }
                case US -> {
                    g.setColor(WHITE);g.setStroke(new BasicStroke(11));g.drawRoundRect(16,16,1948,348,68,68);
                    String text=(f.latin.isBlank()?f.name:f.latin).strip();int split=text.lastIndexOf(' ');
                    String suffix=split>=0?text.substring(split+1):"";
                    if(!suffix.matches("(?i)(st|ave?|blvd|rd|ln|dr|pkwy|way|ct|hwy|pl|ter|street|avenue|road|boulevard)\\.?"))suffix="";
                    int used=line(g,suffix.isEmpty()?text:text.substring(0,split),100,63,suffix.isEmpty()?1780:1330,253,selected,us,FALLBACK);
                    if(!suffix.isEmpty())line(g,suffix,1480,193-used/2,400,Math.max(1,Math.round(used*.60f)),selected,us,FALLBACK);
                }
                case SH -> {
                    g.setColor(NAVY);g.fillRect(0,0,1780,464);g.setColor(new Color(0xe9e3c9));g.fillRoundRect(42,41,1696,381,48,48);
                    g.setColor(new Color(0x221f1a));NameLine.draw(g,f.name,890,96,1466,226,selected==null?cp->glyph(s,cp):null,selected,SH,HK,FALLBACK);
                    g.setColor(NAVY);g.fillPolygon(new int[]{78,148,148},new int[]{370,351,389},3);g.fillOval(1654,351,40,40);
                    line(g,new String[]{"东","南","西","北"}[(facing+2*i)&3],179,347,60,48,SH,HK);
                }
            }
            g.dispose();
        }
        return out;
    }
    private static int line(Graphics2D g,String text,int x,int y,int w,int h,Font... fonts) {
        if(text.isBlank())return 0;
        Path2D.Double path=new Path2D.Double();double advance=0;
        for(int cp:text.codePoints().toArray()) {
            if(Character.isWhitespace(cp)){advance+=39;continue;}
            Shape sh=NameLine.outline(cp,fonts); Rectangle2D b=sh.getBounds2D();
            path.append(AffineTransform.getTranslateInstance(advance-b.getX(),0).createTransformedShape(sh),false);
            advance+=b.getWidth()+9;
        }
        Rectangle2D b=path.getBounds2D();if(b.isEmpty())return 0;
        double scale=Math.min((w-4)/b.getWidth(),h/b.getHeight());
        var t=AffineTransform.getTranslateInstance(x+w*.5,y+h*.5);t.scale(scale,scale);t.translate(-b.getCenterX(),-b.getCenterY());
        var gg=(Graphics2D)g.create();gg.clipRect(x,y,w,h);gg.fill(t.createTransformedShape(path));gg.dispose();return (int)Math.round(b.getHeight()*scale);
    }
}
