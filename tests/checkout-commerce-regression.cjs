const fs=require("node:fs");
const assert=require("node:assert/strict");
const path=require("node:path");

const root=process.cwd();
const pub=path.join(root,"public");
const read=name=>fs.readFileSync(path.join(pub,name),"utf8");
const checkoutHtml=read("checkout.html");
const checkoutJs=read("checkout.js");
const commerceCss=read("commerce-v1.css");
const orderJs=read("order.js");
const customerOrders=read("customer-orders-v1.js");
const commerceJs=read("commerce-v1.js");
const migration=fs.readFileSync(path.join(root,"supabase","migrations","20261004153222_native_checkout_orders_v1.sql"),"utf8");

assert(checkoutHtml.includes("Cash on Delivery"),"checkout must present Cash on Delivery");
assert(checkoutHtml.includes("Pay the final order total when your delivery arrives."),"checkout must explain COD");
assert(checkoutHtml.includes('id="paymentWhish"')&&checkoutHtml.includes('id="paymentCod"'),"checkout must offer both supported payment methods");
assert(checkoutHtml.includes('id="summaryPaymentMethod"'),"summary must show chosen method");
assert(checkoutHtml.includes("checkout-pay-note"),"checkout total must explain when payment is due");
assert(checkoutHtml.includes('id="summaryGift"'),"gift metadata summary slot missing");
assert(checkoutHtml.includes('id="cartIssueBox"'),"cart integrity alert missing");
assert(!checkoutHtml.includes("More payment methods can be added later"),"developer payment roadmap copy returned");
assert(!/Visa|Mastercard|Apple Pay|Google Pay|Stripe|PayPal|OMT/.test(checkoutHtml),"unimplemented payment method shown in checkout");
assert((checkoutHtml.match(/name="checkoutPayment"/g)||[]).length===2,"payment must have exactly two radio choices");

assert(/font-size:16px/.test(commerceCss),"checkout controls must use a mobile-safe 16px font");
for(const token of ["checkout-field-error","summary-item-photo","checkout-cart-issue","checkout-pay-note"])assert(commerceCss.includes(token),"missing commerce style: "+token);

for(const token of [
  "AbortController","controller.abort()","20000","networkError.retryable=true",
  "cartIssues","invalid_quantity","normalizePhone","validateCheckout",
  "checkout-field-error","summary-item-photo",'payment_method:selectedPayment()',
  "request_id:a.request_id","sessionStorage.setItem(REQUEST_KEY",
  'location.replace("/order?ref="'
])assert(checkoutJs.includes(token),"checkout hardening token missing: "+token);

const submitCall='rpc("zwm_checkout",{action:"submit",p:payload})';
assert.equal((checkoutJs.split(submitCall).length-1),2,"network retry must reuse the exact checkout payload");
assert(checkoutJs.indexOf("if(!result||!result.reference)")<checkoutJs.indexOf('remove(state.kind==="gift"?GIFT_KEY:CART_KEY)'),"cart must not clear before definite order success");
assert(checkoutJs.includes("Your cart changed or contains invalid data."),"stale cart review path missing");
assert(checkoutJs.includes("Impossible de passer la commande"),"French checkout failure copy missing");
assert(checkoutJs.includes("We couldn’t place the order right now. Your cart and details are still here"),"safe generic failure copy missing");

assert(orderJs.includes('tr("Cash on Delivery","الدفع عند الاستلام","Paiement à la livraison")'),"order COD label localization missing");
assert(orderJs.includes('tr("Due on delivery","مستحق عند الاستلام","À payer à la livraison")'),"COD pending state must mean due on delivery");
assert(orderJs.includes("Commande reçue"),"French order status copy missing");
assert(orderJs.includes("We received your order. We’ll prepare it and contact you only if needed."),"confirmation next-step copy missing");
assert(orderJs.includes('location.href="/shop?open=cart"'),"reorder must use clean shop route");
assert(!customerOrders.includes("/order.html?ref="),"customer order history still links to .html order URL");
assert(!customerOrders.includes("/shop.html"),"customer order history still links to .html shop URL");
assert(!commerceJs.includes("/order.html?ref="),"native account order enhancer still links to .html order URL");

assert(migration.includes("orders_idempotency_key_uidx"),"database idempotency unique index missing");
assert(migration.includes("create unique index if not exists orders_idempotency_key_uidx"),"database idempotency must be unique");
assert(migration.includes("where idempotency_key=req"),"checkout RPC must look up an existing request key");
assert(migration.includes("if found then"),"checkout RPC must return an existing idempotent order");
assert(migration.includes("payment_method"),"checkout RPC payment validation missing");
assert(migration.includes("cash_on_delivery"),"server must enforce COD reality");

const whishMigration=fs.readFileSync(path.join(root,"supabase","migrations","20261216195624_enable_manual_whish_checkout_payment.sql"),"utf8");
assert(whishMigration.includes("not in ('cash_on_delivery','whish')"),"server must allow only supported payment methods");
assert(whishMigration.includes("payment_method=coalesce(p->>'payment_method','cash_on_delivery')"),"server must persist chosen payment method");
assert(checkoutJs.includes('m.code==="whish"&&m.active===true'),"Electronic payment must be enabled by server configuration");
assert(checkoutJs.includes('selectedPayment()==="whish"?T[state.lang].electronicPaymentDue'),"Electronic payment summary must explain manual payment");
assert(read("admin.js").includes('paymentMethodLabel(order.payment_method)'),"admin must display chosen payment method");
const adminJs=read("admin.js");
for(const source of [checkoutHtml,checkoutJs,commerceCss,orderJs,adminJs])assert(!/Whish Money|ويش موني|Logo_Whish|payment-brand-whish/i.test(source),"Provider-specific customer-facing branding returned");
for(const label of ["Electronic payment","الدفع الإلكتروني","Paiement électronique"])assert(checkoutJs.includes(label)&&orderJs.includes(label),"Electronic payment translation missing: "+label);
assert(checkoutJs.includes("No payment is taken now."),"Manual payment must not imply automatic charging");
assert(checkoutHtml.includes("We will contact you to arrange"),"Manual payment contact instructions missing");
assert(checkoutHtml.includes('data-i18n="electronicPayment"')&&checkoutHtml.includes('data-i18n="electronicPaymentHelp"'),"Checkout must use provider-neutral translation keys");
assert(checkoutJs.includes('selectedPayment()==="whish"?"electronicPayment":"cod"'),"Checkout summary must use the provider-neutral translation");
assert(adminJs.includes('return "Electronic payment";'),"Admin payment label must be provider-neutral");
assert(checkoutHtml.includes('#checkoutRewards :is(.reward-guest,.reward-balance) strong')&&checkoutHtml.includes('#checkoutRewards :is(.reward-guest,.reward-balance) small'),"Reward estimate and supporting copy must have separate layout rules");
assert(checkoutHtml.includes('#checkoutRewards :is(.reward-guest,.reward-balance)>a{width:100%}'),"Reward account action must fit on narrow phones");
assert(checkoutHtml.includes('class="commerce-footer-brand"'),"Checkout footer must keep compact branding");
assert(checkoutHtml.includes('.commerce-footer{margin-top:0;'),"Checkout footer must avoid duplicate vertical spacing");
const rewardsJs=read("mouneh-rewards-v8.js");
assert(rewardsJs.includes('function maintainPointsButton(){\n    if(document.body?.dataset.page==="checkout")'),"Checkout must not recreate the floating points button");
assert(commerceCss.includes('#cartDrawer #orderForm #mounehCheckoutRewards{display:none!important}'),"Native basket must not repeat the checkout rewards card");
assert(checkoutHtml.includes('id="checkoutRewards"')&&checkoutJs.includes('id="checkoutWallet"'),"Dedicated checkout must retain rewards and voucher selection");
assert(checkoutHtml.includes('#summaryItems{display:grid;gap:0;max-height:none;overflow:visible;'),"Checkout items must use page scrolling rather than a nested list");
assert(checkoutHtml.includes('grid-row:1/3;grid-column:1;'),"Checkout thumbnail should span the compact item row");
assert(checkoutHtml.includes('.summary-item.no-photo .checkout-item-controls{grid-column:1/-1}'),"Missing product photos must not break controls");
assert(checkoutHtml.includes('.checkout-item-controls button{min-height:44px;min-width:44px}'),"Mobile checkout edits need accessible touch targets");
console.log("Checkout commerce regression passed: supported payment methods, mobile form safety, cart integrity, idempotent retry, confirmation and clean routes.");
