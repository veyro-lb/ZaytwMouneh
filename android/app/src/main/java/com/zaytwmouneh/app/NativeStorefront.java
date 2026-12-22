package com.zaytwmouneh.app;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.LruCache;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Native Android shop and account tabs, connected to the shared commerce service. */
final class NativeStorefront extends LinearLayout {
    interface Host {
        void openRoute(String route);
        void chooseLanguage();
        void loadMember();
        void nativeSectionChanged();
        int basketCount();
        int units(String product,String variant);
        long subtotal();
        void adjust(String product,String variant,long price,int delta);
        void reviewPantry(JSONArray items);
        void requestPantryNotifications();
        void syncPantry();
    }
    private static final int GREEN=NativeDesign.GREEN, CREAM=NativeDesign.CREAM, PAPER=NativeDesign.PAPER, INK=NativeDesign.INK, MUTED=NativeDesign.MUTED, GOLD=NativeDesign.GOLD, LINE=NativeDesign.LINE;
    private final Host host;
    private final NativePhotos photos;
    private final ArrayList<Product> products=new ArrayList<>(), filtered=new ArrayList<>();
    private final ArrayList<String> categories=new ArrayList<>();
    private JSONObject frenchCategories=new JSONObject();
    private boolean bundledLoading=true;
    // Worker-owned snapshot; published collections are only changed on the UI thread.
    private CatalogueSnapshot workerBundle;
    private final LruCache<String,Bitmap> images=new LruCache<String,Bitmap>(32*1024*1024){
        @Override protected int sizeOf(String key,Bitmap value){return value.getByteCount();}
    };
    private String lang, tab="home", selectedCategory="", query="";
    private LinearLayout main, header, nav;
    private View navDivider,headerRule,catalogueTitle,searchExtras;private boolean imeVisible;
    private NativeDesign.CartButton basketBadge;
    private String sort="featured"; private HorizontalScrollView categoryRail; private FrameLayout shopFilterButton;
    private ListView list;
    private String memberStatus="loading";
    private JSONObject memberData=new JSONObject();
    private boolean syncingCatalogue, liveCatalogue;
    private long lastCatalogueRefresh;
    private final ExecutorService catalogueWorker=Executors.newSingleThreadExecutor();
    private ProductAdapter adapter;
    private boolean changing;
    private int lastIndex, lastTop, homeSlide;
    private ScrollView categoryScroll;
    private int categoryScrollY, homeCategoryY;
    private boolean categoryTrail;
    private LinearLayout homeWallet;

    private static final class Product {
        final String id, category, en, ar, fr, search;
        final String availability;
        final double[] price;
        final JSONObject live;
        Product(JSONObject p) {
            id=p.optString("id"); category=p.optString("category"); en=p.optString("en");
            ar=p.optString("ar",en).replaceAll("[\\u202A-\\u202E\\u2066-\\u2069]",""); fr=p.optString("fr",en);
            search=normalize(en+" "+ar+" "+fr+" "+id+" "+category+" "+p.optJSONArray("aliases"));
            availability=p.optString("availability","");live=p.optJSONObject("live");price=NativeCatalogueSync.price(live);
        }
        String name(String l){return l.equals("ar")&&!ar.isEmpty()?ar:l.equals("fr")&&!fr.isEmpty()?fr:en;}
    }
    private static final class CatalogueSnapshot {
        final ArrayList<Product> products;
        final ArrayList<String> categories;
        final JSONObject translations;
        CatalogueSnapshot(ArrayList<Product> products,JSONObject translations){
            this.products=products;this.translations=translations;
            LinkedHashSet<String> unique=new LinkedHashSet<>();
            for(Product p:products)if(!p.category.isEmpty())unique.add(p.category);
            categories=new ArrayList<>(unique);Collections.sort(categories);
        }
    }
    NativeStorefront(Context context,Host controller,String language) {
        super(context);host=controller;lang=language;photos=new NativePhotos(context);
        setOrientation(VERTICAL);setBackgroundColor(CREAM);
        saved.addAll(prefs().getStringSet("items",Collections.emptySet()));
        // Display the brand, search, navigation and local category art immediately.
        render(false);host.nativeSectionChanged();
        catalogueWorker.execute(()->{
            long started=android.os.SystemClock.elapsedRealtime();
            CatalogueSnapshot snapshot=readBundledCatalogue(context.getApplicationContext());
            workerBundle=snapshot;
            post(()->{
                if(catalogueWorker.isShutdown())return;
                bundledLoading=false;
                publishCatalogue(snapshot);
                refreshCatalogueViews();
                android.util.Log.i("ZWMStartup","Bundled catalogue ready in "+(android.os.SystemClock.elapsedRealtime()-started)+" ms");
            });
        });
    }
    private static CatalogueSnapshot readBundledCatalogue(Context context){
        ArrayList<Product> items=new ArrayList<>();JSONObject fr=new JSONObject();
        try(InputStream in=context.getAssets().open("native/catalogue.json")){
            JSONObject data=new JSONObject(NativeCatalogueSync.read(in));
            JSONArray rows=data.optJSONArray("items");
            if(rows!=null)for(int i=0;i<rows.length();i++){
                JSONObject item=rows.optJSONObject(i);if(item==null)continue;
                Product p=new Product(item);if(NativeCatalogueSync.validId(p.id))items.add(p);
            }
            JSONObject translated=data.optJSONObject("categories");if(translated!=null)fr=translated;
        }catch(Exception ignored){}
        return new CatalogueSnapshot(items,fr);
    }
    private void publishCatalogue(CatalogueSnapshot snapshot){
        products.clear();products.addAll(snapshot.products);categories.clear();categories.addAll(snapshot.categories);
        frenchCategories=snapshot.translations;
    }
    private void refreshCatalogueViews(){
        if(tab.equals("shop")||tab.equals("search")){
            int pos=list==null?0:list.getFirstVisiblePosition();refreshCategoryChips();applyFilter();if(list!=null)list.setSelection(pos);
        }else if(tab.equals("list")&&!pantryName.isEmpty()){render(false);}
        else if(isHome())refreshHomeLayout();
        else if(tab.equals("categories"))refreshCategoryBrowser();
    }
    private final java.util.concurrent.ThreadPoolExecutor previews=new java.util.concurrent.ThreadPoolExecutor(2,2,0,java.util.concurrent.TimeUnit.MILLISECONDS,new java.util.concurrent.ArrayBlockingQueue<>(64),new java.util.concurrent.ThreadPoolExecutor.DiscardOldestPolicy());
    private final java.util.concurrent.ThreadPoolExecutor editorialWorker=new java.util.concurrent.ThreadPoolExecutor(1,1,0,java.util.concurrent.TimeUnit.MILLISECONDS,new java.util.concurrent.LinkedBlockingQueue<>());
    void dispose(){editorialWorker.shutdownNow();previews.shutdownNow();catalogueWorker.shutdownNow();images.evictAll();photos.close();}
    boolean isMemberTab(){return tab.equals("account")||tab.equals("points");}
    void showMember(boolean points){categoryTrail=false;tab=points?"points":"account";memberStatus="loading";memberData=new JSONObject();render();host.loadMember();}
    void clearMember(){memberStatus="loading";memberData=new JSONObject();if(isMemberTab())render();else if(isHome()&&homeWallet!=null)bindHomeWallet(homeWallet);}
    void setMember(String state,JSONObject data){
        memberStatus=state;memberData=data==null?new JSONObject():data;
        if(isMemberTab())render();
        else if(isHome()&&homeWallet!=null)bindHomeWallet(homeWallet);
    }
    private void refreshMember(){memberStatus="loading";memberData=new JSONObject();render();host.loadMember();}
    void refreshCatalogue(){
        if(syncingCatalogue||catalogueWorker.isShutdown()||System.currentTimeMillis()-lastCatalogueRefresh<120000L)return;
        syncingCatalogue=true;
        catalogueWorker.execute(()->{
            try{
                Map<String,JSONObject> rows=NativeCatalogueSync.refresh(getContext().getApplicationContext());
                CatalogueSnapshot snapshot=buildLiveCatalogue(rows,workerBundle);
                if(snapshot.products.isEmpty())throw new IOException("No valid catalogue rows");
                post(()->{
                    syncingCatalogue=false;if(catalogueWorker.isShutdown()||!isAttachedToWindow())return;
                    publishCatalogue(snapshot);liveCatalogue=true;notifyReturns();
                    View retry=findViewWithTag("retry");if(retry!=null)retry.setVisibility(GONE);
                    lastCatalogueRefresh=System.currentTimeMillis();refreshCatalogueViews();
                });
            }catch(Exception e){post(()->{
                syncingCatalogue=false;if(catalogueWorker.isShutdown())return;
                liveCatalogue=false;lastCatalogueRefresh=System.currentTimeMillis()-90000L;
                if(isHome())refreshHomeLayout();else if(list!=null||tab.equals("list")&&!pantryName.isEmpty()){saveList();render(false);}
            });}
        });
    }
    private static CatalogueSnapshot buildLiveCatalogue(Map<String,JSONObject> rows,CatalogueSnapshot previous){
        Map<String,Product> old=new HashMap<>();
        if(previous!=null)for(Product p:previous.products)old.put(p.id,p);
        ArrayList<Product> updated=new ArrayList<>();
        for(Map.Entry<String,JSONObject> row:rows.entrySet())try{
            JSONObject live=row.getValue(),item=new JSONObject();Product p=old.get(row.getKey());
            String id=row.getKey(),category=live.optString("category",p==null?"":p.category),en=live.optString("nameEn",p==null?id:p.en);
            if(category.isEmpty()||en.isEmpty()||category.length()>100||en.length()>200)continue;
            item.put("id",id);item.put("category",category);item.put("en",en);item.put("ar",live.optString("nameAr",p==null?en:p.ar));item.put("fr",live.optString("nameFr",p==null?en:p.fr));
            item.put("aliases",new JSONArray().put(live.optString("original","")).put(p==null?"":p.search));item.put("availability",live.optString("availability","in_stock"));item.put("live",live);
            updated.add(new Product(item));
        }catch(JSONException ignored){}
        return new CatalogueSnapshot(updated,previous==null?new JSONObject():previous.translations);
    }
    private int dp(float n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private String t(String en,String ar,String fr){return lang.equals("ar")?ar:lang.equals("fr")?fr:en;}
    private GradientDrawable shape(int color,int radius,int stroke) {
        GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));if(stroke!=0)d.setStroke(dp(1),stroke);return d;
    }
    private TextView text(String s,int size,int color,boolean bold){
        TextView v=new TextView(getContext());v.setText(s);v.setTextSize(size);v.setTextColor(color);v.setGravity(Gravity.CENTER_VERTICAL);
        NativeDesign.style(v,bold,lang.equals("ar"));return v;
    }
    private LinearLayout col(){LinearLayout l=new LinearLayout(getContext());l.setOrientation(VERTICAL);return l;}
    private LinearLayout row(){LinearLayout l=new LinearLayout(getContext());l.setOrientation(HORIZONTAL);l.setGravity(Gravity.CENTER_VERTICAL);return l;}
    private void pad(View v,int l,int t,int r,int b){v.setPadding(dp(l),dp(t),dp(r),dp(b));}
    private void space(LinearLayout l,int n){l.addView(new View(getContext()),new LayoutParams(1,dp(n)));}
    private void click(View v,String label,Runnable go,int bg,int radius){
        v.setContentDescription(label);v.setFocusable(true);v.setClickable(true);
        v.setBackground(NativeDesign.ripple(getContext(),bg,radius,0));
        v.setOnClickListener(x->{x.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);NativeDesign.pulse(x);go.run();});
    }
    private TextView button(String s,Runnable go,int bg,int color){
        TextView v=text(s,14,color,true);v.setGravity(Gravity.CENTER);pad(v,12,10,12,10);v.setMinHeight(dp(48));click(v,s,go,bg,16);if(bg==PAPER)v.setBackground(NativeDesign.ripple(getContext(),PAPER,16,LINE));return v;
    }
    private Bitmap bitmap(String file){
        Bitmap b=images.get(file);if(b!=null)return b;
        try{
            BitmapFactory.Options options=new BitmapFactory.Options();
            if(file.startsWith("category-art/")){
                options.inJustDecodeBounds=true;
                try(InputStream in=getContext().getAssets().open("native/"+file)){BitmapFactory.decodeStream(in,null,options);}
                options.inJustDecodeBounds=false;options.inSampleSize=1;
                while(Math.max(options.outWidth,options.outHeight)/options.inSampleSize>768)options.inSampleSize*=2;
            }
            try(InputStream in=getContext().getAssets().open("native/"+file)){b=BitmapFactory.decodeStream(in,null,options);}
            if(b!=null)images.put(file,b);return b;
        }catch(IOException ignored){return null;}
    }
    private ImageView image(String file,ImageView.ScaleType scale){
        ImageView v=new ImageView(getContext());v.setScaleType(scale);v.setBackground(shape(CREAM,12,0));v.setClipToOutline(true);v.setContentDescription(null);if(!file.isEmpty())showEditorial(v,file,null);return v;
    }
    // Editorial assets are local, but decoding them on the main thread stalls cold launches.
    // Tickets also prevent a slow previous carousel image from replacing the latest choice.
    private void showEditorial(ImageView view,String file,Runnable missing){
        Object ticket=new Object();view.setTag(ticket);
        Bitmap cached=images.get(file);
        if(cached!=null){view.setImageBitmap(cached);if(view.isAttachedToWindow())NativeDesign.fade(view);return;}
        view.setImageDrawable(null);
        if(editorialWorker.isShutdown())return;
        editorialWorker.execute(()->{
            Bitmap ready=bitmap(file);
            view.post(()->{
                if(view.getTag()!=ticket||editorialWorker.isShutdown())return;
                if(ready!=null){view.setImageBitmap(ready);NativeDesign.fade(view);}
                else if(missing!=null)missing.run();
            });
        });
    }
    String productName(String id){Product p=product(id);return p==null?id:p.name(lang);}
    private TextView basketLink;
    private final Map<LinearLayout,Runnable> steppers=new WeakHashMap<>();
    void updateBasketBadge(){
        int count=host.basketCount();
        if(basketBadge!=null)basketBadge.setCount(count);
        if(basketLink!=null){
            basketLink.setVisibility(count==0||imeVisible?GONE:VISIBLE);
            basketLink.setText(t("View basket","عرض السلة","Voir le panier")+"  ("+count+")   ·   "+String.format(Locale.US,"$%.2f",host.subtotal()/100.0));
        }
        for(Runnable refresh:new ArrayList<>(steppers.values()))if(refresh!=null)refresh.run();
    }
    void setImeVisible(boolean visible){
        imeVisible=visible;
        boolean typing=visible&&(tab.equals("shop")||tab.equals("search"));
        if(header!=null)header.setVisibility(typing?GONE:VISIBLE);
        if(headerRule!=null)headerRule.setVisibility(typing?GONE:VISIBLE);
        if(catalogueTitle!=null)catalogueTitle.setVisibility(typing?GONE:VISIBLE);
        if(searchExtras!=null)searchExtras.setVisibility(typing?GONE:VISIBLE);
        View retry=findViewWithTag("retry");if(retry!=null)retry.setVisibility(typing||liveCatalogue?GONE:VISIBLE);
        if(nav!=null)nav.setVisibility(visible?GONE:VISIBLE);
        if(navDivider!=null)navDivider.setVisibility(visible?GONE:VISIBLE);
        if(basketLink!=null)basketLink.setVisibility(visible||host.basketCount()==0?GONE:VISIBLE);
    }
    private float fontScale(){return Math.max(1f,getResources().getConfiguration().fontScale);}
    private boolean largeText(){return fontScale()>1.3f;}
    private boolean shortWide(){android.content.res.Configuration cfg=getResources().getConfiguration();return cfg.screenHeightDp<420&&cfg.screenWidthDp>=480;}
    // Small fixed chrome (titles, icon labels) must remain legible without clipping at maximum text size.
    private void fitChrome(TextView v,float dpSize,int availableDp){
        v.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP,dpSize);
        if(availableDp>0&&v.getPaint().measureText(v.getText().toString())>dp(availableDp)){
            float ratio=dp(availableDp)/Math.max(1f,v.getPaint().measureText(v.getText().toString()));
            v.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP,Math.max(8f,dpSize*ratio));
        }
    }
    Bitmap productBitmap(String id){return bitmap("thumbs/"+id+".webp");}
    void showSizePhoto(ImageView view,String id,JSONObject p,String variant,boolean detail){
        if("extra-virgin-olive-oil".equals(id)&&variant.startsWith(id+"-")&&NativeCatalogueSync.validId(variant)
            &&(p==null||!p.optBoolean("photoRemoved"))){
            
            String thumb="thumbs/"+variant+".webp",asset=detail?"detail/"+variant+".webp":thumb;
            Object ticket=new Object();view.setTag(ticket);
            Bitmap ready=images.get(asset);
            if(ready!=null){view.setImageBitmap(ready);return;}
            Bitmap preview=images.get(thumb);
            if(preview!=null)view.setImageBitmap(preview);
            else view.setImageDrawable(new android.graphics.drawable.ColorDrawable(0xffeee9dc));
            previews.execute(()->{
                Bitmap selected=bitmap(asset);
                if(selected==null&&detail)selected=productBitmap(variant);
                Bitmap exact=selected;
                view.post(()->{
                    if(view.getTag()!=ticket||previews.isShutdown())return;
                    if(exact!=null)view.setImageBitmap(exact);
                    else photos.show(view,variant,null,null,detail,lang);
                });
            });
        }else showProductPhoto(view,id,p,detail);
    }
    void showProductPhoto(ImageView v,String id,JSONObject p,boolean detail){String asset=(detail?"detail/":"thumbs/")+id+".webp";
        Bitmap cached=images.get(asset);
        if(cached!=null||(p!=null&&(p.optBoolean("photoRemoved")))){
            photos.show(v,id,p,cached,detail,lang);return;
        }
        Object ticket=new Object();v.setTag(ticket);Bitmap preview=images.get("thumbs/"+id+".webp");
        if(preview!=null)v.setImageBitmap(preview);else v.setImageDrawable(new android.graphics.drawable.ColorDrawable(0xffeee9dc));
        previews.execute(()->{
            Bitmap local=bitmap(asset);if(local==null&&detail)local=productBitmap(id);
            Bitmap exact=local;
            v.post(()->{if(v.getTag()==ticket&&!previews.isShutdown()){photos.show(v,id,p,exact,detail,lang);if(!detail)NativeDesign.appear(v);}});
        });}
    private Product product(String id){for(Product p:products)if(p.id.equals(id))return p;return null;}
    private void openProduct(Product p){remember("searches",query);saveList();host.openRoute("/product/"+p.id);}
    private void saveList(){if(list!=null){lastIndex=list.getFirstVisiblePosition();View v=list.getChildAt(0);lastTop=v==null?0:v.getTop();}}
    @Override protected void onConfigurationChanged(android.content.res.Configuration config){
        super.onConfigurationChanged(config);
        saveList();
        if(adapter!=null&&list!=null){int oldSpan=adapter.span;lastIndex=lastIndex*oldSpan/Math.max(1,columns());}
        post(()->{if(isAttachedToWindow()){if(isHome())refreshHomeLayout();else if(tab.equals("categories"))refreshCategoryBrowser();else render(false);}});
    }
    boolean clearFilter(){
        if(tab.equals("categories")){backFromCategories();return true;}
        if(tab.equals("shop")&&categoryTrail){returnToCategories();return true;}
        if(tab.equals("list")&&!pantryName.isEmpty()){pantry("");return true;}
        if(list==null||query.isEmpty()&&selectedCategory.isEmpty()&&!savedOnly&&activeList.isEmpty()&&!filteredByOptions())return false;
        hideKeyboard();resetOptions();savedOnly=false;query="";selectedCategory="";lastIndex=lastTop=0;render();hideKeyboard();return true;
    }
    private boolean savedOnly;
    private TextView emptyTitle,emptyCopy,emptyAction,shopHeading;
    private final Set<String> saved=new HashSet<>();
    private android.content.SharedPreferences prefs(){return getContext().getSharedPreferences("shop_lists",Context.MODE_PRIVATE);}
    private String activeList="";
    private Set<String> listIds=new HashSet<>();
    private String pantryName="";
    void showPantry(String requested){pantry(prefs().contains(listKey(requested))?requested:"");}
    private void pantry(String name){
        saveList(); categoryTrail=false;pantryName=name; tab="list"; render(); host.nativeSectionChanged();if(!name.isEmpty())refreshCatalogue();
    }
    private Set<String> items(String key){
        return new TreeSet<>(prefs().getStringSet(key,Collections.emptySet()));
    }
    private void editPantry(String mode){
        String old=pantryName;
        EditText input=new EditText(getContext());input.setSingleLine();input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(mode.equals("item")?100:32)});
        input.setHint(mode.equals("item")?t("e.g. Rice","مثلاً أرز","Ex. Riz"):t("List name","اسم القائمة","Nom de liste"));
        if(mode.equals("rename"))input.setText(old);
        new ShopSheet(getContext(),lang).heading(mode.equals("item")?t("Personal item","غرض شخصي","Article personnel"):t("List name","اسم القائمة","Nom de liste")).setView(input)
        .setNegativeButton(android.R.string.cancel,null).setPositiveButton(android.R.string.ok,(d,w)->{
            String name=input.getText().toString().trim();if(name.isEmpty())return;
            if(mode.equals("item")){
                Set<String> personal=items("personal:"+old);personal.add(name);
                prefs().edit().putStringSet("personal:"+old,personal).apply();render();return;
            }
            if(prefs().contains(listKey(name))){
                if(mode.equals("rename")&&!old.equals(name)){
                    new ShopSheet(getContext(),lang).heading(t("Name already used","الاسم مستخدم","Nom déjà utilisé"))
                        .setMessage(t("Choose a different list name.","اختر اسماً آخر للقائمة.","Choisissez un autre nom de liste."))
                        .setPositiveButton(android.R.string.ok,(dd,ww)->editPantry(mode)).show();return;
                }
                pantry(name);return;
            }
            android.content.SharedPreferences.Editor e=prefs().edit();
            for(String prefix:new String[]{"list:","personal:","done:"}){
                if(mode.equals("rename"))e.putStringSet(prefix+name,items(prefix+old)).remove(prefix+old);
                else e.putStringSet(prefix+name,new HashSet<String>());
            }
            if(mode.equals("rename"))e.putString("pantry-details:"+name,prefs().getString("pantry-details:"+old,"{}")).remove("pantry-details:"+old);
            e.apply();if(mode.equals("rename"))PantryReminder.rename(getContext(),old,name);pantry(name);
        }).show();
    }
    private JSONObject pantryMeta(String name){
        try{return new JSONObject(prefs().getString("pantry-details:"+name,"{}"));}catch(JSONException ignored){return new JSONObject();}
    }
    private int pantryQuantity(JSONObject meta,String key){
        JSONObject line=meta.optJSONObject(key);return line==null?1:Math.max(1,Math.min(99,line.optInt("qty",1)));
    }
    private String pantryVariant(JSONObject meta,String key){
        JSONObject line=meta.optJSONObject(key);return line==null?"":line.optString("variant","");
    }
    private ArrayList<JSONObject> pantryVariants(Product p){
        ArrayList<JSONObject> all=new ArrayList<>();
        if(p==null||!liveCatalogue||!NativeShopActivity.safeProduct(p.live))return all;
        JSONArray rows=p.live.optJSONArray("variants");if(rows==null)return all;
        for(int i=0;i<rows.length();i++){
            JSONObject v=rows.optJSONObject(i);if(v!=null&&!v.optString("id").isEmpty()&&NativeShopActivity.cents(v)>0)all.add(v);
        }return all;
    }
    private String pantrySize(JSONObject v){
        String localized=v.optString(lang.equals("ar")?"sizeAr":lang.equals("fr")?"sizeFr":"sizeEn","");
        return localized.isEmpty()?v.optString("sizeEn",v.optString("id")):localized;
    }
    private JSONObject pantrySelection(Product p,JSONObject meta,String key){
        ArrayList<JSONObject> variants=pantryVariants(p);
        String selected=pantryVariant(meta,key);
        if(!selected.isEmpty()){
            for(JSONObject v:variants)if(selected.equals(v.optString("id")))return v;
            return null; // saved size disappeared; ask customer to choose a replacement
        }
        for(JSONObject v:variants)if(choice(p.id).equals(v.optString("id")))return v;
        return variants.isEmpty()?null:variants.get(0);
    }
    private void savePantryLine(String name,String key,String variant,int qty){
        JSONObject meta=pantryMeta(name);
        try{meta.put(key,new JSONObject().put("qty",Math.max(1,Math.min(99,qty))).put("variant",variant));}
        catch(JSONException ignored){return;}
        prefs().edit().putString("pantry-details:"+name,meta.toString()).apply();
    }
    private void clearPantryLine(String name,String key){
        JSONObject meta=pantryMeta(name);meta.remove(key);
        prefs().edit().putString("pantry-details:"+name,meta.toString()).apply();
        Set<String> done=items("done:"+name);done.remove(key);prefs().edit().putStringSet("done:"+name,done).apply();
    }
    private void editPantryLine(String name,String key,Product p,boolean adding){
        JSONObject savedMeta=pantryMeta(name);
        ArrayList<JSONObject> variants=pantryVariants(p);
        JSONObject current=pantrySelection(p,savedMeta,key);
        LinearLayout panel=col();
        String[] selected={current==null?pantryVariant(savedMeta,key):current.optString("id")};
        if(p!=null){
            TextView choose=button(current==null?t("Choose size","اختر الحجم","Choisir le format"):pantrySize(current)+" · "+String.format(Locale.US,"$%.2f",NativeShopActivity.cents(current)/100.0),()->{},PAPER,GREEN);
            if(variants.isEmpty()){choose.setEnabled(false);choose.setText(t("Size and price need verification","الحجم والسعر بحاجة للتحقق","Format et prix à vérifier"));}
            else choose.setOnClickListener(v->{
                String[] labels=new String[variants.size()];int pick=-1;
                for(int i=0;i<variants.size();i++){
                    JSONObject option=variants.get(i);labels[i]=pantrySize(option)+" · "+String.format(Locale.US,"$%.2f",NativeShopActivity.cents(option)/100.0);
                    if(selected[0].equals(option.optString("id")))pick=i;
                }
                new ShopSheet(getContext(),lang).heading(t("Size","الحجم","Format")).setSingleChoiceItems(labels,pick,(d,i)->{
                    selected[0]=variants.get(i).optString("id");choose.setText(labels[i]);choose.setContentDescription(labels[i]);
                }).show();
            });
            panel.addView(choose);space(panel,10);
        }
        LinearLayout qty=row();qty.addView(text(t("Quantity","الكمية","Quantité"),15,INK,false),new LayoutParams(0,-2,1));
        int[] count={pantryQuantity(savedMeta,key)};
        TextView number=text(""+count[0],16,GREEN,true);number.setGravity(Gravity.CENTER);
        qty.addView(NativeDesign.iconButton(getContext(),"minus",t("Decrease quantity","تقليل الكمية","Diminuer la quantité"),()->{if(count[0]>1)number.setText(""+(--count[0]));},PAPER,GREEN),new LayoutParams(dp(48),dp(48)));
        qty.addView(number,new LayoutParams(dp(40),dp(48)));
        qty.addView(NativeDesign.iconButton(getContext(),"plus",t("Increase quantity","زيادة الكمية","Augmenter la quantité"),()->{if(count[0]<99)number.setText(""+(++count[0]));},PAPER,GREEN),new LayoutParams(dp(48),dp(48)));
        panel.addView(qty);
        new ShopSheet(getContext(),lang).heading(p==null?key.substring("personal:".length()):p.name(lang)).setView(panel)
            .setNegativeButton(android.R.string.cancel,null).setPositiveButton(t("Save","حفظ","Enregistrer"),(d,w)->{
                if(adding&&p!=null){Set<String> ids=items(listKey(name));ids.add(p.id);storeList(name,ids);}
                savePantryLine(name,key,selected[0],count[0]);render();
            }).show();
    }
    private void pickPantryProduct(String name){
        LinearLayout panel=col();EditText search=new EditText(getContext());search.setSingleLine();
        search.setHint(t("Find a product","ابحث عن منتج","Rechercher un produit"));NativeDesign.style(search,false,lang.equals("ar"));panel.addView(search);
        ListView results=new ListView(getContext());panel.addView(results,new LayoutParams(-1,dp(280)));
        results.setOnTouchListener((v,event)->{v.getParent().requestDisallowInterceptTouchEvent(event.getActionMasked()!=MotionEvent.ACTION_UP&&event.getActionMasked()!=MotionEvent.ACTION_CANCEL);return false;});
        ArrayList<Product> visible=new ArrayList<>();ArrayList<String> names=new ArrayList<>();
        ArrayAdapter<String> choices=new ArrayAdapter<>(getContext(),android.R.layout.simple_list_item_1,names);results.setAdapter(choices);
        Runnable filter=()->{
            visible.clear();names.clear();String[] terms=normalize(search.getText().toString()).split(" ");
            ArrayList<Product> sorted=new ArrayList<>(products);sorted.sort((a,b)->a.name(lang).compareToIgnoreCase(b.name(lang)));
            outer:for(Product p:sorted){
                for(String term:terms)if(!matches(p.search,term)){boolean close=false;for(String word:p.search.split(" "))if(near(term,word)){close=true;break;}if(!close)continue outer;}
                visible.add(p);names.add(p.name(lang));
            }choices.notifyDataSetChanged();
        };
        search.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int a,int b,int c){}public void onTextChanged(CharSequence s,int a,int b,int c){filter.run();}public void afterTextChanged(Editable e){}});
        filter.run();ShopSheet picker=new ShopSheet(getContext(),lang).heading(t("Add product","أضف منتجاً","Ajouter un produit")).setView(panel);
        results.setOnItemClickListener((parent,view,index,id)->{Product p=visible.get(index);picker.dismiss();editPantryLine(name,"list:"+p.id,p,true);});
        picker.setNegativeButton(android.R.string.cancel,null).show();
    }
    private JSONArray pantryOrder(String name){
        JSONArray lines=new JSONArray();Set<String> done=items("done:"+name);JSONObject meta=pantryMeta(name);
        for(String id:items(listKey(name))){
            String key="list:"+id;if(done.contains(key))continue;
            Product p=product(id);JSONObject v=pantrySelection(p,meta,key);
            String variant=v==null?pantryVariant(meta,key):v.optString("id");
            try{lines.put(new JSONObject().put("product_id",id).put("variant_id",variant).put("qty",pantryQuantity(meta,key)));}catch(JSONException ignored){}
        }return lines;
    }
    private void pantryTotals(String name,TextView progress,TextView estimate,TextView purchase){
        Set<String> done=items("done:"+name);Set<String> products=items(listKey(name)),personal=items("personal:"+name);
        int checked=0;for(String id:products)if(done.contains("list:"+id))checked++;
        for(String id:personal)if(done.contains("personal:"+id))checked++;
        progress.setText(checked+" / "+(products.size()+personal.size())+" "+t("checked","مكتمل","cochés"));
        long sum=0;int missing=0;JSONObject meta=pantryMeta(name);
        JSONArray lines=pantryOrder(name);
        for(int i=0;i<lines.length();i++){
            JSONObject l=lines.optJSONObject(i);String key="list:"+l.optString("product_id");JSONObject v=pantrySelection(product(l.optString("product_id")),meta,key);
            if(v==null)missing++;else sum+=NativeShopActivity.cents(v)*l.optInt("qty",1);
        }
        estimate.setVisibility(lines.length()==0?GONE:VISIBLE);
        String value=t("Estimated products: ","تقدير المنتجات: ","Estimation des produits : ")+String.format(Locale.US,"$%.2f",sum/100.0);
        if(missing>0)value=(missing==lines.length()?t("Prices need verification","الأسعار بحاجة للتحقق","Prix à vérifier"):value+" · "+t("Some prices unavailable","بعض الأسعار غير متاحة","Certains prix indisponibles"));
        estimate.setText(value);purchase.setVisibility(lines.length()>0?VISIBLE:GONE);
    }
    private String reminderDate(String name){
        long date=PantryReminder.when(getContext(),name);
        if(date==0)return "";
        if(date<=System.currentTimeMillis())return t("Due","حان الموعد","À faire");
        return java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM,Locale.forLanguageTag(lang)).format(new Date(date));
    }
    private void pantryReminder(String name){
        Calendar date=Calendar.getInstance();long current=PantryReminder.when(getContext(),name);
        if(current>System.currentTimeMillis())date.setTimeInMillis(current);else date.add(Calendar.DAY_OF_YEAR,1);
        Runnable choose=()->{
            android.app.DatePickerDialog picker=new android.app.DatePickerDialog(getContext(),(view,y,m,d)->{
                Calendar selected=Calendar.getInstance();selected.clear();selected.set(y,m,d,9,0);
                if(selected.getTimeInMillis()<=System.currentTimeMillis()){selected=Calendar.getInstance();selected.add(Calendar.MINUTE,1);}
                PantryReminder.schedule(getContext(),name,selected.getTimeInMillis());render();host.requestPantryNotifications();
            },date.get(Calendar.YEAR),date.get(Calendar.MONTH),date.get(Calendar.DAY_OF_MONTH));
            picker.getDatePicker().setMinDate(System.currentTimeMillis()-1000);picker.show();
        };
        if(current==0){choose.run();return;}
        new ShopSheet(getContext(),lang).heading(t("Pantry reminder","تذكير المونة","Rappel du garde-manger"))
            .setMessage(reminderDate(name)).setNegativeButton(t("Remove reminder","إلغاء التذكير","Supprimer le rappel"),(d,w)->{PantryReminder.cancel(getContext(),name);render();})
            .setPositiveButton(t("Change date","تغيير التاريخ","Modifier la date"),(d,w)->choose.run()).show();
    }
    private void pantryBody(){
        ScrollView sc=new ScrollView(getContext());LinearLayout body=col();pad(body,16,16,16,24);
        sc.addView(body);main.addView(sc,new LayoutParams(-1,-1));
        String n=pantryName;
        String title=t("My Pantry","مونتي","Mon garde-manger");
        if(n.isEmpty()){
            body.addView(text(title,22,GREEN,true));body.addView(text(t("Saved on this device","محفوظة على هذا الجهاز","Enregistrées sur cet appareil"),12,MUTED,false));space(body,14);
            if(listNames().isEmpty()){
                body.addView(text(t("No lists yet","لا توجد قوائم بعد","Aucune liste pour le moment"),18,INK,true));space(body,5);
                body.addView(text(t("Create a list to plan your next shop or remember pantry essentials.","أنشئ قائمة لتخطط للتسوّق أو تتذكر أساسيات المونة.","Créez une liste pour préparer vos achats ou garder vos essentiels en mémoire."),14,MUTED,false));space(body,12);
            }
            for(String name:listNames())accountRow(body,name,String.valueOf(items(listKey(name)).size()+items("personal:"+name).size()),()->pantry(name));
            body.addView(button(t("+ New list","+ قائمة جديدة","+ Nouvelle liste"),()->editPantry("new"),GREEN,PAPER));
            space(body,8);accountRow(body,t("Sync lists with account","مزامنة القوائم مع الحساب","Synchroniser les listes"),"",host::syncPantry);
            space(body,16);accountRow(body,t("Saved products","المنتجات المحفوظة","Favoris"),String.valueOf(saved.size()),this::openSaved);
            if(memberStatus.equals("ready")&&memberData.optInt("orders")>0)accountRow(body,t("Buy again","اشترِ مجدداً","Acheter à nouveau"),"",()->open("/account#orders"));
            return;
        }
        body.addView(button(title,()->pantry(""),PAPER,GREEN));space(body,12);
        body.addView(text(n,21,GREEN,true));TextView progress=text("",13,MUTED,false);body.addView(progress);space(body,10);
        TextView estimate=text("",14,GREEN,false);
        TextView purchase=button(t("Review items to buy","راجع المنتجات للشراء","Vérifier les articles à acheter"),()->host.reviewPantry(pantryOrder(n)),GREEN,PAPER);
        Set<String> done=items("done:"+n);JSONObject meta=pantryMeta(n);
        if(items(listKey(n)).isEmpty()&&items("personal:"+n).isEmpty()){
            body.addView(text(t("This list is empty","هذه القائمة فارغة","Cette liste est vide"),18,INK,true));space(body,5);
            body.addView(text(t("Add a product or write your own item below.","أضف منتجاً أو اكتب حاجتك أدناه.","Ajoutez un produit ou notez un article ci-dessous."),14,MUTED,false));space(body,14);
        }
        for(String prefix:new String[]{"list:","personal:"}){
            boolean personal=prefix.equals("personal:");
            for(String id:items(prefix+n)){
                Product p=personal?null:product(id);String key=prefix+id;
                LinearLayout line=row();LinearLayout details=col();
                CheckBox cb=new CheckBox(getContext());cb.setText(personal?id:p==null?t("Unavailable product","منتج غير متاح","Produit indisponible"):p.name(lang));
                cb.setButtonTintList(ColorStateList.valueOf(GREEN));cb.setTextColor(INK);cb.setMinHeight(dp(48));cb.setChecked(done.contains(key));
                cb.setPaintFlags(done.contains(key)?cb.getPaintFlags()|Paint.STRIKE_THRU_TEXT_FLAG:cb.getPaintFlags());cb.setOnCheckedChangeListener((v,on)->{
                    cb.setPaintFlags(on?cb.getPaintFlags()|Paint.STRIKE_THRU_TEXT_FLAG:cb.getPaintFlags()&~Paint.STRIKE_THRU_TEXT_FLAG);
                    Set<String> next=items("done:"+n);if(on)next.add(key);else next.remove(key);
                    prefs().edit().putStringSet("done:"+n,next).apply();pantryTotals(n,progress,estimate,purchase);
                });
                details.addView(cb);JSONObject selected=pantrySelection(p,meta,key);int quantity=pantryQuantity(meta,key);
                String info="× "+quantity;
                if(!personal)info+=selected==null?" · "+t("Size / price unverified","الحجم والسعر غير مؤكدين","Format / prix à vérifier"):" · "+pantrySize(selected);
                TextView sub=text(info,13,MUTED,false);pad(sub,10,0,0,8);
                if(personal||p!=null){sub.setOnClickListener(v->editPantryLine(n,key,p,false));sub.setContentDescription(t("Edit quantity or size","تعديل الكمية أو الحجم","Modifier quantité ou format")+" · "+info);}
                details.addView(sub);line.addView(details,new LayoutParams(0,-2,1));
                if(personal||p!=null)line.addView(NativeDesign.iconButton(getContext(),"list",t("Edit item","تعديل العنصر","Modifier l’article"),()->editPantryLine(n,key,p,false),PAPER,GREEN),new LayoutParams(dp(48),dp(48)));
                line.addView(NativeDesign.iconButton(getContext(),"trash",t("Remove","إزالة","Retirer"),()->{
                    Set<String> next=items(prefix+n);next.remove(id);prefs().edit().putStringSet(prefix+n,next).apply();clearPantryLine(n,key);render();
                },PAPER,MUTED),new LayoutParams(dp(48),dp(48)));body.addView(line);body.addView(NativeDesign.divider(getContext()));
            }
        }
        space(body,10);LinearLayout actions=row();
        actions.addView(button(t("+ Product","+ منتج","+ Produit"),()->pickPantryProduct(n),PAPER,GREEN),new LayoutParams(0,-2,1));
        LayoutParams right=new LayoutParams(0,-2,1);right.setMarginStart(dp(8));
        actions.addView(button(t("+ Personal item","+ غرض شخصي","+ Article personnel"),()->editPantry("item"),PAPER,GREEN),right);body.addView(actions);
        space(body,12);body.addView(estimate);space(body,6);body.addView(purchase);pantryTotals(n,progress,estimate,purchase);
        space(body,12);accountRow(body,t("Reminder","تذكير","Rappel"),reminderDate(n),()->pantryReminder(n));
        accountRow(body,t("Reuse list","إعادة استخدام القائمة","Réutiliser"),"",()->{prefs().edit().remove("done:"+n).apply();render();});
        accountRow(body,t("Rename","تغيير الاسم","Renommer"),"",()->editPantry("rename"));
        accountRow(body,t("Delete list","حذف القائمة","Supprimer la liste"),"",()->new ShopSheet(getContext(),lang).heading(n)
            .setMessage(t("Delete this list?","حذف هذه القائمة؟","Supprimer cette liste ?")).setNegativeButton(android.R.string.cancel,null)
            .setPositiveButton(android.R.string.ok,(d,w)->{prefs().edit().remove(listKey(n)).remove("personal:"+n).remove("done:"+n).remove("pantry-details:"+n).apply();PantryReminder.cancel(getContext(),n);pantry("");}).show());
    }
    void refreshPantryAfterSync(){if(tab.equals("list")){pantryName="";render();}}
    private String listKey(String name){return "list:"+name;}
    private ArrayList<String> listNames(){
        ArrayList<String> names=new ArrayList<>();
        for(String key:prefs().getAll().keySet())if(key.startsWith("list:"))names.add(key.substring(5));
        Collections.sort(names);return names;
    }
    private void storeList(String name,Set<String> ids){
        prefs().edit().putStringSet(listKey(name),new HashSet<>(ids)).apply();
        if(activeList.equals(name)){listIds=new HashSet<>(ids);if(adapter!=null)applyFilter();}
    }
    private void newList(String id,String variant,int quantity){
        EditText field=new EditText(getContext());field.setSingleLine();field.setHint(t("List name","اسم القائمة","Nom de liste"));
        field.setBackground(shape(Color.WHITE,14,LINE));pad(field,12,10,12,10);field.setMinHeight(dp(52));field.setTextSize(16);NativeDesign.style(field,false,lang.equals("ar"));field.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(32)});
        new ShopSheet(getContext(),lang).heading(t("New list","قائمة جديدة","Nouvelle liste")).setView(field)
        .setPositiveButton(android.R.string.ok,(d,w)->{
            String name=field.getText().toString().trim();if(name.isEmpty())return;
            Set<String> ids=new HashSet<>(prefs().getStringSet(listKey(name),Collections.emptySet()));
            if(id!=null)ids.add(id);storeList(name,ids);
            if(id!=null)savePantryLine(name,"list:"+id,variant,quantity);
            if(tab.equals("list"))render();
        }).setNegativeButton(android.R.string.cancel,null).show();
    }
    void manageLists(String id){manageLists(id,id==null?"":choice(id),1);}
    void manageLists(String id,String variant,int quantity){
        if(id==null){pantry("");return;}
        ArrayList<String> names=listNames();
        ShopSheet b=new ShopSheet(getContext(),lang).heading(t("Shopping lists","قوائم التسوق","Listes de courses"));
            boolean[] checked=new boolean[names.size()];
            for(int i=0;i<names.size();i++)checked[i]=prefs().getStringSet(listKey(names.get(i)),Collections.emptySet()).contains(id);
            if(names.isEmpty()){newList(id,variant,quantity);return;}
            b.setMultiChoiceItems(names.toArray(new String[0]),checked,(d,i,on)->{
                String n=names.get(i);Set<String> ids=new HashSet<>(prefs().getStringSet(listKey(n),Collections.emptySet()));
                if(on){ids.add(id);savePantryLine(n,"list:"+id,variant,quantity);}else{ids.remove(id);clearPantryLine(n,"list:"+id);}storeList(n,ids);
            });
        b.setPositiveButton(t("+ New list","+ قائمة جديدة","+ Nouvelle liste"),(d,w)->newList(id,variant,quantity)).setNegativeButton(android.R.string.ok,null).show();
    }
    private ArrayList<String> recent(String key){
        String raw=prefs().getString(key,"");return raw.isEmpty()?new ArrayList<>():new ArrayList<>(Arrays.asList(raw.split("\\n")));
    }
    private void remember(String key,String value){
        value=value.trim().replace("\n"," ");if(value.isEmpty()||value.length()>100)return;
        ArrayList<String> history=recent(key);history.remove(value);history.add(0,value);
        while(history.size()>8)history.remove(history.size()-1);
        prefs().edit().putString(key,android.text.TextUtils.join("\n",history)).apply();
    }
    void rememberView(String id){remember("views",id);}
    void related(LinearLayout parent,JSONObject item){
        String category=item.optString("category");
        ArrayList<Product> suggestions=new ArrayList<>();
        for(Product p:products)if(category.equals(p.category)&&!p.id.equals(item.optString("id"))&&NativeShopActivity.safeProduct(p.live)){
            suggestions.add(p);if(suggestions.size()==4)break;
        }
        if(!suggestions.isEmpty()){
            sectionTitle(parent,t("More like this","منتجات مشابهة","Même catégorie"),t("Shop","المتجر","Boutique"),()->host.openRoute("/shop"));
            productRail(parent,suggestions);space(parent,14);
        }
    }
    private void openSaved(){categoryTrail=false;resetOptions();savedOnly=true;tab="shop";selectedCategory="";query="";lastIndex=lastTop=0;render();host.nativeSectionChanged();refreshCatalogue();}
    private void heart(TextView heart,Product p){
        boolean on=saved.contains(p.id);
        heart.setText(on?"♥":"♡");heart.setTextColor(on?0xffa23437:GREEN);
        heart.setContentDescription((on?t("Unsave ","إلغاء حفظ ","Retirer des favoris "):t("Save ","حفظ ","Ajouter aux favoris "))+p.name(lang));
        heart.setOnLongClickListener(v->{manageLists(p.id);return true;});
        heart.setOnClickListener(v->{
            if(!saved.add(p.id))saved.remove(p.id);
            prefs().edit().putStringSet("items",new HashSet<>(saved)).apply();
            heart(heart,p);NativeDesign.pulse(heart);if(savedOnly)applyFilter();
        });
    }
    boolean isHome(){return tab.equals("home");}
    void setLanguage(String language){if(lang.equals(language))return;saveList();int y=categoryScroll==null?0:categoryScroll.getScrollY();lang=language;render();if(tab.equals("categories"))restoreVerticalScroll(categoryScroll,y);}
    void showHome(){categoryTrail=false;resetOptions();savedOnly=false;tab="home";homeSlide=0;selectedCategory="";query="";lastIndex=0;lastTop=0;render();host.nativeSectionChanged();}
    void showCatalogue(String category){categoryTrail=false;resetOptions();savedOnly=false;tab="shop";selectedCategory=category;query="";lastIndex=0;lastTop=0;render();host.nativeSectionChanged();refreshCatalogue();}
    void showSearch(){categoryTrail=false;resetOptions();savedOnly=false;tab="search";selectedCategory="";query="";lastIndex=0;lastTop=0;render();host.nativeSectionChanged();refreshCatalogue();}
    private void hideKeyboard(){View focus=findFocus();if(focus!=null){((InputMethodManager)getContext().getSystemService(Context.INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(focus.getWindowToken(),0);focus.clearFocus();}}
    private void open(String route){hideKeyboard();saveList();host.openRoute(route);}
    // Live data should not replay the entrance animation or jump to the top of Home.
    private void refreshHomeLayout(){
        if(!isHome())return;
        View old=main.getChildAt(0);int y=old==null?0:old.getScrollY();
        render(false);
        View target=main.getChildAt(0);if(target==null)return;
        target.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener(){
            @Override public boolean onPreDraw(){
                target.getViewTreeObserver().removeOnPreDrawListener(this);
                if(isHome()&&main.getChildAt(0)==target)target.scrollTo(0,y);
                return true;
            }
        });
    }
    private void render(){render(true);}
    private void render(boolean animate){
        // Old editorial views are being replaced. Drop queued work for them, not current detail photos.
        editorialWorker.getQueue().clear();
        steppers.clear();emptyTitle=null;emptyCopy=null;emptyAction=null;shopHeading=null;basketLink=null;homeWallet=null;catalogueTitle=null;searchExtras=null;shopFilterButton=null;categoryScroll=null;hideKeyboard();removeAllViews();list=null;adapter=null;categoryRail=null;
        setLayoutDirection(lang.equals("ar")?View.LAYOUT_DIRECTION_RTL:View.LAYOUT_DIRECTION_LTR);
        // Keep the original logo and wordmark aligned with the leading edge (mirrored in Arabic).
        int screenWidth=getResources().getConfiguration().screenWidthDp;
        boolean directLanguage=screenWidth>=360&&getResources().getConfiguration().fontScale<=1.15f;
        int side=directLanguage?96:48, headerPad=8;
        header=row();pad(header,headerPad,0,headerPad,0);header.setBackgroundColor(NativeDesign.HEADER_IVORY);
        LinearLayout leading=row(),trailing=row();leading.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);trailing.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
        FrameLayout menuButton=NativeDesign.iconButton(getContext(),"menu",t("Open menu","افتح القائمة","Ouvrir le menu"),()->showNavigationMenu(null),NativeDesign.HEADER_IVORY,NativeDesign.HEADER_GREEN);
        leading.addView(menuButton,new LayoutParams(dp(48),dp(48)));
        header.addView(leading,new LayoutParams(dp(48),dp(48)));
        LinearLayout brandGroup=row();brandGroup.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);brandGroup.setTag("side-brand");
        ImageView logo=NativeDesign.roundLogo(getContext());logo.setContentDescription(null);
        int logoSize=screenWidth<360?36:40;
        LayoutParams lpLogo=new LayoutParams(dp(logoSize),dp(logoSize));lpLogo.setMarginEnd(dp(6));brandGroup.addView(logo,lpLogo);
        LinearLayout wordmark=col();wordmark.setGravity(Gravity.CENTER_VERTICAL);
        int available=Math.max(64,screenWidth-2*headerPad-48-side-logoSize-6);
        TextView brand=text(t("Zayt w Mouneh","زيت ومونة","Zayt w Mouneh"),20,NativeDesign.HEADER_GREEN,false);
        NativeDesign.headerTypeface(brand,lang.equals("ar"));brand.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);brand.setMaxLines(1);
        if(largeText())fitChrome(brand,lang.equals("ar")?15:20,available);
        else if(android.os.Build.VERSION.SDK_INT>=26)brand.setAutoSizeTextTypeUniformWithConfiguration(12,20,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        else fitChrome(brand,available<150?15:20,available);
        wordmark.addView(brand,new LayoutParams(-1,dp(27)));
        TextView subtitle=text(t("LEBANON · EST. 2006","لبنان · منذ ٢٠٠٦","LIBAN · EST. 2006"),9,NativeDesign.HEADER_GREEN,false);
        subtitle.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        if(!lang.equals("ar"))subtitle.setLetterSpacing(.045f);subtitle.setMaxLines(1);
        if(largeText()||android.os.Build.VERSION.SDK_INT<26)fitChrome(subtitle,9,available);
        else subtitle.setAutoSizeTextTypeUniformWithConfiguration(7,9,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        wordmark.addView(subtitle,new LayoutParams(-1,dp(15)));
        brand.setEllipsize(android.text.TextUtils.TruncateAt.END);subtitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        brandGroup.addView(wordmark,new LayoutParams(0,dp(48),1));
        if(largeText()||android.os.Build.VERSION.SDK_INT<26)wordmark.addOnLayoutChangeListener((view,left,top,right,bottom,oldLeft,oldTop,oldRight,oldBottom)->{
            if(right-left!=oldRight-oldLeft&&right-left>0){
                int actual=Math.round((right-left)/getResources().getDisplayMetrics().density);
                fitChrome(brand,largeText()&&lang.equals("ar")?15:20,actual);
                fitChrome(subtitle,9,actual);
            }
        });
        header.addView(brandGroup,new LayoutParams(0,dp(56),1));
        // Small screens retain the language selector in the existing navigation menu.
        if(directLanguage){
            LinearLayout language=row();language.setGravity(Gravity.CENTER);
            TextView code=text(lang.toUpperCase(Locale.ROOT),12,NativeDesign.HEADER_GREEN,false);
            language.addView(code,new LayoutParams(-2,-2));language.addView(new NativeDesign.Icon(getContext(),"down",NativeDesign.HEADER_GREEN),new LayoutParams(dp(13),dp(13)));
            NativeDesign.action(language,t("Choose language","اختر اللغة","Choisir la langue"),host::chooseLanguage,NativeDesign.HEADER_IVORY,12,0);
            trailing.addView(language,new LayoutParams(dp(48),dp(48)));
        }
        basketBadge=new NativeDesign.CartButton(getContext(),t("Basket","السلة","Panier"),()->open("/basket"));trailing.addView(basketBadge,new LayoutParams(dp(48),dp(48)));updateBasketBadge();
        header.addView(trailing,new LayoutParams(dp(side),dp(48)));
        addView(header,new LayoutParams(-1,dp(64)));headerRule=NativeDesign.headerDivider(getContext());addView(headerRule);
        main=col();main.setBackgroundColor(CREAM);addView(main,new LayoutParams(-1,0,1));
        if(isHome())home();else if(tab.equals("categories"))categoryBrowser();else if(isMemberTab())member();else if(tab.equals("list"))pantryBody();else catalogue();
        if((isHome()||tab.equals("shop")||tab.equals("search"))&&getResources().getConfiguration().screenHeightDp>=(largeText()?640:520)){
            basketLink=button("",()->open("/basket"),GREEN,PAPER);
            basketLink.setBackground(NativeDesign.ripple(getContext(),NativeDesign.DEEP,19,0));basketLink.setElevation(dp(2));
            basketLink.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
            basketLink.setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);
            basketLink.setContentDescription(null);
            basketLink.setTextSize(14);basketLink.setMinHeight(dp(48));pad(basketLink,10,7,10,7);
            LayoutParams dock=new LayoutParams(-1,-2);dock.setMargins(dp(12),dp(4),dp(12),dp(5));addView(basketLink,dock);updateBasketBadge();
        }
        navDivider=NativeDesign.divider(getContext());addView(navDivider);nav=row();nav.setBackgroundColor(PAPER);pad(nav,3,4,3,5);
        tab("home",t("Home","الرئيسية","Accueil"),this::showHome);
        tab("points",t("Points","النقاط","Points"),()->showMember(true));
        tab("shop",t("Shop","المتجر","Boutique"),()->showCatalogue(""));
        tab("list",t("My Pantry","مونتي","Mes listes"),()->pantry(""));
        tab("account",t("Account","حسابي","Compte"),()->showMember(false));
        nav.setMinimumHeight(dp(68));addView(nav,new LayoutParams(-1,largeText()&&!shortWide()?-2:dp(68)));nav.setElevation(dp(5));setImeVisible(imeVisible);if(animate)NativeDesign.appear(main);
    }
    private void tab(String id,String label,Runnable go){
        boolean active=tab.equals(id)||(id.equals("shop")&&tab.equals("search"))||(id.equals("home")&&tab.equals("categories"));LinearLayout l=col();l.setGravity(Gravity.CENTER);pad(l,2,3,2,3);
        int color=active?GREEN:MUTED;
        FrameLayout icon=new FrameLayout(getContext());icon.setBackground(shape(active?GOLD:PAPER,16,0));
        NativeDesign.Icon li=new NativeDesign.Icon(getContext(),id,color);FrameLayout.LayoutParams ip=new FrameLayout.LayoutParams(dp(23),dp(23),Gravity.CENTER);icon.addView(li,ip);
        l.addView(icon,new LayoutParams(dp(49),dp(31)));
        TextView v=text(label,lang.equals("ar")?10:11,color,active);v.setGravity(Gravity.CENTER);v.setMaxLines(largeText()&&!shortWide()?2:1);v.setEllipsize(android.text.TextUtils.TruncateAt.END);
        if(largeText()){v.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP,lang.equals("ar")?13:14);if(!shortWide()){v.setMinLines(2);l.setGravity(Gravity.TOP|Gravity.CENTER_HORIZONTAL);}}
        l.addView(v,new LayoutParams(-1,-2));
        click(l,label,()->{if(!tab.equals(id)||id.equals("shop")&&savedOnly)go.run();},PAPER,14);nav.addView(l,new LayoutParams(0,-1,1));
    }
    private void notifyReturns(){
        if(!isShown()||!hasWindowFocus())return;
        Map<String,?> flags=prefs().getAll();ArrayList<Product> matches=new ArrayList<>();
        for(Product p:products)if(p.price!=null&&NativeShopActivity.safeProduct(p.live)&&Boolean.TRUE.equals(flags.get("watch:"+p.id)))matches.add(p);
        if(matches.isEmpty())return;
        // Older in-app-only watches are not silently promoted to system notifications.
        ArrayList<Product> deviceMatches=new ArrayList<>();
        for(Product p:matches)if(Boolean.TRUE.equals(flags.get("watch-device:"+p.id)))deviceMatches.add(p);
        if(!deviceMatches.isEmpty()){
            ArrayList<String> deviceNames=new ArrayList<>();for(Product p:deviceMatches)deviceNames.add(p.name(lang));
            String heading=t("Back in stock","متوفر مجدداً","De retour en stock");
            String message=deviceMatches.size()==1?deviceNames.get(0)+" · "+t("Available again","متوفر مجدداً","À nouveau disponible"):
                t("Watched products are available again: ","منتجات تتابعها متوفرة مجدداً: ","Produits suivis de nouveau disponibles : ")+String.join(", ",deviceNames.subList(0,Math.min(3,deviceNames.size())))+(deviceNames.size()>3?" +"+(deviceNames.size()-3):"");
            String destination=deviceMatches.size()==1?"/product/"+deviceMatches.get(0).id:"/shop";
            if(ShopNotification.post(getContext(),ShopNotification.STOCK,lang,"stock",53,heading,message,
                t("View products","عرض المنتجات","Voir les produits"),ShopNotification.open(getContext(),destination,"stock"))){
                android.content.SharedPreferences.Editor edit=prefs().edit();
                for(Product p:deviceMatches)edit.remove("watch:"+p.id).remove("watch-device:"+p.id);
                edit.apply();matches.removeAll(deviceMatches);
            }
        }
        if(matches.isEmpty())return;
        String[] names=new String[matches.size()];for(int i=0;i<names.length;i++)names[i]=matches.get(i).name(lang);
        new ShopSheet(getContext(),lang).heading(t("Back in stock","متوفر مجدداً","De retour en stock"))
            .setItems(names,(d,i)->{Product p=matches.get(i);prefs().edit().remove("watch:"+p.id).remove("watch-device:"+p.id).apply();openProduct(p);})
            .setNegativeButton(t("Dismiss all","إغلاق الكل","Tout fermer"),(d,w)->{
                for(Product p:matches)prefs().edit().remove("watch:"+p.id).remove("watch-device:"+p.id).apply();
            }).show();
    }
    private boolean fresh(Product p){
        if(p.live==null)return false;
        String date=p.live.optString("addedAt","");
        if(date.length()<19)return false;
        try{
            java.text.SimpleDateFormat iso=new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss",Locale.US);
            iso.setTimeZone(TimeZone.getTimeZone("UTC"));iso.setLenient(false);
            long age=System.currentTimeMillis()-iso.parse(date.substring(0,19)).getTime();
            return age>=0&&age<14L*86400000;
        }catch(Exception ignored){return false;}
    }
    private void discovery(LinearLayout body){
        ArrayList<Product> arrivals=new ArrayList<>(),season=new ArrayList<>(),picked=new ArrayList<>();
        HashSet<String> interest=new HashSet<>(),viewed=new HashSet<>(recent("views"));
        for(String id:recent("views")){Product p=product(id);if(p!=null)interest.add(p.category);}
        for(String id:saved){Product p=product(id);if(p!=null)interest.add(p.category);}
        for(Product p:products){
            if(fresh(p)&&arrivals.size()<5)arrivals.add(p);
            else if("seasonal".equals(p.availability)&&season.size()<5)season.add(p);
            else if(interest.contains(p.category)&&p.price!=null&&!saved.contains(p.id)&&!viewed.contains(p.id)&&picked.size()<4)picked.add(p);
        }
        if(!arrivals.isEmpty()){sectionTitle(body,t("New","جديد","Nouveautés"),t("Shop","المتجر","Boutique"),()->showCatalogue(""));productRail(body,arrivals);space(body,20);}
        if(!season.isEmpty()){sectionTitle(body,t("In season","موسميات","De saison"),t("Shop","المتجر","Boutique"),()->showCatalogue(""));productRail(body,season);space(body,20);}
        if(!picked.isEmpty()){sectionTitle(body,t("You may like","قد يعجبك","Pour vous"),t("Shop","المتجر","Boutique"),()->showCatalogue(""));productRail(body,picked);space(body,20);}
    }
    private String oilSizeRange(Product oil){
        if(oil.live==null)return t("500 ml to 17.54 L","٥٠٠ مل – ١٧٫٥٤ لتر","500 ml à 17,54 L");
        if(!NativeShopActivity.safeProduct(oil.live))return "";
        JSONArray variants=oil.live.optJSONArray("variants");if(variants==null)return "";
        double min=Double.POSITIVE_INFINITY,max=0;String small="",large="";
        java.util.regex.Pattern volume=java.util.regex.Pattern.compile("^([0-9]+(?:[.,][0-9]+)?)\\s*(ml|l)$",java.util.regex.Pattern.CASE_INSENSITIVE);
        for(int i=0;i<variants.length();i++){
            JSONObject v=variants.optJSONObject(i);if(v==null||NativeShopActivity.cents(v)<=0)continue;
            String en=v.optString("sizeEn","").trim();java.util.regex.Matcher match=volume.matcher(en);if(!match.matches())continue;
            double ml=Double.parseDouble(match.group(1).replace(',','.'))*("l".equalsIgnoreCase(match.group(2))?1000:1);
            if(!Double.isFinite(ml)||ml<=0)continue;
            String label=lang.equals("ar")?v.optString("sizeAr",en):lang.equals("fr")?v.optString("sizeFr",en.replace('.',',')):en;
            if(ml<min){min=ml;small=label;}if(ml>max){max=ml;large=label;}
        }
        return small.isEmpty()?"":small.equals(large)?small:small+t(" to "," – "," à ")+large;
    }
    private void home(){
        ScrollView scroll=new ScrollView(getContext());scroll.setFillViewport(false);scroll.setVerticalScrollBarEnabled(false);
        scroll.setOnScrollChangeListener((v,x,y,oldX,oldY)->header.setElevation(y>0?dp(3):0));
        LinearLayout body=col();pad(body,14,12,14,26);scroll.addView(body,new ScrollView.LayoutParams(-1,-2));main.addView(scroll,new LayoutParams(-1,-1));
        LinearLayout search=row();pad(search,14,9,12,9);search.addView(new NativeDesign.Icon(getContext(),"search",MUTED),new LayoutParams(dp(23),dp(23)));
        TextView hint=text(t("Find your favourite mouneh","ابحث عن مونة تحبّها","Trouvez vos produits favoris"),15,MUTED,false);hint.setPaddingRelative(dp(10),0,0,0);hint.setMaxLines(1);hint.setEllipsize(android.text.TextUtils.TruncateAt.END);
        search.addView(hint,new LayoutParams(0,-2,1));click(search,t("Search products","ابحث عن المنتجات","Rechercher des produits"),this::showSearch,PAPER,16);search.setBackground(NativeDesign.ripple(getContext(),PAPER,16,LINE));search.setMinimumHeight(dp(50));body.addView(search,new LayoutParams(-1,largeText()?-2:dp(50)));space(body,12);

        // A single strong editorial hero, using the existing store artwork.
        boolean wide=getResources().getConfiguration().screenWidthDp>=600;
        FrameLayout cover=new FrameLayout(getContext());
        cover.setBackground(shape(NativeDesign.DEEP,24,0));cover.setClipToOutline(true);
        ImageView real=image("",ImageView.ScaleType.CENTER_CROP);
        real.setClipToOutline(false);real.setBackground(null);
        FrameLayout.LayoutParams art=new FrameLayout.LayoutParams(-1,-1);
        if(wide){art.width=dp(getResources().getConfiguration().screenWidthDp*.62f);art.gravity=Gravity.END;}
        cover.addView(real,art);
        View shade=new View(getContext());
        GradientDrawable.Orientation direction=wide?(lang.equals("ar")?GradientDrawable.Orientation.RIGHT_LEFT:GradientDrawable.Orientation.LEFT_RIGHT):GradientDrawable.Orientation.BOTTOM_TOP;
        shade.setBackground(new GradientDrawable(direction,wide?new int[]{NativeDesign.DEEP,NativeDesign.DEEP,0x10082d13,0}:new int[]{NativeDesign.DEEP,0xf9082d13,0x9f082d13,0x08082d13,0}));
        cover.addView(shade,new FrameLayout.LayoutParams(-1,-1));
        LinearLayout hc=col();pad(hc,20,wide?24:125,20,20);hc.setGravity(Gravity.BOTTOM|Gravity.START);
        TextView headline=text(t("Village-made mouneh, with love and care.","مونة بلدية محضّرة بكل عناية ومحبة","La mouneh du village, faite avec amour."),lang.equals("ar")?24:getResources().getConfiguration().screenWidthDp<360?28:30,PAPER,true);headline.setMinLines(wide?2:3);headline.setLineSpacing(0,1.05f);headline.setShadowLayer(dp(4),0,dp(1),0x99000000);
        TextView sub=text(t("LEBANON   /   SINCE 2006","لبنان   /   منذ ٢٠٠٦","LIBAN   /   DEPUIS 2006"),11,GOLD,true);if(!lang.equals("ar"))sub.setLetterSpacing(.11f);sub.setBackground(shape(0xf5082d13,15,0));pad(sub,10,4,10,4);hc.addView(sub,new LayoutParams(-2,-2));space(hc,7);hc.addView(headline);space(hc,12);
        String[] pictures={"hero.webp","gift-hero.webp","story-olives.webp"};
        String[] headlines={headline.getText().toString(),t("A gift from Lebanon","هدية من لبنان","Un cadeau du Liban"),t("Cook with mouneh","اطبخوا مع المونة","Cuisiner avec la mouneh")};
        String[] captions={sub.getText().toString(),t("GIFT BOXES","صناديق الهدايا","COFFRETS"),t("RECIPES","وصفات","RECETTES")};
        String[] actionsText={t("Shop now","تسوّق الآن","Acheter"),t("Choose a gift","اختر هدية","Offrir"),t("See recipes","الوصفات","Recettes")};
        LinearLayout rail=row();TextView cta=button(actionsText[homeSlide],()->{
            if(homeSlide==0)showCatalogue("");else open(homeSlide==1?"/gift":"/recipes");
        },GOLD,NativeDesign.DEEP);
        cta.setTextSize(16);pad(cta,19,10,19,10);cta.setMaxLines(2);rail.addView(cta,new LayoutParams(-2,-2));rail.addView(new View(getContext()),new LayoutParams(0,1,1));
        TextView pager=text("",15,PAPER,true);pager.setGravity(Gravity.CENTER);pager.setBackground(shape(0xc0082d13,22,0));
        Runnable drawSlide=()->{
            int i=homeSlide;showEditorial(real,pictures[i],null);headline.setText(headlines[i]);sub.setText(captions[i]);
            cta.setText(actionsText[i]);cta.setContentDescription(actionsText[i]);
            pager.setText(i==0?"●  ○  ○":i==1?"○  ●  ○":"○  ○  ●");
            pager.setContentDescription(t("Next banner","التالي","Suivant")+" "+(i+1)+"/3");
        };
        Runnable changeSlide=()->{drawSlide.run();NativeDesign.pulse(pager);};
        pager.setFocusable(true);
        pager.setOnClickListener(v->{homeSlide=(homeSlide+1)%3;changeSlide.run();});
        rail.addView(pager,new LayoutParams(dp(78),dp(48)));hc.addView(rail,new LayoutParams(-1,-2));drawSlide.run();
        GestureDetector swipe=new GestureDetector(getContext(),new GestureDetector.SimpleOnGestureListener(){
            public boolean onDown(MotionEvent e){return true;}
            public boolean onSingleTapUp(MotionEvent e){cta.performClick();return true;}
            public boolean onFling(MotionEvent a,MotionEvent b,float x,float y){
                if(a==null||Math.abs(x)<Math.abs(y)||Math.abs(a.getX()-b.getX())<dp(40))return false;
                homeSlide=(homeSlide+((x<0)!=lang.equals("ar")?1:2))%3;changeSlide.run();return true;
            }
        });
        cover.setOnTouchListener((v,e)->swipe.onTouchEvent(e));
        cover.addView(hc,new FrameLayout.LayoutParams(wide?dp(getResources().getConfiguration().screenWidthDp*.46f):-1,-2,Gravity.START|Gravity.BOTTOM));
        cover.setMinimumHeight(dp(wide?230:284));cover.setElevation(dp(2));body.addView(cover,new LayoutParams(-1,-2));space(body,18);

        sectionTitle(body,t("Categories","الفئات","Catégories"),t("View all","عرض الكل","Tout voir"),this::browseHomeCategories);
        LinearLayout categoriesRow=row();categoriesRow.setGravity(Gravity.TOP);categoriesRow.setTag("home-categories");String[] cats={"Olive Oil","Honey","Mouneh","Spices"};String[] ids={"extra-virgin-olive-oil","oak-honey","zaatar-baladi-extra","bhar-dajaj"};
        HorizontalScrollView aisles=new HorizontalScrollView(getContext());aisles.setHorizontalScrollBarEnabled(false);aisles.setTag("home-category-rail");
        for(int i=0;i<cats.length;i++)category(categoriesRow,cats[i],ids[i]);
        for(String name:categories)if(!Arrays.asList(cats).contains(name)){
            for(Product p:products)if(name.equals(p.category)){category(categoriesRow,name,p.id);break;}
        }
        aisles.addView(categoriesRow);body.addView(aisles,new LayoutParams(-1,-2));space(body,22);
        if(bundledLoading){
            TextView loading=text(t("Preparing the catalogue…","جارٍ تجهيز الكتالوج…","Préparation du catalogue…"),15,MUTED,false);
            loading.setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);body.addView(loading);
            return;
        }

        Product oil=product("extra-virgin-olive-oil");if(oil!=null){
            // Signature olive oil: a full-bleed, unpadded original photograph and editorial copy.
            LinearLayout feature=row();feature.setTag("signature-oil");feature.setGravity(Gravity.CENTER_VERTICAL);
            String oilTitle=t("Extra virgin olive oil","زيت زيتون بكر ممتاز","Huile d’olive vierge extra");
            Runnable chooseOil=()->openProduct(oil);
            click(feature,oilTitle,chooseOil,NativeDesign.HARVEST,20);
            feature.setBackground(NativeDesign.ripple(getContext(),0xfff2dfb7,20,NativeDesign.HARVEST_LINE));
            feature.setClipToOutline(true);
            int screen=getResources().getConfiguration().screenWidthDp;
            int photoWidth=Math.min(220,Math.round((screen-28)*.43f));
            feature.setMinimumHeight(dp(Math.max(184,Math.round(photoWidth*1.25f))));
            LinearLayout details=col();details.setPaddingRelative(dp(14),dp(15),dp(10),dp(15));details.setGravity(Gravity.CENTER_VERTICAL);
            TextView oilName=text(oilTitle,screen<360?22:25,NativeDesign.DEEP,false);
            NativeDesign.editorialTypeface(oilName,lang.equals("ar"));oilName.setLineSpacing(0,1.05f);
            details.addView(oilName,new LayoutParams(-1,-2));
            String range=oilSizeRange(oil);
            if(!range.isEmpty()){
                space(details,8);
                TextView sizes=text(range,12,NativeDesign.MUTED,false);
                details.addView(sizes,new LayoutParams(-1,-2));
            }
            space(details,12);
            TextView choose=button(t("Choose your size","اختر الحجم","Choisir le format"),chooseOil,NativeDesign.DEEP,PAPER);
            choose.setTextSize(13);NativeDesign.style(choose,false,lang.equals("ar"));choose.setMinHeight(dp(48));pad(choose,8,8,8,8);
            details.addView(choose,new LayoutParams(-1,-2));
            feature.addView(details,new LayoutParams(0,-2,1));
            ImageView photo=image("",ImageView.ScaleType.CENTER_CROP);
            photo.setTag("oil-feature-photo");photo.setBackground(null);photo.setClipToOutline(false);
            showProductPhoto(photo,oil.id,oil.live,true);
            feature.addView(photo,new LayoutParams(dp(photoWidth),-1));
            body.addView(feature,new LayoutParams(-1,-2));space(body,24);
        }
        ArrayList<Product> festive=selectProducts("festive-gift-box-10","festive-gift-box-12","festive-gift-box-25");if(!festive.isEmpty()){LinearLayout gifts=row();pad(gifts,15,10,12,10);
            click(gifts,t("Festive Collection","مجموعة الأعياد","Collection festive"),()->open("/gift"),0xff70263b,18);
            gifts.addView(text(t("Festive Collection","مجموعة الأعياد","Collection festive"),23,PAPER,true),new LayoutParams(0,-2,1));
            gifts.addView(new NativeDesign.Icon(getContext(),"chevron",GOLD),new LayoutParams(dp(27),dp(27)));
            body.addView(gifts);space(body,10);productRail(body,festive);space(body,24);}
        ArrayList<Product> popular=new ArrayList<>();
        for(Product item:products)if(bestSeller(item)&&popular.size()<8)popular.add(item);
        if(!popular.isEmpty()){
            sectionTitle(body,t("Bestsellers","الأكثر مبيعاً","Meilleures ventes"),t("All","الكل","Tout"),()->showCatalogue(""));
            productRail(body,popular);space(body,20);
        }
        ArrayList<Product> history=selectProducts(recent("views").toArray(new String[0]));
        if(!history.isEmpty()){
            sectionTitle(body,t("Recent","مؤخراً","Récents"),t("Clear","مسح","Effacer"),()->{prefs().edit().remove("views").apply();render();});
            productRail(body,history);space(body,20);
        }

        LinearLayout shortcuts=row();
        String[] labels={t("♥  Saved","♥  محفوظاتي","♥  Favoris"),t("Recipes","وصفات","Recettes"),t("Wholesale","الجملة","Vente en gros")};
        Runnable[] actions={this::openSaved,()->open("/recipes"),()->open("/wholesale")};
        for(int i=0;i<labels.length;i++){
            TextView shortcut=button(labels[i],actions[i],i==0?0xfff8e5dd:i==1?0xffe2edda:0xffffedbc,GREEN);
            pad(shortcut,2,4,2,4);shortcut.setTextSize(13);
            LayoutParams cell=new LayoutParams(0,-2,1);if(i!=2)cell.setMarginEnd(dp(6));shortcuts.addView(shortcut,cell);
        }
        body.addView(shortcuts);space(body,20);
        discovery(body);
        sectionTitle(body,t("Our Favourites","مفضّلاتنا","Nos favoris"),t("Shop all","تسوّق الكل","Tout voir"),()->showCatalogue(""));
        productRail(body,selectProducts("zaatar-baladi-extra","flower-honey","kishek-zayt-w-mouneh","debes-el-remen","zaytoun-akhdar-beqaa","burglur-asmar-kheshen","semaq"));space(body,22);
        homeWallet=row();bindHomeWallet(homeWallet);body.addView(homeWallet);space(body,18);
        FrameLayout story=new FrameLayout(getContext());
        String storyTitle=t("Our story","قصّتنا","Notre histoire");
        click(story,storyTitle,()->open("/about"),GREEN,20);story.setClipToOutline(true);
        story.addView(image("story-shop.webp",ImageView.ScaleType.CENTER_CROP),new FrameLayout.LayoutParams(-1,-1));
        TextView storyLink=text(storyTitle,23,PAPER,true);pad(storyLink,18,40,18,16);
        storyLink.setBackground(new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP,new int[]{0xf710291c,0}));
        story.addView(storyLink,new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM));
        body.addView(story,new LayoutParams(-1,dp(wide?235:178)));space(body,14);
        LinearLayout delivery=row();pad(delivery,14,12,14,12);
        delivery.addView(new NativeDesign.Icon(getContext(),"truck",GREEN),new LayoutParams(dp(25),dp(25)));
        String deliveryText=t("Delivery","التوصيل","Livraison");
        LinearLayout deliveryCopy=col();pad(deliveryCopy,10,0,10,0);
        deliveryCopy.addView(text(deliveryText,15,GREEN,true));
        deliveryCopy.addView(text(t("Fees depend on your address. We confirm before dispatch.","تقدير حسب المنطقة. نؤكد الكلفة قبل الإرسال.","Estimation selon l’adresse. Frais confirmés avant l’expédition."),14,MUTED,false));
        delivery.addView(deliveryCopy,new LayoutParams(0,-2,1));
        delivery.addView(new NativeDesign.Icon(getContext(),"chevron",GREEN),new LayoutParams(dp(20),dp(20)));
        delivery.setOnClickListener(v->open("/returns"));delivery.setBackground(NativeDesign.ripple(getContext(),PAPER,16,LINE));body.addView(delivery);
    }
    private void bindHomeWallet(LinearLayout points){
        points.removeAllViews();pad(points,16,16,16,16);
        boolean guest=memberStatus.equals("guest"),ready=memberStatus.equals("ready");
        String benefit=guest?t("Create your account and verify your email for 20 welcome points.","أنشئ حسابك وأكّد بريدك لتحصل على ٢٠ نقطة ترحيبية.","Créez votre compte et confirmez votre e-mail pour obtenir 20 points."):
            ready?memberData.optInt("balance")+t(" points"," نقطة"," points")+" · "+voucherValue(memberData):
            t("Open your wallet","افتح محفظتك","Ouvrir le portefeuille");
        click(points,benefit,()->showMember(true),NativeDesign.GREEN,20);
        if(guest){
        TextView ticket=text("+20",17,NativeDesign.DEEP,true);ticket.setGravity(Gravity.CENTER);
        ticket.setBackground(shape(GOLD,10,0));points.addView(ticket,new LayoutParams(dp(56),dp(44)));
        }else points.addView(new NativeDesign.Icon(getContext(),"points",GOLD),new LayoutParams(dp(36),dp(36)));
        LinearLayout copy=col();copy.setPaddingRelative(dp(12),0,dp(8),0);
        copy.addView(text(t("Mouneh Wallet","محفظة المونة","Portefeuille Mouneh"),19,PAPER,true));
        copy.addView(text(benefit,14,PAPER,false));points.addView(copy,new LayoutParams(0,-2,1));
        points.addView(new NativeDesign.Icon(getContext(),"chevron",PAPER),new LayoutParams(dp(20),dp(20)));

    }
    private ArrayList<Product> selectProducts(String... ids){ArrayList<Product> out=new ArrayList<>();for(String id:ids){Product p=product(id);if(p!=null)out.add(p);}return out;}
    private void sectionTitle(LinearLayout body,String title,String action,Runnable tap){LinearLayout h=row();TextView name=text(title,23,NativeDesign.DEEP,true);h.addView(name,new LayoutParams(0,-2,1));TextView link=text(action,13,GREEN,true);pad(link,12,7,12,7);link.setBackground(NativeDesign.ripple(getContext(),NativeDesign.SOFT,14,0));link.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);link.setMinHeight(dp(48));link.setFocusable(true);link.setOnClickListener(v->{NativeDesign.pulse(v);tap.run();});h.addView(link,new LayoutParams(-2,-2));body.addView(h);space(body,7);}
    private void productRail(LinearLayout body,List<Product> rows){
        HorizontalScrollView rail=new HorizontalScrollView(getContext());rail.setHorizontalScrollBarEnabled(false);rail.setFillViewport(false);LinearLayout cards=row();cards.setGravity(Gravity.TOP);rail.addView(cards,new HorizontalScrollView.LayoutParams(-2,-2));
        int width=Math.min(236,Math.max(largeText()?208:134,(getResources().getConfiguration().screenWidthDp-46)/Math.max(2,Math.min(3,columns()))));
        for(Product p:rows){LinearLayout card=gridCard();bindCard(card,p,dp(width-20));LayoutParams lp=new LayoutParams(dp(width),-2);lp.setMarginEnd(dp(9));cards.addView(card,lp);}body.addView(rail,new LayoutParams(-1,-2));
    }
    private ArrayList<String> orderedCategories(){
        LinkedHashSet<String> choices=new LinkedHashSet<>();
        for(String preferred:new String[]{"Olive Oil","Honey","Mouneh","Spices"})if(categories.contains(preferred))choices.add(preferred);
        choices.addAll(categories);
        return new ArrayList<>(choices);
    }
    private void browseHomeCategories(){
        View old=main.getChildAt(0);homeCategoryY=old==null?0:old.getScrollY();
        categoryScrollY=0;categoryTrail=false;tab="categories";render();host.nativeSectionChanged();
    }
    private void restoreVerticalScroll(View target,int y){
        if(target==null||y<=0)return;
        target.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener(){
            @Override public boolean onPreDraw(){
                ViewTreeObserver observer=target.getViewTreeObserver();
                if(observer.isAlive())observer.removeOnPreDrawListener(this);
                target.scrollTo(0,y);return true;
            }
        });
    }
    private void backFromCategories(){
        int y=homeCategoryY;showHome();restoreVerticalScroll(main.getChildAt(0),y);
    }
    private void openCategoryFromBrowser(String category){
        categoryScrollY=categoryScroll==null?0:categoryScroll.getScrollY();
        showCatalogue(category);categoryTrail=true;
    }
    private void returnToCategories(){
        categoryTrail=false;tab="categories";render();host.nativeSectionChanged();
        restoreVerticalScroll(categoryScroll,categoryScrollY);
    }
    private void refreshCategoryBrowser(){
        int y=categoryScroll==null?0:categoryScroll.getScrollY();
        render(false);restoreVerticalScroll(categoryScroll,y);
    }
    private void categoryBrowser(){
        LinearLayout top=row();pad(top,12,8,12,4);
        top.addView(NativeDesign.iconButton(getContext(),"back",t("Back","رجوع","Retour"),this::backFromCategories,CREAM,GREEN),new LayoutParams(dp(48),dp(48)));
        TextView heading=text(t("All categories","كل الفئات","Toutes les catégories"),23,NativeDesign.DEEP,true);
        heading.setPaddingRelative(dp(8),0,0,0);top.addView(heading,new LayoutParams(0,-2,1));main.addView(top);
        categoryScroll=new ScrollView(getContext());categoryScroll.setTag("all-categories-scroll");categoryScroll.setFillViewport(true);
        LinearLayout body=col();pad(body,14,5,14,20);categoryScroll.addView(body,new ScrollView.LayoutParams(-1,-2));
        main.addView(categoryScroll,new LayoutParams(-1,0,1));
        TextView all=button(t("Shop all products","تسوّق كل المنتجات","Voir tous les produits"),()->openCategoryFromBrowser(""),NativeDesign.SOFT,GREEN);
        body.addView(all,new LayoutParams(-1,-2));space(body,14);
        ArrayList<String> names=orderedCategories();
        if(names.isEmpty()){
            body.addView(text(t("Categories are loading. Please try again.","جارٍ تحميل الفئات. حاول مجدداً.","Chargement des catégories. Réessayez."),15,MUTED,false));
            body.addView(button(t("Refresh","تحديث","Actualiser"),this::refreshCatalogue,GREEN,PAPER));return;
        }
        int width=getResources().getConfiguration().screenWidthDp;
        int span=largeText()?(width>=600?2:width<340||fontScale()>1.65f?1:2):width>=840?4:width>=580?3:2;
        int diameter=Math.min(128,Math.max(64,(width-28-10*(span-1))/span-28));
        for(int start=0;start<names.size();start+=span){
            LinearLayout line=row();line.setGravity(Gravity.TOP);body.addView(line,new LayoutParams(-1,-2));
            for(int j=0;j<span;j++){
                int index=start+j;
                LayoutParams lp=new LayoutParams(0,-2,1);if(j<span-1)lp.setMarginEnd(dp(10));
                if(index>=names.size()){line.addView(new View(getContext()),lp);continue;}
                String name=names.get(index);
                LinearLayout tile=categoryTile(name,"",diameter,true,()->openCategoryFromBrowser(name));
                line.addView(tile,lp);
            }
            space(body,10);
        }
    }
    private static String categoryArt(String category){
        switch(category){
            case "Olive Oil":return "olive-oil";case "Honey":return "honey";case "Mouneh":return "mouneh";case "Spices":return "spices";
            case "Molasses":return "molasses";case "Olives":return "olives";case "Pickles":return "pickles";
            case "Herbs":return "herbs";case "Nuts + Seeds":return "nuts-seeds";case "Dates":return "dates";
            case "Debsy Carob":return "carob";case "Distillates + Syrups":return "distillates-syrups";case "Dried Foods":return "dried-foods";
            case "Flour":return "flour";case "Grains":return "grains";case "Pulses":return "pulses";case "Soap":return "soap";
            case "Sweets + Candy":return "sweets-candy";case "Oils":return "oils";case "Vinegars":return "vinegars";case "Condiments":return "condiments";
            default:return "";
        }
    }
    private void category(LinearLayout row,String category,String id){
        int screen=getResources().getConfiguration().screenWidthDp;
        int tileWidth=largeText()?Math.max(112,Math.min(160,(screen-28)/2)):Math.max(60,Math.min(102,(screen-28)/4-4));
        LinearLayout tile=categoryTile(category,id,Math.min(84,tileWidth-12),false,()->showCatalogue(category));
        LayoutParams lp=new LayoutParams(dp(tileWidth),-2);lp.setMarginEnd(dp(4));row.addView(tile,lp);
    }
    private LinearLayout categoryTile(String category,String id,int diameter,boolean spacious,Runnable tap){
        LinearLayout tile=col();pad(tile,spacious?10:3,spacious?13:4,spacious?10:3,spacious?13:5);tile.setGravity(Gravity.CENTER_HORIZONTAL);
        // The same approved circle-cropped artwork appears on Home and the dedicated page.
        ImageView picture=new ImageView(getContext()){
            private final Path circle=new Path();
            @Override protected void onDraw(Canvas canvas){
                int save=canvas.save();circle.reset();
                circle.addCircle(getWidth()/2f,getHeight()/2f,Math.min(getWidth(),getHeight())/2f,Path.Direction.CW);
                canvas.clipPath(circle);super.onDraw(canvas);canvas.restoreToCount(save);
            }
        };
        picture.setScaleType(ImageView.ScaleType.CENTER_CROP);
        picture.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        Product p=product(id);
        if(p==null)for(Product item:products)if(category.equals(item.category)){p=item;break;}
        Product representative=p;
        Runnable fallback=()->{
            if(representative!=null)showProductPhoto(picture,representative.id,representative.live,false);
            else picture.setImageResource(R.drawable.app_icon);
        };
        String art=categoryArt(category);
        if(!art.isEmpty())showEditorial(picture,"category-art/"+art+".webp",fallback);
        else fallback.run();
        GradientDrawable circleBackground=new GradientDrawable();circleBackground.setShape(GradientDrawable.OVAL);circleBackground.setColor(NativeDesign.SURFACE);
        picture.setBackground(circleBackground);picture.setPadding(0,0,0,0);tile.addView(picture,new LayoutParams(dp(diameter),dp(diameter)));
        space(tile,spacious?10:6);TextView title=text(categoryName(category),spacious?16:13,GREEN,true);title.setGravity(Gravity.CENTER);
        if(!spacious){title.setMaxLines(largeText()?3:2);title.setEllipsize(android.text.TextUtils.TruncateAt.END);}
        tile.addView(title,new LayoutParams(-1,-2));
        click(tile,categoryName(category),tap,PAPER,spacious?20:15);
        if(spacious)tile.setBackground(NativeDesign.ripple(getContext(),PAPER,20,LINE));
        return tile;
    }
    String categoryName(String c){
        if(lang.equals("fr"))return frenchCategories.optString(c,c);
        if(!lang.equals("ar"))return c;
        switch(c){
            case "Olive Oil":return "زيت الزيتون";case "Honey":return "عسل";case "Mouneh":return "مونة";case "Spices":return "بهارات";case "Condiments":return "توابل وإضافات";case "Dates":return "تمور";case "Debsy Carob":return "دبسي خروب";case "Distillates + Syrups":return "مقطّرات وشراب";case "Dried Foods":return "أطعمة مجففة";case "Flour":return "طحين";case "Grains":return "حبوب";case "Herbs":return "أعشاب";case "Molasses":return "دبس";case "Nuts + Seeds":return "مكسرات وبذور";case "Oils":return "زيوت";case "Olives":return "زيتون";case "Pickles":return "كبيس";case "Pulses":return "بقوليات";case "Soap":return "صابون";case "Sweets + Candy":return "حلويات";case "Vinegars":return "خل";default:return c;
        }
    }
    private void showNavigationMenu(View anchor){
        hideKeyboard();
        android.app.Dialog dialog=new android.app.Dialog(getContext());
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        boolean rtl=lang.equals("ar");
        LinearLayout drawer=col();drawer.setBackground(shape(CREAM,24,0));drawer.setClipToOutline(true);
        drawer.setLayoutDirection(rtl?View.LAYOUT_DIRECTION_RTL:View.LAYOUT_DIRECTION_LTR);
        LinearLayout head=row();pad(head,16,12,12,12);head.setBackgroundColor(NativeDesign.DEEP);
        ImageView logo=new ImageView(getContext());logo.setImageResource(R.drawable.app_icon);
        logo.setBackground(shape(PAPER,26,0));logo.setClipToOutline(true);
        head.addView(logo,new LayoutParams(dp(40),dp(40)));
        TextView brand=text(t("Zayt w Mouneh","زيت ومونة","Zayt w Mouneh"),19,PAPER,true);pad(brand,10,0,6,0);
        head.addView(brand,new LayoutParams(0,-2,1));
        head.addView(NativeDesign.iconButton(getContext(),"close",t("Close menu","إغلاق القائمة","Fermer le menu"),dialog::dismiss,0xff244b2d,PAPER),new LayoutParams(dp(48),dp(48)));
        drawer.addView(head);
        ScrollView scroll=new ScrollView(getContext());scroll.setVerticalScrollBarEnabled(false);scroll.setVerticalFadingEdgeEnabled(true);scroll.setFadingEdgeLength(dp(16));
        LinearLayout links=col();pad(links,14,14,14,14);scroll.addView(links);drawer.addView(scroll,new LayoutParams(-1,0,1));
        LinearLayout quick=row();links.addView(quick);
        shortcut(quick,"home",t("Home","الرئيسية","Accueil"),()->{dialog.dismiss();showHome();},tab.equals("home"));
        shortcut(quick,"shop",t("Shop","المتجر","Boutique"),()->{dialog.dismiss();showCatalogue("");},tab.equals("shop")&&!savedOnly);
        shortcut(quick,"search",t("Search","بحث","Recherche"),()->{dialog.dismiss();showSearch();},tab.equals("search"));
        space(links,14);
        LinearLayout stories=row();links.addView(stories);
        campaign(stories,"gift-hero.webp",t("Gift boxes","صناديق الهدايا","Coffrets cadeaux"),()->{dialog.dismiss();open("/gift");});
        campaign(stories,"story-olives.webp",t("Recipes","وصفات","Recettes"),()->{dialog.dismiss();open("/recipes");});
        LinearLayout personal=menuGroup(links,t("My shopping","مشترياتي","Mes achats"));
        menuLink(personal,"heart",t("Saved products","المنتجات المحفوظة","Mes favoris"),()->{dialog.dismiss();openSaved();});
        menuLink(personal,"list",t("Shopping lists","قوائم التسوق","Listes de courses"),()->{dialog.dismiss();manageLists(null);});
        menuLink(personal,"account",t("My account","حسابي","Mon compte"),()->{dialog.dismiss();showMember(false);});
        menuLink(personal,"points",t("Mouneh Points","نقاط المونة","Mouneh Points"),()->{dialog.dismiss();showMember(true);});
        LinearLayout support=menuGroup(links,t("Shop & support","المتجر والدعم","Boutique et aide"));
        menuLink(support,"truck",t("Delivery & returns","التوصيل والإرجاع","Livraison et retours"),()->{dialog.dismiss();open("/returns");});
        menuLink(support,"phone",t("Contact us","اتصل بنا","Contact"),()->{dialog.dismiss();open("/contact");});
        menuLink(support,"store",t("Wholesale & business","الجملة والشركات","Vente en gros"),()->{dialog.dismiss();open("/wholesale");});
        menuLink(support,"leaf",t("Our story","قصّتنا","Notre histoire"),()->{dialog.dismiss();open("/about");});
        menuLink(support,"share",t("Share Zayt w Mouneh","مشاركة زيت ومونة","Partager Zayt w Mouneh"),()->{dialog.dismiss();android.content.Intent intent=new android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain");intent.putExtra(android.content.Intent.EXTRA_TEXT,"Zayt w Mouneh\nhttps://zaytwmouneh.com/");getContext().startActivity(android.content.Intent.createChooser(intent,t("Share","مشاركة","Partager")));});
        LinearLayout legal=menuGroup(links,t("Privacy & terms","الخصوصية والشروط","Confidentialité et conditions"));
        menuLink(legal,"shield",t("Privacy policy","سياسة الخصوصية","Politique de confidentialité"),()->{dialog.dismiss();open("/privacy");});
        menuLink(legal,"book",t("Terms of service","شروط الخدمة","Conditions"),()->{dialog.dismiss();open("/terms");});
        LinearLayout dock=row();pad(dock,13,9,13,10);dock.setBackgroundColor(PAPER);
        TextView locale=button(lang.toUpperCase(Locale.ROOT),()->{dialog.dismiss();host.chooseLanguage();},NativeDesign.SOFT,GREEN);
        pad(locale,2,0,2,0);dock.addView(locale,new LayoutParams(dp(54),dp(48)));
        int count=host.basketCount();
        TextView bag=button(t("View basket","عرض السلة","Voir le panier")+(count>0?"  ·  "+String.format(Locale.US,"$%.2f",host.subtotal()/100.0):""),()->{dialog.dismiss();open("/basket");},GREEN,Color.WHITE);
        LayoutParams bp=new LayoutParams(0,-2,1);bp.setMarginStart(dp(9));dock.addView(bag,bp);drawer.addView(dock);
        dialog.setContentView(drawer);dialog.setCanceledOnTouchOutside(true);dialog.show();
        Window window=dialog.getWindow();
        if(window!=null){
            window.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
            int width=getResources().getDisplayMetrics().widthPixels;
            window.setLayout(Math.min(dp(398),width-dp(30)),-1);
            window.setGravity((rtl?Gravity.RIGHT:Gravity.LEFT)|Gravity.CENTER_VERTICAL);
            WindowManager.LayoutParams lp=window.getAttributes();lp.x=dp(8);lp.verticalMargin=.012f;window.setAttributes(lp);
            window.setDimAmount(.46f);
        }
        drawer.setAlpha(1f);
    }
    private LayoutParams tileParams(LinearLayout parent,int height){
        LayoutParams lp=new LayoutParams(0,height,1);if(parent.getChildCount()>0)lp.setMarginStart(dp(8));return lp;
    }
    private void shortcut(LinearLayout parent,String icon,String name,Runnable tap,boolean active){
        LinearLayout tile=col();tile.setGravity(Gravity.CENTER);pad(tile,2,10,2,9);
        tile.addView(new NativeDesign.Icon(getContext(),icon,active?GOLD:GREEN),new LayoutParams(dp(23),dp(23)));space(tile,4);
        TextView copy=text(name,12,active?PAPER:GREEN,true);copy.setGravity(Gravity.CENTER);tile.addView(copy);
        click(tile,name,tap,active?GREEN:PAPER,18);tile.setSelected(active);parent.addView(tile,tileParams(parent,-2));
    }
    private void campaign(LinearLayout parent,String asset,String title,Runnable tap){
        FrameLayout frame=new FrameLayout(getContext());click(frame,title,tap,GREEN,17);frame.setClipToOutline(true);
        ImageView photo=image(asset,ImageView.ScaleType.CENTER_CROP);photo.setBackground(null);photo.setClipToOutline(false);frame.addView(photo,new FrameLayout.LayoutParams(-1,-1));
        View shade=new View(getContext());shade.setBackground(new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP,new int[]{0xf2082d13,0x64082d13,0x08082d13}));
        frame.addView(shade,new FrameLayout.LayoutParams(-1,-1));
        TextView copy=text(title,15,Color.WHITE,true);pad(copy,11,4,10,10);copy.setShadowLayer(dp(3),0,1,Color.BLACK);
        frame.addView(copy,new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM));parent.addView(frame,tileParams(parent,dp(98)));
    }
    private LinearLayout menuGroup(LinearLayout parent,String title){
        TextView caption=text(title,21,NativeDesign.DEEP,true);pad(caption,3,16,3,8);parent.addView(caption);
        LinearLayout panel=col();panel.setBackground(shape(PAPER,19,0));panel.setClipToOutline(true);parent.addView(panel);return panel;
    }
    private void menuLink(LinearLayout links,String icon,String title,Runnable tap){
        if(links.getChildCount()>0){LayoutParams rule=new LayoutParams(-1,dp(1));rule.setMarginStart(dp(50));rule.setMarginEnd(dp(14));links.addView(NativeDesign.divider(getContext()),rule);}
        LinearLayout line=row();pad(line,15,10,12,10);
        line.addView(new NativeDesign.Icon(getContext(),icon,GREEN),new LayoutParams(dp(22),dp(22)));
        TextView label=text(title,14,INK,true);pad(label,12,0,12,0);line.addView(label,new LayoutParams(0,-2,1));
        if(icon.equals("heart")&&!saved.isEmpty()){
            TextView count=text(""+saved.size(),12,GREEN,true);count.setGravity(Gravity.CENTER);count.setBackground(shape(NativeDesign.SOFT,14,0));line.addView(count,new LayoutParams(dp(32),dp(26)));
        }
        line.addView(new NativeDesign.Icon(getContext(),"chevron",MUTED),new LayoutParams(dp(17),dp(17)));
        click(line,title,tap,PAPER,12);line.setMinimumHeight(dp(52));links.addView(line,new LayoutParams(-1,-2));
    }
    String voucherValue(JSONObject data){
        JSONArray levels=data.optJSONArray("rewards");
        if(levels==null||levels.length()==0)return t("Rewards unavailable","المكافآت غير متاحة","Récompenses indisponibles");
        double best=0;
        for(int i=0;i<levels.length();i++){
            JSONObject level=levels.optJSONObject(i);
            if(level!=null&&level.optBoolean("active",true)&&level.optInt("points")>0&&level.optInt("points")<=data.optInt("balance"))
                best=Math.max(best,level.optDouble("value",0));
        }
        return t("Best voucher ","أعلى قسيمة ","Meilleur bon ")+String.format(Locale.US,"$%.2f",best);
    }
    private void member(){
        ScrollView sc=new ScrollView(getContext());sc.setVerticalScrollBarEnabled(false);LinearLayout body=col();pad(body,16,14,16,24);sc.addView(body,new ScrollView.LayoutParams(-1,-2));main.addView(sc,new LayoutParams(-1,-1));
        boolean points=tab.equals("points");body.addView(text(points?t("Mouneh Points","نقاط المونة","Mouneh Points"):t("My account","حسابي","Mon compte"),24,INK,true));space(body,12);
        boolean signed=memberStatus.equals("ready");
        if(signed||memberStatus.equals("guest")){
            LinearLayout wallet=col();pad(wallet,19,19,19,19);
            wallet.setBackground(NativeDesign.wash(getContext(),NativeDesign.GREEN,NativeDesign.DEEP,24));wallet.setElevation(dp(3));
            LinearLayout top=row();
            top.addView(text(t("Mouneh Wallet","محفظة المونة","Portefeuille Mouneh"),20,PAPER,true),new LayoutParams(0,-2,1));
            ImageView seal=new ImageView(getContext());seal.setImageResource(R.drawable.app_icon);seal.setBackground(shape(PAPER,23,0));seal.setClipToOutline(true);
            top.addView(seal,new LayoutParams(dp(44),dp(44)));wallet.addView(top);space(wallet,13);
            wallet.addView(text((signed?memberData.optString("balance","—"):"+20")+t(" points"," نقطة"," points"),32,GOLD,true));
            space(wallet,6);
            wallet.addView(text(signed?voucherValue(memberData):t("Create your account and verify your email. One welcome bonus per customer, phone and email.","أنشئ حسابك وأكّد بريدك الإلكتروني. مكافأة واحدة لكل عميل ورقم هاتف وبريد إلكتروني.","Créez votre compte et confirmez votre e-mail. Une prime par client, numéro et adresse e-mail."),15,PAPER,false));
            if(signed&&points){
                space(wallet,14);
                wallet.addView(button(t("Redeem","استبدال","Utiliser"),()->open("/account#points"),GOLD,NativeDesign.DEEP));
            }
            body.addView(wallet,new LayoutParams(-1,-2));space(body,14);
        }
        if(memberStatus.equals("loading")){
            LinearLayout status=row();pad(status,12,13,12,13);status.setBackground(shape(PAPER,14,0));ProgressBar p=new ProgressBar(getContext());p.setIndeterminateTintList(ColorStateList.valueOf(GREEN));status.addView(p,new LayoutParams(dp(24),dp(24)));TextView label=text(t("Loading secure account…","جارٍ تحميل الحساب الآمن…","Chargement du compte sécurisé…"),14,MUTED,false);pad(label,12,0,0,0);status.addView(label,new LayoutParams(0,-2,1));body.addView(status);
        }else if(signed){
            if(!points){
                String n=memberData.optString("name","");if(!n.isEmpty()){body.addView(text(t("Hello, ","مرحباً، ","Bonjour, ")+n,20,INK,true));space(body,12);}
                accountRow(body,t("My orders","طلباتي","Mes commandes"),memberData.isNull("orders")?"—":memberData.optString("orders","—"),()->open("/account#orders"));
                accountRow(body,t("Profile and addresses","الملف والعناوين","Profil et adresses"),"",()->open("/account#profile"));
                accountRow(body,t("Mouneh Points","نقاط المونة","Mouneh Points"),memberData.optString("balance","—"),()->showMember(true));
                accountRow(body,t("Referrals","الإحالات","Parrainages"),"",()->open("/account#referrals"));
                accountRow(body,t("Manage account","إدارة الحساب","Gérer mon compte"),"",()->open("/account#overview"));
            }else{
                accountRow(body,t("Vouchers","القسائم","Bons"),memberData.isNull("wallet")?"—":memberData.optString("wallet","—"),()->open("/account#points"));
                accountRow(body,t("History","السجل","Historique"),"",()->open("/account#points"));
            }
        }else if(memberStatus.equals("setup")){
            body.addView(text(t("Complete your account setup","أكمل إعداد حسابك","Finalisez votre compte"),18,INK,true));space(body,9);body.addView(button(t("Continue securely","المتابعة بأمان","Continuer en sécurité"),()->open("/account"),GREEN,0xffffffff));
        }else if(memberStatus.equals("guest")){
            body.addView(button(t("Create account","إنشاء حساب","Créer un compte"),()->open("/account?auth=signup#signup"),GREEN,PAPER));space(body,9);
            body.addView(button(t("Sign in","تسجيل الدخول","Se connecter"),()->open("/account?auth=signin#signin"),PAPER,GREEN));
        }else{
            body.addView(text(t("Account information is unavailable right now.","معلومات الحساب غير متاحة حالياً.","Les informations du compte sont temporairement indisponibles."),15,MUTED,false));space(body,9);
            body.addView(button(t("Try again","حاول مجدداً","Réessayer"),this::refreshMember,GREEN,0xffffffff),new LayoutParams(-1,dp(48)));space(body,8);body.addView(button(t("Continue to secure sign-in","المتابعة لتسجيل الدخول الآمن","Continuer vers la connexion sécurisée"),()->open("/account?auth=signin#signin"),PAPER,GREEN));
        }
        if(points){
            if(signed){
                int total=memberData.optInt("balance",0),next=Integer.MAX_VALUE;String nextValue="";
                JSONArray levels=memberData.optJSONArray("rewards");
                if(levels!=null)for(int i=0;i<levels.length();i++){
                    JSONObject level=levels.optJSONObject(i);if(level==null)continue;
                    int target=level.optInt("points",0);if(level.optBoolean("active",true)&&target>total&&target<next){next=target;nextValue="$"+level.optString("value");}
                }
                if(next<Integer.MAX_VALUE){
                    ProgressBar bar=new ProgressBar(getContext(),null,android.R.attr.progressBarStyleHorizontal);
                    bar.setMax(next);bar.setProgress(total);bar.setProgressTintList(ColorStateList.valueOf(GREEN));
                    body.addView(bar,new LayoutParams(-1,dp(12)));
                    body.addView(text((next-total)+t(" points to unlock "," نقطة للحصول على "," points pour débloquer ")+nextValue,14,GREEN,true));
                }
            }
            JSONArray rewards=memberData.optJSONArray("rewards");if(rewards!=null&&rewards.length()>0){space(body,20);body.addView(text(t("Reward options","خيارات المكافآت","Options de récompense"),18,INK,true));space(body,9);
                for(int i=0;i<rewards.length();i++){JSONObject reward=rewards.optJSONObject(i);if(reward==null)continue;
                    if(!reward.optBoolean("active",true))continue;String label=reward.optString("points")+" "+t("points","نقطة","points"),value="$"+reward.optString("value");accountRow(body,label,value,()->open("/account#points"));}
            }
            space(body,14);body.addView(text(t("Earn","اكسب","Gagner"),19,INK,true));space(body,6);
            body.addView(text(t("Sign in before ordering. Points are credited after payment and delivery. Choose a reward to check its minimum spend and redeem it for a voucher.","سجّل الدخول قبل الطلب. تُضاف النقاط بعد الدفع والتسليم. اختر مكافأة لمعرفة الحد الأدنى واستبدلها بقسيمة.","Connectez-vous avant de commander. Les points sont crédités après paiement et livraison. Choisissez une récompense pour voir le minimum requis et obtenir un bon."),15,INK,false));
            space(body,12);accountRow(body,t("How Mouneh Points work","كيف تعمل نقاط المونة","Fonctionnement des points"),"",()->open("/terms#terms-rewards"));
        }else if(!memberStatus.equals("loading")){
            space(body,17);accountRow(body,t("Privacy & account deletion","الخصوصية وحذف الحساب","Confidentialité et suppression"),"",()->open("/account-deletion"));
            accountRow(body,t("Contact support","اتصل بالدعم","Contacter l’assistance"),"",()->open("/contact"));
        }
        if(signed){space(body,12);body.addView(button(t("Refresh account","تحديث الحساب","Actualiser le compte"),this::refreshMember,PAPER,GREEN));}
    }
    private void accountRow(LinearLayout body,String title,String value,Runnable action){
        LinearLayout row=row();pad(row,14,12,14,12);TextView label=text(title,15,INK,true);row.addView(label,new LayoutParams(0,-2,1));if(!value.isEmpty()){TextView v=text(value,15,GREEN,true);pad(v,8,0,8,0);row.addView(v);}
        row.addView(new NativeDesign.Icon(getContext(),"chevron",GREEN),new LayoutParams(dp(20),dp(20)));click(row,title,action,PAPER,17);row.setBackground(NativeDesign.ripple(getContext(),PAPER,17,LINE));row.setMinimumHeight(dp(58));body.addView(row,new LayoutParams(-1,-2));space(body,7);
    }
    private int columns(){
        int width=getResources().getConfiguration().screenWidthDp;
        if(width>=320 && width<600 && getResources().getConfiguration().fontScale<=1.3f)return 2;
        return Math.max(1,Math.min(6,(width-18)/(int)(164*Math.max(1f,getResources().getConfiguration().fontScale))));
    }
    private void catalogue(){
        LinearLayout controls=col();pad(controls,14,11,14,5);main.addView(controls,new LayoutParams(-1,-2));
        LinearLayout titleLine=row();TextView heading=text(savedOnly?t("Saved products","المنتجات المحفوظة","Favoris"):tab.equals("search")?t("Search","بحث","Recherche"):t("Shop","المتجر","Boutique"),23,NativeDesign.DEEP,true);shopHeading=heading;titleLine.addView(heading,new LayoutParams(0,-2,1));FrameLayout sortButton=NativeDesign.iconButton(getContext(),"sort",t("Filters & sorting","تصفية وترتيب","Filtres et tri"),this::filters,GREEN,PAPER);shopFilterButton=sortButton;boolean compact=getResources().getConfiguration().screenHeightDp<640||largeText();
        if(!compact){LinearLayout titleBox=col();titleBox.addView(titleLine);space(titleBox,8);controls.addView(titleBox);catalogueTitle=titleBox;}
        LinearLayout searchbar=row();searchbar.setBackground(shape(PAPER,15,LINE));pad(searchbar,12,0,5,0);searchbar.addView(new NativeDesign.Icon(getContext(),"search",MUTED),new LayoutParams(dp(21),dp(21)));
        EditText field=new EditText(getContext());field.setSingleLine();field.setTextSize(14);field.setTextColor(INK);field.setHintTextColor(MUTED);field.setHint(savedOnly?t("Search saved products","ابحث في المحفوظات","Rechercher dans les favoris"):t("Find a product","ابحث عن منتج","Rechercher un produit"));NativeDesign.style(field,false,lang.equals("ar"));pad(field,8,4,2,4);field.setBackgroundColor(Color.TRANSPARENT);field.setText(query);if(lang.equals("ar"))field.setHorizontallyScrolling(false);field.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);int searchHeight=largeText()?Math.max(56,(int)(38*fontScale())):49;searchbar.addView(field,new LayoutParams(0,dp(searchHeight-3),1));
        FrameLayout clear=NativeDesign.iconButton(getContext(),"close",t("Clear search","مسح البحث","Effacer"),()->field.setText(""),PAPER,MUTED);clear.setVisibility(query.isEmpty()?GONE:VISIBLE);searchbar.addView(clear,new LayoutParams(dp(48),dp(48)));LinearLayout searchRow=row();searchRow.addView(searchbar,new LayoutParams(0,dp(searchHeight),1));LayoutParams sortParams=new LayoutParams(dp(48),dp(searchHeight));sortParams.setMarginStart(dp(8));searchRow.addView(sortButton,sortParams);controls.addView(searchRow,new LayoutParams(-1,dp(searchHeight)));LinearLayout extras=col();controls.addView(extras,new LayoutParams(-1,-2));searchExtras=extras;space(extras,8);
        if(tab.equals("search")&&!compact){
            HorizontalScrollView historyBar=new HorizontalScrollView(getContext());historyBar.setHorizontalScrollBarEnabled(false);
            LinearLayout recentRow=row();historyBar.addView(recentRow);extras.addView(historyBar);
            ArrayList<String> terms=recent("searches");
            if(!terms.isEmpty())recentRow.addView(button(t("Clear history","مسح السجل","Effacer"),()->{prefs().edit().remove("searches").apply();historyBar.setVisibility(GONE);},PAPER,GREEN));
            else terms.addAll(Arrays.asList(t("Olive oil","زيت زيتون","Huile d’olive"),t("Honey","عسل","Miel"),t("Zaatar","زعتر","Thym")));
            for(String term:terms)recentRow.addView(button(term,()->{field.setText(term);field.setSelection(term.length());hideKeyboard();},NativeDesign.SOFT,GREEN));
            historyBar.setVisibility(query.isEmpty()?VISIBLE:GONE);
            field.addTextChangedListener(new TextWatcher(){
                public void beforeTextChanged(CharSequence s,int a,int b,int c){}
                public void onTextChanged(CharSequence s,int a,int b,int c){historyBar.setVisibility(s.length()==0?VISIBLE:GONE);}
                public void afterTextChanged(Editable e){}
            });
        }
        // Keep the existing category chips on roomy screens. Category selection also lives inside the filter sheet.
        if(!compact){
            categoryRail=new HorizontalScrollView(getContext());categoryRail.setFillViewport(false);categoryRail.setHorizontalScrollBarEnabled(false);
            extras.addView(categoryRail,new LayoutParams(-1,-2));refreshCategoryChips();space(extras,5);
        }
        list=new ListView(getContext());list.setItemsCanFocus(true);list.setDivider(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));list.setDividerHeight(dp(10));pad(list,14,0,14,15);list.setClipToPadding(false);list.setVerticalScrollBarEnabled(false);list.setSelector(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        adapter=new ProductAdapter();list.setAdapter(adapter);main.addView(list,new LayoutParams(-1,0,1));
        ScrollView empty=new ScrollView(getContext());empty.setFillViewport(true);empty.setVerticalScrollBarEnabled(false);
        LinearLayout emptyPanel=col();emptyPanel.setGravity(Gravity.CENTER);pad(emptyPanel,20,12,20,16);
        NativeDesign.Icon emptyIcon=new NativeDesign.Icon(getContext(),savedOnly?"heart":"search",GREEN);
        emptyIcon.setBackground(shape(NativeDesign.SOFT,28,0));pad(emptyIcon,13,13,13,13);emptyPanel.addView(emptyIcon,new LayoutParams(dp(52),dp(52)));
        space(emptyPanel,10);emptyTitle=text("",19,NativeDesign.DEEP,true);emptyTitle.setGravity(Gravity.CENTER);emptyPanel.addView(emptyTitle);
        space(emptyPanel,5);emptyCopy=text("",14,MUTED,false);emptyCopy.setGravity(Gravity.CENTER);emptyPanel.addView(emptyCopy);
        space(emptyPanel,13);emptyAction=button("",()->{
            if(savedOnly){showCatalogue("");return;}
            resetOptions();field.setText("");setCategory("");hideKeyboard();
        },GREEN,PAPER);emptyPanel.addView(emptyAction,new LayoutParams(-2,-2));
        empty.addView(emptyPanel,new ScrollView.LayoutParams(-1,-2));main.addView(empty,new LayoutParams(-1,0,1));list.setEmptyView(empty);
        if(!liveCatalogue){
            TextView retry=button(t("Refresh prices","تحديث الأسعار","Actualiser les prix"),()->{lastCatalogueRefresh=0;refreshCatalogue();},GOLD,GREEN);
            retry.setTag("retry");
            if(shortWide()&&largeText()){
                retry.setText("↻");retry.setContentDescription(t("Refresh prices","تحديث الأسعار","Actualiser les prix"));
                retry.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP,18);pad(retry,0,0,0,0);
                LayoutParams lp=new LayoutParams(dp(48),dp(48));lp.setMarginStart(dp(6));searchRow.addView(retry,lp);
            }else extras.addView(retry);
        }
        applyFilter();if(lastIndex>0)list.setSelectionFromTop(lastIndex,lastTop);
        field.setOnEditorActionListener((input,action,event)->{
            if(action!=android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH)return false;
            remember("searches",query);hideKeyboard();input.clearFocus();return true;
        });
        if(tab.equals("search")&&query.isEmpty())field.post(()->{
            if(field.isAttachedToWindow()&&field.isShown()){
                field.requestFocus();
                ((InputMethodManager)getContext().getSystemService(Context.INPUT_METHOD_SERVICE)).showSoftInput(field,InputMethodManager.SHOW_IMPLICIT);
            }
        });
        field.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int st,int c,int a){}public void onTextChanged(CharSequence s,int st,int before,int count){query=s.toString();clear.setVisibility(query.isEmpty()?GONE:VISIBLE);lastIndex=0;lastTop=0;applyFilter();if(list!=null)list.setSelection(0);}public void afterTextChanged(Editable e){}});

    }
    private void refreshCategoryChips(){
        if(categoryRail==null)return;categoryRail.removeAllViews();LinearLayout rail=row();categoryRail.addView(rail,new HorizontalScrollView.LayoutParams(-2,-2));LinkedHashSet<String> options=new LinkedHashSet<>();options.add("");for(String c:Arrays.asList("Olive Oil","Honey","Mouneh","Spices","Olives","Pickles","Grains","Nuts + Seeds"))if(categories.contains(c))options.add(c);options.addAll(categories);if(!selectedCategory.isEmpty())options.add(selectedCategory);
        for(String c:options){
            boolean active=selectedCategory.equals(c);String label=c.isEmpty()?t("All","الكل","Tout"):categoryName(c);
            TextView chip=button(label,()->setCategory(c),active?GREEN:PAPER,active?Color.WHITE:GREEN);chip.setTextSize(14);pad(chip,12,6,12,6);chip.setMinHeight(dp(44));chip.setSelected(active);chip.setBackground(NativeDesign.ripple(getContext(),active?GREEN:PAPER,22,active?0:LINE));LayoutParams lp=new LayoutParams(-2,largeText()?-2:dp(44));lp.setMarginEnd(dp(6));rail.addView(chip,lp);
            if(active){HorizontalScrollView scroller=categoryRail;chip.post(()->{if(categoryRail==scroller&&chip.getParent()==rail)chip.requestRectangleOnScreen(new Rect(0,0,chip.getWidth(),chip.getHeight()),true);});}
        }
    }
    private void setCategory(String category){selectedCategory=category;lastIndex=0;lastTop=0;refreshCategoryChips();applyFilter();if(list!=null)list.setSelection(0);}
    private void updateShopFilter(){
        if(shopFilterButton==null)return;
        boolean active=!selectedCategory.isEmpty()||filteredByOptions()||!activeList.isEmpty()||!sort.equals("featured");
        shopFilterButton.setSelected(active);
        shopFilterButton.setContentDescription(t("Filters & sorting","تصفية وترتيب","Filtres et tri")+
            (active?" · "+t("Active filters","تصفية نشطة","Filtres actifs"):"")+
            (selectedCategory.isEmpty()?"":" · "+categoryName(selectedCategory)));
        // A different outline marks the existing filter icon rather than adding another row.
        shopFilterButton.setBackground(NativeDesign.ripple(getContext(),active?NativeDesign.DEEP:GREEN,14,active?GOLD:0));
    }
    private boolean stockOnly;
    private String pack="",budget="";
    private void resetOptions(){activeList="";stockOnly=false;pack=budget="";}
    private boolean filteredByOptions(){return stockOnly||!pack.isEmpty()||!budget.isEmpty();}
    private static String sizeKey(String value){
        String s=value.toLowerCase(Locale.ROOT).replace('٫','.').replace(',','.').replaceAll("\\s+","");
        for(int i=0;i<10;i++)s=s.replace((char)('٠'+i),(char)('0'+i)).replace((char)('۰'+i),(char)('0'+i));
        return s.replaceAll("(كيلوغرام|كغ|كجم|kilograms?|kilogrammes?)$","kg")
                .replaceAll("(غرام|غ|جرام|grams?|grammes?|gr)$","g")
                .replaceAll("(ملل?|millilitres?|milliliters?)$","ml")
                .replaceAll("(لتر|litres?|liters?)$","l");
    }
    private boolean fits(JSONObject v){
        if(v==null||NativeShopActivity.cents(v)<=0)return false;
        if(!budget.isEmpty()&&NativeShopActivity.cents(v)>Double.parseDouble(budget)*100+.00001)return false;
        if(pack.isEmpty())return true;
        for(String key:new String[]{"sizeEn","sizeFr","sizeAr"})
            if(sizeKey(v.optString(key)).equals(sizeKey(pack)))return true;
        return false;
    }
    private boolean passes(Product p){
        if(!activeList.isEmpty()&&!listIds.contains(p.id))return false;
        if(!filteredByOptions())return true;
        if(!liveCatalogue||!NativeShopActivity.safeProduct(p.live))return false;
        JSONArray variants=p.live.optJSONArray("variants");if(variants==null)return false;
        for(int i=0;i<variants.length();i++)if(fits(variants.optJSONObject(i)))return true;
        return false;
    }
    private void filters(){
        hideKeyboard();LinearLayout panel=col();pad(panel,1,4,1,6);
        String[] modes={"featured","name","price_asc","price_desc"},names={t("Recommended","موصى بها","Recommandés"),t("Name A–Z","الاسم","Nom A–Z"),t("Price: low to high","السعر: الأقل أولاً","Prix croissant"),t("Price: high to low","السعر: الأعلى أولاً","Prix décroissant")};
        int[] pending={Math.max(0,Arrays.asList(modes).indexOf(sort))};
        String prefix=t("Sort by","ترتيب حسب","Trier par")+" · ";
        TextView sorting=button(prefix+names[pending[0]],()->{},PAPER,GREEN);
        sorting.setOnClickListener(v->{
            hideKeyboard();
            new ShopSheet(getContext(),lang).heading(t("Sort by","ترتيب حسب","Trier par"))
                .setSingleChoiceItems(names,pending[0],(d,index)->{
                    pending[0]=index;
                    sorting.setText(prefix+names[index]);
                    sorting.setContentDescription(sorting.getText());
                    d.dismiss();
                }).setNegativeButton(android.R.string.cancel,null).show();
        });
        panel.addView(sorting);space(panel,8);
        ArrayList<String> categoryValues=new ArrayList<>();categoryValues.add("");categoryValues.addAll(categories);
        if(!selectedCategory.isEmpty()&&!categoryValues.contains(selectedCategory))categoryValues.add(selectedCategory);
        String[] categoryLabels=new String[categoryValues.size()];
        for(int i=0;i<categoryValues.size();i++)categoryLabels[i]=categoryValues.get(i).isEmpty()?t("All categories","كل الفئات","Toutes les catégories"):categoryName(categoryValues.get(i));
        int[] chosenCategory={Math.max(0,categoryValues.indexOf(selectedCategory))};
        String categoryPrefix=t("Category","الفئة","Catégorie")+" · ";
        TextView categoryPicker=button(categoryPrefix+categoryLabels[chosenCategory[0]],()->{},PAPER,GREEN);
        categoryPicker.setOnClickListener(v->new ShopSheet(getContext(),lang).heading(t("Browse categories","تصفح الفئات","Parcourir les catégories"))
            .setSingleChoiceItems(categoryLabels,chosenCategory[0],(dialog,which)->{chosenCategory[0]=which;categoryPicker.setText(categoryPrefix+categoryLabels[which]);dialog.dismiss();})
            .setNegativeButton(android.R.string.cancel,null).show());
        panel.addView(categoryPicker);space(panel,8);
        CheckBox stock=new CheckBox(getContext());stock.setChecked(stockOnly);stock.setText(t("In stock","متوفر","En stock"));stock.setTextColor(INK);NativeDesign.style(stock,true,lang.equals("ar"));stock.setButtonTintList(ColorStateList.valueOf(GREEN));stock.setMinHeight(dp(52));panel.addView(stock);
        EditText price=new EditText(getContext()),size=new EditText(getContext());
        price.setInputType(android.text.InputType.TYPE_CLASS_NUMBER|android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
        price.setHint(t("Maximum price ($)","أقصى سعر ($)","Prix maximum ($)"));price.setText(budget);
        size.setSingleLine(true);size.setHint(t("Size, e.g. 500 g","الحجم، مثل 500 غ","Format, ex. 500 g"));size.setText(pack);
        for(EditText editor:new EditText[]{price,size}){
            NativeDesign.style(editor,false,lang.equals("ar"));editor.setTextSize(15);editor.setTextColor(INK);editor.setHintTextColor(MUTED);
            editor.setBackground(shape(Color.WHITE,15,LINE));pad(editor,14,10,14,10);editor.setMinHeight(dp(52));
            panel.addView(editor);space(panel,9);
        }
        ShopSheet dialog=new ShopSheet(getContext(),lang).heading(t("Filters & sorting","تصفية وترتيب","Filtres et tri"))
            .setView(panel).setNegativeButton(android.R.string.cancel,null)
            .setNeutralButton(t("Reset","إعادة ضبط","Réinitialiser"),(d,i)->{resetOptions();sort="featured";setCategory("");})
            .setPositiveButton(t("Apply","تطبيق","Appliquer"),null);
        dialog.show();dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            String value=price.getText().toString().trim().replace(',','.').replace('٫','.');
            for(int i=0;i<10;i++)value=value.replace((char)('٠'+i),(char)('0'+i));
            if(!value.isEmpty()&&!value.matches("[0-9]{1,6}([.][0-9]{1,2})?")){price.setError(t("Check price","تحقق من السعر","Vérifiez le prix"));return;}
            sort=modes[pending[0]];budget=value;pack=size.getText().toString().trim();stockOnly=stock.isChecked();setCategory(categoryValues.get(chosenCategory[0]));dialog.dismiss();
        });
    }
    private static final java.util.regex.Pattern MARKS=java.util.regex.Pattern.compile("\\p{M}+"), ALEF=java.util.regex.Pattern.compile("[أإآ]"), APOSTROPHE=java.util.regex.Pattern.compile("['’ʼ]"), SEPARATORS=java.util.regex.Pattern.compile("[^\\p{L}\\p{N}]+");
    private static String normalize(String s){
        String value=MARKS.matcher(Normalizer.normalize(s==null?"":s,Normalizer.Form.NFKD)).replaceAll("");
        value=ALEF.matcher(value).replaceAll("ا").replace('ى','ي').replace('ة','ه');
        return SEPARATORS.matcher(APOSTROPHE.matcher(value).replaceAll("").toLowerCase(Locale.ROOT)).replaceAll(" ").trim();
    }
    private static boolean matches(String hay,String term){
        if(hay.contains(term))return true;
        if(Arrays.asList("zaatar","zatar","zaater","زعتر","thym","thyme").contains(term))
            return hay.contains("zaatar")||hay.contains("زعتر")||hay.contains("thym");
        return false;
    }
    private static boolean near(String a,String b){
        if(a.length()<5||Math.abs(a.length()-b.length())>1)return false;
        int i=0,j=0,edits=0;
        while(i<a.length()&&j<b.length()){
            if(a.charAt(i)==b.charAt(j)){i++;j++;continue;}
            if(++edits>1)return false;
            if(a.length()==b.length()&&i+1<a.length()&&a.charAt(i)==b.charAt(j+1)&&a.charAt(i+1)==b.charAt(j)){i+=2;j+=2;continue;}
            if(a.length()>=b.length())i++;
            if(b.length()>=a.length())j++;
        }
        return edits+a.length()-i+b.length()-j<=1;
    }
    private long displayedPrice(Product p){
        if(!NativeShopActivity.safeProduct(p.live))return Long.MAX_VALUE;
        JSONArray variants=p.live.optJSONArray("variants");
        if(variants==null)return Long.MAX_VALUE;
        String selected=choice(p.id);
        long first=Long.MAX_VALUE;
        for(int i=0;i<variants.length();i++){
            JSONObject row=variants.optJSONObject(i);
            if(row==null||row.optString("id").isEmpty()||!fits(row))continue;
            long cents=NativeShopActivity.cents(row);
            if(selected.equals(row.optString("id")))return cents;
            if(first==Long.MAX_VALUE)first=cents;
        }
        return first;
    }
    private void applyFilter(){
        if(adapter==null)return;String[] terms=normalize(query).split(" ");filtered.clear();
        Map<String,String> categoryTerms=new HashMap<>();
        for(int pass=0;pass<2&&filtered.isEmpty();pass++){
            if(pass==1&&query.trim().length()<5)break;
            outer: for(Product p:products){
                if(!passes(p)||savedOnly&&!saved.contains(p.id)||!selectedCategory.isEmpty()&&!selectedCategory.equals(p.category))continue;
                String hay=p.search+" "+categoryTerms.computeIfAbsent(p.category,c->normalize(categoryName(c)));
                for(String term:terms){
                    if(matches(hay,term))continue;
                    if(pass==0)continue outer;
                    boolean found=false;
                    for(String word:hay.split(" "))if(near(term,word)){found=true;break;}
                    if(!found)continue outer;
                }
                filtered.add(p);
            }
        }
        Map<Product,Long> prices=new HashMap<>();
        if(sort.startsWith("price")&&liveCatalogue)
            for(Product p:filtered)prices.put(p,displayedPrice(p));
        java.text.Collator alphabet=java.text.Collator.getInstance(Locale.forLanguageTag(lang));
        filtered.sort((a,b)->{
            if(!prices.isEmpty()){
                long left=prices.get(a),right=prices.get(b);
                if(left!=right){
                    if(left==Long.MAX_VALUE)return 1;
                    if(right==Long.MAX_VALUE)return -1;
                    return sort.equals("price_desc")?Long.compare(right,left):Long.compare(left,right);
                }
            }
            if(sort.equals("featured")){
                int c=Integer.compare(rank(a.category),rank(b.category));if(c!=0)return c;
            }
            return alphabet.compare(a.name(lang),b.name(lang));
        });
        adapter.notifyDataSetChanged();
        if(shopHeading!=null)shopHeading.setText(savedOnly?t("Saved products","المنتجات المحفوظة","Favoris"):tab.equals("search")?t("Search","بحث","Recherche"):t("Shop","المتجر","Boutique"));
        if(emptyTitle!=null){
            boolean noSaved=savedOnly&&saved.isEmpty(),noCatalogue=products.isEmpty();
            emptyTitle.setText(noSaved?t("Nothing saved yet","لا توجد منتجات محفوظة بعد","Aucun favori pour le moment"):noCatalogue?t("Products are unavailable","المنتجات غير متاحة حالياً","Produits indisponibles"):savedOnly?t("No saved products match","لا توجد محفوظات مطابقة","Aucun favori correspondant"):t("No products found","لم نجد منتجات","Aucun produit trouvé"));
            emptyCopy.setText(noSaved?t("Tap the heart on products you love to find them here later.","اضغط القلب على المنتجات التي تحبها لتجدها هنا لاحقاً.","Touchez le cœur de vos produits préférés pour les retrouver ici."):noCatalogue?t("Check your connection and refresh the catalogue.","تحقّق من الاتصال وحدّث الكتالوج.","Vérifiez votre connexion et actualisez le catalogue."):t("Try a different search or clear your filters.","جرّب بحثاً آخر أو امسح عوامل التصفية.","Essayez une autre recherche ou effacez les filtres."));
            if(bundledLoading&&!noSaved){
                emptyTitle.setText(t("Preparing the catalogue…","جارٍ تجهيز الكتالوج…","Préparation du catalogue…"));emptyCopy.setText("");
            }
            emptyAction.setText(savedOnly?t("Browse products","تصفّح المنتجات","Découvrir les produits"):t("Show all products","عرض كل المنتجات","Voir tous les produits"));
        }
        updateShopFilter();
    }
    private LinearLayout productRow(Product p){
        LinearLayout l=row();pad(l,10,9,10,9);l.setBackground(shape(PAPER,14,0));ImageView picture=image("thumbs/"+p.id+".webp",ImageView.ScaleType.FIT_CENTER);l.addView(picture,new LayoutParams(dp(66),dp(66)));
        LinearLayout info=col();info.setGravity(Gravity.CENTER_VERTICAL);pad(info,12,0,8,0);TextView name=text(p.name(lang),15,INK,true);name.setMaxLines(2);info.addView(name,new LayoutParams(-1,-2));space(info,5);info.addView(text(categoryName(p.category),12,MUTED,false));l.addView(info,new LayoutParams(0,-1,1));
        TextView arrow=text(lang.equals("ar")?"‹":"›",24,GREEN,true);arrow.setGravity(Gravity.CENTER);l.addView(arrow,new LayoutParams(dp(24),-1));return l;
    }
    private int rank(String c){int i=Arrays.asList("Olive Oil","Honey","Mouneh","Spices","Olives","Pickles","Sweets + Candy").indexOf(c);return i<0?10:i;}
    private String productPrice(Product p){if(liveCatalogue&&p.price!=null){String value=String.format(Locale.US,"$%.2f",p.price[0]);return value;}if(liveCatalogue&&!p.availability.isEmpty()&&!p.availability.equals("in_stock"))return t("Check availability","تحقّق من التوفّر","Vérifier la disponibilité");return t("View product","عرض المنتج","Voir le produit");}
    private final Map<String,String> choices=new HashMap<>();
    String choice(String id){return choices.containsKey(id)?choices.get(id):prefs().getString("size:"+id,"");}
    void choose(String id,String variant){prefs().edit().putString("size:"+id,variant).apply();choices.put(id,variant);if(adapter!=null)adapter.notifyDataSetChanged();}
    private void bindSize(LinearLayout card,Product p,TextView price){
        LinearLayout buy=(LinearLayout)card.getChildAt(5);
        steppers.remove(buy);buy.removeAllViews();buy.setVisibility(VISIBLE);
        LinearLayout footer=(LinearLayout)card.getChildAt(4);
        if(footer.getChildCount()>1)footer.removeViewAt(1);
        TextView info=button(t("Details","التفاصيل","Détails"),()->openProduct(p),NativeDesign.SURFACE,GREEN);
        buy.addView(info,new LayoutParams(-1,-1));
        price.setText(productPrice(p));
        TextView size=(TextView)card.getChildAt(3);
        size.setCompoundDrawablesRelative(null,null,null,null);pad(size,0,0,0,0);size.setOnClickListener(null);size.setClickable(false);size.setFocusable(false);
        size.setText(categoryName(p.category));size.setBackground(null);
        if(liveCatalogue){
            switch(p.availability){
                case "low_stock":size.setText(t("Low stock","مخزون محدود","Stock limité"));break;
                case "out_of_stock":size.setText(t("Out of stock","غير متوفر","Épuisé"));break;
                case "coming_soon":size.setText(t("Coming soon","قريباً","Bientôt"));break;
                case "seasonal":size.setText(t("Seasonal","موسمي","De saison"));break;
            }
        }
        size.setTextColor(MUTED);size.setGravity(Gravity.CENTER_VERTICAL);
        card.setContentDescription(null);
        if(!liveCatalogue||!NativeShopActivity.safeProduct(p.live))return;
        JSONArray rows=p.live.optJSONArray("variants");if(rows==null)return;
        ArrayList<String> ids=new ArrayList<>(),names=new ArrayList<>(),prices=new ArrayList<>(),labels=new ArrayList<>();
        for(int i=0;i<rows.length();i++){
            JSONObject row=rows.optJSONObject(i);long amount=NativeShopActivity.cents(row);
            if(amount<=0||row.optString("id").isEmpty()||(adapter!=null&&getVisibility()==VISIBLE&&filteredByOptions()&&!fits(row)))continue;
            String id=row.optString("id"),name=row.optString(lang.equals("ar")?"sizeAr":lang.equals("fr")?"sizeFr":"sizeEn","");
            if(name.trim().isEmpty())name=row.optString("sizeEn",id);
            String cost=String.format(Locale.US,"$%.2f",amount/100.0);
            ids.add(id);names.add(name);prices.add(cost);labels.add(name+"   ·   "+cost);
        }
        if(ids.isEmpty()){showProductPhoto(cardPhoto(card),p.id,p.live,false);return;}
        int current=Math.max(0,ids.indexOf(choice(p.id)));
        if(p.id.equals("extra-virgin-olive-oil"))showSizePhoto(cardPhoto(card),p.id,p.live,ids.get(current),false);
        price.setText(prices.get(current));size.setTextColor(GREEN);
        size.setText(names.get(current));size.setCompoundDrawablesRelative(null,null,null,null);
        String selected=ids.get(current);
        long amount=-1;
        for(int i=0;i<rows.length();i++){
            JSONObject v=rows.optJSONObject(i);
            if(v!=null&&selected.equals(v.optString("id")))amount=NativeShopActivity.cents(v);
        }
        TextView marker=(TextView)((FrameLayout)card.getChildAt(0)).getChildAt(2);
        boolean sale=false;
        for(int k=0;k<rows.length();k++){
            JSONObject v=rows.optJSONObject(k);
            if(v!=null&&selected.equals(v.optString("id"))&&amount>0)
                sale=v.optDouble("compareAtPrice",0)>amount/100.0;
        }
        String tag=sale?t("Sale","خصم","Promo"):(String)marker.getTag();
        marker.setText(tag);marker.setBackground(shape(sale?0xff922637:GREEN,10,0));marker.setVisibility(tag.isEmpty()?GONE:VISIBLE);
        final long cost=amount;
        buy.removeAllViews();
        java.lang.ref.WeakReference<LinearLayout> ref=new java.lang.ref.WeakReference<>(buy);
        final int[] previousQty={-1};
        Runnable refresh=()->{
            LinearLayout bar=ref.get();if(bar==null)return;
            int qty=host.units(p.id,selected);
            if(previousQty[0]==qty)return;
            boolean changed=previousQty[0]>=0;previousQty[0]=qty;
            bar.removeAllViews();
            LinearLayout priceRow=(LinearLayout)((ViewGroup)bar.getParent()).getChildAt(4);
            if(priceRow.getChildCount()>1)priceRow.removeViewAt(1);
            bar.setVisibility(VISIBLE);
            if(qty==0){
                TextView label=(TextView)priceRow.getChildAt(0);
                int available=(getResources().getConfiguration().screenWidthDp-38)/columns()-14;
                if(!largeText()&&(tab.equals("shop")||tab.equals("search")) &&
                    label.getPaint().measureText(label.getText().toString())+dp(54)<=dp(available)){
                    String description=t("Add to basket","أضف للسلة","Ajouter au panier")+" · "+p.name(lang)+" · "+names.get(current);
                    priceRow.addView(NativeDesign.iconButton(getContext(),"plus",description,
                        ()->change(p,selected,cost,1),GREEN,PAPER),new LayoutParams(dp(48),dp(48)));
                    bar.setVisibility(GONE);
                    return;
                }
                TextView add=button(t("+  Add to basket","+  أضف للسلة","+  Ajouter"),()->change(p,selected,cost,1),GREEN,PAPER);
                pad(add,2,0,2,0);add.setContentDescription(add.getText()+" "+p.name(lang)+" "+names.get(current));
                bar.addView(add,new LayoutParams(-1,-1));
            }else{
                TextView minus=button("−",()->change(p,selected,cost,-1),NativeDesign.SURFACE,GREEN);
                TextView more=button("+",()->change(p,selected,cost,1),GOLD,GREEN);
                minus.setContentDescription(t("Decrease ","إنقاص ","Diminuer ")+p.name(lang));
                more.setContentDescription(t("Increase ","زيادة ","Augmenter ")+p.name(lang));
                TextView count=text(""+qty,16,GREEN,true);count.setGravity(Gravity.CENTER);
                bar.addView(minus,new LayoutParams(dp(48),-1));bar.addView(count,new LayoutParams(0,-1,1));bar.addView(more,new LayoutParams(dp(48),-1));
                if(changed)NativeDesign.pulse(count);
            }
        };
        steppers.put(buy,refresh);refresh.run();
        if(ids.size()==1){size.setGravity(Gravity.CENTER);size.setBackground(shape(NativeDesign.SURFACE,14,0));return;}
        size.setGravity(Gravity.CENTER);size.setFocusable(true);
        android.graphics.drawable.Drawable arrow=new android.graphics.drawable.Drawable(){
            public void draw(Canvas c){Paint brush=new Paint(Paint.ANTI_ALIAS_FLAG);brush.setColor(GREEN);brush.setStyle(Paint.Style.STROKE);brush.setStrokeWidth(dp(2));brush.setStrokeCap(Paint.Cap.ROUND);Path path=new Path();path.moveTo(dp(4),dp(8));path.lineTo(dp(10),dp(14));path.lineTo(dp(16),dp(8));c.drawPath(path,brush);}
            public int getOpacity(){return android.graphics.PixelFormat.TRANSLUCENT;}
            public void setAlpha(int a){} public void setColorFilter(ColorFilter f){}
        };
        arrow.setBounds(0,0,dp(20),dp(20));size.setCompoundDrawablesRelative(null,null,arrow,null);pad(size,12,0,8,0);
        size.setBackground(NativeDesign.ripple(getContext(),0xffeaf2e4,14,0xffb6cdae));
        size.setOnClickListener(v->new ShopSheet(getContext(),lang).heading(p.name(lang))
            .setSingleChoiceItems(labels.toArray(new String[0]),current,(dialog,index)->{
                choose(p.id,ids.get(index));dialog.dismiss();bindSize(card,p,price);NativeDesign.pulse(price);
                if(sort.startsWith("price")&&adapter!=null)applyFilter();
            }).setNegativeButton(android.R.string.cancel,null).show());
    }
    private void change(Product p,String variant,long price,int delta){
        hideKeyboard();
        if(!liveCatalogue||product(p.id)!=p||!NativeShopActivity.safeProduct(p.live)){
            refreshCatalogue();openProduct(p);return;
        }
        prefs().edit().putString("size:"+p.id,variant).apply();choices.put(p.id,variant);
        host.adjust(p.id,variant,price,delta);
    }
    private boolean bestSeller(Product item){
        return item.live!=null&&(item.live.optBoolean("bestSeller")||item.live.optBoolean("bestseller"));
    }
    private ImageView cardPhoto(LinearLayout card){return (ImageView)((FrameLayout)card.getChildAt(0)).getChildAt(0);}
    private LinearLayout gridCard(){
        LinearLayout card=col();card.setElevation(dp(1));pad(card,7,7,7,8);card.setBackground(shape(PAPER,20,LINE));card.setClipToOutline(true);
        ImageView picture=image("",ImageView.ScaleType.FIT_CENTER);picture.setBackground(shape(NativeDesign.SURFACE,12,0));FrameLayout art=new FrameLayout(getContext());
        art.addView(picture,new FrameLayout.LayoutParams(-1,-1));
        card.addView(art,new LayoutParams(-1,dp(133)));space(card,8);
        boolean shopping=tab.equals("shop")||tab.equals("search");
        TextView name=text("",shopping?15:16,NativeDesign.DEEP,!shopping);name.setMaxLines(2);name.setEllipsize(android.text.TextUtils.TruncateAt.END);name.setGravity(Gravity.CENTER_VERTICAL);name.setLineSpacing(0,1);card.addView(name,new LayoutParams(-1,dp((lang.equals("ar")?56:50)*Math.max(1f,getResources().getConfiguration().fontScale))));
        TextView category=text("",shopping?14:16,MUTED,!shopping);category.setMaxLines(1);category.setEllipsize(android.text.TextUtils.TruncateAt.END);card.addView(category,new LayoutParams(-1,dp((shopping?48:54)*Math.max(1f,getResources().getConfiguration().fontScale))));
        LinearLayout actions=row();TextView price=text("",shopping?19:22,GREEN,true);price.setTypeface(NativeDesign.brandPrice(getContext(),lang.equals("ar")));price.setGravity(Gravity.CENTER_VERTICAL);price.setMaxLines(2);price.setEllipsize(android.text.TextUtils.TruncateAt.END);actions.addView(price,new LayoutParams(0,dp(45*fontScale()),1));
        TextView save=text("",18,GREEN,true);save.setGravity(Gravity.CENTER);
        save.setTextSize(22);save.setBackground(NativeDesign.ripple(getContext(),0xfafffdf6,24,LINE));
        art.addView(save,new FrameLayout.LayoutParams(dp(48),dp(48),Gravity.END|Gravity.TOP));
        TextView badge=text("",11,PAPER,true);pad(badge,8,5,8,5);
        art.addView(badge,new FrameLayout.LayoutParams(-2,-2,Gravity.START|Gravity.BOTTOM));
        card.addView(actions,new LayoutParams(-1,dp(48*fontScale())));
        card.addView(row(),new LayoutParams(-1,dp(48*fontScale())));return card;
    }
    private void bindCard(LinearLayout card,Product p,int imageHeight){
        ImageView picture=cardPhoto(card);picture.setBackground(shape(0xfff3ede2,15,0));card.getChildAt(0).setLayoutParams(new LayoutParams(-1,imageHeight));if(!p.id.equals("extra-virgin-olive-oil")||!liveCatalogue||!NativeShopActivity.safeProduct(p.live)||p.live.optJSONArray("variants")==null)showProductPhoto(picture,p.id,p.live,false);
        TextView productName=(TextView)card.getChildAt(2);
        productName.setText(p.name(lang));((TextView)card.getChildAt(3)).setText(categoryName(p.category));LinearLayout actions=(LinearLayout)card.getChildAt(4);
        FrameLayout art=(FrameLayout)card.getChildAt(0);
        heart((TextView)art.getChildAt(1),p);
        TextView badge=(TextView)art.getChildAt(2);
        String flag=bestSeller(p)?t("Bestseller","الأكثر مبيعاً","Top vente"):fresh(p)?t("New","جديد","Nouveau"):"";
        badge.setTag(flag);badge.setMaxLines(1);badge.setEllipsize(android.text.TextUtils.TruncateAt.END);
        badge.setText(flag);badge.setVisibility(flag.isEmpty()?GONE:VISIBLE);badge.setBackground(shape(GREEN,10,0));
        card.setBackground(NativeDesign.ripple(getContext(),PAPER,17,LINE));card.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);card.setOnClickListener(v->{NativeDesign.pulse(v);hideKeyboard();openProduct(p);});bindSize(card,p,(TextView)actions.getChildAt(0));
    }
    private final class ProductAdapter extends BaseAdapter{
        private final int span=columns();
        public int getCount(){return (filtered.size()+span-1)/span;}
        public Object getItem(int p){return filtered.get(p*span);}
        public long getItemId(int p){return p;}
        public View getView(int pos,View recycled,ViewGroup parent){
            LinearLayout line=recycled instanceof LinearLayout?(LinearLayout)recycled:row();
            if(line.getChildCount()==0){
                line.setGravity(Gravity.TOP);
                line.setLayoutParams(new AbsListView.LayoutParams(-1,-2));
                for(int i=0;i<span;i++){
                    LayoutParams cell=new LayoutParams(0,-2,1);
                    if(i>0)cell.setMarginStart(dp(10));
                    line.addView(gridCard(),cell);
                }
            }
            int width=getResources().getDisplayMetrics().widthPixels;
            int height=Math.max(dp(112),Math.min(dp(192),(width-dp(18))/span-dp(26)));
            for(int i=0;i<span;i++){
                int index=pos*span+i;
                LinearLayout card=(LinearLayout)line.getChildAt(i);
                if(index>=filtered.size()){card.setVisibility(INVISIBLE);continue;}
                card.setVisibility(VISIBLE);
                Product p=filtered.get(index);
                String key=p.id+"|"+pack+"|"+budget+"|"+choice(p.id)+"|"+liveCatalogue+"|"+saved.contains(p.id);
                if(card.getTag()!=p||!key.equals(((View)card.getChildAt(1)).getTag())){
                    bindCard(card,p,height);
                    card.setTag(p);card.getChildAt(1).setTag(key);
                }
            }
            return line;
        }
    }

    private static final class LineIcon extends View{
        final String type;final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
        LineIcon(Context c,String type,int color){super(c);this.type=type;pen.setColor(color);pen.setStyle(Paint.Style.STROKE);pen.setStrokeWidth(1.8f);pen.setStrokeCap(Paint.Cap.ROUND);pen.setStrokeJoin(Paint.Join.ROUND);}
        @Override protected void onDraw(Canvas c){super.onDraw(c);c.save();c.scale(getWidth()/24f,getHeight()/24f);
            Path p=new Path();
            switch(type){
            case "menu":c.drawLine(4,6,20,6,pen);c.drawLine(4,12,20,12,pen);c.drawLine(4,18,20,18,pen);break;
            case "home":p.moveTo(3,10);p.lineTo(12,3);p.lineTo(21,10);p.lineTo(21,21);p.lineTo(15,21);p.lineTo(15,15);p.lineTo(9,15);p.lineTo(9,21);p.lineTo(3,21);p.close();c.drawPath(p,pen);break;
            case "shop":for(int x=3;x<16;x+=10)for(int y=3;y<16;y+=10)c.drawRoundRect(x,y,x+8,y+8,1.8f,1.8f,pen);break;
            case "search":c.drawCircle(10.5f,10.5f,6.5f,pen);c.drawLine(16,16,21,21,pen);break;
            case "points":p.moveTo(4,20);p.cubicTo(1,6,10,3,21,3);p.cubicTo(21,14,16,22,4,20);c.drawPath(p,pen);c.drawLine(4,20,17,7,pen);break;
            case "account":c.drawCircle(12,7,4,pen);p.moveTo(4,22);p.cubicTo(4,12,20,12,20,22);c.drawPath(p,pen);break;
            case "bag":c.drawRoundRect(4,7,20,22,2,2,pen);p.moveTo(8,8);p.lineTo(8,5);p.cubicTo(8,0,16,0,16,5);p.lineTo(16,8);c.drawPath(p,pen);break;
            }c.restore();
        }
    }
}
