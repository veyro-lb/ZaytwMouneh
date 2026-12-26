/* On-device barcode scanner. Decoder is bundled, but loaded only after customer action. */
(function(){
 "use strict";
 const get=id=>document.getElementById(id);
 const button=get("zwmBarcodeScan"),dialog=get("zwmBarcodeDialog"),reader=get("zwmBarcodeReader"),status=get("zwmBarcodeStatus"),input=get("productSearch");
 if(!button||!dialog||!reader||!status||!input)return;
 const copy={
 en:{scan:"Scan product barcode",title:"Scan a barcode",hint:"Position the product barcode in the camera frame.",close:"Close scanner",manual:"Enter barcode manually",loading:"Starting camera…",active:"Hold the barcode steady.",unavailable:"Camera unavailable. Enter the barcode manually.",denied:"Camera access was denied or blocked. Enter the barcode manually."},
 ar:{scan:"امسح باركود المنتج",title:"امسح الباركود",hint:"ضع باركود المنتج داخل إطار الكاميرا.",close:"إغلاق الماسح",manual:"إدخال الباركود يدوياً",loading:"جارٍ تشغيل الكاميرا…",active:"ثبّت الباركود أمام الكاميرا.",unavailable:"الكاميرا غير متاحة. أدخل الباركود يدوياً.",denied:"لم يُسمح باستخدام الكاميرا. أدخل الباركود يدوياً."},
 fr:{scan:"Scanner le code-barres du produit",title:"Scanner un code-barres",hint:"Placez le code-barres du produit dans le cadre de la caméra.",close:"Fermer le scanner",manual:"Saisir le code-barres",loading:"Démarrage de la caméra…",active:"Maintenez le code-barres immobile.",unavailable:"Caméra indisponible. Saisissez le code-barres.",denied:"Accès à la caméra refusé ou bloqué. Saisissez le code-barres."}
 };
 const words=()=>copy[document.documentElement.lang.toLowerCase().split("-")[0]]||copy.en;
 function localize(){
  const c=words();button.setAttribute("aria-label",c.scan);button.title=c.scan;get("zwmBarcodeTitle").textContent=c.title;get("zwmBarcodeHint").textContent=c.hint;get("zwmBarcodeClose").setAttribute("aria-label",c.close);get("zwmBarcodeClose").title=c.close;get("zwmBarcodeManual").textContent=c.manual;
 }
 function normalize(value){
  const code=String(value??"").replace(/[٠-٩]/g,c=>String(c.charCodeAt(0)-1632)).replace(/[۰-۹]/g,c=>String(c.charCodeAt(0)-1776)).replace(/[\s-]/g,"");
  return /^\d{8,18}$/.test(code)?code:"";
 }
 let libraryPromise,session=null;
 function loadDecoder(){
  if(window.Html5Qrcode)return Promise.resolve();
  if(!libraryPromise)libraryPromise=new Promise((resolve,reject)=>{
   const script=document.createElement("script");
   script.src="/vendor/html5-qrcode-2.3.8.min.js";
   script.onload=()=>window.Html5Qrcode?resolve():reject(new Error("Decoder unavailable"));
   script.onerror=()=>{script.remove();reject(new Error("Decoder unavailable"))};
   document.head.appendChild(script);
  }).catch(error=>{libraryPromise=null;throw error});
  return libraryPromise;
 }
 function closeDialog(){if(dialog.open)dialog.close()}
 async function cleanup(s){
  if(s.cleanup)return s.cleanup;
  s.cleanup=(async()=>{
   try{if(s.scanner?.isScanning)await s.scanner.stop()}catch{}
   // Defensive fallback: release any capture track even if the library stop failed.
   reader.querySelectorAll("video").forEach(video=>{try{video.srcObject?.getTracks().forEach(track=>track.stop());video.srcObject=null}catch{}});
   try{s.scanner?.clear()}catch{}
   reader.replaceChildren();
   if(session===s)session=null;
   button.disabled=false;
  })();
  return s.cleanup;
 }
 function finish(){
  const s=session;
  if(!s)return;
  s.cancelled=true;
  if(!s.starting)void cleanup(s);
 }
 function applyCode(code){
  const favorites=get("favoritesOnly");
  if(favorites?.getAttribute("aria-pressed")==="true")favorites.click();
  input.value=code;
  input.dispatchEvent(new Event("input",{bubbles:true}));
  const suggestions=get("searchSuggestions");
  if(suggestions)suggestions.hidden=true;
  input.setAttribute("aria-expanded","false");
 }
 async function open(){
  if(session||dialog.open)return;
  localize();reader.replaceChildren();status.textContent=words().loading;
  const s={cancelled:false,starting:true,scanner:null,cleanup:null};
  session=s;button.disabled=true;dialog.showModal();
  try{
   if(!window.isSecureContext||!navigator.mediaDevices?.getUserMedia)throw new Error("Camera unavailable");
   await loadDecoder();
   if(s.cancelled)return;
   const formats=window.Html5QrcodeSupportedFormats;
   s.scanner=new window.Html5Qrcode(reader.id,{formatsToSupport:["EAN_13","EAN_8","UPC_A","UPC_E","CODE_128","CODE_39","CODE_93","ITF","CODABAR"].map(key=>formats[key]),verbose:false,experimentalFeatures:{useBarCodeDetectorIfSupported:false}});
   await s.scanner.start({facingMode:"environment"},{fps:8,qrbox:(width,height)=>({width:Math.floor(width*0.85),height:Math.floor(Math.min(height*0.65,width*0.46))})},decoded=>{
    if(s.cancelled||session!==s)return;
    const code=normalize(decoded);
    if(!code)return;
    s.cancelled=true;closeDialog();applyCode(code);
    if(!s.starting)void cleanup(s);
   },()=>{});
   if(!s.cancelled)status.textContent=words().active;
  }catch(error){
   if(!s.cancelled){
    const reason=String(error?.name||error)+" "+String(error?.message||"");
    status.textContent=/notallowed|permission|denied|blocked/i.test(reason)?words().denied:words().unavailable;
   }
  }finally{
   s.starting=false;
   if(s.cancelled||!s.scanner?.isScanning)await cleanup(s);
  }
 }
 button.addEventListener("click",open);
 get("zwmBarcodeClose").addEventListener("click",closeDialog);
 get("zwmBarcodeManual").addEventListener("click",()=>{finish();closeDialog();input.focus();input.select()});
 dialog.addEventListener("close",finish);
 dialog.addEventListener("cancel",finish);
 window.addEventListener("pagehide",finish);
 document.addEventListener("visibilitychange",()=>{if(document.hidden&&dialog.open){finish();closeDialog()}});
 if(typeof dialog.showModal==="function"){
  localize();new MutationObserver(localize).observe(document.documentElement,{attributes:true,attributeFilter:["lang"]});button.hidden=false;
 }
})();
