"""Build a portable, network-free inspection tool for the exact NeoForge mesh."""
from base64 import b64encode
from pathlib import Path
from struct import unpack_from
import gzip
import json
import re
import sys

OUT=Path(__file__).resolve().parent
SOURCE=OUT/'viewer'
ASSETS=OUT.parent/'src/main/resources/assets/starship'


def deck_data():
    plan=OUT.parent/'core/src/main/resources/dev/starship/core/design/gungnir.properties'
    props=dict(line.split('=',1) for line in plan.read_text().splitlines() if line and line[0]!='#')
    def numbers(value):
        return [float(v) for v in value.split(',')]
    result=[None]
    for level in range(1,5):
        name='deck.'+str(level)+'.'
        result.append({k:numbers(props[name+k]) for k in ('bounds','build','walk')} |
                      {'fixtures':[numbers(t) for t in props[name+'fixtures'].split('|')]})
    return result


def geometry():
    mesh=gzip.decompress((ASSETS/'models/gungnir.bin.gz').read_bytes())
    magic,count=unpack_from('>4sH',mesh)
    if magic not in (b'GNR2',b'GNR3'):
        raise ValueError('Unexpected hull format')
    p,faces,extra=6,0,0
    for _ in range(count):
        flags,n=unpack_from('>BH',mesh,p)
        p+=3
        if magic==b'GNR3' and flags&7!=3 and (flags<128 or flags&7==0):
            extra+=48*n
        faces+=n
        for _ in range(n):
            p+=49 if mesh[p]&2 else 41
    if p+extra!=len(mesh):
        raise ValueError('Mesh payload length mismatch')
    # The WebGL viewer can inspect cutaways and never needs exterior occlusion.
    return faces,b64encode(b'GNR2'+mesh[4:p]).decode('ascii')


def main():
    html=(SOURCE/'tour.html.in').read_text(encoding='utf8')
    faces,mesh=geometry()
    texture=b64encode((ASSETS/'textures/entity/gungnir.png').read_bytes()).decode('ascii')
    values={'MESH':mesh,'ATLAS':texture,'QUADS':str(faces),
            'DECKS':json.dumps(deck_data(),separators=(',',':')),
            'STYLE':(SOURCE/'tour.css').read_text(encoding='utf8'),
            'SCRIPT':(SOURCE/'tour.js').read_text(encoding='utf8')}
    html=re.sub(r'@@([A-Z]+)@@',lambda m:values[m.group(1)],html)
    assert '@@' not in html and 'src="http' not in html
    proof='--check' in sys.argv
    hook=(SOURCE/'check.js').read_text(encoding='utf8') if proof else ''
    html=html.replace('// REVIEW_HOOK',hook)
    output=OUT.parent/'build/tour-check.html' if proof else OUT/'Gungnir.html'
    output.parent.mkdir(exist_ok=True)
    output.write_text(html,encoding='utf8',newline='\n')
    print(output.name,faces,'quads',output.stat().st_size,'bytes')


if __name__=='__main__':
    main()
