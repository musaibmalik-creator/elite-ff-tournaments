import { createClient } from "npm:@supabase/supabase-js@2";

const corsHeaders = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, apikey, content-type, x-client-info",
  "Access-Control-Allow-Methods": "POST, OPTIONS",
};

const json = (body: unknown, status = 200) =>
  new Response(JSON.stringify(body), {
    status,
    headers: { ...corsHeaders, "Content-Type": "application/json" },
  });

function isPaymentIssue(text: string) {
  return /(deposit|withdraw|withdrawal|payment|utr|transaction|upi|paisa|money|amount|wallet|receive|received|credit|refund)/i.test(text);
}

function fallbackReply(message: string) {
  const text = message.toLowerCase();
  if (/(withdraw|withdrawal|payout)/i.test(text)) {
    return "Aapka withdrawal normally 24 hours ke andar receive ho jata hai. Agar 24 hours complete ho gaye hain aur payment nahi mili, toh withdrawal request ID ya date share karein. Aapki complaint admin review ke liye forward kar di gayi hai. OTP ya password kabhi share na karein.";
  }
  if (/(deposit|utr|upi|payment|paisa|wallet.*(add|credit)|receive.*(deposit|payment))/i.test(text)) {
    return "Deposit normally 10–15 minutes mein wallet mein update ho jata hai. Agar 15 minutes ke baad bhi update nahi hua, toh UTR number aur deposit amount share karein. Aapki complaint admin review ke liye forward kar di gayi hai. OTP ya password share na karein.";
  }
  return "ESPORTX Support se contact karne ka shukriya. Apni problem thori detail mein batayein. Main aapki chat save kar raha hoon; zaroorat par admin team isay review kar sakti hai. Apna password, OTP ya full payment credentials share na karein.";
}

async function generateReply(message: string, history: Array<{ sender_role: string; content: string }>) {
  const apiKey = Deno.env.get("OPENAI_API_KEY");
  if (!apiKey) return fallbackReply(message);

  const model = Deno.env.get("ESPORTX_SUPPORT_MODEL") || "gpt-5.4-mini";
  const messages = [
    {
      role: "system",
      content: [
        "You are ESPORTX Support, a helpful in-app customer support assistant. Speak in the user's language; if they use Roman Urdu, reply in Roman Urdu.",
        "Never claim to be a human employee. Do not mention internal provider names.",
        "ESPORTX support guidance: deposits normally update in 10–15 minutes; withdrawals normally arrive within 24 hours.",
        "For deposit/withdrawal/payment complaints, explain the relevant timeframe, ask only for safe references such as UTR or withdrawal request date/ID, and say the conversation is visible to the admin team for review.",
        "Never ask for passwords, OTPs, card PINs, full bank credentials, or remote access. Never claim money was received, approved, sent, or credited unless verified by a trusted transaction status supplied in the conversation (none is supplied here).",
        "Do not promise a resolution time or make wallet changes. Admin approval is required for any manual action. Keep replies concise and practical.",
      ].join(" "),
    },
    ...history.filter((item, index) => !(index === history.length - 1 && item.sender_role === "user" && item.content === message)).slice(-12).map((item) => ({
      role: item.sender_role === "assistant" ? "assistant" : item.sender_role === "admin" ? "assistant" : "user",
      content: item.content,
    })),
    { role: "user", content: message },
  ];

  try {
    const response = await fetch("https://api.openai.com/v1/chat/completions", {
      method: "POST",
      headers: {
        "Authorization": `Bearer ${apiKey}`,
        "Content-Type": "application/json",
      },
      body: JSON.stringify({ model, messages, reasoning_effort: "low", max_completion_tokens: 320, verbosity: "low" }),
    });
    if (!response.ok) {
      console.error("Support model request failed:", response.status, await response.text());
      return fallbackReply(message);
    }
    const data = await response.json();
    const answer = data?.choices?.[0]?.message?.content;
    return typeof answer === "string" && answer.trim() ? answer.trim().slice(0, 3500) : fallbackReply(message);
  } catch (error) {
    console.error("Support model error:", error);
    return fallbackReply(message);
  }
}

Deno.serve(async (req: Request) => {
  if (req.method === "OPTIONS") return new Response("ok", { headers: corsHeaders });
  if (req.method !== "POST") return json({ error: "Method not allowed" }, 405);

  try {
    const authHeader = req.headers.get("Authorization") || "";
    const token = authHeader.replace(/^Bearer\s+/i, "");
    if (!token) return json({ error: "Authentication required" }, 401);

    const url = Deno.env.get("SUPABASE_URL")!;
    const publishableMap = Deno.env.get("SUPABASE_PUBLISHABLE_KEYS");
    const publishableKey = publishableMap
      ? JSON.parse(publishableMap).default
      : Deno.env.get("SUPABASE_ANON_KEY");
    const secretMap = Deno.env.get("SUPABASE_SECRET_KEYS");
    const serviceKey = secretMap
      ? JSON.parse(secretMap).default
      : Deno.env.get("SUPABASE_SERVICE_ROLE_KEY");
    if (!publishableKey || !serviceKey) return json({ error: "Support backend is not configured" }, 500);

    const authClient = createClient(url, publishableKey, {
      auth: { persistSession: false, autoRefreshToken: false },
    });
    const { data: authData, error: authError } = await authClient.auth.getUser(token);
    if (authError || !authData.user) return json({ error: "Invalid or expired session" }, 401);

    const admin = createClient(url, serviceKey, {
      auth: { persistSession: false, autoRefreshToken: false },
    });
    const userId = authData.user.id;
    const { data: profile } = await admin.from("profiles").select("role,display_name,ff_name,email").eq("id", userId).maybeSingle();
    const isAdmin = profile?.role === "admin";
    const body = await req.json();
    const action = String(body.action || "send");

    if (action === "admin_reply" || action === "set_status") {
      if (!isAdmin) return json({ error: "Admin access required" }, 403);
      const conversationId = String(body.conversation_id || "");
      if (!conversationId) return json({ error: "Conversation ID required" }, 400);
      if (action === "admin_reply") {
        const content = String(body.message || "").trim();
        if (!content || content.length > 4000) return json({ error: "Reply must be 1–4000 characters" }, 400);
        const { error: insertError } = await admin.from("support_messages").insert({
          conversation_id: conversationId,
          sender_id: userId,
          sender_role: "admin",
          content,
        });
        if (insertError) throw insertError;
        await admin.from("support_conversations").update({
          status: "open",
          updated_at: new Date().toISOString(),
          last_message_at: new Date().toISOString(),
        }).eq("id", conversationId);
        return json({ ok: true });
      }
      const status = String(body.status || "");
      if (!["open", "needs_admin", "closed"].includes(status)) return json({ error: "Invalid status" }, 400);
      const { error: updateError } = await admin.from("support_conversations").update({
        status,
        updated_at: new Date().toISOString(),
      }).eq("id", conversationId);
      if (updateError) throw updateError;
      return json({ ok: true, status });
    }

    if (action !== "send" || isAdmin) return json({ error: "Invalid support action" }, 400);
    const message = String(body.message || "").trim();
    if (!message || message.length > 1000) return json({ error: "Message must be 1–1000 characters" }, 400);

    let conversationId = String(body.conversation_id || "");
    let conversation: any = null;
    if (conversationId) {
      const { data, error } = await admin.from("support_conversations")
        .select("id,user_id,status")
        .eq("id", conversationId)
        .eq("user_id", userId)
        .maybeSingle();
      if (error) throw error;
      conversation = data;
      if (!conversation) return json({ error: "Conversation not found" }, 404);
      if (conversation.status === "closed") conversation = null;
    }
    if (!conversation) {
      const { data, error } = await admin.from("support_conversations")
        .select("id,user_id,status")
        .eq("user_id", userId)
        .neq("status", "closed")
        .order("last_message_at", { ascending: false })
        .limit(1)
        .maybeSingle();
      if (error) throw error;
      conversation = data;
    }
    if (!conversation) {
      const { data, error } = await admin.from("support_conversations")
        .insert({ user_id: userId, subject: "Customer Support" })
        .select("id,user_id,status")
        .single();
      if (error) throw error;
      conversation = data;
    }
    conversationId = conversation.id;

    const now = new Date().toISOString();
    const { error: userMessageError } = await admin.from("support_messages").insert({
      conversation_id: conversationId,
      sender_id: userId,
      sender_role: "user",
      content: message,
    });
    if (userMessageError) throw userMessageError;

    const paymentIssue = isPaymentIssue(message);
    const nextStatus = paymentIssue ? "needs_admin" : "open";
    await admin.from("support_conversations").update({
      status: nextStatus,
      updated_at: now,
      last_message_at: now,
      ...(paymentIssue ? { escalated_at: now } : {}),
    }).eq("id", conversationId);

    const { data: historyRows } = await admin.from("support_messages")
      .select("sender_role,content")
      .eq("conversation_id", conversationId)
      .order("created_at", { ascending: true })
      .limit(15);
    const reply = await generateReply(message, historyRows || []);
    const { error: assistantError } = await admin.from("support_messages").insert({
      conversation_id: conversationId,
      sender_id: null,
      sender_role: "assistant",
      content: reply,
    });
    if (assistantError) throw assistantError;
    await admin.from("support_conversations").update({
      updated_at: new Date().toISOString(),
      last_message_at: new Date().toISOString(),
    }).eq("id", conversationId);

    return json({
      ok: true,
      conversation_id: conversationId,
      reply,
      status: nextStatus,
      escalated: paymentIssue,
      ai_enabled: Boolean(Deno.env.get("OPENAI_API_KEY")),
    });
  } catch (error) {
    console.error("ESPORTX support function error:", error);
    return json({ error: error instanceof Error ? error.message : "Support request failed" }, 500);
  }
});
