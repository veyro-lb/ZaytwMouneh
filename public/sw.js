// Cache only public offline fallback assets; never cache customer or commerce responses.
const CACHE='zwm-offline-v1';
const ASSETS=['/pwa-offline.html','/pwa-offline-retry.js'];
self.addEventListener('install',event=>event.waitUntil(caches.open(CACHE).then(cache=>cache.addAll(ASSETS))));
self.addEventListener('activate',event=>event.waitUntil(caches.keys().then(keys=>Promise.all(keys.filter(key=>key.startsWith('zwm-offline-')&&key!==CACHE).map(key=>caches.delete(key))))));
self.addEventListener('fetch',event=>{
 const req=event.request,url=new URL(req.url);
 if(req.method!=='GET'||url.origin!==self.location.origin)return;
 if(ASSETS.includes(url.pathname)&&!url.search){event.respondWith(caches.open(CACHE).then(cache=>cache.match(req)).then(hit=>hit||fetch(req)));return;}
 if(req.mode!=='navigate')return;
 event.respondWith(fetch(req).catch(async()=>{const cache=await caches.open(CACHE);return await cache.match('/pwa-offline.html')||Response.error();}));
});