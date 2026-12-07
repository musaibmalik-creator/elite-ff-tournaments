-- Room details are readable only by an admin or a player who has paid/joined
-- the tournament, and only from 7 minutes before match start.
ALTER TABLE public.tournament_room_details ENABLE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS "Admins and confirmed players can view room details"
ON public.tournament_room_details;

CREATE POLICY "Admins and joined players can view room details"
ON public.tournament_room_details
FOR SELECT
TO authenticated
USING (
  EXISTS (
    SELECT 1
    FROM public.profiles profile
    WHERE profile.id = (SELECT auth.uid())
      AND lower(profile.role) = 'admin'
  )
  OR EXISTS (
    SELECT 1
    FROM public.players player
    JOIN public.tournaments tournament
      ON tournament.id = player.tournament_id
    WHERE player.tournament_id = tournament_room_details.tournament_id
      AND player.user_id = (SELECT auth.uid())
      AND player.status IN ('pending', 'confirmed')
      AND tournament.starts_at IS NOT NULL
      AND now() >= tournament.starts_at - interval '7 minutes'
  )
);

-- Keep the existing admin-only ALL policy in place for room management.
