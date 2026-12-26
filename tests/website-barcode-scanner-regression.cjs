'use strict';
const vm=require('node:vm'),fs=require('node:fs'),assert=require('node:assert/strict'),path=require('node:path');
const root=path.resolve(__dirname,'..'),read=p=>fs.readFileSync(path.join(root,p),'utf8');
const html=read('public/shop.html'),headers=read('public/_headers');
assert(html.includes('id="zwmBarcodeScan"')&&html.includes('id="zwmBarcodeDialog"'));
assert(headers.includes('camera=(), microphone=(), geolocation=()'));
for(const route of ['/shop','/shop.html','/ar/shop','/fr/shop'])assert(headers.includes(route+'\n  ! Permissions-Policy\n  Permissions-Policy: camera=(self)'));
let scanCallback, stops=0, nextStart=null;
class El{
 constructor(id){this.id=id;this.listeners={};this.attrs={};this.value='';this.hidden=true;this.disabled=false;this.open=false;}
 addEventListener(event,fn){this.listeners[event]=fn;}
 setAttribute(k,v){this.attrs[k]=v;}
 getAttribute(k){return this.attrs[k];}
 click(){return this.listeners.click?.()}
 dispatchEvent(e){return this.listeners[e.type]?.(e)}
 replaceChildren(){}
 querySelectorAll(){return []}
 focus(){this.focused=true}
 select(){}
 showModal(){this.open=true}
 close(){this.open=false;this.listeners.close?.()}
}
const els={};const get=id=>els[id]??=new El(id);
class Scanner{
 constructor(){this.isScanning=false}
 async start(camera,config,success){assert.equal(camera.facingMode,'environment');scanCallback=success;if(nextStart)await nextStart;this.isScanning=true}
 async stop(){this.isScanning=false;stops++}
 clear(){}
}
const window={Html5Qrcode:Scanner,Html5QrcodeSupportedFormats:{},isSecureContext:true,addEventListener(){}};
const document={getElementById:get,documentElement:{lang:'en'},addEventListener(){}};
const ctx={document,window,navigator:{mediaDevices:{getUserMedia(){}}},Event:class{constructor(type){this.type=type}},MutationObserver:class{observe(){}}};
vm.runInNewContext(read('public/barcode-scanner-v1.js'),ctx);
const wait=()=>new Promise(resolve=>setImmediate(resolve));
(async()=>{
 let submitted='';get('productSearch').addEventListener('input',()=>submitted=get('productSearch').value);
 await get('zwmBarcodeScan').click();
 assert(get('zwmBarcodeDialog').open);
 scanCallback('https://example.com');assert.equal(submitted,'');
 scanCallback('52111004836497');await wait();
 assert.equal(submitted,'52111004836497');assert.equal(stops,1);assert(!get('zwmBarcodeDialog').open);assert(!get('zwmBarcodeScan').disabled);
 await get('zwmBarcodeScan').click();get('zwmBarcodeManual').click();await wait();assert.equal(stops,2);assert(get('productSearch').focused);
 let resolveStart;nextStart=new Promise(resolve=>resolveStart=resolve);const opening=get('zwmBarcodeScan').click();await wait();get('zwmBarcodeClose').click();resolveStart();await opening;assert.equal(stops,3);assert(!get('zwmBarcodeScan').disabled);
 window.isSecureContext=false;await get('zwmBarcodeScan').click();assert.match(get('zwmBarcodeStatus').textContent,/unavailable/i);assert(get('zwmBarcodeDialog').open);get('zwmBarcodeManual').click();
 console.log('PASS: exact barcode search, invalid scan rejection, cancellation, track cleanup, and manual fallback');
})().catch(err=>{console.error(err);process.exitCode=1});
