-- Secure immediate room release for individually wallet-paid tournament players.
-- Run this migration in Supabase SQL Editor after deploying the matching app update.
-- A player may read room credentials only when:
--   1) the admin has released the room (room_released_at is set), and
--   2) that same user's player row has a completed tournament_entry wallet debit.
-- Admins retain their existing access policy.

ALTER TABLE public.tournament_room_details ENABLE ROW LEVEL SECURITY;

-- Remove every older SELECT policy so a permissive legacy rule cannot
-- accidentally expose room credentials to unpaid users.
DO $
DECLARE
  existing_policy record;
BEGIN
  FOR existing_policy IN
    SELECT policyname
    FROM pg_policies
    WHERE schemaname = 'public'
      AND tablename = 'tournament_room_details'
      AND cmd = 'SELECT'
  LOOP
    EXECUTE format(
      'DROP POLICY IF EXISTS %I ON public.tournament_room_details',
      existing_policy.policyname
    );
  END LOOP;
END
$;

CREATE POLICY "Admins and paid players can view released room details"
ON public.tournament_room_details
FOR SELECT
TO authenticated
USING (
  EXISTS (
    SELECT 1
    FROM public.profiles AS profile
    WHERE profile.id = (SELECT auth.uid())
      AND lower(profile.role) = 'admin'
  )
  OR (
    room_released_at IS NOT NULL
    AND EXISTS (
      SELECT 1
      FROM public.players AS player
      JOIN public.wallet_transactions AS payment
        ON payment.reference_id = player.id
       AND payment.user_id = player.user_id
       AND payment.type = 'tournament_entry'
       AND payment.status = 'completed'
       AND payment.amount < 0
      WHERE player.tournament_id = tournament_room_details.tournament_id
        AND player.user_id = (SELECT auth.uid())
        AND player.status IN ('pending', 'confirmed')
    )
  )
);

-- Do not grant table-wide writes here. Keep the existing admin-only ALL policy.
