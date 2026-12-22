package com.zaytwmouneh.app;

import android.app.*;
import android.content.*;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.*;
import android.text.InputType;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import org.json.*;
import java.util.*;
import java.util.concurrent.*;
import java.security.SecureRandom;
import java.io.*;
import java.math.BigDecimal;
import java.math.RoundingMode;

/** Native Android activity. All shopping, authentication and account surfaces use Android views. */
public final class NativeShopActivity extends Activity implements NativeStorefront.Host {
    private static final int GREEN=NativeDesign.GREEN, CREAM=NativeDesign.CREAM, PAPER=NativeDesign.PAPER, INK=NativeDesign.INK, MUTED=NativeDesign.MUTED,GOLD=NativeDesign.GOLD,LINE=NativeDesign.LINE;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final LinkedHashMap<String,Line> basket=new LinkedHashMap<>();
    private Map<String,JSONObject> catalogue=new LinkedHashMap<>();
    private long catalogAt;
    private FrameLayout root; private NativeStorefront storefront; private LaunchEntrance launchEntrance;
    private LinearLayout page,body,footer,pageContent;private View pageHeader,pageRule;private boolean imeVisible;private NativeDesign.CartButton pageBag;private ScrollView pageScroll;
    private String language="en",route=""; private int generation;
    private final ArrayDeque<String> history=new ArrayDeque<>();
    private NativeApi api;
    private JSONObject dashboard=new JSONObject(),rewards=new JSONObject();
    private volatile boolean disposed;
    private boolean submitting;
    private android.window.OnBackInvokedCallback backCallback;
    private static final class Line {
        final String product,variant;int qty; long lastCents;
        Line(String p,String v,int q,long cents){product=p;variant=v;qty=q;lastCents=cents;}
        String key(){return product+"|"+variant;}
    }
    private static JSONObject j(Object... pairs){return NativeApi.obj(pairs);}
    private static JSONObject object(JSONObject parent,String name){JSONObject a=parent.optJSONObject(name);return a==null?new JSONObject():a;}
    private static JSONArray arr(JSONObject parent,String name){JSONArray a=parent.optJSONArray(name);return a==null?new JSONArray():a;}
    @Override public void onCreate(Bundle state){
        // The system launch window uses ShopLaunchTheme; the actual store retains its original theme.
        setTheme(R.style.ShopTheme);
        super.onCreate(state);
        language=getPreferences(MODE_PRIVATE).getString("app_language",Locale.getDefault().getLanguage());
        if(!Arrays.asList("en","ar","fr").contains(language))language="en";
        NativeDesign.edgeToEdge(getWindow());
        restoreBasket();
        root=new NativeDesign.EdgeFrame(this);
        root.setOnApplyWindowInsetsListener((v,insets)->{
            if(Build.VERSION.SDK_INT>=30){
                android.graphics.Insets system=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout()|WindowInsets.Type.ime());
                v.setPadding(system.left,system.top,system.right,system.bottom);
            }else{
                int left=insets.getSystemWindowInsetLeft(),top=insets.getSystemWindowInsetTop(),right=insets.getSystemWindowInsetRight(),bottom=insets.getSystemWindowInsetBottom();
                if(Build.VERSION.SDK_INT>=28&&insets.getDisplayCutout()!=null){
                    DisplayCutout cutout=insets.getDisplayCutout();
                    left=Math.max(left,cutout.getSafeInsetLeft());top=Math.max(top,cutout.getSafeInsetTop());right=Math.max(right,cutout.getSafeInsetRight());bottom=Math.max(bottom,cutout.getSafeInsetBottom());
                }
                v.setPadding(left,top,right,bottom);
            }
            v.invalidate();
            imeVisible=Build.VERSION.SDK_INT>=30?insets.isVisible(WindowInsets.Type.ime()):insets.getSystemWindowInsetBottom()>dp(100);
            if(storefront!=null)storefront.setImeVisible(imeVisible);
            updateKeyboardPage();
            return insets;
        });
        setContentView(root);
        storefront=new NativeStorefront(this,this,language);
        root.addView(storefront,new FrameLayout.LayoutParams(-1,-1));root.requestApplyInsets();
        if(Build.VERSION.SDK_INT>=33){backCallback=this::back;getOnBackInvokedDispatcher().registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,backCallback);}
        // Only a normal, fresh launcher entry gets the short branded transition.
        if(LaunchEntrance.eligible(this,getIntent(),state!=null))
            launchEntrance=LaunchEntrance.attach(root,storefront);
        // Prepare network client and catalogue without blocking the first frame.
        loadMember();
        storefront.refreshCatalogue();
        openNotification(getIntent());
    }
    private void openNotification(Intent intent){
        if(intent==null||submitting)return;
        if(intent.hasExtra("pantry_list")){
            String name=intent.getStringExtra("pantry_list");intent.removeExtra("pantry_list");
            if(name!=null&&getSharedPreferences("shop_lists",MODE_PRIVATE).contains("list:"+name)){home();storefront.showPantry(name);}
            return;
        }
        String destination=intent.getStringExtra("notification_route");intent.removeExtra("notification_route");
        if(destination==null)return;
        // Only navigate to known read-only destinations; no order submission or account action can be triggered by a notification.
        if(Arrays.asList("/contact","/account#orders","/shop").contains(destination)||
            destination.startsWith("/product/")&&NativeCatalogueSync.validId(destination.substring(9)))openRoute(destination);
    }
    private boolean finishEntrance(){if(launchEntrance==null)return false;boolean visible=launchEntrance.getParent()==root;launchEntrance.finish();launchEntrance=null;return visible;}
    @Override protected void onNewIntent(Intent intent){super.onNewIntent(intent);finishEntrance();if(!submitting&&intent!=null&&(intent.hasExtra("pantry_list")||intent.hasExtra("notification_route"))){leaveForm();openNotification(intent);}}
    private boolean pantrySyncBusy;
    @Override public void syncPantry(){
        if(pantrySyncBusy)return;pantrySyncBusy=true;
        toast(t("Checking account lists…","جارٍ التحقق من قوائم الحساب…","Vérification des listes…"));
        work(()->{
            try{
                NativeApi service=client();
                if(!service.signed())return j("guest",true);
                JSONObject state=service.rpc("zwm_pantry_sync","read",j(),true);
                state.put("local_owner",service.userId());return state;
            }finally{runOnUiThread(()->pantrySyncBusy=false);}
        },state->{
            if(state.optBoolean("guest")){
                confirm(t("Sync lists","مزامنة القوائم","Synchroniser les listes"),t("Sign in to save or import account lists. Your device lists stay here.","سجّل الدخول لحفظ قوائم الحساب أو استيرادها. تبقى قوائم جهازك هنا.","Connectez-vous pour enregistrer ou importer les listes. Vos listes locales restent sur cet appareil."),()->auth(false));return;
            }
            final String owner=state.optString("local_owner");final long revision=state.optLong("revision",0);
            final JSONObject payload=state.optJSONObject("payload");
            if(owner.isEmpty()||payload==null){error(t("Could not load account lists.","تعذّر تحميل قوائم الحساب.","Impossible de charger les listes."));return;}
            JSONArray cloud=payload.optJSONArray("lists");int count=cloud==null?0:cloud.length();
            String save=t("Save device lists to account","حفظ قوائم الجهاز في الحساب","Enregistrer les listes locales");
            String restore=t("Import account lists to device","استيراد قوائم الحساب إلى الجهاز","Importer les listes du compte");
            String[] options=revision==0?new String[]{save}:new String[]{restore,save};
            new ShopSheet(this,language).heading(t("Sync lists","مزامنة القوائم","Synchroniser les listes"))
                .setMessage(t("Account lists: ","قوائم الحساب: ","Listes du compte : ")+count+"\n"+t("Imports create copies and never replace your device lists. Lists on this device remain after sign-out; reminders stay on the device.","يضيف الاستيراد نسخاً ولا يستبدل قوائم جهازك. تبقى القوائم المحلية بعد تسجيل الخروج، والتذكيرات على الجهاز.","L’import crée des copies sans remplacer vos listes locales. Elles restent sur cet appareil après déconnexion ; les rappels restent locaux."))
                .setItems(options,(dialog,index)->{
                    if(revision>0&&index==0){
                        confirm(restore,t("Add account lists to this device? Matching lists are skipped; different lists with the same name receive a new name.","هل تريد إضافة قوائم الحساب إلى هذا الجهاز؟ نتجاوز القوائم المطابقة ونغيّر اسم أي قائمة مختلفة تحمل الاسم نفسه.","Ajouter les listes du compte ? Les listes identiques sont ignorées ; les autres reçoivent un nouveau nom."),()->{
                            try{
                                if(api==null||!api.signed()||!owner.equals(api.userId()))throw new IOException("Account changed");
                                int added=PantrySnapshot.importCopies(getSharedPreferences("shop_lists",MODE_PRIVATE),payload);
                                storefront.refreshPantryAfterSync();toast(added+" "+t("lists imported","قوائم مستوردة","listes importées"));
                            }catch(Exception e){error(problem(e));}
                        });
                    }else{
                        confirm(save,t("Save all current device lists to this account? This replaces the account copy, not your device lists. Do not save another person's lists.","حفظ كل قوائم هذا الجهاز في الحساب؟ يستبدل هذا نسخة الحساب فقط، وليس قوائم الجهاز. لا تحفظ قوائم شخص آخر.","Enregistrer toutes les listes locales ? Cela remplace la copie du compte, sans modifier les listes de l’appareil. N’enregistrez pas celles d’une autre personne."),()->savePantryCloud(owner,revision));
                    }
                }).setNegativeButton(android.R.string.cancel,null).show();
        },e->error(problem(e)));
    }
    private void savePantryCloud(String owner,long revision){
        if(pantrySyncBusy)return;
        final JSONObject payload;
        try{payload=PantrySnapshot.capture(getSharedPreferences("shop_lists",MODE_PRIVATE));}
        catch(Exception e){error(t("Could not prepare lists. Check that there are at most 50 lists and 200 items per list.","تعذّر تجهيز القوائم. الحد الأقصى ٥٠ قائمة و٢٠٠ غرض لكل قائمة.","Impossible de préparer les listes. Maximum 50 listes et 200 articles par liste."));return;}
        pantrySyncBusy=true;
        work(()->{
            try{
                NativeApi service=client();
                if(!service.signed()||!owner.equals(service.userId()))throw new IOException("Account changed");
                return service.rpc("zwm_pantry_sync","write",j("expected_revision",revision,"payload",payload),true);
            }finally{runOnUiThread(()->pantrySyncBusy=false);}
        },result->{
            if(result.optBoolean("conflict"))error(t("Account lists changed on another device. Open sync again to review the latest version.","تغيّرت قوائم الحساب على جهاز آخر. افتح المزامنة مجدداً لمراجعة أحدث نسخة.","Les listes du compte ont changé sur un autre appareil. Rouvrez la synchronisation pour consulter la dernière version."));
            else if(result.optLong("revision",0)>revision)toast(t("Lists saved to your account","حُفظت القوائم في حسابك","Listes enregistrées dans votre compte"));
            else error(t("Lists were not saved. Try again.","لم تُحفظ القوائم. حاول مجدداً.","Les listes n’ont pas été enregistrées. Réessayez."));
        },e->error(problem(e)));
    }
    @Override public void requestPantryNotifications(){requestLocalAlertPermission();}
    private void requestLocalAlertPermission(){
        if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS},73);
    }
    @Override protected void onDestroy(){finishEntrance();disposed=true;worker.shutdownNow();if(storefront!=null)storefront.dispose();if(Build.VERSION.SDK_INT>=33&&backCallback!=null)getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(backCallback);super.onDestroy();}
    @Override public void onBackPressed(){back();}
    private NativeApi client()throws Exception{if(api==null)api=new NativeApi(this);return api;}
    private String t(String en,String ar,String fr){return language.equals("ar")?ar:language.equals("fr")?fr:en;}
    private int dp(float v){return Math.round(v*getResources().getDisplayMetrics().density);}
    private GradientDrawable shape(int color,int radius,boolean stroke){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));if(stroke)d.setStroke(dp(1),LINE);return d;}
    private TextView label(String value,int size,int color,boolean bold){TextView v=new TextView(this);v.setText(value);v.setTextSize(size);v.setTextColor(color);NativeDesign.style(v,bold,language.equals("ar")||NativeDesign.arabic(value));v.setLineSpacing(dp(1),1.04f);return v;}
    private LinearLayout col(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);return l;}
    private LinearLayout row(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.HORIZONTAL);l.setGravity(Gravity.CENTER_VERTICAL);return l;}
    private void pad(View v,int a,int b,int c,int d){v.setPadding(dp(a),dp(b),dp(c),dp(d));}
    private void gap(LinearLayout l,int n){l.addView(new View(this),new LinearLayout.LayoutParams(1,dp(n)));}
    private TextView button(String text,Runnable action,boolean primary){
        TextView v=label(text,15,primary?Color.WHITE:GREEN,true);v.setGravity(Gravity.CENTER);v.setMinHeight(dp(48));pad(v,14,9,14,9);NativeDesign.action(v,text,action,primary?GREEN:PAPER,16,primary?0:LINE);return v;
    }
    private void addButton(LinearLayout l,String s,Runnable r,boolean primary){l.addView(button(s,r,primary),new LinearLayout.LayoutParams(-1,-2));gap(l,9);}
    private LinearLayout card(LinearLayout l){LinearLayout c=col();pad(c,16,17,16,17);c.setElevation(dp(2));c.setBackground(shape(PAPER,21,true));l.addView(c,new LinearLayout.LayoutParams(-1,-2));gap(l,12);return c;}
    private void heading(LinearLayout l,String s){l.addView(label(s,22,NativeDesign.DEEP,true));gap(l,9);}
    private void note(LinearLayout l,String s){if(s==null||s.trim().isEmpty())return;TextView v=label(s,14,MUTED,false);v.setLineSpacing(dp(2),1.08f);l.addView(v);gap(l,8);}
    private EditText field(LinearLayout l,String hint,String initial,int type){TextView caption=label(hint,14,INK,true);l.addView(caption);gap(l,5);EditText x=new EditText(this);x.setSingleLine(true);x.setTextSize(16);x.setInputType(type);x.setText(initial);x.setHint(hint);x.setTextColor(INK);x.setHintTextColor(MUTED);NativeDesign.style(x,false,language.equals("ar"));android.graphics.drawable.StateListDrawable fieldStyle=new android.graphics.drawable.StateListDrawable();
        GradientDrawable focused=shape(Color.WHITE,13,false);focused.setStroke(dp(2),GREEN);
        fieldStyle.addState(new int[]{android.R.attr.state_focused},focused);
        fieldStyle.addState(new int[]{},shape(Color.WHITE,13,true));x.setBackground(fieldStyle);x.setId(View.generateViewId());caption.setLabelFor(x.getId());x.setHint("");pad(x,12,7,12,7);x.setMinHeight(dp(54));l.addView(x,new LinearLayout.LayoutParams(-1,-2));gap(l,12);return x;}
    private String val(EditText x){return x.getText().toString().trim();}
    private void hideKeyboard(){View f=getCurrentFocus();if(f!=null)((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(f.getWindowToken(),0);}
    private TextView feedback;
    private View undoNotice;
    private void dismissBasketUndo(){
        if(undoNotice==null)return;
        root.removeView(undoNotice);undoNotice=null;
        if(basket.isEmpty())saveBasket();
    }
    private void removeWithUndo(Line line,Map<String,JSONObject> data,boolean verified){
        dismissBasketUndo();
        Line removed=basket.remove(line.key());if(removed==null)return;
        saveBasket(true);renderBasket(data,verified);
        LinearLayout notice=row();pad(notice,14,4,6,4);
        notice.setBackground(shape(NativeDesign.DEEP,16,false));notice.setElevation(dp(9));
        TextView message=label(t("Item removed","تم حذف المنتج","Article retiré"),14,PAPER,false);
        notice.addView(message,new LinearLayout.LayoutParams(0,-2,1));
        TextView undo=button(t("Undo","تراجع","Annuler"),()->{
            if(undoNotice!=notice||!"/basket".equals(route))return;
            root.removeView(notice);undoNotice=null;
            if(!basket.containsKey(removed.key())&&basket.size()<100){
                basket.put(removed.key(),removed);saveBasket();renderBasket(data,verified);
            }else if(basket.isEmpty())saveBasket();
        },false);
        notice.addView(undo,new LinearLayout.LayoutParams(-2,-2));
        FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(-1,-2,Gravity.TOP);
        lp.setMargins(dp(16),dp(getResources().getConfiguration().fontScale>1.4f?100:66),dp(16),0);root.addView(notice,lp);undoNotice=notice;
        notice.announceForAccessibility(message.getText());
        root.postDelayed(()->{if(!disposed&&undoNotice==notice)dismissBasketUndo();},6000);
    }
    private void toast(String s){
        if(root==null||disposed)return;
        if(feedback!=null)root.removeView(feedback);
        TextView notice=label(s,14,PAPER,true);feedback=notice;
        notice.setGravity(Gravity.CENTER);notice.setBackground(shape(NativeDesign.DEEP,22,false));
        notice.setElevation(dp(9));pad(notice,18,11,18,11);
        FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(-2,-2,Gravity.TOP|Gravity.CENTER_HORIZONTAL);
        lp.setMargins(dp(16),dp(getResources().getConfiguration().fontScale>1.4f?100:66),dp(16),0);root.addView(notice,lp);
        NativeDesign.appear(notice);notice.announceForAccessibility(s);
        notice.postDelayed(()->{root.removeView(notice);if(feedback==notice)feedback=null;},2600);
    }
    private void error(String s){new ShopSheet(this,language).heading(t("Please check","يرجى التحقق","Veuillez vérifier")).setMessage(s).setPositiveButton(android.R.string.ok,null).show();}
    private String problem(Exception e){return t("We couldn't complete that request. Check your connection and try again.","تعذّر إكمال الطلب. تحقق من الاتصال وحاول مجدداً.","Impossible de terminer la demande. Vérifiez votre connexion et réessayez.");}
    private void confirm(String title,String message,Runnable action){new ShopSheet(this,language).heading(title).setMessage(message).setNegativeButton(android.R.string.cancel,null).setPositiveButton(t("Confirm","تأكيد","Confirmer"),(d,w)->action.run()).show();}
    // Keep the entire form scrollable on short or accessibility-sized windows, without rebuilding it.
    private boolean inlineFooter(){
        android.content.res.Configuration cfg=getResources().getConfiguration();
        return cfg.screenHeightDp<520||cfg.fontScale>1.4f;
    }
    private void updateKeyboardPage(){
        boolean hideHeader=imeVisible&&getResources().getConfiguration().screenHeightDp<520;
        if(pageHeader!=null)pageHeader.setVisibility(hideHeader?View.GONE:View.VISIBLE);
        if(pageRule!=null)pageRule.setVisibility(hideHeader?View.GONE:View.VISIBLE);
        if(footer!=null)footer.setVisibility(imeVisible&&footer.getParent()==page?View.GONE:View.VISIBLE);
    }
    private void reflowFooter(){
        if(page==null||pageContent==null||footer==null)return;
        LinearLayout destination=inlineFooter()?pageContent:page;
        if(footer.getParent()!=destination){
            if(footer.getParent() instanceof ViewGroup)((ViewGroup)footer.getParent()).removeView(footer);
            destination.addView(footer,new LinearLayout.LayoutParams(-1,-2));
        }
        updateKeyboardPage();
    }
    @Override public void onConfigurationChanged(android.content.res.Configuration config){
        super.onConfigurationChanged(config);
        reflowFooter();
    }
    private void screen(String title){
        hideKeyboard();if(page!=null)root.removeView(page);storefront.setVisibility(View.GONE);
        page=col();page.setBackgroundColor(CREAM);page.setLayoutDirection(language.equals("ar")?View.LAYOUT_DIRECTION_RTL:View.LAYOUT_DIRECTION_LTR);
        LinearLayout bar=row();pad(bar,12,5,12,5);bar.setBackgroundColor(NativeDesign.HEADER_IVORY);
        FrameLayout backButton=NativeDesign.iconButton(this,"back",t("Back","رجوع","Retour"),this::back,NativeDesign.HEADER_IVORY,NativeDesign.HEADER_GREEN);bar.addView(backButton,new LinearLayout.LayoutParams(dp(48),dp(48)));
        TextView ttl=label(title,21,NativeDesign.HEADER_GREEN,true);ttl.setMaxLines(2);ttl.setEllipsize(android.text.TextUtils.TruncateAt.END);pad(ttl,12,0,8,0);bar.addView(ttl,new LinearLayout.LayoutParams(0,-2,1));
        pageBag=null;if(!route.equals("/basket")&&!route.equals("/checkout")){pageBag=new NativeDesign.CartButton(this,t("Basket","السلة","Panier"),()->openRoute("/basket"));pageBag.setCount(basketCount());bar.addView(pageBag,new LinearLayout.LayoutParams(dp(48),dp(48)));}else{TextView count=label(basketCount()>99?"99+":String.valueOf(basketCount()),14,GREEN,true);count.setContentDescription(t("Basket items","عدد المنتجات","Articles du panier")+" · "+basketCount());if(getResources().getConfiguration().fontScale>1.3f)count.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP,16);count.setGravity(Gravity.CENTER);count.setBackground(shape(NativeDesign.SOFT,13,false));bar.addView(count,new LinearLayout.LayoutParams(dp(42),dp(42)));}
        bar.setMinimumHeight(dp(64));pageHeader=bar;page.addView(bar,new LinearLayout.LayoutParams(-1,-2));pageRule=NativeDesign.headerDivider(this);page.addView(pageRule);
        pageScroll=new ScrollView(this);pageScroll.setFillViewport(true);pageScroll.setVerticalScrollBarEnabled(false);pageScroll.setOnScrollChangeListener((v,x,y,oldX,oldY)->bar.setElevation(y>0?dp(3):0));body=col();pad(body,15,14,15,22);pageContent=col();pageContent.addView(body,new LinearLayout.LayoutParams(-1,-2));pageScroll.addView(pageContent,new ScrollView.LayoutParams(-1,-2));page.addView(pageScroll,new LinearLayout.LayoutParams(-1,0,1));
        footer=new LinearLayout(this){@Override protected void onMeasure(int w,int h){if(getChildCount()==0){setMeasuredDimension(MeasureSpec.getSize(w),0);return;}super.onMeasure(w,h);}};footer.setOrientation(LinearLayout.VERTICAL);pad(footer,15,10,15,10);footer.setBackgroundColor(PAPER);footer.setElevation(dp(3));reflowFooter();root.addView(page,new FrameLayout.LayoutParams(-1,-1));NativeDesign.appear(page);
    }
    private void loading(String title){
        screen(title);LinearLayout block=card(body);
        TextView hint=label(t("Loading…","جارٍ التحميل…","Chargement…"),15,GREEN,true);
        hint.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);block.addView(hint);
        for(int i=0;i<3;i++){
            gap(block,14);LinearLayout line=row();View square=new View(this);square.setBackground(shape(NativeDesign.SOFT,14,false));
            line.addView(square,new LinearLayout.LayoutParams(dp(62),dp(62)));
            LinearLayout copy=col();pad(copy,12,0,12,0);
            for(int w:new int[]{-1,108}){
                View strip=new View(this);strip.setBackground(shape(NativeDesign.SURFACE,7,false));
                copy.addView(strip,new LinearLayout.LayoutParams(w<0?-1:dp(w),dp(14)));gap(copy,7);
            }
            line.addView(copy,new LinearLayout.LayoutParams(0,-2,1));block.addView(line);
        }
        if(Build.VERSION.SDK_INT<26||android.animation.ValueAnimator.areAnimatorsEnabled()){
            android.animation.ObjectAnimator fade=android.animation.ObjectAnimator.ofFloat(block,"alpha",1f,.55f);
            fade.setDuration(760);fade.setRepeatMode(android.animation.ValueAnimator.REVERSE);fade.setRepeatCount(9);
            block.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener(){
                public void onViewAttachedToWindow(View v){}
                public void onViewDetachedFromWindow(View v){fade.cancel();}
            });fade.start();
        }
    }
    private FrameLayout icon(String name,String description,Runnable action,int fill,int color){return NativeDesign.iconButton(this,name,description,action,fill,color);}
    private TextView goldButton(String value,Runnable action){TextView v=label(value,16,NativeDesign.DEEP,true);v.setGravity(Gravity.CENTER);v.setMinHeight(dp(51));pad(v,12,10,12,10);NativeDesign.action(v,value,action,GOLD,26,0);return v;}
    private void infoRow(LinearLayout target,String title,String value,boolean strong){
        TextView name=label(title,strong?16:14,strong?INK:MUTED,strong),amount=label(value,strong?22:15,GREEN,true);
        int width=dp(Math.max(120,getResources().getConfiguration().screenWidthDp-62));
        // Do not squeeze the description to zero width for a long currency range.
        boolean stack=amount.getPaint().measureText(value)>width*.58f;
        LinearLayout line=stack?col():row();
        amount.setGravity(Gravity.END);
        line.addView(name,stack?new LinearLayout.LayoutParams(-1,-2):new LinearLayout.LayoutParams(0,-2,1));
        line.addView(amount,new LinearLayout.LayoutParams(stack?-1:-2,-2));
        target.addView(line,new LinearLayout.LayoutParams(-1,-2));
    }
    private void imageBanner(LinearLayout target,String asset,int height){
        ImageView v=new ImageView(this);v.setScaleType(ImageView.ScaleType.CENTER_CROP);v.setBackground(shape(NativeDesign.SURFACE,18,false));v.setClipToOutline(true);
        try(InputStream in=getAssets().open("native/"+asset)){v.setImageBitmap(BitmapFactory.decodeStream(in));target.addView(v,new LinearLayout.LayoutParams(-1,dp(height)));}catch(Exception ignored){}
    }
    private void editorialHeader(String asset,String title,String subtitle){LinearLayout c=col();c.setBackground(NativeDesign.wash(this,GREEN,NativeDesign.DEEP,22));c.setClipToOutline(true);if(asset!=null)imageBanner(c,asset,154);LinearLayout content=col();pad(content,17,15,17,17);content.addView(label(title,24,PAPER,true));if(subtitle!=null&&!subtitle.isEmpty()){gap(content,5);content.addView(label(subtitle,14,0xffe1e9d8,false));}c.addView(content);body.addView(c,new LinearLayout.LayoutParams(-1,-2));gap(body,17);}
    private ArrayAdapter<String> selectAdapter(List<String> values){return new ArrayAdapter<String>(this,android.R.layout.simple_spinner_dropdown_item,values){
        private View styled(View v){if(v instanceof TextView){TextView t=(TextView)v;NativeDesign.style(t,false,language.equals("ar"));t.setTextColor(INK);t.setTextSize(14);t.setMinHeight(dp(48));}return v;}
        @Override public View getView(int pos,View convert,ViewGroup parent){LinearLayout line=row();TextView current=label(getItem(pos),16,INK,false);
            current.setMaxLines(2);current.setEllipsize(android.text.TextUtils.TruncateAt.END);
            line.addView(current,new LinearLayout.LayoutParams(0,-2,1));
            line.addView(new NativeDesign.Icon(NativeShopActivity.this,"down",GREEN),new LinearLayout.LayoutParams(dp(20),dp(20)));
            line.setMinimumHeight(dp(50));return line;}
        @Override public View getDropDownView(int pos,View convert,ViewGroup parent){return styled(super.getDropDownView(pos,convert,parent));}
    };}
    private Spinner choiceField(){
        return new Spinner(this){
            @Override public boolean performClick(){
                SpinnerAdapter adapter=getAdapter();
                if(adapter==null||adapter.getCount()==0)return false;
                String[] names=new String[adapter.getCount()];
                for(int i=0;i<names.length;i++)names[i]=String.valueOf(adapter.getItem(i));
                new ShopSheet(NativeShopActivity.this,language)
                    .heading(getPrompt()!=null?getPrompt().toString():t("Choose an option","اختر من القائمة","Choisissez une option"))
                    .setSingleChoiceItems(names,getSelectedItemPosition(),(d,i)->setSelection(i)).show();
                return true;
            }
        };
    }
    private void styleSpinner(Spinner spinner){
        spinner.setBackground(NativeDesign.ripple(this,Color.WHITE,14,LINE));
        spinner.setMinimumHeight(dp(54));pad(spinner,10,0,10,0);
    }
    private interface Work<T>{T run()throws Exception;}
    private interface Done<T>{void done(T value);}
    private <T> void work(Work<T> job,Done<T> done,Done<Exception> fail){
        int ticket=generation;worker.execute(()->{try{T result=job.run();runOnUiThread(()->{if(!disposed&&ticket==generation)done.done(result);});}catch(Exception e){runOnUiThread(()->{if(!disposed&&ticket==generation)fail.done(e);});}});
    }
    private void failed(String title,Exception e,Runnable retry){screen(title);LinearLayout c=card(body);heading(c,t("Let’s try again","لنحاول مجدداً","Réessayons"));note(c,problem(e));addButton(c,t("Try again","حاول مجدداً","Réessayer"),retry,true);}
    @Override public void nativeSectionChanged(){generation++;}
    @Override public int units(String product,String variant){
        Line l=basket.get(product+"|"+variant);
        return l==null?0:l.qty;
    }
    @Override public long subtotal(){
        long amount=0;
        for(Line line:basket.values())amount+=line.qty*line.lastCents;
        return amount;
    }
    @Override public void adjust(String product,String variant,long price,int delta){
        if(price<=0||Math.abs(delta)!=1||submitting)return;
        Line l=new Line(product,variant,1,price);
        Line old=basket.get(l.key());
        if(old==null&&delta<0)return;
        if(old==null&&basket.size()>=100){toast(t("Basket full","السلة ممتلئة","Panier plein"));return;}
        if(old!=null){
            l.qty=old.qty+delta;
            if(l.qty>99){toast(t("Limit of 99","الحد الأقصى 99","Maximum 99"));return;}
            if(old.lastCents!=price&&delta>0){openRoute("/basket");return;}
            l.lastCents=old.lastCents;
        }
        if(l.qty==0)basket.remove(l.key());else basket.put(l.key(),l);
        saveBasket();
    }
    @Override public int basketCount(){int n=0;for(Line l:basket.values())n+=l.qty;return n;}
    @Override public void chooseLanguage(){String[] names={"English","العربية","Français"},codes={"en","ar","fr"};new ShopSheet(this,language).heading(t("Language","اللغة","Langue")).setItems(names,(d,w)->{language=codes[w];getPreferences(MODE_PRIVATE).edit().putString("app_language",language).apply();storefront.setLanguage(language);}).show();}
    @Override public void openRoute(String next){
        if(!submitting)leaveForm();
        if(submitting)return;
        if(!route.equals(next))dismissBasketUndo();
        if(next.startsWith("/account")||next.contains("auth="))dropEdit();
        if(next.equals("/")){home();storefront.showHome();return;}
        if(next.equals("/shop")){home();storefront.showCatalogue("");return;}
        if(!route.equals(next)){history.push(route);route=next;}generation++;renderRoute();
    }
    private void home(){dismissBasketUndo();dropEdit();hideKeyboard();generation++;history.clear();receiptResult=null;receiptRequest=null;route="";if(page!=null){root.removeView(page);page=null;}storefront.setVisibility(View.VISIBLE);storefront.updateBasketBadge();}
    private void back(){if(finishEntrance())return;if(submitting)return;dismissBasketUndo();leaveForm();if(route.isEmpty()){if(storefront.clearFilter())return;else if(!storefront.isHome())storefront.showHome();else super.onBackPressed();return;}generation++;if(!history.isEmpty()){route=history.pop();if(route.isEmpty()){home();return;}renderRoute();}else home();}
    private void renderRoute(){
        if(route.startsWith("/product/"))product(route.substring(9));
        else if(route.equals("/basket"))basketScreen();
        else if(route.equals("/checkout"))checkout();
        else if(route.equals("/receipt")){if(receiptResult==null||receiptRequest==null)home();else renderReceipt(receiptResult,receiptRequest);}
        else if(route.contains("auth=signup"))auth(true);
        else if(route.contains("auth=signin"))auth(false);
        else if(route.equals("/account")||route.startsWith("/account#"))accountPage(route);
        else if(route.equals("/gift"))gifts();
        else if(route.equals("/recipes"))recipes();
        else if(route.equals("/pantry-review")){if(purchaseReviewItems==null)home();else reviewPurchase(purchaseReviewItems,true);}
        else if(route.startsWith("/pantry/")){
            JSONArray list=recipeData();for(int i=0;i<list.length();i++){
                JSONObject item=list.optJSONObject(i);
                if(item!=null&&route.substring(8).equals(item.optString("id"))){recipeBasket(arr(item,"ingredients"));return;}
            }recipes();
        }
        else if(route.startsWith("/recipes/"))recipeDetail(route.substring(9));
        else document(route.split("#",2)[0].substring(1));
    }
    private void restoreBasket(){try{JSONArray a=new JSONArray(getPreferences(MODE_PRIVATE).getString("native_basket_v2","[]"));for(int i=0;i<a.length()&&i<100;i++){JSONObject x=a.getJSONObject(i);String p=x.getString("p"),v=x.getString("v");int q=x.getInt("q");if(NativeCatalogueSync.validId(p)&&v.length()<=150&&q>=1&&q<=99){Line l=new Line(p,v,q,x.optLong("c"));basket.put(l.key(),l);}}}catch(Exception ignored){}}
    private void saveBasket(){saveBasket(false);}
    private void saveBasket(boolean keepEmptyDraft){if(basket.isEmpty()&&!keepEmptyDraft){dropEdit();worker.execute(()->{try{client().writeSecure("checkout_draft",null);}catch(Exception ignored){}});}JSONArray a=new JSONArray();for(Line l:basket.values())a.put(j("p",l.product,"v",l.variant,"q",l.qty,"c",l.lastCents));getPreferences(MODE_PRIVATE).edit().putString("native_basket_v2",a.toString()).apply();storefront.updateBasketBadge();if(pageBag!=null)pageBag.setCount(basketCount());}
    private Map<String,JSONObject> currentCatalogue(boolean fresh)throws Exception{
        if(fresh||catalogue.isEmpty()||System.currentTimeMillis()-catalogAt>120000){Map<String,JSONObject> newer=NativeCatalogueSync.refresh(this);if(newer.isEmpty())throw new IOException("No catalogue");catalogue=newer;catalogAt=System.currentTimeMillis();}
        return catalogue;
    }
    static boolean safeProduct(JSONObject p){return p!=null&&"in_stock".equals(p.optString("availability","in_stock"));}
    static long cents(JSONObject v){if(v==null||v.optBoolean("quoteOnly"))return -1;try{BigDecimal a=new BigDecimal(v.getString("price"));if(a.signum()<=0||a.compareTo(new BigDecimal("100000"))>=0)return -1;return a.movePointRight(2).setScale(0,RoundingMode.UNNECESSARY).longValueExact();}catch(Exception e){return -1;}}
    private static JSONObject variant(JSONObject p,String id){if(!safeProduct(p))return null;JSONArray a=arr(p,"variants");for(int i=0;i<a.length();i++){JSONObject v=a.optJSONObject(i);if(v!=null&&id.equals(v.optString("id"))&&cents(v)>0)return v;}return null;}
    private String pn(JSONObject p){if(p==null)return "";if(language.equals("fr")&&!p.has("nameFr"))return storefront.productName(p.optString("id"));return localized(p,"name",p.optString("id"));}
    private String size(JSONObject v){return localized(v,"size",v.optString("id"));}
    private String localized(JSONObject p,String key,String fallback){String en=p.optString(key+"En",fallback),s=p.optString(key+(language.equals("ar")?"Ar":language.equals("fr")?"Fr":"En"),en);return s.replaceAll("[\\u202A-\\u202E\\u2066-\\u2069]","");}
    private static String money(long c){return String.format(Locale.US,"$%.2f",c/100.0);}
    private ImageView picture(String id,int height){return picture(id,height,storefront.choice(id));}
    private ImageView picture(String id,int height,String variant){ImageView pic=new ImageView(this);pic.setScaleType(ImageView.ScaleType.FIT_CENTER);pic.setBackground(shape(PAPER,14,false));storefront.showSizePhoto(pic,id,catalogue.get(id),variant,height>=180);pic.setContentDescription(storefront.productName(id));pic.setLayoutParams(new LinearLayout.LayoutParams(-1,dp(height)));return pic;}
    private void product(String id){
        String title=t("Product","المنتج","Produit");loading(title);
        work(()->currentCatalogue(false).get(id),p->{if(p==null){screen(title);note(body,t("This item is no longer available.","هذا المنتج غير متاح حالياً.","Cet article n’est plus disponible."));return;}renderProduct(p);},e->failed(title,e,()->product(id)));
    }
    private void zoomProduct(ImageView source,String name){
        if(source.getDrawable()==null)return;
        Dialog viewer=new Dialog(this,android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        FrameLayout stage=new FrameLayout(this);
        ImageView image=new ImageView(this);image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        image.setImageDrawable(source.getDrawable().getConstantState()==null?source.getDrawable():source.getDrawable().getConstantState().newDrawable());
        image.setContentDescription(name);stage.addView(image,new FrameLayout.LayoutParams(-1,-1));
        ScaleGestureDetector pinch=new ScaleGestureDetector(this,new ScaleGestureDetector.SimpleOnScaleGestureListener(){
            public boolean onScale(ScaleGestureDetector d){
                float factor=Math.max(1f,Math.min(4f,image.getScaleX()*d.getScaleFactor()));
                image.setScaleX(factor);image.setScaleY(factor);
                if(factor==1){image.setTranslationX(0);image.setTranslationY(0);}return true;
            }
        });
        GestureDetector drag=new GestureDetector(this,new GestureDetector.SimpleOnGestureListener(){
            public boolean onDown(MotionEvent e){return true;}
            public boolean onDoubleTap(MotionEvent e){
                float factor=image.getScaleX()>1?1:2;image.setScaleX(factor);image.setScaleY(factor);
                image.setTranslationX(0);image.setTranslationY(0);return true;
            }
            public boolean onScroll(MotionEvent a,MotionEvent b,float dx,float dy){
                if(pinch.isInProgress())return true;
                float x=image.getWidth()*(image.getScaleX()-1)/2,y=image.getHeight()*(image.getScaleY()-1)/2;
                image.setTranslationX(Math.max(-x,Math.min(x,image.getTranslationX()-dx)));
                image.setTranslationY(Math.max(-y,Math.min(y,image.getTranslationY()-dy)));return true;
            }
        });
        stage.setOnTouchListener((v,e)->{pinch.onTouchEvent(e);drag.onTouchEvent(e);return true;});
        TextView close=button(t("Close","إغلاق","Fermer"),viewer::dismiss,false);
        FrameLayout.LayoutParams pos=new FrameLayout.LayoutParams(-2,-2,Gravity.TOP|Gravity.END);pos.setMargins(dp(16),dp(28),dp(16),0);
        stage.addView(close,pos);viewer.setContentView(stage);viewer.show();
    }
    private void renderProduct(JSONObject p){
        String id=p.optString("id");screen(t("Product","المنتج","Produit"));
        LinearLayout visual=col();visual.setBackground(shape(PAPER,20,true));pad(visual,9,9,9,9);ImageView big=picture(id,250);big.setBackground(shape(NativeDesign.SURFACE,15,false));big.setOnClickListener(v->zoomProduct(big,pn(p)));
        big.setContentDescription(pn(p)+" · "+t("Zoom","تكبير","Agrandir"));visual.addView(big);
        LinearLayout tools=row();
        tools.addView(button(t("Zoom","تكبير","Zoom"),()->zoomProduct(big,pn(p)),false),new LinearLayout.LayoutParams(0,-2,1));
        tools.addView(button(t("Share","شارك","Partager"),()->share(pn(p)+" https://zaytwmouneh.com/product/"+Uri.encode(id)),false),new LinearLayout.LayoutParams(0,-2,1));
        TextView pantryButton=button(t("Pantry","مونتي","Listes"),()->storefront.manageLists(id),false);
        tools.addView(pantryButton,new LinearLayout.LayoutParams(0,-2,1));
        visual.addView(tools);storefront.rememberView(id);body.addView(visual);gap(body,14);
        String category=storefront.categoryName(p.optString("category"));TextView tag=label(category,12,GREEN,true);pad(tag,10,4,10,4);tag.setBackground(shape(NativeDesign.SOFT,12,false));LinearLayout.LayoutParams tagP=new LinearLayout.LayoutParams(-2,-2);body.addView(tag,tagP);gap(body,6);
        body.addView(label(pn(p),25,INK,true));gap(body,7);
        JSONArray variants=arr(p,"variants");ArrayList<JSONObject> available=new ArrayList<>();for(int i=0;i<variants.length();i++){JSONObject v=variants.optJSONObject(i);if(v!=null&&!v.optString("id").isEmpty()&&cents(v)>0&&safeProduct(p))available.add(v);}
        if(available.isEmpty()){
            if("out_of_stock".equals(p.optString("availability"))||"coming_soon".equals(p.optString("availability"))){
                android.content.SharedPreferences prefs=getSharedPreferences("shop_lists",MODE_PRIVATE);
                CheckBox watch=toggle(body,t("Notify me when the app finds it back in stock","أعلمني عند تحقق التطبيق من عودة المنتج","Me prévenir si l’appli détecte son retour"));
                watch.setChecked(prefs.getBoolean("watch:"+id,false));
                watch.setOnCheckedChangeListener((b,on)->{prefs.edit().putBoolean("watch:"+id,on).putBoolean("watch-device:"+id,on).apply();if(on)requestLocalAlertPermission();});
            }
            note(body,t("Contact us for availability or a custom size.","تواصل معنا لمعرفة التوفر أو الأحجام الخاصة.","Contactez-nous pour la disponibilité ou un format spécifique."));addButton(body,t("Contact shop","اتصل بالمتجر","Contacter la boutique"),()->openRoute("/contact"),true);return;}
        TextView amount=label(money(cents(available.get(0))),26,GREEN,true);body.addView(amount);TextView per=label("",14,MUTED,false);body.addView(per);gap(body,13);
        LinearLayout c=card(body);heading(c,t("Size","الحجم","Format"));RadioGroup group=new RadioGroup(this);group.setOrientation(RadioGroup.VERTICAL);final int[] selected={0},quantity={1};ArrayList<RadioButton> radios=new ArrayList<>();
        TextView add=goldButton("",()->{JSONObject v=available.get(selected[0]);Line l=new Line(id,v.optString("id"),quantity[0],cents(v));Line old=basket.get(l.key());if(old==null&&basket.size()>=100){error(t("Your basket is full.","السلة ممتلئة.","Votre panier est plein."));return;}if(old!=null){if(old.lastCents!=l.lastCents){openRoute("/basket");return;}if(old.qty+quantity[0]>99){error(t("Maximum quantity is 99.","الكمية القصوى 99.","Quantité maximale : 99."));return;}l.qty=old.qty+l.qty;}basket.put(l.key(),l);saveBasket();toast(t("Added to your basket","تمت الإضافة إلى السلة","Ajouté au panier"));});
        Runnable update=()->{if(id.equals("extra-virgin-olive-oil"))storefront.showSizePhoto(big,id,p,available.get(selected[0]).optString("id"),true);long n=cents(available.get(selected[0]));amount.setText(money(n));per.setText(t("Selected size: ","الحجم المحدد: ","Format sélectionné : ")+size(available.get(selected[0])));per.setVisibility(View.VISIBLE);String text=t("Add to basket","أضف إلى السلة","Ajouter au panier")+" · "+money(n*quantity[0]);add.setText(text);add.setContentDescription(text);for(int i=0;i<radios.size();i++)radios.get(i).setBackground(NativeDesign.ripple(this,i==selected[0]?NativeDesign.SOFT:PAPER,12,i==selected[0]?GREEN:LINE));};
        for(int i=0;i<available.size();i++){JSONObject v=available.get(i);RadioButton b=new RadioButton(this);b.setId(i+100);b.setText(size(v)+"  ·  "+money(cents(v)));NativeDesign.style(b,true,language.equals("ar"));b.setTextColor(INK);b.setTextSize(17);b.setButtonTintList(ColorStateList.valueOf(GREEN));b.setMinHeight(dp(58));pad(b,12,8,12,8);RadioGroup.LayoutParams lp=new RadioGroup.LayoutParams(-1,-2);lp.bottomMargin=dp(7);group.addView(b,lp);radios.add(b);}c.addView(group);for(int k=0;k<available.size();k++)if(available.get(k).optString("id").equals(storefront.choice(id)))selected[0]=k;
        group.check(100+selected[0]);
        pantryButton.setContentDescription(t("Add to My Pantry","أضف إلى مونتي","Ajouter à mes listes"));
        pantryButton.setOnClickListener(v->storefront.manageLists(id,available.get(selected[0]).optString("id"),quantity[0]));
        RadioGroup.OnCheckedChangeListener changeSize=(g,idv)->{if(idv>=100&&idv<100+available.size()){selected[0]=idv-100;storefront.choose(id,available.get(selected[0]).optString("id"));update.run();}};
        group.setOnCheckedChangeListener(changeSize);
        if("extra-virgin-olive-oil".equals(id)&&available.size()>1){
            HorizontalScrollView gallery=new HorizontalScrollView(this);gallery.setHorizontalScrollBarEnabled(false);
            LinearLayout shots=row();gallery.addView(shots);
            for(int i=0;i<available.size();i++){
                final int idx=i;
                JSONObject variant=available.get(i);LinearLayout tile=col();pad(tile,5,3,5,3);
                tile.setGravity(Gravity.CENTER_HORIZONTAL);
                if(getResources().getConfiguration().fontScale>1.3f)tile.setMinimumWidth(dp(124));
                ImageView thumb=picture(id,72,variant.optString("id"));tile.addView(thumb,new LinearLayout.LayoutParams(dp(82),dp(72)));
                TextView caption=label(size(variant),16,GREEN,true);
                caption.setGravity(Gravity.CENTER);caption.setMaxLines(2);caption.setEllipsize(android.text.TextUtils.TruncateAt.END);tile.addView(caption,new LinearLayout.LayoutParams(-1,-2));
                tile.setContentDescription(size(variant)+" · "+money(cents(variant)));
                tile.setFocusable(true);
                tile.setSelected(idx==selected[0]);
                tile.setBackground(NativeDesign.ripple(this,idx==selected[0]?NativeDesign.SOFT:PAPER,14,idx==selected[0]?GREEN:LINE));
                tile.setOnClickListener(v->group.check(100+idx));
                shots.addView(tile);
            }
            group.setOnCheckedChangeListener((g,checked)->{
                int pos=checked-100;
                if(pos<0||pos>=available.size())return;
                changeSize.onCheckedChanged(g,checked);
                for(int k=0;k<shots.getChildCount();k++){
                    View item=shots.getChildAt(k);item.setSelected(k==pos);
                    item.setBackground(NativeDesign.ripple(this,k==pos?NativeDesign.SOFT:PAPER,14,k==pos?GREEN:LINE));
                }
                View current=shots.getChildAt(pos);
                current.requestRectangleOnScreen(new android.graphics.Rect(0,0,current.getWidth(),current.getHeight()));
            });
            visual.addView(gallery,1);
            GestureDetector slides=new GestureDetector(this,new GestureDetector.SimpleOnGestureListener(){
                public boolean onDown(MotionEvent e){return true;}
                public boolean onSingleTapUp(MotionEvent e){big.performClick();return true;}
                public boolean onFling(MotionEvent a,MotionEvent b,float x,float y){
                    if(a==null||Math.abs(x)<Math.abs(y)||Math.abs(a.getX()-b.getX())<dp(40))return false;
                    int count=available.size();
                    group.check(100+(selected[0]+((x<0)!=language.equals("ar")?1:count-1))%count);return true;
                }
            });
            big.setOnTouchListener((v,e)->slides.onTouchEvent(e));
        }
        LinearLayout q=row();q.addView(label(t("Quantity","الكمية","Quantité"),16,INK,true),new LinearLayout.LayoutParams(0,-2,1));TextView counter=label("1",18,INK,true);counter.setGravity(Gravity.CENTER);LinearLayout stepper=row();stepper.setBackground(shape(NativeDesign.SURFACE,14,true));FrameLayout minus=icon("minus",t("Decrease quantity","تقليل الكمية","Diminuer la quantité"),()->{if(quantity[0]>1){quantity[0]--;counter.setText(""+quantity[0]);update.run();}},NativeDesign.SURFACE,GREEN);stepper.addView(minus,new LinearLayout.LayoutParams(dp(44),dp(46)));stepper.addView(counter,new LinearLayout.LayoutParams(dp(40),dp(46)));stepper.addView(icon("plus",t("Increase quantity","زيادة الكمية","Augmenter la quantité"),()->{if(quantity[0]<99){quantity[0]++;counter.setText(""+quantity[0]);update.run();}},NativeDesign.SURFACE,GREEN),new LinearLayout.LayoutParams(dp(44),dp(46)));q.addView(stepper);c.addView(q);
        String desc=localized(p,"description","");if(!desc.isEmpty()){LinearLayout about=card(body);heading(about,t("About this product","عن المنتج","À propos du produit"));note(about,desc);}
        for(String key:new String[]{"ingredients","storage"}){
            String copy=localized(p,key,"");
            if(!copy.trim().isEmpty()){
                String infoTitle=key.equals("ingredients")?t("Ingredients","المكونات","Ingrédients"):t("Storage","طريقة الحفظ","Conservation");
                expandableProductInfo(infoTitle,copy);
            }
        }
        JSONArray recipes=recipeData();
        for(int i=0;i<recipes.length();i++){
            JSONObject recipe=recipes.optJSONObject(i);if(recipe==null)continue;
            JSONArray ingredients=arr(recipe,"ingredients");boolean matches=false;
            for(int k=0;k<ingredients.length();k++){
                JSONArray entry=ingredients.optJSONArray(k);
                if(entry!=null&&id.equals(entry.optString(2))){matches=true;break;}
            }
            if(matches){
                LinearLayout inspiration=card(body);heading(inspiration,t("Cook with this","وصفة بهذا المنتج","Idée recette"));
                addButton(inspiration,localized(recipe,"title",recipe.optString("id")),()->openRoute("/recipes/"+recipe.optString("id")),false);break;
            }
        }
        storefront.related(body,p);footer.addView(add,new LinearLayout.LayoutParams(-1,-2));update.run();
    }
    private void expandableProductInfo(String title,String copy){
        LinearLayout box=card(body),header=row(),contents=col();
        TextView caption=label(title,17,INK,true);header.addView(caption,new LinearLayout.LayoutParams(0,-2,1));
        NativeDesign.Icon chevron=new NativeDesign.Icon(this,"down",GREEN);header.addView(chevron,new LinearLayout.LayoutParams(dp(24),dp(24)));
        header.setMinimumHeight(dp(48));header.setContentDescription(title);
        paragraphs(contents,copy);contents.setVisibility(View.GONE);
        NativeDesign.action(header,title,()->{
            boolean show=contents.getVisibility()!=View.VISIBLE;contents.setVisibility(show?View.VISIBLE:View.GONE);chevron.setRotation(show?180:0);header.setSelected(show);
        },PAPER,12,0);
        box.addView(header);box.addView(contents);
    }
    private JSONObject basketDelivery;
    private LinearLayout basketMeter;
    private void deliveryMeter(LinearLayout box,long eligible,long goal){
        box.removeAllViews();
        box.setVisibility(goal>0?View.VISIBLE:View.GONE);
        if(goal<=0)return;
        long remaining=Math.max(0,goal-eligible);
        int percent=remaining==0?100:(int)Math.max(0,Math.min(99,Math.floor(100.0*eligible/goal)));
        box.setBackground(shape(NativeDesign.SOFT,18,true));pad(box,14,12,14,12);
        LinearLayout line=row();
        line.addView(new NativeDesign.Icon(this,"truck",GREEN),new LinearLayout.LayoutParams(dp(26),dp(26)));
        String message=remaining==0?t("Free delivery unlocked","التوصيل مجاني","Livraison offerte"):
            t("Only ","تبقّى ","Encore ")+money(remaining)+t(" to free delivery"," للتوصيل المجاني"," pour la livraison offerte");
        TextView title=label(message,15,GREEN,true);pad(title,9,0,8,0);
        line.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        TextView pill=label(percent+"%",15,GREEN,true);pill.setTextDirection(View.TEXT_DIRECTION_LTR);
        pill.setBackground(shape(Color.WHITE,18,false));pad(pill,10,5,10,5);line.addView(pill);
        box.addView(line);gap(box,8);
        LinearLayout track=row();track.setWeightSum(100f);track.setBackground(shape(0xffd5e1cc,5,false));
        track.setClipToOutline(true);
        View fill=new View(this);fill.setBackground(NativeDesign.wash(this,0xff708b3c,GREEN,5));
        track.addView(fill,new LinearLayout.LayoutParams(0,-1,percent));
        box.addView(track,new LinearLayout.LayoutParams(-1,dp(8)));gap(box,6);
        box.addView(label(t("Free delivery from ","توصيل مجاني ابتداءً من ","Livraison offerte dès ")+money(goal),13,MUTED,false));
    }
    private void refreshBasketMeter(){
        if(basketMeter==null||basketDelivery==null)return;
        long goal=basketDelivery.optBoolean("enabled",true)&&basketDelivery.optBoolean("freeEnabled",true)?
            configCents(basketDelivery,"freeAbove","freeAbove",basketDelivery,"freeAbove",0):0;
        deliveryMeter(basketMeter,subtotal(),goal);
    }
    private void basketScreen(){
        String title=t("Basket","سلتك","Votre panier");if(basket.isEmpty()){screen(title);gap(body,32);LinearLayout c=card(body);c.setGravity(Gravity.CENTER_HORIZONTAL);pad(c,20,25,20,24);FrameLayout holder=new FrameLayout(this);holder.setBackground(shape(NativeDesign.SOFT,35,false));holder.addView(new NativeDesign.Icon(this,"bag",GREEN),new FrameLayout.LayoutParams(dp(35),dp(35),Gravity.CENTER));c.addView(holder,new LinearLayout.LayoutParams(dp(72),dp(72)));gap(c,15);TextView h=label(t("Basket is empty","سلتك فارغة","Votre panier est vide"),21,INK,true);h.setGravity(Gravity.CENTER);c.addView(h);gap(c,5);TextView n=label(t("Discover the pantry and add the products you love.","اكتشف المونة وأضف المنتجات التي تحبّها.","Découvrez la boutique et ajoutez vos produits favoris."),14,MUTED,false);n.setGravity(Gravity.CENTER);c.addView(n);gap(c,17);c.addView(goldButton(t("Start shopping","ابدأ التسوّق","Commencer les achats"),()->openRoute("/shop")),new LinearLayout.LayoutParams(-1,-2));return;}
        basketDelivery=null;basketMeter=null;
        loading(title);work(()->currentCatalogue(true),rows->{
            renderBasket(rows);
            work(()->object(client().rpc("zwm_checkout","config",j(),false),"delivery"),
                rates->{basketDelivery=rates;refreshBasketMeter();},ignored->{});
        },e->renderBasket(new LinkedHashMap<>(catalogue),false));
    }
    private void sizeEditor(LinearLayout parent,Line line,JSONObject p,Map<String,JSONObject> data){
        if(!safeProduct(p))return;
        ArrayList<String> names=new ArrayList<>();ArrayList<JSONObject> variants=new ArrayList<>();
        JSONArray rows=arr(p,"variants");int checked=-1;
        for(int i=0;i<rows.length();i++){
            JSONObject row=rows.optJSONObject(i);
            if(cents(row)<=0||row.optString("id").isEmpty())continue;
            if(line.variant.equals(row.optString("id")))checked=variants.size();
            names.add(size(row)+" · "+money(cents(row)));variants.add(row);
        }
        if(names.isEmpty()||names.size()==1&&checked==0)return;
        int current=checked;
        addButton(parent,t("Change size","تغيير الحجم","Changer le format"),()->new ShopSheet(this,language)
            .heading(pn(p)).setNegativeButton(android.R.string.cancel,null)
            .setSingleChoiceItems(names.toArray(new String[0]),current,(dialog,index)->{
                dialog.dismiss();if(index==current)return;
                JSONObject next=variants.get(index);
                Line replacement=new Line(line.product,next.optString("id"),line.qty,cents(next));
                Line existing=basket.get(replacement.key());if(existing!=null)replacement.qty+=existing.qty;
                if(replacement.qty>99){error(t("Maximum quantity is 99.","الكمية القصوى 99.","Quantité maximale : 99."));return;}
                basket.remove(line.key());basket.put(replacement.key(),replacement);saveBasket();
                storefront.choose(line.product,replacement.variant);renderBasket(data,true);
            }).show(),false);
    }
    private void renderBasket(Map<String,JSONObject> data){renderBasket(data,true);}
    private void renderBasket(Map<String,JSONObject> data,boolean verified){
        int position=pageScroll==null?0:pageScroll.getScrollY();if(basket.isEmpty()){basketScreen();return;}
        screen(t("Basket","سلتك","Votre panier"));shoppingSteps(0);long total=0;boolean all=verified,changed=false;
        LinearLayout top=row();TextView count=label(basketCount()==1?t("1 item","منتج واحد","1 article"):basketCount()+" "+t("items","منتجات","articles"),19,INK,true);top.addView(count,new LinearLayout.LayoutParams(0,-2,1));TextView more=button(t("Keep shopping","تابع التسوّق","Continuer les achats"),()->openRoute("/shop"),false);more.setTextSize(12);pad(more,9,6,9,6);more.setMaxWidth(dp(154));top.addView(more,new LinearLayout.LayoutParams(-2,-2));body.addView(top);gap(body,10);
        if(!verified){LinearLayout warning=card(body);heading(warning,t("You're offline","لا يوجد اتصال","Vous êtes hors ligne"));note(warning,t("Your saved basket is safe. Reconnect to verify current prices and availability before checkout.","سلتك محفوظة. اتصل بالإنترنت للتحقق من الأسعار والتوفر قبل إتمام الطلب.","Votre panier est conservé. Reconnectez-vous pour vérifier les prix et la disponibilité avant la commande."));addButton(warning,t("Check connection","تحقّق من الاتصال","Réessayer"),this::basketScreen,false);}
        for(Line l:new ArrayList<>(basket.values())){
            JSONObject p=data.get(l.product),v=variant(p,l.variant);long price=verified?cents(v):l.lastCents;LinearLayout c=card(body),r=row();pad(c,12,12,12,12);ImageView img=picture(l.product,83,l.variant);img.setBackground(shape(NativeDesign.SURFACE,14,false));img.setOnClickListener(w->openRoute("/product/"+l.product));r.addView(img,new LinearLayout.LayoutParams(dp(83),dp(88)));LinearLayout desc=col();pad(desc,11,0,4,0);
            String name=p==null?storefront.productName(l.product):pn(p);TextView title=label(name,16,INK,true);title.setMaxLines(3);title.setEllipsize(android.text.TextUtils.TruncateAt.END);desc.addView(title);
            if(verified&&(v==null||price<0)){all=false;note(desc,t("Unavailable. Choose another size or remove.","غير متاح. اختر حجماً آخر أو احذف المنتج.","Indisponible. Choisissez un autre format ou retirez-le."));}else{String size=v==null?t("Saved size","الحجم المحفوظ","Format enregistré"):size(v);desc.addView(label(size+(price>0?" · "+money(price):""),13,MUTED,false));if(price>0){desc.addView(label(money(price*l.qty),19,GREEN,true));total+=price*l.qty;}if(verified&&l.lastCents!=price){changed=true;l.lastCents=price;}}
            r.addView(desc,new LinearLayout.LayoutParams(0,-2,1));FrameLayout remove=icon("trash",t("Remove ","حذف ","Retirer ")+name,()->removeWithUndo(l,data,verified),PAPER,MUTED);r.addView(remove,new LinearLayout.LayoutParams(dp(44),dp(44)));c.addView(r);if(verified)sizeEditor(c,l,p,data);gap(c,10);
            LinearLayout bottom=row();TextView qtyLabel=label(t("Quantity","الكمية","Quantité"),13,MUTED,false);bottom.addView(qtyLabel,new LinearLayout.LayoutParams(0,-2,1));LinearLayout step=row();step.setBackground(shape(NativeDesign.SURFACE,13,true));FrameLayout minus=icon("minus",t("Decrease quantity","تقليل الكمية","Diminuer la quantité"),()->{if(l.qty>1){l.qty--;saveBasket();renderBasket(data,verified);}},NativeDesign.SURFACE,GREEN);step.addView(minus,new LinearLayout.LayoutParams(dp(44),dp(44)));minus.setEnabled(l.qty>1);minus.setAlpha(l.qty>1?1f:.45f);
            TextView n=label(""+l.qty,17,INK,true);n.setGravity(Gravity.CENTER);step.addView(n,new LinearLayout.LayoutParams(dp(38),dp(44)));FrameLayout plus=icon("plus",t("Increase quantity","زيادة الكمية","Augmenter la quantité"),()->{if(l.qty<99&&verified&&v!=null){l.qty++;saveBasket();renderBasket(data,verified);}},NativeDesign.SURFACE,GREEN);step.addView(plus,new LinearLayout.LayoutParams(dp(44),dp(44)));plus.setEnabled(l.qty<99&&verified&&v!=null);plus.setAlpha(plus.isEnabled()?1f:.45f);bottom.addView(step);c.addView(bottom);
        }
        saveBasket();if(changed){LinearLayout warning=card(body);note(warning,t("Prices have been refreshed. Review your basket.","تم تحديث الأسعار. راجع سلتك.","Les prix ont été actualisés. Vérifiez votre panier."));}
        basketMeter=null;
        if(all){
            basketMeter=col();basketMeter.setVisibility(View.GONE);
            body.addView(basketMeter,new LinearLayout.LayoutParams(-1,-2));refreshBasketMeter();
        }
        LinearLayout summary=row();summary.setBackground(shape(NativeDesign.DEEP,16,false));pad(summary,15,10,15,10);
        summary.addView(label(verified?t("Subtotal","المجموع الفرعي","Sous-total"):t("Saved subtotal","المجموع المحفوظ","Sous-total enregistré"),15,PAPER,true),new LinearLayout.LayoutParams(0,-2,1));
        summary.addView(label(money(total),22,NativeDesign.GOLD,true));footer.addView(summary);
        gap(footer,8);
        if(verified)note(body,t("When applicable, delivery is estimated at $4–$6; confirmed before dispatch.","عند تطبيق رسوم التوصيل، تُقدّر بـ ٤–٦ دولارات وتؤكّد قبل الإرسال.","Si applicable, livraison estimée entre 4 et 6 $, confirmée avant l’expédition."));
        if(!verified)note(footer,t("Prices need verification.","الأسعار بحاجة إلى التحقق.","Les prix doivent être vérifiés."));
        TextView checkout=goldButton(t("Continue to checkout","متابعة الطلب","Passer la commande"),()->openRoute("/checkout"));checkout.setEnabled(all);checkout.setAlpha(all?1f:.45f);footer.addView(checkout,new LinearLayout.LayoutParams(-1,-2));
        ScrollView now=pageScroll;now.post(()->now.scrollTo(0,position));
    }

    private static final class CheckoutData {
        final JSONObject config,pending,account;final JSONArray addresses;final Map<String,JSONObject> products;
        CheckoutData(JSONObject c,JSONObject p,Map<String,JSONObject> rows,JSONObject d,JSONArray a){config=c;pending=p;products=rows;account=d;addresses=a;}
    }
    private static String normalizedArea(String s){
        return java.text.Normalizer.normalize(s,java.text.Normalizer.Form.NFD).toLowerCase(Locale.ROOT)
            .replaceAll("[\\p{M}ـ]","").replaceAll("[^a-z0-9\\u0600-\\u06ff]+"," ").trim();
    }
    private static final class Town{
        final JSONObject data;final String en,ar,display,terms;
        Town(JSONObject a,boolean arabic){
            data=a;en=normalizedArea(a.optString("en"));ar=normalizedArea(a.optString("ar"));
            display=a.optString(arabic?"ar":"en")+" · "+a.optString(arabic?"districtAr":"districtEn")+" · "+a.optString(arabic?"governorateAr":"governorateEn");
            terms=normalizedArea(display+" "+a.optString("en")+" "+a.optString("ar")+" "+a.optString("districtEn")+" "+a.optString("districtAr"));
        }
    }
    private List<Town> towns=Collections.emptyList();
    private String townLang="";
    private void loadTowns(String lang)throws Exception{
        if(lang.equals(townLang))return;
        ArrayList<Town> result=new ArrayList<>();
        try(InputStream in=getAssets().open("native/areas.json")){
            JSONArray a=new JSONArray(NativeCatalogueSync.read(in));
            for(int i=0;i<a.length();i++)result.add(new Town(a.getJSONObject(i),lang.equals("ar")));
        }
        towns=result;townLang=lang;
    }
    private int deliveryZone(List<JSONObject> zones,String key,Town town){
        Set<String> values=new HashSet<>();if(!key.isEmpty())values.add(key);
        if(town!=null)for(String field:new String[]{"id","en","ar","districtEn","districtAr","governorateEn","governorateAr"}){
            String v=normalizedArea(town.data.optString(field));if(!v.isEmpty())values.add(v);
        }
        for(int i=0;i<zones.size();i++)for(String field:new String[]{"id","area","name_en","name_ar"})
            if(values.contains(normalizedArea(zones.get(i).optString(field))))return i;
        return -1;
    }
    private Runnable saveDraft;
    private void flushDraft(){
        Runnable save=saveDraft;
        if(save!=null){root.removeCallbacks(save);save.run();}
    }
    private void leaveForm(){flushDraft();saveDraft=null;}
    @Override protected void onPause(){finishEntrance();flushDraft();super.onPause();}
    private void checkout(){
        String title=t("Checkout","إتمام الطلب","Commande");loading(title);
        work(()->{NativeApi a=client();JSONObject pending=a.readSecure("pending_order");if(pending!=null)return new CheckoutData(j(),pending,new LinkedHashMap<>(),j(),new JSONArray());JSONObject d=a.signed()?a.rpc("mouneh_api","dashboard",j(),true):j();if(d.optBoolean("needsJoin"))return new CheckoutData(j(),null,new LinkedHashMap<>(),d,new JSONArray());JSONArray ad=new JSONArray();if(d.optJSONObject("member")!=null)ad=arr(a.rpc("mouneh_addresses","list",j(),true),"result");loadTowns(language);JSONObject config=a.rpc("zwm_checkout","config",j(),false);
            try{config.put("pointsConfig",object(a.rpc("mouneh_api","public",j(),false),"config"));}catch(Exception ignored){}
            try{
                JSONObject draft=a.readSecure("checkout_draft");
                if(draft!=null&&a.userId().equals(draft.optString("owner"))&&System.currentTimeMillis()-draft.optLong("at")<7L*86400000L)
                    config.put("localDraft",draft);
            }catch(Exception ignored){}
            return new CheckoutData(config,null,currentCatalogue(true),d,ad);},
            d->{if(d.pending!=null){pendingScreen(d.pending);return;}if(d.account.optBoolean("needsJoin")){setup();return;}checkoutForm(d);},e->failed(title,e,this::checkout));
    }
    private final String[] countryCodes=("AD AE AF AG AI AL AM AO AQ AR AS AT AU AW AZ BA BB BD BE BF BG BH BI BJ BL BM BN BO BQ BR BS BT BV BW BY BZ CA CC CD CF CG CH CI CK CL CM CN CO CR CU CV CW CX CY CZ DE DJ DK DM DO DZ EC EE EG EH ER ES ET FI FJ FK FM FO FR GA GB GD GE GF GG GH GI GL GM GN GP GQ GR GS GT GU GW GY HK HM HN HR HT HU ID IE IM IN IO IQ IR IS IT JE JM JO JP KE KG KH KI KM KN KP KR KW KY KZ LA LC LI LK LR LS LT LU LV LY MA MC MD ME MF MG MH MK ML MM MN MO MP MQ MR MS MT MU MV MW MX MY MZ NA NC NE NF NG NI NL NO NP NR NU NZ OM PA PE PF PG PH PK PL PM PN PR PS PT PW PY QA RE RO RS RU RW SA SB SC SD SE SG SH SI SJ SK SL SM SN SO SR SS ST SV SX SY SZ TC TD TF TG TH TJ TK TL TM TN TO TR TT TV TW TZ UA UG UM US UY UZ VA VC VE VG VI VN VU WF WS YE YT ZA ZM ZW").split(" ");
    private void countries(TextView target,String[] selection){
        LinearLayout panel=col();pad(panel,14,8,14,5);EditText search=field(panel,t("Search countries","ابحث عن دولة","Rechercher un pays"),"",InputType.TYPE_CLASS_TEXT);ListView list=new ListView(this);panel.addView(list,new LinearLayout.LayoutParams(-1,dp(300)));
        ArrayList<String> codes=new ArrayList<>(Arrays.asList(countryCodes));Locale loc=new Locale(language);
        codes.sort((a,b)->java.text.Collator.getInstance(loc).compare(new Locale("",a).getDisplayCountry(loc),new Locale("",b).getDisplayCountry(loc)));
        ArrayList<String> visible=new ArrayList<>(),names=new ArrayList<>();ArrayAdapter<String> adapter=new ArrayAdapter<>(this,android.R.layout.simple_list_item_1,names);list.setAdapter(adapter);
        Runnable filter=()->{String q=val(search).toLowerCase(Locale.ROOT);visible.clear();names.clear();for(String code:codes){String name=new Locale("",code).getDisplayCountry(loc);if((name+" "+new Locale("",code).getDisplayCountry(Locale.ENGLISH)+" "+code+" "+new Locale("",code).getDisplayCountry(new Locale("ar"))+" "+new Locale("",code).getDisplayCountry(Locale.FRENCH)).toLowerCase(Locale.ROOT).contains(q)){visible.add(code);names.add(name);}}adapter.notifyDataSetChanged();};
        search.addTextChangedListener(new android.text.TextWatcher(){public void beforeTextChanged(CharSequence s,int st,int c,int a){}public void onTextChanged(CharSequence s,int st,int before,int count){filter.run();}public void afterTextChanged(android.text.Editable e){}});filter.run();
        ShopSheet dialog=new ShopSheet(this,language).heading(t("Choose country","اختر الدولة","Choisir un pays")).setView(panel).setNegativeButton(android.R.string.cancel,null);
        list.setOnItemClickListener((parent,v,pos,id)->{selection[0]=visible.get(pos);target.setText(names.get(pos));dialog.dismiss();});dialog.show();
    }
    private long configCents(JSONObject zone,String a,String b,JSONObject global,String g,long def){
        double n=zone.optDouble(a,zone.optDouble(b,global.optDouble(g,def/100.0)));
        return Double.isFinite(n)&&n>=0?Math.round(n*100):def;
    }
    private Spinner options(LinearLayout parent,String title,String... labels){
        parent.addView(label(title,14,INK,true));
        Spinner picker=choiceField();picker.setPrompt(title);styleSpinner(picker);picker.setAdapter(selectAdapter(Arrays.asList(labels)));
        parent.addView(picker,new LinearLayout.LayoutParams(-1,-2));gap(parent,9);return picker;
    }
    private CheckBox toggle(LinearLayout parent,String title){
        CheckBox box=new CheckBox(this);NativeDesign.style(box,false,language.equals("ar"));
        box.setText(title);box.setTextColor(INK);box.setMinHeight(dp(50));box.setButtonTintList(ColorStateList.valueOf(GREEN));parent.addView(box);return box;
    }
    // Only retained for the explicit basket edit round trip. Never store contact data on disk.
    private String[] editFields;
    private int[] editOptions;
    private void dropEdit(){editFields=null;editOptions=null;}
    private void shoppingSteps(int active){shoppingSteps(body,active);}
    private void shoppingSteps(LinearLayout parent,int active){
        if(getResources().getConfiguration().screenHeightDp<600)return;
        LinearLayout steps=row();
        String[] titles={t("Basket","السلة","Panier"),t("Details","التفاصيل","Détails"),t("Review","المراجعة","Résumé")};
        for(int i=0;i<3;i++){
            LinearLayout step=col();
            TextView caption=label((i<active?"✓ ":("0"+(i+1)+"  "))+titles[i],12,i==active?GREEN:MUTED,i==active);
            caption.setGravity(Gravity.CENTER);step.addView(caption);gap(step,7);
            View line=new View(this);line.setBackground(shape(i<=active?GREEN:LINE,3,false));
            step.addView(line,new LinearLayout.LayoutParams(-1,dp(3)));
            LinearLayout.LayoutParams cell=new LinearLayout.LayoutParams(0,-2,1);cell.setMarginEnd(dp(4));steps.addView(step,cell);
        }
        parent.addView(steps);gap(parent,16);
    }
    private void confirmCheckout(String title,LinearLayout details,String positive,Runnable submit){
        Dialog dialog=new Dialog(this);dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout panel=col();panel.setBackground(shape(CREAM,22,false));pad(panel,14,14,14,12);
        panel.setLayoutDirection(language.equals("ar")?View.LAYOUT_DIRECTION_RTL:View.LAYOUT_DIRECTION_LTR);
        boolean compact=inlineFooter();
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(false);
        if(compact){
            heading(panel,title);panel.addView(details,new LinearLayout.LayoutParams(-1,-2));
        }else{
            heading(panel,title);scroll.addView(details,new ScrollView.LayoutParams(-1,-2));
            panel.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        }
        gap(panel,8);panel.addView(goldButton(positive,()->{dialog.dismiss();submit.run();}));
        gap(panel,7);panel.addView(button(t("Edit details","تعديل التفاصيل","Modifier les détails"),dialog::dismiss,false));
        hideKeyboard();if(compact){ScrollView outer=new ScrollView(this);outer.addView(panel,new ScrollView.LayoutParams(-1,-2));dialog.setContentView(outer);}else dialog.setContentView(panel);
        dialog.show();Window w=dialog.getWindow();
        if(w!=null){w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
            w.setLayout(Math.min(dp(500),getResources().getDisplayMetrics().widthPixels-dp(26)),(int)(getResources().getDisplayMetrics().heightPixels*.84f));}
    }
    private LinearLayout reviewSection(LinearLayout parent,String title){
        LinearLayout section=col();section.setBackground(shape(PAPER,16,true));pad(section,13,12,13,12);
        TextView h=label(title,14,GREEN,true);section.addView(h);gap(section,8);parent.addView(section,new LinearLayout.LayoutParams(-1,-2));gap(parent,8);return section;
    }
    private void reviewValue(LinearLayout target,String value){
        if(value==null||value.trim().isEmpty())return;
        TextView text=label(value,15,INK,false);text.setLineSpacing(dp(2),1);target.addView(text);gap(target,3);
    }
    private void reviewItem(LinearLayout section,String name,String variant,int qty,long price){
        LinearLayout r=row();r.setGravity(Gravity.TOP);LinearLayout copy=col();
        copy.addView(label(name,15,INK,true));gap(copy,3);
        copy.addView(label(variant+" × "+qty,13,MUTED,false));r.addView(copy,new LinearLayout.LayoutParams(0,-2,1));
        TextView value=label(money(price),15,GREEN,true);value.setGravity(Gravity.END);pad(value,10,0,0,0);
        if(getResources().getConfiguration().fontScale>1.3f || getResources().getConfiguration().screenWidthDp<320 || value.getPaint().measureText(value.getText().toString())>dp(getResources().getConfiguration().screenWidthDp-100)*.42f){
            r.removeView(copy); // attach in vertical order on compact screens
            section.addView(copy,new LinearLayout.LayoutParams(-1,-2));section.addView(value,new LinearLayout.LayoutParams(-1,-2));
        }else{r.addView(value,new LinearLayout.LayoutParams(-2,-2));section.addView(r);}
        gap(section,9);
    }
    private void checkoutForm(CheckoutData data){
        long sum=0;JSONArray lines=new JSONArray(),shippingLines=new JSONArray();
        if(basket.isEmpty()){basketScreen();return;}
        for(Line l:basket.values()){
            JSONObject p=data.products.get(l.product),v=variant(p,l.variant);long c=cents(v);
            if(c<=0||c!=l.lastCents){screen(t("Checkout","إتمام الطلب","Commande"));note(body,t("Your basket has changed. Review current prices and availability before continuing.","تغيّرت سلتك. راجع الأسعار والتوفر قبل المتابعة.","Votre panier a changé. Vérifiez les prix et la disponibilité."));addButton(body,t("Review basket","راجع السلة","Vérifier le panier"),()->openRoute("/basket"),true);return;}
            sum+=c*l.qty;lines.put(j("product_id",l.product,"variant_id",l.variant,"qty",l.qty,"unit_price",c/100.0,"subtotal",c*l.qty/100.0));shippingLines.put(j("product_id",l.product,"variant_id",l.variant,"name",p.optString("nameEn"),"size",v.optString("sizeEn"),"quantity",l.qty,"unit_price",c/100.0));
        }
        final long subtotal=sum;
        screen(t("Checkout","إتمام الطلب","Commande"));shoppingSteps(1);
        LinearLayout reviewItems=card(body);heading(reviewItems,t("Order","الطلب","Commande"));
        for(Line line:basket.values()){
            JSONObject item=data.products.get(line.product);
            LinearLayout itemRow=row();itemRow.addView(picture(line.product,64,line.variant),new LinearLayout.LayoutParams(dp(64),dp(64)));
            TextView description=label(pn(item)+"\n"+size(variant(item,line.variant))+" × "+line.qty+"   ·   "+money(line.lastCents*line.qty),14,INK,true);
            pad(description,10,6,10,6);itemRow.addView(description,new LinearLayout.LayoutParams(0,-2,1));reviewItems.addView(itemRow);gap(reviewItems,6);
        }
        LinearLayout contact=card(body);heading(contact,t("Contact","التواصل","Contact"));JSONObject member=object(data.account,"member");EditText name=field(contact,t("Full name","الاسم الكامل","Nom complet"),member.optString("name"),InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_CAP_WORDS),phone=field(contact,t("WhatsApp phone (+ country code)","واتساب (+رمز الدولة)","WhatsApp (+ indicatif)"),member.optString("phone"),InputType.TYPE_CLASS_PHONE),email=field(contact,t("Email (optional)","البريد الإلكتروني (اختياري)","E-mail (facultatif)"),api!=null?api.email():"",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        LinearLayout delivery=card(body);heading(delivery,t("Delivery","التوصيل","Livraison"));
        CheckBox overseas=new CheckBox(this);NativeDesign.style(overseas,false,language.equals("ar"));overseas.setText(t("Ship outside Lebanon","شحن خارج لبنان","Livraison hors du Liban"));overseas.setTextColor(INK);overseas.setButtonTintList(ColorStateList.valueOf(GREEN));delivery.addView(overseas);
        LinearLayout international=col(),local=col();delivery.addView(international);delivery.addView(local);international.setVisibility(View.GONE);
        final String[] country={""};TextView countryPick=button(t("Choose country","اختر الدولة","Choisir un pays"),()->{},false);countryPick.setOnClickListener(v->countries(countryPick,country));international.addView(countryPick);gap(international,8);note(international,t("We will contact you to discuss shipping cost and arrangements. No payment is collected now.","سنتواصل معك لمناقشة تكلفة الشحن والترتيبات. لن يتم الدفع الآن.","Nous vous contacterons pour discuter des frais et des modalités. Aucun paiement maintenant."));
        JSONObject settings=object(data.config,"delivery");JSONArray zones=arr(settings,"zones");ArrayList<JSONObject> active=new ArrayList<>();ArrayList<String> zoneLabels=new ArrayList<>();zoneLabels.add(t("Select delivery zone","اختر منطقة التوصيل","Choisir la zone de livraison"));
        for(int i=0;i<zones.length();i++){JSONObject z=zones.optJSONObject(i);if(z!=null&&z.optBoolean("active",true)){active.add(z);zoneLabels.add(z.optString(language.equals("ar")?"name_ar":language.equals("fr")?"name_fr":"name_en",z.optString("name_en",z.optString("area"))));}}
        int[] deliveryIndex={-1};Town[] selectedTown={null};
        EditText area=field(local,t("City / village","المدينة / القرية","Ville / village"),"",InputType.TYPE_CLASS_TEXT),street=field(local,t("Street / neighbourhood","الشارع / الحي","Rue / quartier"),"",InputType.TYPE_CLASS_TEXT),building=field(local,t("Building or residence","المبنى أو السكن","Bâtiment ou résidence"),"",InputType.TYPE_CLASS_TEXT),floor=field(local,t("Floor / apartment (optional)","الطابق / الشقة (اختياري)","Étage / appartement (facultatif)"),"",InputType.TYPE_CLASS_TEXT);
        LinearLayout matches=col();TextView place=label("",13,GREEN,true);
        int afterArea=local.indexOfChild(area)+1;local.addView(matches,afterArea);local.addView(place,afterArea+1);
        place.setVisibility(View.GONE);
        EditText landmark=field(local,t("Landmark (optional)","معلم قريب (اختياري)","Point de repère (facultatif)"),"",InputType.TYPE_CLASS_TEXT);
        EditText instructions=field(local,t("Delivery instructions","تعليمات التوصيل","Instructions de livraison"),"",InputType.TYPE_CLASS_TEXT);
        CheckBox remember=toggle(local,t("Save this address to my account","احفظ هذا العنوان في حسابي","Enregistrer cette adresse"));
        remember.setVisibility(data.account.optJSONObject("member")==null?View.GONE:View.VISIBLE);
        CheckBox gift=toggle(local,t("Send this basket as a gift","أرسل هذه السلّة كهدية","Offrir ce panier"));
        LinearLayout details=col();local.addView(details);details.setVisibility(View.GONE);
        gift.setOnCheckedChangeListener((button,on)->details.setVisibility(on?View.VISIBLE:View.GONE));
        EditText recipient=field(details,t("Recipient name","اسم المستلم","Nom du destinataire"),"",InputType.TYPE_CLASS_TEXT);
        EditText recipientPhone=field(details,t("Recipient phone","هاتف المستلم","Téléphone du destinataire"),"",InputType.TYPE_CLASS_PHONE);
        Spinner occasion=options(details,t("Occasion","المناسبة","Occasion"),t("Birthday","عيد ميلاد","Anniversaire"),t("Thank you","شكر","Merci"),t("Visit / hosting","زيارة / ضيافة","Invitation"),t("Holiday","مناسبة أو عيد","Fête"),t("Just because","من دون مناسبة","Pour le plaisir"),t("Other","أخرى","Autre"));
        Spinner packing=options(details,t("Packaging","التغليف","Emballage"),t("Classic pantry gift","هدية مونة كلاسيكية","Coffret classique"),t("Celebration gift","تغليف احتفالي","Coffret festif"),t("Custom arrangement","تنسيق مخصص","Sur mesure"));
        Spinner theme=options(details,t("Card theme","تصميم البطاقة","Thème"),t("Olive green","أخضر زيتوني","Vert olive"),t("Natural linen","كتان طبيعي","Lin naturel"),t("Warm gold","ذهبي دافئ","Or chaud"));
        Spinner cardLang=options(details,t("Card language","لغة البطاقة","Langue de la carte"),"English","العربية","English + العربية");
        EditText message=field(details,t("Gift message","رسالة الهدية","Message cadeau"),"",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE);message.setSingleLine(false);message.setMaxLines(5);
        CheckBox hidePrices=toggle(details,t("Hide prices","إخفاء الأسعار","Masquer les prix"));hidePrices.setChecked(true);
        TextView preview=label("",17,GREEN,true);
        preview.setGravity(Gravity.CENTER);pad(preview,16,20,16,20);
        details.addView(preview,new LinearLayout.LayoutParams(-1,-2));
        Runnable paintCard=()->{
            int i=theme.getSelectedItemPosition();
            preview.setBackgroundColor(i==2?0xffffe4a5:i==1?0xfff5ebdd:0xffe1edda);
            preview.setText("Zayt w Mouneh\n"+val(recipient)+"\n"+val(message));
        };
        android.text.TextWatcher giftWatcher=new android.text.TextWatcher(){
            public void beforeTextChanged(CharSequence s,int a,int b,int c){}
            public void onTextChanged(CharSequence s,int a,int b,int c){paintCard.run();}
            public void afterTextChanged(android.text.Editable e){}
        };
        recipient.addTextChangedListener(giftWatcher);message.addTextChangedListener(giftWatcher);
        theme.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
            public void onItemSelected(AdapterView<?> p,View v,int i,long id){paintCard.run();}
            public void onNothingSelected(AdapterView<?> p){}
        });paintCard.run();
        if(data.addresses.length()>0){ArrayList<String> names=new ArrayList<>();names.add(t("Use a saved address (optional)","استخدم عنواناً محفوظاً (اختياري)","Utiliser une adresse enregistrée (facultatif)"));for(int i=0;i<data.addresses.length();i++)names.add(data.addresses.optJSONObject(i).optString("label"));Spinner savedAddr=choiceField();styleSpinner(savedAddr);savedAddr.setAdapter(selectAdapter(names));local.addView(savedAddr,0,new LinearLayout.LayoutParams(-1,-2));savedAddr.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){public void onNothingSelected(AdapterView<?> p){}public void onItemSelected(AdapterView<?> p,View v,int pos,long id){remember.setChecked(false);remember.setEnabled(pos==0);if(pos==0)return;JSONObject x=data.addresses.optJSONObject(pos-1);if(x==null)return;area.setText(x.optString("area"));street.setText(x.optString("street",x.optString("address")));building.setText(x.optString("building"));floor.setText(x.optString("floor_apartment"));landmark.setText(x.optString("landmark"));instructions.setText(x.optString("delivery_notes"));}});}
        JSONObject pointsConfig=data.config.optJSONObject("pointsConfig");
        TextView earning=label("",14,GREEN,true);
        if(pointsConfig!=null&&pointsConfig.has("base_rate")){
            String tier=member.optString("tier");double rate=pointsConfig.optDouble("base_rate",0);
            long estimatePoints=(long)Math.floor(subtotal/100.0*rate*("golden".equals(tier)?1.5:"olive".equals(tier)?1.25:1));
            if(estimatePoints>0){
                boolean linked=data.account.optJSONObject("member")!=null;
                earning.setText(linked?t("Balance: ","الرصيد: ","Solde : ")+member.optInt("balance")+" · "+t("About ","حوالي ","Environ ")+estimatePoints+t(" points after delivery"," نقطة بعد التسليم"," points après livraison"):
                    t("Sign in before checkout to earn about ","سجّل الدخول قبل الطلب لكسب نحو ","Connectez-vous avant de commander pour gagner environ ")+estimatePoints+t(" Mouneh Points"," نقطة مونة"," points Mouneh"));
                pad(earning,14,12,14,12);earning.setBackground(shape(NativeDesign.SOFT,16,false));body.addView(earning);gap(body,9);
            }
        }
        LinearLayout voucher=card(body);heading(voucher,t("Voucher","القسيمة","Bon"));ArrayList<JSONObject> voucherItems=new ArrayList<>();ArrayList<String> voucherLabels=new ArrayList<>();voucherLabels.add(t("No voucher","بدون قسيمة","Aucun bon"));JSONArray w=arr(data.account,"wallet");for(int i=0;i<w.length();i++){JSONObject item=w.optJSONObject(i);if(item!=null&&"available".equals(item.optString("status"))&&subtotal>=Math.round(item.optDouble("minimum",0)*100)){voucherItems.add(item);voucherLabels.add(money(Math.round(item.optDouble("value",0)*100))+" "+t("discount","خصم","de réduction"));}}Spinner voucherPicker=choiceField();styleSpinner(voucherPicker);voucherPicker.setAdapter(selectAdapter(voucherLabels));voucher.addView(voucherPicker,new LinearLayout.LayoutParams(-1,-2));voucher.setVisibility(voucherItems.isEmpty()?View.GONE:View.VISIBLE);
        LinearLayout pay=card(body);heading(pay,t("Payment","الدفع","Paiement"));ArrayList<String> payIds=new ArrayList<>(),payNames=new ArrayList<>();JSONArray methods=arr(data.config,"payment_methods");
        for(int i=0;i<methods.length();i++){JSONObject m=methods.optJSONObject(i);if(m==null||!m.optBoolean("active"))continue;String code=m.optString("code");if(payIds.contains(code)||!Arrays.asList("cash_on_delivery","whish").contains(code))continue;payIds.add(code);String display=m.optString("label_"+language,"").trim();
            if(display.isEmpty())display="whish".equals(code)?"Whish":t("Cash on delivery","الدفع عند الاستلام","Paiement à la livraison");
            payNames.add(display);}
        RadioGroup payment=new RadioGroup(this);
        payment.setOrientation(RadioGroup.VERTICAL);
        pay.addView(payment,new LinearLayout.LayoutParams(-1,-2));
        for(int i=0;i<payIds.size();i++){
            RadioButton option=new RadioButton(this);option.setId(View.generateViewId());
            option.setText(payNames.get(i));NativeDesign.style(option,true,language.equals("ar"));
            option.setTextColor(INK);option.setTextSize(16);option.setMinHeight(dp(56));
            option.setButtonTintList(ColorStateList.valueOf(GREEN));pad(option,10,8,10,8);
            option.setOnCheckedChangeListener((v,on)->v.setBackground(NativeDesign.ripple(this,on?NativeDesign.SOFT:PAPER,14,on?GREEN:LINE)));
            option.setBackground(NativeDesign.ripple(this,PAPER,14,LINE));
            RadioGroup.LayoutParams params=new RadioGroup.LayoutParams(-1,-2);
            params.bottomMargin=dp(8);payment.addView(option,params);
        }
        if(payIds.isEmpty())note(pay,t("Payment is unavailable. Please try again later.","الدفع غير متاح حالياً. حاول لاحقاً.","Paiement indisponible. Réessayez plus tard."));
        else {
            int initial=payIds.indexOf("cash_on_delivery");
            payment.check(payment.getChildAt(Math.max(0,initial)).getId());
        }
        if(payIds.contains("whish"))note(pay,t("Electronic payment arrangements are confirmed by the shop. Do not enter card details.","يؤكد المتجر ترتيبات الدفع الإلكتروني. لا تدخل بيانات البطاقة.","La boutique confirme les modalités électroniques. Ne saisissez pas de carte."));
        LinearLayout orderNotes=card(body);
        EditText notes=field(orderNotes,t("Order notes (optional)","ملاحظات الطلب (اختياري)","Notes de commande (facultatif)"),"",InputType.TYPE_CLASS_TEXT);
        notes.setSingleLine(false);notes.setMaxLines(4);notes.setMinLines(2);
        notes.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE|InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        notes.setGravity(Gravity.TOP|Gravity.START);
        LinearLayout legal=card(body);CheckBox consent=new CheckBox(this);NativeDesign.style(consent,false,language.equals("ar"));consent.setText(t("I accept the Terms of Service and acknowledge the Privacy Policy.","أوافق على شروط الخدمة وأقرّ بسياسة الخصوصية.","J’accepte les conditions et reconnais la politique de confidentialité."));consent.setTextColor(INK);consent.setButtonTintList(ColorStateList.valueOf(GREEN));legal.addView(consent);addButton(legal,t("Read terms","اقرأ الشروط","Lire les conditions"),()->legalDialog("terms"),false);addButton(legal,t("Privacy policy","سياسة الخصوصية","Confidentialité"),()->legalDialog("privacy"),false);
        String[] reviewCost=new String[5];LinearLayout totals=col();footer.addView(totals);gap(footer,6);TextView review=goldButton("",()->{});footer.addView(review);
        LinearLayout threshold=col();local.addView(threshold);gap(local,8);
        
        Runnable estimate=()->{boolean foreign=overseas.isChecked();earning.setVisibility(foreign?View.GONE:View.VISIBLE);local.setVisibility(foreign?View.GONE:View.VISIBLE);international.setVisibility(foreign?View.VISIBLE:View.GONE);pay.setVisibility(foreign?View.GONE:View.VISIBLE);voucher.setVisibility(foreign||voucherItems.isEmpty()?View.GONE:View.VISIBLE);
            JSONObject z=deliveryIndex[0]>=0?active.get(deliveryIndex[0]):j();boolean zoneReady=!val(area).isEmpty()&&(zones.length()==0||deliveryIndex[0]>=0);
            long free=configCents(z,"free_delivery_threshold","freeAbove",settings,"freeAbove",5000);
            long disc=(!foreign&&voucherPicker.getSelectedItemPosition()>0)?Math.min(subtotal,Math.round(voucherItems.get(voucherPicker.getSelectedItemPosition()-1).optDouble("value",0)*100)):0;long eligible="after_discount".equals(z.optString("eligibility_basis",settings.optString("eligibilityBasis")))?subtotal-disc:subtotal;

            boolean hasThreshold=zoneReady&&free>0&&z.optBoolean("free_enabled",settings.optBoolean("freeEnabled",true))&&(z.has("free_delivery_threshold")||z.has("freeAbove")||settings.has("freeAbove"));
            deliveryMeter(threshold,eligible,!foreign&&hasThreshold?free:0);
            boolean waived=hasThreshold && eligible>=free;

            long net=subtotal-disc;
            String deliveryTitle=waived?t("Delivery","التوصيل","Livraison"):t("Delivery estimate","تقدير التوصيل","Livraison estimée");
            String deliveryValue=waived?t("Free","مجاني","Gratuite"):t("$4–$6","٤–٦ دولار","4 à 6 $");
            String totalTitle=waived?t("Total","الإجمالي","Total"):t("Estimated total","الإجمالي التقديري","Total estimé");
            String confirmation=t("Fee confirmed before dispatch.","نؤكد الكلفة قبل الإرسال.","Frais confirmés avant l’expédition.");
            String totalValue=deliveryTotal(net,waived);
            reviewCost[0]=disc>0?"−"+money(disc):"";reviewCost[1]=deliveryTitle;reviewCost[2]=deliveryValue;reviewCost[3]=totalTitle;reviewCost[4]=totalValue;
            totals.removeAllViews();
            infoRow(totals,t("Subtotal","المجموع الفرعي","Sous-total"),money(subtotal),foreign);
            if(!foreign){
                if(disc>0)infoRow(totals,t("Reward","المكافأة","Bon"),"−"+money(disc),false);
                infoRow(totals,deliveryTitle,deliveryValue,false);
                if(!waived)totals.addView(label(confirmation,13,MUTED,false));
                gap(totals,4);totals.addView(NativeDesign.divider(this));gap(totals,4);
                infoRow(totals,totalTitle,totalValue,true);
            }
            review.setText(foreign?t("Review shipping request","راجع طلب الشحن","Vérifier la demande"):t("Review","مراجعة","Vérifier"));
        };
        EditText[] fields={area,street,building,floor,landmark,instructions,name,phone,email,notes,recipient,recipientPhone,message};
        Spinner[] optionsToKeep={occasion,packing,theme,cardLang};
        JSONObject draft=data.config.optJSONObject("localDraft");
        if(editFields==null&&draft!=null){
            JSONArray values=arr(draft,"fields"),options=arr(draft,"options");
            if(values.length()==18&&options.length()==7){
                editFields=new String[18];editOptions=new int[7];
                for(int i=0;i<18;i++)editFields[i]=values.optString(i,"");
                for(int i=0;i<7;i++)editOptions[i]=options.optInt(i);
                for(int i=0;i<4;i++)if(editOptions[i]<0||editOptions[i]>=optionsToKeep[i].getCount())editOptions[i]=0;
                for(int i=0;i<voucherItems.size();i++)if(voucherItems.get(i).optString("id").equals(draft.optString("voucher","-")))voucherPicker.setSelection(i+1);
            }
        }
        if(editFields!=null&&editFields[0].equals(api==null?"":api.email())){
            for(int i=0;i<fields.length;i++)fields[i].setText(editFields[i+1]);
            for(int i=0;i<optionsToKeep.length;i++)optionsToKeep[i].setSelection(editOptions[i]);
            int saved=payIds.indexOf(editFields[17]);
            if(saved>=0)payment.check(payment.getChildAt(saved).getId());
            else payment.clearCheck();
            gift.setChecked(editOptions[4]==1);hidePrices.setChecked(editOptions[5]==1);
            overseas.setChecked(editOptions[6]==1);
            if(overseas.isChecked()){country[0]=editFields[14];countryPick.setText(editFields[15]);}
            for(Town town:towns)if(town.data.optString("id").equals(editFields[16])){selectedTown[0]=town;break;}

        }
        dropEdit();
        String owner=api.userId(),draftEmail=api.email();
        saveDraft=()->{
            String[] values=new String[18];values[0]=draftEmail;
            for(int i=0;i<fields.length;i++)values[i+1]=val(fields[i]);
            values[14]=country[0];values[15]=countryPick.getText().toString();
            int chosen=payment.indexOfChild(payment.findViewById(payment.getCheckedRadioButtonId()));
            values[17]=chosen>=0?payIds.get(chosen):"";
            values[16]=selectedTown[0]==null?"":selectedTown[0].data.optString("id");
            int[] options=new int[7];
            for(int i=0;i<optionsToKeep.length;i++)options[i]=optionsToKeep[i].getSelectedItemPosition();
            options[4]=gift.isChecked()?1:0;options[5]=hidePrices.isChecked()?1:0;
            options[6]=overseas.isChecked()?1:0;
            int voucherPos=voucherPicker.getSelectedItemPosition()-1;
            String voucherId=voucherPos>=0&&voucherPos<voucherItems.size()?voucherItems.get(voucherPos).optString("id"):"";
            JSONArray prefs=new JSONArray();for(int opt:options)prefs.put(opt);
            JSONObject snap=j("owner",owner,"at",System.currentTimeMillis(),"fields",new JSONArray(Arrays.asList(values)),"options",prefs,"voucher",voucherId,"scroll",pageScroll.getScrollY());
            worker.execute(()->{try{NativeApi a=client();if(owner.equals(a.userId()))a.writeSecure("checkout_draft",snap);}catch(Exception ignored){}});
        };
        android.text.TextWatcher autoSave=new android.text.TextWatcher(){
            public void beforeTextChanged(CharSequence s,int a,int b,int c){}
            public void onTextChanged(CharSequence s,int a,int b,int c){}
            public void afterTextChanged(android.text.Editable s){if(saveDraft!=null){root.removeCallbacks(saveDraft);root.postDelayed(saveDraft,350);}}
        };
        for(EditText field:fields)field.addTextChangedListener(autoSave);
        // Persist selections too, including gift settings that do not edit text.
        Runnable currentDraft=saveDraft;
        Runnable changed=()->{if(saveDraft==currentDraft){root.removeCallbacks(currentDraft);root.postDelayed(currentDraft,350);}};
        payment.setOnCheckedChangeListener((group,id)->changed.run());
        gift.setOnCheckedChangeListener((button,on)->{details.setVisibility(on?View.VISIBLE:View.GONE);changed.run();});
        hidePrices.setOnCheckedChangeListener((button,on)->changed.run());
        countryPick.addTextChangedListener(autoSave);
        for(Spinner picker:optionsToKeep){
            AdapterView.OnItemSelectedListener previous=picker.getOnItemSelectedListener();
            picker.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
                public void onItemSelected(AdapterView<?> parent,View v,int pos,long id){
                    if(previous!=null)previous.onItemSelected(parent,v,pos,id);
                    changed.run();
                }
                public void onNothingSelected(AdapterView<?> parent){if(previous!=null)previous.onNothingSelected(parent);}
            });
        }
        if(draft!=null&&draft.optInt("scroll")>0){ScrollView view=pageScroll;view.post(()->view.scrollTo(0,draft.optInt("scroll")));}
        addButton(reviewItems,t("Edit basket","عدّل السلة","Modifier le panier"),()->{
            editFields=new String[18];editFields[0]=api==null?"":api.email();
            for(int i=0;i<fields.length;i++)editFields[i+1]=val(fields[i]);
            editFields[14]=country[0];editFields[15]=countryPick.getText().toString();
            int chosen=payment.indexOfChild(payment.findViewById(payment.getCheckedRadioButtonId()));
            editFields[17]=chosen>=0?payIds.get(chosen):"";
            editFields[16]=selectedTown[0]==null?"":selectedTown[0].data.optString("id");
            editOptions=new int[7];
            for(int i=0;i<optionsToKeep.length;i++)editOptions[i]=optionsToKeep[i].getSelectedItemPosition();
            editOptions[4]=gift.isChecked()?1:0;editOptions[5]=hidePrices.isChecked()?1:0;
            editOptions[6]=overseas.isChecked()?1:0;
            if("/basket".equals(history.peek()))back();else openRoute("/basket");
        },false);
        overseas.setOnCheckedChangeListener((b,checked)->{estimate.run();changed.run();});voucherPicker.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){public void onItemSelected(AdapterView<?> p,View v,int pos,long id){estimate.run();changed.run();}public void onNothingSelected(AdapterView<?> p){}});estimate.run();
        Runnable locate=()->{
            String key=normalizedArea(val(area));matches.removeAllViews();
            Town exact=selectedTown[0];
            if(exact!=null&&!exact.en.equals(key)&&!exact.ar.equals(key))exact=null;
            ArrayList<Town> candidates=new ArrayList<>();int equal=0;Town unique=null;
            if(!key.isEmpty()&&exact==null){
                for(Town town:towns){
                    if(key.equals(town.en)||key.equals(town.ar)){equal++;unique=town;}
                    if(town.en.startsWith(key)||town.ar.startsWith(key)){if(candidates.size()<5)candidates.add(town);}
                }
                if(equal==1)exact=unique;
                if(key.length()>=2&&candidates.size()<5)for(Town town:towns){
                    if(town.terms.contains(key)&&!candidates.contains(town))candidates.add(town);
                    if(candidates.size()==5)break;
                }
            }
            selectedTown[0]=exact;deliveryIndex[0]=equal>1?-1:deliveryZone(active,key,exact);
            place.setVisibility(key.isEmpty()?View.GONE:View.VISIBLE);
            place.setText(exact!=null?exact.display:deliveryIndex[0]>=0?zoneLabels.get(deliveryIndex[0]+1):t("Choose a matching town below.","اختر بلدة مطابقة أدناه.","Choisissez une localité ci-dessous."));
            if(exact==null&&area.hasFocus())for(Town town:candidates){
                TextView option=button(town.display,()->{
                    selectedTown[0]=town;area.setText(town.data.optString(language.equals("ar")?"ar":"en"));street.requestFocus();
                },false);
                option.setTextSize(13);option.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);matches.addView(option);
            }
            estimate.run();
        };
        area.addTextChangedListener(new android.text.TextWatcher(){
            public void beforeTextChanged(CharSequence s,int a,int b,int c){}
            public void onTextChanged(CharSequence s,int a,int b,int c){locate.run();}
            public void afterTextChanged(android.text.Editable e){}
        });
        area.setOnFocusChangeListener((v,on)->{if(on)locate.run();else matches.removeAllViews();});locate.run();
        review.setOnClickListener(v->{
            String n=val(name),ph=val(phone).replaceAll("[\\s()-]",""),em=val(email);
            if(ph.startsWith("00"))ph="+"+ph.substring(2);if(!overseas.isChecked()&&!ph.startsWith("+")){if(ph.startsWith("961"))ph="+"+ph;else{if(ph.startsWith("0"))ph=ph.substring(1);ph="+961"+ph;}}
            if(!legalAvailable()||!consent.isChecked()||n.length()<2||!ph.matches("\\+[1-9][0-9]{6,14}")||(!em.isEmpty()&&!android.util.Patterns.EMAIL_ADDRESS.matcher(em).matches())){error(t("Enter valid contact details and accept the terms.","أدخل معلومات التواصل الصحيحة ووافق على الشروط.","Saisissez des coordonnées valides et acceptez les conditions."));return;}
            boolean foreign=overseas.isChecked();String id=UUID.randomUUID().toString(),claim=claimToken();JSONObject payload;
            if(foreign){
                if(country[0].isEmpty()){error(t("Choose a country.","اختر الدولة.","Choisissez un pays."));return;}
                payload=j("country",country[0],"customer_name",n,"customer_phone",ph,"customer_email",em,"notes",val(notes),"language",language,"estimated_subtotal",subtotal/100.0,"items",shippingLines);

            }else{
                int paymentIndex=payment.indexOfChild(payment.findViewById(payment.getCheckedRadioButtonId()));
                int index=deliveryIndex[0];if(!settings.optBoolean("enabled",true)||(zones.length()>0&&(index<0||index>=active.size()))||val(area).isEmpty()||val(street).isEmpty()||val(building).isEmpty()||paymentIndex<0){error(t("Choose a supported city or village, complete the address and select payment.","اختر مدينة أو قرية متاحة للتوصيل وأكمل العنوان وحدد الدفع.","Choisissez une localité desservie, complétez l’adresse et sélectionnez le paiement."));return;}
                JSONObject z=index>=0&&index<active.size()?active.get(index):j();long minimum=configCents(z,"minimum_order","minimum",settings,"minimum",0);JSONObject selectedWallet=voucherPicker.getSelectedItemPosition()>0?voucherItems.get(voucherPicker.getSelectedItemPosition()-1):j();long discount=Math.min(subtotal,Math.round(selectedWallet.optDouble("value",0)*100));long eligibility="after_discount".equals(z.optString("eligibility_basis",settings.optString("eligibilityBasis")))?subtotal-discount:subtotal;if(eligibility<minimum){error(t("Minimum order: ","الحد الأدنى للطلب: ","Commande minimum : ")+money(minimum));return;}
                boolean isGift=gift.isChecked();
                String to=val(recipient),tel=val(recipientPhone).replaceAll("[\\s()-]","");
                if(isGift&&(to.length()<2||!tel.matches("\\+?[0-9]{7,15}"))){error(t("Check the recipient’s name and phone.","تحقق من اسم المستلم ورقم هاتفه.","Vérifiez les coordonnées du destinataire."));return;}
                JSONObject extra=isGift?j("products_subtotal",subtotal/100.0,"whatsapp_status_opt_in",false,"source","gift_builder","recipient",to,"recipient_phone",tel,
                    "occasion",String.valueOf(occasion.getSelectedItem()),"packing",String.valueOf(packing.getSelectedItem()),
                    "theme",Arrays.asList("Olive green","Natural linen","Warm gold").get(Math.max(0,theme.getSelectedItemPosition())),
                    "card_language",Arrays.asList("English","Arabic","Bilingual").get(Math.max(0,cardLang.getSelectedItemPosition())),
                    "hide_prices",hidePrices.isChecked(),"gift_message",val(message),"requested_delivery_date","","requested_delivery_note",""):
                    j("products_subtotal",subtotal/100.0,"whatsapp_status_opt_in",false);
                JSONObject record=selectedTown[0]==null?j():selectedTown[0].data;
                JSONObject address=j("cadastre_id",record.optString("id"),"district",record.optString("districtEn"),"governorate",record.optString("governorateEn"),"latitude",record.opt("lat"),"longitude",record.opt("lon"),"zone_id",z.optString("id",z.optString("area",z.optString("name_en"))),"area",val(area),"street",val(street),"building",val(building),"floor_apartment",val(floor),"landmark",val(landmark),"instructions",val(instructions),"recipient_name",isGift?to:"","recipient_phone",isGift?tel:"");
                String payCode=payIds.get(paymentIndex);payload=j("kind",isGift?"gift":"order","checkout_version",1,"request_id",id,"claim_token",claim,"customer_name",n,"customer_phone",ph,"customer_email",em,"area",val(area),"delivery",address,"notes",val(notes),"language",language,"payment_method",payCode,"terms_accepted",true,"terms_version",data.config.optString("terms_version","2026-10-04-native-commerce-v1"),"wallet_id",selectedWallet.optString("id"),"items",lines,"extra",extra,"session_id","");

            }
            LinearLayout reviewDetails=col();
            LinearLayout items=reviewSection(reviewDetails,t("Your items","منتجاتك","Vos articles"));
            for(Line item:basket.values()){
                JSONObject product=data.products.get(item.product);
                reviewItem(items,pn(product),size(variant(product,item.variant)),item.qty,item.qty*item.lastCents);
            }
            LinearLayout reviewContact=reviewSection(reviewDetails,t("Contact","التواصل","Coordonnées"));
            reviewValue(reviewContact,n);reviewValue(reviewContact,ph);reviewValue(reviewContact,em);
            LinearLayout destination=reviewSection(reviewDetails,foreign?t("Shipping destination","وجهة الشحن","Destination"):t("Delivery address","عنوان التوصيل","Adresse de livraison"));
            if(foreign)reviewValue(destination,String.valueOf(countryPick.getText()));
            else{
                reviewValue(destination,val(area)+", "+val(street)+", "+val(building));
                for(EditText extraField:new EditText[]{floor,landmark,instructions})reviewValue(destination,val(extraField));
                LinearLayout method=reviewSection(reviewDetails,t("Payment","الدفع","Paiement"));
                int paymentIndex=payment.indexOfChild(payment.findViewById(payment.getCheckedRadioButtonId()));reviewValue(method,payNames.get(paymentIndex));
                if(gift.isChecked()){
                    LinearLayout giftDetails=reviewSection(reviewDetails,t("Gift details","تفاصيل الهدية","Détails du cadeau"));
                    reviewValue(giftDetails,val(recipient));reviewValue(giftDetails,val(recipientPhone));reviewValue(giftDetails,String.valueOf(packing.getSelectedItem()));reviewValue(giftDetails,val(message));
                }
            }
            if(!val(notes).isEmpty())reviewValue(reviewSection(reviewDetails,t("Order notes","ملاحظات الطلب","Notes de commande")),val(notes));
            LinearLayout price=reviewSection(reviewDetails,t("Order summary","ملخص الطلب","Récapitulatif"));
            infoRow(price,t("Subtotal","المجموع الفرعي","Sous-total"),money(subtotal),foreign);
            if(foreign)reviewValue(price,t("Shipping is arranged separately.","يتم الاتفاق على الشحن لاحقاً.","Livraison à convenir séparément."));
            else{
                if(reviewCost[0]!=null&&!reviewCost[0].isEmpty())infoRow(price,t("Reward","المكافأة","Bon"),reviewCost[0],false);
                if(reviewCost[1]!=null){infoRow(price,reviewCost[1],reviewCost[2],false);infoRow(price,reviewCost[3],reviewCost[4],true);}
                if(t("Delivery estimate","تقدير التوصيل","Livraison estimée").equals(reviewCost[1]))reviewValue(price,t("Fee confirmed before dispatch.","نؤكد الكلفة قبل الإرسال.","Frais confirmés avant l’expédition."));
                reviewValue(price,t("This places a real order with the shop.","سيتم إرسال طلب حقيقي إلى المتجر.","Cette action passe une vraie commande."));
            }
            // Keep costs directly after the items, before longer address or gift details.
            int priceIndex=reviewDetails.indexOfChild(price);
            View priceGap=reviewDetails.getChildAt(priceIndex+1);
            reviewDetails.removeView(priceGap);reviewDetails.removeView(price);
            reviewDetails.addView(price,2);reviewDetails.addView(priceGap,3);
            JSONObject pending=j("id",id,"saveAddress",!foreign&&remember.isChecked(),"firstAddress",data.addresses.length()==0,"shipping",foreign,"payload",payload,"owner",api==null?"":api.userId());confirmCheckout(foreign?t("Review shipping request","راجع طلب الشحن","Vérifier la demande"):t("Review order","راجع الطلب","Vérifier la commande"),reviewDetails,foreign?t("Send request","إرسال الطلب","Envoyer la demande"):t("Place order","تأكيد الطلب","Confirmer la commande"),()->submitPending(pending,false));
        });
    }
    private String claimToken(){byte[] bytes=new byte[32];new SecureRandom().nextBytes(bytes);StringBuilder hex=new StringBuilder();for(byte b:bytes)hex.append(String.format(Locale.US,"%02x",b&255));return hex.toString();}
    private void pendingScreen(JSONObject pending){
        screen(t("Confirm order status","تأكيد حالة الطلب","Vérifier la commande"));heading(body,t("An order attempt is saved","تم حفظ محاولة الطلب","Une tentative est enregistrée"));note(body,t("Retry the same request to avoid duplicate orders. Your basket is safe. Sign into the same account if needed.","أعد المحاولة باستخدام الطلب نفسه لتجنب التكرار. سلتك محفوظة. سجّل الدخول إلى الحساب نفسه عند الحاجة.","Réessayez la même demande afin d’éviter les doublons. Votre panier est conservé. Connectez-vous au même compte si nécessaire."));
        addButton(body,t("Retry saved request","أعد إرسال الطلب المحفوظ","Réessayer la demande"),()->submitPending(pending,true),true);
        addButton(body,t("Sign in","تسجيل الدخول","Se connecter"),()->openRoute("/account?auth=signin"),false);
    }
    private JSONObject receiptResult,receiptRequest;
    // The receipt uses the exact totals accepted by the commerce service. Never
    // recompute a payable amount from a possibly stale catalogue or quote.
    private String receiptAmount(JSONObject source,String key){
        if(!source.has(key)||source.isNull(key))return "";
        try{
            BigDecimal amount=new BigDecimal(source.getString(key));
            if(amount.signum()<0||amount.compareTo(new BigDecimal("1000000000"))>=0)return "";
            return money(amount.movePointRight(2).setScale(0,RoundingMode.UNNECESSARY).longValueExact());
        }catch(Exception invalid){return "";}
    }
    private void renderReceipt(JSONObject result,JSONObject pending){
        boolean shipping=pending.optBoolean("shipping");JSONObject payload=object(pending,"payload");
        screen(shipping?t("Request received","تم استلام الطلب","Demande reçue"):t("Order receipt","إيصال الطلب","Reçu de commande"));
        LinearLayout success=card(body);success.setBackground(NativeDesign.wash(this,NativeDesign.GREEN,NativeDesign.DEEP,22));
        success.addView(label("✓",30,GOLD,true));
        success.addView(label(shipping?t("Shipping request received","تم استلام طلب الشحن","Demande de livraison reçue"):t("Thank you for your order","شكراً لطلبك","Merci pour votre commande"),22,PAPER,true));
        gap(success,6);
        success.addView(label(shipping?t("We’ll contact you to arrange shipping.","سنتواصل معك لترتيب الشحن.","Nous vous contacterons pour organiser la livraison."):t("Order received · awaiting confirmation","تم الاستلام · بانتظار التأكيد","Commande reçue · en attente de confirmation"),14,PAPER,false));
        String reference=result.optString("reference");
        if(!reference.isEmpty()){LinearLayout ref=reviewSection(body,t("Order reference","رقم الطلب","Référence de commande"));TextView value=label(reference,20,GREEN,true);value.setTextIsSelectable(true);ref.addView(value);}
        JSONArray requested=arr(payload,"items");
        if(requested.length()>0){
            LinearLayout items=reviewSection(body,t("Your items","منتجاتك","Vos articles"));
            for(int i=0;i<requested.length();i++){
                JSONObject item=requested.optJSONObject(i);if(item==null)continue;
                String id=item.optString("product_id");JSONObject product=catalogue.get(id),sku=variant(product,item.optString("variant_id"));
                String name=product==null?item.optString("name",storefront.productName(id)):pn(product);
                String pack=sku==null?item.optString("size",item.optString("variant_id")):size(sku);
                int count=item.optInt("qty",item.optInt("quantity",0));
                items.addView(label(name,15,INK,true));gap(items,2);
                items.addView(label(pack+" × "+count,13,MUTED,false));if(i<requested.length()-1)gap(items,10);
            }
        }
        LinearLayout totals=reviewSection(body,shipping?t("Estimated products subtotal","المجموع التقديري للمنتجات","Sous-total estimé des articles"):t("Order summary","ملخص الطلب","Récapitulatif"));
        if(shipping){
            String estimate=receiptAmount(payload,"estimated_subtotal");
            if(!estimate.isEmpty())infoRow(totals,t("Products","المنتجات","Articles"),estimate,true);
            reviewValue(totals,t("Shipping is arranged separately. Your basket is saved.","يتم الاتفاق على الشحن لاحقاً. سلتك محفوظة.","Livraison à convenir séparément. Votre panier est conservé."));
        }else{
            String sub=receiptAmount(result,"subtotal"),discount=receiptAmount(result,"discount"),delivery=receiptAmount(result,"delivery_fee"),total=receiptAmount(result,"total");
            if(!sub.isEmpty()){infoRow(totals,t("Subtotal","المجموع الفرعي","Sous-total"),sub,false);gap(totals,6);}
            if(!discount.isEmpty()&&!discount.equals("$0.00")){infoRow(totals,t("Reward discount","خصم المكافأة","Réduction fidélité"),"−"+discount,false);gap(totals,6);}
            if(!delivery.isEmpty()){infoRow(totals,t("Delivery","التوصيل","Livraison"),delivery,false);gap(totals,8);}
            if(!total.isEmpty()){View rule=new View(this);rule.setBackgroundColor(LINE);totals.addView(rule,new LinearLayout.LayoutParams(-1,dp(1)));gap(totals,8);infoRow(totals,t("Recorded total","الإجمالي المسجّل","Total enregistré"),total,true);}
            reviewValue(totals,t("Payment is pending. We’ll confirm your final total before dispatch.","الدفع قيد الانتظار. سنؤكد المبلغ النهائي قبل الإرسال.","Paiement en attente. Nous confirmerons le total avant l’expédition."));
            if(result.optBoolean("address_not_saved"))note(body,t("Your order was received. We couldn’t save the address to your account.","تم استلام طلبك وتعذّر حفظ العنوان في حسابك.","Commande reçue. L’adresse n’a pas été enregistrée."));
        }
        JSONObject destination=object(payload,"delivery");
        String area=shipping?payload.optString("country"):destination.optString("area");
        if(!area.isEmpty()){LinearLayout details=reviewSection(body,shipping?t("Shipping destination","وجهة الشحن","Destination"):t("Delivery address","عنوان التوصيل","Adresse de livraison"));reviewValue(details,area);if(!shipping){reviewValue(details,destination.optString("street"));reviewValue(details,destination.optString("building"));reviewValue(details,destination.optString("floor_apartment"));}}
        if(!shipping){
            String pay=result.optString("payment_method",payload.optString("payment_method"));
            if(pay.equals("cash_on_delivery")||pay.equals("whish"))reviewValue(reviewSection(body,t("Payment method","طريقة الدفع","Mode de paiement")),pay.equals("whish")?t("Electronic payment","الدفع الإلكتروني","Paiement électronique"):t("Cash on delivery","الدفع عند الاستلام","Paiement à la livraison"));
        }
        if(!getPreferences(MODE_PRIVATE).getBoolean("order_notifications",false)||!ShopNotification.allowed(this))
            addButton(body,t("Enable order notifications","فعّل إشعارات الطلب","Activer les notifications de commande"),()->notificationPreferences(()->receiptNotification(shipping)),false);
        footer.addView(goldButton(t("Continue shopping","تابع التسوق","Continuer les achats"),()->openRoute("/shop")),new LinearLayout.LayoutParams(-1,-2));
    }
    private void submitPending(JSONObject pending,boolean retry){
        if(submitting)return;leaveForm();submitting=true;loading(t("Sending request","إرسال الطلب","Envoi de la demande"));boolean shipping=pending.optBoolean("shipping");
        work(()->{
            NativeApi a=client();if(!a.userId().equals(pending.optString("owner")))throw new IOException("Use same account");
            JSONObject saved=a.readSecure("pending_order");if(saved!=null&&!saved.optString("id").equals(pending.optString("id")))throw new IOException("Another request is pending");
            a.writeSecure("pending_order",pending);JSONObject result;
            try{result=shipping?a.shipping(pending.getString("id"),pending.getJSONObject("payload")):a.rpc("zwm_checkout","submit",pending.getJSONObject("payload"),a.signed());}
            catch(NativeApi.ApiError e){if(e.status==400&&!retry)a.writeSecure("pending_order",null);throw e;}
            if(shipping?!pending.optString("id").equals(result.optString("result")):result.optString("reference").isEmpty())throw new IOException("Receipt unavailable");
            if(!shipping){a.writeSecure("last_receipt",result);if(!getPreferences(MODE_PRIVATE).edit().putString("native_basket_v2","[]").commit())throw new IOException("Receipt saved; basket update pending");}a.writeSecure("checkout_draft",null);a.writeSecure("pending_order",null);
            if(!shipping&&a.signed()&&pending.optBoolean("saveAddress")){
                try{
                    JSONObject d=pending.getJSONObject("payload").getJSONObject("delivery");
                    a.rpc("mouneh_addresses","upsert",j("label",d.optString("area"),"area",d.optString("area"),"street",d.optString("street"),"building",d.optString("building"),"floor_apartment",d.optString("floor_apartment"),"landmark",d.optString("landmark"),"delivery_notes",d.optString("instructions"),"is_default",pending.optBoolean("firstAddress")),true);
                }catch(Exception ignored){result.put("address_not_saved",true);}
            }
            return result;
        },r->{submitting=false;if(!shipping){basket.clear();saveBasket();}receiptNotification(shipping);
            receiptResult=r;receiptRequest=pending;history.clear();route="/receipt";renderReceipt(r,pending);
        },e->{submitting=false;screen(t("Order status","حالة الطلب","État de la commande"));note(body,t("We could not confirm the request. Your basket is safe. Return to checkout and retry the saved request if shown.","تعذّر تأكيد الطلب. سلتك محفوظة. عد إلى إتمام الطلب وأعد المحاولة المحفوظة إن ظهرت.","Impossible de confirmer la demande. Votre panier est conservé. Retournez à la commande et réessayez la demande enregistrée si elle apparaît."));addButton(body,t("Return to checkout","العودة إلى الطلب","Retour à la commande"),this::checkout,true);});
    }

    @Override public void loadMember(){
        final int ticket=generation;
        worker.execute(()->{JSONObject pub=j(),dash=j();String status="guest";try{
            NativeApi a=client();try{pub=a.rpc("mouneh_api","public",j(),false);}catch(Exception ignored){}
            if(a.signed()){dash=a.rpc("mouneh_api","dashboard",j(),true);status=dash.optJSONObject("member")==null?"setup":"ready";}
        }catch(Exception e){status="error";}
        int count=0;JSONArray vouchers=arr(dash,"wallet");
        for(int i=0;i<vouchers.length();i++)if(vouchers.optJSONObject(i)!=null&&"available".equals(vouchers.optJSONObject(i).optString("status")))count++;
        JSONObject m=object(dash,"member"),summary=j("name",m.optString("name"),"balance",m.opt("balance"),"orders",arr(dash,"orders").length(),"wallet",count,"rewards",arr(pub,"rewards"));
        final JSONObject d=dash,r=pub;final String result=status;
        runOnUiThread(()->{if(!disposed&&ticket==generation&&route.isEmpty()&&(storefront.isMemberTab()||storefront.isHome())){dashboard=d;rewards=r;storefront.setMember(result,summary);}});
        });
    }
    private void googleLogin(CheckBox agree){
        if(!legalAvailable()||!agree.isChecked()){error(t("Please accept the terms first.","يرجى الموافقة على الشروط أولاً.","Veuillez accepter les conditions."));return;}
        final int ticket=generation;
        final String nonce=claimToken();
        try{
            byte[] digest=java.security.MessageDigest.getInstance("SHA-256").digest(nonce.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder hash=new StringBuilder();for(byte b:digest)hash.append(String.format(Locale.US,"%02x",b&255));
            com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption option=new com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption.Builder(getString(R.string.google_web_client_id)).setNonce(hash.toString()).build();
            androidx.credentials.GetCredentialRequest request=new androidx.credentials.GetCredentialRequest.Builder().addCredentialOption(option).build();
            androidx.credentials.CredentialManager.create(this).getCredentialAsync(this,request,null,command->runOnUiThread(command),
                new androidx.credentials.CredentialManagerCallback<androidx.credentials.GetCredentialResponse,androidx.credentials.exceptions.GetCredentialException>(){
                    public void onResult(androidx.credentials.GetCredentialResponse result){
                        if(disposed||ticket!=generation)return;
                        try{
                            String token=com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.createFrom(result.getCredential().getData()).getIdToken();
                            loading(t("Signing in","جارٍ تسجيل الدخول","Connexion"));
                            work(()->{NativeApi service=client();service.google(token,nonce);service.acceptTerms();return service.signed();},ok->{home();storefront.showMember(false);},e->{auth(false);error(problem(e));});
                        }catch(Exception e){error(problem(e));}
                    }
                    public void onError(androidx.credentials.exceptions.GetCredentialException e){
                        if(!disposed&&generation==ticket&&!(e instanceof androidx.credentials.exceptions.GetCredentialCancellationException))
                            error(t("Google sign-in is unavailable. Try email.","تعذّر تسجيل الدخول عبر Google. جرّب البريد الإلكتروني.","Google indisponible. Essayez par e-mail."));
                    }
                });
        }catch(Exception ex){error(problem(ex));}
    }
    private void auth(boolean signup){
        screen(signup?t("Create account","إنشاء حساب","Créer un compte"):t("Sign in","تسجيل الدخول","Se connecter"));
        LinearLayout c=card(body);heading(c,signup?t("Welcome to Zayt w Mouneh","أهلاً بك في زيت ومونة","Bienvenue chez Zayt w Mouneh"):t("Welcome back","أهلاً بعودتك","Bon retour"));
        note(c,t("Use your existing shop account to see orders and points.","استخدم حساب المتجر نفسه لعرض الطلبات والنقاط.","Utilisez votre compte existant pour consulter les commandes et les points."));
        final EditText name=signup?field(c,t("Full name","الاسم الكامل","Nom complet"),"",InputType.TYPE_CLASS_TEXT):null;
        final EditText phone=signup?field(c,t("Phone / WhatsApp","الهاتف / واتساب","Téléphone / WhatsApp"),"",InputType.TYPE_CLASS_PHONE):null;
        EditText email=field(c,t("Email","البريد الإلكتروني","E-mail"),"",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS),password=field(c,t("Password","كلمة المرور","Mot de passe"),"",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        CheckBox agree=new CheckBox(this);NativeDesign.style(agree,false,language.equals("ar"));agree.setText(t("I accept the Terms of Service and acknowledge the Privacy Policy.","أوافق على شروط الخدمة وأقرّ بسياسة الخصوصية.","J’accepte les conditions et reconnais la politique de confidentialité."));agree.setTextColor(INK);agree.setButtonTintList(ColorStateList.valueOf(GREEN));c.addView(agree);gap(c,7);
        addButton(c,t("Terms of service","شروط الخدمة","Conditions"),()->legalDialog("terms"),false);addButton(c,t("Privacy policy","سياسة الخصوصية","Politique de confidentialité"),()->legalDialog("privacy"),false);
        if(!getString(R.string.google_web_client_id).isEmpty())addButton(c,t("Sign in with Google","تسجيل الدخول باستخدام Google","Se connecter avec Google"),()->googleLogin(agree),false);
        TextView submit=button(signup?t("Create account","إنشاء حساب","Créer un compte"):t("Sign in","تسجيل الدخول","Se connecter"),()->{},true);c.addView(submit);
        submit.setOnClickListener(v->{String e=val(email),pw=password.getText().toString(),n=signup?val(name):"",ph=signup?val(phone):"";
            if(!android.util.Patterns.EMAIL_ADDRESS.matcher(e).matches()||pw.length()<(signup?8:1)||!legalAvailable()||!agree.isChecked()||(signup&&(n.length()<2||ph.replaceAll("\\D","").length()<7))){error(t("Check your details and accept the terms.","تحقق من بياناتك ووافق على الشروط.","Vérifiez vos informations et acceptez les conditions."));return;}
            submit.setEnabled(false);submit.setText(t("Please wait…","يرجى الانتظار…","Veuillez patienter…"));hideKeyboard();
            work(()->{NativeApi a=client();if(signup){a.signUp(e,pw,n,ph);if(a.signed())return a.rpc("mouneh_api","join_secure",j("name",n,"phone",ph),true).optInt("welcome_points");}else{
                a.signIn(e,pw);a.acceptTerms();
                JSONObject meta=a.metadata();
                String profileName=meta.optString("full_name",meta.optString("name")).trim(),mobile=meta.optString("phone").trim();
                if(profileName.length()>=2&&!mobile.isEmpty()&&meta.has("terms_accepted_at")){
                    try{
                        if(a.rpc("mouneh_api","dashboard",j(),true).optBoolean("needsJoin"))
                            return a.rpc("mouneh_api","join_secure",j("name",profileName,"phone",mobile,"referral",meta.optString("referral_code")),true).optInt("welcome_points");
                    }catch(Exception ignored){/* The account tab offers manual setup on retry. */}
                }
            }return a.signed()?0:-1;},bonus->{password.setText("");if(bonus>=0){home();storefront.showMember(bonus==20);if(bonus==20)toast(t("Welcome! 20 points added to your wallet.","أهلاً بك! أضفنا ٢٠ نقطة إلى محفظتك.","Bienvenue ! 20 points ajoutés au portefeuille."));}else{screen(t("Check your email","تحقق من بريدك","Vérifiez votre e-mail"));note(body,t("If registration succeeds, you will receive a verification email. Follow the link, then return here and sign in.","إذا تم التسجيل، ستصلك رسالة لتأكيد البريد. افتح الرابط ثم عد وسجّل الدخول.","Si l’inscription aboutit, vous recevrez un e-mail de vérification. Suivez le lien puis revenez vous connecter."));addButton(body,t("Sign in","تسجيل الدخول","Se connecter"),()->openRoute("/account?auth=signin"),true);}},ex->{password.setText("");submit.setEnabled(true);submit.setText(signup?t("Create account","إنشاء حساب","Créer un compte"):t("Sign in","تسجيل الدخول","Se connecter"));error(t("Unable to sign in or create account. Check your password, email verification and connection.","تعذّر تسجيل الدخول أو إنشاء الحساب. تحقق من كلمة المرور والبريد والاتصال.","Connexion ou inscription impossible. Vérifiez le mot de passe, l’e-mail et la connexion."));});
        });
        if(!signup)addButton(body,t("Forgot password?","نسيت كلمة المرور؟","Mot de passe oublié ?"),()->{String e=val(email);if(!android.util.Patterns.EMAIL_ADDRESS.matcher(e).matches()){email.setError(t("Enter your email","أدخل بريدك","Saisissez votre e-mail"));return;}confirm(t("Password recovery","استعادة كلمة المرور","Récupération du mot de passe"),t("Send a recovery link to this email?","إرسال رابط الاستعادة إلى هذا البريد؟","Envoyer un lien de récupération ?"),()->work(()->{client().recovery(e);return true;},r->toast(t("If the account exists, check your email.","إذا كان الحساب موجوداً، تحقق من بريدك.","Si le compte existe, consultez vos e-mails.")),ex->error(problem(ex))));},false);
        addButton(body,signup?t("Already have an account? Sign in","لديك حساب؟ سجّل الدخول","Déjà un compte ? Connexion"):t("Create an account","أنشئ حساباً","Créer un compte"),()->openRoute(signup?"/account?auth=signin":"/account?auth=signup"),false);
    }
    private void accountPage(String path){
        String title=t("My account","حسابي","Mon compte");loading(title);
        work(()->{NativeApi a=client();if(!a.signed())return j("guest",true);JSONObject d=a.rpc("mouneh_api","dashboard",j(),true);JSONObject p=a.rpc("mouneh_api","public",j(),false);return j("dashboard",d,"public",p);},result->{
            if(result.optBoolean("guest")){auth(false);return;}dashboard=object(result,"dashboard");rewards=object(result,"public");JSONObject m=dashboard.optJSONObject("member");if(m==null){setup();return;}
            if(path.endsWith("#orders"))orders();else if(path.endsWith("#points"))points();else if(path.endsWith("#profile"))profile();else if(path.endsWith("#referrals"))referrals();else if(path.endsWith("#addresses"))addresses();else if(path.endsWith("#privacy")){screen(t("Privacy","الخصوصية","Confidentialité"));addButton(body,t("Privacy policy","سياسة الخصوصية","Confidentialité"),()->openRoute("/privacy"),false);addButton(body,t("Account deletion","حذف الحساب","Suppression du compte"),()->openRoute("/account-deletion"),false);}else if(path.endsWith("#delete"))deleteAccount();else overview();
        },e->failed(title,e,()->accountPage(path)));
    }
    private void setup(){
        screen(t("Complete account","أكمل حسابك","Finaliser le compte"));JSONObject meta=api.metadata();EditText name=field(body,t("Full name","الاسم الكامل","Nom complet"),meta.optString("full_name",meta.optString("name")),InputType.TYPE_CLASS_TEXT),phone=field(body,t("Phone / WhatsApp","الهاتف / واتساب","Téléphone / WhatsApp"),meta.optString("phone"),InputType.TYPE_CLASS_PHONE),ref=field(body,t("Referral code (optional)","رمز الإحالة (اختياري)","Code de parrainage (facultatif)"),meta.optString("referral_code"),InputType.TYPE_CLASS_TEXT);
        addButton(footer,t("Complete account","إكمال الحساب","Finaliser"),()->{String n=val(name),p=val(phone),r=val(ref);if(n.length()<2||p.replaceAll("\\D","").length()<7){error(t("Enter your name and phone number.","أدخل الاسم ورقم الهاتف.","Saisissez votre nom et téléphone."));return;}loading(t("Creating profile","إعداد الحساب","Création du profil"));work(()->client().rpc("mouneh_api","join_secure",j("name",n,"phone",p,"referral",r),true),x->{home();storefront.showMember(true);if(x.optInt("welcome_points")==20)toast(t("Welcome! 20 points added to your wallet.","أهلاً بك! أضفنا ٢٠ نقطة إلى محفظتك.","Bienvenue ! 20 points ajoutés au portefeuille."));},e->failed(t("Account setup","إعداد الحساب","Configuration du compte"),e,this::setup));},true);
    }
    private void overview(){
        screen(t("My account","حسابي","Mon compte"));JSONObject m=object(dashboard,"member");heading(body,m.optString("name"));note(body,api.email());
        addButton(body,t("Orders","طلباتي","Commandes"),()->openRoute("/account#orders"),false);addButton(body,t("Mouneh Points","نقاط المونة","Mouneh Points"),()->openRoute("/account#points"),false);addButton(body,t("Profile","الملف الشخصي","Profil"),()->openRoute("/account#profile"),false);addButton(body,t("Saved addresses","العناوين المحفوظة","Adresses enregistrées"),()->openRoute("/account#addresses"),false);addButton(body,t("Order notifications","إشعارات الطلب","Notifications de commande"),this::notificationPreferences,false);addButton(body,t("Privacy & account settings","الخصوصية وإعدادات الحساب","Confidentialité et compte"),()->openRoute("/account#privacy"),false);
        addButton(body,t("Sign out","تسجيل الخروج","Se déconnecter"),()->confirm(t("Sign out?","تسجيل الخروج؟","Se déconnecter ?"),t("This signs out this app only.","سيتم تسجيل الخروج من هذا التطبيق فقط.","Déconnexion de cette application uniquement."),()->{loading(t("Signing out","تسجيل الخروج","Déconnexion"));work(()->{client().signOut();return true;},r->{dashboard=j();home();storefront.showMember(false);},e->{dashboard=j();home();storefront.showMember(false);});}),true);
    }
    private void orders(){
        screen(t("My orders","طلباتي","Mes commandes"));JSONArray a=arr(dashboard,"orders");if(a.length()==0){LinearLayout empty=card(body);heading(empty,t("No orders yet","لا توجد طلبات بعد","Aucune commande"));note(empty,t("Your orders will appear here once linked to your account.","ستظهر طلباتك هنا بعد ربطها بحسابك.","Vos commandes apparaîtront ici une fois liées à votre compte."));addButton(empty,t("Explore the shop","استكشف المتجر","Découvrir la boutique"),()->openRoute("/shop"),true);}
        for(int i=0;i<a.length();i++){JSONObject o=a.optJSONObject(i);if(o==null)continue;LinearLayout c=card(body);heading(c,o.optString("reference"));note(c,o.optString("status")+" · "+money(Math.round(o.optDouble("total",0)*100)));addButton(c,t("Order details","تفاصيل الطلب","Détails de la commande"),()->orderDetail(o.optString("reference")),false);}
        addButton(body,t("Link last guest order","ربط آخر طلب زائر","Lier la dernière commande invité"),()->confirm(t("Link an order?","ربط طلب؟","Lier une commande ?"),t("Only link the last guest order if it belongs to you.","اربط آخر طلب زائر فقط إذا كان يخصّك.","Ne liez la dernière commande invité que si elle vous appartient."),()->{loading(t("Linking order","ربط الطلب","Association de commande"));work(()->{NativeApi a1=client();JSONObject r=a1.readSecure("last_receipt");if(r==null||r.optString("claim_token").length()<64)throw new IOException("No guest receipt");return a1.rpc("mouneh_api","claim",j("reference",r.optString("reference"),"claim_token",r.optString("claim_token")),true);},x->accountPage("/account#orders"),e->failed(t("My orders","طلباتي","Mes commandes"),e,()->accountPage("/account#orders")));}),false);
    }
    private JSONArray purchaseReviewItems;
    @Override public void reviewPantry(JSONArray items){
        if(items==null||items.length()==0||submitting)return;
        purchaseReviewItems=items;openRoute("/pantry-review");
    }
    private void repeatOrder(JSONArray items){reviewPurchase(items,false);}
    private void reviewPurchase(JSONArray items,boolean pantry){
        String title=pantry?t("Review pantry items","راجع منتجات المونة","Vérifier les articles"):t("Buy again","اشترِ مجدداً","Acheter à nouveau");
        loading(title);
        work(()->currentCatalogue(true),data->{
            screen(title);
            LinkedHashMap<String,Line> eligible=new LinkedHashMap<>();
            int skipped=0;
            for(int i=0;i<items.length();i++){
                JSONObject item=items.optJSONObject(i);if(item==null){skipped++;continue;}
                String id=item.optString("product_id",item.optString("productId","")),sku=item.optString("variant_id",item.optString("variantId",""));
                JSONObject p=data.get(id),v=variant(p,sku);
                int qty=item.optInt("qty",0);
                if(v==null||qty<1||qty>99){skipped++;continue;}
                Line line=new Line(id,sku,qty,cents(v));
                Line current=basket.get(line.key()),prev=eligible.get(line.key());
                if(prev!=null)line.qty+=prev.qty;
                if(line.qty+(current==null?0:current.qty)>99||current!=null&&current.lastCents!=line.lastCents){skipped++;continue;}
                eligible.put(line.key(),line);
            }
            HashSet<String> keys=new HashSet<>(basket.keySet());keys.addAll(eligible.keySet());
            if(keys.size()>100||eligible.isEmpty()){
                note(body,t("No matching items can be added. Check current sizes and availability.","تعذّر إضافة المنتجات. تحقق من الأحجام والتوفر.","Aucun article à ajouter. Vérifiez les formats disponibles."));
                addButton(body,t("Shop","المتجر","Boutique"),()->openRoute("/shop"),true);return;
            }
            if(skipped>0)note(body,t("Unavailable sizes or items skipped: ","عدد المنتجات أو الأحجام غير المتاحة: ","Articles ou formats indisponibles : ")+skipped);
            long total=0;
            for(Line l:eligible.values()){
                JSONObject p=data.get(l.product);
                total+=l.lastCents*l.qty;
                note(body,pn(p)+" · "+size(variant(p,l.variant))+" × "+l.qty+"    "+money(l.lastCents*l.qty));
            }
            footer.addView(goldButton(t("Add to basket","أضف إلى السلة","Ajouter au panier")+" · "+money(total),()->{
                HashSet<String> merged=new HashSet<>(basket.keySet());merged.addAll(eligible.keySet());
                if(merged.size()>100){error(t("Your basket is full.","السلة ممتلئة.","Votre panier est plein."));return;}
                for(Line l:eligible.values()){
                    Line old=basket.get(l.key());
                    if(old!=null&&(old.qty+l.qty>99||old.lastCents!=l.lastCents)){
                        error(t("Your basket has changed. Review the quantities and prices.","تغيّرت السلة. راجع الكميات والأسعار.","Votre panier a changé. Vérifiez les quantités et les prix."));return;
                    }
                }
                for(Line l:eligible.values()){
                    Line old=basket.get(l.key());basket.put(l.key(),new Line(l.product,l.variant,l.qty+(old==null?0:old.qty),l.lastCents));
                }
                saveBasket();openRoute("/basket");
            }));
        },e->failed(title,e,()->reviewPurchase(items,pantry)));
    }
    private void orderDetail(String ref){
        loading(t("Order details","تفاصيل الطلب","Détails de la commande"));work(()->client().rpc("zwm_checkout","detail",j("reference",ref),true),o->{
            screen(t("Order details","تفاصيل الطلب","Détails de la commande"));heading(body,ref);note(body,o.optString("status"));JSONArray items=arr(o,"items");for(int i=0;i<items.length();i++){JSONObject x=items.optJSONObject(i);if(x!=null)note(body,x.optString("name")+" · "+x.optString("size")+" × "+x.optInt("qty"));}heading(body,t("Total","الإجمالي","Total")+" "+money(Math.round(o.optDouble("total",0)*100)));
            if(items.length()>0)addButton(body,t("Buy again","اشترِ مجدداً","Acheter à nouveau"),()->repeatOrder(items),true);
            addButton(body,t("Ask about this order","استفسر عن الطلب","Question sur la commande"),()->{
                String message=t("Hello, I have a question about order ","مرحباً، لدي سؤال عن الطلب ","Bonjour, j’ai une question sur la commande ")+ref;
                try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse("https://wa.me/96181581230?text="+Uri.encode(message))));}catch(Exception e){whatsappShop();}
            },false);
            if(o.optBoolean("can_cancel"))addButton(body,t("Cancel order","إلغاء الطلب","Annuler la commande"),()->confirm(t("Cancel this order?","إلغاء هذا الطلب؟","Annuler cette commande ?"),ref,()->{loading(t("Cancelling order","إلغاء الطلب","Annulation"));work(()->client().rpc("zwm_checkout","cancel",j("reference",ref,"reason","Customer requested"),true),r->accountPage("/account#orders"),e->failed(t("Order details","تفاصيل الطلب","Détails de la commande"),e,()->orderDetail(ref)));}),false);
        },e->failed(t("Order details","تفاصيل الطلب","Détails de la commande"),e,()->orderDetail(ref)));
    }
    private void points(){
        screen(t("Mouneh Wallet","محفظة المونة","Portefeuille Mouneh"));JSONObject m=object(dashboard,"member");LinearLayout c=card(body);c.setBackground(NativeDesign.wash(this,GREEN,NativeDesign.DEEP,22));c.addView(label(t("Available points","النقاط المتاحة","Points disponibles"),15,Color.WHITE,true));c.addView(label(m.optString("balance","—"),37,0xfffff7d5,true));
        c.addView(label(storefront.voucherValue(j("balance",m.optInt("balance"),"rewards",arr(rewards,"rewards"))),16,GOLD,true));
        JSONArray wallet=arr(dashboard,"wallet");heading(body,t("Vouchers","قسائمي","Mes bons"));if(wallet.length()==0){LinearLayout empty=card(body);heading(empty,t("No vouchers yet","لا توجد قسائم بعد","Aucun bon pour le moment"));note(empty,t("Redeemed rewards will appear here.","ستظهر المكافآت المستبدلة هنا.","Vos récompenses échangées apparaîtront ici."));}for(int i=0;i<wallet.length();i++){JSONObject w=wallet.optJSONObject(i);if(w!=null)note(body,money(Math.round(w.optDouble("value",0)*100))+" · "+w.optString("status"));}
        heading(body,t("Rewards","المكافآت","Récompenses"));JSONArray list=arr(rewards,"rewards");for(int i=0;i<list.length();i++){JSONObject reward=list.optJSONObject(i);if(reward==null||!reward.optBoolean("active",true))continue;LinearLayout tile=card(body);heading(tile,money(Math.round(reward.optDouble("value",0)*100))+" · "+reward.optString("points")+" pts");note(tile,t("Minimum basket: ","الحد الأدنى للسلة: ","Panier minimum : ")+money(Math.round(reward.optDouble("minimum",0)*100)));
            if(m.optInt("balance")>=reward.optInt("points"))addButton(tile,t("Redeem","استبدال","Utiliser"),()->confirm(t("Redeem reward?","استبدال المكافأة؟","Utiliser les points ?"),reward.optString("points")+" pts",()->redeem(reward.optString("id"))),true);
        }
        heading(body,t("Points history","سجل النقاط","Historique"));JSONArray ledger=arr(dashboard,"ledger");if(ledger.length()==0){LinearLayout empty=card(body);note(empty,t("No points activity yet.","لا يوجد نشاط نقاط بعد.","Aucune activité de points pour le moment."));}for(int i=0;i<ledger.length();i++){JSONObject x=ledger.optJSONObject(i);if(x!=null)note(body,x.optString("points")+" · "+x.optString("reason"));}
    }
    private void redeem(String rewardId){
        loading(t("Redeeming reward","استبدال المكافأة","Utilisation des points"));work(()->{NativeApi a=client();JSONObject p=a.readSecure("redeem_attempt");if(p==null){p=j("reward_id",rewardId,"request_id",UUID.randomUUID().toString(),"owner",a.userId());a.writeSecure("redeem_attempt",p);}if(!p.optString("reward_id").equals(rewardId)||!p.optString("owner").equals(a.userId()))throw new IOException("Previous reward pending");JSONObject r=a.rpc("mouneh_api","redeem",j("reward_id",rewardId,"request_id",p.optString("request_id")),true);a.writeSecure("redeem_attempt",null);return r;},r->accountPage("/account#points"),e->failed(t("Rewards","المكافآت","Récompenses"),e,()->accountPage("/account#points")));
    }
    private void profile(){
        screen(t("Profile","الملف الشخصي","Profil"));JSONObject m=object(dashboard,"member");EditText n=field(body,t("Name","الاسم","Nom"),m.optString("name"),InputType.TYPE_CLASS_TEXT),p=field(body,t("Phone","الهاتف","Téléphone"),m.optString("phone"),InputType.TYPE_CLASS_PHONE);note(body,api.email());
        addButton(body,t("Save profile","حفظ الملف","Enregistrer"),()->{String name=val(n),phone=val(p);if(name.length()<2||phone.replaceAll("\\D","").length()<7){error(t("Check your name and phone.","تحقق من الاسم والهاتف.","Vérifiez votre nom et téléphone."));return;}loading(t("Saving profile","حفظ الملف","Enregistrement"));work(()->client().rpc("mouneh_api","profile",j("name",name,"phone",phone),true),r->accountPage("/account#profile"),e->failed(t("Profile","الملف الشخصي","Profil"),e,this::profile));},true);
        addButton(body,t("Saved addresses","العناوين المحفوظة","Adresses enregistrées"),()->openRoute("/account#addresses"),false);addButton(body,t("Account settings","إعدادات الحساب","Paramètres du compte"),()->openRoute("/account#overview"),false);
    }
    private void addresses(){
        loading(t("Saved addresses","العناوين المحفوظة","Adresses enregistrées"));work(()->client().rpc("mouneh_addresses","list",j(),true),result->{screen(t("Saved addresses","العناوين المحفوظة","Adresses enregistrées"));JSONArray a=arr(result,"result");if(a.length()==0){LinearLayout empty=card(body);heading(empty,t("No saved addresses","لا توجد عناوين محفوظة","Aucune adresse enregistrée"));note(empty,t("Add an address for a faster checkout next time.","أضف عنواناً لإتمام الطلب بشكل أسرع في المرة المقبلة.","Ajoutez une adresse pour commander plus rapidement."));}for(int i=0;i<a.length();i++){JSONObject x=a.optJSONObject(i);if(x==null)continue;LinearLayout c=card(body);heading(c,x.optString("label"));note(c,x.optString("area")+" · "+x.optString("address"));addButton(c,t("Edit","تعديل","Modifier"),()->addressForm(x),false);addButton(c,t("Remove","حذف","Supprimer"),()->confirm(t("Remove address?","حذف العنوان؟","Supprimer l’adresse ?"),x.optString("label"),()->work(()->client().rpc("mouneh_addresses","delete",j("id",x.optString("id")),true),r->addresses(),e->error(problem(e)))),false);}if(a.length()<5)addButton(body,t("Add address","أضف عنواناً","Ajouter une adresse"),()->addressForm(j()),true);},e->failed(t("Saved addresses","العناوين المحفوظة","Adresses enregistrées"),e,this::addresses));
    }
    private void addressForm(JSONObject x){
        screen(t("Address","العنوان","Adresse"));EditText l=field(body,t("Label","اسم العنوان","Libellé"),x.optString("label"),InputType.TYPE_CLASS_TEXT),a=field(body,t("Area","المنطقة","Zone"),x.optString("area"),InputType.TYPE_CLASS_TEXT),s=field(body,t("Street","الشارع","Rue"),x.optString("street"),InputType.TYPE_CLASS_TEXT),b=field(body,t("Building","المبنى","Bâtiment"),x.optString("building"),InputType.TYPE_CLASS_TEXT),f=field(body,t("Floor / apartment","الطابق / الشقة","Étage / appartement"),x.optString("floor_apartment"),InputType.TYPE_CLASS_TEXT);CheckBox def=new CheckBox(this);NativeDesign.style(def,false,language.equals("ar"));def.setText(t("Default address","العنوان الافتراضي","Adresse par défaut"));def.setChecked(x.optBoolean("is_default"));body.addView(def);
        addButton(footer,t("Save address","حفظ العنوان","Enregistrer"),()->{if(val(l).isEmpty()||val(a).isEmpty()||val(s).length()<3){error(t("Complete the address.","أكمل العنوان.","Complétez l’adresse."));return;}JSONObject p=j("id",x.optString("id"),"label",val(l),"area",val(a),"street",val(s),"building",val(b),"floor_apartment",val(f),"landmark",x.optString("landmark"),"delivery_notes",x.optString("delivery_notes"),"latitude",x.opt("latitude"),"longitude",x.opt("longitude"),"is_default",def.isChecked());loading(t("Saving address","حفظ العنوان","Enregistrement"));work(()->client().rpc("mouneh_addresses","upsert",p,true),r->addresses(),e->failed(t("Address","العنوان","Adresse"),e,()->addressForm(x)));},true);
    }
    private void referrals(){
        screen(t("Referrals","الإحالات","Parrainages"));JSONObject m=object(dashboard,"member");String code=m.optString("code");heading(body,code);note(body,t("Share your referral code with friends.","شارك رمز الإحالة مع أصدقائك.","Partagez votre code avec vos amis."));addButton(body,t("Share code","شارك الرمز","Partager le code"),()->share("Zayt w Mouneh · "+code),true);
    }
    private void deleteAccount(){
        screen(t("Account deletion","حذف الحساب","Suppression du compte"));renderDocumentBlocks(body,"account-deletion");EditText email=field(body,t("Confirm account email","أكد بريد الحساب","Confirmez votre e-mail"),"",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS),pw=field(body,t("Current password","كلمة المرور الحالية","Mot de passe actuel"),"",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        addButton(body,t("Delete account permanently","حذف الحساب نهائياً","Supprimer définitivement le compte"),()->{String e=val(email),password=pw.getText().toString();if(!e.equalsIgnoreCase(api.email())||password.isEmpty()){error(t("Confirm your account email and password.","أكد بريد الحساب وكلمة المرور.","Confirmez l’e-mail et le mot de passe."));return;}confirm(t("Permanently delete account?","حذف الحساب نهائياً؟","Supprimer définitivement le compte ?"),t("This cannot be undone. Orders may be retained as described in the privacy policy.","لا يمكن التراجع عن ذلك. قد يتم الاحتفاظ بالطلبات وفق سياسة الخصوصية.","Cette action est irréversible. Les commandes peuvent être conservées selon la politique."),()->{loading(t("Deleting account","حذف الحساب","Suppression du compte"));work(()->{client().deleteAccount(e,password);return true;},r->{dashboard=j();home();storefront.showMember(false);toast(t("Account deleted","تم حذف الحساب","Compte supprimé"));},ex->failed(t("Account deletion","حذف الحساب","Suppression du compte"),ex,this::deleteAccount));});},false);
        addButton(body,t("Contact support","اتصل بالدعم","Contacter l’assistance"),()->openRoute("/contact"),true);
    }
    private Runnable pendingNotificationConsent;
    private void notificationPreferences(){notificationPreferences(null);}
    private void notificationPreferences(Runnable afterGrant){
        boolean enabled=getPreferences(MODE_PRIVATE).getBoolean("order_notifications",false)&&ShopNotification.allowed(this);
        LinearLayout panel=col();pad(panel,4,6,4,6);
        ImageView logo=NativeDesign.roundLogo(this);
        LinearLayout.LayoutParams emblem=new LinearLayout.LayoutParams(dp(76),dp(76));emblem.gravity=Gravity.CENTER;panel.addView(logo,emblem);gap(panel,10);
        TextView title=label(t("Stay up to date","ابقَ على اطلاع","Restez informé"),20,GREEN,true);title.setGravity(Gravity.CENTER);panel.addView(title);
        gap(panel,6);
        note(panel,t("Get a confirmation when your order or shipping request is received. Pantry reminders and watched-product alerts are only for items you choose. No marketing alerts.","احصل على تأكيد عند استلام طلبك أو طلب الشحن. تذكيرات المونة وتنبيهات المنتجات للخيارات التي تحددها فقط. لا إعلانات.","Recevez une confirmation de commande ou de demande de livraison. Les rappels et alertes de produits concernent seulement vos choix. Aucune publicité."));
        note(panel,t("Sound follows your phone’s notification volume, silent mode and Do Not Disturb.","يتبع الصوت إعدادات صوت الإشعارات والوضع الصامت وعدم الإزعاج في هاتفك.","Le son suit le volume des notifications, le mode silencieux et Ne pas déranger."));
        addButton(panel,t("Phone notification settings","إعدادات إشعارات الهاتف","Réglages des notifications"),()->{
            Intent settings=new Intent(Build.VERSION.SDK_INT>=26?android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS:android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
            if(Build.VERSION.SDK_INT>=26)settings.putExtra(android.provider.Settings.EXTRA_APP_PACKAGE,getPackageName());
            else settings.setData(Uri.parse("package:"+getPackageName()));
            try{startActivity(settings);}catch(Exception ignored){}
        },false);
        new ShopSheet(this,language).heading(t("Order notifications","إشعارات الطلب","Notifications de commande")).setView(panel)
            .setNegativeButton(t("Not now","ليس الآن","Pas maintenant"),null)
            .setNeutralButton(t("Turn off","إيقاف","Désactiver"),(d,w)->getPreferences(MODE_PRIVATE).edit().putBoolean("order_notifications",false).apply())
            .setPositiveButton(enabled?t("Keep on","إبقاء التفعيل","Maintenir"):t("Allow","سماح","Autoriser"),(d,w)->{
                if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED){
                    pendingNotificationConsent=afterGrant;requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS},72);
                }else{getPreferences(MODE_PRIVATE).edit().putBoolean("order_notifications",true).apply();if(afterGrant!=null&&ShopNotification.allowed(this))afterGrant.run();}
            }).show();
    }
    @Override public void onRequestPermissionsResult(int code,String[] perms,int[] grants){
        super.onRequestPermissionsResult(code,perms,grants);
        boolean granted=grants.length>0&&grants[0]==android.content.pm.PackageManager.PERMISSION_GRANTED;
        if(code==72){
            getPreferences(MODE_PRIVATE).edit().putBoolean("order_notifications",granted).apply();
            Runnable task=pendingNotificationConsent;pendingNotificationConsent=null;if(granted&&task!=null&&!disposed)task.run();
        }
        if((code==72||code==73)&&!granted)toast(t("Notifications are off. You can enable them in phone settings.","الإشعارات متوقفة. يمكنك تفعيلها من إعدادات الهاتف.","Notifications désactivées. Vous pouvez les activer dans les réglages."));
    }
    private void receiptNotification(boolean shipping){
        if(!getPreferences(MODE_PRIVATE).getBoolean("order_notifications",false))return;
        String title=shipping?t("Shipping request received","تم استلام طلب الشحن","Demande de livraison reçue"):t("Order received","تم استلام طلبك","Commande reçue");
        String message=shipping?t("Thank you! We will contact you to arrange shipping.","شكراً! سنتواصل معك لترتيب الشحن.","Merci ! Nous vous contacterons pour organiser la livraison."):
            t("Thank you for shopping with Zayt w Mouneh. We’ll confirm your final total before dispatch.","شكراً لتسوّقك من زيت ومونة. سنؤكد المبلغ النهائي قبل الإرسال.","Merci de votre achat chez Zayt w Mouneh. Nous confirmerons le total avant l’expédition.");
        boolean orders=!shipping&&api!=null&&api.signed();String route=orders?"/account#orders":"/contact";
        ShopNotification.post(this,ShopNotification.RECEIPTS,language,shipping?"shipping":"order",shipping?39:38,title,message,
            orders?t("View orders","عرض الطلبات","Voir les commandes"):t("Contact shop","اتصل بالمتجر","Contacter la boutique"),ShopNotification.open(this,route,shipping?"shipping":"order"));
    }
    private void share(String text){Intent i=new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,text);startActivity(Intent.createChooser(i,t("Share","شارك","Partager")));}
    private boolean legalAvailable(){try(InputStream t=getAssets().open("native/docs/terms-"+language+".txt");InputStream p=getAssets().open("native/docs/privacy-"+language+".txt")){return t.read()!=-1&&p.read()!=-1;}catch(Exception e){return false;}}
    private String documentText(String slug){if(!Arrays.asList("terms","privacy","account-deletion","about","contact","returns","recipes","wholesale","gift").contains(slug))return "";try(InputStream in=getAssets().open("native/docs/"+slug+"-"+language+".txt")){return NativeCatalogueSync.read(in);}catch(Exception ex){return t("Content is temporarily unavailable.","المحتوى غير متاح مؤقتاً.","Contenu temporairement indisponible.");}}
    private JSONArray documentBlocks(String slug){if(!Arrays.asList("terms","privacy","account-deletion").contains(slug))return new JSONArray();try(InputStream in=getAssets().open("native/docs/"+slug+"-"+language+".json")){return new JSONArray(NativeCatalogueSync.read(in));}catch(Exception e){return new JSONArray();}}
    private static String deliveryTotal(long net,boolean free){return free?money(net):money(net+400)+"–"+money(net+600);}
    private String deliveryNotice(){
        return t("Delivery is estimated at $4–$6. We confirm the fee before dispatch.",
            "تُقدّر كلفة التوصيل بين ٤ و٦ دولارات ونؤكدها قبل الإرسال.",
            "Livraison estimée entre 4 et 6 $. Nous les confirmons avant l’expédition.");
    }
    private void paragraphs(LinearLayout target,String value){if(value==null||value.isEmpty())return;TextView p=label(value,15,INK,false);p.setLineSpacing(dp(3),1.09f);target.addView(p);gap(target,11);}
    private boolean largeReading;
    private void readable(View node){
        if(node instanceof TextView){
            TextView v=(TextView)node;
            float sp=v.getTextSize()/getResources().getDisplayMetrics().scaledDensity;
            v.setTextSize(Math.max(16,sp)+(largeReading?3:0));
            v.setLineSpacing(dp(4),1.12f);v.setTextIsSelectable(true);
            v.setTextDirection(language.equals("ar")?View.TEXT_DIRECTION_RTL:View.TEXT_DIRECTION_LTR);
            if(Build.VERSION.SDK_INT>=28&&sp>=18)v.setAccessibilityHeading(true);
        }else if(node instanceof ViewGroup){
            ViewGroup group=(ViewGroup)node;
            for(int i=0;i<group.getChildCount();i++)readable(group.getChildAt(i));
        }
    }
    private void renderDocumentBlocks(LinearLayout target,String slug){
        ArrayList<String> topics=new ArrayList<>();
        ArrayList<View> anchors=new ArrayList<>();
        LinearLayout tools=row();
        TextView index=button(t("Contents","الفهرس","Sommaire"),()->{
            if(topics.isEmpty())return;
            new ShopSheet(this,language).heading(t("Jump to section","انتقل إلى القسم","Aller à la section"))
                .setItems(topics.toArray(new String[0]),(d,i)->pageScroll.scrollTo(0,anchors.get(i).getTop())).show();
        },true);
        tools.addView(index,new LinearLayout.LayoutParams(0,-2,1));
        TextView scale=button(largeReading?"A−":"A+",()->{
            float ratio=pageScroll.getScrollY()/(float)Math.max(1,body.getHeight());
            largeReading=!largeReading;document(slug);
            ScrollView current=pageScroll;LinearLayout content=body;
            current.post(()->current.scrollTo(0,(int)(ratio*content.getHeight())));
        },false);
        scale.setContentDescription(t("Change text size","تغيير حجم النص","Taille du texte"));
        tools.addView(scale,new LinearLayout.LayoutParams(dp(62),-2));
        tools.addView(button(t("↑ Top","↑ أعلى","↑ Haut"),()->pageScroll.smoothScrollTo(0,0),false));
        if(target==body&&!slug.equals("account-deletion"))footer.addView(tools);
        JSONArray blocks=documentBlocks(slug);if(blocks.length()==0){paragraphs(target,documentText(slug));readable(target);index.setVisibility(View.GONE);return;}
        LinearLayout section=null;
        for(int i=0;i<blocks.length();i++){JSONObject block=blocks.optJSONObject(i);if(block==null)continue;String kind=block.optString("kind"),value=block.optString("text");if(value.isEmpty())continue;
            if(kind.equals("title")||kind.equals("heading")){section=card(target);topics.add(value);anchors.add(section);
                if(slug.equals("terms")&&(value.equals("Mouneh Points Program Rules")||value.equals(t("Mouneh Points Program Rules","قواعد برنامج نقاط المونة","Règles du programme Mouneh Points"))))section.setTag("terms-rewards");
                TextView head=label(value,kind.equals("title")?23:19,GREEN,true);section.addView(head);gap(section,9);View rule=new View(this);rule.setBackgroundColor(0xffdcc586);section.addView(rule,new LinearLayout.LayoutParams(-1,dp(1)));gap(section,11);}
            else if(kind.equals("notice")){LinearLayout notice=card(target);note(notice,value);section=null;}
            else if(kind.equals("meta")){
                if(section==null)section=card(target);
                TextView metadata=label(value,14,GREEN,false);section.addView(metadata);gap(section,4);
            }else if(kind.equals("rowTitle")&&i+2<blocks.length()&&"cell".equals(blocks.optJSONObject(i+1).optString("kind"))&&"cell".equals(blocks.optJSONObject(i+2).optString("kind"))){
                if(section==null)section=card(target);
                LinearLayout table=col();table.setBackground(shape(PAPER,10,true));section.addView(table);
                String[] headers={t("Points","النقاط","Points"),t("Voucher","القسيمة","Bon"),t("Minimum order","الحد الأدنى للطلب","Commande min.")};
                rewardTableRow(table,headers,true,0);
                int row=0;
                while(i+2<blocks.length()&&"rowTitle".equals(blocks.optJSONObject(i).optString("kind"))&&"cell".equals(blocks.optJSONObject(i+1).optString("kind"))&&"cell".equals(blocks.optJSONObject(i+2).optString("kind"))){
                    String[] values={rewardCell(blocks.optJSONObject(i).optString("text"),false),rewardCell(blocks.optJSONObject(i+1).optString("text"),true),rewardCell(blocks.optJSONObject(i+2).optString("text"),true)};
                    rewardTableRow(table,values,false,row++);i+=3;
                }
                i--;gap(section,12);
            }else if(kind.equals("summary")||kind.equals("rowTitle")||kind.equals("subheading")){
                if(section==null||kind.equals("summary"))section=card(target);
                else gap(section,8);
                TextView titleBar=label(value,18,NativeDesign.DEEP,true);
                titleBar.setBackground(shape(NativeDesign.SOFT,12,false));pad(titleBar,12,8,12,8);
                section.addView(titleBar,new LinearLayout.LayoutParams(-1,-2));gap(section,9);
            }else{if(section==null)section=card(target);if(kind.equals("bullet")){LinearLayout line=row();line.setGravity(Gravity.TOP);TextView bullet=label("•",16,GREEN,true);line.addView(bullet,new LinearLayout.LayoutParams(dp(20),-2));TextView text=label(value,15,INK,false);line.addView(text,new LinearLayout.LayoutParams(0,-2,1));section.addView(line);gap(section,7);}else{paragraphs(section,value);}}
        }
        readable(target);if(topics.size()<2)index.setVisibility(View.GONE);
    }
    private static String rewardCell(String raw,boolean currency){
        int separator=raw.indexOf(" · ");String value=separator<0?raw:raw.substring(separator+3);
        java.util.regex.Matcher number=java.util.regex.Pattern.compile("[0-9]+(?:[.,][0-9]+)?").matcher(value);
        return number.find()?(currency?"$":"")+number.group():value;
    }
    private void rewardTableRow(LinearLayout table,String[] cells,boolean header,int index){
        boolean stacked=getResources().getConfiguration().fontScale>1.4f||getResources().getConfiguration().screenWidthDp<320;
        if(stacked&&header)return;
        LinearLayout line=stacked?col():row();line.setGravity(Gravity.CENTER_VERTICAL);
        line.setBackgroundColor(header?GREEN:index%2==0?NativeDesign.SOFT:PAPER);
        String[] titles={t("Points","النقاط","Points"),t("Voucher","القسيمة","Bon"),t("Minimum order","الحد الأدنى للطلب","Commande min.")};
        for(int c=0;c<cells.length;c++){
            TextView value=label(stacked?titles[c]+" · "+cells[c]:cells[c],header?12:14,header?Color.WHITE:INK,c==0||header);
            value.setGravity(stacked?Gravity.START:Gravity.CENTER);pad(value,stacked?10:4,stacked?4:9,stacked?10:4,stacked?4:9);
            line.addView(value,stacked?new LinearLayout.LayoutParams(-1,-2):new LinearLayout.LayoutParams(0,-2,c==2?1.18f:c==0?.78f:1f));
        }
        table.addView(line,new LinearLayout.LayoutParams(-1,-2));
    }
    private void legalDialog(String slug){ScrollView sc=new ScrollView(this);LinearLayout contents=col();pad(contents,12,9,12,10);contents.setBackgroundColor(CREAM);renderDocumentBlocks(contents,slug);sc.addView(contents);new ShopSheet(this,language).heading(slug.equals("terms")?t("Terms of service","شروط الخدمة","Conditions"):t("Privacy policy","سياسة الخصوصية","Confidentialité")).setView(sc).setPositiveButton(android.R.string.ok,null).show();}
    private void gifts(){
        loading(t("Gift boxes","صناديق الهدايا","Coffrets cadeaux"));work(()->currentCatalogue(false),rows->{screen(t("Gift boxes","صناديق الهدايا","Coffrets cadeaux"));editorialHeader("gift-hero.webp",t("A thoughtful gift","هدية من القلب","Un cadeau attentionné"),t("Made from the Lebanese pantry.","من المونة اللبنانية.","Issu de la mouneh libanaise."));LinearLayout custom=card(body);heading(custom,t("Build your own gift","حضّر هديتك","Composez votre coffret"));
        note(custom,t("Choose products, then select “Send this basket as a gift” at checkout in Lebanon. Add a card and choose the wrapping.","اختر المنتجات ثم حدّد «أرسل هذه السلّة كهدية» عند إتمام الطلب في لبنان وأضف بطاقة واختر التغليف.","Choisissez vos produits puis « Offrir ce panier » à la commande au Liban pour ajouter une carte et choisir l’emballage."));
        custom.addView(goldButton(t("Choose products","اختر المنتجات","Choisir les produits"),()->openRoute("/shop")));
        heading(body,t("Festive gift boxes","صناديق الهدايا","Coffrets festifs"));ArrayList<JSONObject> gifts=new ArrayList<>();for(JSONObject x:rows.values())if(x.optString("id").startsWith("festive-gift-box"))gifts.add(x);gifts.sort(Comparator.comparing(x->x.optString("id")));for(JSONObject x:gifts){LinearLayout c=card(body);c.addView(picture(x.optString("id"),192));gap(c,8);heading(c,pn(x));double[] price=NativeCatalogueSync.price(x);if(price!=null)note(c,money(Math.round(price[0]*100)));c.addView(goldButton(t("Choose gift","اختر هدية","Choisir un cadeau"),()->openRoute("/product/"+x.optString("id"))));}addButton(body,t("Ask about custom gifts","اسأل عن هدايا مخصصة","Demander un cadeau personnalisé"),()->openRoute("/contact"),false);},e->failed(t("Gift boxes","صناديق الهدايا","Coffrets cadeaux"),e,this::gifts));
    }
    private JSONArray recipeData(){try(InputStream in=getAssets().open("native/recipes.json")){return new JSONArray(NativeCatalogueSync.read(in));}catch(Exception e){return new JSONArray();}}
    private String recipeTime(JSONObject r){return (r.optInt("prep")+r.optInt("cook"))+" "+t("min","دقيقة","min")+" · "+r.optInt("serves")+" "+t("servings","حصص","portions");}
    private String cookbookCategory(String category){
        switch(category){
            case "Mains":return t("Main dishes","الأطباق الرئيسية","Plats principaux");
            case "Mezze":return t("Mezze","المازة","Mezzés");
            case "Breakfast":return t("Breakfast & breads","الفطور والمخبوزات","Petits-déjeuners et pains");
            case "Salads":return t("Salads","السلطات","Salades");
            case "Desserts":return t("Desserts","الحلويات","Desserts");
            default:return t("All recipes","الكل","Toutes les recettes");
        }
    }
    private void recipes(){
        screen(t("Recipes","وصفات","Recettes"));JSONArray list=recipeData();
        String[] cats={"","Mains","Mezze","Salads","Breakfast","Desserts"};
        String[] names=new String[cats.length];for(int i=0;i<names.length;i++)names[i]=cookbookCategory(cats[i]);
        EditText search=new EditText(this);search.setHint(t("Find a recipe or ingredient","ابحث عن وصفة أو مكوّن","Recette ou ingrédient"));
        search.setSingleLine(true);search.setTextSize(15);search.setTextColor(INK);search.setHintTextColor(MUTED);NativeDesign.style(search,false,language.equals("ar"));
        search.setBackground(shape(Color.WHITE,16,true));pad(search,12,10,12,10);body.addView(search,new LinearLayout.LayoutParams(-1,dp(52)));gap(body,8);
        int[] selected={0};TextView filter=button(names[0]+"  ▾",()->{},false);body.addView(filter);gap(body,14);
        LinearLayout results=col();body.addView(results);
        ArrayList<String> index=new ArrayList<>();
        for(int i=0;i<list.length();i++){
            JSONObject item=list.optJSONObject(i);
            index.add(normalizedArea(item.optString("titleEn")+" "+item.optString("titleAr")+" "+item.optString("titleFr")+" "+item.optJSONArray("ingredients")+" "+item.optJSONArray("ingredientsFr")));
        }
        Runnable draw=()->{
            results.removeAllViews();String key=normalizedArea(val(search));
            for(int i=0;i<list.length();i++){
                JSONObject r=list.optJSONObject(i);String category=r.optString("category");
                if((selected[0]!=0&&!category.equals(cats[selected[0]]))||!index.get(i).contains(key))continue;
                LinearLayout line=row();pad(line,12,15,12,15);
                TextView art=label(r.optString("icon"),26,INK,false);art.setGravity(Gravity.CENTER);
                art.setBackground(shape(category.equals("Desserts")?0xfffae4da:category.equals("Breakfast")?0xffffebbc:NativeDesign.SOFT,18,false));
                line.addView(art,new LinearLayout.LayoutParams(dp(54),dp(62)));
                LinearLayout copy=col();pad(copy,10,0,10,0);copy.addView(label(cookbookCategory(category),12,GREEN,true));gap(copy,3);
                copy.addView(label(localized(r,"title",""),17,INK,true));gap(copy,5);
                copy.addView(label(recipeTime(r),12,MUTED,false));line.addView(copy,new LinearLayout.LayoutParams(0,-2,1));
                line.addView(new NativeDesign.Icon(this,"chevron",GREEN),new LinearLayout.LayoutParams(dp(18),dp(18)));
                NativeDesign.action(line,localized(r,"title","")+" · "+recipeTime(r),()->openRoute("/recipes/"+r.optString("id")),PAPER,18,LINE);
                results.addView(line);gap(results,9);
            }
            if(results.getChildCount()==0)note(results,t("No recipes found.","لم نجد وصفات.","Aucune recette trouvée."));
        };
        filter.setOnClickListener(v->new ShopSheet(this,language).heading(names[0]).setSingleChoiceItems(names,selected[0],(d,i)->{selected[0]=i;filter.setText(names[i]+"  ▾");draw.run();}).show());
        search.addTextChangedListener(new android.text.TextWatcher(){
            public void beforeTextChanged(CharSequence s,int a,int b,int c){}
            public void onTextChanged(CharSequence s,int a,int b,int c){results.removeCallbacks(draw);results.postDelayed(draw,170);}
            public void afterTextChanged(android.text.Editable e){}
        });draw.run();
    }
    private void recipeBasket(JSONArray ingredients){
        String title=t("Shop ingredients","تسوّق المكونات","Acheter les ingrédients");loading(title);
        work(()->currentCatalogue(true),products->{
            screen(title);LinkedHashMap<CheckBox,Line> options=new LinkedHashMap<>();
            note(body,t("Select the packs you need. Quantities are for shopping, not cooking.","حدّد العبوات المطلوبة للتسوّق. المقادير مذكورة في الوصفة.","Sélectionnez les formats à acheter. Les quantités à cuisiner figurent dans la recette."));
            TextView add=goldButton("",()->{});footer.addView(add);
            Runnable update=()->{long sum=0;for(Map.Entry<CheckBox,Line> e:options.entrySet())if(e.getKey().isChecked())sum+=e.getValue().lastCents;
                add.setText(t("Add to basket","أضف إلى السلة","Ajouter au panier")+" · "+money(sum));add.setContentDescription(add.getText());add.setEnabled(sum>0);add.setAlpha(sum>0?1f:.45f);};
            Set<String> seen=new HashSet<>();
            for(int k=0;k<ingredients.length();k++){
                JSONArray row=ingredients.optJSONArray(k);if(row==null)continue;
                String id=row.optString(2);JSONObject p=products.get(id);if(!safeProduct(p)||!seen.add(id))continue;
                ArrayList<Line> packs=new ArrayList<>();ArrayList<String> names=new ArrayList<>();JSONArray variants=arr(p,"variants");
                for(int i=0;i<variants.length();i++){
                    JSONObject v=variants.optJSONObject(i);if(cents(v)<=0||v.optString("id").isEmpty())continue;
                    packs.add(new Line(id,v.optString("id"),1,cents(v)));names.add(size(v)+" · "+money(cents(v)));
                }
                if(packs.isEmpty())continue;
                LinearLayout box=card(body);CheckBox include=toggle(box,pn(p));include.setChecked(true);options.put(include,packs.get(0));
                include.setOnCheckedChangeListener((v,on)->update.run());
                Spinner pick=choiceField();styleSpinner(pick);pick.setAdapter(selectAdapter(names));box.addView(pick);
                pick.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
                    public void onItemSelected(AdapterView<?> parent,View view,int pos,long key){options.put(include,packs.get(pos));update.run();}
                    public void onNothingSelected(AdapterView<?> parent){}
                });
            }
            if(options.isEmpty())note(body,t("No ingredients available to order.","لا توجد مكونات متاحة للطلب.","Aucun ingrédient disponible."));
            update.run();add.setOnClickListener(v->{
                LinkedHashMap<String,Line> changes=new LinkedHashMap<>(basket);
                for(Map.Entry<CheckBox,Line> option:options.entrySet())if(option.getKey().isChecked()){
                    Line pack=option.getValue(),old=changes.get(pack.key());
                    if(old!=null&&(old.qty>=99||old.lastCents!=pack.lastCents)){error(t("Review basket prices and quantities.","راجع الأسعار والكميات في السلة.","Vérifiez les quantités et les prix du panier."));return;}
                    changes.put(pack.key(),new Line(pack.product,pack.variant,old==null?1:old.qty+1,pack.lastCents));
                }
                if(changes.size()>100){error(t("Basket full","السلة ممتلئة","Panier plein"));return;}
                basket.putAll(changes);saveBasket();openRoute("/basket");
            });
        },e->failed(title,e,()->recipeBasket(ingredients)));
    }
    private void recipeDetail(String id){
        JSONArray list=recipeData();JSONObject r=null;for(int i=0;i<list.length();i++){JSONObject item=list.optJSONObject(i);if(item!=null&&id.equals(item.optString("id"))){r=item;break;}}
        if(r==null){recipes();return;}screen(t("Recipe","وصفة","Recette"));editorialHeader(null,r.optString("icon")+"  "+localized(r,"title",id),t("Prep ","تحضير ","Préparation ")+r.optInt("prep")+t(" min · Cook "," دقيقة · طهي "," min · Cuisson ")+r.optInt("cook")+t(" min"," دقيقة"," min")+"\n"+recipeTime(r));paragraphs(body,localized(r,"intro",""));LinearLayout ingredientsCard=card(body);heading(ingredientsCard,t("Ingredients","المكونات","Ingrédients"));JSONArray ingredients=arr(r,"ingredients"),fr=arr(r,"ingredientsFr");
        for(int i=0;i<ingredients.length();i++){JSONArray a=ingredients.optJSONArray(i);if(a==null)continue;String value=language.equals("fr")?fr.optString(i,a.optString(0)):a.optString(language.equals("ar")?1:0,a.optString(0));String product=a.optString(2);LinearLayout line=row();TextView text=label(value,15,INK,false);line.addView(text,new LinearLayout.LayoutParams(0,-2,1));if(NativeCatalogueSync.validId(product))line.addView(icon("plus",t("Shop ingredient","تسوّق المكوّن","Acheter l’ingrédient"),()->openRoute("/product/"+product),NativeDesign.SOFT,GREEN),new LinearLayout.LayoutParams(dp(44),dp(44)));ingredientsCard.addView(line);gap(ingredientsCard,6);}
        LinearLayout method=card(body);heading(method,t("Method","طريقة التحضير","Préparation"));JSONArray steps=arr(r,language.equals("ar")?"stepsAr":language.equals("fr")?"stepsFr":"stepsEn");if(steps.length()==0)steps=arr(r,"stepsEn");for(int i=0;i<steps.length();i++){LinearLayout line=row();line.setGravity(Gravity.TOP);TextView number=label(String.valueOf(i+1),14,GREEN,true);number.setBackground(shape(NativeDesign.SOFT,12,false));number.setGravity(Gravity.CENTER);line.addView(number,new LinearLayout.LayoutParams(dp(30),dp(30)));TextView text=label(steps.optString(i),15,INK,false);pad(text,10,0,0,0);line.addView(text,new LinearLayout.LayoutParams(0,-2,1));method.addView(line);gap(method,12);}for(String key:new String[]{"tip","storage","allergens"}){
            String copy=localized(r,key,"");if(copy.isEmpty())continue;
            LinearLayout box=card(body);heading(box,key.equals("tip")?t("Cooking tips","نصائح","Conseils"):key.equals("storage")?t("Storage","الحفظ","Conservation"):t("Allergens","مسببات الحساسية","Allergènes"));paragraphs(box,copy);
        }
        footer.addView(goldButton(t("Shop ingredients","تسوّق المكونات","Acheter les ingrédients"),()->openRoute("/pantry/"+id)));
    }
    private void callShop(){try{startActivity(new Intent(Intent.ACTION_DIAL,Uri.parse("tel:+96181581230")));}catch(Exception e){toast("+961 81 581 230");}}
    private void whatsappShop(){try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse("whatsapp://send?phone=96181581230")));}catch(Exception e){error(t("WhatsApp is not available. You can call +961 81 581 230.","واتساب غير متاح. يمكنك الاتصال على +961 81 581 230.","WhatsApp n’est pas disponible. Appelez le +961 81 581 230."));}}
    private void supportActions(LinearLayout target){target.addView(goldButton(t("Chat on WhatsApp","تواصل عبر واتساب","Discuter sur WhatsApp"),this::whatsappShop),new LinearLayout.LayoutParams(-1,-2));gap(target,8);addButton(target,t("Call the shop","اتصل بالمتجر","Appeler la boutique"),this::callShop,false);}
    private void supportCard(String heading,String copy){LinearLayout c=card(body);heading(c,heading);paragraphs(c,copy);}
    private void story(){
        screen(t("Our story","قصتنا","Notre histoire"));
        JSONObject story=j();try(InputStream in=getAssets().open("native/story.json")){story=object(new JSONObject(NativeCatalogueSync.read(in)),language);}catch(Exception ignored){}
        editorialHeader("story-shop.webp",story.optString("title",t("Since 2006","منذ 2006","Depuis 2006")),t("Zayt w Mouneh · Since 2006","زيت ومونة · منذ 2006","Zayt w Mouneh · Depuis 2006"));
        JSONArray text=arr(story,"paragraphs");if(text.length()>0){LinearLayout c=card(body);heading(c,t("Our heritage","تراثنا","Notre héritage"));for(int i=0;i<Math.min(2,text.length());i++)paragraphs(c,text.optString(i));}
        heading(body,t("Inside our shop","داخل محلّنا","Dans notre boutique"));LinearLayout gallery=row();LinearLayout a=col(),b=col();imageBanner(a,"story-shelves.webp",118);imageBanner(b,"craft-jars.webp",118);LinearLayout.LayoutParams pa=new LinearLayout.LayoutParams(0,-2,1);pa.setMarginEnd(dp(8));gallery.addView(a,pa);gallery.addView(b,new LinearLayout.LayoutParams(0,-2,1));body.addView(gallery,new LinearLayout.LayoutParams(-1,-2));gap(body,15);
        if(text.length()>2){LinearLayout c=card(body);heading(c,t("Our promise","وعدنا","Notre engagement"));for(int i=2;i<text.length();i++)paragraphs(c,text.optString(i));}
        addButton(body,t("Discover the pantry","اكتشف المونة","Découvrir la boutique"),()->openRoute("/shop"),true);addButton(body,t("Visit or contact us","زورونا أو تواصلوا معنا","Nous rendre visite ou nous contacter"),()->openRoute("/contact"),false);
    }
    private void contact(){
        screen(t("Contact","اتصل بنا","Contact"));editorialHeader("store-sign.webp",t("We’re here to help","نحن هنا لمساعدتك","Nous sommes là pour vous"),t("Product questions, delivery, gifts or orders.","استفسارات المنتجات والتوصيل والهدايا والطلبات.","Questions sur les produits, livraisons, cadeaux ou commandes."));
        LinearLayout c=card(body);heading(c,t("Reach us directly","تواصل معنا مباشرة","Contactez-nous directement"));TextView phone=label("+961 81 581 230",21,GREEN,true);phone.setTextDirection(View.TEXT_DIRECTION_LTR);c.addView(phone);gap(c,12);supportActions(c);
        LinearLayout place=card(body);heading(place,t("Visit our shop","زوروا محلّنا","Visitez notre boutique"));paragraphs(place,t("Sebline, Lebanon","سبلين، لبنان","Sebline, Liban"));paragraphs(place,t("Mon–Sat 9:00–20:00 · Sun 12:00–20:00","الاثنين–السبت 9:00–20:00 · الأحد 12:00–20:00","Lun–sam 9h–20h · dim 12h–20h"));addButton(place,t("Delivery and returns","التوصيل والإرجاع","Livraison et retours"),()->openRoute("/returns"),false);
    }
    private void returns(){
        screen(t("Delivery and returns","التوصيل والإرجاع","Livraison et retours"));editorialHeader(null,t("Customer care","خدمة الزبائن","Service client"),t("Delivery, product issues and help with your order.","التوصيل ومشاكل المنتجات والمساعدة في طلبك.","Livraison, problèmes de produits et aide avec votre commande."));
        supportCard(t("Delivery","التوصيل","Livraison"),deliveryNotice()+" "+t("For international delivery, request a shipping quote at checkout.","للشحن الدولي، اطلب عرض سعر عند إتمام الطلب.","Pour une livraison internationale, demandez un devis à la commande."));
        supportCard(t("Report an issue within 24 hours","أبلغ عن مشكلة خلال 24 ساعة","Signalez un problème sous 24 heures"),t("Genuine product or order problems only: damaged, broken or leaking items; incorrect or missing products; quality or safety concerns. No change-of-mind returns.","المشاكل الفعلية في المنتج أو الطلب فقط: منتجات تالفة أو مكسورة أو تسرّب، منتجات ناقصة أو غير صحيحة، أو مشاكل الجودة والسلامة. لا إرجاع بسبب تغيير الرأي.","Uniquement les problèmes réels de produit ou de commande : produits endommagés, cassés ou qui fuient, produits incorrects ou manquants, problèmes de qualité ou de sécurité. Pas de retour pour changement d’avis."));
        LinearLayout c=card(body);heading(c,t("Get help with an order","مساعدة بشأن طلب","Obtenir de l’aide pour une commande"));note(c,t("Have your order reference ready so the shop can verify your request.","جهّز رقم طلبك حتى يتمكن المتجر من التحقق من طلبك.","Préparez votre référence de commande pour permettre à la boutique de vérifier votre demande."));supportActions(c);addButton(c,t("My orders","طلباتي","Mes commandes"),()->openRoute("/account#orders"),false);addButton(body,t("Read terms of service","اقرأ شروط الخدمة","Lire les conditions"),()->openRoute("/terms"),false);
    }
    private void enquiry(){
        LinearLayout form=card(body);heading(form,t("Request a wholesale quote","طلب عرض سعر للجملة","Demander un devis"));
        int txt=InputType.TYPE_CLASS_TEXT;
        EditText business=field(form,t("Business name","اسم المؤسسة","Entreprise"),"",txt);
        EditText person=field(form,t("Contact name","اسم المسؤول","Personne à contacter"),"",txt);
        String[] businessTypeKeys={"","restaurant","cafe","bakery","catering","grocery_store","minimarket","specialty_food_shop","hotel_hospitality","corporate_office","distributor","other"};
        Spinner businessType=options(form,t("Business type","نوع النشاط","Type d’activité"),t("—","—","—"),t("Restaurant","مطعم","Restaurant"),t("Café","مقهى","Café"),t("Bakery","مخبز","Boulangerie"),t("Catering","تموين","Traiteur"),t("Grocery store","متجر بقالة","Épicerie"),t("Minimarket","ميني ماركت","Minimarket"),t("Specialty food shop","متجر أغذية متخصص","Commerce alimentaire spécialisé"),t("Hotel / hospitality","فندق / ضيافة","Hôtel / hôtellerie"),t("Corporate / office","شركة / مكتب","Entreprise / bureau"),t("Distributor","موزّع","Distributeur"),t("Other","أخرى","Autre"));businessType.setSelection(0);
        EditText custom=field(form,t("If other, specify","إذا كان غير ذلك، حدّد","Si autre, précisez"),"",txt);
        EditText phone=field(form,t("Phone","الهاتف","Téléphone"),"",InputType.TYPE_CLASS_PHONE);
        EditText mail=field(form,t("Email","البريد الإلكتروني","E-mail"),"",txt|InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        EditText place=field(form,t("Delivery location","مكان التوصيل","Lieu de livraison"),"",txt);
        EditText link=field(form,t("Website or Instagram","الموقع أو إنستغرام","Site ou Instagram"),"",txt);
        heading(form,t("Products and quantities","المنتجات والكميات","Produits et quantités"));
        Map<View,JSONObject> picks=new LinkedHashMap<>();
        LinearLayout chosen=col();form.addView(chosen);
        TextView browse=button(t("Select product and size","اختر المنتج والحجم","Choisir un produit et un format"),()->{},false);
        form.addView(browse);
        browse.setOnClickListener(view->{
            browse.setEnabled(false);
            work(()->currentCatalogue(false),rows->{
                browse.setEnabled(true);
                ArrayList<String> labels=new ArrayList<>();ArrayList<JSONObject> values=new ArrayList<>();
                for(JSONObject p:rows.values()){
                    JSONArray variants=arr(p,"variants");
                    for(int i=0;i<Math.max(1,variants.length());i++){
                        JSONObject v=variants.optJSONObject(i);String format=v==null?"":size(v);
                        labels.add(pn(p)+" · "+format);
                        values.add(j("product_id",p.optString("id"),"product_name_snapshot",pn(p),"selected_variant",format,"notes",""));
                    }
                }
                ShopSheet dialog=new ShopSheet(this,language).heading(browse.getText()).setNegativeButton(android.R.string.cancel,null);
                LinearLayout panel=col();pad(panel,16,8,16,8);EditText search=field(panel,t("Search","بحث","Rechercher"),"",txt);
                ListView list=new ListView(this);ArrayAdapter<String> choices=new ArrayAdapter<>(this,android.R.layout.simple_list_item_1,new ArrayList<>(labels));
                list.setAdapter(choices);panel.addView(list,new LinearLayout.LayoutParams(-1,dp(280)));dialog.setView(panel);
                search.addTextChangedListener(new android.text.TextWatcher(){
                    public void beforeTextChanged(CharSequence s,int start,int count,int after){}
                    public void onTextChanged(CharSequence s,int start,int before,int count){choices.getFilter().filter(s);}
                    public void afterTextChanged(android.text.Editable e){}
                });
                list.setOnItemClickListener((parent,row,pos,id)->{
                    String title=choices.getItem(pos);int index=labels.indexOf(title);if(index<0)return;
                    dialog.dismiss();LinearLayout entry=col();chosen.addView(entry);heading(entry,title);
                    EditText qty=field(entry,t("Quantity","الكمية","Quantité"),"1",InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_FLAG_DECIMAL);
                    LinearLayout formUnit=entry;
                    String[] unitsKeys={"units","cases","kilograms","bottles","packs","other"};
        Spinner units=options(formUnit,t("Unit","الوحدة","Unité"),t("Units","وحدات","Unités"),t("Cases","كراتين","Caisses"),t("Kilograms","كيلوغرامات","Kilogrammes"),t("Bottles","عبوات","Bouteilles"),t("Packs","حزم","Paquets"),t("Other","أخرى","Autre"));units.setSelection(0);
                    picks.put(entry,values.get(index));entry.setTag(new Object[]{qty,units,unitsKeys});
                    addButton(entry,t("Remove","إزالة","Retirer"),()->{chosen.removeView(entry);picks.remove(entry);},false);
                });dialog.show();
            },e->{browse.setEnabled(true);error(problem(e));});
        });
        EditText other=field(form,t("Other products and quantities","منتجات وكميات أخرى","Autres produits et quantités"),"",txt);
        String[] frequencyKeys={"one_time","weekly","biweekly","monthly","seasonal","not_sure"};
        Spinner frequency=options(form,t("Frequency","التكرار","Fréquence"),t("One-time purchase","شراء لمرة واحدة","Achat ponctuel"),t("Weekly","أسبوعياً","Chaque semaine"),t("Every two weeks","كل أسبوعين","Toutes les deux semaines"),t("Monthly","شهرياً","Chaque mois"),t("Seasonal","موسمياً","Saisonnier"),t("Not sure yet","غير متأكد بعد","Pas encore sûr"));frequency.setSelection(5);
        String[] timingKeys={"asap","within_week","within_2_4_weeks","more_than_month","exploring"};
        Spinner timing=options(form,t("First order","أول طلب","Première commande"),t("As soon as possible","في أقرب وقت","Dès que possible"),t("Within 1 week","خلال أسبوع","Sous 1 semaine"),t("Within 2–4 weeks","خلال 2–4 أسابيع","Sous 2–4 semaines"),t("More than a month from now","بعد أكثر من شهر","Dans plus d’un mois"),t("Just exploring for now","أستكشف الخيارات حالياً","Je me renseigne pour le moment"));timing.setSelection(4);
        heading(form,t("Priorities","الأولويات","Priorités"));
        Map<String,CheckBox> priorities=new LinkedHashMap<>();
        priorities.put("product_quality",toggle(form,t("Product quality","جودة المنتجات","Qualité des produits")));
        priorities.put("consistent_supply",toggle(form,t("Consistent supply","استمرارية التوريد","Régularité de l’approvisionnement")));
        priorities.put("lebanese_origin",toggle(form,t("Lebanese origin","المنشأ اللبناني","Origine libanaise")));
        priorities.put("wholesale_pricing",toggle(form,t("Wholesale pricing","أسعار الجملة","Tarification professionnelle")));
        priorities.put("bulk_packaging",toggle(form,t("Bulk packaging","تعبئة بالجملة","Conditionnement en gros")));
        priorities.put("delivery_reliability",toggle(form,t("Delivery reliability","موثوقية التوصيل","Fiabilité de la livraison")));
        priorities.put("product_variety",toggle(form,t("Product variety","تنوع المنتجات","Variété des produits")));
        priorities.put("recurring_ordering",toggle(form,t("Recurring ordering","الطلبات المتكررة","Commandes récurrentes")));
        priorities.put("other",toggle(form,t("Other","أخرى","Autre")));
        EditText notes=field(form,t("Notes","ملاحظات","Remarques"),"",txt);
        String[] contactKeys={"whatsapp","phone","email"};
        Spinner contact=options(form,t("Preferred contact","وسيلة التواصل","Contact souhaité"),t("WhatsApp","واتساب","WhatsApp"),t("Phone","هاتف","Téléphone"),t("Email","بريد إلكتروني","E-mail"));contact.setSelection(0);
        CheckBox consent=toggle(form,t("I agree to be contacted about this inquiry.","أوافق على التواصل معي بخصوص هذا الطلب.","J’accepte d’être contacté pour cette demande."));
        String key=UUID.randomUUID().toString();
        form.addView(goldButton(t("Review inquiry","مراجعة الطلب","Vérifier la demande"),()->{
            if(submitting)return;
            String type=businessTypeKeys[businessType.getSelectedItemPosition()],method=contactKeys[contact.getSelectedItemPosition()];
            if(val(business).isEmpty()||val(person).isEmpty()||type.isEmpty()||("other".equals(type)&&val(custom).isEmpty())||
                !val(phone).replaceAll("\\D","").matches("[0-9]{7,20}")||val(place).isEmpty()||(!val(mail).isEmpty()||method.equals("email"))&&!android.util.Patterns.EMAIL_ADDRESS.matcher(val(mail)).matches()||
                (picks.isEmpty()&&val(other).isEmpty())||!consent.isChecked()){
                error(t("Check the business, contact, location, products and consent.","تحقق من بيانات المؤسسة والتواصل والموقع والمنتجات والموافقة.","Vérifiez entreprise, contact, lieu, produits et consentement."));return;
            }
            JSONArray items=new JSONArray(),prefs=new JSONArray();StringBuilder summary=new StringBuilder(val(business)+"\n"+val(phone)+"\n"+val(place));
            for(Map.Entry<View,JSONObject> pair:picks.entrySet()){
                Object[] controls=(Object[])pair.getKey().getTag();double number;
                try{number=Double.parseDouble(val((EditText)controls[0]).replace(',','.'));}catch(Exception ex){number=0;}
                if(!(number>0&&number<=1000000)){error(t("Check quantities.","تحقق من الكميات.","Vérifiez les quantités."));return;}
                Spinner picker=(Spinner)controls[1];JSONObject item=pair.getValue();
                try{item.put("requested_quantity",number);item.put("requested_unit",((String[])controls[2])[picker.getSelectedItemPosition()]);}catch(JSONException ex){error(problem(ex));return;}
                items.put(item);summary.append("\n").append(item.optString("product_name_snapshot")).append(" ").append(item.optString("selected_variant")).append(" × ").append(number).append(" ").append(picker.getSelectedItem());
            }
            for(String k:priorities.keySet())if(priorities.get(k).isChecked())prefs.put(k);
            JSONObject payload=j("submission_key",key,"business_name",val(business),"contact_name",val(person),"business_type",type,"custom_business_type",val(custom),"phone",val(phone),"email",val(mail),"location",val(place),"website_or_instagram",val(link),"purchase_frequency",frequencyKeys[frequency.getSelectedItemPosition()],"approximate_volume",JSONObject.NULL,"first_order_timing",timingKeys[timing.getSelectedItemPosition()],"priorities",prefs,"current_supplier_status",JSONObject.NULL,"supplier_switch_reason","","unlisted_products",val(other),"notes",val(notes),"preferred_contact_method",method,"locale",language,"consent",true,"items",items);
            confirm(t("Send inquiry?","إرسال الطلب؟","Envoyer la demande ?"),summary+"\n"+val(other),()->{
                if(submitting)return;submitting=true;form.setVisibility(View.GONE);
                work(()->client().enquire(payload),receipt->{submitting=false;screen(t("Inquiry received","تم استلام الطلب","Demande reçue"));note(body,receipt);supportActions(body);},e->{submitting=false;form.setVisibility(View.VISIBLE);error(problem(e));});
            });
        }));
    }
    private void wholesale(){
        screen(t("Wholesale & business","الجملة والشركات","Grossiste et professionnels"));editorialHeader("business-range.webp",t("Lebanese pantry supply for your business","مونة لبنانية لعملك","La mouneh libanaise pour votre entreprise"),t("Restaurants, cafés, retailers and hospitality.","للمطاعم والمقاهي والمتاجر والضيافة.","Restaurants, cafés, commerces et hôtellerie."));
        enquiry();supportCard(t("Lebanese pantry range","تشكيلة المونة اللبنانية","Gamme de mouneh libanaise"),t("Explore products from the existing catalogue and tell us what quantities you need.","تصفّح منتجات الكتالوج وأخبرنا بالكميات المطلوبة.","Parcourez le catalogue et indiquez-nous les quantités souhaitées."));
        supportCard(t("Flexible business orders","طلبات تجارية مرنة","Commandes professionnelles flexibles"),t("Commercial terms, quantities, delivery and recurring orders are discussed case by case.","تتم مناقشة الشروط والكميات والتوصيل والطلبات المتكررة لكل حالة.","Les conditions commerciales, quantités, livraisons et commandes récurrentes sont discutées au cas par cas."));
        LinearLayout c=card(body);heading(c,t("Discuss your requirements","ناقش احتياجاتك","Discuter de vos besoins"));note(c,t("Tell us about your business, requested products, quantities, timing and delivery area.","أخبرنا عن عملك والمنتجات والكميات المطلوبة والتوقيت ومنطقة التوصيل.","Indiquez votre activité, les produits, quantités, dates et zone de livraison."));supportActions(c);addButton(c,t("Browse products","تصفّح المنتجات","Voir les produits"),()->openRoute("/shop"),false);
    }
    private void document(String slug){
        if(slug.equals("about")){story();return;}if(slug.equals("contact")){contact();return;}if(slug.equals("returns")){returns();return;}if(slug.equals("wholesale")){wholesale();return;}
        String title=slug.equals("terms")?t("Terms of service","شروط الخدمة","Conditions"):slug.equals("privacy")?t("Privacy policy","سياسة الخصوصية","Confidentialité"):t("Account deletion","حذف الحساب","Suppression du compte");screen(title);
        renderDocumentBlocks(body,slug);
        if(slug.equals("terms")&&route.endsWith("#terms-rewards")){
            View anchor=body.findViewWithTag("terms-rewards");ScrollView scroll=pageScroll;if(anchor!=null)scroll.post(()->scroll.smoothScrollTo(0,anchor.getTop()));
        }
        if(slug.equals("account-deletion")){addButton(body,t("Manage account deletion","إدارة حذف الحساب","Gérer la suppression"),()->openRoute("/account#delete"),true);supportActions(body);}else if(slug.equals("terms"))addButton(body,t("Privacy policy","سياسة الخصوصية","Confidentialité"),()->openRoute("/privacy"),false);else addButton(body,t("Terms of service","شروط الخدمة","Conditions"),()->openRoute("/terms"),false);
    }
}
