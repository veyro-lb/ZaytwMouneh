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
    }
    private static final int GREEN=NativeDesign.GREEN, CREAM=NativeDesign.CREAM, PAPER=NativeDesign.PAPER, INK=NativeDesign.INK, MUTED=NativeDesign.MUTED, GOLD=NativeDesign.GOLD, LINE=NativeDesign.LINE;
    private final Host host;
    private final NativePhotos photos;
    private final ArrayList<Product> products=new ArrayList<>(), filtered=new ArrayList<>();
    private final ArrayList<String> categories=new ArrayList<>();
    private final JSONObject frenchCategories;
    private final LruCache<String,Bitmap> images=new LruCache<String,Bitmap>(24*1024*1024){
        @Override protected int sizeOf(String key,Bitmap value){return value.getByteCount();}
    };
    private String lang, tab="home", selectedCategory="", query="";
    private LinearLayout main, header, nav;
    private NativeDesign.CartButton basketBadge;
    private String sort="featured"; private HorizontalScrollView categoryRail; private TextView categoryButton;
    private ListView list;
    private String memberStatus="loading";
    private JSONObject memberData=new JSONObject();
    private boolean syncingCatalogue, liveCatalogue;
    private long lastCatalogueRefresh;
    private final ExecutorService catalogueWorker=Executors.newSingleThreadExecutor();
    private ProductAdapter adapter;
    private TextView resultLabel;
    private boolean changing;
    private int lastIndex, lastTop;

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
    NativeStorefront(Context context,Host controller,String language) {
        super(context);host=controller;lang=language;photos=new NativePhotos(context);
        setOrientation(VERTICAL);setBackgroundColor(CREAM);
        JSONObject data=new JSONObject(),fr=new JSONObject();
        try(InputStream in=context.getAssets().open("native/catalogue.json")) {
            ByteArrayOutputStream buffer=new ByteArrayOutputStream();byte[] bytes=new byte[8192];int n;
            while((n=in.read(bytes))!=-1)buffer.write(bytes,0,n);
            data=new JSONObject(new String(buffer.toByteArray(),StandardCharsets.UTF_8));
            JSONArray items=data.optJSONArray("items");
            if(items!=null)for(int i=0;i<items.length();i++){
                JSONObject item=items.optJSONObject(i);if(item==null)continue;
                Product p=new Product(item);if(p.id.matches("[a-z0-9][a-z0-9_-]{0,99}")){
                    products.add(p);if(!categories.contains(p.category))categories.add(p.category);
                }
            }
            JSONObject translated=data.optJSONObject("categories");if(translated!=null)fr=translated;
        } catch(Exception ignored){}
        frenchCategories=fr;Collections.sort(categories);
        saved.addAll(prefs().getStringSet("items",Collections.emptySet()));showHome();
    }
    private final java.util.concurrent.ThreadPoolExecutor previews=new java.util.concurrent.ThreadPoolExecutor(2,2,0,java.util.concurrent.TimeUnit.MILLISECONDS,new java.util.concurrent.ArrayBlockingQueue<>(64),new java.util.concurrent.ThreadPoolExecutor.DiscardOldestPolicy());
    void dispose(){previews.shutdownNow();catalogueWorker.shutdownNow();images.evictAll();photos.close();}
    boolean isMemberTab(){return tab.equals("account")||tab.equals("points");}
    void showMember(boolean points){tab=points?"points":"account";memberStatus="loading";memberData=new JSONObject();render();host.loadMember();}
    void clearMember(){memberStatus="loading";memberData=new JSONObject();if(isMemberTab())render();}
    void setMember(String state,JSONObject data){memberStatus=state;memberData=data==null?new JSONObject():data;if(isMemberTab())render();else if(isHome()){
            View old=main.getChildAt(0);int y=old==null?0:old.getScrollY();render();
            View updated=main.getChildAt(0);if(updated!=null)updated.post(()->updated.scrollTo(0,y));
        }}
    private void refreshMember(){memberStatus="loading";memberData=new JSONObject();render();host.loadMember();}
    void refreshCatalogue(){
        if(syncingCatalogue||System.currentTimeMillis()-lastCatalogueRefresh<120000L)return;
        syncingCatalogue=true;
        catalogueWorker.execute(()->{
            try{
                Map<String,JSONObject> rows=NativeCatalogueSync.refresh(getContext());
                post(()->{syncingCatalogue=false;if(!isAttachedToWindow())return;applyLiveCatalogue(rows);liveCatalogue=true;notifyReturns();View retry=findViewWithTag("retry");if(retry!=null)retry.setVisibility(GONE);lastCatalogueRefresh=System.currentTimeMillis();if(tab.equals("shop")||tab.equals("search")){int pos=list==null?0:list.getFirstVisiblePosition();refreshCategoryChips();applyFilter();if(list!=null)list.setSelection(pos);}else if(tab.equals("list")&&!pantryName.isEmpty()){render();}else if(isHome()){int y=main.getChildCount()>0&&main.getChildAt(0) instanceof ScrollView?main.getChildAt(0).getScrollY():0;render();if(main.getChildCount()>0){View target=main.getChildAt(0);target.post(()->target.scrollTo(0,y));}}});
            }catch(Exception e){post(()->{syncingCatalogue=false;liveCatalogue=false;lastCatalogueRefresh=System.currentTimeMillis()-90000L;if(isHome()||list!=null||tab.equals("list")&&!pantryName.isEmpty()){saveList();render();}});}
        });
    }
    private void applyLiveCatalogue(Map<String,JSONObject> rows){
        Map<String,Product> old=new HashMap<>();for(Product p:products)old.put(p.id,p);
        ArrayList<Product> updated=new ArrayList<>();ArrayList<String> newCategories=new ArrayList<>();
        for(Map.Entry<String,JSONObject> row:rows.entrySet())try{
            JSONObject live=row.getValue(),item=new JSONObject();Product p=old.get(row.getKey());
            String id=row.getKey(),category=live.optString("category",p==null?"":p.category),en=live.optString("nameEn",p==null?id:p.en);
            if(category.isEmpty()||en.isEmpty()||category.length()>100||en.length()>200)continue;
            item.put("id",id);item.put("category",category);item.put("en",en);item.put("ar",live.optString("nameAr",p==null?en:p.ar));item.put("fr",live.optString("nameFr",p==null?en:p.fr));
            item.put("aliases",new JSONArray().put(live.optString("original","")).put(p==null?"":p.search));item.put("availability",live.optString("availability","in_stock"));item.put("live",live);
            updated.add(new Product(item));if(!newCategories.contains(category))newCategories.add(category);
        }catch(JSONException ignored){}
        if(updated.isEmpty())return;
        products.clear();products.addAll(updated);categories.clear();categories.addAll(newCategories);Collections.sort(categories);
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
    private void pad(View v,int l,int t,int r,int b){v.setPaddingRelative(dp(l),dp(t),dp(r),dp(b));}
    private void space(LinearLayout l,int n){l.addView(new View(getContext()),new LayoutParams(1,dp(n)));}
    private void click(View v,String label,Runnable go,int bg,int radius){
        v.setContentDescription(label);v.setFocusable(true);v.setClickable(true);
        v.setBackground(NativeDesign.ripple(getContext(),bg,radius,0));
        v.setOnClickListener(x->{x.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);go.run();});
    }
    private TextView button(String s,Runnable go,int bg,int color){
        TextView v=text(s,14,color,true);v.setGravity(Gravity.CENTER);pad(v,12,10,12,10);v.setMinHeight(dp(48));click(v,s,go,bg,16);if(bg==PAPER)v.setBackground(NativeDesign.ripple(getContext(),PAPER,16,LINE));return v;
    }
    private Bitmap bitmap(String file){
        Bitmap b=images.get(file);if(b!=null)return b;
        try(InputStream in=getContext().getAssets().open("native/"+file)){b=BitmapFactory.decodeStream(in);if(b!=null)images.put(file,b);return b;}catch(IOException ignored){return null;}
    }
    private ImageView image(String file,ImageView.ScaleType scale){
        ImageView v=new ImageView(getContext());v.setScaleType(scale);if(!file.isEmpty())v.setImageBitmap(bitmap(file));v.setBackground(shape(CREAM,12,0));v.setClipToOutline(true);v.setContentDescription(null);return v;
    }
    String productName(String id){Product p=product(id);return p==null?id:p.name(lang);}
    private TextView basketLink;
    private final Map<LinearLayout,Runnable> steppers=new WeakHashMap<>();
    void updateBasketBadge(){
        int count=host.basketCount();
        if(basketBadge!=null)basketBadge.setCount(count);
        if(basketLink!=null){
            basketLink.setVisibility(count==0?GONE:VISIBLE);
            basketLink.setText(t("View basket","عرض السلة","Voir le panier")+"  ("+count+")   ·   "+String.format(Locale.US,"$%.2f",host.subtotal()/100.0));
        }
        for(Runnable refresh:new ArrayList<>(steppers.values()))if(refresh!=null)refresh.run();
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
            else view.setImageDrawable(NativeDesign.photoPlaceholder(getContext()));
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
        if(preview!=null)v.setImageBitmap(preview);else v.setImageDrawable(NativeDesign.photoPlaceholder(getContext()));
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
        saveList();post(()->{if(isAttachedToWindow())render();});
    }
    boolean clearFilter(){
        if(tab.equals("list")&&!pantryName.isEmpty()){pantry("");return true;}
        if(list==null||query.isEmpty()&&selectedCategory.isEmpty()&&!savedOnly&&activeList.isEmpty()&&!filteredByOptions())return false;
        hideKeyboard();resetOptions();savedOnly=false;query="";selectedCategory="";lastIndex=lastTop=0;render();hideKeyboard();return true;
    }
    private boolean savedOnly;
    private final Set<String> saved=new HashSet<>();
    private android.content.SharedPreferences prefs(){return getContext().getSharedPreferences("shop_lists",Context.MODE_PRIVATE);}
    private String activeList="";
    private Set<String> listIds=new HashSet<>();
    private String pantryName="";
    void showPantry(String requested){pantry(prefs().contains(listKey(requested))?requested:"");}
    private void pantry(String name){
        saveList(); pantryName=name; tab="list"; render(); host.nativeSectionChanged();if(!name.isEmpty())refreshCatalogue();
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
    private int checkedItems(String name){
        Set<String> done=items("done:"+name);int count=0;
        for(String id:items(listKey(name)))if(done.contains("list:"+id))count++;
        for(String id:items("personal:"+name))if(done.contains("personal:"+id))count++;
        return count;
    }
    private void pantryTotals(String name,TextView progress,ProgressBar meter,TextView estimate,TextView purchase){
        Set<String> products=items(listKey(name)),personal=items("personal:"+name);
        int checked=checkedItems(name),total=products.size()+personal.size();
        progress.setText(checked+" / "+total+" "+t("checked","مكتمل","cochés"));
        meter.setMax(Math.max(1,total));meter.setProgress(checked);meter.setContentDescription(progress.getText());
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
            for(String name:listNames()){
                int count=items(listKey(name)).size()+items("personal:"+name).size(),checked=checkedItems(name);
                LinearLayout tile=col();pad(tile,14,13,14,13);click(tile,name,()->pantry(name),PAPER,19);tile.setBackground(NativeDesign.ripple(getContext(),PAPER,19,LINE));
                LinearLayout top=row();top.addView(new NativeDesign.Icon(getContext(),"list",GREEN),new LayoutParams(dp(25),dp(25)));
                TextView label=text(name,17,INK,true);pad(label,10,0,8,0);top.addView(label,new LayoutParams(0,-2,1));
                top.addView(new NativeDesign.Icon(getContext(),"chevron",GREEN),new LayoutParams(dp(22),dp(22)));top.setOnClickListener(x->pantry(name));tile.addView(top);
                LinearLayout previews=row();int shown=0;JSONObject meta=pantryMeta(name);
                for(String id:items(listKey(name))){
                    Product p=product(id);if(p==null||shown>=3)continue;
                    ImageView preview=image("",ImageView.ScaleType.FIT_CENTER);JSONObject variant=pantrySelection(p,meta,"list:"+id);
                    showSizePhoto(preview,p.id,p.live,variant==null?"":variant.optString("id"),false);preview.setBackground(shape(NativeDesign.SURFACE,9,0));
                    LayoutParams photo=new LayoutParams(dp(54),dp(54));photo.setMarginEnd(dp(6));previews.addView(preview,photo);shown++;
                }
                if(shown>0){space(tile,10);tile.addView(previews);}
                space(tile,9);tile.addView(text(checked+" / "+count+" "+t("checked","مكتمل","cochés"),13,MUTED,false));space(tile,5);
                tile.addView(NativeDesign.progress(getContext(),count,checked,GREEN,NativeDesign.SOFT),new LayoutParams(-1,dp(8)));
                body.addView(tile,new LayoutParams(-1,-2));space(body,8);
            }
            if(listNames().isEmpty()){
                LinearLayout empty=col();empty.setGravity(Gravity.CENTER_HORIZONTAL);pad(empty,18,22,18,20);empty.setBackground(shape(NativeDesign.SAGE,20,0));
                empty.addView(new NativeDesign.Icon(getContext(),"list",GREEN),new LayoutParams(dp(42),dp(42)));space(empty,10);
                TextView prompt=text(t("Plan your next shop","خطّط لتسوّقك المقبل","Préparez vos prochains achats"),20,NativeDesign.DEEP,true);prompt.setGravity(Gravity.CENTER);empty.addView(prompt);
                space(empty,6);TextView explanation=text(t("Save products and personal items in one list.","احفظ المنتجات والأغراض الشخصية في قائمة واحدة.","Regroupez produits et articles personnels dans une liste."),14,INK,false);explanation.setGravity(Gravity.CENTER);empty.addView(explanation);
                body.addView(empty,new LayoutParams(-1,-2));space(body,12);
            }
            body.addView(button(t("+ New list","+ قائمة جديدة","+ Nouvelle liste"),()->editPantry("new"),GREEN,PAPER));
            space(body,16);accountRow(body,t("Saved products","المنتجات المحفوظة","Favoris"),String.valueOf(saved.size()),this::openSaved);
            if(memberStatus.equals("ready")&&memberData.optInt("orders")>0)accountRow(body,t("Buy again","اشترِ مجدداً","Acheter à nouveau"),"",()->open("/account#orders"));
            return;
        }
        body.addView(button(title,()->pantry(""),PAPER,GREEN));space(body,12);
        LinearLayout summary=col();pad(summary,15,14,15,14);summary.setBackground(shape(PAPER,19,LINE));
        summary.addView(text(n,21,GREEN,true));space(summary,8);TextView progress=text("",13,MUTED,false);summary.addView(progress);space(summary,5);
        ProgressBar meter=NativeDesign.progress(getContext(),1,0,GREEN,NativeDesign.SOFT);summary.addView(meter,new LayoutParams(-1,dp(9)));body.addView(summary,new LayoutParams(-1,-2));space(body,10);
        TextView estimate=text("",14,GREEN,false);
        TextView purchase=button(t("Review items to buy","راجع المنتجات للشراء","Vérifier les articles à acheter"),()->host.reviewPantry(pantryOrder(n)),GREEN,PAPER);
        Set<String> done=items("done:"+n);JSONObject meta=pantryMeta(n);
        for(String prefix:new String[]{"list:","personal:"}){
            boolean personal=prefix.equals("personal:");
            for(String id:items(prefix+n)){
                Product p=personal?null:product(id);String key=prefix+id;
                LinearLayout itemCard=col();pad(itemCard,8,5,8,8);itemCard.setBackground(shape(PAPER,17,LINE));
                LinearLayout line=row();LinearLayout details=col();
                CheckBox cb=new CheckBox(getContext());cb.setText(personal?id:p==null?t("Unavailable product","منتج غير متاح","Produit indisponible"):p.name(lang));
                cb.setButtonTintList(ColorStateList.valueOf(GREEN));cb.setTextColor(INK);cb.setMinHeight(dp(48));cb.setChecked(done.contains(key));
                cb.setPaintFlags(done.contains(key)?cb.getPaintFlags()|Paint.STRIKE_THRU_TEXT_FLAG:cb.getPaintFlags());cb.setOnCheckedChangeListener((v,on)->{
                    cb.setPaintFlags(on?cb.getPaintFlags()|Paint.STRIKE_THRU_TEXT_FLAG:cb.getPaintFlags()&~Paint.STRIKE_THRU_TEXT_FLAG);
                    Set<String> next=items("done:"+n);if(on)next.add(key);else next.remove(key);
                    prefs().edit().putStringSet("done:"+n,next).apply();pantryTotals(n,progress,meter,estimate,purchase);
                });
                NativeDesign.style(cb,false,lang.equals("ar"));details.addView(cb);line.addView(details,new LayoutParams(0,-2,1));
                line.addView(NativeDesign.iconButton(getContext(),"trash",t("Remove","إزالة","Retirer"),()->{
                    Set<String> next=items(prefix+n);next.remove(id);prefs().edit().putStringSet(prefix+n,next).apply();clearPantryLine(n,key);render();
                },PAPER,MUTED),new LayoutParams(dp(48),dp(48)));itemCard.addView(line);
                JSONObject selected=pantrySelection(p,meta,key);String variant=selected==null?pantryVariant(meta,key):selected.optString("id");int[] quantity={pantryQuantity(meta,key)};
                LinearLayout controls=row();pad(controls,4,0,3,0);
                TextView size=text(personal?t("Quantity","الكمية","Quantité"):selected==null?t("Choose size","اختر الحجم","Choisir le format"):pantrySize(selected)+"  ↓",13,GREEN,true);pad(size,7,6,4,6);
                if(!personal&&p!=null){size.setBackground(NativeDesign.ripple(getContext(),NativeDesign.SOFT,10,LINE));size.setOnClickListener(x->editPantryLine(n,key,p,false));size.setMinHeight(dp(44));}
                controls.addView(size,new LayoutParams(0,-2,1));LinearLayout step=row();step.setBackground(shape(NativeDesign.SOFT,12,LINE));
                TextView qty=text(""+quantity[0],15,GREEN,true);qty.setGravity(Gravity.CENTER);
                step.addView(NativeDesign.iconButton(getContext(),"minus",t("Decrease quantity","تقليل الكمية","Diminuer la quantité")+" · "+cb.getText(),()->{if(quantity[0]>1){savePantryLine(n,key,variant,--quantity[0]);qty.setText(""+quantity[0]);pantryTotals(n,progress,meter,estimate,purchase);}},NativeDesign.SOFT,GREEN),new LayoutParams(dp(48),dp(48)));
                step.addView(qty,new LayoutParams(dp(32),dp(48)));
                step.addView(NativeDesign.iconButton(getContext(),"plus",t("Increase quantity","زيادة الكمية","Augmenter la quantité")+" · "+cb.getText(),()->{if(quantity[0]<99){savePantryLine(n,key,variant,++quantity[0]);qty.setText(""+quantity[0]);pantryTotals(n,progress,meter,estimate,purchase);}},NativeDesign.SOFT,GREEN),new LayoutParams(dp(48),dp(48)));
                controls.addView(step);itemCard.addView(controls);body.addView(itemCard,new LayoutParams(-1,-2));space(body,7);
            }
        }
        space(body,10);LinearLayout actions=row();
        actions.addView(button(t("+ Product","+ منتج","+ Produit"),()->pickPantryProduct(n),PAPER,GREEN),new LayoutParams(0,-2,1));
        LayoutParams right=new LayoutParams(0,-2,1);right.setMarginStart(dp(8));
        actions.addView(button(t("+ Personal item","+ غرض شخصي","+ Article personnel"),()->editPantry("item"),PAPER,GREEN),right);body.addView(actions);
        space(body,12);body.addView(estimate);space(body,6);body.addView(purchase);pantryTotals(n,progress,meter,estimate,purchase);
        space(body,12);accountRow(body,t("Reminder","تذكير","Rappel"),reminderDate(n),()->pantryReminder(n));
        accountRow(body,t("Reuse list","إعادة استخدام القائمة","Réutiliser"),"",()->{prefs().edit().remove("done:"+n).apply();render();});
        accountRow(body,t("Rename","تغيير الاسم","Renommer"),"",()->editPantry("rename"));
        accountRow(body,t("Delete list","حذف القائمة","Supprimer la liste"),"",()->new ShopSheet(getContext(),lang).heading(n)
            .setMessage(t("Delete this list?","حذف هذه القائمة؟","Supprimer cette liste ?")).setNegativeButton(android.R.string.cancel,null)
            .setPositiveButton(android.R.string.ok,(d,w)->{prefs().edit().remove(listKey(n)).remove("personal:"+n).remove("done:"+n).remove("pantry-details:"+n).apply();PantryReminder.cancel(getContext(),n);pantry("");}).show());
    }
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
    private void openSaved(){showCatalogue("");savedOnly=true;applyFilter();}
    private void heart(TextView heart,Product p){
        boolean on=saved.contains(p.id);
        heart.setText(on?"♥":"♡");heart.setTextColor(on?0xffa23437:GREEN);
        heart.setContentDescription((on?t("Unsave ","إلغاء حفظ ","Retirer des favoris "):t("Save ","حفظ ","Ajouter aux favoris "))+p.name(lang));
        heart.setOnLongClickListener(v->{manageLists(p.id);return true;});
        heart.setOnClickListener(v->{
            if(!saved.add(p.id))saved.remove(p.id);
            prefs().edit().putStringSet("items",new HashSet<>(saved)).apply();
            heart(heart,p);NativeDesign.pop(heart);if(savedOnly)applyFilter();
        });
    }
    boolean isHome(){return tab.equals("home");}
    void setLanguage(String language){if(lang.equals(language))return;saveList();lang=language;render();}
    void showHome(){resetOptions();savedOnly=false;tab="home";selectedCategory="";query="";lastIndex=0;lastTop=0;render();host.nativeSectionChanged();}
    void showCatalogue(String category){resetOptions();savedOnly=false;tab="shop";selectedCategory=category;query="";lastIndex=0;lastTop=0;render();host.nativeSectionChanged();refreshCatalogue();}
    void showSearch(){resetOptions();savedOnly=false;tab="search";selectedCategory="";query="";lastIndex=0;lastTop=0;render();host.nativeSectionChanged();refreshCatalogue();}
    private void hideKeyboard(){View focus=findFocus();if(focus!=null){((InputMethodManager)getContext().getSystemService(Context.INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(focus.getWindowToken(),0);focus.clearFocus();}}
    private void open(String route){hideKeyboard();saveList();host.openRoute(route);}
    private void render(){
        steppers.clear();basketLink=null;hideKeyboard();removeAllViews();list=null;adapter=null;categoryRail=null;categoryButton=null;
        setLayoutDirection(lang.equals("ar")?View.LAYOUT_DIRECTION_RTL:View.LAYOUT_DIRECTION_LTR);
        // Equal side widths ensure the logo + wordmark are genuinely centered in either direction.
        int screenWidth=getResources().getConfiguration().screenWidthDp;
        int headerPad=screenWidth<360?4:8,side=88,available=Math.max(76,screenWidth-2*headerPad-2*side);
        header=row();pad(header,headerPad,0,headerPad,0);header.setTag("storefront-header");header.setBackgroundColor(NativeDesign.HEADER_IVORY);
        LinearLayout start=row();start.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        FrameLayout menuButton=NativeDesign.iconButton(getContext(),"menu",t("Open menu","افتح القائمة","Ouvrir le menu"),()->showNavigationMenu(null),NativeDesign.HEADER_IVORY,NativeDesign.HEADER_GREEN);
        start.addView(menuButton,new LayoutParams(dp(44),dp(48)));header.addView(start,new LayoutParams(dp(side),dp(64)));

        FrameLayout middle=new FrameLayout(getContext());
        LinearLayout lockup=row();lockup.setTag("centered-brand");lockup.setGravity(Gravity.CENTER);
        int brandWidth=Math.min(lang.equals("ar")?142:220,available),logoSize=screenWidth<360?30:38;
        ImageView logo=NativeDesign.roundLogo(getContext());logo.setTag("brand-logo");logo.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LayoutParams lpLogo=new LayoutParams(dp(logoSize),dp(logoSize));lpLogo.setMarginEnd(dp(screenWidth<360?4:7));lockup.addView(logo,lpLogo);
        LinearLayout wordmark=col();wordmark.setGravity(Gravity.CENTER_VERTICAL|Gravity.CENTER_HORIZONTAL);
        TextView brand=text(t("Zayt w Mouneh","زيت ومونة","Zayt w Mouneh"),20,NativeDesign.HEADER_GREEN,false);brand.setTag("brand-wordmark");
        NativeDesign.headerTypeface(brand,lang.equals("ar"));brand.setGravity(Gravity.CENTER);brand.setMaxLines(1);brand.setEllipsize(android.text.TextUtils.TruncateAt.END);
        if(android.os.Build.VERSION.SDK_INT>=26)brand.setAutoSizeTextTypeUniformWithConfiguration(11,20,1,android.util.TypedValue.COMPLEX_UNIT_SP);else if(screenWidth<360)brand.setTextSize(14);
        wordmark.addView(brand,new LayoutParams(-1,dp(28)));
        TextView subtitle=text(t("LEBANON · EST. 2006","لبنان · منذ ٢٠٠٦","LIBAN · EST. 2006"),9,NativeDesign.HEADER_GREEN,false);subtitle.setTag("brand-est");
        if(!lang.equals("ar"))subtitle.setLetterSpacing(.06f);subtitle.setGravity(Gravity.CENTER);subtitle.setMaxLines(1);subtitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        if(android.os.Build.VERSION.SDK_INT>=26)subtitle.setAutoSizeTextTypeUniformWithConfiguration(7,9,1,android.util.TypedValue.COMPLEX_UNIT_SP);else if(screenWidth<360)subtitle.setTextSize(8);
        wordmark.addView(subtitle,new LayoutParams(-1,dp(17)));lockup.addView(wordmark,new LayoutParams(0,-2,1));
        NativeDesign.action(lockup,t("Zayt w Mouneh · Home","زيت ومونة · الرئيسية","Zayt w Mouneh · Accueil"),this::showHome,NativeDesign.HEADER_IVORY,12,0);
        middle.addView(lockup,new FrameLayout.LayoutParams(dp(brandWidth),dp(58),Gravity.CENTER));header.addView(middle,new LayoutParams(0,dp(64),1));

        LinearLayout end=row();end.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
        LinearLayout language=row();language.setGravity(Gravity.CENTER);
        TextView code=text(lang.toUpperCase(Locale.ROOT),12,NativeDesign.HEADER_GREEN,false);
        language.addView(code,new LayoutParams(-2,-2));language.addView(new NativeDesign.Icon(getContext(),"down",NativeDesign.HEADER_GREEN),new LayoutParams(dp(12),dp(12)));
        NativeDesign.action(language,t("Choose language","اختر اللغة","Choisir la langue"),host::chooseLanguage,NativeDesign.HEADER_IVORY,12,0);
        end.addView(language,new LayoutParams(dp(44),dp(48)));
        basketBadge=new NativeDesign.CartButton(getContext(),t("Basket","السلة","Panier"),()->open("/basket"));end.addView(basketBadge,new LayoutParams(dp(44),dp(48)));header.addView(end,new LayoutParams(dp(side),dp(64)));updateBasketBadge();
        addView(header,new LayoutParams(-1,dp(64)));addView(NativeDesign.headerDivider(getContext()));
        main=col();main.setBackgroundColor(CREAM);addView(main,new LayoutParams(-1,0,1));
        if(isHome())home();else if(isMemberTab())member();else if(tab.equals("list"))pantryBody();else catalogue();
        final LinearLayout pinned=header;
        if(main.getChildCount()>0&&main.getChildAt(0) instanceof ScrollView){
            main.getChildAt(0).setOnScrollChangeListener((v,x,y,oldX,oldY)->pinned.setElevation(y>0?dp(3):0));
        }
        if(list!=null)list.setOnScrollListener(new AbsListView.OnScrollListener(){
            public void onScrollStateChanged(AbsListView view,int state){}
            public void onScroll(AbsListView view,int first,int visible,int total){
                View top=view.getChildAt(0);pinned.setElevation(first>0||top!=null&&top.getTop()<view.getPaddingTop()?dp(3):0);
            }
        });
        if(isHome()&&getResources().getConfiguration().screenHeightDp>=520){
            basketLink=button("",()->open("/basket"),GREEN,PAPER);
            basketLink.setBackground(NativeDesign.ripple(getContext(),NativeDesign.DEEP,19,0));basketLink.setElevation(dp(4));
            basketLink.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
            basketLink.setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);
            basketLink.setContentDescription(null);
            LayoutParams dock=new LayoutParams(-1,-2);dock.setMargins(dp(12),dp(4),dp(12),dp(5));addView(basketLink,dock);updateBasketBadge();
        }
        addView(NativeDesign.divider(getContext()));nav=row();nav.setBackgroundColor(PAPER);pad(nav,3,4,3,5);
        tab("home",t("Home","الرئيسية","Accueil"),this::showHome);
        tab("points",t("Points","النقاط","Points"),()->showMember(true));
        tab("shop",t("Shop","المتجر","Boutique"),()->showCatalogue(""));
        tab("list",t("My Pantry","مونتي","Mes listes"),()->pantry(""));
        tab("account",t("Account","حسابي","Compte"),()->showMember(false));
        addView(nav,new LayoutParams(-1,dp(68)));nav.setElevation(dp(5));NativeDesign.appear(main);
    }
    private void tab(String id,String label,Runnable go){
        boolean active=tab.equals(id)||(id.equals("shop")&&tab.equals("search"));LinearLayout l=col();l.setGravity(Gravity.CENTER);pad(l,2,3,2,3);
        int color=active?NativeDesign.DEEP:MUTED;l.setSelected(active);
        FrameLayout icon=new FrameLayout(getContext());icon.setBackground(shape(active?0xfff5e2b2:PAPER,19,0));
        NativeDesign.Icon li=new NativeDesign.Icon(getContext(),id,color);FrameLayout.LayoutParams ip=new FrameLayout.LayoutParams(dp(23),dp(23),Gravity.CENTER);icon.addView(li,ip);
        l.addView(icon,new LayoutParams(dp(48),dp(32)));space(l,3);
        TextView v=text(label,lang.equals("ar")?11:11,color,active);v.setGravity(Gravity.CENTER);v.setMaxLines(1);v.setEllipsize(android.text.TextUtils.TruncateAt.END);l.addView(v,new LayoutParams(-1,-2));
        click(l,label,()->{if(!tab.equals(id))go.run();},PAPER,14);nav.addView(l,new LayoutParams(0,-1,1));
    }
    private void notifyReturns(){
        if(!isShown()||!hasWindowFocus())return;
        Map<String,?> flags=prefs().getAll();ArrayList<Product> matches=new ArrayList<>();
        for(Product p:products)if(p.price!=null&&Boolean.TRUE.equals(flags.get("watch:"+p.id)))matches.add(p);
        if(matches.isEmpty())return;
        String[] names=new String[matches.size()];for(int i=0;i<names.length;i++)names[i]=matches.get(i).name(lang);
        new ShopSheet(getContext(),lang).heading(t("Back in stock","متوفر مجدداً","De retour en stock"))
            .setItems(names,(d,i)->{Product p=matches.get(i);prefs().edit().remove("watch:"+p.id).apply();openProduct(p);})
            .setNegativeButton(t("Dismiss all","إغلاق الكل","Tout fermer"),(d,w)->{
                for(Product p:matches)prefs().edit().remove("watch:"+p.id).apply();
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
    private void home(){
        ScrollView scroll=new ScrollView(getContext());scroll.setFillViewport(false);scroll.setVerticalScrollBarEnabled(false);
        LinearLayout body=col();pad(body,14,10,14,26);scroll.addView(body,new ScrollView.LayoutParams(-1,-2));main.addView(scroll,new LayoutParams(-1,-1));
        LinearLayout search=row();pad(search,14,9,12,9);search.addView(new NativeDesign.Icon(getContext(),"search",MUTED),new LayoutParams(dp(23),dp(23)));
        TextView hint=text(t("Search your favourite mouneh","ابحث عن مونة تحبّها","Trouvez vos produits favoris"),15,MUTED,false);pad(hint,10,0,0,0);hint.setMaxLines(1);hint.setEllipsize(android.text.TextUtils.TruncateAt.END);
        search.addView(hint,new LayoutParams(0,-2,1));click(search,t("Search products","ابحث عن المنتجات","Rechercher des produits"),this::showSearch,PAPER,16);search.setBackground(NativeDesign.ripple(getContext(),PAPER,16,LINE));body.addView(search,new LayoutParams(-1,dp(48)));space(body,12);

        // A single strong editorial hero, using the existing store artwork.
        boolean wide=getResources().getConfiguration().screenWidthDp>=600;
        FrameLayout cover=new FrameLayout(getContext());
        cover.setBackground(shape(NativeDesign.DEEP,22,0));cover.setClipToOutline(true);
        ImageView real=image("hero.webp",ImageView.ScaleType.CENTER_CROP);
        real.setClipToOutline(false);real.setBackground(null);
        FrameLayout.LayoutParams art=new FrameLayout.LayoutParams(-1,-1);
        if(wide){art.width=dp(getResources().getConfiguration().screenWidthDp*.62f);art.gravity=Gravity.END;}
        cover.addView(real,art);
        View shade=new View(getContext());
        GradientDrawable.Orientation direction=wide?(lang.equals("ar")?GradientDrawable.Orientation.RIGHT_LEFT:GradientDrawable.Orientation.LEFT_RIGHT):GradientDrawable.Orientation.BOTTOM_TOP;
        shade.setBackground(new GradientDrawable(direction,wide?new int[]{NativeDesign.DEEP,NativeDesign.DEEP,0x10123b29,0}:new int[]{0xff123b29,0xed123b29,0x80123b29,0x00123b29,0}));
        cover.addView(shade,new FrameLayout.LayoutParams(-1,-1));
        LinearLayout hc=col();pad(hc,18,wide?24:109,18,17);hc.setGravity(Gravity.BOTTOM|Gravity.START);
        TextView headline=text(t("From our village to your table.","من ضيعتنا إلى سفرتكم.","De notre village à votre table."),lang.equals("ar")?25:31,PAPER,true);headline.setLineSpacing(0,1.01f);headline.setShadowLayer(dp(3),0,dp(1),0x99000000);
        TextView sub=text(t("LEBANON   /   SINCE 2006","لبنان   /   منذ ٢٠٠٦","LIBAN   /   DEPUIS 2006"),11,GOLD,true);if(!lang.equals("ar"))sub.setLetterSpacing(.11f);sub.setBackground(shape(0xd9123b29,8,0));pad(sub,8,4,8,4);hc.addView(sub,new LayoutParams(-2,-2));space(hc,7);hc.addView(headline);space(hc,12);
        String[] pictures={"hero.webp","gift-hero.webp","story-olives.webp"};
        String[] headlines={headline.getText().toString(),t("A gift from Lebanon","هدية من لبنان","Un cadeau du Liban"),t("Cook with mouneh","اطبخوا مع المونة","Cuisiner avec la mouneh")};
        String[] captions={sub.getText().toString(),t("GIFT BOXES","صناديق الهدايا","COFFRETS"),t("RECIPES","وصفات","RECETTES")};
        String[] actionsText={t("Explore mouneh","اكتشف مونتنا","Découvrir"),t("Choose a gift","اختر هدية","Offrir"),t("See recipes","الوصفات","Recettes")};
        int[] slide={0};
        LinearLayout rail=row();TextView cta=button(actionsText[0],()->{
            if(slide[0]==0)showCatalogue("");else open(slide[0]==1?"/gift":"/recipes");
        },GOLD,NativeDesign.DEEP);
        cta.setTextSize(15);pad(cta,16,9,16,9);cta.setMaxLines(2);cta.setBackground(NativeDesign.ripple(getContext(),GOLD,24,0));rail.addView(cta,new LayoutParams(-2,-2));rail.addView(new View(getContext()),new LayoutParams(0,1,1));
        TextView pager=text("",15,PAPER,true);pager.setGravity(Gravity.CENTER);pager.setBackground(shape(0xc0123b29,22,0));
        Runnable drawSlide=()->{
            int i=slide[0];real.setImageBitmap(bitmap(pictures[i]));headline.setText(headlines[i]);sub.setText(captions[i]);
            cta.setText(actionsText[i]);cta.setContentDescription(actionsText[i]);
            pager.setText(i==0?"●  ○  ○":i==1?"○  ●  ○":"○  ○  ●");
            pager.setContentDescription(t("Next banner","التالي","Suivant")+" "+(i+1)+"/3");NativeDesign.fadeImage(real);
        };
        pager.setOnClickListener(v->{slide[0]=(slide[0]+1)%3;drawSlide.run();});
        rail.addView(pager,new LayoutParams(dp(78),dp(46)));hc.addView(rail,new LayoutParams(-1,-2));drawSlide.run();
        GestureDetector swipe=new GestureDetector(getContext(),new GestureDetector.SimpleOnGestureListener(){
            public boolean onDown(MotionEvent e){return true;}
            public boolean onSingleTapUp(MotionEvent e){cta.performClick();return true;}
            public boolean onFling(MotionEvent a,MotionEvent b,float x,float y){
                if(a==null||Math.abs(x)<Math.abs(y)||Math.abs(a.getX()-b.getX())<dp(40))return false;
                slide[0]=(slide[0]+((x<0)!=lang.equals("ar")?1:2))%3;drawSlide.run();return true;
            }
        });
        cover.setOnTouchListener((v,e)->swipe.onTouchEvent(e));
        cover.addView(hc,new FrameLayout.LayoutParams(wide?dp(getResources().getConfiguration().screenWidthDp*.46f):-1,-2,Gravity.START|Gravity.BOTTOM));
        cover.setMinimumHeight(dp(wide?230:270));cover.setElevation(dp(1));body.addView(cover,new LayoutParams(-1,-2));space(body,12);
        // Photo categories immediately follow the hero. Generic editorial food imagery is separate from actual product photos.
        homeCategories(body);
        Product oil=product("extra-virgin-olive-oil");if(oil!=null){
            // A signature-product editorial feature, using the same verified original image as the product.
            int screen=getResources().getConfiguration().screenWidthDp,featureWidth=Math.min(630,screen-28);
            LinearLayout feature=new LinearLayout(getContext()){
                private final Path outline=new Path();
                @Override protected void dispatchDraw(Canvas c){
                    int saved=c.save();outline.reset();outline.addRoundRect(0,0,getWidth(),getHeight(),dp(21),dp(21),Path.Direction.CW);
                    c.clipPath(outline);super.dispatchDraw(c);c.restoreToCount(saved);
                }
            };feature.setOrientation(HORIZONTAL);feature.setTag("home-olive-feature");feature.setGravity(Gravity.CENTER_VERTICAL);
            feature.setClipToOutline(true);feature.setMinimumHeight(dp(Math.max(196,Math.min(350,Math.round(featureWidth*.46f*1.25f)))));
            NativeDesign.action(feature,t("Extra virgin olive oil","زيت زيتون بكر ممتاز","Huile d’olive vierge extra"),()->openProduct(oil),NativeDesign.CHAMPAGNE,21,0);
            feature.setBackground(new RippleDrawable(ColorStateList.valueOf(0x17143d2b),NativeDesign.wash(getContext(),0xfffbedcd,NativeDesign.CHAMPAGNE,21),null));

            LinearLayout details=col();pad(details,14,15,10,15);details.setGravity(Gravity.CENTER_VERTICAL);
            TextView title=text(t("Extra virgin olive oil","زيت زيتون بكر ممتاز","Huile d’olive vierge extra"),screen<360?21:23,NativeDesign.DEEP,true);
            title.setLineSpacing(dp(1),1.03f);details.addView(title,new LayoutParams(-1,-2));
            String range=oliveSizeRange(oil);if(!range.isEmpty()){space(details,9);TextView sizes=text(range,13,MUTED,false);sizes.setTag("olive-size-range");details.addView(sizes,new LayoutParams(-1,-2));}
            space(details,13);
            String chooseText=range.isEmpty()?t("View olive oil","عرض زيت الزيتون","Voir l’huile d’olive"):t("Choose your size","اختر الحجم","Choisir le format");
            TextView choose=button(chooseText,()->openProduct(oil),NativeDesign.DEEP,PAPER);choose.setTag("olive-choose-size");choose.setTextSize(13);pad(choose,7,9,7,9);choose.setMaxLines(2);
            choose.setBackground(NativeDesign.ripple(getContext(),NativeDesign.DEEP,14,0));details.addView(choose,new LayoutParams(-1,-2));
            feature.addView(details,new LayoutParams(0,-2,1.08f));

            ImageView photo=image("",ImageView.ScaleType.CENTER_CROP);photo.setTag("olive-feature-photo");photo.setBackgroundColor(NativeDesign.CHAMPAGNE);photo.setClipToOutline(false);
            photo.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            // Detail asset preserves the original portrait and avoids the square thumbnail padding.
            showProductPhoto(photo,oil.id,oil.live,true);
            feature.addView(photo,new LayoutParams(0,-1,.92f));
            LayoutParams featureParams=new LayoutParams(screen>658?dp(featureWidth):-1,-2);featureParams.gravity=Gravity.CENTER_HORIZONTAL;
            body.addView(feature,featureParams);space(body,18);
        }
        ArrayList<Product> festive=festiveProducts();if(!festive.isEmpty()){LinearLayout gifts=row();pad(gifts,15,10,12,10);
            click(gifts,t("Festive Collection","مجموعة الأعياد","Collection festive"),()->open("/gift"),NativeDesign.POMEGRANATE,16);
            gifts.addView(text(t("Festive Collection","مجموعة الأعياد","Collection festive"),23,PAPER,true),new LayoutParams(0,-2,1));
            gifts.addView(new NativeDesign.Icon(getContext(),"chevron",GOLD),new LayoutParams(dp(27),dp(27)));
            body.addView(gifts);space(body,10);festiveGrid(body,festive);space(body,24);}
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
        LinearLayout points=row();pad(points,16,16,16,16);
        boolean guest=memberStatus.equals("guest"),ready=memberStatus.equals("ready");
        String benefit=guest?t("Create your account and verify your email for 20 welcome points.","أنشئ حسابك وأكّد بريدك لتحصل على ٢٠ نقطة ترحيبية.","Créez votre compte et confirmez votre e-mail pour obtenir 20 points."):
            ready?memberData.optInt("balance")+t(" points"," نقطة"," points")+" · "+voucherValue(memberData):
            t("Open your wallet","افتح محفظتك","Ouvrir le portefeuille");
        click(points,benefit,()->showMember(true),NativeDesign.GREEN,20);
        if(guest){
        TextView ticket=text("+20",17,NativeDesign.DEEP,true);ticket.setGravity(Gravity.CENTER);
        ticket.setBackground(shape(GOLD,10,0));points.addView(ticket,new LayoutParams(dp(56),dp(44)));
        }else points.addView(new NativeDesign.Icon(getContext(),"points",GOLD),new LayoutParams(dp(36),dp(36)));
        LinearLayout copy=col();pad(copy,12,0,8,0);
        copy.addView(text(t("Mouneh Wallet","محفظة المونة","Portefeuille Mouneh"),19,PAPER,true));
        copy.addView(text(benefit,14,PAPER,false));points.addView(copy,new LayoutParams(0,-2,1));
        points.addView(new NativeDesign.Icon(getContext(),"chevron",PAPER),new LayoutParams(dp(20),dp(20)));
        body.addView(points);space(body,18);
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
        deliveryCopy.addView(text(t("Delivery estimated at $4–$6, when applicable.","تُقدّر كلفة التوصيل بـ٤–٦ دولارات عند تطبيقها.","Livraison estimée entre 4 et 6 $, si applicable."),14,MUTED,false));
        delivery.addView(deliveryCopy,new LayoutParams(0,-2,1));
        delivery.addView(new NativeDesign.Icon(getContext(),"chevron",GREEN),new LayoutParams(dp(20),dp(20)));
        delivery.setOnClickListener(v->open("/returns"));delivery.setBackground(NativeDesign.ripple(getContext(),PAPER,16,LINE));body.addView(delivery);
    }
    private String oliveSizeRange(Product oil){
        JSONObject min=null,max=null;double low=Double.POSITIVE_INFINITY,high=0;
        for(JSONObject v:pantryVariants(oil)){
            String size=sizeKey(v.optString("sizeEn",""));java.util.regex.Matcher m=java.util.regex.Pattern.compile("^([0-9]+(?:\\.[0-9]+)?)(ml|l)$").matcher(size);
            if(!m.matches())continue;
            try{double ml=Double.parseDouble(m.group(1))*(m.group(2).equals("l")?1000:1);if(ml<low){low=ml;min=v;}if(ml>high){high=ml;max=v;}}catch(NumberFormatException ignored){}
        }
        if(min==null)return "";if(min==max)return pantrySize(min);
        return pantrySize(min)+t(" to "," إلى "," à ")+pantrySize(max);
    }
    private ArrayList<Product> selectProducts(String... ids){ArrayList<Product> out=new ArrayList<>();for(String id:ids){Product p=product(id);if(p!=null)out.add(p);}return out;}
    private void sectionTitle(LinearLayout body,String title,String action,Runnable tap){LinearLayout h=row();TextView name=text(title,23,NativeDesign.DEEP,true);h.addView(name,new LayoutParams(0,-2,1));TextView link=text(action,13,GREEN,true);pad(link,12,7,12,7);link.setBackground(NativeDesign.ripple(getContext(),CREAM,12,0));link.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);link.setMinHeight(dp(44));link.setOnClickListener(v->tap.run());link.setFocusable(true);h.addView(link,new LayoutParams(-2,-2));body.addView(h);space(body,7);}
    private void productRail(LinearLayout body,List<Product> rows){
        HorizontalScrollView rail=new HorizontalScrollView(getContext());rail.setHorizontalScrollBarEnabled(false);rail.setFillViewport(false);LinearLayout cards=row();cards.setGravity(Gravity.TOP);rail.addView(cards,new HorizontalScrollView.LayoutParams(-2,-2));
        int width=Math.min(236,Math.max(134,(getResources().getConfiguration().screenWidthDp-46)/Math.max(2,Math.min(3,columns()))));
        for(Product p:rows){LinearLayout card=gridCard();bindCard(card,p,dp(width-20));LayoutParams lp=new LayoutParams(dp(width),-2);lp.setMarginEnd(dp(9));cards.addView(card,lp);}body.addView(rail,new LayoutParams(-1,-2));
    }
    private ArrayList<Product> festiveProducts(){
        ArrayList<Product> rows=new ArrayList<>();
        for(Product p:products)if(p.id.startsWith("festive-gift-box-"))rows.add(p);
        rows.sort(Comparator.comparing(p->p.id));return rows;
    }
    private String festiveTitle(Product p){
        switch(p.id){
            case "festive-gift-box-10":return t("Mini","صغيرة","Petit");
            case "festive-gift-box-12":return t("Classic","وسط","Classique");
            case "festive-gift-box-25":return t("Deluxe","كبيرة","Prestige");
            default:return p.name(lang);
        }
    }
    private void festiveGrid(LinearLayout body,List<Product> festive){
        // All gifts visible, no hidden horizontal slide. Shop and product pages keep their standard cards.
        int span=getResources().getConfiguration().screenWidthDp<330||getResources().getConfiguration().fontScale>1.2f?2:3;
        LinearLayout grid=col();grid.setTag("home-festive-grid");
        for(int start=0;start<festive.size();start+=span){
            LinearLayout line=row();line.setGravity(Gravity.TOP);
            for(int i=0;i<span;i++){
                LayoutParams cell=new LayoutParams(0,-2,1);if(i>0)cell.setMarginStart(dp(6));
                if(start+i>=festive.size()){line.addView(new View(getContext()),cell);continue;}
                Product p=festive.get(start+i);
                LinearLayout tile=col();pad(tile,6,6,6,8);
                click(tile,p.name(lang),()->openProduct(p),PAPER,14);tile.setTag("home-festive:"+p.id);
                ImageView picture=image("",ImageView.ScaleType.FIT_CENTER);showProductPhoto(picture,p.id,p.live,false);
                picture.setBackground(shape(NativeDesign.SURFACE,12,0));tile.addView(picture,new LayoutParams(-1,dp(111)));space(tile,6);
                TextView name=text(festiveTitle(p),15,NativeDesign.DEEP,true);name.setGravity(Gravity.CENTER);name.setMaxLines(2);tile.addView(name,new LayoutParams(-1,-2));
                ArrayList<JSONObject> variants=pantryVariants(p);
                if(variants.size()==1){TextView size=text(pantrySize(variants.get(0)),12,MUTED,false);size.setGravity(Gravity.CENTER);size.setMaxLines(2);tile.addView(size);}
                LinearLayout priceRow=row();priceRow.setGravity(Gravity.CENTER);
                TextView price=text(productPrice(p),15,GREEN,true);price.setGravity(Gravity.CENTER);price.setMaxLines(2);
                if(variants.size()==1&&getResources().getConfiguration().screenWidthDp>=360&&getResources().getConfiguration().fontScale<=1.1f){
                    JSONObject v=variants.get(0);priceRow.addView(price,new LayoutParams(0,-2,1));
                    priceRow.addView(NativeDesign.circleButton(getContext(),"plus",t("Add to basket","أضف للسلة","Ajouter au panier")+" · "+p.name(lang),()->change(p,v.optString("id"),NativeShopActivity.cents(v),1),GREEN,PAPER),new LayoutParams(dp(44),dp(44)));
                }else priceRow.addView(price,new LayoutParams(-1,-2));
                tile.addView(priceRow,new LayoutParams(-1,-2));line.addView(tile,cell);
            }
            grid.addView(line,new LayoutParams(-1,-2));if(start+span<festive.size())space(grid,8);
        }
        body.addView(grid,new LayoutParams(-1,-2));
    }
    private static String categoryArt(String category){
        switch(category){
            case "Honey":return "honey";case "Mouneh":return "mouneh";case "Spices":return "spices";
            case "Molasses":return "molasses";case "Olives":return "olives";case "Pickles":return "pickles";
            case "Herbs":return "herbs";case "Nuts + Seeds":return "nuts-seeds";case "Dates":return "dates";
            case "Debsy Carob":return "carob";case "Distillates + Syrups":return "distillates-syrups";case "Dried Foods":return "dried-foods";
            case "Flour":return "flour";case "Grains":return "grains";case "Pulses":return "pulses";case "Soap":return "soap";
            case "Sweets + Candy":return "sweets-candy";case "Oils":return "oils";case "Vinegars":return "vinegars";case "Condiments":return "condiments";
            default:return "";
        }
    }
    private void homeCategories(LinearLayout body){
        if(categories.isEmpty())return;
        sectionTitle(body,t("Shop by category","تسوّق حسب الفئة","Acheter par catégorie"),t("View all","عرض الكل","Tout voir"),()->showCatalogue(""));
        LinearLayout rail=row();rail.setGravity(Gravity.TOP);HorizontalScrollView scroll=new HorizontalScrollView(getContext());scroll.setTag("home-category-rail");scroll.setHorizontalScrollBarEnabled(false);scroll.setFillViewport(false);
        String[] preferred={"Olive Oil","Honey","Mouneh","Spices"};
        String[] photos={"extra-virgin-olive-oil","flower-honey","zaatar-baladi-extra","semaq"};
        LinkedHashSet<String> order=new LinkedHashSet<>();for(String c:preferred)if(categories.contains(c))order.add(c);order.addAll(categories);
        int index=0,width=Math.max(72,Math.min(100,(getResources().getConfiguration().screenWidthDp-28)/4));
        for(String c:order){
            Product representative=null;for(int k=0;k<preferred.length;k++)if(c.equals(preferred[k]))representative=product(photos[k]);
            if(representative==null||!c.equals(representative.category)){representative=null;for(Product p:products)if(c.equals(p.category)){representative=p;break;}}
            category(rail,c,representative,width,index++);
        }
        scroll.addView(rail,new HorizontalScrollView.LayoutParams(-2,-2));body.addView(scroll,new LayoutParams(-1,-2));space(body,19);
    }
    private void category(LinearLayout row,String category,Product p,int width,int index){
        LinearLayout tile=col();pad(tile,2,2,2,3);tile.setGravity(Gravity.CENTER_HORIZONTAL);
        int[] colors={NativeDesign.HARVEST,NativeDesign.TERRA,0xff839e61,NativeDesign.POMEGRANATE};int accent=colors[index%colors.length];
        int diameter=Math.min(80,width-8);FrameLayout ring=new FrameLayout(getContext());ring.setBackground(NativeDesign.circle(PAPER,accent,dp(2)));
        ImageView picture=NativeDesign.circleImage(getContext());picture.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        String art=categoryArt(category);
        Bitmap editorial=art.isEmpty()?null:bitmap("category-art/"+art+".webp");
        if(editorial!=null)picture.setImageBitmap(editorial);
        else if(p!=null&&category.equals(p.category))showProductPhoto(picture,p.id,p.live,category.equals("Olive Oil"));
        else picture.setImageDrawable(NativeDesign.photoPlaceholder(getContext()));
        // Fill the circular frame edge-to-edge, retaining a thin accent ring.
        FrameLayout.LayoutParams photo=new FrameLayout.LayoutParams(-1,-1);int edge=dp(2);photo.setMargins(edge,edge,edge,edge);ring.addView(picture,photo);
        tile.addView(ring,new LayoutParams(dp(diameter),dp(diameter)));space(tile,6);
        TextView title=text(categoryName(category),13,NativeDesign.DEEP,true);title.setGravity(Gravity.CENTER);title.setMaxLines(2);title.setEllipsize(android.text.TextUtils.TruncateAt.END);tile.addView(title,new LayoutParams(-1,-2));
        click(tile,categoryName(category),()->showCatalogue(category),CREAM,15);tile.setTag("home-category:"+category);row.addView(tile,new LayoutParams(dp(width),-2));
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
    private double bestVoucher(JSONObject data){
        JSONArray levels=data.optJSONArray("rewards");if(levels==null)return 0;double best=0;
        for(int i=0;i<levels.length();i++){
            JSONObject level=levels.optJSONObject(i);
            if(level!=null&&level.optBoolean("active",true)&&level.optInt("points")>0&&level.optInt("points")<=data.optInt("balance"))
                best=Math.max(best,level.optDouble("value",0));
        }
        return best;
    }
    String voucherValue(JSONObject data){
        JSONArray levels=data.optJSONArray("rewards");if(levels==null||levels.length()==0)return t("Rewards unavailable","المكافآت غير متاحة","Récompenses indisponibles");
        double best=bestVoucher(data);
        if(best<=0)return t("No voucher unlocked yet","لم تُفتح قسيمة بعد","Aucun bon débloqué");
        return t("Best voucher ","أعلى قسيمة ","Meilleur bon ")+String.format(Locale.US,"$%.2f",best);
    }
    private void member(){
        ScrollView sc=new ScrollView(getContext());sc.setVerticalScrollBarEnabled(false);LinearLayout body=col();pad(body,16,14,16,24);sc.addView(body,new ScrollView.LayoutParams(-1,-2));main.addView(sc,new LayoutParams(-1,-1));
        boolean points=tab.equals("points");body.addView(text(points?t("Mouneh Points","نقاط المونة","Mouneh Points"):t("My account","حسابي","Mon compte"),24,INK,true));space(body,12);
        boolean signed=memberStatus.equals("ready");
        if(signed||memberStatus.equals("guest")){
            LinearLayout wallet=col();pad(wallet,19,19,19,19);
            GradientDrawable walletSurface=NativeDesign.wash(getContext(),NativeDesign.GREEN,NativeDesign.DEEP,24);walletSurface.setStroke(dp(1),NativeDesign.HARVEST);wallet.setBackground(walletSurface);wallet.setElevation(dp(2));
            LinearLayout top=row();
            top.addView(text(t("Mouneh Wallet","محفظة المونة","Portefeuille Mouneh"),20,PAPER,true),new LayoutParams(0,-2,1));
            ImageView seal=NativeDesign.roundLogo(getContext());
            top.addView(seal,new LayoutParams(dp(44),dp(44)));wallet.addView(top);space(wallet,13);
            wallet.addView(text((signed?memberData.optString("balance","—"):"+20")+t(" points"," نقطة"," points"),32,GOLD,true));
            space(wallet,6);
            wallet.addView(text(signed?voucherValue(memberData):t("Create your account and verify your email. One welcome bonus per customer, phone and email.","أنشئ حسابك وأكّد بريدك الإلكتروني. مكافأة واحدة لكل عميل ورقم هاتف وبريد إلكتروني.","Créez votre compte et confirmez votre e-mail. Une prime par client, numéro et adresse e-mail."),15,PAPER,false));
            if(signed&&points){
                addWalletProgress(wallet,memberData);
                space(wallet,14);
                wallet.addView(button(bestVoucher(memberData)>0?t("Redeem","استبدال","Utiliser"):t("View rewards","عرض المكافآت","Voir les récompenses"),()->open("/account#points"),GOLD,NativeDesign.DEEP));
            }
            body.addView(wallet,new LayoutParams(-1,-2));space(body,14);
        }
        if(memberStatus.equals("loading")){
            LinearLayout status=row();pad(status,12,13,12,13);status.setBackground(shape(PAPER,14,0));ProgressBar p=new ProgressBar(getContext());p.setIndeterminateTintList(ColorStateList.valueOf(GREEN));status.addView(p,new LayoutParams(dp(24),dp(24)));TextView label=text(t("Loading secure account…","جارٍ تحميل الحساب الآمن…","Chargement du compte sécurisé…"),14,MUTED,false);pad(label,12,0,0,0);status.addView(label,new LayoutParams(0,-2,1));body.addView(status);space(body,10);LinearLayout placeholder=col();pad(placeholder,16,16,16,10);placeholder.setBackground(shape(PAPER,17,LINE));placeholder.addView(NativeDesign.skeleton(getContext()));body.addView(placeholder);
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
    private void addWalletProgress(LinearLayout wallet,JSONObject data){
        int total=Math.max(0,data.optInt("balance",0)),next=Integer.MAX_VALUE;String nextValue="";
        JSONArray rewards=data.optJSONArray("rewards");
        if(rewards!=null)for(int i=0;i<rewards.length();i++){
            JSONObject reward=rewards.optJSONObject(i);if(reward==null||!reward.optBoolean("active",true))continue;
            int points=reward.optInt("points",0);if(points>total&&points<next){next=points;nextValue="$"+reward.optString("value");}
        }
        if(next==Integer.MAX_VALUE)return;
        space(wallet,14);TextView caption=text((next-total)+t(" points to unlock "," نقطة للحصول على "," points pour débloquer ")+nextValue,14,PAPER,false);
        wallet.addView(caption);space(wallet,8);ProgressBar meter=NativeDesign.progress(getContext(),next,total,GOLD,0xff3d694a);meter.setContentDescription(total+" / "+next);wallet.addView(meter,new LayoutParams(-1,dp(10)));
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
        LinearLayout titleLine=row();TextView heading=text(tab.equals("search")?t("Search","بحث","Recherche"):t("Shop","المتجر","Boutique"),23,NativeDesign.DEEP,true);titleLine.addView(heading,new LayoutParams(0,-2,1));FrameLayout sortButton=NativeDesign.iconButton(getContext(),"sort",t("Filters & sorting","تصفية وترتيب","Filtres et tri"),this::filters,GREEN,PAPER);boolean compact=getResources().getConfiguration().screenHeightDp<640;
        if(!compact){controls.addView(titleLine);space(controls,8);}
        LinearLayout searchbar=row();searchbar.setBackground(shape(PAPER,15,LINE));pad(searchbar,12,0,5,0);searchbar.addView(new NativeDesign.Icon(getContext(),"search",MUTED),new LayoutParams(dp(21),dp(21)));
        EditText field=new EditText(getContext());field.setSingleLine();field.setTextSize(14);field.setTextColor(INK);field.setHintTextColor(MUTED);field.setHint(t("Find a product","ابحث عن منتج","Rechercher un produit"));NativeDesign.style(field,false,lang.equals("ar"));pad(field,8,4,2,4);field.setBackgroundColor(Color.TRANSPARENT);field.setText(query);if(lang.equals("ar"))field.setHorizontallyScrolling(false);field.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);searchbar.addView(field,new LayoutParams(0,dp(46),1));
        FrameLayout clear=NativeDesign.iconButton(getContext(),"close",t("Clear search","مسح البحث","Effacer"),()->field.setText(""),PAPER,MUTED);clear.setVisibility(query.isEmpty()?GONE:VISIBLE);searchbar.addView(clear,new LayoutParams(dp(48),dp(48)));LinearLayout searchRow=row();searchRow.addView(searchbar,new LayoutParams(0,dp(49),1));LayoutParams sortParams=new LayoutParams(dp(48),dp(49));sortParams.setMarginStart(dp(8));searchRow.addView(sortButton,sortParams);controls.addView(searchRow,new LayoutParams(-1,dp(49)));space(controls,8);
        if(tab.equals("search")&&!compact){
            HorizontalScrollView historyBar=new HorizontalScrollView(getContext());historyBar.setHorizontalScrollBarEnabled(false);
            LinearLayout recentRow=row();historyBar.addView(recentRow);controls.addView(historyBar);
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
        categoryRail=new HorizontalScrollView(getContext());categoryRail.setFillViewport(false);categoryRail.setHorizontalScrollBarEnabled(false);if(!compact)controls.addView(categoryRail,new LayoutParams(-1,-2));refreshCategoryChips();space(controls,5);
        LinearLayout filters=row();categoryButton=button(t("All categories","كل الفئات","Toutes les catégories"),this::chooseCategory,PAPER,GREEN);categoryButton.setTextSize(14);pad(categoryButton,10,5,10,5);categoryButton.setMinHeight(dp(44));categoryButton.setBackground(NativeDesign.ripple(getContext(),NativeDesign.SOFT,14,0));categoryButton.setMaxLines(1);categoryButton.setEllipsize(android.text.TextUtils.TruncateAt.END);filters.addView(categoryButton,new LayoutParams(0,dp(44),1));
        resultLabel=text("",14,GREEN,false);resultLabel.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);pad(resultLabel,8,0,0,0);filters.addView(resultLabel,new LayoutParams(0,dp(44),1));controls.addView(filters,new LayoutParams(-1,dp(45)));space(controls,5);
        list=new ListView(getContext());list.setItemsCanFocus(true);list.setDivider(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));list.setDividerHeight(dp(10));pad(list,14,0,14,15);list.setClipToPadding(false);list.setVerticalScrollBarEnabled(false);list.setSelector(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        adapter=new ProductAdapter();list.setAdapter(adapter);main.addView(list,new LayoutParams(-1,0,1));
        LinearLayout empty=col();empty.setGravity(Gravity.CENTER);pad(empty,16,8,16,8);
        empty.addView(button(t("Show all products","عرض كل المنتجات","Voir tous les produits"),()->{
            resetOptions();savedOnly=false;field.setText("");setCategory("");hideKeyboard();
        },GREEN,PAPER));
        main.addView(empty,new LayoutParams(-1,0,1));list.setEmptyView(empty);
        if(!liveCatalogue){
            TextView retry=button(t("Refresh prices","تحديث الأسعار","Actualiser les prix"),()->{lastCatalogueRefresh=0;refreshCatalogue();},GOLD,GREEN);
            retry.setTag("retry");controls.addView(retry);
        }
        applyFilter();if(lastIndex>0)list.setSelectionFromTop(lastIndex,lastTop);updateCategoryButton();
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
            TextView chip=button(label,()->setCategory(c),active?GREEN:PAPER,active?Color.WHITE:GREEN);chip.setTextSize(14);pad(chip,12,6,12,6);chip.setMinHeight(dp(44));chip.setSelected(active);chip.setBackground(NativeDesign.ripple(getContext(),active?GREEN:PAPER,22,active?0:LINE));LayoutParams lp=new LayoutParams(-2,dp(44));lp.setMarginEnd(dp(6));rail.addView(chip,lp);
            if(active){HorizontalScrollView scroller=categoryRail;chip.post(()->{if(categoryRail==scroller&&chip.getParent()==rail)chip.requestRectangleOnScreen(new Rect(0,0,chip.getWidth(),chip.getHeight()),true);});}
        }
    }
    private void setCategory(String category){selectedCategory=category;lastIndex=0;lastTop=0;refreshCategoryChips();updateCategoryButton();applyFilter();if(list!=null)list.setSelection(0);}
    private void updateCategoryButton(){
        if(categoryButton==null)return;
        String label=selectedCategory.isEmpty()?t("Categories","الفئات","Catégories"):categoryName(selectedCategory);
        categoryButton.setText(label+"  ↓");
        categoryButton.setContentDescription(t("Browse categories","تصفّح الفئات","Parcourir les catégories")+" · "+label);
    }
    private void chooseCategory(){ArrayList<String> values=new ArrayList<>();values.add("");values.addAll(categories);String[] labels=new String[values.size()];for(int i=0;i<values.size();i++)labels[i]=values.get(i).isEmpty()?t("All categories","كل الفئات","Toutes les catégories"):categoryName(values.get(i));new ShopSheet(getContext(),lang).heading(t("Browse categories","تصفّح الفئات","Parcourir les catégories")).setSingleChoiceItems(labels,Math.max(0,values.indexOf(selectedCategory)),(dialog,which)->{dialog.dismiss();setCategory(values.get(which));}).setNegativeButton(android.R.string.cancel,null).show();}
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
        panel.addView(sorting);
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
            .setNeutralButton(t("Reset","إعادة ضبط","Réinitialiser"),(d,i)->{stockOnly=false;pack=budget="";sort="featured";applyFilter();list.setSelection(0);})
            .setPositiveButton(t("Apply","تطبيق","Appliquer"),null);
        dialog.show();dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            String value=price.getText().toString().trim().replace(',','.').replace('٫','.');
            for(int i=0;i<10;i++)value=value.replace((char)('٠'+i),(char)('0'+i));
            if(!value.isEmpty()&&!value.matches("[0-9]{1,6}([.][0-9]{1,2})?")){price.setError(t("Check price","تحقق من السعر","Vérifiez le prix"));return;}
            sort=modes[pending[0]];budget=value;pack=size.getText().toString().trim();stockOnly=stock.isChecked();applyFilter();list.setSelection(0);dialog.dismiss();
        });
    }
    private static String normalize(String s){
        return Normalizer.normalize(s==null?"":s,Normalizer.Form.NFKD).replaceAll("\\p{M}+","").replaceAll("[أإآ]","ا").replaceAll("ى","ي").replace("ة","ه").replaceAll("['’ʼ]","").toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+"," ").trim();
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
        for(int pass=0;pass<2&&filtered.isEmpty();pass++){
            if(pass==1&&query.trim().length()<5)break;
            outer: for(Product p:products){
                if(!passes(p)||savedOnly&&!saved.contains(p.id)||!selectedCategory.isEmpty()&&!selectedCategory.equals(p.category))continue;
                String hay=p.search+" "+normalize(categoryName(p.category));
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
        adapter.notifyDataSetChanged();resultLabel.setMaxLines(1);resultLabel.setEllipsize(android.text.TextUtils.TruncateAt.END);
        resultLabel.setOnClickListener(v->{if(savedOnly||!activeList.isEmpty()||filteredByOptions()){resetOptions();savedOnly=false;applyFilter();}});
        resultLabel.setText(!activeList.isEmpty()?activeList+" ×":filteredByOptions()?t("Filtered","مصفّى","Filtrés")+" ("+filtered.size()+") ×":savedOnly?t("Saved ×","محفوظاتي ×","Favoris ×")+" ("+filtered.size()+")":filtered.isEmpty()?t("No matches","لا توجد نتائج","Aucun résultat"):(filtered.size()+" "+(filtered.size()==1?t("product","منتج","produit"):t("products","منتج","produits"))));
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
        price.setText(productPrice(p));price.setTextDirection(NativeDesign.arabic(price.getText())?View.TEXT_DIRECTION_FIRST_STRONG:View.TEXT_DIRECTION_LTR);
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
        price.setText(prices.get(current));price.setTextDirection(View.TEXT_DIRECTION_LTR);size.setTextColor(GREEN);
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
        Runnable refresh=()->{
            LinearLayout bar=ref.get();if(bar==null)return;
            int qty=host.units(p.id,selected);
            bar.removeAllViews();
            LinearLayout priceRow=(LinearLayout)((ViewGroup)bar.getParent()).getChildAt(4);
            if(priceRow.getChildCount()>1)priceRow.removeViewAt(1);
            bar.setVisibility(VISIBLE);
            if(qty==0){
                bar.setBackground(null);
                TextView label=(TextView)priceRow.getChildAt(0);
                int available=(getResources().getConfiguration().screenWidthDp-38)/columns()-14;
                if((tab.equals("shop")||tab.equals("search")) &&
                    label.getPaint().measureText(label.getText().toString())+dp(54)<=dp(available)){
                    String description=t("Add to basket","أضف للسلة","Ajouter au panier")+" · "+p.name(lang)+" · "+names.get(current);
                    priceRow.addView(NativeDesign.circleButton(getContext(),"plus",description,
                        ()->change(p,selected,cost,1),GREEN,PAPER),new LayoutParams(dp(48),dp(48)));
                    bar.setVisibility(GONE);
                    return;
                }
                TextView add=button(t("+  Add to basket","+  أضف للسلة","+  Ajouter"),()->change(p,selected,cost,1),GREEN,PAPER);
                pad(add,2,0,2,0);add.setContentDescription(add.getText()+" "+p.name(lang)+" "+names.get(current));
                bar.addView(add,new LayoutParams(-1,-1));
            }else{
                bar.setBackground(shape(NativeDesign.SOFT,14,LINE));
                TextView minus=button("−",()->change(p,selected,cost,-1),NativeDesign.SOFT,GREEN);
                TextView more=button("+",()->change(p,selected,cost,1),GOLD,GREEN);
                minus.setContentDescription(t("Decrease ","إنقاص ","Diminuer ")+p.name(lang));
                more.setContentDescription(t("Increase ","زيادة ","Augmenter ")+p.name(lang));
                TextView count=text(""+qty,16,GREEN,true);count.setGravity(Gravity.CENTER);
                bar.addView(minus,new LayoutParams(dp(48),-1));bar.addView(count,new LayoutParams(0,-1,1));bar.addView(more,new LayoutParams(dp(48),-1));
            }
        };
        steppers.put(buy,refresh);refresh.run();
        if(ids.size()==1){size.setGravity(Gravity.CENTER);size.setBackground(shape(NativeDesign.SOFT,11,0));return;}
        size.setGravity(Gravity.CENTER);size.setFocusable(true);
        android.graphics.drawable.Drawable arrow=new android.graphics.drawable.Drawable(){
            public void draw(Canvas c){Paint brush=new Paint(Paint.ANTI_ALIAS_FLAG);brush.setColor(GREEN);brush.setStyle(Paint.Style.STROKE);brush.setStrokeWidth(dp(2));brush.setStrokeCap(Paint.Cap.ROUND);Path path=new Path();path.moveTo(dp(4),dp(8));path.lineTo(dp(10),dp(14));path.lineTo(dp(16),dp(8));c.drawPath(path,brush);}
            public int getOpacity(){return android.graphics.PixelFormat.TRANSLUCENT;}
            public void setAlpha(int a){} public void setColorFilter(ColorFilter f){}
        };
        arrow.setBounds(0,0,dp(20),dp(20));size.setCompoundDrawablesRelative(null,null,arrow,null);pad(size,12,0,8,0);
        size.setBackground(NativeDesign.ripple(getContext(),NativeDesign.SOFT,11,0));
        size.setOnClickListener(v->new ShopSheet(getContext(),lang).heading(p.name(lang))
            .setSingleChoiceItems(labels.toArray(new String[0]),current,(dialog,index)->{
                choose(p.id,ids.get(index));dialog.dismiss();bindSize(card,p,price);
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
        LinearLayout card=col();card.setElevation(0);pad(card,5,5,5,7);card.setBackground(shape(CREAM,14,0));card.setClipToOutline(true);
        ImageView picture=image("",ImageView.ScaleType.FIT_CENTER);picture.setBackground(shape(NativeDesign.SURFACE,12,0));FrameLayout art=new FrameLayout(getContext());
        art.addView(picture,new FrameLayout.LayoutParams(-1,-1));
        card.addView(art,new LayoutParams(-1,dp(133)));space(card,8);
        boolean shopping=tab.equals("shop")||tab.equals("search");
        TextView name=text("",shopping?15:16,NativeDesign.DEEP,true);name.setMaxLines(2);name.setEllipsize(android.text.TextUtils.TruncateAt.END);name.setGravity(Gravity.START|Gravity.TOP);pad(name,1,3,1,0);name.setLineSpacing(dp(1),1.02f);card.addView(name,new LayoutParams(-1,dp((lang.equals("ar")?60:46)*Math.max(1f,getResources().getConfiguration().fontScale))));
        TextView category=text("",shopping?14:16,MUTED,!shopping);category.setMaxLines(1);category.setEllipsize(android.text.TextUtils.TruncateAt.END);card.addView(category,new LayoutParams(-1,dp((shopping?48:54)*Math.max(1f,getResources().getConfiguration().fontScale))));
        LinearLayout actions=row();TextView price=text("",shopping?18:21,GREEN,true);price.setTypeface(NativeDesign.brandPrice(getContext(),lang.equals("ar")));price.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);pad(price,1,0,4,0);price.setMaxLines(2);price.setTextDirection(View.TEXT_DIRECTION_LTR);price.setEllipsize(android.text.TextUtils.TruncateAt.END);actions.addView(price,new LayoutParams(0,dp(45),1));
        TextView save=text("",18,GREEN,true);save.setGravity(Gravity.CENTER);
        save.setTextSize(22);save.setBackground(NativeDesign.ripple(getContext(),0xfafffdf6,24,LINE));
        art.addView(save,new FrameLayout.LayoutParams(dp(48),dp(48),Gravity.END|Gravity.TOP));
        TextView badge=text("",11,PAPER,true);pad(badge,8,5,8,5);
        art.addView(badge,new FrameLayout.LayoutParams(-2,-2,Gravity.START|Gravity.BOTTOM));
        card.addView(actions,new LayoutParams(-1,dp(48)));
        card.addView(row(),new LayoutParams(-1,dp(48)));return card;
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
        card.setBackground(NativeDesign.ripple(getContext(),CREAM,14,0));card.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);card.setOnClickListener(v->{hideKeyboard();openProduct(p);});bindSize(card,p,(TextView)actions.getChildAt(0));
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
            int height=Math.max(dp(112),Math.min(dp(202),(width-dp(18))/span-dp(20)));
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
