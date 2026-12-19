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

/** Lightweight Android-native browsing; purchasing stays on the verified existing store. */
final class NativeStorefront extends LinearLayout {
    interface Host {
        void openRoute(String route);
        void chooseLanguage();
    }
    private static final int GREEN=0xff12452b, CREAM=0xfff8f5ed, PAPER=0xfffffdf7, INK=0xff24372a, MUTED=0xff647167, GOLD=0xffecc253, LINE=0xffe5e5da;
    private final Host host;
    private final ArrayList<Product> products=new ArrayList<>(), filtered=new ArrayList<>();
    private final ArrayList<String> categories=new ArrayList<>();
    private final JSONObject frenchCategories;
    private final LruCache<String,Bitmap> images=new LruCache<String,Bitmap>(5*1024*1024){
        @Override protected int sizeOf(String key,Bitmap value){return value.getByteCount();}
    };
    private String lang, tab="home", selectedCategory="", query="";
    private LinearLayout main, header, nav;
    private ListView list;
    private ProductAdapter adapter;
    private TextView resultLabel;
    private boolean changing;
    private int lastIndex, lastTop;

    private static final class Product {
        final String id, category, en, ar, fr, search;
        Product(JSONObject p) {
            id=p.optString("id"); category=p.optString("category"); en=p.optString("en");
            ar=p.optString("ar",en); fr=p.optString("fr",en);
            search=normalize(en+" "+ar+" "+fr+" "+id+" "+category+" "+p.optJSONArray("aliases"));
        }
        String name(String l){return l.equals("ar")&&!ar.isEmpty()?ar:l.equals("fr")&&!fr.isEmpty()?fr:en;}
    }
    NativeStorefront(Context context,Host controller,String language) {
        super(context);host=controller;lang=language;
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
    private Product product(String id){for(Product p:products)if(p.id.equals(id))return p;return null;}
    private void openProduct(Product p){saveList();host.openRoute("/product/"+p.id);}
    private void saveList(){if(list!=null){lastIndex=list.getFirstVisiblePosition();View v=list.getChildAt(0);lastTop=v==null?0:v.getTop();}}
    boolean isHome(){return tab.equals("home");}
    void setLanguage(String language){if(lang.equals(language))return;saveList();lang=language;render();}
    void showHome(){tab="home";selectedCategory="";query="";lastIndex=0;lastTop=0;render();}
    void showCatalogue(String category){tab="shop";selectedCategory=category;query="";lastIndex=0;lastTop=0;render();}
    void showSearch(){tab="search";selectedCategory="";query="";lastIndex=0;lastTop=0;render();}
    private void hideKeyboard(){View focus=findFocus();if(focus!=null){((InputMethodManager)getContext().getSystemService(Context.INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(focus.getWindowToken(),0);focus.clearFocus();}}
    private void open(String route){hideKeyboard();saveList();host.openRoute(route);}
    private void render(){
        hideKeyboard();removeAllViews();list=null;adapter=null;
        setLayoutDirection(lang.equals("ar")?View.LAYOUT_DIRECTION_RTL:View.LAYOUT_DIRECTION_LTR);
        header=row();pad(header,16,8,16,8);header.setBackgroundColor(PAPER);
        ImageView logo=new ImageView(getContext());logo.setImageResource(R.drawable.app_icon);logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        header.addView(logo,new LayoutParams(dp(43),dp(43)));
        TextView brand=text(t("Zayt w Mouneh","زيت ومونة","Zayt w Mouneh"),18,GREEN,true);pad(brand,7,0,4,0);brand.setMaxLines(1);
        header.addView(brand,new LayoutParams(0,dp(44),1));
        TextView language=button(lang.toUpperCase(Locale.ROOT),host::chooseLanguage,CREAM,GREEN);header.addView(language,new LayoutParams(dp(48),dp(44)));
        LinearLayout bag=row();bag.setGravity(Gravity.CENTER);bag.addView(new LineIcon(getContext(),"bag",GREEN),new LayoutParams(dp(24),dp(24)));
        click(bag,t("Basket","السلة","Panier"),()->open("/checkout"),CREAM,14);
        LayoutParams bagParams=new LayoutParams(dp(46),dp(44));bagParams.setMarginStart(dp(8));header.addView(bag,bagParams);
        addView(header,new LayoutParams(-1,dp(62)));
        main=col();main.setBackgroundColor(CREAM);addView(main,new LayoutParams(-1,0,1));
        if(isHome())home();else catalogue();
        nav=row();nav.setBackgroundColor(PAPER);pad(nav,3,5,3,4);
        tab("home",t("Home","الرئيسية","Accueil"),this::showHome);
        tab("shop",t("Shop","المتجر","Boutique"),()->showCatalogue(""));
        tab("search",t("Search","بحث","Recherche"),this::showSearch);
        tab("points",t("Points","النقاط","Points"),()->open("/account#points"));
        tab("account",t("Account","حسابي","Compte"),()->open("/account"));
        addView(nav,new LayoutParams(-1,dp(64)));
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
        ImageView real=image("hero.webp",ImageView.ScaleType.CENTER_CROP);hero.addView(real,new LayoutParams(-1,dp(150)));
        LinearLayout hc=col();pad(hc,18,17,18,17);
        TextView headline=text(t("From the Lebanese village to your table","من الضيعة اللبنانية إلى مائدتكم","Du village libanais à votre table"),25,0xfffff9e9,true);
        hc.addView(headline,new LayoutParams(-1,-2));space(hc,7);
        TextView sub=text(t("Authentic mouneh, made with care.","مونة بلدية محضّرة بكل عناية.","Une mouneh authentique, préparée avec soin."),14,0xffe1e5c9,false);hc.addView(sub,new LayoutParams(-1,-2));space(hc,14);
        hc.addView(button(t("Shop the pantry","تسوّق المونة","Découvrir la boutique"),()->showCatalogue(""),GOLD,GREEN),new LayoutParams(-1,dp(47)));
        hero.addView(hc,new LayoutParams(-1,-2));body.addView(hero,new LayoutParams(-1,-2));space(body,23);
        body.addView(text(t("Shop by category","تسوّق حسب الفئة","Acheter par catégorie"),20,INK,true));space(body,12);
        LinearLayout a=row(),b=row();category(a,"Olive Oil","extra-virgin-olive-oil");category(a,"Honey","oak-honey");category(b,"Mouneh","zaatar-baladi-extra");category(b,"Spices","bhar-dajaj");
        body.addView(a,new LayoutParams(-1,dp(99)));space(body,9);body.addView(b,new LayoutParams(-1,dp(99)));space(body,22);
        body.addView(text(t("Pantry favourites","من مفضلّات المونة","Les favoris de la mouneh"),20,INK,true));space(body,10);
        for(String id:new String[]{"extra-virgin-olive-oil","oak-honey","makdous-el-beqaa-seda","zaatar-baladi-extra"}){
            Product p=product(id);if(p==null)continue;LinearLayout tile=productRow(p);click(tile,p.name(lang),()->openProduct(p),PAPER,14);body.addView(tile,new LayoutParams(-1,dp(84)));space(body,7);
        }
        body.addView(button(t("Explore all products","عرض كل المنتجات","Voir tous les produits"),()->showCatalogue(""),GREEN,0xffffffff),new LayoutParams(-1,dp(48)));space(body,14);
        TextView help=text(t("View current prices and availability when you open a product.","اطّلع على السعر والتوفّر الحاليين عند فتح المنتج.","Consultez les prix et la disponibilité en ouvrant un produit."),12,MUTED,false);help.setGravity(Gravity.CENTER);body.addView(help);
    }
    private void category(LinearLayout row,String category,String id){
        LinearLayout tile=row();pad(tile,10,10,10,10);ImageView picture=image("thumbs/"+id+".webp",ImageView.ScaleType.FIT_CENTER);tile.addView(picture,new LayoutParams(dp(59),dp(68)));
        LinearLayout content=col();content.setGravity(Gravity.CENTER_VERTICAL);pad(content,8,0,0,0);
        content.addView(text(categoryName(category),15,GREEN,true));content.addView(text(t("Explore","اكتشف","Découvrir"),11,MUTED,false));tile.addView(content,new LayoutParams(0,-1,1));
        click(tile,categoryName(category),()->showCatalogue(category),PAPER,14);LayoutParams p=new LayoutParams(0,-1,1);p.setMarginEnd(dp(row.getChildCount()==0?9:0));row.addView(tile,p);
    }
    private String categoryName(String c){
        if(lang.equals("fr"))return frenchCategories.optString(c,c);
        if(!lang.equals("ar"))return c;
        switch(c){
            case "Olive Oil":return "زيت الزيتون";case "Honey":return "عسل";case "Mouneh":return "مونة";case "Spices":return "بهارات";case "Condiments":return "توابل وإضافات";case "Dates":return "تمور";case "Debsy Carob":return "دبسي خروب";case "Distillates + Syrups":return "مقطّرات وشراب";case "Dried Foods":return "أطعمة مجففة";case "Flour":return "طحين";case "Grains":return "حبوب";case "Herbs":return "أعشاب";case "Molasses":return "دبس";case "Nuts + Seeds":return "مكسرات وبذور";case "Oils":return "زيوت";case "Olives":return "زيتون";case "Pickles":return "كبيس";case "Pulses":return "بقوليات";case "Soap":return "صابون";case "Sweets + Candy":return "حلويات";case "Vinegars":return "خل";default:return c;
        }
    }
    private void catalogue(){
        LinearLayout controls=col();pad(controls,16,10,16,6);main.addView(controls,new LayoutParams(-1,-2));
        controls.addView(text(tab.equals("search")?t("Search the pantry","ابحث في المونة","Rechercher"):t("Shop the pantry","تسوّق المونة","La boutique"),24,INK,true));space(controls,10);
        EditText field=new EditText(getContext());field.setSingleLine();field.setTextSize(15);field.setTextColor(INK);field.setHintTextColor(MUTED);field.setHint(t("Search products","ابحث عن المنتجات","Rechercher des produits"));pad(field,14,8,14,8);field.setBackground(shape(PAPER,14,LINE));field.setText(query);controls.addView(field,new LayoutParams(-1,dp(48)));space(controls,7);
        Spinner spinner=new Spinner(getContext());ArrayList<String> options=new ArrayList<>();options.add(t("All categories","كل الفئات","Toutes les catégories"));for(String c:categories)options.add(categoryName(c));
        ArrayAdapter<String> optionsAdapter=new ArrayAdapter<>(getContext(),android.R.layout.simple_spinner_dropdown_item,options);spinner.setAdapter(optionsAdapter);spinner.setBackground(shape(PAPER,12,LINE));pad(spinner,8,0,8,0);
        controls.addView(spinner,new LayoutParams(-1,dp(46)));changing=true;spinner.setSelection(Math.max(0,categories.indexOf(selectedCategory)+1),false);changing=false;
        resultLabel=text("",12,MUTED,false);pad(resultLabel,2,8,2,4);controls.addView(resultLabel);
        list=new ListView(getContext());list.setDividerHeight(dp(6));list.setDivider(new android.graphics.drawable.ColorDrawable(CREAM));list.setDividerHeight(dp(6));pad(list,16,0,16,8);list.setClipToPadding(false);list.setVerticalScrollBarEnabled(false);
        adapter=new ProductAdapter();list.setAdapter(adapter);list.setOnItemClickListener((a,v,pos,id)->{hideKeyboard();openProduct(filtered.get(pos));});main.addView(list,new LayoutParams(-1,0,1));
        TextView full=button(t("Open full online shop","افتح المتجر الكامل","Ouvrir la boutique complète"),()->open("/shop"),PAPER,GREEN);LayoutParams fp=new LayoutParams(-1,dp(44));fp.setMargins(dp(16),0,dp(16),dp(6));main.addView(full,fp);
        applyFilter();if(lastIndex>0)list.setSelectionFromTop(lastIndex,lastTop);
        field.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int st,int c,int a){}public void onTextChanged(CharSequence s,int st,int before,int count){query=s.toString();lastIndex=0;lastTop=0;applyFilter();list.setSelection(0);}public void afterTextChanged(Editable e){}});
        spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){public void onNothingSelected(AdapterView<?> p){}public void onItemSelected(AdapterView<?> parent,View v,int pos,long id){String next=pos==0?"":categories.get(pos-1);if(!changing&&!next.equals(selectedCategory)){selectedCategory=next;lastIndex=0;lastTop=0;applyFilter();list.setSelection(0);}}});
    }
    private static String normalize(String s){
        return Normalizer.normalize(s==null?"":s,Normalizer.Form.NFKD).replaceAll("\\p{M}+","").replaceAll("[أإآ]","ا").replaceAll("ى","ي").replace("ة","ه").toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+"," ").trim();
    }
    private void applyFilter(){
        if(adapter==null)return;String[] terms=normalize(query).split(" ");filtered.clear();
        for(Product p:products){if(!selectedCategory.isEmpty()&&!selectedCategory.equals(p.category))continue;String hay=p.search+" "+normalize(categoryName(p.category));boolean match=true;for(String term:terms)if(!hay.contains(term)){match=false;break;}if(match)filtered.add(p);}
        adapter.notifyDataSetChanged();resultLabel.setText(filtered.isEmpty()?t("No matches. Try another search or open the full shop.","لا توجد نتائج. جرّب بحثاً آخر أو افتح المتجر الكامل.","Aucun résultat. Essayez une autre recherche ou ouvrez la boutique."):(filtered.size()+" "+t("products · open for live price","منتج · افتح لعرض السعر الحالي","produits · ouvrir pour le prix actuel")));
    }
    private LinearLayout productRow(Product p){
        LinearLayout l=row();pad(l,10,9,10,9);l.setBackground(shape(PAPER,14,0));ImageView picture=image("thumbs/"+p.id+".webp",ImageView.ScaleType.FIT_CENTER);l.addView(picture,new LayoutParams(dp(66),dp(66)));
        LinearLayout info=col();info.setGravity(Gravity.CENTER_VERTICAL);pad(info,12,0,8,0);TextView name=text(p.name(lang),15,INK,true);name.setMaxLines(2);info.addView(name,new LayoutParams(-1,-2));space(info,5);info.addView(text(categoryName(p.category),12,MUTED,false));l.addView(info,new LayoutParams(0,-1,1));
        TextView arrow=text(lang.equals("ar")?"‹":"›",24,GREEN,true);arrow.setGravity(Gravity.CENTER);l.addView(arrow,new LayoutParams(dp(24),-1));return l;
    }
    private final class ProductAdapter extends BaseAdapter{
        public int getCount(){return filtered.size();}public Object getItem(int p){return filtered.get(p);}public long getItemId(int p){return filtered.get(p).id.hashCode();}
        public View getView(int pos,View convert,android.view.ViewGroup parent){
            Product p=filtered.get(pos);
            LinearLayout l=convert instanceof LinearLayout?(LinearLayout)convert:productRow(p);
            ImageView picture=(ImageView)l.getChildAt(0);picture.setImageBitmap(bitmap("thumbs/"+p.id+".webp"));
            LinearLayout info=(LinearLayout)l.getChildAt(1);((TextView)info.getChildAt(0)).setText(p.name(lang));((TextView)info.getChildAt(2)).setText(categoryName(p.category));
            l.setContentDescription(p.name(lang)+" "+categoryName(p.category));l.setLayoutParams(new AbsListView.LayoutParams(-1,dp(86)));return l;
        }
    }
    private static final class LineIcon extends View{
        final String type;final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
        LineIcon(Context c,String type,int color){super(c);this.type=type;pen.setColor(color);pen.setStyle(Paint.Style.STROKE);pen.setStrokeWidth(1.8f);pen.setStrokeCap(Paint.Cap.ROUND);pen.setStrokeJoin(Paint.Join.ROUND);}
        @Override protected void onDraw(Canvas c){super.onDraw(c);c.save();c.scale(getWidth()/24f,getHeight()/24f);
            Path p=new Path();
            switch(type){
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
