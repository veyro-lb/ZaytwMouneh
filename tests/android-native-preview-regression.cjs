"use strict";
const assert=require("node:assert/strict"),fs=require("node:fs"),path=require("node:path");
const root=path.resolve(__dirname,".."),read=p=>fs.readFileSync(path.join(root,p),"utf8");
const dir="android/app/src/main/java/com/zaytwmouneh/app/";
const manifest=read("android/app/src/main/AndroidManifest.xml"),gradle=read("android/app/build.gradle"),activity=read(dir+"NativeShopActivity.java"),api=read(dir+"NativeApi.java"),photo=read(dir+"NativePhotos.java");
assert.match(manifest,/android:name="\.NativeShopActivity"/);
assert.match(manifest,/android:usesCleartextTraffic="false"/);
assert.match(manifest,/android:allowBackup="false"/);
assert(!manifest.includes("TrustedWebActivity")&&!gradle.includes("androidbrowserhelper"));
for(const f of fs.readdirSync(path.join(root,dir)).filter(x=>x.endsWith(".java"))){
 const source=read(dir+f);assert(!/import android\.webkit|new WebView\s*\(|\.loadUrl\s*\(|evaluateJavascript|addJavascriptInterface/.test(source),f);
}
assert(api.includes("AndroidKeyStore")&&api.includes("AES/GCM/NoPadding")&&api.includes("setInstanceFollowRedirects(false)"));
assert(api.includes('sb_publishable_')&&api.includes("logout?scope=local")&&!api.includes("service_role"));
assert(api.includes("grant_type=refresh_token")&&api.includes("grant_type=password"));
assert(activity.includes('readSecure("pending_order")')&&activity.includes('writeSecure("pending_order",pending)')&&activity.includes('"request_id",id'));
assert(activity.includes('rpc("zwm_checkout","submit"')&&activity.includes('confirmCheckout(foreign?')&&activity.includes('()->submitPending(pending,false)'));
assert(activity.includes("if(submitting)return")&&activity.includes("legalAvailable()"));
assert(activity.includes("rpc(\"mouneh_api\",\"dashboard\"")&&activity.includes("deleteAccount(e,password)"));
assert(photo.includes("setInstanceFollowRedirects(false)")&&photo.includes("inJustDecodeBounds")&&photo.includes("getContentLengthLong()>12*1024*1024")&&photo.includes("out.size()+n>12*1024*1024")&&photo.includes("options.outWidth>10000")&&photo.includes("options.outHeight>10000")&&!photo.includes("Authorization"));
console.log("PASS: native-only launcher, HTTPS, protected credentials, explicit checkout confirmation, duplicate-request recovery and bounded photo fetching");

