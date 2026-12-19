"""Create the dimensioned Daylight plan from the same cell addresses as the ship."""
from pathlib import Path

root = Path(__file__).resolve().parents[1]
source = root / 'core/src/main/resources/dev/starship/core/design/daylight.properties'
dims = dict(line.split('=', 1) for line in source.read_text('ascii').splitlines()
            if line and not line.startswith('#'))
width = int(dims['cabin.width'])
aft, fore = int(dims['cabin.aft']), int(dims['cabin.fore'])
start, end = int(dims['build.aft']), int(dims['build.fore'])
windows = list(map(int, dims['window.rows'].split(',')))
tables = list(map(int, dims['table.rows'].split(',')))
hatch_aft, hatch_fore = int(dims['hatch.aft']), int(dims['hatch.fore'])
unit, left, top = 44, 112, 208
right, bottom = left + (fore-aft)*unit, top + width*unit
mid = (bottom+top)/2

def edge(z):
    return left + (fore-z)*unit

svg = ['''<svg xmlns="http://www.w3.org/2000/svg" width="1280" height="736" viewBox="0 0 1280 736">
<title>白昼号主舱整格布置图</title>
<desc>舰首在左，艉门在右下。每一格为一个方块，驾驶舱和发动机未画出。</desc>
<style>
text{font-family:'Microsoft YaHei','Noto Sans CJK SC',sans-serif;fill:#152d40}
.note{font-size:17px;fill:#516b7e}
.number{font-family:Consolas,monospace;font-size:16px;fill:#506a7a}
</style>
<rect width="1280" height="736" fill="#f6f9fb"/>
<text x="68" y="66" font-size="35" font-weight="bold">白昼号　主舱布置</text>
<text x="70" y="101" class="note">一格 = 一个方块　 /　主舱净高 3 格　 /　窗台高 1 格　 /　窗高 2 格</text>
<text x="1210" y="65" text-anchor="end" font-size="24" font-weight="bold">24 × 7</text>
<text x="1210" y="99" class="note" text-anchor="end">DAYLIGHT　 /　01</text>
<path d="M68 125H1212" stroke="#c8d6de"/>''']

def rect(x, y, w, h, color, radius=0):
    svg.append(f'<rect x="{x}" y="{y}" width="{w}" height="{h}" rx="{radius}" fill="{color}"/>')

def label(x, y, text, kind='note'):
    svg.append(f'<text x="{x}" y="{y}" text-anchor="middle" class="{kind}">{text}</text>')

rect(left, top, right-left, bottom-top, '#e3eaf0')
rect(edge(end), top, (end-start)*unit, bottom-top, '#ffffff')
rect(left, mid-unit/2, right-left, unit, '#c5f1e8')
for z in range(aft, fore):
    x = edge(z+1)
    label(x+unit/2, bottom+36, z, 'number')
    rect(x, top, 1, bottom-top, '#bdced8')
for i in range(width):
    y = top + unit*i
    rect(left, y, right-left, 1, '#bdced8')
    label(left-24, y+unit/2+6, i-width//2, 'number')
for table in tables:
    for y in (top, bottom-unit):
        for d in (-1, 0, 1):
            x = edge(table+d+1)
            if d:
                rect(x+5, y+5, unit-10, unit-10, '#30495e', 6)
                rect(x+(9 if d<0 else 15), y+9, 20, unit-18, '#adc5d3', 3)
            else:
                rect(x+5, y+5, unit-10, unit-10, '#e8a952', 4)
rect(left-4, top-5, right-left+8, 5, '#20394c')
rect(left-4, bottom, right-left+8, 5, '#20394c')
rect(left-4, top, 4, bottom-top, '#20394c')
rect(right, top, 4, bottom-top, '#20394c')
for z0,z1 in zip(windows[::2], windows[1::2]):
    x, w = edge(z1), (z1-z0)*unit
    for y in (top-8,bottom-1):
        rect(x,y,w,9,'#36a5da',2)
    label(x+w/2,top-22,f'{z1-z0} × 2')
rect(edge(hatch_fore),bottom-1,(hatch_fore-hatch_aft)*unit,9,'#138873',2)
label((edge(hatch_aft)+edge(hatch_fore))/2,bottom+68,'↑ 舱门 2 × 3')
label(left+89,mid+6,'← 通往驾驶舱')
label((left+right)/2,mid+6,'中央通道 · 1 格')
label(right-76,mid+6,'登舰区')
label(left-24,top-22,'X','number')
label(left-24,bottom+36,'Z','number')
svg.append('<path d="M68 617H1212" stroke="#c8d6de"/>')
for i,(name,color) in enumerate([('可装修地面','#fff'),('通行区','#c5f1e8'),('预留区','#e3eaf0'),
                                ('座椅','#30495e'),('桌面','#e8a952'),('舷窗','#36a5da')]):
    x=88+i*190
    rect(x,651,26,26,'#bdced8',4)
    rect(x+1,652,24,24,color,3)
    svg.append(f'<text class="note" x="{x+39}" y="670">{name}</text>')
svg.append('</svg>')
(root/'docs/daylight-grid.svg').write_text(chr(10).join(svg)+chr(10), encoding='utf-8')
