// Nudgy chat proxy — Batch 2 complete: token verification (PR-1),
// D1 cap + rewarded claim + kill-switch + counter (PR-2), model call
// with prompt v3 + output validation (PR-3).
// Spec: chat-batch2-proxy-cap-spec.md (§1, §2, §3, §4, §6).

import { verifyIdToken } from "./auth.js";
import {
  claimRewarded,
  cleanup,
  completeTurn,
  configFromEnv,
  getCap,
  killSwitch,
  recordNeurons,
  refundTurn,
  reserveTurn,
  utcDay,
} from "./cap.js";
import { callModel, validateChatRequest } from "./model.js";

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

    // Spec §1.3 order for chat: body size + schema first (400/413, cap
    // untouched), then token verification (401).
    let chatRequest = null;
    if (route === "chat") {
      const { body, error } = await readJsonBody(request);
      if (error) return error;
      const validated = validateChatRequest(body);
      if (!validated.ok) return json(400, { error: "invalid_request" });
      chatRequest = validated.value;
    }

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

    let body = chatRequest;
    if (route === "claim") {
      const parsed = await readJsonBody(request);
      if (parsed.error) return parsed.error;
      body = parsed.body;
    }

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

    // route === "chat" (schema already validated above)
    const requestId = chatRequest.requestId;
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

    // Model call (PR-3): one retry on the same model (F1). Neurons are
    // recorded for every attempt so the daily ceiling stays honest,
    // including failed ones (spec §4).
    const result = await callModel(env.AI, chatRequest);
    await recordNeurons(db, day, Math.round(result.neurons));
    if (!result.ok) {
      // Turn refunded: a failed call never costs the user quota (§1.6).
      await refundTurn(db, requestId);
      const status = result.error === "budget_exhausted" ? 503 : 502;
      return json(status, {
        error: result.error,
        cap: await getCap(db, identity.uid, day, config),
      });
    }
    await completeTurn(db, requestId);
    return json(200, {
      ...result.value,
      cap: await getCap(db, identity.uid, day, config),
    });
  },

  // Daily retention cleanup (spec §3.1).
  async scheduled(_event, env) {
    await cleanup(env.DB, Date.now());
  },
};
