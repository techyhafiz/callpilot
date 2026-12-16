const contacts=[{name:'Aisha Khan',number:'+91 98765 43210',group:'Family',favorite:true},{name:'Rohan Patil',number:'+91 98765 12345',group:'Friends',favorite:true},{name:'Aman Shaikh',number:'+91 99887 76655',group:'College',favorite:false},{name:'Priya Sharma',number:'+91 98765 40000',group:'Friends',favorite:false}];const calls=[{name:'Aisha Khan',number:'+91 98765 43210',type:'Incoming',time:'Today, 10:24 AM'}, {name:'Rohan Patil',number:'+91 98765 12345',type:'Missed',time:'Today, 9:15 AM'}, {name:'Aman Shaikh',number:'+91 99887 76655',type:'Outgoing',time:'Yesterday, 6:32 PM'}];

const voices = [
  ['Calm','Charon'], ['Friendly','Puck'], ['Gentle','Aoede'], ['Bright','Kore'],
  ['Deep','Fenrir'], ['Expressive','Leda'], ['Direct','Orus'], ['Smooth','Zephyr']
];
const profiles=[
  {name:'Jarvis',voice:0,lang:0,style:'Poised with you, friendly with callers.'},
  {name:'Friday',voice:2,lang:0,style:'Warm and considerate.'},
  {name:'Executive',voice:3,lang:1,style:'Professional and concise.'},
  {name:'Chill Buddy',voice:1,lang:0,style:'Relaxed and conversational.'}
];
const languages=['Hindi / Hinglish','English','Automatic'];
const groupNames=['Family','Friends','College','Faculties','Work','Relatives','Unknown callers'];
const modes=[
  ['Off','power','Jarvis answers only when you ask.'],
  ['Busy','busy','Takes messages. Only urgent calls reach you.'],
  ['Driving','car','Keeps calls brief. Urgent calls only.'],
  ['Sleeping','moon','Speaks softly. Only emergencies wake you.'],
  ['Exam','edit','No interruptions, even for emergencies.'],
  ['Lecture','school','Says you’re in class. Emergencies only.']
];
const storeKey='callpilot-design-v4';
const prefs={
  active:0,profiles,mode:0,until:0,upcoming:[],rules:[],aliases:[],words:[],memory:[],
  groups:{},options:{},switches:{fav:true,inbox:true,mode:true},blocked:[],name:'',speed:{}
};
let returningVisitor=false;
try{
  const saved=localStorage.getItem(storeKey);returningVisitor=!!saved;
  Object.assign(prefs,JSON.parse(saved||'{}'));
  if(!returningVisitor)prefs.welcomeDone=false;
}catch{}
prefs.switches.tap??=true;
const profile=()=>prefs.profiles[prefs.active];
const voiceName=()=>voices[profile().voice][0];
const save=()=>{try{localStorage.setItem(storeKey,JSON.stringify(prefs))}catch{notify("Storage full. Your latest changes are temporary.")}};
const S={tab:'Jarvis',previous:'Jarvis',page:'',query:'',search:'',group:'All',filter:'All',digits:'',sample:true,
         messages:[],draft:null,sheet:null,settingsBack:'',lastFocus:null};
const ic=(name,size=22)=>I(name,size);
const icoButton=(icon,label,fn,cls='')=>`<button type="button" class="ic ${cls}" aria-label="${esc(label)}" onclick="${fn}">${ic(icon,22)}</button>`;
const chev=()=>`<span class="chev">${ic('chevron',17)}</span>`;
const check=()=>`<span class="tick">${ic('check',21)}</span>`;
const section=(body,cls='')=>`<div class="group ${cls}">${body}</div>`;
const heading=(title,action='')=>`<div class="group-head"><h2>${esc(title)}</h2>${action}</div>`;
const caption=(text)=>`<p class="caption">${esc(text)}</p>`;
const row=(icon,label,action,value='',extra='',cls='')=>`<button class="line ${cls}" onclick="${action}">
  ${icon?`<span class="mark">${ic(icon)}</span>`:''}<span class="line-label">${esc(label)}${extra?`<small>${esc(extra)}</small>`:''}</span>
  ${value?`<span class="line-value">${esc(value)}</span>`:''}${chev()}</button>`;
const choice=(label,on,fn,sub='',icon='')=>`<button class="line choice ${on?'active':''}" aria-pressed="${on}" onclick="${fn}">
  ${icon?`<span class="mark">${ic(icon)}</span>`:''}<span class="line-label">${esc(label)}${sub?`<small>${esc(sub)}</small>`:''}</span>${on?check():''}</button>`;
const primary=(title,fn,icon='',cls='')=>`<button class="btn wide ${cls}" onclick="${fn}">${icon?ic(icon):''}${esc(title)}</button>`;
const chip=(title,on,fn)=>`<button class="chip ${on?'selected':''}" aria-pressed="${on}" onclick="${fn}">${esc(title)}</button>`;
const gear=()=>icoButton('settings','Settings',`openSettings()`,'round');
const searchBox=(name,placeholder,fn,val='')=>`<label class="searchbar">${ic('search',20)}<input type="search" id="${name}" aria-label="${placeholder}" placeholder="${placeholder}" autocomplete="off" value="${esc(val)}" oninput="${fn}"></label>`;
const fmtTime=ms=>new Date(ms).toLocaleTimeString('en-US',{hour:'numeric',minute:'2-digit',hour12:prefs.options.clock!=='24-hour'});
const when=ms=>(new Date(ms).toDateString()===new Date().toDateString()?'Today':new Date(ms).toLocaleDateString('en-GB',{day:'numeric',month:'short'}))+' · '+fmtTime(ms);
function localTime(ms=Date.now()+3600000){const d=new Date(ms);return new Date(d.getTime()-d.getTimezoneOffset()*60000).toISOString().slice(0,16)}
let noticeTimer;
function notify(msg){
  clearTimeout(noticeTimer); $('live').textContent=msg;
  noticeTimer=setTimeout(()=>$('live').textContent='',3100);
}
function setTab(tab){
  if(tab==='Keypad')return dial();
  S.stack=[];S.find=false;S.tab=tab; S.query='';S.page='';S.search='';S.sheet=null;
  S.settingsBack='';S.group='All';S.filter='All';S.digits='';
  draw();
}
function draw(keepScroll=false){
  if(S.ring)return renderRing();
  if(S.call?.handoff)return renderHandoff();
  if(S.call && !S.call.minimized)return drawOngoing();
  drawCallReturn();
  const offset=keepScroll?document.querySelector('.scroll')?.scrollTop:0;
  if(S.stack.length){
    if(S.sheet)closeSheet();
    $('nav').hidden=true;
    const p=here();
    $('phone').dataset.page=p.page;
    $('screen').innerHTML=p.render(p);
    const box=document.querySelector('.scroll');
    if(box)box.scrollTop=p.page==='Chat'?box.scrollHeight:offset||0;
    return
  }
  $('phone').dataset.page=S.tab;
  $('screen').innerHTML= S.tab==='Settings'?settingsPage():S.tab==='Jarvis'?jarvis():phonePage();
  $('nav').hidden=S.tab==='Settings';
  $('nav').innerHTML=['Home','Contacts','Keypad','Jarvis'].map((tab,i)=>`<button onclick="setTab('${tab}')" ${S.tab===tab?'aria-current="page"':''}>
    ${ic(['home','people','dial','spark'][i],25)}${tab}</button>`).join('');
  if(offset)document.querySelector('.scroll').scrollTop=offset;
  if($('modal').innerHTML)closeSheet();
}
function refresh(){save();draw(true)}
let sampleAudio=null;
function stopAudio(){
  if(sampleAudio){sampleAudio.pause();sampleAudio=null}
  document.querySelectorAll('[data-play]').forEach(b=>{
    b.classList.remove('playing');b.innerHTML=ic('play',16);b.setAttribute('aria-pressed','false');
  });
  $('phone').classList.remove('speaking');
}
function hear(i,b){
  const stop=b?.classList.contains('playing');stopAudio();if(stop)return;
  const a=new Audio('assets/voices/'+voices[i][0].toLowerCase()+'.mp3');
  sampleAudio=a;
  if(b){b.classList.add('playing');b.innerHTML=ic('stop',16);b.setAttribute('aria-pressed','true')}
  $('phone').classList.add('speaking');
  a.onended=()=>{if(a===sampleAudio)stopAudio()};
  a.play().catch(()=>{if(sampleAudio===a){stopAudio();notify('Audio unavailable. Try again.')}});
}
function sheet(title,content,cls='',footer=''){
  if(!S.sheet)S.lastFocus=document.activeElement;
  S.sheet=title;stopAudio();
  $('live').textContent='';
  for(const el of [$('screen'),$('nav'),$('floating'),$('call-return')])el.inert=true;
  $('modal').innerHTML=`<div class="shade" onclick="if(event.target===this)closeSheet()">
    <section class="sheet ${cls}" role="dialog" aria-modal="true" aria-labelledby="sheet-title" tabindex="-1">
    <div class="handle"></div>
    <div class="sheet-head"><h2 id="sheet-title">${esc(title)}</h2>${icoButton('close','Close','closeSheet()','dismiss')}</div>
    <div class="sheet-scroll">${content}</div>${footer?`<div class="foot">${footer}</div>`:''}</section></div>`;
  $('modal').querySelector('.sheet').focus({preventScroll:true});
}
function closeSheet(){
  stopAudio(); S.sheet=null;
  for(const el of [$('screen'),$('nav'),$('floating'),$('call-return')])el.inert=false;
  $('modal').innerHTML='';if(S.ring)resumeCountdown();if(S.lastFocus?.isConnected)S.lastFocus.focus({preventScroll:true});
  S.lastFocus=null;
}
function confirmAction(title,detail,fn,button='Confirm'){
  sheet(title,caption(detail)+primary(button,fn)+primary('Cancel','closeSheet()','','plain'))
}
document.addEventListener('keydown',e=>{
  if(e.key==='Escape'){if(S.sheet)closeSheet();else if(S.ring||S.call?.handoff)return;else if(here()?.page==='Welcome')return previousSetup();else if(S.call&&!S.call.minimized)minimizeCall();else if(here()?.page==='Editor')leaveEdit();else if(S.stack.length)popView();else if(S.tab==='Settings')settingsBack()}
});
document.addEventListener('DOMContentLoaded',()=>{
  $('sample-toggle').addEventListener('change',e=>{S.sample=e.target.checked;S.messages=[];if(S.sheet)closeSheet();setTab(S.tab)});
  runSchedule();
  if(!launchJourney()){
    if(prefs.switches.launch){S.tab="Home";dial()}else draw()
  }
  setInterval(runSchedule,10000);
});
