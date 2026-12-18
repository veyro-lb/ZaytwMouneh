// Register after page load without blocking storefront initialization.
if('serviceWorker' in navigator && window.isSecureContext){
 const register=()=>navigator.serviceWorker.register('/sw.js',{scope:'/'}).catch(()=>{});
 if(document.readyState==='complete')register();else window.addEventListener('load',register,{once:true});
}