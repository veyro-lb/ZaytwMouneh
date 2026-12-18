create table public.international_shipping_requests (
 request_id uuid primary key,
 created_at timestamptz not null default now(),
 country text not null check (country in ('AD','AE','AF','AG','AI','AL','AM','AO','AQ','AR','AS','AT','AU','AW','AX','AZ','BA','BB','BD','BE','BF','BG','BH','BI','BJ','BL','BM','BN','BO','BQ','BR','BS','BT','BV','BW','BY','BZ','CA','CC','CD','CF','CG','CH','CI','CK','CL','CM','CN','CO','CR','CU','CV','CW','CX','CY','CZ','DE','DJ','DK','DM','DO','DZ','EC','EE','EG','EH','ER','ES','ET','FI','FJ','FK','FM','FO','FR','GA','GB','GD','GE','GF','GG','GH','GI','GL','GM','GN','GP','GQ','GR','GS','GT','GU','GW','GY','HK','HM','HN','HR','HT','HU','ID','IE','IL','IM','IN','IO','IQ','IR','IS','IT','JE','JM','JO','JP','KE','KG','KH','KI','KM','KN','KP','KR','KW','KY','KZ','LA','LC','LI','LK','LR','LS','LT','LU','LV','LY','MA','MC','MD','ME','MF','MG','MH','MK','ML','MM','MN','MO','MP','MQ','MR','MS','MT','MU','MV','MW','MX','MY','MZ','NA','NC','NE','NF','NG','NI','NL','NO','NP','NR','NU','NZ','OM','PA','PE','PF','PG','PH','PK','PL','PM','PN','PR','PS','PT','PW','PY','QA','RE','RO','RS','RU','RW','SA','SB','SC','SD','SE','SG','SH','SI','SJ','SK','SL','SM','SN','SO','SR','SS','ST','SV','SX','SY','SZ','TC','TD','TF','TG','TH','TJ','TK','TL','TM','TN','TO','TR','TT','TV','TW','TZ','UA','UG','UM','US','UY','UZ','VA','VC','VE','VG','VI','VN','VU','WF','WS','YE','YT','ZA','ZM','ZW')),
 customer_name text not null check (char_length(customer_name) between 2 and 120),
 customer_phone text not null check (customer_phone ~ '^\+[1-9][0-9]{6,14}$'),
 customer_email text not null default '' check (char_length(customer_email)<=240),
 notes text not null default '' check (char_length(notes)<=800),
 language text not null check(language in ('en','ar','fr')),
 estimated_subtotal numeric(12,2) not null check(estimated_subtotal>=0),
 items jsonb not null check (case when jsonb_typeof(items)='array' then jsonb_array_length(items) between 1 and 100 and octet_length(items::text)<=40000 else false end),
 status text not null default 'pending' check(status in ('pending','contacted','closed'))
);
alter table public.international_shipping_requests enable row level security;
revoke all on public.international_shipping_requests from public, anon, authenticated;
grant insert(request_id,country,customer_name,customer_phone,customer_email,notes,language,estimated_subtotal,items) on public.international_shipping_requests to anon,authenticated;
grant select,update(status) on public.international_shipping_requests to authenticated;
create policy shipping_submit on public.international_shipping_requests for insert to anon,authenticated with check(status='pending');
create policy shipping_owner_read on public.international_shipping_requests for select to authenticated using (exists(select 1 from public.admin_users a where a.user_id=(select auth.uid())));
create policy shipping_owner_update on public.international_shipping_requests for update to authenticated using (exists(select 1 from public.admin_users a where a.user_id=(select auth.uid()))) with check (exists(select 1 from public.admin_users a where a.user_id=(select auth.uid())));
create function public.zwm_shipping_request(request_id uuid,p jsonb) returns uuid language plpgsql security invoker set search_path='' as $$
begin
 if jsonb_typeof(p->'items') is distinct from 'array' or octet_length(p::text)>45000 then raise exception 'Invalid request'; end if;
 if exists(select 1 from jsonb_array_elements(p->'items') i where jsonb_typeof(i) is distinct from 'object' or coalesce(i->>'product_id','')='' or coalesce(i->>'variant_id','')='' or coalesce(i->>'quantity','') !~ '^[1-9][0-9]?$') then raise exception 'Invalid items'; end if;
 insert into public.international_shipping_requests(request_id,country,customer_name,customer_phone,customer_email,notes,language,estimated_subtotal,items)
 values(request_id,p->>'country',p->>'customer_name',p->>'customer_phone',coalesce(p->>'customer_email',''),coalesce(p->>'notes',''),p->>'language',(p->>'estimated_subtotal')::numeric,p->'items')
 on conflict do nothing;
 return request_id;
end $$;
revoke all on function public.zwm_shipping_request(uuid,jsonb) from public,anon,authenticated;
grant execute on function public.zwm_shipping_request(uuid,jsonb) to anon,authenticated;
