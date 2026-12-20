package com.zaytwmouneh.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import org.json.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;
import javax.net.ssl.HttpsURLConnection;

/** First-party JSON API only. Tokens and pending checkout are encrypted at rest, never logged. */
final class NativeApi {
    private static final String HOST="mraobsbgrtmgpdjqjrzr.supabase.co";
    private static final String ALIAS="zwm.native.session.v2";
    private final SharedPreferences prefs;
    private final String base,key;
    private JSONObject session;
    NativeApi(Context c)throws Exception {
        prefs=c.getSharedPreferences("native_secure_v2",Context.MODE_PRIVATE);
        JSONObject config;
        try(InputStream in=c.getAssets().open("native/public-cms.json")){config=new JSONObject(NativeCatalogueSync.read(in));}
        base=config.getString("url");key=config.getString("key");
        if(!base.equals("https://"+HOST)||!key.startsWith("sb_publishable_"))throw new IOException("Invalid API configuration");
        session=readSecure("session");
    }
    static JSONObject obj(Object... fields){
        JSONObject result=new JSONObject();
        try{for(int i=0;i<fields.length;i+=2)result.put((String)fields[i],fields[i+1]);}catch(JSONException e){throw new IllegalArgumentException(e);}
        return result;
    }
    private javax.crypto.SecretKey secret()throws Exception{
        KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);
        if(!ks.containsAlias(ALIAS)){
            KeyGenerator g=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
            g.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
            g.generateKey();
        }
        return (javax.crypto.SecretKey)ks.getKey(ALIAS,null);
    }
    synchronized void writeSecure(String name,JSONObject value)throws Exception{
        if(value==null){if(!prefs.edit().remove(name).commit())throw new IOException("Storage unavailable");return;}
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.ENCRYPT_MODE,secret());cipher.updateAAD(name.getBytes(StandardCharsets.UTF_8));
        String encoded=Base64.encodeToString(cipher.getIV(),Base64.NO_WRAP)+"."+Base64.encodeToString(cipher.doFinal(value.toString().getBytes(StandardCharsets.UTF_8)),Base64.NO_WRAP);
        if(!prefs.edit().putString(name,encoded).commit())throw new IOException("Storage unavailable");
    }
    synchronized JSONObject readSecure(String name)throws Exception{
        String saved=prefs.getString(name,null);if(saved==null)return null;
        String[] bits=saved.split("\\.",2);if(bits.length!=2)throw new IOException("Protected storage unavailable");
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.DECRYPT_MODE,secret(),new GCMParameterSpec(128,Base64.decode(bits[0],Base64.NO_WRAP)));cipher.updateAAD(name.getBytes(StandardCharsets.UTF_8));
        return new JSONObject(new String(cipher.doFinal(Base64.decode(bits[1],Base64.NO_WRAP)),StandardCharsets.UTF_8));
    }
    private JSONObject request(String path,String method,JSONObject body,String token)throws Exception{
        URL url=new URL(base+path);if(!HOST.equals(url.getHost())||!"https".equals(url.getProtocol()))throw new IOException("Invalid API host");
        HttpsURLConnection c=(HttpsURLConnection)url.openConnection();
        c.setInstanceFollowRedirects(false);c.setConnectTimeout(10000);c.setReadTimeout(15000);c.setUseCaches(false);
        c.setRequestMethod(method);c.setRequestProperty("apikey",key);c.setRequestProperty("Accept","application/json");
        if(token!=null&&!token.isEmpty())c.setRequestProperty("Authorization","Bearer "+token);
        try{
            if(body!=null){byte[] bytes=body.toString().getBytes(StandardCharsets.UTF_8);c.setDoOutput(true);c.setRequestProperty("Content-Type","application/json");c.setFixedLengthStreamingMode(bytes.length);try(OutputStream out=c.getOutputStream()){out.write(bytes);}}
            int status=c.getResponseCode();
            if(status<200||status>=300)throw new ApiError(status);
            if(status==204)return new JSONObject();
            try(InputStream in=c.getInputStream()){String raw=NativeCatalogueSync.read(in);if(raw.trim().isEmpty()) return new JSONObject(); Object response=new JSONTokener(raw).nextValue(); return response instanceof JSONObject?(JSONObject)response:obj("result",response);}
        }finally{c.disconnect();}
    }
    static final class ApiError extends IOException {final int status;ApiError(int status){super("Request unsuccessful");this.status=status;}}
    synchronized boolean signed(){return session!=null&&!session.optString("access_token").isEmpty();}
    synchronized String userId(){JSONObject user=session==null?null:session.optJSONObject("user");return user==null?"":user.optString("id");}
    synchronized String email(){JSONObject user=session==null?null:session.optJSONObject("user");return user==null?"":user.optString("email");}
    synchronized JSONObject metadata(){JSONObject user=session==null?null:session.optJSONObject("user");JSONObject m=user==null?null:user.optJSONObject("user_metadata");return m==null?new JSONObject():m;}
    private void saveSession(JSONObject result)throws Exception{
        JSONObject value=result.optJSONObject("session");if(value==null)value=result;
        if(value.optString("access_token").isEmpty()||value.optString("refresh_token").isEmpty())throw new IOException("No verified session");
        value.put("expires_at",value.optLong("expires_at",System.currentTimeMillis()/1000+value.optLong("expires_in",3600)));
        writeSecure("session",value);session=value;
    }
    synchronized String token()throws Exception{
        if(!signed())return null;
        if(session.optLong("expires_at",0)<System.currentTimeMillis()/1000+90){
            // Never fall back to guest on a failed refresh of an authenticated session.
            saveSession(request("/auth/v1/token?grant_type=refresh_token","POST",obj("refresh_token",session.getString("refresh_token")),null));
        }
        return session.getString("access_token");
    }
    synchronized android.net.Uri beginGoogle(String redirect)throws Exception{
        if(signed())throw new IOException("Already signed in");
        byte[] random=new byte[48];new java.security.SecureRandom().nextBytes(random);
        String verifier=Base64.encodeToString(random,Base64.URL_SAFE|Base64.NO_WRAP|Base64.NO_PADDING);
        String challenge=Base64.encodeToString(java.security.MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII)),Base64.URL_SAFE|Base64.NO_WRAP|Base64.NO_PADDING);
        writeSecure("google_pkce",obj("verifier",verifier,"created",System.currentTimeMillis(),"redirect",redirect));
        return android.net.Uri.parse(base+"/auth/v1/authorize").buildUpon().appendQueryParameter("provider","google").appendQueryParameter("redirect_to",redirect).appendQueryParameter("code_challenge",challenge).appendQueryParameter("code_challenge_method","S256").build();
    }
    synchronized void finishGoogle(String code,String redirect)throws Exception{
        JSONObject p=readSecure("google_pkce");if(p==null||signed()||!redirect.equals(p.optString("redirect"))||System.currentTimeMillis()-p.optLong("created",0)>600000||code==null||code.isEmpty()||code.length()>2048)throw new IOException("No active sign-in request");
        saveSession(request("/auth/v1/token?grant_type=pkce","POST",obj("auth_code",code,"code_verifier",p.getString("verifier")),null));writeSecure("google_pkce",null);
        try{acceptTerms();}catch(Exception e){signOut();throw e;}
    }
    synchronized void signIn(String email,String password)throws Exception{
        saveSession(request("/auth/v1/token?grant_type=password","POST",obj("email",email,"password",password),null));
    }
    synchronized void signUp(String email,String password,String name,String phone)throws Exception{
        String now=now();
        JSONObject result=request("/auth/v1/signup?redirect_to=https%3A%2F%2Fzaytwmouneh.com%2Faccount%3Fmouneh_auth%3D1","POST",
            obj("email",email,"password",password,"data",obj("full_name",name,"name",name,"phone",phone,"terms_accepted_at",now,"privacy_acknowledged_at",now,"legal_consent_version","2026-10-04")),null);
        if(result.has("access_token")||result.optJSONObject("session")!=null)saveSession(result);
    }
    private static String now(){java.text.SimpleDateFormat f=new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",java.util.Locale.US);f.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));return f.format(new java.util.Date());}
    synchronized void acceptTerms()throws Exception{
        String now=now();request("/auth/v1/user","PUT",obj("data",obj("terms_accepted_at",now,"privacy_acknowledged_at",now,"legal_consent_version","2026-10-04")),token());
    }
    synchronized void recovery(String email)throws Exception{
        request("/auth/v1/recover?redirect_to=https%3A%2F%2Fzaytwmouneh.com%2Faccount%3Fmouneh_auth%3D1","POST",obj("email",email),null);
    }
    synchronized void signOut()throws Exception{
        // Local scope preserves independent website sessions.
        try{if(signed())request("/auth/v1/logout?scope=local","POST",null,token());}finally{writeSecure("session",null);session=null;}
    }
    synchronized JSONObject rpc(String name,String action,JSONObject payload,boolean auth)throws Exception{
        if(!name.matches("mouneh_api|zwm_checkout|mouneh_addresses"))throw new IOException("Invalid endpoint");
        String access=auth?token():null;if(auth&&access==null)throw new IOException("Sign in required");
        return request("/rest/v1/rpc/"+name,"POST",obj("action",action,"p",payload),access);
    }
    synchronized void deleteAccount(String email,String password)throws Exception{
        String owner=userId();if(owner.isEmpty()||!email.equalsIgnoreCase(email()))throw new IOException("Account mismatch");
        signIn(email,password);if(!owner.equals(userId()))throw new IOException("Account mismatch");
        request("/rest/v1/rpc/mouneh_delete_account","POST",obj("confirm_email",email),token());
        writeSecure("session",null);writeSecure("last_receipt",null);session=null;
    }
    synchronized JSONObject wholesale(String method,JSONObject body)throws Exception{
        if(!method.matches("submit_wholesale_enquiry|get_wholesale_enquiry_status|get_my_wholesale_enquiries"))throw new IOException("Invalid endpoint");
        return request("/rest/v1/rpc/"+method,"POST",body,signed()?token():null);
    }
    synchronized JSONObject shipping(String id,JSONObject payload)throws Exception{
        return request("/rest/v1/rpc/zwm_shipping_request","POST",obj("request_id",id,"p",payload),signed()?token():null);
    }
}
