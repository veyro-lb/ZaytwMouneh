/* Real catalogue, native cart, locale-aware and independently scoped seasonal feature. */
(function(){
"use strict";
const sections=[...document.querySelectorAll("[data-festive-section]")];
if(!sections.length)return;
const notice=document.querySelector("[data-festive-notice]");
const key="zwm:festive-2026:notice-seen:v2";
const copy={
 en:{kicker:"New · Holiday collection",title:"Festive Gift Boxes",intro:"A sweet gift for every festive moment.",details:"View details",new:"New",value:"Best value",name10:"Mini gift box",name12:"Classic gift box",name25:"Deluxe gift box",size10:"10 pieces",size12:"12 pieces",size25:"25 pieces",add:"Add to cart",added:"Added ✓",unavailable:"Unavailable",shop:"Shop the collection",swipe:"Swipe to explore all three boxes →",noticeTitle:"A sweet surprise for the holidays",noticeText:"Chocolate-covered dates · No added sugar · From {price}.",noticeLink:"Discover the boxes →",dismiss:"Dismiss festive announcement",grid:"Festive gift boxes",failed:"Could not add the box. Please try again."},
 ar:{kicker:"جديد · تشكيلة الأعياد",title:"علب هدايا للأعياد",intro:"هدية حلوة لكل مناسبة بالأعياد.",details:"عرض التفاصيل",new:"جديد",value:"أفضل قيمة",name10:"علبة هدايا صغيرة",name12:"علبة هدايا كلاسيكية",name25:"علبة هدايا فاخرة",size10:"١٠ قطع",size12:"١٢ قطعة",size25:"٢٥ قطعة",add:"أضف إلى السلة",added:"تمت الإضافة ✓",unavailable:"غير متوفر",shop:"تسوّق التشكيلة",swipe:"اسحب لتصفح العلب الثلاث ←",noticeTitle:"مفاجأة حلوة للأعياد",noticeText:"تمر بالشوكولا، من دون سكر مضاف، ابتداءً من {price}.",noticeLink:"اكتشف العلب ←",dismiss:"إغلاق إعلان الأعياد",grid:"علب هدايا للأعياد",failed:"تعذّر إضافة العلبة. حاول مجدداً."},
 fr:{kicker:"Nouveau · Collection des fêtes",title:"Coffrets festifs",intro:"Un cadeau gourmand pour chaque moment de fête.",details:"Voir les détails",new:"Nouveau",value:"Meilleur prix",name10:"Petit coffret",name12:"Coffret classique",name25:"Coffret prestige",size10:"10 pièces",size12:"12 pièces",size25:"25 pièces",add:"Ajouter au panier",added:"Ajouté ✓",unavailable:"Indisponible",shop:"Voir la collection",swipe:"Faites défiler les trois coffrets →",noticeTitle:"Une douce surprise pour les fêtes",noticeText:"Dattes chocolatées, sans sucres ajoutés, dès {price}.",noticeLink:"Découvrir les coffrets →",dismiss:"Fermer l’annonce festive",grid:"Coffrets festifs",failed:"Impossible d’ajouter le coffret. Réessayez."}
};
const ids=[10,12,25];
const api=()=>window.ZWM_INSTANT_SHOP;
const locale=()=>{let value=document.documentElement.lang||"en";try{value=api()?.locale?.()||value}catch{}return value==="ar"||value==="fr"?value:"en"};
const tr=()=>copy[locale()];
const productId=n=>"festive-gift-box-"+n;
const variantId=n=>productId(n)+"-pieces";
const priceText=n=>"$"+Number(n).toFixed(2);
const localePrefix=()=>locale()==="ar"?"/ar":locale()==="fr"?"/fr":"";
let offers=new Map(),seen=false,noticeAttempts=0,noticeTimer=null,noticeDismissTimer=null;
function readOffers(){
 let rows=[];try{const current=api()?.products?.();if(Array.isArray(current))rows=current}catch{}
 const result=new Map();
 for(const n of ids){const p=rows.find(row=>row?.id===productId(n));const v=Array.isArray(p?.variants)?p.variants.find(row=>row?.id===variantId(n)):null;if(v&&v.price!=null&&Number.isFinite(Number(v.price))&&Number(v.price)>=0)result.set(n,{p,v});}
 return result;
}
function setText(el,value){if(el&&typeof value==="string"&&el.textContent!==value)el.textContent=value}
function refresh(){
 const t=tr();offers=readOffers();
 for(const root of [...sections,...(notice?[notice]:[])]){
   root.lang=locale();root.dir=locale()==="ar"?"rtl":"ltr";
   root.querySelectorAll("[data-festive-copy]").forEach(el=>{
      const k=el.dataset.festiveCopy;
      if(k==="add"||k==="noticeText")return;
      setText(el,t[k]);
   });
 }
 for(const root of sections){
   root.querySelector("[data-festive-grid]")?.setAttribute("aria-label",t.grid);
   root.querySelectorAll("[data-festive-card]").forEach(card=>{
      const n=Number(card.dataset.festiveCard),offer=offers.get(n);
      const links=card.querySelectorAll("[data-festive-product-link]"),image=card.querySelector(".zwm-festive-picture img"),btn=card.querySelector("[data-festive-add]");
      links.forEach(link=>{
        link.href=localePrefix()+"/product/"+productId(n);
        link.setAttribute("aria-label",t.details+" · "+t["name"+n]);
      });
      if(image)image.alt=t["name"+n]+" · "+t["size"+n];
      if(btn){btn.disabled=!offer;setText(btn.querySelector("span"),!offer?t.unavailable:btn.classList.contains("is-added")?t.added:t.add);}
      const price=card.querySelector("[data-festive-price]");
      setText(price,offer?priceText(offer.v.price):"—");
   });
   const shop=root.querySelector("[data-festive-shop]");
   if(shop)shop.href=localePrefix()+"/shop?q=Festive%20Gift%20Box#shop";
 }
 if(notice){
   notice.setAttribute("aria-label",t.title);
   notice.querySelector("[data-festive-dismiss]")?.setAttribute("aria-label",t.dismiss);
   const min=Math.min(...[...offers.values()].map(o=>Number(o.v.price)));
   if(Number.isFinite(min))setText(notice.querySelector('[data-festive-copy="noticeText"]'),t.noticeText.replace("{price}",priceText(min)));
   else notice.hidden=true;
 }
}
function markSeen(){seen=true;try{sessionStorage.setItem(key,"1")}catch{}}
function isSeen(){try{return seen||sessionStorage.getItem(key)==="1"}catch{return seen}}
function closeNotice(){if(notice)notice.hidden=true;markSeen();if(noticeTimer)clearTimeout(noticeTimer);if(noticeDismissTimer)clearTimeout(noticeDismissTimer);}
function blocked(){return ["welcome-open","gh-popup-open","modal-open","cart-open","menu-open","mobile-nav-open","mouneh-modal-open"].some(c=>document.body.classList.contains(c))||[...document.querySelectorAll('[aria-modal="true"]')].some(el=>!el.closest("[hidden]")&&el.getAttribute("aria-hidden")!=="true"&&el.getClientRects().length&&getComputedStyle(el).visibility!=="hidden");}
function maybeNotice(){
 if(!notice||isSeen())return;
 if(document.hidden||offers.size===0||blocked()||document.querySelector("#toast.is-visible")){if(++noticeAttempts<23)noticeTimer=setTimeout(maybeNotice,2000);return;}
 const photo=notice.querySelector("img"),n=offers.has(12)?12:[...offers.keys()][0];
 if(photo&&n!==12)photo.src="/assets/festive-2026/gift-"+n+".webp";
 notice.hidden=false;markSeen();
 // Give visitors time to read without taking over the page; do not dismiss during interaction.
 const autoDismiss=()=>{if(notice.hidden)return;if(notice.matches(":hover")||notice.contains(document.activeElement)){noticeDismissTimer=setTimeout(autoDismiss,3000);return;}closeNotice();};
 noticeDismissTimer=setTimeout(autoDismiss,18000);
}
function init(){
 refresh();
 sections.forEach(root=>{
   root.addEventListener("click",e=>{
     const link=e.target.closest?.("[data-festive-product-link]");
     if(link&&root.contains(link)){
       // Keep real product URLs for sharing, keyboard navigation and no-JS fallback.
       // Ordinary activation opens the same quick-view dialog as the shop.
       if(e.defaultPrevented||e.button!==0||e.metaKey||e.ctrlKey||e.shiftKey||e.altKey)return;
       const n=Number(link.closest("[data-festive-card]")?.dataset.festiveCard);
       if(ids.includes(n)&&readOffers().has(n)&&typeof api()?.view==="function"&&document.getElementById("productModal")){
         e.preventDefault();
         try{api().view(productId(n),null,link)}catch(err){console.warn("Festive quick view unavailable:",err);location.href=link.href;}
       }
       return;
     }
     const btn=e.target.closest?.("[data-festive-add]");
     if(!btn||!root.contains(btn)||btn.disabled||btn.dataset.pending==="1")return;
     const n=Number(btn.dataset.festiveAdd),offer=readOffers().get(n);if(!offer){refresh();return;}
     btn.dataset.pending="1";
     let ok=false;try{ok=api()?.add?.(productId(n),variantId(n),btn)===true;}catch(err){console.warn("Festive cart action failed:",err);}
     const status=root.querySelector("[data-festive-status]");
     if(ok){btn.classList.add("is-added");setText(btn.querySelector("span"),tr().added);setText(status,tr()["name"+n]+" · "+tr().added);}
     else setText(status,tr().failed);
     setTimeout(()=>{delete btn.dataset.pending;btn.classList.remove("is-added");refresh();},800);
   });
   if("IntersectionObserver" in window){
      const observer=new IntersectionObserver(entries=>{if(entries.some(e=>e.isIntersecting)){root.classList.add("is-festive-visible");observer.disconnect();if(notice&&root.id==="festive-gift-boxes")closeNotice();}},{threshold:.18});
      observer.observe(root);
   }
 });
 if(notice){
   notice.querySelector("[data-festive-dismiss]")?.addEventListener("click",closeNotice);
   notice.querySelector("[data-festive-notice-link]")?.addEventListener("click",closeNotice);
   notice.hidden=true;
   noticeTimer=setTimeout(maybeNotice,4500);
   // Never compete with navigation, cart, welcome or quick-view dialogs.
   if("MutationObserver" in window){new MutationObserver(()=>{if(!notice.hidden&&blocked())closeNotice();}).observe(document.body,{attributes:true,attributeFilter:["class"]});}
   document.addEventListener("keydown",e=>{if(e.key==="Escape"&&!notice.hidden)closeNotice();});
 }
 window.addEventListener("zwm:catalog-cache-updated",()=>setTimeout(refresh,0));
 window.addEventListener("zwm:cart-rendered",refresh);
 document.addEventListener("zwm:localechange",()=>setTimeout(refresh,0));
 window.addEventListener("pageshow",refresh);
}
if(document.readyState==="loading")document.addEventListener("DOMContentLoaded",init,{once:true});else init();
})();
