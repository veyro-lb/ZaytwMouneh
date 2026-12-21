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
    private final JSONObject map;
    private final File folder;
    private File previewFile(String address)throws Exception{
        byte[] hash=java.security.MessageDigest.getInstance("SHA-256").digest(address.getBytes("UTF-8"));
        return new File(folder,android.util.Base64.encodeToString(hash,android.util.Base64.NO_WRAP|android.util.Base64.URL_SAFE)+".webp");
    }
    private synchronized void remember(File dest,Bitmap image){
        if(!folder.isDirectory()&&!folder.mkdirs())return;
        File tmp=new File(folder,"writing.tmp");
        try{
            try(FileOutputStream out=new FileOutputStream(tmp)){
                if(!image.compress(Bitmap.CompressFormat.WEBP,93,out))return;
            }
            if(!tmp.renameTo(dest))return;
            File[] entries=folder.listFiles();if(entries==null)return;
            java.util.Arrays.sort(entries,java.util.Comparator.comparingLong(File::lastModified).reversed());
            long total=0;
            for(File file:entries)if((total+=file.length())>24L*1024*1024)file.delete();
        }catch(IOException ignored){}finally{tmp.delete();}
    }
    private final ThreadPoolExecutor tasks=new ThreadPoolExecutor(2,2,0,TimeUnit.MILLISECONDS,new ArrayBlockingQueue<>(32),new ThreadPoolExecutor.DiscardOldestPolicy());
    private final LruCache<String,Bitmap> cache=new LruCache<String,Bitmap>(22*1024*1024){protected int sizeOf(String k,Bitmap b){return b.getByteCount();}};
    NativePhotos(Context context){folder=new File(context.getCacheDir(),"public-product-previews-hd");JSONObject m=new JSONObject();try(InputStream in=context.getAssets().open("native/photo-map.json")){m=new JSONObject(NativeCatalogueSync.read(in));}catch(Exception ignored){}map=m;}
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
    private final java.util.Map<String,Bitmap> labels=new java.util.HashMap<>();
    private Bitmap missing(String language){
        Bitmap existing=labels.get(language);if(existing!=null)return existing;
        Bitmap label=Bitmap.createBitmap(480,480,Bitmap.Config.ARGB_8888);
        Canvas canvas=new Canvas(label);canvas.drawColor(0xfff2f3e9);
        Paint brush=new Paint(Paint.ANTI_ALIAS_FLAG);
        brush.setColor(0xffdfe7cf);canvas.drawCircle(240,192,80,brush);
        brush.setColor(0xff355939);brush.setStrokeWidth(7);brush.setStyle(Paint.Style.STROKE);
        Path leaf=new Path();leaf.moveTo(200,231);leaf.quadTo(196,155,281,150);
        leaf.quadTo(282,233,200,231);leaf.close();canvas.drawPath(leaf,brush);
        canvas.drawLine(195,237,254,178,brush);
        brush.setStyle(Paint.Style.FILL);brush.setTextAlign(Paint.Align.CENTER);brush.setTextSize(30);
        canvas.drawText("ar".equals(language)?"الصورة غير متوفرة":"fr".equals(language)?"Photo indisponible":"Photo unavailable",240,329,brush);
        labels.put(language,label);return label;
    }
    // This item has no verified pack shot. Keep it distinct from photographed products.
    private Bitmap beeBite(String language){
        String key="bee-bite-"+language;
        Bitmap cached=labels.get(key);if(cached!=null)return cached;
        Bitmap tile=Bitmap.createBitmap(480,480,Bitmap.Config.ARGB_8888);
        Canvas canvas=new Canvas(tile);canvas.drawColor(0xfffff2d5);
        Paint ink=new Paint(Paint.ANTI_ALIAS_FLAG);
        ink.setColor(0xffdda23a);
        for(int n=0;n<3;n++){
            float cx=n==0?240:n==1?199:281,cy=n==0?110:181;
            Path cell=new Path();
            for(int j=0;j<6;j++){
                double angle=Math.PI*(j/3.0+.5);
                float x=cx+42*(float)Math.cos(angle),y=cy+42*(float)Math.sin(angle);
                if(j==0)cell.moveTo(x,y);else cell.lineTo(x,y);
            }
            cell.close();canvas.drawPath(cell,ink);
        }
        ink.setTextAlign(Paint.Align.CENTER);ink.setColor(0xff143e2a);
        ink.setTextSize(38);ink.setFakeBoldText(true);
        canvas.drawText("ar".equals(language)?"لقمة النحل":"fr".equals(language)?"Bouchée de l’abeille":"Bee Bite",240,302,ink);
        ink.setFakeBoldText(false);ink.setTextSize(25);
        canvas.drawText("ar".equals(language)?"الصورة غير متوفرة":"fr".equals(language)?"Photo indisponible":"Photo unavailable",240,363,ink);
        labels.put(key,tile);return tile;
    }
    void show(ImageView view,String id,JSONObject product,Bitmap bundled,boolean detail,String language){
        boolean removed=product!=null&&product.optBoolean("photoRemoved");JSONObject image=product==null?null:product.optJSONObject("image");String override=product==null?"":image!=null?image.optString("url"):product.optString("image","");
        if(removed){view.setTag("");view.setImageBitmap(missing(language));return;}
        String url=safe(override);if(url.isEmpty())url=safe(map.optString(id));
        int target=detail?2200:960;String key=url+"#"+target;view.setTag(key);
        if(bundled!=null)view.setImageBitmap(bundled);else view.setImageBitmap("lokmet-el-nahel".equals(id)?beeBite(language):missing(language));
        if(url.isEmpty()||(bundled!=null&&override.isEmpty()&&(!detail||Math.max(bundled.getWidth(),bundled.getHeight())>=target)))return;
        Bitmap cached=cache.get(key);if(cached!=null){view.setImageBitmap(cached);return;}
        final String address=url;
        tasks.execute(()->{
            try{
                File file=detail?null:previewFile(address+"#"+target);
                Bitmap result=null;
                if(file!=null&&file.isFile()&&System.currentTimeMillis()-file.lastModified()<86400000L)
                    result=BitmapFactory.decodeFile(file.getPath());
                boolean fresh=result==null;
                if(fresh)result=download(address,target);
                if(result==null)return;
                Bitmap ready=result;cache.put(key,ready);
                view.post(()->{if(key.equals(view.getTag()))view.setImageBitmap(ready);});
                if(fresh&&file!=null)remember(file,ready);
            }catch(Exception ignored){}
        });
    }
    private Bitmap download(String address,int target)throws Exception{
        HttpsURLConnection c=(HttpsURLConnection)new URL(address).openConnection();c.setInstanceFollowRedirects(false);c.setConnectTimeout(5000);c.setReadTimeout(8000);
        try{if(c.getResponseCode()!=200||c.getContentLengthLong()>12*1024*1024)return null;ByteArrayOutputStream out=new ByteArrayOutputStream();try(InputStream in=c.getInputStream()){byte[] buf=new byte[8192];int n;while((n=in.read(buf))!=-1){if(out.size()+n>12*1024*1024)return null;out.write(buf,0,n);}}byte[] bytes=out.toByteArray();BitmapFactory.Options options=new BitmapFactory.Options();options.inJustDecodeBounds=true;BitmapFactory.decodeByteArray(bytes,0,bytes.length,options);if(options.outWidth<=0||options.outHeight<=0||options.outWidth>10000||options.outHeight>10000)return null;int sample=1;while(Math.max(options.outWidth,options.outHeight)/sample>target*2)sample*=2;options.inJustDecodeBounds=false;options.inSampleSize=sample;options.inPreferredConfig=Bitmap.Config.ARGB_8888;Bitmap decoded=BitmapFactory.decodeByteArray(bytes,0,bytes.length,options);
            if(decoded==null)return null;
            int max=Math.max(decoded.getWidth(),decoded.getHeight());
            if(max<=target)return decoded;
            Bitmap resized=Bitmap.createScaledBitmap(decoded,Math.max(1,Math.round(decoded.getWidth()*(float)target/max)),Math.max(1,Math.round(decoded.getHeight()*(float)target/max)),true);
            if(resized!=decoded)decoded.recycle();
            return resized;
        }finally{c.disconnect();}
    }
}
