(function(){
"use strict";
if(window.__ZWM_CUSTOMER_NOTIFICATIONS_V1__)return;
window.__ZWM_CUSTOMER_NOTIFICATIONS_V1__=true;
const KEY="zwm:mouneh:session:v1";
const CFG="/admin-config.js?v=20261006-notificationhardening1";

const PROMPT_KEY="zwm:notification-reminder:v1";
let authGeneration=0,authJob=null,verifiedToken="",enableJob=null,permissionNotice="",deviceEnabled=false,deviceKnown=false,deviceCheck=null;
let cfg=null,user=null,rows=[];
let bellRefreshInFlight=null,lastBellRefreshAt=0,lastOrderSignal="";
const BELL_STALE_MS=60000;
const BELL_BACKGROUND_REFRESH_MS=120000;
const REQUEST_TIMEOUT_MS=12000;
const $=(s,r=document)=>r.querySelector(s);
const esc=v=>String(v??"").replace(/[&<>"']/g,c=>({"&":"&amp;","<":"&lt;",">":"&gt;",'"':"&quot;","'":"&#39;"}[c]));
const lang=()=>{try{return window.ZWM_LOCALE?.get?.()||"en"}catch{return"en"}};
const C={
 en:{
  notifications:"Notifications",title:"Account alerts",copy:"Get important updates about orders and wholesale requests linked to this account.",
  enable:"Enable on this device",enabled:"On for this device",off:"Not enabled on this device",blocked:"Blocked by browser",
  unsupported:"Push notifications unavailable",test:"Send test",testing:"Sending test notification…",
  delivered:"Test sent. Check the notifications on this device.",retry:"Temporary delivery issue. It will retry automatically.",
  order:"Order status updates",orderHelp:"Order received, confirmed, preparing, out for delivery, delivered, cancelled, or an item needing attention.",wholesale:"Wholesale request updates",wholesaleHelp:"Status changes such as review, follow-up, approval or more information needed.",
  note:"Your phone or computer controls notification sounds, vibration, Focus and Do Not Disturb.",
  ios:"On iPhone, add Zayt w Mouneh to your Home Screen, open it there, then enable notifications.",
  empty:"No notifications yet.",markAll:"Mark all as read",now:"Now"
 },
 ar:{
  notifications:"الإشعارات",title:"تنبيهات الحساب",copy:"احصل على تحديثات مهمة حول الطلبات وطلبات الجملة المرتبطة بهذا الحساب.",
  enable:"تفعيل على هذا الجهاز",enabled:"مفعّلة على هذا الجهاز",off:"غير مفعّلة على هذا الجهاز",blocked:"محظورة من المتصفح",
  unsupported:"الإشعارات غير متاحة",test:"إرسال اختبار",testing:"جارٍ إرسال الإشعار التجريبي…",
  delivered:"تم إرسال الاختبار. تحقق من إشعارات هذا الجهاز.",retry:"تعذّر التسليم مؤقتاً وسيتم إعادة المحاولة تلقائياً.",
  order:"تحديثات حالة الطلب",orderHelp:"تم الاستلام، التأكيد، التحضير، خرج للتوصيل، التسليم، الإلغاء، أو وجود صنف يحتاج إلى متابعة.",wholesale:"تحديثات طلبات الجملة",wholesaleHelp:"تغييرات الحالة مثل المراجعة أو المتابعة أو الموافقة أو الحاجة إلى معلومات إضافية.",
  note:"الهاتف أو الكمبيوتر هو الذي يتحكم بالصوت والاهتزاز ووضع التركيز وعدم الإزعاج.",
  ios:"على iPhone، أضف زيت ومونة إلى الشاشة الرئيسية وافتحه منها ثم فعّل الإشعارات.",
  empty:"لا توجد إشعارات بعد.",markAll:"تحديد الكل كمقروء",now:"الآن"
 },
 fr:{
  notifications:"Notifications",title:"Alertes du compte",copy:"Recevez les mises à jour importantes des commandes et demandes de gros liées à ce compte.",
  enable:"Activer sur cet appareil",enabled:"Activées sur cet appareil",off:"Non activées sur cet appareil",blocked:"Bloquées par le navigateur",
  unsupported:"Notifications push indisponibles",test:"Envoyer un test",testing:"Envoi de la notification test…",
  delivered:"Test envoyé. Vérifiez les notifications de cet appareil.",retry:"Échec temporaire. Une nouvelle tentative sera faite automatiquement.",
  order:"Mises à jour de commande",orderHelp:"Commande reçue, confirmée, en préparation, en livraison, livrée, annulée ou article nécessitant votre attention.",wholesale:"Mises à jour des demandes de gros",wholesaleHelp:"Changements de statut : examen, suivi, approbation ou informations complémentaires.",
  note:"Votre téléphone ou ordinateur contrôle les sons, vibrations, Concentration et Ne pas déranger.",
  ios:"Sur iPhone, ajoutez Zayt w Mouneh à l’écran d’accueil, ouvrez-la depuis cet écran, puis activez les notifications.",
  empty:"Aucune notification.",markAll:"Tout marquer comme lu",now:"À l’instant"
 }
};
const tr=k=>(C[lang()]||C.en)[k]||k;
const L=(en,ar,fr)=>lang()==="ar"?ar:lang()==="fr"?fr:en;
function notificationSupport(){return !!(window.Notification&&"PushManager"in window&&"serviceWorker"in navigator)}
function isAppleMobile(){return /iPhone|iPad|iPod/i.test(navigator.userAgent)||(navigator.platform==="MacIntel"&&navigator.maxTouchPoints>1)}
function installed(){return !!(navigator.standalone||window.matchMedia?.("(display-mode: standalone)").matches)}
function snoozed(){try{return Number(localStorage.getItem(PROMPT_KEY)||0)>Date.now()}catch{return false}}
function remindLater(){try{localStorage.setItem(PROMPT_KEY,String(Date.now()+7*86400000))}catch{};renderPermissionInvites()}
function permissionEligible(){return !!user&&notificationSupport()&&Notification.permission!=="denied"&&!deviceEnabled&&deviceKnown}
function renderPermissionInvites(){
 const host=$('[data-account-panel="overview"]'),old=$("#zwmNotificationInvitation");
 const show=!!host&&!!user&&(permissionEligible()||(!notificationSupport()&&isAppleMobile()&&!installed()))&&!snoozed();
 if(!show){old?.remove()}else if(!old){
  const el=document.createElement("section");el.id="zwmNotificationInvitation";el.className="zwm-notification-invite account-card";
  host.prepend(el);el.addEventListener("click",inviteAction);
 }
 const invite=$("#zwmNotificationInvitation");
 if(invite){const markup=inviteMarkup(true);if(invite.dataset.rendered!==markup){invite.innerHTML=markup;invite.dataset.rendered=markup}}
 const bellInvite=$("#zwmBellInvitation");
 if(bellInvite){bellInvite.hidden=!user||deviceEnabled||(!deviceKnown&&notificationSupport());const markup=bellInvite.hidden?"":inviteMarkup(false);if(bellInvite.dataset.rendered!==markup){bellInvite.innerHTML=markup;bellInvite.dataset.rendered=markup}}
}
function inviteMarkup(allowLater){
 const supported=notificationSupport(),blocked=supported&&Notification.permission==="denied";
 const title=L("Stay updated on your orders","تابع مستجدات طلباتك","Suivez vos commandes");
 const detail=blocked?L("Notifications are blocked. You can allow them in your device or browser settings.","الإشعارات محظورة. يمكنك السماح بها من إعدادات الجهاز أو المتصفح.","Les notifications sont bloquées. Autorisez-les dans les réglages de votre appareil ou navigateur."):!supported?(isAppleMobile()&&!installed()?tr("ios"):tr("unsupported")):L("Know when your order is confirmed, prepared and on its way. No promotional alerts.","اعرف متى يتم تأكيد طلبك وتحضيره وإرساله للتوصيل. دون تنبيهات ترويجية.","Soyez informé de la confirmation, de la préparation et de la livraison de votre commande. Sans alertes promotionnelles.");
 return '<div class="zwm-invite-heading"><span class="zwm-invite-icon" aria-hidden="true"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7"><path d="M18 8a6 6 0 0 0-12 0c0 7-3 7-3 9h18c0-2-3-2-3-9M10 21h4"/></svg></span><div><strong>'+esc(title)+'</strong><p>'+esc(detail)+'</p></div></div>'+((supported&&!blocked)?'<div class="zwm-invite-actions"><button type="button" class="zwm-invite-primary" data-invite-enable '+(enableJob?"disabled":"")+'>'+esc(enableJob?L("Enabling…","جارٍ التفعيل…","Activation…"):L("Enable notifications","فعّل الإشعارات","Activer les notifications"))+'</button>'+(allowLater?'<button type="button" data-invite-later>'+esc(L("Not now","ليس الآن","Plus tard"))+'</button>':"")+'</div>':allowLater?'<div class="zwm-invite-actions"><button type="button" data-invite-later>'+esc(L("Not now","ليس الآن","Plus tard"))+'</button></div>':"")+'<p class="zwm-invite-feedback" role="status">'+esc(permissionNotice)+'</p>';
}
async function inviteAction(e){
 if(e.target.closest("[data-invite-later]")){remindLater();return}
 if(!e.target.closest("[data-invite-enable]"))return;
 await enableNotifications();
}
async function enableNotifications(){
 if(enableJob||!user)return enableJob;
 permissionNotice="";
 const generation=authGeneration,owner=user.id;
 const job=(async()=>{try{
   const device=await subscribe();
   if(generation!==authGeneration||user?.id!==owner)return;
   if(!device)throw Error("Subscription not confirmed");
   deviceEnabled=true;deviceKnown=true;
   permissionNotice=L("Notifications are on.","تم تفعيل الإشعارات.","Notifications activées.");
 }catch{
   if(generation!==authGeneration||user?.id!==owner)return;
   permissionNotice=notificationSupport()&&Notification.permission==="denied"?tr("blocked"):L("Could not enable notifications. Please try again.","تعذّر تفعيل الإشعارات. حاول مجدداً.","Impossible d’activer les notifications. Réessayez.");
 }})();
 enableJob=job;renderPermissionInvites();
 try{await job}finally{if(enableJob===job)enableJob=null;if(generation===authGeneration){renderPermissionInvites();const card=$("#zwmCustomerNotifications");if(card)renderCard(card).catch(()=>{});}}
}
async function checkDevice(){
 if(!user)return;
 if(deviceCheck)return deviceCheck;
 const gen=authGeneration;
 const job=(async()=>{try{const device=notificationSupport()&&Notification.permission==="granted"?await registeredDevice():null;if(gen===authGeneration){deviceEnabled=!!device;deviceKnown=true;if(device&&device.locale!==lang())api("push_subscriptions?id=eq."+encodeURIComponent(device.id)+"&user_id=eq."+encodeURIComponent(user.id),{method:"PATCH",headers:{"Prefer":"return=minimal"},body:JSON.stringify({locale:lang()})}).catch(()=>{})}}catch{if(gen===authGeneration)deviceKnown=false}})();
 deviceCheck=job;try{await job}finally{if(deviceCheck===job)deviceCheck=null;if(gen===authGeneration)renderPermissionInvites()}
}
function settleSignedOut(){
 authGeneration++;user=null;rows=[];lastBellRefreshAt=0;lastOrderSignal="";verifiedToken="";deviceEnabled=false;deviceKnown=false;permissionNotice="";deviceCheck=null;enableJob=null;bellRefreshInFlight=null;
 $("#zwmNotificationInvitation")?.remove();$("#zwmCustomerNotifications")?.remove();$("#zwmCustomerNotificationBell")?.remove();
 const badge=$("#zwmCustomerNotificationBadge"),list=$("#zwmCustomerNotificationList"),popover=$("#zwmCustomerNotificationPopover");
 if(badge){badge.textContent="0";badge.hidden=true}
 if(list)list.innerHTML='<p class="zwm-notification-empty">'+esc(tr("empty"))+'</p>';
 if(popover)popover.hidden=true;
}
async function timedFetch(url,opt={}){
 const controller=typeof AbortController==="function"?new AbortController():null;
 const timer=controller?setTimeout(()=>controller.abort(),REQUEST_TIMEOUT_MS):null;
 try{return await fetch(url,{...opt,...(controller?{signal:controller.signal}:{})})}
 finally{if(timer)clearTimeout(timer)}
}
function sess(){try{return JSON.parse(localStorage.getItem(KEY)||"null")}catch{return null}}
async function setup(){
 if(window.ZWM_CMS_CONFIG){cfg=window.ZWM_CMS_CONFIG;return}
 await new Promise(res=>{const s=document.createElement("script");s.src=CFG;s.onload=res;s.onerror=res;document.head.appendChild(s)});
 cfg=window.ZWM_CMS_CONFIG||null;
}
function headers(extra={}){
 const s=sess();
 return {"apikey":cfg.supabasePublishableKey,"Content-Type":"application/json",...(s?.access_token?{"Authorization":"Bearer "+s.access_token}:{}),...extra};
}
async function api(path,opt={},retry=true){
 const r=await timedFetch(cfg.supabaseUrl.replace(/\/$/,"")+"/rest/v1/"+path,{...opt,headers:{...headers(),...(opt.headers||{})}});
 const d=await r.json().catch(()=>null);
 if(r.status===401&&retry){
  const refreshed=await window.ZWM_REWARDS?.auth?.refreshSession?.();
  if(refreshed?.access_token)return api(path,opt,false);
  settleSignedOut();
 }
 if(!r.ok)throw Error(d?.message||d?.hint||"Request failed");
 return d;
}
async function me(retry=true){
 const s=sess();if(!s?.access_token)return null;
 const r=await timedFetch(cfg.supabaseUrl.replace(/\/$/,"")+"/auth/v1/user",{headers:headers()});
 if(r.status===401&&retry){
  const refreshed=await window.ZWM_REWARDS?.auth?.refreshSession?.();
  if(refreshed?.access_token)return me(false);
  settleSignedOut();return null;
 }
 return r.ok?r.json():null;
}
function b64(s){const p="=".repeat((4-s.length%4)%4),raw=atob((s+p).replace(/-/g,"+").replace(/_/g,"/"));return Uint8Array.from([...raw].map(c=>c.charCodeAt(0)))}
async function reg(){
 if(!("serviceWorker"in navigator))throw Error(tr("unsupported"));
 const existing=await navigator.serviceWorker.getRegistration("/");
 return existing||navigator.serviceWorker.register("/admin-sw.js",{scope:"/",updateViaCache:"none"});
}
async function readyWorker(){
 let timer;try{return await Promise.race([navigator.serviceWorker.ready,new Promise((_,reject)=>{timer=setTimeout(()=>reject(Error("Worker unavailable")),REQUEST_TIMEOUT_MS)})])}finally{clearTimeout(timer)}
}
async function currentSub(){if(!notificationSupport())return null;const registration=await reg();return registration.pushManager.getSubscription()}
async function registeredDevice(){
 const s=await currentSub();if(!s)return null;
 if(!user)return null;
 const d=await api("push_subscriptions?select=id,endpoint,enabled,revoked_at,last_success_at,locale&user_id=eq."+encodeURIComponent(user.id)+"&audience=eq.customer&endpoint=eq."+encodeURIComponent(s.endpoint)+"&enabled=eq.true&revoked_at=is.null&limit=1");
 return d?.[0]||null;
}
async function subscribe(){
 const owner=user?.id,generation=authGeneration;
 if(!owner||!notificationSupport())throw Error(tr("unsupported"));
 const valid=()=>generation===authGeneration&&user?.id===owner&&!!sess()?.access_token;
 if(Notification.permission==="denied")throw Error(tr("blocked"));
 if(Notification.permission!=="granted"&&await Notification.requestPermission()!=="granted")throw Error(tr("blocked"));
 if(!valid())throw Error("Session changed");
 await reg();const registration=await readyWorker();
 if(!valid())throw Error("Session changed");
 let sub=await registration.pushManager.getSubscription();
 if(!sub){let key=await api("rpc/zwm_push_public_key",{method:"POST",body:"{}"});if(!key){await new Promise(x=>setTimeout(x,700));key=await api("rpc/zwm_push_public_key",{method:"POST",body:"{}"})}if(!key||!valid())throw Error("Push temporarily unavailable");sub=await registration.pushManager.subscribe({userVisibleOnly:true,applicationServerKey:b64(key)})}
 if(!valid())throw Error("Session changed");
 const j=sub.toJSON();
 await api("push_subscriptions?on_conflict=endpoint,audience",{method:"POST",headers:{"Prefer":"resolution=merge-duplicates,return=minimal"},body:JSON.stringify({
  user_id:owner,audience:"customer",endpoint:j.endpoint,p256dh:j.keys.p256dh,auth_key:j.keys.auth,
  device_label:/iPhone/i.test(navigator.userAgent)?"iPhone":/iPad/i.test(navigator.userAgent)?"iPad":/Android/i.test(navigator.userAgent)?"Android":/Windows/i.test(navigator.userAgent)?"Windows PC":/Mac/i.test(navigator.userAgent)?"Mac":"Browser device",
  browser_label:(navigator.userAgent||"").slice(0,100),locale:lang(),enabled:true,revoked_at:null,last_used_at:new Date().toISOString()
 })});
 if(!valid())throw Error("Session changed");
 return registeredDevice();
}
async function bootstrapPrefs(){
 const now=new Date().toISOString(),defaults=["order_updates","wholesale","customer_requests"].map(category=>({user_id:user.id,category,in_app_enabled:true,push_enabled:true,updated_at:now}));
 await api("notification_preferences?on_conflict=user_id,category",{method:"POST",headers:{"Prefer":"resolution=ignore-duplicates,return=minimal"},body:JSON.stringify(defaults)}).catch(()=>{});
}
function statusTitle(n){
 const m=n.metadata||{},ref=m.reference||n.entity_id||"";
 if(String(n.notification_type||"").startsWith("RETURN_")){
  const status=String(m.status||"");
  const map={
   submitted:lang()==="ar"?"تم استلام طلب المشكلة":lang()==="fr"?"Demande reçue":"Request received",
   under_review:lang()==="ar"?"الطلب قيد المراجعة":lang()==="fr"?"Demande en cours d’examen":"Request under review",
   awaiting_customer:lang()==="ar"?"معلومات إضافية مطلوبة":lang()==="fr"?"Informations requises":"More information needed",
   return_authorized:lang()==="ar"?"تمت الموافقة على الإرجاع":lang()==="fr"?"Retour autorisé":"Return authorized",
   resolution_in_progress:lang()==="ar"?"الحل قيد التنفيذ":lang()==="fr"?"Solution en cours":"Resolution in progress",
   completed:lang()==="ar"?"اكتمل الطلب":lang()==="fr"?"Demande terminée":"Request completed",
   rejected:lang()==="ar"?"تمت مراجعة الطلب":lang()==="fr"?"Demande examinée":"Request reviewed"
  };
  return (map[status]||(lang()==="ar"?"تحديث على طلب الإرجاع":lang()==="fr"?"Mise à jour de votre demande":"Return / product issue update"))+(ref?" · "+ref:"");
 }
 if(n.notification_type==="ORDER_CREATED")return (lang()==="ar"?"تم استلام الطلب":lang()==="fr"?"Commande reçue":"Order received")+(ref?" · "+ref:"");
 if(n.notification_type==="ORDER_ITEM_ATTENTION")return (lang()==="ar"?"هناك صنف في طلبك يحتاج إلى متابعة":lang()==="fr"?"Un article de votre commande nécessite votre attention":"An item in your order needs attention")+(ref?" · "+ref:"");
 if(n.notification_type==="ORDER_STATUS_CHANGED"){
  const map={
   en:{confirmed:"Order confirmed",preparing:"Order is being prepared",out_for_delivery:"Out for delivery",delivered:"Order delivered",cancelled:"Order cancelled"},
   ar:{confirmed:"تم تأكيد الطلب",preparing:"الطلب قيد التحضير",out_for_delivery:"الطلب خرج للتوصيل",delivered:"تم تسليم الطلب",cancelled:"تم إلغاء الطلب"},
   fr:{confirmed:"Commande confirmée",preparing:"Commande en préparation",out_for_delivery:"Commande en livraison",delivered:"Commande livrée",cancelled:"Commande annulée"}
  };
  return ((map[lang()]||map.en)[m.status]||tr("notifications"))+(ref?" · "+ref:"");
 }
 if(n.notification_type==="WHOLESALE_STATUS_CHANGED"){
  const map={
   en:{new:"Wholesale request received",contacted:"Wholesale request contacted",needs_information:"Wholesale request needs information",quote_preparing:"Wholesale quote in preparation",quote_sent:"Wholesale quote sent",negotiating:"Wholesale request in discussion",approved:"Wholesale request approved",converted:"Wholesale request completed",lost:"Wholesale request closed",archived:"Wholesale request archived"},
   ar:{new:"تم استلام طلب الجملة",contacted:"تم التواصل بشأن طلب الجملة",needs_information:"طلب الجملة يحتاج معلومات إضافية",quote_preparing:"يتم تحضير عرض الجملة",quote_sent:"تم إرسال عرض الجملة",negotiating:"طلب الجملة قيد المناقشة",approved:"تمت الموافقة على طلب الجملة",converted:"اكتمل طلب الجملة",lost:"تم إغلاق طلب الجملة",archived:"تمت أرشفة طلب الجملة"},
   fr:{new:"Demande de gros reçue",contacted:"Contact effectué pour la demande de gros",needs_information:"Informations requises pour la demande de gros",quote_preparing:"Devis de gros en préparation",quote_sent:"Devis de gros envoyé",negotiating:"Demande de gros en discussion",approved:"Demande de gros approuvée",converted:"Demande de gros finalisée",lost:"Demande de gros clôturée",archived:"Demande de gros archivée"}
  };
  return ((map[lang()]||map.en)[m.status]||tr("wholesale"))+(ref?" · "+ref:"");
 }
 return tr("notifications");
}
function notificationDetail(n){
 const m=n.metadata||{};
 if(n.notification_type==="ORDER_CREATED")return L("Thank you for your order. We’ll keep you updated.","شكراً لطلبك. سنبقيك على اطلاع.","Merci pour votre commande. Nous vous tiendrons informé.");
 if(n.notification_type==="ORDER_STATUS_CHANGED"){
  const copy={
   confirmed:L("Your order is confirmed. Thank you for choosing us.","تم تأكيد طلبك. شكراً لاختيارك زيت ومونة.","Votre commande est confirmée. Merci de votre confiance."),
   preparing:L("We’re getting your pantry favourites ready.","نحضّر الآن منتجات المونة التي اخترتها.","Nous préparons vos produits préférés."),
   out_for_delivery:L("Your order is on its way to you.","طلبك في الطريق إليك.","Votre commande est en route."),
   delivered:L("Enjoy your mouneh! Thank you for shopping with us.","صحتين! شكراً لتسوّقك معنا.","Bonne dégustation ! Merci de votre confiance."),
   cancelled:L("Open your order for details or contact us for help.","افتح طلبك للاطلاع على التفاصيل أو تواصل معنا للمساعدة.","Consultez votre commande ou contactez-nous pour obtenir de l’aide.")
  };return copy[m.status]||L("View your order for the latest update.","اطّلع على آخر تحديث لطلبك.","Consultez la dernière mise à jour de votre commande.")
 }
 if(n.notification_type==="ORDER_ITEM_ATTENTION")return L("Please check your order for details.","يرجى مراجعة تفاصيل طلبك.","Veuillez consulter les détails de votre commande.");
 return L("Open your account to see the update.","افتح حسابك للاطلاع على التحديث.","Ouvrez votre compte pour consulter la mise à jour.");
}
function iconFor(n){if(String(n.notification_type||"").startsWith("RETURN_"))return"↩";if(n.notification_type==="WHOLESALE_STATUS_CHANGED")return"📦";if(n.notification_type==="ORDER_CREATED")return"🧺";if(n.notification_type==="ORDER_ITEM_ATTENTION")return"⚠️";if(n.notification_type==="ORDER_STATUS_CHANGED"){const s=n.metadata?.status;return s==="out_for_delivery"?"🚚":s==="delivered"?"✓":s==="cancelled"?"×":"📦"}return"🔔"}
function timeLabel(v){const t=new Date(v),s=Math.max(0,Math.floor((Date.now()-t.getTime())/1000));if(s<60)return tr("now");if(s<3600)return Math.floor(s/60)+(lang()==="ar"?" د":lang()==="fr"?" min":" min");if(s<86400)return Math.floor(s/3600)+(lang()==="ar"?" س":lang()==="fr"?" h":" h");return t.toLocaleDateString(lang()==="ar"?"ar-LB":lang()==="fr"?"fr-LB":"en-LB",{month:"short",day:"numeric"})}
function safeRoute(route){try{const u=new URL(route||"/account",location.origin);return u.origin===location.origin?u.pathname+u.search+u.hash:"/account"}catch{return"/account"}}
async function fetchNotifications(){
 const generation=authGeneration,owner=user.id;
 const all=await api("notifications?select=*&user_id=eq."+encodeURIComponent(owner)+"&audience=eq.customer&order=created_at.desc&limit=40");
 if(generation!==authGeneration||user?.id!==owner)return null;
 rows=(all||[]).filter(n=>n.notification_type!=="TEST_PUSH");
 return rows;
}
async function markRead(id){await api("notifications?id=eq."+encodeURIComponent(id),{method:"PATCH",keepalive:true,headers:{"Prefer":"return=minimal"},body:JSON.stringify({read_at:new Date().toISOString()})})}
async function markAll(){await api("notifications?user_id=eq."+encodeURIComponent(user.id)+"&audience=eq.customer&read_at=is.null",{method:"PATCH",headers:{"Prefer":"return=minimal"},body:JSON.stringify({read_at:new Date().toISOString()})});await refreshBell(true)}
async function refreshBell(force=false){
 if(!user)return;
 if(!force&&lastBellRefreshAt&&Date.now()-lastBellRefreshAt<BELL_STALE_MS)return;
 if(bellRefreshInFlight)return bellRefreshInFlight;
 const generation=authGeneration;
 const job=(async()=>{
  try{
   if(!await fetchNotifications()||generation!==authGeneration)return;
   lastBellRefreshAt=Date.now();
   const orderSignal=rows.filter(n=>n.notification_type==="ORDER_STATUS_CHANGED"||n.notification_type==="ORDER_ITEM_ATTENTION"||n.notification_type==="ORDER_CREATED").slice(0,8).map(n=>[n.id,n.created_at,n.metadata?.status].join(":")).join("|");
   if(lastOrderSignal&&orderSignal!==lastOrderSignal)document.dispatchEvent(new CustomEvent("zwm:customer-order-changed"));
   lastOrderSignal=orderSignal;
   const unread=rows.filter(n=>!n.read_at).length,b=$("#zwmCustomerNotificationBadge"),list=$("#zwmCustomerNotificationList");
   if(b){b.textContent=String(unread);b.hidden=!unread}
   if(list)list.innerHTML=rows.length?rows.slice(0,20).map(n=>'<button type="button" class="zwm-notification-item '+(!n.read_at?"is-unread":"")+'" data-customer-notification="'+esc(n.id)+'"><span class="zwm-notification-icon" aria-hidden="true">'+iconFor(n)+'</span><span class="zwm-notification-copy"><strong>'+esc(statusTitle(n))+'</strong><span class="zwm-notification-detail">'+esc(notificationDetail(n))+'</span><small>'+esc(timeLabel(n.created_at))+'</small></span>'+(!n.read_at?'<span class="zwm-unread-dot" aria-label="'+esc(L("Unread","غير مقروء","Non lu"))+'"></span>':'')+'</button>').join(""):'<p class="zwm-notification-empty">'+esc(tr("empty"))+'</p>';
  }catch{}
 })();
 bellRefreshInFlight=job;
 try{return await job}finally{if(bellRefreshInFlight===job)bellRefreshInFlight=null}
}
function bellShell(){
 const actions=$(".site-header .nav-actions")||$(".c6-nav-actions")||$(".commerce-header-actions")||$(".nav-actions");
 if(!actions)return;
 let bell=$("#zwmCustomerNotificationBell");
 if(bell&&bell.parentElement!==actions)actions.insertBefore(bell,actions.querySelector("#mounehRewardsButton,#mounehAccountButton,a[href^='/account'],a[href*='/account']")||null);
 if(bell){bell.setAttribute("aria-label",tr("notifications"));return}
 bell=document.createElement("button");
 bell.id="zwmCustomerNotificationBell";bell.className="zwm-customer-notification-bell";bell.type="button";bell.setAttribute("aria-label",tr("notifications"));bell.setAttribute("aria-expanded","false");bell.setAttribute("aria-controls","zwmCustomerNotificationPopover");
 bell.innerHTML='<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M18 8a6 6 0 0 0-12 0c0 7-3 7-3 9h18c0-2-3-2-3-9"/><path d="M10 21h4"/></svg><span id="zwmCustomerNotificationBadge" hidden>0</span>';
 const anchor=actions.querySelector("#mounehRewardsButton,#mounehAccountButton,a[href^='/account'],a[href*='/account']");
 actions.insertBefore(bell,anchor||null);
 let pop=$("#zwmCustomerNotificationPopover");
 if(!pop){
  pop=document.createElement("section");pop.id="zwmCustomerNotificationPopover";pop.className="zwm-notification-popover zwm-customer-notification-popover";pop.hidden=true;
  pop.innerHTML='<header><strong data-notification-title>'+esc(tr("notifications"))+'</strong><button type="button" class="zwm-mark-all" data-customer-mark-all>'+esc(tr("markAll"))+'</button><button type="button" class="zwm-notification-close" data-notification-close aria-label="'+esc(L("Close","إغلاق","Fermer"))+'">×</button></header><div id="zwmBellInvitation" class="zwm-notification-invite" hidden></div><div id="zwmCustomerNotificationList"></div>';
  document.body.appendChild(pop);
  pop.addEventListener("click",e=>{if(e.target.closest("[data-notification-close]")){closeBell(true);return}if(e.target.closest("[data-invite-enable]")){inviteAction(e);return}if(e.target.closest("[data-customer-mark-all]")){markAll().catch(()=>{});return}const item=e.target.closest("[data-customer-notification]");if(!item)return;const n=rows.find(x=>x.id===item.dataset.customerNotification);if(n){markRead(n.id).catch(()=>{});location.href=safeRoute(n.route)}});
 }
 bell.addEventListener("click",e=>{e.stopPropagation();if(!pop.hidden){closeBell();return}pop.hidden=false;bell.setAttribute("aria-expanded","true");renderPermissionInvites();refreshBell(true);checkDevice()});
 if(!document.documentElement.dataset.zwmCustomerNotificationDismissBound){
  document.documentElement.dataset.zwmCustomerNotificationDismissBound="1";
  document.addEventListener("click",e=>{const p=$("#zwmCustomerNotificationPopover");if(p&&!p.hidden&&!e.target.closest("#zwmCustomerNotificationPopover")&&!e.target.closest("#zwmCustomerNotificationBell"))closeBell()});
  document.addEventListener("keydown",e=>{if(e.key==="Escape"&&!$("#zwmCustomerNotificationPopover")?.hidden)closeBell(true)});
 }
 refreshBell();
}
function closeBell(focus=false){const pop=$("#zwmCustomerNotificationPopover"),bell=$("#zwmCustomerNotificationBell");if(pop)pop.hidden=true;if(bell){bell.setAttribute("aria-expanded","false");if(focus)bell.focus()}}
async function testProduction(root){
 const help=$("[data-help]",root),device=await registeredDevice();
 if(!device)throw Error(lang()==="ar"?"فعّل الإشعارات على هذا الجهاز أولاً.":lang()==="fr"?"Activez d’abord les notifications sur cet appareil.":"Enable notifications on this device first.");
 help.textContent=tr("testing");
 const notificationId=await api("rpc/notification_create_customer_test",{method:"POST",body:JSON.stringify({p_subscription_id:device.id})});
 let status=null;
 for(let i=0;i<8;i++){
  await new Promise(x=>setTimeout(x,500));
  status=await api("rpc/notification_test_status",{method:"POST",body:JSON.stringify({p_notification_id:notificationId})}).catch(()=>null);
  if(status&&["sent","dead","no_subscriptions","disabled"].includes(status.status))break;
 }
 if(status?.status==="sent"&&status?.delivery_state==="accepted"){
  help.textContent=tr("delivered");
  await api("notifications?id=eq."+encodeURIComponent(notificationId),{method:"PATCH",headers:{"Prefer":"return=minimal"},body:JSON.stringify({read_at:new Date().toISOString()})}).catch(()=>{});
  refreshBell().catch(()=>{});
 }else if(status?.status==="retry")help.textContent=tr("retry");
 else if(status)throw Error("Test push failed: "+(status.error_category||status.last_error||status.status));
 else help.textContent=lang()==="ar"?"تم وضع الاختبار في قائمة الإرسال.":lang()==="fr"?"Test mis en file d’attente.":"Test queued for delivery.";
}
async function renderCard(root){
 const badge=$("[data-state]",root),enable=$("[data-enable]",root),test=$("[data-test]",root),help=$("[data-help]",root);
 const unsupported=!notificationSupport();
 const denied=!unsupported&&Notification.permission==="denied";
 const generation=authGeneration;
 const device=unsupported||denied?null:await registeredDevice().catch(()=>null);
 if(generation!==authGeneration||!user||!root.isConnected)return;
 badge.classList.toggle("is-on",!!device);
 badge.classList.toggle("is-off",!device);
 badge.textContent=unsupported?tr("unsupported"):denied?tr("blocked"):device?tr("enabled"):tr("off");
 enable.hidden=unsupported||denied||!!device;
 test.disabled=!device;
 test.setAttribute("aria-disabled",String(!device));
 if(isAppleMobile()&&!installed()&&!device)help.textContent=tr("ios");
 const prefs=await api("notification_preferences?select=*&user_id=eq."+encodeURIComponent(user.id));
 if(generation!==authGeneration||!root.isConnected)return;
 const prefMap=new Map((prefs||[]).map(x=>[x.category,x]));
 root.querySelectorAll("[data-pref]").forEach(input=>{const pref=prefMap.get(input.dataset.pref);input.checked=pref?pref.push_enabled!==false:true});
}
async function cardAction(e){
 const root=e.currentTarget,help=$("[data-help]",root);
 try{
  if(e.target.closest("[data-enable]")){const button=e.target.closest("[data-enable]");button.disabled=true;try{await enableNotifications();help.textContent=permissionNotice;await renderCard(root)}finally{button.disabled=false}return}
  if(e.target.closest("[data-test]")){const b=e.target.closest("[data-test]");if(b.disabled)return;b.disabled=true;try{await testProduction(root)}finally{if(root.isConnected)await renderCard(root).catch(()=>{})}return}
  const t=e.target.closest("[data-pref]");if(t)await api("notification_preferences?user_id=eq."+encodeURIComponent(user.id)+"&category=eq."+encodeURIComponent(t.dataset.pref),{method:"PATCH",headers:{"Prefer":"return=minimal"},body:JSON.stringify({push_enabled:t.checked,updated_at:new Date().toISOString()})});
 }catch(err){help.textContent=L("Could not save notification settings. Please try again.","تعذّر حفظ إعدادات الإشعارات. حاول مجدداً.","Impossible d’enregistrer les réglages. Réessayez.");renderCard(root).catch(()=>{})}
}
function cardShell(){
 const host=$('[data-account-panel="profile"]');if(!host||$("#zwmCustomerNotifications"))return;
 const card=document.createElement("section");card.id="zwmCustomerNotifications";card.className="account-card zwm-account-notifications";
 card.innerHTML='<div class="zwm-customer-notification-head"><div><p class="account-eyebrow">'+esc(tr("notifications"))+'</p><h2>'+esc(tr("title"))+'</h2><p>'+esc(tr("copy"))+'</p></div><span class="zwm-customer-notification-state" data-state></span></div><div class="zwm-customer-notification-control"><div><strong>'+esc(tr("order"))+'</strong><small>'+esc(tr("orderHelp"))+'</small></div><label class="zwm-customer-switch"><input type="checkbox" aria-label="'+esc(tr("order"))+'" data-pref="order_updates"><span aria-hidden="true"></span></label></div><div class="zwm-customer-notification-control"><div><strong>'+esc(tr("wholesale"))+'</strong><small>'+esc(tr("wholesaleHelp"))+'</small></div><label class="zwm-customer-switch"><input type="checkbox" aria-label="'+esc(tr("wholesale"))+'" data-pref="wholesale"><span aria-hidden="true"></span></label></div><div class="zwm-customer-notification-footer"><div class="zwm-notification-actions"><button class="account-primary" type="button" data-enable>'+esc(tr("enable"))+'</button><button type="button" data-test>'+esc(tr("test"))+'</button></div><p class="account-status" data-help></p></div><p class="zwm-customer-notification-note">'+esc(tr("note"))+'</p>';
 host.appendChild(card);card.addEventListener("click",cardAction);renderCard(card).catch(()=>{});
}
async function boot(){
 const style=document.querySelector('link[href*="notifications-v1.css"]');
 if(style&&!style.href.includes("customer-polish1"))style.href="/notifications-v1.css?v=20261219-customer-polish1";
 const accountPage=document.body.dataset.page==="account";
 let shellQueued=false;
 const refreshShell=()=>{
  if(shellQueued||!user)return;shellQueued=true;
  requestAnimationFrame(()=>{shellQueued=false;if(!user)return;bellShell();if(accountPage)cardShell();renderPermissionInvites()});
 };
 async function syncAuth(){
  const token=sess()?.access_token||"";
  if(!token){if(user||authJob)settleSignedOut();authJob=null;return}
  if(!cfg)await setup();if(!cfg||!sess()?.access_token)return;
  if(user&&verifiedToken===token){refreshShell();return}
  if(authJob?.token===token)return authJob.promise;
  const generation=authGeneration,job={token,promise:null};
  authJob=job;
  job.promise=(async()=>{try{
   const next=await me();if(generation!==authGeneration||authJob!==job||!sess()?.access_token)return;
   if(!next){settleSignedOut();return}
   if(user&&user.id!==next.id)settleSignedOut();
   const first=!user;user=next;verifiedToken=sess()?.access_token||token;
   if(first){bellShell();checkDevice();if(accountPage)bootstrapPrefs().catch(()=>{})}
   refreshShell();refreshBell();
  }catch{}finally{if(authJob===job)authJob=null}})();
  return job.promise;
 }
 const header=$(".site-header"),account=$("#accountShell");
 [header,account].filter(Boolean).forEach(target=>new MutationObserver(mutations=>{if(mutations.some(m=>Array.from(m.addedNodes).some(n=>n.nodeType===1&&!n.closest?.(".zwm-notification-invite,.zwm-account-notifications"))))refreshShell()}).observe(target,{subtree:true,childList:true}));
 window.addEventListener("zwm:auth-expired",settleSignedOut);
 window.addEventListener("storage",e=>{if(e.key===KEY||e.key===null)syncAuth()});
 document.addEventListener("zwm:account-updated",()=>syncAuth());
 document.addEventListener("zwm:localechange",()=>{if(!user)return;const card=$("#zwmCustomerNotifications");card?.remove();const pop=$("#zwmCustomerNotificationPopover");if(pop){$("[data-notification-title]",pop).textContent=tr("notifications");$("[data-customer-mark-all]",pop).textContent=tr("markAll")}refreshShell();refreshBell(true);checkDevice()});
 window.addEventListener("focus",()=>{syncAuth();if(!user)return;refreshBell();checkDevice();const card=$("#zwmCustomerNotifications");if(card)renderCard(card).catch(()=>{})});
 document.addEventListener("visibilitychange",()=>{if(!document.hidden){syncAuth();refreshBell()}});
 setInterval(()=>{if(!document.hidden){syncAuth();refreshBell()}},BELL_BACKGROUND_REFRESH_MS);
 await syncAuth();
}
if(document.readyState==="loading")document.addEventListener("DOMContentLoaded",()=>setTimeout(boot,0),{once:true});else setTimeout(boot,0);
})();