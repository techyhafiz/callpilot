'use strict';
// The preview toolbar supplies events that would normally arrive from Android Telecom.
const previews=[
 ['incoming','Incoming call','incoming'],['auto','Automatic answer','mode'],
 ['waiting','Call waiting','swap'],['urgent','Urgent handover','bell'],
 ['summary','Jarvis call details','note'],['setup','First-time setup','spark'],['jarvis','Jarvis','home']
];
window.addEventListener('hashchange',()=>{
 const key=location.hash.slice(1);
 if(previews.some(([id])=>id===key))showPreview(key)
});
const samplePeople={
 aisha:['Aisha Khan','+91 98765 43210'],priya:['Priya Sharma','+91 98765 40000'],
 rohan:['Rohan Patil','+91 98765 12345'],kabir:['Kabir Mehta','+91 98765 09876']
};
function exampleParty(key){
 const [name,num]=samplePeople[key],contact=lookup(name);
 return {...party(name),name,number:contact?.number||num,sim:'SIM 1',sample:true}
}
function launchJourney(){
 $('show-screens').insertAdjacentHTML('beforeend',ic('down',16));
 const key=location.hash.slice(1);
 if(previews.some(([id])=>key===id)){showPreview(key);return true}
 if(prefs.welcomeDone===false||!returningVisitor){startWelcome(true);return true}
 return false
}
function showScreens(){
 if(S.ring)stopCountdown();
 sheet('Preview screens',section(previews.map(([k,t,i])=>row(i,t,`showPreview('${k}')`)).join(''))+
 caption('Sample calls and permissions stay in this preview.'))
}
function clearRing(){
 const r=S.ring;
 if(r)clearInterval(r.ticker);
 S.ring=null;return r
}
function showPreview(k){
 clearRing();if(S.sheet)closeSheet();
 stopAudio();
 // Use a current call when demonstrating a second caller or urgent intervention.
 const current=S.call?.primary;
 if((k==='waiting'||k==='incoming')&&current?.kind==='manual'&&!current.members&&!S.call.held){
  S.call.minimized=false;S.call.keypad=false;return startRing(current.name==='Rohan Patil'?'kabir':'rohan',true)
 }
 if(k==='urgent'&&current?.kind==='jarvis')return requestHandoff();
 if(S.call)clearInterval(S.call.ticker);
 S.call=null;S.stack=[];S.page='';S.search='';S.query='';S.find=false;S.filter='All';
 S.tab=k==='jarvis'||k==='setup'?'Jarvis':'Home';
 if(k==='setup')return startWelcome(true);
 if(k==='summary')return openRecap(sampleRecap());
 if(k==='incoming'||k==='auto')return startRing(k==='auto'?'kabir':'aisha',false,k==='auto');
 if(k==='waiting'){
  const p=exampleParty('aisha');p.since-=132000;beginCall(p);return startRing('rohan',true)
 }
 if(k==='urgent'){
  const p=exampleParty('priya');p.kind='jarvis';p.incoming=true;p.since-=43000;
  p.messages=[{by:'jarvis',text:'Hi, this is Jarvis. How can I help?'}];
  beginCall(p);return requestHandoff()
 }
 draw()
}
function ringPolicy(p,mode){
 if(!mode)return '';
 const contact=lookup(p.name);
 for(const rule of [contact?.policy,prefs.groups[contact&&groupsOf(contact)[0]||'Unknown callers']]){
  if(!rule)continue;
  const byMode=rule.byMode?.[mode],v=byMode&&byMode!=='Same as above'?byMode:rule.rule;
  if(v)return v
 }
 return 'Use mode'
}
function startRing(key,waiting=false,autoDemo=false){
 const p=exampleParty(key);
 p.incoming=true;
 const mode=autoDemo?1:prefs.mode,rule=ringPolicy(p,mode);
 if(!autoDemo&&isBlocked(p.number)){draw();return notify('Blocked caller · '+p.name)}
 const automatic=!waiting&&mode>0&&(autoDemo||rule!=='Ring directly');
 S.ring={p,waiting,mode,rule,remaining:automatic?3:0};
 renderRing();resumeCountdown()
}
function stopCountdown(){
 const r=S.ring;if(!r)return;
 clearInterval(r.ticker);r.ticker=null
}
function resumeCountdown(){
 const r=S.ring;
 if(!r||!r.remaining||r.ticker||S.sheet)return;
 r.ticker=setInterval(()=>{
  if(S.ring!==r){clearInterval(r.ticker);return}
  if(S.sheet||document.hidden)return;
  if(--r.remaining===0)return answerRing(true);
  if($('answer-in'))$('answer-in').textContent=r.remaining+'s'
 },1000)
}
function cancelAuto(){
 stopCountdown();S.ring.remaining=0;renderRing()
}
const audioGlyph=()=>'<span class="levels" aria-hidden="true"><i></i><i></i><i></i><i></i><i></i></span>';
function stagePage(page,content){
 if(S.sheet)closeSheet();
 $('nav').hidden=true;$('call-return').hidden=true;$('floating').innerHTML='';
 $('live').textContent='';$('phone').dataset.page=page;
 $('screen').innerHTML=content
}
function ringPortrait(p){
 const c=lookup(p.name);
 return `<div class="ring-portrait">
  <div class="ring-halo ${c?.color||'mint'}" aria-hidden="true"><div class="ring-avatar">${callerIcon(p)}</div></div>
  <h1>${esc(p.name)}</h1>
  <p>${esc(displayNum(p.number))}</p>
 </div>`
}
function ringButton(icon,label,fn,sty){
 return `<button class="ring-action ${sty}" onclick="${fn}"><span>${ic(icon,32)}</span>${esc(label)}</button>`
}
function renderRing(){
 const r=S.ring,{p,waiting,remaining}=r,active=S.call?.primary;
 if(waiting){
  const first=active.name.split(' ')[0];
  return stagePage('Waiting',`<section class="ring-page waiting-page" aria-label="Call waiting">
    <div class="live-line">${avatar(active.name)}<div><strong>${esc(active.name)}</strong><small>On this call</small></div>
    <span class="call-status">${audioGlyph()}${elapsedView(active.since)}</span></div>
    <div class="waiting-person"><div class="ring-tag">${ic('incoming',18)} Call waiting</div>${ringPortrait(p)}</div>
    <div class="waiting-decide"><p>Answering puts ${esc(first)} on hold.</p>
     ${primary('Hold & answer','answerRing(false)','phone','answer-now')}
     ${primary('Decline','declineRing()','hang','decline-now')}
    </div></section>`)
 }
 const mode=esc(modes[r.mode][0]),swipe=prefs.switches.tap===false;
 const alternate=remaining?`<div class="auto-answer">${littleOrb()}<div><b>Jarvis answers in <span id="answer-in">${remaining}s</span></b><small>${mode} mode</small></div>${action('Cancel','cancelAuto()')}</div>`:
 `<button class="let-jarvis" onclick="answerRing(true)">${littleOrb()}Let Jarvis answer</button>`;
 const decline=ringButton('hang','Decline','declineRing()','deny'),answer=ringButton('phone','Answer','answerRing(false)','pick-up');
 stagePage('Incoming',`<section class="ring-page" aria-label="Incoming call">
    <div class="ring-tag">${ic('incoming',18)} Incoming call <i></i> ${esc(p.sim)}</div>
    <div class="ring-focus">${ringPortrait(p)}</div>
    <div class="ring-controls">
      <div class="ring-tools">${action('Message','quickDecline()','message')}${action('Remind me','remindCaller()','bell')}</div>
      ${alternate}
      ${swipe?swipeTrack():`<div class="answer-pair">${decline}${answer}</div>`}
    </div>
  </section>`);
 if(swipe)wireSwipe()
}
function swipeTrack(){
 return `<div class="slide-pair"><div class="swipe-bar" id="swipe-bar">
  <span class="to-left">${ic('hang',26)}</span>${ic('prev',18)}
  <div id="swipe-grip" role="slider" aria-label="Slide left to decline or right to answer" tabindex="0" aria-valuemin="-1" aria-valuemax="1" aria-valuenow="0">${ic('phone',28)}</div>
  ${ic('chevron',18)}<span class="to-right">${ic('phone',25)}</span></div>
  <div class="slide-hint"><b>Decline</b><span>Slide to choose</span><b>Answer</b></div></div>`
}
function wireSwipe(){
 const grip=$('swipe-grip'),bar=$('swipe-bar');let start,ratio=0;
 grip.onkeydown=e=>{if(e.key==='ArrowLeft')declineRing();if(e.key==='ArrowRight')answerRing(false)};
 grip.onpointerdown=e=>{start=e.clientX;grip.setPointerCapture(e.pointerId);stopCountdown()};
 grip.onpointermove=e=>{
  if(start==null)return;
  const reach=(bar.offsetWidth-grip.offsetWidth-16)/2;
  ratio=Math.max(-1,Math.min(1,(e.clientX-start)/reach));
  grip.style.transform=`translateX(${ratio*reach}px)`;grip.style.color=ratio<0?'var(--red)':'var(--teal)'
 };
 grip.onpointercancel=()=>{start=null;ratio=0;grip.style.transform='';grip.style.color='';resumeCountdown()};
 grip.onpointerup=()=>{if(ratio<-.62)declineRing();else if(ratio>.62)answerRing(false);else grip.onpointercancel()}
}
function answerRing(auto){
 const r=clearRing();if(!r)return;
 const p=r.p;p.since=Date.now();S.lastSIM=p.sim;
 if(r.waiting)return addParty(p);
 p.kind=auto?'jarvis':'manual';
 if(auto&&r.rule==='Take a message')p.messages=[{by:'jarvis',text:'Hi, this is Jarvis. May I take a message?'},{by:'caller',text:'Could you ask them to call me back this afternoon?'}];
 beginCall(p)
}
function declineRing(reply='',minutes=0){
 const r=clearRing();if(!r)return;
 const {p}=r;
 if(S.sheet)closeSheet();
 const item={name:p.name,number:p.number,time:'Today, '+fmtTime(Date.now()),sample:p.sample,type:'Declined'};
 if(reply)item.summary='Reply · '+reply;
 if(minutes)item.remindAt=Date.now()+minutes*60000;
 calls.unshift(item);save();draw();
 if(reply)notify('Call declined · Reply simulated');
 if(minutes)notify('Reminder set for '+fmtTime(item.remindAt))
}
const quickTexts=['Can’t talk right now. I’ll call you back.','I’m in a meeting. Call you in a bit.','On my way. Please text me if urgent.','Can you message me instead?'];
function quickDecline(){
 stopCountdown();
 sheet('Decline with message',section(quickTexts.map((t,i)=>row('message',t,`declineRing(quickTexts[${i}])`,'','','no-chev')).join(''))+
 `<form class="compose custom-text" onsubmit="event.preventDefault();const v=$('custom-reply').value.trim();if(v)declineRing(v)">
 <input placeholder="Write a reply" aria-label="Custom reply" autocomplete="off" maxlength="240" required id="custom-reply">
 <button class="ic send" aria-label="Decline and reply">${ic('send',19)}</button></form>`)
}
function remindCaller(){
 stopCountdown();
 sheet('Remind me to call back',caption('Decline the call from '+S.ring.p.name+' and remind me in CallPilot.')+
 section([15,30,60].map(m=>row('clock',m===60?'In 1 hour':'In '+m+' minutes',`declineRing('',${m})`,fmtTime(Date.now()+m*60000))).join('')))
}
function reminderCards(){
 return historyRows().filter(c=>c.remindAt&&!c.done).sort((a,b)=>a.remindAt-b.remindAt).map(c=>{
   const i=calls.indexOf(c);
   return `<div class="reminder-row">${ic('bell',20)}<span><b>Call ${esc(c.name)}</b><small>${c.remindAt<=Date.now()?'Due now':esc(when(c.remindAt))}</small></span>
   ${icoButton('phone','Call back '+c.name,`startPhone(calls[${i}].number)`,'round')}${icoButton('check','Mark reminder done',`completeItem(${i})`)}</div>`
 }).join('')
}
function checkReminders(now){
 let due=false;
 for(const c of historyRows()){
  if(c.remindAt&&c.remindAt<=now&&!c.done&&!c.alerted){due=true;c.alerted=true;notify('Call back '+c.name)}
 }
 return due
}


function requestHandoff(){
 const c=S.call,p=c.primary;
 c.minimized=false;c.keypad=false;
 p.request='The train is leaving in five minutes. Can you put me through?';
 if(p.messages.at(-1)?.text!==p.request)p.messages.push({by:'caller',text:p.request});
 c.handoff=true;renderHandoff()
}
function renderHandoff(){
 const p=S.call.primary;
 stagePage('Handoff',`<section class="ring-page handoff-page" aria-label="Urgent handover">
   <div class="handoff-head"><span>${ic('bell',18)} Urgent request</span><span class="call-status">${audioGlyph()}${elapsedView(p.since)}</span></div>
   <div class="handoff-focus">
    ${ringPortrait(p)}
    <div class="request-note">
     <div>${ic('message',19)} ${esc(isNumber(p.name)?'Caller':p.name.split(' ')[0])} just said</div>
     <blockquote>“${esc(p.request)}”</blockquote>
    </div>
   </div>
   <div class="handoff-choice">
    <span>${littleOrb()} Jarvis is still on the call</span>
    ${primary('Take over','resolveHandoff(true)','phone','answer-now')}
    ${primary('Keep Jarvis on the call','resolveHandoff(false)','','keep-jarvis')}
   </div>
 </section>`)
}
function resolveHandoff(take){
 const c=S.call,p=c.primary;c.handoff=false;
 if(take){p.urgent=false;return takeBack()}
 p.urgent=true;
 p.messages.push({by:'jarvis',text:'I’ll pass that on right away. Is there anything else?'});
 drawOngoing()
}
