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
