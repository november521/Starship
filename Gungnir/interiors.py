"""Habitable decks and bridge. Add the matching blocker beside each fixture."""
from math import sin, cos, pi
from forms import (PROJECTION,BRIDGE,HABITAT,OBSERVATORY,sides,box,span,loft,plate,drum,strut,
                   ring,panel,group,sign_x,sign_y,sign_z,decal,solid)
from layout import LEVELS


def display_x(tile,x,y,z,w,n=1):
    """x is the face of the monitor."""
    box('B',x-n*.069,y,z,.132,w+.139,w*.5+.141,.06)
    box('K',x-n*.018,y,z,.061,w+.069,w*.5+.06,.024)
    sign_x(tile,x+n*.017,y,z,w,w*.49,n)
    if tile=='pilot':
        for name,start in (('heading',4),('speed',103)):
            for j in range(3):
                yt = y+n*w*((start+6*j+2.5)/124-.5)
                sign_x(name+str(j),x+n*.021,yt,z-w*.49*(3.5/60),w*5/124,w*.49*7/60,n)


def display_y(tile,x,y,z,w,n=-1):
    box('B',x,y-n*.063,z,w+.12,.123,w*.5+.145,.047)
    box('K',x,y-n*.015,z,w+.056,.064,w*.5+.066,.021)
    sign_y(tile,x,y+n*.021,z,w,w*.49,n)


def keyboard(x,y,z,w,axis=1):
    plate('K',x,y,z,.282,w,.049,.049)
    for i in range(2):
        for j in range(5):
            box(('S','F','L','F','T')[j],x+axis*(i-.5)*.097,y+(j-2)*w*.171,z+.031,
                .067,w*.142,.021)


def command():
    d=LEVELS[BRIDGE]
    group('D1   /   Flight controls',BRIDGE)
    # Instrument bays have their own dark anti-slip plates. Keep the clear
    # centre line and mark both rear cargo grids on whole block boundaries.
    for s in sides:
        for i in range(3):
            box('F',70.5+i,s*2.279,8.506,.978,2.323,.012)
        for j in range(2):
            for i in range(3):
                box('F',73.076+i,s*(1.472+j),8.518,.099,.027,.018)
                box('F',73.041+i,s*(1.444+j),8.52,.027,.073,.018)
        for x in (71.187,73.916):
            span('I',x-1.182,x+1.157,s*3.474,8.882,.093,.521,.039)
            span('B',x-1.178,x+1.147,s*3.413,9.14,.113,.1,.037)
        for y in (1.48,3.428):
            box('S',70.038,s*y,10.225,.1,.112,2.077)
            box('C',70.102,s*y,10.757,.045,.052,.493)
        box('I',69.982,s*2.568,9.171,.176,2.102,.153,.047)
        box('B',73.658,s*3.391,11.249,6.392,.163,.266,.039)
        for x in (72.331,75.493):
            box('S',x,s*3.458,10.215,.188,.164,2.183,.046)
            box('C',x,s*3.359,10.883,.063,.051,.352)
    box('D',70.058,0,11.241,.341,3.129,.181,.063)
    box('S',70.264,0,11.239,.151,2.811,.129,.042)
    for n in range(7):
        box('C' if n==3 else 'B',70.346,(n-3)*.328,11.232,.044,.214,.049)
    # Three-axis pilot station. The notch in the middle leaves the bow visible.
    for s in sides:
        y=s*.781
        plate('D',70.325,y,8.58,.648,1.136,.18,.113)
        box('B',70.26,y,8.851,.46,.81,.528,.13)
        box('S',70.46,y,8.87,.123,.651,.367,.048)
        box('K',70.53,y,8.839,.042,.43,.116)
        plate('W',70.432,y,9.058,.75,1.257,.159,.135)
        plate('D',70.453,y,9.144,.697,1.195,.036,.096)
        display_x('pilot' if s<0 else 'plot',70.371,y,9.482,1.065)
        keyboard(70.574,y,9.19,.68)
        # Inboard power lever and wooden palm rest
        for j in range(3):
            box('L' if j==0 else 'B',70.435+.092*j,s*1.224,9.184,.059,.124,.058)
        box('S',70.737,y,9.204,.084,.729,.084,.03)
        panel('B',(70.53,s*.291,9.128),(70.69,s*.291,9.329),.06,.076)
        box('M',70.702,s*.291,9.326,.122,.178,.083,.034)
    d.reserve(70,70.827,-1.38,1.38,1.39)
    group('D1   /   Watch stations',BRIDGE)
    for s in sides:
        y=s*2.43
        box('D',70.379,y,8.882,.697,1.887,.78,.098)
        box('W',70.658,y,8.93,.291,1.782,.711,.129)
        box('B',70.804,y,8.939,.052,1.528,.29,.057)
        for i in range(5):
            box('K',70.829,y+s*(.3+i*.148),8.94,.081,.072,.18)
        plate('W',70.62,y,9.272,.98,1.911,.153,.13)
        plate('B',70.65,y,9.353,.878,1.742,.049,.152)
        box('D',70.479,y,9.39,.154,.731,.104,.024)
        display_x('power' if s<0 else 'life',70.553,y,9.807,1.413)
        keyboard(70.848,y,9.39,.938)
        for j in range(3):
            box('C' if j!=1 else 'A',70.66+.116*j,y+s*.65,9.398,.081,.203,.056)
        # Pivot, cushion, shell, shoulder pads, armrests and head restraint.
        drum('D',71.68,y,8.588,.437,.205)
        drum('S',71.68,y,8.782,.224,.303)
        plate('W',71.69,y,8.95,.858,1.14,.175,.159)
        plate('M',71.631,y,9.078,.758,1.032,.171,.123)
        panel('W',(72.003,y,8.956),(72.193,y,9.974),1.03,.155)
        panel('M',(71.878,y,9.109),(72.032,y,9.916),.845,.15)
        panel('B',(72.129,y,9.177),(72.271,y,9.929),.785,.085)
        box('T',72.076,y,10.018,.306,.697,.286,.092)
        box('D',72.275,y,9.965,.116,.594,.204,.059)
        box('C',72.339,y,9.975,.023,.36,.044)
        for n in sides:
            box('B',71.81,y+n*.534,9.222,.193,.115,.398)
            box('W',71.677,y+n*.534,9.399,.585,.156,.109,.037)
            box('M',71.684,y+n*.534,9.461,.526,.141,.044)
            panel('T',(71.809,y+n*.414,9.096),(71.981,y+n*.414,9.812),.158,.214)
        # Glare hood above the windows, and a small bank of status lights.
        box('D',70.373,y,11.345,.75,1.893,.306,.059)
        box('B',70.731,y,11.303,.149,1.797,.237,.055)
        for i in range(6):
            box('L' if i!=4 else 'C',70.812,y+(i-2.5)*.236,11.289,.036,.159,.039)
        box('B',76.925,s*2.317,9.917,.165,1.999,2.579,.113)
        box('S',76.831,s*2.32,9.982,.056,1.86,1.052,.035)
        box('K',76.785,s*2.32,10.02,.056,1.761,.893,.036)
        box('B',76.783,s*.487,9.829,.089,.056,2.096)
        box('C',76.814,s*.277,10.561,.077,.299,.052)
    box('B',76.792,0,10.938,.135,1.721,.304,.075)
    sign_x('label GN 01',76.716,0,10.941,1.233,.243,-1)


def planter(x,y,h,scale=1):
    plate('D',x,y,h+.046,.601*scale,.61*scale,.102,.09)
    plate('I',x,y,h+.273,.657*scale,.648*scale,.427,.105)
    plate('U',x,y,h+.471,.678*scale,.669*scale,.071,.072)
    plate('K',x,y,h+.494,.59*scale,.59*scale,.055,.086)
    for i in range(7):
        a=i*2.3999
        r=.22*scale if i else .054
        u,v=x+cos(a)*r,y+sin(a)*r
        z=h+.579+((i*5+3)%7)*.121*scale
        strut('V',(x,y,h+.49),(u,v,z),.063)
        box('N' if i%3==0 else 'V',u,v,z+.046,.192*scale,.252*scale,.177*scale)
        box('V' if i%3==0 else 'N',u+(u-x)*.42,v+(v-y)*.42,z+.132,.16*scale,.20*scale,.124*scale)


def astrometry():
    d=LEVELS[HABITAT]
    group('D2   /   Orrery',HABITAT)
    x=51.83
    h=d.floor
    # Recessed projector. Gold markers indicate the reference plane.
    for k,r,top,depth in (('B',1.342,.126,.149),('S',1.23,.186,.063),('D',.847,.624,.476),
                          ('W',1.144,.716,.241),('C',1.228,.761,.047),('B',1.371,.883,.124),
                          ('D',1.353,.925,.054),('K',.987,.949,.031)):
        drum(k,x,0,h+top-depth/2,r,depth,16)
    for i in range(8):
        a=i*pi/4
        strut('S',(x+.897*cos(a),.897*sin(a),h+.158),
              (x+1.089*cos(a),1.089*sin(a),h+.681),.153)
    for i in range(16):
        a=i*pi/8
        r=1.175
        # Each touch panel faces its local observer around the ring.
        decal(('power','plot','flight','life')[i%4],(x+r*cos(a),r*sin(a),h+.935),
              (-.38*sin(a),.38*cos(a),0),(-.195*cos(a),-.195*sin(a),0),glow=True)
    for r in (.976,.816,.461):
        ring('C',x,0,h+.958,r,r-.018,.014,n=24)
    drum('E',x,0,h+.985,.382,.076,16)
    for i in range(5):
        drum('E',x,0,h+1.055+i*.068,.173+.045*i,.026)
    # A suspended banded globe with angled orbital planes and three satellites.
    group(PROJECTION,HABITAT)
    c=h+1.909
    for i in range(-5,6):
        radius=(.54**2-(i*.096)**2)**.5
        drum('E' if i not in (-3,2) else 'C',x,0,c+i*.096,radius,.083,16)
    ring('C',x,0,c,.56,.545,.019,n=24,axis=0)
    for i,(r,tilt,azimuth) in enumerate(((.871,.411,0),(1.207,-.45,.548),(.676,1.31,1.052))):
        def satellite(a):
            p,q,t=r*cos(a),r*sin(a)*cos(tilt),r*sin(a)*sin(tilt)
            return x+p*cos(azimuth)-q*sin(azimuth),p*sin(azimuth)+q*cos(azimuth),c+t
        for j in range(32):
            strut('C' if i<2 else 'E',satellite(j*pi/16),satellite((j+1)*pi/16),.014)
        p,q,t=satellite((.812,2.28,4.73)[i])
        drum('A' if i==0 else 'L',p,q,t,.079,.108,8)
    group('D2   /   Orrery',HABITAT)
    ring('S',x,0,d.ceiling-.202,1.345,1.142,.115,24)
    ring('L',x,0,d.ceiling-.271,1.258,1.223,.026,24)
    drum('B',x,0,d.ceiling-.178,.684,.139,16)
    drum('C',x,0,d.ceiling-.258,.269,.034)
    d.reserve(50.5,53.17,-1.35,1.35,2.73)
    # Wall-size ephemeris and angled survey stations in the window recesses.
    group('D2   /   Navigation lab',HABITAT)
    box('B',48.143,0,h+1.519,.347,8.157,2.927,.226)
    for y,tile,w in ((0,'plot',3.056),(-2.681,'sonar',1.696),(2.681,'flight',1.696)):
        display_x(tile,48.409,y,h+1.76,w)
        box('C',48.359,y,h+.538,.104,w*.74,.063)
        for s in sides:
            box('S',48.377,y+s*(w/2+.126),h+1.517,.161,.064,2.557)
    d.reserve(48,48.519,-4.2,4.2,3)
    for s in sides:
        y=s*3.858
        box('I',51.94,y,h+.486,3.519,.742,.943,.083)
        box('D',51.94,y-s*.37,h+.451,3.21,.118,.561,.055)
        plate('W',51.94,y,h+.959,3.788,.992,.118,.139)
        for a,tile in ((51.05,'power'),(52.87,'plot')):
            display_y(tile,a,y,h+1.291,.971,-s)
            plate('B',a,y-s*.299,h+1.032,1.127,.297,.067,.074)
            for j in range(5):
                box('S' if j!=1 else 'C',a+(j-2)*.171,y-s*.293,h+1.068,.116,.136,.036)
        planter(54.609,s*3.473,h,.936)
    d.sides(50,53.89,3.33,1.65)
    d.sides(54.18,55.037,3.045,1.49)


def mug(x,y,z,k):
    drum(k,x,y,z+.076,.079,.162,8)
    drum('D',x,y,z+.159,.063,.008,8)
    box(k,x+.079,y,z+.083,.077,.042,.073)


def booth(x,s,h,mirror):
    y=s*3.132
    table=x
    for n in sides:
        a=x+n*.945
        plate('D',a,y,h+.199,.892,2.08,.42,.152)
        plate('I',a,y,h+.415,1.058,2.193,.187,.136)
        for j in sides:
            t=y+j*.489
            plate('T',a-n*.1,t,h+.543,.863,.952,.186,.108)
            panel('M',(a+n*.27,t,h+.519),(a+n*.441,t,h+1.235),.953,.226)
            panel('T',(a+n*.184,t,h+.685),(a+n*.292,t,h+1.149),.902,.138)
            box('U',a+n*.418,t,h+1.194,.067,.855,.041)
        panel('I',(a+n*.409,y,h+.319),(a+n*.559,y,h+1.251),2.114,.127)
        box('I',a-n*.012,y-s*1.011,h+.566,.961,.166,.412,.08)
        box('M',a-n*.013,y-s*1.017,h+.775,.936,.157,.062,.028)
        box('B',a+n*.034,y-s*1.098,h+.488,.61,.054,.114)
        box('J',a+n*.034,y-s*1.129,h+.488,.434,.026,.035)
    plate('D',table,y,h+.056,.615,1.146,.118,.194)
    box('B',table,y,h+.514,.291,.51,.866,.072)
    plate('U',table,y,h+.894,.848,1.83,.06,.114)
    plate('P',table,y,h+.96,.916,1.917,.099,.13)
    mug(table-.142,y-s*.547,h+1.009,'W')
    if mirror:
        plate('D',table,y+s*.276,h+1.029,.491,.638,.042,.053)
        sign_z('plot',table,y+s*.276,h+1.054,.557,.273,-1,True)
    else:
        drum('I',table+.08,y+s*.46,h+1.033,.198,.047,12)
        mug(table+.08,y+s*.46,h+1.053,'T')


def galley():
    d=LEVELS[HABITAT]
    h=d.floor
    group('D2   /   Panoramic mess',HABITAT)
    # Two pairs of inward-facing banquettes. A wider aisle runs between the booths.
    for s in sides:
        for x in (58.152,61.843):
            booth(x,s,h,(x<60)==(s>0))
            plate('I',x,s*3.011,d.ceiling-.237,1.57,1.244,.135,.171)
            plate('U',x,s*3.011,d.ceiling-.304,1.413,1.084,.055,.193)
            plate('J',x,s*3.011,d.ceiling-.341,1.232,.837,.029,.161)
        for x in (56.443,63.601):
            planter(x,s*2.482,h,.877)
        planter(60,s*3.521,h,.958)
        box('U',60,s*4.216,h+1.927,.086,.22,2.015)
    d.sides(56,64.157,1.947,1.522)


def bunks():
    d=LEVELS[HABITAT]
    h=d.floor
    group('D2   /   Sleeper cabins',HABITAT)
    count=0
    for s in sides:
        y=3.44*s
        for x in (67.396,71.663):
            # Eight sleeping berths, each with pillow, reading light and pulls.
            box('D',x,s*4.094,h+1.549,2.934,.735,3.022,.17)
            for i in (0,1):
                count+=1
                a=h+i*1.337+.152
                box('B',x,s*3.741,a+.684,2.74,.243,1.247,.076)
                box('I',x,s*3.584,a+.586,2.649,.161,1.083)
                box('T',x,s*3.48,a+.715,2.497,.058,.618)
                # Recess into the depth of the shell, keeping the open side free.
                # The face of the cushion sits at y=2.28.
                plate('I',x,y-s*.476,a+.084,2.679,1.623,.154,.104)
                plate('P',x,y-s*.422,a+.218,2.491,1.389,.142,.116)
                plate('M',x+.332,y-s*.461,a+.318,1.656,1.342,.114,.105)
                plate('T',x-.486,y-s*.465,a+.365,.212,1.348,.112,.06)
                plate('W',x-.872,y-s*.481,a+.368,.536,1.089,.213,.139)
                box('D',x-.775,s*2.618,a+1.099,.952,.426,.095)
                box('J',x-.803,s*2.513,a+1.032,.747,.205,.043)
                box('I',x,s*2.369,a+1.232,2.711,.251,.177,.052)
                box('I',x+1.231,s*2.329,a+.689,.25,.32,1.259,.072)
                box('B',x+.866,s*2.264,a+.812,.532,.162,.363,.048)
                sign_y('bunk'+str(count),x+.866,s*2.173,a+.812,.439,.217,-s)
                box('S',x+.661,s*2.203,a+.466,.968,.108,.123,.038)
                box('C',x-.813,s*2.144,a+.124,.697,.049,.044)
                for j in range(3):
                    box('B',x-.328+j*.146,s*2.135,a+.097,.085,.072,.052)
            for n in sides:
                box('I',x+n*1.397,y-s*.385,h+1.447,.183,1.835,2.929,.105)
        # Personal storage plus a ladder between each stack.
        for i in range(2):
            x=69.246+.575*i
            box('S',x,s*3.333,h+1.482,.578,2.024,2.918,.146)
            for j in (0,1):
                box('I',x,s*2.296,h+.791+1.33*j,.532,.248,1.266,.047)
                box('B',x,s*2.159,h+.775+1.33*j,.061,.045,.314)
                for k in (0,1,2):
                    box('B',x,s*2.163,h+1.118+j*1.33+.064*k,.317,.036,.034)
        for x in (68.819,70.225):
            for n in sides:
                box('S',x+n*.258,s*1.918,h+1.131,.057,.092,2.118,.02)
                strut('B',(x+n*.258,s*1.93,h+2.17),(x+n*.258,s*2.413,h+2.443),.058)
            for i in range(5):
                box('F',x,s*1.934,h+.29+i*.334,.51,.143,.054)
    d.sides(65.847,73.126,1.808,3.061)


def studio():
    d=LEVELS[HABITAT]
    h=d.floor
    group('D2   /   Workshop',HABITAT)
    for s in sides:
        for i in range(5):
            x=81.508+2*i
            box('B',x,s*4.288,h+1.756,1.91,.221,2.061,.104)
            box('S',x,s*4.171,h+1.75,1.747,.086,1.904)
            for j in range(3):
                box('I',x,s*4.086,h+1.195+j*.584,1.642,.137,.539,.064)
            box('D',x,s*4.033,h+1.794,.428,.064,.096)
            box('C',x,s*3.992,h+1.794,.184,.037,.041)
        # Rear fabrication counter and tool bank, beyond the editable floor grid.
        y=s*2.144
        box('D',93.376,y,h+.521,1.212,3.7,1.029,.074)
        plate('I',93.398,y,h+1.033,1.34,3.798,.126,.104)
        box('B',93.918,y,h+1.986,.27,3.515,1.84,.077)
        box('D',93.747,y-s*.611,h+1.974,.207,.632,.446,.078)
        display_x('life' if s==1 else 'power',93.571,y-s*.611,h+1.974,1.466,-1)
        box('S',93.744,y+s*.975,h+1.974,.18,1.241,1.291)
        for i in range(4):
            t=y+s*(.581+.249*i)
            box('S',92.739,t-s*.963,h+.43,.083,.163,.671)
            box('D',93.601,t,h+1.853,.121,.079,.573+i*.093)
            box('M',93.532,t,h+1.733,.059,.123,.415)
            box('U',93.499,t,h+1.929,.072,.128,.053)
        for j in range(3):
            box('I',92.743,y-s*1.034,h+.251+.272*j,.159,1.371,.242,.047)
            box('B',92.644,y-s*1.034,h+.298+.272*j,.057,.481,.067)
        keyboard(93.045,y-s*.667,h+1.117,1.088,-1)
        box('I',93.474,y,h+2.747,.794,3.492,.343,.106)
        box('J',93.313,y,h+2.559,.328,3.178,.043)
        planter(91.822,s*3.443,h)
    d.sides(80.4,90.65,3.953,2.906)
    d.sides(91.374,92.389,2.913,1.6)
    d.reserve(92.583,94,-4.1,4.1,2.923)


def lookout():
    d=LEVELS[OBSERVATORY]
    h=d.floor
    group('D4   /   Observation well',OBSERVATORY)
    x=82
    # A flush force-bearing glass deck. Four square-to-round transition plates
    # meet the octagonal pressure flange without blocking the centre.
    box('Z',x,0,h-.074,4.853,4.853,.134)
    for s in sides:
        box('B',x+2.701*s,0,h-.131,.701,5.216,.252)
        box('I',x+2.723*s,0,h-.043,.523,4.93,.094)
        box('B',x,2.486*s,h-.166,5.144,.221,.292)
        for n in sides:
            shape=[(x+s*a,n*b) for a,b in ((.61,2.509),(2.489,.603),(2.489,2.509))]
            if s*n<0:
                shape.reverse()
            solid('S',[[(a,b,h+z) for a,b in shape] for z in (-.207,-.009)])
    for k,outer,inner,z,depth in (
        ('D',2.57,2.235,-.118,.247), ('S',2.544,2.406,.004,.034),
        ('C',2.364,2.332,.012,.021), ('B',2.37,2.22,-.563,.845),
        ('K',2.366,2.29,-1.262,.733), ('C',2.31,2.272,-1.059,.065),
        ('S',2.689,2.141,-1.576,.251), ('B',2.513,2.416,-1.714,.147),
        ('L',2.306,2.205,-1.71,.058)):
        ring(k,x,0,h+z,outer,inner,depth,16)
    for i in range(8):
        a=i*pi/4
        p,q=2.183*cos(a),2.183*sin(a)
        strut('S',(x+p,q,h-.151),(x+p,q,h-1.498),.118)
        strut('B',(x+p,q,h-1.64),(x+1.117*p,q*1.117,h-2.097),.133)
        strut('B',(x+p,q,h-.122),(x+p*.203,q*.203,h-.17),.052)
    ring('D',x,0,h-.16,.518,.427,.102,n=16)
    ring('C',x,0,h-.105,.475,.454,.015,n=16)
    ring('B',x,0,h-2.085,2.593,2.434,.138,n=16)
    for n in sides:
        # Glazing rails and handholds.
        y=n*2.707
        box('D',x,y,h+1.003,5.407,.134,.096,.028)
        box('L',x,y-n*.049,h+.968,5.291,.089,.038)
        for s in sides:
            box('B',x+s*2.637,y,h+.514,.098,.122,1.064)
        # Paired stools overlook the vertical viewport.
        a=78.433
        b=n*1.991
        plate('D',a,b,h+.168,.767,1.556,.338,.133)
        plate('I',a,b,h+.413,.941,1.626,.147,.119)
        plate('T',a+.056,b,h+.533,.831,1.491,.167,.09)
        panel('I',(a-.336,b,h+.31),(a-.453,b,h+1.276),1.561,.112)
        panel('M',(a-.246,b,h+.611),(a-.347,b,h+1.217),1.411,.115)
        display_x('plot' if n<0 else 'sonar',86.797,n*1.739,h+1.519,1.596,-1)
        box('S',86.959,n*1.739,h+1.466,.174,2.117,2.64,.126)
    d.sides(77.898,78.962,1.146,1.304)
    d.sides(79.181,84.813,2.596,1.068)
    box('D',86.893,0,h+1.448,.241,1.224,2.777,.101)
    sign_x('insignia',86.758,0,h+1.679,.965,.378,-1)
    box('C',86.758,0,h+1.35,.05,.611,.043)
    # A dark inset with a near-range scan at the forward end.
    box('B',75.091,0,h+1.49,.211,4.185,2.693,.194)
    display_x('sonar',75.22,0,h+1.643,2.365)
    for s in sides:
        box('L',75.184,s*1.783,h+1.51,.072,.053,1.948)
    ring('B',x,0,d.ceiling-.224,1.795,1.439,.174,24)
    ring('C',x,0,d.ceiling-.315,1.709,1.654,.021,24)
    ring('S',x,0,d.ceiling-.226,1.34,.953,.133,24)
    drum('D',x,0,d.ceiling-.188,.998,.113,24)
    ring('L',x,0,d.ceiling-.249,.869,.794,.022,24)


def install():
    command()
    astrometry()
    galley()
    bunks()
    studio()
    lookout()
