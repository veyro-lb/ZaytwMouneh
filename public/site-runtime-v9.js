(() => {
  "use strict";
  const CONFIG_SRC = "/admin-config.js";
  const RUNTIME_ASSET_VERSION = String(document.querySelector('meta[name="zwm-release"]')?.content||"20261007-architecture1").trim();
  const CUSTOMER_NOTIFICATIONS_VERSION = "20261007-storefrontstability1";
  const PRODUCT_CACHE = "zwm:cms:product-overrides:v1";
  const SETTINGS_CACHE = "zwm:cms:settings:v1";
  const SESSION_KEY = "zwm:analytics:session:v1";
  const VISITOR_KEY = "zwm:analytics:visitor:v1";
  const ANALYTICS_OWNER_OPT_OUT_KEY = "zwm:analytics:owner-opt-out:v1";
  const RELOAD_KEY = "zwm:cms:last-reload:v1";
  const PREVIEW_RELOAD_KEY = "zwm:cms:preview-last-reload:v1";
  const ADMIN_SYNC_KEY = "zwm:cms:admin-sync:v1";
  const CMS_REFRESH_AT_KEY = "zwm:cms:last-refresh-at:v1";
  const CMS_STALE_MS = 5*60*1000;
  const PREVIEW_MODE = new URLSearchParams(location.search).get("zwm_admin_preview")==="1";
  let previewSettings=null;
  let refreshInFlight=null;
  const persistentChromeRefs={};

  function loadScript(src){
    return new Promise((resolve,reject)=>{
      const s=document.createElement("script");s.src=src;s.async=true;
      s.onload=resolve;s.onerror=reject;document.head.appendChild(s);
    });
  }

  function ensureCustomerNotificationAssets(){
    if(PREVIEW_MODE||document.body?.classList.contains("admin-body"))return;
    if(!document.querySelector('link[href*="notifications-v1.css"]')){
      const link=document.createElement("link");
      link.rel="stylesheet";
      link.href="/notifications-v1.css?v="+CUSTOMER_NOTIFICATIONS_VERSION;
      link.dataset.zwmCustomerNotifications="style";
      document.head.appendChild(link);
    }
    if(document.body?.dataset?.page==="account")return;
    if(!document.querySelector('script[src*="customer-notifications-v1.js"]')){
      const script=document.createElement("script");
      script.src="/customer-notifications-v1.js?v="+CUSTOMER_NOTIFICATIONS_VERSION;
      script.async=true;
      script.dataset.zwmCustomerNotifications="script";
      document.head.appendChild(script);
    }
  }
  function safeParse(raw,fallback){try{return JSON.parse(raw)||fallback}catch{return fallback}}
  function config(){return window.ZWM_CMS_CONFIG||{}}
  function enabled(){const c=config();return !!(c.enabled&&c.supabaseUrl&&c.supabasePublishableKey)}
  function api(path,options={}){
    const c=config();
    const request={
      ...options,
      headers:{
        apikey:c.supabasePublishableKey,
        "Content-Type":"application/json",
        ...(options.headers||{})
      }
    };
    if(!request.method||String(request.method).toUpperCase()==="GET")request.cache="no-store";
    return fetch(c.supabaseUrl.replace(/\/$/,"")+"/rest/v1/"+path,request);
  }
  async function getRows(table,query="select=*"){
    const r=await api(encodeURIComponent(table)+"?"+query);
    if(!r.ok)throw new Error("CMS request failed");
    return r.json();
  }
  function hash(value){
    let h=2166136261;
    const s=JSON.stringify(value);
    for(let i=0;i<s.length;i++){h^=s.charCodeAt(i);h=Math.imul(h,16777619)}
    return (h>>>0).toString(36);
  }

  function cacheSettings(rows){
    const obj=Object.fromEntries((rows||[]).map(r=>[r.key,r.value]));
    localStorage.setItem(SETTINGS_CACHE,JSON.stringify(obj));
    return obj;
  }
  function readSettings(){return safeParse(localStorage.getItem(SETTINGS_CACHE),{})}

  function currentLang(){try{if(window.ZWM_LOCALE?.get)return window.ZWM_LOCALE.get()}catch{}const stored=localStorage.getItem("zwm-locale-v3")||localStorage.getItem("zwm-lang-v2");if(stored==="ar"||stored==="fr")return stored;return document.documentElement.lang==="ar"?"ar":document.documentElement.lang==="fr"?"fr":"en"}
  function syncCommerceLegalFooter(){
    const labels={
      en:{terms:"Terms",privacy:"Privacy",returns:"Returns",contact:"Contact"},
      ar:{terms:"الشروط",privacy:"الخصوصية",returns:"المرتجعات",contact:"تواصل معنا"},
      fr:{terms:"Conditions",privacy:"Confidentialité",returns:"Retours",contact:"Contact"}
    };
    const copy=labels[currentLang()]||labels.en;
    document.querySelectorAll("[data-commerce-legal]").forEach(el=>{
      const key=el.dataset.commerceLegal;
      if(copy[key])el.textContent=copy[key];
    });
  }
  function applySettings(settings=readSettings()){
    const announcement=settings.announcement||{};
    const announcementEl=document.getElementById("announcementText");
    if(announcementEl){
      const lc=currentLang();const text=lc==="ar"?(announcement.ar||announcement.en):lc==="fr"?(announcement.fr||announcement.en||announcement.ar):(announcement.en||announcement.ar);
      announcementEl.textContent=text||"";
      const bar=announcementEl.closest(".announcement");
      if(bar)bar.hidden=announcement.enabled===false||!text;
    }

    const contact=settings.contact||{};
    const configuredNumber=String(contact.whatsapp||"").replace(/\D/g,"");
    // Normalize a saved legacy contact value so cached settings cannot restore an obsolete WhatsApp link on language changes.
    const number=configuredNumber==="96170381412"?"96181581230":configuredNumber;
    if(number){
      const displayNumber=number.startsWith("961")&&number.length>=10
        ?"+961 "+number.slice(3,5)+" "+number.slice(5,8)+" "+number.slice(8)
        :"+"+number;
      document.querySelectorAll('a[href*="wa.me/"],a[href*="api.whatsapp.com"]').forEach(a=>{
        try{
          const url=new URL(a.href,location.href);
          if(url.hostname.includes("wa.me")) url.pathname="/"+number;
          else if(url.hostname.includes("whatsapp.com")) url.searchParams.set("phone",number);
          a.href=url.toString();
          const strong=a.querySelector("strong");
          if(strong&&/\+?\d[\d\s()-]{6,}/.test(strong.textContent||""))strong.textContent=displayNumber;
        }catch{}
      });
    }
    applyPromo(settings.promo||{});
    applyDelivery(settings.delivery||{});
  }

  function applyPromo(promo){
    let box=document.getElementById("zwmCmsPromo");
    const now=Date.now();
    const starts=promo.startsAt?new Date(promo.startsAt).getTime():null;
    const ends=promo.endsAt?new Date(promo.endsAt).getTime():null;
    const inWindow=(!starts||now>=starts)&&(!ends||now<=ends);
    if(!promo.enabled||!inWindow){if(box)box.remove();return}
    const title=currentLang()==="ar"?(promo.titleAr||promo.titleEn):(promo.titleEn||promo.titleAr);
    const body=currentLang()==="ar"?(promo.bodyAr||promo.bodyEn):(promo.bodyEn||promo.bodyAr);
    if(!title&&!body)return;
    const dismissed=sessionStorage.getItem("zwm:promo:dismissed:v1");
    if(!PREVIEW_MODE&&dismissed==="1")return;
    if(!box){
      box=document.createElement("aside");box.id="zwmCmsPromo";
      Object.assign(box.style,{position:"fixed",left:"16px",right:"16px",bottom:"16px",zIndex:"45",maxWidth:"620px",margin:"0 auto",padding:"14px 48px 14px 16px",borderRadius:"16px",background:"#123d23",color:"#fff",boxShadow:"0 16px 45px rgba(0,0,0,.18)",fontFamily:"DM Sans, sans-serif"});
      box.innerHTML='<button type="button" aria-label="Dismiss" style="position:absolute;right:12px;top:10px;border:0;background:transparent;color:#fff;font-size:20px;cursor:pointer">×</button><strong style="display:block;font-size:13px;margin-bottom:3px"></strong><span style="display:block;font-size:11px;line-height:1.45;color:#d8e3da"></span>';
      box.querySelector("button").addEventListener("click",()=>{sessionStorage.setItem("zwm:promo:dismissed:v1","1");box.remove()});
      document.body.appendChild(box);
    }
    box.dir=currentLang()==="ar"?"rtl":"ltr";
    box.querySelector("strong").textContent=title||"";
    box.querySelector("span").textContent=body||"";
  }

  const DEFAULT_FREE_DELIVERY_THRESHOLD=50;

  function deliveryQuote(subtotal=0,area="",delivery=(previewSettings||readSettings()).delivery||{}){
    const amount=Math.max(0,Number(subtotal)||0);
    const configuredFreeAbove=Math.max(0,Number(delivery.freeAbove)||0);
    const freeAbove=configuredFreeAbove>0?configuredFreeAbove:DEFAULT_FREE_DELIVERY_THRESHOLD;
    const minimum=Math.max(0,Number(delivery.minimum)||0);
    const zones=Array.isArray(delivery.zones)?delivery.zones:[];
    const normalized=String(area||"").trim().toLowerCase();
    const zone=normalized?zones.find(z=>{
      const key=String(z?.area||"").trim().toLowerCase();
      return key&&(normalized.includes(key)||key.includes(normalized));
    }):null;
    const baseFee=Math.max(0,Number(zone?.fee ?? delivery.fee)||0);
    const fee=freeAbove>0&&amount>=freeAbove?0:baseFee;
    return {fee,freeAbove,minimum,eta:String(zone?.eta||delivery.eta||"").trim(),zone:zone||null};
  }

  function ensureDeliveryProgressStyles(){
    if(document.getElementById("zwmDeliveryProgressStyles"))return;
    const style=document.createElement("style");
    style.id="zwmDeliveryProgressStyles";
    style.textContent=`
      .zwm-delivery-progress{margin:8px 0 10px;padding:12px 13px;border:1px solid rgba(32,91,51,.17);border-radius:15px;background:linear-gradient(135deg,#f8fbf5 0%,#eef5e9 100%);color:#24372a;box-shadow:0 7px 22px rgba(35,73,44,.06)}
      .zwm-delivery-progress.is-unlocked{border-color:rgba(32,112,57,.32);background:linear-gradient(135deg,#eff8ec 0%,#e5f3df 100%)}
      .zwm-delivery-progress-top{display:grid;grid-template-columns:auto 1fr auto;gap:9px;align-items:center}
      .zwm-delivery-progress-icon{display:grid;place-items:center;width:31px;height:31px;border-radius:10px;background:#fff;border:1px solid rgba(32,91,51,.12);font-size:16px;box-shadow:0 3px 10px rgba(35,73,44,.05)}
      .zwm-delivery-progress-copy{min-width:0}
      .zwm-delivery-progress-copy strong{display:block;font-size:12.5px;line-height:1.25;color:#183e24;font-weight:800}
      .zwm-delivery-progress-copy small{display:block;margin-top:2px;font-size:10.5px;line-height:1.35;color:#68756c}
      .zwm-delivery-progress-value{font-size:10.5px;line-height:1;font-weight:800;color:#1f6935;background:#fff;border:1px solid rgba(32,91,51,.13);border-radius:999px;padding:6px 7px;white-space:nowrap}
      .zwm-delivery-progress-track{position:relative;height:7px;margin-top:10px;border-radius:999px;background:rgba(31,91,49,.12);overflow:hidden}
      .zwm-delivery-progress-fill{display:block;height:100%;width:0;border-radius:inherit;background:linear-gradient(90deg,#6c9347,#1d6b37);transition:width .3s ease}
      .zwm-delivery-progress.is-unlocked .zwm-delivery-progress-fill{background:linear-gradient(90deg,#2e7c45,#155b2d)}
      .zwm-delivery-progress-meta{margin-top:7px;font-size:10px;line-height:1.45;color:#667169}
      .zwm-delivery-progress-meta:empty{display:none}
      html[dir="rtl"] .zwm-delivery-progress{text-align:right}
      @media(max-width:600px){.zwm-delivery-progress{padding:8px 10px;margin:5px 0;border-radius:12px}.zwm-delivery-progress-top{grid-template-columns:minmax(0,1fr) auto;gap:6px}.zwm-delivery-progress-icon{display:none}.zwm-delivery-progress-copy strong{font-size:12px;overflow-wrap:anywhere}.zwm-delivery-progress-copy small{font-size:11px}.zwm-delivery-progress-track{margin-top:6px}.zwm-delivery-progress-meta{font-size:11px}}
      @media(prefers-reduced-motion:reduce){.zwm-delivery-progress-fill{transition:none}}
    `;
    document.head.appendChild(style);
  }

  function renderDeliverySummary(subtotal){
    const form=document.getElementById("orderForm");
    if(!form)return;
    ensureDeliveryProgressStyles();

    let box=document.getElementById("zwmDeliverySummary");
    if(!box){
      box=document.createElement("section");
      box.id="zwmDeliverySummary";
      box.className="zwm-delivery-progress";
      box.setAttribute("role","note");
      box.innerHTML='<div class="zwm-delivery-progress-top"><span class="zwm-delivery-progress-icon" aria-hidden="true">🚚</span><div class="zwm-delivery-progress-copy"><strong id="zwmDeliveryProgressTitle"></strong><small id="zwmDeliveryProgressSub"></small></div><b class="zwm-delivery-progress-value" id="zwmDeliveryProgressValue"></b></div><div class="zwm-delivery-progress-track" id="zwmDeliveryProgressTrack" role="progressbar" aria-valuemin="0" aria-valuemax="50" aria-valuenow="0"><span class="zwm-delivery-progress-fill" id="zwmDeliveryProgressFill"></span></div><div class="zwm-delivery-progress-meta" id="zwmDeliveryProgressMeta"></div>';
      const totalRow=form.querySelector(".cart-total-row");
      if(totalRow?.parentNode)totalRow.parentNode.insertBefore(box,totalRow.nextSibling);
      else form.prepend(box);
    }

    box.hidden=false;
    const settings=(previewSettings||readSettings()).delivery||{};
    const parsedSubtotal=Number.isFinite(Number(subtotal))?Number(subtotal):Number(String(document.getElementById("cartTotal")?.textContent||"0").replace(/[^0-9.]/g,""))||0;
    const areaInput=document.getElementById("customerArea");
    if(areaInput&&!areaInput.dataset.zwmDeliveryBound){
      areaInput.dataset.zwmDeliveryBound="1";
      areaInput.addEventListener("input",()=>renderDeliverySummary());
    }

    const q=deliveryQuote(parsedSubtotal,areaInput?.value||"",settings);
    const locale=currentLang(),ar=locale==="ar",fr=locale==="fr";
    const threshold=q.freeAbove||DEFAULT_FREE_DELIVERY_THRESHOLD;
    const remaining=Math.max(0,threshold-parsedSubtotal);
    const unlocked=parsedSubtotal>=threshold;
    const progress=Math.max(0,Math.min(100,(parsedSubtotal/threshold)*100));

    const title=document.getElementById("zwmDeliveryProgressTitle");
    const sub=document.getElementById("zwmDeliveryProgressSub");
    const value=document.getElementById("zwmDeliveryProgressValue");
    const track=document.getElementById("zwmDeliveryProgressTrack");
    const fill=document.getElementById("zwmDeliveryProgressFill");
    const meta=document.getElementById("zwmDeliveryProgressMeta");

    box.dir=ar?"rtl":"ltr";
    box.classList.toggle("is-unlocked",unlocked);
    if(title)title.textContent=unlocked
      ?(ar?"أصبح التوصيل مجانياً ✓":fr?"Livraison gratuite débloquée ✓":"Free delivery unlocked ✓")
      :(ar?"باقي "+remaining.toFixed(2)+" دولار فقط للتوصيل المجاني":fr?"Plus que "+remaining.toFixed(2)+" $ pour la livraison gratuite":"Only $"+remaining.toFixed(2)+" away from free delivery");
    if(sub)sub.textContent=ar
      ?"توصيل مجاني للطلبات بقيمة "+threshold.toFixed(2)+" دولار أو أكثر"
      :fr?"Livraison gratuite dès "+threshold.toFixed(2)+" $":"Free delivery on orders of $"+threshold.toFixed(2)+" or more";
    if(value)value.textContent=unlocked?(ar?"مجاني":fr?"GRATUIT":"FREE"):Math.round(progress)+"%";
    if(track){
      track.setAttribute("aria-valuemax",String(threshold));
      track.setAttribute("aria-valuenow",String(Math.min(parsedSubtotal,threshold).toFixed(2)));
      track.setAttribute("aria-label",ar?"التقدم نحو التوصيل المجاني":fr?"Progression vers la livraison gratuite":"Progress toward free delivery");
    }
    if(fill)fill.style.width=progress+"%";

    const parts=[];
    if(q.zone?.area)parts.push((ar?"المنطقة":fr?"Zone":"Area")+": "+q.zone.area);
    if(q.minimum>0)parts.push(ar?"الحد الأدنى للطلب: "+q.minimum.toFixed(2)+" دولار":fr?"Commande minimum : "+q.minimum.toFixed(2)+" $":"Minimum order: $"+q.minimum.toFixed(2));
    if(!unlocked&&q.fee>0)parts.push(ar?"رسوم التوصيل: "+q.fee.toFixed(2)+" دولار":fr?"Livraison : "+q.fee.toFixed(2)+" $":"Delivery: $"+q.fee.toFixed(2));
    if(!unlocked&&q.fee===0)parts.push(ar?"رسوم التوصيل تُحسب حسب المنطقة وتظهر نهائياً عند إتمام الطلب":fr?"Frais de livraison calculés selon la zone et confirmés à la commande":"Delivery is calculated by area and shown finally at checkout");
    if(q.eta)parts.push((ar?"الوقت المتوقع":fr?"Livraison estimée":"Estimated delivery")+": "+q.eta);
    if(meta)meta.textContent=parts.join(" · ");
  }

  function applyDelivery(){
    renderDeliverySummary();
  }

  async function refreshCms({force=false}={}){
    if(refreshInFlight)return refreshInFlight;
    const last=Number(localStorage.getItem(CMS_REFRESH_AT_KEY)||0);
    if(!force&&last&&Date.now()-last<CMS_STALE_MS)return previewSettings||readSettings();
    refreshInFlight=(async()=>{
      const c=config(),t=c.tables||{};
      const [overrides,settingsRows]=await Promise.all([
        getRows(t.products||"product_overrides","select=product_id,action,payload,updated_at&order=updated_at.desc"),
        getRows(t.settings||"site_settings","select=key,value,updated_at")
      ]);
      const previous=safeParse(localStorage.getItem(PRODUCT_CACHE),[]);
      const prevSig=hash(previous),nextSig=hash(overrides);
      localStorage.setItem(PRODUCT_CACHE,JSON.stringify(overrides));
      const settings=cacheSettings(settingsRows);
      applySettings(previewSettings||settings);
      if(prevSig!==nextSig){
        document.documentElement.dataset.zwmCatalogCache=nextSig;
        try{
          window.dispatchEvent(new CustomEvent("zwm:catalog-cache-updated",{detail:{signature:nextSig}}));
        }catch{}
      }
      try{localStorage.setItem(CMS_REFRESH_AT_KEY,String(Date.now()))}catch{}
      return settings;
      if(document.readyState==="loading")document.addEventListener("DOMContentLoaded",syncCommerceLegalFooter,{once:true});else syncCommerceLegalFooter();
})();
    try{return await refreshInFlight}finally{refreshInFlight=null}
  }

  const SESSION_TIMEOUT_MS=30*60*1000;
  function newSessionId(){
    return crypto.randomUUID?.()||("s-"+Date.now().toString(36)+"-"+Math.random().toString(36).slice(2));
  }
  function sessionId(){
    const now=Date.now();
    let record=null;
    let raw=null;try{raw=localStorage.getItem(SESSION_KEY)}catch{}
    if(raw){
      try{
        const parsed=JSON.parse(raw);
        if(parsed&&typeof parsed==="object"&&parsed.id)record=parsed;
        else if(typeof parsed==="string")record={id:parsed,last:now};
      }catch{
        if(raw.length<=80)record={id:raw,last:0};
      }
    }
    if(!record?.id||!Number.isFinite(Number(record.last))||now-Number(record.last)>SESSION_TIMEOUT_MS){
      record={id:newSessionId(),last:now};
    }else{
      record.last=now;
    }
    try{localStorage.setItem(SESSION_KEY,JSON.stringify(record))}catch{}
    return String(record.id).slice(0,80);
  }
  // A random first-party browser ID identifies repeat visits without IP,
  // fingerprinting, account identifiers, or cross-site tracking.
  // If storage is unavailable, omit the ID rather than falsely counting
  // every page load as a new person.
  function visitorId(){
    try{
      const saved=localStorage.getItem(VISITOR_KEY);
      if(saved&&/^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i.test(saved))return saved;
      const id=globalThis.crypto?.randomUUID?.();
      if(!id)return null;
      localStorage.setItem(VISITOR_KEY,id);
      return id;
    }catch{return null;}
  }
  function referrerHost(){
    if(!document.referrer)return "";
    try{return new URL(document.referrer).hostname.slice(0,180)}catch{return ""}
  }
  function eventMeta(meta={}){
    const out={};
    for(const [k,v] of Object.entries(meta)){
      if(["product_id","category","query_length","source","view_id"].includes(k)&&["string","number","boolean"].includes(typeof v))out[k]=typeof v==="string"?v.slice(0,160):v;
    }
    return out;
  }
  // Owner devices opt out after a verified dashboard login. Owners can also opt
  // out before login with ?zwm_analytics=off (and opt back in with =on).
  function analyticsOptedOut(){
    if(document.body?.classList.contains("admin-body"))return true;
    try{
      const choice=new URLSearchParams(location.search).get("zwm_analytics");
      if(choice==="off")localStorage.setItem(ANALYTICS_OWNER_OPT_OUT_KEY,"1");
      if(choice==="on")localStorage.removeItem(ANALYTICS_OWNER_OPT_OUT_KEY);
      return localStorage.getItem(ANALYTICS_OWNER_OPT_OUT_KEY)==="1";
    }catch{return false;}
  }
  function automatedTraffic(){return navigator.webdriver===true||/bot\b|crawler|spider|slurp|headlesschrome|lighthouse|pagespeed|prerender/i.test(navigator.userAgent||"")}
  function track(eventName,meta={}){
    const c=config();if(PREVIEW_MODE||automatedTraffic()||analyticsOptedOut()||!enabled()||c.analytics?.enabled===false)return;
    const row={event_name:eventName,page_path:location.pathname.slice(0,300),session_id:sessionId(),referrer_host:referrerHost(),meta:eventMeta(meta)};
    // Associate only page views with a visitor ID; customer actions remain unlinked.
    if(eventName==="page_view"){
      const id=visitorId();
      if(id)row.visitor_id=id;
    }
    api(encodeURIComponent(c.tables?.events||"site_events"),{method:"POST",keepalive:eventName==="add_to_cart"||eventName==="page_view"||eventName==="page_engaged",headers:{Prefer:"return=minimal"},body:JSON.stringify(row)}).catch(()=>{});
  }

  function recordOrder(order){
    const c=config();
    if(PREVIEW_MODE||!enabled()||!order?.reference||!Array.isArray(order.items)||!order.items.length)return Promise.resolve(false);
    const row={
      reference:String(order.reference).slice(0,40),
      kind:order.kind==="gift"?"gift":"order",
      status:"new",
      customer_name:String(order.customer_name||"").slice(0,120),
      customer_phone:String(order.customer_phone||"").slice(0,40),
      area:String(order.area||"").slice(0,180),
      notes:String(order.notes||"").slice(0,800),
      items:order.items.slice(0,100).map(item=>({
        product_id:String(item.product_id||"").slice(0,160),
        name:String(item.name||"").slice(0,180),
        size:String(item.size||"").slice(0,100),
        qty:Math.max(1,Math.min(999,Number(item.qty)||1)),
        unit_price:Math.max(0,Number(item.unit_price)||0),
        subtotal:Math.max(0,Number(item.subtotal)||0)
      })),
      total:Math.max(0,Number(order.total)||0),
      currency:"USD",
      language:order.language==="ar"?"ar":"en",
      extra:order.extra&&typeof order.extra==="object"?order.extra:{},
      submitted_at:new Date().toISOString(),
      updated_at:new Date().toISOString()
    };
    track("whatsapp_click",{source:row.kind==="gift"?"gift_order":"cart_order"});
    return api(encodeURIComponent(c.tables?.orders||"orders"),{
      method:"POST",
      keepalive:true,
      headers:{Prefer:"return=minimal"},
      body:JSON.stringify(row)
    }).then(r=>r.ok||r.status===409).catch(()=>false);
  }

  window.ZWM_CMS={recordOrder,track,getSettings:()=>previewSettings||readSettings(),deliveryQuote,renderDeliverySummary,refresh:refreshCms};

  function bindAnalytics(){
    if(window.__ZWM_ANALYTICS_BOUND__)return;
    window.__ZWM_ANALYTICS_BOUND__=true;
    if(PREVIEW_MODE||automatedTraffic()||analyticsOptedOut())return;
    const viewId=newSessionId();
    let viewed=false,engaged=false;
    function recordVisibleView(){
      if(viewed||document.visibilityState==="hidden"||document.prerendering)return;
      viewed=true;
      track("page_view",{source:"visible_page_v2",view_id:viewId});
      const match=location.pathname.match(/^\/(?:ar\/|fr\/)?product\/([^/]+)\/?$/);
      if(match)track("product_view",{product_id:match[1],source:"product_page",view_id:viewId});
    }
    function recordEngagement(e){
      if(engaged||!e.isTrusted||document.visibilityState==="hidden"||document.prerendering)return;
      recordVisibleView();if(!viewed)return;
      engaged=true;
      track("page_engaged",{source:"trusted_interaction",view_id:viewId});
    }
    recordVisibleView();
    document.addEventListener("visibilitychange",recordVisibleView);
    document.addEventListener("prerenderingchange",recordVisibleView);
    for(const name of ["pointerdown","touchstart","keydown","wheel","click"])document.addEventListener(name,recordEngagement,{passive:true});
    document.addEventListener("click",e=>{
      if(!e.isTrusted)return;
      const a=e.target.closest("a");
      if(a&&/wa\.me|whatsapp\.com/i.test(a.href||""))track("whatsapp_click",{source:"link"});
      // Do not count Add button clicks here: only successful cart writes are
      // measured by app.js and product-page-v1.js, avoiding missing buttons,
      // rejected adds, and duplicate counts.
      // Dedicated product pages are measured on visible load, not arbitrary card clicks.
    },{passive:true});
    let timer;
    document.addEventListener("input",e=>{
      if(!e.isTrusted)return;
      if(e.target.matches('input[type="search"],#searchInput,#catalogSearch,#productSearch')){
        clearTimeout(timer);
        timer=setTimeout(()=>{const q=e.target.value.trim();if(q.length>=2)track("search",{query_length:q.length})},700);
      }
    },{passive:true});
  }

  function applyPreviewLanguage(lang){
    const next=lang==="ar"?"ar":"en";
    const key="zwm-lang-v2";
    const previous=localStorage.getItem(key);
    if(typeof window.applyLanguage==="function"){
      window.applyLanguage(next,{immediate:true});
      if(previous===null)localStorage.removeItem(key);else localStorage.setItem(key,previous);
    }else{
      document.documentElement.lang=next;
      document.documentElement.dir=next==="ar"?"rtl":"ltr";
    }
  }

  if(PREVIEW_MODE){
    window.addEventListener("message",event=>{
      if(event.origin!==location.origin||event.data?.type!=="zwm-admin-preview")return;
      previewSettings=event.data.settings&&typeof event.data.settings==="object"?event.data.settings:{};
      applyPreviewLanguage(event.data.lang);
      applySettings(previewSettings);
    });
  }

  function rememberPersistentShell(){
    const header=document.querySelector(".site-header");
    const nav=header?.querySelector(".nav");
    const footer=document.querySelector("footer.footer");
    if(header&&!persistentChromeRefs.header)persistentChromeRefs.header=header;
    if(nav&&!persistentChromeRefs.nav)persistentChromeRefs.nav=nav;
    if(footer&&!persistentChromeRefs.footer)persistentChromeRefs.footer=footer;
    const n=persistentChromeRefs.nav||nav;
    if(n){
      if(!persistentChromeRefs.brand)persistentChromeRefs.brand=n.querySelector(".brand");
      if(!persistentChromeRefs.navToggle)persistentChromeRefs.navToggle=n.querySelector("#navToggle");
      if(!persistentChromeRefs.navLinks)persistentChromeRefs.navLinks=n.querySelector("#navLinks");
      if(!persistentChromeRefs.navActions)persistentChromeRefs.navActions=n.querySelector(".nav-actions");
      const actions=persistentChromeRefs.navActions||n.querySelector(".nav-actions");
      if(actions){
        if(!persistentChromeRefs.search)persistentChromeRefs.search=actions.querySelector(".nav-search");
        if(!persistentChromeRefs.instagram)persistentChromeRefs.instagram=actions.querySelector(".nav-instagram");
        if(!persistentChromeRefs.language)persistentChromeRefs.language=actions.querySelector("#languageSwitch");
        if(!persistentChromeRefs.points)persistentChromeRefs.points=actions.querySelector("#mounehRewardsButton");
        if(!persistentChromeRefs.account)persistentChromeRefs.account=actions.querySelector("#mounehAccountButton");
        if(!persistentChromeRefs.cart)persistentChromeRefs.cart=actions.querySelector("#cartButton");
      }
      const links=persistentChromeRefs.navLinks||n.querySelector("#navLinks");
      if(links&&!persistentChromeRefs.primaryLinks){
        persistentChromeRefs.primaryLinks=Array.from(links.children).filter(el=>el.matches?.("a[href]"));
        persistentChromeRefs.menuHeading=links.querySelector(".menu-heading");
        persistentChromeRefs.menuUtility=links.querySelector(".menu-utility");
      }
    }
  }

  function restorePersistentShell(){
    rememberPersistentShell();
    const header=persistentChromeRefs.header;
    if(header&&!document.contains(header)){
      const main=document.querySelector("main");
      document.body.insertBefore(header,main||document.body.firstChild);
    }
    const footer=persistentChromeRefs.footer;
    if(footer&&!document.contains(footer)){
      const before=document.querySelector("#cartBackdrop,.cart-backdrop,.cart-drawer,.product-modal");
      document.body.insertBefore(footer,before||null);
    }
    const nav=persistentChromeRefs.nav;
    const headerNow=persistentChromeRefs.header;
    if(nav&&headerNow&&!document.contains(nav))headerNow.appendChild(nav);
    if(nav){
      const brand=persistentChromeRefs.brand;
      const toggle=persistentChromeRefs.navToggle;
      const links=persistentChromeRefs.navLinks;
      const actions=persistentChromeRefs.navActions;
      if(brand&&!document.contains(brand))nav.prepend(brand);
      if(toggle&&!document.contains(toggle))nav.insertBefore(toggle,links&&document.contains(links)?links:(actions&&document.contains(actions)?actions:null));
      if(links&&!document.contains(links))nav.insertBefore(links,actions&&document.contains(actions)?actions:null);
      if(actions&&!document.contains(actions))nav.appendChild(actions);
      if(links&&document.contains(links)){
        const utility=persistentChromeRefs.menuUtility;
        (persistentChromeRefs.primaryLinks||[]).forEach(link=>{
          if(!document.contains(link))links.insertBefore(link,utility&&document.contains(utility)?utility:null);
        });
        const heading=persistentChromeRefs.menuHeading;
        if(heading&&!document.contains(heading))links.prepend(heading);
        if(utility&&!document.contains(utility))links.appendChild(utility);
      }
      if(actions&&document.contains(actions)){
        const ordered=[persistentChromeRefs.search,persistentChromeRefs.instagram,persistentChromeRefs.language,persistentChromeRefs.points,persistentChromeRefs.account,persistentChromeRefs.cart].filter(Boolean);
        ordered.forEach(el=>{if(!document.contains(el))actions.appendChild(el)});
        const currentKnown=Array.from(actions.children).filter(el=>ordered.includes(el));
        const orderMatches=currentKnown.length===ordered.length&&ordered.every((el,index)=>currentKnown[index]===el);
        if(!orderMatches)ordered.forEach(el=>actions.appendChild(el));
      }
    }
  }

  function ensureLegalFooter(){
    restorePersistentShell();
    const footer=document.querySelector("footer.footer");
    if(!footer)return null;
    footer.querySelectorAll('.footer-column a[href*="privacy.html"],.footer-column a[href*="terms.html"],.premium-recipes-footer').forEach(link=>link.remove());
    const grid=footer.querySelector(".footer-grid,.footer-inner")||footer;
    let bar=footer.querySelector("[data-footer-legal]");
    if(!bar){
      bar=document.createElement("div");
      bar.className="footer-legal-bar";
      bar.setAttribute("data-footer-legal","");
      const copyright=grid.querySelector(".copyright");
      if(copyright)grid.insertBefore(bar,copyright);else grid.appendChild(bar);
    }
    const ensureLink=(kind,href,en,arText)=>{
      let link=bar.querySelector('[data-legal-link="'+kind+'"]')||bar.querySelector('a[href="'+href+'"],a[href="'+href.replace(/^\//,"")+'"]');
      if(!link){
        link=document.createElement("a");
        link.className="footer-legal-button";
        link.href=href;
        bar.appendChild(link);
      }
      link.classList.add("footer-legal-button");
      link.setAttribute("data-legal-link",kind);
      link.setAttribute("href",href);
      link.removeAttribute("hidden");
      link.style.setProperty("display","inline-flex","important");
      link.style.setProperty("visibility","visible","important");
      link.style.setProperty("opacity","1","important");
      link.style.setProperty("pointer-events","auto","important");
      if(!link.querySelector(".only-en")||!link.querySelector(".only-ar")){
        link.innerHTML='<span class="only-en">'+en+'</span><span class="only-ar" lang="ar">'+arText+'</span>';
      }
      return link;
    };
    let label=bar.querySelector(".footer-legal-label");
    if(!label){
      label=document.createElement("strong");
      label.className="footer-legal-label";
      label.innerHTML='<span class="only-en">Legal & Rewards</span><span class="only-ar" lang="ar">الشروط والمكافآت</span>';
      bar.prepend(label);
    }
    ensureLink("privacy","/privacy?rev=20261004-legal7","Privacy Policy","سياسة الخصوصية");
    ensureLink("terms","/terms?rev=20261004-legal7","Terms of Service","شروط الخدمة");
    ensureLink("rewards","/terms?rev=20261004-legal7#terms-rewards","Mouneh Points Rules 🌿","قواعد نقاط المونة 🌿");
    bar.removeAttribute("hidden");
    bar.style.setProperty("display","flex","important");
    bar.style.setProperty("visibility","visible","important");
    bar.style.setProperty("opacity","1","important");
    return bar;
  }

  function ensureFreshLegalPage(){
    const page=document.body?.dataset?.page;
    if(page!=="terms"&&page!=="privacy")return;
    const current=new URL(location.href);
    const release="20261004-legal7";
    if(current.searchParams.get("rev")===release)return;
    const rewards=document.getElementById(page+"-rewards");
    const complete=page==="terms"
      ? rewards?.querySelector(".legal-rule-grid")&&rewards.querySelector(".legal-reward-table")
      : rewards?.querySelector(".legal-data-table");
    const version=document.body.dataset.legalRelease;
    if(complete&&(!version||version===release))return;
    // Retry the canonical page once, preserving locale and incoming parameters.
    current.pathname=(current.pathname.match(/^\/(ar|fr)(?=\/|$)/)?.[0]||"")+"/"+page;
    current.searchParams.set("rev",release);
    if(!current.hash)current.hash=page+"-rewards";
    location.replace(current.href);
  }

  function ensureMobileMenuTools(panel){
    if(!panel)return;
    let tools=panel.querySelector("[data-mobile-menu-tools]");
    if(!tools){
      tools=document.createElement("section");
      tools.className="mobile-menu-tools";
      tools.setAttribute("data-mobile-menu-tools","");
      tools.setAttribute("aria-label","Quick account and site actions");
      tools.innerHTML=
        '<a class="mobile-menu-tool mobile-menu-search" data-mobile-menu-search href="'+(location.pathname.match(/^\/(ar|fr)(?=\/|$)/)?.[0]||"")+'/shop#shop"><span class="mobile-menu-tool-icon" aria-hidden="true">⌕</span><span class="mobile-menu-tool-copy"><strong></strong><small></small></span></a>'+
        '<a class="mobile-menu-tool mobile-menu-account" data-mobile-menu-account href="/account?auth=signin#signin"><span class="mobile-menu-tool-icon" aria-hidden="true">●</span><span class="mobile-menu-tool-copy"><strong></strong><small></small></span></a>'+
        '<button type="button" class="mobile-menu-tool mobile-menu-points" data-mobile-menu-points><span class="mobile-menu-tool-icon" aria-hidden="true">🌿</span><span class="mobile-menu-tool-copy"><strong></strong><small></small></span><b data-mobile-points-balance>—</b></button>'+
        '<div class="mobile-menu-language" data-mobile-menu-language><span class="mobile-menu-language-copy"><strong></strong><small></small></span><div class="mobile-menu-language-buttons"><button type="button" data-mobile-lang="en">EN</button><button type="button" data-mobile-lang="ar">عربي</button><button type="button" data-mobile-lang="fr">FR</button></div></div>';
      panel.appendChild(tools);
    }

    const lang=document.documentElement.lang==="ar"?"ar":document.documentElement.lang==="fr"?"fr":"en";
    const arabic=lang==="ar"||document.documentElement.dir==="rtl";
    const setText=(el,value)=>{if(el&&el.textContent!==value)el.textContent=value};

    const search=tools.querySelector("[data-mobile-menu-search]");
    if(search){
      setText(search.querySelector("strong"),arabic?"ابحث في المونة":"Search the pantry");
      setText(search.querySelector("small"),arabic?"اعثر على المنتجات بسرعة":"Find products quickly");
    }

    const sourceAccount=document.getElementById("mounehAccountButton");
    const account=tools.querySelector("[data-mobile-menu-account]");
    if(account){
      const guest=sourceAccount?.querySelector(".mr-account-nav-avatar")?.classList.contains("is-guest")!==false;
      const href=sourceAccount?.getAttribute("href")||"/account?auth=signin#signin";
      if(account.getAttribute("href")!==href)account.setAttribute("href",href);
      setText(account.querySelector("strong"),guest?(arabic?"تسجيل الدخول":"Sign in"):(arabic?"حسابي":"My Account"));
      setText(account.querySelector("small"),guest?(arabic?"سجّل الدخول للوصول إلى لوحة حسابك":"Open your account dashboard"):(arabic?"النقاط والطلبات والملف الشخصي":"Points, orders & profile"));
    }

    const points=tools.querySelector("[data-mobile-menu-points]");
    if(points){
      setText(points.querySelector("strong"),arabic?"نقاط المونة":"Mouneh Points");
      setText(points.querySelector("small"),arabic?"المحفظة والمكافآت":"Wallet & rewards");
      const sourceBalance=document.getElementById("mounehPointsBadge");
      setText(points.querySelector("[data-mobile-points-balance]"),String(sourceBalance?.textContent||"—").trim()||"—");
    }

    const language=tools.querySelector("[data-mobile-menu-language]");
    if(language){
      setText(language.querySelector("strong"),arabic?"اللغة":"Language");
      setText(language.querySelector("small"),arabic?"غيّر لغة الموقع":"Change site language");
      language.querySelectorAll("[data-mobile-lang]").forEach(btn=>btn.classList.toggle("is-active",btn.dataset.mobileLang===lang));
    }

    const compact=window.matchMedia("(max-width: 760px)").matches;
    [document.querySelector(".site-header .nav-search"),document.querySelector(".site-header .nav-instagram"),document.getElementById("languageSwitch"),document.getElementById("mounehRewardsButton"),sourceAccount].filter(Boolean).forEach(el=>{
      if(compact){
        if(!el.hasAttribute("data-mobile-prev-tabindex"))el.setAttribute("data-mobile-prev-tabindex",el.getAttribute("tabindex")??"");
        el.setAttribute("aria-hidden","true");
        el.setAttribute("tabindex","-1");
      }else{
        el.removeAttribute("aria-hidden");
        const prev=el.getAttribute("data-mobile-prev-tabindex");
        if(prev!==null){
          if(prev==="")el.removeAttribute("tabindex");else el.setAttribute("tabindex",prev);
          el.removeAttribute("data-mobile-prev-tabindex");
        }
      }
    });
  }

  function ensureReliableMenu(){
    const toggle=document.getElementById("navToggle");
    const panel=document.getElementById("navLinks");
    const nav=document.querySelector(".site-header .nav");
    if(!toggle||!panel||!nav)return;

    // Keep the canonical menu panel inside the header. It is position:fixed in CSS,
    // so moving it into <body> is unnecessary and was the source of intermittent failures.
    if(panel.parentNode!==nav){
      panel.classList.remove("is-mobile-portal");
      const actions=nav.querySelector(".nav-actions");
      nav.insertBefore(panel,actions||null);
    }

    const syncMenuTop=()=>{
      const header=document.querySelector(".site-header");
      if(!header)return;
      const bottom=Math.max(0,Math.round(header.getBoundingClientRect().bottom));
      document.documentElement.style.setProperty("--zwm-menu-top",bottom+"px");
    };

    const setOpen=open=>{
      const announcement=document.querySelector(".site-header .announcement");
      const preserveAnnouncementHidden=!!announcement?.hidden;
      if(open){
        syncMenuTop();
        panel.scrollTop=0;
      }
      panel.classList.toggle("is-open",!!open);
      panel.inert=!open;
      panel.classList.remove("is-mobile-portal");
      document.body.classList.toggle("menu-open",!!open);
      toggle.setAttribute("aria-expanded",open?"true":"false");
      panel.setAttribute("aria-hidden",open?"false":"true");
      if(open)requestAnimationFrame(()=>{
        if(preserveAnnouncementHidden&&announcement)announcement.hidden=true;
        if(window.matchMedia("(max-width: 760px)").matches)syncMenuTop();
        panel.querySelector("a[href],button:not([disabled])")?.focus({preventScroll:true});
      });
      const ar=document.documentElement.dir==="rtl";
      toggle.setAttribute("aria-label",open?(ar?"إغلاق القائمة":"Close menu"):(ar?"فتح القائمة":"Open menu"));
    };

    window.ZWM_CLOSE_NAV=()=>setOpen(false);

    if(!document.documentElement.dataset.zwmReliableMenuBound){
      document.documentElement.dataset.zwmReliableMenuBound="1";

      document.addEventListener("click",event=>{
        const btn=event.target.closest?.("#navToggle");
        const menu=document.getElementById("navLinks");
        if(btn&&menu){
          event.preventDefault();
          event.stopImmediatePropagation();
          setOpen(!menu.classList.contains("is-open"));
          return;
        }
        const pointsTool=event.target.closest?.("[data-mobile-menu-points]");
        if(pointsTool){
          event.preventDefault();
          event.stopImmediatePropagation();
          setOpen(false);
          document.getElementById("mounehRewardsButton")?.click();
          return;
        }
        const langTool=event.target.closest?.("[data-mobile-lang]");
        if(langTool){
          event.preventDefault();
          event.stopImmediatePropagation();
          setOpen(false);
          const source=document.querySelector('#languageSwitch [data-lang="'+langTool.dataset.mobileLang+'"]');
          source?.click();
          setTimeout(()=>ensureMobileMenuTools(document.getElementById("navLinks")),90);
          return;
        }
        const menuLink=event.target.closest?.("#navLinks a[href]");
        if(menuLink)setOpen(false);
        if(menu?.classList.contains("is-open")){
          const inside=event.target.closest?.("#navLinks");
          if(!inside)setOpen(false);
        }
      },true);

      document.addEventListener("keydown",event=>{
        if(event.key!=="Escape")return;
        const menu=document.getElementById("navLinks");
        if(!menu?.classList.contains("is-open"))return;
        setOpen(false);
        document.getElementById("navToggle")?.focus({preventScroll:true});
      },true);

      window.addEventListener("pageshow",event=>{
        ensureReliableMenu();
        // A slow first page load can finish after the customer opens the menu.
        // Only reset an open menu when restoring a page from history cache.
        if(event.persisted)window.ZWM_CLOSE_NAV?.();
      });
      window.addEventListener("resize",()=>{
        if(document.getElementById("navLinks")?.classList.contains("is-open"))syncMenuTop();
      },{passive:true});
      window.addEventListener("orientationchange",()=>{
        setTimeout(()=>{if(document.getElementById("navLinks")?.classList.contains("is-open"))syncMenuTop()},80);
      },{passive:true});
      window.visualViewport?.addEventListener("resize",()=>{
        if(document.getElementById("navLinks")?.classList.contains("is-open"))syncMenuTop();
      },{passive:true});
    }

    ensureMobileMenuTools(panel);

    // Always begin from a sane closed state unless already explicitly open.
    panel.inert=!panel.classList.contains("is-open");
    if(!panel.classList.contains("is-open")){
      document.body.classList.remove("menu-open");
      toggle.setAttribute("aria-expanded","false");
      panel.setAttribute("aria-hidden","true");
    }
  }

  function syncBrandLanguage(){
    const arabic=document.documentElement.lang==="ar"||document.documentElement.dir==="rtl";
    const brandName=arabic?"زيت ومونة":"Zayt w Mouneh";
    const homeLabel=arabic?"زيت ومونة — الرئيسية":"Zayt w Mouneh home";
    const logoAlt=arabic?"شعار زيت ومونة":"Zayt w Mouneh logo";
    document.title=document.title
      .replace(/Zayt w Mouneh/g,brandName)
      .replace(/زيت ومونة/g,brandName);

    document.querySelectorAll(".brand-wordmark,#brandWordmark,#footerBrand,#copyrightBrand,[data-brand-name]").forEach(el=>{
      if(el.textContent!==brandName)el.textContent=brandName;
      if(arabic)el.setAttribute("lang","ar");else el.removeAttribute("lang");
    });

    document.querySelectorAll("a.brand").forEach(link=>link.setAttribute("aria-label",homeLabel));
    document.querySelectorAll(".brand-logo img").forEach(img=>{
      if(img.hasAttribute("alt")&&img.getAttribute("alt")!=="")img.setAttribute("alt",logoAlt);
    });

    const menuHeading=document.getElementById("menuHeading");
    if(menuHeading&&!menuHeading.classList.contains("only-en")&&!menuHeading.classList.contains("only-ar")){
      const headingText=arabic?"اكتشف زيت ومونة":"Explore Zayt w Mouneh";
      if(menuHeading.textContent!==headingText)menuHeading.textContent=headingText;
    }

    document.querySelectorAll(".copyright").forEach(el=>{
      el.childNodes.forEach(node=>{
        if(node.nodeType!==Node.TEXT_NODE)return;
        const next=node.nodeValue
          .replace(/Zayt w Mouneh/g,brandName)
          .replace(/زيت ومونة/g,brandName);
        if(next!==node.nodeValue)node.nodeValue=next;
      });
    });
  }

  function ensurePersistentChrome(){
    syncBrandLanguage();
    ensureFreshLegalPage();
    restorePersistentShell();
    const nav=document.querySelector(".site-header .nav-actions");
    if(nav){
      const cart=nav.querySelector("#cartButton");

      let switcher=document.getElementById("languageSwitch")||persistentChromeRefs.language;
      if(!switcher){
        switcher=document.createElement("div");
        switcher.id="languageSwitch";
        switcher.className="language-switch";
        switcher.setAttribute("aria-label","Language");
        switcher.innerHTML='<button type="button" data-lang="en" hidden aria-hidden="true" tabindex="-1">EN</button><button type="button" data-lang="ar" hidden aria-hidden="true" tabindex="-1">عربي</button><button type="button" data-lang="fr" hidden aria-hidden="true" tabindex="-1">FR</button>';
        nav.insertBefore(switcher,cart||null);
      }else if(switcher.parentElement!==nav){
        nav.insertBefore(switcher,cart||null);
      }
      switcher.removeAttribute("hidden");
      switcher.style.setProperty("display","flex","important");
      switcher.style.setProperty("visibility","visible","important");
      switcher.style.setProperty("opacity","1","important");
      switcher.querySelectorAll("[data-lang]").forEach(btn=>{
        btn.hidden=true;
        btn.setAttribute("aria-hidden","true");
        btn.setAttribute("tabindex","-1");
        btn.style.setProperty("display","none","important");
        btn.style.setProperty("visibility","hidden","important");
        btn.style.setProperty("opacity","0","important");
        btn.style.setProperty("pointer-events","none","important");
      });

      let account=document.getElementById("mounehAccountButton")||persistentChromeRefs.account;
      if(!account){
        account=document.createElement("a");
        account.id="mounehAccountButton";
        account.className="mouneh-account-nav";
        account.href="/account?auth=signin#signin";
        account.setAttribute("aria-label",document.documentElement.lang==="ar"?"تسجيل الدخول إلى حسابي":"Sign in to My Account");
        account.innerHTML='<span class="mr-account-nav-avatar is-guest" aria-hidden="true"></span><span class="mr-account-nav-copy">'+(document.documentElement.lang==="ar"?"تسجيل الدخول":"Sign in")+'</span>';
        nav.insertBefore(account,cart||null);
        persistentChromeRefs.account=account;
      }else if(account.parentElement!==nav){
        nav.insertBefore(account,cart||null);
      }
      account.classList.add("mouneh-account-nav");
      account.removeAttribute("hidden");
      account.style.setProperty("display","inline-flex","important");
      account.style.setProperty("visibility","visible","important");
      account.style.setProperty("opacity","1","important");
      account.style.setProperty("pointer-events","auto","important");
      account.style.setProperty("flex-shrink","0","important");
      const guestAvatar=account.querySelector(".mr-account-nav-avatar.is-guest");
      if(guestAvatar){
        const accountCopy=account.querySelector(".mr-account-nav-copy");
        const guestText=document.documentElement.lang==="ar"?"تسجيل الدخول":"Sign in";
        if(accountCopy&&accountCopy.textContent!==guestText)accountCopy.textContent=guestText;
        account.href="/account?auth=signin#signin";
        account.setAttribute("aria-label",document.documentElement.lang==="ar"?"تسجيل الدخول أو فتح حسابي":"Sign in or open My Account");
      }

      let points=document.getElementById("mounehRewardsButton")||persistentChromeRefs.points;
      if(!points){
        points=document.createElement("button");
        points.type="button";
        points.id="mounehRewardsButton";
        points.className="mouneh-points-nav is-compact";
        points.setAttribute("data-mr-open","");
        points.innerHTML='<span class="mr-nav-leaf" aria-hidden="true">🌿</span><span class="mr-nav-copy">Mouneh Points</span><b id="mounehPointsBadge">—</b>';
        nav.insertBefore(points,account||cart||null);
        persistentChromeRefs.points=points;
      }else if(points.parentElement!==nav||(account&&points.nextElementSibling!==account)){
        nav.insertBefore(points,account||cart||null);
      }
      points.classList.add("mouneh-points-nav","is-compact");
      points.removeAttribute("hidden");
      points.setAttribute("data-mr-open","");
      points.setAttribute("aria-label",document.documentElement.lang==="ar"?"فتح نقاط المونة":"Open Mouneh Points");
      points.style.setProperty("display","inline-flex","important");
      points.style.setProperty("visibility","visible","important");
      points.style.setProperty("opacity","1","important");
      points.style.setProperty("pointer-events","auto","important");
      points.style.setProperty("flex-shrink","0","important");
      const copy=points.querySelector(".mr-nav-copy");
      if(copy){const text=document.documentElement.lang==="ar"?"نقاط المونة":"Mouneh Points";if(copy.textContent!==text)copy.textContent=text;copy.style.setProperty("display","none","important");}
      let badge=points.querySelector("#mounehPointsBadge");
      if(!badge){badge=document.createElement("b");badge.id="mounehPointsBadge";badge.textContent="—";points.appendChild(badge)}
      badge.hidden=false;
      badge.style.setProperty("display","inline","important");
      const stableActions=[persistentChromeRefs.search,persistentChromeRefs.instagram,persistentChromeRefs.account,persistentChromeRefs.cart].filter(Boolean);
      stableActions.forEach(el=>{
        el.removeAttribute("hidden");
        el.style.setProperty("visibility","visible","important");
        el.style.setProperty("opacity","1","important");
        el.style.setProperty("pointer-events","auto","important");
      });
      const stableCart=persistentChromeRefs.cart;
      if(stableCart){stableCart.removeAttribute("hidden");stableCart.style.setProperty("flex-shrink","0","important");}

      if(!points.dataset.zwmPersistentBound){
        points.dataset.zwmPersistentBound="1";
        points.addEventListener("click",()=>{
          if(points.dataset.mrBound)return;
          if(window.ZWM_REWARDS?.open){window.ZWM_REWARDS.open();return}
          if(window.__ZWM_REWARDS_RETRY_LOADING)return;
          window.__ZWM_REWARDS_RETRY_LOADING=true;
          const retry=document.createElement("script");
          retry.src="/mouneh-rewards-v8.js?v="+encodeURIComponent(RUNTIME_ASSET_VERSION);
          retry.async=true;
          retry.dataset.mounehRewardsRetry="1";
          retry.addEventListener("load",()=>{window.__ZWM_REWARDS_RETRY_LOADING=false;window.ZWM_REWARDS?.open?.()},{once:true});
          retry.addEventListener("error",()=>{window.__ZWM_REWARDS_RETRY_LOADING=false},{once:true});
          document.head.appendChild(retry);
        });
      }
    }
    ensureReliableMenu();
    ensureLegalFooter();
  }

  function bindPersistentChrome(){
    if(window.__ZWM_PERSISTENT_CHROME_BOUND)return;
    window.__ZWM_PERSISTENT_CHROME_BOUND=true;
    let queued=false;
    const check=()=>{
      if(queued)return;
      queued=true;
      requestAnimationFrame(()=>{queued=false;ensurePersistentChrome()});
    };
    // Observe only the persistent shell. Watching the entire body subtree made
    // product-grid/cart renders wake this repair pass hundreds of times.
    [document.querySelector(".site-header"),document.querySelector("footer.footer")].filter(Boolean).forEach(target=>{
      new MutationObserver(check).observe(target,{childList:true,subtree:true});
    });
    new MutationObserver(check).observe(document.body,{childList:true,subtree:false});
    new MutationObserver(()=>{syncBrandLanguage();check()}).observe(document.documentElement,{attributes:true,attributeFilter:["lang","dir"]});
    window.addEventListener("pageshow",event=>{
      ensureFreshLegalPage();
      check();
    });
    window.addEventListener("resize",check,{passive:true});
    window.addEventListener("orientationchange",check,{passive:true});
    document.addEventListener("visibilitychange",()=>{if(!document.hidden)check()});
    document.addEventListener("click",event=>{
      const btn=event.target.closest("#languageSwitch [data-lang]");
      if(!btn)return;
      const next=btn.dataset.lang==="ar"?"ar":btn.dataset.lang==="fr"?"fr":"en";
      setTimeout(()=>{
        if(document.documentElement.lang!==next){
          if(typeof window.applyLanguage==="function")window.applyLanguage(next,{immediate:true});
          else{
            try{if(window.ZWM_LOCALE?.set)window.ZWM_LOCALE.set(next);else localStorage.setItem("zwm-lang-v2",next==="ar"?"ar":"en")}catch{}
            document.documentElement.lang=next;
            document.documentElement.dir=next==="ar"?"rtl":"ltr";
            document.querySelectorAll(".only-en").forEach(el=>el.style.setProperty("display",next==="ar"?"none":"revert","important"));
            document.querySelectorAll(".only-ar").forEach(el=>el.style.setProperty("display",next==="ar"?"revert":"none","important"));
            document.querySelectorAll("[data-lang]").forEach(el=>el.classList.toggle("is-active",el.dataset.lang===next));
          }
        }
        syncBrandLanguage();
        ensurePersistentChrome();
      },60);
    });
    check();
  }

  function refreshExistingStorefrontWorker(){
    if(PREVIEW_MODE||!("serviceWorker" in navigator))return;
    navigator.serviceWorker.getRegistration("/").then(reg=>{
      if(!reg)return;
      const script=reg.active?.scriptURL||reg.waiting?.scriptURL||reg.installing?.scriptURL||"";
      if(script.includes("/admin-sw.js"))reg.update().catch(()=>{});
    }).catch(()=>{});
  }

  async function init(){
    refreshExistingStorefrontWorker();
    ensurePersistentChrome();
    bindPersistentChrome();
    try{await loadScript(CONFIG_SRC)}catch{return}
    if(!enabled())return;
    if(!PREVIEW_MODE)ensureCustomerNotificationAssets();
    if(!PREVIEW_MODE&&!document.querySelector('script[data-mouneh-rewards],script[src*="mouneh-rewards-v8.js"]')){
      const rewardsScript=document.createElement("script");
      rewardsScript.src="/mouneh-rewards-v8.js?v="+encodeURIComponent(RUNTIME_ASSET_VERSION);
      rewardsScript.async=true;
      rewardsScript.dataset.mounehRewards="1";
      document.head.appendChild(rewardsScript);
    }
    applySettings(readSettings());
    ensurePersistentChrome();
    bindPersistentChrome();
    if(!PREVIEW_MODE)bindAnalytics();
    document.addEventListener("click",e=>{if(e.target.closest("[data-lang],#languageSwitch,.language-switch"))setTimeout(()=>applySettings(previewSettings||readSettings()),80)},{passive:true});
    refreshCms().catch(()=>{});
    if(PREVIEW_MODE){
      try{parent.postMessage({type:"zwm-preview-ready"},location.origin)}catch{}
      return;
    }
    const requestSync=(force=false)=>{if(document.visibilityState!=="hidden")refreshCms({force}).catch(()=>{})};
    window.addEventListener("focus",()=>requestSync(false));
    document.addEventListener("visibilitychange",()=>{if(document.visibilityState==="visible")requestSync(false)});
    window.addEventListener("storage",event=>{if(event.key===ADMIN_SYNC_KEY)requestSync(true)});
    setInterval(()=>requestSync(false),CMS_STALE_MS);
  }
  init();
})();

/* zwm-returns-policy-footer-link */
(function(){
  function label(){
    try{
      if(document.documentElement.lang==="ar"||document.documentElement.dir==="rtl"||localStorage.getItem("zwm-lang-v2")==="ar")return "سياسة الإرجاع";
      if(document.documentElement.lang==="fr"||localStorage.getItem("zwm:french:v1")==="1")return "Politique de retour";
    }catch{}
    return "Return Policy";
  }
  function add(){
    document.querySelectorAll(".footer-legal-bar").forEach(function(bar){
      var a=bar.querySelector('[data-returns-policy-link]');
      if(!a){
        a=document.createElement("a");
        a.href="/returns-policy";
        a.dataset.returnsPolicyLink="1";
        a.dataset.legalLink="returns";
        bar.appendChild(a);
      }
      a.classList.add("footer-legal-button");
      a.textContent=label();
      var prev=a.previousSibling;
      if(prev&&prev.nodeType===3&&prev.textContent.trim()==="·")prev.remove();
    });
  }
  if(document.readyState==="loading")document.addEventListener("DOMContentLoaded",add,{once:true});else add();
  setTimeout(add,500);
  window.addEventListener("pageshow",add,{passive:true});
  document.addEventListener("zwm:localechange",add);
})();

/* zwm-returns-center-nav */
(function(){
  function currentLabel(){
    try{
      if(document.documentElement.lang==="ar"||document.documentElement.dir==="rtl"||localStorage.getItem("zwm-lang-v2")==="ar")return "الإرجاع والمشاكل";
      if(document.documentElement.lang==="fr"||localStorage.getItem("zwm:french:v1")==="1")return "Retours & problèmes";
    }catch{}
    return "Returns & Issues";
  }
  function ensureFallbackStyle(){
    if(document.getElementById("zwmReturnsNavStyle"))return;
    var style=document.createElement("style");
    style.id="zwmReturnsNavStyle";
    style.textContent=".zwm-returns-fallback-tab{position:fixed;right:14px;bottom:calc(18px + env(safe-area-inset-bottom));z-index:9990;display:inline-flex;align-items:center;justify-content:center;min-height:42px;padding:0 14px;border:1px solid rgba(255,255,255,.28);border-radius:999px;background:#174c2a;color:#fff!important;text-decoration:none;font:800 12px/1.1 'DM Sans',sans-serif;box-shadow:0 10px 30px rgba(14,50,28,.22)}@media(max-width:640px){.zwm-returns-fallback-tab{right:10px;bottom:calc(72px + env(safe-area-inset-bottom));max-width:150px;text-align:center}}";
    document.head.appendChild(style);
  }
  function add(){
    if(!document.body||document.body.classList.contains("admin-body"))return;
    var nav=document.querySelector("#navLinks")||document.querySelector(".c6-nav-links")||document.querySelector(".commerce-nav-links");
    if(nav){
      var fallback=document.querySelector("[data-returns-fallback]");
      if(fallback)fallback.remove();
      var link=nav.querySelector('[data-returns-center-link],a[href="/returns"],a[href="/returns/"]');
      if(!link){
        link=document.createElement("a");
        link.href="/returns";
        nav.appendChild(link);
      }
      link.setAttribute("data-returns-center-link","");
      link.classList.add("zwm-returns-center-nav-link");
      var label=currentLabel();
      var isStorefrontMenu=nav.id==="navLinks"&&nav.classList.contains("nav-links");
      if(isStorefrontMenu){
        if(!link.querySelector("[data-returns-nav-index]")||!link.querySelector("strong")){
          link.innerHTML='<span data-returns-nav-index></span><strong></strong><b>↗</b>';
        }
        var strong=link.querySelector("strong");
        if(strong&&strong.textContent!==label)strong.textContent=label;

        var utility=nav.querySelector(".menu-utility");
        var wanted=[
          nav.querySelector('a[href="/"]'),
          nav.querySelector('a[href="/shop"]'),
          nav.querySelector('a[href="/gift"]'),
          nav.querySelector('a[href="/recipes"]'),
          nav.querySelector('a[href="/wholesale"]'),
          link,
          nav.querySelector('a[href="/about"]'),
          nav.querySelector('a[href="/contact"]')
        ].filter(Boolean);
        // Keep the desired menu order without continuously moving nodes.
        // The previous implementation called insertBefore() on every observer
        // pass even when the links were already correctly ordered, which
        // retriggered the MutationObserver indefinitely and could freeze the
        // customer storefront.
        var cursor=utility||null;
        for(var wi=wanted.length-1;wi>=0;wi--){
          var item=wanted[wi];
          if(item.nextElementSibling!==cursor)nav.insertBefore(item,cursor);
          cursor=item;
        }
        wanted.forEach(function(a,i){
          var n=a.querySelector(":scope > span:first-child");
          if(!n){
            n=document.createElement("span");
            a.insertBefore(n,a.firstChild);
          }
          var indexText=String(i+1).padStart(2,"0");
          if(n.textContent!==indexText)n.textContent=indexText;
          if(a===link)n.setAttribute("data-returns-nav-index","");
        });
      }else if(link.textContent!==label){
        link.textContent=label;
      }
      if(document.body.dataset.page==="returns"||document.body.dataset.page==="returns-policy")link.setAttribute("aria-current","page");else link.removeAttribute("aria-current");
      return;
    }
    if(document.body.dataset.page==="returns")return;
    ensureFallbackStyle();
    var tab=document.querySelector("[data-returns-fallback]");
    if(!tab){
      tab=document.createElement("a");
      tab.href="/returns";
      tab.className="zwm-returns-fallback-tab";
      tab.setAttribute("data-returns-fallback","");
      document.body.appendChild(tab);
    }
    var fallbackLabel=currentLabel();
    if(tab.textContent!==fallbackLabel)tab.textContent=fallbackLabel;
  }
  if(document.readyState==="loading")document.addEventListener("DOMContentLoaded",add,{once:true});else add();
  setTimeout(add,500);
  setTimeout(add,1500);
  window.addEventListener("pageshow",add,{passive:true});
  document.addEventListener("zwm:localechange",add);
})();



/* ZWM mobile-first navigation — uses canonical storefront controls, no extra requests. */
(function(){
  "use strict";
  const mq=matchMedia("(max-width:760px)");
  const icons={
    home:'<path d="m3 10 9-7 9 7v10a1 1 0 0 1-1 1h-5v-7H9v7H4a1 1 0 0 1-1-1z"/>',
    shop:'<rect x="3" y="3" width="7" height="7" rx="1.4"/><rect x="14" y="3" width="7" height="7" rx="1.4"/><rect x="3" y="14" width="7" height="7" rx="1.4"/><rect x="14" y="14" width="7" height="7" rx="1.4"/>',
    search:'<circle cx="10.8" cy="10.8" r="6.8"/><path d="m16 16 4.5 4.5"/>',
    points:'<path d="M20 4c-9 0-15 4-15 10a5 5 0 0 0 5 5c6 0 10-6 10-15ZM4 20l11-11"/>',
    account:'<circle cx="12" cy="8" r="3.5"/><path d="M4.5 21v-2a7.5 7.5 0 0 1 15 0v2"/>',
    gift:'<rect x="3" y="8" width="18" height="4" rx="1"/><path d="M5 12v9h14v-9M12 8v13M12 8H8a3 3 0 1 1 3-3l1 3Zm0 0h4a3 3 0 1 0-3-3l-1 3Z"/>',
    recipes:'<path d="M4 3h16v18H4zM8 7h8M8 11h8M8 15h5"/>',
    contact:'<path d="M21 11a9 9 0 0 1-9 9 9 9 0 0 1-4-.9L3 21l1.8-5A9 9 0 1 1 21 11Z"/><path d="M8 11h8"/>',
    returns:'<path d="M3 9h11a6 6 0 0 1 0 12h-4M3 9l5-5M3 9l5 5"/>',
    wholesale:'<rect x="3" y="7" width="18" height="14" rx="2"/><path d="M8 7V3h8v4M3 12h18M10 12v3h4v-3"/>',
    about:'<circle cx="12" cy="12" r="9"/><path d="M12 11v6M12 7h.01"/>',
    saved:'<path d="M20.8 8.7c0 4.1-4.6 7.6-8.8 11-4.2-3.4-8.8-6.9-8.8-11a4.8 4.8 0 0 1 8.8-2.5 4.8 4.8 0 0 1 8.8 2.5Z"/>'
  };
  const svg=name=>'<svg aria-hidden="true" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">'+icons[name]+'</svg>';
  const labels={
    en:{home:"Home",shop:"Shop",search:"Search",points:"Points",account:"Account",categories:"Shop by category",saved:"Saved products",nav:"Quick navigation",close:"Close menu",menu:"Menu",searchFull:"Search products"},
    ar:{home:"الرئيسية",shop:"تسوّق",search:"بحث",points:"النقاط",account:"حسابي",categories:"تسوّق حسب القسم",saved:"المنتجات المحفوظة",nav:"التنقّل السريع",close:"إغلاق القائمة",menu:"القائمة",searchFull:"ابحث عن المنتجات"},
    fr:{home:"Accueil",shop:"Boutique",search:"Recherche",points:"Points",account:"Compte",categories:"Par catégorie",saved:"Produits favoris",nav:"Navigation rapide",close:"Fermer le menu",menu:"Menu",searchFull:"Rechercher des produits"}
  };
  let bar=null,frame=0;
  const page=()=>document.body.dataset.page||"";
  const language=()=>document.documentElement.lang==="ar"?"ar":document.documentElement.lang==="fr"?"fr":"en";
  const prefix=()=>language()==="en"?"":"/"+language();
  const localized=path=>{
    const url=new URL(path,location.origin);
    if(url.origin!==location.origin)return path;
    url.pathname=prefix()+url.pathname.replace(/^\/(ar|fr)(?=\/|$)/,"");
    return url.pathname+url.search+url.hash;
  };
  const set=(el,value)=>{if(el&&el.textContent!==value)el.textContent=value};
  const attr=(el,k,v)=>{if(el&&el.getAttribute(k)!==v)el.setAttribute(k,v)};
  const styles="\n#zwmPhoneNav,.zwm-menu-link-icon,.zwm-menu-close{display:none!important}\n@media(min-width:761px){html body .site-header .nav>#navLinks>a.zwm-phone-only-menu{display:none!important}}\n@media(max-width:760px){\n  body.zwm-phone-nav{--zwm-phone-bar:64px;--zwm-phone-safe:env(safe-area-inset-bottom,0px);padding-bottom:calc(var(--zwm-phone-bar) + var(--zwm-phone-safe) + 8px)!important}\n  body.zwm-phone-nav:not([data-page=\"gift\"]):has(#mobileOrderBar:not([hidden])){padding-bottom:calc(var(--zwm-phone-bar) + var(--zwm-phone-safe) + 76px)!important}\n  #zwmPhoneNav{position:fixed;inset-inline:0;bottom:0;z-index:5900;box-sizing:border-box;display:grid!important;grid-template-columns:repeat(5,minmax(0,1fr));align-items:stretch;gap:0;padding:4px max(4px,env(safe-area-inset-left)) calc(4px + env(safe-area-inset-bottom,0px)) max(4px,env(safe-area-inset-right));min-height:calc(64px + env(safe-area-inset-bottom,0px));background:#fffdf8;border-top:1px solid #e2dacb;box-shadow:0 -3px 16px #173d2310;font-family:\"DM Sans\",\"Noto Kufi Arabic\",system-ui,sans-serif}\n  #zwmPhoneNav>a,#zwmPhoneNav>button{position:relative;box-sizing:border-box;display:flex;flex-direction:column;align-items:center;justify-content:center;gap:4px;min-width:0;min-height:52px;padding:4px 1px;border:0;border-radius:10px;background:transparent;color:#677269;font:600 clamp(9px,2.8vw,11px)/1.3 \"DM Sans\",\"Noto Kufi Arabic\",system-ui,sans-serif;text-decoration:none;text-align:center;white-space:nowrap;cursor:pointer;touch-action:manipulation;-webkit-tap-highlight-color:transparent}\n  #zwmPhoneNav svg{width:22px;height:22px;flex:none;pointer-events:none}\n  #zwmPhoneNav [aria-current=\"page\"]{color:#174b2a;font-weight:800}\n  #zwmPhoneNav [aria-current=\"page\"] svg{background:#e8f0e5;border-radius:9px;box-shadow:0 0 0 5px #e8f0e5}\n  #zwmPhoneNav :focus-visible,.zwm-menu-close:focus-visible{outline:2px solid #2b7141;outline-offset:2px}\n  #zwmPhoneNav>button:active,#zwmPhoneNav>a:active{background:#f0eee5}\n  body:is(.welcome-open,.menu-open,.mobile-nav-open,.cart-open,.modal-open,.gh-popup-open,.mouneh-modal-open) #zwmPhoneNav,\n  body:has(.mouneh-rewards-drawer.is-open) #zwmPhoneNav,\n  body:has(.cart-drawer.is-open) #zwmPhoneNav,\n  body:has(input:focus,textarea:focus,select:focus) #zwmPhoneNav{display:none!important}\n  body.zwm-phone-nav #mobileOrderBar:not([hidden]){bottom:calc(var(--zwm-phone-bar) + var(--zwm-phone-safe) + 8px)!important}\n  body.zwm-phone-nav:has(input:focus,textarea:focus,select:focus) #mobileOrderBar{display:none!important}\n  body.zwm-phone-nav #toast{bottom:calc(var(--zwm-phone-bar) + var(--zwm-phone-safe) + 12px)!important}\n  body.zwm-phone-nav .zwm-festive-notice,body.zwm-phone-nav #zwmCmsPromo{bottom:calc(var(--zwm-phone-bar) + var(--zwm-phone-safe) + 12px)!important}\n  body.zwm-phone-nav:not([data-page=\"gift\"]):has(#mobileOrderBar:not([hidden])) :is(#toast,.zwm-festive-notice,#zwmCmsPromo){bottom:calc(var(--zwm-phone-bar) + var(--zwm-phone-safe) + 78px)!important}\n  body.zwm-phone-nav.menu-open{touch-action:auto!important}\n  body.zwm-phone-nav .site-header .nav>#navLinks{\n    left:0!important;right:auto!important;top:var(--zwm-menu-top,94px)!important;bottom:auto!important;\n    width:min(365px,calc(100vw - 24px))!important;max-width:100%!important;\n    max-height:calc(100dvh - var(--zwm-menu-top,94px))!important;\n    padding:12px 12px calc(18px + env(safe-area-inset-bottom,0px))!important;\n    gap:5px!important;border-radius:0 0 20px 0!important;background:#fffdf8!important;touch-action:pan-y!important;\n  }\n  html[dir=\"rtl\"] body.zwm-phone-nav .site-header .nav>#navLinks{left:auto!important;right:0!important;border-radius:0 0 0 20px!important}\n  body.zwm-phone-nav .site-header .nav>#navLinks.is-open{animation:zwmPhoneMenuIn .16s ease-out both!important}\n  @keyframes zwmPhoneMenuIn{from{opacity:0;translate:-10px 0}to{opacity:1;translate:0 0}}\n  html[dir=\"rtl\"] body.zwm-phone-nav .site-header .nav>#navLinks.is-open{animation-name:zwmPhoneMenuInRTL!important}\n  @keyframes zwmPhoneMenuInRTL{from{opacity:0;translate:10px 0}to{opacity:1;translate:0 0}}\n  body.zwm-phone-nav .site-header .nav>#navLinks .menu-heading{position:relative!important;order:-10;background:transparent!important;border:0!important;box-shadow:none!important;padding:10px 46px 10px 8px!important}\n  html[dir=\"rtl\"] body.zwm-phone-nav .site-header .nav>#navLinks .menu-heading{padding:10px 8px 10px 46px!important}\n  body.zwm-phone-nav .site-header .nav>#navLinks .menu-heading>small{display:none!important}\n  body.zwm-phone-nav .site-header .nav>#navLinks .menu-heading>span{font-size:1rem!important;letter-spacing:0!important}\n  body.zwm-phone-nav .zwm-menu-close{display:grid!important;place-items:center;position:absolute;inset-inline-end:0;top:0;width:40px;height:40px;border:0;border-radius:10px;background:#f0eee5;color:#174b2a;font-size:24px;cursor:pointer}\n  body.zwm-phone-nav .site-header .nav>#navLinks .mobile-menu-tools{display:contents!important}\n  body.zwm-phone-nav .site-header .nav>#navLinks [data-mobile-menu-account]{order:-9;background:#edf3ea!important;border-color:#dce7d9!important}\n  body.zwm-phone-nav .site-header .nav>#navLinks [data-mobile-menu-search]{order:-8}\n  body.zwm-phone-nav .site-header .nav>#navLinks [data-mobile-menu-points]{order:2}\n  body.zwm-phone-nav .site-header .nav>#navLinks [data-mobile-menu-language]{order:4}\n  body.zwm-phone-nav .site-header .nav>#navLinks .menu-utility{order:5}\n  body.zwm-phone-nav .site-header .nav>#navLinks>a:not(.menu-utility-link){min-height:48px!important;border:0!important;border-bottom:1px solid #eee9df!important;border-radius:8px!important;background:transparent!important;box-shadow:none!important;padding-block:6px!important}\n  body.zwm-phone-nav .site-header .nav>#navLinks>a:not(.menu-utility-link)>span:first-child:has(.zwm-menu-link-icon){font-size:0!important;background:#eef2e9!important;color:#285a37!important}\n  body.zwm-phone-nav .site-header .nav>#navLinks .zwm-menu-link-icon{display:block!important;width:18px!important;height:18px!important}\n  body.zwm-phone-nav .site-header .nav>#navLinks>a:not(.menu-utility-link)>b{background:transparent!important;font-size:0!important}\n  body.zwm-phone-nav .site-header .nav>#navLinks>a:not(.menu-utility-link)>b:after{content:\"›\";font-size:23px;font-weight:400}\n  html[dir=\"rtl\"] body.zwm-phone-nav .site-header .nav>#navLinks>a:not(.menu-utility-link)>b:after{content:\"‹\"}\n  body.zwm-phone-nav .site-header .nav>#navLinks .zwm-phone-only-menu{display:grid!important}\n  body.zwm-phone-nav .site-header .nav>#navLinks [data-zwm-menu-shortcut=\"categories\"]{order:-1}\n  body.zwm-phone-nav .site-header .nav>#navLinks [data-zwm-menu-shortcut=\"saved\"]{order:1}\n  body.zwm-phone-nav .site-header .nav>#navLinks [data-mobile-menu-language]{grid-column:1/-1!important}\n  @media(prefers-reduced-motion:reduce){body.zwm-phone-nav .site-header .nav>#navLinks.is-open{animation:none!important}}\n}\n";
  function ensureStyle(){
    if(document.getElementById("zwmPhoneNavStyle"))return;
    const st=document.createElement("style");st.id="zwmPhoneNavStyle";st.textContent=styles;document.head.appendChild(st);
  }
  function activateSearch(){
    const target=document.getElementById("productSearch");
    if(!target)return false;
    window.ZWM_CLOSE_NAV?.();
    target.scrollIntoView({block:"center",behavior:"auto"});
    try{target.focus({preventScroll:true})}catch{target.focus()}
    return true;
  }
  function activateSaved(){
    const target=document.getElementById("favoritesOnly");
    if(!target)return false;
    window.ZWM_CLOSE_NAV?.();
    if(target.getAttribute("aria-pressed")!=="true")target.click();
    target.scrollIntoView({block:"center",behavior:"auto"});
    return true;
  }
  function decorate(panel,t){
    const heading=panel.querySelector(".menu-heading");
    if(heading&&!heading.querySelector(".zwm-menu-close")){
      const close=document.createElement("button");close.type="button";close.className="zwm-menu-close";close.textContent="×";
      close.addEventListener("click",()=>{window.ZWM_CLOSE_NAV?.();document.getElementById("navToggle")?.focus({preventScroll:true})});
      heading.appendChild(close);
    }
    attr(heading?.querySelector(".zwm-menu-close"),"aria-label",t.close);
    const shortcut=(kind,href)=>{
      let link=panel.querySelector('[data-zwm-menu-shortcut="'+kind+'"]');
      if(!link){link=document.createElement("a");link.className="zwm-phone-only-menu";link.dataset.zwmMenuShortcut=kind;link.innerHTML='<span aria-hidden="true"></span><strong></strong><b aria-hidden="true">›</b>';panel.appendChild(link)}
      attr(link,"href",localized(href));set(link.querySelector("strong"),t[kind]);return link;
    };
    shortcut("categories","/shop#categories");
    shortcut("saved","/shop#favoritesOnly");
    const map={"":"home","/":"home","/shop":"shop","/gift":"gift","/recipes":"recipes","/about":"about","/contact":"contact","/wholesale":"wholesale","/returns":"returns","/returns-policy":"returns"};
    for(const link of panel.querySelectorAll(":scope > a[href]")){
      const url=new URL(link.href,location.origin);
      const key=link.dataset.zwmMenuShortcut;
      const kind=key==="categories"?"shop":key==="saved"?"saved":map[url.pathname.replace(/^\/(ar|fr)(?=\/|$)/,"").replace(/\.html$/,"").replace(/\/index$/,"/")];
      const span=link.querySelector(":scope > span:first-child");
      if(!kind||!span||span.querySelector(".zwm-menu-link-icon"))continue;
      span.insertAdjacentHTML("beforeend",svg(kind).replace("<svg ","<svg class=\"zwm-menu-link-icon\" "));
    }
    const search=panel.querySelector("[data-mobile-menu-search]");
    attr(search,"href",localized("/shop#productSearch"));
  }
  function refresh(){
    frame=0;
    if(!mq.matches){document.body.classList.remove("zwm-phone-nav");return;}
    if(["checkout","order","admin"].includes(page()))return;
    const panel=document.getElementById("navLinks");
    if(!panel||!document.querySelector(".site-header .nav")||!document.getElementById("navToggle"))return;
    ensureStyle();
    const t=labels[language()];
    if(!bar||!bar.isConnected){
      bar=document.createElement("nav");bar.id="zwmPhoneNav";bar.dataset.noFr="";
      for(const key of ["home","shop","search","points","account"]){
        const el=document.createElement(key==="points"?"button":"a");
        if(key==="points")el.type="button";
        el.dataset.phoneNav=key;el.innerHTML=svg(key)+"<span></span>";bar.appendChild(el);
      }
      document.body.appendChild(bar);
    }
    attr(bar,"aria-label",t.nav);
    const account=document.getElementById("mounehAccountButton");
    const routes={home:"/",shop:"/shop#shop",search:"/shop#productSearch",account:account?.getAttribute("href")||"/account?auth=signin#signin"};
    for(const el of bar.children){
      const key=el.dataset.phoneNav;
      set(el.querySelector("span"),t[key]);
      if(routes[key])attr(el,"href",localized(routes[key]));
      const active=key==="home"&&page()==="home"||key==="shop"&&["shop","product"].includes(page())||key==="account"&&page()==="account";
      if(active)attr(el,"aria-current","page");else el.removeAttribute("aria-current");
    }
    decorate(panel,t);
    document.body.classList.add("zwm-phone-nav");
  }
  function schedule(){if(!frame)frame=requestAnimationFrame(refresh)}
  function init(){
    refresh();
    document.addEventListener("click",e=>{
      if(!mq.matches||!document.body.classList.contains("zwm-phone-nav"))return;
      const el=e.target.closest?.("[data-phone-nav],[data-zwm-menu-shortcut],[data-mobile-menu-search]");
      if(!el||e.defaultPrevented||e.button!==0||e.metaKey||e.ctrlKey||e.shiftKey||e.altKey)return;
      const key=el.dataset.phoneNav;
      if(key==="points"){
        e.preventDefault();
        window.ZWM_CLOSE_NAV?.();
        const native=document.getElementById("mounehRewardsButton");
        if(native)native.click();else location.href=localized("/account");
      }else if(key==="search"||el.hasAttribute("data-mobile-menu-search")){
        if(page()==="shop"&&activateSearch())e.preventDefault();
      }else if(el.dataset.zwmMenuShortcut==="saved"&&page()==="shop"&&activateSaved())e.preventDefault();
      else if(key==="account"){
        const native=document.getElementById("mounehAccountButton");
        if(native?.getAttribute("href"))attr(el,"href",localized(native.getAttribute("href")));
      }
    },true);
    if(mq.addEventListener)mq.addEventListener("change",schedule);else mq.addListener(schedule);
    document.addEventListener("zwm:localechange",schedule);
    document.addEventListener("zwm:cart-rendered",schedule);
    window.addEventListener("pageshow",schedule);
    document.addEventListener("click",e=>{if(e.target.closest?.("#navToggle"))schedule()},{passive:true});
    if("MutationObserver" in window){
      new MutationObserver(schedule).observe(document.documentElement,{attributes:true,attributeFilter:["lang","dir"]});
      const account=document.getElementById("mounehAccountButton");
      if(account)new MutationObserver(schedule).observe(account,{attributes:true,attributeFilter:["href"]});
    }
    if(mq.matches&&page()==="shop"&&location.hash==="#favoritesOnly")setTimeout(activateSaved,250);
    setTimeout(schedule,400);
  }
  if(document.readyState==="loading")document.addEventListener("DOMContentLoaded",init,{once:true});else init();
})();
