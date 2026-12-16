'use strict';
function contactsBody(){
 const q=S.query.trim(),g=S.group,list=book().filter(c=>(g==='All'||(g==='Favourites'?c.favorite:groupsOf(c).includes(g)))&&matches(c,q)).sort((a,b)=>displayName(a).localeCompare(displayName(b)));
 return (g==='All'&&!q?favourites(true):'')+heading(g==='All'?'All contacts':g,action(g==='All'?'Groups':'Change group','filterGroups()','people'))+
 (list.length?section(list.map(directoryLine).join(''),'contact-list'):blank('people','No contacts found',q?'Try another name or number.':'Add a contact or choose another group.',g!=='All'?action('Show all contacts',"S.group='All';draw()"):action('Add contact','editContact()','plus')))
}
function directoryLine(c){
 const i=contacts.indexOf(c);return personLine(c,`tapContact(${i})`,S.query?displayNum(c.number):'',icoButton(c.number?'phone':'plus',c.number?'Call '+c.name:'Add number',`callContact(${i})`,'callbutton'))
}
function filterGroups(){
 S.filters=['All','Favourites',...groupsList()];
 sheet('Groups',section(S.filters.map((g,i)=>choice(i?g:'All contacts',g===S.group,`S.group=S.filters[${i}];S.query='';draw()`,'',i===1?'star':i===0?'contact':'people')).join(''),'compact'),'',`<div class="two">${primary('New group','newGroup()','plus','soft')}${primary('Caller rules','chooseGroup()')}</div>`)
}
function newGroup(inEditor=false){
 S.newGroup='';sheet('New group',section(field('Name','','S.newGroup=this.value','e.g. Football team')),'',primary(inEditor?'Add':'Choose members',`createGroup(${inEditor})`))
}
function createGroup(inEditor){
 const n=S.newGroup.trim();if(!n||n in Object.prototype||['All','Favourites',...groupNames].some(g=>g.toLowerCase()===n.toLowerCase()))return notify('Choose a different name.');
 const i=groupNames.length-1;groupNames.splice(i,0,n);(prefs.extraGroups||=[]).push(n);save();
 if(inEditor){S.cats.values.push(n);return categoriesSheet()}
 if(S.tab==='Contacts')S.group=n;groupMembers(i)
}
function groupMembers(i){
 const group=groupNames[i];openView('Members',s=>subPage(group,heading('Members')+(book().length?section(book().map(c=>`<button class="line" aria-pressed="${s.checked.has(c)}" onclick="toggleMember(${contacts.indexOf(c)})">${avatar(c.name)}<span class="line-label">${esc(c.name)}</span>${s.checked.has(c)?check():'<span class="circle-check"></span>'}</button>`).join('')):caption('No saved contacts.')),saveBtn('saveMembers()','Done')),{group,checked:new Set(book().filter(c=>groupsOf(c).includes(group)))})
}
function toggleMember(i){const set=here().checked,c=contacts[i];set.has(c)?set.delete(c):set.add(c);draw(true)}
function saveMembers(){
 const {group,checked}=here();for(const c of book()){c.groups=groupsOf(c).filter(n=>n!==group);if(checked.has(c))c.groups.push(group);c.group=c.groups[0]||''}
 commitView()
}
function setCategories(i=-1){S.cats={i,values:i<0?[...here().groups]:[...groupsOf(contacts[i])]};categoriesSheet()}
function categoriesSheet(){
 sheet('Groups',section(groupsList().map((g,i)=>choice(g,S.cats.values.includes(g),`changeGroup(${i})`)).join('')+row('plus','New group','newGroup(true)')),'',primary('Done','applyGroups()'))
}
function changeGroup(i){const a=S.cats.values,g=groupNames[i];a.includes(g)?a.splice(a.indexOf(g),1):a.push(g);categoriesSheet()}
function applyGroups(){
 const {i,values}=S.cats;if(i<0)here().groups=values;else{contacts[i].groups=values;contacts[i].group=values[0]||''}refresh()
}
function tapContact(i){if(prefs.options.tapAction==='Call')return callContact(i);if(prefs.options.tapAction==='Edit')return editContact(i);contactCard(i)}
function callContact(i){
 const c=contacts[i];if(!c.number)return editContact(i);if(numbers(c).length===1)return startPhone(c.number);
 sheet('Call '+c.name,section(numbers(c).map((p,j)=>row('phone',p.type,`startPhone(contacts[${i}].phones[${j}].number)`,p.number)).join('')))
}
function contactCard(i){openView('Person',personView,{i})}
function personView({i}){
 const c=contacts[i],named=prefs.aliases.map(asNote).find(a=>a.name===c.name),group=groupsOf(c)[0];
 return subPage('',`<div class="profile-top">${avatar(c.name,c)}<h1>${esc(c.name)}</h1>${group||c.company?`<p>${esc([c.company,...groupsOf(c)].filter(Boolean).join(' · '))}</p>`:''}</div>`+
 (c.number?communication(`callContact(${i})`,`contacts[${i}].name`):primary('Add number',`editContact(${i})`,'plus','number-add'))+
 section(numbers(c).filter(p=>p.number).map((p,j)=>row('phone',displayNum(p.number),`startPhone(numbers(contacts[${i}])[${j}].number)`,p.type)).join('')+
 (c.email?row('mail',c.email,`sendPreview(contacts[${i}].email,'Email')`):'')+(c.number?row('history','Call history',`contactHistory(contacts[${i}].number)`):''))+
 heading('Jarvis')+section(row('mode','Caller rules',`personalRule(${i})`,c.policy?.rule||group||'Default')+row('person','Nickname',`contactAlias(${i})`,named?.text||'Add'))+
 heading('Personalise')+section(row('people','Groups',`setCategories(${i})`,groupsOf(c).join(', ')||'None')+row('image','Call wallpaper',`wallpaper(${i})`,c.wall?'Custom':'Default'))+
 (c.notes?heading('Notes')+section(`<p class="copy">${esc(c.notes)}</p>`):'')+(c.number?action(isBlocked(c.number)?'Unblock number':'Block number',`blockNumber(contacts[${i}].number)`,'shield','danger centre'):''),
 icoButton('star',c.favorite?'Remove from favourites':'Add to favourites',`contacts[${i}].favorite=!contacts[${i}].favorite;refresh()`,c.favorite?'round starred':'round')+action('Edit',`editContact(${i})`,'','round-action'))
}
function wallpaper(i){
 const c=i>=0?contacts[i]:here();
 sheet('Call wallpaper',(c.wall?`<img class="wall-preview" src="${esc(c.wall)}" alt="Call wallpaper">`:'')+section(row('image','Choose a photo',`picture('wall',${i})`)+(c.wall?row('minus','Use default',`dropPhoto('wall',${i})`):'')))
}
function dropPhoto(key,i){(i>=0?contacts[i]:here())[key]='';refresh()}
function picture(key='photo',i=-1){
 const c=i>=0?contacts[i]:here();
 fileData('image/jpeg,image/png,image/webp',async file=>{
  const src=await createImageBitmap(file),ratio=Math.min(1,(key==='wall'?1000:360)/Math.max(src.width,src.height)),canvas=document.createElement('canvas');
  canvas.width=src.width*ratio;canvas.height=src.height*ratio;canvas.getContext('2d').drawImage(src,0,0,canvas.width,canvas.height);src.close();
  c[key]=canvas.toDataURL('image/jpeg',.84);refresh()
 })
}
function editContact(i=-1,n=''){
 const c=contacts[i],pieces=c?.name.split(' ')||[];
 const values={first:c?.first??pieces[0]??'',last:c?.last??pieces.slice(1).join(' '),phones:c?clone(numbers(c)):[{type:'Mobile',number:n}],groups:c?[...groupsOf(c)]:groupsList().includes(S.group)?[S.group]:[],account:c?.account||prefs.options.account||'Device',photo:c?.photo||'',wall:c?.wall||'',email:c?.email||'',company:c?.company||'',notes:c?.notes||''};
 openView('Editor',contactForm,{...values,i,original:clone(values)})
}
function contactForm(d){
 const c=contacts[d.i];
 const form=`<div class="photo-edit"><button class="avatar face ${c?.color||'mint'}" aria-label="Choose photo" onclick="picture()">${d.photo?`<img src="${esc(d.photo)}" alt="">`:ic('camera',34)}</button>${action(d.photo?'Change photo':'Add photo','picture()')}${d.photo?action('Remove',"dropPhoto('photo',-1)",'','danger'):''}</div>`+
 section(field('First name',d.first,'here().first=this.value')+field('Last name',d.last,'here().last=this.value'))+
 heading('Phone')+section(d.phones.map((p,j)=>`<div class="line tel"><label><select aria-label="Phone type ${j+1}" onchange="here().phones[${j}].type=this.value">${options(['Mobile','Home','Work','Other'],p.type)}</select>${ic('down',15)}</label><input aria-label="Phone number ${j+1}" maxlength="28" type="tel" value="${esc(p.number)}" placeholder="Phone number" oninput="here().phones[${j}].number=this.value">${d.phones.length>1?icoButton('minus','Remove number '+(j+1),`here().phones.splice(${j},1);draw(true)`,'danger'):''}</div>`).join('')+
 row('plus','Add number',`here().phones.push({type:'Work',number:''});draw(true)`,'','','accent no-chev'))+
 heading('Details')+section(row('people','Groups','setCategories()',d.groups.join(', ')||'None')+pickLine('Save to',['Device','Google'],d.account,'here().account=this.value','folder')+
 row('sliders',d.more?'Fewer fields':'More fields','expandFields()','',d.more?'':'Email, company, notes and wallpaper',d.more?'expanded':'expand'))+
 (d.more?section(field('Email',d.email,'here().email=this.value','Email address','email')+field('Company',d.company,'here().company=this.value')+area('Notes',d.notes,'here().notes=this.value','Notes')+row('image','Call wallpaper','wallpaper(-1)',d.wall?'Custom':'Default'),'extras'):'')+
 (c?action('Delete contact',`confirmAction('Delete contact?','Remove this contact from the preview?','removeContact()','Delete')`,'bin','danger centre'):'');
 return subPage(c?'Edit contact':'New contact',form,saveBtn('saveContact()'),'','leaveEdit()')
}
function expandFields(){const d=here();d.more=!d.more;draw(true);if(d.more)document.querySelector('.extras')?.scrollIntoView({block:'nearest'})}
function leaveEdit(){
 const d=here();if(Object.keys(d.original).some(k=>JSON.stringify(d[k])!==JSON.stringify(d.original[k])))return confirmAction('Discard changes?','Your contact edits will be lost.','popView()','Discard');popView()
}
function removeContact(){
 const c=contacts[here().i];contacts.splice(here().i,1);S.stack.pop();if(here()?.page==='Person')S.stack.pop();
 for(const k in prefs.speed)if(same(prefs.speed[k],c.number))delete prefs.speed[k];
 refresh();notify('Contact deleted.')
}
function saveContact(){
 const d=here(),i=d.i,old=contacts[i],phones=d.phones.filter(p=>p.number.trim()),name=[d.first.trim(),d.last.trim()].filter(Boolean).join(' ');
 if(!name&&!phones.length)return notify('Enter a name or phone number.');
 if(phones.some(p=>digitsOf(p.number).length<3||!isNumber(p.number)))return notify('Enter a valid phone number.');
 if(d.email&&!/^[^@\s]+@[^@\s]+\.[^@\s]+$/.test(d.email))return notify('Check the email address.');
 if(!phones.length)phones.push({type:'Mobile',number:''});
 const c={...old,first:d.first.trim(),last:d.last.trim(),name:name||phones[0].number,number:phones[0].number,phones,groups:d.groups,group:d.groups[0]||'',account:d.account,photo:d.photo,wall:d.wall,email:d.email,company:d.company,notes:d.notes};
 if(old){
  calls.filter(r=>same(r.number,old.number)).forEach(r=>r.name=c.name);
  prefs.aliases.forEach(a=>{if(a.name===old.name)a.name=c.name});
  for(const a of [...prefs.memory,...prefs.rules])if(a.who===old.name)a.who=c.name;
  for(const k in prefs.speed)if(same(prefs.speed[k],old.number))prefs.speed[k]=c.number;
  contacts[i]=c;commitView()
 }else{contacts.push(c);save();S.stack.pop();contactCard(contacts.length-1)}
}
