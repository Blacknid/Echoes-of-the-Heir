from PIL import Image,ImageDraw
import random,math,os
random.seed(3)
import tempfile
OUT=tempfile.gettempdir().replace(os.sep,'/')+'/eoth_cave/'; os.makedirs(OUT,exist_ok=True) # copy Story.png from there to tiles/AWAKENING CAVE
def im(w,h): return Image.new('RGBA',(w,h))
INK=(20,14,24,255); GOLD=[(92,58,34,255),(150,98,48,255),(206,150,74,255),(240,200,118,255)]
def frame(w,h,top=0):
    i=im(w,h); d=ImageDraw.Draw(i); d.rectangle((0,top,w-1,h-1),fill=INK); d.rectangle((1,top+1,w-2,h-2),fill=GOLD[1]); d.line((1,top+1,w-2,top+1),fill=GOLD[3]); d.line((1,top+1,1,h-2),fill=GOLD[2])
    d.line((1,h-2,w-2,h-2),fill=GOLD[0]); d.line((w-2,top+2,w-2,h-2),fill=GOLD[0]); d.rectangle((3,top+3,w-4,h-4),fill=INK)
    for c in((1,top+1),(w-3,top+1),(1,h-3),(w-3,h-3)): d.rectangle((c[0],c[1],c[0]+1,c[1]+1),fill=GOLD[3])
    return i,d
def grad(d,x0,y0,x1,y1,cols):
    n=len(cols)
    for y in range(y0,y1+1):
        k=(y-y0)*n/(y1-y0+1); c=cols[int(k)]; d.line((x0,y,x1,y),fill=c)
        if k-int(k)>.6 and int(k)+1<n:
            for x in range(x0+y%2,x1+1,2): d.point((x,y),fill=cols[int(k)+1])
def rgb(h): return tuple(int(h[i:i+2],16) for i in(1,3,5))+(255,)
def sky(kind):
    i,d=frame(32,28); b=(4,4,27,23)
    if kind=='dawn': grad(d,4,4,27,15,[rgb(c) for c in('#5a5a9c','#a86a9c','#e8886c','#f8c070')]); d.ellipse((10,9,21,20),fill=rgb('#ffe08a')); d.ellipse((12,11,19,18),fill=rgb('#fff4c0')); hills=('#6a4a6c','#54385c')
    if kind=='noon': grad(d,4,4,27,15,[rgb(c) for c in('#3f8fd0','#62b0e0','#98d4ec')]); d.ellipse((12,5,19,12),fill=rgb('#fff0a0')); [d.point(p,fill=rgb('#ffe070')) for p in((15,3),(16,3),(10,8),(21,8),(11,4),(20,4),(11,13),(20,13),(15,14),(16,14))]; hills=('#5aa04c','#48883f')
    if kind=='night': grad(d,4,4,27,15,[rgb(c) for c in('#0e1438','#18204c','#283464')]); d.ellipse((14,5,21,12),fill=rgb('#e8ecf8')); d.ellipse((12,4,18,10),fill=rgb('#121a42')); [d.point(p,fill=rgb('#c8d4ff')) for p in((6,6),(9,10),(24,7),(25,13),(7,13),(12,13),(23,4))]; hills=('#1c2c4c','#14203a')
    for x in range(4,28):
        a=int(15+2*math.sin(x/4)); d.line((x,a,x,23),fill=rgb(hills[0])); b2=int(19+1.5*math.sin(x/3+2)); d.line((x,b2,x,23),fill=rgb(hills[1]))
    # two little figures, at play, then side by side, then one alone
    def fig(x,y,c): d.rectangle((x,y,x+1,y+2),fill=rgb(c)); d.point((x,y-1),fill=rgb('#f0c8a0')); d.point((x+1,y-1),fill=rgb('#f0c8a0'))
    if kind=='dawn': fig(11,19,'#d8d0c0'); fig(20,18,'#7050a0')
    if kind=='noon': fig(14,19,'#e8e0d0'); fig(17,19,'#7050a0')
    if kind=='night': fig(9,19,'#b8b4b0')
    o=im(32,32); o.paste(i,(0,2)); return o
def portrait():
    i,d=frame(48,32); grad(d,4,4,43,27,[rgb(c) for c in('#4a2c34','#5c3640','#3c2430')])
    for x in range(4,44,6): d.line((x,4,x,27),fill=rgb('#54303a'))
    d.rectangle((17,16,30,27),fill=rgb('#8a2c3c')); d.rectangle((19,15,28,17),fill=rgb('#e8e0d0')); d.rectangle((23,18,24,27),fill=rgb('#e0b050')) # the king
    d.rectangle((20,8,27,14),fill=rgb('#e8b890')); d.rectangle((20,12,27,15),fill=rgb('#8a8078')); d.rectangle((22,11,22,11),fill=INK); d.rectangle((25,11,25,11),fill=INK)
    d.rectangle((19,6,28,8),fill=rgb('#f0c860')); [d.point((x,5),fill=rgb('#f0c860')) for x in(19,22,25,28)]; d.point((22,7),fill=rgb('#d04050'))
    d.rectangle((7,19,15,27),fill=rgb('#d8ccb4')); d.rectangle((8,12,14,18),fill=rgb('#f0c8a0')); d.rectangle((8,11,14,13),fill=rgb('#8c6848')); d.point((10,15),fill=INK); d.point((13,15),fill=INK)
    d.line((12,18,13,18),fill=rgb('#b06058'))
    d.rectangle((32,19,40,27),fill=rgb('#5a4090')); d.rectangle((33,12,39,18),fill=rgb('#f0c8a0')); d.rectangle((33,11,39,12),fill=rgb('#2c2034'))
    for a,b,c,e in((31,10,41,19),(41,11,31,18),(33,9,39,20),(31,15,41,13),(36,9,35,20)): d.line((a,b,c,e),fill=rgb('#c8c0c8')); d.line((a,b+1,c,e+1),fill=INK)
    return i
def torn(k):
    i,d=frame(32,28); d.rectangle((4,4,27,23),fill=rgb('#b8ac98'))
    for _ in range(40): d.point((random.randint(4,27),random.randint(4,23)),fill=rgb('#a09480'))
    base=rgb('#3c5a6c') if k else rgb('#7a4a3c')
    for x in range(4,28): d.line((x,4,x,4+int(5+3*math.sin(x/3+k*2))),fill=base)
    pts=[(8,4),(13,11),(10,15),(17,23),(21,23),(16,14),(19,10),(12,4)] if not k else [(27,7),(18,12),(20,16),(6,21),(4,19),(15,14),(14,10),(27,4)]
    d.polygon(pts,fill=INK); d.line(pts[:4],fill=rgb('#e8dcc4')); d.line(pts[4:7],fill=rgb('#887c6c'))
    d.polygon([(13,11),(16,13),(12,17)],fill=rgb('#d0c4ac'))
    o=im(32,32); o.paste(i,(0,2)); return o
def easel():
    i=im(32,32); d=ImageDraw.Draw(i); w=[rgb('#4a3028'),rgb('#7a5040')]
    d.line((15,2,6,31),fill=INK,width=3); d.line((16,2,26,31),fill=INK,width=3); d.line((15,2,6,30),fill=w[1]); d.line((16,2,25,30),fill=w[0]); d.line((16,1,16,28),fill=w[0])
    d.rectangle((5,5,26,21),fill=INK); d.rectangle((6,6,25,20),fill=rgb('#c8bca8')); d.line((6,6,25,6),fill=rgb('#e8dcc8')); d.rectangle((4,22,27,23),fill=w[1]); d.line((4,24,27,24),fill=INK)
    for a,b,c,e in((10,17,10,11),(10,11,14,9),(14,9,18,11),(18,11,18,17),(12,13,12,13),(16,13,16,13)): d.line((a,b,c,e),fill=rgb('#6c6478')) # somebody has begun a face
    return i
def fire(f):
    i=im(32,32); d=ImageDraw.Draw(i)
    for a in range(10): t=a/10*6.283; x,y=16+11*math.cos(t),26+4*math.sin(t); d.rectangle((x-2,y-1,x+1,y+1),fill=rgb('#4c4a5c')); d.line((x-2,y-1,x+1,y-1),fill=rgb('#70708a'))
    d.line((8,27,23,24),fill=rgb('#3c241c'),width=3); d.line((9,24,24,27),fill=rgb('#5c3828'),width=3)
    random.seed(f*7+1); lean=[0,1,0,-1][f]
    for x in range(-7,8):
        h=(1-abs(x)/8)**.8*18+random.randint(-3,2); 
        for c,k in(('#c83c28',1),('#f07830',.75),('#f8b848',.5),('#fff0b0',.25)):
            if abs(x)<7*k+1: hh=int(h*k); d.line((16+x,25,16+x+(lean if hh>8 else 0),25-hh),fill=rgb(c))
    for _ in range(3): d.point((16+random.randint(-6,6),random.randint(1,8)),fill=rgb('#ffb050'))
    return i
def splat(seed,c,n=4,big=3):
    random.seed(seed); i=im(16,16); d=ImageDraw.Draw(i); dark,mid,hi=c
    cs=[(random.randint(5,10),random.randint(6,10),big)]+[(random.randint(2,13),random.randint(3,13),random.choice((0,1))) for _ in range(n)]
    for x,y,r in cs: d.ellipse((x-r,y-r*.7,x+r,y+r*.7+1),fill=dark)
    for x,y,r in cs: 
        if r: d.ellipse((x-r,y-r*.7,x+r,y+r*.7),fill=mid)
    x,y,r=cs[0]; d.line((x-1,y-1,x,y-1),fill=hi); return i
def bedroll():
    i=im(32,16); d=ImageDraw.Draw(i); d.rectangle((2,4,29,13),fill=INK); d.rectangle((3,5,28,11),fill=rgb('#6c3840')); d.rectangle((3,11,28,12),fill=rgb('#4c2830')); d.rectangle((3,5,9,11),fill=rgb('#b0a490')); d.rectangle((4,6,8,9),fill=rgb('#d0c4ac')); [d.line((x,5,x,11),fill=rgb('#844850')) for x in(13,18,23)]; return i
def shield():
    i=im(16,16); d=ImageDraw.Draw(i); d.polygon([(2,1),(13,1),(13,9),(7,15),(2,9)],fill=INK); d.polygon([(3,2),(12,2),(12,8),(7,13),(3,8)],fill=rgb('#8a2c3c')); d.line((7,2,7,13),fill=rgb('#e0b050')); d.rectangle((5,5,9,6),fill=rgb('#f0c860')); [d.point((x,4),fill=rgb('#f0c860')) for x in(5,7,9)]; d.line((9,9,12,5),fill=INK); return i
WARM=(rgb('#7a4a28'),rgb('#e0a040'),rgb('#fff0b0')); TEAL=(rgb('#1c4c54'),rgb('#48b8b0'),rgb('#c8fff0')); DARKINK=(rgb('#4a2870'),rgb('#120a1c'),rgb('#9060c8'))
A=im(16*16,16*12); pos={}
def put(n,i,c,r): A.paste(i,(c*16,r*16)); pos[n]=(c,r,i.width//16,i.height//16)
put('dawn',sky('dawn'),0,0); put('noon',sky('noon'),2,0); put('night',sky('night'),4,0); put('torn0',torn(0),6,0); put('torn1',torn(1),8,0); put('easel',easel(),10,0)
put('portrait',portrait(),0,2); put('bed',bedroll(),3,2); put('shield',shield(),5,2)
for k in range(4): put('fire%d'%k,fire(k),k*2,4)
for k in range(8): put('warm%d'%k,splat(k+1,WARM,3+k%3,2+k%2),k,6)
for k in range(6): put('teal%d'%k,splat(k+21,TEAL),k,7)
def pool(seed):
    i=im(32,32); d=ImageDraw.Draw(i); random.seed(seed); cs=[(16+random.randint(-6,6),17+random.randint(-5,5),random.randint(3,8)) for _ in range(5)]+[(random.randint(3,28),random.randint(5,28),1) for _ in range(6)]
    for x,y,r in cs: d.ellipse((x-r-1,y-r*.6-1,x+r+1,y+r*.6+1),fill=DARKINK[0])
    for x,y,r in cs: d.ellipse((x-r,y-r*.6,x+r,y+r*.6),fill=DARKINK[1])
    for x,y,r in cs[:3]: d.line((x-2,y-int(r*.3),x,y-int(r*.3)),fill=DARKINK[2])
    return i
for k in range(3): put('ink%d'%k,pool(k+5),k*2,8)
A=A.resize((A.width*2,A.height*2),0); A.save(OUT+'Story.png',optimize=True)
B=Image.new('RGBA',A.size,(61,58,80,255)); B.alpha_composite(A); B.convert('RGB').resize((B.width*2,B.height*2),0).save(OUT+'story_view.png')
