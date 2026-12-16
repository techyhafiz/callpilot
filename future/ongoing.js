'use strict';
// The preview stores the call session in memory. It never opens a real dialer or records audio.
Object.assign(svgPaths,{
  hang:'M2 15.8v-2.2c0-1 .5-1.9 1.4-2.4a17.7 17.7 0 0 1 17.2 0c.9.5 1.4 1.4 1.4 2.4v2.2c0 .9-.8 1.5-1.6 1.3l-3.7-1.2a1.6 1.6 0 0 1-1-1.5v-1.9a15.8 15.8 0 0 0-7.4 0v1.9a1.6 1.6 0 0 1-1 1.5l-3.7 1.2c-.8.2-1.6-.4-1.6-1.3Z',
  unmic:'m3 3 18 18M9 5a3 3 0 0 1 6 0v6m-6-2v3a3 3 0 0 0 4.7 2.5M5 10v2a7 7 0 0 0 11.8 5M19 10v2a7 7 0 0 1-.2 1.9M12 19v3',
  speaker:'M3 9h4l5-4v14l-5-4H3Z M16 8a5.7 5.7 0 0 1 0 8m3-11a9.9 9.9 0 0 1 0 14',
  bt:'m6 6 12 11-6 5V2l6 5L6 18',
  addcall:'M19 14.7a1.8 1.8 0 0 1 1.5 1.7v3.1a1.9 1.9 0 0 1-2 1.7A18 18 0 0 1 2.8 5.5a1.9 1.9 0 0 1 1.7-2h3.1A1.8 1.8 0 0 1 9.3 5l.6 3.3a1.8 1.8 0 0 1-.5 1.5l-1.5 1.5a13 13 0 0 0 4.8 4.8l1.5-1.5a1.8 1.8 0 0 1 1.5-.5l3.3.6ZM18 2v8m-4-4h8',
  more:'M5 12h.01M12 12h.01M19 12h.01',
  pads:'M6 5h.01M12 5h.01M18 5h.01M6 11.5h.01M12 11.5h.01M18 11.5h.01M6 18h.01M12 18h.01M18 18h.01',
  rec:'M12 2.5a9.5 9.5 0 1 0 0 19 9.5 9.5 0 0 0 0-19ZM12 8a4 4 0 1 1 0 8 4 4 0 1 1 0-8Z',
  lock:'M7 10V7a5 5 0 1 1 10 0v3M6 10h12q2 0 2 2v7q0 2-2 2H6q-2 0-2-2v-7q0-2 2-2ZM12 14v3',
  cc:'M4 4h16a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2ZM10 10a2.7 2.7 0 1 0 0 4m8-4a2.7 2.7 0 1 0 0 4',
  swap:'M7 20V4L3 8m14-4v16l4-4',
  merge:'M5 21v-4l7-7 7 7v4M12 10V3m-4 4 4-4 4 4',
  receipt:'M5 4h14v17l-3.5-2-3.5 2-3.5-2L5 21Zm4 5h6m-6 4h4'
});
const contactDisplay=party=>party.members?'Group call':party.name;
const timeSeconds=ts=>Math.max(0,Math.floor((Date.now()-ts)/1000));
const elapsed=ts=>{
  const total=timeSeconds(ts),hh=Math.floor(total/3600),mm=Math.floor(total/60)%60,ss=total%60;
  return [hh||null,mm,ss].filter(n=>n!==null).map(n=>String(n).padStart(2,'0')).join(':');
};
const elapsedView=ts=>`<time class="call-timer" data-since="${ts}">${elapsed(ts)}</time>`;
const isNumber=v=>/^[\d+() *#-]+$/.test(v);
function party(name,kind='manual',task=''){
  const value=String(name).trim(),c=lookup(value);
  return {name:c?c.name:value,number:c?(isNumber(value)?value:c.number):(isNumber(value)?value:''),kind,task,
          since:Date.now(),held:false,mute:false,recording:0,digits:'',captions:false,
          messages:[],draft:'',members:null};
}
function previewCall(name,task){
  // Manual calls, delegated calls and direct conversations with Jarvis share the same controls.
  if(S.call){
    S.call.minimized=false;
    if(S.call.primary.kind==='manual'&&task===undefined&&S.call.primary.name!==name&&!S.call.held&&!S.call.primary.members){
      const other=party(name);
      if(other.name!==S.call.primary.name){drawOngoing();return addParty(other)}
    }
    return drawOngoing()
  }
  const kind=task===undefined?'manual':'jarvis';
  beginCall(party(name,kind,task));
}
function talk(){
  if(S.call)return restoreCall();
  const role=S.tryRole||profile();S.tryRole=null;
  beginCall({...party(role.name||'Jarvis','self'),role});hear(role.voice);
}
function beginCall(primary){
  const scroll=document.querySelector('.scroll')?.scrollTop||0;
  if(S.sheet)closeSheet();
  S.call={primary,scroll,held:null,minimized:false,output:'Phone',keypad:false};
  if(primary.kind==='jarvis')seedTranscript(primary);
  S.call.ticker=setInterval(()=>{
    document.querySelectorAll('[data-since]').forEach(node=>{
      const value=elapsed(Number(node.dataset.since));
      if(node.textContent!==value)node.textContent=value
    })
  },500);
  drawOngoing()
}
function drawCallReturn(){
  const host=$('call-return'),c=S.call;
  host.hidden=!c?.minimized;
  host.innerHTML=c?.minimized?`<button onclick="restoreCall()">${ic('phone',16)}<span>Return to ${esc(contactDisplay(c.primary))}</span>${elapsedView(c.primary.since)}</button>`:'';
}
function minimizeCall(){
  if(!S.call)return;
  if(S.call.keypad){S.call.keypad=false;return drawOngoing()}
  S.call.minimized=true;
  draw();
  const page=document.querySelector('.scroll');if(page)page.scrollTop=S.call.scroll;
}
function restoreCall(){S.call.minimized=false;drawOngoing()}
function endCall(){
  if(!S.call||S.ring||S.call.handoff)return;
  const completed=logParty(S.call.primary);
  if(S.call.held){
    S.call.primary=S.call.held;S.call.primary.held=false;S.call.held=null;
    S.call.keypad=false;return drawOngoing()
  }
  clearInterval(S.call.ticker);const scroll=S.call.scroll;
  S.call=null;stopAudio();
  if(completed?.jarvis)return openRecap(completed);
  draw();
  const page=document.querySelector('.scroll');if(page)page.scrollTop=scroll;
}
function callHeader(p){
  const state=p.held?'On hold':p.mute&&p.kind!=='jarvis'?'Muted':'';
  return `<header class="call-head">
    ${icoButton('down',S.call.keypad?'Hide keypad':'Minimise call','minimizeCall()','glass')}
    <div class="call-status ${state?'quiet':''}">${state?`${ic(p.held?'pause':'unmic',17)} ${state} ·`:'<span class="levels" aria-hidden="true"><i></i><i></i><i></i><i></i><i></i></span>'} ${elapsedView(p.since)}</div>
    ${icoButton('more','More call options','callOptions()','glass ellipsis')}
  </header>`;
}
function drawOngoing(){
  if(S.ring)return renderRing();
  if(S.call.handoff)return renderHandoff();
  const call=S.call,p=call.primary;
  if(S.sheet)closeSheet();
  drawCallReturn();$('nav').hidden=true;$('floating').innerHTML='';
  $('live').textContent='';$('phone').dataset.page='Ongoing';
  const view=call.keypad?'keypad':p.kind;
  let scene=call.keypad?keypadScene(p):view==='manual'?manualScene(p):view==='self'?selfScene(p):jarvisScene(p);
  const wall=p.kind==='manual'&&lookup(p.name)?.wall;
  $('phone').classList.toggle('custom-wall',!!wall);
  if(wall)$('phone').style.setProperty('--wall',`url("${wall}")`);
  $('screen').innerHTML=`<section class="in-call ${view}" aria-label="Ongoing call">${callHeader(p)}${scene}</section>`;
  const log=$('transcript');if(log)log.scrollTop=log.scrollHeight;
}
function hangup(){
  return `<button class="hangup" aria-label="End call" onclick="endCall()">${ic('hang',35)}</button>`;
}
function callControl(icon,label,fn,active,style=''){
  return `<button class="control ${style}" ${typeof active==='boolean'?`aria-pressed="${active}"`:''} onclick="${fn}">
    <span class="control-icon">${ic(icon,27)}</span><span>${esc(label)}</span></button>`;
}
function callerIcon(p){
  const img=lookup(p.name)?.photo;if(!p.members&&img)return `<img src="${esc(img)}" alt="">`;
  if(p.members||isNumber(p.name))return ic(p.members?'people':'person',46);
  const parts=p.name.split(/\s+/);
  return esc((parts[0][0]+(parts.length>1?parts.at(-1)[0]:'')).toUpperCase());
}
function contactStage(p,compact){
  const active=prefs.switches.heartbeat!==false&&!p.mute&&!p.held;
  let sub=p.members?p.members.map(m=>m.name).join(' & '):'Mobile · '+(p.sim||S.lastSIM||'SIM 1');
  return `<div class="caller-stage ${compact?'compact':''}">
    <div class="call-avatar ${active?'with-rings':''}" aria-hidden="true">${callerIcon(p)}</div>
    <div class="caller-type"><h1>${esc(contactDisplay(p))}</h1>
    ${p.recording?`<button class="rec-running" onclick="toggleRecording()" aria-label="Stop recording"> <span></span> Recording ${elapsedView(p.recording)}</button>`:
    `<div class="call-sub">${esc(sub)}</div>`}</div>
  </div>`;
}
function muteControl(p){return callControl(p.mute?'unmic':'mic',p.mute?'Unmute':'Mute',`toggleCallFlag('mute')`,p.mute)}
function speakerControl(){
  const route=S.call.output;
  return callControl(route==='Bluetooth'?'bt':'speaker',route==='Bluetooth'?'Bluetooth':'Speaker','toggleSpeaker()',route!=='Phone')
}
function manualScene(p){
  const held=S.call.held,group=p.members;
  const extra=!!(p.captions||held||group);
  const add=held?callControl('swap','Swap','swapCalls()'):group?callControl('people','Manage','manageCalls()'):callControl('addcall','Add call','addCall()');
  const hold=held?callControl('merge','Merge','mergeCalls()'):callControl(p.held?'play':'pause',p.held?'Resume':'Hold',`toggleCallFlag('held')`,p.held,'hold');
  const record=callControl(p.recording?'stop':'rec',p.recording?'Stop':'Record','toggleRecording()',!!p.recording,'rec-control');
  const assist=held||group?'':`<button class="let-jarvis" onclick="handToJarvis()" ${p.held?'disabled':''}>
    <span class="mini-orb" aria-hidden="true">${orbMarkup}</span>Let Jarvis take over</button>`;
  return `<div class="caller-center ${extra?'with-extra':''}">
    ${contactStage(p,extra)}
    ${held?`<button class="held-party" onclick="manageCalls()">${ic('pause',18)}<span>${esc(held.name)} · On hold</span>${chev()}</button>`:''}
    ${p.captions?captionPanel(p):''}
    ${assist}
  </div>
  <div class="call-bottom">
    <div class="controls">
      ${muteControl(p)}
      ${callControl('pads','Keypad','S.call.keypad=true;drawOngoing()',undefined,'keypad-action')}
      ${speakerControl()}
      ${add}${hold}${record}
    </div>
    ${hangup()}
  </div>`;
}
function toggleCallFlag(key){
  const p=S.call.primary;p[key]=!p[key];drawOngoing()
}
function toggleSpeaker(){
  S.call.output=S.call.output==='Phone'?'Speaker':'Phone';drawOngoing()
}
function recordEnd(p){
  if(!p.recording)return;
  (prefs.recordLog||=[]).unshift({name:p.name,time:p.recording,duration:elapsed(p.recording)});p.recording=0;save()
}
function toggleRecording(){
  const p=S.call.primary;
  if(p.recording)recordEnd(p);else p.recording=Date.now();drawOngoing();
}
function captionPanel(p){
  const words=p.messages.filter(m=>m.by==='caller').at(-1)?.text||'Hi, I’m calling about tomorrow’s appointment.';
  return `<div class="cc-panel"><div>${ic('cc',19)} Live captions ${icoButton('close','Hide captions',`toggleCallFlag('captions')`)}</div>
       <p>${esc(p.held?'Call on hold':words)}</p></div>`
}
function callOptions(){
  const p=S.call.primary,manual=p.kind==='manual';
  const extra=manual?`<button role="switch" aria-checked="${p.captions}" class="line" onclick="S.call.keypad=false;toggleCallFlag('captions')"><span class="mark">${ic('cc')}</span><span class="line-label">Live captions</span><span class="switch"></span></button>`:'';
  sheet('Call options',(p.number&&p.number!==p.name?caption(p.name+' · '+p.number):'')+
    section(row('speaker','Audio output','outputMenu()',S.call.output)+extra+
      (S.call.held||p.members?row('people','Manage calls','manageCalls()'):'')+
      (p.kind==='jarvis'?row('lock','Private instructions','guideMenu()'):'')+
      (p.kind==='self'?row('wave','Replay greeting','closeSheet();hear(S.call.primary.role.voice)',voices[p.role.voice][0]):'')))
}
function outputMenu(){
  const routes=['Phone','Speaker','Bluetooth'];
  sheet('Audio output',section(routes.map((r,i)=>choice(r,r===S.call.output,`S.call.output='${r}';drawOngoing()`,'',['phone','speaker','bt'][i])).join('')))
}
function keypadScene(p){
  const keys=['1','2','3','4','5','6','7','8','9','*','0','#'],letters=['','ABC','DEF','GHI','JKL','MNO','PQRS','TUV','WXYZ','','+',''];
  return `<div class="in-keypad">
    <h2>${esc(contactDisplay(p))}</h2>
    <div class="digits-row"><output id="dtmf" aria-label="Keypad digits">${esc(p.digits)}</output>${icoButton('backspace','Clear displayed digits',`dtmfInput('')`)}</div>
    <div class="keys">${keys.map((n,i)=>`<button class="key" onclick="dtmfInput('${n}')" aria-label="${n}">${n}<small>${letters[i]||'&nbsp;'}</small></button>`).join('')}</div>
    </div><div class="keypad-footer">${hangup()}<button class="text-btn" onclick="minimizeCall()">Hide</button></div>`;
}
function dtmfInput(key){
  const p=S.call.primary;p.digits=key?(p.digits+key).slice(-32):'';
  $('dtmf').textContent=p.digits;$('dtmf').scrollLeft=$('dtmf').scrollWidth;
}
document.addEventListener('keydown',e=>{
  if(!S.call?.keypad||S.call.minimized||S.sheet)return;
  if(/^[\d*#]$/.test(e.key))dtmfInput(e.key);
  if(e.key==='Backspace')dtmfInput('');
});


function addCall(){
  const others=book().length?book().filter(c=>c.number).map(c=>c.number===S.call.primary.number?'':row('person',c.name,`addParty(party(contacts[${contacts.indexOf(c)}].name))`)).join(''):'';
  sheet('Add call',caption('Your current call will go on hold.')+
    `<form class="compose add-number" onsubmit="event.preventDefault();addNumber()">
     <input id="additional-number" required placeholder="Phone number" aria-label="Phone number" type="tel" maxlength="22">
     <button class="ic send" aria-label="Add number">${ic('phone',18)}</button>
    </form>`+(others?heading('Contacts')+section(others):''));
}
function addNumber(){
  const val=$('additional-number').value.trim();
  if(!isNumber(val)||val.replace(/\D/g,'').length<3)return notify('Enter a phone number.');
  addParty(party(val));
}
function addParty(other){
  const c=S.call;
  if(other.name===c.primary.name)return notify('Already on this call.');
  c.held=c.primary;c.held.held=true;c.primary=other;
  c.keypad=false;drawOngoing();
}
function swapCalls(){
  const c=S.call;
  [c.primary,c.held]=[c.held,c.primary];c.held.held=true;c.primary.held=false;c.keypad=false;
  drawOngoing();
}
function mergeCalls(){
  const c=S.call,group=party('Group call');
  group.members=[c.primary,c.held];group.since=Math.min(...group.members.map(m=>m.since));
  group.mute=c.primary.mute;group.captions=c.primary.captions;group.recording=c.primary.recording;
  group.members.forEach(m=>{m.held=false;m.recording=0});
  c.primary=group;c.held=null;c.keypad=false;drawOngoing()
}
function dropLine(i){
  const c=S.call;
  if(c.primary.members){
    const keep=c.primary.members[1-i];
    keep.mute=c.primary.mute;keep.recording=c.primary.recording;
    c.primary=keep;
  }else if(i===0)return endCall();
  else {logParty(c.held);c.held=null}
  c.keypad=false;drawOngoing();
}
function manageCalls(){
  const c=S.call,parties=c.primary.members||[c.primary,c.held];
  sheet(c.held?'Manage calls':'Group call',section(parties.map((m,i)=>`<div class="line">${avatar(m.name)}
    <span class="line-label">${esc(m.name)}<small>${m.held?'On hold':'Connected'}</small></span>
    <button class="text-btn end-party" onclick="dropLine(${i})" aria-label="End call with ${esc(m.name)}">End</button></div>`).join(''))+
    (c.held?`<div class="two">${primary('Swap','swapCalls()','swap','soft')}${primary('Merge','mergeCalls()','merge')}</div>`:''));
}
function seedTranscript(p){
  p.assisted=true;
  if(p.messages.length)return;
  const c=lookup(p.name),g=prefs.groups[c?.group||'Unknown callers'];
  const role=prefs.profiles.find(r=>r.name===(c?.policy?.persona||g?.persona))||profile();
  const hello=c?.policy?.greeting||g?.greeting||role.greeting;
  if(p.task){
    p.messages.push({by:'private',text:p.task},{by:'jarvis',text:hello||(prefs.name?'Hi, this is '+role.name+'. I’m calling on behalf of '+prefs.name+'.':'Hi, this is '+role.name+', a virtual assistant. Is now a good time?')},
       {by:'caller',text:'Hi, how can I help?'});
  }else{
    p.messages.push(
      {by:'jarvis',text:hello||'Hi, this is '+role.name+'. How can I help?'},
      {by:'caller',text:'I’m calling to confirm tomorrow’s appointment.'},
      {by:'jarvis',text:'What time should I pass on?'},
      {by:'caller',text:'10:30 in the morning. Please bring a photo ID.'}
    );
  }
}
function handToJarvis(){
  const p=S.call.primary;
  if(p.held||S.call.held||p.members)return;
  p.kind='jarvis';seedTranscript(p);drawOngoing()
}
function takeBack(){
  const p=S.call.primary;p.takenBack=true;p.urgent=false;p.kind='manual';p.mute=false;p.held=false;
  drawOngoing()
}
const briefPrompts=['Take a message','Call back later','More formal','Switch to Hindi','Switch to English','Ask to repeat digits','Wrap up now'];
function guideMenu(){
  sheet('Guide Jarvis',section(briefPrompts.map((t,i)=>row('',t,`sendGuidance(briefPrompts[${i}])`)).join('')))
}
function sendGuidance(text){
  const p=S.call.primary,clean=text.trim();if(!clean)return;
  p.messages.push({by:'private',text:clean});p.draft='';
  const i=briefPrompts.indexOf(clean);
  const followUp=['What message would you like me to pass on?',
    'I’ll ask them to call you back shortly.','Certainly. Is there anything else I can help you with?',
    'जी, और कुछ बताना चाहेंगे?', 'Of course. Is there anything else?', 'Could you repeat those numbers slowly, please?',
    'Thanks for calling. Have a good day.'][i];
  if(followUp)p.messages.push({by:'jarvis',text:followUp});
  drawOngoing();
  if(i===6){
    const last=p.messages.length;
    setTimeout(()=>{if(S.call?.primary===p&&!S.call.handoff&&!S.ring&&p.kind==='jarvis'&&p.messages.length===last)endCall()},2300);
  }
}
function transcriptRow(m,p){
  const privateLine=m.by==='private';
  const caller=isNumber(p.name)?'Caller':p.name.split(' ')[0];
  return `<div class="transcript-item ${m.by}">
    <div class="byline">${m.by==='jarvis'?ic('spark',16)+'Jarvis':privateLine?ic('lock',15)+'Only Jarvis can see this':esc(caller)}</div>
    <p>${esc(m.text)}</p></div>`;
}
function jarvisScene(p){
  return `<div class="assisted-header">
    <div class="call-avatar">${callerIcon(p)}</div>
    <div class="caller-type"><h1>${esc(p.name)}</h1>
      <div class="call-sub">${ic('unmic',16)} Your mic is off</div>
    </div>
    ${p.recording?`<button class="rec-running" onclick="toggleRecording()" aria-label="Stop recording"><span></span>${elapsedView(p.recording)}</button>`:''}
    </div>
    <div class="assisting"><span class="mini-orb">${orbMarkup}</span><strong>Jarvis is handling the call</strong></div>
    <section id="transcript" aria-label="Live transcript" role="log">${p.messages.map(m=>transcriptRow(m,p)).join('')}</section>
    <div class="guide">
      <div class="prompts">${briefPrompts.slice(0,2).map((t,i)=>`<button onclick="sendGuidance(briefPrompts[${i}])">${t}</button>`).join('')}${icoButton('more','More instructions','guideMenu()','ellipsis')}</div>
      <form class="compose guide-box" onsubmit="event.preventDefault();sendGuidance($('guide-in').value)">
        ${ic('lock',19)}<input id="guide-in" aria-label="Guide Jarvis privately" placeholder="Guide Jarvis privately" maxlength="300" autocomplete="off" oninput="S.call.primary.draft=this.value" value="${esc(p.draft)}">
        <button class="ic send" aria-label="Send privately">${ic('send',18)}</button>
      </form>
    </div>
    <div class="takeover">${primary('Take over','takeBack()','phone')}${hangup()}</div>`;
}
function selfScene(p){
  return `<div class="caller-center self-center">
    <button class="orb-button" aria-label="Hear greeting" onclick="hear(S.call.primary.role.voice)">${orbMarkup}</button>
    <h1>${esc(p.name)}</h1><p class="call-sub">${esc(voices[p.role.voice][0])} voice</p>
    <p class="self-greeting">${esc(p.role.greeting||'Hi, this is '+p.name+'. How can I help you today?')}</p>
    </div>
    <div class="call-bottom"><div class="controls">${muteControl(p)}${callControl('message','Chat','chat()')}${speakerControl()}</div>${hangup()}</div>`;
}

