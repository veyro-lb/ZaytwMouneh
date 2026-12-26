/* On-device barcode scanner. Decoder is bundled, but loaded only after customer action. */
(function(){
 "use strict";
 const get=id=>document.getElementById(id);
 const button=get("zwmBarcodeScan"),dialog=get("zwmBarcodeDialog"),reader=get("zwmBarcodeReader"),status=get("zwmBarcodeStatus"),video=get("zwmBarcodeVideo"),retry=get("zwmBarcodeRetry"),input=get("productSearch");
 if(!button||!dialog||!reader||!status||!video||!retry||!input)return;
 const copy={
 en:{scan:"Scan product barcode",title:"Scan a barcode",hint:"Align the barcode inside the frame.",close:"Close scanner",manual:"Enter barcode manually",retry:"Retry camera",preview:"Live camera preview",denied:"Camera is blocked. Allow camera access in your browser’s site settings, then tap Retry camera.",loading:"Starting camera…",active:"Hold the barcode steady.",unavailable:"Camera unavailable. Enter the barcode manually.",decoder:"The scanner could not load. Retry or enter the code manually."},
 ar:{scan:"امسح باركود المنتج",title:"امسح الباركود",hint:"ضع الباركود داخل الإطار.",close:"إغلاق الماسح",manual:"إدخال الباركود يدوياً",retry:"إعادة تشغيل الكاميرا",preview:"صورة الكاميرا المباشرة",decoder:"تعذّر تحميل الماسح. حاول مجدداً أو أدخل الباركود.",loading:"جارٍ تشغيل الكاميرا…",active:"ثبّت الباركود أمام الكاميرا.",unavailable:"الكاميرا غير متاحة. أدخل الباركود يدوياً.",denied:"لم يُسمح باستخدام الكاميرا. أدخل الباركود يدوياً."},
 fr:{scan:"Scanner le code-barres du produit",title:"Scanner un code-barres",hint:"Placez le code-barres dans le cadre.",close:"Fermer le scanner",manual:"Saisir le code-barres",retry:"Réessayer la caméra",preview:"Aperçu de la caméra",decoder:"Le scanner n’a pas chargé. Réessayez ou saisissez le code.",loading:"Démarrage de la caméra…",active:"Maintenez le code-barres immobile.",unavailable:"Caméra indisponible. Saisissez le code-barres.",denied:"Accès à la caméra refusé ou bloqué. Saisissez le code-barres."}
 };
 const words=()=>copy[document.documentElement.lang.toLowerCase().split("-")[0]]||copy.en;
 function localize(){
  const c=words();button.setAttribute("aria-label",c.scan);button.title=c.scan;get("zwmBarcodeTitle").textContent=c.title;get("zwmBarcodeHint").textContent=c.hint;get("zwmBarcodeClose").setAttribute("aria-label",c.close);get("zwmBarcodeClose").title=c.close;get("zwmBarcodeManual").textContent=c.manual;retry.textContent=c.retry;video.setAttribute("aria-label",c.preview);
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
 function closeDialog(){finish();if(dialog.open)dialog.close()}
 function stopTracks(stream){if(stream)for(const track of stream.getTracks())track.stop()}
 function finish(){
  const s=session;
  if(!s)return;
  session=null;s.cancelled=true;
  clearTimeout(s.timer);stopTracks(s.stream);
  video.pause();video.srcObject=null;reader.removeAttribute("data-live");
  button.disabled=false;
 }
 function current(s){return session===s&&!s.cancelled&&dialog.open}
 function applyCode(code){
  const favorites=get("favoritesOnly");
  if(favorites?.getAttribute("aria-pressed")==="true")favorites.click();
  input.value=code;
  input.dispatchEvent(new Event("input",{bubbles:true}));
  const suggestions=get("searchSuggestions");
  if(suggestions)suggestions.hidden=true;
  input.setAttribute("aria-expanded","false");
 }
 async function acquireCamera(){
  try{return await navigator.mediaDevices.getUserMedia({audio:false,video:{facingMode:{ideal:"environment"},width:{ideal:1280},height:{ideal:720}}})}
  catch(error){
   if(!/overconstrained|notfound|constraint/i.test(String(error?.name||error)))throw error;
   return navigator.mediaDevices.getUserMedia({audio:false,video:true});
  }
 }
 function cameraFailure(error){
  const reason=String(error?.name||error)+" "+String(error?.message||"");
  return /notallowed|permission|denied|blocked|security/i.test(reason)?words().denied:words().unavailable;
 }
 // Map the visible gold frame into the source video, including a small quiet-zone margin.
 function frameCrop(v){
  const width=v.videoWidth,height=v.videoHeight,box=v.getBoundingClientRect(),guide=reader.querySelector(".zwm-barcode-guide")?.getBoundingClientRect();
  if(!guide||box.width<=0||box.height<=0||guide.width<=0)return {x:0,y:0,w:width,h:height};
  const scale=Math.max(box.width/width,box.height/height);
  const ox=(width*scale-box.width)/2,oy=(height*scale-box.height)/2;
  const padX=guide.width*.07,padY=guide.height*.25;
  const left=Math.max(0,Math.floor((guide.left-box.left-padX+ox)/scale));
  const top=Math.max(0,Math.floor((guide.top-box.top-padY+oy)/scale));
  const right=Math.min(width,Math.ceil((guide.right-box.left+padX+ox)/scale));
  const bottom=Math.min(height,Math.ceil((guide.bottom-box.top+padY+oy)/scale));
  return {x:left,y:top,w:Math.max(1,right-left),h:Math.max(1,bottom-top)};
 }
 async function scanFrame(s,decoder,canvas,context){
  if(!current(s))return;
  if(video.readyState>=2&&video.videoWidth>0&&video.videoHeight>0){
   const crop=frameCrop(video),scale=Math.min(1,1280/crop.w);
   canvas.width=Math.round(crop.w*scale);canvas.height=Math.round(crop.h*scale);
   try{
    context.drawImage(video,crop.x,crop.y,crop.w,crop.h,0,0,canvas.width,canvas.height);
    const result=await decoder.decodeRobustlyAsync(canvas);
    const code=normalize(result?.text);
    if(code&&current(s)){finish();closeDialog();applyCode(code);return}
   }catch{/* No readable barcode in this frame. */}
  }
  if(current(s))s.timer=setTimeout(()=>void scanFrame(s,decoder,canvas,context),220);
 }
 async function startCamera(){
  if(session)return;
  const s={cancelled:false,stream:null,timer:null};session=s;button.disabled=true;retry.hidden=true;status.textContent=words().loading;
  try{
   if(!window.isSecureContext||!navigator.mediaDevices?.getUserMedia)throw new Error("Camera unavailable");
   // Request permission immediately in the customer's click, before downloading the decoder.
   const stream=await acquireCamera();
   if(!current(s)){stopTracks(stream);return}
   s.stream=stream;
   video.muted=true;video.playsInline=true;video.srcObject=stream;
   await video.play();
   if(!current(s))return;
   reader.setAttribute("data-live","true");
   for(const track of stream.getVideoTracks())track.addEventListener("ended",()=>{if(current(s)){finish();status.textContent=words().unavailable;retry.hidden=false}});
  }catch(error){
   if(current(s)){finish();status.textContent=cameraFailure(error);retry.hidden=false}
   return;
  }
  // Preview remains visible during decoder loading. The bundled version's canvas
  // decoder is pinned to 2.3.8 and used directly, so camera display is independent
  // of its built-in camera UI and no captured images or object URLs are stored.
  try{
   await loadDecoder();
   if(!current(s))return;
   const formats=window.Html5QrcodeSupportedFormats;
   const scanner=new window.Html5Qrcode(reader.id,{formatsToSupport:["EAN_13","EAN_8","UPC_A","UPC_E","CODE_128","CODE_39","CODE_93","ITF","CODABAR"].map(key=>formats[key]),verbose:false,experimentalFeatures:{useBarCodeDetectorIfSupported:false}});
   const decoder=scanner.qrcode;
   if(typeof decoder?.decodeRobustlyAsync!=="function")throw new Error("Decoder unavailable");
   const canvas=document.createElement("canvas"),context=canvas.getContext("2d",{willReadFrequently:true});
   if(!context)throw new Error("Decoder unavailable");
   status.textContent=words().active;
   void scanFrame(s,decoder,canvas,context);
  }catch(error){
   if(current(s)){finish();status.textContent=words().decoder;retry.hidden=false}
  }
 }
 function open(){
  if(dialog.open)return;
  window.ZWM_CLOSE_NAV?.();
  localize();dialog.showModal();void startCamera();
 }
 button.addEventListener("click",open);
 retry.addEventListener("click",()=>void startCamera());
 get("zwmBarcodeClose").addEventListener("click",closeDialog);
 get("zwmBarcodeManual").addEventListener("click",()=>{finish();closeDialog();input.focus();input.select()});
 dialog.addEventListener("close",finish);
 dialog.addEventListener("cancel",finish);
 window.addEventListener("pagehide",finish);
 document.addEventListener("visibilitychange",()=>{if(document.hidden&&dialog.open&&session?.stream){finish();closeDialog()}});
 if(typeof dialog.showModal==="function"){
  localize();new MutationObserver(localize).observe(document.documentElement,{attributes:true,attributeFilter:["lang"]});button.hidden=false;
 }
})();
