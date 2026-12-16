'use strict';
const starters=[['sunrise','Daily briefing'],['missed','Missed calls'],['outgoing','Call for me'],['note','Teach Jarvis']];
const commands=[['brief','Daily briefing'],['missed','Missed calls'],['call','Call a contact'],['aicall','Call for me'],['schedule','Schedule a call'],['mode','Answering mode'],['calls','Recent calls'],['transcript','Call transcript'],['group','Caller groups'],['persona','Personality'],['train','Teach Jarvis'],['rules','Memory'],['alias','Add nickname'],['sms','Draft a text'],['wa','Draft a WhatsApp message'],['shield','Spam protection'],['block','Block a number']];
function chat(){
 if(S.call)S.call.minimized=true;if(here()?.page==='Chat')return draw();openView('Chat',conversation,{input:''})
}
function conversation(s){
 const log=S.messages.map((m,i)=>`<div class="chat-turn ${m.owner?'owner':''}">${m.owner?`<div class="bubble mine">${esc(m.text)}</div>`:
 `<div class="chat-name">${ic('spark',17)} ${esc(profile().name)}</div><p>${esc(m.text)}</p>${responseCard(m)}<div class="feedback">${action('Teach',`teachReply(${i})`,'note')}${icoButton('copy','Copy response',`copyValue(S.messages[${i}].text)`)}${icoButton('heart','Helpful',`S.messages[${i}].liked=!S.messages[${i}].liked;draw(true)`,m.liked?'liked':'')}${icoButton('more','Reply options',`replyOptions(${i})`,'ellipsis')}</div>`}</div>`).join('');
 return topBar('Chat',action('Memory','notes()','memory')+icoButton('more','Chat options','chatMenu()','round ellipsis'))+
 `<div id="log" class="scroll conversation">${log||`<div class="chat-greeting">${littleOrb()}<h1>How can I help${prefs.name?', '+esc(prefs.name):''}?</h1></div><div class="starter-grid">${starters.map(([icon,title],i)=>quick(icon,title,`runStarter(${i})`)).join('')}</div>`}</div>
 <div class="chat-base">${log?`<div class="suggestions">${starters.slice(1).map(([,t],i)=>action(t,`runStarter(${i+1})`)).join('')}</div>`:''}<div id="cmd"></div>
 <form class="compose" onsubmit="event.preventDefault();reply(here().input)">
 ${icoButton('plus','Chat actions','chatOptions()')}<input id="chat-input" maxlength="360" placeholder="Message Jarvis" value="${esc(s.input)}" autocomplete="off" oninput="filterCommands(this.value)" aria-label="Message Jarvis">
 <button type="button" id="voice-chat" class="ic" aria-label="Voice chat" onclick="talk()" ${s.input?'hidden':''}>${ic('mic',21)}</button>
 <button class="ic send" aria-label="Send" id="reply-send" ${s.input?'':'hidden'}>${ic('send',19)}</button></form></div>`
}
function runStarter(i){if(i===2)return ask();if(i===3)return newNote('rules');reply(starters[i][1])}
function chatMenu(){sheet('Chat options',section(row('note','Teach Jarvis',`newNote('rules')`)+row('smile','Personality','personaPicker()')+row('book','Commands','viewCommands()')+row('bin','Clear chat',`confirmAction('Clear chat?','Your saved memories will stay.','S.messages=[];draw()','Clear')`,'','','danger')))}
function chatOptions(){sheet('Chat actions',section(row('phone','Call for me','ask()')+row('mode','Answering mode','modePicker()')+row('calendar','Schedule','upcoming()')+row('note','Teach Jarvis',`newNote('rules')`)+row('person','Add nickname',`newNote('aliases')`)+row('book','All commands','viewCommands()')))}
function commandRows(q=''){return section(commands.map(([cmd,label],i)=>('/'+cmd).startsWith(q)?row('',label,`useCommand(${i})`,'/'+cmd):'').join(''),'compact')}
function viewCommands(){sheet('Commands',commandRows())}
function filterCommands(t){here().input=t;$('voice-chat').hidden=!!t;$('reply-send').hidden=!t;$('cmd').innerHTML=/^\/\w*$/.test(t)?commandRows(t):''}
function useCommand(i){
 closeSheet();const key=commands[i][0];
 if(['call','block','train','alias','sms','wa','aicall','schedule'].includes(key)){
  const t='/'+key+' ';$('chat-input').value=t;filterCommands(t);$('chat-input').focus()
 }else reply('/'+key)
}
function replyOptions(i){
 S.retry=S.messages.slice(0,i).reverse().find(m=>m.owner)?.text;
 sheet('Reply options',section(row('note','Suggest a correction',`teachReply(${i})`)+row('copy','Copy reply',`closeSheet();copyValue(S.messages[${i}].text)`)+(S.retry?row('history','Ask again','reply(S.retry)'):'')))
}
function teachReply(i){newNote('rules',-1,'','',true);S.note.data.context=S.messages[i].text}
function responseCard(m){
 if(m.card==='memory')return section(row('memory','View memory','notes()'));
 if(m.card==='options')return section(row('book','Show commands','viewCommands()')+row('note','Teach Jarvis',`newNote('rules')`));
 if(m.card==='schedule')return section(row('calendar','View schedule','upcoming()',String(prefs.upcoming.length)));
 if(m.card==='call')return `<button class="response-button" data-to="${esc(m.name)}" onclick="startPhone(this.dataset.to)">${ic('phone',18)} Call ${esc(m.name)}</button>`;
 if(!['brief','missed','recent'].includes(m.card))return '';
 const missed=historyRows().filter(r=>r.type==='Missed'),urgent=historyRows().filter(c=>c.urgent&&!c.done);
 if(m.card==='brief')return `<div class="brief-card">${urgent.map(r=>`<div class="brief-caller">${avatar(r.name)}<span class="line-label">${esc(r.name)}<small>${esc(r.summary)}</small></span></div><button class="response-button" onclick="startPhone(calls[${calls.indexOf(r)}].number)">${ic('phone',17)} Call back</button>`).join('')}${row('missed','Missed calls',`reply('Missed calls')`,String(missed.length))}${row('calendar','Scheduled','upcoming()',String(prefs.upcoming.length))}</div>`;
 const list=m.card==='missed'?missed:historyRows();return list.length?section(list.slice(0,4).map(c=>recentRow(c)).join('')):''
}
function mentioned(t){
 const q=t.toLowerCase(),alias=prefs.aliases.map(asNote).find(a=>shown(a)&&a.text&&q.split(/\s+/).includes(a.text.toLowerCase()));
 return (alias&&lookup(alias.name))||book().find(c=>q.includes(c.name.toLowerCase()))||book().find(c=>q.split(/[\s,?.]+/).includes(c.name.split(' ')[0].toLowerCase()))
}
function reply(input){
 const t=input.trim();if(!t)return;
 const cmd=t.match(/^\/(\w+)/)?.[1]?.toLowerCase(),rest=t.replace(/^\/\w+\s*/,'');
 here().input='';S.messages.push({owner:true,text:t});
 const answer=(text,card='',name='')=>{S.messages.push({text,card,name});draw()};
 const c=mentioned(rest),name=c?.name||rest.match(/\+?\d[\d ()-]{2,}/)?.[0].trim()||'';
 if(cmd==='brief'||/brief|what did i miss|catch me up/i.test(t)){
  const urgent=historyRows().find(r=>r.urgent&&!r.done);
  return answer(urgent?urgent.name.split(' ')[0]+' needs a call back. Here’s what else you missed.':'You’re all caught up on urgent messages.','brief')
 }
 if(cmd==='missed'||/missed calls|who called/i.test(t)){
  const n=historyRows().filter(c=>c.type==='Missed').length;return answer(n?`You have ${n} missed call${n>1?'s':''}.`:'You have no missed calls.','missed')
 }
 if(cmd==='calls'||/recent calls|call history/i.test(t))return answer('Here are your most recent calls.','recent');
 if(cmd==='transcript'){
   const r=historyRows().find(x=>x.jarvis&&spokenLines(x).length&&(!c||x.name===c.name));
   if(!r)return answer('There’s no saved transcript for that call.');
   answer(r.name+' · '+r.time);return viewTranscript(r)
 }
 if(cmd==='rules'||/show (my )?memory|what do you remember/i.test(t)){
  const facts=prefs.memory.map(asNote).filter(a=>shown(a)&&!a.disabled&&(!a.expires||a.expires>Date.now()));
  return answer(facts.map(a=>a.text).join('\n')||'You haven’t saved any personal notes.','memory')
 }
 draw();
 if(cmd==='alias'||/^nickname /i.test(t))return newNote('aliases',-1,rest.split(/\s*(?:=|\bis\b)\s*/)[0],c?.name||'');
 if(cmd==='train'||/^teach\b|^remember\b|^if .+ calls\b/i.test(t)){
  newNote(/^remember/i.test(t)?'memory':'rules',-1,rest.replace(/^(?:remember|teach) (?:that )?/i,''));
  if(c&&/^if /i.test(t)){Object.assign(S.note.data,{who:c.name,live:true,window:windows.find(x=>contains(t,x))||'Any time'});editNote()}return
 }
 if(cmd==='block')return newNote('blocked',-1,c?.number||name);
 if(cmd==='shield')return sheet('Spam protection',section(settingRows('spam','unknown','private','blocks')));
 if(cmd==='group'||/caller rules|ring through/i.test(t))return chooseGroup();
 if(cmd==='persona'||/personality|persona/i.test(t))return personaPicker();
 if(/voice/i.test(t))return voicePicker();
 if(/language/i.test(t))return langPicker();
 if(cmd==='sms'||cmd==='wa'){
  const channel=cmd==='wa'?'WhatsApp':'Text message';if(!name)return choosePerson('To',i=>sendPreview(contacts[i].name,channel,rest));
  return sendPreview(name,channel,rest.replace(c?.name||name,'').replace(c?.name.split(' ')[0]||name,'').trim())
 }
 if(/turn off|stop answering/i.test(t))return applyMode(0,0);
 const mode=modes.findIndex(([n],i)=>i&&new RegExp('\\b'+n+'\\b','i').test(t));
 if(mode>0){
  const m=t.match(/(\d+|two|one|an?)\s*(hours?|hrs?|h|minutes?|mins?|m)\b/i);
  return modeDuration(mode,m?Math.min(2880,(Number(m[1])||(/two/i.test(m[1])?2:1))*(/^h/i.test(m[2])?60:1)):60,/schedule|tomorrow/i.test(t))
 }
 if(cmd==='mode'||/answering mode/i.test(t))return modePicker();
 if(/my schedule|scheduled calls|what.*scheduled/i.test(t))return answer('Here’s your schedule.','schedule');
 if(cmd==='call'||/^call (?!for me)/i.test(t)&&!/\b(?:to|for me|tomorrow|at)\b/i.test(t)){
  if(name)return answer('Ready to call '+name+'?','call',name);
  return choosePerson('Who should I call?',i=>answer('Ready when you are.','call',contacts[i].name))
 }
 if(cmd==='schedule'||cmd==='aicall'||/call\b/i.test(t))return ask(name,cmd==='schedule'||/schedule|tomorrow| at /i.test(t),rest.split(/\bto\b/i).slice(1).join('to').trim());
 answer('I can help with calls, messages and your preferences. Try “Daily briefing” or “I’m busy for two hours”.','options')
}
