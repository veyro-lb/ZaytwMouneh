-- Admin-only approved substitution. Quotes do not change any data.
begin;
create or replace function private.zwm_replace_order_item(
  p_reference text,p_index integer,p_product_id text,p_variant_id text,p_qty integer,
  p_expected_updated_at timestamptz,p_apply boolean,p_customer_approved boolean,p_expected_total numeric
) returns jsonb language plpgsql security definer set search_path='' as $fn$
declare
  o public.orders%rowtype; l mouneh.order_links%rowtype;
  prod jsonb; v jsonb; old_item jsonb; new_item jsonb; new_items jsonb; x jsonb;
  old_sum numeric; new_sum numeric; new_total numeric; old_weight numeric:=0; new_weight numeric;
  rate numeric; boost numeric; item_category text; replacement_category text; old_category text;
  old_boost numeric; new_boost numeric; price numeric; stamp timestamptz; event jsonb;
  linked boolean;
begin
  if auth.uid() is null or not exists(select 1 from public.admin_users where user_id=auth.uid()) then
    raise exception 'Owner access required.' using errcode='42501';
  end if;
  if p_reference is null or p_index is null or p_index<0 or p_qty is null or p_qty not between 1 and 999
     or p_expected_updated_at is null or p_product_id is null or p_variant_id is null then raise exception 'Choose a valid replacement and refresh the order.'; end if;
  if p_apply is distinct from false and p_customer_approved is distinct from true then raise exception 'Customer approval is required.'; end if;
  select * into o from public.orders where reference=p_reference for update;
  if not found then raise exception 'Order not found.'; end if;
  if o.updated_at is distinct from p_expected_updated_at then raise exception 'Order changed elsewhere. Refresh and review again.'; end if;
  if o.status not in ('new','confirmed','preparing') or o.payment_status is distinct from 'pending' or o.kind is distinct from 'order' or o.currency is distinct from 'USD' then
    raise exception 'Only unpaid, undispatched USD pantry orders can be replaced.';
  end if;
  if coalesce(o.discount_total,0)<>0 or coalesce(o.reward_discount,0)<>0 or coalesce((o.extra->>'mouneh_discount')::numeric,0)<>0 then
    raise exception 'Orders with discounts or vouchers require separate review.';
  end if;
  if jsonb_typeof(o.items) is distinct from 'array' then raise exception 'Invalid original items.'; end if;
  old_item:=o.items->p_index;
  if old_item is null then raise exception 'Original item is missing.'; end if;
  if old_item->>'product_id'=p_product_id and old_item->>'variant_id'=p_variant_id and (old_item->>'qty')::integer=p_qty then raise exception 'Choose a different product, size or quantity.'; end if;
  select c.payload into prod from mouneh.catalog c where c.product_id=p_product_id;
  select coalesce(prod,'{}'::jsonb)||a.payload||jsonb_build_object('_action',a.action) into prod from public.product_overrides a where a.product_id=p_product_id;
  if not found then select payload into prod from mouneh.catalog where product_id=p_product_id; end if;
  if prod is null or prod->>'id' is distinct from p_product_id or prod->>'_action'='hide' or prod->>'status' in ('draft','hidden') or coalesce(prod->>'availability','in_stock')<>'in_stock' or prod->>'deleted'='true' then raise exception 'Replacement is unavailable.'; end if;
  select value into v from jsonb_array_elements(prod->'variants') where value->>'id'=p_variant_id limit 1;
  if v is null or v->>'price' is null or coalesce((v->>'quoteOnly')::boolean,false) then raise exception 'Choose a priced replacement size.'; end if;
  price:=(v->>'price')::numeric;
  if price<0 or price>100000 or price<>round(price,2) then raise exception 'Invalid replacement price.'; end if;
  replacement_category:=prod->>'category';
  new_item:=jsonb_build_object('product_id',p_product_id,'variant_id',p_variant_id,'name',coalesce(prod->>'nameEn',p_product_id),'size',coalesce(v->>'sizeEn',''),'qty',p_qty,'unit_price',price,'subtotal',round(price*p_qty,2));
  select sum((i->>'subtotal')::numeric) into old_sum from jsonb_array_elements(o.items) i;
  if old_sum is null or old_sum is distinct from o.subtotal or round(old_sum+coalesce(o.delivery_fee,0),2) is distinct from o.total then raise exception 'Original order totals need review.'; end if;
  new_items:=jsonb_set(o.items,array[p_index::text],new_item,false);
  new_sum:=round(old_sum-(old_item->>'subtotal')::numeric+(new_item->>'subtotal')::numeric,2);
  new_total:=round(new_sum+coalesce(o.delivery_fee,0),2);
  -- Existing claim tokens, member IDs and point awards must remain intact.
  select * into l from mouneh.order_links where reference=o.reference for update;
  linked:=found;
  if linked then
    if l.subtotal is distinct from old_sum or coalesce(l.discount,0)<>0 or coalesce(l.awarded,0)<>0 or l.referral_awarded is true then raise exception 'Rewards history needs review before replacement.'; end if;
    select base_rate into rate from mouneh.config where enabled;
    rate:=coalesce(rate,0);
    for x in select value from jsonb_array_elements(o.items) loop
      select payload->>'category' into item_category from mouneh.catalog where product_id=x->>'product_id';
      select coalesce(a.payload->>'category',item_category) into old_category from public.product_overrides a where a.product_id=x->>'product_id';
      if found then item_category:=old_category; end if;
      select greatest(1,coalesce(max(multiplier),1)) into boost from mouneh.campaigns where active and o.submitted_at between starts_at and ends_at and (mouneh.campaigns.category is null or mouneh.campaigns.category=item_category);
      old_weight:=old_weight+(x->>'subtotal')::numeric*boost*rate;
      if x=old_item then old_boost:=boost; end if;
    end loop;
    if abs(old_weight-coalesce(l.weighted_subtotal,0))>0.0001 or old_boost is null then raise exception 'Original rewards campaign changed; review before editing.'; end if;
    select greatest(1,coalesce(max(multiplier),1)) into new_boost from mouneh.campaigns where active and o.submitted_at between starts_at and ends_at and (mouneh.campaigns.category is null or mouneh.campaigns.category=replacement_category);
    new_weight:=old_weight-(old_item->>'subtotal')::numeric*old_boost*rate+(new_item->>'subtotal')::numeric*new_boost*rate;
  end if;
  stamp:=clock_timestamp();
  event:=jsonb_build_object('at',stamp,'original',old_item,'replacement',new_item,'previous_total',o.total,'total',new_total,'subtotal',new_sum,'delivery_fee',o.delivery_fee,'delivery_pending',coalesce(o.extra#>>'{delivery_fee_confirmation,status}','')='pending','customer_approved',p_apply is true);
  if p_apply is true then
    if p_expected_total is distinct from new_total then raise exception 'Price changed. Get a new quote and customer approval.'; end if;
    if linked then update mouneh.order_links set subtotal=new_sum,weighted_subtotal=new_weight where reference=o.reference; end if;
    update public.orders set items=new_items,subtotal=new_sum,total=new_total,updated_at=stamp,
      extra=coalesce(extra,'{}'::jsonb)||jsonb_build_object('products_subtotal',new_sum,'item_replacements',coalesce(extra->'item_replacements','[]'::jsonb)||jsonb_build_array(event)) where reference=o.reference;
    insert into public.admin_activity(actor,action,target_type,target_id,details) values(auth.uid(),'replace_order_item','order',o.reference,event);
  end if;
  return event||jsonb_build_object('reference',o.reference,'updated_at',case when p_apply is true then stamp else o.updated_at end,'saved',p_apply is true);
end;
$fn$;
-- Exposed wrapper runs as caller. Private helper checks owner membership before any access.
create or replace function public.zwm_admin_replace_order_item(
  p_reference text,p_index integer,p_product_id text,p_variant_id text,p_qty integer,
  p_expected_updated_at timestamptz,p_apply boolean,p_customer_approved boolean,p_expected_total numeric
) returns jsonb language sql security invoker set search_path='' as $fn$
  select private.zwm_replace_order_item(p_reference,p_index,p_product_id,p_variant_id,p_qty,p_expected_updated_at,p_apply,p_customer_approved,p_expected_total);
$fn$;
revoke all on function private.zwm_replace_order_item(text,integer,text,text,integer,timestamptz,boolean,boolean,numeric) from public,anon,authenticated;
grant execute on function private.zwm_replace_order_item(text,integer,text,text,integer,timestamptz,boolean,boolean,numeric) to authenticated;
revoke all on function public.zwm_admin_replace_order_item(text,integer,text,text,integer,timestamptz,boolean,boolean,numeric) from public,anon,authenticated;
grant execute on function public.zwm_admin_replace_order_item(text,integer,text,text,integer,timestamptz,boolean,boolean,numeric) to authenticated;
commit;
notify pgrst,'reload schema';
