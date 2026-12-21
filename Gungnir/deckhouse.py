"""Inner pressure hull, windows, floors and common hardware."""
from forms import (BRIDGE,HABITAT,ENGINEERING,OBSERVATORY,sides,
                   box,span,loft,plate,drum,strut,ring,group,sign_x,sign_y,sign_z)
from layout import LEVELS,LIFT
from sections import PROMENADES


def floor_patch(a,b,lo,hi,z,material):
    if b-a > .03 and hi-lo > .03:
        box(material,(a+b)/2,(lo+hi)/2,z-.035,b-a-.019,hi-lo-.018,.07)


def floor(d,zone):
    base = d.floor
    half = d.half
    a,b,wide,_ = d.build
    tile = 'I' if zone!=ENGINEERING else 'F'
    for s in range(d.front,d.back):
        # The observation well has its own load-bearing transparent deck.
        well = zone==OBSERVATORY and 79<=s<85
        opening=2.5 if well else 0
        if not well:
            box('D',s+.5,0,base-.142,1,2*half+.21,.165)
            if s not in (75,76):
                floor_patch(s,s+1,-.5,.5,base,'S' if zone!=ENGINEERING else 'B')
        for sign in sides:
            if well:
                box('D',s+.5,sign*(half+opening)*.5,base-.142,1,half-opening+.21,.165)
                floor_patch(s,s+1,sign*(half+opening)*.5-(half-opening)*.5,
                            sign*(half+opening)*.5+(half-opening)*.5,base,tile)
            else:
                if a<=s<b:
                    for j in range(1,int(wide+.5)):
                        floor_patch(s,s+1,sign*j-.5,sign*j+.5,base,tile)
                    rim=wide
                else:
                    rim = min(half-.3,2.5)
                    floor_patch(s,s+1,*sorted((sign*.5,sign*rim)),base,tile)
                floor_patch(s,s+1,*sorted((sign*rim,sign*half)),base,'S' if zone!=ENGINEERING else 'B')
                if s not in (75,76):
                    box('D',s+.5,sign*.51,base-.011,.985,.094,.035)
                    if s%3!=1:
                        box('J' if zone==HABITAT else 'C',s+.5,sign*.51,base+.008,.8,.035,.014)
                if a<=s<b:
                    for m in (0,1):
                        box('B',s+.124,sign*(wide-.064),base+.006,.183 if m else .032,
                            .031 if m else .158,.012)


def wall(d,zone,side):
    x=(d.front+d.back)/2
    length=d.back-d.front
    h=d.floor
    t=d.ceiling
    w=d.half
    light=zone==HABITAT
    # Segmented side skin: insert an opening before adding trim. No faces behind the glass.
    ranges=[]
    start=d.front
    for a,b in PROMENADES if light else ():
        ranges.append((start,a))
        start=b
        for lo,hi in ((h,2.33),(4.4,t)):
            span('I',a,b,side*(w+.09),(lo+hi)/2,.18,hi-lo)
    ranges.append((start,d.back))
    for a,b in ranges:
        span('D' if zone==ENGINEERING else 'W',a,b,side*(w+.093),(h+t)/2,.186,t-h)
        span('B',a,b,side*(w-.04),h+.92,.1,.22)
        span('S',a,b,side*(w-.08),t-.37,.18,.44,.053)
        for i in range(int(a)+1,int(b),3):
            box('S' if light else 'B',i,side*(w-.041),(h+t)/2,.083,.119,t-h-.16)
            box('L',i,side*(w-.112),t-.42,.077,.061,.42)
    span('D',d.front,d.back,side*(w-.06),h+.165,.17,.33)
    span('S',d.front,d.back,side*(w-.135),h+.34,.14,.098,.033)
    if zone!=ENGINEERING:
        span('C',d.front+.1,d.back-.1,side*(w-.16),h+.232,.036,.035)
    if light:
        for a,b in PROMENADES:
            # Deep splayed recess above the side galleries. A visible line runs to the exterior.
            for z in (2.317,4.409):
                span('B',a-.03,b+.03,side*6.29,z,3.63,.195)
                span('W',a+.017,b-.017,side*6.17,z+(.098 if z<3 else -.098),3.41,.092)
            for end in (a,b):
                box('S',end,side*6.22,3.36,.199,3.72,2.09)
                box('W',end,side*4.54,3.36,.32,.53,2.28,.119)
                box('B',end,side*7.81,3.36,.49,.79,2.34,.18)
            for z in (2.51,4.23):
                span('D',a-.24,b+.24,side*7.84,z,.53,.25,.077)
                span('P',a-.24,b+.24,side*8.08,z,.16,.17,.045)
                span('L',a+.09,b-.09,side*7.59,z,.068,.06)
            for z in (2.42,4.33):
                span('I',a-.01,b+.01,side*4.45,z,.48,.254,.09)
            span('G',a+.08,b-.08,side*7.724,3.36,.044,1.94)
            n=2 if b-a<6 else 3
            for i in range(1,n):
                p=a+(b-a)*i/n
                box('D',p,side*7.783,3.36,.146,.41,1.93,.041)
                box('S',p,side*7.999,3.36,.098,.21,1.89,.039)
                for z in (2.66,4.02):
                    box('W',p,side*8.08,z,.191,.23,.23)
            span('S',a+.1,b-.1,side*5.86,2.466,.21,.029)
            span('B',a+.1,b-.1,side*6.93,2.49,.085,.11)
            for j in range(int(b-a)):
                box('S',a+j+.45,side*6.32,2.454,.036,2.96,.057)
            d.reserve(a,b,*sorted((side*4.16,side*4.5)),2.9)


def ceiling(d,zone):
    end,start=d.back,d.front
    w,t=d.half,d.ceiling
    box('D',(start+end)/2,0,t+.095,end-start+.12,2*w+.23,.21)
    for a in range(start,end,2):
        l=min(end-a,2)
        x=a+l/2
        box('W' if zone!=ENGINEERING else 'B',x,0,t-.032,l-.071,2*w-.12,.104)
        box('S' if zone!=ENGINEERING else 'D',x,0,t-.108,l-.12,1.76,.075)
        for s in sides:
            box('D',x,s*1.16,t-.112,l,.58,.137)
            box('J' if zone==HABITAT else 'L',x,s*1.16,t-.188,l-.243,.22,.036)
            box('S' if zone!=ENGINEERING else 'D',x,s*(w-.59),t-.12,l-.14,.61,.148)
        if not (a//2)%3:
            box('D',x,0,t-.154,.86,.87,.074)
            for i in range(5):
                box('B',x+(i-2)*.15,0,t-.197,.081,.77,.046)
    for s in sides:
        span('B',start,end,s*1.62,t-.096,.095,.162)


def bulkhead(zone,x,fore,aft):
    d=LEVELS[zone]
    w,h,t=d.half,d.floor,d.ceiling
    mat='W' if zone!=ENGINEERING else 'S'
    y=1.34
    for s in sides:
        box('D',x,s*(w+y)/2,(h+t)/2,.46,w-y,t-h)
        box('B',x,s*y,h+1.325,.63,.31,2.65,.099)
        box('S',x,s*(y-.124),h+.29,.72,.26,.56,.088)
        box('L',x,s*(y-.169),h+1.42,.32,.06,1.37)
        box('B',x,s*(y-.103),h+2.41,.59,.48,.49,.19)
        for n in sides:
            box(mat,x+n*.243,s*((w+y)/2+.08),h+1.44,.15,w-y-.35,2.51,.15)
            box('B',x+n*.33,s*(w-.69),h+1.59,.063,.56,1.56)
            for j in range(4):
                box('D',x+n*.37,s*(w-.69),h+1.26+j*.22,.064,.396,.084)
            box('B',x+n*.31,s*(y+.36),h+1.47,.17,.38,2.25)
            box('C',x+n*.402,s*(y+.36),h+1.64,.044,.086,1.16)
    box('D',x,0,(h+2.56+t)/2,.53,2*y+.016,t-h-2.56)
    box('S',x,0,h+2.56,.73,2.33,.17,.06)
    box('L',x,0,h+2.463,.36,1.68,.043)
    for s,label in ((1,fore),(-1,aft)):
        box('D',x+s*.338,0,h+2.854,.161,2.37,.421)
        sign_x(label,x+s*.426,0,h+2.854,2.25,.373,s)
    d.sides(x-.412,x+.412,.986,3.12)
    # The lintel also participates in overhead and ray collision.
    d.reserve(x-.366,x+.366,-1.02,1.02,3.14,2.426)


def lift(zone):
    d=LEVELS[zone]
    x,y=LIFT
    z=d.floor
    if zone==BRIDGE:
        x=76.03
        plate('D',x,0,z+.027,1.71,1.77,.036,.19)
    else:
        box('S',76,0,z-.039,1.99,1.01,.072)
        plate('D',x,0,z+.024,1.89,1.86,.055,.25)
    plate('B',x,0,z+.057,1.49,1.49,.038,.265)
    ring('C',x,0,z+.085,.734,.687,.021,n=12)
    sign_z('lift'+str(zone),x,0,z+.097,.91,.91,glow=True)
    t=d.ceiling
    plate('D',x,0,t-.177,1.78,1.78,.106,.26)
    ring('C',x,0,t-.24,.66,.57,.046,n=12)
    drum('B',x,0,t-.223,.446,.052)
    for s in sides:
        if zone==BRIDGE:
            sign_x('level1',76.745,s*2.32,10.02,1.62,.808,-1)
            continue
        w=d.half
        box('D',x,s*(w-.283),z+1.47,3.21,.624,2.93,.236)
        box('B',x,s*(w-.612),z+1.52,2.53,.179,2.68,.061)
        box('K',x,s*(w-.72),z+1.66,2.28,.16,1.24,.051)
        sign_y('level'+str(zone),x,s*(w-.813),z+1.66,2.19,1.09,-s)
        for n in sides:
            box('S',x+n*1.398,s*(w-.588),z+1.49,.319,.409,2.85,.142)
            box('L',x+n*1.398,s*(w-.803),z+1.54,.079,.074,2.24)
        box('C',x,s*(w-.73),z+.59,1.13,.082,.058)
        d.reserve(max(d.front,x-1.64),x+1.64,*sorted((s*(w-.866),s*w)),3)


def install():
    for zone,d in LEVELS.items():
        group('D'+str(zone)+'   /   Pressure hull',zone)
        if zone!=BRIDGE:
            floor(d,zone)
            ceiling(d,zone)
            # Service gap above the engineering ceiling, bridged at four ribs.
            if zone==ENGINEERING:
                for end in (48.1,61.37,79.17,94.78):
                    box('D',end,0,d.ceiling+.238,.411,9.66,.237,.066)
            for s in sides:
                wall(d,zone,s)
            for a,sign in ((d.front,1),(d.back,-1)):
                box('W' if zone!=ENGINEERING else 'B',a-sign*.099,0,(d.ceiling+d.floor)/2,
                    .198,d.half*2+.12,d.ceiling-d.floor+.06)
        lift(zone)
    group('D2   /   Frames',HABITAT)
    for x,front,back in ((55.56,'chart','lounge'),(65,'lounge','crew'),
                         (73.56,'crew','lift'),(79.36,'lift','studio')):
        bulkhead(HABITAT,x,front,back)
    group('D3   /   Frames',ENGINEERING)
    for x,front,back in ((61.37,'hangar','freight'),(73.1,'freight','lift'),
                        (79.17,'lift','engineering'),(83.68,'engineering','reactor')):
        bulkhead(ENGINEERING,x,front,back)
