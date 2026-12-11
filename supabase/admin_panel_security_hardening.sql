-- ESPORTX admin panel security hardening
-- Applied to production project yenhkcditizmcekjeswy on 2026-12-11.
-- Admin-only policy helper: authenticated admin + verified AAL2 session.
create or replace function public.admin_mfa_aal2_gate()
returns boolean language sql stable set search_path=public as $$
  select exists (
    select 1 from public.profiles p
    where p.id=(select auth.uid()) and p.role='admin'
  ) and coalesce((select auth.jwt()->>'aal'),'aal1')='aal2';
$$;

-- Remove legacy permissive policies which OR-combined with MFA policies.
drop policy if exists "Admins can view all deposits" on public.deposits;
drop policy if exists "Admins can view all withdrawals" on public.withdrawals;
drop policy if exists "Only admin can update withdrawals" on public.withdrawals;
drop policy if exists "Admins can update payments" on public.payments;
drop policy if exists "Admins can view all payments" on public.payments;
drop policy if exists "Admins can add leaderboard winnings" on public.leaderboard_winnings;
drop policy if exists "Admins can delete leaderboard winnings" on public.leaderboard_winnings;
drop policy if exists "Admins can update leaderboard winnings" on public.leaderboard_winnings;
drop policy if exists "Admins manage player match results" on public.player_match_results;
drop policy if exists "Players view own match results or admins view all" on public.player_match_results;
create policy "Players view own or published results; admins require MFA"
on public.player_match_results for select to authenticated using (
  user_id=(select auth.uid())
  or exists(select 1 from public.tournaments t where t.id=player_match_results.tournament_id and lower(coalesce(t.status,'')) in ('complete','completed'))
  or exists(select 1 from public.profiles p where p.id=(select auth.uid()) and p.role='admin' and coalesce((select auth.jwt()->>'aal'),'aal1')='aal2')
);
drop policy if exists "Admin can update players" on public.players;
drop policy if exists "Admins can delete players" on public.players;
drop policy if exists "Admins can insert players" on public.players;
drop policy if exists "Admins can insert teams" on public.teams;
drop policy if exists "Admins can manage tournament rooms" on public.tournament_room_details;
drop policy if exists "Admins and paid players can view released room details" on public.tournament_room_details;
create policy "Admins with MFA and paid players can view released room details"
on public.tournament_room_details for select to authenticated using (
  (exists(select 1 from public.profiles p where p.id=(select auth.uid()) and p.role='admin')
   and coalesce((select auth.jwt()->>'aal'),'aal1')='aal2')
  or (room_released_at is not null and exists(
    select 1 from public.players player
    join public.wallet_transactions payment
      on payment.reference_id=player.id and payment.user_id=player.user_id
     and payment.type='tournament_entry' and payment.status='completed' and payment.amount<0
    where player.tournament_id=tournament_room_details.tournament_id
      and player.user_id=(select auth.uid()) and player.status in ('pending','confirmed')
  ))
);
drop policy if exists "Admin can delete tournaments" on public.tournaments;
drop policy if exists "Admin can update tournaments" on public.tournaments;
drop policy if exists "Admins can insert tournaments" on public.tournaments;
drop policy if exists "Admins view all wager progress" on public.user_wager_progress;
drop policy if exists "Admins view all wager credits" on public.wager_credits;
drop policy if exists "Admins can read all wallet transactions" on public.wallet_transactions;

-- Payment configuration writes are also AAL2-protected.
drop policy if exists "Only admins can insert payment settings" on public.payment_settings;
drop policy if exists "Only admins can update payment settings" on public.payment_settings;
drop policy if exists "payment_settings_admin_aal2_insert" on public.payment_settings;
drop policy if exists "payment_settings_admin_aal2_update" on public.payment_settings;
create policy "payment_settings_admin_aal2_insert"
on public.payment_settings for insert to authenticated with check(public.admin_mfa_aal2_gate());
create policy "payment_settings_admin_aal2_update"
on public.payment_settings for update to authenticated
using(public.admin_mfa_aal2_gate()) with check(public.admin_mfa_aal2_gate());

-- Support admin operations require AAL2 as well.
create or replace function private.is_support_admin()
returns boolean language sql stable security definer set search_path='' as $$
  select exists(select 1 from public.profiles p where p.id=(select auth.uid()) and p.role='admin')
    and coalesce((select auth.jwt()->>'aal'),'aal1')='aal2';
$$;

-- Cover missing foreign-key indexes identified by the database advisor.
create index if not exists payment_settings_updated_by_idx on public.payment_settings(updated_by);
create index if not exists support_messages_sender_id_idx on public.support_messages(sender_id);

-- Keep own-row payment reads and require AAL2 for admin-wide reads.
drop policy if exists "admin_select_mfa_or_own" on public.deposits;
create policy "admin_select_mfa_or_own" on public.deposits for select to authenticated
using(user_id=(select auth.uid()) or (select public.admin_mfa_aal2_gate()));
drop policy if exists "admin_select_mfa_or_own" on public.withdrawals;
create policy "admin_select_mfa_or_own" on public.withdrawals for select to authenticated
using(user_id=(select auth.uid()) or (select public.admin_mfa_aal2_gate()));

-- Monitoring read policies use the shared strict admin gate.
drop policy if exists "Admins read activity log with MFA" on public.admin_activity_log;
create policy "Admins read activity log with MFA" on public.admin_activity_log for select to authenticated using((select public.admin_mfa_aal2_gate()));
drop policy if exists "Admins read notifications with MFA" on public.user_notifications;
create policy "Admins read notifications with MFA" on public.user_notifications for select to authenticated using((select public.admin_mfa_aal2_gate()));
drop policy if exists "Admins read push subscriptions with MFA" on public.push_subscriptions;
create policy "Admins read push subscriptions with MFA" on public.push_subscriptions for select to authenticated using((select public.admin_mfa_aal2_gate()));
drop policy if exists "Admins read notification delivery with MFA" on public.notification_delivery_log;
create policy "Admins read notification delivery with MFA" on public.notification_delivery_log for select to authenticated using((select public.admin_mfa_aal2_gate()));

drop policy if exists "Players view own or published results; admins require MFA" on public.player_match_results;
create policy "Players view own or published results; admins require MFA"
on public.player_match_results for select to authenticated using(
 user_id=(select auth.uid())
 or exists(select 1 from public.tournaments t where t.id=player_match_results.tournament_id and lower(coalesce(t.status,'')) in ('complete','completed'))
 or (select public.admin_mfa_aal2_gate())
);
drop policy if exists "Admins with MFA and paid players can view released room details" on public.tournament_room_details;
create policy "Admins with MFA and paid players can view released room details"
on public.tournament_room_details for select to authenticated using(
 (select public.admin_mfa_aal2_gate())
 or (room_released_at is not null and exists(
   select 1 from public.players player join public.wallet_transactions payment
    on payment.reference_id=player.id and payment.user_id=player.user_id
    and payment.type='tournament_entry' and payment.status='completed' and payment.amount<0
   where player.tournament_id=tournament_room_details.tournament_id
    and player.user_id=(select auth.uid()) and player.status in ('pending','confirmed')
 ))
);

-- Wrap every remaining shared-gate policy call in a scalar subquery.
do $$
declare r record; v_using text; v_check text;
begin
 for r in select schemaname,tablename,policyname,permissive,roles,cmd,qual,with_check
  from pg_policies where schemaname='public'
  and (coalesce(qual,'') like '%admin_mfa_aal2_gate()%' or coalesce(with_check,'') like '%admin_mfa_aal2_gate()%')
 loop
  v_using:=case when r.qual is null then '' else ' using ('||replace(r.qual,'admin_mfa_aal2_gate()','(select public.admin_mfa_aal2_gate())')||')' end;
  v_check:=case when r.with_check is null then '' else ' with check ('||replace(r.with_check,'admin_mfa_aal2_gate()','(select public.admin_mfa_aal2_gate())')||')' end;
  execute format('drop policy %I on %I.%I',r.policyname,r.schemaname,r.tablename);
  execute format('create policy %I on %I.%I as %s for %s to %s%s%s',r.policyname,r.schemaname,r.tablename,r.permissive,r.cmd,array_to_string(r.roles,', '),v_using,v_check);
 end loop;
end $$;

-- Remove duplicate own-row SELECT policies now covered by admin_select_mfa_or_own.
drop policy if exists "Players read own deposit history" on public.deposits;
drop policy if exists "Players read own withdrawal history" on public.withdrawals;

-- Keep push-subscription writes restricted to each user's own devices.
drop policy if exists "Admins read push subscriptions with MFA" on public.push_subscriptions;
drop policy if exists "Users manage own push subscriptions" on public.push_subscriptions;
create policy "Users and MFA admins read push subscriptions"
on public.push_subscriptions for select to authenticated
using(user_id=(select auth.uid()) or (select public.admin_mfa_aal2_gate()));
create policy "Users insert own push subscriptions"
on public.push_subscriptions for insert to authenticated
with check(user_id=(select auth.uid()));
create policy "Users update own push subscriptions"
on public.push_subscriptions for update to authenticated
using(user_id=(select auth.uid())) with check(user_id=(select auth.uid()));
create policy "Users delete own push subscriptions"
on public.push_subscriptions for delete to authenticated
using(user_id=(select auth.uid()));

drop policy if exists "Admins read notifications with MFA" on public.user_notifications;
drop policy if exists "Users read own notifications" on public.user_notifications;
create policy "Users and MFA admins read notifications"
on public.user_notifications for select to authenticated
using(user_id=(select auth.uid()) or (select public.admin_mfa_aal2_gate()));

-- Room detail RPC is for signed-in paid players, never anonymous callers.
revoke execute on function public.get_my_tournament_room_details(uuid) from public,anon;
grant execute on function public.get_my_tournament_room_details(uuid) to authenticated;
