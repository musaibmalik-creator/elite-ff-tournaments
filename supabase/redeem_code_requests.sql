-- ESPORTX Google Play redeem-code request workflow.
-- Apply in Supabase SQL Editor before building the Android app/admin panel.
-- Users can submit requests for their own account; admins process requests
-- only after the admin MFA gate succeeds. Existing wallet/withdrawal tables
-- and flows are not modified.

begin;

create table if not exists public.redeem_code_requests (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references auth.users(id) on delete cascade,
  amount numeric(12,2) not null check (amount > 0),
  redeem_email text not null check (length(trim(redeem_email)) between 3 and 254),
  status text not null default 'pending'
    check (status in ('pending','approved','rejected')),
  redeem_code text null,
  admin_note text null,
  created_at timestamptz not null default now(),
  processed_at timestamptz null,
  processed_by uuid null references auth.users(id) on delete set null,
  constraint redeem_code_required_for_approval
    check (status <> 'approved' or (redeem_code is not null and length(trim(redeem_code)) > 0))
);

create index if not exists redeem_code_requests_user_created_idx
  on public.redeem_code_requests(user_id, created_at desc);
create index if not exists redeem_code_requests_status_created_idx
  on public.redeem_code_requests(status, created_at desc);

alter table public.redeem_code_requests enable row level security;

drop policy if exists "Users read own redeem requests" on public.redeem_code_requests;
create policy "Users read own redeem requests"
  on public.redeem_code_requests for select to authenticated
  using (auth.uid() = user_id);

drop policy if exists "Users create own redeem requests" on public.redeem_code_requests;
create policy "Users create own redeem requests"
  on public.redeem_code_requests for insert to authenticated
  with check (auth.uid() = user_id and status = 'pending'
    and redeem_code is null and processed_at is null and processed_by is null);

drop policy if exists "Admins manage redeem requests with MFA" on public.redeem_code_requests;
create policy "Admins manage redeem requests with MFA"
  on public.redeem_code_requests for all to authenticated
  using ((select public.admin_mfa_aal2_gate()))
  with check ((select public.admin_mfa_aal2_gate()));

grant select, insert on public.redeem_code_requests to authenticated;
grant update, select on public.redeem_code_requests to authenticated;

-- Extend the existing user notification type constraint for redeem outcomes.
alter table public.user_notifications add column if not exists request_id uuid;
alter table public.user_notifications
  drop constraint if exists user_notifications_notification_type_check;
alter table public.user_notifications
  add constraint user_notifications_notification_type_check
  check (notification_type in (
    'general','room_released','deposit_request','withdrawal_request',
    'redeem_request','redeem_result'
  ));

create or replace function public.notify_redeem_request_status()
returns trigger
language plpgsql
security definer
set search_path = public, pg_temp
as $$
begin
  if tg_op = 'INSERT' then
    insert into public.user_notifications(user_id,title,body,notification_type,request_id)
    values(new.user_id,'Redeem request submitted',
      'Your Google Play redeem request has been sent to the ESPORTX admin team.',
      'redeem_request',new.id);
    return new;
  end if;

  if new.status is distinct from old.status and new.status in ('approved','rejected') then
    insert into public.user_notifications(user_id,title,body,notification_type,request_id)
    values(
      new.user_id,
      case when new.status = 'approved' then 'Google Play redeem successful' else 'Redeem request update' end,
      case when new.status = 'approved'
        then 'Your Google Play redeem request is successful. Open Redeem Code in the app to view your code.'
        else coalesce(nullif(trim(new.admin_note),''),'Your Google Play redeem request was not approved. Please contact support.')
      end,
      'redeem_result',new.id
    );
  end if;
  return new;
end;
$$;

drop trigger if exists redeem_request_notify on public.redeem_code_requests;
create trigger redeem_request_notify
  after insert or update of status on public.redeem_code_requests
  for each row execute function public.notify_redeem_request_status();

do $$
begin
  if exists (
    select 1 from pg_publication_tables
    where pubname='supabase_realtime'
      and schemaname='public'
      and tablename='redeem_code_requests'
  ) is false then
    alter publication supabase_realtime add table public.redeem_code_requests;
  end if;
end $$;

commit;
