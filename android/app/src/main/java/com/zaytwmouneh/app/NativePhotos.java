package com.zaytwmouneh.app;
import android.content.Context;
import android.graphics.*;
import android.util.LruCache;
import android.widget.ImageView;
import org.json.*;
import java.io.*;
import java.net.*;
import javax.net.ssl.HttpsURLConnection;
import java.util.concurrent.*;

final class NativePhotos {
    private final JSONObject map; private final Context context;
    private final ThreadPoolExecutor tasks=new ThreadPoolExecutor(2,2,0,TimeUnit.MILLISECONDS,new ArrayBlockingQueue<>(32),new ThreadPoolExecutor.DiscardOldestPolicy());
    private final LruCache<String,Bitmap> cache=new LruCache<String,Bitmap>(20*1024*1024){protected int sizeOf(String k,Bitmap b){return b.getByteCount();}};
    NativePhotos(Context context){this.context=context.getApplicationContext();JSONObject m=new JSONObject();try(InputStream in=context.getAssets().open("native/photo-map.json")){m=new JSONObject(NativeCatalogueSync.read(in));}catch(Exception ignored){}map=m;}
    void close(){tasks.shutdownNow();cache.evictAll();}
    static String safe(String raw){
        if(raw==null||raw.isEmpty())return "";
        try{
            if(!raw.startsWith("https://")){if(raw.startsWith("//")||raw.contains(":")||raw.contains("\\")||raw.contains(".."))return "";raw="https://zaytwmouneh.com/"+(raw.startsWith("/")?raw.substring(1):raw);}
            URL u=new URL(raw);if(!"https".equals(u.getProtocol())||u.getUserInfo()!=null||u.getPort()!=-1||u.getRef()!=null)return "";
            String host=u.getHost(),path=u.getPath();
            if("zaytwmouneh.com".equals(host)&&path.startsWith("/assets/"))return raw;
            if("mraobsbgrtmgpdjqjrzr.supabase.co".equals(host)&&path.startsWith("/storage/v1/object/public/"))return raw;
            if("debsy.shop".equals(host)&&path.startsWith("/api/media/debsy/"))return raw;
        }catch(Exception ignored){}return "";
    }
    void show(ImageView view,String id,JSONObject product,Bitmap bundled,boolean detail){
        boolean removed=product!=null&&product.optBoolean("photoRemoved");JSONObject image=product==null?null:product.optJSONObject("image");String override=product==null?"":image!=null?image.optString("url"):product.optString("image","");
        if(removed){view.setTag("");view.setImageResource(R.drawable.app_icon);return;}
        String url=safe(override);if(url.isEmpty())url=safe(map.optString(id));
        int target=detail?1280:600;String key=id+"#"+url+"#"+target,localKey="asset:"+id;view.setTag(key);
        Bitmap local=cache.get(localKey),remote=cache.get(key);
        if(remote!=null){view.setImageBitmap(remote);return;}
        if(local!=null)view.setImageBitmap(local);else view.setImageResource(R.drawable.app_icon);
        if(local!=null&&!detail&&override.isEmpty())return;
        if(tasks.isShutdown())return;final String address=url;final boolean preferRemote=detail||!override.isEmpty();
        tasks.execute(()->{try{
            Bitmap b=cache.get(localKey);
            if(b==null&&NativeCatalogueSync.validId(id)){try(InputStream in=context.getAssets().open("native/thumbs/"+id+".webp")){b=BitmapFactory.decodeStream(in);if(b!=null)cache.put(localKey,b);}catch(IOException ignored){}}
            if(b!=null){final Bitmap ready=b;view.post(()->{if(key.equals(view.getTag()))view.setImageBitmap(ready);});}
            if(!address.isEmpty()&&(preferRemote||b==null)){Bitmap high=download(address,target);if(high!=null){cache.put(key,high);view.post(()->{if(key.equals(view.getTag()))view.setImageBitmap(high);});}}
        }catch(Exception ignored){}});
    }
    private Bitmap download(String address,int target)throws Exception{
        HttpsURLConnection c=(HttpsURLConnection)new URL(address).openConnection();c.setInstanceFollowRedirects(false);c.setConnectTimeout(5000);c.setReadTimeout(8000);
        try{if(c.getResponseCode()!=200||c.getContentLengthLong()>10*1024*1024)return null;ByteArrayOutputStream out=new ByteArrayOutputStream();try(InputStream in=c.getInputStream()){byte[] buf=new byte[8192];int n;while((n=in.read(buf))!=-1){if(out.size()+n>10*1024*1024)return null;out.write(buf,0,n);}}byte[] bytes=out.toByteArray();BitmapFactory.Options options=new BitmapFactory.Options();options.inJustDecodeBounds=true;BitmapFactory.decodeByteArray(bytes,0,bytes.length,options);if(options.outWidth<=0||options.outHeight<=0||options.outWidth>10000||options.outHeight>10000)return null;int sample=1;while(Math.max(options.outWidth,options.outHeight)/sample>target*1.5)sample*=2;options.inJustDecodeBounds=false;options.inSampleSize=sample;options.inPreferredConfig=Bitmap.Config.ARGB_8888;return BitmapFactory.decodeByteArray(bytes,0,bytes.length,options);
        }finally{c.disconnect();}
    }
}
