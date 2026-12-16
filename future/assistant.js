'use strict';
function jarvis(){
  const active=prefs.mode!==0;
  const detail=active?(prefs.until?'Until '+fmtTime(prefs.until)+' · ':'')+['','Urgent calls only','Urgent calls only','Emergencies only','No interruptions','Emergencies only'][prefs.mode]:'';
  return `<div class="scroll jarvis-scroll">
   <div class="jarvis-page">
    <header class="app-head">
      <div class="brand"><img src="assets/callpilot_logo.png" alt="CallPilot"><h1>Jarvis</h1></div>${gear()}
    </header>
    <div class="hero">
      <button class="orb-button" aria-label="Start voice chat" onclick="talk()">${orbMarkup}</button>
      <div class="hero-actions">
        <button class="btn talk" onclick="talk()">${ic('wave',23)} Talk to Jarvis</button>
        <button class="btn chat-btn" onclick="chat()">${ic('message',21)} Chat</button>
      </div>
    </div>
    <div class="jarvis-lists">
     ${heading('Calls',action(prefs.upcoming.length?'Schedule · '+prefs.upcoming.length:'Schedule','upcoming()','calendar'))}
     ${section(row('outgoing','Call for me','ask()')+
        (prefs.switches.mode||active?row('mode','Answering mode','modePicker()',modes[prefs.mode][0],detail,active?'highlight':''):'') )}
     ${heading('Personalise',action('Memory','notes()','memory'))}
     ${section(row('wave','Voice','voicePicker()',voiceName())+
       row('smile','Personality','personaPicker()',profile().name)+
       row('language','Language','langPicker()',languages[profile().lang]))}
    </div>
   </div>
  </div>`;
}
function voicePicker(){
  const current=profile().voice;
  const rows=voices.map(([label],i)=>`<div class="voice-row ${current===i?'chosen':''}">
    <button class="sample" data-play="${i}" aria-label="Play ${label}" aria-pressed="false" onclick="hear(${i},this)">${ic('play',16)}</button>
    <button class="pick" aria-pressed="${current===i}" onclick="profile().voice=${i};refresh()"><span>${label}</span>${current===i?check():''}</button></div>`).join('');
  sheet('Voice',section(rows,'voice-list'),'voice-sheet');
}
function langPicker(){
  sheet('Language',section(languages.map((l,i)=>choice(l,i===profile().lang,`profile().lang=${i};refresh()`)).join(''))+
    caption('Automatic matches the language your caller speaks.'));
}
function modePicker(){
  sheet('Answering mode',section(modes.map(([name,icon,info],i)=>choice(name,i===prefs.mode,i?`modeDuration(${i})`:'applyMode(0,0)',info,icon)).join(''))+
    caption('Jarvis answers after 3 seconds in any active mode. Caller rules still apply.')+
    primary('Schedule a mode','planMode()','calendar','plain'));
}
