'use strict';
function openSettings(){
  S.previous=S.tab;S.tab='Settings';S.page='';S.search='';draw()
}
function settingsBack(){
  if(S.page){S.page='';draw()}
  else if(S.search){S.search='';draw()}
  else setTab(S.previous)
}
function categoryLink([key,title,icon,summary,color]){
  return `<button onclick="S.page='${key}';draw()" class="line category">
    <span class="category-icon mark" style="background:${color}">${ic(icon,22)}</span>
    <span class="line-label">${title}<small>${summary}</small></span>${chev()}</button>`;
}
function searchSettings(t){S.search=t;$('settings-results').innerHTML=settingsList();document.querySelector('.scroll').scrollTop=0}
function settingsList(){
  let q=S.search.trim().toLowerCase();
  if(!q)return `<div class="category-groups">${section(categoryLink(categories[0]))}${section(categories.slice(1,4).map(categoryLink).join(''))}${section(categories.slice(4).map(categoryLink).join(''))}</div>`;
  const results=settingsIndex.filter(r=>{
    const cat=categories.find(c=>c[0]===r.page)[1];
    const content=[r.title,r.terms,r.group,cat,typeof r.value==='function'?r.value():'',r.options?.join(' ')].join(' ').toLowerCase();
    return q.split(/\s+/).every(word=>content.includes(word));
  });
  return results.length?categories.map(([key,title])=>{
    const rows=results.filter(r=>r.page===key);
    return rows.length?heading(title)+section(rows.map(settingRow).join('')):''
  }).join(''):caption('No matching settings. Try “voice” or “calls”.')
}
function settingsPage(){
  let header=`<div class="nav-top">${icoButton('prev','Back','settingsBack()','round')}${!S.page?'<button class="act" id="screen-select-mobile" onclick="showScreens()">Preview screens</button>':''}${S.page?`<h1>${categories.find(c=>c[0]===S.page)[1]}</h1>`:''}</div>`;
  if(S.page)return header+settingsInner(S.page);
  return header+`<div class="scroll settings-index"><h1>Settings</h1>${searchBox('settings-search','Search settings','searchSettings(this.value)',S.search)}
    <div id="settings-results">${settingsList()}</div></div>`;
}
function settingRow(r){
  if(r.toggle)return `<button class="line" role="switch" aria-checked="${!!prefs.switches[r.key]}" onclick="togglePref('${r.key}',this)">
    <span class="line-label">${r.title}</span><span class="switch"></span></button>`;
  return row(r.icon,r.title,r.action||`optionSheet('${r.key}')`,r.options?prefs.options[r.key]||r.options[0]:r.value?.()||'');
}
function togglePref(key,el){
  prefs.switches[key]=!prefs.switches[key];el.setAttribute('aria-checked',String(prefs.switches[key]));save()
}
function optionSheet(key){
  const r=settingMap.get(key);
  if(r.options)return sheet(r.title,section(r.options.map((v,i)=>choice(v,v===(prefs.options[key]||r.options[0]),`prefs.options['${key}']=settingMap.get('${key}').options[${i}];refresh()`)).join('')));
  configureDevice(key);
}
function editName(){
  sheet('Your name',`<label class="field-label">How should Jarvis refer to you?<input class="field" id="your-name" maxlength="48" value="${esc(prefs.name)}" placeholder="First name"></label>`+
    primary('Done',`prefs.name=$('your-name').value.trim();refresh()`))
}
