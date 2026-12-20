(() => {
  "use strict";

  const AUTH_KEY="zwm:mouneh:session:v1";
  const CLAIMS_KEY="zwm:mouneh:claims:v1";
  const WALLET_KEY="zwm:mouneh:selected-wallet:v1";
  const REFERRAL_KEY="zwm:mouneh:pending-referral:v1";
  const LEGAL_PENDING_KEY="zwm:mouneh:legal-consent-pending:v1";
  const LEGAL_CONSENT_VERSION="2026-10-04";
  const CONFIG_SRC="admin-config.js?v=20261004-rewards4";
  const VERSION="20261215-quietstore1";
  const REQUEST_TIMEOUT_MS=12000;
  const CONFIG_TIMEOUT_MS=8000;
  const ACCOUNT_STALE_MS=120000;
  const PUBLIC_STALE_MS=300000;
  const state={config:null,session:null,authUser:null,publicData:{rewards:[],campaigns:[],config:{}},dashboard:null,loading:false,authMode:"signin",selectedWallet:"",lastSubtotal:0,pendingSignupEmail:"",authNotice:"",googleEnabled:null,pendingOpen:false,referralStatus:null,bonusStatus:null,accountBusy:false,accountError:"",lastAccountLoadAt:0};
  let refreshSessionInFlight=null,dashboardLoadInFlight=null,lastPublicLoadAt=0,sessionInvalidated=false;

  const $=(id)=>document.getElementById(id);
  const esc=(v)=>String(v??"").replace(/[&<>"']/g,(c)=>({"&":"&amp;","<":"&lt;",">":"&gt;",'"':"&quot;","'":"&#39;"}[c]));
  const locale=()=>window.ZWM_LOCALE?.get?.()||(document.documentElement.lang||"en");
  const ar=()=>locale()==="ar";
  const tr=(en,arText,frText)=>locale()==="ar"?arText:locale()==="fr"?(frText??(window.ZWM_FR_TRANSLATE?window.ZWM_FR_TRANSLATE(en):en)):en;
  const ltr=(v)=>ar()?"\u2066"+String(v??"")+"\u2069":String(v??"");
  const money=(v)=>ltr("$"+(Number(v)||0).toFixed(2));
  function serviceErrorMessage(err){
    if(err?.name==="AbortError")return tr("The account service took too long to respond. Please retry.","استغرقت خدمة الحساب وقتاً طويلاً للرد. يرجى إعادة المحاولة.");
    if(typeof navigator!=="undefined"&&navigator.onLine===false)return tr("You appear to be offline. Reconnect and retry.","يبدو أنك غير متصل بالإنترنت. أعد الاتصال ثم حاول مجدداً.");
    return String(err?.message||err||tr("Account services are temporarily unavailable.","خدمات الحساب غير متاحة مؤقتاً."));
  }
  async function fetchJson(url,options={},timeoutMs=REQUEST_TIMEOUT_MS){
    const controller=new AbortController();
    const timer=setTimeout(()=>controller.abort(),timeoutMs);
    try{
      const response=await fetch(url,{...options,signal:controller.signal});
      const data=await response.json().catch(()=>({}));
      return {response,data};
    }catch(err){
      throw new Error(serviceErrorMessage(err));
    }finally{
      clearTimeout(timer);
    }
  }
  const voucherStatusLabel=(status)=>{
    const s=String(status||"").toLowerCase();
    return s==="reserved"?tr("Reserved","محجوزة"):s==="available"?tr("Available","متاحة"):s==="used"?tr("Used","مستخدمة"):s==="expired"?tr("Expired","منتهية"):status||tr("Unknown","غير معروفة");
  };
  const ledgerReasonLabel=(reason)=>{
    const raw=String(reason||"").trim();
    const known={
      "Welcome to Mouneh Rewards":tr("Welcome to Mouneh Rewards","مكافأة الانضمام إلى نقاط المونة"),
      "Delivered and paid order":tr("Delivered and paid order","طلب تم تسليمه واستلام دفعه"),
      "First delivered and paid order":tr("First delivered and paid order","مكافأة أول طلب تم تسليمه واستلام دفعه"),
      "Friend completed their first qualifying order":tr("Friend completed their first qualifying order","أكمل صديقك أول طلب مؤهل"),
      "Friend completed first qualifying delivered and paid order":tr("Friend completed first qualifying delivered and paid order","أكمل صديقك أول طلب مؤهل وتم تسليمه واستلام دفعه"),
      "Referral welcome bonus":tr("Referral welcome bonus","مكافأة ترحيبية للإحالة"),
      "Birthday surprise":tr("Birthday surprise","مفاجأة عيد الميلاد")
    };
    if(known[raw])return known[raw];
    if(ar()&&raw.startsWith("Owner voucher:"))return raw.replace(/^Owner voucher:\s*/,"قسيمة من المالك: ");
    return raw;
  };
  const uuid=()=>crypto.randomUUID?crypto.randomUUID():"xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx".replace(/[xy]/g,(c)=>{const r=Math.random()*16|0,v=c==="x"?r:(r&3|8);return v.toString(16)});
  const claimToken=()=>{const a=new Uint8Array(32);crypto.getRandomValues(a);return Array.from(a,(n)=>n.toString(16).padStart(2,"0")).join("")};
  const safeJson=(raw,fallback)=>{try{return JSON.parse(raw)||fallback}catch{return fallback}};
  const saveLocal=(k,v)=>{try{localStorage.setItem(k,JSON.stringify(v))}catch{}};
  const readLocal=(k,f)=>{try{return safeJson(localStorage.getItem(k),f)}catch{return f}};
  function normalizeReferral(value){
    return String(value||"").toUpperCase().replace(/[^A-Z0-9]/g,"").slice(0,20);
  }
  function pendingReferral(){
    let fromUrl="";
    try{fromUrl=normalizeReferral(new URL(location.href).searchParams.get("ref")||"")}catch{}
    const stored=normalizeReferral(readLocal(REFERRAL_KEY,"")||"");
    const code=fromUrl||stored;
    if(code)saveLocal(REFERRAL_KEY,code);
    return code;
  }
  function clearPendingReferral(){
    try{localStorage.removeItem(REFERRAL_KEY)}catch{}
    try{
      const u=new URL(location.href);
      if(u.searchParams.has("ref")){
        u.searchParams.delete("ref");
        history.replaceState({},document.title,u.pathname+(u.search||"")+(u.hash||""));
      }
    }catch{}
  }
  async function copyText(value){
    const text=String(value||"");
    if(!text)return false;
    try{
      if(navigator.clipboard?.writeText){
        await navigator.clipboard.writeText(text);
        return true;
      }
    }catch{}
    try{
      const area=document.createElement("textarea");
      area.value=text;
      area.setAttribute("readonly","");
      area.style.position="fixed";
      area.style.opacity="0";
      area.style.pointerEvents="none";
      document.body.appendChild(area);
      area.select();
      area.setSelectionRange(0,text.length);
      const ok=document.execCommand("copy");
      area.remove();
      return !!ok;
    }catch{
      return false;
    }
  }
  function referralShareLink(code){
    const clean=normalizeReferral(code);
    return clean
      ?location.origin+"/account?auth=signup&ref="+encodeURIComponent(clean)+"#signup"
      :location.origin+"/account?auth=signup#signup";
  }
  const accountAuthUrl=()=>location.origin+"/account";
  const authRedirectUrl=()=>accountAuthUrl()+"?mouneh_auth=1";
  function onAccountPage(){
    return document.body?.dataset?.page==="account"||/\/account(?:\.html)?\/?$/.test(location.pathname);
  }
  function goToAccountAfterAuth(){
    if(onAccountPage())return false;
    location.replace(accountAuthUrl()+"#overview");
    return true;
  }
  function cleanAuthUrl(){
    try{
      const u=new URL(location.href);
      ["mouneh_auth","error","error_code","error_description"].forEach(k=>u.searchParams.delete(k));
      u.hash="";
      history.replaceState({},document.title,u.pathname+(u.search||""));
    }catch{}
  }
  async function consumeAuthCallback(){
    const hash=new URLSearchParams(String(location.hash||"").replace(/^#/,""));
    const url=new URL(location.href);
    const err=hash.get("error_description")||hash.get("error")||url.searchParams.get("error_description")||url.searchParams.get("error");
    if(err){
      state.authNotice=decodeURIComponent(String(err).replace(/\+/g," "));
      state.authMode="signin-form";
      cleanAuthUrl();
      return false;
    }
    const callbackType=String(hash.get("type")||url.searchParams.get("type")||"").toLowerCase();
    const access=hash.get("access_token"),refresh=hash.get("refresh_token");
    if(!access)return false;
    const expiresIn=Number(hash.get("expires_in")||3600);
    writeSession({
      access_token:access,
      refresh_token:refresh||"",
      token_type:hash.get("token_type")||"bearer",
      expires_in:expiresIn,
      expires_at:Number(hash.get("expires_at")||Math.floor(Date.now()/1000)+expiresIn)
    });
    await persistPendingLegalConsent();
    if(callbackType==="recovery"){
      state.authMode="recovery";
      state.authNotice=tr("Choose a new password to finish recovery.","اختر كلمة مرور جديدة لإكمال الاستعادة.");
    }else{
      state.authMode="public";
      state.authNotice=tr("Signed in successfully. Finishing your account…","تم تسجيل الدخول بنجاح. جارٍ تجهيز حسابك…");
      try{sessionStorage.setItem("zwm:mouneh:just-verified","1")}catch{}
    }
    cleanAuthUrl();
    if(goToAccountAfterAuth())return true;
    return true;
  }
  const config=()=>window.ZWM_CMS_CONFIG||state.config||{};
  const baseUrl=()=>String(config().supabaseUrl||"").replace(/\/$/,"");
  const key=()=>config().supabasePublishableKey||"";

  function loadScript(src){
    return new Promise((resolve,reject)=>{
      const s=document.createElement("script");
      let done=false;
      const finish=(fn,value)=>{if(done)return;done=true;clearTimeout(timer);s.onload=null;s.onerror=null;fn(value)};
      const timer=setTimeout(()=>finish(reject,new Error(tr("Account configuration took too long to load. Please retry.","استغرق تحميل إعدادات الحساب وقتاً طويلاً. يرجى إعادة المحاولة."))),CONFIG_TIMEOUT_MS);
      s.src=src;s.async=true;
      s.onload=()=>finish(resolve);
      s.onerror=()=>finish(reject,new Error(tr("Account configuration could not be loaded.","تعذّر تحميل إعدادات الحساب.")));
      document.head.appendChild(s);
    });
  }

  function readSession(){
    const s=readLocal(AUTH_KEY,null);
    if(!s||!s.access_token||!s.refresh_token)return null;
    return s;
  }
  function writeSession(s){
    state.session=s&&s.access_token?s:null;
    if(state.session){sessionInvalidated=false;saveLocal(AUTH_KEY,state.session);}
    else try{localStorage.removeItem(AUTH_KEY)}catch{}
  }
  function settleExpiredSession(){
    if(sessionInvalidated)return null;
    sessionInvalidated=true;
    writeSession(null);
    state.dashboard=null;
    state.referralStatus=null;
    state.bonusStatus=null;
    state.authUser=null;
    state.accountError="";
    state.accountBusy=false;
    state.authNotice=tr("Your session expired. Please sign in again.","انتهت صلاحية جلستك. يرجى تسجيل الدخول مجدداً.","Votre session a expiré. Veuillez vous reconnecter.");
    try{window.dispatchEvent(new CustomEvent("zwm:auth-expired"))}catch{}
    render();renderCheckout();notifyAccount();
    return null;
  }
  function sessionExpired(s){
    if(!s)return true;
    const exp=Number(s.expires_at||0);
    return exp>0&&Date.now()/1000>exp-45;
  }
  async function authRequest(path,body,token,method="POST"){
    const headers={"apikey":key(),"Content-Type":"application/json"};
    if(token)headers.Authorization="Bearer "+token;
    const {response:r,data}=await fetchJson(baseUrl()+"/auth/v1/"+path,{method,headers,body:method==="GET"||body===undefined?undefined:JSON.stringify(body)});
    if(!r.ok){const err=new Error(data.msg||data.message||data.error_description||data.error||tr("Authentication failed.","تعذّر تسجيل الدخول."));err.code=data.error_code||data.code||"";err.status=r.status;err.data=data;throw err;}
    return data;
  }
  async function authGet(path,token){return authRequest(path,undefined,token,"GET");}
  async function loadAuthSettings(){
    try{
      const data=await authGet("settings");
      state.googleEnabled=!!data?.external?.google;
    }catch{state.googleEnabled=null}
  }
  async function getAuthUser(){
    const s=await validSession();
    if(!s?.access_token){state.authUser=null;return null;}
    try{state.authUser=await authGet("user",s.access_token);return state.authUser}catch{state.authUser=null;return null}
  }
  async function refreshSession(){
    if(refreshSessionInFlight)return refreshSessionInFlight;
    if(!state.session)return null;
    if(!state.session.refresh_token)return settleExpiredSession();
    refreshSessionInFlight=(async()=>{
      try{
        const data=await authRequest("token?grant_type=refresh_token",{refresh_token:state.session.refresh_token});
        const s=data.session||data;
        if(!s?.access_token)return settleExpiredSession();
        writeSession(s);
        return state.session;
      }catch{
        return settleExpiredSession();
      }
    })();
    try{return await refreshSessionInFlight}finally{refreshSessionInFlight=null}
  }
  async function validSession(){
    if(!state.session)state.session=readSession();
    if(state.session&&sessionExpired(state.session))await refreshSession();
    return state.session;
  }
  async function signIn(email,password){
    const data=await authRequest("token?grant_type=password",{email,password});
    const s=data.session||data;
    if(!s?.access_token)throw new Error(tr("Could not start your session.","تعذّر بدء الجلسة."));
    writeSession(s);
    state.authUser=data.user||null;
    const acceptedAt=new Date().toISOString();
    try{
      const user=await authRequest("user",{data:{terms_accepted_at:acceptedAt,privacy_acknowledged_at:acceptedAt,legal_consent_version:LEGAL_CONSENT_VERSION}},s.access_token,"PUT");
      if(user)state.authUser=user;
    }catch{}
    await loadDashboard();
    await ensureMemberFromAuth();
  }
  async function signUp(email,password,name,phone,referral=""){
    const referralCode=normalizeReferral(referral||pendingReferral());
    if(referralCode)saveLocal(REFERRAL_KEY,referralCode);
    const path="signup?redirect_to="+encodeURIComponent(authRedirectUrl());
    const acceptedAt=new Date().toISOString();
    const data=await authRequest(path,{email,password,data:{full_name:name,name,phone,referral_code:referralCode,terms_accepted_at:acceptedAt,privacy_acknowledged_at:acceptedAt,legal_consent_version:LEGAL_CONSENT_VERSION}});
    const s=data.session||null;
    const user=data.user||null;
    if(s?.access_token){
      state.pendingSignupEmail="";
      writeSession(s);state.authUser=user;
      await loadDashboard();
      if(state.dashboard?.needsJoin)await secureJoin(name,phone,referralCode);
      await loadDashboard();
      return {session:true,user};
    }
    const identities=Array.isArray(user?.identities)?user.identities:null;
    const confirmationSent=!!user?.confirmation_sent_at;
    if((identities&&identities.length===0)||!confirmationSent){
      state.pendingSignupEmail="";
      state.authMode="signin";
      state.authNotice=tr(
        "This email already has an account, or no new verification email was generated. Sign in instead. If you do not remember the password, use password recovery.",
        "هذا البريد مرتبط بحساب موجود، أو لم يتم إنشاء رسالة تأكيد جديدة. سجّل الدخول بدلاً من ذلك. إذا نسيت كلمة المرور فاستخدم استعادة كلمة المرور."
      );
      throw new Error(state.authNotice);
    }
    state.pendingSignupEmail=email;
    state.authNotice="";
    state.authMode="verify";
    return {session:false,user,confirmationSent:true};
  }
  async function resendVerification(){
    const email=String(state.pendingSignupEmail||"").trim();
    if(!email)throw new Error(tr("Enter your email again to resend verification.","أدخل بريدك مجدداً لإعادة إرسال التأكيد."));
    await authRequest("resend?redirect_to="+encodeURIComponent(authRedirectUrl()),{type:"signup",email});
  }
  async function requestPasswordRecovery(email){
    const cleanEmail=String(email||"").trim();
    if(!cleanEmail||!cleanEmail.includes("@"))throw new Error(tr("Enter the email address for your account.","أدخل البريد الإلكتروني المرتبط بحسابك."));
    try{
      await authRequest("recover?redirect_to="+encodeURIComponent(authRedirectUrl()),{email:cleanEmail});
    }catch(err){
      const status=Number(err?.status||0);
      if(status>=400&&status<500&&status!==429)return true;
      throw err;
    }
    return true;
  }
  async function finishPasswordRecovery(newPassword){
    const password=String(newPassword||"");
    if(password.length<8)throw new Error(tr("New password must be at least 8 characters.","يجب أن تكون كلمة المرور الجديدة 8 أحرف على الأقل."));
    const s=await validSession();
    if(!s?.access_token)throw new Error(tr("This recovery link has expired. Request a new password reset email.","انتهت صلاحية رابط الاستعادة. اطلب رسالة جديدة لإعادة تعيين كلمة المرور."));
    const updated=await authRequest("user",{password},s.access_token,"PUT");
    if(updated)state.authUser=updated;
    state.authMode="public";
    state.authNotice=tr("Password updated. Your account is ready.","تم تحديث كلمة المرور. حسابك جاهز.");
    await loadDashboard();
    notifyAccount();
    return true;
  }
  function rememberPendingLegalConsent(){
    try{sessionStorage.setItem(LEGAL_PENDING_KEY,new Date().toISOString())}catch{}
  }
  async function persistPendingLegalConsent(){
    let acceptedAt="";
    try{acceptedAt=String(sessionStorage.getItem(LEGAL_PENDING_KEY)||"")}catch{}
    if(!acceptedAt||!state.session?.access_token)return;
    try{
      const user=await authRequest("user",{data:{terms_accepted_at:acceptedAt,privacy_acknowledged_at:acceptedAt,legal_consent_version:LEGAL_CONSENT_VERSION}},state.session.access_token,"PUT");
      if(user)state.authUser=user;
      try{sessionStorage.removeItem(LEGAL_PENDING_KEY)}catch{}
    }catch{}
  }
  function legalConsentAccepted(status){
    const consent=$("mrLegalConsent");
    if(consent?.checked)return true;
    if(status)status.textContent=tr("Please agree to the Terms of Service and confirm that you have read the Privacy Policy to continue.","يرجى الموافقة على شروط الخدمة وتأكيد قراءتك لسياسة الخصوصية للمتابعة.");
    if(consent){consent.focus();try{consent.reportValidity()}catch{}}
    return false;
  }
  async function signInWithGoogle(){
    pendingReferral();
    if(state.googleEnabled===false)throw new Error(tr("Google sign-in is not enabled yet for this Zayt w Mouneh account.","تسجيل الدخول عبر Google غير مفعّل بعد لهذا الحساب."));
    rememberPendingLegalConsent();
    const redirect=encodeURIComponent(authRedirectUrl());
    const scopes=encodeURIComponent("openid email profile https://www.googleapis.com/auth/userinfo.email");
    location.assign(baseUrl()+"/auth/v1/authorize?provider=google&redirect_to="+redirect+"&scopes="+scopes);
  }
  async function ensureMemberFromAuth(){
    if(!state.session)return;
    if(state.dashboard?.member){clearPendingReferral();return;}
    if(!state.dashboard?.needsJoin)return;
    const user=await getAuthUser();
    const meta=user?.user_metadata||{};
    const name=String(meta.full_name||meta.name||"").trim();
    const phone=String(meta.phone||"").trim();
    if(name&&phone){
      try{
        await secureJoin(name,phone,pendingReferral()||meta.referral_code||"");
        state.dashboard=await rpc("dashboard",{});
        await loadReferralStatus();
      }catch{}
    }
  }
  async function completeAccountSetup(name,phone,referral=""){
    const cleanName=String(name||"").trim();
    const cleanPhone=String(phone||"").trim();
    const cleanReferral=normalizeReferral(referral);
    if(!cleanReferral)clearPendingReferral();
    if(cleanName.length<2)throw new Error(tr("Please enter your full name.","يرجى إدخال الاسم الكامل."));
    if(cleanPhone.replace(/\D/g,"").length<7)throw new Error(tr("Please enter a valid phone / WhatsApp number.","يرجى إدخال رقم هاتف / واتساب صحيح."));
    const s=await validSession();
    if(!s?.access_token)throw new Error(tr("Your sign-in session expired. Please sign in again.","انتهت جلسة تسجيل الدخول. يرجى تسجيل الدخول مجدداً."));
    try{
      const user=await authRequest("user",{data:{full_name:cleanName,name:cleanName,phone:cleanPhone,referral_code:cleanReferral||null}},s.access_token,"PUT");
      if(user)state.authUser=user;
    }catch{}
    await secureJoin(cleanName,cleanPhone,cleanReferral);
    state.dashboard=await rpc("dashboard",{});
    await loadReferralStatus();
    await claimSavedOrders();
    state.authMode="public";
    state.authNotice="";
    notifyAccount();
    render();
    renderCheckout();
    return state.dashboard;
  }

  async function signOut(){
    const s=await validSession();
    if(s?.access_token){
      try{await authRequest("logout",undefined,s.access_token)}catch{}
    }
    writeSession(null);state.dashboard=null;state.referralStatus=null;state.bonusStatus=null;state.selectedWallet="";state.accountError="";state.accountBusy=false;try{localStorage.removeItem(WALLET_KEY)}catch{}
    render();renderCheckout();
  }

  async function rpc(action,p={},retry=true){
    const s=await validSession();
    const headers={"apikey":key(),"Content-Type":"application/json","Prefer":"return=representation"};
    if(s?.access_token)headers.Authorization="Bearer "+s.access_token;
    const {response:r,data}=await fetchJson(baseUrl()+"/rest/v1/rpc/mouneh_api",{method:"POST",headers,body:JSON.stringify({action,p})});
    if(r.status===401&&s?.refresh_token&&retry){
      const refreshed=await refreshSession();
      if(refreshed?.access_token)return rpc(action,p,false);
    }
    if(r.status===401)settleExpiredSession();
    if(!r.ok)throw new Error(data.message||data.hint||data.details||tr("Mouneh Points request failed.","تعذّر طلب نقاط المونة."));
    return data;
  }
  async function namedRpc(name,p={},retry=true){
    const s=await validSession();
    const headers={"apikey":key(),"Content-Type":"application/json","Prefer":"return=representation"};
    if(s?.access_token)headers.Authorization="Bearer "+s.access_token;
    const {response:r,data}=await fetchJson(baseUrl()+"/rest/v1/rpc/"+encodeURIComponent(name),{method:"POST",headers,body:JSON.stringify(p||{})});
    if(r.status===401&&s?.refresh_token&&retry){
      const refreshed=await refreshSession();
      if(refreshed?.access_token)return namedRpc(name,p,false);
    }
    if(r.status===401)settleExpiredSession();
    if(!r.ok)throw new Error(data.message||data.hint||data.details||tr("Account request failed.","تعذّر طلب الحساب."));
    return data;
  }

  async function secureJoin(name,phone,referral=pendingReferral()){
    const code=normalizeReferral(referral);
    const out=await rpc("join_secure",{name,phone,referral:code});
    clearPendingReferral();
    if(Number(out?.welcome_points)===20){
      const welcome=document.createElement("div");
      welcome.className="mr-welcome-credit";
      welcome.setAttribute("role","status");
      welcome.textContent=tr("Welcome! 20 points added to your wallet.","أهلاً بك! أضفنا ٢٠ نقطة إلى محفظتك.","Bienvenue ! 20 points ajoutés à votre portefeuille.");
      document.body.appendChild(welcome);
      setTimeout(()=>welcome.remove(),6000);
    }
    return out;
  }
  async function loadReferralStatus(){
    if(!state.session||!state.dashboard?.member){state.referralStatus=null;return null;}
    try{state.referralStatus=await rpc("referral_status",{});return state.referralStatus}
    catch{state.referralStatus=null;return null}
  }
  async function loadBonusStatus(){
    if(!state.session||!state.dashboard?.member){state.bonusStatus=null;return null;}
    try{state.bonusStatus=await namedRpc("mouneh_bonus_status",{});return state.bonusStatus}
    catch{state.bonusStatus=null;return null}
  }
  async function claimBirthdayBonus(){
    await namedRpc("mouneh_claim_birthday_bonus",{});
    state.dashboard=await rpc("dashboard",{});
    await loadBonusStatus();
    notifyAccount();render();renderCheckout();
    return state.dashboard;
  }
  async function submitVerifiedReview(payload={}){
    const productId=String(payload.product_id||"").trim();
    const rating=Number(payload.rating);
    const body=String(payload.body||"").trim();
    if(!productId)throw new Error(tr("Choose a delivered product to review.","اختر منتجاً تم تسليمه لكتابة مراجعة."));
    if(!Number.isInteger(rating)||rating<1||rating>5)throw new Error(tr("Choose a rating from 1 to 5.","اختر تقييماً من 1 إلى 5."));
    if(body.length<3||body.length>1000)throw new Error(tr("Review text must be between 3 and 1000 characters.","يجب أن يكون نص المراجعة بين 3 و1000 حرف."));
    await rpc("review",{product_id:productId,rating,body});
    state.dashboard=await rpc("dashboard",{});
    await loadBonusStatus();
    notifyAccount();render();renderCheckout();
    return true;
  }

  async function loadPublic(){
    try{state.publicData=await rpc("public",{},false)||state.publicData;state.publicLoaded=true;lastPublicLoadAt=Date.now();syncLegalLadder();}catch{}
  }

  async function claimSavedOrders(){
    if(!state.session||!state.dashboard?.member)return;
    const claims=readLocal(CLAIMS_KEY,[]);
    if(!Array.isArray(claims)||!claims.length)return;
    const keep=[];
    for(const item of claims.slice(0,20)){
      try{await rpc("claim",{reference:item.reference,claim_token:item.claim_token});}
      catch(err){
        const msg=String(err.message||"");
        if(!/already linked|invalid/i.test(msg))keep.push(item);
      }
    }
    saveLocal(CLAIMS_KEY,keep);
    if(keep.length!==claims.length){
      try{state.dashboard=await rpc("dashboard",{})}catch{}
    }
  }

  async function loadDashboard(){
    if(dashboardLoadInFlight)return dashboardLoadInFlight;
    dashboardLoadInFlight=(async()=>{
      state.accountBusy=true;
      state.accountError="";
      try{
        const s=await validSession();
        if(!s){state.dashboard=null;state.referralStatus=null;state.bonusStatus=null;return null;}
        try{
          state.dashboard=await rpc("dashboard",{});
          await claimSavedOrders();
          await Promise.all([loadReferralStatus(),loadBonusStatus()]);
        }catch(err){
          if(/Join Mouneh Rewards first/i.test(String(err.message||"")))state.dashboard={needsJoin:true};
          else if(/verified email/i.test(String(err.message||"")))state.dashboard={needsVerification:true};
          else throw err;
        }
        return state.dashboard;
      }catch(err){
        state.accountError=serviceErrorMessage(err);
        throw err;
      }finally{
        state.accountBusy=false;
        state.lastAccountLoadAt=Date.now();
        render();renderCheckout();notifyAccount();
      }
    })();
    try{return await dashboardLoadInFlight}finally{dashboardLoadInFlight=null}
  }

  const DEFAULT_REWARD_LADDER=[
    {id:"r25",points:25,value:1,minimum:10,active:true},
    {id:"r50",points:50,value:2.5,minimum:15,active:true},
    {id:"r100",points:100,value:5,minimum:25,active:true},
    {id:"r200",points:200,value:12,minimum:60,active:true},
    {id:"r350",points:350,value:25,minimum:125,active:true},
    {id:"r500",points:500,value:35,minimum:175,active:true}
  ];
  function activeRewards(){
    const live=(state.publicData.rewards||[]).filter(r=>r&&r.active).sort((a,b)=>Number(a.points)-Number(b.points));
    return state.publicLoaded?live:[];
  }
  function rewardOptionsSummary(){
    const rows=activeRewards(),first=rows[0];
    if(!first)return '<p class="mr-empty">'+tr("No rewards are available right now.","لا توجد مكافآت متاحة حالياً.")+'</p>';
    return '<div class="mr-reward-options"><div class="mr-reward-options-copy"><small>'+tr("Your reward ladder","سُلّم مكافآتك")+'</small><strong>'+tr("First reward at ","أول مكافأة عند ")+esc(first.points)+' '+tr("points","نقطة")+'</strong><span>'+money(first.value)+' '+tr("off · minimum order ","خصم · الحد الأدنى للطلب ")+money(first.minimum)+'</span></div><div class="mr-reward-values">'+rows.map((r,i)=>'<span'+(!i?' class="is-starter"':'')+'>'+money(r.value)+'</span>').join("")+'</div></div>';
  }
  function syncLegalLadder(){
    document.querySelectorAll('.legal-reward-table').forEach(table=>{
      const arabic=!!table.closest('[lang="ar"],.legal-lang-ar')||/نقاط|سلم/.test(table.getAttribute('aria-label')||'');
      const t=(en,ar)=>arabic?ar:en;
      const rows=activeRewards();
      table.innerHTML='<div role="row"><strong>'+t('Points','النقاط')+'</strong><strong>'+t('Voucher','القسيمة')+'</strong><strong>'+t('Minimum order','الحد الأدنى للطلب')+'</strong></div>'+rows.map((r,i)=>'<div role="row"'+(!i?' class="is-starter"':'')+'><strong data-label="'+t('Points','النقاط')+'">'+esc(r.points)+' 🌿</strong><span data-label="'+t('Voucher','القسيمة')+'">'+money(r.value)+' '+t('off','خصم')+'</span><span data-label="'+t('Minimum order','الحد الأدنى للطلب')+'">'+money(r.minimum)+'</span></div>').join('');
      if(table.nextElementSibling?.classList.contains('legal-fineprint'))table.nextElementSibling.textContent=t('Current reward levels. Existing vouchers keep the value and minimum order shown when issued.','مستويات المكافآت الحالية. تحتفظ القسائم السابقة بقيمتها والحد الأدنى للطلب المحدّد عند إصدارها.');
      const starter=table.previousElementSibling;
      if(starter?.classList.contains('legal-starter-reward')){
        const small=starter.querySelector('small');
        if(small)small.textContent=rows.length?t('First reward: ','أول مكافأة: ')+rows[0].points+' 🌿 · '+money(rows[0].value)+t(' off · minimum ',' خصم · الحد الأدنى ')+money(rows[0].minimum):t('No rewards are available right now.','لا توجد مكافآت متاحة حالياً.');
      }
    });
  }

  function nextReward(){
    const points=Number(state.dashboard?.member?.balance)||0;
    return activeRewards().filter(r=>Number(r.points)>points)[0]||null;
  }
  function tierLabel(tier){
    return tier==="golden"?tr("Golden Pantry","المونة الذهبية"):tier==="olive"?tr("Olive Circle","دائرة الزيتون"):tr("Mouneh Member","عضو المونة");
  }
  function rewardCards(publicOnly=false){
    const balance=Number(state.dashboard?.member?.balance)||0;
    const rows=activeRewards();
    if(!rows.length)return '<p class="mr-empty">'+tr("Rewards are being prepared.","يتم تجهيز المكافآت.")+"</p>";
    return '<div class="mr-reward-grid">'+rows.map((r,index)=>{
      const points=Number(r.points)||0;
      const can=!publicOnly&&balance>=points;
      const starter=index===0;
      const remaining=Math.max(0,points-balance);
      return '<article class="mr-reward-card '+(can?"is-ready ":"")+(starter?"is-starter":"")+'">'+
        '<div class="mr-reward-card-top"><span class="mr-reward-step">'+(starter?tr("Starter reward","مكافأة البداية"):tr("Milestone","مرحلة"))+'</span><span class="mr-leaf">🌿</span></div>'+
        '<div class="mr-reward-points"><strong>'+esc(points)+'</strong><span>'+tr("points","نقطة")+'</span></div>'+
        '<div class="mr-reward-value"><b>'+money(r.value)+'</b><span>'+tr("off","خصم")+'</span></div>'+
        '<small>'+tr("Eligible orders ","طلبات مؤهلة ")+money(r.minimum)+'+</small>'+
        (!publicOnly?'<button type="button" data-mr-redeem="'+esc(r.id)+'" '+(can?"":"disabled")+'>'+ (can?tr("Redeem reward","استبدال المكافأة"):remaining?esc(remaining)+' '+tr("points to go","نقطة متبقية"):tr("Keep collecting","تابع التجميع")) +'</button>':starter?'<em class="mr-reward-hint">'+tr("Your first unlock","أول مكافأة لك")+'</em>':"")+
      "</article>";
    }).join("")+"</div>";
  }

  function signupOffer(){
    if(state.session||state.dashboard?.member)return "";
    const title=tr("Welcome bonus","مكافأة الترحيب","Bonus de bienvenue");
    const body=tr("Create your account and verify your email to earn 20 Mouneh Points. No order needed.","أنشئ حسابك وأكّد بريدك الإلكتروني لتحصل على 20 نقطة مونة من دون أي طلب.","Créez votre compte et confirmez votre adresse e-mail pour gagner 20 points Mouneh, sans commande.");
    const terms=tr("Once per customer, phone number and email address.","مرة واحدة لكل عميل ورقم هاتف وبريد إلكتروني.","Une seule fois par client, numéro de téléphone et adresse e-mail.");
    return '<section class="mr-first-order-offer"><div class="mr-first-order-top"><strong dir="ltr">+20<small>'+esc(tr("BONUS POINTS","نقطة مكافأة","POINTS BONUS"))+'</small></strong><b>'+esc(title)+'</b></div><p>'+esc(body)+'</p><details><summary>'+esc(tr("Offer details","تفاصيل العرض","Détails de l’offre"))+'</summary><p>'+esc(terms)+'</p></details></section>';
  }
  function publicView(){
    const rows=activeRewards();
    const preview=rows.length?'<div class="mr-intro-rewards">'+rows.slice(0,3).map(r=>'<div class="mr-intro-reward"><strong>'+money(r.value)+' '+tr("off","خصم","de remise")+'</strong><span>'+esc(r.points)+' '+tr("points","نقطة","points")+'</span><small>'+tr("Min. order ","حد أدنى ","Commande min. ")+money(r.minimum)+'</small></div>').join("")+'</div>':'<p class="mr-intro-note">'+tr("Reward amounts will appear when the catalogue is available.","تظهر قيم المكافآت عند توفر قائمة المكافآت.","Les montants s’afficheront lorsque les récompenses seront disponibles.")+'</p>';
    return '<section class="mr-intro" data-no-fr>'+
      '<div class="mr-intro-heading"><h2>'+tr("Shop, earn & save.","تسوّق، اجمع نقاط ووفّر.","Achetez, cumulez et économisez.")+'</h2><p>'+tr("Turn your Mouneh Points into discounts on future orders.","حوّل نقاط المونة إلى خصومات على طلباتك القادمة.","Transformez vos points Mouneh en réductions sur vos prochaines commandes.")+'</p></div>'+
      signupOffer()+
      '<div class="mr-intro-actions"><button class="mr-primary" type="button" data-mr-auth="signup">'+tr("Join free & start saving","انضم مجاناً وابدأ بالتوفير","Inscrivez-vous gratuitement")+'</button><button type="button" data-mr-auth="signin">'+tr("Sign in to save your points","سجّل الدخول لحفظ نقاطك","Connectez-vous pour conserver vos points")+'</button></div>'+
      '<div class="mr-intro-how"><h3>'+tr("How it works","كيف بتشتغل؟","Comment ça marche ?")+'</h3><div class="mr-intro-steps">'+
      '<div><b>1</b><strong>'+tr("Join","انضم","Inscrivez-vous")+'</strong><small>'+tr("Create your free account","أنشئ حسابك مجاناً","Créez votre compte gratuit")+'</small></div>'+
      '<div><b>2</b><strong>'+tr("Earn","اجمع","Cumulez")+'</strong><small>'+tr("$1 = 1 point*","كل $1 = نقطة*","1 $ = 1 point*")+'</small></div>'+
      '<div><b>3</b><strong>'+tr("Save","وفّر","Économisez")+'</strong><small>'+tr("Redeem for discounts","استبدل النقاط بخصومات","Échangez contre des réductions")+'</small></div></div>'+
      '<p class="mr-intro-note">'+tr("*Base rate on eligible paid and delivered orders.","*المعدل الأساسي على الطلبات المؤهلة المدفوعة والمسلّمة.","*Taux de base sur les commandes éligibles, payées et livrées.")+'</p></div>'+
      '<div class="mr-intro-discounts"><h3>'+tr("Turn points into discounts","حوّل نقاطك إلى خصومات","Échangez vos points contre des réductions")+'</h3>'+preview+'</div>'+
      '<details class="mr-intro-details"><summary>'+tr("See all reward levels & benefits","كل مستويات المكافآت والمزايا","Tous les niveaux et avantages")+'</summary>'+rewardCards(true)+'<div class="mr-benefits"><span>+20 '+tr("welcome points","نقاط ترحيبية","points de bienvenue")+'</span><span>+50 '+tr("when a referred friend qualifies","عند تأهل صديق مُحال","lorsqu’un ami parrainé est éligible")+'</span></div><a data-mr-legal-link="terms" href="/terms?rev=20261004-legal7#terms-rewards">'+tr("Rewards terms","شروط المكافآت","Conditions des récompenses")+'</a></details></section>';
  }

  function googleButton(){
    const disabled=state.googleEnabled===false;
    return '<button class="mr-google '+(disabled?"is-disabled":"")+'" type="button" data-mr-google '+(disabled?'disabled aria-disabled="true"':"")+'><span class="mr-google-g">G</span><strong>'+tr("Continue with Google","المتابعة عبر Google")+'</strong></button>'+
      (disabled?'<small class="mr-provider-note">'+tr("Google sign-in coming soon.","تسجيل الدخول عبر Google قريباً.")+'</small>':"");
  }

  function authView(){
    const signup=state.authMode==="signup-form";
    return '<div class="mr-auth">'+
      '<div class="mr-auth-tabs"><button type="button" data-mr-auth="signin" class="'+(!signup?"is-active":"")+'">'+tr("Sign in","دخول")+'</button><button type="button" data-mr-auth="signup" class="'+(signup?"is-active":"")+'">'+tr("Create account","إنشاء حساب")+"</button></div>"+
      '<h2>'+(signup?tr("Create your Zayt w Mouneh account","أنشئ حساب زيت ومونة"):tr("Welcome back","أهلاً بعودتك"))+'</h2>'+
      '<p>'+(signup?tr("Create your account and verify your email to earn 20 Mouneh Points. No order needed.","أنشئ حسابك وأكّد بريدك الإلكتروني لتحصل على 20 نقطة مونة من دون أي طلب.","Créez votre compte et confirmez votre adresse e-mail pour gagner 20 points Mouneh, sans commande."):tr("Sign in to open your Mouneh Points Wallet and rewards.","سجّل الدخول لفتح محفظة نقاط المونة ومكافآتك."))+'</p>'+
      '<div class="mr-legal-consent mr-auth-consent">'+
        '<label class="mr-legal-toggle" for="mrLegalConsent"><input id="mrLegalConsent" type="checkbox" form="mrAuthForm" required aria-required="true"><span class="mr-legal-check" aria-hidden="true">✓</span><span>'+tr("I agree to the Terms of Service and confirm that I have read the Privacy Policy.","أوافق على شروط الخدمة وأقرّ بأنني قرأت سياسة الخصوصية.")+'</span></label>'+
        '<div class="mr-legal-links"><a data-mr-legal-link="terms" href="/terms-and-rewards.html?rev=20261004-legal7" target="_blank" rel="noopener noreferrer">'+tr("Terms of Service","شروط الخدمة")+' ↗</a><a data-mr-legal-link="privacy" href="/privacy-and-data.html?rev=20261004-legal7" target="_blank" rel="noopener noreferrer">'+tr("Privacy Policy","سياسة الخصوصية")+' ↗</a></div>'+
      '</div>'+
      '<p class="mr-auth-legal">'+tr("Required before sign in, account creation, or Google sign-in.","يجب تحديد خانة الموافقة قبل تسجيل الدخول أو إنشاء حساب أو المتابعة عبر Google.")+'</p>'+
      googleButton()+
      '<div class="mr-or"><span></span><b>'+tr("or","أو")+'</b><span></span></div>'+
      '<form id="mrAuthForm" class="mr-auth-form '+(signup?"is-signup":"is-signin")+'">'+
      (signup?'<label>'+tr("Full name","الاسم الكامل")+'<input id="mrSignupName" name="name" autocomplete="name" maxlength="120" required></label>':"")+
      '<label>'+tr("Account email","بريد الحساب")+'<input id="mrEmail" type="email" autocomplete="email" required></label>'+
      (signup?'<label>'+tr("Phone / WhatsApp number","رقم الهاتف / واتساب")+'<input id="mrSignupPhone" type="tel" inputmode="tel" autocomplete="tel" maxlength="40" required></label><label>'+tr("Referral code (optional)","رمز الإحالة (اختياري)")+'<input id="mrSignupReferral" value="'+esc(pendingReferral())+'" maxlength="20" autocomplete="off" autocapitalize="characters" placeholder="'+tr("Friend’s code","رمز صديقك")+'"></label>':"")+
      '<label>'+tr("Password","كلمة المرور")+'<input id="mrPassword" type="password" autocomplete="'+(signup?"new-password":"current-password")+'" minlength="8" required></label>'+
      (signup?'<label>'+tr("Confirm password","تأكيد كلمة المرور")+'<input id="mrPasswordConfirm" type="password" autocomplete="new-password" minlength="8" required></label>':"")+
      '<button class="mr-primary" type="submit">'+(signup?tr("Create account & verify email","إنشاء الحساب وتأكيد البريد"):tr("Sign in","تسجيل الدخول"))+'</button>'+
      '<span id="mrAuthStatus" class="mr-status">'+esc(state.authNotice||"")+'</span></form>'+
      '<p class="mr-auth-trust">'+tr("Your account is securely stored with Zayt w Mouneh. We never store your password in plain text.","يُحفظ حسابك بأمان لدى زيت ومونة، ولا نخزن كلمة المرور كنص مكشوف.")+'</p>'+
      '<button class="mr-text" type="button" data-mr-back>'+tr("Back to rewards","العودة للمكافآت")+"</button></div>";
  }

  function verifyView(){
    const email=esc(state.pendingSignupEmail||"");
    return '<div class="mr-verify"><div class="mr-verify-mark">✉</div><p>'+tr("Zayt w Mouneh account","حساب زيت ومونة")+'</p><h2>'+tr("Check your email","تحقق من بريدك")+'</h2>'+
      '<span>'+tr("We sent a Zayt w Mouneh verification link to ","أرسلنا رابط تأكيد خاص بزيت ومونة إلى ")+'<strong>'+email+'</strong>. '+tr("Open it to confirm your email; you will return here signed in.","افتحه لتأكيد البريد وستعود إلى هنا وأنت مسجّل الدخول.")+'</span>'+
      '<div class="mr-verify-note"><b>🌿</b><div><strong>'+tr("After verification","بعد التأكيد")+'</strong><small>'+tr("Your name and phone are already saved, and your Mouneh Points Wallet will be created automatically.","سيكون اسمك ورقمك محفوظين وستُنشأ محفظة نقاط المونة تلقائياً.")+'</small></div></div>'+
      '<button type="button" class="mr-primary" data-mr-resend>'+tr("Resend verification email","إعادة إرسال رسالة التأكيد")+'</button>'+
      '<span id="mrVerifyStatus" class="mr-status"></span>'+
      '<button type="button" class="mr-text" data-mr-auth="signin">'+tr("Back to sign in","العودة لتسجيل الدخول")+'</button></div>';
  }

  function joinView(){
    const user=state.authUser||{};
    const meta=user.user_metadata||{};
    const name=esc(meta.full_name||meta.name||"");
    const phone=esc(meta.phone||"");
    const email=esc(user.email||"");
    if(state.dashboard?.needsVerification){
      return '<div class="mr-message"><span>✉</span><h2>'+tr("Verify your email first","أكد بريدك أولاً")+'</h2><p>'+tr("Open your Zayt w Mouneh verification email, then return here. We will recognize the verified account automatically.","افتح رسالة تأكيد زيت ومونة ثم عد إلى هنا وسنتعرف على الحساب المؤكد تلقائياً.")+'</p><button type="button" class="mr-primary" data-mr-signout>'+tr("Use another account","استخدم حساباً آخر")+"</button></div>";
    }
    return '<div class="mr-join"><p>'+tr("Finish your account","أكمل حسابك")+'</p><h2>'+tr("One quick step 🌿","خطوة أخيرة سريعة 🌿")+'</h2><span>'+tr("Google does not always share a phone number. We need these account details before opening your Mouneh Points Wallet.","قد لا يشارك Google رقم الهاتف دائماً. نحتاج هذه البيانات قبل فتح محفظة نقاط المونة.")+'</span>'+
      '<form id="mrJoinForm"><label>'+tr("Full name","الاسم الكامل")+'<input id="mrJoinName" value="'+name+'" maxlength="120" required></label><label>'+tr("Account email","بريد الحساب")+'<input id="mrJoinEmail" type="email" value="'+email+'" readonly required></label><label>'+tr("Phone / WhatsApp number","رقم الهاتف / واتساب")+'<input id="mrJoinPhone" type="tel" inputmode="tel" autocomplete="tel" value="'+phone+'" maxlength="40" required></label><label>'+tr("Referral code (optional)","رمز الإحالة (اختياري)")+'<input id="mrReferral" value="'+esc(pendingReferral())+'" maxlength="20" autocapitalize="characters"></label><button class="mr-primary" type="submit">'+tr("Open my Mouneh Points Wallet","افتح محفظة نقاط المونة")+'</button><span id="mrJoinStatus" class="mr-status"></span></form>'+
      '<button class="mr-text" type="button" data-mr-signout>'+tr("Sign out","تسجيل الخروج")+"</button></div>";
  }

  function accountIdentityView(){
    const m=state.dashboard?.member||{};
    const user=state.authUser||{};
    const email=String(user.email||"");
    const initial=String(m.name||email||"M").trim().charAt(0).toUpperCase()||"M";
    return '<section class="mr-account-identity"><span class="mr-account-avatar">'+esc(initial)+'</span><div><small>'+tr("Signed in as","الحساب الحالي")+'</small><strong>'+esc(m.name||tr("Mouneh member","عضو المونة"))+'</strong><em>'+esc(email||m.phone||"")+'</em></div><b>✓ '+tr("Verified","مؤكد")+'</b></section>';
  }

  function orderStatusLabel(status){
    const map=ar()
      ?{new:"تم استلام الطلب",confirmed:"تم التأكيد",preparing:"قيد التحضير",out_for_delivery:"خرج للتوصيل",delivered:"تم التسليم",cancelled:"ملغى"}
      :{new:"Order received",confirmed:"Confirmed",preparing:"Preparing",out_for_delivery:"Out for delivery",delivered:"Delivered",cancelled:"Cancelled"};
    return map[status]||String(status||"");
  }
  function recentOrdersView(){
    const rows=(state.dashboard?.orders||[]).slice(0,3);
    if(!rows.length)return "";
    return '<section class="mr-order-status"><div class="mr-section-head"><div><p>'+tr("Orders & points","الطلبات والنقاط")+'</p><h3>'+tr("What is confirmed and what is pending","ما تم تأكيده وما يزال قيد الانتظار")+'</h3></div></div><div class="mr-order-status-list">'+rows.map(o=>{
      const delivered=o.status==="delivered";
      const cancelled=o.status==="cancelled";
      const points=Number(o.awarded)||0;
      const earned=points>0;
      const pointLabel=earned?("+"+points+" 🌿"):cancelled?tr("No points","بدون نقاط"):tr("Points pending","النقاط معلّقة");
      return '<article><div><strong>'+esc(o.reference)+'</strong><small>'+esc(orderStatusLabel(o.status))+' · '+money(o.total)+'</small></div><span class="'+(earned?"is-confirmed":cancelled?"is-cancelled":"is-pending")+'">'+pointLabel+'</span></article>';
    }).join("")+'</div><small class="mr-order-proof">✓ '+tr("Points become final only after delivery and payment are both confirmed.","تصبح النقاط نهائية فقط بعد تأكيد التسليم واستلام الدفع.")+'</small></section>';
  }
  function referralView(){
    const m=state.dashboard?.member||{};
    const rs=state.referralStatus||{};
    const code=String(rs.code||m.code||"");
    const joined=Number(rs.joined??state.dashboard?.referrals??0)||0;
    const qualified=Number(rs.qualified)||0;
    const disqualified=Math.max(0,Number(rs.disqualified)||0);
    const pending=Math.max(0,Number(rs.pending??(joined-qualified-disqualified))||0);
    const link=referralShareLink(code);
    return '<section class="mr-referral"><div class="mr-referral-main"><p>'+tr("Invite a friend","ادعُ صديقاً")+'</p><h3>'+tr("Share your pantry code","شارك رمز المونة الخاص بك")+'</h3><span>'+tr("You earn 50 points only when the referred friend joins before ordering and their first $25+ qualifying order is both delivered and paid. Your friend gets a 20-point referral bonus.","تحصل على 50 نقطة فقط عندما ينضم الصديق المُحال قبل الطلب ويكون أول طلب مؤهل بقيمة 25 دولاراً أو أكثر قد تم تسليمه ودفعه. ويحصل صديقك على 20 نقطة إحالة.")+'</span><div class="mr-referral-stats"><small>'+tr("Joined","انضموا")+'<b>'+joined+'</b></small><small>'+tr("Waiting","بانتظار استكمال الشروط")+'<b>'+pending+'</b></small><small>'+tr("Qualified","تأهلوا")+'<b>'+qualified+'</b></small>'+(disqualified?'<small>'+tr("Not eligible","غير مؤهل")+'<b>'+disqualified+'</b></small>':'')+'</div><em>✓ '+tr("Delivery and payment are verified in the owner order system before any referral points are issued.","يتم تأكيد التسليم واستلام الدفع في نظام الطلبات الخاص بالمالك قبل إصدار أي نقاط إحالة.")+'</em></div><button type="button" data-mr-copy="'+esc(link)+'"><small>'+tr("Your code","رمزك")+'</small><strong>'+esc(code)+'</strong><em>'+tr("Copy invite link","نسخ رابط الدعوة")+'</em></button></section>';
  }

  function walletView(){
    const wallet=(state.dashboard?.wallet||[]).filter(w=>w.status!=="used");
    if(!wallet.length)return '<p class="mr-empty">'+tr("No vouchers yet. Redeem points to create one.","لا توجد قسائم بعد. استبدل النقاط لإنشاء واحدة.")+"</p>";
    return '<div class="mr-wallet-list">'+wallet.map(w=>'<article><div><span>'+tr("Reward voucher","قسيمة مكافأة")+'</span><strong>'+money(w.value)+' '+tr("off","خصم")+'</strong><small>'+tr("Minimum order ","حد أدنى للطلب ")+money(w.minimum)+' · '+(w.status==="reserved"?tr("Reserved","محجوزة"):tr("Available","متاحة"))+'</small></div><b class="mr-status-pill">'+esc(voucherStatusLabel(w.status))+'</b></article>').join("")+"</div>";
  }

  function walletHero(){
    const rows=(state.dashboard?.wallet||[]).filter(w=>w.status!=="used");
    const available=rows.filter(w=>w.status==="available");
    const value=available.reduce((sum,w)=>sum+Number(w.value||0),0);
    const points=Number(state.dashboard?.member?.balance)||0;
    const levels=activeRewards();
    const best=Math.max(0,...levels.filter(r=>Number(r.points)<=points).map(r=>Number(r.value)||0));
    return '<section class="mr-wallet-hero"><div class="mr-wallet-title"><span>◫</span><div><p>'+tr("Mouneh Wallet","محفظة المونة","Portefeuille Mouneh")+'</p><h3>'+(levels.length?tr("Best voucher ","أعلى قسيمة ","Meilleur bon ")+money(best):tr("Your vouchers","قسائمك","Vos bons"))+'</h3></div></div><div class="mr-wallet-kpis"><div><small>'+tr("Points balance","رصيد النقاط")+'</small><strong>'+points.toLocaleString()+' 🌿</strong></div><div><small>'+tr("Available vouchers","القسائم المتاحة")+'</small><strong>'+available.length+' · '+money(value)+'</strong></div></div></section>';
  }

  function ledgerView(){
    const rows=(state.dashboard?.ledger||[]).slice(0,8);
    if(!rows.length)return "";
    return '<div class="mr-ledger">'+rows.map(x=>'<div><span><b>'+esc(Number(x.points)>0?"+"+x.points:x.points)+' 🌿</b>'+esc(ledgerReasonLabel(x.reason))+'</span><small>'+new Date(x.created_at).toLocaleDateString(ar()?"ar-LB":"en-LB",{month:"short",day:"numeric"})+'</small></div>').join("")+"</div>";
  }

  function dashboardView(){
    const m=state.dashboard.member||{};
    const points=Number(m.balance)||0;
    const next=nextReward();
    const nextPct=next?Math.min(100,points/Number(next.points)*100):100;
    const code=String(m.code||"");
    return '<div class="mr-member-head"><div><p>'+tr("Your Mouneh Points","نقاط المونة الخاصة بك")+'</p><strong>'+points.toLocaleString()+' <span>🌿</span></strong><small>'+esc(tierLabel(m.tier))+' · '+tr("annual paid & delivered spend ","إنفاق سنوي مدفوع ومسلّم ")+money(m.annual_spend)+'</small></div><span class="mr-tier '+esc(m.tier||"member")+'">'+esc(tierLabel(m.tier))+"</span></div>"+
      accountIdentityView()+
      '<a class="mr-full-account" href="/account#overview"><span>⌂</span><div><strong>'+tr("Open My Account","فتح حسابي")+'</strong><small>'+tr("Orders, rewards, referrals, addresses & security","الطلبات والمكافآت والإحالات والعناوين والأمان")+'</small></div><b>↗</b></a>'+
      (next?'<div class="mr-progress"><div><span>'+tr("Next reward","المكافأة التالية")+'</span><b>'+esc(next.points-points)+' '+tr("points to ","نقطة للوصول إلى ")+money(next.value)+' '+tr("off","خصم")+'</b></div><i><em style="width:'+nextPct+'%"></em></i></div>':'<div class="mr-progress is-complete"><div><span>'+tr("Top milestone reached","وصلت لأعلى مرحلة")+'</span><b>'+tr("Redeem whenever you are ready.","استبدل نقاطك عندما تريد.")+"</b></div></div>")+
      walletHero()+
      rewardOptionsSummary()+
      '<section class="mr-section"><div class="mr-section-head"><div><p>'+tr("Rewards","المكافآت")+'</p><h3>'+tr("Turn points into vouchers","حوّل نقاطك إلى قسائم")+"</h3></div></div>"+rewardCards(false)+"</section>"+
      '<section class="mr-section mr-wallet-section"><div class="mr-section-head"><div><p>'+tr("Mouneh Points Wallet","محفظة نقاط المونة")+'</p><h3>'+tr("Your reward vouchers","قسائم مكافآتك")+"</h3></div></div>"+walletView()+"</section>"+
      recentOrdersView()+
      referralView()+
      '<details class="mr-details"><summary>'+tr("Profile & birthday","الملف الشخصي وتاريخ الميلاد")+'</summary><form id="mrProfileForm"><label>'+tr("Name","الاسم")+'<input id="mrProfileName" value="'+esc(m.name||"")+'" maxlength="120"></label><label>'+tr("WhatsApp","واتساب")+'<input id="mrProfilePhone" value="'+esc(m.phone||"")+'" maxlength="40"></label><label>'+tr("Address","العنوان")+'<input id="mrProfileAddress" value="'+esc(m.address||"")+'" maxlength="500"></label><label>'+tr("Birthday","تاريخ الميلاد")+'<input id="mrProfileBirthday" type="date" value="'+esc(m.birthday||"")+'" '+(m.birthday?"disabled":"")+'></label><button type="submit">'+tr("Save profile","حفظ الملف")+'</button><span id="mrProfileStatus" class="mr-status"></span></form></details>'+
      '<section class="mr-section"><div class="mr-section-head"><div><p>'+tr("Recent activity","النشاط الأخير")+'</p><h3>'+tr("How your balance moved","حركة رصيدك")+"</h3></div></div>"+ledgerView()+"</section>"+
      '<div class="mr-footer-actions"><button type="button" data-mr-refresh>'+tr("Refresh","تحديث")+'</button><button type="button" data-mr-signout>'+tr("Sign out","تسجيل الخروج")+"</button></div>";
  }

  function notifyAccount(){
    try{document.dispatchEvent(new CustomEvent("zwm:account-updated",{detail:{signedIn:!!state.dashboard?.member}}))}catch{}
  }

  function render(){
    const body=$("mounehRewardsBody");
    const accountEntry=maintainAccountEntry();
    if(!body){notifyAccount();return;}
    const navBtn=maintainPointsButton();
    const navCopy=navBtn?.querySelector(".mr-nav-copy");
    if(navCopy){const navText=tr("Mouneh Points","نقاط المونة");if(navCopy.textContent!==navText)navCopy.textContent=navText;navCopy.style.setProperty("display","none","important");}
    const badge=$("mounehPointsBadge");
    if(badge){
      const points=Number(state.dashboard?.member?.balance);
      const badgeText=Number.isFinite(points)?String(points):"—";
      if(badge.textContent!==badgeText)badge.textContent=badgeText;
      badge.hidden=false;
      const memberName=String(state.dashboard?.member?.name||"").trim();
      if(navBtn)navBtn.setAttribute("aria-label",memberName&&Number.isFinite(points)?tr("Open Mouneh Points for ","فتح نقاط المونة لحساب ")+memberName+" · "+points+" "+tr("points","نقطة"):tr("Mouneh Points · sign in to see your balance","نقاط المونة · سجّل الدخول لرؤية رصيدك"));
    }
    if(state.loading){body.innerHTML='<div class="mr-loading"><span>🌿</span><p>'+tr("Loading your Mouneh Points…","جارٍ تحميل نقاط المونة…")+"</p></div>";notifyAccount();return;}
    if(state.session&&state.dashboard?.member)body.innerHTML=dashboardView();
    else if(state.session&&state.dashboard)body.innerHTML=joinView();
    else if(state.authMode==="verify")body.innerHTML=verifyView();
    else if(state.authMode==="signin-form"||state.authMode==="signup-form")body.innerHTML=authView();
    else body.innerHTML=publicView();
    body.dir=ar()?"rtl":"ltr";
    notifyAccount();
  }

  // One owner for overlapping storefront surfaces. Preserve each native close
  // routine instead of hiding panels behind their backdrops.
  function prepareOverlay(kind){
    const body=document.body;
    if(kind!=="welcome"&&body.classList.contains("welcome-open"))return false;
    if(kind==="welcome"&&(body.classList.contains("cart-open")||body.classList.contains("modal-open")))return false;
    if(kind!=="rewards")setDrawer(false);
    if(kind==="rewards"||kind==="menu"||kind==="welcome"){
      if(kind!=="menu")window.ZWM_CLOSE_NAV?.();
      if(body.classList.contains("cart-open")||body.classList.contains("modal-open")){
        if(typeof window.ZWM_CLOSE_SHOP_OVERLAYS==="function")window.ZWM_CLOSE_SHOP_OVERLAYS();
        else $("cartBackdrop")?.click();
      }
      if(body.classList.contains("cart-open")||body.classList.contains("modal-open"))return false;
    }
    return true;
  }
  window.ZWM_OVERLAYS={prepare:prepareOverlay};
  function positionPointsPanel(){
    const panel=$("mounehRewardsDrawer");
    if(!panel?.classList.contains("is-open"))return;
    const btn=$("mounehRewardsButton"),header=document.querySelector(".site-header");
    const b=btn?.getBoundingClientRect(),h=header?.getBoundingClientRect();
    const width=Math.min(440,Math.max(0,window.innerWidth-24));
    const anchor=b&&b.width>0&&b.height>0?b:null;
    const top=Math.max(8,Math.min(Math.max(anchor?.bottom||0,h?.bottom||0)+10,window.innerHeight-100));
    const left=Math.max(12,Math.min(window.innerWidth-width-12,anchor?(ar()?anchor.left:anchor.right-width):(ar()?12:window.innerWidth-width-12)));
    panel.style.setProperty("--mr-panel-top",top+"px");
    panel.style.setProperty("--mr-panel-left",left+"px");
    panel.style.setProperty("--mr-panel-width",width+"px");
    panel.style.setProperty("--mr-panel-max-height",Math.max(90,window.innerHeight-top-12)+"px");
  }
  function setDrawer(open){
    const drawer=$("mounehRewardsDrawer"),back=$("mounehRewardsBackdrop");
    if(!drawer||!back)return;
    const isOpen=drawer.classList.contains("is-open");
    if(Boolean(open)===isOpen)return;
    if(open&&!prepareOverlay("rewards"))return;
    drawer.classList.toggle("is-open",open);
    back.hidden=true;
    document.body.classList.toggle("mouneh-rewards-open",open);
    drawer.setAttribute("aria-hidden",String(!open));
    drawer.inert=!open;
    $("mounehRewardsButton")?.setAttribute("aria-expanded",String(!!open));
    if(open){
      positionPointsPanel();
      $("mounehRewardsClose")?.focus({preventScroll:true});
      state.loading=!!(state.session||readSession())&&!state.dashboard;render();
      Promise.all([loadPublic(),loadAuthSettings(),validSession().then(async()=>{if(state.session)await getAuthUser();await loadDashboard();await ensureMemberFromAuth();})]).catch(()=>{}).finally(()=>{state.loading=false;render();renderCheckout()});
    }
  }

  function requestOpen(){
    if(!$("mounehRewardsDrawer")){state.pendingOpen=true;return;}
    setDrawer(true);
  }
  function maintainAccountEntry(){
    const nav=document.querySelector(".nav-actions");
    let link=$("mounehAccountButton");
    if(!link){
      link=document.createElement("a");
      link.id="mounehAccountButton";
      link.className="mouneh-account-nav";
      link.href="/account#overview";
      link.innerHTML='<span class="mr-account-nav-avatar">●</span><span class="mr-account-nav-copy"></span>';
    }
    const member=state.dashboard?.member||null;
    const user=state.authUser||null;
    const first=member?.name?String(member.name).trim().split(/\s+/)[0]:"";
    const initial=(first||String(user?.email||"A")).charAt(0).toUpperCase();
    const avatar=link.querySelector(".mr-account-nav-avatar");
    const copy=link.querySelector(".mr-account-nav-copy");
    const avatarText=member?initial:"";
    const copyText=member?(first||tr("My Account","حسابي")):tr("Sign in","دخول");
    if(avatar){
      if(avatar.textContent!==avatarText)avatar.textContent=avatarText;
      avatar.classList.toggle("is-guest",!member);
    }
    if(copy&&copy.textContent!==copyText)copy.textContent=copyText;
    link.href=member?"/account#overview":"/account?auth=signin#signin";
    link.setAttribute("aria-label",member?tr("Open My Account for ","فتح حساب ")+(member.name||user?.email||""):tr("Sign in to My Account","تسجيل الدخول إلى حسابي"));
    if(nav){
      const cart=nav.querySelector("#cartButton");
      if(link.parentElement!==nav||(cart&&link.nextElementSibling!==cart)||(!cart&&link!==nav.lastElementChild))nav.insertBefore(link,cart||null);
    }
    const duplicate=$("mounehAccountMenuLink");
    if(duplicate)duplicate.remove();
    return link;
  }
  function bindPointsButton(btn){
    if(!btn||btn.dataset.mrBound)return;
    btn.addEventListener("click",(e)=>{e.preventDefault();e.stopPropagation();if($("mounehRewardsDrawer")?.classList.contains("is-open"))setDrawer(false);else requestOpen();});
    btn.dataset.mrBound="1";btn.setAttribute("aria-controls","mounehRewardsDrawer");btn.setAttribute("aria-expanded","false");
  }
  function maintainPointsButton(){
    if(document.body?.dataset.page==="checkout"){
      $("mounehRewardsButton")?.remove();
      return null;
    }
    const nav=document.querySelector(".nav-actions");
    let btn=$("mounehRewardsButton");
    if(!btn){
      btn=document.createElement("button");
      btn.type="button";btn.id="mounehRewardsButton";btn.className="mouneh-points-nav";
      btn.innerHTML='<span class="mr-nav-leaf">🌿</span><span class="mr-nav-copy">'+tr("Mouneh Points","نقاط المونة")+'</span><b id="mounehPointsBadge">—</b>';
      btn.setAttribute("data-mr-open","");
    }
    btn.classList.add("mouneh-points-nav","is-compact");
    btn.removeAttribute("hidden");
    btn.setAttribute("data-mr-open","");
    btn.style.setProperty("display","flex","important");
    btn.style.setProperty("visibility","visible","important");
    btn.style.setProperty("opacity","1","important");
    btn.style.setProperty("flex-shrink","0","important");
    let leaf=btn.querySelector(".mr-nav-leaf");
    if(!leaf){leaf=document.createElement("span");leaf.className="mr-nav-leaf";leaf.textContent="🌿";btn.prepend(leaf)}
    let copy=btn.querySelector(".mr-nav-copy");
    if(!copy){copy=document.createElement("span");copy.className="mr-nav-copy";copy.textContent=tr("Mouneh Points","نقاط المونة");btn.appendChild(copy)}
    const copyText=tr("Mouneh Points","نقاط المونة");
    if(copy.textContent!==copyText)copy.textContent=copyText;
    copy.style.setProperty("display","none","important");
    let badge=btn.querySelector("#mounehPointsBadge");
    if(!badge){badge=document.createElement("b");badge.id="mounehPointsBadge";badge.textContent="—";btn.appendChild(badge)}
    badge.hidden=false;
    badge.style.setProperty("display","inline","important");
    const points=Number(state.dashboard?.member?.balance);
    const badgeText=Number.isFinite(points)?String(points):"—";
    if(badge.textContent!==badgeText)badge.textContent=badgeText;
    btn.setAttribute("aria-label",Number.isFinite(points)?tr("Open Mouneh Points · ","فتح نقاط المونة · ")+points+" "+tr("points","نقطة"):tr("Mouneh Points · sign in to see your balance","نقاط المونة · سجّل الدخول لرؤية رصيدك"));
    if(nav){
      const account=maintainAccountEntry();
      const cart=nav.querySelector("#cartButton");
      const ref=account||cart||null;
      if(btn.parentElement!==nav||(ref&&btn.nextElementSibling!==ref)||(!ref&&btn!==nav.lastElementChild))nav.insertBefore(btn,ref);
      btn.classList.remove("is-floating");
    }else if(!btn.isConnected){
      btn.classList.add("is-floating");
      document.body.appendChild(btn);
    }
    bindPointsButton(btn);
    return btn;
  }
  function startPointsButtonGuard(){
    if(window.__ZWM_POINTS_GUARD)return;
    window.__ZWM_POINTS_GUARD=true;
    let queued=false;
    const check=()=>{if(queued)return;queued=true;requestAnimationFrame(()=>{queued=false;maintainAccountEntry();maintainPointsButton()})};
    const guardTarget=document.querySelector(".site-header")||document.body;
    new MutationObserver(check).observe(guardTarget,{childList:true,subtree:guardTarget!==document.body});
    window.addEventListener("resize",check,{passive:true});
    window.addEventListener("orientationchange",check,{passive:true});
    window.addEventListener("pageshow",check);
    document.addEventListener("visibilitychange",()=>{if(!document.hidden)check()});
    check();
  }

  function injectUI(){
    if($("mounehRewardsDrawer"))return;
    if(!document.querySelector('link[href*="mouneh-rewards-v8.css"]')){
      const link=document.createElement("link");
      link.rel="stylesheet";
      link.href="mouneh-rewards-v8.css?v="+VERSION;
      document.head.appendChild(link);
    }

    const nav=document.querySelector(".nav-actions");
    let btn=$("mounehRewardsButton");
    if(document.body?.dataset.page==="checkout"){
      btn?.remove();
      btn=null;
    }else if(!btn){
      btn=document.createElement("button");
      btn.type="button";btn.id="mounehRewardsButton";btn.className="mouneh-points-nav";
      btn.innerHTML='<span class="mr-nav-leaf">🌿</span><span class="mr-nav-copy">'+tr("Mouneh Points","نقاط المونة")+'</span><b id="mounehPointsBadge" hidden></b>';
      btn.setAttribute("aria-label",tr("Open Mouneh Points","فتح نقاط المونة"));
      btn.setAttribute("data-mr-open","");
      if(nav){
        const cart=nav.querySelector("#cartButton");
        nav.insertBefore(btn,cart||null);
      }else{
        btn.classList.add("is-floating");document.body.appendChild(btn);
      }
    }else{
      btn.setAttribute("aria-label",tr("Open Mouneh Points","فتح نقاط المونة"));
      btn.setAttribute("data-mr-open","");
      const copy=btn.querySelector(".mr-nav-copy");
      if(copy)copy.textContent=tr("Mouneh Points","نقاط المونة");
    }

    const back=document.createElement("div");
    back.id="mounehRewardsBackdrop";back.className="mouneh-rewards-backdrop";back.hidden=true;
    const drawer=document.createElement("aside");
    drawer.id="mounehRewardsDrawer";drawer.className="mouneh-rewards-drawer";drawer.setAttribute("aria-hidden","true");drawer.inert=true;drawer.setAttribute("role","region");drawer.setAttribute("aria-label",tr("Mouneh Points","نقاط المونة","Points Mouneh"));
    drawer.innerHTML='<header class="mr-drawer-head"><div><span>🌿</span><div><small>'+tr("Zayt w Mouneh","زيت ومونة")+'</small><strong>'+tr("Mouneh Points","نقاط المونة")+'</strong></div></div><button type="button" id="mounehRewardsClose" aria-label="'+tr("Close","إغلاق")+'">×</button></header><div id="mounehRewardsBody" class="mr-drawer-body"></div>';
    document.body.append(back,drawer);

    const form=$("orderForm");
    if(form&&!$("mounehCheckoutRewards")){
      const box=document.createElement("section");
      box.id="mounehCheckoutRewards";box.className="mouneh-checkout-rewards";
      const anchor=form.querySelector(".cart-whatsapp-ready")||form.querySelector("#sendOrderButton");
      form.insertBefore(box,anchor||null);
    }

    maintainAccountEntry();
    bindPointsButton(btn);
    const closeWithFocus=()=>{setDrawer(false);const trigger=$("mounehRewardsButton");if(trigger?.getClientRects().length&&trigger.getAttribute("aria-hidden")!=="true")trigger.focus({preventScroll:true});else $("navToggle")?.focus({preventScroll:true});};
    $("mounehRewardsClose").addEventListener("click",closeWithFocus);
    back.addEventListener("click",()=>setDrawer(false));
    window.addEventListener("click",e=>{
      const target=e.target;
      if(!target?.closest)return;
      if(target.closest("#navToggle")&&!prepareOverlay("menu")){e.preventDefault();e.stopImmediatePropagation();return;}
      if(!drawer.classList.contains("is-open"))return;
      if(!target.closest("#mounehRewardsDrawer,[data-mr-open],[data-mobile-menu-points]"))setDrawer(false);
    },true);
    document.addEventListener("keydown",e=>{if(e.key==="Escape"&&drawer.classList.contains("is-open")){e.preventDefault();closeWithFocus();}});
    window.addEventListener("resize",positionPointsPanel,{passive:true});
    window.addEventListener("scroll",positionPointsPanel,{passive:true});
    window.visualViewport?.addEventListener("resize",positionPointsPanel,{passive:true});
    if("MutationObserver" in window)new MutationObserver(()=>{
      if(drawer.classList.contains("is-open")&&["welcome-open","cart-open","modal-open","menu-open","gh-popup-open"].some(k=>document.body.classList.contains(k)))setDrawer(false);
    }).observe(document.body,{attributes:true,attributeFilter:["class"]});
  }

  function availableWallet(subtotal){
    const wallet=(state.dashboard?.wallet||[]).filter(w=>w.status==="available"&&Number(subtotal)>=Number(w.minimum));
    return wallet.sort((a,b)=>Number(b.value)-Number(a.value));
  }
  function renderCheckout(){
    const box=$("mounehCheckoutRewards");
    if(!box)return;
    const subtotal=Number(state.lastSubtotal)||0;
    const m=state.dashboard?.member;
    if(!m){
      box.innerHTML='<button type="button" class="mr-checkout-join" data-mr-open><span>🌿</span><div><strong>'+tr("Earn Mouneh Points on this order","اجمع نقاط المونة على هذا الطلب")+'</strong><small>'+tr("Sign in or join before ordering. Points are confirmed after delivery and payment are both verified.","سجّل الدخول أو انضم قبل الطلب. تُعتمد النقاط بعد تأكيد التسليم واستلام الدفع.")+"</small></div><b>↗</b></button>";
      return;
    }
    const wallet=availableWallet(subtotal);
    const stored=String(state.selectedWallet||readLocal(WALLET_KEY,"")||"");
    if(stored&&!wallet.some(w=>w.id===stored))state.selectedWallet="";
    else state.selectedWallet=stored;
    const maxBase=Math.floor(subtotal*Number(state.publicData.config?.base_rate||1)*(m.tier==="golden"?1.5:m.tier==="olive"?1.25:1));
    box.innerHTML='<div class="mr-checkout-member"><div><span>🌿</span><p><strong>'+esc(m.balance)+' '+tr("points","نقطة")+'</strong><small>'+tr("Earning for ","تُحتسب لحساب ")+esc(m.name||tr("your account","حسابك"))+' · '+tr("about ","حوالي ")+maxBase+" "+tr("points after delivery + payment","نقطة بعد تأكيد التسليم واستلام الدفع")+'</small></p></div><button type="button" data-mr-open>'+tr("View account","الحساب")+'</button></div>'+
      (wallet.length?'<label class="mr-voucher-select">'+tr("Use a reward voucher","استخدم قسيمة مكافأة")+'<select id="mounehWalletSelect"><option value="">'+tr("No voucher","بدون قسيمة")+'</option>'+wallet.map(w=>'<option value="'+esc(w.id)+'" '+(state.selectedWallet===w.id?"selected":"")+'>'+money(w.value)+' '+tr("off · min ","خصم · حد أدنى ")+money(w.minimum)+'</option>').join("")+'</select></label>':'<small class="mr-checkout-note">'+tr("No available voucher for this basket yet.","لا توجد قسيمة متاحة لهذه السلة حالياً.")+"</small>");
    const select=$("mounehWalletSelect");
    if(select)select.addEventListener("change",()=>{state.selectedWallet=select.value;saveLocal(WALLET_KEY,state.selectedWallet)});
  }

  function refreshCheckout(subtotal){
    state.lastSubtotal=Number(subtotal)||0;
    renderCheckout();
  }

  async function submitOrder(payload){
    await loadPublic();
    const request_id=uuid();
    const token=claimToken();
    const allowWallet=payload.allow_wallet!==false;
    const p={...payload,request_id,claim_token:token};
    delete p.allow_wallet;
    if(allowWallet&&state.dashboard?.member&&state.selectedWallet)p.wallet_id=state.selectedWallet;
    let result;
    try{result=await rpc("submit",p);}
    catch(err){
      if(/Failed to fetch|network/i.test(String(err.message||"")))result=await rpc("submit",p);
      else throw err;
    }
    if(result?.claim_token&&result?.reference&&!state.dashboard?.member){
      const claims=readLocal(CLAIMS_KEY,[]);
      if(!claims.some(x=>x.reference===result.reference)){
        claims.push({reference:result.reference,claim_token:result.claim_token,created_at:new Date().toISOString()});
        saveLocal(CLAIMS_KEY,claims.slice(-20));
      }
    }
    if(state.dashboard?.member){
      state.selectedWallet="";saveLocal(WALLET_KEY,"");
      try{state.dashboard=await rpc("dashboard",{})}catch{}
      render();renderCheckout();
    }
    return result;
  }

  async function redeem(rewardId,button){
    if(button)button.disabled=true;
    try{
      await rpc("redeem",{reward_id:rewardId,request_id:uuid()});
      state.dashboard=await rpc("dashboard",{});
      render();renderCheckout();
    }catch(err){alert(err.message||tr("Could not redeem reward.","تعذّر استبدال المكافأة."));if(button)button.disabled=false;}
  }

  async function join(form){
    const status=$("mrJoinStatus");
    const p={name:$("mrJoinName").value.trim(),phone:$("mrJoinPhone").value.trim(),referral:$("mrReferral").value.trim()};
    if(p.name.length<2||p.phone.replace(/\D/g,"").length<7){if(status)status.textContent=tr("Name and a valid phone number are required.","الاسم ورقم هاتف صحيح مطلوبان.");return;}
    if(status)status.textContent=tr("Joining…","جارٍ الانضمام…");
    try{
      await secureJoin(p.name,p.phone,p.referral);
      state.dashboard=await rpc("dashboard",{});
      await loadReferralStatus();
      await claimSavedOrders();
      render();renderCheckout();
    }catch(err){if(status)status.textContent=err.message;}
  }
  async function saveProfile(){
    const status=$("mrProfileStatus");
    const p={name:$("mrProfileName").value.trim(),phone:$("mrProfilePhone").value.trim(),address:$("mrProfileAddress").value.trim(),birthday:$("mrProfileBirthday")?.value||""};
    if(status)status.textContent=tr("Saving…","جارٍ الحفظ…");
    try{
      await rpc("profile",p);
      state.dashboard=await rpc("dashboard",{});
      render();
    }catch(err){if(status)status.textContent=err.message;}
  }


  function authProviders(){
    const providers=new Set();
    const user=state.authUser||{};
    if(user.app_metadata?.provider)providers.add(String(user.app_metadata.provider));
    (user.identities||[]).forEach(x=>{if(x?.provider)providers.add(String(x.provider))});
    return Array.from(providers);
  }
  async function updateProfileData(p={}){
    await rpc("profile",{
      name:String(p.name||"").trim(),
      phone:String(p.phone||"").trim(),
      address:p.address===undefined?undefined:String(p.address||"").trim(),
      birthday:String(p.birthday||"")
    });
    state.dashboard=await rpc("dashboard",{});
    render();renderCheckout();
    return state.dashboard;
  }
  async function accountAddresses(action="list",p={}){
    return namedRpc("mouneh_addresses",{action,p});
  }
  async function savePreferredLanguage(language){
    const lang=language==="ar"?"ar":"en";
    await namedRpc("mouneh_account_preferences",{language:lang});
    state.dashboard=await rpc("dashboard",{});
    render();
    return lang;
  }
  async function changeAccountPassword(currentPassword,newPassword){
    const user=await getAuthUser();
    const email=String(user?.email||"").trim();
    const providers=authProviders();
    if(!providers.includes("email"))throw new Error(tr("This account signs in with Google. Manage its password through Google.","هذا الحساب يسجّل الدخول عبر Google. أدِر كلمة المرور من Google."));
    if(String(currentPassword||"").length<1)throw new Error(tr("Enter your current password.","أدخل كلمة المرور الحالية."));
    if(String(newPassword||"").length<8)throw new Error(tr("New password must be at least 8 characters.","يجب أن تكون كلمة المرور الجديدة 8 أحرف على الأقل."));
    const signed=await authRequest("token?grant_type=password",{email,password:String(currentPassword)});
    const fresh=signed.session||signed;
    if(!fresh?.access_token)throw new Error(tr("Current password could not be verified.","تعذّر التحقق من كلمة المرور الحالية."));
    writeSession(fresh);
    const updated=await authRequest("user",{password:String(newPassword)},fresh.access_token,"PUT");
    state.authUser=updated||user;
    notifyAccount();
    return true;
  }
  async function finalizeAccountDeletion(confirmEmail){
    const email=String(confirmEmail||"").trim();
    await namedRpc("mouneh_delete_account",{confirm_email:email});
    writeSession(null);
    state.authUser=null;state.dashboard=null;state.referralStatus=null;state.selectedWallet="";
    try{localStorage.removeItem(WALLET_KEY)}catch{}
    try{sessionStorage.setItem("zwm:mouneh:account-deleted","1")}catch{}
    render();renderCheckout();
    return {deleted:true};
  }
  async function deleteAccountWithPassword(currentPassword,confirmEmail){
    const user=await getAuthUser();
    const email=String(user?.email||"").trim();
    if(email.toLowerCase()!==String(confirmEmail||"").trim().toLowerCase())throw new Error(tr("Type your account email exactly to confirm deletion.","اكتب بريد حسابك تماماً لتأكيد الحذف."));
    const providers=authProviders();
    if(!providers.includes("email"))return {needsGoogle:true};
    const signed=await authRequest("token?grant_type=password",{email,password:String(currentPassword||"")});
    const fresh=signed.session||signed;
    if(!fresh?.access_token)throw new Error(tr("Current password could not be verified.","تعذّر التحقق من كلمة المرور الحالية."));
    writeSession(fresh);
    return finalizeAccountDeletion(email);
  }
  async function deleteAccountWithGoogle(confirmEmail){
    const user=await getAuthUser();
    const email=String(user?.email||"").trim();
    if(email.toLowerCase()!==String(confirmEmail||"").trim().toLowerCase())throw new Error(tr("Type your account email exactly to confirm deletion.","اكتب بريد حسابك تماماً لتأكيد الحذف."));
    try{sessionStorage.setItem("zwm:mouneh:delete-pending",email)}catch{}
    return signInWithGoogle();
  }
  async function processPendingAccountDeletion(){
    let email="";
    try{email=String(sessionStorage.getItem("zwm:mouneh:delete-pending")||"")}catch{}
    if(!email||!state.session)return false;
    try{
      await finalizeAccountDeletion(email);
      try{sessionStorage.removeItem("zwm:mouneh:delete-pending")}catch{}
      return true;
    }catch(err){
      try{sessionStorage.removeItem("zwm:mouneh:delete-pending");sessionStorage.setItem("zwm:mouneh:delete-error",String(err.message||err))}catch{}
      return false;
    }
  }
  function goToCanonicalAccountAuth(mode){
    const next=mode==="signup"?"signup":"signin";
    const prefix=locale()==="ar"?"/ar":locale()==="fr"?"/fr":"";
    location.assign(prefix+"/account?auth="+next+"#"+next);
  }
  function openSignIn(){goToCanonicalAccountAuth("signin")}
  function openSignUp(){goToCanonicalAccountAuth("signup")}

  function bindActions(){
    if(window.__ZWM_REWARDS_ACTIONS_BOUND)return;
    window.__ZWM_REWARDS_ACTIONS_BOUND=true;
    document.addEventListener("click",async(e)=>{
      const legalLink=e.target.closest("[data-mr-legal-link]");
      if(legalLink){e.stopPropagation();return}
      const auth=e.target.closest("[data-mr-auth]");
      if(auth){
        e.preventDefault();
        goToCanonicalAccountAuth(auth.dataset.mrAuth==="signup"?"signup":"signin");
        return;
      }
      if(e.target.closest("[data-mr-back]")){state.authMode="public";state.authNotice="";render();return;}
      const google=e.target.closest("[data-mr-google]");
      if(google){
        const status=$("mrAuthStatus");
        if(!legalConsentAccepted(status))return;
        if(google.dataset.mrBusy==="1")return;
        google.dataset.mrBusy="1";google.disabled=true;google.setAttribute("aria-busy","true");
        try{if(status)status.textContent=tr("Opening Google…","جارٍ فتح Google…");await signInWithGoogle()}catch(err){if(status)status.textContent=err.message;if(google.isConnected){google.disabled=state.googleEnabled===false;google.removeAttribute("aria-busy");delete google.dataset.mrBusy}}
        return;
      }
      const resend=e.target.closest("[data-mr-resend]");
      if(resend){
        if(resend.dataset.mrBusy==="1")return;
        resend.dataset.mrBusy="1";resend.disabled=true;resend.setAttribute("aria-busy","true");
        const status=$("mrVerifyStatus");
        try{if(status)status.textContent=tr("Sending…","جارٍ الإرسال…");await resendVerification();if(status)status.textContent=tr("Sent. Check your inbox and spam folder.","تم الإرسال. تحقق من الوارد والبريد غير المرغوب.")}catch(err){if(status)status.textContent=err.message}finally{if(resend.isConnected){resend.disabled=false;resend.removeAttribute("aria-busy");delete resend.dataset.mrBusy}}
        return;
      }
      if(e.target.closest("[data-mr-open]")){requestOpen();return;}
      const signout=e.target.closest("[data-mr-signout]");
      if(signout){if(signout.dataset.mrBusy==="1")return;signout.dataset.mrBusy="1";signout.disabled=true;try{await signOut()}finally{if(signout.isConnected){signout.disabled=false;delete signout.dataset.mrBusy}}return;}
      const refresh=e.target.closest("[data-mr-refresh]");
      if(refresh){if(refresh.dataset.mrBusy==="1")return;refresh.dataset.mrBusy="1";refresh.disabled=true;state.loading=true;render();try{await loadDashboard()}finally{state.loading=false;render()}return;}
      const redeemBtn=e.target.closest("[data-mr-redeem]");
      if(redeemBtn){await redeem(redeemBtn.dataset.mrRedeem,redeemBtn);return;}
      const copy=e.target.closest("[data-mr-copy]");
      if(copy){
        const ok=await copyText(copy.dataset.mrCopy);const label=copy.querySelector("em");if(label)label.textContent=ok?tr("Copied","تم النسخ"):tr("Could not copy","تعذّر النسخ");
      }
    });

    document.addEventListener("submit",async(e)=>{
      if(e.target.id==="mrAuthForm"){
        e.preventDefault();
        const form=e.target;
        if(form.dataset.mrBusy==="1")return;
        form.dataset.mrBusy="1";
        const submit=form.querySelector('button[type="submit"]');
        if(submit){submit.disabled=true;submit.setAttribute("aria-busy","true")}
        const status=$("mrAuthStatus"),email=$("mrEmail").value.trim(),password=$("mrPassword").value;
        if(!legalConsentAccepted(status)){delete form.dataset.mrBusy;if(submit){submit.disabled=false;submit.removeAttribute("aria-busy")}return;}
        if(status)status.textContent=tr("Working…","جارٍ التنفيذ…");
        try{
          if(state.authMode==="signup-form"){
            const name=$("mrSignupName").value.trim(),phone=$("mrSignupPhone").value.trim(),confirm=$("mrPasswordConfirm").value,referral=$("mrSignupReferral")?.value.trim()||pendingReferral();
            if(name.length<2)throw new Error(tr("Please enter your full name.","يرجى إدخال الاسم الكامل."));
            if(phone.replace(/\D/g,"").length<7)throw new Error(tr("Please enter a valid phone / WhatsApp number.","يرجى إدخال رقم هاتف / واتساب صحيح."));
            if(password!==confirm)throw new Error(tr("Passwords do not match.","كلمتا المرور غير متطابقتين."));
            const out=await signUp(email,password,name,phone,referral);
            if(!out.session){render();return;}
          }else await signIn(email,password);
          state.authMode="public";state.authNotice="";
          if(goToAccountAfterAuth())return;
          render();
        }catch(err){if(status)status.textContent=err.message;}
        finally{if(form.isConnected){delete form.dataset.mrBusy;if(submit){submit.disabled=false;submit.removeAttribute("aria-busy")}}}
        return;
      }
      if(e.target.id==="mrJoinForm"){
        e.preventDefault();const form=e.target;if(form.dataset.mrBusy==="1")return;form.dataset.mrBusy="1";const submit=form.querySelector('button[type="submit"]');if(submit)submit.disabled=true;
        try{await join(form)}finally{if(form.isConnected){delete form.dataset.mrBusy;if(submit)submit.disabled=false}}return;
      }
      if(e.target.id==="mrProfileForm"){
        e.preventDefault();const form=e.target;if(form.dataset.mrBusy==="1")return;form.dataset.mrBusy="1";const submit=form.querySelector('button[type="submit"]');if(submit)submit.disabled=true;
        try{await saveProfile()}finally{if(form.isConnected){delete form.dataset.mrBusy;if(submit)submit.disabled=false}}return;
      }
    });
  }

  async function init(){
    if(window.__ZWM_REWARDS_INIT_STARTED)return;
    window.__ZWM_REWARDS_INIT_STARTED=true;
    try{
      startPointsButtonGuard();
      injectUI();
      bindActions();
      render();
      if(!window.ZWM_CMS_CONFIG)await loadScript(CONFIG_SRC);
      state.config=window.ZWM_CMS_CONFIG||{};
      if(!state.config.enabled||!state.config.supabaseUrl||!state.config.supabasePublishableKey){
        state.authNotice=tr("Account services are temporarily unavailable. Please try again shortly.","خدمات الحساب غير متاحة مؤقتاً. يرجى المحاولة بعد قليل.");
        render();
        return;
      }
      state.session=readSession();
      state.selectedWallet=readLocal(WALLET_KEY,"")||"";
      pendingReferral();
      await consumeAuthCallback();
      startPointsButtonGuard();
      await Promise.all([loadPublic(),loadAuthSettings()]);
      if(state.session){
        try{
          await getAuthUser();
          await loadDashboard();
          await ensureMemberFromAuth();
          await processPendingAccountDeletion();
        }catch(err){
          state.accountError=serviceErrorMessage(err);
          state.accountBusy=false;
        }
      }
      render();renderCheckout();
      if(state.pendingOpen){state.pendingOpen=false;setDrawer(true);}
      try{
        if(sessionStorage.getItem("zwm:mouneh:just-verified")==="1"){
          sessionStorage.removeItem("zwm:mouneh:just-verified");
          if(!onAccountPage())setDrawer(true);
          else notifyAccount();
        }
      }catch{}
      window.addEventListener("storage",(e)=>{
        if(e.key===AUTH_KEY){state.session=readSession();loadDashboard().catch(()=>{})}
      });
      let syncing=false;
      const liveSync=async(force=false)=>{
        if(document.visibilityState==="hidden"||syncing)return;
        const accountStale=!state.lastAccountLoadAt||Date.now()-state.lastAccountLoadAt>=ACCOUNT_STALE_MS;
        const publicStale=!lastPublicLoadAt||Date.now()-lastPublicLoadAt>=PUBLIC_STALE_MS;
        if(!force&&!accountStale&&!publicStale)return;
        syncing=true;
        try{
          if(force||publicStale)await loadPublic();
          if(state.session&&(force||accountStale))await loadDashboard();
          else if(!state.session){state.accountError="";render();renderCheckout();}
        }catch(err){state.accountError=serviceErrorMessage(err);render();notifyAccount();}
        finally{syncing=false;}
      };
      window.addEventListener("storage",e=>{if(e.key==="zwm:rewards-updated")liveSync(true);});
      window.addEventListener("focus",()=>liveSync(false));
      document.addEventListener("visibilitychange",()=>{if(!document.hidden)liveSync(false)});
      setInterval(()=>liveSync(false),ACCOUNT_STALE_MS);
      new MutationObserver(()=>{const newAr=ar();const drawer=$("mounehRewardsDrawer");if(drawer&&drawer.dataset.mrAr!==String(newAr)){drawer.dataset.mrAr=String(newAr);render();renderCheckout();}}).observe(document.documentElement,{attributes:true,attributeFilter:["lang","dir"]});
    }catch(err){state.accountBusy=false;state.accountError=serviceErrorMessage(err);state.authNotice=state.accountError;render();notifyAccount();console.warn("Mouneh Rewards unavailable:",err);}
  }

  window.ZWM_REWARDS={
    submitOrder,
    refreshCheckout,
    open:requestOpen,
    close:()=>setDrawer(false),
    openSignIn,
    openSignUp,
    refresh:()=>loadDashboard(),
    getState:()=>({
      ready:!!(state.config?.enabled&&state.config?.supabaseUrl&&state.config?.supabasePublishableKey),
      session:!!state.session,
      member:state.dashboard?.member||null,
      dashboard:state.dashboard||null,
      authUser:state.authUser||null,
      referralStatus:state.referralStatus||null,
      publicData:state.publicData||{rewards:[],campaigns:[],config:{}},
      selectedWallet:state.selectedWallet,
      providers:authProviders(),
      authMode:state.authMode,
      authNotice:state.authNotice,
      pendingSignupEmail:state.pendingSignupEmail,
      pendingReferral:pendingReferral(),
      googleEnabled:state.googleEnabled,
      bonusStatus:state.bonusStatus||null,
      accountBusy:!!state.accountBusy,
      accountError:state.accountError||"",
      lastAccountLoadAt:Number(state.lastAccountLoadAt)||0
    }),
    auth:{
      setMode:(mode)=>{state.authMode=mode==="signup"||mode==="signup-form"?"signup-form":"signin-form";},
      getMode:()=>state.authMode,
      signIn,
      signUp,
      resendVerification,
      requestPasswordRecovery,
      finishPasswordRecovery,
      signInWithGoogle,
      rememberLegalConsent:rememberPendingLegalConsent,
      refreshSession
    },
    account:{
      addresses:accountAddresses,
      updateProfile:updateProfileData,
      saveLanguage:savePreferredLanguage,
      changePassword:changeAccountPassword,
      deleteWithPassword:deleteAccountWithPassword,
      deleteWithGoogle:deleteAccountWithGoogle,
      signOut,
      refresh:loadDashboard,
      completeSetup:completeAccountSetup,
      claimBirthdayBonus,
      submitVerifiedReview,
      refreshBonusStatus:loadBonusStatus
    }
  };
  if(window.__ZWM_PENDING_SIGNIN){
    window.__ZWM_PENDING_SIGNIN=0;
    queueMicrotask(()=>{ if(document.body?.dataset?.page!=="account") location.href="/account?auth=signin#signin"; });
  }
  const earlyRewardsButton=$("mounehRewardsButton");
  if(earlyRewardsButton&&!earlyRewardsButton.dataset.mrBound)bindPointsButton(earlyRewardsButton);
  if(document.readyState==="loading")document.addEventListener("DOMContentLoaded",init,{once:true});else init();
})();