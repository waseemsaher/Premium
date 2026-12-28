const html=document.documentElement, toggle=document.getElementById('lang');
const texts=Array.from(document.querySelectorAll('[data-ar]'));
for(const node of texts)node.dataset.en=node.textContent;
function language(ar){
  html.lang=ar?'ar':'en';
  html.dir=ar?'rtl':'ltr';
  toggle.textContent=ar?'English':'العربية';
  toggle.lang=ar?'en':'ar';
  for(const node of texts)node.textContent=node.dataset[html.lang];
}
language(navigator.language.startsWith('ar'));
toggle.onclick=()=>language(html.lang!=='ar');
for(const btn of document.querySelectorAll('.sheet button')){
  btn.onclick=()=>btn.setAttribute('aria-pressed',String(btn.getAttribute('aria-pressed')!=='true'));
}
