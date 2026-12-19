// Use the existing shared push worker; never replace it with a competing registration.
if('serviceWorker' in navigator && window.isSecureContext){
 const register=()=>navigator.serviceWorker.getRegistration('/').then(existing=>existing||navigator.serviceWorker.register('/admin-sw.js',{scope:'/',updateViaCache:'none'})).catch(()=>{});
 if(document.readyState==='complete')register();else window.addEventListener('load',register,{once:true});
}
