-- ESPORTX Google Play redeem wallet flow hardening.
-- Runtime migration was applied to the production Supabase project; this file
-- keeps the change versioned in the repository for future deployments.

-- Legacy APKs must not be able to insert requests without going through the
-- atomic create_redeem_code_request RPC, which deducts the requested amount.
DROP POLICY IF EXISTS "Users create own redeem requests" ON public.redeem_code_requests;
REVOKE INSERT ON public.redeem_code_requests FROM anon, authenticated;

-- Refund only a request that has a matching debit ledger row. Approval never
-- refunds; a rejected request is refunded once, and repeated updates cannot
-- create duplicate refunds.
CREATE OR REPLACE FUNCTION public.refund_rejected_redeem_request()
RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, pg_temp
AS $function$
BEGIN
  IF OLD.status = 'pending' AND NEW.status = 'rejected' THEN
    PERFORM pg_advisory_xact_lock(hashtext(NEW.user_id::text));

    IF EXISTS (
      SELECT 1
      FROM public.wallet_transactions
      WHERE reference_id = NEW.id
        AND user_id = NEW.user_id
        AND type = 'admin_adjustment'
        AND amount = -NEW.amount
        AND description = 'Google Play redeem request debit'
    ) AND NOT EXISTS (
      SELECT 1
      FROM public.wallet_transactions
      WHERE reference_id = NEW.id
        AND user_id = NEW.user_id
        AND type = 'admin_adjustment'
        AND description = 'Google Play redeem request refund'
    ) THEN
      UPDATE public.wallets
         SET balance = balance + NEW.amount,
             updated_at = now()
       WHERE user_id = NEW.user_id;

      INSERT INTO public.wallet_transactions(
        user_id, amount, type, status, reference_id, description
      ) VALUES (
        NEW.user_id, NEW.amount, 'admin_adjustment', 'completed',
        NEW.id, 'Google Play redeem request refund'
      );
    END IF;
  END IF;
  RETURN NEW;
END;
$function$;

REVOKE ALL ON FUNCTION public.create_redeem_code_request(numeric,text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.create_redeem_code_request(numeric,text) TO authenticated;
