-- Account-scoped, versioned shopping-list snapshots. No guest data is uploaded automatically.
create table private.zwm_pantry_snapshots (
  user_id uuid primary key references auth.users(id) on delete cascade,
  revision bigint not null check (revision >= 1),
  payload jsonb not null check (jsonb_typeof(payload) = 'object' and octet_length(payload::text) <= 131072),
  updated_at timestamptz not null default now()
);
alter table private.zwm_pantry_snapshots enable row level security;
revoke all on table private.zwm_pantry_snapshots from public, anon, authenticated;

create function private.zwm_pantry_valid(payload jsonb)
returns boolean language plpgsql immutable set search_path = '' as $$
declare
  l jsonb;
  item jsonb;
  title text;
  key text;
  names text[] := array[]::text[];
  keys text[];
begin
  if payload is null or jsonb_typeof(payload) is distinct from 'object'
     or octet_length(payload::text)>131072 or payload->'version' is distinct from '1'::jsonb
     or jsonb_typeof(payload->'lists') is distinct from 'array' then return false; end if;
  if jsonb_array_length(payload->'lists')>50 or (payload - 'version' - 'lists') <> '{}'::jsonb then return false; end if;
  for l in select value from jsonb_array_elements(payload->'lists') loop
    if jsonb_typeof(l) is distinct from 'object' or jsonb_typeof(l->'name') is distinct from 'string'
       or jsonb_typeof(l->'items') is distinct from 'array' then return false; end if;
    title:=l->>'name';
    if char_length(title) not between 1 and 32 or title<>btrim(title) or title=any(names)
       or jsonb_array_length(l->'items')>200 or (l - 'name' - 'items') <> '{}'::jsonb then return false; end if;
    names:=array_append(names,title);
    keys:=array[]::text[];
    for item in select value from jsonb_array_elements(l->'items') loop
      if jsonb_typeof(item) is distinct from 'object'
         or jsonb_typeof(item->'kind') is distinct from 'string'
         or jsonb_typeof(item->'id') is distinct from 'string'
         or jsonb_typeof(item->'variant') is distinct from 'string'
         or jsonb_typeof(item->'qty') is distinct from 'number'
         or jsonb_typeof(item->'done') is distinct from 'boolean'
         or (item - 'kind' - 'id' - 'variant' - 'qty' - 'done') <> '{}'::jsonb then return false; end if;
      if (item->>'qty') !~ '^[1-9][0-9]?$' then return false; end if;
      if item->>'kind'='product' then
        if (item->>'id') !~ '^[a-z0-9][a-z0-9_-]{0,99}$'
           or ((item->>'variant')<>'' and (item->>'variant') !~ '^[a-z0-9][a-z0-9_-]{0,99}$') then return false; end if;
      elsif item->>'kind'='personal' then
        if char_length(item->>'id') not between 1 and 100 or (item->>'id')<>btrim(item->>'id') or (item->>'variant')<>'' then return false; end if;
      else return false;
      end if;
      key:=(item->>'kind')||':'||(item->>'id');
      if key=any(keys) then return false; end if;
      keys:=array_append(keys,key);
    end loop;
  end loop;
  return true;
end $$;
revoke all on function private.zwm_pantry_valid(jsonb) from public, anon, authenticated;

create function private.zwm_pantry_sync(action text, p jsonb)
returns jsonb language plpgsql security definer set search_path = '' as $$
declare
  u uuid := auth.uid();
  expected bigint;
  result private.zwm_pantry_snapshots%rowtype;
  changed boolean := false;
begin
  if u is null or not exists(select 1 from auth.users where id=u and email_confirmed_at is not null and not is_anonymous) then
    raise exception 'Verified sign-in required' using errcode='42501';
  end if;
  if action='write' then
    if not private.zwm_pantry_valid(p->'payload') or jsonb_typeof(p->'expected_revision') is distinct from 'number'
       or (p->>'expected_revision') !~ '^(0|[1-9][0-9]{0,15})$' then
      raise exception 'Invalid shopping list snapshot' using errcode='22023';
    end if;
    expected:=(p->>'expected_revision')::bigint;
    if expected=0 then
      insert into private.zwm_pantry_snapshots(user_id,revision,payload)
        values(u,1,p->'payload') on conflict(user_id) do nothing returning * into result;
      changed:=found;
    else
      update private.zwm_pantry_snapshots
        set revision=revision+1,payload=p->'payload',updated_at=now()
        where user_id=u and revision=expected returning * into result;
      changed:=found;
    end if;
  elsif action is distinct from 'read' then
    raise exception 'Unknown pantry action' using errcode='22023';
  end if;
  if not changed then
    select * into result from private.zwm_pantry_snapshots where user_id=u;
  end if;
  return jsonb_build_object('revision',coalesce(result.revision,0),
    'payload',coalesce(result.payload,jsonb_build_object('version',1,'lists','[]'::jsonb)),
    'conflict',action='write' and not changed,'updated_at',result.updated_at);
end $$;

revoke all on function private.zwm_pantry_sync(text,jsonb) from public, anon, authenticated;
grant execute on function private.zwm_pantry_sync(text,jsonb) to authenticated;
create function public.zwm_pantry_sync(action text,p jsonb default '{}'::jsonb)
returns jsonb language sql security invoker set search_path = '' as $$
  select private.zwm_pantry_sync(action,p);
$$;
revoke all on function public.zwm_pantry_sync(text,jsonb) from public, anon, authenticated;
grant execute on function public.zwm_pantry_sync(text,jsonb) to authenticated;

-- Validate the payload contract without creating a customer or touching any existing data.
do $$
begin
  if not private.zwm_pantry_valid('{"version":1,"lists":[{"name":"Pantry","items":[{"kind":"product","id":"extra-virgin-olive-oil","variant":"extra-virgin-olive-oil-1l","qty":2,"done":false},{"kind":"personal","id":"Rice","variant":"","qty":1,"done":true}]}]}'::jsonb)
     or not private.zwm_pantry_valid('{"version":1,"lists":[]}'::jsonb)
     or private.zwm_pantry_valid('{"version":1,"lists":[{"name":"Pantry","items":[{"kind":"product","id":"oil","variant":"","qty":100,"done":false}]}]}'::jsonb)
     or private.zwm_pantry_valid('{"version":1,"lists":[{"name":"A","items":[]},{"name":"A","items":[]}]}'::jsonb)
     or private.zwm_pantry_valid('{"version":1,"lists":null}'::jsonb) then
    raise exception 'Pantry validation fixture failed';
  end if;
end $$;