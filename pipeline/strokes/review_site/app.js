'use strict';
const $=id=>document.getElementById(id);
const esc=v=>String(v??'').replace(/[&<>"']/g,c=>'&#'+c.charCodeAt(0)+';');
const fmt=n=>n.toLocaleString('en-US');
const code=c=>'U+'+c.codePointAt(0).toString(16).toUpperCase().padStart(4,'0');
const colors=['#252620','#b44530','#23796e','#90621c','#61508f','#39789b','#b34b80','#578040','#7d6452','#455284','#793042'];
const exampleSet='㳤㳷䏿䐨䘕䘙䢥䥥䭬䯧';
const artworkQueues=['examples','redrawn','layout','weight','trajectory'];
let monochrome=false,changesOnly=false;
const queues={
  attention:['Needs your review',x=>unresolved(x)&&(x[2]||x[4]||x[10]||x[1]==='conflict'||x[8]==='different')],
  group:['Different breakdowns',x=>x[8]==='different'&&unresolved(x)],
  review:['Earlier reviews',x=>x[2]&&unresolved(x)],conflict:['Stroke conflicts',x=>x[1]==='conflict'&&unresolved(x)],
  examples:['Reported drawings',x=>x[11]&&exampleSet.includes(x[0])],
  redrawn:['Refreshed artwork',x=>x[11]],
  layout:['Component spacing',x=>['layout','spacing'].includes(x[12])],
  weight:['Stroke weight',x=>x[12]==='weight'],
  trajectory:['Refitted traces',x=>x[13]==='trajectory'],
  done:['Applied decisions',x=>!!x[9]&&!x[10]],compatible:['Compatible groups',x=>['joined','equivalent','shared'].includes(x[8])],
  insufficient:['Incomplete IDS',x=>x[8]==='incomplete'],partial:['Incomplete evidence'],
  art:['Seven added records',x=>'⺮楱榍毄碹舯龺'.includes(x[0])],gap:['No shipped artwork'],draft:['All pending drafts',x=>x[3]],
  neither:['Draft without pack'],outside:['Outside target',x=>x[1]==='gap'&&!x[3]],
  stop:['Pack stops here'],agree:['Matching split'],saved:['My notes',x=>saved[x[0]]],all:['All characters',()=>true]
};
const sourceName={ids:'BabelStone IDS','ids-other':'BabelStone · alternative',mmah:'Make Me a Hanzi',fragment:'BabelStone · fragment',missing:'No usable sequence',absent:'No pack row',primitive:'App stopping rule',cycle:'Cycle removed'};
const explanations={
 conflict:'The names agree. The two maps assign different stroke numbers to the same components. Select a component to compare the assigned ink.',
 group:'The labels or grouping differ. A variant spelling or a different level of detail can explain this. Compare both sets of parts.',
 partial:'Both sources name the same parts. The pack lacks a complete, comparable map from strokes to parts.',
 art:'The animation archive has this drawing. The decomposition pack has no row for it. Raw source sequences, when available, are listed below.',
 gap:'This character has a decomposition row but no current stroke drawing.',
 neither:'This headword has a draft but no current artwork or decomposition row. It was missing from the original comparison.',
 stop:'The decomposition pack has no children here. The drawing may still have multiple parts.',
 agree:'The first split agrees on labels and stroke numbers. Open the position checks below to inspect any mapped subcomponents.'
};
let rows=[],saved={},list=[],queue='attention',idx=0,r=null,token=0,mode='',part=-1,step=0,timer,dirty=false,saving=false;
const pageSize=30;
const ranges=a=>{
 const spans=[];
 for(const i of a){const prev=spans.at(-1);if(prev&&prev[1]===i)prev[1]++;else spans.push([i+1,i+1]);}
 return spans.map(([l,h])=>l===h?l:l+'–'+h).join(', ');
};
const stateOf=x=>!saved[x[0]]?'open':(saved[x[0]]===x[5]||saved[x[0]]===x[9])?'saved':'changed';
const unresolved=x=>stateOf(x)==='changed'||(!x[9]&&stateOf(x)==='open');
const match=(q,x)=>queues[q][1]?.(x)??x[1]===q;
function sidebar(){
 $('queues').innerHTML=Object.entries(queues).map(([k,[label]])=>'<button aria-pressed="'+(k===queue)+'" data-q="'+k+'">'+label+'<span>'+fmt(rows.filter(x=>match(k,x)).length)+'</span></button>').join('');
 $('queues').querySelector('[aria-pressed=true]')?.scrollIntoView({block:'nearest',inline:'nearest'});
}
function selectQueue(q,c){
 if(!leave())return;
 queue=q;$('search').value='';$('filter').value='';sidebar();return filter(c);
}
function filter(c){
 const key=$('search').value.trim().toUpperCase(),filter=$('filter').value;
 list=rows.filter(x=>(key?x[0]===key||code(x[0]).includes(key)||x[6].includes(key):match(queue,x))&&(!filter||stateOf(x)===filter));
 const preferred={examples:'㳤',layout:'䐨',trajectory:'䯧',redrawn:'㳷',conflict:'戋',done:'螞',partial:'声',group:'章',stop:'三',agree:'森',art:'龺'};
 const selected=list.findIndex(x=>x[0]===(c||key||preferred[queue]));
 return openCase(Math.max(0,selected));
}
function leave(){
 if(saving)return false;
 if(dirty&&!confirm('Discard your unsaved edits?'))return false;
 dirty=false;return true;
}
function grid(){
 const start=idx-idx%pageSize;
 $('total').textContent=fmt(list.length)+' characters';
 $('grid').innerHTML=list.slice(start,start+pageSize).map((x,i)=>'<button lang="zh" data-i="'+(i+start)+'" class="'+stateOf(x)+'" aria-label="'+esc(x[0])+' '+code(x[0])+'" aria-current="'+(i+start===idx)+'">'+esc(x[0])+'</button>').join('');
 if(innerWidth<=680)$('grid').querySelector('[aria-current=true]')?.scrollIntoView({block:'nearest',inline:'nearest'});
 $('page').textContent=fmt(Math.ceil((idx+1)/pageSize))+' / '+fmt(Math.ceil(list.length/pageSize));
 $('pager').hidden=list.length<=pageSize;
 $('prevpage').disabled=start===0;$('nextpage').disabled=start+pageSize>=list.length;
 $('prev').disabled=!idx;$('next').disabled=idx>=list.length-1;
 $('pos').textContent=list.length?fmt(idx+1)+' / '+fmt(list.length):'0 / 0';
}
function navigate(i){if(i>=0&&i<list.length&&leave())openCase(i)}
async function openCase(i){
 stop();const t=++token;idx=i;grid();
 r=null;dirty=false;$('decision').hidden=true;$('feedback').textContent='';
 $('case').replaceChildren();$('explain').textContent='';$('queueTitle').textContent='';
 $('head').textContent=list.length?'Loading…':'No matches';
 if(!list.length)return;
 const c=list[i][0];
 try{
  const res=await fetch('/record/'+encodeURIComponent(c));
  if(!res.ok)throw Error('Could not load character');
  const data=await res.json();
  if(t!==token)return;
  r=data;changesOnly=false;mode=r.previous&&(artworkQueues.includes(queue)||$('search').value)?'previous':r.alternate?'order':r.refs.length&&['attention','review'].includes(queue)?'ref0':'pack';step=0;part=-1;
  history.replaceState(null,'','#'+($('search').value?'all':queue)+'/'+encodeURIComponent(c));
  const category=r.resolution?'done':r.triage==='incomplete'?'insufficient':
   ['joined','equivalent','shared'].includes(r.triage)?'compatible':r.status;
  $('queueTitle').textContent=(artworkQueues.includes(queue)?queues[queue][0]+'  /  ':r.review?'Earlier review  /  ':'')+queues[category][0];
  $('head').innerHTML=esc(c)+'<small>'+code(c)+' · '+(r.art.length?r.art.length+(r.draft?' draft':'')+' strokes':'No artwork')+(r.rad?' · Radical '+esc(r.rad):'')+'</small>';
  render();form();
 }catch(e){if(t===token)$('head').textContent=e.message}
}
const button=(id,text)=>'<button data-mode="'+id+'" aria-pressed="'+(mode===id)+'">'+esc(text)+'</button>';
function paintPanel(title,sub,art,groups,flip,caption,refFont){
 let body='';
 const indexFor=j=>groups[j]?.colorIndex??j;
 const artLabel=caption||title;
 if(art.length){
  body='<svg role="img" aria-label="'+esc(r.c+' · '+artLabel)+'" viewBox="-45 -45 1114 1114"><path d="M512 0V1024M0 512H1024M120 120L904 904M120 904L904 120" stroke="var(--line)" stroke-width="3" stroke-dasharray="13 15"/><g'+(flip?' transform="translate(0,900) scale(1,-1)"':'')+'>'+
  art.map((d,i)=>{
   const j=groups.findIndex(x=>x.ids.includes(i));
   const owners=groups.flatMap((g,k)=>g.ids.includes(i)?[indexFor(k)]:[]).join(',');
   return '<path data-stroke="'+i+'" data-group="'+owners+'" data-color="'+(j<0?(groups.length?'var(--dim)':'var(--ink)'):colors[indexFor(j)%colors.length])+'" d="'+esc(d)+'"/>';
  }).join('')+'</g></svg>';
 }else body='<span class="sample" lang="zh">'+esc(refFont||r.c)+'</span>';
 return '<section class="pane"><h3>'+esc(title)+'</h3><div class="meta">'+esc(sub)+'</div><div class="surface">'+body+(caption?'<span class="caption">'+esc(caption)+'</span>':'')+'</div><div class="groups">'+groups.map((g,i)=>{
 const content='<b lang="zh">'+esc(g.label)+'</b>'+(g.ids.length?'<span>'+ranges(g.ids)+'</span>':'');
 return g.ids.length&&art.length?'<button class="chip" data-part="'+indexFor(i)+'" aria-pressed="false"><i style="--color:'+colors[indexFor(i)%colors.length]+'"></i>'+content+'</button>':'<span class="chip">'+content+'</span>'
 }).join('')+'</div></section>';
}
function mapping(labels,owners){return labels.map((label,k)=>({label,ids:owners.flatMap((v,i)=>v===k?[i]:[])}))}
function guidance(r){
 const keep='Keep shipped drawing', inspect='Needs investigation';
 if(r.resolution)return [keep,r.resolution];
 if(r.c==='戋'&&saved[r.c]!==r.fingerprint.slice(0,16))return [inspect,'Your saved choice keeps stroke 2 with 戈. In 53 of 73 four-stroke examples, including standalone 戈, the upper bar (stroke 1) better matches the normalized stroke paths. Keep the longer lower bar for this drawing or use the upper bar for consistency with the other examples.'];
 if(r.triage==='joined')return [keep,'The named parent contains exactly these tap targets in drawing order.'];
 if(r.triage==='equivalent')return [keep,'The difference is only the depth of the grouping.'];
 if(r.triage==='incomplete')return [keep,'There is no complete independent IDS comparison.'];

 if(r.c==='章')return [keep,'BabelStone and CJKVI both give 立 + 早. Keep those drawing targets. 音 + 十 is another useful grouping for the 音 index and the dictionary tree.'];
 if(r.review)return [keep,r.review[2]+' Compare the highlighted strokes before changing this earlier decision.'];
 if(r.draft)return [inspect,r.flags.length?'Check '+r.flags.join(', ')+' against the target form. Keep the draft out of the app until each flag has been resolved.':'Play the draft and check each stroke against an independent drawing before approval.'];
 if(!r.art.length)return ['Comment only','Keep the text record. Request new artwork if this component needs independent playback. A parent drawing can still show the selected strokes.'];
 if(r.status==='conflict')return [inspect,'The drawing and projection allocate different strokes. Compare both selections before changing the assignment.'];
 if(r.status==='partial')return [keep,'The drawing already identifies the strokes of '+r.labels.join(' + ')+'. '+r.mapReason+'. Keep those tap targets. Require a matching order before adding a pack map.'];
 if(r.status==='stop')return [keep,r.reason+'. Keep the dictionary endpoint unless a documented smaller structure would help learners.'];
 if(r.status==='group'){
  const nested=r.expanded?.flat().join('')===r.labels.join('');
  if(nested)return [keep,'Expanding the dictionary parts once yields the same pieces. Preserve both levels and keep the drawing’s tap targets.'];
  if(r.comparison==='drawing')return [keep,'A CJKVI sequence lists the drawing’s components in this order. Preserve the tap targets and check the regional spelling before changing the dictionary.'];
  if(r.comparison==='pack')return [inspect,'CJKVI includes the dictionary structure '+r.seq+'. Prefer it for describing the character. Verify whether its boundaries fit the ink before changing the drawing.'];
  if(r.comparison==='both')return [keep,'CJKVI accommodates both analyses. Retain the current drawing and the dictionary grouping for their respective uses.'];
  return [inspect,'Compare '+r.labels.join(' + ')+' with '+r.seq+' in the intended regional form. Keep the current tap targets until each proposed part can be tied to specific strokes.'];
 }
 return [keep,'Both maps assign the same strokes to each first-level component. No correction is indicated at this level.'];
}
function advice(r){
 const [choice,reason]=guidance(r);
 const active=r.art.length&&!r.draft;
 const artwork=r.artwork.replace('build.REDRAW','component fitting');
 const usage=active?'Current app · '+artwork+' outlines · '+r.layer+' assignments':'Current app · no standalone drawing'+(r.draft?' · draft shown for review':'');
 const reference=r.cjkvi?.length?'CJKVI IDS · '+r.cjkvi.join(' / '):'';
 const title=choice==='Keep shipped drawing'?'Keep current drawing':choice;
 return '<div class="advice"><strong>'+esc(usage)+'</strong><p>'+esc(r.seq?'Dictionary · '+r.seq+' · '+sourceName[r.source]:r.parts?'Dictionary · stops here':'Dictionary · no structure record')+'</p>'+
 (reference?'<p>'+esc(reference)+'</p>':'')+'<div class="rec"><strong>'+(r.resolution?'Applied decision':'Recommendation · '+esc(title))+'</strong><p>'+esc(reason)+'</p></div></div>';
}
function render(){
 const ref=mode.startsWith('ref')?r.refs[+mode.slice(3)]:null;
 const check=mode.startsWith('axis')?r.checks[+mode.slice(4)]:null;
 const art=r.art, left=r.focus||mapping(r.labels,r.owners);
 const comparable=!!art.length&&!r.draft&&r.paths.length===art.length&&r.paths.every(p=>p?.length&&p[0]<r.parts.length);
 let explanation=explanations[r.status],panes='';
 const plain=()=>paintPanel(r.draft?'Generated draft':art.length?'Current app · drawing':'Font sample',r.previous?r.artwork.replace('build.REDRAW','component fitting'):r.artwork,art,left,r.draft,r.draft?'Draft only':art.length?'':'No stroke paths');
 const packTitle=r.parts===null?'No decomposition record':r.seq?'Dictionary structure':'No further split';
 if(ref){
  explanation=ref.source==='Hanzi Chai'?'The comparison model uses its own writing order. On the right, its stroke numbers are applied to the shipped drawing.':'The reference strokes were aligned to the shipped shape before comparing their labels. A different regional shape can affect this match.';
  const groups=arr=>arr.map((ids,i)=>({label:ref.label==='radical'?'Radical':ref.label,ids}));
  panes=paintPanel('Current app · assignment',r.layer,art,groups(ref.a),false)+paintPanel(ref.source,ref.source==='Hanzi Chai'?'Projected by stroke number':'Aligned by shape',art,groups(ref.b),false);
 }else if(mode==='previous'){
  const change=r.refit;
  const action={brush:'Replaced synthetic outlines with matching pen strokes.',layout:'Refitted the layout using existing stroke groups.',spacing:'Redistributed space between the components.',unit:'Replaced individually traced strokes with a matching component.',weight:'Adjusted outline thickness along the original pen paths.'};
  explanation=change?action[change.kind]+(change.donors.length?' Source drawings include '+change.donors.join('、')+'.':'')+' Changed strokes '+ranges(change.changed)+'.':'Step through both drawings to compare the same stroke numbers.';
  panes=plain()+paintPanel('Before · previous drawing',change?'Expansion · '+change.method:'Expansion before review',r.previous,left,false);
 }else if(mode==='order'){
  explanation='Play both drawings. The app now finishes 虫 at stroke 6. All 16 positions match AnimCJK Hant after alignment.';
  panes=plain()+paintPanel('AnimCJK Hant','Alternative playback order',r.alternate,mapping(r.labels,r.referenceOrder.map(i=>r.owners[i])),true);
 }else if(check){
  explanation='The pack paths select these strokes in the original drawing. Their centers should run '+check.axis+'. This checks position, not every individual stroke.';
  const groups=check.labels.map((label,i)=>({label,ids:check.slots[i]}));
  for(const [i,g] of groups.entries()){
   const j=left.findIndex(x=>x.label===g.label&&x.ids.join()===g.ids.join());
   g.colorIndex=j<0?left.length+i:j;
  }
  panes=plain()+paintPanel('Inside '+check.node,check.ordered?'Centers in expected order':'Inspect these positions',art,groups,false);
 }else{
  if(r.triage==='joined')explanation='The app groups the same strokes under their named parent. Drill down in the app to see the original pieces.';
  if(r.triage==='equivalent')explanation='Both descriptions give the same ordered components when expanded.';
  if(r.triage==='incomplete')explanation='BabelStone lacks a complete structure for this comparison.';
  if(r.c==='釜'||r.c==='㔺')explanation='Select either component to see the shared strokes. Playback draws each path once.';
  if(r.draft)explanation+=' '+(r.flags.length?'Draft flags · '+r.flags.join(', ')+'.':'No automatic flag. This draft still lacks release approval.');
  if(r.status==='gap'&&!r.draft)explanation+=' This row was outside the generator’s headword target.';
  if(r.status==='stop')explanation+=' '+r.reason+'.';
  if(r.status==='partial')explanation+=' '+r.mapReason+'.';
  const other=mapping(r.parts||[],comparable?r.paths.map(p=>p[0]):[]);
  // Align by occurrence and stroke set first. Different labels must not share a highlight by slot alone.
  const used=new Set();
  for(const [i,g] of other.entries()){
   const same=left.map((v,k)=>({v,k})).filter(({v,k})=>v.label===g.label&&!used.has(k));
   const hit=same.find(({v})=>v.ids.join()===g.ids.join())||same[0];
   g.colorIndex=hit?hit.k:left.length+i;
   if(hit)used.add(hit.k);
  }
  panes=plain()+paintPanel(packTitle,sourceName[r.source]||r.source,comparable?art:[],other,false,comparable?'Projection only':'Font sample');
 }
 $('explain').textContent=explanation;
 $('case').innerHTML='<div class="tools">'+(r.previous?button('previous','Before and after'):'')+(r.alternate?button('order','Compare playback'):'')+
  (artworkQueues.includes(queue)&&!$('search').value?'<button id="comparePage">Compare page</button>':'')+
  (mode==='previous'?'<button id="mono" aria-pressed="'+monochrome+'">Monochrome</button>'+(r.refit&&r.refit.changed.length<art.length?'<button id="changed" aria-pressed="'+changesOnly+'">Highlight changes</button>':''):'')+
  r.refs.map((v,i)=>button('ref'+i,v.source+' · '+v.label)).join('')+
  (r.previous||r.alternate||r.refs.length||r.checks.length?button('pack','Dictionary comparison'):'')+
  r.checks.map((v,i)=>button('axis'+i,'Position · '+v.node)).join('')+'</div><div class="panes">'+panes+'</div>'+
  (art.length?'<div class="timeline"><button id="play" aria-label="Play stroke sequence">▶</button><button id="less" aria-label="Previous stroke">−</button><input type="range" min="0" value="'+step+'" max="'+art.length+'" aria-label="Stroke number" id="seek"><button id="more" aria-label="Next stroke">+</button><output id="number"></output><button id="reset" aria-label="Show all strokes">↺</button></div>':'')+
  advice(r)+
  (r.review?'<div class="note"><strong>Recorded review · components/review.tsv</strong>'+esc(r.review[2])+'</div>':'')+
  '<details><summary>Sources &amp; assignments for '+esc(r.c)+'</summary><dl>'+facts()+'</dl></details>';
 if($('comparePage'))$('comparePage').onclick=()=>{stop();$('gallery').showModal();comparePage(idx-idx%pageSize)};
 if($('mono'))$('mono').onclick=()=>{monochrome=!monochrome;$('mono').setAttribute('aria-pressed',monochrome);paint()};
 if($('changed'))$('changed').onclick=()=>{stop();step=0;changesOnly=!changesOnly;$('changed').setAttribute('aria-pressed',changesOnly);paint()};
 if(art.length){
  $('seek').oninput=e=>{stop();step=+e.target.value;paint()};
  $('less').onclick=()=>{stop();step=Math.max(0,step-1);paint()};
  $('more').onclick=()=>{stop();step=Math.min(art.length,step+1);paint()};
  $('reset').onclick=()=>{stop();step=0;part=-1;paint()};
  $('play').onclick=()=>{if(timer)return stop();if(step>=art.length)step=0;
   $('play').textContent='Ⅱ';$('play').setAttribute('aria-label','Pause stroke sequence');
   const advance=()=>{step++;paint();if(step===art.length)stop()};
   timer=setInterval(advance,550);advance()};
 }
 for(const b of $('case').querySelectorAll('[data-mode]'))b.onclick=()=>{stop();mode=b.dataset.mode;part=-1;step=0;render()};
 for(const b of $('case').querySelectorAll('[data-part]')){
   b.onclick=()=>{stop();step=0;part=part===+b.dataset.part?-1:+b.dataset.part;paint()};
   b.onpointerenter=e=>{if(!timer&&e.pointerType==='mouse')paint(+b.dataset.part)};
   b.onpointerleave=()=>paint();
 }
 for(const path of $('case').querySelectorAll('[data-stroke]'))path.onclick=()=>{stop();step=+path.dataset.stroke+1;paint()};
 paint();
}
function facts(){
 const reads=l=>[...new Set(r.readings[l].map(x=>x.r).filter(Boolean))].join(' · ');
 const rows=[['Scope',r.origin],['Shape',r.artwork],['Ownership',r.layer],['Radical strokes',ranges(r.radIds)],
  ['Drawing components',mapping(r.labels,r.owners).map(g=>g.label+' '+ranges(g.ids)).join(' · ')],
  ['Card components',(r.focus||mapping(r.labels,r.owners)).map(g=>g.label+' '+ranges(g.ids)).join(' · ')],
  ['Pack source',sourceName[r.source]],['Selected sequence',r.original],['Pack structure',r.seq],
  ['CJKVI IDS',(r.cjkvi||[]).join(' · ')],['BabelStone IDS',r.ids.map(([k,v])=>v+' ('+k+')').join(' · ')],['Make Me a Hanzi',r.mm],['Stroke mapping',r.status==='art'||r.status==='neither'?'No pack row':r.status==='stop'?'Pack stops here':r.mapReason],
  ['Pack paths',r.paths.map((p,i)=>(i+1)+'→'+(p?.map(k=>k+1).join('.')||'?')).join('  ')],
  ['Unihan kRSUnicode',r.rs],['Unihan kDefinition',r.gloss],['Pinyin',reads('mandarin')],['Jyutping',reads('cantonese')],['Snapshot ID',r.fingerprint.slice(0,16)]];
 return rows.map(([k,v])=>'<dt>'+k+'</dt><dd>'+esc(v||'—')+'</dd>').join('');
}
function stop(){clearInterval(timer);timer=null;if($('play')){$('play').textContent='▶';$('play').setAttribute('aria-label','Play stroke sequence')}}
function paint(active=part){
 if(!$('seek'))return;
 $('seek').value=step;$('number').textContent=step?'Stroke '+step+' / '+r.art.length:'All '+r.art.length+' strokes';
 $('case').querySelectorAll('[data-stroke]').forEach(p=>{
  const i=+p.dataset.stroke;
  p.style.fill=step?(i===step-1?'var(--red)':i<step?'var(--ink)':'var(--dim)'):mode==='previous'&&monochrome?'var(--ink)':p.dataset.color;
  const unchanged=mode==='previous'&&changesOnly&&r.refit&&!r.refit.changed.includes(i);
  p.style.opacity=!step&&unchanged ? .13 : !step&&active>=0&&!p.dataset.group.split(',').includes(String(active)) ? .22 : 1;
 });
 $('case').querySelectorAll('[data-part]').forEach(b=>b.setAttribute('aria-pressed',+b.dataset.part===part));
}
function form(){
 const last=r.history.at(-1);
 const [preferred]=guidance(r);
 $('options').innerHTML=r.choices.map(s=>{
  const label=s==='Keep shipped drawing'?'Keep current drawing':s==='Prefer pack structure'?'Prefer dictionary structure':s==='Prefer pack stroke map'?'Prefer projected stroke map':s;
  return '<li>'+esc(label)+(s===preferred?' <b>· recommended</b>':'')+'</li>';
 }).join('');
 $('decision').hidden=false;$('note').value=last?.note||'';
 $('choice').replaceChildren(...r.choices.map(s=>new Option(s==='Keep shipped drawing'?'Keep current drawing':s==='Prefer pack structure'?'Prefer dictionary structure':s==='Prefer pack stroke map'?'Prefer projected stroke map':s,s)));
 if(last&&r.choices.includes(last.choice))$('choice').value=last.choice;
 $('stamp').textContent=!last?'No personal notes':last.fingerprint.slice(0,16)===r.prior?'Applied · original note preserved':last.fingerprint!==r.fingerprint?'Evidence changed · review again':'Saved · revision '+last.revision;
 $('past').innerHTML=r.history.length?'<details><summary>Review history ('+r.history.length+')</summary>'+[...r.history].reverse().map(x=>'<div class="note"><strong>'+esc(x.choice)+' · '+new Date(x.time).toLocaleString()+'</strong><p>'+esc(x.note)+'</p><small>'+esc(x.fingerprint.slice(0,16))+'</small></div>').join('')+'</details>':'';
}
$('decision').oninput=()=>{dirty=true;$('feedback').textContent=''};
$('decision').onsubmit=async e=>{
 e.preventDefault();if(!r||saving)return;
 const data={c:r.c,note:$('note').value,choice:$('choice').value,revision:r.history.length,fingerprint:r.fingerprint};
 saving=true;for(const x of $('decision').elements)x.disabled=true;
 try{
 const res=await fetch('/decision',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(data)});
 const record=await res.json();if(!res.ok)throw Error(record);
 r.history.push(record);saved[r.c]=r.fingerprint.slice(0,16);dirty=false;form();sidebar();grid();$('feedback').textContent='Saved in decisions.jsonl · '+r.c;
 }catch(err){$('feedback').textContent=err.message}
 finally{saving=false;for(const x of $('decision').elements)x.disabled=false}
};
window.onbeforeunload=e=>{if(dirty||saving){e.preventDefault();e.returnValue=''}};
$('queues').onclick=e=>{const b=e.target.closest('[data-q]');if(b)selectQueue(b.dataset.q)};
$('grid').onclick=e=>{const b=e.target.closest('[data-i]');if(b)navigate(+b.dataset.i)};
$('search').oninput=()=>{if(leave())filter()};
$('filter').onchange=()=>{if(leave())filter()};
$('prev').onclick=()=>navigate(idx-1);$('next').onclick=()=>navigate(idx+1);
$('prevpage').onclick=()=>navigate(idx-idx%pageSize-pageSize);$('nextpage').onclick=()=>navigate(idx-idx%pageSize+pageSize);
$('sources').onclick=()=>$('about').showModal();$('close').onclick=()=>$('about').close();
document.addEventListener('keydown',e=>{
 if(e.target.matches('input,select,textarea')||$('about').open||$('gallery').open||e.altKey||e.metaKey||e.ctrlKey)return;
 if(e.key==='ArrowLeft')navigate(idx-1);if(e.key==='ArrowRight')navigate(idx+1);
});
fetch('/index.json').then(x=>x.json()).then(async data=>{
 rows=data.rows;saved=data.saved;
 const [q,c,view]=decodeURIComponent(location.hash.slice(1)).split('/');
 const selected=Object.hasOwn(queues,q)?q:'attention';
 const item=c&&rows.find(x=>x[0]===c);
 await selectQueue(item&&!match(selected,item)?'all':selected,c);
 if(view==='gallery')$('comparePage')?.click();
}).catch(err=>$('head').textContent=err.message);

// Fetch only the visible page. Opening an overview never discards a note.
let pageRequest;
function comparePage(start){
 pageRequest?.abort();
 pageRequest=new AbortController();
 const {signal}=pageRequest;
 const page=list.slice(start,start+pageSize);
 const surface=$('pairs');
 $('gallery').scrollTop=0;
 history.replaceState(null,'','#'+queue+'/'+encodeURIComponent(page[0][0])+'/gallery');
 $('galleryTitle').textContent=queues[queue][0];
 $('galleryRange').textContent=fmt(start+1)+'–'+fmt(start+page.length)+' of '+fmt(list.length);
 $('galleryBack').disabled=start===0;
 $('galleryNext').disabled=start+page.length>=list.length;
 $('galleryBack').onclick=()=>comparePage(start-pageSize);
 $('galleryNext').onclick=()=>comparePage(start+pageSize);
 const mini=(paths,label)=>'<span><svg aria-hidden="true" viewBox="0 0 1024 1024">'+paths.map(d=>'<path d="'+esc(d)+'"/>').join('')+'</svg>'+label+'</span>';
 surface.replaceChildren(...page.map(([c],offset)=>{
  const item=document.createElement('button');
  item.textContent=c;
  item.disabled=true;
  item.setAttribute('aria-label','Compare '+c);
  item.setAttribute('aria-current',String(start+offset===idx));
  fetch('/record/'+encodeURIComponent(c),{signal}).then(res=>{
   if(!res.ok)throw Error();
   return res.json();
  }).then(row=>{
   item.innerHTML=mini(row.art,'Current')+mini(row.previous,'Before');
   item.disabled=false;
   item.onclick=()=>{
    if(start+offset===idx){$('gallery').close();return}
    if(!leave())return;
    $('gallery').close();openCase(start+offset);
   };
  }).catch(()=>{if(!signal.aborted)item.textContent=c+' · Unavailable'});
  return item;
 }));
}
$('galleryClose').onclick=()=>$('gallery').close();
$('gallery').onclose=()=>{
 pageRequest?.abort();
 if(r&&location.hash.endsWith('/gallery'))history.replaceState(null,'','#'+queue+'/'+encodeURIComponent(r.c));
};
