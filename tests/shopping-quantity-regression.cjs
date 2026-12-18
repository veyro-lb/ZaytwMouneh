const {JSDOM}=require("jsdom");
const fs=require("node:fs");
const assert=require("node:assert/strict");
const read=p=>fs.readFileSync("public/"+p,"utf8");
const wait=ms=>new Promise(r=>setTimeout(r,ms));

function mediaMatches(query,width){
  const max=query.match(/max-width:\s*(\d+)px/); if(max&&width>+max[1])return false;
  const min=query.match(/min-width:\s*(\d+)px/); if(min&&width<+min[1])return false;
  return true;
}
function setup(width,locale){
  let html=read("shop.html").replace(/<script\b[^>]*>[\s\S]*?<\/script>/gi,"");
  const dom=new JSDOM(html,{url:"https://store.example/shop",runScripts:"outside-only",pretendToBeVisual:true});
  const w=dom.window,d=w.document;
  const observers=[];const NativeObserver=w.MutationObserver;
  w.MutationObserver=class extends NativeObserver {constructor(callback){super(callback);observers.push(this)}};
  Object.defineProperty(w,"innerWidth",{configurable:true,value:width});
  Object.defineProperty(w,"innerHeight",{configurable:true,value:800});
  w.requestAnimationFrame=fn=>w.setTimeout(()=>fn(Date.now()),0);
  w.cancelAnimationFrame=id=>w.clearTimeout(id);
  w.matchMedia=q=>({matches:mediaMatches(q,width),media:q,addEventListener(){},removeEventListener(){},addListener(){},removeListener(){}});
  w.IntersectionObserver=class{constructor(cb){this.cb=cb}observe(el){this.cb([{target:el,isIntersecting:true}],this)}unobserve(){}disconnect(){}};
  w.ResizeObserver=class{observe(){}unobserve(){}disconnect(){}};
  w.HTMLElement.prototype.scrollIntoView=function(){};
  if(w.HTMLMediaElement){w.HTMLMediaElement.prototype.play=function(){return Promise.resolve()};w.HTMLMediaElement.prototype.pause=function(){};w.HTMLMediaElement.prototype.load=function(){}}
  if(!w.CSS)w.CSS={}; if(!w.CSS.escape)w.CSS.escape=s=>String(s).replace(/[^a-zA-Z0-9_-]/g,"\\$&");
  w.fetch=async()=>({ok:true,status:200,json:async()=>[],text:async()=>""});
  w.navigator.share=undefined;
  w.navigator.clipboard={writeText:async()=>{}};
  if(locale==="ar"){w.localStorage.setItem("zwm-lang-v2","ar");w.localStorage.setItem("zwm-locale-v3","ar")}
  else if(locale==="fr"){w.localStorage.setItem("zwm-lang-v2","en");w.localStorage.setItem("zwm:french:v1","1");w.localStorage.setItem("zwm-locale-v3","fr")}
  else{w.localStorage.setItem("zwm-lang-v2","en");w.localStorage.setItem("zwm-locale-v3","en")}
  const errors=[];w.console.error=(...a)=>errors.push(a.map(String).join(" "));
  w.eval([
    read("products-data.js"),
    read("product-photos.js"),
    read("product-search-v1.js"),
    read("app.js"),
    read("fr-runtime-v1.js"),
    read("premium-v2.js"),
    read("conversion-v1.js")
  ].join("\n;\n"));
  d.dispatchEvent(new w.Event("DOMContentLoaded",{bubbles:true}));
  return {dom,w,d,errors,observers};
}

(async()=>{
  for(const locale of ['en','ar','fr']){
    const {dom,w,d,errors,observers}=setup(390,locale);
    await wait(40);
    const oil=d.querySelector('[data-product="extra-virgin-olive-oil"]');
    const oilSize=oil.querySelector("[data-card-variant]");
    const bottleId="extra-virgin-olive-oil-500-ml";
    const oilPhoto=oil.querySelector(".product-visual img");
    assert.equal(oilSize.value,bottleId);
    assert.equal(oilSize.options[0].value,bottleId);
    assert.equal(oil.querySelectorAll(".product-price-row > *").length,1,"The olive oil price row uses the standard card layout");
    oilSize.value="extra-virgin-olive-oil-1-l";
    oilSize.dispatchEvent(new w.Event("change",{bubbles:true}));
    assert.match(oilPhoto.getAttribute("src"),/\/1l\.webp/);
    oilSize.value=bottleId;
    oilSize.dispatchEvent(new w.Event("change",{bubbles:true}));
    assert.equal(oilSize.value,bottleId);
    assert.equal(oil.querySelector(".product-price .money").textContent,w.money(6));
    assert.equal(oil.querySelector(".product-visual img"),oilPhoto);
    assert.match(oilPhoto.getAttribute("src"),/\/500ml\.avif/);
    const zaatar=d.querySelector('[data-product="zaatar-baladi-extra"]');
    const zaatarSize=zaatar.querySelector("[data-card-variant]");
    const zaatarPrice=zaatar.querySelector(".product-price .money");
    assert.equal(zaatarSize.value,"zaatar-baladi-extra-250-g","The lowest priced size is selected on arrival");
    assert.equal(zaatarPrice.textContent,w.money(4.75));
    zaatarSize.value="zaatar-baladi-extra-1-kg";
    zaatarSize.dispatchEvent(new w.Event("change",{bubbles:true}));
    assert.equal(zaatarPrice.textContent,w.money(19),"Card price follows the selected size");
    assert.equal(w.cardVariantFor(w.productById("zaatar-baladi-extra")).id,zaatarSize.value);
    const card=d.querySelector('.product-card:has([data-card-variant])');
    assert(card,'A product with multiple sizes must be available');
    const id=card.dataset.product,select=card.querySelector('[data-card-variant]');
    const add=card.querySelector('[data-add]');
    const saved=()=>JSON.parse(w.localStorage.getItem('zwm-cart-v5')||'{}');
    const selectedRow=()=>Object.values(saved()).find(r=>r.productId===id&&r.variantId===select.value);
    const firstVariant=select.value;
    const firstKey=w.cartKey(id,firstVariant);
    const cartControl=delta=>d.querySelector(`[data-cart-q="${delta}"][data-key="${firstKey}"]`);
    assert(!add.hidden);
    add.click();
    assert.equal(selectedRow().qty,1);
    const basketPhoto=d.querySelector("#cartItems .cart-item-thumbnail");
    assert(basketPhoto,"Basket must show a product thumbnail or placeholder");
    assert.equal(basketPhoto.getAttribute("src"),w.ZWM_PRODUCT_PHOTOS.sourceFor(id,firstVariant).url,"Basket must use the selected variant image");
    assert(!add.hidden,"Add to cart stays visible after the first tap");
    assert(!card.querySelector("[data-card-q]"),"Quantity controls belong in the cart");
    await wait(330);
    add.click();
    assert.equal(selectedRow().qty,2);
    cartControl(1).click();
    assert.equal(selectedRow().qty,3);
    cartControl(-1).click();
    assert.equal(selectedRow().qty,2);
    assert.equal(d.querySelector('#cartCount').textContent,'2');

    select.value="extra-virgin-olive-oil-1-l";
    select.dispatchEvent(new w.Event('change',{bubbles:true}));
    await wait(330);
    add.click();
    assert.equal(selectedRow().qty,1);
    assert([...d.querySelectorAll("#cartItems img.cart-item-thumbnail")].some(img=>img.getAttribute("src")===w.ZWM_PRODUCT_PHOTOS.sourceFor(id,select.value).url),"Second size must show its own thumbnail");
    select.value=firstVariant;
    select.dispatchEvent(new w.Event('change',{bubbles:true}));
    assert.equal(selectedRow().qty,2);
    w.renderProducts();
    const fresh=()=>d.querySelector(`[data-product="${id}"]`);
    assert(!fresh().querySelector('[data-add]').hidden);
    assert.equal(selectedRow().qty,2,"Rerender preserves saved quantity");
    d.querySelector(`[data-remove="${firstKey}"]`).click();
    assert(!selectedRow(),"Removing one size leaves the other in the cart");
    assert.equal(Object.values(saved()).filter(r=>r.productId===id).length,1);
    assert(!d.body.classList.contains('cart-open'),'Adding does not open the cart');
    assert(!d.querySelector('#productModal').classList.contains('is-open'),'Adding does not open Quick View');

    const p=w.productById(id),v=w.cardVariantFor(p);
    w.addToCart(p,v,99);
    assert(fresh().querySelector('[data-add]').disabled);
    cartControl(-1).click();
    assert(!fresh().querySelector('[data-add]').disabled);
    fresh().querySelector('[data-add]').click();
    assert.equal(selectedRow().qty,99,'Add to cart is capped');
    const originalSet=w.Storage.prototype.setItem;
    w.Storage.prototype.setItem=function(){throw new Error('blocked')};
    assert.equal(w.changeShoppingQty(p,v,-1),false);
    assert.equal(selectedRow().qty,99,'Failed saves preserve the quantity');
    assert(fresh().querySelector('[data-add]').disabled);
    assert.equal(w.changeCartQty(firstKey,-1),false,"Failed drawer quantity changes must roll back");
    assert.equal(w.removeCart(firstKey),false,"Failed removal must roll back");
    assert.equal(selectedRow().qty,99,"Failed drawer saves preserve the saved row");
    assert.equal(cartControl(1).closest(".qty-control").querySelector("span").textContent,"99");
    w.Storage.prototype.setItem=originalSet;
    assert.equal(w.changeCartQty(firstKey,1),false,"Drawer quantity cannot exceed 99");
    assert.equal(selectedRow().qty,99);
    const featured=d.querySelector('[data-featured-add]');
    if(featured){
      const fp=w.productById(featured.dataset.featuredAdd),fv=w.defaultVariant(fp);
      w.removeCart(w.cartKey(fp.id,fv.id));await wait(330);featured.click();
      const stepper=featured.parentElement.querySelector('.shopping-qty');
      assert(!stepper.hidden);stepper.querySelector('[data-shopping-delta="1"]').click();assert.equal(stepper.querySelector('span').textContent,'2');
      stepper.querySelector('[data-shopping-delta="-1"]').click();stepper.querySelector('[data-shopping-delta="-1"]').click();assert(!featured.hidden);assert(stepper.hidden);
    }
    assert.equal(errors.length,0,errors.join(' | '));
    observers.forEach(observer=>observer.disconnect());
    await wait(0);dom.window.close();
  }
  console.log('Shopping quantities: direct changes, sizes, removal, limits, persistence failure and featured cards passed in EN/AR/FR.');
})().catch(e=>{console.error(e);process.exit(1)});
