'use strict';
function runSchedule(){
 const now=Date.now();let changed=checkReminders(now);
 while(prefs.upcoming.length&&prefs.upcoming[0].time<=now){
  const p=prefs.upcoming.shift();changed=true;
  if(p.kind==='mode'){prefs.mode=p.id;prefs.until=p.duration?p.time+p.duration*60000:0;prefs.revert=p.revert||0}
  else if(now-p.time<60000)notify('Scheduled call due · '+p.name)
 }
 if(prefs.until&&now>=prefs.until){prefs.mode=prefs.revert||0;prefs.until=prefs.revert=0;changed=true}
 if(changed){save();if(!S.sheet)draw(true)}
}
const durationLabel=m=>m?(m>=60?Math.floor(m/60)+' hr'+(m%60?' '+m%60+' min':''):m+' min'):'Until turned off';
const planTitle=p=>p.kind==='mode'?modes[p.id][0]+' mode':'Call '+p.name;
function addPlan(item,edit){
 if(edit)prefs.upcoming=prefs.upcoming.filter(p=>p!==edit);
 prefs.upcoming.push(item);prefs.upcoming.sort((a,b)=>a.time-b.time);refresh();notify((edit?'Updated':'Scheduled')+' · '+when(item.time))
}
function upcoming(){if(here()?.page==='Schedule')return draw();openView('Schedule',schedulePage)}
function schedulePage(){
 const active=prefs.mode?section(row(modes[prefs.mode][1],modes[prefs.mode][0]+' mode','modePicker()','On',prefs.until?'Until '+fmtTime(prefs.until):'Until turned off','highlight')):'';
 const actions=`<div class="plan-actions">${quick('outgoing','Schedule a call','ask(undefined,true)')}${quick('mode','Schedule a mode','planMode()')}</div>`;
 let day='',body='';
 prefs.upcoming.forEach((p,i)=>{
  const label=when(p.time).split(' · ')[0];if(label!==day){day=label;body+=heading(day)}
  body+=`<button class="plan-row" onclick="reviewPlan(${i})"><span class="plan-icon">${p.kind==='call'?avatar(p.name):ic(modes[p.id][1],23)}</span><span class="line-label"><b>${fmtTime(p.time)}</b>${esc(planTitle(p))}<small>${p.kind==='mode'?durationLabel(p.duration)+(p.duration?' · Then '+modes[p.revert||0][0].toLowerCase():''):esc(p.task)}</small></span>${chev()}</button>`
 });
 return subPage('Schedule',actions+active+(body||blank('calendar','Nothing scheduled','Plan a call for Jarvis or set a time to switch answering modes.')))
}
function reviewPlan(i){
 const p=prefs.upcoming[i];S.plan=p;sheet(planTitle(p),caption(when(p.time)+(p.kind==='mode'?' · '+durationLabel(p.duration):''))+
 (p.task?`<p class="brief-preview">${esc(p.task)}</p>`:'')+section(row('edit','Edit schedule',p.kind==='mode'?'modeDuration(S.plan.id,S.plan.duration,true,S.plan)':'ask(S.plan.name,true,S.plan.task,S.plan)')+
 row(p.kind==='mode'?'mode':'phone',p.kind==='mode'?'Start now':'Call now','runPlan()')+
 row('bin','Cancel schedule',`confirmAction('Cancel schedule?','Remove this item from your schedule?','cancelPlan()','Remove')`,'','','danger')))
}
function cancelPlan(){prefs.upcoming=prefs.upcoming.filter(a=>a!==S.plan);refresh()}
function runPlan(){const p=S.plan;cancelPlan();if(p.kind==='mode')return applyMode(p.id,p.duration,p.revert);previewCall(p.name,p.task)}
function planMode(){sheet('Schedule a mode',section(modes.slice(1).map(([n,icon,desc],i)=>row(icon,n,`modeDuration(${i+1},60,true)`,'',desc)).join('')))}
function modeDuration(id,duration=60,later=false,edit=null){
 S.timer={id,duration,later,edit,revert:edit?.revert||0,time:localTime(edit?.time),custom:![0,30,60,120].includes(duration)};timerSheet()
}
function timerSheet(){
 const d=S.timer,name=modes[d.id][0];
 const start=d.later?`<label class="line time-field">Starts<input type="datetime-local" aria-label="Starts" value="${esc(d.time)}" min="${localTime(Date.now())}" oninput="S.timer.time=this.value;timerEnd()"></label>`:'';
 const presets=[[30,'30 min'],[60,'1 hour'],[120,'2 hours'],[-1,'Custom']];
 const duration=`<div class="duration-strip">${presets.map(([m,label])=>chip(label,m<0?d.custom:!d.custom&&d.duration===m,`setDuration(${m})`)).join('')}</div>`;
 const custom=d.custom?`<div class="custom-time">${icoButton('minus','Subtract 15 minutes','adjustTime(-15)','round')}<label><input id="hours" aria-label="Hours" type="number" min="0" max="48" value="${Math.floor(d.duration/60)}" oninput="customTime()">hr</label><label><input id="minutes" aria-label="Minutes" type="number" min="0" max="59" value="${d.duration%60}" oninput="customTime()">min</label>${icoButton('plus','Add 15 minutes','adjustTime(15)','round')}</div>`:'';
 const end=section(switchRow('Until I turn it off',!d.duration&&!d.custom,`setDuration(${!d.duration?60:0})`)+((d.duration||d.custom)&&d.id!==1?pickLine('When it ends',['Turn off','Busy mode'],d.revert?'Busy mode':'Turn off','S.timer.revert=this.selectedIndex'):''));
 sheet(name+' mode',caption(modes[d.id][2])+`<div class="segment">${chip('Start now',!d.later,'S.timer.later=false;timerSheet()')}${chip('Schedule',d.later,'S.timer.later=true;timerSheet()')}</div>`+start+heading('For how long?')+duration+custom+end+'<p class="timer-end" id="timer-end"></p>','timer-sheet',primary(d.edit?'Save changes':d.later?'Schedule '+name+' mode':'Turn on '+name+' mode','submitMode()'));timerEnd()
}
function timerEnd(){
 const d=S.timer,t=d.later?Date.parse(d.time):Date.now();
 $('timer-end').textContent=d.duration&&t?'Ends '+when(t+d.duration*60000).replace('Today · ','at '):d.custom?'Choose at least one minute.':'No end time'
}
function customTime(){S.timer.duration=Math.max(0,+$('hours').value*60+(+$('minutes').value));timerEnd()}
function adjustTime(m){S.timer.duration=Math.min(2880,Math.max(1,S.timer.duration+m));timerSheet()}
function setDuration(n){const d=S.timer;d.custom=n<0;d.duration=d.custom?d.duration||60:n;timerSheet()}
function submitMode(){
 const d=S.timer,revert=d.duration?d.revert:0;
 if(d.custom&&(!d.duration||d.duration>2880||!$('hours').validity.valid||!$('minutes').validity.valid))return notify('Choose a duration from 1 minute to 48 hours.');
 if(d.later){
  const time=Date.parse(d.time);if(!(time>Date.now()))return notify('Choose a future start time.');
  return addPlan({kind:'mode',time,id:d.id,duration:d.duration,revert},d.edit)
 }
 if(d.edit)prefs.upcoming=prefs.upcoming.filter(p=>p!==d.edit);
 applyMode(d.id,d.duration,revert)
}
function applyMode(id,duration,revert=0){
 prefs.mode=id;prefs.until=duration?Date.now()+duration*60000:0;prefs.revert=revert;
 if(here()?.page==='Chat')S.messages.push({text:id?modes[id][0]+' mode is on'+(prefs.until?' until '+fmtTime(prefs.until):'')+'.':'Automatic answering is off.'});
 refresh()
}
