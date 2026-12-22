# Nudgy chat proxy

Cloudflare Worker for the chat rework (Batch 2: proxy + cap).
Spec: `chat-batch2-proxy-cap-spec.md` (goal hidden_files).

- PR-1: Worker skeleton, Firebase ID token verification
  (`src/auth.js`, RS256 + Google JWKS, no secret), `GET /health`.
- PR-2: D1 cap (`src/cap.js`, `migrations/0001_init.sql`) —
  atomic reserve 5 free + 3 rewarded, refund, requestId idempotency,
  rewarded claim (max 3/day, 60s gap), kill-switch (manual +
  9,500-neuron ceiling), daily_totals counter, daily cleanup cron.
  Also fixes the three CodeRabbit findings from PR #259 (JWKS refetch
  cooldown, atomic key-cache swap, post-verify expiry clock).
- PR-3 (this): Workers AI model call (`src/model.js`, AI binding,
  model hardcoded `@cf/google/gemma-4-26b-a4b-it`,
  `enable_thinking=false`) + system prompt v3 verbatim
  (`src/system-prompt-v3.md`, embedded via generated `src/prompt.js`;
  a test asserts byte equality and the eval file's SHA-256) +
  proxy-built upcoming_days date table + output schema validation
  (invented targetTaskId = invalid) + one same-model retry (F1),
  refund on failure, template reply when only the reply is bad (D6).

The context shape sent to the model replicates the eval runner exactly;
changing prompt or context shape means a new eval (spec §1.4).

Tests: `npm test` (Node's built-in runner, no dependencies).
Deploy: `wrangler deploy` (free plan; no paid tier — billing guard).
