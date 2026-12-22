'use strict';
const $=id=>document.getElementById(id);
const esc=s=>String(s??'').replace(/[&<>"']/g,c=>'&#'+c.charCodeAt(0)+';');
const examples={
 钟声:['鐘聲','zhōng shēng','', 'the sound of a bell','正午时分钟声响起。','正午時分鐘聲響起。','The bell rings at noon.'],
 森林:['森林','sēn lín','sam1 lam4','forest','他在森林中迷了路。','他在森林中迷了路。','He lost his way in the woods.'],
 米粥:['米粥','mǐ zhōu','mai5 zuk1','rice porridge','早饭吃米粥。','早飯吃米粥。','We have rice porridge for breakfast.'],
 照明:['照明','zhào míng','ziu3 ming4','lighting, illumination','打开照明设备。','打開照明設備。','Turn on the lights.'],
 教室:['教室','jiào shì','gaau3 sat1','classroom','学生们在教室里。','學生們在教室裡。','The students are in the classroom.']
};
const records={},forms={钟:['钟','鐘','鍾'],声:['声','聲']};
const pn=(path,w=16)=>'<svg width="'+w+'" height="'+w+'" viewBox="0 0 24 24" aria-hidden="true" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="'+path+'"/></svg>';
const chev=pn('M9 5l7 7-7 7',13),down=pn('M5 9l7 7 7-7'),back=pn('M10 5l-7 7 7 7M3 12h18');
const motion=matchMedia('(prefers-reduced-motion:reduce)');
const lang=()=>$('lang').value;
const script=()=>$('script').value;
const entries=c=>records[c].readings[lang()];
const meanings=c=>records[c].gloss||'';
const readings=c=>[...new Set(entries(c).map(x=>x.d.toLowerCase()).filter(Boolean))];
function lookup(c){
 const rows=entries(c),sheet=$('sheet'),zone=$('details');
 const label=x=>esc([...new Set([x[script()],x[script()==='s'?'t':'s']])].join(' · '))+'  '+esc(x.d);
 function view(x){
  $('sheetTitle').textContent='Dictionary entry';
  zone.innerHTML='<div class="result"><strong>'+label(x)+'</strong></div><ol>'+x.meanings.map(m=>'<li>'+esc(m)+'</li>').join('')+'</ol><small>'+esc(x.sources.join(' · '))+' · #'+x.id+'</small>';
  if(rows.length>1){
   const b=document.createElement('button');b.textContent='← All entries';b.className='return';b.onclick=choose;zone.append(b);b.focus();
  }
 }
 function choose(){
  $('sheetTitle').textContent=c+' · '+rows.length+' entries';
  zone.replaceChildren();
  for(const row of rows){
   const b=document.createElement('button');b.className='result';
   b.innerHTML='<strong>'+label(row)+'</strong><p>'+esc(row.meanings.slice(0,2).join(' · '))+'</p><span>Entry '+row.id+' →</span>';
   b.onclick=()=>view(row);zone.append(b);
  }
  zone.firstChild?.focus();
 }
 if(!rows.length)return;
 if(rows.length===1)view(rows[0]);else choose();
 sheet.showModal();
}
$('close').onclick=()=>$('sheet').close();
function group(n){
 const data=records[n.c],labels=data.labels;
 if(labels.length<=1||n.ids.length!==data.owners.length)return [];
 const pos={照:['Top','Bottom'],中:['Frame','Centre'],重:['Top','Lower'],粥:['Left','Middle','Right']};
 const places=pos[n.c]||(data.seq.startsWith('⿱')?['Top','Bottom']:['Left','Right']);
 return labels.map((c,j)=>{
  const selected=data.owners.flatMap((v,i)=>v===j?[i]:[]);
  return {c,ids:selected.map(i=>n.ids[i]),where:places[j],rad:selected.join()===data.radIds.join()};
 });
}
function numbers(ids){
 const spans=[]
 for(const i of ids){const p=spans.at(-1);if(p&&p[1]===i)p[1]++;else spans.push([i+1,i+1])}
 return spans.map(([x,y])=>x===y?x:x+'–'+y).join(', ')
}
function rangeFor(n,art){
 if(n===art.tree)return {x:512,y:495,s:1095}
 const pts=n.ids.flatMap(i=>art.m[i]),axis=j=>pts.map(p=>p[j])
 const x=axis(0),y=axis(1),l=Math.min(...x),r=Math.max(...x),t=Math.min(...y),b=Math.max(...y)
 return {x:(l+r)/2,y:(t+b)/2,s:Math.max(r-l,b-t,150)+192}
}
function position(g,t){
 const k=1024/t.s
 g.setAttribute('transform','matrix('+[k,0,0,k,512-k*t.x,512-k*t.y].join(' ')+')')
}
function direct(e,g,art,n){
 const idx=e.target.dataset.id
 if(idx!==undefined)return n.k.findIndex(k=>k.ids.includes(+idx))
 const ct=g.getScreenCTM()
 if(!ct||!ct.a)return -1
 const pt=new DOMPoint(e.clientX,e.clientY).matrixTransform(ct.inverse())
 let best=-1,distance=45+11/ct.a
 n.k.forEach((k,j)=>k.ids.forEach(id=>{
   const line=art.m[id]
   for(let i=1;i<line.length;i++){
    const [x,y]=line[i-1],dx=line[i][0]-x,dy=line[i][1]-y
    const u=Math.max(0,Math.min(1,((pt.x-x)*dx+(pt.y-y)*dy)/(dx*dx+dy*dy||1)))
    const d=Math.hypot(x+dx*u-pt.x,y+dy*u-pt.y)
    if(d<distance){best=j;distance=d}
   }
 }))
 return best
}
function card(el,base,form){
 const drawing=records[form],art={d:drawing.art,m:drawing.medians,tree:{c:form,ids:drawing.art.map((_,i)=>i)}};
 const line=[art.tree];
 el.innerHTML='<div class="meta"></div><div class="layout"><div class="board"><svg class="big" viewBox="0 0 1024 1024" aria-hidden="true"><path d="M512 12V1012M12 512H1012M95 95L929 929M95 929L929 95" fill="none" stroke="var(--line)" stroke-width="3" stroke-dasharray="17 16"/><g>'+art.d.map((d,i)=>'<path data-id="'+i+'" d="'+esc(d)+'"/>').join('')+'</g></svg><div class="locator"></div></div><div class="list"></div></div><span class="spoken" role="status"></span>';
 const svg=el.querySelector('.big'),g=svg.querySelector('g'),paths=[...g.children];
 el._camera=null;
 function show(focus=false,backIndex=null){
  if(el._frame)cancelAnimationFrame(el._frame);
  const prev=svg.getBoundingClientRect(),n=line.at(-1),par=line.at(-2),depth=line.length-1;
  n.k=group(n);
  const count=n.ids.length,radical=records[n.c].rad;
  const picker=forms[base];
  const heading='<button class="lookup" aria-label="Dictionary entries for '+n.c+'" '+(entries(n.c).length?'':'disabled')+'><span class="glyph" lang="zh">'+n.c+'</span></button>';
  const action=par?'<button class="back flex" aria-label="Back to '+par.c+'" style="color:var(--seal)">'+back+par.c+'</button>':
   picker?'<span class="pick rootform"><select aria-label="Form of '+base+'"><optgroup label="In this word">'+picker.slice(0,2).map(c=>'<option value="'+c+'">'+c+' · '+(c===base?'Simplified':'Traditional')+'</option>').join('')+'</optgroup>'+(picker.length>2?'<optgroup label="Other forms">'+picker.slice(2).map(c=>'<option value="'+c+'">'+c+' · Traditional</option>').join('')+'</optgroup>':'')+'</select>'+down+'</span>':'';
  const definition=meanings(n.c);
  el.querySelector('.meta').innerHTML='<div class="top"><div class="flex">'+heading+'<div><div class="roman">'+esc(readings(n.c).join(' · '))+'</div><div class="fact">'+count+(count===1?' stroke':' strokes')+(n.c==='千'?' in 鍾':'')+(radical?' · Radical <b>'+radical+'</b>':'')+'</div></div></div>'+action+'</div><div class="def">'+esc(definition)+'</div>';
  el.querySelector('.lookup').onclick=()=>lookup(n.c);
  const menu=el.querySelector('select');
  if(menu){menu.value=form;menu.onchange=()=>{card(el,base,menu.value);el.querySelector('select').focus({preventScroll:true})}}
  if(par)el.querySelector('.back').onclick=e=>{const old=line.pop();show(e.detail===0,par.k.indexOf(old))};
  const list=el.querySelector('.list'),hasKids=n.k.length>0;
  list.hidden=!hasKids&&!par;
  list.className=hasKids?'list tiles'+(n.k.length>2?' many':''):'list terminal';
  list.innerHTML=hasKids?n.k.map((k,j)=>{
   const meaning=meanings(k.c).split(/[;,]/)[0];
   return '<button class="tile" style="--color:var(--ink'+j+')" aria-label="'+k.where+' component '+k.c+', strokes '+numbers(k.ids)+' of '+form+(k.rad?', radical':'')+'"><span class="keyline"><span class="little" lang="zh">'+k.c+'</span>'+(k.rad?'<span class="rmark">Radical</span>':'')+'</span>'+(meaning?'<span class="meaning">'+esc(meaning)+'</span>':'')+'<span class="where">'+k.where+' · '+numbers(k.ids)+'</span><span class="corner">'+chev+'</span></button>';
  }).join(''):'<div class="sub">Strokes '+numbers(n.ids)+' in '+form+'</div><button aria-label="Return to whole character '+form+'">'+back+'Whole '+form+'</button>';
  if(!hasKids)list.querySelector('button').onclick=e=>{const child=line[1];line.splice(1);show(e.detail===0,line[0].k.indexOf(child))};
  el.querySelector('.locator').innerHTML=depth?'<svg class="mini" viewBox="0 0 1024 1024" aria-hidden="true">'+art.d.map((d,j)=>'<path fill="'+(n.ids.includes(j)?'var(--fg)':'var(--line)')+'" d="'+esc(d)+'"/>').join('')+'</svg>':'';
  const tile=[...list.querySelectorAll('.tile')];
  const side=id=>n.k.findIndex(k=>k.ids.includes(id));
  const findColor=id=>hasKids?Math.max(0,side(id)):Math.max(0,par?.k.indexOf(n)??0);
  const target=rangeFor(n,art),next=svg.getBoundingClientRect();
  const speed=!motion.matches&&next.width&&el._camera?620:0;
 const start={...(el._camera||target)}
 if(speed){
   const sz0=Math.min(prev.width,prev.height),sz1=Math.min(next.width,next.height)
   if(sz0){
     start.x+=(next.x+next.width/2-prev.x-prev.width/2)*start.s/sz0
     start.y+=(next.y+next.height/2-prev.y-prev.height/2)*start.s/sz0
     start.s*=sz1/sz0
   }
 }
 const before=paths.map(path=>+(path.getAttribute('opacity')??0))
 const dest=paths.map((path,j)=>n.ids.includes(j)?1:0)
 paths.forEach((path,j)=>{
  path.style.pointerEvents=dest[j]?'visiblePainted':'none'
  path.style.transition=speed&&before[j]&&dest[j]?'fill '+Math.round(speed*.68)+'ms ease-in-out '+Math.round(speed*.16)+'ms':'none'
  if(dest[j])path.style.fill='var(--ink'+findColor(j)+')'
 })
 const time=performance.now()
 const ease=x=>x*x*(3-2*x)
 function tick(t){
   const u=speed?Math.min(1,Math.max(0,(t-time)/speed)):1
   const r=ease(u),scale=(1-r)/start.s+r/target.s
   el._camera={s:1/scale,x:((1-r)*start.x/start.s+r*target.x/target.s)/scale,y:((1-r)*start.y/start.s+r*target.y/target.s)/scale}
   position(g,el._camera)
   paths.forEach((p,j)=>{
    const progress=dest[j]?ease(Math.max(0,(u-.18)/.82)):ease(Math.min(1,u/.76))
    p.setAttribute('opacity',before[j]+(dest[j]-before[j])*progress)
   })
   el._frame=u<1?requestAnimationFrame(tick):0
 }
 tick(time)
 function light(index){
   if(el._frame)return
   tile.forEach((b,j)=>b.toggleAttribute('data-lit',j===index))
   paths.forEach((path,j)=>path.setAttribute('opacity',!dest[j]?0:index===-1||side(j)===index?1:.26))
 }
 const dive=(j,kb)=>{line.push(n.k[j]);show(kb)};
 tile.forEach((b,j)=>{
   b.onclick=e=>dive(j,e.detail===0)
   b.onpointerenter=e=>{if(e.pointerType==='mouse')light(j)}
   b.onpointerleave=()=>light(-1)
   b.onfocus=()=>{if(b.matches(':focus-visible'))light(j)}
   b.onblur=()=>light(-1)
 })
 svg.classList.toggle('live',hasKids)
 svg.onclick=e=>{if(!hasKids||el._frame)return;const j=direct(e,g,art,n);if(j>=0)dive(j,false)}
 svg.onpointermove=e=>{if(hasKids&&e.pointerType==='mouse'&&!el._frame)light(direct(e,g,art,n))}
 svg.onpointerleave=()=>light(-1)
  const trail=line.map(k=>k.c).join(' › ');
  el.setAttribute('aria-label','Parts of '+form+', '+trail);
  el.querySelector('[role=status]').textContent=[trail,readings(n.c).join(', '),definition,count+' strokes',radical?'Radical '+radical:''].filter(Boolean).join(', ');
  if(focus)(tile[backIndex??0]||el.querySelector('.back'))?.focus({preventScroll:true});
 }
 show();
}
function draw(){
 const w=$('words').value,v=examples[w],trad=script()==='t',display=trad?v[0]:w;
 const sound=v[lang()==='mandarin'?1:2];
 const tones={'钟声':[1,1],'森林':[1,2],'照明':[4,2],'米粥':[3,1],'教室':[4,4]};
 const marked=(value,i)=>lang()==='mandarin'?'<span style="color:var(--tone'+tones[w][i]+')">'+value+'</span>':value;
 $('word').innerHTML='<div class="flex"><span class="word" lang="zh">'+Array.from(display).map(marked).join('')+'</span><span class="roman">'+sound.split(' ').map(marked).join(' ')+'</span></div><span>'+v[3]+'</span>';
 $('sentence').innerHTML=v[trad?5:4].replace(display,'<mark>'+display+'</mark>');
 $('translation').textContent=v[6];
 $('cards').replaceChildren();
 Array.from(w).forEach((c,i)=>{
  const el=document.createElement('article');el.className='partcard';$('cards').append(el);card(el,c,display[i]);
 });
}
function update(){
 const word=$('words').value||'钟声';
 $('words').replaceChildren(...Object.entries(examples).map(([w,v])=>new Option(script()==='s'?w:v[0],w)));
 $('words').value=word;
 localStorage.setItem('hanzi-display',script());
 localStorage.setItem('hanzi-language',lang());
 draw();
}
async function init(){
 await Promise.all(Array.from(new Set('钟聲声鐘鍾金钅中口丨重千里童立殸殳士耳𠃜森林木米粥弓教孝攵耂子室宀至照昭日召刀灬明月')).map(async c=>{
  const res=await fetch('/record/'+encodeURIComponent(c));
  if(!res.ok)throw Error('Failed to load '+c);
  records[c]=await res.json();
 }));
 for(const [id,key] of [['lang','hanzi-language'],['script','hanzi-display']]){
  const val=localStorage.getItem(key);if([...$(id).options].some(o=>o.value===val))$(id).value=val;
  $(id).onchange=update;
 }
 $('words').onchange=draw;
 $('width').onchange=()=>{document.querySelector('.phone').style.width=$('width').value+'px'};
 update();
}
init().catch(e=>$('cards').textContent=e.message);
