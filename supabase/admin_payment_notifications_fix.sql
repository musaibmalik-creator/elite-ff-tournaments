-- Admin payment request notification support.
-- Applied to project yenhkcditizmcekjeswy.
alter table public.user_notifications
  add column if not exists request_id uuid;

alter table public.user_notifications
  drop constraint if exists user_notifications_notification_type_check;

alter table public.user_notifications
  add constraint user_notifications_notification_type_check
  check (notification_type in (
    'general',
    'room_released',
    'deposit_request',
    'withdrawal_request'
  ));

do $$
begin
  if not exists (
    select 1 from pg_publication_tables
    where pubname = 'supabase_realtime'
      and schemaname = 'public'
      and tablename = 'withdrawals'
  ) then
    alter publication supabase_realtime add table public.withdrawals;
  end if;

  if not exists (
    select 1 from pg_publication_tables
    where pubname = 'supabase_realtime'
      and schemaname = 'public'
      and tablename = 'user_notifications'
  ) then
    alter publication supabase_realtime add table public.user_notifications;
  end if;
end
$$;

-- Admin-side payment alerts are created server-side so the player app's
-- notification flow does not need to be changed.
create or replace function public.notify_wallet_request_activity()
returns trigger
language plpgsql
security definer
set search_path = public, pg_temp
as $function$
declare
  v_notify boolean := true;
  v_title text;
  v_body text;
  v_admin_title text;
  v_admin_body text;
  v_admin_type text;
begin
  if TG_OP = 'UPDATE' and NEW.status is not distinct from OLD.status then
    return NEW;
  end if;

  -- Always notify admin accounts about new payment requests, regardless of
  -- the player's notification preferences or the admin's AAL2 table-read gate.
  if TG_OP = 'INSERT' then
    if TG_TABLE_NAME = 'deposits' then
      v_admin_title := '💰 New Deposit Request';
      v_admin_body := 'A player submitted a deposit request of ₹' ||
        to_char(NEW.amount, 'FM999999990.00') ||
        '. Open Deposit History to verify the UTR and payment.';
      v_admin_type := 'deposit_request';
    else
      v_admin_title := '💸 New Withdrawal Request';
      v_admin_body := 'A player submitted a withdrawal request of ₹' ||
        to_char(NEW.amount, 'FM999999990.00') ||
        '. Open Withdrawal History to review and process it.';
      v_admin_type := 'withdrawal_request';
    end if;

    insert into public.user_notifications (
      user_id, title, body, notification_type, tournament_id, request_id
    )
    select p.id, v_admin_title, v_admin_body, v_admin_type, null, NEW.id
    from public.profiles p
    where p.role = 'admin';
  end if;

  -- Preserve the existing player-facing wallet notification behaviour.
  select coalesce(enabled, true) and coalesce(wallet_notifications, true)
    into v_notify
  from public.user_notification_preferences
  where user_id = NEW.user_id;

  if not found then
    v_notify := true;
  end if;
  if not coalesce(v_notify, true) then
    return NEW;
  end if;

  if TG_TABLE_NAME = 'deposits' then
    if TG_OP = 'INSERT' then
      v_title := 'Deposit request submitted';
      v_body := 'Your deposit request of ₹' || to_char(NEW.amount, 'FM999999990.00') ||
        ' is submitted and waiting for admin verification.';
    elsif NEW.status = 'approved' then
      v_title := 'Deposit approved';
      v_body := 'Your deposit of ₹' || to_char(NEW.amount, 'FM999999990.00') ||
        ' has been credited to your wallet.';
    elsif NEW.status = 'rejected' then
      v_title := 'Deposit rejected';
      v_body := 'Your deposit request of ₹' || to_char(NEW.amount, 'FM999999990.00') ||
        ' was rejected. Reason: ' || coalesce(NEW.rejection_reason, 'Not provided');
    else
      v_title := 'Deposit status updated';
      v_body := 'Your deposit request status is now ' || upper(NEW.status) || '.';
    end if;
  else
    if TG_OP = 'INSERT' then
      v_title := 'Withdrawal request received';
      v_body := 'Your withdrawal request of ₹' || to_char(NEW.amount, 'FM999999990.00') ||
        ' has been reserved from your wallet and is pending admin review.';
    elsif NEW.status = 'approved' then
      v_title := 'Withdrawal approved';
      v_body := 'Your withdrawal of ₹' || to_char(NEW.amount, 'FM999999990.00') ||
        ' has been approved. Check the payout details in withdrawal history.';
    elsif NEW.status = 'rejected' then
      v_title := 'Withdrawal rejected — amount refunded';
      v_body := 'Your withdrawal request of ₹' || to_char(NEW.amount, 'FM999999990.00') ||
        ' was rejected. The reserved amount has been returned to your wallet. Reason: ' ||
        coalesce(NEW.rejection_reason, 'Not provided');
    else
      v_title := 'Withdrawal status updated';
      v_body := 'Your withdrawal request status is now ' || upper(NEW.status) || '.';
    end if;
  end if;

  insert into public.user_notifications (
    user_id, title, body, notification_type, tournament_id
  )
  values (NEW.user_id, v_title, v_body, 'general', null);

  return NEW;
end;
$function$;
