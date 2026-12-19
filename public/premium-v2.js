
(function(){
  "use strict";

  var PREMIUM_VERSION="2026.10.03-premium2";
  var LAST_ORDER_KEY="zwm-last-order-v1";
  var ANALYTICS_KEY="zwm-local-events-v1";
  var initialTitle=document.title;
  var initialDescription=(document.querySelector('meta[name="description"]')||{}).content||"";
  var initialOgTitle=(document.querySelector('meta[property="og:title"]')||{}).content||"";
  var initialOgDescription=(document.querySelector('meta[property="og:description"]')||{}).content||"";

  function q(s,r){return (r||document).querySelector(s)}
  function qa(s,r){return Array.from((r||document).querySelectorAll(s))}
  function isAr(){return document.documentElement.lang==="ar"||document.documentElement.dir==="rtl"}
  function txt(en,ar){return isAr()?ar:en}
  function esc(v){return String(v==null?"":v).replace(/[&<>"']/g,function(ch){return({"&":"&amp;","<":"&lt;",">":"&gt;",'"':"&quot;","'":"&#039;"}[ch])})}
  function minPrice(p){return Math.min.apply(null,(p.variants||[]).map(function(v){return Number(v.price)||0}))}
  function cheapestVariant(p){return (p.variants||[]).slice().sort(function(a,b){return Number(a.price)-Number(b.price)})[0]}
  function safeProducts(){return typeof PRODUCTS_DATA!=="undefined"?PRODUCTS_DATA:[]}
  function pname(p){if(typeof currentName==="function")return currentName(p);return isAr()?(p.nameAr||p.nameEn):p.nameEn}
  function pmoney(n){return typeof money==="function"?money(n):("$"+Number(n).toFixed(2))}
  function porigin(p){return typeof originFor==="function"?originFor(p):""}
  function pcategory(p){
    if(!p)return "";
    if(typeof categoryName==="function")return categoryName(p.category);
    var fallback={
      "Condiments":"مستلزمات المطبخ","Dates":"تمر","Debsy Carob":"دبسي خروب","Distillates + Syrups":"مقطرات وشرابات","Dried Foods":"أطعمة مجففة",
      "Flour":"طحين","Grains":"حبوب","Herbs":"أعشاب","Honey":"عسل","Molasses":"دبس","Mouneh":"مونة","Nuts + Seeds":"مكسرات وبذور",
      "Oils":"زيوت","Olive Oil":"زيت زيتون","Olives":"زيتون","Pickles":"مخللات","Pulses":"بقوليات","Soap":"صابون","Spices":"بهارات",
      "Sweets + Candy":"حلويات وسكاكر","Vinegars":"خل"
    };
    return isAr()?(fallback[p.category]||p.category):p.category;
  }
  function pimage(p){
    if(typeof productImageSrc==="function")return productImageSrc(p);
    return "";
  }
  function pvisual(p,cls){
    if(!p)return "";
    var className=cls||"premium-product-image";
    var source=window.ZWM_PRODUCT_PHOTOS&&typeof window.ZWM_PRODUCT_PHOTOS.sourceFor==="function"
      ?window.ZWM_PRODUCT_PHOTOS.sourceFor(p.id)
      :null;
    if(source&&source.url){
      return '<img class="'+esc(className)+' product-photo-original" src="'+esc(source.url)+'" width="'+Number(source.width||1)+'" height="'+Number(source.height||1)+'" data-photo-width="'+Number(source.width||0)+'" data-photo-height="'+Number(source.height||0)+'" data-photo-quality="original-supplied" alt="'+esc(pname(p))+'" loading="eager" decoding="async">';
    }
    if(typeof productVisualMarkup==="function")return productVisualMarkup(p,className);
    return "";
  }
  function photoById(id,cls,alt){
    var source=window.ZWM_PRODUCT_PHOTOS&&typeof window.ZWM_PRODUCT_PHOTOS.sourceFor==="function"
      ?window.ZWM_PRODUCT_PHOTOS.sourceFor(id)
      :null;
    if(!source||!source.url)return "";
    var className=cls||"premium-product-image";
    return '<img class="'+esc(className)+' product-photo-original" src="'+esc(source.url)+'" width="'+Number(source.width||1)+'" height="'+Number(source.height||1)+'" data-photo-width="'+Number(source.width||0)+'" data-photo-height="'+Number(source.height||0)+'" data-photo-quality="original-supplied" alt="'+esc(alt||"Zayt w Mouneh product")+'" loading="eager" decoding="async">';
  }

  function track(name,detail){
    var clean={name:name,detail:detail||{},at:new Date().toISOString(),version:PREMIUM_VERSION};
    try{
      window.dataLayer=window.dataLayer||[];
      window.dataLayer.push({event:"zwm_"+name,zwm:clean.detail});
      var rows=JSON.parse(localStorage.getItem(ANALYTICS_KEY)||"[]");
      rows.push(clean);
      localStorage.setItem(ANALYTICS_KEY,JSON.stringify(rows.slice(-80)));
    }catch(e){}
  }

  function toastPremium(message){
    if(typeof toast==="function"){toast(message);return}
    var node=q("#toastText");if(node)node.textContent=message;
  }

  function injectNavigation(){
    var nav=q("#navLinks");
    if(nav&&!nav.querySelector('a[href="recipes.html"]')){
      var gift=nav.querySelector('a[href="gift.html"]');
      if(gift){
        var a=document.createElement("a");
        a.href="recipes.html";
        a.innerHTML='<span>03</span><strong class="premium-recipes-nav">'+esc(txt("Recipes","وصفات"))+'</strong><b>↗</b>';
        gift.after(a);
      }
      Array.from(nav.children).filter(function(x){return x.tagName==="A"}).forEach(function(a,i){
        var s=a.querySelector("span");if(s)s.textContent=String(i+1).padStart(2,"0");
      });
    }

  }

  function seasonalData(){
    var m=new Date().getMonth()+1;
    if(m===9||m===10||m===11)return {
      en:"Autumn pantry · olive season, warm spices and mouneh for the table.",
      ar:"مونة الخريف · موسم الزيتون والبهارات الدافئة ومونة المائدة.",
      labelEn:"Seasonal pantry",labelAr:"مونة الموسم"
    };
    if(m===12||m<=2)return {
      en:"Winter pantry · grains, legumes, honey and warming Lebanese staples.",
      ar:"مونة الشتاء · حبوب وبقوليات وعسل وأساسيات لبنانية دافئة.",
      labelEn:"Winter pantry",labelAr:"مونة الشتاء"
    };
    if(m>=3&&m<=5)return {
      en:"Spring pantry · bright herbs, olive oil and lighter table essentials.",
      ar:"مونة الربيع · أعشاب وزيت زيتون وأساسيات أخف للمائدة.",
      labelEn:"Spring pantry",labelAr:"مونة الربيع"
    };
    return {
      en:"Summer pantry · zaatar, olive oil, syrups and easy mezze essentials.",
      ar:"مونة الصيف · زعتر وزيت زيتون وشرابات وأساسيات المازة.",
      labelEn:"Summer pantry",labelAr:"مونة الصيف"
    };
  }

  function injectSeasonal(){
    var host=q(".hero")||q(".page-intro");if(!host||q(".premium-seasonal",host))return;
    var d=seasonalData(),bar=document.createElement("div");bar.className="premium-seasonal";
    bar.innerHTML='<div><strong>'+esc(isAr()?d.labelAr:d.labelEn)+'</strong><span> · '+esc(isAr()?d.ar:d.en)+'</span></div><a href="shop.html?collection=essentials">'+esc(txt("Shop the season","تسوّق الموسم"))+' ↗</a>';
    host.appendChild(bar);
  }

  var collections=[
    {id:"breakfast",titleEn:"Breakfast in Lebanon",titleAr:"فطور لبناني",copyEn:"Zaatar, olive oil, honey and pantry staples for an easy, natural morning table.",copyAr:"زعتر وزيت زيتون وعسل وأساسيات المونة لفطور لبناني طبيعي وبسيط.",productId:"zaatar-baladi-extra",photo:"assets/products/originals/zaatar-baladi-extra.jpg",photoWidth:995,photoHeight:1149},
    {id:"natural",titleEn:"Natural Pantry",titleAr:"مونة طبيعية",copyEn:"Wholesome grains, pulses and pantry staples chosen for a simple, natural kitchen.",copyAr:"حبوب وبقوليات وأساسيات مونة مختارة لمطبخ طبيعي وبسيط.",productId:"golden-sila-basmati-rice",photo:"assets/products/originals/golden-sila-basmati-rice.jpg",photoWidth:1024,photoHeight:1536},
    {id:"sweet",titleEn:"Sweet Lebanon",titleAr:"حلاوة لبنان",copyEn:"Honey, molasses and pantry sweets for gifting, sharing and everyday moments.",copyAr:"عسل ودبس وحلويات مونة للمشاركة والهدية واللحظات اليومية.",productId:"flower-honey",photo:"assets/products/originals/flower-honey.jpg",photoWidth:1024,photoHeight:1504},
    {id:"table",titleEn:"Sunday Table",titleAr:"سفرة الأحد",copyEn:"Olive oil, grains, spices and pantry essentials for a generous family table.",copyAr:"زيت زيتون وحبوب وبهارات وأساسيات مونة لسفرة عائلية عامرة.",productId:"extra-virgin-olive-oil",photo:"/assets/harvest-2026/1l.webp",photoWidth:1122,photoHeight:1402}
  ]

  function matchesCollection(p,id){
    var n=((p.nameEn||"")+" "+(p.original||"")+" "+(p.category||"")+" "+(p.origin||"")).toLowerCase();
    if(id==="under20")return minPrice(p)<=20;
    if(id==="breakfast")return /zaatar|za.?atar|honey|olive oil|labneh|molasses|jam|debes|thyme/.test(n);
    if(id==="natural")return /rice|lentil|bean|pea|grain|bulgur|burghol|freekeh|flour|seed|spice|herb|olive|oil|zaatar|nuts/.test(n);
    if(id==="sweet")return /honey|molasses|debes|jam|date|fig|apricot|raisin|sweet|candy|carob|syrup/.test(n);
    if(id==="table")return /lentil|rice|bulgur|burghol|olive oil|sumac|semaq|cumin|pepper|mouneh|pickle|olives|grain|spice|nuts/.test(n);
    if(id==="essentials")return /zaatar|za.?atar|olive oil|sumac|semaq|lentil|rice|bulgur|honey|molasses|cumin|olives/.test(n);
    return true;
  }

  function collectionById(id){return collections.find(function(c){return c.id===id})}
  function collectionItems(id,limit){
    return safeProducts().filter(function(p){return matchesCollection(p,id)}).slice(0,limit||10);
  }

  function hydrateCollectionPhotos(root){
    var host=root||q("#premiumCollections");
    if(!host)return;
    qa("[data-collection-product]",host).forEach(function(frame){
      if(frame.querySelector("img"))return;
      var media=photoById(frame.dataset.collectionProduct,"collection-product-image",frame.dataset.collectionAlt||"Zayt w Mouneh product");
      if(!media)return;
      var note=q(".collection-photo-note",frame);
      frame.insertAdjacentHTML("afterbegin",media);
      if(note)frame.appendChild(note);
    });
  }

  function injectCollections(){
    if((document.body.dataset.page||"home")!=="home"||q("#premiumCollections"))return;
    var anchor=q(".categories");if(!anchor)return;
    var sec=document.createElement("section");sec.id="premiumCollections";sec.className="premium-section premium-collections";
    var cards=collections.map(function(c){
      var title=isAr()?c.titleAr:c.titleEn;
      var media='<img class="collection-product-image product-photo-original" src="'+esc(c.photo)+'?v=20261010-newolivephoto1" width="'+Number(c.photoWidth||1)+'" height="'+Number(c.photoHeight||1)+'" alt="'+esc(title)+'" loading="eager" decoding="async">';
      return '<a class="collection-card collection-card--'+esc(c.id)+'" href="shop.html?collection='+encodeURIComponent(c.id)+'"><span class="collection-media" aria-hidden="true"><span class="collection-photo-frame" data-collection-product="'+esc(c.productId)+'" data-collection-alt="'+esc(title)+'">'+media+'<span class="collection-photo-note">'+esc(txt("A pantry pick","اختيار من التشكيلة"))+'</span></span></span><span class="collection-arrow">↗</span><span class="collection-copy"><small>'+esc(txt("Curated collection","تشكيلة مختارة"))+'</small><h3>'+esc(title)+'</h3><p>'+esc(isAr()?c.copyAr:c.copyEn)+'</p></span></a>';
    }).join("");
    sec.innerHTML='<div class="shell"><div class="premium-head"><div><p class="premium-kicker">'+esc(txt("Shop by mood","تسوّق حسب المناسبة"))+'</p><h2>'+esc(txt("Collections with a","تشكيلات لها"))+' <em>'+esc(txt("reason.","فكرة."))+'</em></h2></div><p>'+esc(txt("Categories are useful. Collections make the pantry easier to imagine on a real table, for a real meal or as a gift.","التصنيفات مفيدة، لكن التشكيلات تجعل المونة أسهل للتخيّل على سفرة حقيقية أو كهدية."))+'</p></div><div class="collection-grid">'+cards+'</div></div>';
    anchor.after(sec);
    hydrateCollectionPhotos(sec);
  }

  window.addEventListener("zwm-product-photos-ready",function(){hydrateCollectionPhotos()});

  var regionCopy={
    "Bekaa":{
      en:"Much of our pantry selection comes from producers in the Bekaa, including grains, pulses, herbs and everyday mouneh staples.",
      ar:"يأتي جزء كبير من تشكيلة المونة لدينا من منتجين في البقاع، بما في ذلك الحبوب والبقوليات والأعشاب وأساسيات المونة اليومية."
    },
    "Koura":{
      en:"Our olive oil is sourced from Koura.",
      ar:"يُورَّد زيت الزيتون لدينا من الكورة."
    },
    "Mount Lebanon":{
      en:"Our honey is sourced from Mount Lebanon.",
      ar:"يُورَّد العسل لدينا من جبل لبنان."
    },
    "Chouf":{
      en:"Our debes is sourced from the Chouf.",
      ar:"يُورَّد الدبس لدينا من الشوف."
    }
  };

  function regionProducts(region){
    return safeProducts().filter(function(p){
      return typeof originKeyFor==="function"?originKeyFor(p)===region:false;
    }).slice(0,4);
  }

  // The cartographic outline comes from Natural Earth public-domain country geometry
  // (johan/world.geo.json countries/LBN.geo.json). Region dots are approximate, not
  // individual supplier addresses or surveyed administrative boundaries.
  // Lebanon Natural Earth 1:10m boundary (public domain), preprojected to SVG.
  var atlasCountryPath="M91.0 457.6L91.0 457.2L91.2 456.1L90.4 456.2L90.1 455.9L90.1 455.3L90.0 454.5L91.1 451.6L92.6 448.8L94.4 446.5L98.2 444.5L99.4 442.0L100.4 439.1L101.6 436.9L100.6 435.2L101.6 435.0L102.1 435.3L102.8 436.9L107.9 423.0L108.6 415.4L105.1 408.9L108.7 405.5L111.3 400.8L114.5 389.6L114.9 386.3L115.0 379.4L115.6 375.8L118.7 370.0L119.8 366.9L119.1 363.7L128.0 355.1L132.4 349.3L134.3 341.7L134.7 338.5L141.2 316.3L140.1 314.6L142.8 311.7L144.7 301.2L147.6 298.9L147.5 295.9L154.2 275.3L154.9 270.3L155.2 259.7L155.2 257.8L154.7 254.8L153.6 252.4L153.0 250.3L154.0 248.3L155.8 247.5L158.0 248.0L160.0 249.0L161.0 250.2L162.2 250.2L163.8 249.0L166.2 249.2L167.8 249.4L170.3 248.3L171.4 246.6L173.0 241.5L173.9 239.4L173.9 238.4L173.7 238.0L172.6 237.8L174.1 235.7L176.1 229.6L177.4 227.1L178.5 226.6L181.3 226.5L182.0 225.5L181.9 223.1L181.1 221.9L180.2 221.2L179.7 220.3L179.6 214.0L182.4 202.9L183.2 194.9L182.6 192.0L180.2 186.4L179.7 182.8L179.7 174.0L180.2 172.2L182.6 170.0L183.2 168.7L183.3 160.7L184.1 152.7L186.2 145.9L190.1 141.6L193.1 144.6L195.8 139.3L198.4 131.2L200.7 125.9L210.1 119.5L213.1 114.5L210.0 108.4L210.0 106.8L213.1 107.8L226.6 103.4L235.7 92.7L238.5 90.2L240.2 88.0L241.2 84.4L241.3 72.4L240.8 67.0L239.8 62.5L237.9 59.6L240.1 59.5L241.6 60.0L242.9 60.8L245.8 63.7L249.5 65.1L253.4 65.2L257.9 64.4L262.1 64.8L269.6 65.5L270.3 65.2L272.3 63.6L273.4 63.3L274.2 63.8L276.2 65.6L277.3 66.1L287.5 65.4L289.2 64.4L290.8 62.3L291.4 60.0L291.5 55.0L292.1 53.1L295.6 50.0L298.1 52.1L302.1 61.1L305.5 64.9L309.6 66.6L313.8 66.5L317.9 64.8L317.2 72.9L316.0 74.1L314.2 72.2L311.7 71.3L309.2 73.3L308.8 76.3L309.0 80.1L308.3 84.1L304.9 87.3L300.3 90.5L297.4 94.2L299.1 98.2L299.6 99.3L300.1 99.5L300.6 99.5L301.0 99.5L301.5 99.3L304.8 98.1L309.8 97.8L314.4 98.2L316.8 99.3L316.8 99.3L317.8 103.6L319.5 106.9L321.8 109.2L324.7 110.8L327.2 114.6L328.4 115.6L329.6 115.1L332.3 117.5L333.3 119.7L333.1 122.5L332.5 126.7L332.1 128.5L331.5 129.7L330.9 131.0L330.8 133.1L331.2 135.1L332.1 137.1L335.7 143.5L337.6 146.0L338.8 146.7L340.0 146.5L341.1 146.9L342.0 148.9L341.7 152.2L340.0 155.0L338.7 158.3L339.5 163.1L340.6 166.7L344.8 171.8L345.7 174.3L345.8 174.6L341.0 181.1L337.0 189.4L329.4 197.5L326.1 202.7L325.1 206.3L324.8 209.3L323.9 211.7L321.1 213.4L318.7 213.6L315.1 211.9L313.1 211.6L309.6 213.9L303.9 222.9L297.1 230.3L294.5 234.4L292.1 239.0L288.5 248.2L288.8 249.1L289.9 251.5L290.9 253.1L296.0 258.0L302.6 259.4L305.6 261.7L305.9 266.9L303.8 270.3L300.6 270.9L294.2 269.0L285.4 263.6L282.5 262.9L279.9 264.1L277.5 266.6L274.8 268.6L271.2 268.7L269.9 267.6L267.7 264.2L266.6 263.4L260.5 268.1L257.5 269.7L254.4 270.7L251.6 272.1L250.0 274.9L247.7 280.3L242.0 286.3L239.7 290.7L238.7 293.6L235.6 297.2L234.3 299.5L234.1 301.6L234.5 306.2L234.1 308.7L233.3 309.7L231.1 310.7L230.4 311.6L229.7 317.0L232.0 318.8L235.7 319.7L239.7 322.5L242.1 323.3L245.3 325.3L248.1 327.9L249.6 330.8L249.1 335.5L246.4 339.4L242.9 342.3L239.7 344.2L235.7 344.1L231.7 345.7L229.8 349.1L232.1 354.3L229.4 362.4L224.1 368.0L221.0 370.4L216.7 373.5L212.7 376.6L210.0 380.5L206.6 389.1L203.9 393.0L201.8 394.6L199.5 395.9L197.1 396.7L194.8 397.0L191.8 398.0L185.3 406.6L183.9 409.8L180.4 410.3L178.5 411.6L178.1 415.0L175.8 418.0L175.8 418.0L175.7 419.0L175.7 419.1L174.7 418.0L174.7 418.0L174.7 418.0L172.5 416.0L169.4 409.9L168.5 408.4L166.5 408.7L165.3 411.1L164.3 414.6L162.8 418.0L161.5 423.7L161.1 436.2L160.2 442.7L158.7 447.0L155.5 454.2L154.7 458.0L149.5 458.6L141.3 463.0L131.7 466.2L129.5 465.7L127.9 463.1L126.7 460.1L125.0 457.5L123.2 455.6L122.2 455.0L121.3 454.5L119.2 454.5L112.9 457.1L111.7 457.0L109.3 456.2L108.3 456.2L107.2 456.7L105.3 458.5L104.6 458.9L91.0 457.6Z";
  var atlasSpots={
    "Koura":[35.82,34.31],
    "Mount Lebanon":[35.65,33.93],
    "Bekaa":[36.05,33.83],
    "Chouf":[35.59,33.68]
  };
  var atlasOrder=["Koura","Mount Lebanon","Bekaa","Chouf"];
  var atlasSelected="Bekaa";

  function atlasLocale(){
    try{if(window.ZWM_LOCALE&&typeof window.ZWM_LOCALE.get==="function")return window.ZWM_LOCALE.get()}catch(e){}
    var l=document.documentElement.lang;
    return l==="ar"||l==="fr"?l:"en";
  }

  function atlasT(en,ar,fr){
    var l=atlasLocale();
    return l==="ar"?ar:l==="fr"?(fr||en):en;
  }

  var atlasRegions={
    "Koura":{
      name:["Koura","الكورة","Koura"],
      description:["Our olive oil is sourced from Koura.","يُورَّد زيت الزيتون لدينا من الكورة.","Notre huile d’olive provient de la Koura."],
      tags:[["Extra virgin olive oil","زيت زيتون بكر ممتاز","Huile d’olive vierge extra"]]
    },
    "Mount Lebanon":{
      name:["Mount Lebanon","جبل لبنان","Mont-Liban"],
      description:["Our honey is sourced from Mount Lebanon.","يُورَّد العسل لدينا من جبل لبنان.","Notre miel provient du Mont-Liban."],
      tags:[["Natural honey","العسل الطبيعي","Miel naturel"]]
    },
    "Bekaa":{
      name:["Bekaa","البقاع","Bekaa"],
      description:["Much of our pantry selection comes from producers in the Bekaa, including grains, pulses, herbs and everyday mouneh staples.","يأتي جزء كبير من تشكيلة المونة لدينا من منتجين في البقاع، بما في ذلك الحبوب والبقوليات والأعشاب وأساسيات المونة اليومية.","Une grande partie de notre sélection provient de producteurs de la Bekaa, notamment des céréales, des légumineuses, des herbes et des essentiels de la mouneh."],
      tags:[["Grains","حبوب","Céréales"],["Pulses","بقوليات","Légumineuses"],["Herbs","أعشاب","Herbes"]]
    },
    "Chouf":{
      name:["Chouf","الشوف","Chouf"],
      description:["Our debes (molasses) is sourced from the Chouf.","يُورَّد الدبس لدينا من الشوف.","Notre debs (mélasse) provient du Chouf."],
      tags:[["Debes / molasses","الدبس","Debs / mélasse"]]
    }
  };

  function atlasProject(coords){
    return {x:Math.round((90+(coords[0]-35.099619988)*170)*10)/10,
      y:Math.round((50+(34.687547913-coords[1])*255)*10)/10};
  }

  function atlasMapSvg(){
    var path=atlasCountryPath;
    var zones=atlasOrder.map(function(region){
      var pt=atlasProject(atlasSpots[region]);
      return '<circle class="zwm-atlas-zone" data-region="'+esc(region)+'" cx="'+pt.x+'" cy="'+pt.y+'" r="22"/>';
    }).join("");
    return '<svg viewBox="0 0 440 520" role="img" aria-label="'+esc(atlasT("Map of Lebanon with four approximate regional markers","خريطة لبنان مع علامات تقريبية لأربع مناطق","Carte du Liban avec quatre repères régionaux approximatifs"))+'">'+
      '<defs><linearGradient id="zwmAtlasLand" x1="0" y1="0" x2="1" y2="1"><stop offset="0%" stop-color="#f9dfa2"/><stop offset="52%" stop-color="#d4ab5b"/><stop offset="100%" stop-color="#ab803c"/></linearGradient>'+
      '<clipPath id="zwmAtlasClip"><path d="'+path+'"/></clipPath></defs>'+
      '<g opacity=".36" stroke="#7db79d" stroke-width=".7" stroke-dasharray="3 10">'+
      '<path d="M24 122 H415 M24 213 H415 M24 304 H415 M24 395 H415"/>'+
      '<path d="M110 28 V487 M220 28 V487 M330 28 V487"/></g>'+
      '<circle cx="55" cy="46" r="19" fill="none" stroke="#c8aa6a" stroke-opacity=".44"/>'+
      '<path d="M55 19v8m0 38v8m-27-27h8m38 0h8" stroke="#e2c078" stroke-opacity=".8"/>'+
      '<text class="zwm-atlas-compass" x="55" y="50" text-anchor="middle">N</text>'+
      '<text class="zwm-atlas-sea-label" x="50" y="330" transform="rotate(-90 50 330)">'+esc(atlasT("MEDITERRANEAN","المتوسط","MÉDITERRANÉE"))+'</text>'+
      '<path class="zwm-atlas-country" d="'+path+'"/>'+
      '<g clip-path="url(#zwmAtlasClip)" class="zwm-atlas-contour">'+
      '<path d="M84 145 Q221 80 355 143 M96 169 Q215 120 370 178 M95 201 Q210 155 376 228"/>'+
      '<path d="M92 245 Q196 196 370 268 M105 280 Q198 239 364 308 M110 315 Q216 265 372 350"/>'+
      '<path d="M101 361 Q192 332 368 390 M107 397 Q225 370 361 428 M113 439 Q198 409 359 470"/></g>'+
      '<path class="zwm-atlas-coastline" d="'+path+'"/>'+zones+'</svg>';
  }

  function atlasMarker(region){
    var pt=atlasProject(atlasSpots[region]),name=atlasRegions[region].name;
    var label=atlasT(name[0],name[1],name[2]);
    return '<button class="zwm-atlas-pin" type="button" data-atlas-select data-region="'+esc(region)+'"'+
      ' style="left:'+(pt.x/440*100).toFixed(3)+'%;top:'+(pt.y/520*100).toFixed(3)+'%"'+
      ' data-label="'+esc(label)+'" aria-label="'+esc(atlasT("Explore ","استكشف ","Explorer ")+label)+'" aria-pressed="false"></button>';
  }


  // Scoped provenance spotlight. Region photography is editorial and not a supplier address.
  var atlasRegionPhotos={
    "Bekaa":"/assets/atlas/zwm-atlas-bekaa-wide.webp?v=20261109-wide1",
    "Koura":"/assets/atlas/zwm-atlas-koura-wide.webp?v=20261109-wide1",
    "Mount Lebanon":"/assets/atlas/zwm-atlas-mount-lebanon-wide.webp?v=20261109-wide1",
    "Chouf":"/assets/atlas/zwm-atlas-chouf-wide.webp?v=20261109-wide1"
  };
  function renderRegion(region,root){
    if(!atlasRegions[region])return;
    atlasSelected=region;
    qa("[data-atlas-select]",root).forEach(function(btn){
      var selected=btn.dataset.region===region;
      btn.classList.toggle("is-active",selected);
      btn.setAttribute("aria-pressed",selected?"true":"false");
    });
    qa(".zwm-atlas-zone",root).forEach(function(zone){
      zone.classList.toggle("is-active",zone.dataset.region===region);
    });
    var meta=atlasRegions[region],locale=atlasLocale(),index=locale==="ar"?1:locale==="fr"?2:0;
    var detail=q(".zwm-atlas-detail",root),items=regionProducts(region);
    if(!detail)return;
    var photo=q(".zwm-atlas-photo-image",detail);
    if(photo){
      var photoWrap=q(".zwm-atlas-photo",detail);
      if(photoWrap)photoWrap.style.setProperty("--zwm-atlas-photo-url",'url("'+atlasRegionPhotos[region]+'")');
      photo.src=atlasRegionPhotos[region];
      photo.alt=atlasT("Lebanese countryside landscape inspired by ","مشهد من الريف اللبناني مستوحى من ","Paysage de campagne libanaise inspiré de ")+meta.name[index];
    }
    detail.querySelector(".zwm-atlas-name").textContent=meta.name[index];
    detail.querySelector(".zwm-atlas-description").textContent=atlasT(
      "Explore products with a recorded origin in this region.",
      "استكشف المنتجات التي سُجّل مصدرها من هذه المنطقة.",
      "Explorez les produits dont l’origine est indiquée dans cette région."
    );
    detail.querySelector(".zwm-atlas-story").textContent=meta.description[index];
    detail.querySelector(".zwm-atlas-tags").innerHTML=meta.tags.map(function(tag){
      return '<span class="zwm-atlas-tag">'+esc(tag[index])+'</span>';
    }).join("");
    var productHeader=q(".zwm-atlas-product-header",detail);
    if(productHeader)productHeader.hidden=items.length===0;
    var featured=q(".zwm-atlas-products",detail);
    featured.hidden=items.length===0;
    var count=q(".zwm-atlas-count",detail);
    if(count)count.textContent=items.length?atlasT("Matching products: ","منتجات مطابقة: ","Produits correspondants : ")+items.length:"";
    featured.innerHTML=items.map(function(p){
      return '<button class="provenance-product" type="button" data-origin-product="'+esc(p.id)+'"><small>'+esc(pcategory(p))+'</small><strong>'+esc(pname(p))+'</strong></button>';
    }).join("");
    qa("[data-origin-product]",featured).forEach(function(btn){
      btn.addEventListener("click",function(){
        if(typeof openProduct==="function")openProduct(btn.dataset.originProduct);
        else window.location.href="/shop";
      });
    });
    var expanded=q(".zwm-atlas-expanded",detail),explore=q("[data-atlas-explore]",detail);
    if(expanded)expanded.hidden=true;
    if(explore)explore.setAttribute("aria-expanded","false");
  }

  function injectProvenance(){
    if(q("#premiumProvenance"))return;
    var page=document.body.dataset.page||"home";
    if(page!=="home"&&page!=="about")return;
    var anchor=page==="about"?q(".page-intro-about"):q(".about-section");
    if(!anchor)return;
    var sec=document.createElement("section");
    sec.id="premiumProvenance";
    sec.className="premium-section premium-provenance premium-provenance-atlas";
    sec.setAttribute("data-no-fr","");
    sec.innerHTML='<div class="shell">'+
      '<div class="premium-head"><div><p class="premium-kicker">'+esc(atlasT("A pantry rooted in place","مونة مرتبطة بأرضها","Une mouneh ancrée dans son terroir"))+'</p>'+
      '<h2>'+esc(atlasT("Explore our roots","اكتشف جذور المونة","Explorez nos origines"))+' <em>'+esc(atlasT("across Lebanon.","في لبنان.","à travers le Liban."))+'</em></h2></div>'+
      '<p>'+esc(atlasT("Discover the regions connected to our pantry.","اكتشف المناطق المرتبطة بمونتنا اللبنانية.","Découvrez les régions qui font partie de notre mouneh."))+'</p></div>'+
      '<div class="zwm-atlas">'+
        '<div class="zwm-atlas-mapcard">'+
          '<div class="zwm-atlas-map-top"><span class="zwm-atlas-kicker">'+esc(atlasT("A journey through Lebanon","رحلة عبر لبنان","Un voyage à travers le Liban"))+'</span>'+
          '<h3 class="zwm-atlas-map-title">'+esc(atlasT("Four places. One Lebanese pantry.","أربع مناطق، ومونة لبنانية واحدة.","Quatre régions, une seule mouneh libanaise."))+'</h3>'+
          '<p class="zwm-atlas-map-note">'+esc(atlasT("Choose a region to explore.","اختر منطقة لتكتشفها.","Choisissez une région à explorer."))+'</p></div>'+
          '<div class="zwm-atlas-maparea">'+atlasMapSvg()+atlasOrder.map(atlasMarker).join("")+'</div>'+
          '<div class="zwm-atlas-options" role="group" aria-label="'+esc(atlasT("Select a Lebanese region","اختر منطقة لبنانية","Choisir une région du Liban"))+'">'+
          atlasOrder.map(function(region){var n=atlasRegions[region].name;return '<button class="zwm-atlas-select" type="button" data-atlas-select data-region="'+esc(region)+'" aria-pressed="false"><span>'+esc(atlasT(n[0],n[1],n[2]))+'</span></button>';}).join("")+'</div>'+
          '<p class="zwm-atlas-map-caption">'+esc(atlasT("Markers show approximate regions, not exact supplier locations.","العلامات تشير إلى مناطق تقريبية وليست مواقع الموردين الدقيقة.","Les repères sont approximatifs et n’indiquent pas les adresses précises des fournisseurs."))+'</p>'+
        '</div>'+
        '<div class="zwm-atlas-detail" aria-live="polite" aria-atomic="false">'+
          '<div class="zwm-atlas-photo"><img class="zwm-atlas-photo-image" width="1536" height="1024" src="/assets/atlas/zwm-atlas-bekaa-wide.webp?v=20261109-wide1" alt="" loading="lazy" decoding="async"></div>'+
          '<div class="zwm-atlas-spotlight">'+
            '<span class="zwm-atlas-label">'+esc(atlasT("Region spotlight","إضاءة على المنطقة","Région à l’honneur"))+'</span>'+
            '<h3 class="zwm-atlas-name"></h3>'+
            '<p class="zwm-atlas-description"></p>'+
            '<button class="zwm-atlas-shop" type="button" data-atlas-explore aria-controls="zwm-atlas-expanded" aria-expanded="false">'+esc(atlasT("Explore the region","استكشف المنطقة","Explorer la région"))+' <span aria-hidden="true">→</span></button>'+
          '</div>'+
          '<div class="zwm-atlas-expanded" id="zwm-atlas-expanded" hidden>'+
            '<p class="zwm-atlas-story"></p>'+
            '<div class="zwm-atlas-tags"></div>'+
            '<div class="zwm-atlas-product-header"><h4 class="zwm-atlas-detail-heading">'+esc(atlasT("Products with recorded origins","منتجات ذات مصدر محدّد","Produits à l’origine précisée"))+'</h4><span class="zwm-atlas-count"></span></div>'+
            '<div class="zwm-atlas-products"></div>'+
            '<a class="zwm-atlas-all-products" href="/shop">'+esc(atlasT("Browse the full catalogue","تسوّق جميع المنتجات","Voir tout le catalogue"))+' <span aria-hidden="true">↗</span></a>'+
          '</div>'+
        '</div>'+
      '</div></div>';
    anchor.after(sec);
    qa("[data-atlas-select]",sec).forEach(function(btn){
      btn.addEventListener("click",function(){renderRegion(btn.dataset.region,sec)});
    });
    var explore=q("[data-atlas-explore]",sec);
    if(explore)explore.addEventListener("click",function(){
      var area=q(".zwm-atlas-expanded",sec);
      if(!area)return;
      area.hidden=!area.hidden;
      explore.setAttribute("aria-expanded",area.hidden?"false":"true");
    });
    renderRegion(atlasSelected,sec);
  }

  var recipes=[
    {
      id:"mujadara",
      titleEn:"Mujadara",titleAr:"مجدّرة",
      copyEn:"A Lebanese comfort classic of lentils and rice, finished with deeply caramelized onions.",
      copyAr:"طبق لبناني بيتي من العدس والأرز، يكتمل بالبصل المحمّر على مهل.",
      methodEn:"Simmer the lentils until partly tender. Add rinsed rice, cumin, salt and enough water to finish cooking gently. Slice onions and brown them slowly in olive oil until dark and sweet; fold some through the lentils and rice and pile the rest on top.",
      methodAr:"اسلق العدس حتى يقترب من النضج، ثم أضف الأرز المغسول والكمون والملح والماء واتركه ينضج على نار هادئة. حمّر شرائح البصل ببطء في زيت الزيتون حتى تصبح داكنة وحلوة، اخلط جزءاً منها مع المجدّرة وضع الباقي فوقها.",
      freshEn:"Fresh: onions · optional yogurt or salad",
      freshAr:"طازج: بصل · لبن أو سلطة حسب الرغبة",
      tagsEn:["lentils","rice","cumin","olive oil"],tagsAr:["عدس","أرز","كمون","زيت زيتون"],
      productIds:["aadas-aarid","american-rice","kamoun-neeme","extra-virgin-olive-oil"],
    },
    {
      id:"manoushe",
      titleEn:"Za’atar manoushe",titleAr:"منقوشة زعتر",
      copyEn:"The everyday Lebanese bakery favourite: soft dough topped with za’atar and olive oil.",
      copyAr:"من أشهر مخبوزات الصباح اللبنانية: عجينة طرية مع خلطة الزعتر وزيت الزيتون.",
      methodEn:"Mix flour, yeast, salt and water into a soft dough and let it rise until relaxed. Stir the manakish za’atar with olive oil into a loose paste. Stretch the dough, spread the topping almost to the edge and bake in a very hot oven until the base and rim are golden.",
      methodAr:"اعجن الطحين والخميرة والملح والماء حتى تحصل على عجينة طرية واتركها ترتاح وتتخمّر. اخلط زعتر المناقيش بزيت الزيتون حتى يصبح قابلاً للدهن، افرد العجينة ووزّع الخلطة ثم اخبزها في فرن حار جداً حتى تتحمّر الأطراف والقاع.",
      freshEn:"At home: water · optional tomato, cucumber, mint or labneh",
      freshAr:"في البيت: ماء · ويمكن تقديمها مع بندورة وخيار ونعنع أو لبنة",
      tagsEn:["manakish za’atar","olive oil","flour","yeast"],tagsAr:["زعتر مناقيش","زيت زيتون","طحين","خميرة"],
      productIds:["zaatar-manakish","extra-virgin-olive-oil","all-use-flour","yeast"],
    },
    {
      id:"fattoush",
      titleEn:"Fattoush",titleAr:"فتّوش",
      copyEn:"A crisp Lebanese bread salad with a bright sumac, lemon and pomegranate-molasses dressing.",
      copyAr:"سلطة خبز لبنانية منعشة بتتبيلة السماق والحامض ودبس الرمان.",
      methodEn:"Chop lettuce, tomatoes, cucumber, radish, parsley and mint. Whisk olive oil with lemon juice, sumac, a small spoon of pomegranate molasses and salt. Toss just before serving and add toasted or fried pita at the end so it stays crisp.",
      methodAr:"قطّع الخس والبندورة والخيار والفجل والبقدونس والنعنع. اخلط زيت الزيتون مع عصير الحامض والسماق وملعقة صغيرة من دبس الرمان والملح. قلّب السلطة قبل التقديم مباشرة وأضف الخبز المحمّص أو المقلي في النهاية ليبقى مقرمشاً.",
      freshEn:"Fresh: lettuce · tomato · cucumber · radish · parsley · mint · lemon · pita",
      freshAr:"طازج: خس · بندورة · خيار · فجل · بقدونس · نعنع · حامض · خبز عربي",
      tagsEn:["sumac","pomegranate molasses","olive oil"],tagsAr:["سماق","دبس رمان","زيت زيتون"],
      productIds:["semaq","debes-el-remen","extra-virgin-olive-oil"],
    },
    {
      id:"hummus",
      titleEn:"Hummus",titleAr:"حمّص بطحينة",
      copyEn:"Creamy chickpeas blended with tahini, lemon and garlic — one of the essential Lebanese mezze plates.",
      copyAr:"حمّص كريمي مع الطحينة والحامض والثوم — من أساسيات المازة اللبنانية.",
      methodEn:"Soak and cook the chickpeas until very soft. Blend while warm with tahini, fresh lemon juice, garlic, cumin, salt and a splash of cold water until smooth. Spoon into a plate, make a shallow well and finish with olive oil.",
      methodAr:"انقع الحمص واسلقه حتى يصبح طرياً جداً. اطحنه وهو دافئ مع الطحينة وعصير الحامض الطازج والثوم والكمون والملح وقليل من الماء البارد حتى يصبح ناعماً. قدّمه في طبق وأنهِ الوجه بزيت الزيتون.",
      freshEn:"Fresh: lemon · garlic · optional parsley",
      freshAr:"طازج: حامض · ثوم · بقدونس حسب الرغبة",
      tagsEn:["chickpeas","tahini","olive oil","cumin"],tagsAr:["حمص","طحينة","زيت زيتون","كمون"],
      productIds:["humus-baladi","tahini","extra-virgin-olive-oil","kamoun-neeme"],
    },
    {
      id:"tabbouleh",
      titleEn:"Tabbouleh",titleAr:"تبّولة",
      copyEn:"Parsley first, bulgur second: the bright Lebanese salad with tomato, mint, lemon and olive oil.",
      copyAr:"البقدونس هو الأساس والبرغل لمسة: سلطة لبنانية طازجة مع البندورة والنعنع والحامض وزيت الزيتون.",
      methodEn:"Rinse the fine bulgur and let it soften with a little lemon juice. Finely chop plenty of parsley, tomatoes, mint and spring onion. Toss with the bulgur, olive oil, more lemon juice and salt shortly before serving.",
      methodAr:"اغسل البرغل الناعم واتركه يلين مع قليل من عصير الحامض. افرم كمية وافرة من البقدونس مع البندورة والنعنع والبصل الأخضر فرماً ناعماً. أضف البرغل وزيت الزيتون والمزيد من الحامض والملح وقلّب قبل التقديم.",
      freshEn:"Fresh: lots of parsley · tomato · mint · spring onion · lemon",
      freshAr:"طازج: بقدونس بكمية وافرة · بندورة · نعنع · بصل أخضر · حامض",
      tagsEn:["fine bulgur","olive oil","sea salt"],tagsAr:["برغل ناعم","زيت زيتون","ملح بحري"],
      productIds:["burglur-asmar-neeme","extra-virgin-olive-oil","sea-salt"],
    },
    {
      id:"kibbeh",
      titleEn:"Kibbeh",titleAr:"كبّة",
      copyEn:"Fine bulgur and Lebanese kibbeh spice form the pantry base for one of Lebanon’s best-known dishes.",
      copyAr:"البرغل الناعم ودقّة الكبة هما أساس المونة لأحد أشهر الأطباق اللبنانية.",
      methodEn:"Soak the fine bulgur briefly and squeeze it dry. Work it with lean minced beef or lamb, onion, kibbeh spice and salt until cohesive. Shape and fill for fried kibbeh, or press into a tray with a cooked meat-and-onion filling for kibbeh bil sanieh.",
      methodAr:"انقع البرغل الناعم قليلاً ثم اعصره جيداً. ادعكه مع اللحم الهبرة المفروم والبصل ودقّة الكبة والملح حتى يتماسك. شكّله واحشه للكبة المقلية، أو افرده في صينية مع حشوة اللحم والبصل للكبة بالصينية.",
      freshEn:"Fresh: lean beef or lamb · onion · optional pine nuts",
      freshAr:"طازج: لحم هبرة بقري أو غنم · بصل · صنوبر حسب الرغبة",
      tagsEn:["fine bulgur","kibbeh spice","seven spice","olive oil"],tagsAr:["برغل ناعم","دقّة كبة","سبع بهارات","زيت زيتون"],
      productIds:["burglur-asmar-neeme","daqet-el-kebbe-nehme","sabaa-bharat","extra-virgin-olive-oil"],
    }
  ];

  /* Dedicated French copy for the homepage six-recipe preview. */
  var homeRecipeFr={
  "mujadara": {
    "title": "Moujadara",
    "copy": "Lentilles et riz, couronnés d’oignons lentement caramélisés.",
    "fresh": "À prévoir : oignons · yaourt ou salade, au choix",
    "tags": [
      "lentilles",
      "riz",
      "cumin",
      "huile d’olive"
    ]
  },
  "manoushe": {
    "title": "Man’ouché au zaatar",
    "copy": "Galette libanaise moelleuse garnie de zaatar et d’huile d’olive.",
    "fresh": "À prévoir : eau · éventuellement tomates, concombre, menthe ou labné",
    "tags": [
      "zaatar",
      "huile d’olive",
      "farine",
      "levure"
    ]
  },
  "fattoush": {
    "title": "Fattouche",
    "copy": "Salade libanaise croquante à la sauce sumac, citron et mélasse de grenade.",
    "fresh": "À prévoir : laitue · tomates · concombre · radis · persil · menthe · citron · pita",
    "tags": [
      "sumac",
      "mélasse de grenade",
      "huile d’olive"
    ]
  },
  "hummus": {
    "title": "Houmous à la tahina",
    "copy": "Pois chiches fondants, tahina, citron et ail : un mezzé incontournable.",
    "fresh": "À prévoir : citron · ail · persil facultatif",
    "tags": [
      "pois chiches",
      "tahina",
      "huile d’olive",
      "cumin"
    ]
  },
  "tabbouleh": {
    "title": "Taboulé libanais",
    "copy": "Persil, menthe, tomates et un peu de boulgour, avec citron et huile d’olive.",
    "fresh": "À prévoir : beaucoup de persil · tomates · menthe · oignons nouveaux · citron",
    "tags": [
      "boulgour fin",
      "huile d’olive",
      "sel marin"
    ]
  },
  "kibbeh": {
    "title": "Kebbé",
    "copy": "Le boulgour fin et les épices à kebbé au cœur d’une spécialité libanaise.",
    "fresh": "À prévoir : bœuf ou agneau maigre · oignons · pignons facultatifs",
    "tags": [
      "boulgour fin",
      "épices à kebbé",
      "sept épices",
      "huile d’olive"
    ]
  }
};
  function isFrRecipe(){return document.documentElement.lang==="fr"}
  function recipeText(en,ar,fr){return isAr()?ar:isFrRecipe()?fr:en}

  function recipeProductById(id){
    return safeProducts().find(function(p){return p.id===id})||null;
  }

  function productsForRecipe(recipe){
    var seen={};
    return (recipe.productIds||[]).map(recipeProductById).filter(function(p){
      if(!p||seen[p.id])return false;
      seen[p.id]=1;
      return true;
    });
  }

  function addRecipe(recipeId){
    var recipe=recipes.find(function(r){return r.id===recipeId});if(!recipe)return;
    var items=productsForRecipe(recipe);
    items.forEach(function(p){if(typeof addToCart==="function")addToCart(p,cheapestVariant(p),1)});
    track("recipe_bundle_added",{recipe:recipeId,items:items.map(function(p){return p.id})});
    toastPremium(recipeText("Pantry ingredients added. Add the fresh ingredients at home.","تمت إضافة مكونات المونة. أضف المكونات الطازجة في البيت.","Ingrédients ajoutés au panier. Prévoyez les produits frais séparément."));
  }

  function recipeCards(){
    return recipes.map(function(r,i){
      var items=productsForRecipe(r),total=items.reduce(function(s,p){return s+Number(cheapestVariant(p).price)},0);
      var tr=homeRecipeFr[r.id];
      var tags=isAr()?r.tagsAr:isFrRecipe()?tr.tags:r.tagsEn;
      return '<article class="recipe-card" data-recipe="'+esc(r.id)+'"><span class="recipe-no">0'+(i+1)+'</span><h3>'+esc(recipeText(r.titleEn,r.titleAr,tr.title))+'</h3><p>'+esc(recipeText(r.copyEn,r.copyAr,tr.copy))+'</p><div class="recipe-tags">'+tags.map(function(t){return "<span>"+esc(t)+"</span>"}).join("")+'</div><p class="recipe-fresh">'+esc(recipeText(r.freshEn,r.freshAr,tr.fresh))+'</p><div class="recipe-card-footer"><small>'+esc(recipeText("Pantry items from ","منتجات المونة من ","Produits du panier à partir de "))+pmoney(total)+'</small><button class="recipe-add" type="button" data-recipe-add="'+esc(r.id)+'">'+esc(recipeText("Add to Pantry","أضف إلى سلّتي","Ajouter au panier"))+'</button></div></article>';
    }).join("");
  }

  function bindRecipeButtons(root){
    qa("[data-recipe-add]",root||document).forEach(function(btn){
      if(btn.dataset.premiumBound)return;btn.dataset.premiumBound="1";
      btn.addEventListener("click",function(){addRecipe(btn.dataset.recipeAdd)});
    });
  }

  function injectRecipes(){
    var page=document.body.dataset.page||"home";
    if(page==="recipes"){bindRecipeButtons(document);hydrateRecipePage();return}
    if(page!=="home"||q("#premiumRecipes"))return;
    var anchor=q(".home-gift")||q(".order-strip");if(!anchor)return;
    var sec=document.createElement("section");sec.id="premiumRecipes";sec.className="premium-section premium-recipes";
    sec.innerHTML='<div class="shell"><div class="premium-head"><div><p class="premium-kicker">'+esc(recipeText("Shop by recipe","تسوّق حسب الوصفة","Cuisiner avec notre épicerie"))+'</p><h2>'+esc(recipeText("Start with the","ابدأ من","Tout commence"))+' <em>'+esc(recipeText("table.","السفرة.","à table."))+'</em></h2></div><p>'+esc(recipeText("Discover 30 detailed Lebanese recipes in our cookbook. Explore six favourites here, add pantry staples in one click, and see the full collection for more.","اكتشف ٣٠ وصفة لبنانية مفصّلة في كتاب وصفاتنا، وتعرّف هنا إلى ستة أطباق محبوبة مع مكونات المونة المتوفرة في متجرنا.","Découvrez 30 recettes libanaises détaillées. Retrouvez ici six incontournables et ajoutez leurs ingrédients du garde-manger en un clic."))+'</p></div><div class="recipe-grid">'+recipeCards()+'</div><a class="premium-pill" style="margin-top:18px" href="recipes.html">'+esc(recipeText("Explore 30 recipes","اكتشف ٣٠ وصفة","Découvrir les 30 recettes"))+' ↗</a></div>';
    sec.setAttribute("data-no-fr","");
    anchor.before(sec);bindRecipeButtons(sec);
  }

  function hydrateRecipePage(){
    qa("[data-recipe-detail]").forEach(function(card){
      var r=recipes.find(function(x){return x.id===card.dataset.recipeDetail});if(!r)return;
      var items=productsForRecipe(r),price=q("[data-recipe-price]",card);
      if(price){
        price.textContent=items.length
          ?pmoney(items.reduce(function(s,p){return s+Number(cheapestVariant(p).price)},0))
          :txt("Unavailable","غير متاح");
        price.removeAttribute("aria-busy");
      }
      var names=q("[data-recipe-products]",card);
      if(names){
        names.innerHTML=items.length
          ?items.map(function(p){return "<span>"+esc(pname(p))+"</span>"}).join("")
          :"<span>"+esc(txt("Check product availability","تحقّق من توفّر المنتجات"))+"</span>";
      }
      var add=q("[data-recipe-add]",card);
      if(add)add.disabled=!items.length;
    });
  }

  function selectedCollectionProductMarkup(p,index){
    var media=pvisual(p,"selected-collection-image");
    var tag=index===0?txt("Collection favourite","مفضّل من التشكيلة"):txt("Collection pick","مختار من التشكيلة");
    var origin=porigin(p);
    return '<button class="selected-collection-card'+(index===0?" is-lead":"")+'" type="button" data-selected-collection-product="'+esc(p.id)+'"><span class="selected-collection-media">'+media+'<span class="selected-collection-tag">'+esc(tag)+'</span></span><span class="selected-collection-copy">'+(origin?'<small>'+esc(origin)+'</small>':"")+'<strong>'+esc(pname(p))+'</strong><span class="selected-collection-price">'+esc(txt("From ","من "))+pmoney(minPrice(p))+'</span><em>'+esc(txt("View product","عرض المنتج"))+' ↗</em></span></button>';
  }

  function injectShopTools(){
    if((document.body.dataset.page||"")!=="shop")return;
    renderRequestedCollection();
  }

  function renderRequestedCollection(){
    qa("[data-selected-collection]").forEach(function(x){x.remove()});
    var id=new URLSearchParams(location.search).get("collection");if(!id)return;
    var c=collectionById(id);if(!c)return;
    var anchor=q("#shopFeatured")||q("#shop");if(!anchor)return;
    var items=collectionItems(id,8);if(!items.length)return;
    var sec=document.createElement("section");
    sec.className="selected-collection motion-reveal";
    sec.setAttribute("data-selected-collection",id);
    sec.innerHTML='<div class="shell"><div class="selected-collection-head"><div><p class="premium-kicker">'+esc(txt("Selected collection","تشكيلة مختارة"))+'</p><h2>'+esc(isAr()?c.titleAr:c.titleEn)+'</h2><p>'+esc(isAr()?c.copyAr:c.copyEn)+'</p></div><a class="selected-collection-catalogue" href="shop.html#shop">'+esc(txt("Browse full catalogue","تصفّح كل المنتجات"))+' ↗</a></div><div class="selected-collection-grid">'+items.map(selectedCollectionProductMarkup).join("")+'</div></div>';
    anchor.before(sec);
    qa("[data-selected-collection-product]",sec).forEach(function(btn){btn.addEventListener("click",function(){if(typeof openProduct==="function")openProduct(btn.dataset.selectedCollectionProduct)})});
  }

  function openBudgetDialog(){
    if(q("#premiumBudgetDialog"))return;
    var back=document.createElement("div");back.id="premiumBudgetDialog";back.className="premium-dialog-backdrop";
    back.innerHTML='<div class="premium-dialog" role="dialog" aria-modal="true" aria-labelledby="premiumBudgetTitle"><button class="premium-dialog-close" type="button" aria-label="'+esc(txt("Close","إغلاق"))+'">×</button><p class="premium-kicker">'+esc(txt("A pantry within budget","مونة ضمن الميزانية"))+'</p><h2 id="premiumBudgetTitle">'+esc(txt("Give me a good mix.","اختر لي تشكيلة جميلة."))+'</h2><p>'+esc(txt("We will build a varied pantry bundle from current catalogue prices. You can still edit everything in your cart.","سنجهّز تشكيلة متنوعة بحسب أسعار الكتالوج الحالية، ويمكنك تعديل كل شيء في السلة."))+'</p><div class="budget-options"><button data-budget="15">$15</button><button data-budget="25">$25</button><button data-budget="40">$40</button><button data-budget="60">$60</button></div></div>';
    document.body.appendChild(back);
    function close(){back.remove()}
    back.addEventListener("click",function(e){if(e.target===back)close()});
    q(".premium-dialog-close",back).addEventListener("click",close);
    qa("[data-budget]",back).forEach(function(btn){btn.addEventListener("click",function(){buildPantryBudget(Number(btn.dataset.budget));close()})});
  }

  function buildPantryBudget(budget){
    var wanted=[
      ["zaatar","za'atar","za’atar"],["olive oil"],["lentil"],["sumac","semaq"],["honey"],["rice","bulgur"],["cumin"],["molasses","debes"],["olives"]
    ];
    var candidates=[],seen={};
    wanted.forEach(function(terms){var p=findRecipeProduct(terms);if(p&&!seen[p.id]){seen[p.id]=1;candidates.push(p)}});
    var total=0,chosen=[];
    candidates.forEach(function(p){
      var v=cheapestVariant(p),price=Number(v.price);
      if(price>0&&total+price<=budget*1.04){chosen.push({p:p,v:v});total+=price}
    });
    if(!chosen.length){
      safeProducts().slice().sort(function(a,b){return minPrice(a)-minPrice(b)}).some(function(p){
        var v=cheapestVariant(p);if(Number(v.price)<=budget){chosen.push({p:p,v:v});total=Number(v.price);return true}return false
      });
    }
    chosen.forEach(function(x){if(typeof addToCart==="function")addToCart(x.p,x.v,1)});
    track("budget_bundle_added",{budget:budget,total:Number(total.toFixed(2)),items:chosen.map(function(x){return x.p.id})});
    toastPremium(txt("A varied pantry bundle was added. Edit anything you like in the cart.","تمت إضافة تشكيلة متنوعة. يمكنك تعديل أي شيء في السلة."));
  }

  function basketPayload(){
    if(typeof cartRows!=="function")return[];
    return cartRows().map(function(r){return {p:r.p.id,v:r.v.id,q:r.qty}});
  }
  function encodeBasket(rows){try{return btoa(JSON.stringify(rows))}catch(e){return""}}
  function decodeBasket(value){try{return JSON.parse(atob(value))}catch(e){return[]}}

  async function shareUrl(url,title){
    try{
      if(navigator.share){await navigator.share({title:title,url:url});return true}
      if(navigator.clipboard){await navigator.clipboard.writeText(url);toastPremium(txt("Link copied","تم نسخ الرابط"));return true}
    }catch(e){}
    window.prompt(txt("Copy this link","انسخ هذا الرابط"),url);return false
  }

  function shareBasket(){
    var rows=basketPayload();if(!rows.length){toastPremium(txt("Add something to the basket first.","أضف منتجات إلى السلة أولاً."));return}
    var url=new URL(location.href);url.search="";url.hash="";url.searchParams.set("basket",encodeBasket(rows));
    track("basket_shared",{items:rows.length});
    shareUrl(url.toString(),txt("Zayt w Mouneh pantry basket","سلة زيت ومونة"));
  }

  function maybeSharedBasket(){
    var token=new URLSearchParams(location.search).get("basket");if(!token||q(".shared-basket-banner"))return;
    var rows=decodeBasket(token);if(!Array.isArray(rows)||!rows.length)return;
    var bar=document.createElement("div");bar.className="shared-basket-banner";
    bar.innerHTML='<div><strong>'+esc(txt("Someone shared a pantry basket with you.","تمت مشاركة سلة مونة معك."))+'</strong><p>'+esc(txt(rows.length+" selected items. Nothing is added until you choose to load it.",rows.length+" منتجات مختارة. لن تتم إضافتها قبل موافقتك."))+'</p></div><button type="button">'+esc(txt("Load basket","حمّل السلة"))+'</button>';
    var header=q(".site-header");if(header)header.after(bar);else document.body.prepend(bar);
    q("button",bar).addEventListener("click",function(){
      rows.forEach(function(x){
        var p=typeof productById==="function"?productById(x.p):safeProducts().find(function(y){return y.id===x.p});
        if(!p)return;
        var v=typeof variantById==="function"?variantById(p,x.v):p.variants.find(function(y){return y.id===x.v});
        if(v&&typeof addToCart==="function")addToCart(p,v,Math.max(1,Number(x.q)||1));
      });
      track("shared_basket_loaded",{items:rows.length});bar.remove();toastPremium(txt("Shared basket loaded.","تم تحميل السلة المشتركة."));
    });
  }

  function saveLastOrder(){
    var rows=basketPayload();if(!rows.length)return;
    try{localStorage.setItem(LAST_ORDER_KEY,JSON.stringify({at:new Date().toISOString(),items:rows}))}catch(e){}
  }
  function loadLastOrder(){try{return JSON.parse(localStorage.getItem(LAST_ORDER_KEY)||"null")}catch(e){return null}}
  function reorderLast(){
    var last=loadLastOrder();if(!last||!Array.isArray(last.items))return;
    last.items.forEach(function(x){
      var p=typeof productById==="function"?productById(x.p):null;if(!p)return;
      var v=typeof variantById==="function"?variantById(p,x.v):null;if(v&&typeof addToCart==="function")addToCart(p,v,x.q||1);
    });
    track("last_order_reordered",{items:last.items.length});toastPremium(txt("Last basket added again.","تمت إضافة آخر سلة من جديد."));
  }

  function injectGiftPremium(){
    var form=q("#giftForm");if(!form)return;

    if((document.body.dataset.page||"")==="gift"){
      var actions=q(".nav-actions");
      if(actions&&!q(".gift-nav-search",actions)){
        var search=document.createElement("a");
        search.className="gift-nav-search";
        search.href="shop.html#shop";
        search.setAttribute("aria-label",txt("Search the pantry","ابحث في المونة"));
        search.innerHTML='<svg viewBox="0 0 24 24" aria-hidden="true"><circle cx="10.5" cy="10.5" r="6.5"/><path d="m15.5 15.5 5 5"/></svg>';
        actions.prepend(search);
      }
      var menuUtility=q(".menu-utility");
      if(menuUtility&&!q(".gift-menu-language",menuUtility)){
        var menuLang=document.createElement("div");
        menuLang.className="gift-menu-language";
        menuLang.setAttribute("aria-label",txt("Language","اللغة"));
        menuLang.innerHTML='<button type="button" data-gift-lang="en">EN</button><button type="button" data-gift-lang="ar">عربي</button>';
        menuUtility.prepend(menuLang);
        qa("[data-gift-lang]",menuLang).forEach(function(btn){
          btn.classList.toggle("is-active",(isAr()?"ar":"en")===btn.dataset.giftLang);
          btn.addEventListener("click",function(){
            if(typeof applyLanguage==="function")applyLanguage(btn.dataset.giftLang);
            qa("[data-gift-lang]",menuLang).forEach(function(x){x.classList.toggle("is-active",x.dataset.giftLang===btn.dataset.giftLang)});
          });
        });
      }
    }

    if(q("#giftPremiumControls")){updateGiftPreview();return}
    var head=q(".gift-builder-head",form);
    var box=document.createElement("div");box.id="giftPremiumControls";box.className="gift-premium-controls";
    box.innerHTML=
      '<h3>'+esc(txt("Shape the gift","خصّص الهدية"))+'</h3>'+
      '<p>'+esc(txt("Choose a budget, presentation theme and card language. Every detail stays editable before you send the request.","اختر الميزانية وطابع التغليف ولغة البطاقة. كل التفاصيل قابلة للتعديل قبل إرسال الطلب."))+'</p>'+
      '<div class="gift-budget-row" aria-label="'+esc(txt("Quick gift budgets","ميزانيات سريعة"))+'">'+
        '<button type="button" data-gift-budget="25">$25</button>'+
        '<button type="button" data-gift-budget="40">$40</button>'+
        '<button type="button" data-gift-budget="60">$60</button>'+
        '<button type="button" data-gift-budget="100">$100</button>'+
      '</div>'+
      '<div class="gift-personalize-grid">'+
        '<label>'+esc(txt("Theme","الطابع"))+
          '<select id="premiumRibbon">'+
            '<option value="Olive green">'+esc(txt("Olive green","أخضر زيتوني"))+'</option>'+
            '<option value="Natural linen">'+esc(txt("Natural linen","كتان طبيعي"))+'</option>'+
            '<option value="Warm gold">'+esc(txt("Warm gold","ذهبي دافئ"))+'</option>'+
          '</select>'+
        '</label>'+
        '<label>'+esc(txt("Card language","لغة البطاقة"))+
          '<select id="premiumCardLanguage">'+
            '<option value="English">'+esc(txt("English","الإنجليزية"))+'</option>'+
            '<option value="Arabic">العربية</option>'+
            '<option value="Bilingual">'+esc(txt("Bilingual","ثنائية اللغة"))+'</option>'+
          '</select>'+
        '</label>'+
        '<label class="gift-hide-row"><input id="premiumHidePrices" type="checkbox" checked><span>'+esc(txt("Hide prices from the recipient","إخفاء الأسعار عن المستلم"))+'</span></label>'+
      '</div>'+
      '<div class="gift-card-preview" id="giftCardPreview" data-theme="Olive green">'+
        '<small>'+esc(txt("Gift card preview","معاينة بطاقة الهدية"))+'</small><strong></strong><p></p>'+
      '</div>';
    if(head)head.after(box);else form.prepend(box);

    qa("[data-gift-budget]",box).forEach(function(btn){
      btn.addEventListener("click",function(){buildGiftBudget(Number(btn.dataset.giftBudget))});
    });
    ["giftRecipient","giftMessage","giftSender","premiumCardLanguage","premiumRibbon"].forEach(function(id){
      var node=q("#"+id);if(node&&!node.dataset.premiumPreviewBound){
        node.dataset.premiumPreviewBound="1";
        node.addEventListener("input",updateGiftPreview);
        node.addEventListener("change",updateGiftPreview);
      }
    });
    updateGiftPreview();

    if(!form.dataset.premiumSubmitBound){
      form.dataset.premiumSubmitBound="1";
      form.addEventListener("submit",function(){
        var msg=q("#giftMessage"),original=msg?msg.value:"";
        var theme=q("#premiumRibbon"),card=q("#premiumCardLanguage"),hide=q("#premiumHidePrices");
        var extras=[
          "",
          txt("Gift presentation preferences:","تفضيلات تجهيز الهدية:"),
          txt("Theme: ","الطابع: ")+(theme?theme.options[theme.selectedIndex].textContent:"—"),
          txt("Card language: ","لغة البطاقة: ")+(card?card.options[card.selectedIndex].textContent:"—"),
          txt("Hide prices from recipient: ","إخفاء الأسعار عن المستلم: ")+(hide&&hide.checked?txt("Yes","نعم"):txt("No","لا"))
        ].join("\n");
        if(msg)msg.value=(original?original+"\n":"")+extras;
        setTimeout(function(){if(msg)msg.value=original},0);
        track("gift_request_started",{hidePrices:!!(hide&&hide.checked),theme:theme?theme.value:"",cardLanguage:card?card.value:""});
      },true);
    }
  }

  function buildGiftBudget(budget){
    if(typeof giftItems==="undefined")return;
    var wanted=[
      ["zaatar","za'atar"],["olive oil"],["honey"],["sumac","semaq"],["molasses","debes"],["lentil"],["nuts","almond","pistach"],["olives"]
    ],candidates=[],seen={},total=0;
    wanted.forEach(function(terms){var p=findRecipeProduct(terms);if(p&&!seen[p.id]){seen[p.id]=1;candidates.push(p)}});
    giftItems={};
    candidates.forEach(function(p){
      var v=cheapestVariant(p),price=Number(v.price);
      if(price>0&&total+price<=budget*1.04){
        var key=typeof cartKey==="function"?cartKey(p.id,v.id):(p.id+"::"+v.id);
        giftItems[key]={productId:p.id,variantId:v.id,qty:1};total+=price;
      }
    });
    if(typeof saveGiftItems==="function")saveGiftItems();
    if(typeof renderGiftSummary==="function")renderGiftSummary();
    if(typeof renderGiftPickerResults==="function")renderGiftPickerResults();
    updateGiftPreview();track("gift_budget_loaded",{budget:budget,total:Number(total.toFixed(2))});
    toastPremium(txt("Gift basket prepared near your budget. Edit anything you like.","تم تجهيز سلة هدية قريبة من ميزانيتك. يمكنك تعديل أي شيء."));
  }

  function updateGiftPreview(){
    var preview=q("#giftCardPreview");if(!preview)return;
    var recipient=(q("#giftRecipient")||{}).value||txt("Someone special","شخص عزيز");
    var message=(q("#giftMessage")||{}).value||txt("A little taste of Lebanon, chosen for you.","نكهة صغيرة من لبنان، مختارة لك.");
    var sender=(q("#giftSender")||{}).value||txt("With care","بمحبة");
    var theme=(q("#premiumRibbon")||{}).value||"Olive green";
    preview.dataset.theme=theme;
    q("strong",preview).textContent=txt("To ","إلى ")+recipient;
    q("p",preview).textContent=message+"\n— "+sender;
  }

  function storageGuidance(p){
    return typeof verifiedProductValue==="function"?verifiedProductValue(p,"storage"):"";
  }

  function pairingText(p){
    var n=((p.nameEn||"")+" "+(p.category||"")).toLowerCase();
    if(/zaatar|za.?atar/.test(n))return txt("Pairs naturally with olive oil, labneh, eggs and warm bread.","يناسب زيت الزيتون واللبنة والبيض والخبز الدافئ.");
    if(/olive oil/.test(n))return txt("Pair with zaatar, olives, labneh, salads and mezze.","يناسب الزعتر والزيتون واللبنة والسلطات والمازة.");
    if(/honey/.test(n))return txt("Try with tahini, yogurt, nuts, toast or warm herbal tea.","جرّبه مع الطحينة أو اللبن أو المكسرات أو الخبز أو شاي الأعشاب.");
    if(/sumac|semaq/.test(n))return txt("Use with fattoush, onions, grilled foods, salads and mezze.","استخدمه مع الفتوش والبصل والمشاوي والسلطات والمازة.");
    if(/lentil|pulse/.test(n))return txt("Build a meal with rice or bulgur, cumin and olive oil.","حضّر وجبة مع الأرز أو البرغل والكمون وزيت الزيتون.");
    return txt("Explore related pantry products below to build a complete table.","استكشف المنتجات المرتبطة أدناه لتجهيز سفرة متكاملة.");
  }

  function productJsonLd(p){
    var image=pimage(p),url=new URL(location.href);url.searchParams.set("product",p.id);
    return {
      "@context":"https://schema.org","@type":"Product",
      name:p.nameEn,alternateName:p.nameAr||undefined,sku:p.id,
      brand:{"@type":"Brand","name":"Zayt w Mouneh"},
      category:p.category,url:url.toString(),image:image?new URL(image,location.href).toString():undefined,
      offers:(p.variants||[]).map(function(v){return {"@type":"Offer","priceCurrency":"USD","price":Number(v.price).toFixed(2),"url":url.toString()+"#"+encodeURIComponent(v.id)}})
    };
  }

  function enhanceModal(productId){
    var p=typeof productById==="function"?productById(productId):safeProducts().find(function(x){return x.id===productId});if(!p)return;
    var copy=q(".product-modal-copy");if(!copy)return;
    var extras=q(".premium-product-extras",copy);
    if(!extras){extras=document.createElement("div");extras.className="premium-product-extras";var actions=q(".product-modal-actions",copy);if(actions)actions.before(extras);else copy.appendChild(extras)}
    var feedbackUrl="https://wa.me/96181581230?text="+encodeURIComponent(txt("Feedback about ","ملاحظات حول ")+pname(p)+": ");
    var storage=storageGuidance(p);
    var storageBlock=storage?'<div class="premium-product-extra"><span>'+esc(txt("Verified storage information","معلومات الحفظ الموثّقة"))+'</span><p>'+esc(storage)+'</p></div>':"";
    extras.innerHTML=storageBlock+'<div class="premium-product-extra"><span>'+esc(txt("General pairing ideas","أفكار عامة للتقديم"))+'</span><p>'+esc(pairingText(p))+'</p></div><div class="premium-product-extra premium-feedback"><div><span>'+esc(txt("Availability","التوفر"))+'</span><p>'+esc(txt("Availability is rechecked when you place the order through website checkout.","يُعاد التحقق من التوفر عند تقديم الطلب عبر إتمام الطلب في الموقع."))+'</p></div><div class="premium-product-toolbar"><button type="button" data-share-product="'+esc(p.id)+'">'+esc(txt("Share product","شارك المنتج"))+'</button><a href="'+esc(feedbackUrl)+'" target="_blank" rel="noopener">'+esc(txt("Send feedback","أرسل ملاحظتك"))+'</a></div></div>';
    q("[data-share-product]",extras).addEventListener("click",function(){
      var url=new URL(location.href);url.searchParams.set("product",p.id);
      track("product_shared",{product:p.id});shareUrl(url.toString(),pname(p));
    });
    var ld=q("#premiumProductSchema");if(!ld){ld=document.createElement("script");ld.type="application/ld+json";ld.id="premiumProductSchema";document.head.appendChild(ld)}
    ld.textContent=JSON.stringify(productJsonLd(p));
    var origin=porigin(p);var desc=txt("Shop ","تسوّق ")+pname(p)+(origin?" · "+origin:"")+" · "+txt("sizes and prices from the current Zayt w Mouneh catalogue.","الأحجام والأسعار من كتالوج زيت ومونة الحالي.");
    document.title=pname(p)+" | "+txt("Zayt w Mouneh","زيت ومونة");
    var md=q('meta[name="description"]');if(md)md.content=desc;
    var ot=q('meta[property="og:title"]');if(ot)ot.content=pname(p)+" | "+txt("Zayt w Mouneh","زيت ومونة");
    var od=q('meta[property="og:description"]');if(od)od.content=desc;
    track("product_viewed",{product:p.id,category:p.category});
  }

  function restoreMeta(){
    if(typeof applyPageMetadata==="function"){
      applyPageMetadata();
    }else{
      document.title=initialTitle;
      var md=q('meta[name="description"]');if(md)md.content=initialDescription;
      var ot=q('meta[property="og:title"]');if(ot)ot.content=initialOgTitle;
      var od=q('meta[property="og:description"]');if(od)od.content=initialOgDescription;
    }
    var ld=q("#premiumProductSchema");if(ld)ld.remove();
  }

  function wrapCommerceFunctions(){
    try{
      if(typeof renderModal==="function"&&!renderModal._premiumWrapped){
        var baseRender=renderModal;
        renderModal=function(productId,variantId){var out=baseRender(productId,variantId);enhanceModal(productId);return out};
        renderModal._premiumWrapped=true;
      }
      if(typeof closeProduct==="function"&&!closeProduct._premiumWrapped){
        var baseClose=closeProduct;
        closeProduct=function(){var out=baseClose();restoreMeta();return out};
        closeProduct._premiumWrapped=true;
      }
      if(typeof currentModalProduct!=="undefined"&&currentModalProduct&&currentModalProduct.id)enhanceModal(currentModalProduct.id);
      if(typeof addToCart==="function"&&!addToCart._premiumWrapped){
        var baseAdd=addToCart;
        addToCart=function(p,v,qty,increment){var out=baseAdd(p,v,qty,increment);track("cart_added",{product:p.id,variant:v.id,qty:Number(qty)||1});return out};
        addToCart._premiumWrapped=true;
      }
    }catch(e){console.warn("Premium commerce hooks unavailable",e)}
  }

  function injectMoments(){
    if((document.body.dataset.page||"home")!=="home"||q("#pantryMoments"))return;
    var anchor=q(".social-band");if(!anchor)return;
    var sec=document.createElement("section");sec.id="pantryMoments";sec.className="premium-section pantry-moments";
    var pics=[
      ["extra-virgin-olive-oil",txt("Olive oil & the table","زيت الزيتون والسفرة")],
      ["zaatar-baladi-extra",txt("Zaatar mornings","صباحات الزعتر")],
      ["flower-honey",txt("Something sweet","لمسة حلوة")]
    ];
    sec.innerHTML='<div class="shell"><div class="premium-head"><div><p class="premium-kicker">'+esc(txt("Pantry moments","لحظات من المونة"))+'</p><h2>'+esc(txt("Food that feels","مونة تشبه"))+' <em>'+esc(txt("familiar.","البيت."))+'</em></h2></div><p>'+esc(txt("Follow the pantry for seasonal ideas, shop updates and everyday ways to bring Lebanese staples to the table.","تابع المونة لأفكار الموسم وأخبار المحل وطرق يومية لتقديم الأساسيات اللبنانية على السفرة."))+'</p></div><div class="moments-grid">'+pics.map(function(x){var p=safeProducts().find(function(item){return item.id===x[0]}),media=pvisual(p,"moment-product-image");return '<a class="moment-card" href="https://instagram.com/zaytwmouneh" target="_blank" rel="noopener">'+media+'<span>'+esc(x[1])+' ↗</span></a>'}).join("")+'</div><a class="moments-cta" href="https://instagram.com/zaytwmouneh" target="_blank" rel="noopener">@zaytwmouneh · '+esc(txt("Instagram","إنستغرام"))+' ↗</a></div>';
    anchor.before(sec);
  }

  function injectAvailabilityNotes(){
    qa(".product-card").forEach(function(card){
      if(card.querySelector(".premium-availability"))return;
      var actions=card.querySelector(".product-actions");if(!actions)return;
      var note=document.createElement("span");note.className="premium-availability";note.textContent=txt("Availability rechecked at checkout","يُعاد التحقق من التوفر عند إتمام الطلب");actions.before(note);
    });
  }

  function observeProductGrid(){
    var grid=q(".product-grid");if(!grid)return;
    injectAvailabilityNotes();
    new MutationObserver(function(){injectAvailabilityNotes()}).observe(grid,{childList:true,subtree:false});
  }

  function localBusinessSchema(){
    // The homepage already provides canonical, server-rendered business data.
    if(q("#premiumBusinessSchema")||q("#zwmBusinessSchema"))return;
    var data={
      "@context":"https://schema.org","@id":"https://zaytwmouneh.com/#business",
      "@type":["Store","OnlineStore"],
      "name":"Zayt W Mouneh","alternateName":["زيت ومونة","Zayt w Mouneh"],
      "description":"Shop Lebanese mouneh, olive oil, zaatar, honey, spices and pantry gifts online, with delivery across Lebanon.",
      "url":"https://zaytwmouneh.com/","logo":"https://zaytwmouneh.com/favicon.jpg",
      "foundingDate":"2006","telephone":"+96181581230","currenciesAccepted":"USD",
      "areaServed":{"@type":"Country","name":"Lebanon"},
      "address":{"@type":"PostalAddress","addressLocality":"Sebline","addressCountry":"LB"},
      "sameAs":["https://instagram.com/zaytwmouneh"],
      "hasOfferCatalog":{"@type":"OfferCatalog","name":"Lebanese pantry catalogue","url":"https://zaytwmouneh.com/shop"}
    };
    var s=document.createElement("script");s.type="application/ld+json";s.id="premiumBusinessSchema";s.textContent=JSON.stringify(data);document.head.appendChild(s);
  }

  function bindOrderMemory(){
    var f=q("#orderForm");if(f)f.addEventListener("submit",function(){saveLastOrder();track("whatsapp_order_started",{items:basketPayload().length})},true);
  }

  function refreshLanguage(){
    var seasonal=q(".premium-seasonal");if(seasonal)seasonal.remove();
    injectSeasonal();
    qa(".premium-recipes-nav").forEach(function(x){x.textContent=txt("Recipes","وصفات")});
    qa(".premium-recipes-footer").forEach(function(x){x.textContent=txt("Recipes & table ideas","وصفات وأفكار للمائدة")});
    var sections=["#premiumCollections","#premiumProvenance","#premiumRecipes","#premiumShopTools","#pantryMoments"];
    var any=sections.some(function(sel){return !!q(sel)});
    if(any){
      sections.forEach(function(sel){var n=q(sel);if(n)n.remove()});
      injectCollections();injectProvenance();injectRecipes();injectShopTools();injectMoments();
    }
    var old=q("#giftPremiumControls");
    if(old){
      var oldTheme=(q("#premiumRibbon")||{}).value||"Olive green";
      var oldCard=(q("#premiumCardLanguage")||{}).value||"English";
      var oldHide=q("#premiumHidePrices")?q("#premiumHidePrices").checked:true;
      old.remove();
      injectGiftPremium();
      if(q("#premiumRibbon"))q("#premiumRibbon").value=oldTheme;
      if(q("#premiumCardLanguage"))q("#premiumCardLanguage").value=oldCard;
      if(q("#premiumHidePrices"))q("#premiumHidePrices").checked=oldHide;
    }else{
      injectGiftPremium();
    }
    hydrateRecipePage();
    qa("[data-gift-lang]").forEach(function(x){x.classList.toggle("is-active",x.dataset.giftLang===(isAr()?"ar":"en"))});
    updateGiftPreview();
  }

  function init(){
    if(window.__ZWM_PREMIUM_BOUND)return;
    window.__ZWM_PREMIUM_BOUND=true;
    document.documentElement.classList.add("premium-ui");
    wrapCommerceFunctions();
    injectNavigation();
    injectSeasonal();
    injectCollections();
    injectProvenance();
    injectRecipes();
    injectShopTools();
    injectGiftPremium();
    injectMoments();
    maybeSharedBasket();
    observeProductGrid();
    localBusinessSchema();
    bindOrderMemory();
    bindRecipeButtons(document);
    // Coalesce language/direction mutations before rebuilding premium sections.
    var languageRefreshTimer=null;
    new MutationObserver(function(muts){
      if(!muts.some(function(m){return m.attributeName==="lang"||m.attributeName==="dir"}))return;
      if(languageRefreshTimer!==null)return;
      languageRefreshTimer=setTimeout(function(){
        languageRefreshTimer=null;
        refreshLanguage();
      },0);
    }).observe(document.documentElement,{attributes:true,attributeFilter:["lang","dir"]});
  }

  if(document.readyState==="loading")document.addEventListener("DOMContentLoaded",init);
  else init();
})();


/* Native HD media: stream directly, retain a poster and manual playback. */
(function(){
  function loadShopHeroVideo(){
    if(window.__ZWM_HOME_VIDEO_BOUND)return;
    var video=document.getElementById("shopHeroVideo");
    if(!video)return;
    window.__ZWM_HOME_VIDEO_BOUND=true;
    var button=document.getElementById("homeVideoPlayback");
    var visible=true,manual=false;
    video.muted=true;
    video.defaultMuted=true;
    video.playsInline=true;
    video.autoplay=!shouldLimitHeroMedia();
    video.preload=shouldLimitHeroMedia()?"none":"metadata";
    function play(){
      if(!visible||document.hidden||(!manual&&shouldLimitHeroMedia()))return;
      if(video.readyState===0){try{video.load()}catch(e){}}
      var attempt=video.play();
      if(attempt&&attempt.catch)attempt.catch(function(){if(button)button.hidden=false;});
    }
    video.addEventListener("loadeddata",function(){video.classList.add("is-ready");});
    video.addEventListener("canplay",play);
    video.addEventListener("stalled",function(){if(visible&&!document.hidden)setTimeout(play,250);});
    video.addEventListener("playing",function(){video.classList.add("is-ready");if(button)button.hidden=true;});
    video.addEventListener("pause",function(){if(button)button.hidden=false;});
    video.addEventListener("error",function(){if(button)button.hidden=false;});
    if(button)button.addEventListener("click",function(){manual=true;play();});
    if("IntersectionObserver" in window)new IntersectionObserver(function(entries){
      visible=entries[0].isIntersecting;
      if(visible)play();else video.pause();
    },{threshold:.05}).observe(video);
    document.addEventListener("visibilitychange",function(){if(document.hidden)video.pause();else play();});
    window.addEventListener("pageshow",play);
    play();
  }
  if(document.readyState==="loading")document.addEventListener("DOMContentLoaded",loadShopHeroVideo,{once:true});
  else loadShopHeroVideo();
})();
