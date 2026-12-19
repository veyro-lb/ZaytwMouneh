"use strict";
const assert=require("node:assert/strict"),fs=require("node:fs"),path=require("node:path"),vm=require("node:vm");
const root=path.resolve(__dirname,".."),read=p=>fs.readFileSync(path.join(root,p),"utf8");
(async()=>{
 const manifest=JSON.parse(read("public/site-manifest.webmanifest"));
 assert.equal(manifest.id,"/account","preserve existing app identity");
 assert.equal(manifest.start_url,"/account");
 assert.equal(manifest.scope,"/");
 assert.equal(manifest.display,"standalone");
 for(const icon of manifest.icons)assert(fs.existsSync(path.join(root,"public",icon.src)));
 assert(manifest.icons.some(i=>i.sizes==="192x192"));
 assert(manifest.icons.some(i=>i.purpose==="maskable"));
 for(const page of ["index","shop","account"]){
   const html=read("public/"+page+".html");
   assert(html.includes('rel="manifest"')&&html.includes("/site-manifest.webmanifest?v=20261219-app1"));
   assert(html.includes("/pwa-register.js?v=20261219-app1"));
 }
 const listeners={},deleted=[],cached={offline:true};
 let fetchFails=false,fetchCalls=0;
 const context={self:{location:{origin:"https://zaytwmouneh.com"},addEventListener:(name,fn)=>listeners[name]=fn,clients:{claim:async()=>{}},skipWaiting(){}},URL,Response,Request,
   fetch:async()=>{fetchCalls++;if(fetchFails)throw Error("offline");return {ok:true,clone(){return this}}},
   caches:{keys:async()=>["other-application-cache","zwm-owner-shell-v31-orderworkspace","zwm-owner-shell-v32-customer-pwa"],delete:async k=>deleted.push(k),open:async()=>({match:async()=>cached,put:async()=>{},addAll:async()=>{}}),match:async()=>cached}};
 vm.runInNewContext(read("public/admin-sw.js"),context);
 assert(listeners.push&&listeners.notificationclick,"retain push handlers");
 let activation;listeners.activate({waitUntil:p=>activation=p});await activation;
 assert.deepEqual(deleted,["zwm-owner-shell-v31-orderworkspace"]);
 function route(p,method="GET",mode="navigate"){let result=null;listeners.fetch({request:{url:new URL(p,"https://zaytwmouneh.com").href,method,mode},respondWith:p=>result=p});return result}
 for(const p of ["/","/ar","/fr/","/shop","/ar/shop","/fr/catalogue","/product/zaatar","/ar/product/zaatar"]){assert(await route(p),"public navigation handled: "+p)}
 fetchFails=true;assert.equal(await route("/shop"),cached,"offline recovery");
 for(const p of ["/checkout","/ar/checkout","/fr/checkout","/account","/order","/account-deletion","/rest/v1/orders","/auth/v1/token","/storage/v1/object","https://example.org/shop"]){assert.equal(route(p),null,"private or other request bypassed: "+p)}
 assert.equal(route("/shop","POST"),null);
 assert.equal(route("/assets/photo.webp","GET","cors"),null);
 const redirects=read("public/_redirects"),del=read("public/account-deletion.html");
 for(const lang of ["en","ar","fr"]){assert(del.includes('id="delete-'+lang+'"'));assert(del.includes("https://wa.me/96181581230?text="))}
 for(const p of ["/account-deletion","/ar/account-deletion","/fr/account-deletion"])assert(redirects.includes(p+" /account-deletion.html 200"));
 assert(read("public/account.js").includes("Request account deletion"));
 assert(read("public/privacy.html").includes('href="/account-deletion"'));
 assert(read("android/app/build.gradle").includes("targetSdk 36"));
 console.log("PASS: shared manifest, offline routes, no transaction caching, push handlers, safe cache cleanup, account deletion pathways and target API");
})().catch(e=>{console.error(e);process.exitCode=1});
