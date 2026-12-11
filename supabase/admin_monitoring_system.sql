-- ESPORTX admin monitoring and notification reporting.
-- Safe to re-run: objects are created idempotently.
create table if not exists public.admin_activity_log (
 id bigint generated always as identity primary key, table_name text not null, record_id text,
 operation text not null check(operation in ('INSERT','UPDATE','DELETE')), actor_id uuid,
 actor_role text not null default 'system', changed_fields text[] not null default '{}', created_at timestamptz not null default now()
);
alter table public.admin_activity_log enable row level security;
revoke all on public.admin_activity_log from anon;
grant select on public.admin_activity_log to authenticated;
create index if not exists admin_activity_log_created_at_idx on public.admin_activity_log(created_at desc);
create index if not exists admin_activity_log_actor_id_idx on public.admin_activity_log(actor_id,created_at desc);
create table if not exists public.notification_delivery_log (
 id bigint generated always as identity primary key, user_id uuid, notification_type text not null, title text not null,
 delivery_status text not null check(delivery_status in ('accepted_by_fcm','failed')), error_message text, attempted_at timestamptz not null default now()
);
alter table public.notification_delivery_log enable row level security;
revoke all on public.notification_delivery_log from anon,authenticated;
grant select on public.notification_delivery_log to authenticated;
grant all on public.notification_delivery_log to service_role;
grant usage,select on sequence public.notification_delivery_log_id_seq to service_role;
create index if not exists notification_delivery_log_attempted_idx on public.notification_delivery_log(attempted_at desc);
create index if not exists notification_delivery_log_user_idx on public.notification_delivery_log(user_id,attempted_at desc);
drop policy if exists "Admins read activity log with MFA" on public.admin_activity_log;
create policy "Admins read activity log with MFA" on public.admin_activity_log for select to authenticated using (
 exists(select 1 from public.profiles p where p.id=(select auth.uid()) and p.role='admin')
 and coalesce((select auth.jwt()->>'aal'),'aal1')='aal2'
);
drop policy if exists "Admins read notifications with MFA" on public.user_notifications;
create policy "Admins read notifications with MFA" on public.user_notifications for select to authenticated using (
 exists(select 1 from public.profiles p where p.id=(select auth.uid()) and p.role='admin')
 and coalesce((select auth.jwt()->>'aal'),'aal1')='aal2'
);
drop policy if exists "Admins read push subscriptions with MFA" on public.push_subscriptions;
create policy "Admins read push subscriptions with MFA" on public.push_subscriptions for select to authenticated using (
 exists(select 1 from public.profiles p where p.id=(select auth.uid()) and p.role='admin')
 and coalesce((select auth.jwt()->>'aal'),'aal1')='aal2'
);
drop policy if exists "Admins read notification delivery with MFA" on public.notification_delivery_log;
create policy "Admins read notification delivery with MFA" on public.notification_delivery_log for select to authenticated using (
 exists(select 1 from public.profiles p where p.id=(select auth.uid()) and p.role='admin')
 and coalesce((select auth.jwt()->>'aal'),'aal1')='aal2'
);
create or replace function public.capture_admin_activity()
returns trigger language plpgsql security definer set search_path=public,pg_temp as $$
declare
 v_actor uuid:=auth.uid(); v_role text:='system'; v_record_id text; v_changed text[]:='{}'; v_old jsonb; v_new jsonb; v_key text;
begin
 if tg_op='DELETE' then v_old:=to_jsonb(old); else v_new:=to_jsonb(new); end if;
 if tg_op<>'INSERT' then v_old:=to_jsonb(old); end if;
 if tg_op<>'DELETE' then v_new:=to_jsonb(new); end if;
 if tg_table_name='support_messages' and tg_op<>'DELETE' then
  v_actor:=nullif(v_new->>'sender_id','')::uuid; v_role:=coalesce(v_new->>'sender_role','system');
 elsif v_actor is not null then
  select coalesce(role,'user') into v_role from public.profiles where id=v_actor;
 end if;
 if tg_op='DELETE' then v_record_id:=coalesce(v_old->>'id',v_old->>'tournament_id',v_old->>'user_id');
 elsif tg_op='INSERT' then
  v_record_id:=coalesce(v_new->>'id',v_new->>'tournament_id',v_new->>'user_id');
  select coalesce(array_agg(k order by k),'{}') into v_changed from jsonb_object_keys(v_new) as keys(k)
  where k not in ('created_at','updated_at','last_seen_at','last_login_at','content','fcm_token');
 else
  v_record_id:=coalesce(v_new->>'id',v_new->>'tournament_id',v_new->>'user_id');
  for v_key in select k from jsonb_object_keys(v_new) as keys(k) loop
   if v_key not in ('created_at','updated_at','last_seen_at','last_login_at','content','fcm_token') and v_old->v_key is distinct from v_new->v_key then
    v_changed:=array_append(v_changed,v_key);
   end if;
  end loop;
  if cardinality(v_changed)=0 then return new; end if;
 end if;
 insert into public.admin_activity_log(table_name,record_id,operation,actor_id,actor_role,changed_fields)
 values(tg_table_name,v_record_id,tg_op,v_actor,coalesce(v_role,'system'),v_changed);
 if tg_op='DELETE' then return old; else return new; end if;
end;
$$;
revoke all on function public.capture_admin_activity() from public,anon,authenticated;
grant execute on function public.capture_admin_activity() to service_role;
drop trigger if exists audit_profiles_changes on public.profiles;
create trigger audit_profiles_changes after insert or update or delete on public.profiles for each row execute function public.capture_admin_activity();
drop trigger if exists audit_tournaments_changes on public.tournaments;
create trigger audit_tournaments_changes after insert or update or delete on public.tournaments for each row execute function public.capture_admin_activity();
drop trigger if exists audit_deposits_changes on public.deposits;
create trigger audit_deposits_changes after insert or update or delete on public.deposits for each row execute function public.capture_admin_activity();
drop trigger if exists audit_withdrawals_changes on public.withdrawals;
create trigger audit_withdrawals_changes after insert or update or delete on public.withdrawals for each row execute function public.capture_admin_activity();
drop trigger if exists audit_wallet_transactions_changes on public.wallet_transactions;
create trigger audit_wallet_transactions_changes after insert or update or delete on public.wallet_transactions for each row execute function public.capture_admin_activity();
drop trigger if exists audit_tournament_room_details_changes on public.tournament_room_details;
create trigger audit_tournament_room_details_changes after insert or update or delete on public.tournament_room_details for each row execute function public.capture_admin_activity();
drop trigger if exists audit_support_conversations_changes on public.support_conversations;
create trigger audit_support_conversations_changes after insert or update or delete on public.support_conversations for each row execute function public.capture_admin_activity();
drop trigger if exists audit_support_messages_changes on public.support_messages;
create trigger audit_support_messages_changes after insert or update or delete on public.support_messages for each row execute function public.capture_admin_activity();
drop trigger if exists audit_tournament_entries_changes on public.tournament_entries;
create trigger audit_tournament_entries_changes after insert or update or delete on public.tournament_entries for each row execute function public.capture_admin_activity();
drop trigger if exists audit_registrations_changes on public.registrations;
create trigger audit_registrations_changes after insert or update or delete on public.registrations for each row execute function public.capture_admin_activity();
drop trigger if exists audit_player_match_results_changes on public.player_match_results;
create trigger audit_player_match_results_changes after insert or update or delete on public.player_match_results for each row execute function public.capture_admin_activity();
drop trigger if exists audit_user_notifications_changes on public.user_notifications;
create trigger audit_user_notifications_changes after insert or update or delete on public.user_notifications for each row execute function public.capture_admin_activity();
drop trigger if exists audit_player_ban_history_changes on public.player_ban_history;
create trigger audit_player_ban_history_changes after insert or update or delete on public.player_ban_history for each row execute function public.capture_admin_activity();
revoke all on function public.admin_list_player_wallets() from public,anon;
grant execute on function public.admin_list_player_wallets() to authenticated;
