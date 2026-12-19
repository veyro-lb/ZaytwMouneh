"use strict";
const fs=require("node:fs"),assert=require("node:assert/strict"),vm=require("node:vm");
const read=p=>fs.readFileSync(p,"utf8");
const src=read("public/products-data.js");
const sandbox=vm.createContext({window:{}},{codeGeneration:{strings:false,wasm:false}});
vm.runInContext(src+"\n;window.items=PRODUCTS_DATA",sandbox,{timeout:3000});
const reference=sandbox.window.items;
const raw=JSON.parse(src.split("const PRODUCTS_DATA=")[1].split("];")[0]+"]");
const rows=new Map(raw.map(p=>[p.id,p]));
const labels=JSON.parse(read("android/app/src/main/assets/native/display-labels.json"));
const offline=JSON.parse(read("android/app/src/main/assets/native/catalogue.json")).items;
for(const [id,fields] of Object.entries(labels))for(const [key,[before,after]] of Object.entries(fields)){
 const p=rows.get(id);if((p[key]||"")===before)p[key]=after;
}
for(const [alias,target] of [["barly-flour","barley-flour"],["bezer-el-kettan","bezer-al-ketan"]]){
 const a=rows.get(alias),p=rows.get(target);if(!a||!p)continue;
 for(const v of a.variants)if(!p.variants.some(x=>x.id===v.id))p.variants.push(v);
 rows.delete(alias);
}
if(rows.has("secar-nabat"))rows.delete("sekar-nabet");
assert.equal(reference.length,rows.size);
let variants=0,multi=0;
for(const p of reference){
 const product=rows.get(p.id);
 assert(product&&/^[a-z0-9][a-z0-9_-]{0,99}$/.test(p.id),p.id);
 const item=offline.find(x=>x.id===p.id);assert(item,p.id);
 for(const [k,lang] of [["nameEn","en"],["nameAr","ar"],["nameFr","fr"]])assert.equal(product[k]||"",item[lang],p.id+" "+lang);
 const prices=v=>Array.from(v,x=>JSON.stringify([x.id,x.price,!!x.quoteOnly])).sort();
 assert.deepEqual(prices(product.variants),prices(p.variants),p.id);
 variants+=p.variants.length;if(p.variants.length>1)multi++;
}
console.log("Catalogue comparison",reference.length,"products",variants,"variants",multi,"multi-size");
