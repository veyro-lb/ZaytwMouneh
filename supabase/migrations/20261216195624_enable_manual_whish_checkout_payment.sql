DO $migration$
DECLARE
  src text := pg_get_functiondef('public.zwm_checkout_legacy_core(text,jsonb)'::regprocedure);
  old_config text := $old$'code','cash_on_delivery','active',true,'label_en','Cash on Delivery','label_ar','الدفع عند الاستلام'
      ))$old$;
  new_config text := $new$'code','cash_on_delivery','active',true,'label_en','Cash on Delivery','label_ar','الدفع عند الاستلام','label_fr','Paiement à la livraison'
      ),jsonb_build_object('code','whish','active',true,'label_en','Whish Money','label_ar','ويش موني','label_fr','Whish Money'))$new$;
  old_guard text := $old$if coalesce(p->>'payment_method','cash_on_delivery')<>'cash_on_delivery' then$old$;
  new_guard text := $new$if coalesce(p->>'payment_method','cash_on_delivery') not in ('cash_on_delivery','whish') then$new$;
  old_save text := $old$payment_method='cash_on_delivery',$old$;
  new_save text := $new$payment_method=coalesce(p->>'payment_method','cash_on_delivery'),$new$;
BEGIN
  IF position(old_config in src)=0 OR position(old_guard in src)=0 OR position(old_save in src)=0 THEN
    IF position(new_config in src)>0 AND position(new_guard in src)>0 AND position(new_save in src)>0 THEN RETURN; END IF;
    RAISE EXCEPTION 'Checkout changed concurrently; inspect before updating';
  END IF;
  src := replace(replace(replace(src,old_config,new_config),old_guard,new_guard),old_save,new_save);
  EXECUTE src;
END
$migration$;
UPDATE public.site_settings
SET value=jsonb_set(value,'{payment_methods}',coalesce(value->'payment_methods','[]'::jsonb) || jsonb_build_array(jsonb_build_object('id','whish','enabled',true,'label_en','Whish Money','label_ar','ويش موني','label_fr','Whish Money')))
WHERE key='commerce' AND NOT EXISTS (SELECT 1 FROM jsonb_array_elements(coalesce(value->'payment_methods','[]'::jsonb)) m WHERE m->>'id'='whish');
