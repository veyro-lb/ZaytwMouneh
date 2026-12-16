-- Permit confirmation of an unchanged paid delivery estimate, not repricing.
create or replace function public.zwm_admin_confirm_delivery_fee(
  p_reference text, p_fee numeric, p_customer_approved boolean, p_expected_updated_at timestamptz
) returns jsonb language plpgsql security invoker set search_path = '' as $$
declare
  v_order public.orders%rowtype;
  v_total numeric;
  v_time timestamptz := now();
  v_old_fee numeric;
begin
  if auth.uid() is null or not exists(select 1 from public.admin_users where user_id=auth.uid()) then
    raise exception 'Admin access required.' using errcode='42501';
  end if;
  if p_reference is null or length(trim(p_reference))<4 then
    raise exception 'Invalid order reference.';
  end if;
  if p_fee is null or p_fee<0 or p_fee>200 then
    raise exception 'Enter a delivery fee between $0 and $200.';
  end if;
  if p_customer_approved is distinct from true then
    raise exception 'Please confirm that the customer accepted the final delivery price.';
  end if;
  if p_expected_updated_at is null then
    raise exception 'Refresh the order before confirming its fee.';
  end if;
  select * into v_order from public.orders where reference=p_reference for update;
  if not found then raise exception 'Order not found or access denied.'; end if;
  if v_order.updated_at is distinct from p_expected_updated_at then
    raise exception 'Order changed elsewhere. Refresh and retry.';
  end if;
  if v_order.status not in ('new','confirmed','preparing') then
    raise exception 'Cannot reprice a dispatched, delivered or cancelled order.';
  end if;
  v_old_fee := coalesce(v_order.delivery_fee,0);
  -- For a paid order only confirm the unchanged estimate; never reprice.
  if v_order.payment_status is distinct from 'pending' and not (
    v_order.payment_status is not distinct from 'paid'
    and coalesce(v_order.extra#>>'{delivery_fee_confirmation,status}','')='pending'
    and p_fee=v_old_fee and v_order.total is not null
  ) then
    raise exception 'Cannot change a paid delivery fee. Reconcile the payment separately.';
  end if;
  if p_fee>0 and v_order.created_source='website' and
      (v_old_fee=0 or coalesce((v_order.extra#>>'{delivery_quote,free_delivery}')::boolean,false)) then
    raise exception 'Free delivery was promised and must be honored.';
  end if;
  v_total := case when v_order.payment_status='paid' then v_order.total else round(greatest(0,coalesce(v_order.total,0)-v_old_fee+p_fee),2) end;
  update public.orders set delivery_fee=round(p_fee,2),total=v_total,
    extra=coalesce(extra,'{}'::jsonb) || jsonb_build_object(
      'delivery_fee',round(p_fee,2),
      'delivery_fee_confirmation',jsonb_build_object(
        'status','confirmed','fee',round(p_fee,2),'previous_fee',v_old_fee,
        'customer_approved',true,'confirmed_at',v_time,'confirmed_by',auth.uid()
      )
    ),updated_at=v_time
  where reference=v_order.reference;
  insert into public.admin_activity(actor,action,target_type,target_id,details)
  values(auth.uid(),'confirm_delivery_fee','order',v_order.reference,
    jsonb_build_object('previous_fee',v_old_fee,'final_fee',round(p_fee,2),
                       'new_total',v_total,'customer_approved',true));
  return jsonb_build_object('reference',v_order.reference,'delivery_fee',round(p_fee,2),
                            'total',v_total,'confirmed_at',v_time);
end;
$$;
revoke all on function public.zwm_admin_confirm_delivery_fee(text,numeric,boolean,timestamptz) from public, anon;
grant execute on function public.zwm_admin_confirm_delivery_fee(text,numeric,boolean,timestamptz) to authenticated;
