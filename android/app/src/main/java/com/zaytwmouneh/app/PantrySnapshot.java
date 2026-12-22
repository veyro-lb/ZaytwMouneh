package com.zaytwmouneh.app;

import android.content.SharedPreferences;
import org.json.*;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Device-local lists are never uploaded without an explicit user action. */
final class PantrySnapshot {
    private PantrySnapshot() {}
    private static final int MAX_LISTS=50, MAX_ITEMS=200, MAX_BYTES=120000;
    private static Set<String> values(SharedPreferences prefs,String key){
        return new TreeSet<>(prefs.getStringSet(key,Collections.emptySet()));
    }
    private static JSONObject meta(SharedPreferences prefs,String name)throws Exception{
        return new JSONObject(prefs.getString("pantry-details:"+name,"{}"));
    }
    private static JSONArray items(SharedPreferences prefs,String name)throws Exception{
        JSONArray rows=new JSONArray();JSONObject details=meta(prefs,name);Set<String> done=values(prefs,"done:"+name);
        for(String kind:new String[]{"product","personal"}){
            String prefix=kind.equals("product")?"list:":"personal:";
            for(String id:values(prefs,prefix+name)){
                String key=prefix+id;JSONObject line=details.optJSONObject(key);
                rows.put(NativeApi.obj("kind",kind,"id",id,"variant",kind.equals("product")&&line!=null?line.optString("variant"):"",
                    "qty",line==null?1:Math.max(1,Math.min(99,line.optInt("qty",1))),"done",done.contains(key)));
            }
        }
        return rows;
    }
    static JSONObject capture(SharedPreferences prefs)throws Exception{
        TreeSet<String> names=new TreeSet<>();
        for(String key:prefs.getAll().keySet())if(key.startsWith("list:"))names.add(key.substring(5));
        JSONArray lists=new JSONArray();
        for(String name:names)lists.put(NativeApi.obj("name",name,"items",items(prefs,name)));
        JSONObject payload=NativeApi.obj("version",1,"lists",lists);
        validate(payload);return payload;
    }
    private static void validate(JSONObject payload)throws Exception{
        if(payload==null||payload.optInt("version")!=1||payload.toString().getBytes(StandardCharsets.UTF_8).length>MAX_BYTES)throw new IOException("Invalid pantry data");
        JSONArray lists=payload.optJSONArray("lists");
        if(lists==null||lists.length()>MAX_LISTS)throw new IOException("Too many lists");
        Set<String> names=new HashSet<>();
        for(int i=0;i<lists.length();i++){
            JSONObject list=lists.getJSONObject(i);String name=list.getString("name");JSONArray rows=list.getJSONArray("items");
            if(name.trim().isEmpty()||!name.equals(name.trim())||name.length()>32||!names.add(name)||rows.length()>MAX_ITEMS)throw new IOException("Invalid list");
            Set<String> ids=new HashSet<>();
            for(int j=0;j<rows.length();j++){
                JSONObject item=rows.getJSONObject(j);String k=item.getString("kind"),id=item.getString("id"),variant=item.getString("variant");
                int qty=item.getInt("qty");
                if(qty<1||qty>99||!(item.get("done") instanceof Boolean)||!ids.add(k+":"+id))throw new IOException("Invalid item");
                if(k.equals("product")){
                    if(!id.matches("[a-z0-9][a-z0-9_-]{0,99}")||!variant.isEmpty()&&!variant.matches("[a-z0-9][a-z0-9_-]{0,99}"))throw new IOException("Invalid product");
                }else if(!k.equals("personal")||id.trim().isEmpty()||!id.equals(id.trim())||id.length()>100||!variant.isEmpty())throw new IOException("Invalid personal item");
            }
        }
    }
    // Compare by normalized item keys and relevant values; array order is not significant.
    private static Map<String,String> canonical(JSONArray rows)throws Exception{
        Map<String,String> result=new TreeMap<>();
        for(int i=0;i<rows.length();i++){
            JSONObject item=rows.getJSONObject(i);
            result.put(item.getString("kind")+":"+item.getString("id"),
                item.getString("variant")+"|"+item.getInt("qty")+"|"+item.getBoolean("done"));
        }return result;
    }
    private static String copyName(String name,int index){
        String suffix=" ("+index+")";
        return name.substring(0,Math.min(name.length(),32-suffix.length())).trim()+suffix;
    }
    // Import without replacing or deleting local lists. Repeated imports of identical copies are idempotent.
    static int importCopies(SharedPreferences prefs,JSONObject payload)throws Exception{
        validate(payload);
        JSONObject current=capture(prefs);
        Map<String,Map<String,String>> existing=new HashMap<>();
        JSONArray local=current.getJSONArray("lists");
        for(int i=0;i<local.length();i++){JSONObject list=local.getJSONObject(i);existing.put(list.getString("name"),canonical(list.getJSONArray("items")));}
        SharedPreferences.Editor edit=prefs.edit();int added=0;
        JSONArray cloud=payload.getJSONArray("lists");
        for(int i=0;i<cloud.length();i++){
            JSONObject list=cloud.getJSONObject(i);String original=list.getString("name"),name=original;
            JSONArray rows=list.getJSONArray("items");Map<String,String> expected=canonical(rows);
            int suffix=2;
            while(existing.containsKey(name)&&!existing.get(name).equals(expected))name=copyName(original,suffix++);
            if(existing.containsKey(name))continue;
            if(existing.size()>=MAX_LISTS)throw new IOException("Too many lists");
            Set<String> products=new HashSet<>(),personal=new HashSet<>(),done=new HashSet<>();JSONObject details=new JSONObject();
            for(int j=0;j<rows.length();j++){
                JSONObject item=rows.getJSONObject(j);String kind=item.getString("kind"),id=item.getString("id");
                boolean product=kind.equals("product");String key=(product?"list:":"personal:")+id;
                (product?products:personal).add(id);if(item.getBoolean("done"))done.add(key);
                details.put(key,NativeApi.obj("qty",item.getInt("qty"),"variant",item.getString("variant")));
            }
            edit.putStringSet("list:"+name,products).putStringSet("personal:"+name,personal).putStringSet("done:"+name,done).putString("pantry-details:"+name,details.toString());
            existing.put(name,expected);added++;
        }
        if(added>0&&!edit.commit())throw new IOException("Storage unavailable");
        return added;
    }
}
