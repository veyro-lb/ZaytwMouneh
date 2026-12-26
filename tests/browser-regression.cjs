const assert=require("node:assert/strict");
const http=require("node:http"),fs=require("node:fs"),path=require("node:path");
const {chromium,webkit}=require("playwright");
const root=path.join(process.cwd(),"public");
const mime={".html":"text/html; charset=utf-8",".js":"text/javascript; charset=utf-8",".css":"text/css; charset=utf-8",".svg":"image/svg+xml",".json":"application/json; charset=utf-8",".webp":"image/webp",".png":"image/png",".jpg":"image/jpeg",".jpeg":"image/jpeg",".woff2":"font/woff2"};
const server=http.createServer((req,res)=>{const u=new URL(req.url,"http://127.0.0.1");let rel=decodeURIComponent(u.pathname).replace(/^\/+/, "");if(!rel)rel="index.html";if(!path.extname(rel))rel+=".html";const target=path.resolve(root,rel);if(!target.startsWith(root+path.sep)||!fs.existsSync(target)||fs.statSync(target).isDirectory()){res.writeHead(404,{"content-type":"text/plain"});res.end("Not found");return}res.writeHead(200,{"content-type":mime[path.extname(target)]||"application/octet-stream","cache-control":"no-store"});fs.createReadStream(target).pipe(res)});
const listen=()=>new Promise(r=>server.listen(0,"127.0.0.1",r)),close=()=>new Promise(r=>server.close(r));
const routes=fs.readdirSync(root).filter(name=>name.endsWith(".html")&&name!=="admin.html").map(name=>"/"+name);
routes.push("/product.html?product=baking-powder");
if(process.env.ZWM_ROUTES){const chosen=process.env.ZWM_ROUTES.split(",");for(let i=routes.length-1;i>=0;i--)if(!chosen.includes(routes[i]))routes.splice(i,1);}
let viewports=[["360x800",360,800],["390x844",390,844],["430x932",430,932],["tablet",768,1024],["desktop",1280,900]];
if(process.env.ZWM_VIEWPORTS)viewports=viewports.filter(x=>process.env.ZWM_VIEWPORTS.split(",").includes(x[0]));
async function prep(page,base){
 await page.route("**/*",route=>{
  const u=new URL(route.request().url());
  if(u.origin===base)return route.continue();
  if(route.request().resourceType()==="stylesheet")return route.fulfill({status:200,contentType:"text/css",body:""});
  if(u.pathname.includes("/rest/v1/")){
   const body=u.pathname.endsWith("/rpc/zwm_checkout")
    ?JSON.stringify({delivery:{enabled:true,fee:5,zones:[]},payment_methods:[{code:"cash_on_delivery",active:true}]})
    :u.pathname.includes("/rpc/")?JSON.stringify({config:{base_rate:1}}):"[]";
   return route.fulfill({status:200,contentType:"application/json",body});
  }
  return route.fulfill({status:204,body:""});
 });
}
async function audit(page,url,label){const errors=[];page.removeAllListeners("pageerror");page.removeAllListeners("console");page.on("pageerror",e=>errors.push("pageerror: "+e.message));page.on("console",m=>{if(m.type()==="error")errors.push("console: "+m.text())});await page.goto(url,{waitUntil:"domcontentloaded"});await page.waitForTimeout(550);if(new URL(url).pathname==="/checkout.html"){
 assert(await page.locator("#nativeCheckoutForm").isVisible(),label+" populated checkout form hidden");
 assert.equal(await page.locator(".summary-item").count(),1,label+" checkout basket did not load");
 const controls=page.locator("#summaryItems [data-checkout-edit]");
 assert.equal(await controls.count(),3,label+" missing checkout edit controls");
 const metrics=await controls.evaluateAll(els=>els.map(el=>{const r=el.getBoundingClientRect();return {w:r.width,h:r.height,left:r.left,right:r.right}}));
 for(const r of metrics){assert(r.left>=-1&&r.right<=await page.evaluate(()=>innerWidth)+1,label+" checkout button clipped");if(await page.evaluate(()=>innerWidth<=760))assert(r.w>=43.9&&r.h>=43.9,label+" checkout button below 44px")}
 assert.equal(await page.locator("#checkoutWhatsAppUpdates").count(),0,label+" duplicate opt-in returned");
 assert.equal(await page.locator("#mounehRewardsButton").count(),0,label+" floating rewards button returned");
 const plus=page.locator('[data-checkout-edit="plus"]');
 await plus.click();
 assert.equal(await page.evaluate(()=>JSON.parse(localStorage.getItem("zwm-cart-v5")).baking.qty),2,label+" quantity not saved");
 await page.locator('[data-checkout-edit="minus"]').click();
 assert.equal(await page.evaluate(()=>JSON.parse(localStorage.getItem("zwm-cart-v5")).baking.qty),1,label+" decreased quantity not saved");
 const floatingReturn=page.locator(".zwm-returns-fallback-tab");
 if(await floatingReturn.count())assert(!(await floatingReturn.isVisible()),label+" floating returns tab overlaps checkout fields");
}if(new URL(url).pathname==="/shop.html"){
 await page.locator("#productGrid .product-card").first().waitFor({state:"attached",timeout:10000});
 assert(!(await page.locator("#catalogEmpty").isVisible()),label+" false empty catalogue");
}const s=await page.evaluate(()=>{const main=document.querySelector("main")||document.querySelector('[role="main"]')||document.body,r=main.getBoundingClientRect();const offenders=[...document.querySelectorAll("body *")].map(el=>{const b=el.getBoundingClientRect();return{tag:el.tagName,id:el.id||"",cls:String(el.className||"").slice(0,100),left:Math.round(b.left),right:Math.round(b.right),width:Math.round(b.width)}}).filter(x=>x.width>0&&(x.left<-1||x.right>window.innerWidth+1)).sort((a,b)=>Math.max(Math.abs(b.left),b.right-window.innerWidth)-Math.max(Math.abs(a.left),a.right-window.innerWidth)).slice(0,8);return{overflow:document.documentElement.scrollWidth-window.innerWidth,visible:r.width>0&&r.height>0,offenders}});if(s.overflow>1){fs.mkdirSync("browser-artifacts",{recursive:true});await page.screenshot({path:"browser-artifacts/"+label.replace(/[^a-zA-Z0-9]+/g,"-")+".png",fullPage:true})}assert(s.visible,label+" main content hidden");assert(s.overflow<=1,label+" horizontal overflow "+s.overflow+"px offenders="+JSON.stringify(s.offenders));assert.deepEqual(errors,[],label+" browser errors:\n"+errors.join("\n"));
const staticDirectory=/^\/(catalogue|honey|mouneh|olive-oil|olives|pickles|spices|zaatar)\.html$/.test(new URL(url).pathname);
if(staticDirectory){
 const lang=label.split(" ").pop();
 assert.equal(await page.evaluate(()=>localStorage.getItem("zwm-locale-v3")),lang,label+" directory changed saved locale");
 assert(await page.locator('a[hreflang="ar-LB"][href^="/ar/product/"]').count()>0,label+" Arabic product links missing");
 assert(await page.locator('a[hreflang="fr-LB"][href^="/fr/product/"]').count()>0,label+" French product links missing");
}
if(!staticDirectory&&label.endsWith(" ar")&&await page.evaluate(()=>innerWidth<=760)){
 const rtl=await page.evaluate(()=>{
  const root=document.documentElement,main=document.querySelector("main");
  const checks=[...document.querySelectorAll("main .motion-reveal,main .reveal")].filter(el=>el.getClientRects().length&&el.getBoundingClientRect().height>0).map(el=>({visible:Number(getComputedStyle(el).opacity)>0,cls:String(el.className)}));
  const hero=document.getElementById("villageHero"),copy=hero?.querySelector(".page-intro-copy-wrap"),board=hero?.querySelector(".shop-intro-board");
  const fit=el=>{if(!el)return true;const b=el.getBoundingClientRect();return b.width>0&&b.left>=-1&&b.right<=innerWidth+1};
  return {lang:root.lang,dir:root.dir,mainFits:fit(main),heroCopyFits:fit(copy),heroBoardFits:fit(board),invisible:checks.filter(c=>!c.visible)};
 });
 assert.equal(rtl.lang,"ar",label+" Arabic locale lost");assert.equal(rtl.dir,"rtl",label+" Arabic direction lost");
 assert(rtl.mainFits&&rtl.heroCopyFits&&rtl.heroBoardFits,label+" Arabic content outside viewport "+JSON.stringify(rtl));
 assert.deepEqual(rtl.invisible,[],label+" Arabic visible content stuck in reveal state");
}
if(["/index.html","/gift.html"].includes(new URL(url).pathname)){
 const festive=await page.locator("[data-festive-section]").first().evaluate(el=>{
  const r=el.getBoundingClientRect(),grid=el.querySelector("[data-festive-grid]"),g=grid.getBoundingClientRect();
  const cards=[...grid.querySelectorAll("[data-festive-card]")].map(card=>{const b=card.getBoundingClientRect(),img=card.querySelector("img"),button=card.querySelector("[data-festive-add]");return {width:b.width,height:b.height,loaded:img.complete&&img.naturalWidth>0,fit:getComputedStyle(img).objectFit,buttonHeight:button.getBoundingClientRect().height,overflow:card.scrollWidth-card.clientWidth};});
  const previous=el.previousElementSibling;
  return {left:r.left,right:r.right,viewport:innerWidth,gridLeft:g.left,gridRight:g.right,cards,previous:previous?.id,gap:previous?r.top-previous.getBoundingClientRect().bottom:0};
 });
 assert(festive.left>=-1&&festive.right<=festive.viewport+1,label+" festive frame clipped");
 assert(festive.gridLeft>=festive.left-1&&festive.gridRight<=festive.right+1,label+" festive grid outside frame");
 assert.equal(festive.cards.length,3,label+" festive cards missing");
 for(const c of festive.cards){assert(c.width>0&&c.height>0&&c.fit==="contain"&&c.buttonHeight>=43.9&&c.overflow<=1,label+" festive card geometry "+JSON.stringify(c));}
 if(new URL(url).pathname==="/index.html"){assert.equal(festive.previous,"ghPicksStage",label+" festive section must follow olive oil");const order=await page.evaluate(()=>["villageHero","ghPicksStage","festive-gift-boxes","instant-shop"].map(id=>document.getElementById(id)).every((el,i,all)=>el&&(i===0||!!(all[i-1].compareDocumentPosition(el)&Node.DOCUMENT_POSITION_FOLLOWING))));assert(order,label+" incorrect hero / olive oil / festive / products order");assert(Math.abs(festive.gap)<=2,label+" white gap before festive section: "+festive.gap);}
}
if(/ (390x844|desktop) /.test(label)&&["/index.html","/shop.html","/checkout.html","/account.html"].includes(new URL(url).pathname)){
 fs.mkdirSync("browser-artifacts",{recursive:true});
 await page.screenshot({path:"browser-artifacts/"+label.replace(/[^a-zA-Z0-9]+/g,"-")+".png",fullPage:new URL(url).pathname==="/checkout.html"});
}}
async function menuAudit(page,base,name,w,h){await page.goto(base+"/index.html",{waitUntil:"domcontentloaded"});await page.waitForTimeout(180);const toggle=page.locator("#navToggle"),cart=page.locator("#cartButton"),menu=page.locator("#navLinks");await toggle.waitFor({state:"visible"});if(w<=760){for(const [label,loc] of [["menu",toggle],["cart",cart]]){const b=await loc.boundingBox();assert(b&&b.width>=43.99&&b.height>=43.99,name+" "+label+" target below 44px"+(b?" ("+Math.round(b.width)+"x"+Math.round(b.height)+")":""))}}else{const g=await page.evaluate(()=>{const t=document.getElementById("navToggle").getBoundingClientRect(),l=document.querySelector("#navToggle .menu-label").getBoundingClientRect(),i=document.querySelector("#navToggle .menu-icon").getBoundingClientRect();return{tw:t.width,tl:t.left,tr:t.right,ll:l.left,lr:l.right,il:i.left,ir:i.right}});assert(g.tw>=84,name+" desktop menu button too narrow: "+g.tw);assert(g.ll>=g.tl-1&&g.lr<=g.tr+1,name+" desktop menu label escaped button");assert(g.il>=g.tl-1&&g.ir<=g.tr+1,name+" desktop menu icon escaped button")}await toggle.click();await menu.waitFor({state:"visible"});assert(await page.evaluate(()=>document.body.classList.contains("menu-open")),name+" body menu class missing");assert.equal(await page.evaluate(()=>getComputedStyle(document.body).overflow),"hidden",name+" scroll not locked");const layers=await page.evaluate(()=>{const menu=document.getElementById("navLinks"),header=document.querySelector(".site-header"),toggle=document.getElementById("navToggle"),mr=menu.getBoundingClientRect(),hr=header.getBoundingClientRect(),tr=toggle.getBoundingClientRect(),hit=document.elementFromPoint(Math.min(innerWidth-1,Math.max(1,mr.left+Math.min(28,mr.width/2))),Math.min(innerHeight-1,Math.max(1,mr.top+Math.min(28,mr.height/2)))),after=getComputedStyle(document.body,"::after"),hs=getComputedStyle(header);return{menuHit:!!(hit&&menu.contains(hit)),headerZ:parseInt(hs.zIndex,10)||0,backdropZ:parseInt(after.zIndex,10)||0,backdropFilter:after.backdropFilter||after.webkitBackdropFilter||"",headerHeight:hr.height,toggleLeft:tr.left,toggleRight:tr.right}});assert(layers.menuHit,name+" menu must stay above its backdrop");assert(layers.headerZ>layers.backdropZ,name+" header/menu stacking context fell behind backdrop");assert(layers.backdropFilter==="none"||layers.backdropFilter==="",name+" menu backdrop must not blur the storefront");if(w<=760){assert(layers.headerHeight<=100,name+" mobile header unexpectedly tall: "+layers.headerHeight);assert(layers.toggleLeft>=-1&&layers.toggleRight<=w+1,name+" mobile menu button clipped outside viewport")}await page.waitForFunction(()=>{const m=document.getElementById("navLinks"),r=m.getBoundingClientRect();return r.width>0&&r.height>0&&r.left>=-1&&r.right<=innerWidth+1&&r.top>=0&&r.bottom<=innerHeight+1;},{},{timeout:3000});const b=await menu.boundingBox();assert(b&&b.x>=-1&&b.x+b.width<=w+1&&b.y>=0&&b.y+b.height<=h+1,name+" menu outside viewport");if(w>760){const gap=await page.evaluate(()=>document.getElementById("navLinks").getBoundingClientRect().top-document.querySelector(".site-header").getBoundingClientRect().bottom);assert(gap>=8&&gap<=28,name+" desktop menu/header gap out of range: "+gap);assert(b.width<=440,name+" desktop menu unexpectedly wide: "+b.width)}await page.keyboard.press("Escape");assert.equal(await menu.getAttribute("aria-hidden"),"true",name+" Escape close failed");assert(await page.evaluate(()=>document.getElementById("navLinks").inert),name+" closed menu not inert");await toggle.click();await page.mouse.click(w-4,h-4);await page.waitForTimeout(50);assert.equal(await menu.getAttribute("aria-hidden"),"true",name+" outside click close failed")}
async function pointsCardAudit(page,base,label,name,w,h,locale){
 await page.goto(base+'/shop.html',{waitUntil:'domcontentloaded'});
 await page.waitForTimeout(1200);
 assert.equal(await page.locator('.fob-card').count(),0,label+' promotional offer appeared automatically');
 const drawer=page.locator('#mounehRewardsDrawer');
 await drawer.waitFor({state:'attached',timeout:10000});
 assert.equal(await drawer.getAttribute('aria-hidden'),'true',label+' Points opened automatically');
 if(w<=760){
  await page.locator('#navToggle').click();
  await page.evaluate(()=>window.dispatchEvent(new PageTransitionEvent("pageshow",{persisted:false})));
  await page.locator('[data-mobile-menu-points]').click();
 }else await page.locator('#mounehRewardsButton').click();
 await drawer.waitFor({state:'visible',timeout:10000});
 const offer=drawer.locator('.mr-first-order-offer');
 await offer.waitFor({state:'visible',timeout:15000});
 const box=await drawer.boundingBox();
 assert(box&&box.x>=0&&box.x+box.width<=w+1&&box.y>=0&&box.y+box.height<=h+1,label+' '+name+' Points dropdown outside viewport');
 const reward=offer.locator("strong");assert.equal((await reward.textContent()).replace(/\s+/g,""),"+20"+({en:"BONUSPOINTS",ar:"نقطةمكافأة",fr:"POINTSBONUS"}[locale]),label+" incorrect localized first-order reward");
 assert.equal(await page.locator('#navLinks').getAttribute('aria-hidden'),'true',label+' menu overlaps Points');
 assert(!(await page.locator('#mounehRewardsBackdrop').isVisible()),label+' Points should not darken the page');
 await offer.locator('summary').click();
 assert.equal(await offer.locator('details').getAttribute('open'),'');
 assert((await drawer.evaluate(el=>el.scrollWidth-el.clientWidth))<=1,label+' Points dropdown horizontal overflow');
 await page.keyboard.press('Escape');
 assert.equal(await drawer.getAttribute('aria-hidden'),'true',label+' Points Escape did not close');
 await page.reload({waitUntil:'domcontentloaded'});await page.waitForTimeout(1200);
 assert.equal(await page.locator('.fob-card').count(),0,label+' reminder returned after refresh');
 assert.equal(await page.locator('#mounehRewardsDrawer').getAttribute('aria-hidden'),'true',label+' Points reopened after refresh');
}
async function compactCartAudit(page,base,label,w,h,locale){
 if(w>760)return;
 await page.goto(base+"/shop.html",{waitUntil:"domcontentloaded"});
 await page.waitForFunction(()=>typeof window.ZWM_INSTANT_SHOP?.add==="function");
 await page.locator("#cartButton").waitFor({state:"visible"});
 await page.waitForFunction(()=>getComputedStyle(document.body).visibility==="visible"&&document.documentElement.lang!=="");
 const ok=await page.evaluate(()=>window.ZWM_INSTANT_SHOP.add("baking-powder","baking-powder-100-g"));
 assert.equal(ok,true,label+" product add failed");
 const toast=page.locator("#toast.is-visible");
 await toast.waitFor({state:"visible"});
 assert.equal(await toast.locator("#toastText").textContent(),{en:"Added to cart",ar:"تمت الإضافة إلى السلة",fr:"Ajouté au panier"}[locale]);
 assert.equal(await toast.locator(".zwm-toast-cart-action").count(),0,label+" duplicate cart action");
 assert(await toast.evaluate(el=>{const b=el.getBoundingClientRect();return b.left>=-1&&b.right<=innerWidth+1&&b.height<=80}),label+" confirmation is clipped or oversized");
 await page.waitForFunction(()=>!document.querySelector("#toast").classList.contains("is-visible"),{},{timeout:4000});
 await page.locator("#cartButton").click();
 const drawer=page.locator("#cartDrawer.is-open");await drawer.waitFor({state:"visible"});
 assert(await drawer.evaluate(el=>{const b=el.getBoundingClientRect();return b.left>=-1&&b.right<=innerWidth+1&&b.top>=-1&&b.bottom<=innerHeight+1}),label+" cart drawer outside viewport");
 await drawer.locator("#zwmDeliveryProgressTrack").waitFor({state:"visible"});
 assert.equal(await drawer.locator("#zwmDeliveryProgressTrack").getAttribute("aria-label"),{en:"Progress toward free delivery",ar:"التقدم نحو التوصيل المجاني",fr:"Progression vers la livraison gratuite"}[locale]);
 await drawer.locator("#cartClose").click();
 await page.evaluate(()=>window.ZWM_INSTANT_SHOP.view("baking-powder","baking-powder-100-g"));
 const modal=page.locator("#productModal.is-open .product-modal-card");await modal.waitFor({state:"visible"});
 assert(await modal.evaluate(el=>{const b=el.getBoundingClientRect();return b.left>=-1&&b.right<=innerWidth+1&&b.top>=-1&&b.bottom<=innerHeight+1}),label+" quick view outside viewport");
 await modal.locator("#productModalClose").click();
}
async function run(type,label,base){
 const browser=await type.launch({headless:true});
 const failures=[];
 try{
  for(const [name,w,h] of viewports){
   for(const locale of ["en","ar","fr"]){
    const context=await browser.newContext({viewport:{width:w,height:h}});
    await context.addInitScript(lang=>{
     localStorage.setItem("zwm-welcome-seen-v3","1");
     if(location.pathname==="/checkout.html")localStorage.setItem("zwm-cart-v5",JSON.stringify({baking:{productId:"baking-powder",variantId:"baking-powder-100-g",qty:1}}));
     sessionStorage.setItem("zwm-golden-harvest-2026-popup-seen-v1","1");
     localStorage.setItem("zwm-locale-v3",lang);
     localStorage.setItem("zwm-lang-v2",lang==="ar"?"ar":"en");
     localStorage.setItem("zwm:french:v1",lang==="fr"?"1":"0");
    },locale);
    const page=await context.newPage();await prep(page,base);
    const before=failures.length;
    for(const route of routes){const routePage=await context.newPage();await prep(routePage,base);try{await audit(routePage,base+route,label+" "+name+" "+route+" "+locale)}catch(error){failures.push(label+" "+name+" "+route+" "+locale+": "+error.message)}finally{await routePage.close()}}
    try{await menuAudit(page,base,label+" "+name+" "+locale,w,h)}catch(error){failures.push(error.message)}
    try{await pointsCardAudit(page,base,label,name,w,h,locale)}catch(error){failures.push(label+' '+name+' '+locale+' points card: '+error.message)}
    try{await compactCartAudit(page,base,label+' '+name+' '+locale,w,h,locale)}catch(error){failures.push(label+' '+name+' '+locale+' compact cart: '+error.message)}
    console.log(label+" "+name+" "+locale+": "+routes.length+" pages and menu checked; "+(failures.length-before)+" failures");
    await context.close();
   }
  }
 }finally{await browser.close()}
 return failures;
}
async function cameraPreviewAudit(base){
 const browser=await chromium.launch({headless:true,args:["--use-fake-device-for-media-stream","--use-fake-ui-for-media-stream"]});
 const sizes=viewports.map(v=>[v[1],v[2]]);
 if(viewports.some(v=>v[0]==="360x800"))sizes.push([320,568],[844,390]);
 try{
  for(const [width,height] of sizes){
   const context=await browser.newContext({viewport:{width,height},permissions:["camera"]});
   await context.addInitScript(()=>{localStorage.setItem("zwm-welcome-seen-v3","1");sessionStorage.setItem("zwm-golden-harvest-2026-popup-seen-v1","1")});
   const page=await context.newPage();await prep(page,base);
   await page.goto(base+"/shop.html",{waitUntil:"domcontentloaded"});
   await page.locator("#zwmBarcodeScan").click();
   await page.waitForFunction(()=>{const v=document.querySelector("#zwmBarcodeVideo");return v.srcObject&&v.videoWidth>0&&!v.paused&&document.querySelector("#zwmBarcodeReader").dataset.live==="true"},null,{timeout:15000});
   await page.waitForFunction(()=>document.querySelector("#zwmBarcodeStatus").textContent==="Hold the barcode steady.",null,{timeout:15000});
   const video=page.locator("#zwmBarcodeVideo");assert(await video.isVisible(),"Camera preview must be visible");
   const metrics=await page.evaluate(()=>{const box=id=>document.querySelector(id).getBoundingClientRect().toJSON();return {dialog:box("#zwmBarcodeDialog"),video:box("#zwmBarcodeVideo"),guide:box(".zwm-barcode-guide"),close:box("#zwmBarcodeClose"),manual:box("#zwmBarcodeManual"),overflow:document.querySelector("#zwmBarcodeDialog").scrollWidth-document.querySelector("#zwmBarcodeDialog").clientWidth}});
   const fit=r=>r.left>=-1&&r.right<=width+1&&r.top>=-1&&r.bottom<=height+1;
   assert(fit(metrics.dialog)&&fit(metrics.video)&&fit(metrics.close)&&fit(metrics.manual),width+"x"+height+" camera panel or control clipped");
   assert(metrics.video.width>=200&&metrics.video.height>=120&&metrics.guide.width>=150&&metrics.guide.height>=35,width+"x"+height+" camera view or guide too small");
   assert(metrics.manual.height>=44&&metrics.close.height>=44&&metrics.overflow<=1,width+"x"+height+" scanner control or overflow");
   await page.evaluate(()=>window.__testCameraTracks=document.querySelector("#zwmBarcodeVideo").srcObject.getTracks());
   await page.locator("#zwmBarcodeClose").click();
   assert(await page.evaluate(()=>!document.querySelector("#zwmBarcodeVideo").srcObject&&window.__testCameraTracks.every(t=>t.readyState==="ended")),"Closing the scanner must stop the camera");
   await context.close();console.log("Camera preview passed with a virtual camera: "+width+"x"+height);
  }
 }finally{await browser.close()}
}
(async()=>{await listen();const base="http://127.0.0.1:"+server.address().port;try{if(process.env.ZWM_ROUTES||!process.env.ZWM_VIEWPORTS)await cameraPreviewAudit(base);const failures=await run(chromium,"Chromium",base);if(process.env.ZWM_WEBKIT!=="0")failures.push(...await run(webkit,"WebKit",base));assert.deepEqual(failures,[],"Responsive failures:\n"+failures.join("\n"));console.log("Browser regression passed: Chromium/WebKit, EN/AR/FR, 360/390/430/tablet/desktop.")}finally{await close()}})().catch(e=>{console.error(e);process.exitCode=1});
