DO $migration$
DECLARE
  constraint_expr text;
  policy_expr text;
  expanded text;
BEGIN
  SELECT pg_get_expr(conbin,conrelid) INTO constraint_expr FROM pg_constraint WHERE conrelid='public.site_events'::regclass AND conname='site_events_event_name_check';
  SELECT with_check INTO policy_expr FROM pg_policies WHERE schemaname='public' AND tablename='site_events' AND policyname='site can insert analytics events' AND cmd='INSERT';
  IF constraint_expr IS NULL OR policy_expr IS NULL THEN RAISE EXCEPTION 'Unexpected analytics schema'; END IF;
  IF position($token$'page_engaged'::text$token$ in constraint_expr)=0 THEN
    expanded:=replace(constraint_expr,$token$'page_view'::text$token$,$token$'page_view'::text, 'page_engaged'::text$token$);
    IF expanded=constraint_expr THEN RAISE EXCEPTION 'Unexpected analytics check'; END IF;
    EXECUTE 'ALTER TABLE public.site_events DROP CONSTRAINT site_events_event_name_check, ADD CONSTRAINT site_events_event_name_check CHECK ('||expanded||')';
  END IF;
  IF position($token$'page_engaged'::text$token$ in policy_expr)=0 THEN
    expanded:=replace(policy_expr,$token$'page_view'::text$token$,$token$'page_view'::text, 'page_engaged'::text$token$);
    IF expanded=policy_expr THEN RAISE EXCEPTION 'Unexpected analytics policy'; END IF;
    EXECUTE 'ALTER POLICY "site can insert analytics events" ON public.site_events WITH CHECK ('||expanded||')';
  END IF;
END
$migration$;
