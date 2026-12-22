# Nudgy chat proxy

Cloudflare Worker for the chat rework (Batch 2: proxy + cap).
Spec: `chat-batch2-proxy-cap-spec.md` (goal hidden_files).

- PR-1: Worker skeleton, Firebase ID token verification
  (`src/auth.js`, RS256 + Google JWKS, no secret), `GET /health`.
- PR-2 (this): D1 cap (`src/cap.js`, `migrations/0001_init.sql`) —
  atomic reserve 5 free + 3 rewarded, refund, requestId idempotency,
  rewarded claim (max 3/day, 60s gap), kill-switch (manual +
  9,500-neuron ceiling), daily_totals counter, daily cleanup cron.
  `/v1/chat` reserves then refunds and answers 501 until PR-3.
  Also fixes the three CodeRabbit findings from PR #259 (JWKS refetch
  cooldown, atomic key-cache swap, post-verify expiry clock).
- PR-3: Workers AI model call (Gemma 4 26B) + system prompt v3 +
  output schema validation.

Tests: `npm test` (Node's built-in runner, no dependencies).
Deploy: `wrangler deploy` (free plan; no paid tier — billing guard).
