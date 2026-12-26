'use strict';
const vm=require('node:vm'),fs=require('node:fs'),assert=require('node:assert/strict'),path=require('node:path');
const root=path.resolve(__dirname,'..'),read=p=>fs.readFileSync(path.join(root,p),'utf8');
const html=read('public/shop.html'),headers=read('public/_headers');
assert.match(html,/<video id="zwmBarcodeVideo" playsinline autoplay muted/);
assert(html.includes('id="zwmBarcodeScan"')&&html.includes('id="zwmBarcodeDialog"'));
assert(headers.includes('camera=(), microphone=(), geolocation=()'));
for(const route of ['/shop','/shop.html','/ar/shop','/fr/shop'])assert(headers.includes(route+'\n  ! Permissions-Policy\n  Permissions-Policy: camera=(self)'));
let stopped=0, nextStream, decoded='https://example.com', rejectCamera=false;
class El{
 constructor(id){this.id=id;this.listeners={};this.attrs={};this.value='';this.hidden=true;this.disabled=false;this.open=false;this.readyState=2;this.videoWidth=640;this.videoHeight=480;this.srcObject=null}
 addEventListener(event,fn){this.listeners[event]=fn}
 setAttribute(k,v){this.attrs[k]=v} removeAttribute(k){delete this.attrs[k]} getAttribute(k){return this.attrs[k]}
 click(){return this.listeners.click?.()} dispatchEvent(e){return this.listeners[e.type]?.(e)}
 focus(){this.focused=true} select(){}
 showModal(){this.open=true} close(){this.open=false;this.listeners.close?.()}
 play(){this.played=true;return Promise.resolve()} pause(){this.played=false}
 getBoundingClientRect(){return {width:320,height:400,left:0,top:0,right:320,bottom:400}}
 querySelector(){return {getBoundingClientRect:()=>({width:260,height:120,left:30,top:140,right:290,bottom:260})}}
 getContext(){return {drawImage(...args){assert.equal(args.length,9);assert(args[3]>0&&args[4]>0)}}}
}
const els={};const get=id=>els[id]??=new El(id);
const stream=()=>{const track={stop(){stopped++},addEventListener(){}};return {getTracks:()=>[track],getVideoTracks:()=>[track]}};
const window={Html5Qrcode:class{constructor(){this.qrcode={decodeRobustlyAsync:async()=>({text:decoded})}}},Html5QrcodeSupportedFormats:{},isSecureContext:true,addEventListener(){}};
const document={getElementById:get,documentElement:{lang:'en'},addEventListener(){},createElement:()=>new El('canvas')};
const ctx={document,window,navigator:{mediaDevices:{async getUserMedia(config){assert.equal(config.audio,false);if(rejectCamera)throw new Error('Permission denied');return nextStream||stream()}}},Event:class{constructor(type){this.type=type}},MutationObserver:class{observe(){}},setTimeout,clearTimeout};
vm.runInNewContext(read('public/barcode-scanner-v1.js'),ctx);
const wait=()=>new Promise(resolve=>setTimeout(resolve,30));
(async()=>{
 let submitted='';get('productSearch').addEventListener('input',()=>submitted=get('productSearch').value);
 get('zwmBarcodeScan').click();await wait();assert(get('zwmBarcodeDialog').open);assert(get('zwmBarcodeVideo').srcObject);assert(get('zwmBarcodeVideo').played);assert.equal(get('zwmBarcodeReader').getAttribute('data-live'),'true');assert.equal(submitted,'');
 decoded='52111004836497';await new Promise(r=>setTimeout(r,300));assert.equal(submitted,decoded);assert.equal(stopped,1);assert(!get('zwmBarcodeDialog').open);assert.equal(get('zwmBarcodeVideo').srcObject,null);
 decoded='invalid';get('zwmBarcodeScan').click();await wait();get('zwmBarcodeManual').click();assert.equal(stopped,2);assert(get('productSearch').focused);
 let resolveStart;nextStream=new Promise(resolve=>resolveStart=resolve);get('zwmBarcodeScan').click();get('zwmBarcodeClose').click();resolveStart(stream());await wait();assert.equal(stopped,3);assert.equal(get('zwmBarcodeVideo').srcObject,null);nextStream=null;
 rejectCamera=true;get('zwmBarcodeScan').click();await wait();assert.match(get('zwmBarcodeStatus').textContent,/blocked/i);assert(!get('zwmBarcodeRetry').hidden);rejectCamera=false;get('zwmBarcodeRetry').click();await wait();assert(get('zwmBarcodeVideo').srcObject);get('zwmBarcodeClose').click();assert.equal(stopped,4);
 console.log('PASS: visible camera playback, exact barcode selection, permission retry, cancellation, late stream cleanup, and manual fallback');
})().catch(err=>{console.error(err);process.exitCode=1});
