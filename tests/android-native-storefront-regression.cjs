"use strict";
const assert=require("node:assert/strict"),fs=require("node:fs"),path=require("node:path");
const root=path.resolve(__dirname,".."),read=p=>fs.readFileSync(path.join(root,p),"utf8");
const dir="android/app/src/main/java/com/zaytwmouneh/app/";
const activity=read(dir+"NativeShopActivity.java"),ui=read(dir+"NativeStorefront.java"),sync=read(dir+"NativeCatalogueSync.java");
const data=JSON.parse(read("android/app/src/main/assets/native/catalogue.json")),config=JSON.parse(read("android/app/src/main/assets/native/public-cms.json"));
assert(data.items.length>=200);
assert(data.items.every(p=>!Object.hasOwn(p,"price")&&!Object.hasOwn(p,"variants")&&!Object.hasOwn(p,"stock")));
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
assert(ui.includes("productRail")&&ui.includes("filtered.sort(")&&ui.includes('sort.equals("price_desc")')&&ui.includes("refreshCategoryChips"));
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

 
// Keep Home's original oil artwork and sequence while separating its color from the hero.
const home=ui.slice(ui.indexOf("private void home(){"),ui.indexOf("private void bindHomeWallet("));
const oilStart=home.indexOf('product("extra-virgin-olive-oil")'),festiveStart=home.indexOf('selectProducts("festive-gift-box-10"');
assert(oilStart>home.indexOf('pictures={"hero.webp"')&&festiveStart>oilStart);
const oilFeature=home.slice(oilStart,festiveStart);
assert(oilFeature.includes("NativeDesign.HARVEST")&&oilFeature.includes("showProductPhoto(photo,oil.id,oil.live,true)")&&oilFeature.includes("ImageView.ScaleType.CENTER_CROP")&&oilFeature.includes("()->openProduct(oil)"));
const categoryStart=home.indexOf('categoriesRow.setTag("home-categories")');
assert(categoryStart>home.indexOf('pictures={"hero.webp"')&&categoryStart<oilStart);
assert(home.includes('String[] cats={"Olive Oil","Honey","Mouneh","Spices"}')&&home.includes('aisles.setTag("home-category-rail")'));
assert(ui.includes('brandGroup.setTag("side-brand")')&&ui.includes("brandGroup.setGravity(Gravity.START|Gravity.CENTER_VERTICAL)"));
assert(ui.includes("bindHomeWallet(homeWallet)")&&ui.includes("refreshHomeLayout()")&&ui.includes("render(false)")&&ui.includes("target.scrollTo(0,y)")&&ui.includes("int i=homeSlide"));
assert(activity.includes("NativeDesign.edgeToEdge(getWindow())")&&activity.includes("new NativeDesign.EdgeFrame(this)")&&d.includes("getPaddingTop(),insetPaint")&&ui.includes("NativeDesign.roundLogo(getContext())"));
console.log("PASS: original olive oil photograph, separated Home palette, refresh continuity and matched status bar");

// The category illustrations must ship inside the APK, not exist only in a PDF preview.
const artNames=["olive-oil","honey","mouneh","spices","molasses","olives","pickles","herbs","nuts-seeds","dates","carob","distillates-syrups","dried-foods","flour","grains","pulses","soap","sweets-candy","oils","vinegars","condiments"];
for(const name of artNames){
 const bytes=fs.readFileSync(path.join(root,"android/app/src/main/assets/native/category-art/"+name+".webp"));
 assert(bytes.subarray(0,4).toString()==="RIFF"&&bytes.subarray(8,12).toString()==="WEBP",name);
 assert(ui.includes('return "'+name+'"'),name);
}
assert(ui.includes('showEditorial(picture,"category-art/"+art+".webp",fallback)')&&ui.includes('circle.addCircle(')&&ui.includes('this::browseHomeCategories'));
assert(activity.includes("Selected size: ")&&!activity.includes("private String unitPrice("));
assert(activity.includes("confirmCheckout(")&&activity.includes('reviewSection(reviewDetails,')&&activity.includes("rewardTableRow("));
for(const lang of ["en","ar","fr"]){
 const blocks=JSON.parse(read("android/app/src/main/assets/native/docs/terms-"+lang+".json"));
 const rows=blocks.map((b,i)=>[b,i]).filter(([b])=>b.kind==="rowTitle");
 assert(rows.length>=6,lang+" reward ladder");
 for(const [b,i] of rows)assert(blocks[i+1]?.kind==="cell"&&blocks[i+2]?.kind==="cell",lang+" reward row");
}
assert(ui.includes("Nothing saved yet")&&ui.includes("No products found")&&ui.includes("This list is empty"));
assert(activity.includes('receiptAmount(result,"total")')&&activity.includes('receiptAmount(result,"delivery_fee")')&&activity.includes('route="/receipt";renderReceipt(r,pending)'));
console.log("PASS: packaged category artwork, actual pack prices, contextual empty states, structured checkout and website reward ladder");


// Shop chrome remains compact: category selection is in the existing filter sheet,
// not a spare Categories/product-count row.
assert(!ui.includes("categoryButton")&&!ui.includes("resultLabel"));
assert(ui.includes("categoryValues.get(chosenCategory[0])")&&ui.includes("updateShopFilter()"));
const notify=read(dir+"ShopNotification.java"),reminder=read(dir+"PantryReminder.java");
assert(notify.includes("R.drawable.zwm_notification_icon")&&notify.includes("R.drawable.app_icon"));
assert(notify.includes("RingtoneManager.TYPE_NOTIFICATION")&&notify.includes("NotificationManager.IMPORTANCE_DEFAULT"));
assert(notify.includes("if(existing==null)")&&notify.includes("Notification.VISIBILITY_PRIVATE"));
assert(notify.includes("POST_NOTIFICATIONS")&&notify.includes("areNotificationsEnabled()"));
assert(!notify.includes("setBypassDnd")&&!notify.includes("AudioManager"));
assert(activity.includes("ShopNotification.RECEIPTS")&&reminder.includes("ShopNotification.PANTRY")&&ui.includes("ShopNotification.STOCK"));
assert(ui.includes('flags.get("watch-device:"+p.id)')&&activity.includes("notificationPreferences(()->receiptNotification(shipping))"));
assert(fs.existsSync(path.join(root,"android/app/src/main/res/drawable/zwm_notification_icon.xml")));
console.log("PASS: compact shop and opt-in branded notifications, with device-controlled sound and private details");



// Cold launch and category browser: no timed content blocker or bitmap mesh.
const entrance=read(dir+"LaunchEntrance.java");
assert(entrance.includes("setOnExitAnimationListener")&&entrance.includes("EXIT_MS = 160"));
assert(!entrance.includes("BitmapFactory")&&!entrance.includes("drawBitmapMesh")&&!entrance.includes("addView(")&&!entrance.includes("setKeepOnScreenCondition"));
assert(activity.includes("LaunchEntrance.install(")&&!activity.includes("LaunchEntrance.attach(")&&!activity.includes("finishEntrance("));
assert(ui.includes('tab="categories"')&&ui.includes("categoryBrowser()")&&ui.includes('categoryScroll.setTag("all-categories-scroll")'));
assert(ui.includes("openCategoryFromBrowser(name)")&&ui.includes("returnToCategories()")&&ui.includes("restoreVerticalScroll(categoryScroll,categoryScrollY)"));
assert(ui.includes("editorialWorker.execute")&&ui.includes("previousQty[0]==qty")&&d.includes("animationsEnabled(Context c)"));
console.log("PASS: native launch fade, dedicated illustrated categories, back navigation, asynchronous artwork and lightweight action feedback");

// Verify both catalogue builds happen on the worker and are published on the UI queue.
assert(ui.includes("readBundledCatalogue(context.getApplicationContext())")&&ui.includes("buildLiveCatalogue(rows,workerBundle)"));
assert(ui.includes("publishCatalogue(snapshot)")&&ui.includes("editorialWorker.getQueue().clear()"));
assert(ui.includes("categoryTerms.computeIfAbsent")&&ui.includes("Preparing the catalogue"));
console.log("PASS: deferred catalogue loading and cached localized search terms");
