'use strict';
(() => {
const $ = id => document.getElementById(id);
const canvas = $('screen'), stage = $('scene'), stars = $('stars');
const gl = canvas.getContext('webgl2', {alpha:true, premultipliedAlpha:false, antialias:true, powerPreference:'low-power'});
const pi = Math.PI;
const clamp = (x,a,b) => Math.min(b,Math.max(a,x));
const sub = (a,b) => a.map((e,i) => e-b[i]);
const move = (a,b,k=1) => a.map((e,i) => e+b[i]*k);
const dot = (a,b) => a[0]*b[0] + a[1]*b[1] + a[2]*b[2];
const cross = (a,b) => [a[1]*b[2]-a[2]*b[1], a[2]*b[0]-a[0]*b[2], a[0]*b[1]-a[1]*b[0]];
const unit = v => {const n=Math.hypot(...v);return v.map(e => e/n)};
const drawing = MODEL.decks;
const destinations = [
  ['整舰', 'EX', '120 m　 /　 04 层', [
    ['全舰', '上下错位的舰艏与贯穿式导轨', [-1.47,-1,.52], 141],
    ['侧影', '从装甲分缝看侧舷舱口', [0,-1,.025], 285],
    ['舰艉', '双推进舱 · 四个深腔喷口', [1.615,-1,.611], 136],
    ['舰腹', '下置观景舱与传感器阵列', [-.816,-1,-.72], 158],
    ['舰艏', '聚焦环与下层导向翼', [-9,-13,4.46], [6.81,0,1.276], 47],
    ['侧舷', '泊位、密封门与舷窗', [51,-25,3.81], [73,-10,.16], 53],
    ['推进器', '冷却夹套与束流整流片', [139,-10,5.67], [117,0,.18], 47]
  ]],
  ['舰桥','D1','24 格　 /　 2 层',[
    ['指挥台','双侧值班席与中央驾驶位',[76.26,0,10.12],[70,0,9.636],67],
    ['驾驶位','航向与速度在模组内实时更新',[71.5,0,10.12],[64,.017,8.921],74],
    ['升降台','甲板切换位置与后部装修区',[72.95,.46,10.12],[76.7,0,9.311],76]
  ]],
  ['生活','D2','198 格　 /　 3 层',[
    ['星图室','旋转的轨道投影与测绘台',[54.936,-.614,3.12],[51.42,.125,3.012],65],
    ['餐厅','长窗、卡座与暖色阅读灯',[64.18,-1.289,3.12],[59.61,2.08,2.702],63],
    ['休息区','八个独立编号的铺位',[65.76,1.11,3.12],[71.072,-1.47,2.676],65],
    ['升降台','从这里前往舰桥和工程甲板',[74.379,1.22,3.12],[76.68,-2.291,2.554],69],
    ['工坊','两侧各可装修 3 × 11 格，最高三层',[80.037,-.179,3.12],[88.75,.26,2.48],65]
  ]],
  ['工程','D3','180 格　 /　 3 层',[
    ['机库','穿梭艇、起落架与停机标线',[47.31,-2.39,-1.88],[53.61,.12,-2.034],71],
    ['艇尾','双发推进舱与后舱门',[60.416,-1.621,-1.88],[55.47,.039,-1.924],69],
    ['货舱','中间留出一格宽的贯通走道',[72.34,.452,-1.88],[65,-.637,-2.253],65],
    ['诊断站','沿侧壁布置的动力监视台',[80.408,-1.84,-1.88],[81.55,3.46,-1.677],67],
    ['反应堆','旋转束流与外围冷却歧管',[84.473,-.75,-1.88],[89.683,.52,-1.698],70]
  ]],
  ['观景','D4','8 格　 /　 2 层',[
    ['观景舱','下置舷窗与一对观景座椅',[76.6,.009,-8.88],[82,.04,-10.493],65],
    ['玻璃井','站在透明甲板上俯瞰舰底',[81.43,-.217,-8.88],[82.013,.091,-12.63],73],
    ['向前看','观景区、升降台与入口端墙',[86.16,.102,-8.88],[76.8,-.073,-9.834],69]
  ]]
];

const VERTEX = `#version 300 es
precision highp float;
layout(location=0) in vec3 p;
layout(location=1) in vec3 n;
layout(location=2) in vec2 uv;
layout(location=3) in vec4 col;
layout(location=4) in vec4 tags;
uniform vec3 eye,dir,side,up;
uniform vec4 optics;
uniform vec2 shift;
uniform float phase;
uniform bool plan;
out vec2 st;
out vec4 tint;
out vec3 normal;
out vec3 pos;
flat out vec2 part;
void main() {
  pos=p;
  normal=n;
  if (tags.z>0.) {
    float pivot=tags.y==2.?-8.17:29.259;
    float angle=tags.y==2.?phase:-4.*phase;
    mat2 turn=mat2(cos(angle),sin(angle),-sin(angle),cos(angle));
    pos.xy=turn*(p.xy-vec2(pivot,0.))+vec2(pivot,0.);
    normal.xy=turn*n.xy;
  }
  vec3 v=pos-eye;
  float z=dot(v,dir), h=plan?1.:z;
  float d=plan?((2.*z-optics.w-optics.z)/(optics.w-optics.z)):
    ((optics.z+optics.w)*z-2.*optics.w*optics.z)/(optics.w-optics.z);
  gl_Position=vec4(vec2(dot(v,side),dot(v,up))*optics.xy+shift*h,d,h);
  st=uv;
  if (tags.w==1.) st.x+=16./1024.;
  if (tags.w==2.) st.x+=56./1024.;
  tint=col;
  part=tags.xy;
}`;
const FRAGMENT = `#version 300 es
precision highp float;
in vec2 st;
in vec4 tint;
in vec3 normal;
in vec3 pos;
flat in vec2 part;
out vec4 fragColor;
uniform sampler2D atlas;
uniform vec3 eye;
uniform vec4 area;
uniform float floorY, clipLevel, pad;
uniform bool plan, grid;
void main(){
  if (plan && pos.z>clipLevel) discard;
  vec4 tex=texture(atlas,st);
  if(tex.a<.49) discard;
  vec3 N=normalize(normal);
  vec3 V=normalize(eye-pos);
  vec3 L=normalize(vec3(-.62,-.56,1.2));
  vec3 base=tint.rgb*tex.rgb;
  float h=max(0.,dot(N,L));
  float slope=clamp(N.z*.5+.5,0.,1.);
  vec3 c;
  if(part.x>0.) c=base*1.14+base*base*.046;
  else if(part.y>0.) c=base*(.80+.18*slope+.085*h)*vec3(.985,1.,1.025);
  else{
    float spec=pow(max(0.,dot(N,normalize(V+L))),19.);
    float edge=pow(1.-clamp(dot(N,V),0.,1.),4.);
    c=base*(vec3(.36,.46,.557)+slope*vec3(.20,.193,.215)+h*vec3(.452,.368,.286));
    c+=vec3(.115,.123,.153)*spec + vec3(.053,.094,.144)*edge;
  }
  float s=pos.x+60.;
  if(grid && part.y>0. && N.z>.91 && abs(pos.z-floorY)<.123){
    if(s>=area.x && s<=area.y && abs(pos.y)>.5 && abs(pos.y)<area.z){
      vec2 f=abs(fract(vec2(s,pos.y+.5))-.5);
      float line=smoothstep(.449,.489,max(f.x,f.y));
      c=mix(c,mix(vec3(.017,.414,.566),vec3(.39,.958,1.),line),.65);
    }
    float r=length(vec2(s-pad,pos.y));
    if(r<.849)c=mix(c,vec3(1.,.65,.138),r<.69?.28:.93);
  }
  fragColor=vec4(c,tint.a);
}`;

function compile(type,source){
  const shader=gl.createShader(type);
  gl.shaderSource(shader,source);
  gl.compileShader(shader);
  if (!gl.getShaderParameter(shader,gl.COMPILE_STATUS)) throw Error(gl.getShaderInfoLog(shader));
  return shader;
}

let program, groups, uniforms={}, bounds;
function installGraphics(image) {
  program=gl.createProgram();
  gl.attachShader(program,compile(gl.VERTEX_SHADER,VERTEX));
  gl.attachShader(program,compile(gl.FRAGMENT_SHADER,FRAGMENT));
  gl.linkProgram(program);
  if (!gl.getProgramParameter(program,gl.LINK_STATUS)) throw Error(gl.getProgramInfoLog(program));
  gl.useProgram(program);
  for (const name of ['eye','dir','side','up','optics','shift','phase','area','pad','floorY','clipLevel','grid','plan','atlas']){
    uniforms[name]=gl.getUniformLocation(program,name);
  }
  gl.enable(gl.DEPTH_TEST);
  gl.enable(gl.CULL_FACE);
  gl.depthFunc(gl.LEQUAL);
  gl.blendFuncSeparate(gl.SRC_ALPHA,gl.ONE_MINUS_SRC_ALPHA,gl.ONE,gl.ONE_MINUS_SRC_ALPHA);
  gl.activeTexture(gl.TEXTURE0);
  gl.bindTexture(gl.TEXTURE_2D,gl.createTexture());
  gl.pixelStorei(gl.UNPACK_COLORSPACE_CONVERSION_WEBGL,gl.NONE);
  gl.texImage2D(gl.TEXTURE_2D,0,gl.RGBA,gl.RGBA,gl.UNSIGNED_BYTE,image);
  gl.texParameteri(gl.TEXTURE_2D,gl.TEXTURE_MAG_FILTER,gl.NEAREST);
  gl.texParameteri(gl.TEXTURE_2D,gl.TEXTURE_MIN_FILTER,gl.NEAREST);
  gl.texParameteri(gl.TEXTURE_2D,gl.TEXTURE_WRAP_S,gl.CLAMP_TO_EDGE);
  gl.texParameteri(gl.TEXTURE_2D,gl.TEXTURE_WRAP_T,gl.CLAMP_TO_EDGE);
  gl.uniform1i(uniforms.atlas,0);

  // Decode the mod's big-endian geometry once. Positions use Blender axes here.
  const raw=atob(MODEL.mesh);
  const bytes=new Uint8Array(raw.length);
  for(let i=0;i<bytes.length;i++) bytes[i]=raw.charCodeAt(i);
  const src=new DataView(bytes.buffer);
  let cursor=0;
  const byte=()=>src.getUint8(cursor++);
  const u16=()=>{cursor+=2;return src.getUint16(cursor-2)};
  const coord=()=>{cursor+=2;return src.getInt16(cursor-2)/512};
  if(src.getUint32(0)!==0x474e5232)throw Error('模型版本不匹配');
  cursor=4;
  const batches=u16();
  const data=new ArrayBuffer(MODEL.quads*128);
  const values=new Float32Array(data), colors=new Uint8Array(data), normals=new Int8Array(data);
  const indices=new Uint32Array(MODEL.quads*6);
  const slices=Array.from({length:30},()=>[1e6,1e6,1e6,-1e6,-1e6,-1e6]);
  groups=[];
  let q=0;
  for(let b=0;b<batches;b++){
    const group=byte(),count=u16(),deck=group&7,glass=!!(group&32);
    const spin=(group>>6)===2 && deck>0;
    let prior=groups[groups.length-1];
    if (prior && prior.deck===deck && prior.glass===glass) prior.count+=count*6;
    else groups.push({deck,glass,offset:q*24,count:count*6});
    for(let face=0;face<count;face++,q++){
      const flags=byte();
      let u=4/1024, v=u, r=v, t=v;
      if(flags&2) {u=u16()/4096;v=u16()/4096;r=u16()/4096;t=u16()/4096}
      const start=q*4;
      for(let corner=0;corner<4;corner++){
        const a=-coord(),z=coord(),x=-coord(),o=(start+corner)*8, k=o*4;
        values[o]=x; values[o+1]=a; values[o+2]=z;
        values[o+4]=(corner===1||corner===2)?r:u;
        values[o+5]=corner<2?v:t;
        for(let i=0;i<4;i++) colors[k+24+i]=byte();
        colors[k+28]=flags&1;colors[k+29]=deck;colors[k+30]=+spin;colors[k+31]=flags>>2;
        const edge=slices[clamp(Math.floor((x+60)/4),0,29)];
        for(let i=0;i<3;i++){
          edge[i]=Math.min(edge[i],values[o+i]); edge[i+3]=Math.max(edge[i+3],values[o+i]);
        }
      }
      const i=start*8;
      const ab=[values[i+8]-values[i],values[i+9]-values[i+1],values[i+10]-values[i+2]];
      const ac=[values[i+16]-values[i],values[i+17]-values[i+1],values[i+18]-values[i+2]];
      const n=unit(cross(ab,ac));
      for(let j=0;j<4;j++)for(let ax=0;ax<3;ax++)normals[(start+j)*32+12+ax]=Math.round(n[ax]*127);
      const base=q*6;
      indices[base]=start;indices[base+1]=start+1;indices[base+2]=start+2;
      indices[base+3]=start;indices[base+4]=start+2;indices[base+5]=start+3;
    }
  }
  if(cursor!==bytes.length || q!==MODEL.quads) throw Error('模型不完整');
  bounds=[];
  for(const cell of slices) if(cell[0]<=cell[3]){
    for(let i=0;i<8;i++)bounds.push([0,1,2].map(j=>cell[j+3*((i>>j)&1)]));
  }
  gl.bindBuffer(gl.ARRAY_BUFFER,gl.createBuffer());
  gl.bufferData(gl.ARRAY_BUFFER,data,gl.STATIC_DRAW);
  for(const [slot,size,kind,norm,offset] of [[0,3,gl.FLOAT,false,0],[1,3,gl.BYTE,true,12],[2,2,gl.FLOAT,false,16],
        [3,4,gl.UNSIGNED_BYTE,true,24],[4,4,gl.UNSIGNED_BYTE,false,28]]){
    gl.enableVertexAttribArray(slot);gl.vertexAttribPointer(slot,size,kind,norm,32,offset);
  }
  gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER,gl.createBuffer());
  gl.bufferData(gl.ELEMENT_ARRAY_BUFFER,indices,gl.STATIC_DRAW);
}

let deck=0, pose=0, plan=false, grid=false, playing=!matchMedia('(prefers-reduced-motion: reduce)').matches;
let azimuth, pitch, target, position, home, fit, fov, zoom=1, scale=1, ready=false;
let px=0, py=0, phase=0, dirty=true;
const keys=new Set(), pointers=new Map();
const isOverview=()=>deck===0&&pose<4;
const isCabin=()=>deck>0&&!plan;
const preset=()=>destinations[deck][3][pose];
const relative=p=>[p[0]-60,p[1],p[2]];

function setupTabs(id,labels,selected,callback){
  const node=$(id);
  node.replaceChildren();
  for(let i=0;i<labels.length;i++){
    const el=document.createElement('button');
    if(id==='decks') {
      const number=document.createElement('span');
      number.textContent=destinations[i][1];
      el.append(number);
    }
    el.append(labels[i]);
    if(i===selected) el.setAttribute('aria-current','true');
    el.onclick=()=>callback(i);
    node.append(el);
    if(i===selected)node.scrollLeft=el.offsetLeft+el.clientWidth/2-node.offsetLeft-node.clientWidth/2;
  }
}

function refresh(){
  const [label,code,stats,views]=destinations[deck];
  const view=preset();
  document.body.classList.toggle('cabin',isCabin());
  $('number').textContent=code+'  /  '+(plan?'PLAN':String(pose+1).padStart(2,'0'));
  $('title').textContent=plan?label+'剖视':view[0];
  const data=drawing[deck];
  const mode=plan||grid;
  $('description').textContent=plan?'舰艏在左，舰艉在右':view[1];
  $('size').textContent=deck?(mode?'可装修 '+stats:code+'   /   '+label):stats;
  $('info').textContent=plan?'拖动旋转 · 右键平移 · 滚轮缩放':isCabin()?'拖动环顾 · WASD 移动 · 双击复位':
    isOverview()?'拖动旋转 · 右键平移 · 滚轮缩放':'拖动环顾 · 滚轮缩放 · 双击复位';
  if(matchMedia('(pointer:coarse)').matches) $('info').textContent='拖动调整视角 · 双指缩放';
  $('plan').hidden=$('grid').hidden=!deck;
  $('plan').textContent=plan?'回到舱内':'剖视';
  $('grid').setAttribute('aria-pressed',String(grid));
  $('plan').setAttribute('aria-pressed',String(plan));
  $('legend').hidden=!grid||!deck;
  $('pause').textContent=playing?'暂停':'播放';
  $('pause').setAttribute('aria-pressed',String(!playing));
  setupTabs('decks',destinations.map(d=>d[0]),deck,i=>select(i,0,plan&&i>0));
  setupTabs('poses',views.map(d=>d[0]),plan?-1:pose,i=>select(deck,i,false));
}

function select(index,slot=0,cut=false){
  deck=index;
  pose=(slot+destinations[index][3].length)%destinations[index][3].length;
  plan=!!(cut&&index);
  if(!deck)grid=false;
  else if(plan)grid=true;
  const cfg=preset();
  zoom=1;px=py=0;
  if(plan) {
    const [a,b,w,floor]=drawing[index].bounds;
    target=[(a+b)*.5-60,0,floor+1.3];
    home=49;pitch=-pi/2;azimuth=pi/2;
    fit=Math.max(w*2+.7,index===2?16.6:0);
  } else if(isOverview()){
    target=[0,0,0];home=cfg[3];
    azimuth=Math.atan2(-cfg[2][1],-cfg[2][0]);
    pitch=-Math.asin(unit(cfg[2])[2]);
  } else {
    position=relative(cfg[2]);
    const heading=unit(sub(cfg[3],cfg[2]));
    azimuth=Math.atan2(heading[1],heading[0]);
    pitch=Math.asin(heading[2]);
    fov=cfg[4]*pi/180;
  }
  refresh();
  dirty=true;
}

function camera(){
  const aspect=canvas.width/canvas.height;
  const h=Math.cos(pitch);
  const dir=[h*Math.cos(azimuth),h*Math.sin(azimuth),Math.sin(pitch)];
  const side=[Math.sin(azimuth),-Math.cos(azimuth),0],up=cross(side,dir);
  const far=plan||isOverview();
  const eye=far?move(target,dir,-home):position;
  let offX=0,offY=0;
  if(plan){
    const [a,b,w,fl,ceil]=drawing[deck].bounds;
    const beam=fit, len=b-a;
    const extent=v=>Math.abs(v[0])*len+Math.abs(v[1])*beam+Math.abs(v[2])*(ceil-fl+.38);
    scale=Math.min(1.85/extent(side),1.51/Math.max(.001,extent(up))/aspect);
  } else if(far){
    // Fit the actual projected shape, accounting for perspective at the bow.
    let l=1e4,r=-1e4,b=1e4,t=-1e4;
    for(const corner of bounds){
      const ray=sub(corner,eye);
      const d=dot(dir,ray),x=dot(side,ray)/d,y=dot(up,ray)/d;
      l=Math.min(l,x);r=Math.max(r,x);b=Math.min(b,y);t=Math.max(t,y);
    }
    scale=Math.min(1.857/(r-l),1.694/(t-b)/aspect);
    offX=-(r+l)*.5*scale;offY=-(b+t)*.5*scale*aspect;
  } else scale=1/Math.tan(fov*.5)/aspect;
  const u=uniforms;
  gl.uniform3fv(u.dir,dir);gl.uniform3fv(u.side,side);gl.uniform3fv(u.up,up);
  gl.uniform3fv(u.eye,eye);
  gl.uniform4f(u.optics,scale*zoom,scale*zoom*aspect,far?1:.037,far?420:180);
  gl.uniform2f(u.shift,offX*zoom+px,offY*zoom+py);
  gl.uniform1i(u.plan,+plan); gl.uniform1i(u.grid,+(deck>0&&grid));
  if(deck){
    const data=drawing[deck];
    gl.uniform1f(u.floorY,data.bounds[3]);
    gl.uniform1f(u.clipLevel,data.bounds[4]-(deck===3?1.287:.76));
    gl.uniform1f(u.pad,deck===1?76.03:76.3);
    gl.uniform4fv(u.area,data.build);
  }
}

function render(){
  gl.depthMask(true);
  gl.clearColor(0,0,0,0);
  gl.clear(gl.COLOR_BUFFER_BIT|gl.DEPTH_BUFFER_BIT);
  camera();
  gl.uniform1f(uniforms.phase,phase);
  for(const glass of [false,true]){
    if(glass){gl.enable(gl.BLEND);gl.depthMask(false)}
    else {gl.disable(gl.BLEND);gl.depthMask(true)}
    for(const g of groups){
      if(g.glass!==glass || (plan && g.deck!==deck)) continue;
      gl.drawElements(gl.TRIANGLES,g.count,gl.UNSIGNED_INT,g.offset);
    }
  }
  dirty=false;
}

function resize(){
  const width=stage.clientWidth,height=stage.clientHeight;
  const d=Math.min(2,devicePixelRatio||1,Math.sqrt(4800000/Math.max(1,width*height)));
  canvas.width=stars.width=Math.max(1,Math.floor(width*d));
  canvas.height=stars.height=Math.max(1,Math.floor(height*d));
  gl.viewport(0,0,canvas.width,canvas.height);
  const ctx=stars.getContext('2d');
  let seed=81;
  const rnd=()=>((seed=Math.imul(seed,1664525)+1013904223>>>0)/4294967296);
  for(let i=0;i<width*height/1044;i++) {
    const x=rnd()*canvas.width, y=rnd()*canvas.height, r=d*(.21+.91*rnd()**7);
    ctx.fillStyle='rgba(199,232,255,'+(.14+.798*rnd()**3)+')';
    ctx.beginPath();ctx.arc(x,y,r,0,2*pi);ctx.fill();
  }
  dirty=true;
}

function clearCell(d,s,t){
  const [a,b,w]=d.walk;
  if(s<a+.3||s>b-.3||Math.abs(t)>w-.3)return false;
  return !d.fixtures.some(([x0,x1,y0,y1,z0,z1])=>
    z0<1.8 && z1>0 && s+.30>x0 && s-.30<x1 && t+.30>y0 && t-.30<y1);
}

function walk(dt){
  if(!isCabin()||!keys.size)return;
  const f=Number(keys.has('KeyW'))-Number(keys.has('KeyS'));
  const r=Number(keys.has('KeyD'))-Number(keys.has('KeyA'));
  const distance=Math.hypot(f,r);
  if(!distance)return;
  const step=dt*3.07/distance;
  const ds=step*(f*Math.cos(azimuth)+r*Math.sin(azimuth));
  const dtv=step*(f*Math.sin(azimuth)-r*Math.cos(azimuth));
  const d=drawing[deck];
  if(clearCell(d,position[0]+60+ds,position[1])) position[0]+=ds;
  if(clearCell(d,position[0]+60,position[1]+dtv)) position[1]+=dtv;
  dirty=true;
}

let last=0,lastDraw=0;
function update(time){
  const dt=clamp((time-last)/1000,0,.071);
  last=time;
  if(!document.hidden && !$('guide').open){
    walk(dt);
    const animate=playing && (deck===2||deck===3||deck===0);
    if(playing)phase=(phase+dt*pi/10)%(2*pi);
    if(ready && (dirty || animate && time-lastDraw>(deck?33:83))){
      render();lastDraw=time;
    }
  }
  requestAnimationFrame(update);
}

function reset(){select(deck,pose,plan)}
function advance(n){select(deck,pose+n,false)}
function crossSection(){if(deck) select(deck,pose,!plan)}
function toggleGrid(){if(deck){grid=!grid;refresh();dirty=true}}
function pause(){playing=!playing;refresh();dirty=true}
function changeZoom(factor){
  zoom=clamp(zoom*factor,(plan||isOverview())?.45:.72,(plan||isOverview())?13:3.26);
  dirty=true;
}
async function fullscreen(){
  if(document.fullscreenElement)await document.exitFullscreen();
  else await document.documentElement.requestFullscreen();
}
function help(){
  if($('guide').open)$('guide').close();
  else {keys.clear();$('guide').showModal()}
}
function controls(){
  $('reset').onclick=reset; $('prev').onclick=()=>advance(-1);$('next').onclick=()=>advance(1);
  $('help').onclick=help; $('pause').onclick=pause;
  $('full').hidden=!document.fullscreenEnabled;
  $('full').onclick=fullscreen;
  $('plan').onclick=crossSection;$('grid').onclick=toggleGrid;
  $('guide').onclick=e=>{if(e.target===$('guide'))$('guide').close()};
  canvas.addEventListener('contextmenu',e=>e.preventDefault());
  canvas.addEventListener('dblclick',reset);
  canvas.addEventListener('wheel',e=>{e.preventDefault();changeZoom(Math.exp(-.0011*e.deltaY))},{passive:false});
  canvas.addEventListener('pointerdown',e=>{
    canvas.focus({preventScroll:true});
    canvas.setPointerCapture(e.pointerId);
    pointers.set(e.pointerId,[e.clientX,e.clientY]);
  });
  canvas.addEventListener('pointermove',e=>{
    const last=pointers.get(e.pointerId);
    if(!last)return;
    const point=[e.clientX,e.clientY],diff=sub(point,last);
    pointers.set(e.pointerId,point);
    if(pointers.size===2){
      const anchor=[...pointers.values()].find(p=>p!==point);
      changeZoom(Math.hypot(...sub(point,anchor))/Math.max(4,Math.hypot(...sub(last,anchor))));
    } else if((plan||isOverview())&&(e.buttons===2||e.shiftKey)){
      px+=2*diff[0]/canvas.clientWidth;
      py-=2*diff[1]/canvas.clientHeight;
    } else {
      const rate=clamp(3.8/canvas.clientWidth,.00245,.0085)/(plan||isOverview()?1:zoom);
      azimuth-=rate*diff[0];
      pitch=clamp(pitch+rate*diff[1],-pi/2,plan?-.45:pi/2-.004);
    }
    dirty=true;
  });
  for(const name of ['pointerup','pointercancel','lostpointercapture']) canvas.addEventListener(name,e=>pointers.delete(e.pointerId));
  window.addEventListener('blur',()=>{keys.clear();pointers.clear()});
  window.addEventListener('keyup',e=>keys.delete(e.code));
  window.addEventListener('keydown',e=>{
    if(e.ctrlKey||e.metaKey||e.altKey||$('guide').open)return;
    if(e.key===' '&&e.target instanceof HTMLButtonElement)return;
    if(['KeyW','KeyA','KeyS','KeyD'].includes(e.code)){keys.add(e.code);return}
    if(e.repeat)return;
    const action={KeyF:fullscreen,KeyR:reset,KeyH:help,KeyP:crossSection,KeyG:toggleGrid,
      Space:pause,ArrowLeft:()=>advance(-1),ArrowRight:()=>advance(1)}[e.code];
    if(action){e.preventDefault();action()}
    else if(/^[0-4]$/.test(e.key))select(Number(e.key));
  });
  canvas.addEventListener('webglcontextlost',e=>{
    e.preventDefault();ready=false;
    $('status').textContent='显卡正在恢复，稍后将重新加载模型。';$('status').hidden=false;
  });
  canvas.addEventListener('webglcontextrestored',()=>location.reload());
  new ResizeObserver(resize).observe(stage);
}

async function boot() {
  if(!gl)throw Error('需要支持 WebGL 2 的浏览器，请启用硬件加速，或用 Blender 打开同包的 GLB 文件。');
  const image=new Image();
  image.src=MODEL.atlas;
  await image.decode();
  installGraphics(image);
  controls();
  resize();
  const page=new URLSearchParams(location.hash.slice(1));
  const level=clamp(parseInt(page.get('deck'),10)||0,0,4);
  const idx=clamp(parseInt(page.get('view'),10)||0,0,destinations[level][3].length-1);
  if (page.get('still')==='1') playing=false;
  select(level,idx,page.get('plan')==='1');
  render();
  if(gl.getError()!==gl.NO_ERROR) throw Error('图形设备未能完成绘制。');
  ready=true;
  $('status').hidden=true;
  // REVIEW_HOOK
  requestAnimationFrame(update);
}
boot().catch(error=>{
  $('status').textContent=error.message;
  $('status').hidden=false;
  console.error(error);
});
})();
