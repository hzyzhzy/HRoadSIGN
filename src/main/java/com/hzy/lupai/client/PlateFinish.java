package com.hzy.lupai.client;

import com.hzy.lupai.Lupai;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import java.util.*;
import java.util.concurrent.*;

@Mod.EventBusSubscriber(modid=Lupai.MOD_ID,value=Dist.CLIENT)
public final class PlateFinish {
    private PlateFinish() {}
    private record Key(long seed, ResourceLocation original, int limit) {}
    private static final class Entry {
        ResourceLocation output;
        long bytes, last, retry;
    }
    private static final Map<Key,Entry> CACHE = new LinkedHashMap<>(128,.75f,true);
    private static final Map<ResourceLocation,Long> EDITING = new HashMap<>();
    private static final Queue<ResourceLocation> RELEASE = new ArrayDeque<>();
    private static final ExecutorService WORK = Executors.newSingleThreadExecutor(r -> {
        Thread t=new Thread(r,"lupai-plate-finish");t.setDaemon(true);t.setPriority(Thread.MIN_PRIORITY);return t;
    });
    private static final long BUDGET=192L*1024*1024;
    private static long clock, used, sequence, world;
    private static int inFlight;
    private static Object level;
    private static boolean warned;

    static long mix(long z) {
        z=(z^(z>>>30))*0xbf58476d1ce4e5b9L;
        z=(z^(z>>>27))*0x94d049bb133111ebL;
        return z^(z>>>31);
    }
    static long faceSeed(long world, long pos, int slot) {
        return mix(mix(world + pos) + 0x9e3779b97f4a7c15L * (slot + 1L));
    }
    private static void forget(Entry e) {
        used-=e.bytes;
        if (e.output!=null) RELEASE.add(e.output);
    }
    static void changed(ResourceLocation original) {
        if (original == null) return;
        EDITING.put(original,clock+5);
        CACHE.entrySet().removeIf(k -> {
            if (!original.equals(k.getKey().original)) return false;
            forget(k.getValue());return true;
        });
    }
    static void reset() {
        CACHE.values().forEach(PlateFinish::forget); CACHE.clear(); EDITING.clear();READY.clear();level=null;
    }
    @SubscribeEvent public static void tick(TickEvent.ClientTickEvent event) {
        if(event.phase!=TickEvent.Phase.END)return;
        Minecraft mc=Minecraft.getInstance();clock++;
        if(level!=null && mc.level!=level)reset();
        EDITING.values().removeIf(t -> t<=clock);
        var it=CACHE.values().iterator();
        while(it.hasNext()) {
            Entry e=it.next();
            if (clock-e.last<40 || (clock-e.last<400 && used<BUDGET && CACHE.size()<=512))break;
            it.remove();forget(e);
        }
        while(!RELEASE.isEmpty())mc.getTextureManager().release(RELEASE.remove());
    }
    public static ResourceLocation face(BlockEntity be,int slot,ResourceLocation original) {
        if (be==null || original==null || be.getLevel()==null || EDITING.containsKey(original)) return original;
        Minecraft mc=Minecraft.getInstance();
        if(be.getLevel()!=mc.level || !mc.isSameThread())return original;
        if(level!=mc.level) {
            reset();level=mc.level;
            world=mix(Objects.hash(SignLodIndex.dataKey(),mc.level.dimension().location()));
        }
        long seed=faceSeed(world, be.getBlockPos().asLong(), slot);
        double distance=mc.gameRenderer.getMainCamera().getPosition().distanceToSqr(be.getBlockPos().getCenter());
        int limit=distance<16*16?2048:distance<48*48?1024:distance<96*96?512:256;
        Key k=new Key(seed,original,limit);Entry e=CACHE.get(k);
        if(e!=null){
            e.last=clock;
            if(e.retry==0 || clock<e.retry)return e.output==null?original:e.output;
            CACHE.remove(k);
        }
        // 先显示原图；限制帧内原图副本数量，异步完成后再换材质。
        if(inFlight>=4 || used>=BUDGET || CACHE.size()>=512)return original;
        Entry fresh=new Entry();fresh.last=clock;CACHE.put(k,fresh);
        try {
            var texture=mc.getTextureManager().getTexture(original);
            NativeImage src;
            boolean owned=!(texture instanceof DynamicTexture);
            if (!owned) src=((DynamicTexture)texture).getPixels();
            else try(var input=mc.getResourceManager().open(original)){src=NativeImage.read(input);}
            if(src==null){fresh.retry=clock+20;return original;}
            NativeImage image;
            try {
                int w=src.getWidth(),h=src.getHeight();
                // 大图不能占尽远牌预算；档位随缓存项固定，避免逐帧来回换图。
                int target=limit;
                if(distance>=48*48) target=Math.min(target,used>BUDGET/2?128:256);
                else if(distance>=16*16 && used>BUDGET/3) target=Math.min(target,512);
                double scale=Math.min(1,target/(double)Math.max(w,h));
                int tw=Math.max(1,(int)Math.round(w*scale)),th=Math.max(1,(int)Math.round(h*scale));
                double ratio=Math.min(1,256.0/Math.max(tw,th));
                long bytes=8L*tw*th+19L*Math.max(16,Math.round(tw*ratio))*Math.max(16,Math.round(th*ratio));
                if(used+bytes>BUDGET){fresh.retry=clock+40+(seed&31);return original;}
                fresh.bytes=bytes;used+=bytes;
                image=new NativeImage(tw,th,false);
                try {
                    if(scale==1)image.copyFrom(src);
                    else src.resizeSubRectTo(0,0,w,h,image);
                } catch(Throwable t){image.close();throw t;}
            } finally {if(owned)src.close();}
            inFlight++;
            WORK.execute(()->{
                try {
                    Sheet sheet=sheet(seed,image.getWidth(),image.getHeight());
                    wear(image,sheet);
                    mc.execute(()->install(k,fresh,image,sheet));
                } catch(Throwable ex) {
                    image.close();mc.execute(()->{inFlight--;if(CACHE.remove(k,fresh))forget(fresh);fail(ex);});
                }
            });
        } catch(Exception ex) {if(CACHE.remove(k,fresh))forget(fresh);EDITING.put(original,clock+100);fail(ex);}
        return original;
    }
    private static void fail(Throwable ex) {
        if(!warned){warned=true;Lupai.LOG.warn("路牌涂层不可用，保留原贴图",ex);}
    }
    private static void install(Key key,Entry entry,NativeImage base,Sheet sheet) {
        inFlight--;
        if(CACHE.get(key)!=entry || level!=Minecraft.getInstance().level){base.close();return;}
        try {
            ResourceLocation loc=new ResourceLocation(Lupai.MOD_ID,"dynamic/plate_"+(sequence++));
            READY.put(key.seed,sheet);
            Minecraft.getInstance().getTextureManager().register(loc,new PlatePbrTexture(base,key.seed));
            entry.output=loc;
        } catch(Exception ex) {base.close();if(CACHE.remove(key,entry))forget(entry);fail(ex);}
    }
    private record Sheet(int w,int h,byte[] wear,byte[] height,byte[] rough) {}
    private static final Map<Long,Sheet> READY=new LinkedHashMap<>(128,.75f,true){
        protected boolean removeEldestEntry(Map.Entry<Long,Sheet> e){return size()>128;}
    };
    private static int clamp(int v){return Math.max(0,Math.min(255,v));}
    private static Sheet sheet(long seed,int width,int height) {
        double s=Math.min(1,256.0/Math.max(width,height));
        int w=Math.max(16,(int)Math.round(width*s)),h=Math.max(16,(int)Math.round(height*s));
        byte[] wear=new byte[w*h],bump=new byte[w*h],rough=new byte[w*h];
        SplittableRandom rng=new SplittableRandom(seed);float aging=(float)rng.nextDouble(.42,1.0);
        float[] streak=new float[w];
        for(int k=0;k<Math.max(4,w/14);k++) {
            int x=rng.nextInt(w);float d=(float)rng.nextDouble(3,13);
            for(int j=-3;j<=3;j++)if(x+j>=0 && x+j<w)streak[x+j]+=d/(1+j*j);
        }
        int off=rng.nextInt(10000);double f=rng.nextDouble(.035,.085);
        for(int y=0,p=0;y<h;y++) {
            double v=(y+.5)/h,band=Math.sin(y*.21+off);
            for(int x=0;x<w;x++,p++) {
                double u=(x+.5)/w,edge=Math.max(0,1-24*Math.min(Math.min(u,1-u),Math.min(v,1-v)));
                double grain=rng.nextDouble(-1,1),cloud=Math.sin(x*f+band+off)*Math.cos(y*.09+off);
                double dirt=aging*(3+cloud*2+streak[x]*(.22+.78*v)+edge*(5+8*grain));
                if(grain>.992 && edge>.2)dirt+=32;
                wear[p]=(byte)clamp((int)(dirt+grain*2));
                bump[p]=(byte)clamp((int)(233+cloud*3+grain*2-dirt*.36));
                rough[p]=(byte)clamp((int)(176+grain*13+cloud*6-dirt*2));
            }
        }
        for(int i=0;i<6;i++) {
            int x=rng.nextInt(w),y=rng.nextInt(h),length=rng.nextInt(4,22);
            for(int j=0;j<length && x+j<w;j++) {
                int p=(y+j/7)%h*w+x+j;
                wear[p]+=8;bump[p]-=4;rough[p]-=28;
            }
        }
        return new Sheet(w,h,wear,bump,rough);
    }
    private static void wear(NativeImage base,Sheet sheet) {
        int w=base.getWidth(),h=base.getHeight(); int[] map=new int[w];
        for(int x=0;x<w;x++)map[x]=x*sheet.w/w;
        int[] cursor={0,0};
        base.applyToAllPixels(c->{
            int x=cursor[0],y=cursor[1];if(++cursor[0]==w){cursor[0]=0;cursor[1]++;}
            if((c>>>24)==0)return c;
            int d=sheet.wear[y*sheet.h/h*sheet.w+map[x]]&255;
            int r=c&255,g=c>>>8&255,b=c>>>16&255;
            return c&0xff000000 | (r+((103-r)*d>>8)) | (g+((85-g)*d>>8))<<8 | (b+((62-b)*d>>8))<<16;
        });
    }
    static NativeImage[] maps(long seed,int width,int height) {
        Sheet s=READY.remove(seed);
        if(s==null || s.w!=Math.max(16,(int)Math.round(width*Math.min(1,256.0/Math.max(width,height)))) || s.h!=Math.max(16,(int)Math.round(height*Math.min(1,256.0/Math.max(width,height)))))s=sheet(seed,width,height);
        NativeImage n=new NativeImage(s.w,s.h,false),spec=new NativeImage(s.w,s.h,false);
        for(int y=0,p=0;y<s.h;y++)for(int x=0;x<s.w;x++,p++) {
            int dx=(s.height[x==0?p:p-1]&255)-(s.height[x==s.w-1?p:p+1]&255);
            int dy=(s.height[y==0?p:p-s.w]&255)-(s.height[y==s.h-1?p:p+s.w]&255);
            n.setPixelRGBA(x,y,clamp(128+dx*2)|clamp(128-dy*2)<<8|0xff0000|(s.height[p]&255)<<24);
            // LabPBR: 介电反光膜，非金属、不自发光，粗糙划痕降低高光。
            spec.setPixelRGBA(x,y,(s.rough[p]&255)|16<<8|0xff000000);
        }
        return new NativeImage[]{n,spec};
    }
}
