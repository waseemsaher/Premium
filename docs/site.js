const $=s=>document.querySelector(s), all=s=>Array.from(document.querySelectorAll(s));
const root=document.documentElement;
const texts=all('[data-ar]');
texts.forEach(node=>node.dataset.en=node.textContent);
const labels=[
 ['#prev','Previous scene','المشهد السابق'],['#next','Next scene','المشهد التالي'],
 ['#pace','Playback speed','سرعة التشغيل'],['#trim','Clip length','مدة المقطع'],
 ['.thumbs button:first-child','Alpine sunrise','شروق الجبال'],
 ['.thumbs button:nth-child(2)','Ocean wave','موج المحيط'],
 ['.thumbs button:last-child','Desert dunes','كثبان الصحراء']
];
function language(ar){
 root.lang=ar?'ar':'en';root.dir=ar?'rtl':'ltr';
 document.title=ar?'Premium — يوتيوب على مزاجك':'Premium — YouTube, your way.';
 $('#lang span').lang=ar?'en':'ar';
 texts.forEach(node=>node.textContent=node.dataset[root.lang]);
 labels.forEach(([sel,en,arabic])=>$(sel).setAttribute('aria-label',ar?arabic:en));
}
let arabic=navigator.language.startsWith('ar');
try{arabic=(localStorage.getItem('language')||navigator.language).startsWith('ar')}catch{}
language(arabic);
$('#lang').onclick=()=>{language(root.lang!=='ar');try{localStorage.setItem('language',root.lang)}catch{}};
let scene=0;
const thumbs=all('.thumbs button'),photos=all('.photos img');
function show(n){
 scene=(n+photos.length)%photos.length;
 photos.forEach((img,i)=>{img.classList.toggle('current',i===scene);thumbs[i].setAttribute('aria-pressed',i===scene)});
 $('#count').textContent='0'+(scene+1);
 $('.track i').style.width=(scene+1)*100/3+'%';
}
thumbs.forEach((b,i)=>b.onclick=()=>show(i));
$('#next').onclick=()=>show(scene+1);
$('#prev').onclick=()=>show(scene-1);
all('.sheet button').forEach(b=>b.onclick=()=>b.setAttribute('aria-pressed',b.getAttribute('aria-pressed')!=='true'));
const pace=$('#pace'),trim=$('#trim');
function rate(){
 $('.rate output').value=pace.value+'×';
 all('.speeds button').forEach(b=>b.setAttribute('aria-pressed',parseFloat(b.textContent)===+pace.value));
}
pace.oninput=rate;
all('.speeds button').forEach(b=>b.onclick=()=>{pace.value=parseFloat(b.textContent);rate()});
rate();
trim.oninput=()=>{
 const seconds=Number(trim.value);
 $('.film').style.setProperty('--end',seconds/90*100+'%');
 $('.clip output').value=[Math.floor(seconds/60),seconds%60].map(n=>String(n).padStart(2,'0')).join(':');
};
trim.oninput();
