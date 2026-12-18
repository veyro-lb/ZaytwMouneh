-- Preserve legacy payment codes and existing payment records; change display labels only.
DO $migration$
DECLARE
  src text := pg_get_functiondef('public.zwm_checkout_legacy_core(text,jsonb)'::regprocedure);
  old_labels text := $old$'code','whish','active',true,'label_en','Whish Money','label_ar','ويش موني','label_fr','Whish Money'$old$;
  new_labels text := $new$'code','whish','active',true,'label_en','Electronic payment','label_ar','الدفع الإلكتروني','label_fr','Paiement électronique'$new$;
BEGIN
  IF position(old_labels in src)>0 THEN
    EXECUTE replace(src,old_labels,new_labels);
  ELSIF position(new_labels in src)=0 THEN
    RAISE EXCEPTION 'Payment configuration changed concurrently; inspect before updating';
  END IF;
END
$migration$;
UPDATE public.site_settings
SET value=jsonb_set(value,'{payment_methods}',(
  SELECT jsonb_agg(CASE WHEN item->>'id'='whish' THEN item || jsonb_build_object('label_en','Electronic payment','label_ar','الدفع الإلكتروني','label_fr','Paiement électronique') ELSE item END ORDER BY ordinal)
  FROM jsonb_array_elements(value->'payment_methods') WITH ORDINALITY AS methods(item,ordinal)
))
WHERE key='commerce' AND jsonb_typeof(value->'payment_methods')='array' AND EXISTS(SELECT 1 FROM jsonb_array_elements(value->'payment_methods') item WHERE item->>'id'='whish');
