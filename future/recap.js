'use strict';
// Only the caller's and the assistant's spoken lines can enter call history.
const spokenLines=item=>(item.transcript||item.messages||[]).filter(m=>m.by==='caller'||m.by==='jarvis');
function populateExample(){
 const c=calls.find(c=>c.sample&&c.name==='Aisha Khan'&&c.time==='Today, 10:24 AM'&&c.jarvis);
 const example=c||{type:'Incoming',time:'Today, 10:24 AM',name:'Aisha Khan',number:samplePeople.aisha[1],sample:true,jarvis:true,urgent:true};
 if(!example.transcript)Object.assign(example,{
   duration:'00:42',summary:'Aisha moved your meeting to the library. She’d like you to confirm before 4 pm.',
   callback:true,notes:['Meet on the second floor.','Bring the project report.'],
   transcript:[
    {by:'jarvis',text:'Hi, this is Jarvis. How can I help?'},
    {by:'caller',text:'We’ve moved our meeting to the library, on the second floor.'},
    {by:'jarvis',text:'Got it. Is there anything else I should pass on?'},
    {by:'caller',text:'Please bring the project report. Can you ask for a call back before 4 pm?'},
    {by:'jarvis',text:'Of course. I’ll pass that on.'}
   ]
 });
 return example
}
const exampleRecap=populateExample();
function sampleRecap(){
 return calls.includes(exampleRecap)?exampleRecap:clone(exampleRecap)
}
function logParty(p){
 if(!p||p.completed)return;
 p.completed=true;recordEnd(p);
 if(p.kind==='self')return;
 if(p.members){for(const m of p.members)logParty(m);return}
 const result={
   name:p.name,number:p.number||p.name,time:'Today, '+fmtTime(Date.now()),
   type:p.incoming?'Incoming':'Outgoing',duration:elapsed(p.since),
   sample:!!(p.sample||lookup(p.name)?.sample),jarvis:!!p.assisted
 };
 if(result.jarvis){
  const transcript=spokenLines(p),who=isNumber(p.name)?'The caller':p.name.split(' ')[0];
  const said=transcript.filter(m=>m.by==='caller').map(m=>m.text);
  const appointment=said.some(t=>t.includes('10:30 in the morning'));
  const callback=!!p.urgent||!p.takenBack&&said.some(t=>t.includes('call me back'));
  let summary=said.at(-1)||'No message was left.';
  if(p.task)summary=who+' answered. Jarvis has no confirmed outcome yet.';
  if(appointment)summary=who+' confirmed tomorrow’s appointment at 10:30 am.';
  if(p.request)summary=who+' asked to speak to you before the train leaves.'+(p.takenBack?' You took over the call.':'');
  Object.assign(result,{summary,transcript,callback,urgent:!!p.urgent,notes:appointment?['Bring a photo ID.']:[]})
 }
 calls.unshift(result);save();return result
}
function removeRecord(i){
 const deleted=calls.splice(i,1)[0];
 while(here()?.item===deleted&&deleted)S.stack.pop();
 refresh()
}
function openRecap(item){
 if(S.sheet)closeSheet();
 if(here()?.page==='Recap'&&here().item===item)return draw();
 openView('Recap',recapPage,{item})
}
function recapMore(){
 const i=calls.indexOf(here().item);
 if(i>=0)return recentActions(i);
 sheet('Call options',section(row('person','Contact details','openRecapContact()')+row('copy','Copy number','copyValue(here().item.number)')))
}
function openRecapContact(){
 const c=here().item,i=contacts.indexOf(lookup(c.number));
 if(i<0)editContact(-1,c.number);else contactCard(i)
}
function recapPage({item:c}){
 const lines=spokenLines(c),notes=c.notes||[],outgoing=c.type==='Outgoing',attention=c.urgent||c.callback;
 const state=outgoing?'Jarvis called':'Jarvis answered';
 const done=attention?`<div class="next-call ${c.done?'finished':''}">
   <span>${ic(c.done?'check':'bell',17)} ${c.done?'Follow-up complete':'Call back requested'}</span>
   ${action(c.done?'Undo':'Mark done','here().item.done=!here().item.done;refresh()')}
 </div>`:'';
 const noteRows=notes.map((n,i)=>`<button class="saved-note" onclick="editCallNote(${i})">${ic('note',18)}<span>${esc(n)}</span>${chev()}</button>`).join('');
 return subPage('Call details',`<div class="recap">
  <button class="who-called" onclick="openRecapContact()">${avatar(c.name)}
   <span><b>${esc(c.name)}</b><small>${esc(c.time)}${c.duration?' · '+esc(c.duration):''}</small></span>${chev()}
  </button>
  <article class="summary-block">
   <div class="summary-label">${littleOrb()}${state}</div>
   <p>${esc(c.summary||'No message was left.')}</p>${done}
  </article>
  ${heading('Saved notes',action('Add','editCallNote()','plus'))}
  ${section(noteRows||row('note','Add a note','editCallNote()'))}
  ${heading('Conversation')}
  ${section(row('message','Transcript','viewTranscript(here().item)',lines.length?lines.length+' messages':'Empty'))}
 </div>`,icoButton('more','Call options','recapMore()','round ellipsis'),
 `<div class="recap-actions">${primary('Call back','startPhone(here().item.number)','phone')}${primary('Call for me','ask(here().item.name)','spark','soft')}</div>`)
}
function editCallNote(i=-1){
 const c=here().item;S.callNote={index:i,text:c.notes?.[i]||''};
 sheet(i<0?'Add note':'Edit note',area('Call note',S.callNote.text,'S.callNote.text=this.value','Add a detail from this call')+
 (i>=0?action('Delete note','here().item.notes.splice(S.callNote.index,1);refresh()','bin','centre danger'):''),
 '',primary('Save','commitCallNote()'))
}
function commitCallNote(){
 const v=S.callNote.text.trim();if(!v)return notify('Write a note first.');
 const notes=here().item.notes||=[];
 if(S.callNote.index<0)notes.push(v);else notes[S.callNote.index]=v;
 refresh()
}
function viewTranscript(item){openView('Transcript',transcriptPage,{item})}
function transcriptText(c){return spokenLines(c).map(m=>(m.by==='caller'?c.name:'Jarvis')+' · '+m.text).join('\n\n')}
function transcriptPage({item:c}){
 const lines=spokenLines(c);
 return subPage('Transcript',
  `<div class="log-id">${avatar(c.name)}<span><b>${esc(c.name)}</b><small>${esc(c.time)}${c.duration?' · '+esc(c.duration):''}</small></span></div>`+
  (lines.length?`<section aria-label="Call transcript" class="spoken-log">${lines.map(m=>transcriptRow(m,c)).join('')}</section>`:
   blank('message','No transcript','No spoken conversation was saved for this call.')),
  lines.length?icoButton('copy','Copy transcript','copyValue(transcriptText(here().item))','round'):'',
  primary('Call back','startPhone(here().item.number)','phone'))
}
