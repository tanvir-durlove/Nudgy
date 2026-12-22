// D1 cap accounting for the chat proxy (Batch 2 PR-2).
// Spec: chat-batch2-proxy-cap-spec.md §3 (cap), §3.5 (kill-switch),
// §4 (50-user trigger counter). Decisions F2 (UTC day), F3 (app claim,
// v1), F5 (limits in Worker config), F9 (neuron ceiling 9,500).
//
// Counts only: no message or task title ever reaches D1.
// `db` is the D1 binding (prepare/bind/first/run/batch); unit tests pass
// a node:sqlite-backed adapter with the same shape so the real SQL runs.

export const DEFAULT_CONFIG = {
  freeLimit: 5, // D3
  rewardedMax: 3, // D3
  neuronCeiling: 9500, // F9: stop before the 10,000 free wall
  rewardedClaimGapMs: 60_000, // §3.3 path A
};

export function configFromEnv(env = {}) {
  const num = (value, fallback) => {
    const n = Number(value);
    return Number.isFinite(n) && n >= 0 ? n : fallback;
  };
  return {
    freeLimit: num(env.FREE_LIMIT, DEFAULT_CONFIG.freeLimit),
    rewardedMax: num(env.REWARDED_MAX, DEFAULT_CONFIG.rewardedMax),
    neuronCeiling: num(env.NEURON_CEILING, DEFAULT_CONFIG.neuronCeiling),
    rewardedClaimGapMs: DEFAULT_CONFIG.rewardedClaimGapMs,
    chatEnabled: env.CHAT_ENABLED !== "false",
  };
}

/** UTC calendar day 'YYYY-MM-DD' for an epoch-ms instant (F2). */
export function utcDay(nowMs) {
  return new Date(nowMs).toISOString().slice(0, 10);
}

function capView(row, config) {
  const used = row?.turns_used ?? 0;
  const rewardedGranted = row?.rewarded_granted ?? 0;
  const limit = config.freeLimit + rewardedGranted;
  return {
    used,
    freeLimit: config.freeLimit,
    rewardedGranted,
    remaining: Math.max(0, limit - used),
    rewardedAvailable: rewardedGranted < config.rewardedMax,
  };
}

async function usageRow(db, uid, day) {
  return db
    .prepare(
      "SELECT turns_used, rewarded_granted, last_rewarded_claim_at " +
        "FROM daily_usage WHERE uid = ? AND day = ?",
    )
    .bind(uid, day)
    .first();
}

/** Today's cap for one user (GET /v1/cap). Read-only. */
export async function getCap(db, uid, day, config) {
  return capView(await usageRow(db, uid, day), config);
}

/**
 * Kill-switch layers 1-2 (spec §3.5; layer 3 is Cloudflare's own quota,
 * handled where the model is called, PR-3).
 * Returns null when chat may proceed, else { status, error }.
 */
export async function killSwitch(db, day, config) {
  if (!config.chatEnabled) return { status: 503, error: "chat_unavailable" };
  const totals = await db
    .prepare("SELECT neurons FROM daily_totals WHERE day = ?")
    .bind(day)
    .first();
  if ((totals?.neurons ?? 0) >= config.neuronCeiling) {
    return { status: 503, error: "budget_exhausted" };
  }
  return null;
}

/**
 * Reserve one turn. Outcomes:
 *  { ok: true, cap }                  turn reserved (state 'reserved')
 *  { ok: false, error: 'duplicate_request' }  same requestId already
 *                                      reserved/done — cap NOT cut twice
 *  { ok: false, error: 'cap_exceeded', cap }
 * A previously refunded requestId may reserve again (its cap was given
 * back, so reusing the id cannot double-charge).
 */
export async function reserveTurn(db, { uid, day, requestId, nowMs }, config) {
  const existing = await db
    .prepare("SELECT uid, state FROM processed_requests WHERE request_id = ?")
    .bind(requestId)
    .first();
  if (existing && existing.state !== "refunded") {
    return { ok: false, error: "duplicate_request" };
  }
  if (existing && existing.uid !== uid) {
    return { ok: false, error: "duplicate_request" };
  }

  // Claim the requestId first: the PRIMARY KEY is the race guard for
  // parallel retries carrying the same id.
  if (existing) {
    await db
      .prepare(
        "UPDATE processed_requests SET state = 'reserved', day = ?, created_at = ? " +
          "WHERE request_id = ? AND state = 'refunded'",
      )
      .bind(day, nowMs, requestId)
      .run();
  } else {
    try {
      await db
        .prepare(
          "INSERT INTO processed_requests (request_id, uid, day, state, created_at) " +
            "VALUES (?, ?, ?, 'reserved', ?)",
        )
        .bind(requestId, uid, day, nowMs)
        .run();
    } catch {
      return { ok: false, error: "duplicate_request" };
    }
  }

  // Atomic check-and-increment: the WHERE is evaluated against the row
  // being updated, so parallel requests cannot pass the limit (§3.2).
  await db
    .prepare(
      "INSERT INTO daily_usage (uid, day) VALUES (?, ?) " +
        "ON CONFLICT(uid, day) DO NOTHING",
    )
    .bind(uid, day)
    .run();
  const reserved = await db
    .prepare(
      "UPDATE daily_usage SET turns_used = turns_used + 1 " +
        "WHERE uid = ? AND day = ? AND turns_used < ? + rewarded_granted " +
        "RETURNING turns_used, rewarded_granted",
    )
    .bind(uid, day, config.freeLimit)
    .first();

  if (!reserved) {
    await db
      .prepare("DELETE FROM processed_requests WHERE request_id = ?")
      .bind(requestId)
      .run();
    return {
      ok: false,
      error: "cap_exceeded",
      cap: capView(await usageRow(db, uid, day), config),
    };
  }

  // 50-user trigger counter (§4): first turn of the day = new unique user.
  const firstTurn = reserved.turns_used === 1 ? 1 : 0;
  await db
    .prepare(
      "INSERT INTO daily_totals (day, turns, unique_users) VALUES (?, 1, ?) " +
        "ON CONFLICT(day) DO UPDATE SET turns = turns + 1, " +
        "unique_users = unique_users + ?",
    )
    .bind(day, firstTurn, firstTurn)
    .run();

  return { ok: true, cap: capView(reserved, config) };
}

/** Mark a reserved turn successfully completed (model answered, PR-3). */
export async function completeTurn(db, requestId) {
  await db
    .prepare(
      "UPDATE processed_requests SET state = 'done' " +
        "WHERE request_id = ? AND state = 'reserved'",
    )
    .bind(requestId)
    .run();
}

/**
 * Give a reserved turn back (model failure, spec §1.6/§3.4). Idempotent:
 * refunding a done/refunded/unknown request changes nothing.
 */
export async function refundTurn(db, requestId) {
  const row = await db
    .prepare(
      "SELECT uid, day, state FROM processed_requests WHERE request_id = ?",
    )
    .bind(requestId)
    .first();
  if (!row || row.state !== "reserved") return false;

  const updated = await db
    .prepare(
      "UPDATE daily_usage SET turns_used = MAX(turns_used - 1, 0) " +
        "WHERE uid = ? AND day = ? RETURNING turns_used",
    )
    .bind(row.uid, row.day)
    .first();
  const backToZero = updated?.turns_used === 0 ? 1 : 0;
  await db.batch([
    db
      .prepare(
        "UPDATE daily_totals SET turns = MAX(turns - 1, 0), " +
          "unique_users = MAX(unique_users - ?, 0) WHERE day = ?",
      )
      .bind(backToZero, row.day),
    db
      .prepare(
        "UPDATE processed_requests SET state = 'refunded' WHERE request_id = ?",
      )
      .bind(requestId),
  ]);
  return true;
}

/**
 * Rewarded grant, path A (F3): app claims after the ad; proxy enforces
 * max 3/day and a 60s gap between claims. Worst-case abuse is bounded
 * at +3 turns/day/user (spec §3.3).
 */
export async function claimRewarded(db, { uid, day, nowMs }, config) {
  await db
    .prepare(
      "INSERT INTO daily_usage (uid, day) VALUES (?, ?) " +
        "ON CONFLICT(uid, day) DO NOTHING",
    )
    .bind(uid, day)
    .run();
  const granted = await db
    .prepare(
      "UPDATE daily_usage SET rewarded_granted = rewarded_granted + 1, " +
        "last_rewarded_claim_at = ? " +
        "WHERE uid = ? AND day = ? AND rewarded_granted < ? " +
        "AND (last_rewarded_claim_at IS NULL OR last_rewarded_claim_at <= ?) " +
        "RETURNING turns_used, rewarded_granted",
    )
    .bind(nowMs, uid, day, config.rewardedMax, nowMs - config.rewardedClaimGapMs)
    .first();
  if (granted) return { ok: true, cap: capView(granted, config) };

  const row = await usageRow(db, uid, day);
  const error =
    (row?.rewarded_granted ?? 0) >= config.rewardedMax
      ? "rewarded_limit"
      : "rewarded_too_soon";
  return { ok: false, error, cap: capView(row, config) };
}

/** Add model usage to the day's neuron total (PR-3; kill-switch layer 2). */
export async function recordNeurons(db, day, neurons) {
  await db
    .prepare(
      "INSERT INTO daily_totals (day, neurons) VALUES (?, ?) " +
        "ON CONFLICT(day) DO UPDATE SET neurons = neurons + ?",
    )
    .bind(day, neurons, neurons)
    .run();
}

/**
 * Retention cleanup (spec §3.1): daily_usage 90 days,
 * processed_requests 7 days, daily_totals kept (trigger history).
 */
export async function cleanup(db, nowMs) {
  const usageBefore = utcDay(nowMs - 90 * 86_400_000);
  const requestsBefore = nowMs - 7 * 86_400_000;
  await db.batch([
    db.prepare("DELETE FROM daily_usage WHERE day < ?").bind(usageBefore),
    db
      .prepare("DELETE FROM processed_requests WHERE created_at < ?")
      .bind(requestsBefore),
  ]);
}
