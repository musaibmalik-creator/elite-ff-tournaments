-- Elite FF / ESPORTIX wallet limits
-- Deposit requests: ₹10 minimum and ₹5,000 maximum.
-- Withdrawals: maximum 3 requests per user per India Standard Time calendar day.
-- These rules are enforced in the database as well as shown in user.html.

CREATE OR REPLACE FUNCTION public.enforce_deposit_amount_limits()
RETURNS trigger
LANGUAGE plpgsql
SET search_path TO 'public', 'pg_temp'
AS $function$
BEGIN
  IF NEW.amount IS NULL OR NEW.amount < 10 OR NEW.amount > 5000 THEN
    RAISE EXCEPTION 'Deposit amount must be between ₹10 and ₹5,000';
  END IF;
  RETURN NEW;
END;
$function$;

DROP TRIGGER IF EXISTS enforce_deposit_amount_limits ON public.deposits;
CREATE TRIGGER enforce_deposit_amount_limits
BEFORE INSERT OR UPDATE OF amount ON public.deposits
FOR EACH ROW
EXECUTE FUNCTION public.enforce_deposit_amount_limits();

CREATE OR REPLACE FUNCTION public.create_withdrawal_request(p_amount numeric, p_upi_id text)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'public', 'pg_temp'
AS $function$
DECLARE
  v_user_id uuid := auth.uid();
  v_balance numeric;
  v_legacy_pending numeric := 0;
  v_available numeric;
  v_amount numeric := round(coalesce(p_amount, 0), 2);
  v_fee numeric;
  v_payout numeric;
  v_withdrawal_id uuid;
  v_ist_day_start timestamptz;
  v_today_withdrawals integer := 0;
BEGIN
  IF v_user_id IS NULL THEN
    RAISE EXCEPTION 'Please login first';
  END IF;
  IF v_amount < 50 THEN
    RAISE EXCEPTION 'Minimum withdrawal is ₹50';
  END IF;
  IF p_upi_id IS NULL OR btrim(p_upi_id) = '' THEN
    RAISE EXCEPTION 'UPI ID is required';
  END IF;

  PERFORM pg_advisory_xact_lock(hashtext(v_user_id::text));
  v_ist_day_start := date_trunc('day', now() AT TIME ZONE 'Asia/Kolkata') AT TIME ZONE 'Asia/Kolkata';

  SELECT count(*)::integer INTO v_today_withdrawals
  FROM public.withdrawals w
  WHERE w.user_id = v_user_id AND w.created_at >= v_ist_day_start;

  IF v_today_withdrawals >= 3 THEN
    RAISE EXCEPTION 'Daily withdrawal limit reached (3/3). Try again after 12:00 AM IST.';
  END IF;

  SELECT balance INTO v_balance
  FROM public.wallets
  WHERE user_id = v_user_id
  FOR UPDATE;

  IF NOT FOUND THEN
    RAISE EXCEPTION 'Wallet not found';
  END IF;

  SELECT coalesce(sum(w.amount), 0) INTO v_legacy_pending
  FROM public.withdrawals w
  WHERE w.user_id = v_user_id
    AND w.status = 'pending'
    AND NOT EXISTS (
      SELECT 1 FROM public.wallet_transactions wt
      WHERE wt.user_id = v_user_id
        AND wt.reference_id = w.id
        AND wt.type = 'withdrawal'
    );

  v_available := coalesce(v_balance, 0) - coalesce(v_legacy_pending, 0);
  IF v_amount > v_available THEN
    RAISE EXCEPTION 'Insufficient wallet balance';
  END IF;

  v_fee := round(v_amount * 0.04, 2);
  v_payout := round(v_amount - v_fee, 2);

  UPDATE public.wallets
  SET balance = balance - v_amount, updated_at = now()
  WHERE user_id = v_user_id;

  INSERT INTO public.withdrawals (user_id, amount, fee_amount, payout_amount, upi_id, status)
  VALUES (v_user_id, v_amount, v_fee, v_payout, btrim(p_upi_id), 'pending')
  RETURNING id INTO v_withdrawal_id;

  INSERT INTO public.wallet_transactions (user_id, amount, type, status, reference_id, description)
  VALUES (v_user_id, -v_amount, 'withdrawal', 'pending', v_withdrawal_id,
    'Withdrawal requested; amount reserved from wallet');

  RETURN jsonb_build_object(
    'success', true,
    'withdrawal_id', v_withdrawal_id,
    'status', 'pending',
    'amount', v_amount,
    'fee_amount', v_fee,
    'payout_amount', v_payout,
    'available_balance', v_available - v_amount,
    'daily_withdrawals_used', v_today_withdrawals + 1,
    'daily_withdrawals_remaining', 2 - v_today_withdrawals
  );
END;
$function$;
