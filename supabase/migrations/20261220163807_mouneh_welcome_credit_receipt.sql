-- The signup trigger handles credits. Only acknowledge a confirmed ledger entry.
do $change$
declare original text; revised text;
begin
 select pg_get_functiondef('mouneh.join_secure(text,text,text)'::regprocedure) into original;
 if (select md5(prosrc) from pg_proc where oid='mouneh.join_secure(text,text,text)'::regprocedure) is distinct from '685f86406ca429fa98256ef1b8247fb7' then
   raise exception 'Enrollment changed. Review before updating the response.';
 end if;
 revised:=replace(original,$old$'already_member', false,$old$,$new$'already_member', false,
    'welcome_points', case when exists (
      select 1 from mouneh.ledger where user_id=u and event_key='join:'||u::text
      and points=20 and reason='Welcome to Mouneh Rewards'
    ) then 20 else 0 end,$new$);
 if revised=original then raise exception 'Missing signup result'; end if;
 execute revised;
end $change$;
