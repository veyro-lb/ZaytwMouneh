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
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.WindowInsets;
import android.webkit.*;
import android.widget.*;
import java.util.Locale;

/** Standalone storefront: no Chrome launcher, no remote JavaScript/native bridge. */
public final class NativeShopActivity extends Activity {
    private static final String HOME = "https://zaytwmouneh.com/";
    private static final int GREEN = 0xff174c2a, CREAM = 0xfff7f4ec, MUTED = 0xff657365;
    private static final int PICK_FILE = 101;
    private LinearLayout root, toolbar, failure;
    private FrameLayout content;
    private WebView web;
    private ProgressBar progress;
    private TextView title, back, share, menu;
    private Button retry;
    private ValueCallback<Uri[]> fileCallback;
    private String language = "en", retryUrl = HOME;
    private boolean errorVisible;
    private android.window.OnBackInvokedCallback backCallback;

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        String device = Locale.getDefault().getLanguage();
        language = device.equals("ar") || device.equals("fr") ? device : "en";
        createLayout();
        if (Build.VERSION.SDK_INT >= 33) {
            backCallback = this::navigateBack;
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, backCallback);
        }
        startStore(localized("/"));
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
        if(!next.equals(language)){ language=next; applyLanguage(); }
    }
    private String localized(String path){return HOME.substring(0,HOME.length()-1)+(language.equals("en")?"":"/"+language)+path;}

    private void startStore(String destination) {
        try {
            if (web == null) createWebView();
            hideFailure();
            progress.setVisibility(View.VISIBLE);
            retryUrl = trusted(Uri.parse(destination)) ? destination : HOME;
            web.loadUrl(retryUrl);
        } catch(RuntimeException unavailable) {
            destroyWeb();
            showFailure(tr("Unable to start the shop","تعذّر فتح المتجر","Impossible d’ouvrir la boutique"),
                tr("Try again. If this continues, check that Android System WebView is up to date.","حاول مجدداً. إذا استمرت المشكلة، تأكد من تحديث Android System WebView.","Réessayez. Si le problème persiste, vérifiez Android System WebView."));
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
        s.setSupportZoom(true); s.setBuiltInZoomControls(true); s.setDisplayZoomControls(false);
        if(Build.VERSION.SDK_INT>=26)s.setSafeBrowsingEnabled(true);
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web,false);
        // No addJavascriptInterface, no token injection, no custom CA or SSL bypass.
        web.setWebViewClient(new WebViewClient(){
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest req){
                if(!req.isForMainFrame())return false;
                Uri u=req.getUrl();
                if(trusted(u))return false;
                if(isOAuth(u)){ oauthNotice(); return true; }
                if(req.hasGesture() || req.isRedirect()) confirmExternal(u);
                return true;
            }
            @Override public void onPageStarted(WebView v,String url,android.graphics.Bitmap bitmap) {
                if(!trusted(Uri.parse(url))){v.stopLoading();if(isOAuth(Uri.parse(url)))oauthNotice();return;}
                retryUrl=url; setLanguageFrom(Uri.parse(url)); progress.setVisibility(View.VISIBLE);
            }
            @Override public void onPageCommitVisible(WebView v,String url){
                if(trusted(Uri.parse(url))&&!errorVisible) {hideFailure(); v.setVisibility(View.VISIBLE);}
            }
            @Override public void onPageFinished(WebView v,String url){
                progress.setVisibility(View.INVISIBLE);
                flushCookies();
            }
            @Override public void onReceivedError(WebView v,WebResourceRequest request,WebResourceError reason){
                if(request.isForMainFrame())connectionFailure();
            }
            @Override public void onReceivedHttpError(WebView v,WebResourceRequest request,WebResourceResponse response){
                if(request.isForMainFrame()&&response.getStatusCode()>=500)connectionFailure();
            }
            @Override public void onReceivedSslError(WebView v,SslErrorHandler handler,SslError error){
                handler.cancel();
                showFailure(tr("Secure connection unavailable","الاتصال الآمن غير متاح","Connexion sécurisée indisponible"),
                    tr("Please check your connection and try again.","تحقق من الاتصال وحاول مجدداً.","Vérifiez votre connexion et réessayez."));
            }
            @Override public boolean onRenderProcessGone(WebView v,RenderProcessGoneDetail detail){
                destroyWeb(); connectionFailure(); return true;
            }
        });
        web.setWebChromeClient(new WebChromeClient(){
            @Override public void onProgressChanged(WebView v,int value){if(!errorVisible){progress.setProgress(value);progress.setVisibility(value>=100?View.INVISIBLE:View.VISIBLE);}}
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
                case 5: new AlertDialog.Builder(this).setTitle("Zayt w Mouneh").setMessage(tr("Android preview 1.1.0. Email login, shopping and file upload require device testing. Google sign-in and push are not yet integrated.","نسخة أندرويد التجريبية 1.1.0. يحتاج تسجيل الدخول والتسوّق ورفع الملفات إلى الاختبار. لم يتم دمج Google والإشعارات بعد.","Aperçu Android 1.1.0. Connexion e-mail, achats et fichiers à tester. Google et notifications non intégrés.")).setPositiveButton("OK",null).show();return true;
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
                // Use existing route locale; never transfer token-bearing URL parameters.
                String path=web!=null&&web.getUrl()!=null?Uri.parse(web.getUrl()).getPath():"/";
                if(path==null)path="/"; path=path.replaceFirst("^/(ar|fr)(?=/|$)","");
                if(path.isEmpty())path="/";
                String url=HOME.substring(0,HOME.length()-1)+(next.equals("en")?"":"/"+next)+path;
                confirmNavigation(url);
            }).show();
    }
    private void navigateBack(){
        if(errorVisible){hideFailure();if(web!=null&&web.canGoBack()){web.goBack();return;}startStore(localized("/"));return;}
        if(web!=null&&web.canGoBack()){web.goBack();return;}
        finish();
    }
    @Override public void onBackPressed(){navigateBack();}
    private void connectionFailure(){showFailure(tr("Let’s reconnect","لنعِد الاتصال","Reconnectons-nous"),tr("Check your internet connection, then try again. Your basket may still be saved on this device.","تحقق من اتصال الإنترنت ثم حاول من جديد. قد تبقى سلتك محفوظة على هذا الجهاز.","Vérifiez votre connexion puis réessayez. Votre panier peut rester enregistré sur cet appareil."));}
    private void showFailure(String heading,String copy){
        if(isFinishing())return;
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
        TextView home=action(tr("Return to shop","العودة إلى المتجر","Retour à la boutique"),tr("Return to shop","العودة إلى المتجر","Retour à la boutique"),()->startStore(localized("/")));
        home.setTextSize(14);failure.addView(home,new LinearLayout.LayoutParams(-1,dp(48)));
        content.addView(failure,new FrameLayout.LayoutParams(-1,-1));
    }
    private void hideFailure(){errorVisible=false;if(failure!=null){content.removeView(failure);failure=null;}if(web!=null)web.setVisibility(View.VISIBLE);}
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
    @Override protected void onPause(){super.onPause();if(web!=null)web.onPause();flushCookies();}
    @Override protected void onResume(){super.onResume();if(web!=null)web.onResume();}
    @Override protected void onDestroy(){
        if(Build.VERSION.SDK_INT>=33&&backCallback!=null)getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(backCallback);
        if(fileCallback!=null){fileCallback.onReceiveValue(null);fileCallback=null;}
        destroyWeb();super.onDestroy();
    }
}
