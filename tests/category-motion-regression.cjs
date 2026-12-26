'use strict';
const fs=require('node:fs'),assert=require('node:assert/strict');
const {JSDOM}=require('jsdom');
const index=fs.readFileSync('public/index.html','utf8');
const css=fs.readFileSync('public/category-motion-v1.css','utf8');
const js=fs.readFileSync('public/category-motion-v1.js','utf8');
(async()=>{
 const dom=new JSDOM(index,{url:'https://zaytwmouneh.com/',runScripts:'outside-only',pretendToBeVisual:true});
 const w=dom.window,d=w.document;
 w.matchMedia=()=>({matches:true,addEventListener(){}});
 w.eval(js);
 const root=d.getElementById('categoryMotion'),slides=[...root.querySelectorAll('.cm-slide')];
 assert.equal(slides.length,4);assert.equal(root.querySelector('[data-cm-action="pause"]').getAttribute('aria-pressed'),'true');
 const active=()=>root.querySelector('.cm-slide.is-active');
 const check=(category)=>{assert.equal(active().dataset.motionCategory,category);assert.equal(root.querySelectorAll('.cm-slide.is-active').length,1);assert.equal(active().hasAttribute('aria-hidden'),false);for(const s of slides.filter(s=>s!==active())){assert.equal(s.getAttribute('aria-hidden'),'true');assert.equal(s.tabIndex,-1)}};
 check('Olive Oil');
 root.querySelector('[data-cm-action="next"]').click();check('Honey');
 root.querySelector('[data-cm-index="3"]').click();check('Spices');
 root.querySelector('[data-cm-action="prev"]').click();check('Mouneh');
 root.dispatchEvent(new w.KeyboardEvent('keydown',{key:'ArrowRight',bubbles:true}));check('Spices');
 for(const slide of slides){
   assert.ok(slide.getAttribute('href').startsWith('/shop?category='));
   const sprite=slide.querySelector('.cm-portrait').style.getPropertyValue('--sprite').match(/url\(['"]?(.*?)['"]?\)/)[1];
   assert.ok(fs.statSync('public'+sprite).size<250000);assert.equal(slide.querySelectorAll('.cm-angle').length,3);
   assert.equal(slide.querySelectorAll('h2 [data-hero-lang]').length,3);
 }
 d.documentElement.lang='ar';await new Promise(resolve=>w.setTimeout(resolve,0));
 assert.equal(root.querySelector('[data-cm-action="next"]').getAttribute('aria-label'),'القسم التالي');
 assert.ok(css.includes('prefers-reduced-motion:reduce'));assert.ok(css.includes('touch-action:pan-y'));
 dom.window.close();console.log('PASS: category hero assets, navigation, localized controls, keyboard and reduced-motion state.');
})().catch(e=>{console.error(e);process.exitCode=1});
