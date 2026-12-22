# Nudgy chat proxy

Cloudflare Worker for the chat rework (Batch 2: proxy + cap).
Spec: `chat-batch2-proxy-cap-spec.md` (goal hidden_files).

- PR-1 (this): Worker skeleton, Firebase ID token verification
  (`src/auth.js`, RS256 + Google JWKS, no secret), `GET /health`.
  Authenticated `/v1/*` routes answer 501 until PR-2/PR-3.
- PR-2: D1 cap + rewarded claim + kill-switch + counter.
- PR-3: Workers AI model call (Gemma 4 26B) + system prompt v3 +
  output schema validation.

Tests: `npm test` (Node's built-in runner, no dependencies).
Deploy: `wrangler deploy` (free plan; no paid tier — billing guard).
