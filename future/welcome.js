'use strict';
// Reuse the profile, groups and connection choices shown in Settings.
function startWelcome(initial=false){
 if(S.call)return notify('Finish your call before setup.');
 if(S.sheet)closeSheet();
 openView('Welcome',welcomePage,{step:0,initial})
}
const setupTitles=['Welcome to CallPilot','Meet Jarvis','Make it yours','Who can reach you?'];
const setupHints=[
 'Take calls yourself or let Jarvis answer when you’re busy.',
 'Jarvis takes messages and lets you know when a caller needs you.',
 'Choose how Jarvis sounds and what to call you.',
 'Let these people call you directly, even when Jarvis is answering.'
];
function welcomePage(s){
 const step=s.step;
 const progress=setupTitles.map((t,i)=>`<i class="${i<=step?'reached':''}"></i>`).join('');
 const nav=`<header class="wizard-nav">
   ${step||!s.initial?icoButton('prev','Back','previousSetup()','round'):'<span></span>'}
   <div class="setup-track" role="progressbar" aria-label="Set up CallPilot" aria-valuemin="1" aria-valuemax="4" aria-valuenow="${step+1}">${progress}</div>
   ${step===3?'':action(s.initial?'Skip setup':'Close','finishWelcome()')}
 </header>`;
 let picture='',body='',label='Continue',next='advanceWelcome()',later='';
 const r=setupSteps.map(s=>s[3]());
 if(step===0){
   picture=`<div class="intro-mark"><img src="assets/callpilot_logo.png" alt=""></div>`;
   body=section(row('phone','Default phone app',`optionSheet('default')`,r[0]?'CallPilot':'Choose')+
    row('contact','Phone access',`configureDevice('permissions')`,r[1]?'Allowed':'Review','Calls, contacts and microphone'));
   if(!(r[0]&&r[1])){label='Set up calling';next='confirmConnection(0)';later='Set up later'}
 }else if(step===1){
   picture=`<div class="orb-button">${orbMarkup}</div>`;
   body=section(row('spark','Voice and chat',`configureDevice('keys')`,r[2]?'Ready':'Set up')+
    row('wave','Call audio',`configureDevice('pair')`,r[3]?'Ready':'Set up'))+
    `<p class="setup-footnote">${ic('shield',17)} ${prefs.mode?'Current mode · '+esc(modes[prefs.mode][0]):'Jarvis only answers when you ask.'}</p>`;
   if(!(r[2]&&r[3])){label='Connect Jarvis';next='confirmConnection(1)';later='Set up later'}
 }else if(step===2){
   picture=`<button class="orb-button" aria-label="Play chosen voice" onclick="hear(profile().voice)">${orbMarkup}<span class="audition">${ic('play',17)}</span></button>`;
   body=section(row('person','Your name','editName()',prefs.name||'Add')+
    row('wave','Voice','voicePicker()',voiceName())+
    row('smile','Personality','onboardingRole()',profile().name)+
    row('language','Language','langPicker()',languages[profile().lang]));
 }else{
   picture=`<div class="group-art">${ic('people',48)}<span>${ic('phone',19)}</span></div>`;
   const popular=groupNames.map((name,i)=>({i,name,amount:book().filter(c=>groupsOf(c).includes(name)).length}))
    .filter(g=>g.amount||prefs.groups[g.name]?.rule==='Ring directly');
   const count=book().filter(c=>c.policy?.rule==='Ring directly').length;
   body=section(popular.map(({name,i})=>switchRow(name,prefs.groups[name]?.rule==='Ring directly',`pickPriority('group',${i})`)).join('')+
    row('userplus','Choose contacts','priorityPeople()',count?String(count):''),
    'priority-groups')+`<p class="setup-footnote">Individual caller rules take priority.</p>`;
   label='Open Jarvis';next='finishWelcome(true)';later='Start a chat'
 }
 return nav+`<div class="scroll wizard w${step}">
   <div class="welcome-art">${picture}</div>
   <h1>${setupTitles[step]}</h1><p class="setup-copy">${setupHints[step]}</p>
   <div class="welcome-body">${body}</div>
  </div>
  <div class="setup-actions">${primary(label,next)}${later?action(later,step===3?'finishWelcome(true);chat()':'advanceWelcome()'):''}</div>`
}
function confirmConnection(step){
 const audio=step===1;
 const permissions=audio?[
  ['spark','Voice and chat','Talk to Jarvis and get call summaries.'],
  ['wave','Call audio','Let Jarvis hear and respond to callers.']
 ]:[
  ['phone','Default phone app','Use CallPilot for calls and history.'],
  ['people','Contacts','Show names when your phone rings.'],
  ['mic','Microphone','Speak on calls and talk to Jarvis.']
 ];
 const rows=permissions.map(([i,t,d])=>`<div class="line"><span class="mark">${ic(i)}</span><span class="line-label">${t}<small>${d}</small></span></div>`).join('');
 sheet(audio?'Connect Jarvis':'Set up calling',section(rows)+
   caption(audio?'This preview simulates the connection. Your microphone stays off.':'This preview simulates permissions. Your phone settings stay the same.'),
   '',primary('Allow in preview',`enableConnection(${step})`))
}
function enableConnection(step){
 if(step===0){
  prefs.options.default='CallPilot';
  Object.assign(prefs.switches,{phoneAccess:true,contactsAccess:true,audioAccess:true})
 }else Object.assign(prefs.switches,{gemini:true,pair:true});
 advanceWelcome()
}
function advanceWelcome(){
 if(here().step>=3)return finishWelcome(true);
 here().step++;refresh()
}
function previousSetup(){
 if(!here().step)return finishWelcome();
 here().step--;draw()
}
function finishWelcome(open=false){
 const s=here();prefs.welcomeDone=true;save();
 if(s.initial||open)setTab('Jarvis');else popView()
}
function onboardingRole(){
 sheet('Personality',section(prefs.profiles.map(({name,style},i)=>choice(name,prefs.active===i,`prefs.active=${i};refresh()`,style)).join('')))
}
function pickPriority(type,i){
 const group=type==='group';
 const rule=group?(prefs.groups[groupNames[i]]||={}):(contacts[i].policy||={});
 if(rule.rule==='Ring directly'){
  rule.rule=rule.previousRule||'';delete rule.previousRule
 }else{
  rule.previousRule=rule.rule||'';rule.rule='Ring directly'
 }
 save();
 if(group)draw(true);
 else priorityPeople($('priority-search').value)
}
function priorityPeople(q=''){
 sheet('Choose contacts',searchBox('priority-search','Search contacts','findPriority(this.value)',q)+
   '<div id="priority-choices"></div>','',primary('Done','draw(true)'));
 findPriority(q)
}
function findPriority(q){
 const entries=book().filter(c=>matches(c,q)).map(c=>switchRow(c.name,c.policy?.rule==='Ring directly',`pickPriority('contact',${contacts.indexOf(c)})`)).join('');
 $('priority-choices').innerHTML=entries?section(entries):caption('No contacts found.')
}
