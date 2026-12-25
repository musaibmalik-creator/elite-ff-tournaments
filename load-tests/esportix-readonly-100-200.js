import http from "k6/http";
import { check, sleep } from "k6";
import { Rate } from "k6/metrics";

const failedChecks = new Rate("esportix_failed_checks");

const baseUrl = (__ENV.SUPABASE_URL || "").replace(/\/$/, "");
const anonKey = __ENV.SUPABASE_ANON_KEY || "";
const testJwt = __ENV.TEST_USER_JWT || "";
const testUserId = __ENV.TEST_USER_ID || "";

if (!baseUrl || !anonKey || !testJwt || !testUserId) {
  throw new Error("Set SUPABASE_URL, SUPABASE_ANON_KEY, TEST_USER_JWT and TEST_USER_ID.");
}
if (baseUrl.includes("yenhkcditizmcekjeswy.supabase.co") && __ENV.ALLOW_PRODUCTION_LOAD_TEST !== "YES") {
  throw new Error("Production load test blocked. Set ALLOW_PRODUCTION_LOAD_TEST=YES only after explicit approval and during a quiet window.");
}

export const options = {
  scenarios: {
    read_only_ramp: {
      executor: "ramping-vus",
      startVUs: 0,
      stages: [
        { duration: "1m", target: 100 },
        { duration: "2m", target: 100 },
        { duration: "1m", target: 150 },
        { duration: "2m", target: 150 },
        { duration: "1m", target: 200 },
        { duration: "3m", target: 200 },
        { duration: "1m", target: 0 },
      ],
      gracefulRampDown: "30s",
    },
  },
  thresholds: {
    http_req_failed: ["rate<0.01"],
    http_req_duration: ["p(95)<1500", "p(99)<3000"],
    esportix_failed_checks: ["rate<0.01"],
  },
};

const headers = {
  apikey: anonKey,
  Authorization: `Bearer ${testJwt}`,
  Accept: "application/json",
};

export default function () {
  const requests = [
    {
      method: "GET",
      url: `${baseUrl}/rest/v1/tournaments?select=id&limit=10`,
      params: { headers, tags: { endpoint: "tournaments_read" } },
    },
    {
      method: "GET",
      url: `${baseUrl}/rest/v1/profiles?select=id&id=eq.${encodeURIComponent(testUserId)}&limit=1`,
      params: { headers, tags: { endpoint: "profile_read" } },
    },
    {
      method: "GET",
      url: `${baseUrl}/rest/v1/wallets?select=balance&user_id=eq.${encodeURIComponent(testUserId)}&limit=1`,
      params: { headers, tags: { endpoint: "wallet_read" } },
    },
  ];

  const responses = http.batch(requests);
  responses.forEach((response, index) => {
    const ok = check(response, {
      [`read_endpoint_${index + 1}_returns_200`]: (r) => r.status === 200,
    });
    failedChecks.add(!ok);
  });

  sleep(1);
}
