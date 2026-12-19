package com.zaytwmouneh.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.net.http.SslError;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.Log;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.WindowInsets;
import android.webkit.*;
import android.widget.*;
import java.util.Locale;
import org.json.JSONObject;
import org.json.JSONTokener;

/** Standalone storefront: no Chrome launcher, no remote JavaScript/native bridge. */
public final class NativeShopActivity extends Activity {
    private static final String HOME = "https://zaytwmouneh.com/";
    private static final int GREEN = 0xff174c2a, CREAM = 0xfff7f4ec, MUTED = 0xff657365;
    private static final int PICK_FILE = 101;
    private LinearLayout root, toolbar, failure;
    private FrameLayout content;
    private WebView web;
    private NativeStorefront storefront;
    private boolean nativeVisible;
    private int webEntryIndex;
    private boolean memberSync, memberPageFinished;
    private int memberGeneration, guestObservations;
    private long memberDeadline, authWatchDeadline;
    private int authWatchGeneration;
    private boolean authWatch;
    private ProgressBar progress;
    private TextView title, back, share, menu;
    private Button retry;
    private ValueCallback<Uri[]> fileCallback;
    private String language = "en", retryUrl = HOME;
    private boolean errorVisible, pageCommitted, paused;
    private int navigationGeneration, failedGeneration = -1;
    private long lastRendererRecovery = -1;
    private String activeMainUrl = HOME, lastDiagnostic = "OK";
    private android.window.OnBackInvokedCallback backCallback;

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        String device = Locale.getDefault().getLanguage();
        language = getPreferences(MODE_PRIVATE).getString("app_language", device.equals("ar") || device.equals("fr") ? device : "en");
        createLayout();
        if (Build.VERSION.SDK_INT >= 33) {
            backCallback = this::navigateBack;
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, backCallback);
        }
        storefront = new NativeStorefront(this,new NativeStorefront.Host(){
            public void openRoute(String route){startStore(localized(route));}
            public void chooseLanguage(){languagePicker();}
            public void loadMember(){if(nativeVisible)requestMember();}
            public void nativeSectionChanged(){if(storefront!=null&&!storefront.isMemberTab())cancelMemberSync();}
        },language);
        content.addView(storefront,new FrameLayout.LayoutParams(-1,-1));
        showNative();
    }

    private int dp(float n) { return Math.round(n * getResources().getDisplayMetrics().density); }
    private String tr(String en, String ar, String fr) { return language.equals("ar") ? ar : language.equals("fr") ? fr : en; }
    private TextView label(String message, int size, int color, boolean bold) {
        TextView v = new TextView(this);
        v.setText(message); v.setTextSize(size); v.setTextColor(color);
        if (bold) v.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return v;
    }
    private GradientDrawable rounded(int color, int radius) {
        GradientDrawable bg = new GradientDrawable(); bg.setColor(color); bg.setCornerRadius(dp(radius)); return bg;
    }
    private TextView action(String symbol, String description, Runnable click) {
        TextView v = label(symbol, 23, GREEN, true);
        v.setGravity(Gravity.CENTER); v.setContentDescription(description); v.setBackground(rounded(CREAM, 12));
        v.setFocusable(true); v.setOnClickListener(x -> { x.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); click.run(); });
        return v;
    }
    private void createLayout() {
        root = new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL); root.setBackgroundColor(CREAM);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                android.graphics.Insets ime = insets.getInsets(WindowInsets.Type.ime());
                v.setPadding(bars.left,bars.top,bars.right,Math.max(bars.bottom,ime.bottom));
            } else v.setPadding(insets.getSystemWindowInsetLeft(),insets.getSystemWindowInsetTop(),insets.getSystemWindowInsetRight(),insets.getSystemWindowInsetBottom());
            return insets;
        });
        getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        toolbar = new LinearLayout(this); toolbar.setGravity(Gravity.CENTER_VERTICAL);
        toolbar.setPadding(dp(7),0,dp(7),0);
        back = action("‹",tr("Back","رجوع","Retour"),this::navigateBack);
        toolbar.addView(back,new LinearLayout.LayoutParams(dp(48),dp(48)));
        title = label("Zayt w Mouneh",16,GREEN,true); title.setMaxLines(1);
        title.setGravity(Gravity.CENTER_VERTICAL); title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        toolbar.addView(title,new LinearLayout.LayoutParams(0,dp(48),1));
        share = action("↗",tr("Share shop or product","مشاركة المتجر أو المنتج","Partager"),this::sharePage);
        toolbar.addView(share,new LinearLayout.LayoutParams(dp(48),dp(48)));
        menu = action("⋮",tr("App options","خيارات التطبيق","Options"),this::showMenu);
        toolbar.addView(menu,new LinearLayout.LayoutParams(dp(48),dp(48)));
        root.addView(toolbar,new LinearLayout.LayoutParams(-1,dp(48)));
        progress = new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        progress.setIndeterminate(false); progress.setMax(100); progress.setProgressTintList(ColorStateList.valueOf(GREEN));
        root.addView(progress,new LinearLayout.LayoutParams(-1,dp(2)));
        content = new FrameLayout(this); content.setBackgroundColor(CREAM);
        root.addView(content,new LinearLayout.LayoutParams(-1,0,1));
        setContentView(root); root.requestApplyInsets();
        applyLanguage();
    }

    private void applyLanguage() {
        toolbar.setLayoutDirection(language.equals("ar") ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        back.setText(language.equals("ar") ? "›" : "‹");
        back.setContentDescription(tr("Back","رجوع","Retour"));
        share.setContentDescription(tr("Share shop or product","مشاركة المتجر أو المنتج","Partager"));
        menu.setContentDescription(tr("App options","خيارات التطبيق","Options"));
        title.setText(tr("Zayt w Mouneh","زيت ومونة","Zayt w Mouneh"));
    }

    static boolean trusted(Uri u) {
        if (u == null || ! "https".equalsIgnoreCase(u.getScheme()) || u.getUserInfo()!=null) return false;
        String h = u.getHost();
        return ("zaytwmouneh.com".equalsIgnoreCase(h) || "www.zaytwmouneh.com".equalsIgnoreCase(h))
                && (u.getPort() == -1 || u.getPort() == 443);
    }
    private void setLanguageFrom(Uri u) {
        if(!trusted(u)) return;
        String path=u.getPath(); if(path==null)return;
        String next=path.equals("/ar") || path.startsWith("/ar/") ? "ar" : path.equals("/fr") || path.startsWith("/fr/") ? "fr" : "en";
        if(!next.equals(language)){ language=next; getPreferences(MODE_PRIVATE).edit().putString("app_language",language).apply(); applyLanguage(); }
    }
    private String localized(String path){return HOME.substring(0,HOME.length()-1)+(language.equals("en")?"":"/"+language)+path;}

    private void showNative(){showNative(true);}
    private void showNative(boolean refreshMember){
        authWatch=false;++authWatchGeneration;
        nativeVisible=true; ++navigationGeneration;
        hideFailure(); toolbar.setVisibility(View.GONE); progress.setVisibility(View.GONE);
        if(web!=null){web.setVisibility(View.GONE);web.onPause();}
        storefront.setLanguage(language);storefront.setVisibility(View.VISIBLE);storefront.bringToFront();
        if(refreshMember&&storefront.isMemberTab()){storefront.clearMember();requestMember();}
    }
    private void hideNative(){
        cancelMemberSync();
        if(nativeVisible)webEntryIndex=web==null?0:web.copyBackForwardList().getCurrentIndex()+1;
        nativeVisible=false; if(storefront!=null)storefront.setVisibility(View.GONE);
        toolbar.setVisibility(View.GONE);
        if(web!=null){web.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);web.onResume();web.setVisibility(View.VISIBLE);}
    }
    private boolean memberRoute(String address){
        if(address==null)return false;Uri u=Uri.parse(address);String p=u.getPath();
        return trusted(u)&&p!=null&&p.matches("/(?:(?:ar|fr)/)?account(?:\\.html)?/?");
    }
    private void cancelMemberSync(){
        ++memberGeneration;memberSync=false;memberPageFinished=false;
        if(nativeVisible&&web!=null){web.setVisibility(View.GONE);web.onPause();}
    }
    private void finishMember(String status,JSONObject result){
        if(!memberSync)return;
        cancelMemberSync();
        if(nativeVisible&&storefront!=null&&storefront.isMemberTab())storefront.setMember(status,result);
    }
    private void requestMember(){
        if(!nativeVisible||storefront==null||!storefront.isMemberTab()||paused||isFinishing())return;
        if(memberSync)return;
        memberSync=true;memberPageFinished=false;guestObservations=0;
        final int generation=++memberGeneration;
        memberDeadline=SystemClock.elapsedRealtime()+18000L;
        try{
            if(web==null)createWebView();
            web.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            web.setVisibility(View.VISIBLE);web.onResume();storefront.bringToFront();
            String target=localized("/account");
            if(RecoveryPolicy.sameRequest(web.getUrl(),target))web.reload();else web.loadUrl(target);
            root.postDelayed(()->pollMember(generation),450);
        }catch(RuntimeException ex){finishMember("unavailable",null);}
    }
    // The WebView remains the sole authenticated session. Read an intentionally limited view
    // from the existing account API; no passwords, access tokens, emails, order references or
    // addresses are extracted, written to disk or exposed through a JavascriptInterface.
    private static final String MEMBER_PROJECTION=
        "(function(){try{if(!['https://zaytwmouneh.com','https://www.zaytwmouneh.com'].includes(location.origin)||"+
        "!/^\\/(?:(?:ar|fr)\\/)?account(?:\\.html)?\\/?$/.test(location.pathname))return null;"+
        "var s=window.ZWM_REWARDS&&window.ZWM_REWARDS.getState();if(!s||!s.ready||s.accountBusy||document.readyState==='loading')return null;"+
        "var d=s.dashboard||{},m=s.member||null;var out={status:'pending',rewards:[]};"+
        "var rs=(s.publicData&&s.publicData.rewards)||[];out.rewards=rs.filter(function(r){return r&&r.active&&Number.isFinite(Number(r.points))&&Number.isFinite(Number(r.value))&&Number(r.points)>0&&Number(r.value)>0;}).sort(function(a,b){return Number(a.points)-Number(b.points);}).slice(0,8).map(function(r){return {points:Number(r.points),value:Number(r.value)};});"+
        "if(!s.session){out.status='guest';return JSON.stringify(out);}"+
        "if(s.accountError){out.status='unavailable';return JSON.stringify(out);}"+
        "if(d.needsJoin||d.needsVerification){out.status='setup';return JSON.stringify(out);}"+
        "if(!m||!s.lastAccountLoadAt)return null;var b=Number(m.balance);if(m.balance==null||!Number.isFinite(b)||b<0)return null;"+
        "out.status='ready';out.name=String(m.name||'').slice(0,80);out.balance=b;"+
        "out.orders=Array.isArray(d.orders)?d.orders.length:null;out.wallet=Array.isArray(d.wallet)?d.wallet.filter(function(w){return w&&w.status==='available';}).length:null;return JSON.stringify(out);}catch(e){return null;}})()";
    private void pollMember(int generation){
        if(!memberSync||generation!=memberGeneration||!nativeVisible||storefront==null||!storefront.isMemberTab()||paused)return;
        if(SystemClock.elapsedRealtime()>=memberDeadline){finishMember("unavailable",null);return;}
        if(web==null||!memberRoute(web.getUrl())||!memberPageFinished){root.postDelayed(()->pollMember(generation),500);return;}
        WebView view=web;
        try{view.evaluateJavascript(MEMBER_PROJECTION,raw->{
            if(!memberSync||generation!=memberGeneration||view!=web||!memberRoute(view.getUrl())||paused)return;
            try{
                Object decoded=new JSONTokener(raw==null?"null":raw).nextValue();
                JSONObject data=decoded instanceof String?new JSONObject((String)decoded):null;
                if(data!=null){
                    String status=data.optString("status");
                    if(status.equals("guest")){if(++guestObservations>=2){finishMember("guest",data);return;}}
                    else if(status.equals("ready")||status.equals("setup")||status.equals("unavailable")){finishMember(status,data);return;}
                }
            }catch(Exception ignored){}
            root.postDelayed(()->pollMember(generation),550);
        });}catch(RuntimeException e){finishMember("unavailable",null);}
    }
    private void startStore(String destination) {
        final boolean watch=nativeVisible&&storefront!=null&&storefront.isMemberTab()&&memberRoute(destination)&&Uri.parse(destination).getQueryParameter("auth")!=null;
        authWatch=watch;final int authGeneration=++authWatchGeneration;
        authWatchDeadline=SystemClock.elapsedRealtime()+180000L;
        try {
            hideNative(); if (web == null) {createWebView();webEntryIndex=0;}
            retryUrl = trusted(Uri.parse(destination)) ? destination : HOME;
            beginNavigation(retryUrl);
            web.loadUrl(retryUrl);
            if(watch)root.postDelayed(()->pollAuthReturn(authGeneration),1000);
        } catch(RuntimeException unavailable) {
            destroyWeb();
            recordDiagnostic("STARTUP");
            showFailure(tr("Unable to start the shop","تعذّر فتح المتجر","Impossible d’ouvrir la boutique"),
                tr("Try again. If this continues, check that Android System WebView is up to date.","حاول مجدداً. إذا استمرت المشكلة، تأكد من تحديث Android System WebView.","Réessayez. Si le problème persiste, vérifiez Android System WebView."));
        }
    }
    private void pollAuthReturn(int generation){
        if(!authWatch||generation!=authWatchGeneration||nativeVisible||isFinishing()||isDestroyed())return;
        if(SystemClock.elapsedRealtime()>authWatchDeadline){authWatch=false;return;}
        if(paused||web==null||!memberRoute(web.getUrl())){root.postDelayed(()->pollAuthReturn(generation),1000);return;}
        WebView view=web;
        try{view.evaluateJavascript(MEMBER_PROJECTION,raw->{
            if(!authWatch||generation!=authWatchGeneration||nativeVisible||view!=web||!memberRoute(view.getUrl()))return;
            try{
                Object decoded=new JSONTokener(raw==null?"null":raw).nextValue();
                JSONObject data=decoded instanceof String?new JSONObject((String)decoded):null;
                if(data!=null&&"ready".equals(data.optString("status"))&&!paused){
                    authWatch=false;showNative(false);storefront.setMember("ready",data);return;
                }
            }catch(Exception ignored){}
            root.postDelayed(()->pollAuthReturn(generation),900);
        });}catch(RuntimeException e){authWatch=false;}
    }
    private void beginNavigation(String url) {
        ++navigationGeneration; failedGeneration = -1; pageCommitted = false;
        activeMainUrl = url; retryUrl = url;
        hideFailure(); progress.setProgress(0); progress.setVisibility(View.VISIBLE);
    }
    private boolean currentMain(WebView view, String url) {
        return !nativeVisible && view == web && RecoveryPolicy.sameRequest(activeMainUrl, url);
    }
    private void recordDiagnostic(String code) {
        lastDiagnostic = code;
        // Codes only: no customer URLs, tokens, form contents or account information.
        Log.w("ZwmPreview", code);
    }
    private void queueMainFailure(WebView view, String url, String code, boolean tls, boolean server) {
        if (!currentMain(view, url) || pageCommitted || failedGeneration == navigationGeneration) return;
        final int generation = navigationGeneration;
        failedGeneration = generation;
        recordDiagnostic(code);
        root.postDelayed(() -> {
            if (isFinishing() || isDestroyed() || view != web || generation != navigationGeneration || pageCommitted) return;
            if (tls) showFailure(tr("Secure connection unavailable","الاتصال الآمن غير متاح","Connexion sécurisée indisponible"),
                tr("The shop could not establish a secure connection. Please try again later.","تعذّر الاتصال بالمتجر بشكل آمن. حاول مجدداً لاحقاً.","Impossible d’établir une connexion sécurisée. Réessayez plus tard."));
            else if (server) showFailure(tr("Shop temporarily unavailable","المتجر غير متاح مؤقتاً","Boutique temporairement indisponible"),
                tr("The shop could not respond. Please try again shortly.","لم يتمكن المتجر من الاستجابة. حاول مجدداً بعد قليل.","La boutique n’a pas répondu. Réessayez dans un instant."));
            else connectionFailure();
        }, 450);
    }
    private void rendererFailure(WebView view, boolean crashed) {
        if (view != web) return;
        ++navigationGeneration;
        final int generation = navigationGeneration;
        final String destination = retryUrl;
        if(fileCallback!=null){try{fileCallback.onReceiveValue(null);}catch(RuntimeException ignored){}fileCallback=null;}
        destroyWeb();
        recordDiagnostic(crashed ? "RENDER-CRASH" : "RENDER-STOPPED");
        if(nativeVisible){if(memberSync)finishMember("unavailable",null);return;}
        long now = SystemClock.elapsedRealtime();
        final boolean auto = !paused && RecoveryPolicy.safePublicPage(destination) && RecoveryPolicy.canRecover(lastRendererRecovery, now);
        showFailure(tr("The shop needs to reload","يحتاج المتجر إلى إعادة التحميل","La boutique doit se recharger"),
            auto ? tr("Reopening the shop now…","نعيد فتح المتجر الآن…","Réouverture de la boutique…") : tr("The Android page process stopped. Try again or open the catalogue.","توقفت صفحة التطبيق. حاول مجدداً أو افتح الكتالوج.","Le processus de la page Android s’est arrêté. Réessayez ou ouvrez le catalogue."));
        if (auto) {
            lastRendererRecovery = now;
            root.postDelayed(() -> {
                if(!paused && !isFinishing() && !isDestroyed() && web == null && errorVisible && generation == navigationGeneration)
                    startStore(RecoveryPolicy.isHome(destination) ? localized("/shop") : destination);
            }, 650);
        }
    }
    @SuppressWarnings("SetJavaScriptEnabled")
    private void createWebView() {
        web = new WebView(this);
        web.setBackgroundColor(CREAM);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true); s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false); s.setAllowContentAccess(false);
        s.setAllowFileAccessFromFileURLs(false); s.setAllowUniversalAccessFromFileURLs(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        s.setSupportMultipleWindows(false); s.setJavaScriptCanOpenWindowsAutomatically(false);
        s.setMediaPlaybackRequiresUserGesture(true);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);
        s.setOffscreenPreRaster(false);
        s.setSupportZoom(true); s.setBuiltInZoomControls(true); s.setDisplayZoomControls(false);
        if(Build.VERSION.SDK_INT>=26)s.setSafeBrowsingEnabled(true);
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web,false);
        // No addJavascriptInterface, no token injection, no custom CA or SSL bypass.
        web.setWebViewClient(new WebViewClient(){
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest req){
                if(v != web) return true;
                if(!req.isForMainFrame())return false;
                if(nativeVisible)return !(memberSync&&memberRoute(req.getUrl().toString()));
                Uri u=req.getUrl();
                if(trusted(u)){
                    if(req.hasGesture()&&memberRoute(u.toString())&&u.getQuery()==null&&
                       (u.getFragment()==null||u.getFragment().equals("points")||u.getFragment().equals("overview"))){
                        setLanguageFrom(u);storefront.showMember("points".equals(u.getFragment()));showNative();return true;
                    }
                    if(req.hasGesture() && u.getQuery()==null && u.getFragment()==null){
                        String p=u.getPath();
                        if(p!=null && p.matches("/(?:(?:ar|fr)/?)?")){
                            setLanguageFrom(u); storefront.showHome(); showNative(); return true;
                        }
                        if(p!=null && p.matches("/(?:(?:ar|fr)/)?(?:shop|catalogue)/?")){
                            setLanguageFrom(u); storefront.showCatalogue(""); showNative(); return true;
                        }
                    }
                    return false;
                }
                if(isOAuth(u)){ oauthNotice(); return true; }
                if(req.hasGesture() || req.isRedirect()) confirmExternal(u);
                return true;
            }
            @Override public void onPageStarted(WebView v,String url,android.graphics.Bitmap bitmap) {
                if(v != web) return;
                if(nativeVisible){if(memberSync&&!memberRoute(url)){v.stopLoading();finishMember("unavailable",null);}return;}
                if(!trusted(Uri.parse(url))){v.stopLoading();if(isOAuth(Uri.parse(url)))oauthNotice();return;}
                beginNavigation(url); setLanguageFrom(Uri.parse(url));
            }
            @Override public void doUpdateVisitedHistory(WebView v,String url,boolean reload){
                if(v == web && !nativeVisible && trusted(Uri.parse(url)) && pageCommitted && !errorVisible) {
                    activeMainUrl=url; retryUrl=url; setLanguageFrom(Uri.parse(url));
                }
            }
            @Override public void onPageCommitVisible(WebView v,String url){
                if(nativeVisible&&memberSync&&v==web&&memberRoute(url)){memberPageFinished=true;return;}
                if(currentMain(v,url) && trusted(Uri.parse(url)) && failedGeneration != navigationGeneration) {
                    pageCommitted=true; hideFailure();
                }
            }
            @Override public void onPageFinished(WebView v,String url){
                if(nativeVisible&&memberSync&&v==web&&memberRoute(url)){memberPageFinished=true;return;}
                if(currentMain(v,url)) progress.setVisibility(View.INVISIBLE);
            }
            @Override public void onReceivedError(WebView v,WebResourceRequest request,WebResourceError reason){
                if(nativeVisible&&memberSync&&v==web&&request.isForMainFrame()&&memberRoute(request.getUrl().toString())){if(!RecoveryPolicy.isAborted(reason.getDescription()))finishMember("unavailable",null);return;}
                if(!request.isForMainFrame() || !currentMain(v,request.getUrl().toString())) return;
                if(RecoveryPolicy.isAborted(reason.getDescription())) {
                    progress.setVisibility(View.INVISIBLE); return;
                }
                int code=reason.getErrorCode();
                queueMainFailure(v,request.getUrl().toString(),"WEB-"+Math.abs(code),code==ERROR_FAILED_SSL_HANDSHAKE,false);
            }
            @Override public void onReceivedHttpError(WebView v,WebResourceRequest request,WebResourceResponse response){
                int status=response.getStatusCode();
                if(nativeVisible&&memberSync&&v==web&&request.isForMainFrame()&&memberRoute(request.getUrl().toString())&&status>=400){finishMember("unavailable",null);return;}
                if(request.isForMainFrame()&&(status>=500||status==429))
                    queueMainFailure(v,request.getUrl().toString(),"HTTP-"+status,false,true);
            }
            @Override public void onReceivedSslError(WebView v,SslErrorHandler handler,SslError error){
                handler.cancel();
                if(nativeVisible&&memberSync&&v==web&&memberRoute(error.getUrl())){finishMember("unavailable",null);return;}
                // Block invalid certificate resources without covering an otherwise working page.
                queueMainFailure(v,error.getUrl(),"TLS",true,false);
            }
            @Override public boolean onRenderProcessGone(WebView v,RenderProcessGoneDetail detail){
                rendererFailure(v, detail.didCrash()); return true;
            }
        });
        web.setWebChromeClient(new WebChromeClient(){
            @Override public void onProgressChanged(WebView v,int value){if(v==web&&!nativeVisible&&!errorVisible){progress.setProgress(value);progress.setVisibility(value>=100?View.INVISIBLE:View.VISIBLE);}}
            @Override public void onPermissionRequest(PermissionRequest req){req.deny();}
            @Override public boolean onShowFileChooser(WebView view,ValueCallback<Uri[]> callback,FileChooserParams params) {
                if(!trusted(Uri.parse(view.getUrl()==null?"":view.getUrl()))) {callback.onReceiveValue(null);return true;}
                if(fileCallback!=null)fileCallback.onReceiveValue(null);
                fileCallback=callback;
                Intent select=new Intent(Intent.ACTION_OPEN_DOCUMENT);
                select.addCategory(Intent.CATEGORY_OPENABLE); select.setType("*/*");
                select.putExtra(Intent.EXTRA_MIME_TYPES,new String[]{"image/*","application/pdf"});
                try{startActivityForResult(select,PICK_FILE);}catch(ActivityNotFoundException ex){fileCallback.onReceiveValue(null);fileCallback=null;}
                return true;
            }
        });
        content.addView(web,0,new FrameLayout.LayoutParams(-1,-1));
    }
    private boolean isOAuth(Uri u){
        String host=u.getHost(),path=u.getPath();
        return "accounts.google.com".equalsIgnoreCase(host) || (host!=null&&host.endsWith(".supabase.co")&&path!=null&&path.startsWith("/auth/v1/authorize"));
    }
    private void oauthNotice(){
        progress.setVisibility(View.INVISIBLE);
        new AlertDialog.Builder(this).setTitle(tr("Google sign-in","تسجيل الدخول عبر Google","Connexion Google"))
            .setMessage(tr("Google account sign-in is not enabled in this preview. Use email sign-in here, or open your account in the browser. Browser sessions are separate.",
                "لم يُفعّل تسجيل الدخول عبر Google في هذه النسخة التجريبية. استخدم البريد الإلكتروني أو افتح حسابك في المتصفح. الجلسات منفصلة.",
                "La connexion Google n’est pas encore activée dans cet aperçu. Utilisez votre e-mail ou ouvrez votre compte dans le navigateur. Les sessions sont séparées."))
            .setNegativeButton(tr("Stay here","البقاء هنا","Rester"),null)
            .setPositiveButton(tr("Open browser","افتح المتصفح","Ouvrir le navigateur"),(d,w)->openExternal(Uri.parse(localized("/account")))).show();
    }
    private void confirmExternal(Uri u){
        String scheme=u.getScheme(); if(scheme==null)return;
        if(!scheme.equals("https")&&!scheme.equals("mailto")&&!scheme.equals("tel")&&!scheme.equals("whatsapp"))return;
        new AlertDialog.Builder(this).setTitle(tr("Open external link?","فتح رابط خارجي؟","Ouvrir un lien externe ?"))
            .setMessage(tr("This opens another app or your browser.","سيتم فتح تطبيق آخر أو المتصفح.","Une autre application ou votre navigateur va s’ouvrir."))
            .setNegativeButton(tr("Cancel","إلغاء","Annuler"),null)
            .setPositiveButton(tr("Open","فتح","Ouvrir"),(d,w)->openExternal(u)).show();
    }
    private void openExternal(Uri u){
        try{Intent i=new Intent("tel".equals(u.getScheme())?Intent.ACTION_DIAL:Intent.ACTION_VIEW,u);startActivity(i);}
        catch(RuntimeException ex){Toast.makeText(this,tr("No compatible app available","لا يوجد تطبيق مناسب","Aucune application compatible"),Toast.LENGTH_SHORT).show();}
    }
    private void sharePage(){
        Uri current=Uri.parse(web!=null&&web.getUrl()!=null?web.getUrl():HOME);
        String p=current.getPath();if(p==null)p="/";
        // Only share public pages; never carry query, fragments, checkout or personal identifiers.
        if(!trusted(current)||!p.matches("/(?:(?:ar|fr)/?)?(?:(?:shop|catalogue)(?:/)?|product/[A-Za-z0-9%_-]+/?)?"))p="/";
        Intent send=new Intent(Intent.ACTION_SEND).setType("text/plain");
        send.putExtra(Intent.EXTRA_TEXT,"Zayt w Mouneh\n"+HOME.substring(0,HOME.length()-1)+p);
        startActivity(Intent.createChooser(send,tr("Share","مشاركة","Partager")));
    }
    private void showMenu(){
        PopupMenu popup=new PopupMenu(this,menu);
        popup.getMenu().add(0,1,0,tr("Home","الرئيسية","Accueil"));
        popup.getMenu().add(0,2,1,tr("Refresh page","تحديث الصفحة","Actualiser"));
        popup.getMenu().add(0,3,2,tr("Language","اللغة","Langue"));
        popup.getMenu().add(0,4,3,tr("Open website in browser","فتح الموقع في المتصفح","Ouvrir dans le navigateur"));
        popup.getMenu().add(0,5,4,tr("App information","معلومات التطبيق","Informations"));
        popup.setOnMenuItemClickListener(item->{
            switch(item.getItemId()){
                case 1: confirmNavigation(localized("/")); return true;
                case 2: confirmNavigation(retryUrl); return true;
                case 3: languagePicker(); return true;
                case 4: openExternal(Uri.parse(HOME));return true;
                case 5: new AlertDialog.Builder(this).setTitle("Zayt w Mouneh").setMessage(tr("Android preview 1.3.1. Email login, shopping and file upload require device testing. Google sign-in and push are not yet integrated.","نسخة أندرويد التجريبية 1.3.1. يحتاج تسجيل الدخول والتسوّق ورفع الملفات إلى الاختبار. لم يتم دمج Google والإشعارات بعد.","Aperçu Android 1.3.1. Connexion e-mail, achats et fichiers à tester. Google et notifications non intégrés.")+"\n\n"+tr("Last diagnostic","آخر تشخيص","Dernier diagnostic")+": "+lastDiagnostic).setPositiveButton("OK",null).show();return true;
            }return false;
        });popup.show();
    }
    private void confirmNavigation(String url){
        if(web!=null&&web.getUrl()!=null&&web.getUrl().contains("/checkout")){
            new AlertDialog.Builder(this).setTitle(tr("Leave checkout?","مغادرة الدفع؟","Quitter la commande ?"))
                .setMessage(tr("Unsaved details may be lost. Your basket may remain saved by the store.","قد تفقد التفاصيل غير المحفوظة. قد تبقى السلة محفوظة في المتجر.","Les détails non enregistrés peuvent être perdus. Le panier peut rester enregistré par la boutique."))
                .setNegativeButton(tr("Stay","البقاء","Rester"),null).setPositiveButton(tr("Continue","متابعة","Continuer"),(d,w)->startStore(url)).show();
        } else startStore(url);
    }
    private void languagePicker(){
        new AlertDialog.Builder(this).setTitle(tr("Language","اللغة","Langue"))
            .setItems(new String[]{"English","العربية","Français"},(d,index)->{
                String next=new String[]{"en","ar","fr"}[index];
                if(nativeVisible){language=next;getPreferences(MODE_PRIVATE).edit().putString("app_language",language).apply();applyLanguage();storefront.setLanguage(language);return;}
                // Use existing route locale; never transfer token-bearing URL parameters.
                String path=web!=null&&web.getUrl()!=null?Uri.parse(web.getUrl()).getPath():"/";
                if(path==null)path="/"; path=path.replaceFirst("^/(ar|fr)(?=/|$)","");
                if(path.isEmpty())path="/";
                String url=HOME.substring(0,HOME.length()-1)+(next.equals("en")?"":"/"+next)+path;
                confirmNavigation(url);
            }).show();
    }
    private void navigateBack(){
        if(nativeVisible){if(!storefront.isHome()){storefront.showHome();return;}finish();return;}
        if(errorVisible){showNative();return;}
        if(web!=null&&web.canGoBack()&&web.copyBackForwardList().getCurrentIndex()>webEntryIndex){web.goBack();return;}
        showNative();
    }
    @Override public void onBackPressed(){navigateBack();}
    private void connectionFailure(){showFailure(tr("Let’s reconnect","لنعِد الاتصال","Reconnectons-nous"),tr("The page could not load. Try again or return to the catalogue.","تعذّر تحميل الصفحة. حاول مجدداً أو عد إلى الكتالوج.","La page n’a pas pu se charger. Réessayez ou retournez au catalogue."));}
    private void showFailure(String heading,String copy){
        if(isFinishing()||isDestroyed()||nativeVisible)return;
        toolbar.setVisibility(View.VISIBLE);
        if(web!=null)web.setVisibility(View.INVISIBLE);
        progress.setVisibility(View.INVISIBLE);errorVisible=true;
        if(failure!=null)content.removeView(failure);
        failure=new LinearLayout(this);failure.setOrientation(LinearLayout.VERTICAL);failure.setGravity(Gravity.CENTER);failure.setPadding(dp(24),dp(24),dp(24),dp(24));failure.setBackgroundColor(CREAM);
        failure.setLayoutDirection(language.equals("ar")?View.LAYOUT_DIRECTION_RTL:View.LAYOUT_DIRECTION_LTR);
        ImageView logo=new ImageView(this);logo.setImageResource(com.zaytwmouneh.app.R.drawable.app_icon);logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        failure.addView(logo,new LinearLayout.LayoutParams(dp(86),dp(86)));
        TextView h=label(heading,23,GREEN,true);h.setGravity(Gravity.CENTER);h.setPadding(0,dp(16),0,dp(8));failure.addView(h,new LinearLayout.LayoutParams(-1,-2));
        TextView p=label(copy,15,MUTED,false);p.setGravity(Gravity.CENTER);p.setPadding(0,0,0,dp(16));failure.addView(p,new LinearLayout.LayoutParams(-1,-2));
        retry=new Button(this);retry.setAllCaps(false);retry.setText(tr("Try again","حاول مجدداً","Réessayer"));retry.setTextColor(Color.WHITE);retry.setBackgroundTintList(ColorStateList.valueOf(GREEN));retry.setMinHeight(dp(48));
        retry.setOnClickListener(v->{v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);startStore(retryUrl);});failure.addView(retry,new LinearLayout.LayoutParams(-1,dp(50)));
        TextView home=action(tr("Open catalogue","فتح الكتالوج","Ouvrir le catalogue"),tr("Open catalogue","فتح الكتالوج","Ouvrir le catalogue"),()->startStore(localized("/shop")));
        home.setTextSize(14);failure.addView(home,new LinearLayout.LayoutParams(-1,dp(48)));
        TextView diagnostic=label(tr("Support code","رمز الدعم","Code d’assistance")+": "+lastDiagnostic,12,MUTED,false);diagnostic.setGravity(Gravity.CENTER);failure.addView(diagnostic,new LinearLayout.LayoutParams(-1,-2));
        content.addView(failure,new FrameLayout.LayoutParams(-1,-1));
    }
    private void hideFailure(){errorVisible=false;if(failure!=null){content.removeView(failure);failure=null;}toolbar.setVisibility(View.GONE);if(web!=null)web.setVisibility(nativeVisible?View.GONE:View.VISIBLE);}
    private void destroyWeb(){
        WebView old=web;web=null;if(old!=null){content.removeView(old);try{old.destroy();}catch(RuntimeException ignored){/* renderer already gone */}}
    }
    @Override protected void onActivityResult(int req,int result,Intent data){
        super.onActivityResult(req,result,data);
        if(req==PICK_FILE&&fileCallback!=null){
            Uri selected=result==RESULT_OK&&data!=null?data.getData():null;
            fileCallback.onReceiveValue(selected!=null&&"content".equals(selected.getScheme())?new Uri[]{selected}:null);
            fileCallback=null;
        }
    }
    private void flushCookies(){if(web!=null)try{CookieManager.getInstance().flush();}catch(RuntimeException ignored){/* WebView unavailable */}}
    @Override protected void onPause(){paused=true;super.onPause();if(nativeVisible&&storefront!=null&&storefront.isMemberTab()){cancelMemberSync();storefront.clearMember();}if(web!=null)web.onPause();flushCookies();}
    @Override protected void onResume(){super.onResume();paused=false;if(nativeVisible&&storefront!=null&&storefront.isMemberTab())requestMember();else if(web!=null&&!nativeVisible)web.onResume();}
    @Override protected void onDestroy(){
        if(Build.VERSION.SDK_INT>=33&&backCallback!=null)getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(backCallback);
        if(fileCallback!=null){fileCallback.onReceiveValue(null);fileCallback=null;}
        authWatch=false;++authWatchGeneration;cancelMemberSync();if(storefront!=null)storefront.dispose();destroyWeb();super.onDestroy();
    }
}
