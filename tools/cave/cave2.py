# ---- the unfinished painting ------------------------------------------------
def hsh(x,y,s): 
    h=(x*374761393+y*668265263+s*2147483647)&0xffffffff; h=((h^(h>>13))*1274126177)&0xffffffff; return ((h^(h>>16))&0xffff)/65535
def noise(x,y,s):
    i,j=math.floor(x),math.floor(y); u,v=x-i,y-j; u=u*u*(3-2*u); v=v*v*(3-2*v)
    return (hsh(i,j,s)*(1-u)+hsh(i+1,j,s)*u)*(1-v)+(hsh(i,j+1,s)*(1-u)+hsh(i+1,j+1,s)*u)*v
D2=dist(floor,2)
def far(px,py): # tiles to the nearest floor, for an art pixel
    x,y=px/8-.5,py/8-.5; i,j=max(0,min(W*2-2,math.floor(x))),max(0,min(H*2-2,math.floor(y))); u,v=x-i,y-j; a=D2.a
    return (a[j][i]*(1-u)+a[j][i+1]*u)*(1-v)+(a[j+1][i]*(1-u)+a[j+1][i+1]*u)*v
def mixc(a,b,k): return tuple(round(a[i]+(b[i]-a[i])*k) for i in range(3))
BLACK,SLATE,CANVAS,THREAD,LINE,PENCIL=(16,13,19),(40,40,56),(62,66,86),(72,77,99),(104,108,134),(38,40,58)
PAINTS=[(62,120,120),(150,84,62),(96,70,130),(70,96,140)]
WATER=(72,104,140)
CS=11 # size of the sketched stones
def stone(px,py):
    ci,cj=px//CS,py//CS; best=9e9; w=0
    for a in(-1,0,1):
        for b in(-1,0,1):
            qx=(ci+a+hsh(ci+a,cj+b,11))*CS; qy=(cj+b+hsh(ci+a,cj+b,12))*CS; d=(qx-px)**2+1.7*(qy-py)**2
            if d<best: best=d; w=(ci+a)*7919+cj+b
    return w
edge=Image.new('RGBA',(W*16,H*16)); ep=edge.load()
exit_x,exit_y=(32+OX)*16,(15+OY)*16
DO=dist(opened)
for cy in range(H):
    for cx in range(W):
        if D[cy,cx]<2.2 and not opened[cy,cx] and not(solid[cy,cx] and DO[cy,cx]<3.2): continue
        ex,ey=cx-OX,cy-OY; way=ey<15 and 20<ex<40
        isw=water[cy,cx]
        for py in range(cy*16,cy*16+16):
            for px in range(cx*16,cx*16+16):
                f=far(px,py)+(noise(px/21,py/21,1)-.5)*1.5+(noise(px/6,py/6,2)-.5)*.5
                weave=THREAD if (px%4==0 and py%4<3) or (py%4==3 and px%4!=0 and hsh(px//4,py,5)<.6) else CANVAS
                if isw or (D[cy,cx]<9 and any(Wt(cx+a,cy+b) for a in(-1,0,1) for b in(-1,0,1))):
                    if not isw: f=f+.5
                    g=far(px,py)+(noise(px/38,py/4,3)-.5)*5+(noise(px/9,py/2,4)-.5)*1.5  # long strokes
                    if g<7.6: continue
                    c=WATER if g<8 else weave
                    if g>8.6 and noise(px/30,py/2.2,6)>.70 and g<12: c=mixc(WATER,CANVAS,.35)
                else:
                    if opened[cy,cx]:
                        inn=(exit_y-py)/16 if way else (17.6-px/16) if ex<30 else (px/16-76.3)   # tiles since the cave was left behind
                        f=max(f,2.6+max(0,inn)*.9+(noise(px/9,py/9,9)-.5)*1.2)
                        if f<3.1 or f<3.6 and (px+py)%2: continue
                        f+=.8
                    elif DO[cy,cx]<3.5 and not floor[cy,cx]: # rock beside an opening into the sketch fades into it
                        lx,ly=(px+.5)/16,(py+.5)/16; best=9
                        for a in range(-4,5):
                            for b in range(-4,5):
                                if 0<=cx+a<W and 0<=cy+b<H and opened[cy+b,cx+a]: best=min(best,math.hypot(max(0,cx+a-lx,lx-cx-a-1),max(0,cy+b-ly,ly-cy-b-1)))
                        f=max(f,5.6-best*1.5+(noise(px/9,py/9,9)-.5)*1.6)
                    if f<3.0: continue
                    k=min(1,(f-3.0)/2.2)
                    if f<3.35 and (px+py)%2: continue
                    c=mixc(BLACK,SLATE,min(1,k*2)) if k<.5 else mixc(SLATE,weave,(round((k-.5)*8)/4))
                    if f<7.5:
                        w=stone(px,py); line=w!=stone(px+1,py) or w!=stone(px,py+1)
                        if line and noise(px/8,py/8,7)>.2+max(0,f-4)*.16: c=mixc(c,LINE,.75 if f<4.6 else .45) if f<5.4 else PENCIL
                        elif f>3.8 and (px-py)%5==0 and noise(px/13,py/13,8)>.72: c=mixc(c,LINE if f<5 else PENCIL,.45)
                    if 5.2<f<8.5 and noise(px/14,py/5,21)>.85: c=mixc(PAINTS[int(noise(px/60,py/60,22)*3.99)],c,.25 if noise(px/5,py/1.5,23)>.35 else .8)
                ep[px,py]=c+(255,)
# tiles out of it
cells={}; tiles=[]; edgeL=blank()
for y in range(H):
    for x in range(W):
        t=edge.crop((x*16,y*16,x*16+16,y*16+16))
        if t.getbbox() is None: continue
        b=t.tobytes()
        if b not in cells: cells[b]=len(tiles); tiles.append(t)
        edgeL[y,x]=EDGE_GID+cells[b] if False else cells[b]+1
cols=64; rows=-(-len(tiles)//cols); sheet=Image.new('RGBA',(cols*32,rows*32))
for i,t in enumerate(tiles): sheet.paste(t.resize((32,32),0),(i%cols*32,i//cols*32))
EDGEPNG=ROOT+'tiles/AWAKENING CAVE/Canvas_edge.png'; OUTDIR=tempfile.gettempdir().replace(os.sep,'/')+'/eoth_cave/'; os.makedirs(OUTDIR,exist_ok=True)
sheet.save(OUTDIR+'Canvas_edge.png',optimize=True); print('edge tiles',len(tiles),sheet.size,os.path.getsize(OUTDIR+'Canvas_edge.png'))
import pickle; pickle.dump((edgeL.a,cols,rows),open(OUTDIR+'edge.pk','wb'))
