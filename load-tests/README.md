# ESPORTIX read-only concurrency test (100–200 VUs)

This test is deliberately limited to authenticated **GET** requests against the Android app's Supabase data API:
- tournament list (IDs only)
- one dedicated test user's profile row
- the same test user's wallet balance row

It does **not** sign users up, create deposits, call FamGateway, submit UTRs, join tournaments, change wallets, send notifications, or write database rows.

## Required environment

Use a dedicated test account and its current access token. Never commit credentials.

```bash
export SUPABASE_URL="https://YOUR_PROJECT.supabase.co"
export SUPABASE_ANON_KEY="YOUR_PUBLISHABLE_OR_ANON_KEY"
export TEST_USER_JWT="ACCESS_TOKEN_FOR_DEDICATED_TEST_ACCOUNT"
export TEST_USER_ID="UUID_OF_THE_SAME_TEST_ACCOUNT"
```

Run with k6:

```bash
k6 run load-tests/esportix-readonly-100-200.js
```

## Stages

- 0 → 100 virtual users over 1 minute; hold 2 minutes
- 100 → 150 over 1 minute; hold 2 minutes
- 150 → 200 over 1 minute; hold 3 minutes
- ramp down over 1 minute

Each virtual user makes three read-only requests per iteration. This approximates app data reads, not a complete device/UI test and not 200 unique authenticated accounts.

## Safety

- Prefer a separate staging Supabase project with production-like schema and indexes.
- Do not run against production without explicit owner approval and a quiet maintenance window.
- The production project ID used by the app is blocked by default. Only after approval, set `ALLOW_PRODUCTION_LOAD_TEST=YES`.
- Use only a dedicated test account. Do not use a real player's JWT.
- Stop immediately if error rate exceeds 1%, p95 exceeds 1.5 seconds for sustained periods, database CPU/connections spike, or real users report slowness.
- Passing this test does not prove payment, webhook, wallet-write, tournament-join, Realtime, or 10,000-user capacity.
