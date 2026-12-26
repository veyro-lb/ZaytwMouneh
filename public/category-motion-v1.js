/* Three-view photo illusion; no WebGL, video, framework or remote runtime. */
(function(){
  'use strict';
  const root=document.getElementById('categoryMotion');
  if(!root)return;
  const surface=root.querySelector('.cm-surface'),track=root.querySelector('.cm-slides');
  const slides=Array.from(root.querySelectorAll('.cm-slide')),dots=Array.from(root.querySelectorAll('[data-cm-index]'));
  const controls=root.querySelector('.cm-controls'),pause=root.querySelector('[data-cm-action="pause"]');
  const reduced=window.matchMedia('(prefers-reduced-motion: reduce)');
  const fine=window.matchMedia('(hover: hover) and (pointer: fine)');
  let active=0,paused=reduced.matches||Boolean(navigator.connection&&navigator.connection.saveData),visible=true,hovered=false,focused=false,timer=0,frame=0,gesture=null,blockClick=false,leaveTimer=0;
  const copy={en:['Previous category','Next category','Pause category animation','Play category animation','Choose a category'],ar:['القسم السابق','القسم التالي','إيقاف الحركة','تشغيل الحركة','اختر قسمًا'],fr:['Catégorie précédente','Catégorie suivante','Mettre en pause','Lancer l’animation','Choisir une catégorie']};
  const getLocale=()=>String(document.documentElement.lang||'en').split('-')[0];
  function labels(){
    const locale=getLocale(),words=copy[locale]||copy.en;
    root.querySelector('[data-cm-action="prev"]').setAttribute('aria-label',words[0]);
    root.querySelector('[data-cm-action="next"]').setAttribute('aria-label',words[1]);
    pause.setAttribute('aria-label',words[paused?3:2]);pause.setAttribute('aria-pressed',String(paused));
    pause.firstElementChild.textContent=paused?'▶':'Ⅱ';
    root.querySelector('.cm-dots').setAttribute('aria-label',words[4]);
    dots.forEach(d=>d.setAttribute('aria-label',d.getAttribute('data-label-'+locale)||d.getAttribute('data-label-en')));
  }
  function resetArt(slide){
    const art=slide.querySelector('.cm-portrait');
    ['--lift-x','--lift-y','--lean','--yaw','--left-opacity','--front-opacity','--right-opacity','--shadow-x'].forEach(p=>art.style.removeProperty(p));delete art.dataset.angle;
  }
  function schedule(){
    clearTimeout(timer);timer=0;root.dataset.playing=String(!paused&&!reduced.matches&&visible&&!document.hidden);
    if(!paused&&!reduced.matches&&visible&&!document.hidden&&!hovered&&!focused)timer=setTimeout(()=>show(active+1,1),6100);
  }
  function show(index,direction){
    index=(index+slides.length)%slides.length;
    if(index===active){schedule();return}
    const prev=slides[active],next=slides[index];
    clearTimeout(leaveTimer);
    slides.forEach(s=>{s.classList.remove('is-leaving','is-reverse');resetArt(s)});
    if(direction<0){prev.classList.add('is-reverse');next.classList.add('is-reverse')}
    // Capture the incoming starting point before applying its active state.
    void next.offsetWidth;
    prev.classList.remove('is-active');prev.classList.add('is-leaving');
    prev.setAttribute('aria-hidden','true');prev.tabIndex=-1;
    next.classList.add('is-active');next.removeAttribute('aria-hidden');next.removeAttribute('tabindex');
    active=index;surface.style.setProperty('--cm-tone',next.dataset.tone);
    dots.forEach((d,i)=>d.setAttribute('aria-pressed',String(i===active)));
    leaveTimer=setTimeout(()=>prev.classList.remove('is-leaving','is-reverse'),700);
    schedule();
  }
  function manual(index,dir){paused=true;labels();show(index,dir)}
  controls.hidden=false;labels();
  controls.addEventListener('click',e=>{
    const b=e.target.closest('button');if(!b)return;
    if(b.dataset.cmAction==='pause'){paused=!paused;labels();schedule();return}
    if(b.dataset.cmAction==='prev'){manual(active-1,-1);return}
    if(b.dataset.cmAction==='next'){manual(active+1,1);return}
    if(b.hasAttribute('data-cm-index')){const i=Number(b.dataset.cmIndex);manual(i,i<active?-1:1)}
  });
  root.addEventListener('keydown',e=>{
    if(e.key!=='ArrowLeft'&&e.key!=='ArrowRight')return;
    e.preventDefault();const direction=e.key==='ArrowLeft'?-1:1;const onSlide=e.target.closest('.cm-slide');manual(active+direction,direction);if(onSlide)slides[active].focus();
  });
  root.addEventListener('mouseenter',()=>{hovered=true;schedule()});
  root.addEventListener('mouseleave',()=>{hovered=false;resetArt(slides[active]);schedule()});
  root.addEventListener('focusin',()=>{focused=true;schedule()});
  root.addEventListener('focusout',e=>{if(!root.contains(e.relatedTarget)){focused=false;schedule()}});
  track.addEventListener('pointermove',e=>{
    if(reduced.matches||!fine.matches||e.pointerType==='touch')return;
    const x=e.clientX,y=e.clientY,slide=slides[active];cancelAnimationFrame(frame);
    frame=requestAnimationFrame(()=>{
      if(slides[active]!==slide)return;
      const box=track.getBoundingClientRect(),u=Math.max(-1,Math.min(1,(x-box.left)/box.width*2-1)),v=Math.max(-1,Math.min(1,(y-box.top)/box.height*2-1));
      const art=slide.querySelector('.cm-portrait');
      // Choose a stable photo angle with hysteresis, rather than leaving two
      // photographed silhouettes partially visible during a stationary hover.
      let angle=art.dataset.angle||'front';
      if(u<-.52)angle='left';else if(u>.52)angle='right';
      else if(Math.abs(u)<.37||(angle==='left'&&u>0)||(angle==='right'&&u<0))angle='front';
      art.dataset.angle=angle;
      art.style.setProperty('--front-opacity',angle==='front'?'1':'0');
      art.style.setProperty('--left-opacity',angle==='left'?'1':'0');
      art.style.setProperty('--right-opacity',angle==='right'?'1':'0');
      art.style.setProperty('--yaw',(u*9).toFixed(1)+'deg');
      art.style.setProperty('--lift-x',(u*12).toFixed(1)+'px');art.style.setProperty('--lift-y',(v*8).toFixed(1)+'px');
      art.style.setProperty('--lean',(u*2).toFixed(2)+'deg');art.style.setProperty('--shadow-x',(u*-10).toFixed(1)+'px');
    });
  },{passive:true});
  track.addEventListener('pointerleave',()=>{cancelAnimationFrame(frame);resetArt(slides[active])},{passive:true});
  track.addEventListener('pointerdown',e=>{if(e.pointerType==='touch')gesture={x:e.clientX,y:e.clientY,id:e.pointerId}},{passive:true});
  track.addEventListener('pointercancel',()=>{gesture=null},{passive:true});
  track.addEventListener('pointerup',e=>{
    if(!gesture||gesture.id!==e.pointerId)return;
    const dx=e.clientX-gesture.x,dy=e.clientY-gesture.y;gesture=null;
    if(Math.abs(dx)>45&&Math.abs(dx)>Math.abs(dy)*1.3){blockClick=true;manual(active+(dx<0?1:-1),dx<0?1:-1);setTimeout(()=>{blockClick=false},450)}
  },{passive:true});
  track.addEventListener('click',e=>{if(blockClick){e.preventDefault();e.stopPropagation();blockClick=false}},true);
  document.addEventListener('visibilitychange',schedule);
  if('IntersectionObserver'in window)new IntersectionObserver(entries=>{visible=entries[0].isIntersecting;schedule()},{threshold:.25}).observe(root);
  if(reduced.addEventListener)reduced.addEventListener('change',()=>{if(reduced.matches){paused=true;resetArt(slides[active])}labels();schedule()});
  new MutationObserver(labels).observe(document.documentElement,{attributes:true,attributeFilter:['lang','dir']});
  // Warm the remaining category assets after the first paint, without forcing video or 3D downloads.
  if(!(navigator.connection&&navigator.connection.saveData)){
    const warm=()=>slides.slice(1).forEach(s=>{const p=s.querySelector('.cm-portrait').style.getPropertyValue('--sprite');const url=p.match(/url\(['"]?(.*?)['"]?\)/);if(url){const img=new Image();img.src=url[1]}});
    if('requestIdleCallback'in window)requestIdleCallback(warm,{timeout:1800});else setTimeout(warm,900);
  }
  schedule();
})();
