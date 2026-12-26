"use strict";
// Build offline read-only discovery data from the same trusted catalogue as the shop.
// Do not bundle prices, stock claims, orders, tokens or credentials.
const fs=require("node:fs"),path=require("node:path"),vm=require("node:vm");
const root=path.resolve(__dirname,".."),pub=path.join(root,"public");
const out=path.join(__dirname,"app/src/main/assets/native");
fs.mkdirSync(out,{recursive:true});
const context=vm.createContext({window:{}},{codeGeneration:{strings:false,wasm:false}});
const read=name=>fs.readFileSync(path.join(pub,name),"utf8");
vm.runInContext(read("products-data.js")+"\n;window.__items=PRODUCTS_DATA;",context,{timeout:4000});
vm.runInContext(read("product-photos.js"),context,{timeout:4000});
const french=read("fr-runtime-v1.js");
const marker=french.indexOf("function dynamicFr(");
if(marker<0)throw Error("French catalogue translator not found");
vm.runInContext(french.slice(0,marker)+"\nwindow.__nativeProductFr=productFr;window.__nativeCategoryFr=CATEGORY_FR;})();",context,{timeout:4000});
const configSource=read("admin-config.js");
const configEnd=configSource.indexOf("\n(function");
if(configEnd<0)throw Error("Public CMS configuration contract missing");
vm.runInContext(configSource.slice(0,configEnd),context,{timeout:2000});
const publicConfig=context.window.ZWM_CMS_CONFIG;
if(!/^https:\/\/[a-z0-9]+\.supabase\.co$/.test(publicConfig?.supabaseUrl||"")||!/^sb_publishable_/.test(publicConfig?.supabasePublishableKey||"")||publicConfig?.tables?.products!=="product_overrides")throw Error("Expected public catalogue configuration");
fs.writeFileSync(path.join(out,"public-cms.json"),JSON.stringify({url:publicConfig.supabaseUrl,key:publicConfig.supabasePublishableKey}));
const w=context.window,clean=v=>String(v??"").replace(/[\u202A-\u202E\u2066-\u2069]/g,"").trim();
const items=w.__items.map(p=>{
  const id=clean(p.id);
  if(!/^[a-z0-9][a-z0-9_-]{0,99}$/.test(id))throw Error("Invalid product ID");
  const photo=w.ZWM_PRODUCT_PHOTOS.sourceFor(id)?.url||"";
  const candidate=photo.split("?")[0].replace(/^\//,"");
  // External supplier artwork is not downloaded. Product remains browsable with a neutral placeholder.
  const asset=candidate.startsWith("assets/")&&!candidate.includes("..")&&!candidate.includes(":")?candidate:"";
  return {id,category:clean(p.category),en:clean(p.nameEn),ar:clean(p.nameAr),fr:clean(p.nameFr||w.__nativeProductFr(p.nameEn)||p.nameEn),aliases:[clean(p.original),...(p.searchAliases||[]).map(clean),...(p.variants||[]).map(v=>clean(v.barcode))].filter(Boolean),barcodeVariants:(p.variants||[]).filter(v=>/^\d{8,18}$/.test(clean(v.barcode))).map(v=>({id:clean(v.id),barcode:clean(v.barcode)})),asset};
});
if(items.length<200||new Set(items.map(p=>p.id)).size!==items.length)throw Error("Catalogue incomplete or duplicate IDs");
const categories=Object.fromEntries([...new Set(items.map(p=>p.category))].map(c=>[c,w.__nativeCategoryFr[c]||c]));
fs.writeFileSync(path.join(out,"catalogue.json"),JSON.stringify({items,categories}));
console.log("Prepared "+items.length+" offline discovery entries; no prices or stock bundled.");

const raw=JSON.parse(read("products-data.js").split("const PRODUCTS_DATA=")[1].split("];")[0]+"]");
const originals=new Map(raw.map(p=>[p.id,p]));
const labels={};
for(const item of items){
 const source=originals.get(item.id);
 if(!source)continue;
 const entry={};
 for(const [lang,key] of [["en","nameEn"],["ar","nameAr"],["fr","nameFr"]]){
   if(item[lang]&&item[lang]!==source[key])entry[key]=[source[key]||"",item[lang]];
 }
 if(Object.keys(entry).length)labels[item.id]=entry;
}
fs.writeFileSync(path.join(out,"display-labels.json"),JSON.stringify(labels));

const shots={};
for(const p of w.__items){
 for(const v of p.variants||[]){
   const file=w.ZWM_PRODUCT_PHOTOS.sourceFor(p.id,v.id)?.url?.split("?")[0];
   if(!file?.startsWith("/assets/harvest-2026/"))continue;
   if(!/^[a-z0-9_-]+$/.test(v.id)||file.includes(".."))throw Error("Unsafe photo path");
   shots[v.id]=file.slice(1);
 }
}
fs.writeFileSync(path.join(out,"size-photos.json"),JSON.stringify(shots));
