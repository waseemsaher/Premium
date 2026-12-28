const fs=require('node:fs'),vm=require('node:vm'),assert=require('node:assert/strict');
const v={readyState:4,playbackRate:1,getBoundingClientRect:()=>({top:0,bottom:300,left:0,right:400})};
const handlers={}, document={
 createElement:()=>({style:{},remove(){}}),head:{appendChild(){}},body:{appendChild(){}},
 documentElement:{},querySelector:s=>s==='video'?v:null,addEventListener:(n,f)=>handlers[n]=f
};
let pending;
const c=vm.createContext({document,location:{pathname:'/watch'},setInterval(){},
 setTimeout:f=>pending=f,clearTimeout:()=>pending=null});
vm.runInContext('window=globalThis;__ylOptions={};__ylSpeed=1.25;',c);
vm.runInContext(fs.readFileSync('app/src/main/assets/focus.js','utf8'),c);
assert.equal(v.playbackRate,1.25);
v.playbackRate=1.5;
const event=y=>({touches:[{clientX:100,clientY:y}],target:{closest:()=>null}});
handlers.touchstart(event(120));pending();c.__ylApply();
assert.equal(v.playbackRate,2);
handlers.touchend();c.__ylApply();assert.equal(v.playbackRate,1.5);
handlers.touchstart(event(120));handlers.touchmove(event(180));assert.equal(pending,null);
handlers.touchstart(event(120));pending();handlers.touchcancel();assert.equal(v.playbackRate,1.5);
console.log('Hold, manual speed, restore, swipe and cancellation passed');

// A new source can finish loading before the accelerated press ends.
handlers.touchstart(event(120));pending();assert.equal(v.playbackRate,2);
v.currentSrc='new-source';v.playbackRate=1;
handlers.loadedmetadata({target:v});c.__ylApply();handlers.touchend();
assert.equal(v.playbackRate,1.25);
v.playbackRate=1.75;c.__ylApply();assert.equal(v.playbackRate,1.75);

// YouTube sometimes replaces the video node without changing its dimensions.
function node(parentElement) {
 const classes=new Set();
 return {parentElement,children:[],classList:{add:k=>classes.add(k),remove:(...keys)=>keys.forEach(k=>classes.delete(k)),
 contains:k=>classes.has(k),toggle:(k,on)=>on?classes.add(k):classes.delete(k)}};
}
document.documentElement=node(null);
const wrapper=node(document.body);
document.body.children=[wrapper];
let selected=node(wrapper);
wrapper.children=[selected];c.__ylVideo=()=>selected;
c.__ylPipLayout(true);assert.ok(selected.classList.contains('yl-pip-video'));
const old=selected;selected=node(wrapper);wrapper.children=[selected];
handlers.loadedmetadata({target:selected});
assert.ok(selected.classList.contains('yl-pip-video'));
assert.ok(!old.classList.contains('yl-pip-video'));
const late=node(wrapper);selected=late;wrapper.children=[late];
c.__ylApply();assert.ok(late.classList.contains('yl-pip-video'));
c.__ylPipLayout(false);assert.ok(!late.classList.contains('yl-pip-video'));
console.log('Source change during hold and replacement in compact playback passed');
