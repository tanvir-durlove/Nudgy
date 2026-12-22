// Nudgy chat proxy — Batch 2 PR-2: D1 cap + rewarded claim +
// kill-switch + counter, on top of PR-1 token verification.
// The model call is PR-3: /v1/chat reserves a turn, then refunds it and
// answers 501, proving the reserve/refund path without consuming cap.
// Spec: chat-batch2-proxy-cap-spec.md (§1.1, §1.3 order, §3, §3.5, §4).

import { verifyIdToken } from "./auth.js";
import {
  claimRewarded,
  cleanup,
  configFromEnv,
  getCap,
  killSwitch,
  refundTurn,
  reserveTurn,
  utcDay,
} from "./cap.js";

const MAX_BODY_BYTES = 16 * 1024; // spec §6

function json(status, body) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "content-type": "application/json" },
  });
}

async function readJsonBody(request) {
  const text = await request.text();
  if (new TextEncoder().encode(text).length > MAX_BODY_BYTES) {
    return { error: json(413, { error: "payload_too_large" }) };
  }
  if (!text) return { body: {} };
  try {
    return { body: JSON.parse(text) };
  } catch {
    return { error: json(400, { error: "invalid_json" }) };
  }
}

export default {
  async fetch(request, env) {
    const url = new URL(request.url);

    if (request.method === "GET" && url.pathname === "/health") {
      return json(200, { ok: true });
    }

    const route =
      request.method === "POST" && url.pathname === "/v1/chat"
        ? "chat"
        : request.method === "POST" && url.pathname === "/v1/rewarded/claim"
          ? "claim"
          : request.method === "GET" && url.pathname === "/v1/cap"
            ? "cap"
            : null;
    if (!route) return json(404, { error: "not_found" });

    const authHeader = request.headers.get("authorization") || "";
    const token = authHeader.startsWith("Bearer ") ? authHeader.slice(7) : null;
    const identity = token ? await verifyIdToken(token) : null;
    if (!identity) return json(401, { error: "unauthorized" });

    const config = configFromEnv(env);
    const nowMs = Date.now();
    const day = utcDay(nowMs);
    const db = env.DB;

    if (route === "cap") {
      return json(200, { cap: await getCap(db, identity.uid, day, config) });
    }

    const { body, error } = await readJsonBody(request);
    if (error) return error;

    if (route === "claim") {
      const result = await claimRewarded(
        db,
        { uid: identity.uid, day, nowMs },
        config,
      );
      return result.ok
        ? json(200, { cap: result.cap })
        : json(429, { error: result.error, cap: result.cap });
    }

    // route === "chat"
    const requestId = body?.requestId;
    if (typeof requestId !== "string" || requestId.length === 0 || requestId.length > 128) {
      return json(400, { error: "invalid_request" });
    }
    const blocked = await killSwitch(db, day, config);
    if (blocked) return json(blocked.status, { error: blocked.error });

    const reserved = await reserveTurn(
      db,
      { uid: identity.uid, day, requestId, nowMs },
      config,
    );
    if (!reserved.ok && reserved.error === "duplicate_request") {
      return json(409, { error: "duplicate_request" });
    }
    if (!reserved.ok) {
      return json(429, {
        error: "cap_exceeded",
        remaining: 0,
        rewardedAvailable: reserved.cap.rewardedAvailable,
        cap: reserved.cap,
      });
    }

    // PR-3 calls the model here. Until then the honest answer is 501
    // and the reserved turn is refunded — no cap consumed (spec §1.6).
    await refundTurn(db, requestId);
    return json(501, {
      error: "not_implemented",
      cap: await getCap(db, identity.uid, day, config),
    });
  },

  // Daily retention cleanup (spec §3.1).
  async scheduled(_event, env) {
    await cleanup(env.DB, Date.now());
  },
};
