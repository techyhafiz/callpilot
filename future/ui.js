'use strict';
Object.assign(svgPaths,{
 incoming:'M19 5 5 19M5 7v12h12',arrowUp:'M5 19 19 5M7 5h12v12',missed:'M4 5l8 8 8-8M4 12V5h7',filter:'M3 6h18M7 12h10m-7 6h4',
 camera:'M3 7h4l2-3h6l2 3h4v13H3ZM16 13a4 4 0 1 1-8 0 4 4 0 0 1 8 0',sim:'M6 3h8l5 5v13H5V3Zm3 9h6v5H9z',copy:'M8 8h12v13H8zM4 16H3V3h12v1',
 contact:'M5 3h14v18H5zM3 7h3M3 12h3M3 17h3M14.5 9a2.5 2.5 0 1 1-5 0 2.5 2.5 0 0 1 5 0ZM8 17q4-7 8 0',
 mail:'M3 5h18v14H3zM3 6l9 7 9-7',folder:'M2 6a2 2 0 0 1 2-2h5l3 3h8a2 2 0 0 1 2 2v9q0 2-2 2H4q-2 0-2-2z',
 minus:'M5 12h14',bell:'M4 17h16l-2-4V9a6 6 0 1 0-12 0v4ZM10 20q2 2 4 0',flash:'M13 2 4 14h7l-1 8 10-13h-8z',
 heart:'M12 21 3 12C-2 4 7 0 12 6 17 0 26 4 21 12Z',image:'M3 4h18v16H3ZM3 17l6-6 5 5 3-3 4 4M16 9h.01',
 archive:'M3 4h18v5H3ZM5 9v11h14V9m-9 5h4',grid:'M4 4h6v6H4zM14 4h6v6h-6zM4 14h6v6H4zM14 17h6m-3-3v6',
 note:'M5 3h14v13l-5 5H5zM9 8h6m-6 4h4m1 9v-5h5',sunrise:'M2 18h20M5 21h14M7 15a5 5 0 0 1 10 0M12 3v3M3 8l2 2m14 0 2-2',
 history:'M3 5v6h6M3 11a9 9 0 1 1 2.4 7.3M12 7v5l3 2'
});
S.stack=[];
const here=()=>S.stack.at(-1);
function openView(page,render,data={}){
  const top=document.querySelector('.scroll')?.scrollTop||0;
  S.stack.push({...data,page,render,top});draw()
}
function popView(){
  const p=S.stack.pop();draw();const box=document.querySelector('.scroll');if(box&&p)box.scrollTop=p.top
}
function commitView(msg){save();popView();if(msg)notify(msg)}
const action=(t,fn,icon='',cls='')=>`<button type="button" class="act ${cls}" onclick="${fn}">${icon?ic(icon,17):''}${esc(t)}</button>`;
const quick=(icn,t,fn)=>`<button onclick="${fn}">${ic(icn,23)}<span>${esc(t)}</span></button>`;
const topBar=(t,actions='',back='popView()')=>`<header class="nav-top top">${icoButton('prev','Back',back,'round')}${t?`<h1>${esc(t)}</h1>`:'<span style="flex:1"></span>'}${actions}</header>`;
const subPage=(t,body,actions='',footer='',back)=>topBar(t,actions,back)+`<div class="scroll subview">${body}</div>${footer?`<div class="pinned">${footer}</div>`:''}`;
const saveBtn=(fn,label='Save')=>action(label,fn,'','solid');
const options=(values,val)=>values.map(v=>`<option value="${esc(v)}" ${val===v?'selected':''}>${esc(v)}</option>`).join('');
const littleOrb=()=>`<span class="little-orb">${orbMarkup}</span>`;
const switchRow=(t,on,fn,info='')=>`<button role="switch" aria-checked="${!!on}" class="line" onclick="${fn}"><span class="line-label">${esc(t)}${info?`<small>${esc(info)}</small>`:''}</span><span class="switch"></span></button>`;
const blank=(i,t,p,btn='')=>`<div class="blank"><span>${ic(i,28)}</span><h2>${esc(t)}</h2><p>${esc(p)}</p>${btn}</div>`;
const pickLine=(label,vals,v,fn,i='')=>`<label class="line pickline">${i?`<span class="mark">${ic(i)}</span>`:''}<span class="line-label">${esc(label)}</span><select aria-label="${esc(label)}" onchange="${fn}">${options(vals,v)}</select>${ic('down',15)}</label>`;
const field=(t,value,fn,hint='',type='text',max=70)=>`<label class="line formline"><span>${esc(t)}</span><input aria-label="${esc(t)}" type="${type}" value="${esc(value)}" autocomplete="off" maxlength="${max}" placeholder="${esc(hint)}" oninput="${fn}"></label>`;
const area=(t,v,fn,hint='')=>`<textarea class="brief" rows="2" aria-label="${esc(t)}" placeholder="${esc(hint)}" maxlength="500" oninput="${fn}">${esc(v)}</textarea>`;
const digitsOf=v=>String(v||'').replace(/\D/g,'');
const same=(a,b)=>!!digitsOf(a)&&digitsOf(a)===digitsOf(b);
const contains=(t,q)=>String(t||'').toLowerCase().includes(q.trim().toLowerCase());
const clone=o=>JSON.parse(JSON.stringify(o));
const displayNum=n=>prefs.switches.format===false?n.replace(/\s/g,''):n;
const shown=c=>S.sample||!c.sample;
const book=()=>contacts.filter(shown);
const historyRows=()=>calls.filter(shown);
const numbers=c=>c.phones||[{type:'Mobile',number:c.number}];
const groupsOf=c=>c.groups||(c.group?[c.group]:[]);
const lookup=v=>book().find(c=>v&&(c.name.toLowerCase()===v.toLowerCase()||numbers(c).some(p=>same(p.number,v))));
const groupsList=()=>groupNames.slice(0,-1);
const palette=['mint','blue','amber','rose','iris','sky','leaf'];
const extraPeople=[['Kabir Mehta','09876','Work'],['Sara Ali','92201','Family'],['Ananya Rao','68402','College'],['Dev Joshi','56203','Work'],['Neha Patel','32983','Friends'],['Zain Khan','12343','Relatives']];
extraPeople.forEach(([name,suffix,group])=>contacts.push({name,number:'+91 98765 '+suffix,group}));
contacts.forEach((c,i)=>{c.sample=true;c.color=palette[i%7];c.favorite=[0,1,3,4].includes(i)});
Object.assign(calls[0],{jarvis:true,urgent:true,summary:'Please call me back before 4 pm.'});
const historySeed=(i,type,time)=>({name:contacts[i].name,number:contacts[i].number,type,time});
calls.splice(2,0,historySeed(3,'Outgoing','Today, 8:40 AM'));
calls.push(historySeed(4,'Incoming','Yesterday, 5:15 PM'),historySeed(5,'Outgoing','Yesterday, 3:08 PM'),historySeed(1,'Missed','Saturday, 9:16 AM'));
calls.forEach(r=>r.sample=true);
if(prefs.book)contacts.splice(0,contacts.length,...prefs.book);
if(prefs.recents)calls.splice(0,calls.length,...prefs.recents);
if(prefs.extraGroups)groupNames.splice(-1,0,...prefs.extraGroups);
prefs.book=contacts;prefs.recents=calls;
if(!prefs.seeded){
  prefs.seeded=true;
  prefs.memory.push({text:'I work until 6 pm.',sample:true});
  prefs.rules.push({text:'Take a message if I’m in class.',live:true,sample:true});
  prefs.aliases.push({text:'Roh',name:'Rohan Patil',sample:true});
  prefs.words.push({text:'CallPilot',sample:true});
  if(!Object.keys(prefs.speed).length)prefs.speed={2:contacts[0].number,3:contacts[1].number};
}
function displayName(c){
  const a=c.name.split(' ');
  if(prefs.options.nameFormat==='First only')return a[0];
  if(prefs.switches.surname&&a.length>1)a.unshift(a.pop());return a.join(' ')
}
function avatar(name,c=lookup(name)){
  const initials=name.trim().split(/\s+/).map(a=>a[0]).slice(0,2).join('').toUpperCase();
  return `<span class="avatar face ${c?.color||'mint'}" aria-hidden="true">${c?.photo?`<img src="${esc(c.photo)}" alt="">`:isNumber(name)?ic('person'):esc(initials)}</span>`
}
function matches(c,q){return !q||contains(c.name,q)||contains(groupsOf(c).join(' '),q)||numbers(c).some(p=>digitsOf(q)&&digitsOf(p.number).includes(digitsOf(q)))}
function personLine(c,fn,sub='',end='',name=''){
 return `<div class="entry"><button class="entry-main" onclick="${fn}">${avatar(c.name,c)}<span class="entry-text">${name||esc(displayName(c))}${sub?`<small>${esc(sub)}</small>`:''}</span></button>${end}</div>`
}
function choosePerson(title,done,filter=()=>true){
  S.pick={done,filter};sheet(title,searchBox('finder','Search contacts','fillPeople(this.value)')+'<div id="people-picker"></div>');fillPeople('')
}
function fillPeople(q){
 const list=book().filter(S.pick.filter).filter(c=>matches(c,q));
 $('people-picker').innerHTML=list.length?section(list.map(c=>personLine(c,`S.pick.done(${contacts.indexOf(c)})`,displayNum(c.number),chev())).join('')):caption('No contacts found.')
}
function copyValue(v){navigator.clipboard?.writeText(v).then(()=>notify('Copied.')).catch(()=>notify('Select the text to copy it.'))}
function downloadData(name,body,type){
 const a=document.createElement('a');a.download=name;a.href=URL.createObjectURL(new Blob([body],{type}));a.click();setTimeout(()=>URL.revokeObjectURL(a.href),4000)
}
function fileData(accept,fn){
 const f=document.createElement('input');f.type='file';f.accept=accept;
 f.onchange=async()=>{if(f.files[0])try{await fn(f.files[0])}catch{notify('Couldn’t read that file. Check its format.')}};f.click()
}
