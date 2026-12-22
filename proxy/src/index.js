// Nudgy chat proxy — Batch 2 PR-1: Worker skeleton + Firebase ID token
// verification + /health. Cap (PR-2) and model call (PR-3) are NOT here;
// authenticated /v1/* routes answer 501 until those PRs land.
// Spec: chat-batch2-proxy-cap-spec.md (§1.1 endpoints, §2 auth).

import { verifyIdToken } from "./auth.js";

function json(status, body) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "content-type": "application/json" },
  });
}

export default {
  async fetch(request) {
    const url = new URL(request.url);

    if (request.method === "GET" && url.pathname === "/health") {
      return json(200, { ok: true });
    }

    const isV1Route =
      (request.method === "POST" && url.pathname === "/v1/chat") ||
      (request.method === "POST" && url.pathname === "/v1/rewarded/claim") ||
      (request.method === "GET" && url.pathname === "/v1/cap");
    if (!isV1Route) return json(404, { error: "not_found" });

    const authHeader = request.headers.get("authorization") || "";
    const token = authHeader.startsWith("Bearer ") ? authHeader.slice(7) : null;
    const identity = token ? await verifyIdToken(token) : null;
    if (!identity) return json(401, { error: "unauthorized" });

    // PR-2 (cap) / PR-3 (model) land here. Until then: honest 501,
    // no cap consumed, no model called.
    return json(501, { error: "not_implemented" });
  },
};
