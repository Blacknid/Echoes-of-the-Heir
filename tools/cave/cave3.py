from xml.sax.saxutils import escape
shutil=__import__('shutil')
EDGE,STORY=9000,15000; SC=16
def st(c,r): return STORY+r*SC+c
def new(): return blank()
deco,deco2,under,glow=new(),new(),new(),new()   # upright things (two layers, for what overlaps), things flat on the ground, sparkle
blocks=[]                                       # collision, in map pixels
offsets={}                                      # tile of the Objects sheet -> sortYOffset it needs
def stamp(layer,base,cols,c,r,w,h,x,y,sort=True,foot=None):
    """Puts w*h tiles of a sheet so that their top left is at x,y. foot: what of the bottom row is solid, as x0,x1 in tiles."""
    for j in range(h):
        for i in range(w):
            g=base+(r+j)*cols+c+i
            if 0<=y+j<H and 0<=x+i<W: layer[y+j,x+i]=g
            if sort and j<h-1: offsets[g]=64*(h-1-j)
    if foot: blocks.append(((x+foot[0])*32,(y+h-1)*32+6,(foot[1]-foot[0])*32,18))
obj=lambda c,r,w,h,x,y,foot=None,l=None: stamp(l or deco,OBJ,21,c,r,w,h,x,y,True,foot)
det=lambda c,r,w,h,x,y,l=None: stamp(l or under,DET,21,c,r,w,h,x,y,False)
sto=lambda c,r,w,h,x,y,l=None,foot=None,sort=True: stamp(l or under,STORY,SC,c,r,w,h,x,y,sort,foot)
# camp: somebody has lived here for a while
obj(1,14,5,5,66,25,(.5,4))            # the mushroom house
sto(0,4,2,2,68,32,deco2,(.4,1.6))     # the fire (it burns, see below)
sto(3,2,2,1,65,32); sto(5,2,1,1,71,30); sto(10,0,2,2,72,35,deco2,(.4,1.6))
obj(1,19,4,5,71,26,(1,3))            # plant with lights

obj(8,21,2,3,65,36,None,deco2)

# fight room: ink everywhere
for x,y,k in((48,29,0),(53,28,1),(56,31,2),(50,31,1),(58,28,2)): sto(k*2,8,2,2,x,y,None,None,False)
obj(1,5,3,3,47,30-1,(.4,2.4),deco2)
# the alcove with the chest: red crystals
obj(1,1,3,3,47,20,(.4,2.6)); obj(4,1,3,3,53,19,(.4,2.4))
# the hall
obj(1,8,4,6,41,30,(1.4,2.8)); obj(13,10,3,4,35,24,(.8,2)); obj(16,11,2,3,38,25,(.6,1.6),deco2); obj(5,10,3,4,40,21,(.8,2)); obj(17,37,3,5,34,33,(.6,2.4),deco2)
det(13,18,2,2,39,27); det(1,20,2,2,36,30); det(18,17,3,2,42,27)
# the gallery
PX=(18,21,24)
for k,c in zip((2,0,1),PX): sto(k*2 if k<2 else 4,0,2,2,c,19,deco2,None,False)
obj(1,32,5,5,17,31,(1,3)); obj(6,33,4,4,26,25,(.8,2.2)); obj(10,34,3,3,25,33,(.6,2))
obj(12,27,2,3,17,24,None)
sto(10,0,2,2,22,28,deco2,(.4,1.6)); det(1,18,3,2,24,24); det(13,20,3,2,20,30)
obj(3,24,1,3,61,35)  # the rest of a group the old map had at its edge
for k,x,y in(('Ground_details',22,22),('Ground_details',23,22),('Ground_details',53,27),('Ground_details',54,27),('Plants_over',25,46),('Plants_over',25,47),('Plants_over',44,27),('Plants_over',45,27)): L[k][y,x]=0 # halves of things
# the portrait, and what is left of other ones
sto(0,2,3,2,22,40,deco2,None,False); sto(8,0,2,2,46,18,deco2,None,False); sto(6,0,2,2,50,18,deco2,None,False)

obj(8,21,2,3,17,43,None); obj(15,38,2,4,23,42,(.2,1.8))
# the secret room, with somebody asleep in it
obj(15,33,5,4,20,12,(.6,4.6)); sto(10,0,2,2,25,11,deco2,(.4,1.6))
# the shore in the south west

obj(11,5,3,3,30,48,(.4,2.4)); obj(14,5,3,3,33,44,(.4,2.6)); obj(13,22,3,4,21,49,(.8,2)); obj(18,23,2,3,26,50,None); det(1,20,2,2,25,52)
# the shore of the beginning

obj(17,6,2,2,62,46,(.2,1.6))
for c,r,x,y in((2,15,66,39),(2,15,73,37),(4,15,48,47),(6,15,57,38),(8,15,36,21),(2,15,42,34),(2,15,29,23),(4,15,19,37),(6,15,31,17)): det(c,r,2,2,x,y,L['Plants_under'])
# things that only fill the rooms with life
obj(1,37,6,5,35,38,(2.5,3.5)); obj(7,37,3,5,28,20,(1,2)) if floor[24,29] else None; obj(16,27,4,3,28,26+9,None)
obj(11,19,3,3,62,40,None); obj(14,19,2,3,47,40,None); obj(16,20,2,2,69,37,None,deco2); obj(14,19,2,3,36,42,None,deco2)
obj(14,27,2,3,48,36+8,None);
det2=lambda c,r,w,h,x,y,foot=None: stamp(deco2,DET,21,c,r,w,h,x,y,True,foot)
for c,x,y in((6,32,26),(8,38,31),(6,63,41),(16,17,27),(18,41,38),(8,30,44)):
    if all(floor[y+3,x+i] for i in(0,1)): det2(c,6,2,4,x,y,(.3,1.7))
rag=L['Entrance_Canvas']
for y in(18,19):
    if rag[y,32] and not rag[y,43] and floor[y,43]: rag[y,43]=rag[y,32]^0x80000000
busy=lambda x,y:not floor[y,x] or deco[y,x] or deco2[y,x] or under[y,x] or any(gid(L[k],x,y) for k in('Ground_details','Plants_under','Objects','Objects_2','Entrance_Canvas','Spawn')) or opened[y,x]
small=[(1,18),(3,18),(6,18),(8,18),(10,18),(1,20),(3,20),(6,20),(8,20),(10,20)]+[(12,18),(14,18),(17,18),(12,20),(14,20),(16,20),(18,20)]*2
spots=floor.cells(); random.shuffle(spots); n_=0
for x,y in spots:
    if n_<74 and not any(busy(x+a,y+b) for a in(-1,0,1,2) for b in(0,1)): det(*random.choice(small),2,2,x,y); n_+=1
n_=0
for x,y in spots: # tufts at the foot of the rock
    if n_<26 and rock[y-1,x] and not any(busy(x+a,y) for a in(-1,0,1,2)): det(*random.choice(((2,15),(4,15),(6,15))),2,2,x,y-1,L['Plants_under']); n_+=1
# drops of paint, from where the Heir wakes to the fire
trail=[(57,45),(59,44),(60,42),(62,41),(62,39),(64,38),(65,36),(66,35),(67,34)]
for i,(x,y) in enumerate(trail): sto(i%8,6,1,1,x,y,None,None,False)
for i,(x,y) in enumerate([(46,29),(43,28),(40,28),(38,26),(37,23),(37,21)]): sto(i%6,7,1,1,x,y,None,None,False)     # and other ones on the way out
# sparkle on the new rock
for x,y in floor.cells():
    if rock[y-1,x] and not oldwall[y-1,x] and hsh(x,y,77)<.22:
        c,r=random.choice(((0,0),(4,0),(7,0),(8,0),(10,0),(13,0),(11,0))); stamp(L['Effects_walls'],SHIN,17,c,r,1,2,x,y-2,False)
for k,v in L.items():
    if k not in('Ground','Ground_water','Walls_water','Walls_water_2','Walls','Walls_vertically','Entrance_Canvas'):
        for (x,y) in deco.cells()+deco2.cells():
            if gid(v,x,y) and k in('Ground_details','Plants_under'): v[y,x]=0
# ---- what cannot be walked through -----------------------------------------
def row_rects(test,top,high):
    out=[]
    for y in range(H):
        x=0
        while x<W:
            if not test(x,y): x+=1; continue
            a=x; key=(top(x,y),high(x,y))
            while x<W and test(x,y) and (top(x,y),high(x,y))==key: x+=1
            out.append([a*32,y*32+key[0],(x-a)*32,key[1]])
    out.sort(); res=[]
    for b in sorted(out,key=lambda b:(b[0],b[2],b[1])):
        if res and res[-1][0]==b[0] and res[-1][2]==b[2] and abs(res[-1][1]+res[-1][3]-b[1])<.1: res[-1][3]+=b[3]
        else: res.append(b)
    return res
fl=lambda x,y:0<=x<W and 0<=y<H and floor[y,x]
near=lambda x,y:any(fl(x+a,y+b) for a in(-1,0,1) for b in(-1,0,1))
def top(x,y): return 18 if not water[y,x] and fl(x,y-1) else 0
def high(x,y):
    e=32 if water[y,x] or not fl(x,y+1) else 20
    return e-top(x,y)
walls=row_rects(lambda x,y:not fl(x,y) and near(x,y) ,top,high)
bank=row_rects(lambda x,y:fl(x,y) and water[min(H-1,y+1),x],lambda x,y:14,lambda x,y:18)
# the art of the hand-made objects keeps the collision it had
ox=[]
for g in src.iter('objectgroup'):
    if g.get('name')!='Collision': continue
    for o in g.findall('object'):
        if o.get('id') in('100','101','102','103','104','105','106','107','108','116','31','49'): ox.append(o)
# ---- objects ---------------------------------------------------------------
nid=[200]
def O(group,typ,x,y,w=None,h=None,name=None,**p):
    e=E.SubElement(group,'object',{'id':str(nid[0])}); nid[0]+=1
    if name: e.set('name',name)
    if typ: e.set('type',typ)
    e.set('x','%g'%(x*32)); e.set('y','%g'%(y*32))
    if w is not None: e.set('width','%g'%(w*32)); e.set('height','%g'%(h*32))
    if p:
        ps=E.SubElement(e,'properties')
        for k in sorted(p):
            v=p[k]; a={'name':k}
            if isinstance(v,bool): a.update(type='bool',value=str(v).lower())
            elif isinstance(v,int): a.update(type='int',value=str(v))
            else: a['value']=v
            E.SubElement(ps,'property',a)
    if w is None: E.SubElement(e,'point')
    return e
def light(g,x,y,r,c,name='Light',**p): O(g,'Lighting',x,y,name=name,lightColor=c,lightRadius=r,**p)
def fill(r):
    G_={g.get('name'):g for g in r.iter('objectgroup')}
    for g in G_.values():
        for o in list(g): 
            if o.tag=='object': g.remove(o)
    npc,objs,ev,col=G_['NPCs'],G_['Objects'],G_['Events'],G_['Collision']
    it=E.Element('objectgroup',{'id':'60','name':'InteractiveTiles'}); r.insert(list(r).index(objs)+1,it)
    def poly(x,y,pts): e=O(col,None,x/32,y/32); e.remove(e.find('point')); E.SubElement(e,'polygon',{'points':' '.join('%g,%g'%p for p in pts)})
    for x,y,w,h in walls+bank: poly(x,y,[(0,0),(w,0),(w,h),(0,h)])                       # polygons: a plain rectangle would throw a shadow
    for x,y,w,h in blocks: poly(x,y,[(6,0),(w-6,0),(w,6),(w,h-6),(w-6,h),(6,h),(0,h-6),(0,6)])
    for o in ox:
        o=copy.deepcopy(o); o.set('x','%g'%(float(o.get('x'))+OX*32)); o.set('y','%g'%(float(o.get('y'))+OY*32)); o.set('id',str(nid[0])); nid[0]+=1; col.append(o)
    e=O(npc,'NPC_Generic',69.5,30.5,name='Soldier',npcId='sword_giver_npc',lightColor='#ffcf8c',lightRadius=2)
    # things to take
    O(objs,'Chest',58,20,1,1,'Chest ( Bandage )',consumeItem=True,lootId='bandage',openAnimation='/res/objects/chests',openFrames=4,requiredItem='Key')
    O(objs,'Chest',21,16,1,1,'Chest ( Music sheet )',lootId='sheet_music',openAnimation='/res/objects/chests',openFrames=4)
    for x,y in((73,38),(29,46),(28,35)): O(objs,'Item',x,y,1,1,'Mushroom',itemId='mushroom_bundle')
    for x,y in((47,45),(35,35),(22,53)): O(objs,'Item',x,y,1,1,'Wheat',itemId='wheat')
    for x,y,n in((50,38,3),(60,47,3),(70,36,4),(54,21,5),(43,22,4),(18,28,4),(25,14,8),(14,51,10),(78,30,10)): O(objs,'Coins',x,y,1,1,'Coins',amount=n)
    O(objs,'Potion',65,33,1,1,'Potion'); O(objs,'Heart',42,25,1,1,'Heart'); O(objs,'Heart',26,30,1,1,'Heart')
    # things to hit
    for y in(28,29,30): O(it,'Breakable',61,y,name='Crate',kind='small_crate_dark')
    for x,y,k in((72,31,'small_crate_light'),(73,32,'small_crate_dark'),(64,27,'big_brown_vase'),(36,35,'small_crate_light'),(60,21,'small_crate_dark'),(26,12,'small_crate_light')): O(it,'Breakable',x,y,name='Crate',kind=k)
    for y in(14,15,16): O(it,'Breakable',28,y,name='Hard crate',kind='small_crate_light',needs='charge')
    for x in(54,55):
        for y in(34,35): O(it,'IT_InkWall',x,y,1,1,'Short cut',after='fight')
    for y in(28,29,30): O(it,'IT_InkWall',45,y,1,1,'Way out of the fight',after='fight')
    for x in(19,20):
        for y in(39,40): O(it,'IT_InkWall',x,y,1,1,'Portrait room',after='gallery')
    for x,n in zip(PX,(3,1,2)): O(it,'IT_Lever',x+.5,21.1,1,1,'Lever %d'%n,puzzle='gallery',order=n,freePlace=True)
    # ways in and out
    O(ev,'SpawnPoint',55,45,name='New game',id='start',newGame=True)
    O(ev,'SpawnPoint',38,19,name='Coming from Canvas',id='Coming_from_canvas',arrivalOnly=True)
    O(ev,'MemoryGate',35,16,7,.6,'The way out',requiredFragments=3,spawnId='awakening_cave',targetMap='canvas_village_rework',message='The canvas will not let you through.\nToo much of you is still missing. (3 memories)')
    # the fight, in waves
    Z=lambda n,after,raises,mon,mx,tot,iv,x,y,w,h,**p: O(ev,'SpawnZone',x,y,w,h,n,after=after,raises=raises,monster=mon,maxAmount=mx,totalLimit=tot,interval=iv,confined=True,ink=True,**p)
    Z('Wave 1','arena','wave1','inkblot',2,2,40,48,28,10,3)
    Z('Wave 2','wave1','wave2','inkblot',2,3,70,48,28,10,3)
    Z('Wave 3','wave2','wave3','inkblot',3,3,40,48,28,10,3)
    Z('The great one','wave3','fight','big_inkblot',1,1,90,49,28,8,2,lootItem='Key',lootFragment='frag_two_boys')
    Z('Mistakes','gallery_wrong','','inkblot',3,0,20,18,24,9,7)
    # marks, colour
    O(ev,'Mark',64,31,1,10,'Camp reached',mark='camp',retry=True); O(ev,'Mark',41,27,3,4,'Hall reached',mark='hall',retry=True); O(ev,'Mark',58,28,1,3,'Into the fight',mark='arena')
    O(ev,'GreyZone',43,36,21,14,'The shore is grey',until='camp'); O(ev,'GreyZone',45,26,15,8,'The fight room is grey',until='fight'); O(ev,'GreyZone',16,20,15,27,'The gallery is grey',until='gallery')
    # memories
    O(ev,'FragmentTrigger',59,28,1,3,'Memory: running (and the dash)',fragmentId='frag_cave',skill='WINDSTEP')
    O(ev,'FragmentTrigger',21,42,5,2,'Memory: the portrait',fragmentId='frag_portrait')
    # what one learns
    K=lambda a,t,x,y,**p: O(ev,'KeyHint',x,y,name='Hint: '+a,action=a,text=t,**p)
    K('move','Walk',55,44,over=True,range=6,until='camp');
    K('attack','Hit it',61.5,28,range=4,until='arena')
    K('dash','Dash through them',54,29,over=True,range=12,after='arena',until='wave2')
    K('charge','Hold, then let go',54,29,over=True,range=12,after='wave1',until='wave3')
    K('cut','Strike out of a dash',54,29,over=True,range=12,after='wave2',until='fight')
    K('lever','Pull',22.9,20.6,range=4,until='gallery'); K('charge','Too hard for a plain blow',28.5,14,range=4)
    K('journal','Look at your memories',39,28,over=True,range=7,after='fight')
    # voices and thoughts
    T=lambda m,x,y,w,h,**p: O(ev,'ThoughtTrigger',x,y,w,h,'Thought',message=m,**p)
    T('You were not supposed to be here.',58,37,2,13,voice=True,mark='voice1',linger=150)
    T('Who said that?',60,37,3,13,mark='who',after='voice1',delay=60)
    T('A fire. Somebody is still alive in here.',64,31,1,10,mark='t_camp')
    T('The face on it has been started again and again.',71,36,4,3,mark='t_easel')
    T('This place... it is drawn. The walls are paint.',40,27,4,5,mark='t_drawn')
    T('One day, painted three times: morning, noon and night.',17,21,11,3,mark='t_gallery',linger=170)
    T('The colours stop here. Nobody ever finished this place.',12,50,6,3,mark='t_edge1',linger=150)
    T('Only lines. What happens to somebody who walks on?',75,29,3,3,mark='t_edge2',linger=150)
    T('It sleeps. It looks as if it was painted with love.',19,12,7,5,mark='t_lizard',linger=150)
    T('Do not look for me. Please.',33,20,12,3,voice=True,after='fragments:3',mark='voice2',linger=170)
    # the lake (for the drops that fall on it)
    for a in row_rects(lambda x,y:water[y,x],lambda x,y:0,lambda x,y:32): O(ev,'WaterZone',a[0]/32,a[1]/32,a[2]/32,a[3]/32)
    # light
    BLUE,WARM_,GLOW,TEAL_='#6688FF','#ffb060','#ff8a50','#58e0d0'
    # just in front of the thing that shines: inside it, its foot would throw a shadow with a straight edge
    light(ev,69,34.2,5,'#ff9a40','Fire'); light(ev,68.5,30.2,3,WARM_,'House'); light(ev,73,31.2,3,WARM_)
    for x,y in((52,40.2),(52.5,47.9),(60,41),(60,48.2),(47.7,48),(61,37.2)): light(ev,x,y,3,GLOW,'Mushrooms',near=5)
    for x,y in((57.5,45.5),(60.5,42.5),(64.5,38.5)): light(ev,x,y,1,'#ffd070','Paint')
    light(ev,54,47,2,BLUE)
    for x,y in((49,27.7),(57,28.2)): light(ev,x,y,3,BLUE)
    light(ev,51,30,6,'#a8b0e8','The fight'); light(ev,56,30.5,5,'#a8b0e8','The fight')
    for x,y in((47.5,32),(53,29),(59,32)): light(ev,x,y,4,WARM_,'After the fight',after='fight')
    light(ev,48.5,22.9,3,'#ff7080','Crystals'); light(ev,54.5,22.2,3,'#ff7080','Crystals'); light(ev,58.5,21.6,2,WARM_)
    light(ev,38.5,18.5,7,'#ffffff','The way out'); light(ev,38.5,13,4,'#dfe6ff')
    for x,y,c in((36.5,28.2,TEAL_),(43,36.2,'#5090ff'),(41.5,25.2,'#5090ff'),(35.7,38.2,'#b080ff'),(33,30,BLUE),(38.5,43.2,'#c070e0')): light(ev,x,y,3,c,'Plants')
    for x in PX: light(ev,x+1,21.3,2,WARM_,'Painting')
    for x,y in((19.5,36.2),(27.5,29.2),(26.5,36.2)): light(ev,x,y,3,'#50a8ff','Plants')
    for x,y in((19,24),(25,26),(23,31)): light(ev,x,y,4,WARM_,'After the levers',after='gallery')
    light(ev,23.5,42.3,3,WARM_,'Portrait'); light(ev,24,45.9,3,'#b080ff')
    light(ev,22.5,16.2,3,'#58e0a0','Secret'); light(ev,26,13.2,2,WARM_)
    light(ev,30,15.5,2,BLUE); light(ev,22.5,53.1,3,'#a070ff'); light(ev,31.5,51.2,3,TEAL_); light(ev,15,51.5,4,'#c8d0f0','Unfinished'); light(ev,78,30.5,4,'#c8d0f0','Unfinished')
def prop(r,n,v,t=None):
    ps=r.find('properties')
    e=next((p for p in ps if p.get('name')==n),None)
    if e is None: e=E.SubElement(ps,'property',{'name':n})
    e.set('value',v)
    if t: e.set('type',t)
def addset(r,fg,name,png,cols,rows,before):
    t=E.Element('tileset',{'firstgid':str(fg),'name':name,'tilewidth':'32','tileheight':'32','tilecount':str(cols*rows),'columns':str(cols)})
    E.SubElement(t,'image',{'source':png,'width':str(cols*32),'height':str(rows*32)}); r.insert(before,t); return t
LID=[40]
def data(a): return '\n'+',\n'.join(','.join(str(v) for v in row) for row in a.a)+'\n'
def addlayer(r,name,a,render,after):
    l=E.Element('layer',{'id':str(LID[0]),'name':name,'width':str(W),'height':str(H)}); LID[0]+=1
    p=E.SubElement(l,'properties'); E.SubElement(p,'property',{'name':'render','value':render}); E.SubElement(l,'data',{'encoding':'csv'}).text=data(a)
    i=next(i for i,c in enumerate(list(r)) if c.tag=='layer' and c.get('name')==after); r.insert(i+1,l)
def build(abs_):
    nid[0]=200; LID[0]=40
    r=copy.deepcopy(src); r.set('width',str(W)); r.set('height',str(H)); r.set('nextlayerid','70'); r.set('nextobjectid','900')
    for l in r.iter('layer'): l.set('width',str(W)); l.set('height',str(H)); l.find('data').text=data(L[l.get('name')])
    last=max(i for i,c in enumerate(r) if c.tag=='tileset')
    addset(r,EDGE,'Canvas_edge','../tiles/AWAKENING CAVE/Canvas_edge.png',cols,rows,last+1)
    s=addset(r,STORY,'Story','../tiles/AWAKENING CAVE/Story.png',SC,12,last+2)
    fire={}
    for j in(4,5):
        for i in(0,1): fire[j*SC+i]=[j*SC+i+2*k for k in range(4)]
    for k in sorted(set(fire)|{g-STORY for g in offsets if g>=STORY}):
        t=E.SubElement(s,'tile',{'id':str(k)})
        if k+STORY in offsets: E.SubElement(E.SubElement(t,'properties'),'property',{'name':'sortYOffset','type':'int','value':str(offsets[k+STORY])})
        if k in fire:
            a=E.SubElement(t,'animation'); [E.SubElement(a,'frame',{'tileid':str(f),'duration':'110'}) for f in fire[k]]
    ot=next(t for t in r.iter('tileset') if t.get('name')=='Objects'); have={int(t.get('id')):t for t in ot.findall('tile')}
    for g,v in sorted(offsets.items()):
        if not OBJ<=g<OBJ+903: continue
        t=have.get(g-OBJ)
        if t is None: t=E.SubElement(ot,'tile',{'id':str(g-OBJ)})
        if any(p.get('name')=='sortYOffset' for p in t.iter('property')): continue
        ps=t.find('properties') 
        if ps is None: ps=E.Element('properties'); t.insert(0,ps)
        E.SubElement(ps,'property',{'name':'sortYOffset','type':'int','value':str(v)})
    addlayer(r,'Story_ground',under,'background','Spawn'); addlayer(r,'New_objects',deco,'depth','Objects'); addlayer(r,'New_objects_2',deco2,'depth','New_objects')
    addlayer(r,'Unfinished_floor',edgeL.map(lambda x,y,v:v+EDGE-1 if v and floor[y,x] else 0),'background','Entrance_Canvas')
    addlayer(r,'Unfinished',edgeL.map(lambda x,y,v:v+EDGE-1 if v and not floor[y,x] else 0),'foreground','Effects')
    fill(r); prop(r,'ambientLight','0.58'); prop(r,'mapName','Awakening Cave'); prop(r,'drips','true','bool')
    if abs_:
        for t in r.iter('tileset'):
            im=t.find('image'); n=im.get('source').split('tiles/')[1]; im.set('source',OUTDIR+n.split('/')[-1] if os.path.exists(OUTDIR+n.split('/')[-1]) else ROOT+'tiles/'+n)
    E.indent(r,' '); 
    for l in r.iter('layer'): pass
    return r
def save(r,p): open(p,'w',encoding='utf-8',newline='\n').write('<?xml version="1.0" encoding="UTF-8"?>\n'+E.tostring(r,encoding='unicode')+'\n')
save(build(True),OUTDIR+'t.tmx')
if 'install' in sys.argv:
    save(build(False),REPO+'docs/maps_old/Awakening_Cave_big.tmx')
    for n in('Canvas_edge','Story'):
        if os.path.exists(OUTDIR+n+'.png'): shutil.copy(OUTDIR+n+'.png',ROOT+'tiles/AWAKENING CAVE/'+n+'.png') # Story only after story.py
# ---- can everything be reached? (a step at a time, with the ink gone and the crates broken)
def open_at(px,py): return 0<=px<W*32 and 0<=py<H*32 and not any(a<px+13 and px-13<a+w and b<py+8 and py-8<b+h for a,b,w,h in solidr)
solidr=[tuple(a) for a in walls+bank]+list(blocks)
seen={(55*32+16,45*32+16)}; todo=list(seen)
while todo:
    x,y=todo.pop()
    for a,b in((16,0),(-16,0),(0,16),(0,-16)):
        q=(x+a,y+b)
        if q not in seen and open_at(*q): seen.add(q); todo.append(q)
cells_seen={(x//32,y//32) for x,y in seen}
print('floor not reached',[c for c in floor.cells() if c not in cells_seen and not any(a<=c[0]*32+16<=a+w and b-16<=c[1]*32+16<=b+h for a,b,w,h in solidr)][:40]); print('outside',[c for c in cells_seen if not floor[c[1],c[0]] and not near(*c)][:10])
for n,x,y in(('soldier',69,31),('chest1',58,21),('chest2',22,16),('exit',38,16),('portrait',23,43),('edge1',14,51),('edge2',78,30),('lever',21,22),('alcove',50,21)): print(n,(x,y) in cells_seen,end='; ')
