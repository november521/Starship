// Executed only in the locally generated test copy.
const messages = [];
function ok(value, message){
  if(!value) messages.push(message);
}
function click(id){$(id).click()}
function tap(code,key=' '){
  window.dispatchEvent(new KeyboardEvent('keydown',{code,key}));
  window.dispatchEvent(new KeyboardEvent('keyup',{code,key}));
}
let viewed=0, lowest=1;
const buffer=new Uint8Array(canvas.width*canvas.height*4);
function inspectView(label){
  render();
  const error=gl.getError();
  ok(error===gl.NO_ERROR, label+' GL '+error);
  gl.readPixels(0,0,canvas.width,canvas.height,gl.RGBA,gl.UNSIGNED_BYTE,buffer);
  let count=0;
  for(let k=3;k<buffer.length;k+=44) if(buffer[k]>10) count++;
  const coverage=count*44/buffer.length;
  lowest=Math.min(lowest,coverage);
  ok(coverage>.014,label+' empty '+coverage);
  ok($('decks').scrollWidth<=$('decks').clientWidth+1,label+' nav overflow');
  ok(document.documentElement.scrollWidth<=innerWidth,label+' overflow');
  viewed++;
}
for(let index=0;index<destinations.length;index++) {
  tap('Digit'+index,String(index));
  ok(deck===index,'deck '+index);
  for(let slot=0;slot<destinations[index][3].length;slot++){
    $('poses').children[slot].click();
    ok(pose===slot,'preset '+slot);
    if(isCabin()){
      ok(clearCell(drawing[deck],position[0]+60,position[1]),preset()[0]+' collides');
    }
    inspectView(preset()[0]);
  }
  if(index){
    tap('KeyP','p');
    ok(plan && grid,'plan toggle');
    inspectView('plan '+index);
    click('grid');
    ok(!grid,'grid toggle');
    tap('KeyP','p');
    ok(!plan,'plan return');
  }
}
select(2,4);
const begin=position[0];
keys.add('KeyW');
for(let i=0;i<80;i++)walk(.065);
keys.clear();
ok(position[0]>begin+8 && position[0]<33.72,'passage walk');
click('reset');
ok(position[0]===begin,'reset');
tap('ArrowRight','ArrowRight');
ok(pose===0,'next');
click('prev');
ok(pose===4,'previous');
click('pause');
ok(playing,'start');
click('pause');
ok(!playing,'pause');
click('help');
ok($('guide').open,'help');
$('guide').close();
for(const [d,p] of [[2,0],[3,4]]){
  select(d,p);
  phase=0;inspectView('phase 0');
  const before=buffer.slice();
  phase=1.81;inspectView('phase 1');
  let changed=0;
  for(let i=0;i<buffer.length;i+=4)if(Math.abs(buffer[i+1]-before[i+1])>10)changed++;
  ok(changed>50,'no motion '+d);
}
const report=document.createElement('pre');
report.style='position:fixed;inset:0;z-index:10;background:#025;color:white;white-space:pre-wrap;padding:20px;font:14px monospace';
report.textContent=(messages.length?'FAIL':'PASS')+'  '+viewed+' renderings · min coverage '+(100*lowest).toFixed(2)+'% · '+canvas.width+'×'+canvas.height+' screen '+innerWidth+'x'+innerHeight+'\n'+messages.join('\n');
document.body.append(report);
