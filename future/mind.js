'use strict';
const traits=['Warm','Formal','Casual','Crisp','Witty','Respectful','Empathetic','Gatekeeper'];
const lengths=['Automatic','Short','Balanced','Detailed'];
const disclose=['Automatic','Always','When asked'];
const policyActions=['Use mode','Ring directly','Screen with Jarvis','Take a message'];
const roleIcons=['spark','heart','folder','smile'];
function personaPicker(){
 openView('Personality',()=>subPage('Personality',heading('Choose a style')+section(prefs.profiles.map((p,i)=>`<button class="line style-option ${prefs.active===i?'chosen':''}" aria-pressed="${prefs.active===i}" onclick="prefs.active=${i};refresh()"><span class="persona-icon ${['mint','rose','blue','amber'][i]||'iris'}">${ic(roleIcons[i]||'person',22)}</span><span class="line-label">${esc(p.name)}<small>${esc(p.style)}</small></span>${prefs.active===i?check():''}</button>`).join(''))+
 heading(profile().name)+section(row('wave','Voice','voicePicker()',voiceName())+row('language','Language','langPicker()',languages[profile().lang])+row('sliders','Speaking style','newPersona(prefs.active)',profile().length||'Automatic'))+
 (prefs.active>=4?action('Delete personality',`confirmAction('Delete personality?','Jarvis will use its default style.','erasePersona()','Delete')`,'bin','danger centre'):''),
 icoButton('more','Personality options','personaOptions()','round ellipsis'),primary('New personality','newPersona()','plus')))
}
function personaOptions(){
 sheet('Personality options',section(row('copy','Make a copy','newPersona(prefs.active,true)')+row('archive','Export personality',"exportPreset(profile(),'personality')")+row('folder','Import personality',"importPreset('personality')")))
}
function newPersona(index=-1,duplicate=false){
 const data=index<0?{name:'',voice:profile().voice,lang:profile().lang,style:'',tags:[]}:clone(prefs.profiles[index]);
 if(duplicate)data.name+=' copy';
 openView('PersonaEditor',personaEditor,{data,index:duplicate?-1:index})
}
function personaEditor(s){
 const p=s.data,builtin=s.index>=0&&s.index<4;
 return subPage(s.index<0?'New personality':'Speaking style',(builtin?caption('Your changes will create a personal copy of '+p.name+'.'):'')+
 section((builtin?'':field('Name',p.name,'here().data.name=this.value','Name your assistant','text',32))+row('wave','Voice','draftVoice()',voices[p.voice][0])+pickLine('Language',languages,languages[p.lang],'here().data.lang=this.selectedIndex','language'))+
 heading('How should I speak?',action('Suggest','suggestStyle()','spark'))+
 area('Speaking style',p.style,'here().data.style=this.value','Friendly and brief, like a helpful colleague.')+
 section(styleOptions(p)+row('phone','When talking to callers','here().more=!here().more;draw(true)','','',s.more?'expanded':'expand'),'extras')+
 (s.more?callerStyle(p):''),saveBtn('savePersona()'),`<div class="two">${primary('Hear greeting','playGreeting()','play','plain')}${primary('Try voice','S.tryRole=here().data;talk()','wave','soft')}</div>`)
}
function playGreeting(){
 const p=here().data,g=p.greeting||'Hi, this is '+(p.name||'Jarvis')+'. How can I help?';
 sheet('Greeting',`<p class="brief-preview">${esc(g)}</p>`+primary('Play voice sample','hear(here().data.voice)','play','soft'));hear(p.voice)
}
function draftVoice(){
 const p=here().data;
 sheet('Voice',section(voices.map(([name],i)=>`<div class="voice-row ${p.voice===i?'chosen':''}"><button class="sample" data-play="${i}" aria-label="Play ${name}" onclick="hear(${i},this)">${ic('play',16)}</button><button class="pick" onclick="here().data.voice=${i};draw(true)">${esc(name)}${i===p.voice?check():''}</button></div>`).join(''),'voice-list'),'voice-sheet')
}
function suggestStyle(){
 const p=here().data,work=/work|formal|professional|office|executive/i.test(p.style+' '+p.name);
 p.tags=work?['Formal','Crisp']:['Warm','Respectful'];p.length='Short';p.voice=work?3:1;
 if(!p.style)p.style=work?'Be clear and professional. Ask what the caller needs.':'Speak warmly. Keep replies short and natural.';
 draw(true);notify('Suggested a voice and tone.')
}
function styleOptions(p){
 return row('smile','Tone','pickTraits()',p.tags?.length?p.tags.join(', '):'Natural')+pickLine('Reply length',lengths,p.length,'here().data.length=this.value')
}
function pickTraits(){S.tags=new Set(here().data.tags||[]);drawTraits()}
function drawTraits(){
 sheet('Tone',section(traits.map((t,i)=>choice(t,S.tags.has(t),`pickTrait(${i})`)).join(''),'compact'),'',primary('Done','here().data.tags=[...S.tags];draw(true)'))
}
function pickTrait(i){const t=traits[i];S.tags.has(t)?S.tags.delete(t):S.tags.add(t);drawTraits()}
function callerStyle(p){
 return heading('For callers')+section(field('Greeting',p.greeting,'here().data.greeting=this.value','Automatic','text',200)+
 field('Tone',p.caller,'here().data.caller=this.value','Same as usual','text',180)+pickLine('Introduce as AI',disclose,p.disclose,'here().data.disclose=this.value')+
 field('Phrases',p.phrases,'here().data.phrases=this.value','Optional')+field('Avoid',p.avoid,'here().data.avoid=this.value','Words or topics','text',180))
}
function savePersona(){
 let {data:p,index}=here();p.name=p.name.trim();p.style=p.style.trim();
 if(!p.name)return notify('Give your personality a name.');
 if(!p.style)p.style=p.tags?.length?p.tags.join(' and ')+'.':'Natural and helpful.';
 if(index>=0&&index<4){p={...p,name:p.name+' custom'};index=-1}
 if(prefs.profiles.some((a,i)=>a.name.toLowerCase()===p.name.toLowerCase()&&i!==index))return notify('Choose a different name.');
 if(index<0)index=prefs.profiles.length;
 if(prefs.profiles[index])renameRole(prefs.profiles[index].name,p.name);
 prefs.profiles[index]=p;prefs.active=index;commitView()
}
function renameRole(old,next){for(const a of [...Object.values(prefs.groups),...contacts.map(c=>c.policy)])if(a?.persona===old)a.persona=next}
function erasePersona(){if(prefs.active<4)return;renameRole(profile().name,'Use default');prefs.profiles.splice(prefs.active,1);prefs.active=0;refresh()}
function chooseGroup(){
 openView('Rules',()=>subPage('Caller rules',caption('Choose who can reach you when an answering mode is on.')+
 section(groupNames.map((n,i)=>row(i===groupNames.length-1?'person':'people',n,`groupRule(${i})`,prefs.groups[n]?.rule||'Use mode')).join(''),'compact')+
 heading('Individual contacts')+section(contacts.map((c,i)=>c.policy&&shown(c)?row('person',c.name,`personalRule(${i})`,c.policy.rule||'Default'):'').join('')+row('plus','Choose a contact',`choosePerson('Caller rules',personalRule)`,'','','accent no-chev')),icoButton('plus','New group','newGroup()','round')))
}
function groupRule(i){const name=groupNames[i];openView('Policy',rulePage,{data:clone(prefs.groups[name]||{}),i,name,group:true})}
function personalRule(i){const c=contacts[i];openView('Policy',rulePage,{data:clone(c.policy||{}),i,name:c.name,group:false})}
function rulePage(s){
 const p=s.data,group=!s.group&&groupsOf(contacts[s.i])[0],base=group?'Use '+group+' rules':'Follow answering mode',actions=[base,...policyActions.slice(1)];
 return subPage(s.name,heading('When a mode is on')+section(actions.map((n,i)=>choice(n,(p.rule&&p.rule!=='Use mode'?p.rule:base)===n,`here().data.rule=${i?'policyActions['+i+']':"''"};draw(true)`,'',['mode','bell','spark','message'][i])).join(''),'compact')+
 heading('Personalise')+section(
 (s.group&&s.i<groupNames.length-1?row('people','Members',`groupMembers(${s.i})`,String(book().filter(c=>groupsOf(c).includes(s.name)).length)):'')+
 pickLine('Personality',['Use default',...prefs.profiles.map(p=>p.name)],p.persona,'here().data.persona=this.value','smile')+
 pickLine('Language',['Use default',...languages],p.lang,'here().data.lang=this.value','language')+
 row('mode','Rules by mode','here().byMode=!here().byMode;draw(true)','','',s.byMode?'expanded':'expand')+
 row('sliders','Speaking style','here().more=!here().more;draw(true)','','',s.more?'expanded':'expand'))+
 (s.byMode?heading('Exceptions')+section(modes.slice(1).map(([n],i)=>pickLine(n,['Same as above',...policyActions],p.byMode?.[i+1],`(here().data.byMode||={})[${i+1}]=this.value`)).join('')):'')+
 (s.more?callerStyle(p)+heading('Special instructions')+area('Instructions',p.style,'here().data.style=this.value','What should Jarvis know?')+section(styleOptions(p),'extras'):'')+
 (s.group?`<div class="preset-ops">${action('Import rules',"importPreset('group')",'folder')}${action('Export rules',"exportPreset(here().data,'group')",'archive')}</div>`:'')+
 action('Reset to default','here().data={};draw()','','centre'),saveBtn('savePolicy()'))
}
function savePolicy(){
 const d=here();if(d.group)prefs.groups[d.name]=d.data;else if(Object.keys(d.data).length)contacts[d.i].policy=d.data;else delete contacts[d.i].policy;
 commitView()
}
function exportPreset(data,type){downloadData('CallPilot-'+type+'.json',JSON.stringify({type,data},null,2),'application/json');closeSheet()}
function importPreset(type){
 fileData('.json',async f=>{
  const item=JSON.parse(await f.text());if(item.type!==type||typeof item.data!=='object')throw Error();
  const data={};for(const k of ['name','style','length','caller','greeting','disclose','phrases','avoid','rule','persona','lang'])if(typeof item.data[k]==='string')data[k]=item.data[k].slice(0,500);
  data.tags=traits.filter(t=>item.data.tags?.includes(t));
  if(type==='group'){data.byMode=item.data.byMode||{};here().data=data;return draw()}
  if(!data.name)throw Error();data.style||='Natural and helpful.';
  for(const [k,set] of [['lang',languages],['voice',voices]])data[k]=Number.isInteger(item.data[k])&&set[item.data[k]]?item.data[k]:0;
  openView('PersonaEditor',personaEditor,{data,index:-1})
 })
}

const noteKinds={
 memory:['Personal notes','What should Jarvis remember?','I work until 6 pm','memory','Personal note'],
 rules:['Instructions','How should Jarvis respond?','Take a message when I’m in class','note','Instruction'],
 aliases:['Nicknames','Nickname','Mum','person','Nickname'],
 words:['Dictionary','Word or name','Name or spelling','book','Word'],
 blocked:['Blocked numbers','Phone number','Enter a number','shield','Number']
};
const asNote=v=>typeof v==='string'?{text:v.split(' · ')[0],name:v.split(' · ')[1]||''}:v;
const memoryKinds=['memory','rules','aliases','words'],windows=['Any time','Morning','Afternoon','Evening','Night'];
function notes(key=''){
 if(key==='blocked')return openView('Blocks',()=>subPage('Blocked numbers',prefs.blocked.length?section(prefs.blocked.map((n,i)=>row('shield',n,`blockNumber(prefs.blocked[${i}])`,'Unblock')).join('')):blank('shield','No blocked numbers','Calls from numbers you block will be silenced.'),'',primary('Block number',`newNote('blocked')`,'plus')));
 openView('Memory',s=>subPage('Memory',searchBox('find-memory','Search memory',`here().query=this.value;$('memory-list').innerHTML=memoryList(here())`,s.query)+`<div id="memory-list">${memoryList(s)}</div>`,icoButton('plus','Add memory','chooseNote()','round')),{key,query:''})
}
function memoryList(s){
 let body='';
 for(const k of memoryKinds){
  if(s.key&&s.key!==k)continue;
  const [title,,,icon]=noteKinds[k];
  const items=prefs[k].map(asNote).map((a,i)=>({a,i})).filter(({a})=>shown(a)&&contains([a.text,a.name,a.who,title].join(' '),s.query));
  if(!items.length&&s.query)continue;
  body+=heading(title,action('Add',`newNote('${k}')`,'plus'))+section(items.map(({a,i})=>row(icon,a.text,`newNote('${k}',${i})`,'',noteDetail(a,k),a.disabled?'dimmed':'')).join('')||row(icon,'Add '+noteKinds[k][4].toLowerCase(),`newNote('${k}')`,'','','accent'))
 }
 return (s.key?action('All memory',"here().key='';draw()",'prev'):'')+(body||blank('search','No matching memories','Try a different word or name.'))
}
function noteDetail(a,k){
 if(k==='aliases')return a.name||'';if(k==='words')return a.say||'';if(a.disabled)return 'Paused';if(a.expires&&a.expires<Date.now())return 'Expired';
 return [a.live?(a.who||'All callers'):'Only you',a.window&&a.window!=='Any time'?a.window:'',a.expires?'Until '+when(a.expires):''].filter(Boolean).join(' · ')
}
function chooseNote(){sheet('Add to memory',section(memoryKinds.map(k=>row(noteKinds[k][3],noteKinds[k][4],`newNote('${k}')`)).join('')))}
function contactAlias(i){const name=contacts[i].name;newNote('aliases',prefs.aliases.map(asNote).findIndex(a=>a.name===name),'',name)}
function newNote(k='memory',i=-1,text='',name='',fromReply=false){
 S.note={k,i,data:i>=0?clone(asNote(prefs[k][i])):{text,name,live:false},advanced:false,fromReply};editNote()
}
function editNote(){
 const {k,i,data:a,advanced,fromReply}=S.note,[,label,hint,,title]=noteKinds[k],context=k==='memory'||k==='rules';
 const textarea=context?heading(label)+area(label,a.text,'S.note.data.text=this.value',fromReply?'Next time, keep this reply shorter.':hint):section(
 field(label,a.text,'S.note.data.text=this.value',hint,k==='blocked'?'tel':'text')+
 (k==='aliases'?row('person','Contact','selectForNote(true)',a.name||'Choose'):'')+
 (k==='words'?field('Say it as',a.say,'S.note.data.say=this.value','Optional'):''));
 const body=context?heading('Who can use this?')+section(
 switchRow('Use on calls',a.live,'S.note.data.live=!S.note.data.live;editNote()',a.live?'Jarvis can use this when answering.':'Only in your chats with Jarvis.')+
 (a.live?row('person','Caller','selectForNote(false)',a.who||'Everyone'):'')+
 row('clock','When','S.note.advanced=!S.note.advanced;editNote()',a.window||'Any time','',advanced?'expanded':'expand')+
 (advanced?pickLine('Time of day',windows,a.window,'S.note.data.window=this.value')+
 `<label class="line time-field">Until<input type="datetime-local" aria-label="Expires" value="${a.expires?localTime(a.expires):''}" min="${localTime(Date.now())}" onchange="S.note.data.expires=Date.parse(this.value)||0"></label>`:'')+
 (i>=0?switchRow('Enabled',!a.disabled,'S.note.data.disabled=!S.note.data.disabled;editNote()'):'')):'';
 sheet(fromReply?'Teach Jarvis':k==='blocked'?'Block number':(i<0?'New ':'Edit ')+title.toLowerCase(),textarea+body+(i>=0?action('Delete',`confirmAction('Delete this entry?','Jarvis will forget this item.','deleteNote()','Delete')`,'bin','centre danger'):''),'',primary(k==='blocked'?'Block number':'Save','saveNote()'))
}
function selectForNote(alias){
 const pick=()=>choosePerson('Choose a contact',i=>{S.note.data[alias?'name':'who']=contacts[i].name;editNote()});
 if(alias)return pick();S.pickCaller=pick;
 sheet('Who is this for?',section(row('people','Everyone',"S.note.data.who='';editNote()")+row('person','Choose a contact','S.pickCaller()')))
}
function deleteNote(){const {i,k}=S.note;prefs[k].splice(i,1);refresh()}
function saveNote(){
 const {k,i,data:a}=S.note;a.text=a.text.trim();
 if(!a.text)return notify('Add some text first.');
 if(k==='aliases'&&!a.name)return notify('Choose a contact.');
 if(k==='blocked'){if(digitsOf(a.text).length<3)return notify('Enter a valid number.');if(isBlocked(a.text))return notify('Already blocked.');return blockNumber(a.text)}
 if(a.expires&&a.expires<Date.now())return notify('Choose a future time.');
 if(prefs[k].some((n,j)=>j!==i&&asNote(n).text.toLowerCase()===a.text.toLowerCase()))return notify('Already saved.');
 prefs[k][i<0?prefs[k].length:i]=a;
 if(here()?.page==='Chat')S.messages.push({text:'Saved to memory. '+(a.live?'I’ll use this on calls with '+(a.who||'everyone')+'.':k==='aliases'?a.text+' is '+a.name+'.':'This stays between us.'),card:'memory'});
 refresh()
}
