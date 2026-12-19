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
    }
    private static final int GREEN=0xff12452b, CREAM=0xfff8f5ed, PAPER=0xfffffdf7, INK=0xff24372a, MUTED=0xff647167, GOLD=0xffecc253, LINE=0xffe5e5da;
    private final Host host;
    private final NativePhotos photos;
    private final ArrayList<Product> products=new ArrayList<>(), filtered=new ArrayList<>();
    private final ArrayList<String> categories=new ArrayList<>();
    private final JSONObject frenchCategories;
    private final LruCache<String,Bitmap> images=new LruCache<String,Bitmap>(5*1024*1024){
        @Override protected int sizeOf(String key,Bitmap value){return value.getByteCount();}
    };
    private String lang, tab="home", selectedCategory="", query="";
    private LinearLayout main, header, nav;
    private TextView basketBadge;
    private GridView list;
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
        showHome();
    }
    void dispose(){catalogueWorker.shutdownNow();images.evictAll();photos.close();}
    boolean isMemberTab(){return tab.equals("account")||tab.equals("points");}
    void showMember(boolean points){tab=points?"points":"account";memberStatus="loading";memberData=new JSONObject();render();host.loadMember();}
    void clearMember(){memberStatus="loading";memberData=new JSONObject();if(isMemberTab())render();}
    void setMember(String state,JSONObject data){memberStatus=state;memberData=data==null?new JSONObject():data;if(isMemberTab())render();}
    private void refreshMember(){memberStatus="loading";memberData=new JSONObject();render();host.loadMember();}
    void refreshCatalogue(){
        if(syncingCatalogue||System.currentTimeMillis()-lastCatalogueRefresh<120000L)return;
        syncingCatalogue=true;
        catalogueWorker.execute(()->{
            try{
                Map<String,JSONObject> rows=NativeCatalogueSync.refresh(getContext());
                post(()->{if(!isAttachedToWindow())return;applyLiveCatalogue(rows);syncingCatalogue=false;liveCatalogue=true;lastCatalogueRefresh=System.currentTimeMillis();if(tab.equals("shop")||tab.equals("search")){int pos=list==null?0:list.getFirstVisiblePosition();applyFilter();if(list!=null)list.setSelection(pos);}});
            }catch(Exception e){post(()->{syncingCatalogue=false;liveCatalogue=false;lastCatalogueRefresh=System.currentTimeMillis()-90000L;if(tab.equals("shop")||tab.equals("search"))applyFilter();});}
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
        v.setTypeface(Typeface.create(bold?"sans-serif-medium":"sans-serif",Typeface.NORMAL));v.setIncludeFontPadding(false);return v;
    }
    private LinearLayout col(){LinearLayout l=new LinearLayout(getContext());l.setOrientation(VERTICAL);return l;}
    private LinearLayout row(){LinearLayout l=new LinearLayout(getContext());l.setOrientation(HORIZONTAL);l.setGravity(Gravity.CENTER_VERTICAL);return l;}
    private void pad(View v,int l,int t,int r,int b){v.setPadding(dp(l),dp(t),dp(r),dp(b));}
    private void space(LinearLayout l,int n){l.addView(new View(getContext()),new LayoutParams(1,dp(n)));}
    private void click(View v,String label,Runnable go,int bg,int radius){
        v.setContentDescription(label);v.setFocusable(true);v.setClickable(true);
        v.setBackground(new RippleDrawable(ColorStateList.valueOf(0x220f4a20),shape(bg,radius,0),null));
        v.setOnClickListener(x->{x.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);go.run();});
    }
    private TextView button(String s,Runnable go,int bg,int color){
        TextView v=text(s,14,color,true);v.setGravity(Gravity.CENTER);pad(v,12,10,12,10);v.setMinHeight(dp(46));click(v,s,go,bg,14);return v;
    }
    private Bitmap bitmap(String file){
        Bitmap b=images.get(file);if(b!=null)return b;
        try(InputStream in=getContext().getAssets().open("native/"+file)){b=BitmapFactory.decodeStream(in);if(b!=null)images.put(file,b);return b;}catch(IOException ignored){return null;}
    }
    private ImageView image(String file,ImageView.ScaleType scale){
        ImageView v=new ImageView(getContext());v.setScaleType(scale);v.setImageBitmap(bitmap(file));v.setBackground(shape(CREAM,12,0));v.setClipToOutline(true);v.setContentDescription(null);return v;
    }
    String productName(String id){Product p=product(id);return p==null?id:p.name(lang);}
    void updateBasketBadge(){if(basketBadge!=null){int count=host.basketCount();basketBadge.setText(count==0?"":String.valueOf(count));basketBadge.setVisibility(count==0?View.GONE:View.VISIBLE);}}
    Bitmap productBitmap(String id){return bitmap("thumbs/"+id+".webp");}
    void showProductPhoto(ImageView v,String id,JSONObject p,boolean detail){photos.show(v,id,p,productBitmap(id),detail);}
    private Product product(String id){for(Product p:products)if(p.id.equals(id))return p;return null;}
    private void openProduct(Product p){saveList();host.openRoute("/product/"+p.id);}
    private void saveList(){if(list!=null){lastIndex=list.getFirstVisiblePosition();View v=list.getChildAt(0);lastTop=v==null?0:v.getTop();}}
    boolean isHome(){return tab.equals("home");}
    void setLanguage(String language){if(lang.equals(language))return;saveList();lang=language;render();}
    void showHome(){tab="home";selectedCategory="";query="";lastIndex=0;lastTop=0;render();host.nativeSectionChanged();}
    void showCatalogue(String category){tab="shop";selectedCategory=category;query="";lastIndex=0;lastTop=0;render();host.nativeSectionChanged();refreshCatalogue();}
    void showSearch(){tab="search";selectedCategory="";query="";lastIndex=0;lastTop=0;render();host.nativeSectionChanged();refreshCatalogue();}
    private void hideKeyboard(){View focus=findFocus();if(focus!=null){((InputMethodManager)getContext().getSystemService(Context.INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(focus.getWindowToken(),0);focus.clearFocus();}}
    private void open(String route){hideKeyboard();saveList();host.openRoute(route);}
    private void render(){
        hideKeyboard();removeAllViews();list=null;adapter=null;
        setLayoutDirection(lang.equals("ar")?View.LAYOUT_DIRECTION_RTL:View.LAYOUT_DIRECTION_LTR);
        header=row();pad(header,10,8,10,8);header.setBackgroundColor(PAPER);
        LinearLayout menuButton=row();menuButton.setGravity(Gravity.CENTER);menuButton.addView(new LineIcon(getContext(),"menu",GREEN),new LayoutParams(dp(23),dp(23)));click(menuButton,t("Menu","القائمة","Menu"),()->showNavigationMenu(menuButton),PAPER,12);header.addView(menuButton,new LayoutParams(dp(40),dp(44)));
        ImageView logo=new ImageView(getContext());logo.setImageResource(R.drawable.app_icon);logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        header.addView(logo,new LayoutParams(dp(36),dp(36)));
        TextView brand=text(t("Zayt w Mouneh","زيت ومونة","Zayt w Mouneh"),16,GREEN,true);pad(brand,5,0,3,0);brand.setEllipsize(android.text.TextUtils.TruncateAt.END);brand.setMaxLines(1);
        header.addView(brand,new LayoutParams(0,dp(44),1));
        TextView language=button(lang.toUpperCase(Locale.ROOT),host::chooseLanguage,CREAM,GREEN);header.addView(language,new LayoutParams(dp(41),dp(44)));
        LinearLayout bag=row();bag.setGravity(Gravity.CENTER);bag.addView(new LineIcon(getContext(),"bag",GREEN),new LayoutParams(dp(19),dp(19)));basketBadge=text("",10,GREEN,true);bag.addView(basketBadge);updateBasketBadge();
        click(bag,t("Basket","السلة","Panier"),()->open("/basket"),CREAM,14);
        LayoutParams bagParams=new LayoutParams(dp(51),dp(44));bagParams.setMarginStart(dp(8));header.addView(bag,bagParams);
        addView(header,new LayoutParams(-1,dp(62)));
        main=col();main.setBackgroundColor(CREAM);addView(main,new LayoutParams(-1,0,1));
        if(isHome())home();else if(isMemberTab())member();else catalogue();
        nav=row();nav.setBackgroundColor(PAPER);pad(nav,3,5,3,4);
        tab("home",t("Home","الرئيسية","Accueil"),this::showHome);
        tab("shop",t("Shop","المتجر","Boutique"),()->showCatalogue(""));
        tab("search",t("Search","بحث","Recherche"),this::showSearch);
        tab("points",t("Points","النقاط","Points"),()->showMember(true));
        tab("account",t("Account","حسابي","Compte"),()->showMember(false));
        addView(nav,new LayoutParams(-1,dp(60)));
    }
    private void tab(String id,String label,Runnable go){
        boolean active=tab.equals(id);LinearLayout l=col();l.setGravity(Gravity.CENTER);pad(l,2,3,2,3);
        int color=active?GREEN:MUTED;
        FrameLayout icon=new FrameLayout(getContext());icon.setBackground(shape(active?0xffe1ece0:PAPER,16,0));
        LineIcon li=new LineIcon(getContext(),id,color);FrameLayout.LayoutParams ip=new FrameLayout.LayoutParams(dp(23),dp(23),Gravity.CENTER);icon.addView(li,ip);
        l.addView(icon,new LayoutParams(dp(43),dp(32)));
        TextView v=text(label,11,color,active);v.setGravity(Gravity.CENTER);v.setSingleLine(true);l.addView(v,new LayoutParams(-1,dp(18)));
        click(l,label,()->{if(!tab.equals(id))go.run();},PAPER,14);nav.addView(l,new LayoutParams(0,-1,1));
    }
    private void home(){
        ScrollView scroll=new ScrollView(getContext());scroll.setFillViewport(false);scroll.setVerticalScrollBarEnabled(false);
        LinearLayout body=col();pad(body,16,12,16,20);scroll.addView(body,new ScrollView.LayoutParams(-1,-2));main.addView(scroll,new LayoutParams(-1,-1));
        LinearLayout search=row();pad(search,14,10,14,10);search.addView(new LineIcon(getContext(),"search",MUTED),new LayoutParams(dp(22),dp(22)));
        TextView hint=text(t("Find your favourite products","ابحث عن منتجاتك المفضلة","Trouvez vos produits préférés"),14,MUTED,false);pad(hint,10,0,0,0);
        search.addView(hint,new LayoutParams(0,dp(28),1));click(search,t("Search products","ابحث عن المنتجات","Rechercher des produits"),this::showSearch,PAPER,16);body.addView(search,new LayoutParams(-1,dp(52)));space(body,15);
        LinearLayout hero=col();hero.setBackground(shape(GREEN,22,0));hero.setClipToOutline(true);
        ImageView real=image("hero.webp",ImageView.ScaleType.CENTER_CROP);hero.addView(real,new LayoutParams(-1,dp(126)));
        LinearLayout hc=col();pad(hc,15,13,15,13);
        TextView headline=text(t("Authentic Lebanese mouneh","مونة لبنانية أصيلة","Mouneh libanaise authentique"),23,0xfffff9e9,true);
        hc.addView(headline,new LayoutParams(-1,-2));space(hc,7);
        TextView sub=text(t("From the village to your table.","من الضيعة إلى مائدتكم.","Du village à votre table."),13,0xffe1e5c9,false);hc.addView(sub,new LayoutParams(-1,-2));space(hc,11);
        hc.addView(button(t("Shop the pantry","تسوّق المونة","Découvrir la boutique"),()->showCatalogue(""),GOLD,GREEN),new LayoutParams(-1,dp(47)));
        hero.addView(hc,new LayoutParams(-1,-2));body.addView(hero,new LayoutParams(-1,-2));space(body,23);
        body.addView(text(t("Shop by category","تسوّق حسب الفئة","Acheter par catégorie"),20,INK,true));space(body,12);
        LinearLayout a=row(),b=row();category(a,"Olive Oil","extra-virgin-olive-oil");category(a,"Honey","oak-honey");category(b,"Mouneh","zaatar-baladi-extra");category(b,"Spices","bhar-dajaj");
        body.addView(a,new LayoutParams(-1,dp(83)));space(body,9);body.addView(b,new LayoutParams(-1,dp(83)));space(body,22);
        body.addView(text(t("Pantry favourites","من مفضلّات المونة","Les favoris de la mouneh"),20,INK,true));space(body,10);
        for(String id:new String[]{"extra-virgin-olive-oil","oak-honey","makdous-el-beqaa-seda","zaatar-baladi-extra"}){
            Product p=product(id);if(p==null)continue;LinearLayout tile=productRow(p);click(tile,p.name(lang),()->openProduct(p),PAPER,14);body.addView(tile,new LayoutParams(-1,dp(84)));space(body,7);
        }
        body.addView(button(t("Explore all products","عرض كل المنتجات","Voir tous les produits"),()->showCatalogue(""),GREEN,0xffffffff),new LayoutParams(-1,dp(48)));space(body,14);
        
    }
    private void category(LinearLayout row,String category,String id){
        LinearLayout tile=row();pad(tile,10,10,10,10);ImageView picture=image("thumbs/"+id+".webp",ImageView.ScaleType.FIT_CENTER);tile.addView(picture,new LayoutParams(dp(59),dp(68)));
        LinearLayout content=col();content.setGravity(Gravity.CENTER_VERTICAL);pad(content,8,0,0,0);
        content.addView(text(categoryName(category),15,GREEN,true));tile.addView(content,new LayoutParams(0,-1,1));
        click(tile,categoryName(category),()->showCatalogue(category),PAPER,14);LayoutParams p=new LayoutParams(0,-1,1);p.setMarginEnd(dp(row.getChildCount()==0?9:0));row.addView(tile,p);
    }
    private String categoryName(String c){
        if(lang.equals("fr"))return frenchCategories.optString(c,c);
        if(!lang.equals("ar"))return c;
        switch(c){
            case "Olive Oil":return "زيت الزيتون";case "Honey":return "عسل";case "Mouneh":return "مونة";case "Spices":return "بهارات";case "Condiments":return "توابل وإضافات";case "Dates":return "تمور";case "Debsy Carob":return "دبسي خروب";case "Distillates + Syrups":return "مقطّرات وشراب";case "Dried Foods":return "أطعمة مجففة";case "Flour":return "طحين";case "Grains":return "حبوب";case "Herbs":return "أعشاب";case "Molasses":return "دبس";case "Nuts + Seeds":return "مكسرات وبذور";case "Oils":return "زيوت";case "Olives":return "زيتون";case "Pickles":return "كبيس";case "Pulses":return "بقوليات";case "Soap":return "صابون";case "Sweets + Candy":return "حلويات";case "Vinegars":return "خل";default:return c;
        }
    }
    private void showNavigationMenu(View anchor){
        PopupMenu menu=new PopupMenu(getContext(),anchor);
        String[] labels={t("Home","الرئيسية","Accueil"),t("Shop","المتجر","Boutique"),t("Gift boxes","صناديق الهدايا","Coffrets cadeaux"),t("Recipes","وصفات","Recettes"),t("Our story","قصّتنا","Notre histoire"),t("Contact","اتصل بنا","Contact"),t("Wholesale & business","الجملة والشركات","Grossiste et professionnels"),t("Delivery & returns","التوصيل والإرجاع","Livraison et retours"),t("Privacy policy","سياسة الخصوصية","Confidentialité"),t("Terms of service","شروط الخدمة","Conditions"),t("Share Zayt w Mouneh","مشاركة زيت ومونة","Partager Zayt w Mouneh")};
        String[] routes={"/","/shop","/gift","/recipes","/about","/contact","/wholesale","/returns","/privacy","/terms",""};
        for(int i=0;i<labels.length;i++)menu.getMenu().add(0,i,i,labels[i]);
        menu.setOnMenuItemClickListener(item->{int i=item.getItemId();if(i==0)showHome();else if(i==1)showCatalogue("");else if(i==10){android.content.Intent intent=new android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain");intent.putExtra(android.content.Intent.EXTRA_TEXT,"Zayt w Mouneh\nhttps://zaytwmouneh.com/");getContext().startActivity(android.content.Intent.createChooser(intent,labels[i]));}else open(routes[i]);return true;});
        menu.show();
    }
    private void member(){
        ScrollView sc=new ScrollView(getContext());sc.setVerticalScrollBarEnabled(false);LinearLayout body=col();pad(body,16,14,16,24);sc.addView(body,new ScrollView.LayoutParams(-1,-2));main.addView(sc,new LayoutParams(-1,-1));
        boolean points=tab.equals("points");body.addView(text(points?t("Mouneh Points","نقاط المونة","Mouneh Points"):t("My account","حسابي","Mon compte"),24,INK,true));space(body,12);
        boolean signed=memberStatus.equals("ready");
        if(points||signed){
            LinearLayout wallet=col();pad(wallet,16,17,16,17);wallet.setBackground(shape(GREEN,20,0));
            wallet.addView(text(points?t("Your rewards balance","رصيد مكافآتك","Votre solde de récompenses"):t("Mouneh Points","نقاط المونة","Mouneh Points"),14,0xffdce5cd,true));space(wallet,9);
            String balance=signed&&!memberData.isNull("balance")?memberData.optString("balance"):"—";
            wallet.addView(text(balance,38,0xfffff7d5,true));space(wallet,5);
            String subtitle=signed?t("Points available","نقاط متاحة","Points disponibles"):memberStatus.equals("loading")?t("Checking your account…","جارٍ التحقّق من حسابك…","Vérification de votre compte…"):t("Sign in to see your balance","سجّل الدخول لمعرفة رصيدك","Connectez-vous pour voir votre solde");
            wallet.addView(text(subtitle,13,0xffe1e5c9,false));
            body.addView(wallet,new LayoutParams(-1,-2));space(body,13);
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
                accountRow(body,t("Available reward vouchers","قسائم المكافآت المتاحة","Bons de récompense disponibles"),memberData.isNull("wallet")?"—":memberData.optString("wallet","—"),()->open("/account#points"));
                accountRow(body,t("Points history and redeem","سجل النقاط والاستبدال","Historique et utilisation"),"",()->open("/account#points"));
            }
        }else if(memberStatus.equals("setup")){
            body.addView(text(t("Complete your account setup","أكمل إعداد حسابك","Finalisez votre compte"),18,INK,true));space(body,9);body.addView(button(t("Continue securely","المتابعة بأمان","Continuer en sécurité"),()->open("/account"),GREEN,0xffffffff));
        }else if(memberStatus.equals("guest")){
            if(!points){body.addView(text(t("Welcome to Zayt w Mouneh","أهلاً بك في زيت ومونة","Bienvenue chez Zayt w Mouneh"),21,INK,true));space(body,7);body.addView(text(t("Your orders, profile and rewards in one place.","طلباتك وحسابك ومكافآتك في مكان واحد.","Vos commandes, profil et récompenses au même endroit."),14,MUTED,false));space(body,14);}
            body.addView(button(t("Sign in","تسجيل الدخول","Se connecter"),()->open("/account?auth=signin#signin"),GREEN,0xffffffff),new LayoutParams(-1,dp(48)));space(body,9);
            body.addView(button(t("Create account","إنشاء حساب","Créer un compte"),()->open("/account?auth=signup#signup"),PAPER,GREEN),new LayoutParams(-1,dp(48)));
        }else{
            body.addView(text(t("Account information is unavailable right now.","معلومات الحساب غير متاحة حالياً.","Les informations du compte sont temporairement indisponibles."),15,MUTED,false));space(body,9);
            body.addView(button(t("Try again","حاول مجدداً","Réessayer"),this::refreshMember,GREEN,0xffffffff),new LayoutParams(-1,dp(48)));space(body,8);body.addView(button(t("Continue to secure sign-in","المتابعة لتسجيل الدخول الآمن","Continuer vers la connexion sécurisée"),()->open("/account?auth=signin#signin"),PAPER,GREEN));
        }
        if(points){
            JSONArray rewards=memberData.optJSONArray("rewards");if(rewards!=null&&rewards.length()>0){space(body,20);body.addView(text(t("Reward options","خيارات المكافآت","Options de récompense"),18,INK,true));space(body,9);
                for(int i=0;i<rewards.length();i++){JSONObject reward=rewards.optJSONObject(i);if(reward==null)continue;
                    String label=reward.optString("points")+" "+t("points","نقطة","points"),value="$"+reward.optString("value");accountRow(body,label,value,()->open("/account#points"));}
            }
            space(body,12);accountRow(body,t("How Mouneh Points work","كيف تعمل نقاط المونة","Fonctionnement des points"),"",()->open("/terms#terms-rewards"));
        }else if(!memberStatus.equals("loading")){
            space(body,17);accountRow(body,t("Privacy & account deletion","الخصوصية وحذف الحساب","Confidentialité et suppression"),"",()->open("/account-deletion"));
            accountRow(body,t("Contact support","اتصل بالدعم","Contacter l’assistance"),"",()->open("/contact"));
        }
        if(signed){space(body,12);body.addView(button(t("Refresh account","تحديث الحساب","Actualiser le compte"),this::refreshMember,PAPER,GREEN));}
    }
    private void accountRow(LinearLayout body,String title,String value,Runnable action){
        LinearLayout row=row();pad(row,14,12,14,12);TextView label=text(title,15,INK,true);row.addView(label,new LayoutParams(0,-2,1));if(!value.isEmpty()){TextView v=text(value,15,GREEN,true);pad(v,8,0,8,0);row.addView(v);}
        TextView arrow=text(lang.equals("ar")?"‹":"›",23,GREEN,true);row.addView(arrow);click(row,title,action,PAPER,14);body.addView(row,new LayoutParams(-1,dp(57)));space(body,7);
    }
    private void catalogue(){
        LinearLayout controls=col();pad(controls,13,10,13,6);main.addView(controls,new LayoutParams(-1,-2));
        TextView heading=text(tab.equals("search")?t("Search","بحث","Recherche"):t("Shop","المتجر","Boutique"),22,INK,true);controls.addView(heading);space(controls,8);
        LinearLayout searchbar=row();searchbar.setBackground(shape(PAPER,14,LINE));pad(searchbar,12,0,5,0);searchbar.addView(new LineIcon(getContext(),"search",MUTED),new LayoutParams(dp(21),dp(21)));
        EditText field=new EditText(getContext());field.setSingleLine();field.setTextSize(14);field.setTextColor(INK);field.setHintTextColor(MUTED);field.setHint(t("Find a product","ابحث عن منتج","Rechercher un produit"));pad(field,8,4,2,4);field.setBackgroundColor(Color.TRANSPARENT);field.setText(query);searchbar.addView(field,new LayoutParams(0,dp(43),1));
        TextView clear=text("×",20,MUTED,true);clear.setGravity(Gravity.CENTER);click(clear,t("Clear search","مسح البحث","Effacer"),()->field.setText(""),PAPER,10);searchbar.addView(clear,new LayoutParams(dp(35),dp(39)));controls.addView(searchbar,new LayoutParams(-1,dp(45)));space(controls,8);
        LinearLayout filters=row();TextView cat=button(selectedCategory.isEmpty()?t("All categories","كل الفئات","Toutes les catégories"):categoryName(selectedCategory),()->{},PAPER,GREEN);
        cat.setTextSize(13);cat.setGravity(Gravity.CENTER);cat.setMinHeight(dp(34));cat.setOnClickListener(v->{PopupMenu menu=new PopupMenu(getContext(),cat);menu.getMenu().add(0,0,0,t("All categories","كل الفئات","Toutes les catégories"));for(int i=0;i<categories.size();i++)menu.getMenu().add(0,i+1,i+1,categoryName(categories.get(i)));menu.setOnMenuItemClickListener(item->{selectedCategory=item.getItemId()==0?"":categories.get(item.getItemId()-1);cat.setText(selectedCategory.isEmpty()?t("All categories","كل الفئات","Toutes les catégories"):categoryName(selectedCategory));lastIndex=0;lastTop=0;applyFilter();list.setSelection(0);return true;});menu.show();});
        filters.addView(cat,new LayoutParams(-2,dp(38)));resultLabel=text("",12,MUTED,false);resultLabel.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);pad(resultLabel,8,0,0,0);filters.addView(resultLabel,new LayoutParams(0,dp(38),1));controls.addView(filters,new LayoutParams(-1,dp(39)));space(controls,5);
        list=new GridView(getContext());list.setNumColumns(2);list.setHorizontalSpacing(dp(9));list.setVerticalSpacing(dp(9));list.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);pad(list,13,0,13,12);list.setClipToPadding(false);list.setVerticalScrollBarEnabled(false);list.setSelector(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        adapter=new ProductAdapter();list.setAdapter(adapter);list.setOnItemClickListener((a,v,pos,id)->{hideKeyboard();openProduct(filtered.get(pos));});main.addView(list,new LayoutParams(-1,0,1));
        applyFilter();if(lastIndex>0)list.setSelectionFromTop(lastIndex,lastTop);
        field.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int st,int c,int a){}public void onTextChanged(CharSequence s,int st,int before,int count){query=s.toString();lastIndex=0;lastTop=0;applyFilter();list.setSelection(0);}public void afterTextChanged(Editable e){}});
    }
    private static String normalize(String s){
        return Normalizer.normalize(s==null?"":s,Normalizer.Form.NFKD).replaceAll("\\p{M}+","").replaceAll("[أإآ]","ا").replaceAll("ى","ي").replace("ة","ه").toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+"," ").trim();
    }
    private void applyFilter(){
        if(adapter==null)return;String[] terms=normalize(query).split(" ");filtered.clear();
        for(Product p:products){if(!selectedCategory.isEmpty()&&!selectedCategory.equals(p.category))continue;String hay=p.search+" "+normalize(categoryName(p.category));boolean match=true;for(String term:terms)if(!hay.contains(term)){match=false;break;}if(match)filtered.add(p);}
        filtered.sort((a,b)->{int c=Integer.compare(rank(a.category),rank(b.category));return c!=0?c:a.name(lang).compareToIgnoreCase(b.name(lang));});adapter.notifyDataSetChanged();resultLabel.setText(filtered.isEmpty()?t("No matches","لا توجد نتائج","Aucun résultat"):(filtered.size()+" "+t("products","منتج","produits")));
    }
    private LinearLayout productRow(Product p){
        LinearLayout l=row();pad(l,10,9,10,9);l.setBackground(shape(PAPER,14,0));ImageView picture=image("thumbs/"+p.id+".webp",ImageView.ScaleType.FIT_CENTER);l.addView(picture,new LayoutParams(dp(66),dp(66)));
        LinearLayout info=col();info.setGravity(Gravity.CENTER_VERTICAL);pad(info,12,0,8,0);TextView name=text(p.name(lang),15,INK,true);name.setMaxLines(2);info.addView(name,new LayoutParams(-1,-2));space(info,5);info.addView(text(categoryName(p.category),12,MUTED,false));l.addView(info,new LayoutParams(0,-1,1));
        TextView arrow=text(lang.equals("ar")?"‹":"›",24,GREEN,true);arrow.setGravity(Gravity.CENTER);l.addView(arrow,new LayoutParams(dp(24),-1));return l;
    }
    private int rank(String c){int i=Arrays.asList("Olive Oil","Honey","Mouneh","Spices","Olives","Pickles","Sweets + Candy").indexOf(c);return i<0?10:i;}
    private String productPrice(Product p){if(liveCatalogue&&p.price!=null){String value=String.format(Locale.US,"$%.2f",p.price[0]);return p.price[1]>p.price[0]?t("From ","من ","Dès ")+value:value;}if(liveCatalogue&&!p.availability.isEmpty()&&!p.availability.equals("in_stock"))return t("Check availability","تحقّق من التوفّر","Vérifier la disponibilité");return t("View product","عرض المنتج","Voir le produit");}
    private LinearLayout gridCard(){LinearLayout card=col();pad(card,9,9,9,9);card.setBackground(shape(PAPER,16,0));ImageView image=image("",ImageView.ScaleType.FIT_CENTER);card.addView(image,new LayoutParams(-1,dp(126)));space(card,7);TextView name=text("",14,INK,true);name.setMaxLines(2);name.setEllipsize(android.text.TextUtils.TruncateAt.END);name.setGravity(Gravity.TOP);card.addView(name,new LayoutParams(-1,dp(36)));LinearLayout actions=row();TextView price=text("",13,GREEN,true);actions.addView(price,new LayoutParams(0,dp(40),1));TextView plus=button("+",()->{},GREEN,0xffffffff);plus.setContentDescription(t("Choose size and add","اختر الحجم وأضف","Choisir un format et ajouter"));actions.addView(plus,new LayoutParams(dp(40),dp(40)));card.addView(actions,new LayoutParams(-1,dp(40)));return card;}
    private final class ProductAdapter extends BaseAdapter{
        public int getCount(){return filtered.size();}public Object getItem(int p){return filtered.get(p);}public long getItemId(int p){return filtered.get(p).id.hashCode();}
        public View getView(int pos,View convert,android.view.ViewGroup parent){
            Product p=filtered.get(pos);
            LinearLayout l=convert instanceof LinearLayout?(LinearLayout)convert:gridCard();
            ImageView picture=(ImageView)l.getChildAt(0);Bitmap thumb=bitmap("thumbs/"+p.id+".webp");
            photos.show(picture,p.id,p.live,thumb,false);
            ((TextView)l.getChildAt(2)).setText(p.name(lang));LinearLayout actions=(LinearLayout)l.getChildAt(3);((TextView)actions.getChildAt(0)).setText(productPrice(p));View plus=actions.getChildAt(1);plus.setContentDescription(t("Choose size for ","اختر الحجم لـ ","Choisir un format pour ")+p.name(lang));plus.setOnClickListener(v->openProduct(p));
            l.setContentDescription(p.name(lang)+" "+productPrice(p));l.setLayoutParams(new AbsListView.LayoutParams(-1,dp(228)));return l;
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
