package com.zaytwmouneh.app;

import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.media.AudioAttributes;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;

/** Local, opt-in device alerts. Use standard Android chrome and preserve OS channel preferences. */
final class ShopNotification {
    private ShopNotification() {}
    static final String RECEIPTS="order_receipts", PANTRY="pantry_reminders", STOCK="stock_watch";
    static boolean allowed(Context context){
        if(Build.VERSION.SDK_INT>=33&&context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)return false;
        NotificationManager manager=(NotificationManager)context.getSystemService(Context.NOTIFICATION_SERVICE);
        return manager!=null&&manager.areNotificationsEnabled();
    }
    static String tr(String lang,String en,String ar,String fr){return "ar".equals(lang)?ar:"fr".equals(lang)?fr:en;}
    private static String channelName(String id,String lang){
        if(PANTRY.equals(id))return tr(lang,"Pantry reminders","تذكيرات المونة","Rappels du garde-manger");
        if(STOCK.equals(id))return tr(lang,"Watched products","المنتجات المتابَعة","Produits suivis");
        return tr(lang,"Order confirmations","تأكيد الطلبات","Confirmations de commande");
    }
    private static String channelDescription(String id,String lang){
        if(PANTRY.equals(id))return tr(lang,"Reminders you schedule for your own lists.","التذكيرات التي تحددها لقوائمك.","Rappels programmés pour vos listes.");
        if(STOCK.equals(id))return tr(lang,"Requested alerts when the app checks stock.","تنبيهات طلبتها عند تحقق التطبيق من المخزون.","Alertes demandées lors de la vérification du stock.");
        return tr(lang,"Receipts for successful order or shipping requests on this device.","إشعارات استلام الطلبات وطلبات الشحن من هذا الجهاز.","Confirmations des commandes ou demandes envoyées depuis cet appareil.");
    }
    static PendingIntent open(Context c,String route,String key){
        Intent intent=new Intent(c,NativeShopActivity.class).setData(new Uri.Builder().scheme("zwm-notification").authority("open").appendPath(key).build())
            .putExtra("notification_route",route).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return PendingIntent.getActivity(c,0,intent,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
    }
    static boolean post(Context c,String channel,String lang,String tag,int id,String title,String message,String action,PendingIntent open){
        if(!allowed(c))return false;
        NotificationManager manager=(NotificationManager)c.getSystemService(Context.NOTIFICATION_SERVICE);
        try{
            if(Build.VERSION.SDK_INT>=26){
                NotificationChannel existing=manager.getNotificationChannel(channel);
                if(existing==null){
                    NotificationChannel created=new NotificationChannel(channel,channelName(channel,lang),NotificationManager.IMPORTANCE_DEFAULT);
                    created.setDescription(channelDescription(channel,lang));
                    created.setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION),new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
                    manager.createNotificationChannel(created);
                }else{
                    // Localize the channel label without changing customer-selected sound or importance.
                    existing.setName(channelName(channel,lang));existing.setDescription(channelDescription(channel,lang));
                    manager.createNotificationChannel(existing);
                }
                NotificationChannel current=manager.getNotificationChannel(channel);
                if(current!=null&&current.getImportance()==NotificationManager.IMPORTANCE_NONE)return false;
            }
            Notification.Builder b=Build.VERSION.SDK_INT>=26?new Notification.Builder(c,channel):new Notification.Builder(c);
            Bitmap logo=BitmapFactory.decodeResource(c.getResources(),R.drawable.app_icon);
            if(logo!=null){
                Bitmap large=logo.getWidth()>128||logo.getHeight()>128?Bitmap.createScaledBitmap(logo,128,128,true):logo;
                b.setLargeIcon(large);
            }
            Notification.Builder publicNotice=Build.VERSION.SDK_INT>=26?new Notification.Builder(c,channel):new Notification.Builder(c);
            Notification redacted=publicNotice.setSmallIcon(R.drawable.zwm_notification_icon)
                .setContentTitle(tr(lang,"Zayt w Mouneh","زيت ومونة","Zayt w Mouneh"))
                .setContentText(tr(lang,"You have a new update.","لديك تحديث جديد.","Vous avez une nouvelle notification.")).build();
            b.setSmallIcon(R.drawable.zwm_notification_icon).setColor(NativeDesign.GREEN)
                .setContentTitle(title).setContentText(message)
                .setStyle(new Notification.BigTextStyle().bigText(message))
                .setCategory(PANTRY.equals(channel)?Notification.CATEGORY_REMINDER:Notification.CATEGORY_STATUS)
                .setVisibility(Notification.VISIBILITY_PRIVATE).setPublicVersion(redacted)
                .setContentIntent(open).setAutoCancel(true)
                .addAction(new Notification.Action.Builder(null,action,open).build());
            // On Android 8+ the customer controls sound and importance in the notification channel.
            // On older Android versions use the system sound; never override DND or silent mode.
            if(Build.VERSION.SDK_INT<26)b.setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)).setPriority(Notification.PRIORITY_DEFAULT);
            manager.notify(tag,id,b.build());return true;
        }catch(SecurityException | IllegalArgumentException e){return false;}
    }
}
