"""Deterministic pixel face materials for hull paint, deck signs and flight displays.

The solid-colour texel and every display share a 1024 square atlas. Only the
glass needs a separate transparent pass. No fonts, files or online assets.
"""
from math import cos,sin,pi
from pathlib import Path
import struct
import zlib
import numpy as np

BLACK='061220'
DARK='0c1c2c'
INK='1c3448'
STEEL='37576d'
GRAY='7191a4'
BLUE='4586af'
TEAL='3fbed1'
CYAN='75ecfb'
ICE='c5f6ff'
WHITE='f4f7f9'
WARM='ffc885'
SAND='dda259'
EMERALD='70debe'

# Each row is a five-bit value. A small, squared instrument lettering set.
FONT = {
'A':(14,17,17,31,17,17,17),'B':(30,17,17,30,17,17,30),'C':(15,16,16,16,16,16,15),
'D':(30,17,17,17,17,17,30),'E':(31,16,16,30,16,16,31),'F':(31,16,16,30,16,16,16),
'G':(15,16,16,23,17,17,15),'H':(17,17,17,31,17,17,17),'I':(31,4,4,4,4,4,31),
'J':(7,2,2,2,2,18,12),'K':(17,18,20,24,20,18,17),'L':(16,16,16,16,16,16,31),
'M':(17,27,21,21,17,17,17),'N':(17,25,25,21,19,19,17),'O':(14,17,17,17,17,17,14),
'P':(30,17,17,30,16,16,16),'Q':(14,17,17,17,21,18,13),'R':(30,17,17,30,20,18,17),
'S':(15,16,16,14,1,1,30),'T':(31,4,4,4,4,4,4),'U':(17,17,17,17,17,17,14),
'V':(17,17,17,17,17,10,4),'W':(17,17,17,21,21,21,10),'X':(17,17,10,4,10,17,17),
'Y':(17,17,10,4,4,4,4),'Z':(31,1,2,4,8,16,31),
'0':(14,17,19,21,25,17,14),'1':(4,12,4,4,4,4,14),'2':(30,1,1,14,16,16,31),
'3':(30,1,1,14,1,1,30),'4':(2,6,10,18,31,2,2),'5':(31,16,16,30,1,1,30),
'6':(14,16,16,30,17,17,14),'7':(31,1,2,4,8,8,8),'8':(14,17,17,14,17,17,14),
'9':(14,17,17,15,1,1,14),' ':(),'-':(0,0,0,31,0,0,0),'.':(0,0,0,0,0,6,6),
':':(0,6,6,0,6,6,0),'/':(1,1,2,4,8,16,16),'+':(0,4,4,31,4,4,0),
'>':(16,8,4,2,4,8,16),'%':(25,25,2,4,8,19,19),'#':(10,10,31,10,31,10,10),
}
SIZE=1024
tiles={}
atlas=np.zeros((SIZE,SIZE,4),np.uint8)
atlas[:8,:8,:]=255


def rgba(c):
    return (*bytes.fromhex(c),255) if c else (0,0,0,0)


class Canvas:
    def __init__(self,name,w=124,h=60,color=DARK):
        index=len(tiles)+1
        assert name not in tiles and index<128 and w<=124 and h<=60
        self.x=(index%8)*128+2
        self.y=(index//8)*64+2
        self.w,self.h=w,h
        tiles[name]=(self.x,self.y,w,h)
        self.a=atlas[self.y:self.y+h,self.x:self.x+w]
        self.a[:]=rgba(color)

    def fill(self,x,y,w,h,c):
        self.a[max(y,0):max(y+h,0),max(x,0):max(x+w,0)]=rgba(c)

    def line(self,x,y,x2,y2,c):
        n=max(abs(x-x2),abs(y-y2),1)
        for i in range(n+1):
            self.fill(round(x+(x2-x)*i/n),round(y+(y2-y)*i/n),1,1,c)

    def arc(self,x,y,r,c,start=0,end=360,sy=1):
        steps=max(1,round(abs(end-start)*r/36))
        for i in range(steps+1):
            a=(start+(end-start)*i/steps)*pi/180
            self.fill(round(x+r*cos(a)),round(y+r*sy*sin(a)),1,1,c)

    def text(self,x,y,s,c=WHITE,size=1):
        assert x+(len(s)*6-1)*size<=self.w and y+7*size<=self.h,(s,self.w,self.h)
        for char in s:
            for j,row in enumerate(FONT[char]):
                for k in range(5):
                    if row&(16>>k):
                        self.fill(x+k*size,y+j*size,size,size,c)
            x+=6*size

    def frame(self,x,y,w,h,c):
        self.fill(x,y,w,1,c)
        self.fill(x,y+h-1,w,1,c)
        self.fill(x,y,1,h,c)
        self.fill(x+w-1,y,1,h,c)

    def stripe(self,x,y,n,color):
        for i in range(n):
            for j in range(5):
                self.fill(x+i*8+4-j,y+j,4,1,color)

    def logo(self,x,y,size,c):
        # Three detached ascending chevrons form the ship's spear insignia.
        for i in range(3):
            for j in range(4):
                self.fill(x+(4*i+3-j)*size,y+j*size,2*size,size,c)


def screen(name,title,accent=CYAN):
    p=Canvas(name)
    p.fill(0,0,124,12,INK)
    p.text(4,3,title,accent)
    for i in range(3):
        p.fill(110+4*i,7-i*2,2,i*2+2,accent)
    return p


def chart():
    p=screen('plot','ORBIT  /  07')
    for j in range(15,59,6):
        for k in range(4,79,6):
            p.fill(k,j,1,1,STEEL)
    for i,r in enumerate((9,15,22,31,37)):
        p.arc(40,36,r,STEEL if i!=2 else TEAL,sy=.54)
    p.arc(40,36,5,WARM)
    p.arc(40,36,3,SAND)
    for x,y in ((53,32),(60,41),(24,23),(43,16),(17,50)):
        p.fill(x-1,y-1,3,3,ICE)
    p.line(60,41,74,25,WHITE)
    p.line(74,25,81,25,WHITE)
    p.text(85,17,'P-07',WHITE)
    p.text(85,30,'14.2',CYAN)
    p.text(85,44,'LOCK',EMERALD)
    p.fill(82,15,1,39,BLUE)
    p.fill(85,54,23,1,TEAL)


def flight():
    p=screen('flight','NAV  /  01')
    p.fill(28,15,68,18,'194b6d')
    p.fill(28,33,68,22,'182e42')
    p.fill(27,32,70,1,ICE)
    for y in (18,23,28,38,43,48):
        w=8 if y in (23,43) else 4
        p.fill(62-w,y,w*2,1,GRAY)
    p.line(45,32,54,32,WARM)
    p.line(54,32,58,36,WARM)
    p.line(58,36,62,32,WARM)
    p.line(62,32,66,36,WARM)
    p.line(66,36,70,32,WARM)
    p.line(70,32,79,32,WARM)
    for i in range(11):
        k=6 if i%5==0 else 3
        p.fill(26-k,15+i*4,k,1,TEAL)
        p.fill(98,15+i*4,k,1,TEAL)
    p.fill(1,29,23,9,BLACK)
    p.fill(100,29,23,9,BLACK)
    p.text(3,30,'014',ICE)
    p.text(103,30,'080',ICE)
    p.text(46,46,'HOLD',CYAN)


def gauges():
    for j,(sprite,title) in enumerate((('power','DRIVE  /  A-B'),('life','AIR  /  02'),('fusion','CORE  /  03'))):
        p=screen(sprite,title)
        x,y=25,36
        for r,c,t in ((19,STEEL,400),(17,TEAL,318),(16,CYAN,318),(12,INK,400)):
            p.arc(x,y,r,c,140,t)
        p.text(17,33,('98%','21%','96%')[j],ICE)
        p.fill(52,17,1,37,STEEL)
        for i in range(6):
            p.fill(59,17+i*6,59,3,INK)
            p.fill(59,17+i*6,(48,51,44,46,38,54)[(i+j)%6],3,(TEAL,EMERALD,WARM)[i%3])
            p.fill(117,17+i*6,1,3,GRAY)
    p=screen('sonar','SCAN  /  04')
    for i in (7,13,20):
        p.arc(62,36,i,BLUE)
    p.arc(62,36,17,CYAN,200,320)
    p.line(62,36,46,23,CYAN)
    for x,y in ((72,36),(51,27),(60,41),(69,45),(74,25)):
        p.fill(x-1,y-1,3,3,WARM)
    p.text(5,21,'OBS',ICE)
    p.text(5,34,'04',CYAN)
    for i in range(18):
        k=round(3+abs(sin(i*.43))*14)
        p.fill(86+i*2,41-k,1,k,TEAL)
    p.text(86,45,'ONLINE',EMERALD)


def wayfinding():
    areas={'chart':'CHART','lounge':'LOUNGE','crew':'QUARTERS','studio':'STUDIO','lift':'LIFT',
           'hangar':'HANGAR','freight':'FREIGHT','engineering':'SYSTEMS','reactor':'REACTOR'}
    for i,(name,title) in enumerate(areas.items()):
        p=Canvas(name,h=20)
        p.fill(0,0,3,20,WARM if i>=5 else CYAN)
        p.text((124-len(title)*12)//2,3,title,WHITE,2)
    for n,name in enumerate(('BRIDGE','HABITAT','ENGINE','LOOKOUT'),1):
        p=Canvas('level'+str(n))
        accent=WARM if n==3 else CYAN
        p.fill(0,0,3,60,accent)
        p.text(10,5,'DECK',GRAY)
        p.text(10,17,'0'+str(n),accent,3)
        p.text(54,18,name,WHITE,1)
        p.fill(53,32,60,1,STEEL)
        p.text(54,39,'LIFT',accent)
        for j in range(4):
            p.fill(10+j*27,53,24,3,accent if n==j+1 else STEEL)
        p=Canvas('lift'+str(n),60,60)
        p.text(19,23,'0'+str(n),ICE,2)
        for sign in (-1,1):
            if (sign<0 and n==1) or (sign>0 and n==4):
                continue
            for i in range(3):
                p.line(17,30+sign*(15+i),30,30+sign*(22+i),CYAN)
                p.line(43,30+sign*(15+i),30,30+sign*(22+i),CYAN)


def markings():
    p=Canvas('designation',124,30,None)
    p.logo(1,4,2,STEEL)
    p.text(37,2,'GUNGNIR',INK,2)
    p.fill(1,18,120,1,STEEL)
    p.text(37,22,'GN 01',STEEL)
    p.stripe(0,22,3,STEEL)
    p=Canvas('number',56,32,None)
    p.text(5,2,'01',WHITE,4)
    p=Canvas('insignia',51,20,None)
    p.logo(0,2,4,WHITE)
    p=Canvas('caution',120,7,INK)
    p.stripe(0,1,15,SAND)
    p=Canvas('lock',62,30)
    p.text(4,4,'AIRLOCK',WHITE)
    p.fill(4,15,31,2,CYAN)
    p.text(4,20,'SEALED',GRAY)
    p.text(44,12,'1',WHITE,2)
    p=Canvas('serial',93,19,None)
    p.text(1,2,'GN-01 / 120',STEEL)
    for i in range(25):
        p.fill(1+3*i,12,(i%4)//2+1,6,STEEL)
    p=Canvas('cargo',60,32)
    p.text(4,4,'CARGO',WHITE)
    p.stripe(4,20,6,SAND)
    p=Canvas('landing',61,60,None)
    p.arc(30,30,29,WHITE)
    p.text(21,20,'H',WHITE,3)
    p=Canvas('line',124,14,None)
    for i in range(4):
        p.line(0,6+i,120,6+i,WHITE)
        p.line(120,6+i,111,i,WHITE)
        p.line(120,6+i,111,10+i,WHITE)
    for i in range(1,9):
        p=Canvas('bunk'+str(i),48,24)
        p.text(4,5,'0'+str(i),ICE,2)
        p.fill(35,6,6,11,TEAL)
    for name in ('PORT','STBD','BAY A','BAY B','CORE','GN 01','04','06','09','12','MED','GALLEY','LAB','H2O','O2'):
        p=Canvas('label '+name,104,22,None)
        p.text((104-len(name)*12)//2,4,name,WHITE,2)


def rect(name,flip=False):
    if name is None:
        return (4/SIZE,4/SIZE)*2
    x,y,w,h=tiles[name]
    u0,v0,u1,v1=(x+.25)/SIZE,(y+.25)/SIZE,(x+w-.25)/SIZE,(y+h-.25)/SIZE
    return (u0,1-v1,u1,1-v0) if flip else (u0,v1,u1,v0)


def write(path):
    def chunk(code,data):
        return struct.pack('>I',len(data))+code+data+struct.pack('>I',zlib.crc32(code+data))
    data=b''.join(b'\0'+row.tobytes() for row in atlas)
    header=struct.pack('>IIBBBBB',SIZE,SIZE,8,6,0,0,0)
    Path(path).write_bytes(b'\x89PNG\r\n\x1a\n'+chunk(b'IHDR',header)+chunk(b'IDAT',zlib.compress(data,9))+chunk(b'IEND',b''))


def dial():
    # Ten 5 x 7 glyphs and the overflow chevron, spaced exactly eight pixels
    # apart. The client scrolls U inside this row without generating text meshes.
    sheet=Canvas('digits',93,9,None)
    for i,ch in enumerate('0123456789>'):
        sheet.text(i*8,1,ch,ICE)
    for n in ('heading','speed'):
        for j in range(3):
            tiles[n+str(j)]=(sheet.x,sheet.y+1,5,7)


def cockpit():
    flight()
    p=Canvas('pilot')
    x,y,w,h=tiles['flight']
    p.a[:]=atlas[y:y+h,x:x+w]
    for x in (1,100):
        p.fill(x,26,23,15,BLACK)
    p.text(3,17,'HDG',CYAN)
    p.text(103,17,'M/S',CYAN)
    p.fill(44,44,34,10,'182e42')
    p.text(46,46,'GYRO',CYAN)


chart()
cockpit()
gauges()
wayfinding()
markings()
dial()


def arrange(decals):
    """Pack used sprites together above the baked lighting. Leave 4,4 white."""
    source=atlas.copy()
    atlas.fill(0)
    atlas[:8,:8]=255
    glyphs={stem+str(i) for stem in ('heading','speed') for i in range(3)}
    names=({name for _,name,_,_ in decals}-glyphs)|{'digits'}
    table={name:tiles[name] for name in names}
    tiles.clear()
    x,y,row=9,0,0
    for name in sorted(names,key=lambda n:(-table[n][3],-table[n][2],n)):
        u,v,w,h=table[name]
        if x+w+2>SIZE:
            x,y,row=0,y+row,0
        row=max(row,h+2)
        atlas[y+1:y+h+1,x+1:x+w+1]=source[v:v+h,u:u+w]
        tiles[name]=(x+1,y+1,w,h)
        x+=w+2
    x,y,_,_=tiles['digits']
    for name in glyphs:
        tiles[name]=(x,y+1,5,7)
