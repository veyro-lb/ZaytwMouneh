"use strict";
const assert=require("node:assert/strict"),fs=require("node:fs"),path=require("node:path");
const root=path.resolve(__dirname,".."),read=p=>fs.readFileSync(path.join(root,p),"utf8");
const dir="android/app/src/main/java/com/zaytwmouneh/app/";
const activity=read(dir+"NativeShopActivity.java"),ui=read(dir+"NativeStorefront.java"),sync=read(dir+"NativeCatalogueSync.java");
const data=JSON.parse(read("android/app/src/main/assets/native/catalogue.json")),config=JSON.parse(read("android/app/src/main/assets/native/public-cms.json"));
assert(data.items.length>=200);
assert(data.items.every(p=>!Object.hasOwn(p,"price")&&!Object.hasOwn(p,"variants")&&!Object.hasOwn(p,"stock")));
const barcodeRows=data.items.flatMap(p=>(p.barcodeVariants||[]).map(v=>({product:p.id,...v})));
assert(barcodeRows.length>=480,"offline barcode coverage");
assert(barcodeRows.every(v=>/^\d{8,18}$/.test(v.barcode)&&v.id&&Object.keys(v).length===3),"offline barcode mappings only, no stock or prices");
assert.equal(new Set(barcodeRows.map(v=>v.barcode)).size,barcodeRows.length,"unique barcode identities");
assert.deepEqual(barcodeRows.find(v=>v.barcode==="52111004836497"),{product:"extra-virgin-olive-oil",id:"extra-virgin-olive-oil-4-l",barcode:"52111004836497"});
assert(config.key.startsWith("sb_publishable_")&&/^https:\/\/[a-z0-9]+\.supabase\.co$/.test(config.url));
assert(ui.includes("new ListView")&&ui.includes("gridCard()")&&ui.includes("columns()")&&ui.includes("showNavigationMenu")&&!ui.includes("Open full online shop"));
assert(ui.includes("showMember(true)")&&ui.includes("showMember(false)")&&ui.includes("if(liveCatalogue&&p.price!=null)"));
assert(sync.includes('setRequestMethod("GET")')&&sync.includes("setInstanceFollowRedirects(false)")&&sync.includes("extractProducts"));
assert(!sync.includes("evaluateJavascript")&&!sync.includes("Authorization")&&!sync.includes("access_token"));
assert(activity.includes("currentCatalogue(true)")&&activity.includes("c!=l.lastCents")&&activity.includes("renderProduct")&&activity.includes("renderBasket"));
const codes=activity.match(/countryCodes=\("([^"]+)"\)/)[1].split(" ");
for(const blocked of ["AX","IL","LB"])assert(!codes.includes(blocked));
assert(codes.includes("FR")&&codes.includes("US")&&codes.includes("AE"));
assert(JSON.parse(read("android/app/src/main/assets/native/recipes.json")).length>=25);
assert(Object.keys(JSON.parse(read("android/app/src/main/assets/native/photo-map.json"))).length>=200);
for(const lang of ["en","ar","fr"])for(const doc of ["terms","privacy","account-deletion"])assert(read("android/app/src/main/assets/native/docs/"+doc+"-"+lang+".txt").length>500);
console.log("PASS: live catalogue and variants, saved native basket, country restrictions, source-based recipes and legal content");

const d=read(dir+"NativeDesign.java");
assert(ui.includes("productRail")&&ui.includes("sortProducts")&&ui.includes("refreshCategoryChips"));
assert(ui.includes("new android.app.Dialog")&&ui.includes("NativeDesign.CartButton"));
assert(activity.includes("NativeDesign.CartButton")&&activity.includes("renderDocumentBlocks")&&activity.includes("editorialHeader"));
assert(activity.includes("renderBasket(new LinkedHashMap<>(catalogue),false)"));
assert(d.includes("/system/fonts/")&&d.includes("RippleDrawable")&&d.includes("CartButton"));
const story=JSON.parse(read("android/app/src/main/assets/native/story.json"));
for(const lang of ["en","ar","fr"]){
 assert(story[lang].title.length>8&&story[lang].paragraphs.length>=4);
 for(const slug of ["terms","privacy","account-deletion"]){
  const blocks=JSON.parse(read("android/app/src/main/assets/native/docs/"+slug+"-"+lang+".json"));
  assert(blocks.some(x=>x.kind==="title")&&blocks.every(x=>typeof x.text==="string"&&x.text.trim().length>0));
  assert(blocks.map(x=>x.text).join(" ").length>500);
 }
}
for(const img of ["hero.webp","story-shop.webp","story-shelves.webp","story-olives.webp","gift-hero.webp","recipe-hero.webp"]){
 assert(fs.existsSync(path.join(root,"android/app/src/main/assets/native/"+img)),img);
}
console.log("PASS: shared native brand controls, image-led story, semantic legal pages, categories, sorting and offline-safe cart");
