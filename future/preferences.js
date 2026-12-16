'use strict';
prefs.switches.heartbeat??=true;
const configure=(key,data)=>Object.assign(settingMap.get(key),data);
configure('sim',{title:'Outgoing calls',options:['SIM 1','SIM 2','Ask every time'],terms:'SIM calling accounts carrier'});
configure('default',{title:'Default phone app',options:['Phone','CallPilot']});
configure('appLang',{title:'App language',options:['Device default','English','Hindi']});
configure('account',{title:'Save contacts to'});
configure('inbox',{title:'Messages and scheduled calls'});
configure('heartbeat',{title:'Call animation'});
configure('spam',{title:'Marketing calls',terms:'140 telemarketers spam promotions'});
configure('keys',{title:'AI services',terms:'Keys API Gemini Groq provider'});
configure('setup',{title:'Call setup',value:()=>readyCount()===4?'Ready':readyCount()+' of 4'});
configure('recordSetup',{title:'Call recording',value:()=>prefs.switches.record?'On':'Off'});
configure('speed',{value:()=>Object.keys(prefs.speed).length+' assigned'});
configure('google',{title:'Sync Google contacts',value:()=>prefs.switches.sync?'On':'Off'});
configure('upcoming',{title:'Schedule'});
configure('owner',{value:()=>prefs.name||'Add'});
configure('blocks',{title:'Blocked numbers',value:()=>String(prefs.blocked.length)});
const prefIcons={default:'phone',sim:'sim',speed:'flash',recordSetup:'mic',recordings:'folder',tapAction:'person',account:'folder',google:'contact',blocks:'shield',permissions:'lock',clock:'clock',appLang:'language',widget1:'spark',widget2:'grid',keys:'spark',test:'wave',importVCF:'folder',exportVCF:'archive',importJSON:'folder',exportJSON:'archive',wizard:'history'};
for(const [k,v] of Object.entries(prefIcons))configure(k,{icon:v});
const settingRows=(...keys)=>keys.map(k=>settingRow(settingMap.get(k))).join('');
const prefGroup=(label,...keys)=>heading(label)+section(settingRows(...keys),'prefs');
const extras={
 sound:['Sound and vibration','wave',['haptics','beep','connect','disconnect']],incoming:['Incoming calls','incoming',['tap','full','max','sensor']],
 names:['Names and numbers','contact',['nameFormat','surname','format','shortcuts']],backup:['Import and export','archive',['importVCF','exportVCF','importJSON','exportJSON']],
 widgets:['Home screen widgets','grid',['widget1','widget2']],speech:['Speech recognition','mic',['rescue','offline']]
};
function prefsLink(k){const [t,i]=extras[k];return row(i,t,`openExtras('${k}')`)}
function openExtras(k){
 const [title,,keys]=extras[k];openView('Preferences',()=>subPage(title,k==='backup'?prefGroup('Contacts',...keys.slice(0,2))+prefGroup('Call history',...keys.slice(2)):section(settingRows(...keys),'prefs')))
}
function settingsInner(k){
 let content='';
 if(k==='jarvis')content=prefGroup('Personalise','voice','persona','language','owner')+prefGroup('Calls','modePicker','rulesGroup','upcoming')+
 heading('Memory')+section(row('memory','What Jarvis knows','notes()','','Notes, instructions and nicknames'));
 if(k==='calls')content=prefGroup('Calling','default','sim','speed','confirm')+heading('Call controls')+section(settingRows('launch','history')+prefsLink('incoming')+prefsLink('sound'))+prefGroup('Recordings','recordSetup','recordings');
 if(k==='contacts')content=heading('Contact list')+section(settingRows('family','tapAction')+prefsLink('names'))+prefGroup('Accounts','account','google')+heading('Backups')+section(prefsLink('backup'));
 if(k==='privacy')content=prefGroup('Block calls from','spam','unknown','private')+caption('Marketing calls include numbers starting with 140. Unknown numbers are outside your contacts.')+prefGroup('Manage','blocks','permissions');
 if(k==='looks')content=prefGroup('Show on Home','fav','inbox')+prefGroup('Jarvis and calls','mode','heartbeat')+heading('Display')+section(settingRows('clock','appLang')+prefsLink('widgets'));
 if(k==='advanced')content=prefGroup('Connect Jarvis','setup','keys','wizard')+heading('Audio')+section(prefsLink('speech')+settingRows('test'))+caption('Phone settings and connections are simulated in this preview.');
 return `<div class="scroll details pref-page">${content}</div>`
}
const setupSteps=[
 ['default','phone','Default phone app',()=>prefs.options.default==='CallPilot'],
 ['permissions','lock','Permissions',()=>['contactsAccess','phoneAccess','audioAccess'].every(k=>prefs.switches[k])],
 ['keys','spark','AI services',()=>prefs.switches.gemini],
 ['pair','wave','Call audio',()=>prefs.switches.pair]
];
const readyCount=()=>setupSteps.filter(s=>s[3]()).length;
function setupGuide(){
 openView('Connection',()=>{
 const n=readyCount();
 return subPage('Call setup',`<div class="setup-overview">${ic('phone',26)}<h2>${n===4?'Setup complete':'Let Jarvis take calls'}</h2><p>${n} of 4 steps complete</p><div>${setupSteps.map(s=>`<i class="${s[3]()?'done':''}"></i>`).join('')}</div></div>`+
 section(setupSteps.map(([key,icon,text,ok])=>row(icon,text,`setupItem('${key}')`,ok()?'Ready':'Set up')).join(''))+
 caption('This preview uses simulated phone permissions and services.'),'',primary(n===4?'Done':'Continue',n===4?'popView()':'nextSetup()'))
 })
}
function setupItem(key){key==='pair'?configureDevice(key):optionSheet(key)}
function nextSetup(){const step=setupSteps.find(s=>!s[3]());if(step)setupItem(step[0]);else popView()}
function configureDevice(key){
 const title=settingMap.get(key)?.title||'Call audio',controls={
 permissions:[['phoneAccess','Phone and call history'],['contactsAccess','Contacts'],['audioAccess','Microphone'],['alertsAccess','Notifications'],['spamAccess','Caller ID and spam'],['alarmAccess','Alarms and reminders']],
 keys:[['gemini','Jarvis','Voice and chat'],['groq','Hinglish support','Optional speech recognition']],
 pair:[['pair','Connect phone audio','Let Jarvis hear and answer calls.']],google:[['sync','Google Contacts','Keep contacts up to date across devices.']],recordSetup:[['record','Enable recording','Preview the recording feature during calls.']]
 };
 if(controls[key]){
  S.mock={...prefs.switches};
  return sheet(title,section(controls[key].map(([code,t,desc])=>switchRow(t,S.mock[code],`S.mock.${code}=!S.mock.${code};this.setAttribute('aria-checked',S.mock.${code})`,desc)).join(''))+caption(key==='keys'?'Preview connections only. Add service keys in the Android app.':'Simulated in the preview. Complete setup on your phone.'),'',primary('Done','prefs.switches=S.mock;refresh()'))
 }
 if(key==='recordings')return sheet(title,prefs.recordLog?.length?section(prefs.recordLog.map((a,i)=>`<div class="line">${ic('mic')}<span class="line-label">${esc(a.name)}<small>${when(a.time)} · ${esc(a.duration)} · Preview</small></span>${icoButton('bin','Remove recording preview',`prefs.recordLog.splice(${i},1);save();configureDevice('recordings')`)}</div>`).join('')):blank('mic','No recordings yet','Recordings you save during calls will appear here.',action('Recording options',`configureDevice('recordSetup')`)));
 if(key==='test')return sheet('Audio test',section(row('speaker','Play sample','hear(profile().voice)',voiceName())+row('folder','Choose audio file','testFile()'))+`<div id="test-audio"></div>`+caption('Hear the speaker preview here. Microphone tests run on your phone.'),'',primary('Done','closeSheet()'));
 if(key==='widget1'||key==='widget2'){
  const on=!!prefs.switches[key];
  return sheet(title,`<div class="widget-box">${key==='widget1'?`<div>${ic('spark',25)}<b>Jarvis</b></div><div>${ic('mode',20)} ${modes[prefs.mode][0]} ${ic('mic',19)}</div>`:`<div>${ic('calendar',24)}<b>Action inbox</b></div><p>${historyRows().filter(c=>c.urgent&&!c.done).length} urgent · ${prefs.upcoming.length} scheduled</p>`}</div>`+caption('Preview how this widget will look on your phone.'),'',primary(on?'Remove from preview':'Add to preview',`prefs.switches.${key}=${!on};refresh()`))
 }
 if(/^(import|export)/.test(key)){
  const contact=key.endsWith('VCF'),out=key.startsWith('export');
  return sheet(title,caption(out?`Save ${contact?book().length+' contacts':historyRows().length+' calls'} to a ${contact?'contact':'history'} file.`:'Only the preview will change.')+primary(out?'Save file':'Choose file',out?`backupData(${contact})`:`restoreData(${contact})`,out?'archive':'folder'))
 }
}
function testFile(){
 fileData('audio/*',file=>{const a=new Audio(),url=URL.createObjectURL(file);a.controls=true;a.src=url;a.onloadeddata=()=>URL.revokeObjectURL(url);$('test-audio').replaceChildren(a)})
}
function backupData(contact){
 if(contact)downloadData('CallPilot.vcf',book().map(c=>['BEGIN:VCARD','VERSION:3.0','FN:'+c.name,...numbers(c).map(n=>'TEL;TYPE='+n.type+':'+n.number),'END:VCARD',''].join('\r\n')).join(''),'text/vcard');
 else downloadData('CallPilot-history.json',JSON.stringify(historyRows()),'application/json');closeSheet()
}
function restoreData(contact){
 fileData(contact?'.vcf':'.json',async file=>{
  if(file.size>900000)return notify('Choose a file under 900 KB.');
  const raw=await file.text(),entries=contact?raw.replace(/\r/g,'').split(/END:VCARD/i).map(s=>{
   const name=s.match(/^FN.*?:(.+)$/im)?.[1]?.trim().slice(0,80);
   const phones=Array.from(s.matchAll(/^TEL.*?:(.+)$/gim),m=>({number:m[1].replace(/[^\d +()-]/g,'').trim().slice(0,28),type:'Mobile'})).filter(n=>digitsOf(n.number).length>=3);
   if(!name||!phones.length||lookup(phones[0].number))return null;
   return {name,phones,number:phones[0].number}
  }).filter(Boolean):JSON.parse(raw).filter(c=>[c?.name,c?.number,c?.time].every(v=>typeof v==='string'&&v.length<120)&&['Incoming','Outgoing','Missed','Declined'].includes(c.type)).map(({name,number,time,type})=>({name,number,time,type}));
  if(!entries.length)return notify('No new entries found.');
  S.importDraft={entries,contact};confirmAction('Import '+entries.length+' '+(contact?'contacts':'calls')+'?','This adds entries to your preview.','applyImport()','Import')
 })
}
function applyImport(){const {entries,contact}=S.importDraft;for(const entry of entries)(contact?contacts:calls).push(entry);refresh();notify('Imported '+entries.length+' entries.')}
