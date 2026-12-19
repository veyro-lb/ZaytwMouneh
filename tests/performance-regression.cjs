const fs=require("fs");const path=require("path");
const root=path.join(__dirname,"..");
const read=p=>fs.readFileSync(path.join(root,p),"utf8");
const publicDir=path.join(root,"public");
const htmls=fs.readdirSync(publicDir).filter(n=>n.endsWith(".html"));
for(const name of htmls){
  const html=read("public/"+name);
  if(/<script\b[^>]*src=["'][^"']*fr-runtime-v1\.js/i.test(html))throw new Error(name+" directly loads the heavy French runtime");
  // The HTML-only bilingual product index has no client localization/runtime dependency.
  // It must contain real product links and must not load the heavy French translator.
  const htmlOnlyDirectories=new Set(["catalogue.html","olive-oil.html","zaatar.html","honey.html","mouneh.html","spices.html","pickles.html","olives.html"]);
  if(htmlOnlyDirectories.has(name)){
    if(!html.includes('lang="ar"')||!html.includes('hreflang="fr-LB"')||!html.includes('href="/product/'))throw new Error(name+" lost its localized product links");
    continue;
  }
  // Offline recovery and deletion are standalone, already translated pages.
  // They must not depend on a network-loaded translation runtime.
  if(name==="pwa-offline.html"||name==="account-deletion.html"){
    for(const locale of ["en","ar","fr"])if(!html.includes('lang="'+locale+'"'))throw new Error(name+" missing "+locale);
    const localizer=name==="pwa-offline.html"?read("public/pwa-offline-retry.js"):html;
    if(!localizer.includes("zwm-locale-v3")||!localizer.includes("document.documentElement.dir"))throw new Error(name+" missing independent locale recovery");
    if(html.includes("locale-loader-v1.js")||html.includes("site-runtime-v9.js"))throw new Error(name+" must stay lightweight");
    continue;
  }
  if(!html.includes("locale-loader-v1.js"))throw new Error(name+" is missing the lightweight locale loader");
}
const loader=read("public/locale-loader-v1.js");
if(!loader.includes('if(initial!=="fr")return'))throw new Error("French runtime is not conditionally loaded");
if(!loader.includes("zwm-fr-loading"))throw new Error("French early-paint guard is missing");
const site=read("public/site-runtime-v9.js");
if(!site.includes('script[data-mouneh-rewards],script[src*="mouneh-rewards-v8.js"]'))throw new Error("Rewards duplicate-load guard is missing");
const app=read("public/app.js");
if(app.includes('preload=activeNow?"auto"')||app.includes('preload=index===0?"auto"'))throw new Error("Hero video code still forces preload auto");
if(!app.includes("navigator.connection&&navigator.connection.saveData"))throw new Error("Save-Data media guard is missing");
if((app.match(/\$\$\("\[data-scene\] video"\)\.forEach\(v=>v\.pause\(\)\);/g)||[]).length<2)throw new Error("Scene video pause handlers must use the multi-element selector");
const photoMarkup=app.slice(app.indexOf("function productPhotoMarkup("),app.indexOf("function renderStaticProductPhotos("));
if(!/product-photo-original[^>]*width=/.test(photoMarkup)||!photoMarkup.includes('height="${source.height}"')||!photoMarkup.includes('loading="${loading}"')||!photoMarkup.includes('?"eager":"lazy"')||!photoMarkup.includes('decoding="async"'))throw new Error("Product-card image safeguards regressed");
const premium=read("public/premium-v2.js");
const schedulerStart=premium.indexOf("var languageRefreshTimer=null;");
const schedulerEnd=premium.indexOf("}).observe(document.documentElement,{attributes:true,attributeFilter:[\"lang\",\"dir\"]});",schedulerStart);
if(schedulerStart<0||schedulerEnd<0)throw new Error("Language refresh coalescing is missing");
const scheduler=premium.slice(schedulerStart,schedulerEnd)+"}).observe(document.documentElement,{attributes:true,attributeFilter:[\"lang\",\"dir\"]});";
const assert=require("node:assert/strict");
let callback,refreshCount=0,tasks=[];
const document={documentElement:{}};
class Observer{constructor(cb){callback=cb}observe(){}}
new Function("MutationObserver","document","setTimeout","refreshLanguage",scheduler)(Observer,document,fn=>{tasks.push(fn);return tasks.length},()=>refreshCount++);
callback([{attributeName:"lang"}]);callback([{attributeName:"dir"}]);callback([{attributeName:"class"}]);
assert.equal(tasks.length,1,"Multiple locale mutations must share one refresh");
tasks.shift()();assert.equal(refreshCount,1);
callback([{attributeName:"lang"}]);assert.equal(tasks.length,1,"A subsequent locale change must still refresh");
tasks.shift()();assert.equal(refreshCount,2);

if(!app.includes("activeNow&&heroVisible&&!document.hidden&&video.readyState===0"))throw new Error("Offscreen video must not force load");
console.log("performance regression checks passed");
