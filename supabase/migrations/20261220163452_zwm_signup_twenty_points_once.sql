create table private.zwm_signup_claims (
 user_id uuid primary key, phone_key text unique, email_key text unique, created_at timestamptz not null default now()
);
alter table private.zwm_signup_claims enable row level security;
revoke all on private.zwm_signup_claims from public,anon,authenticated;
insert into private.zwm_signup_claims(user_id,phone_key,email_key)
select m.user_id,nullif(mouneh.phone_key(m.phone),''),nullif(lower(trim(a.email)),'')
from mouneh.members m join auth.users a on a.id=m.user_id on conflict do nothing;
create function private.zwm_signup_points() returns trigger language plpgsql security definer set search_path='' as $$
declare e text; p text:=mouneh.phone_key(new.phone);
begin
 select lower(trim(email)) into e from auth.users where id=new.user_id and email_confirmed_at is not null and not is_anonymous;
 if coalesce(e,'')='' or coalesce(length(p),0) not between 7 and 15 then return new; end if;
 if exists(select from private.first_order_reward_claims where user_id=new.user_id or phone_key=p or email_key=e) then return new; end if;
 insert into private.zwm_signup_claims(user_id,phone_key,email_key) values(new.user_id,p,e) on conflict do nothing;
 if found then perform mouneh.credit(new.user_id,20,'Welcome to Mouneh Rewards','join:'||new.user_id); end if;
 return new;
end $$;
revoke all on function private.zwm_signup_points() from public,anon,authenticated;
do $$
declare f regprocedure; src text; old_call text;
begin
 for f,old_call in select oid::regprocedure,case when proname='settle' then 'perform private.award_first_order_reward(ref);' else 'perform mouneh.credit(u,10,''Welcome to Mouneh Rewards'',''join:''||u);' end from pg_proc where pronamespace='mouneh'::regnamespace and proname in ('join_secure','api','settle')
 loop
 src:=pg_get_functiondef(f);
 if strpos(src,old_call)=0 then raise exception 'Unexpected rewards definition %',f; end if;
 execute replace(src,old_call,'null; -- Signup credit is handled on membership creation.');
 end loop;
end $$;
create trigger zwm_signup_points after insert on mouneh.members for each row execute function private.zwm_signup_points();
create or replace function private.award_first_order_reward(ref text) returns void language plpgsql security definer set search_path='' as $$begin return; end$$;
