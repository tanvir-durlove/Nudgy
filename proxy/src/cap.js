// D1 cap accounting for the chat proxy (Batch 2 PR-2).
// Spec: chat-batch2-proxy-cap-spec.md §3 (cap), §3.5 (kill-switch),
// §4 (50-user trigger counter). Decisions F2 (UTC day), F3 (app claim,
// v1), F5 (limits in Worker config), F9 (neuron ceiling 9,500).
//
// Counts only: no message or task title ever reaches D1.
// `db` is the D1 binding (prepare/bind/first/run/batch); unit tests pass
// a node:sqlite-backed adapter with the same shape so the real SQL runs.
//
// PR #261 review fixes:
// - Admission is bound to settlement by a per-reservation token: of two
//   concurrent retries on a refunded requestId exactly one wins the
//   claim UPDATE; the loser gets duplicate_request, never a model run.
// - Neurons are pre-charged at reserve time (estimate for both model
//   attempts) with an atomic ceiling check, then settled to the actual
//   usage. The daily total therefore never undercounts in-flight work,
//   concurrent requests cannot all slip under the ceiling, and a failed
//   settle write leaves the estimate counted (safe overcount, bounded
//   by the estimate) instead of losing the usage record.
// - Refund is a claimed state transition (reserved -> refunding ->
//   refunded) with the decrement batch marking refund_applied, so a
//   crash mid-refund is recoverable exactly once. Stale reservations
//   (older than any possible model call) are swept on the user's next
//   reserve and in the daily cleanup.

export const DEFAULT_CONFIG = {
  freeLimit: 5, // D3
  rewardedMax: 3, // D3
  neuronCeiling: 9500, // F9: stop before the 10,000 free wall
  rewardedClaimGapMs: 60_000, // §3.3 path A
};

// Eval average 29.9 neurons/call, two attempts max (F1 retry).
export const NEURON_RESERVE_ESTIMATE = 60;
// Model timeout is 15s x2 attempts; a reservation older than this with
// no settlement belongs to a dead request and may be refunded.
export const STALE_RESERVATION_MS = 60_000;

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
 * handled where the model is called, PR-3). The neuron total includes
 * pre-charged estimates for in-flight requests, so this also reflects
 * concurrent work. reserveTurn re-checks the ceiling atomically.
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
 *  { ok: true, cap, reservationToken, neuronEstimate }
 *  { ok: false, error: 'duplicate_request' }  same requestId already
 *                                      reserved/done — cap NOT cut twice
 *  { ok: false, error: 'cap_exceeded', cap }
 *  { ok: false, error: 'budget_exhausted' }  neuron ceiling would break
 * A previously refunded requestId may reserve again (its cap was given
 * back, so reusing the id cannot double-charge) — but only the retry
 * that wins the claim UPDATE proceeds; concurrent losers are duplicates.
 */
export async function reserveTurn(db, { uid, day, requestId, nowMs }, config) {
  // Recover this user's stranded reservations first (dead request whose
  // refund never landed), so a same-id retry can proceed cleanly.
  await sweepStaleReservations(db, nowMs, { uid });

  const existing = await db
    .prepare("SELECT uid, state FROM processed_requests WHERE request_id = ?")
    .bind(requestId)
    .first();
  if (existing && (existing.state !== "refunded" || existing.uid !== uid)) {
    return { ok: false, error: "duplicate_request" };
  }

  // Claim the requestId with a fresh reservation token. For a refunded
  // row the conditional UPDATE is the race guard: exactly one of two
  // concurrent retries gets a row back.
  const reservationToken = crypto.randomUUID();
  if (existing) {
    const claimed = await db
      .prepare(
        "UPDATE processed_requests SET state = 'reserved', day = ?, " +
          "created_at = ?, reservation_token = ?, neurons = 0, " +
          "refund_applied = 0 " +
          "WHERE request_id = ? AND state = 'refunded' AND uid = ? " +
          "RETURNING request_id",
      )
      .bind(day, nowMs, reservationToken, requestId, uid)
      .first();
    if (!claimed) return { ok: false, error: "duplicate_request" };
  } else {
    try {
      await db
        .prepare(
          "INSERT INTO processed_requests " +
            "(request_id, uid, day, state, created_at, reservation_token) " +
            "VALUES (?, ?, ?, 'reserved', ?, ?)",
        )
        .bind(requestId, uid, day, nowMs, reservationToken)
        .run();
    } catch {
      return { ok: false, error: "duplicate_request" };
    }
  }

  const estimate = NEURON_RESERVE_ESTIMATE;
  const releaseClaim = async (releaseNeurons) => {
    if (releaseNeurons) {
      await db
        .prepare(
          "UPDATE daily_totals SET neurons = MAX(neurons - ?, 0) WHERE day = ?",
        )
        .bind(estimate, day)
        .run();
    }
    await db
      .prepare(
        "DELETE FROM processed_requests " +
          "WHERE request_id = ? AND reservation_token = ?",
      )
      .bind(requestId, reservationToken)
      .run();
  };

  try {
    // Pre-charge the neuron estimate atomically against the ceiling:
    // concurrent admissions serialize on this UPDATE, so together they
    // cannot spend past it (beyond actual-vs-estimate drift at settle).
    const charged = await db
      .prepare(
        "INSERT INTO daily_totals (day, neurons) SELECT ?, ? WHERE ? <= ? " +
          "ON CONFLICT(day) DO UPDATE SET neurons = neurons + ? " +
          "WHERE daily_totals.neurons + ? <= ? RETURNING neurons",
      )
      .bind(day, estimate, estimate, config.neuronCeiling,
        estimate, estimate, config.neuronCeiling)
      .first();
    if (!charged) {
      await releaseClaim(false);
      return { ok: false, error: "budget_exhausted" };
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
      await releaseClaim(true);
      return {
        ok: false,
        error: "cap_exceeded",
        cap: capView(await usageRow(db, uid, day), config),
      };
    }

    // 50-user trigger counter (§4): first turn of the day = new user.
    const firstTurn = reserved.turns_used === 1 ? 1 : 0;
    await db
      .prepare(
        "INSERT INTO daily_totals (day, turns, unique_users) VALUES (?, 1, ?) " +
          "ON CONFLICT(day) DO UPDATE SET turns = turns + 1, " +
          "unique_users = unique_users + ?",
      )
      .bind(day, firstTurn, firstTurn)
      .run();

    return {
      ok: true,
      cap: capView(reserved, config),
      reservationToken,
      neuronEstimate: estimate,
    };
  } catch (err) {
    // Best-effort rollback of claim + pre-charge; if even that fails,
    // the stale-reservation sweep refunds the turn later and the
    // estimate stays counted (safe direction).
    try {
      await releaseClaim(true);
    } catch { /* sweep recovers */ }
    throw err;
  }
}

/**
 * Mark a reserved turn successfully completed (model answered, PR-3).
 * Only the winning reservation token may settle; returns whether the
 * transition happened (false = swept/refunded meanwhile).
 */
export async function completeTurn(db, requestId, reservationToken = null) {
  const done = await db
    .prepare(
      "UPDATE processed_requests SET state = 'done' " +
        "WHERE request_id = ? AND state = 'reserved' " +
        "AND (? IS NULL OR reservation_token = ?) RETURNING request_id",
    )
    .bind(requestId, reservationToken, reservationToken)
    .first();
  return Boolean(done);
}

/**
 * Give a reserved turn back (model failure, spec §1.6/§3.4). Idempotent
 * and crash-safe: the reserved -> refunding transition is claimed
 * atomically, the decrement batch marks refund_applied in the same
 * transaction, and recovery of a 'refunding' row applies the decrement
 * only if it never landed. Neurons are NOT given back — the model
 * spend (or its estimate) already happened.
 */
export async function refundTurn(db, requestId, reservationToken = null) {
  let row = await db
    .prepare(
      "UPDATE processed_requests SET state = 'refunding' " +
        "WHERE request_id = ? AND state = 'reserved' " +
        "AND (? IS NULL OR reservation_token = ?) " +
        "RETURNING uid, day, refund_applied",
    )
    .bind(requestId, reservationToken, reservationToken)
    .first();
  if (!row) {
    // Not reserved: either already settled, or a previous refund
    // crashed mid-way and this call is its recovery.
    row = await db
      .prepare(
        "SELECT uid, day, state, refund_applied FROM processed_requests " +
          "WHERE request_id = ? AND (? IS NULL OR reservation_token = ?)",
      )
      .bind(requestId, reservationToken, reservationToken)
      .first();
    if (!row || row.state !== "refunding") return false;
  }

  if (!row.refund_applied) {
    const usage = await usageRow(db, row.uid, row.day);
    const backToZero = (usage?.turns_used ?? 0) <= 1 ? 1 : 0;
    await db.batch([
      db
        .prepare(
          "UPDATE daily_usage SET turns_used = MAX(turns_used - 1, 0) " +
            "WHERE uid = ? AND day = ?",
        )
        .bind(row.uid, row.day),
      db
        .prepare(
          "UPDATE daily_totals SET turns = MAX(turns - 1, 0), " +
            "unique_users = MAX(unique_users - ?, 0) WHERE day = ?",
        )
        .bind(backToZero, row.day),
      db
        .prepare(
          "UPDATE processed_requests SET refund_applied = 1 " +
            "WHERE request_id = ? AND state = 'refunding'",
        )
        .bind(requestId),
    ]);
  }
  await db
    .prepare(
      "UPDATE processed_requests SET state = 'refunded' " +
        "WHERE request_id = ? AND state = 'refunding'",
    )
    .bind(requestId)
    .run();
  return true;
}

/**
 * Refund reservations older than any possible model call (dead request,
 * crashed refund). Bounded; called for the reserving user on each
 * reserve and for everyone in the daily cleanup.
 */
export async function sweepStaleReservations(db, nowMs, { uid = null, limit = 20 } = {}) {
  const stale = await db
    .prepare(
      "SELECT request_id, reservation_token FROM processed_requests " +
        "WHERE state IN ('reserved', 'refunding') AND created_at < ? " +
        "AND (? IS NULL OR uid = ?) ORDER BY created_at LIMIT ?",
    )
    .bind(nowMs - STALE_RESERVATION_MS, uid, uid, limit)
    .all();
  let refunded = 0;
  for (const row of stale.results ?? stale) {
    if (await refundTurn(db, row.request_id, row.reservation_token)) {
      refunded++;
    }
  }
  return refunded;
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

/**
 * Settle pre-charged neurons to actual usage: record the per-request
 * actual and adjust the daily total by the delta. Only the winning
 * reservation settles. If this throws, the estimate stays counted —
 * the total overcounts by at most the estimate, never undercounts.
 */
export async function settleNeurons(
  db, { day, requestId, reservationToken, actual, estimate },
) {
  const settled = await db
    .prepare(
      "UPDATE processed_requests SET neurons = ? " +
        "WHERE request_id = ? AND reservation_token = ? RETURNING request_id",
    )
    .bind(actual, requestId, reservationToken)
    .first();
  if (!settled) return false;
  await db
    .prepare(
      "UPDATE daily_totals SET neurons = MAX(neurons + ?, 0) WHERE day = ?",
    )
    .bind(actual - estimate, day)
    .run();
  return true;
}

/**
 * Retention cleanup (spec §3.1): daily_usage 90 days,
 * processed_requests 7 days, daily_totals kept (trigger history).
 * Stale reservations are refunded first so no turn strands.
 */
export async function cleanup(db, nowMs) {
  await sweepStaleReservations(db, nowMs, { limit: 100 });
  const usageBefore = utcDay(nowMs - 90 * 86_400_000);
  const requestsBefore = nowMs - 7 * 86_400_000;
  await db.batch([
    db.prepare("DELETE FROM daily_usage WHERE day < ?").bind(usageBefore),
    db
      .prepare("DELETE FROM processed_requests WHERE created_at < ?")
      .bind(requestsBefore),
  ]);
}
