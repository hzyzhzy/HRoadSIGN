"""生成七款路灯。运行 python tools/city_lamps.py，预览与可编辑源件在 build/city-lamps。"""
from pathlib import Path
from math import pi, sin, cos
import re, json, base64, uuid
import numpy as np
from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parents[1]
RES = ROOT/'src/main/resources/assets/lupai'
TEX = RES/'textures/decor'
OUT = ROOT/'build/city-lamps'
OUT.mkdir(exist_ok=True, parents=True)
SPEC = (ROOT/'src/main/java/com/hzy/lupai/block/CityLampSpec.java').read_text(encoding='utf8')
PANELS = {k: tuple(float(f.strip(' f')) for f in v.split(',')) for k,v in re.findall(r'"(lamp_\w+)", new Panel\(([^)]+)\)', SPEC)}
assert len(PANELS)==5
for key,(x,y,w,h,z) in PANELS.items():
    assert abs(w/h-({'lamp_weather':.4,'lamp_crescent':.75,'lamp_solar':.75}.get(key,9/16)))<1e-6

PALETTE = dict(silver='cbd7d9',edge='edf4f6',grey='82959d',steel='50606b',dark='252e39',black='141b24',glass='142639',blue='1455b8',navy='092d68',gold='ca8d37',brass='f7c567',bronze='825020',ink='353637',charcoal='1d2023',red='c9231d',sun='fff8e5',jade='a7ffec',warm='ffe392',paper='ffeabe',ruby='ff3825',cyan='51d9ff',amber='ffac2c',white='ffffff',cell='162944')
EMIT={'sun','jade','warm','paper','ruby','cyan','amber'}
# 上半张是配色，两列可用同一底漆但具有不同的局部浮雕。下半张留给细长的杆身。
DETAIL={'vent':'silver','door':'silver','slit':'grey','solar':'cell','bridge':'ink'}
POLES=['silver','edge','gold','dark','ink','steel','blue','brass']
SIZE=1024
A=np.array

def surface(m,base,h,w,rng):
    from scipy.ndimage import gaussian_filter
    yy,xx=np.mgrid[:h,:w]; x=(xx+.5-w/16)/(w*.875); y=(yy+.5-h/16)/(h*.875)
    coat=DETAIL.get(m,m)
    # LabPBR：光滑度 / F0 / 无次表面 / 255 禁用发光。漆面保留漫反射，不作裸金属。
    smooth,f0={'silver':(153,14),'edge':(161,13),'grey':(134,14),'steel':(139,23),
        'gold':(164,35),'brass':(177,42),'bronze':(132,24),'glass':(197,11),
        'cell':(167,10),'dark':(102,10),'black':(92,9),'ink':(100,9),'charcoal':(92,9),
        'blue':(128,11),'navy':(117,10)}.get(coat,(92,10))
    if m in EMIT:
        return base,Image.new('RGBA',(w,h),(128,128,255,255)),Image.new('RGBA',(w,h),(0,0,0,255))
    grain=gaussian_filter(rng.normal(size=(h,w)),(6,.65)); grain/=grain.std()
    brushed=coat in ('silver','edge','steel','brass','gold','grey','bronze')
    height=grain*.013 if brushed else gaussian_filter(rng.normal(size=(h,w)),.85)*.009
    rgb=A(base).astype(float); ao=np.ones_like(x); spec=np.full(x.shape,float(smooth))
    def recess(mask,depth,tint,blur=.72):
        s=gaussian_filter(mask.astype(float),blur)
        height[:]-=depth*s; ao[:]-=.25*s; spec[:]-=30*s
        rgb[:]=rgb*(1-s[...,None])+s[...,None]*A(tint)
    if m=='vent':
        # 0.52 × 1.10 格前板，槽中心从顶沿下方 0.20 开始，节距 0.077。
        dy=(y*1.10-.20)/.077
        recess((abs(x-.5)<.18/.52)&(abs(dy-np.rint(dy))<.0135/.077)&(dy>-.5)&(dy<10.5),.86,[80,96,107])
    elif m=='bridge':
        # 窄门横放，先转高度场再求梯度，避免法线方向和 UV 错位。
        u=(y-.5)*.515; v=(x-.5)*2.72+1.67
        arch=2.49-2.4*u*u; top=2.605-1.68*u*u
        posts=np.abs(u-.1*np.rint(u*10))-.0082
        dist=np.minimum(abs(v-arch)-.018,abs(v-top)-.012)
        dist=np.minimum(dist,np.maximum.reduce([posts,abs(u)-.214,arch-v,v-top]))
        recess(np.clip(.5-np.maximum(dist,abs(u)-.251)/.006,0,1),-.82,[100,119,131],.65)
    elif m=='door':
        edge=np.minimum(.405-abs(x-.5),(.36-abs(y-.595))*4.4)
        recess((edge>0)&(edge<.013),.62,[112,132,142])
    elif m=='slit':
        along=(1-y)*1.38; k=(along-.33)/.245
        recess((abs(x-.5)<.27)&(k>-.5)&(k<3.5)&(abs(k-np.rint(k))<.068),.68,[37,46,57])
    elif m=='solar':
        rgb[:]=[20,39,67]; u=3*x; v=4*y
        grid=(abs(u-np.rint(u))<.047)|(abs(v-np.rint(v))<.039)
        rgb[(abs(u*5-np.rint(u*5))<.07)|(abs(v*4-np.rint(v*4))<.061)]=[53,83,117]
        recess(grid,.44,[169,190,199],.5)
    if brushed:
        rgb+=grain[...,None]*1.6; spec+=grain*3
    # UV 的 v 向下，切线空间的 +Y 向上。XY 编码，Z 由光影重建，蓝通道是遮蔽。
    dy,dx=np.gradient(height); length=np.sqrt(1+dx*dx+dy*dy)
    norm=np.stack([127.5-127.5*dx/length,127.5+127.5*dy/length,255*ao,np.full_like(x,255)],-1)
    sm=np.stack([spec,np.full_like(x,f0),np.zeros_like(x),np.full_like(x,255)],-1)
    def image(a):return Image.fromarray(np.clip(np.rint(a),0,255).astype('uint8'))
    return image(rgb),image(norm),image(sm)

def atlas():
    img=Image.new('RGB',(SIZE,SIZE)); rng=np.random.default_rng(73)
    normals=Image.new('RGBA',img.size,(128,128,255,255)); spec=Image.new('RGBA',img.size,(0,0,0,255))
    rng_detail=np.random.default_rng(314); tiles={}
    def put(m,tile,x,y):
        for atlas,layer in zip((img,normals,spec),surface(m,tile,tile.height,tile.width,rng_detail)):
            atlas.paste(layer,(x,y))
    for i,(m,col) in enumerate(PALETTE.items()):
        c=A(list(bytes.fromhex(col)))
        yy,xx=np.mgrid[0:64,0:64]
        k=1 if m in EMIT else .95+.065*np.sin(xx*.09)+.026*np.cos(yy*.12)+rng.normal(0,.01,(64,64))
        a=np.broadcast_to(np.asarray(k)[...,None]*c,(64,64,3)).clip(0,255).astype('uint8')
        if m=='jade':
            # 每两片侧面是一瓣；中心乳白，边缘是透光稍弱的玻璃筋。
            u=np.abs((xx-32)/28); v=(yy-4)/56
            edge=np.minimum(1,.67*u**5+.36*np.abs(2*v-1)**2)
            a=(A([255,255,244])-edge[...,None]*A([70,21,22])-(v.clip(0,1)**5)[...,None]*A([4,11,42])).clip(0,255).astype('uint8')
        tile=Image.fromarray(a); d=ImageDraw.Draw(tile)
        if m=='cell':
            for u in range(4,62,7): d.line((u,2,u,62),'#395674')
            for u in range(3,63,15): d.line((2,u,62,u),'#93aac3')
        if m=='paper':
            for j,colour in enumerate(['#edd5a6','#d6bf8e','#b59c69','#95784e']):
                d.polygon([(0,64)]+[(x,25+8*j+6*sin(.077*x+2*j)+2*cos(.22*x+j)) for x in range(64)]+[(64,64)],colour)
            d.ellipse((39,10,47,18),'#e49455')
        tiles[m]=tile.resize((128,128),Image.Resampling.BICUBIC)
        put(m,tiles[m],i%8*128,i//8*128)
    for i,(m,coat) in enumerate(DETAIL.items(),len(PALETTE)):
        tile=tiles[coat]
        if m=='bridge': tile=tile.transpose(Image.Transpose.ROTATE_90).resize((512,128))
        put(m,tile,i%8*128,i//8*128)
    for i,m in enumerate(POLES):
        put(m,tiles[m].resize((128,512)),i*128,512)
    normals.save(TEX/'city_lamps_n.png'); spec.save(TEX/'city_lamps_s.png')
    img.save(TEX/'city_lamps.png'); return img

SLOTS=list(PALETTE)+list(DETAIL)

def unit(a):
    assert np.linalg.norm(a)>1e-8
    return a/np.linalg.norm(a)

def curve(*points,n=12):
    a=np.asarray(points,float); t=np.linspace(0,1,n+1)[:,None,None]
    while a.shape[-2]>1: a=a[...,1:,:]*t+a[...,:-1,:]*(1-t)
    return a[:,0,:]

class Model:
    def __init__(self,name):
        self.name=name; self.faces=[]; self.tag='灯杆'; self.count=0

    def face(self,m,p,uv=None):
        p=np.asarray(p,float); normal=unit(np.cross(p[1]-p[0],p[2]-p[0]))
        if uv is None: uv=[(0,1),(1,1),(1,0),(0,0)][:len(p)]
        i=SLOTS.index(m)
        coords=(A(uv)*112+8+A([i%8,i//8])*128)/SIZE
        if m=='bridge':
            coords=A([[544+448*(1-v),392+112*u] for u,v in uv])/SIZE
        elif m in POLES and np.ptp(p[:,1])>2:
            coords=(A(uv)*[112,448]+[8+128*POLES.index(m),544])/SIZE
        self.faces.append((m,p,normal,coords,self.tag,self.count))

    def rings(self,m,rings,front=None):
        self.count+=1
        for k,(left,right) in enumerate(zip(rings,rings[1:])):
            for j in range(len(left)):
                uv=None
                if m=='jade':
                    x=((j-1)%2)*.5; y=1-k/(len(rings)-1); y2=1-(k+1)/(len(rings)-1)
                    uv=[(x,y),(x+.5,y),(x+.5,y2),(x,y2)]
                self.face(front if front and j==1 else m,[left[j-1],left[j],right[j],right[j-1]],uv)
        for ring in (rings[0][::-1],rings[-1]):
            self.count+=1
            if len(ring)==4: self.face(m,ring)
            else:
                # 端盖为平面凸多边形；渲染管线按四顶点提交，两个三角共用一次提交。
                for j in range(1,len(ring)-1,2): self.face(m,[ring[0],*ring[j:j+3]])

    def bar(self,m,a,b,w,d=None,sides=4,tip=1,front=None):
        axis=unit(A(b)-a); u=unit(np.cross(axis,[0,0,1] if abs(axis[2])<.95 else [0,1,0])); v=np.cross(axis,u)
        if sides==4: ring=A([-u*w-v*(d or w),u*w-v*(d or w),u*w+v*(d or w),-u*w+v*(d or w)])/2
        else: ring=A([(u*w*cos(t)+v*(d or w)*sin(t))/2 for t in np.arange(sides)*2*pi/sides])
        self.rings(m,[ring+a,ring*tip+b],front)

    def box(self,m,x,y,z,w,h,d,front=None): self.bar(m,(x,y-h/2,z),(x,y+h/2,z),w,d,front=front)
    def cyl(self,m,x,y,z,d,h,tip=1,n=12): self.bar(m,(x,y,z),(x,y+h,z),d,sides=n,tip=tip)

    def strip(self,m,points,w,d,z=0,tip=1):
        rings=[]
        for i,(x,y) in enumerate(points):
            a,b=unit(A(points[min(i+1,len(points)-1)])-points[max(i-1,0)])
            u=A([b,-a,0])*w*.5*(1+(tip-1)*i/(len(points)-1)); v=A([0,0,-d*.5]); c=A([x,y,z])
            rings.append(A([c-u-v,c+u-v,c+u+v,c-u+v]))
        self.rings(m,rings)

    def camera(self,x,y,m='edge'):
        self.tag='球机'
        self.box(m,x/2,y,0,abs(x)+.1,.085,.10)
        self.cyl(m,x,y-.19,0,.09,.21)
        self.cyl(m,x,y-.37,0,.42,.19,.35)
        self.cyl('grey',x,y-.42,0,.44,.055)
        self.cyl('black',x,y-.52,0,.35,.11)
        self.cyl('glass',x,y-.61,0,.16,.10,2.2)
        self.box('cyan',x+.05,y-.5,.165,.04,.026,.015)

    def screen(self,m):
        self.tag='液晶屏外框'; x,y,w,h,z=PANELS[self.name]; s=np.sign(x)
        for dy in (-.40*h,.40*h): self.box('steel',x*.5,y+dy,0,abs(x),.105,.15)
        self.box(m,x,y,0,w+.21,h+.25,.25)
        self.box('black',x,y,0,w+.074,h+.074,.28)
        for t in [-1,1]:
            self.box(m,x+t*(w/2+.082),y,0,.073,h+.215,.33)
            self.box(m,x,y+t*(h/2+.082),0,w+.21,.083,.33)
        self.box('cyan',x+s*(w*.4),y-h*.5-.081,.167,.077,.018,.01)

    def base(self,m='silver',height=3.6,width=.76):
        self.tag='设备仓'; w=width; h=height
        self.box('steel',0,.038,0,w+.27,.076,w+.27)
        self.box(m,0,h/2+.04,0,w,h,w,front='door')
        self.box('grey',0,h-.05,0,w+.014,.026,w+.014)
        self.box('black',0,h*.79,w*.5+.025,w*.43,.62,.058)
        self.box('glass',0,h*.79,w*.5+.056,w*.34,.49,.01)
        self.box('ruby',0,h*.79,w*.5+.068,.105,.105,.02)
        for x in (-1,1):
            for z in (-1,1): self.cyl('grey',x*(w/2+.053),.07,z*(w/2+.053),.061,.042,n=6)

    def leds(self,p,n):
        self.tag='灯头模组'; self.strip('steel',p,.075,.32)
        for i in range(n):
            a,b=p[i],p[i+1]; self.bar('sun',(*(.92*a+.08*b-[0,.042]),0),(*(.08*a+.92*b-[0,.042]),0),.035,.254)


def crescent():
    q=Model('lamp_crescent'); q.base(height=4.21,width=.84)
    q.box('silver',0,9.37,0,.30,11.22,.30); q.box('edge',-.121,9.37,.15,.033,11.15,.014)
    q.box('silver',0,14.98,0,.52,1.10,.45,front='vent')
    q.tag='月牙回弯'; q.strip('silver',curve((.83,13.46),(-1.02,13.64),(-.76,12.04),(.30,12.12)),.084,.16,-.10,.34)
    q.strip('edge',curve((-3.04,15.58),(-1.61,15.08),(.22,14.07),(.94,13.04)),.141,.39,.16)
    q.leds(curve((-2.96,15.49),(-2.36,15.26),(-1.40,14.81),n=5),5)
    q.camera(-.99,11.15); q.screen('edge'); return q


def solar():
    q=Model('lamp_solar'); q.base(height=2.55,width=.71)
    q.box('silver',0,7.71,0,.38,10.9,.38)
    q.strip('silver',curve((0,12.65),(-.02,14.30),(1.46,14.78),(3.27,14.95)),.38,.38,tip=.48)
    q.leds(curve((1.60,14.53),(2.37,14.74),(3.19,14.83),n=4),4)
    q.tag='光伏阵列'; q.cyl('steel',0,12.88,-.23,.116,3.0)
    for x in [-.69,.69]:
        q.bar('silver',(0,13.71,-.23),(x,14.75,-.32),.082)
        a=A([x,14.52,.37]); b=A([x,15.22,-1.02]);
        q.bar('edge',a,b,1.32,.073,front='solar')
    q.camera(.52,10.03); q.screen('edge'); return q


def weather():
    q=Model('lamp_weather'); q.cyl('dark',0,0,0,.98,.12); q.cyl('dark',0,.1,0,.90,.41,.66)
    q.cyl('dark',0,.48,0,.59,3.49,.89); q.cyl('dark',0,3.92,0,.42,10.51,.82)
    for y in [.48,3.9,14.10,14.40]: q.cyl('steel',0,y,0,.61 if y<4 else .48,.072)
    q.box('grey',0,2.66,.268,.38,1.21,.084); q.box('black',0,2.66,.314,.31,1.08,.02)
    for y in [2.53,2.92]: q.box('cyan',0,y,.33,.205,.061,.018)
    q.box('dark',1.04,14.24,0,2.08,.115,.13); q.bar('steel',(1.5,14.24,0),(1.84,14.38,0),.119)
    q.bar('dark',(1.7,14.33,0),(2.73,14.43,0),.238,.45,tip=.7)
    q.bar('sun',(1.91,14.23,0),(2.62,14.31,0),.057,.36)
    q.camera(.91,9.62); q.screen('dark'); q.tag='测风轴座'; q.cyl('silver',0,14.46,0,.118,.65)
    q.cyl('grey',0,14.5,0,.267,.24,.55); return q


def vane():
    q=Model('lamp_vane'); q.tag='风向标'; q.cyl('dark',0,14.97,0,.18,.37,.68)
    q.box('steel',0,15.17,0,1.52,.055,.06); q.box('amber',-.703,15.17,0,.25,.31,.048)
    for dy in [-.15,.15]: q.bar('silver',(.51,15.17+dy,0),(.86,15.17,0),.066,.054)
    return q


def magnolia():
    q=Model('lamp_magnolia'); q.cyl('bronze',0,0,0,1.02,.18); q.cyl('gold',0,.16,0,.90,.44,.74)
    q.cyl('gold',0,.54,0,.66,2.6,.86); q.cyl('gold',0,3.11,0,.45,10.36,.81)
    for y,d in [(.55,.73),(3.1,.68),(3.3,.55),(11.28,.55),(11.44,.54),(12.81,.57),(13.13,.67)]: q.cyl('brass',0,y,0,d,.104)
    for j in range(8):
        t=pi*j/4; q.cyl('brass',.201*cos(t),3.26,.201*sin(t),.042,8.16,n=6)
    q.tag='鎏金花托'
    for n,r,h,shift in [(8,1.68,13.34,0),(5,.9,14.2,.34),(1,0,14.65,0)]:
        for j in range(n):
            t=2*pi*j/n+shift; u=A([cos(t),0,sin(t)]); v=A([sin(t),0,-cos(t)]); up=A([0,1,0]); end=u*r+up*h
            p=curve((0,h-2.06),(.24,h-.69),(r,h-1.02),(r,h),n=6)
            if n>1:
                branch=[]
                for i,(a,b) in enumerate(p):
                    dr,dy=unit(p[min(i+1,len(p)-1)]-p[max(i-1,0)])
                    branch.append(A([u*a+up*b+.0485*((u*dy-up*dr)*cos(s)+v*sin(s)) for s in np.arange(6)*pi/3]))
                q.rings('gold',branch)
            else: q.cyl('brass',0,13,0,.154,1.73)
            x,y,z=end; q.cyl('gold',x,y-.18,z,.129,.24,2.82,n=8)
            if n==8:
                q.cyl('warm',x,y-.176,z,.302,.092,1.19,n=8)
                q.cyl('sun',x,y-.232,z,.209,.068,1.34,n=8)
            rings=[]
            for dy,w,fall in [(0,.093,0),(.14,.18,.008),(.36,.225,.037),(.59,.213,.103),(.81,.156,.19),(.98,.091,.25),(1.065,.036,.266),(1.08,.009,.268)]:
                off=end+up*dy+u*(fall if n>1 else 0)
                rings.append(A([off+w*(u*cos(a)+v*sin(a)) for a in np.arange(8)*pi/4]))
            q.rings('jade',rings)
            if n>1:
                for s in [-1,1]:
                    q.bar('brass',end+v*s*.13,end+up*.30+v*s*.242+u*.065,.05,tip=.22)
    scale=A([1.35,1.25,1.35])
    q.faces=[(m,p*scale,unit(n/scale),uv,tag,i) for m,p,n,uv,tag,i in q.faces]
    return q


def knot():
    q=Model('lamp_knot'); q.cyl('grey',0,0,0,.86,.09); q.cyl('silver',0,.08,0,.74,.32,.39)
    q.cyl('silver',0,.35,0,.287,11.8,.76); q.box('blue',-.24,2.48,0,.79,2.89,.51)
    q.box('edge',-.10,2.48,.05,.72,2.96,.49); q.box('amber',-.535,2.96,.267,.107,.33,.045)
    q.bar('silver',(-.59,3.86,0),(.12,4.13,0),.166,.51); q.bar('silver',(-.59,1.10,0),(.12,.84,0),.166,.51)
    q.strip('silver',curve((0,11.75),(-.01,13.76),(.83,15.03),(2.46,15.39)),.128,.15,tip=.72)
    q.bar('grey',(2.12,15.29,0),(3.47,15.57,0),.22,.45,front='slit'); q.bar('sun',(2.36,15.236,0),(3.40,15.444,0),.051,.39)
    q.box('silver',.21,11.53,0,.72,.79,.40); q.bar('navy',(0,10.84,0),(.61,11.21,0),.066,.29)
    q.camera(1.02,11.84); q.screen('silver'); q.tag='回纹挂架'
    q.box('silver',.78,9.85,0,1.82,.091,.12); q.box('silver',.62,7.6,0,1.33,.085,.12)
    for a,b in [((.19,9.29),(.19,9.64)),((.19,9.64),(.65,9.64)),((.65,9.64),(.65,9.82)),((.35,9.32),(.35,9.47)),((.35,9.47),(.81,9.47)),((.81,9.47),(.81,9.83))]: q.bar('grey',(*a,0),(*b,0),.054)
    q.tag='盘长结'; x=1.31; y=8.52
    q.cyl('red',x,9.29,0,.058,.58,n=6)
    for j in range(4):
        a=pi/2*j; c=A([x+.72*cos(a),y+.72*sin(a)])
        q.strip('ruby',[c+.223*A([cos(t),sin(t)]) for t in np.linspace(0,2*pi,17)],.071,.085)
    for j in [-1,0,1]:
        for k in [-1,0,1]:
            c=A([x+(j+k)*.224,y+(j-k)*.224]); q.strip('ruby',[c+A(b) for b in [(0,.235),(.235,0),(0,-.235),(-.235,0),(0,.235)]],.068,.077,.022*((j+k)%2))
    q.tag='金箍流苏'; q.cyl('ruby',x,6.64,0,.144,1.09,1.14,n=8)
    for y in [7.54,6.72]: q.cyl('brass',x,y,0,.195,.099,n=8)
    for j in range(-3,4): q.bar('red' if j%2 else 'ruby',(x+j*.019,6.72,0),(x+j*.042,5.54-.015*cos(j),0),.047,.095)
    return q


def ribbon():
    q=Model('lamp_ribbon'); q.cyl('grey',0,0,0,.89,.08); q.cyl('silver',0,.07,0,.77,.29,.38)
    q.box('silver',0,7.03,0,.238,13.46,.247)
    q.tag='飘带下弧'; a=curve((-.53,.39),(1.56,1.39),(1.60,2.59),(0,4.11),n=18)
    for i in range(5,18):
        y0,y1=a[i][1],a[i+1][1]; x0,x1=a[i][0],a[i+1][0]
        q.box('blue',max(x0,x1)*.49,(y0+y1)/2,0,max(x0,x1),y1-y0+.002,.19)
    q.strip('edge',a,.235,.39,.08)
    q.tag='飘带上弧'; b=curve((0,4.11),(-2.02,6.03),(-2.92,7.61),(-2.35,10.06),n=20)
    c=curve((-2.35,10.06),(-1.72,12.93),(.48,14.59),(3.58,15.34),n=22)
    q.strip('silver',np.vstack([b,c[1:]]),.222,.407,.08,1.24)
    q.strip('edge',np.vstack([b,c[1:]]),.078,.025,.292)
    q.leds(curve((2.18,14.74),(2.91,14.99),(3.49,15.13),n=5),5)
    q.screen('blue'); q.tag='顶部监测器'; q.cyl('steel',3.33,15.32,0,.052,.43,n=8)
    q.bar('dark',(3.14,15.71,0),(3.54,15.78,0),.077,.11)
    q.cyl('edge',3.60,14.98,0,.17,.32,n=8); q.cyl('glass',3.6,14.89,0,.133,.11,n=8)
    return q


def ink():
    q=Model('lamp_ink'); q.cyl('charcoal',0,0,0,.93,.132,n=8); q.box('ink',0,1.77,0,.684,3.45,.684)
    q.box('charcoal',0,1.68,.344,.554,2.78,.034); q.box('ink',0,1.67,.368,.515,2.72,.024,front='bridge')
    q.cyl('ink',0,3.46,0,.28,8.77); q.cyl('charcoal',0,11.94,0,.308,.077); q.cyl('ink',0,12.04,0,.314,.37)
    q.tag='回首挑檐'; q.box('ink',-.76,11.84,0,3.41,.131,.166)
    q.strip('ink',curve((-2.44,11.84),(-2.55,11.84),(-2.63,11.994),n=5),.133,.166)
    q.box('ink',.91,11.68,0,.106,.39,.166); q.box('ink',.47,11.52,0,.91,.094,.166)
    for i in range(1,24):
        x=.11+i*.031; h=.03+.154*sin(i*pi/12)**2; q.box('ink',x,11.54+h/2,0,.014,h,.024)
    q.tag='宫灯'; q.cyl('ink',-1.43,11.34,0,.129,.5,n=8); q.bar('ink',(-1.43,11.28,0),(-1.43,11.49,0),1.04,1.04,tip=1.38)
    q.box('charcoal',-1.43,11.27,0,.83,.084,.83); q.box('paper',-1.43,10.81,0,.587,.9,.587)
    for s in (-.372,.372):
        for z in (-.372,.372): q.box('ink',-1.43+s,10.8,z,.048,.98,.048)
    q.box('ink',-1.43,10.268,0,.845,.19,.845); q.box('warm',-1.43,10.166,0,.65,.023,.65)
    q.camera(-.65,8.95,'silver'); return q


def write_obj(q):
    verts={}; uvs={}; normals={}; groups={}
    def index(pool,p):
        k=tuple(round(float(v),6) for v in p); return pool.setdefault(k,len(pool)+1)
    adjacent={}
    for m,p,n,uv,tag,num in q.faces:
        for v in p: adjacent.setdefault((num,tuple(v)),[]).append(n)
    def normal(num,v,n):
        near=[a for a in adjacent[num,tuple(v)] if a@n>.47]
        return unit(np.sum(near,axis=0))
    for m,p,n,uv,tag,num in q.faces:
        face=' '.join(f'{index(verts,v)}/{index(uvs,u)}/{index(normals,normal(num,v,n))}' for v,u in zip(p,uv))
        group='glow' if m in EMIT else 'body'
        if tag=='液晶屏外框': group='indicator' if m in EMIT else 'frame'
        groups.setdefault(group,[]).append('f '+face)
    with (RES/'models/decor'/f'{q.name}.obj').open('w',encoding='ascii') as f:
        for prefix,pool in [('v',verts),('vt',uvs),('vn',normals)]:
            for values in pool: print(prefix,*values,file=f)
        for material,faces in groups.items(): print('usemtl '+material,*faces,sep='\n',file=f)
    pts=A(list(verts)); limit=20 if q.name=='lamp_magnolia' else 16
    assert np.min(pts[:,1])>=0 and np.max(pts[:,1])<limit and np.max(abs(pts[:,[0,2]]))<limit/4
    print(q.name,len(q.faces),'faces',len(verts),'vertices',pts.min(0),pts.max(0))


def blockbench(q):
    pieces={}; order=[]
    def uid(s): return str(uuid.uuid5(uuid.NAMESPACE_URL,q.name+'/'+s))
    for m,p,n,uv,tag,num in q.faces:
        if tag not in pieces:
            origin=[8,15.17*16 if tag=='风向标' else 0,8]
            pieces[tag]=dict(type='mesh',name=tag,origin=origin,rotation=[0]*3,vertices={},faces={},uuid=uid(tag),visibility=True,export=True)
            order.append(pieces[tag]['uuid'])
        obj=pieces[tag]; vv=obj['vertices']; ff=obj['faces']; keys=[]
        for v in p:
            k=uid(tag+str(num)+str(v.tolist()))[:8]; vv[k]=(v*16+[0,-obj['origin'][1],0]).round(5).tolist(); keys.append(k)
        ff[f'{len(ff):08x}']=dict(vertices=keys,uv=dict(zip(keys,(uv*SIZE).tolist())),texture=0)
    src='data:image/png;base64,'+base64.b64encode((TEX/'city_lamps.png').read_bytes()).decode()
    doc=dict(meta=dict(format_version='4.10',model_format='free',box_uv=False),name=q.name,resolution=dict(width=SIZE,height=SIZE),elements=list(pieces.values()),outliner=order,textures=[dict(name='city_lamps.png',uuid=uid('atlas'),id='0',source=src,internal=True,width=SIZE,height=SIZE,uv_width=SIZE,uv_height=SIZE)])
    (OUT/(q.name+'.bbmodel')).write_text(json.dumps(doc,ensure_ascii=False,separators=(',',':')),encoding='utf8')


def artwork():
    import random
    fontpath='C:/Windows/Fonts/msyhbd.ttc'
    def make(w,h,bg,end):
        return Image.fromarray(np.linspace(bg,end,h).astype('uint8')[:,None].repeat(w,axis=1))
    imgs={}
    for i,key in enumerate(['lamp_crescent','lamp_solar','lamp_knot','lamp_ribbon']):
        w=360; h=480 if i<2 else 640; r=random.Random(i)
        img=make(w,h,[(6,27,73),(6,26,69),(63,19,110),(20,22,106)][i],[(35,152,219),(240,154,108),(244,109,137),(166,105,241)][i]); d=ImageDraw.Draw(img)
        d.ellipse((180,h*.32,308,h*.32+128),'#ffdeb1')
        for j in range(2):
            for x in range(0,w,23):
                y=r.randrange(int(h*(.38+j*.14)),int(h*.76)); ww=r.randrange(21,56)
                d.rectangle((x,y,x+ww,h),['#42558c','#0f2351'][j]); d.line((x,y,x+ww,y),'#ffd293',2)
                for a in range(x+4,x+ww-3,7):
                    for b in range(y+6,h,13):
                        if r.random()<.43: d.rectangle((a,b,a+2,b+4),'#ffd693' if j else '#9fbbfc')
        for j in range(16):
            d.arc((-670,h*.76+j*4,345,h*1.22+j*4),275,352,fill=['#1ddaf1','#ec8293','#ffc681'][j%3],width=3)
        d.text((22,23),'城 市  /  0'+str(i+1),font=ImageFont.truetype(fontpath,19),fill='#d5f5ff')
        d.text((18,61),['夜航','暮色','流光','天际'][i],font=ImageFont.truetype(fontpath,76),fill='white')
        img.save(TEX/(key+'_default.png'));imgs[key]=img
    for state,title in [('sun','晴'),('night','晴夜'),('rain','雨'),('snow','雪'),('storm','雷雨'),('dry','干燥'),('none','无降水')]:
        img=make(240,600,(16,36,57),(57,117,145)); d=ImageDraw.Draw(img)
        def label(y,text,size,color='white'):d.text((120,y),text,anchor='mm',font=ImageFont.truetype(fontpath,size),fill=color)
        label(56,'智慧气象',38);label(103,'当 前 天 气',21,'#7feaf8'); d.line((24,142,216,142),'#74bfd2',2)
        if state in ('sun','night','dry'):
            d.ellipse((72,213,168,309),'#ffdc5c' if state!='night' else '#e3faff')
            if state=='night': d.ellipse((98,196,180,284),'#204766')
            else:
                for a in np.arange(12)*pi/6: d.line((120+60*cos(a),261+60*sin(a),120+77*cos(a),261+77*sin(a)),'#ffda66',7)
        else:
            for x,y,r in [(80,255,34),(117,234,47),(160,254,36)]:d.ellipse((x-r,y-r,x+r,y+r),'#e7f9ff')
            d.rectangle((79,251,162,289),'#e7f9ff')
            if state=='storm': d.polygon([(121,270),(151,270),(125,308),(148,308),(100,362),(111,320),(90,320)],'#ffda64')
            elif state=='snow':
                for x in (79,120,161):
                    for a in np.arange(3)*pi/3:d.line((x-13*cos(a),325-13*sin(a),x+13*cos(a),325+13*sin(a)),'white',4)
            elif state=='rain':
                for x in (79,120,161):d.line((x+7,307,x-7,342),'#64ddff',7)
        label(412,title,60);d.line((24,489,216,489),'#74bfd2',2);label(535,'●  实时观测',24,'#acffea')
        img.save(TEX/('lamp_weather_'+state+'.png'))
        if state=='sun':imgs['lamp_weather']=img
    return imgs


def view(q,angle,scale,imgs,night=False,bare=False):
    w=512; h=1024; depth=np.full((h,w),-100.); pixels=np.zeros((h,w,4),dtype='uint8')
    atlas=A(ATLAS); cam=A([sin(angle),0,cos(angle)]); right=A([cos(angle),0,-sin(angle)])
    def draw(p,uv,src,shade):
        xy=np.stack([(p@right)*scale+w/2,h-p[:,1]*scale],1); z=p@cam
        for j in range(1,len(p)-1):
            ids=[0,j,j+1]; a,b,c=xy[ids]; u,v=b-a,c-a; det=u[0]*v[1]-u[1]*v[0]
            if abs(det)<1e-6:continue
            x0,y0=np.maximum(0,np.floor(xy[ids].min(0)).astype(int)); x1,y1=np.minimum([w,h],np.ceil(xy[ids].max(0)).astype(int))
            yy,xx=np.ogrid[y0:y1,x0:x1]; x=xx+.5-a[0]; y=yy+.5-a[1]; s=(x*v[1]-y*v[0])/det; t=(y*u[0]-x*u[1])/det
            zz=z[0]+s*(z[j]-z[0])+t*(z[j+1]-z[0]); part=depth[y0:y1,x0:x1]
            mask=(s>=-1e-6)&(t>=-1e-6)&(s+t<=1.000001)&(zz>part)
            if not mask.any():continue
            part[mask]=zz[mask]; uvp=uv[0]+s[mask,None]*(uv[j]-uv[0])+t[mask,None]*(uv[j+1]-uv[0]); a,b=(np.clip(uvp,0,.999999)*src.shape[1::-1]).astype(int).T
            part=pixels[y0:y1,x0:x1]; part[mask,:3]=(src[b,a]*shade).clip(0,255).astype('uint8');part[mask,3]=255
    for m,p,n,uv,tag,num in q.faces:
        if bare and tag=='液晶屏外框':continue
        if cam@n<-1e-7:continue
        draw(p,uv,atlas,(.86+.14*max(0,n@cam)) if m=='jade' else 1 if m in EMIT else (.34 if night else 1)*(.65+.46*max(0,n@unit(A([-.5,.52,.93])))))
    if q.name in PANELS and not bare:
        x,y,pw,ph,z=PANELS[q.name]; img=Image.open(TEX/'lamp_weather_night.png') if night and q.name=='lamp_weather' else imgs[q.name]
        draw(A([[x+a*pw,y+b*ph,z] for a,b in [(-.5,-.5),(.5,-.5),(.5,.5),(-.5,.5)]]),A([(0,1),(1,1),(1,0),(0,0)]),A(img),1)
    return Image.fromarray(pixels)


if __name__=='__main__':
    ATLAS=atlas()
    imgs=artwork(); models=[crescent(),solar(),magnolia(),weather(),knot(),ribbon(),ink()]; moving=vane(); write_obj(moving)
    for i,q in enumerate(models):
        write_obj(q)
        if q.name=='lamp_weather': q.faces+=moving.faces
        blockbench(q)
        scale=51.2 if q.name=='lamp_magnolia' else 64
        front=view(q,0,scale,imgs); side=view(q,pi/2,scale,imgs); three=view(q,.45,scale,imgs)
        for im in (front,side,three):assert im.getbbox() is not None
        lod=Image.new('RGBA',(1024,1024));lod.paste(front);lod.paste(side,(512,0));lod.resize((512,512),Image.Resampling.LANCZOS).save(TEX/('lod_'+q.name+'.png'))
        if q.name in PANELS and q.name!='lamp_weather':
            no_ad=view(q,0,scale,imgs,bare=True); no_ad.save(OUT/f'bare_{i}.png')
            lod.paste(no_ad); lod.paste(view(q,pi/2,scale,imgs,bare=True),(512,0))
            lod.resize((512,512),Image.Resampling.LANCZOS).save(TEX/('lod_'+q.name+'_bare.png'))
        icon=Image.new('RGBA',(128,128)); small=three.crop(three.getbbox());small.thumbnail((124,124),Image.Resampling.LANCZOS);icon.paste(small,((128-small.width)//2,(128-small.height)//2));icon.save(RES/'textures/item'/(q.name+'.png'))
        for key,im in [('front',front),('angle',three),('night',view(q,.21,scale,imgs,True))]:im.save(OUT/f'{key}_{i}.png')
    bare=Image.new('RGB',(4*400,822),'#606d80')
    for i,j in enumerate((0,1,4,5)):
        im=Image.open(OUT/f'bare_{j}.png').resize((400,800),Image.Resampling.LANCZOS);bare.paste(im,(400*i,10),im)
    bare.save(OUT/'lamps_bare.png')
    for key in ['front','angle','night']:
        board=Image.new('RGB',(7*364,1055),'#101a2c' if key=='night' else '#606d80');d=ImageDraw.Draw(board)
        for i,q in enumerate(models):
            w=500 if i==2 else 400
            im=Image.open(OUT/f'{key}_{i}.png').resize((w,2*w),Image.Resampling.LANCZOS);board.paste(im,(364*i+182-w//2,1016-2*w),im)
            d.text((182+364*i,1034),['月弧 · 3:4','光伏 · 3:4','玉兰','智慧气象','中国结 · 9:16','飘带 · 9:16','水墨宫灯'][i],anchor='mm',font=ImageFont.truetype('C:/Windows/Fonts/msyhbd.ttc',21),fill='white')
        board.save(OUT/f'lamps_{key}.png')
