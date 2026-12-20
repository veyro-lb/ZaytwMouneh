package com.zaytwmouneh.app;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.Build;
import java.util.Map;

/** Optional, one-time reminders on this device. No account data or remote push. */
public final class PantryReminder extends BroadcastReceiver {
    private static final String PREFIX="pantry-reminder:";
    private static final String CHANNEL="pantry_reminders";
    private static final String ACTION="com.zaytwmouneh.app.REMIND_PANTRY";
    private static SharedPreferences prefs(Context context){return context.getSharedPreferences("shop_lists",Context.MODE_PRIVATE);}
    private static PendingIntent alarm(Context context,String name){
        Intent intent=new Intent(context,PantryReminder.class).setAction(ACTION)
            .setData(new Uri.Builder().scheme("zwm-pantry").authority("reminder").appendPath(name).build());
        return PendingIntent.getBroadcast(context,0,intent,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
    }
    static long when(Context context,String name){return prefs(context).getLong(PREFIX+name,0);}
    static void schedule(Context context,String name,long time){
        if(time<=0||!prefs(context).contains("list:"+name))return;
        prefs(context).edit().putLong(PREFIX+name,time).apply();
        AlarmManager manager=(AlarmManager)context.getSystemService(Context.ALARM_SERVICE);
        if(manager!=null)manager.set(AlarmManager.RTC_WAKEUP,Math.max(System.currentTimeMillis()+1000,time),alarm(context,name));
    }
    static void cancel(Context context,String name){
        prefs(context).edit().remove(PREFIX+name).apply();
        AlarmManager manager=(AlarmManager)context.getSystemService(Context.ALARM_SERVICE);
        if(manager!=null)manager.cancel(alarm(context,name));
        NotificationManager notifications=(NotificationManager)context.getSystemService(Context.NOTIFICATION_SERVICE);
        if(notifications!=null)notifications.cancel(name,51);
    }
    static void rename(Context context,String previous,String next){
        long time=when(context,previous);cancel(context,previous);
        if(time>0)schedule(context,next,time);
    }
    private static String tr(String lang,String en,String ar,String fr){return "ar".equals(lang)?ar:"fr".equals(lang)?fr:en;}
    @Override public void onReceive(Context context,Intent intent){
        if(Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())){
            for(Map.Entry<String,?> entry:prefs(context).getAll().entrySet()){
                if(entry.getKey().startsWith(PREFIX)&&entry.getValue() instanceof Long){
                    String name=entry.getKey().substring(PREFIX.length());
                    schedule(context,name,(Long)entry.getValue());
                }
            }
            return;
        }
        if(!ACTION.equals(intent.getAction())||intent.getData()==null)return;
        String name=intent.getData().getLastPathSegment();
        if(name==null||!prefs(context).contains("list:"+name))return;
        long time=when(context,name);
        if(time==0||time>System.currentTimeMillis())return;
        NotificationManager manager=(NotificationManager)context.getSystemService(Context.NOTIFICATION_SERVICE);
        if(manager==null||!manager.areNotificationsEnabled()||
            Build.VERSION.SDK_INT>=33&&context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED)return;
        SharedPreferences settings=context.getSharedPreferences("NativeShopActivity",Context.MODE_PRIVATE);
        String lang=settings.getString("app_language",java.util.Locale.getDefault().getLanguage());
        String title=tr(lang,"Pantry reminder","تذكير المونة","Rappel du garde-manger");
        if(Build.VERSION.SDK_INT>=26){
            manager.createNotificationChannel(new NotificationChannel(CHANNEL,title,NotificationManager.IMPORTANCE_DEFAULT));
            NotificationChannel channel=manager.getNotificationChannel(CHANNEL);
            if(channel!=null&&channel.getImportance()==NotificationManager.IMPORTANCE_NONE)return;
        }
        Intent launch=new Intent(context,NativeShopActivity.class).setData(intent.getData())
            .putExtra("pantry_list",name).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent open=PendingIntent.getActivity(context,0,launch,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder builder=Build.VERSION.SDK_INT>=26?new Notification.Builder(context,CHANNEL):new Notification.Builder(context);
        try{
            manager.notify(name,51,builder.setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle(title)
                .setContentText(tr(lang,"Time to check what you need.","حان وقت مراجعة احتياجاتك.","Il est temps de revoir vos besoins."))
                .setVisibility(Notification.VISIBILITY_PRIVATE).setContentIntent(open).setAutoCancel(true).build());
            prefs(context).edit().remove(PREFIX+name).apply();
        }catch(SecurityException ignored){}
    }
}
