import { createClient } from "npm:@supabase/supabase-js@2";

const corsHeaders = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, x-client-info, apikey, content-type",
  "Access-Control-Allow-Methods": "POST, OPTIONS",
};

function base64url(input: Uint8Array | string) {
  const bytes = typeof input === "string" ? new TextEncoder().encode(input) : input;
  let binary = "";
  bytes.forEach((b) => binary += String.fromCharCode(b));
  return btoa(binary).replace(/=/g, "").replace(/\+/g, "-").replace(/\//g, "_");
}

function getJwtAal(token: string): string | null {
  const payload = token.split(".")[1];
  if (!payload) return null;
  const normalized = payload.replace(/-/g, "+").replace(/_/g, "/");
  try {
    const decoded = atob(normalized.padEnd(Math.ceil(normalized.length / 4) * 4, "="));
    return JSON.parse(decoded)?.aal || null;
  } catch {
    return null;
  }
}

function pemToArrayBuffer(pem: string) {
  const clean = pem.replace(/-----BEGIN PRIVATE KEY-----/g, "")
    .replace(/-----END PRIVATE KEY-----/g, "").replace(/\s/g, "");
  const binary = atob(clean);
  const bytes = new Uint8Array(binary.length);
  for (let i = 0; i < binary.length; i++) bytes[i] = binary.charCodeAt(i);
  return bytes.buffer;
}

async function getGoogleAccessToken(service: any) {
  const now = Math.floor(Date.now() / 1000);
  const header = base64url(JSON.stringify({ alg: "RS256", typ: "JWT" }));
  const claim = base64url(JSON.stringify({
    iss: service.client_email,
    scope: "https://www.googleapis.com/auth/firebase.messaging",
    aud: "https://oauth2.googleapis.com/token",
    iat: now,
    exp: now + 3600,
  }));
  const unsigned = header + "." + claim;
  const key = await crypto.subtle.importKey(
    "pkcs8",
    pemToArrayBuffer(service.private_key),
    { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" },
    false,
    ["sign"],
  );
  const signature = await crypto.subtle.sign(
    "RSASSA-PKCS1-v1_5",
    key,
    new TextEncoder().encode(unsigned),
  );
  const assertion = unsigned + "." + base64url(new Uint8Array(signature));
  const response = await fetch("https://oauth2.googleapis.com/token", {
    method: "POST",
    headers: { "Content-Type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({
      grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer",
      assertion,
    }),
  });
  const result = await response.json();
  if (!response.ok) throw new Error(result.error_description || "Google OAuth token failed");
  return result.access_token as string;
}

Deno.serve(async (req) => {
  if (req.method === "OPTIONS") return new Response("ok", { headers: corsHeaders });
  try {
    if (req.method !== "POST") throw new Error("Method not allowed");

    const supabaseUrl = Deno.env.get("SUPABASE_URL")!;
    const serviceKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!;
    const anonKey = Deno.env.get("SUPABASE_ANON_KEY")!;
    const serviceJson = Deno.env.get("FIREBASE_SERVICE_ACCOUNT");
    if (!serviceJson) throw new Error("FIREBASE_SERVICE_ACCOUNT secret is missing");

    const authHeader = req.headers.get("Authorization") || "";
    const jwt = authHeader.replace(/^Bearer\s+/i, "");
    if (!jwt) throw new Error("Login required");

    const adminClient = createClient(supabaseUrl, serviceKey);
    const userClient = createClient(supabaseUrl, anonKey, {
      global: { headers: { Authorization: "Bearer " + jwt } },
    });
    const { data: userData, error: userError } = await userClient.auth.getUser();
    if (userError || !userData.user) throw new Error("Invalid login session");

    const { data: profile, error: profileError } = await adminClient
      .from("profiles").select("role").eq("id", userData.user.id).maybeSingle();
    if (profileError || !profile) throw new Error("Unable to verify account");

    const payload = await req.json();
    const type = String(payload.type || "");
    const isAdmin = profile.role === "admin";
    if (isAdmin && type !== "deposit_request" && type !== "withdrawal_request" && getJwtAal(jwt) !== "aal2") {
      throw new Error("Admin MFA verification required");
    }
    let title = "";
    let body = "";
    let tournamentId: string | null = null;
    let recipients: string[] = [];
    let registeredPlayerRecipients = 0;

    if (type === "deposit_request" || type === "withdrawal_request") {
      const requestId = String(payload.request_id || "");
      if (!requestId) throw new Error("Request ID required");
      const table = type === "deposit_request" ? "deposits" : "withdrawals";
      const { data: request, error: requestError } = await adminClient
        .from(table).select("id,user_id,amount,status").eq("id", requestId).maybeSingle();
      if (requestError || !request || (!isAdmin && request.user_id !== userData.user.id) || request.status !== "pending") {
        throw new Error("Pending request not found or admin access required");
      }
      if (isAdmin) {
        recipients = [userData.user.id];
      } else {
        const { data: admins, error: adminsError } = await adminClient
          .from("profiles").select("id").eq("role", "admin");
        if (adminsError) throw new Error("Unable to find admin accounts");
        recipients = [...new Set((admins || []).map((a: any) => a.id).filter(Boolean))];
      }
      title = type === "deposit_request" ? "💰 New Deposit Request" : "💸 New Withdrawal Request";
      body = "A player submitted a " + (type === "deposit_request" ? "deposit" : "withdrawal") +
        " request of ₹" + Number(request.amount || 0).toFixed(2) + ". Open Elite FF Admin to review.";
    } else {
      if (!isAdmin) throw new Error("Admin access required");
    }

    if (type === "room_released") {
      tournamentId = String(payload.tournament_id || "");
      if (!tournamentId) throw new Error("Tournament ID required");

      const [{ data: tournament, error: tError }, { data: room, error: rError }] = await Promise.all([
        adminClient.from("tournaments").select("id,name,starts_at").eq("id", tournamentId).maybeSingle(),
        adminClient.from("tournament_room_details")
          .select("room_id,room_password,custom_id,custom_password")
          .eq("tournament_id", tournamentId).maybeSingle(),
      ]);
      if (tError || !tournament) throw new Error("Tournament not found");
      if (rError) throw new Error("Unable to verify room details");
      const hasRoom = !!(room?.room_id || room?.room_password || room?.custom_id || room?.custom_password);
      if (!hasRoom) throw new Error("Room details are empty");
      const { error: releaseError } = await adminClient
        .from("tournament_room_details")
        .update({ room_released_at: new Date().toISOString() })
        .eq("tournament_id", tournamentId);
      if (releaseError) throw new Error("Unable to release room details: " + releaseError.message);

      // Only notify accounts whose own player entry has a completed wallet payment.
      // Match both player.id and player.user_id so another player's payment cannot unlock this account.
      const { data: tournamentPlayers, error: playersError } = await adminClient
        .from("players")
        .select("id,user_id,status")
        .eq("tournament_id", tournamentId)
        .in("status", ["pending", "confirmed"]);
      if (playersError) throw new Error("Unable to verify tournament players: " + playersError.message);

      const eligiblePlayers = (tournamentPlayers || []).filter((player: any) => player.id && player.user_id);
      if (eligiblePlayers.length) {
        const playerIds = [...new Set(eligiblePlayers.map((player: any) => player.id))];
        const { data: payments, error: paymentsError } = await adminClient
          .from("wallet_transactions")
          .select("reference_id,user_id,type,status,amount")
          .in("reference_id", playerIds)
          .eq("type", "tournament_entry")
          .eq("status", "completed")
          .lt("amount", 0);
        if (paymentsError) throw new Error("Unable to verify entry payments: " + paymentsError.message);

        const paidEntries = new Set(
          (payments || []).map((payment: any) => payment.reference_id + ":" + payment.user_id)
        );
        recipients = [...new Set(
          eligiblePlayers
            .filter((player: any) => paidEntries.has(player.id + ":" + player.user_id))
            .map((player: any) => player.user_id)
            .filter(Boolean)
        )];
      } else {
        recipients = [];
      }

      // Count only paid accounts before applying each user's room-notification preference.
      registeredPlayerRecipients = recipients.length;
      title = "🎮 Room ID & Password Released";
      body = tournament.name + ": Room ID and Password are ready. Open your tournament dashboard to view them.";
    } else if (type === "broadcast") {
      title = String(payload.title || "").trim().slice(0, 100);
      body = String(payload.body || "").trim().slice(0, 500);
      if (!title || !body) throw new Error("Notification title and message are required");
      // Broadcast notifications go to all accounts, including admin accounts using the user app.
      const { data: users, error } = await adminClient.from("profiles").select("id");
      if (error) throw new Error("Unable to load accounts");
      recipients = [...new Set((users || []).map((u: any) => u.id).filter(Boolean))];
    } else if (type !== "deposit_request" && type !== "withdrawal_request") {
      throw new Error("Unknown notification type");
    }

    // Player request alerts are admin-only and must not be filtered by player preferences.
    const isAdminRequest = type === "deposit_request" || type === "withdrawal_request";
    const category = type === "room_released"
      ? "room"
      : String(payload.category || "announcement").toLowerCase();
    const preferenceColumn: Record<string, string> = {
      match: "match_notifications",
      tournament: "tournament_notifications",
      room: "room_notifications",
      wallet: "wallet_notifications",
      announcement: "announcement_notifications",
    };
    const preferenceField = preferenceColumn[category];
    if (!isAdminRequest && !preferenceField) throw new Error("Invalid notification category");
    if (!isAdminRequest && recipients.length) {
      const { data: preferences, error: preferenceError } = await adminClient
        .from("user_notification_preferences")
        .select("user_id,enabled,match_notifications,tournament_notifications,room_notifications,wallet_notifications,announcement_notifications")
        .in("user_id", recipients);
      if (preferenceError) throw new Error("Unable to load notification preferences");
      const preferenceByUser = new Map((preferences || []).map((p: any) => [p.user_id, p]));
      recipients = recipients.filter((userId) => {
        const pref: any = preferenceByUser.get(userId);
        if (!pref) return true; // New accounts receive notifications by default.
        return pref.enabled !== false && pref[preferenceField] !== false;
      });
    }

    if (!recipients.length) {
      const message = type === "room_released"
        ? (registeredPlayerRecipients === 0
          ? "Room details released, but no players have a completed individual entry payment."
          : "Room details released, but all paid players have disabled room notifications.")
        : "No eligible recipients yet.";
      return new Response(JSON.stringify({
        success: true,
        recipients: 0,
        phoneTokens: 0,
        pushSent: 0,
        pushFailed: 0,
        message,
      }), {
        headers: { ...corsHeaders, "Content-Type": "application/json" },
      });
    }

    // Save request alerts in each admin's in-panel notification history too.
    // The player request types are allowed by the user_notifications check constraint.
    // Deposit/withdrawal history rows are created by the database trigger.
    // Do not insert a second copy here; this function only delivers the admin phone push.
    if (!isAdminRequest) {
      const rows = recipients.map((user_id) => ({
        user_id, title, body,
        notification_type: type === "room_released" ? "room_released" : "general",
        tournament_id: tournamentId,
      }));
      const { error: insertError } = await adminClient.from("user_notifications").insert(rows);
      if (insertError) throw new Error("Notification history save failed: " + insertError.message);
    }

    const { data: subscriptions, error: subError } = await adminClient
      .from("push_subscriptions").select("id,user_id,fcm_token").in("user_id", recipients);
    if (subError) throw new Error("Unable to load push subscriptions");

    const service = JSON.parse(serviceJson);
    const accessToken = await getGoogleAccessToken(service);
    const projectId = service.project_id;
    let sent = 0;
    let failed = 0;
    const invalidIds: string[] = [];
    const firebaseErrors: string[] = [];
    const deliveryRows: any[] = [];

    for (const sub of subscriptions || []) {
      const response = await fetch(
        "https://fcm.googleapis.com/v1/projects/" + projectId + "/messages:send",
        {
          method: "POST",
          headers: {
            "Authorization": "Bearer " + accessToken,
            "Content-Type": "application/json",
          },
          body: JSON.stringify({
            message: {
              token: sub.fcm_token,
              // Data-only lets Android's messaging service and the web worker
              // consistently display alerts in foreground and background.
              data: {
                title,
                body,
                type,
                tournamentId: tournamentId || "",
                url: isAdminRequest
                  ? "https://elite-ff-admin.vercel.app/"
                  : (tournamentId
                    ? "https://elite-ff-tournaments-nine.vercel.app/user.html?tournament=" + tournamentId
                    : "https://elite-ff-tournaments-nine.vercel.app/user.html"),
              },
              android: { priority: "HIGH", ttl: "3600s" },
              webpush: { headers: { Urgency: "high", TTL: "3600" } },
            },
          }),
        },
      );
      if (response.ok) {
        sent++;
        deliveryRows.push({user_id:sub.user_id,notification_type:type,title,delivery_status:"accepted_by_fcm"});
      } else {
        failed++;
        const detail = await response.text();
        deliveryRows.push({user_id:sub.user_id,notification_type:type,title,delivery_status:"failed",error_message:detail.slice(0,500)});
        if (firebaseErrors.length < 3) firebaseErrors.push(detail.slice(0, 350));
        if (detail.includes("UNREGISTERED") || detail.includes("registration-token-not-registered")) {
          invalidIds.push(sub.id);
        }
      }
    }

    let deliveryLogSaved = true;
    if (deliveryRows.length) {
      const { error: deliveryLogError } = await adminClient.from("notification_delivery_log").insert(deliveryRows);
      if (deliveryLogError) {
        deliveryLogSaved = false;
        console.error("Notification delivery log insert failed:", deliveryLogError.message);
      }
    }

    if (invalidIds.length) {
      await adminClient.from("push_subscriptions").delete().in("id", invalidIds);
    }

    const accountsWithPush = new Set((subscriptions || []).map((sub: any) => sub.user_id)).size;
    return new Response(JSON.stringify({
      success: true,
      recipients: recipients.length,
      registeredPlayers: type === "room_released" ? registeredPlayerRecipients : recipients.length,
      accountsWithPush,
      accountsWithoutPush: Math.max(0, recipients.length - accountsWithPush),
      phoneTokens: (subscriptions || []).length,
      pushSent: sent,
      pushFailed: failed,
      deliveryLogSaved,
      firebaseErrors,
    }), { headers: { ...corsHeaders, "Content-Type": "application/json" } });
  } catch (error) {
    return new Response(JSON.stringify({ error: error.message || String(error) }), {
      status: 400,
      headers: { ...corsHeaders, "Content-Type": "application/json" },
    });
  }
});
