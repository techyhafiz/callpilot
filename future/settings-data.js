'use strict';
// Each row has one stable key. Contextual shortcuts and search use the same handlers.
const categories=[
  ['jarvis','Jarvis','spark','Voice, personality and memory','#087c78'],
  ['calls','Calls','phone','SIM, keypad and recordings','#279461'],
  ['contacts','Contacts','people','Groups, sync and backups','#427dc7'],
  ['privacy','Privacy & blocking','shield','Spam and blocked numbers','#715fbd'],
  ['looks','Appearance','paint','Home screen and widgets','#c47736'],
  ['advanced','Advanced','sliders','AI services and call setup','#5b6c7d']
];
const link=(key,title,action,icon='',value=()=>'',terms='')=>({key,title,icon,action,value,terms});
const toggle=(key,title,terms='')=>({key,title,toggle:true,terms});
const option=(key,title,options,terms='')=>({key,title,options,terms});
const device=(key,title,detail,terms='')=>({key,title,detail,terms});
const group=(name,...rows)=>({name,rows});
const panels={
  jarvis:[
    group('Personalise',
      link('voice','Voice','voicePicker()','wave',voiceName,'Gemini voice audio sample sound hear listen Charon Aoede'),
      link('persona','Personality','personaPicker()','smile',()=>profile().name,'persona studio style tone'),
      link('language','Language','langPicker()','language',()=>languages[profile().lang],'Hindi English Hinglish adaptive'),
      link('owner','Your name','editName()','person',()=>prefs.name||'','owner name')
    ),
    group('Call handling',
      link('modePicker','Answering mode','modePicker()','mode',()=>modes[prefs.mode][0],'busy driving sleeping exam lecture off auto answer schedule timer'),
      link('rulesGroup','Caller rules','chooseGroup()','people',()=>'', 'caller groups VIPs ring'),
      link('upcoming','Scheduled calls and modes','upcoming()','calendar',()=>prefs.upcoming.length||'','upcoming')
    ),
    group('What Jarvis knows',
      link('memory','Memory',`notes('memory')`,'memory',()=>'', 'facts'),
      link('rules','Instructions',`notes('rules')`,'edit',()=>'', 'train Jarvis rules learn preference teaching FAQ'),
      link('aliases','Nicknames',`notes('aliases')`,'people',()=>'', 'alias contact'),
      link('words','Dictionary',`notes('words')`,'book',()=>'', 'words spelling pronunciation')
    )
  ],
  calls:[
    group('Phone',
      device('default','Default phone app','Choose CallPilot in Android’s default phone app settings.','dialer'),
      device('sim','SIM and calling accounts','Manage the SIM used for outgoing calls in Android settings.','carrier'),
      link('speed','Speed dial','speedDial()','',()=>'', 'keypad'),
      toggle('launch','Open keypad at launch','dialpad'),
      toggle('history','Group repeated calls','history subsequent'),
      toggle('confirm','Confirm before calling','dialog dial')
    ),
    group('Recording',
      device('recordSetup','Set up call recording','CallPilot uses your phone’s recording service. Complete setup on your Android phone.','Shizuku scrcpy'),
      device('recordings','Saved recordings','Recordings saved on your phone appear here.','call audio listen')
    ),
    group('Incoming calls',
      toggle('tap','Tap to answer','disable swipe'),
      toggle('full','Always show full screen','incoming'),
      toggle('max','Use maximum ringtone volume','ring sound audio'),
      toggle('sensor','Disable proximity sensor')
    ),
    group('Sounds and vibration',
      toggle('connect','Vibrate when a call connects'),
      toggle('disconnect','Vibrate when a call ends','disconnect'),
      toggle('haptics','Keypad vibration','haptics dialpad'),
      toggle('beep','Keypad sounds','dialpad beeps')
    )
  ],
  contacts:[
    group('Contacts',
      link('family','Groups and caller rules','chooseGroup()','people',()=>'', 'friends college VIP'),
      option('tapAction','Tap a contact',['Show details','Call','Edit']),
      option('nameFormat','Name format',['First and last','First, middle and last','First only']),
      toggle('surname','Show surname first','last name'),
      toggle('format','Format phone numbers'),
      toggle('shortcuts','Frequent contacts shortcuts','launcher')
    ),
    group('Accounts',
      option('account','Save new contacts to',['Device','Google'],'default'),
      device('google','Google Contacts sync','Choose the Google account to sync on your Android phone.','backup')
    ),
    group('Import and export',
      device('importVCF','Import contacts','Choose a contact file on your phone.','VCF'),
      device('exportVCF','Export contacts','Save your address book as a contact file on your phone.','VCF'),
      device('importJSON','Import call history','Choose a CallPilot history backup on your phone.','JSON'),
      device('exportJSON','Export call history','Save your call history to a backup file on your phone.','JSON')
    )
  ],
  privacy:[
    group('Block calls from',
      toggle('spam','140-series telemarketers','spam promotional block'),
      toggle('unknown','Unknown numbers','spam block unsaved strangers'),
      toggle('private','Hidden numbers','private suppressed block')
    ),
    group('Privacy',
      link('blocks','Blocked numbers',`notes('blocked')`,'shield',()=>prefs.blocked.length||'', 'blocklist'),
      device('permissions','App permissions','Manage microphone, contacts and call access in Android settings.','privacy caller ID')
    )
  ],
  looks:[
    group('Home screen',
      toggle('fav','Show favourites','favorites home'),
      toggle('inbox','Show upcoming calls','action inbox scheduled home'),
      toggle('mode','Show answering mode on Jarvis','mode bar'),
      toggle('heartbeat','Call volume animation','heartbeat')
    ),
    group('Display',
      option('clock','Date and time format',['Device default','12-hour','24-hour']),
      device('appLang','App language','Choose the display language in Android’s app language settings.','use English')
    ),
    group('Widgets',
      device('widget1','Jarvis controls','Add the Jarvis widget to your Android home screen to switch modes and talk to Jarvis.','pin home widget'),
      device('widget2','Action inbox','Pin upcoming calls and urgent messages to your Android home screen.','pin home widget')
    )
  ],
  advanced:[
    group('Call setup',
      link('setup','Call connection','setupGuide()','phone',()=>'', 'bridge wireless ADB setup'),
      device('keys','AI providers and keys','Gemini powers Jarvis. Groq is optional for mixed Hindi and English speech. Enter keys only in the Android app.','API Gemini Groq keys'),
      link('wizard','Run setup again','startWelcome()','',()=>'', 'wizard onboarding')
    ),
    group('Speech',
      toggle('rescue','Improve Hinglish recognition','Groq Whisper rescue speech'),
      toggle('offline','Offline Hindi recognition','IndicConformer-HI STT'),
      device('test','Test microphone and audio','The Android audio test lets you check your microphone or use a WAV file without placing a call.','test bench latency WAV diagnostics')
    )
  ]
};
const settingsIndex=Object.entries(panels).flatMap(([page,groups])=>groups.flatMap(g=>g.rows.map(r=>({...r,page,group:g.name}))));
const settingMap=new Map(settingsIndex.map(r=>[r.key,r]));
