package com.zaytwmouneh.app;
import android.content.Context;
import org.json.*;
import java.io.*;
import java.net.URL;
import javax.net.ssl.HttpsURLConnection;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Read-only, unauthenticated catalogue refresh using the store's existing public CMS contract. */
final class NativeCatalogueSync {
    private static final String DOMAIN="https://zaytwmouneh.com";
    private static final int MAX_BYTES=5*1024*1024;
    private NativeCatalogueSync(){}
    static String read(InputStream in)throws IOException{
        ByteArrayOutputStream result=new ByteArrayOutputStream();byte[] buf=new byte[8192];int n;
        while((n=in.read(buf))!=-1){if(result.size()+n>MAX_BYTES)throw new IOException("Catalogue too large");result.write(buf,0,n);}
        return new String(result.toByteArray(),StandardCharsets.UTF_8);
    }
    private static String get(String address,String key)throws Exception{
        try{return readPublic(address,key);}
        catch(IOException first){
            if(Thread.currentThread().isInterrupted())throw first;
            Thread.sleep(800);
            return readPublic(address,key);
        }
    }
    private static String readPublic(String address,String key)throws Exception{
        URL url=new URL(address);if(!"https".equals(url.getProtocol()))throw new IOException("HTTPS required");
        HttpsURLConnection c=(HttpsURLConnection)url.openConnection();
        c.setInstanceFollowRedirects(false);c.setConnectTimeout(6500);c.setReadTimeout(8000);c.setUseCaches(false);
        c.setRequestMethod("GET");c.setRequestProperty("Cache-Control","no-cache");c.setRequestProperty("Accept","application/json, text/javascript, */*");
        if(key!=null)c.setRequestProperty("apikey",key);
        try{if(c.getResponseCode()!=200)throw new IOException("Catalogue response "+c.getResponseCode());try(InputStream in=c.getInputStream()){return read(in);}}
        finally{c.disconnect();}
    }
    /** Only parse the literal product array; never execute downloaded JavaScript. */
    static JSONArray extractProducts(String src)throws JSONException{
        int marker=src.indexOf("const PRODUCTS_DATA"),start=marker<0?-1:src.indexOf('[',marker);
        if(start<0)throw new JSONException("Missing product array");
        int depth=0;boolean quoted=false,escaped=false;
        for(int i=start;i<src.length();i++){
            char ch=src.charAt(i);
            if(quoted){if(escaped)escaped=false;else if(ch=='\\')escaped=true;else if(ch=='"')quoted=false;continue;}
            if(ch=='"'){quoted=true;continue;}
            if(ch=='[')depth++;else if(ch==']'&&--depth==0)return new JSONArray(src.substring(start,i+1));
        }
        throw new JSONException("Unclosed product array");
    }
    static Map<String,JSONObject> refresh(Context context)throws Exception{
        JSONObject config;try(InputStream in=context.getAssets().open("native/public-cms.json")){config=new JSONObject(read(in));}
        String base=config.getString("url"),key=config.getString("key");
        if(!base.matches("https://[a-z0-9]+\\.supabase\\.co")||!key.startsWith("sb_publishable_"))throw new IOException("Public configuration unavailable");
        String query="/rest/v1/product_overrides?select=product_id,action,payload,updated_at&order=updated_at.desc";
        // Both source and overrides must be available before any prices are marked current.
        JSONArray products=extractProducts(get(DOMAIN+"/products-data.js",null));
        JSONArray overrides=new JSONArray(get(base+query,key));
        if(products.length()<100||overrides.length()>=1000)throw new IOException("Incomplete catalogue");
        LinkedHashMap<String,JSONObject> live=new LinkedHashMap<>();
        for(int i=0;i<products.length();i++){JSONObject p=products.getJSONObject(i);String id=p.optString("id");if(validId(id))live.put(id,p);}
        // Match the website before applying newer CMS rows. Never override renamed items.
        try(InputStream in=context.getAssets().open("native/display-labels.json")){
            JSONObject labels=new JSONObject(read(in));
            for(JSONObject product:live.values()){
                JSONObject entry=labels.optJSONObject(product.optString("id"));if(entry==null)continue;
                for(String name:new String[]{"nameEn","nameAr","nameFr"}){
                    JSONArray pair=entry.optJSONArray(name);
                    if(pair!=null&&product.optString(name,"").equals(pair.optString(0)))product.put(name,pair.getString(1));
                }
            }
        }
        for(String[] ids:new String[][]{{"barly-flour","barley-flour"},{"bezer-el-kettan","bezer-al-ketan"}}){
            JSONObject source=live.get(ids[0]),target=live.get(ids[1]);
            if(source==null||target==null)continue;
            JSONArray primary=target.getJSONArray("variants"),other=source.getJSONArray("variants");
            HashSet<String> known=new HashSet<>();
            for(int k=0;k<primary.length();k++)known.add(primary.getJSONObject(k).getString("id"));
            for(int k=0;k<other.length();k++){
                JSONObject variant=other.getJSONObject(k);
                if(known.add(variant.getString("id")))primary.put(variant);
            }
            live.remove(ids[0]);
        }
        if(live.containsKey("secar-nabat"))live.remove("sekar-nabet");
        HashSet<String> seen=new HashSet<>();
        for(int i=0;i<overrides.length();i++){
            JSONObject row=overrides.optJSONObject(i);if(row==null)continue;String id=row.optString("product_id");
            if(!validId(id)||!seen.add(id))continue;
            JSONObject payload=row.optJSONObject("payload");if(payload==null)payload=new JSONObject();
            String status=payload.optString("status",row.optString("action").equals("hide")?"hidden":"live");
            if(payload.optBoolean("deleted")||status.equals("hidden")||status.equals("draft")){live.remove(id);continue;}
            JSONObject p=live.get(id);if(p==null){p=new JSONObject();p.put("addedAt",payload.optString("addedAt",""));}
            for(String name:new String[]{"nameEn","nameAr","nameFr","descriptionEn","descriptionAr","descriptionFr","category","original","variants","availability","image","photoRemoved","ingredientsEn","ingredientsAr","ingredientsFr","storageEn","storageAr","storageFr","searchAliases"})if(payload.has(name))p.put(name,payload.get(name));
            p.put("id",id);live.put(id,p);
        }
        return live;
    }
    static boolean validId(String id){return id!=null&&id.matches("[a-z0-9][a-z0-9_-]{0,99}");}
    static double[] price(JSONObject p){
        if(p==null||!"in_stock".equals(p.optString("availability","in_stock")))return null;
        JSONArray variants=p.optJSONArray("variants");if(variants==null)return null;
        double min=Double.POSITIVE_INFINITY,max=0;
        for(int i=0;i<variants.length();i++){JSONObject v=variants.optJSONObject(i);if(v==null||v.optBoolean("quoteOnly")||v.isNull("price"))continue;
            double n=v.optDouble("price",Double.NaN);if(Double.isFinite(n)&&n>0&&n<100000){min=Math.min(min,n);max=Math.max(max,n);}}
        return Double.isFinite(min)?new double[]{min,max}:null;
    }
}
