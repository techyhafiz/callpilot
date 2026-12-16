'use strict';
const svgPaths={search:'M21 21l-4.3-4.3M19 11a8 8 0 1 1-16 0 8 8 0 0 1 16 0Z',settings:'M12 8a4 4 0 1 0 0 8 4 4 0 0 0 0-8ZM19.4 15a1.7 1.7 0 0 0 .34 1.87l.06.06-1.4 2.42-.09-.02a1.7 1.7 0 0 0-1.78.65l-.05.08H7.5l-.05-.08a1.7 1.7 0 0 0-1.78-.65l-.09.02-1.4-2.42.06-.06A1.7 1.7 0 0 0 4.6 15l-.08-.04v-2.8l.08-.04a1.7 1.7 0 0 0 .34-1.87l-.06-.06 1.4-2.42.09.02a1.7 1.7 0 0 0 1.78-.65l.05-.08h2.8l.05.08a1.7 1.7 0 0 0 1.78.65l.09-.02 1.4 2.42-.06.06a1.7 1.7 0 0 0 .34 1.87l.08.04v2.8Z',home:'M3 10.5 12 3l9 7.5M5.5 9v11h13V9M9.5 20v-7h5v7',people:'M16 21v-2a4 4 0 0 0-4-4H8a4 4 0 0 0-4 4v2M10 11a4 4 0 1 0 0-8 4 4 0 0 0 0 8ZM17 11a3 3 0 0 0 0-6M20 21v-2a4 4 0 0 0-3-3.9',spark:'m12 2 1.9 5.7L20 10l-6.1 2.2L12 18l-2-5.8L4 10l6-2.3L12 2ZM19 16l.8 2.2L22 19l-2.2.8L19 22l-.8-2.2L16 19l2.2-.8L19 16Z',dial:'M6 4h.01M12 4h.01M18 4h.01M6 10h.01M12 10h.01M18 10h.01M6 16h.01M12 16h.01M18 16h.01M12 22h.01',phone:'M22 16.8v3a2 2 0 0 1-2.2 2A19 19 0 0 1 2.2 4.2 2 2 0 0 1 4.2 2h3a2 2 0 0 1 2 1.7l.4 2.7a2 2 0 0 1-.6 1.7L7.7 9.4a15 15 0 0 0 6.9 6.9l1.3-1.3a2 2 0 0 1 1.7-.6l2.7.4a2 2 0 0 1 1.7 2Z',plus:'M12 5v14M5 12h14',back:'M19 12H5m7-7-7 7 7 7',close:'M18 6 6 18M6 6l12 12',chevron:'m9 18 6-6-6-6',down:'m6 9 6 6 6-6',backspace:'M22 4H8l-6 8 6 8h14V4ZM11 9l6 6m0-6-6 6',clock:'M12 22a10 10 0 1 0 0-20 10 10 0 0 0 0 20ZM12 6v6l4 2',userplus:'M15 21v-2a5 5 0 0 0-5-5H8a5 5 0 0 0-5 5v2M9 10a4 4 0 1 0 0-8 4 4 0 0 0 0 8ZM19 8v6m-3-3h6',check:'M5 12l4 4L19 6',send:'m22 2-7 20-4-9-9-4 20-7Zm-11 11L22 2',power:'M12 2v10M6.3 5.8a9 9 0 1 0 11.4 0',car:'m5 17-1 2m15-2 1 2M5 17h14l1-6-2-5H6l-2 5 1 6Zm-1-6h16M7 14h1m8 0h1',moon:'M20 14A8.7 8.7 0 0 1 10 4 9 9 0 1 0 20 14Z',edit:'m4 20 4-.8L19 8l-3-3L5 16l-1 4ZM14.5 6.5l3 3',school:'m2 9 10-5 10 5-10 5L2 9Zm4 2v5c3 3 9 3 12 0v-5m4-2v7',shield:'m12 2 8 3v6c0 5-3.5 8.6-8 11-4.5-2.4-8-6-8-11V5l8-3Z',wave:'M3 10v4m4-7v10m4-13v16m4-13v10m4-7v4',message:'M21 11.5a8.5 8.5 0 0 1-8.5 8.5H4l1.5-3A8.5 8.5 0 1 1 21 11.5Z'};
function I(name,size=20){return `<svg class="svg" style="width:${size}px;height:${size}px" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="${svgPaths[name]||svgPaths.spark}"/></svg>`}const $=id=>document.getElementById(id),esc=x=>String(x??'').replace(/[&<>"']/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));

Object.assign(svgPaths,{
  settings:'M9.6 3.4 10.3 2h3.4l.7 1.4.3 1.4 2.1 1.3 1.5-.5 1.4-.1 1.7 3-.8 1.2-1.1 1v2.6l1.1 1 .8 1.2-1.7 3-1.4-.1-1.5-.5-2.1 1.3-.3 1.4-.7 1.4h-3.4l-.7-1.4-.3-1.4-2.1-1.3-1.5.5-1.4.1-1.7-3 .8-1.2 1.1-1v-2.6l-1.1-1-.8-1.2 1.7-3 1.4.1 1.5.5 2.1-1.3.3-1.4ZM15.5 12a3.5 3.5 0 1 0-7 0 3.5 3.5 0 1 0 7 0',
  spark:'M10 3c.8 5.8 2.2 7.4 8 8.5-5.8 1-7.2 2.7-8 8.5-.9-5.8-2.3-7.5-8-8.5 5.7-1.1 7.1-2.7 8-8.5Zm8-1v5m-2.5-2.5h5M19 16v5m-2.5-2.5h5',
  wave:'M2 10v4m4-8v12m4-16v20m4-15v10m4-13v16m4-10v4',
  message:'M21.5 11.5a9.5 9 0 0 1-9.5 9 10 10 0 0 1-4.6-1.1L2.5 21l1.3-4.5A9 9 0 0 1 2.5 11.5a9.5 9 0 1 1 19 0ZM8 11.5h.1m3.9 0h.1m3.9 0h.1',
  outgoing:'M21 16v3a2 2 0 0 1-2.2 2A18 18 0 0 1 3 5.2 2 2 0 0 1 5 3h2.7a1.6 1.6 0 0 1 1.6 1.4l.6 2.9a1.6 1.6 0 0 1-.4 1.6l-1.8 1.7a14 14 0 0 0 5.7 5.7l1.7-1.8a1.6 1.6 0 0 1 1.6-.4l2.9.6A1.6 1.6 0 0 1 21 16Zm-7-6 7-7m-5.8 0H21v5.8',
  answer:'M5.6 15.8a7 7 0 0 1 12.8 0M2 13.5a11.3 11.3 0 0 1 20 0M8 19h8M12 1v3M4 3l1.4 2M20 3l-1.4 2',
  mode:'M21.3 12A9.3 9.3 0 1 1 12 2.7M18.2 1.8c.4 3 1.1 3.8 4 4.2-2.9.6-3.6 1.2-4 4.2-.6-3-1.3-3.6-4.2-4.2 2.9-.4 3.6-1.2 4.2-4.2ZM8 12a4 4 0 0 0 8 0',
  person:'M16 7.6a4 4 0 1 1-8 0 4 4 0 1 1 8 0Zm-12 13a8 6 0 0 1 16 0',
  smile:'M22 12a10 10 0 1 1-20 0 10 10 0 1 1 20 0ZM8.4 9.1v1.2m7.2-1.2v1.2M8.4 14.4q3.6 4.2 7.2 0',
  language:'M2 5h12M8 2v3M4 8q1.6 4.6 6.1 7.2M12 5Q11 13 3 17m8 4 5.5-13L22 21m-9.4-3.8h7.8',
  globe:'M22 12a10 10 0 1 1-20 0 10 10 0 1 1 20 0ZM2 12h20M12 2c-5.8 5.8-5.8 14.2 0 20 5.8-5.8 5.8-14.2 0-20Z',
  check:'m4 12 5 5L20 6',play:'M7 4.5q0-1.2 1.4-.5l11 7.2q1.2.8 0 1.6L8.4 20q-1.4.7-1.4-.5Z',
  stop:'M6 6h12v12H6Z',prev:'m14.5 5-7 7 7 7',pause:'M8 5v14m8-14v14',
  paint:'M12 22a10 10 0 1 1 9.9-10.8C22.2 16 19 16 16.8 16h-1.5c-3.5 0 2.2 6-3.3 6ZM6.5 12h.1M9 7.5h.1M14.2 6.9h.1M17.8 10.5h.1',
  sliders:'M4 7h7m5 0h4M4 17h4m5 0h7m-4-10a2.5 2.5 0 1 1-5 0 2.5 2.5 0 1 1 5 0Zm-3 10a2.5 2.5 0 1 1-5 0 2.5 2.5 0 1 1 5 0Z',
  calendar:'M5 5h14q2 0 2 2v12q0 2-2 2H5q-2 0-2-2V7q0-2 2-2ZM7 3v4m10-4v4M3 10h18m-14 5h3m4 0h3',
  busy:'M22 12a10 10 0 1 1-20 0 10 10 0 1 1 20 0ZM7.5 12h9',
  mic:'M9 5a3 3 0 1 1 6 0v7a3 3 0 1 1-6 0ZM5 10v2a7 7 0 1 0 14 0v-2m-7 9v3',
  book:'M12 6Q7 3 2 5v14q5-2 10 1 5-3 10-1V5q-5-2-10 1Zm0 0v14',
  memory:'M6 3h12q1 0 1 1v17l-7-4.4L5 21V4q0-1 1-1ZM9 8h6m-6 4h4',
  star:'m12 2 3.1 6.5 7.1 1-5.2 5 .9 7-5.9-3.4-6.2 3.4 1.1-7-5.1-5 7.1-1Z',
  info:'M22 12a10 10 0 1 1-20 0 10 10 0 1 1 20 0ZM12 7h.1M12 11v6',
  bin:'M3 6h18M9 6V3h6v3M5 6l1 15h12l1-15m-9 4v7m4-7v7',
  home:'M3 10q0-1 1-1.7l6.6-5.2q1.4-1.1 2.8 0L20 8.3q1 .7 1 1.7v9q0 2-2 2h-4v-6H9v6H5q-2 0-2-2Z',
  people:'M15 7.8a4.3 4.3 0 1 1-8.6 0 4.3 4.3 0 1 1 8.6 0ZM3 20v-.8a7.7 5 0 1 1 15.4 0v.8ZM18 4.2a4 4 0 0 1 0 7.2m2.2 4a4.3 4.3 0 0 1 1.8 3.9'
});

// Layered Bézier filaments trace the same surface as the voice indicator.
function voiceOrb(){
  const strands=(amount,stroke,curve,opacity=0.5)=>Array.from({length:amount},(_,i)=>{
    const t=i/(amount-1);
    return `<path d="${curve(t)}" stroke="${stroke}" stroke-width="${.48+.38*Math.sin(t*Math.PI)}" opacity="${opacity*(.3+.7*Math.sin(Math.PI*t))}"/>`;
  }).join('');
  return `<svg class="orb" viewBox="0 0 210 210" aria-hidden="true" focusable="false">
    <defs>
      <clipPath id="ball"><circle cx="105" cy="105" r="98"/></clipPath>
      <radialGradient id="water" cx=".32" cy=".15" r=".87">
        <stop stop-color="#f4fffe"/><stop offset=".23" stop-color="#b3fcf3"/>
        <stop offset=".51" stop-color="#5bddd9"/><stop offset=".78" stop-color="#10a5b0"/><stop offset="1" stop-color="#005764"/>
      </radialGradient>
      <linearGradient id="depth" x1=".15" y1=".15" x2=".85" y2=".8">
        <stop stop-color="#37e8cb"/><stop offset=".27" stop-color="#00b7aa"/><stop offset=".65" stop-color="#00777f"/><stop offset="1" stop-color="#003f59"/>
      </linearGradient>
      <linearGradient id="ribbon" x1="0" y1=".55" x2="1" y2=".4">
        <stop stop-color="#007b8e"/><stop offset=".23" stop-color="#03c5bb"/><stop offset=".47" stop-color="#bcfff3"/><stop offset=".75" stop-color="#8cffe8"/><stop offset="1" stop-color="#00a9ad"/>
      </linearGradient>
      <linearGradient id="light" x2=".38" y2="1">
        <stop stop-color="#f3fffe"/><stop offset=".25" stop-color="#78f5ec"/><stop offset=".8" stop-color="#0da9b6"/><stop offset="1" stop-color="#22577d"/>
      </linearGradient>
      <radialGradient id="rim" cx=".54" cy=".47" r=".55">
        <stop offset=".7" stop-color="#fff" stop-opacity="0"/><stop offset=".9" stop-color="#92faf6" stop-opacity=".25"/>
        <stop offset=".97" stop-color="#d7fff8" stop-opacity=".96"/><stop offset="1" stop-color="#fff"/>
      </radialGradient>
      <radialGradient id="shine"><stop stop-color="white"/><stop offset="1" stop-color="white" stop-opacity="0"/></radialGradient>
    </defs>
    <g clip-path="url(#ball)">
      <circle cx="105" cy="105" r="99" fill="url(#water)"/>
      <path d="M-5 129C22 -61 129 202 221 33L231 220H-9Z" fill="url(#depth)"/>
      <g fill="none">
        ${strands(48,'#dbfff6',t=>`M-5 ${129-59*t}C22 ${-61+74*t} 129 ${202-50*t} 221 ${33+93*t}`,.77)}
        ${strands(65,'url(#light)',t=>`M-5 ${129-95*t}C${22+54*t} ${-61+292*t} ${129+41*t} ${202-225*t} 221 ${33+59*t}`,.75)}
      </g>
      <path d="M-6 65C32 208 136 32 218 106L215 240H0Z" fill="url(#depth)"/>
      <path d="M-6 67C32 208 136 32 218 106C148 40 63 249 -6 67Z" fill="url(#ribbon)"/>
      <g fill="none">
        ${strands(59,'#d7fffa',t=>`M-6 ${65+t*102}C${32+29*t} ${208+25*t} ${136+41*t} ${32+133*t} 218 ${106-77*t}`,.61)}
        ${strands(43,'url(#ribbon)',t=>`M-7 ${65+99*t}C${38-28*t} ${249-112*t} ${156+12*t} ${40+196*t} 218 ${104-12*t}`,.92)}
        ${strands(30,'#cbffff',t=>`M-6 ${60+t*6}C25 ${154+50*t} 98 ${24+22*t} 218 ${129-24*t}`,.6)}
      </g>
      <circle cx="105" cy="105" r="98" fill="url(#rim)"/>
      <ellipse cx="83" cy="24" rx="55" ry="16" fill="url(#shine)" opacity=".94" transform="rotate(-15 83 24)"/>
      <ellipse cx="140" cy="183" rx="50" ry="9" fill="url(#shine)" opacity=".75" transform="rotate(-23 140 183)"/>
      <circle cx="105" cy="105" r="96.5" fill="none" stroke="white" stroke-width="1.3" opacity=".55"/>
    </g>
  </svg>`;
}
const orbMarkup=voiceOrb();
