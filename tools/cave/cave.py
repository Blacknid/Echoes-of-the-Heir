"""Builds docs/maps_old/Awakening_Cave_big.tmx: the hand-made cave (Awakening_Cave_rework.tmx) with new rooms around it and the
unfinished painting at its edges. Coordinates in here are those of the hand-made map; OX,OY is where it lands in the new one."""
import sys,os,random,math,copy,xml.etree.ElementTree as E

class G: # a small grid, [y,x]
    def __init__(s,h,w,f=0): s.h,s.w=h,w; s.a=[[f]*w for _ in range(h)]
    def __getitem__(s,k): return s.a[k[0]][k[1]]
    def __setitem__(s,k,v): s.a[k[0]][k[1]]=v
    def map(s,f):
        o=G(s.h,s.w)
        for y in range(s.h):
            for x in range(s.w): o.a[y][x]=f(x,y,s.a[y][x])
        return o
    def copy(s): return s.map(lambda x,y,v:v)
    def cells(s): return [(x,y) for y in range(s.h) for x in range(s.w) if s.a[y][x]]
from PIL import Image
import tempfile
REPO=os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__)))).replace(os.sep,'/')+'/'
ROOT=REPO+'core/assets/res/'
SRC=REPO+'docs/maps_old/Awakening_Cave_rework_source.tmx'
W,H,OX,OY=90,66,6,3
random.seed(7)
src=E.parse(SRC).getroot(); SW,SH=70,60
old={}
for l in src.iter('layer'):
    d=[int(x) for x in l.find('data').text.split(',') if x.strip()]; g=G(SH,SW); g.a=[d[i*SW:i*SW+SW] for i in range(SH)]; old[l.get('name')]=g
def blank(f=0): return G(H,W,f)
def shift(a):
    o=blank()
    for y in range(SH):
        for x in range(SW):
            if 0<=y+OY<H and 0<=x+OX<W: o[y+OY,x+OX]=a[y,x]
    return o
L={k:shift(v) for k,v in old.items()}
GW=1; DET=1069; SHIN=2017; OBJ=2085; WC=4032
def gw(c,r): return GW+r*28+c
def wc(c,r): return WC+r*26+c
# ---- where is what --------------------------------------------------------
def isold(x,y): return 0<=x-OX<SW and 0<=y-OY<SH
def gid(a,x,y): return int(a[y,x])&0x1fffffff
oldwall=blank(False); water=blank(False)
for y in range(H):
    for x in range(W):
        g=gid(L['Walls'],x,y)
        if 0<g<673 and (g-1)//28 in(10,11,12,13) and not ((g-1)%28 in(9,10) and (g-1)//28==13): oldwall[y,x]=True
        if L['Ground_water'][y,x]:
            c=gid(L['Walls_water'],x,y)-WC; r=(c//26)%5 if c>=0 else -1
            water[y,x]=not(c>=0 and r in(1,2,3))
floor=blank(False)
def rect(x0,y0,x1,y1,v=True,m=None):
    for y in range(max(0,y0+OY),min(H,y1+1+OY)):
        for x in range(max(0,x0+OX),min(W,x1+1+OX)): (floor if m is None else m)[y,x]=v
def blob(cx,cy,rx,ry):
    for y in range(H):
        for x in range(W):
            if ((x-OX-cx)/rx)**2+((y-OY-cy)/ry)**2<=1: floor[y,x]=True
rect(57,33,90,37,False,water)                       # the lake steps back for the camp
rect(59,39,90,70,True,water); rect(20,56,90,70,True,water); rect(14,60,90,70,True,water)
land=water.map(lambda x,y,v:not v)
m=blank(False); rect(38,33,58,47,True,m); floor=floor.map(lambda x,y,v:v or m[y,x] and land[y,x])
blob(62.5,28,6,7); rect(57,31,67,37); rect(56,34,60,38)
rect(40,24,54,30); rect(55,25,57,27)
rect(40,17,54,19); rect(36,17,40,19)
rect(28,18,38,33); rect(26,15,37,18); rect(29,13,35,15)
m=blank(False)
for y in range(33,52):
    ks=[x for x in range(14,30) if oldwall[y+OY,x+OX]]
    for x in range(ks[-1]+1 if ks else 28 if y<40 else 21,39):
        if y<43 or x>20: m[y+OY,x+OX]=True
floor=floor.map(lambda x,y,v:v or m[y,x] and land[y,x])
rect(11,18,24,34); rect(13,35,14,38); rect(11,39,18,42); rect(39,25,39,27); rect(48,30,49,34); rect(4,48,12,49); rect(68,27,73,28); rect(24,28,28,30)
rect(26,12,27,16); rect(20,11,27,13); rect(14,9,20,13)
rect(13,47,27,50); floor=floor.map(lambda x,y,v:v and land[y,x])
# the hand-made walls stay walls, but for the gap into the gallery, the pillar where the portrait room begins, and what stood in the way
keep=oldwall.copy(); rect(25,29,28,30,False,keep); rect(13,32,15,44,False,keep); 
keep=keep.map(lambda x,y,v:v and not(39+OX==x and 25+OY<=y<=27+OY or y-OY in(39,40,41,42) and x-OX<=18)); floor=floor.map(lambda x,y,v:v and not keep[y,x])
rect(50,31,50,33,False); rect(52,28,54,33,False); rect(55,28,57,33,False); rect(58,33,58,33)                             # the short cut is two wide
rect(29,13,35,16)
opened=blank(False); rect(28,-3,36,14,True,opened); rect(-6,47,11,50,True,opened); rect(70,26,84,29,True,opened) # behind the way out there is no rock
# ---- how far from where one can walk (or swim) ----------------------------
def dist(mask,scale=1):
    c=mask.cells(); o=G(H*scale,W*scale,99.0)
    for y in range(H*scale):
        for x in range(W*scale):
            px,py=(x+.5)/scale-.5,(y+.5)/scale-.5
            o.a[y][x]=math.sqrt(min([max(0,abs(a-px)-.5)**2+max(0,abs(b-py)-.5)**2 for a,b in c if abs(a-px)<20 and abs(b-py)<20] or [400]))
    return o
D=dist(floor)
solid=floor.map(lambda x,y,v:not v and not water[y,x])
rock=solid.map(lambda x,y,v:v and D[y,x]<=4.1 and not opened[y,x])
# ---- rock ------------------------------------------------------------------
handwall=L['Walls']; wall=blank(); over=blank(); shadow=blank()
def S_(x,y): return not(0<=x<W and 0<=y<H) or solid[y,x]
def bottom(x,y):
    n=0
    while S_(x,y+n+1) and n<9: n+=1
    return n
for y in range(H):
    for x in range(W):
        if not rock[y,x]: continue
        d=bottom(x,y); Wf,Ef,N=not S_(x-1,y),not S_(x+1,y),not S_(x,y-1)
        dl=-1 if Wf else bottom(x-1,y); dr=-1 if Ef else bottom(x+1,y)
        if Wf: # how far above this row does the wall to the left end
            k=1
            while k<9 and not S_(x-1,y-k): k+=1
            sl=d+k if k<9 else 99
        else: sl=d-dl
        if Ef:
            k=1
            while k<9 and not S_(x+1,y-k): k+=1
            sr=d+k if k<9 else 99
        else: sr=d-dr
        if d<3 and sl==1 and not N: t=gw(10,12-d) if d<3 else 0
        elif d<3 and sr==1 and not N: t=gw(9,12-d)
        elif d>=2 and not Wf and dl in(0,1) and not N: t=gw(14,11-dl)
        elif d>=2 and not Ef and dr in(0,1) and not N: t=gw(12,11-dr)
        else:
            row=13-d if d<2 else 10 if N else 11
            col=1 if Wf and not Ef else 3 if Ef and not Wf else 2
            if col==2 and (row!=11) and not(Wf or Ef): col=16 if x%2 else 17
            t=gw(col,row)
            if N and d>=2 and col==17: over[y-1,x]=gw(17,9)
            if row==11 and col==2 and not S_(x-1,y-1): t=gw(21,13)
            if row==11 and col==2 and not S_(x+1,y-1): t=gw(19,13)
        wall[y,x]=t
        if d==0 and y+1<H and floor[y+1,x] and (t-1)//28==13:
            c=(t-1)%28
            if c in(1,2,3): shadow[y+1,x]=gw(c,14)
L['Walls']=wall; L['Walls_vertically']=over
thin=[(x-OX,y-OY) for y in range(1,H-1) for x in range(W) if solid[y,x] and not S_(x,y-1) and bottom(x,y)<2]
print('thin rock at',thin[:20])
# ---- water and its banks ---------------------------------------------------
ground=blank(gw(2,2)); wat=blank(); coast=blank(); foam=blank()
Wt=lambda x,y: 0<=x<W and 0<=y<H and water[y,x]
for y in range(H):
    for x in range(W):
        near=any(Wt(x+a,y+b) for a in(-1,0,1) for b in(-1,0,1))
        if water[y,x] or near: wat[y,x]=WC+25
        if water[y,x]:
            if not Wt(x,y-1) and y: foam[y,x]=wc(1 if Wt(x-1,y-1) else 3 if Wt(x+1,y-1) else 2,4)
            elif not Wt(x,y+1) and y<H-1: foam[y,x]=wc(1 if Wt(x-1,y+1) else 3 if Wt(x+1,y+1) else 2,0)
            elif not Wt(x-1,y) and x: foam[y,x]=wc(4,2)
            elif not Wt(x+1,y) and x<W-1: foam[y,x]=wc(0,2)
        elif near:
            n,s,w,e=Wt(x,y-1),Wt(x,y+1),Wt(x-1,y),Wt(x+1,y)
            if s or n: t=(1 if w else 3 if e else 2, 3 if s else 1)
            elif w or e: t=(1 if w else 3,2)
            else: t=(9,1) if Wt(x+1,y+1) else (12,1) if Wt(x-1,y+1) else (9,4) if Wt(x+1,y-1) else (12,4)
            coast[y,x]=wc(*t)
L['Ground']=ground; L['Ground_water']=wat; L['Walls_water']=coast; L['Walls_water_2']=foam
# what lay where there is rock or nothing now goes away
for k in('Ground_details','Plants_under','Plants_over','Objects','Objects_2','Ceilling','Whisps','Effects','Spawn'):
    L[k]=L[k].map(lambda x,y,v:v if floor[y,x] or k in('Plants_over','Ceilling','Objects','Plants_under','Objects_2') and D[y,x]<=2.8 else 0)
for k in('Effects_walls','Walls_details'): L[k]=L[k].map(lambda x,y,v:v if D[y,x]<=3.5 else 0)
for k in L:
    if k in('Ground','Ground_water','Walls_water','Walls_water_2','Walls','Walls_vertically'): continue
    for (x0,y0,x1,y1) in((13,32,18,44),(14,15,17,18),(37,14,42,18),(52,14,56,17),(16,15,21,18),(38,25,40,28)): rect(x0,y0,x1,y1,0,L[k])
L['Entrance_Canvas']=L['Entrance_Canvas'].map(lambda x,y,v:0 if rock[y,x] else v)
L['Plants_over']=L['Plants_over'].map(lambda x,y,v:v or (handwall[y,x] if gid(handwall,x,y)>=7724 and not rock[y,x] else 0))
exec(open(os.path.dirname(os.path.abspath(__file__))+'/cave2.py',encoding='utf-8').read())
exec(open(os.path.dirname(os.path.abspath(__file__))+'/cave3.py',encoding='utf-8').read())
