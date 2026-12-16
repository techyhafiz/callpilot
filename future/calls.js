'use strict';
function contactList(id){
  return `<datalist id="${id}">${book().filter(c=>c.number).map(c=>`<option value="${esc(c.name)}">${esc(c.number)}</option>`).join('')}</datalist>`
}
function ask(to='',later=false,task='',edit=null){
  S.editPlan=edit;
  sheet('Call for me',`<form id="ask-form" onsubmit="event.preventDefault();reviewCall()">
    <label class="field-label">Who should Jarvis call?<input class="field" autocomplete="off" id="who" placeholder="Contact or phone number" list="recipients" required maxlength="72" value="${esc(to)}"></label>${contactList('recipients')}
    <label class="field-label">What should Jarvis do?<textarea class="field" id="objective" placeholder="Confirm my appointment for tomorrow" required maxlength="500">${esc(task)}</textarea></label>
    <div class="segment" ${edit?'hidden':''}>${[false,true].map(l=>`<button type="button" onclick="switchCallTime(${l})" aria-pressed="${later===l}" class="chip ${later===l?'selected':''}">${l?'Schedule':'Now'}</button>`).join('')}</div>
    <label class="field-label" id="later-field" ${later?'':'hidden'}>Date and time<input class="field" type="datetime-local" id="call-time" min="${localTime(Date.now())}" value="${localTime(edit?.time)}" ${later?'required':'disabled'}></label>
    <button class="btn wide" id="call-button">${edit?'Save changes':later?'Schedule call':'Review call'}</button>
  </form>`);
}
function switchCallTime(later){
  $('later-field').hidden=!later;$('call-time').disabled=!later;$('call-time').required=later;$('call-button').textContent=later?'Schedule call':'Review call';
  $('ask-form').querySelectorAll('.chip').forEach((el,i)=>{el.classList.toggle('selected',i===+later);el.setAttribute('aria-pressed',String(i===+later))});
}
function reviewCall(){
  const name=$('who').value.trim(),task=$('objective').value.trim();
  if(!name||!task)return notify('Enter a contact and a task.');
  if(!$('call-time').disabled){
    const time=Date.parse($('call-time').value);
    if(!(time>Date.now()))return notify('Choose a future time.');
    return addPlan({kind:'call',time,name,task},S.editPlan);
  }
  S.callDraft={name,task};
  sheet('Call '+name+'?',caption(task)+caption('Preview only. No phone call will be placed.')+primary('Preview call','previewCall(S.callDraft.name,S.callDraft.task)','phone')+primary('Edit',`ask(S.callDraft.name,false,S.callDraft.task)`,'','plain'))
}

function phonePage(){
 const people=S.tab==='Contacts',show=people||S.find;
 return `<div class="scroll phone-page"><header class="app-head"><h1>${people?'Contacts':'Calls'}</h1><div class="section-actions">${people?icoButton('plus','New contact','editContact()','round'):icoButton(show?'close':'search',show?'Close search':'Search calls','toggleSearch()','round')}${gear()}</div></header>
 ${show?searchBox('directory-search',people?'Search contacts or groups':'Search calls and contacts','filterList(this.value)',S.query):''}<div id="phone-list">${people?contactsBody():homeBody()}</div></div>`
}
function toggleSearch(){S.find=!S.find;S.query='';draw();$('directory-search')?.focus()}
function filterList(q){S.query=q;$('phone-list').innerHTML=S.tab==='Contacts'?contactsBody():homeBody()}
function favourites(people){
 const list=book().filter(c=>c.favorite);
 if(!list.length&&!people)return '';
 return heading('Favourites',action('Manage','manageFavourites()'))+`<div class="stars">${list.map(c=>`<button onclick="${people?'contactCard':'callContact'}(${contacts.indexOf(c)})" aria-label="${people?'Open':'Call'} ${esc(c.name)}">${avatar(c.name,c)}<span>${esc(c.name.split(' ')[0])}</span></button>`).join('')}<button aria-label="Add favourite" onclick="addFavourite()"><span class="face addface">${ic('plus',25)}</span><span>Add</span></button></div>`
}
function manageFavourites(){
 sheet('Favourites',section(book().filter(c=>c.favorite).map(c=>personLine(c,`contactCard(${contacts.indexOf(c)})`,'',icoButton('minus','Remove '+c.name,`contacts[${contacts.indexOf(c)}].favorite=false;refresh();manageFavourites()`,'danger'))).join('')+row('plus','Add favourite','addFavourite()')),'',primary('Done','closeSheet()'))
}
function addFavourite(){choosePerson('Add favourite',i=>{contacts[i].favorite=true;refresh()},c=>!c.favorite)}
const callFilters=['All','Missed','Jarvis','Incoming','Outgoing','Declined'];
function filterCalls(){sheet('Show calls',section(callFilters.map((v,i)=>choice(v,v===S.filter,`S.filter=callFilters[${i}];refresh()`)).join('')))}
function homeBody(){
 const list=historyRows(),q=S.query.trim();
 let intro='';
 if(!S.find){
  const urgent=list.find(c=>c.urgent&&!c.done);
  if(prefs.switches.inbox&&urgent){
   const i=calls.indexOf(urgent);
   intro=`<article class="urgent"><button class="urgent-open" onclick="recentCall(${i})">${littleOrb()}<span><b>Urgent message</b><strong>${esc(urgent.name)}</strong><span>${esc(urgent.summary)}</span></span>${chev()}</button>
   <div class="urgent-acts"><button class="btn" onclick="startPhone(calls[${i}].number)">${ic('phone',17)} Call back</button>${action('Mark done',`completeItem(${i})`,'check')}</div></article>`
  }
  intro+=reminderCards();
  const next=prefs.upcoming[0];
  if(prefs.switches.inbox&&next)intro+=heading('Coming up')+section(row('calendar',planTitle(next),'upcoming()','',when(next.time)));
  if(prefs.switches.fav)intro+=favourites(false)
 }else if(q){
  const hits=book().filter(c=>matches(c,q));if(hits.length)intro=heading('Contacts')+section(hits.slice(0,3).map(directoryLine).join(''))
 }
 const items=[];
 for(const c of list){
   if(S.filter!=='All'&&!(S.filter==='Jarvis'?c.jarvis:c.type===S.filter))continue;
   if(q&&!contains(c.name+' '+c.number+' '+(c.summary||''),q)&&!(digitsOf(q)&&digitsOf(c.number).includes(digitsOf(q))))continue;
   const p=items.at(-1);
   if(!c.jarvis&&!p?.c.jarvis&&prefs.switches.history&&p?.c.number===c.number&&p.c.type===c.type&&p.c.time.split(',')[0]===c.time.split(',')[0])p.count++;
   else items.push({c,count:1})
 }
 return intro+heading('Recent calls',action(S.filter,'filterCalls()','filter'))+(items.length?section(items.map(({c,count})=>recentRow(c,count)).join('')):blank('history',q?'No matching calls':S.filter==='All'?'No calls yet':'No '+S.filter.toLowerCase()+' calls',q?'Try another name or number.':'Your calls will appear here.',S.filter!=='All'?action('Show all calls',"S.filter='All';draw()"):''))
}
function completeItem(i){
 calls[i].done=true;refresh();notify('Marked done');
 $('live').insertAdjacentHTML('beforeend',` <button onclick="calls[${i}].done=false;refresh();$('live').textContent=''">Undo</button>`)
}
function recentRow(c,count=1){
 const i=calls.indexOf(c),miss=['Missed','Declined'].includes(c.type),out=c.type==='Outgoing',icon=c.jarvis?'spark':miss?'missed':out?'arrowUp':'incoming';
 const [day,time]=c.time.split(', ');
 return `<div class="entry recent-row"><button class="entry-main" onclick="recentCall(${i})">${avatar(c.name)}<span class="entry-text ${miss?'danger':''}">${esc(c.name)}${count>1?' ('+count+')':''}<small>${ic(icon,15)} ${c.jarvis?(out?'Jarvis called':'Jarvis answered'):esc(c.type)}</small></span><time>${esc(day==='Today'?time:day)}</time></button>${icoButton('phone','Call '+c.name,`startPhone(calls[${i}].number)`,'callbutton')}</div>`
}
function recentCall(i){
 if(calls[i]?.jarvis)return openRecap(calls[i]);
 return recentActions(i)
}
function recentActions(i){
 const c=calls[i],p=lookup(c.number),j=contacts.indexOf(p);
 sheet(c.name,caption(displayNum(c.number)+' · '+c.time)+(c.summary?`<div class="message-note">${ic('spark',19)} ${esc(c.summary)}</div>`:'')+
 communication(`startPhone(calls[${i}].number)`,`calls[${i}].name`)+section((c.urgent&&!c.done?row('check','Mark done',`completeItem(${i})`):'')+
 row(p?'person':'userplus',p?'Contact details':'Save to contacts',p?`contactCard(${j})`:`editContact(-1,calls[${i}].number)`)+
 row('history','Call history',`contactHistory(calls[${i}].number)`)+row('dial','Show on keypad',`dial(calls[${i}].number)`)+
 row('copy','Copy number',`copyValue(calls[${i}].number)`)+row('shield',isBlocked(c.number)?'Unblock number':'Block number',`blockNumber(calls[${i}].number)`)+
 row('bin','Delete call',`confirmAction('Delete call?','Remove this call from your history?','removeRecord(${i})','Delete')`,'','','danger')))
}
function communication(callFn,who){return `<div class="quick">${quick('phone','Call',callFn)}${quick('message','Message',`sendPreview(${who})`)}${quick('spark','Call for me',`ask(${who})`)}</div>`}
function contactHistory(n){
 const list=historyRows().filter(r=>same(r.number,n));sheet('Call history',list.length?section(list.map(r=>recentRow(r)).join('')):caption('No calls with this number yet.'))
}
const isBlocked=n=>prefs.blocked.some(v=>same(n,v));
function blockNumber(n){
 if(isBlocked(n))prefs.blocked=prefs.blocked.filter(v=>!same(n,v));else prefs.blocked.push(n);
 refresh();notify(isBlocked(n)?'Number blocked.':'Number unblocked.')
}
function startPhone(n){
 if(!n)return notify('Enter a number.');
 S.toCall=n;
 if(prefs.options.sim==='Ask every time')return sheet('Call with',section(['SIM 1','SIM 2'].map(s=>row('sim',s,`S.lastSIM='${s}';confirmDial()`)).join('')));
 S.lastSIM=prefs.options.sim||'SIM 1';confirmDial()
}
function confirmDial(){
 if(prefs.switches.confirm)return confirmAction('Call '+(lookup(S.toCall)?.name||S.toCall)+'?',S.lastSIM+' · Call preview','previewCall(S.toCall)','Call');
 previewCall(S.toCall)
}
function sendPreview(name,channel='Message',text=''){
 if(!text&&S.draftText?.name===name&&S.draftText.channel===channel)text=S.draftText.text;
 S.outgoing={name,channel,text};
 sheet(channel+' · '+name,area('Message',text,'S.outgoing.text=this.value','Write a message')+caption('Preview only. Nothing will be sent.'),'',primary('Save draft',`if(S.outgoing.text.trim()){S.draftText=S.outgoing;closeSheet();notify('Draft saved.')}else notify('Write a message first.')`,'note'))
}
const keypadKeys='123456789*0#'.split(''),letters=['','ABC','DEF','GHI','JKL','MNO','PQRS','TUV','WXYZ','','+',''];
const t9=name=>name.toUpperCase().replace(/[^A-Z]/g,'').split('').map(ch=>letters.findIndex(t=>t.includes(ch))+1).join('');
function dial(n=''){S.digits=n;openView('Keypad',keypadPage)}
const hold=n=>`onpointerdown="holdKey('${n}')" onpointerup="clearTimeout(S.hold)" onpointercancel="clearTimeout(S.hold)" onpointerleave="clearTimeout(S.hold)" oncontextmenu="event.preventDefault()"`;
function keypadPage(){
 return topBar('Keypad',action('Speed dial','speedDial()','flash'))+
 `<div class="scroll dialer"><div id="match-list">${matchRows()}</div><div class="dial-controls">
 <div class="number-box">${icoButton('userplus','Save number','editContact(-1,S.digits)')}<input id="digit" type="tel" aria-label="Phone number" placeholder="Enter number" maxlength="32" value="${esc(S.digits)}" oninput="setNumber(this.value)"><button class="ic" aria-label="Delete digit" ${hold('del')} onclick="keyPress('del')">${ic('backspace')}</button></div>
 <div class="digit-grid">${keypadKeys.map((n,i)=>`<button class="dial-key" aria-label="${n}" ${hold(n)} onclick="keyPress('${n}')">${n}<small>${letters[i]||'&nbsp;'}</small></button>`).join('')}</div>
 <div class="dial-end">${icoButton('sim','Choose SIM',`optionSheet('sim')`,'round')}<button class="btn" onclick="startPhone(S.digits)">${ic('phone',21)} Call</button>${icoButton('spark','Call for me','ask(S.digits)','round')}</div></div></div>`
}
function matchRows(){
 const q=digitsOf(S.digits);
 S.matches=book().filter(c=>c.number).flatMap(c=>numbers(c).map(p=>({c,n:p.number}))).filter(({c,n})=>q?digitsOf(n).includes(q)||t9(c.name).includes(q):!S.digits&&c.favorite);
 const list=S.matches.map(({c,n},i)=>{
   const idx=q?t9(c.name).indexOf(q):-1;let j=0;
   const name=idx<0?'':c.name.split('').map(ch=>/[a-z]/i.test(ch)&&j++>=idx&&j<=idx+q.length?`<mark>${esc(ch)}</mark>`:esc(ch)).join('');
   return personLine(c,`setNumber(S.matches[${i}].n)`,displayNum(n),icoButton('phone','Call '+c.name,`startPhone(S.matches[${i}].n)`,'callbutton'),name)
 }).join('');
 return list?heading(q?'Matches':'Favourites')+section(list):`<div class="dial-hint">${S.digits?action('Save number','editContact(-1,S.digits)','userplus'):'Type a name or a phone number'}</div>`
}
function setNumber(v){
 S.digits=v.replace(/[^\d+*#,;() -]/g,'').slice(0,32);$('digit').value=S.digits;
 $('digit').style.fontSize=S.digits.length>15?'1.1rem':S.digits.length>10?'1.45rem':'';
 $('match-list').innerHTML=matchRows();$('match-list').scrollTop=0
}
function holdKey(n){
 clearTimeout(S.hold);S.heldKey=null;S.hold=setTimeout(()=>{
   if(n==='*'||n==='#')return;S.heldKey=n;
   if(n==='del')setNumber('');else if(n==='0')setNumber(S.digits+'+');
   else if(n==='1')startPhone('Voicemail');else if(prefs.speed[n])startPhone(prefs.speed[n]);else assignNumber(+n)
 },550)
}
function keyPress(n){
 if(S.heldKey===n){S.heldKey=null;return}
 if(n!=='del'&&prefs.switches.haptics)navigator.vibrate?.(12);
 if(n!=='del'&&prefs.switches.beep&&window.AudioContext){
  const ctx=S.tones||=new AudioContext(),tone=ctx.createOscillator(),g=ctx.createGain();
  g.gain.value=.04;tone.frequency.value=440+keypadKeys.indexOf(n)*42;tone.connect(g).connect(ctx.destination);tone.start();tone.stop(ctx.currentTime+.075)
 }
 setNumber(n==='del'?S.digits.slice(0,-1):S.digits+n)
}
function speedDial(){
 openView('Speed',()=>subPage('Speed dial',caption('Hold a key on the keypad to call someone.')+section(Array.from({length:8},(_,i)=>{
  const n=i+2,c=lookup(prefs.speed[n]);
  return `<button class="line speed-slot" onclick="assignNumber(${n})"><span class="mark">${n}</span><span class="line-label">${esc(c?.name||prefs.speed[n]||'Assign contact')}</span>${c?avatar(c.name):ic('plus',19)}</button>`
 }).join(''))+caption('Hold 1 for voicemail or 0 for +.')))
}
function assignNumber(n){
 S.assign=prefs.speed[n]||'';
 sheet('Speed dial '+n,section(row('person','Choose contact',`pickSpeed(${n})`)+field('Number',S.assign,'S.assign=this.value','Enter number','tel')+(prefs.speed[n]?row('minus','Unassign',`delete prefs.speed[${n}];refresh()`,'','','danger'):'')),'',primary('Save',`saveSpeed(${n},S.assign)`))
}
function pickSpeed(n){choosePerson('Choose contact',i=>saveSpeed(n,contacts[i].number),c=>!!c.number)}
function saveSpeed(n,v){if(digitsOf(v).length<3)return notify('Enter a phone number.');prefs.speed[n]=v;refresh();notify('Hold '+n+' to call '+(lookup(v)?.name||v)+'.')}
