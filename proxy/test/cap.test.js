// Cap accounting tests against real SQL (node:sqlite in-memory) through
// a D1-shaped adapter, so the atomic WHERE clauses are exercised as-is.
import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { DatabaseSync } from "node:sqlite";
import {
  claimRewarded,
  cleanup,
  completeTurn,
  configFromEnv,
  getCap,
  killSwitch,
  refundTurn,
  settleNeurons,
  sweepStaleReservations,
  reserveTurn,
  utcDay,
} from "../src/cap.js";

const MIGRATION =
  readFileSync(new URL("../migrations/0001_init.sql", import.meta.url), "utf8") +
  readFileSync(
    new URL("../migrations/0002_reservation_safety.sql", import.meta.url),
    "utf8",
  );

function makeDb() {
  const sqlite = new DatabaseSync(":memory:");
  sqlite.exec(MIGRATION);
  const wrap = (sql, params = []) => ({
    bind: (...values) => wrap(sql, values),
    first: async () => sqlite.prepare(sql).get(...params) ?? null,
    all: async () => ({ results: sqlite.prepare(sql).all(...params) }),
    run: async () => {
      sqlite.prepare(sql).run(...params);
      return { success: true };
    },
    _exec: () => sqlite.prepare(sql).run(...params),
  });
  return {
    prepare: (sql) => wrap(sql),
    batch: async (statements) => {
      sqlite.exec("BEGIN");
      try {
        for (const s of statements) s._exec();
        sqlite.exec("COMMIT");
      } catch (e) {
        sqlite.exec("ROLLBACK");
        throw e;
      }
    },
    _sqlite: sqlite,
  };
}

const config = configFromEnv({});
const DAY = "2026-12-21";
const T0 = Date.parse("2026-12-21T12:00:00Z");
let seq = 0;
const rid = () => `req-${++seq}`;

test("utcDay is the UTC calendar day (F2)", () => {
  assert.equal(utcDay(Date.parse("2026-12-21T23:59:59Z")), "2026-12-21");
  assert.equal(utcDay(Date.parse("2026-12-22T00:00:00Z")), "2026-12-22");
  // 2026-12-21 20:00 in Los Angeles is already the 22nd in UTC.
  assert.equal(utcDay(Date.parse("2026-12-22T04:00:00Z")), "2026-12-22");
});

test("reserve: 5 free turns, 6th is cap_exceeded", async () => {
  const db = makeDb();
  for (let i = 1; i <= 5; i++) {
    const r = await reserveTurn(db, { uid: "u1", day: DAY, requestId: rid(), nowMs: T0 }, config);
    assert.equal(r.ok, true);
    assert.equal(r.cap.used, i);
    assert.equal(r.cap.remaining, 5 - i);
  }
  const sixth = await reserveTurn(db, { uid: "u1", day: DAY, requestId: rid(), nowMs: T0 }, config);
  assert.equal(sixth.ok, false);
  assert.equal(sixth.error, "cap_exceeded");
  assert.equal(sixth.cap.remaining, 0);
  assert.equal(sixth.cap.rewardedAvailable, true);
  // Another user is unaffected.
  const other = await reserveTurn(db, { uid: "u2", day: DAY, requestId: rid(), nowMs: T0 }, config);
  assert.equal(other.ok, true);
});

test("idempotency: same requestId never cuts cap twice", async () => {
  const db = makeDb();
  const id = rid();
  const first = await reserveTurn(db, { uid: "u1", day: DAY, requestId: id, nowMs: T0 }, config);
  assert.equal(first.ok, true);
  const retry = await reserveTurn(db, { uid: "u1", day: DAY, requestId: id, nowMs: T0 }, config);
  assert.equal(retry.ok, false);
  assert.equal(retry.error, "duplicate_request");
  await completeTurn(db, id);
  const afterDone = await reserveTurn(db, { uid: "u1", day: DAY, requestId: id, nowMs: T0 }, config);
  assert.equal(afterDone.error, "duplicate_request");
  assert.equal((await getCap(db, "u1", DAY, config)).used, 1);
});

test("refund returns the turn and is idempotent", async () => {
  const db = makeDb();
  const id = rid();
  await reserveTurn(db, { uid: "u1", day: DAY, requestId: id, nowMs: T0 }, config);
  assert.equal(await refundTurn(db, id), true);
  assert.equal((await getCap(db, "u1", DAY, config)).used, 0);
  assert.equal(await refundTurn(db, id), false); // already refunded
  assert.equal(await refundTurn(db, "no-such-id"), false);
  // Refunded id may reserve again without double-charging.
  const again = await reserveTurn(db, { uid: "u1", day: DAY, requestId: id, nowMs: T0 }, config);
  assert.equal(again.ok, true);
  assert.equal(again.cap.used, 1);
  // A done turn cannot be refunded.
  await completeTurn(db, id);
  assert.equal(await refundTurn(db, id), false);
  assert.equal((await getCap(db, "u1", DAY, config)).used, 1);
});

test("rewarded claim: +1 each, max 3, 60s gap", async () => {
  const db = makeDb();
  const c1 = await claimRewarded(db, { uid: "u1", day: DAY, nowMs: T0 }, config);
  assert.equal(c1.ok, true);
  assert.equal(c1.cap.rewardedGranted, 1);
  const tooSoon = await claimRewarded(db, { uid: "u1", day: DAY, nowMs: T0 + 30_000 }, config);
  assert.equal(tooSoon.ok, false);
  assert.equal(tooSoon.error, "rewarded_too_soon");
  assert.equal((await claimRewarded(db, { uid: "u1", day: DAY, nowMs: T0 + 61_000 }, config)).ok, true);
  assert.equal((await claimRewarded(db, { uid: "u1", day: DAY, nowMs: T0 + 122_000 }, config)).ok, true);
  const fourth = await claimRewarded(db, { uid: "u1", day: DAY, nowMs: T0 + 183_000 }, config);
  assert.equal(fourth.ok, false);
  assert.equal(fourth.error, "rewarded_limit");
  // Limit is now 5 + 3 = 8.
  for (let i = 0; i < 8; i++) {
    assert.equal((await reserveTurn(db, { uid: "u1", day: DAY, requestId: rid(), nowMs: T0 }, config)).ok, true);
  }
  assert.equal((await reserveTurn(db, { uid: "u1", day: DAY, requestId: rid(), nowMs: T0 }, config)).error, "cap_exceeded");
});

test("day boundary: new UTC day resets cap and claims", async () => {
  const db = makeDb();
  for (let i = 0; i < 5; i++) {
    const id = rid();
    const r = await reserveTurn(db, { uid: "u1", day: DAY, requestId: id, nowMs: T0 }, config);
    await completeTurn(db, id, r.reservationToken);
  }
  const nextDay = "2026-12-22";
  const r = await reserveTurn(db, { uid: "u1", day: nextDay, requestId: rid(), nowMs: T0 + 86_400_000 }, config);
  assert.equal(r.ok, true);
  assert.equal(r.cap.used, 1);
  assert.equal((await getCap(db, "u1", DAY, config)).used, 5);
});

test("kill-switch: manual off and neuron ceiling", async () => {
  const db = makeDb();
  assert.equal(await killSwitch(db, DAY, config), null);
  const off = configFromEnv({ CHAT_ENABLED: "false" });
  assert.deepEqual(await killSwitch(db, DAY, off), { status: 503, error: "chat_unavailable" });
  db._sqlite.prepare(
    "INSERT INTO daily_totals (day, neurons) VALUES (?, 9499)").run(DAY);
  assert.equal(await killSwitch(db, DAY, config), null);
  db._sqlite.prepare(
    "UPDATE daily_totals SET neurons = 9500 WHERE day = ?").run(DAY);
  assert.deepEqual(await killSwitch(db, DAY, config), { status: 503, error: "budget_exhausted" });
  // Next day is a fresh budget.
  assert.equal(await killSwitch(db, "2026-12-22", config), null);
});

test("daily_totals: turns, unique users, refund correction", async () => {
  const db = makeDb();
  const a = rid();
  await reserveTurn(db, { uid: "u1", day: DAY, requestId: a, nowMs: T0 }, config);
  await reserveTurn(db, { uid: "u1", day: DAY, requestId: rid(), nowMs: T0 }, config);
  await reserveTurn(db, { uid: "u2", day: DAY, requestId: rid(), nowMs: T0 }, config);
  let totals = db._sqlite.prepare("SELECT * FROM daily_totals WHERE day = ?").get(DAY);
  assert.equal(totals.turns, 3);
  assert.equal(totals.unique_users, 2);
  await refundTurn(db, a); // u1 still has 1 turn: unique stays
  totals = db._sqlite.prepare("SELECT * FROM daily_totals WHERE day = ?").get(DAY);
  assert.equal(totals.turns, 2);
  assert.equal(totals.unique_users, 2);
});

test("cleanup: usage 90d, requests 7d, totals kept", async () => {
  const db = makeDb();
  const old = T0 - 100 * 86_400_000;
  await reserveTurn(db, { uid: "u1", day: utcDay(old), requestId: rid(), nowMs: old }, config);
  await reserveTurn(db, { uid: "u1", day: DAY, requestId: rid(), nowMs: T0 }, config);
  await cleanup(db, T0);
  const usage = db._sqlite.prepare("SELECT COUNT(*) AS n FROM daily_usage").get();
  const requests = db._sqlite.prepare("SELECT COUNT(*) AS n FROM processed_requests").get();
  const totals = db._sqlite.prepare("SELECT COUNT(*) AS n FROM daily_totals").get();
  assert.equal(usage.n, 1);
  assert.equal(requests.n, 1);
  assert.equal(totals.n, 2);
});

test("config from env overrides, garbage falls back", () => {
  const c = configFromEnv({ FREE_LIMIT: "7", NEURON_CEILING: "abc" });
  assert.equal(c.freeLimit, 7);
  assert.equal(c.neuronCeiling, 9500);
  assert.equal(c.chatEnabled, true);
});

// --- PR #261 CodeRabbit fixes ---

test("race: concurrent retries on refunded id — one wins, loser duplicate", async () => {
  const db = makeDb();
  const id = rid();
  const first = await reserveTurn(db, { uid: "u1", day: DAY, requestId: id, nowMs: T0 }, config);
  await refundTurn(db, id, first.reservationToken);
  const [a, b] = await Promise.all([
    reserveTurn(db, { uid: "u1", day: DAY, requestId: id, nowMs: T0 }, config),
    reserveTurn(db, { uid: "u1", day: DAY, requestId: id, nowMs: T0 }, config),
  ]);
  const winners = [a, b].filter((r) => r.ok);
  const losers = [a, b].filter((r) => !r.ok);
  assert.equal(winners.length, 1);
  assert.equal(losers[0].error, "duplicate_request");
  assert.equal((await getCap(db, "u1", DAY, config)).used, 1); // one charge
  // Loser's (absent) token cannot settle the winner's reservation.
  assert.equal(await completeTurn(db, id, "not-the-token"), false);
  assert.equal(await refundTurn(db, id, "not-the-token"), false);
  assert.equal(await completeTurn(db, id, winners[0].reservationToken), true);
});

test("neuron pre-charge: ceiling enforced atomically at reserve, settle adjusts", async () => {
  const db = makeDb();
  const tight = { ...config, neuronCeiling: 100 }; // estimate is 60
  const r1 = await reserveTurn(db, { uid: "u1", day: DAY, requestId: rid(), nowMs: T0 }, tight);
  assert.equal(r1.ok, true);
  let totals = db._sqlite.prepare("SELECT neurons FROM daily_totals WHERE day = ?").get(DAY);
  assert.equal(totals.neurons, 60); // in-flight work already counted
  // Second concurrent admission would break the ceiling: refused,
  // cap not cut, claim released (same id can retry later).
  const id2 = rid();
  const r2 = await reserveTurn(db, { uid: "u2", day: DAY, requestId: id2, nowMs: T0 }, tight);
  assert.equal(r2.ok, false);
  assert.equal(r2.error, "budget_exhausted");
  assert.equal((await getCap(db, "u2", DAY, tight)).used, 0);
  // Settle first to actual 25: headroom returns, retry admitted.
  assert.equal(await settleNeurons(db, {
    day: DAY, requestId: db._sqlite.prepare(
      "SELECT request_id FROM processed_requests WHERE reservation_token = ?")
      .get(r1.reservationToken).request_id,
    reservationToken: r1.reservationToken, actual: 25, estimate: 60,
  }), true);
  totals = db._sqlite.prepare("SELECT neurons FROM daily_totals WHERE day = ?").get(DAY);
  assert.equal(totals.neurons, 25);
  const r3 = await reserveTurn(db, { uid: "u2", day: DAY, requestId: id2, nowMs: T0 }, tight);
  assert.equal(r3.ok, true);
  // Wrong token cannot settle.
  assert.equal(await settleNeurons(db, {
    day: DAY, requestId: id2, reservationToken: "nope", actual: 1, estimate: 60,
  }), false);
});

test("cap_exceeded releases the neuron pre-charge", async () => {
  const db = makeDb();
  for (let i = 0; i < 5; i++) {
    await reserveTurn(db, { uid: "u1", day: DAY, requestId: rid(), nowMs: T0 }, config);
  }
  const sixth = await reserveTurn(db, { uid: "u1", day: DAY, requestId: rid(), nowMs: T0 }, config);
  assert.equal(sixth.error, "cap_exceeded");
  const totals = db._sqlite.prepare("SELECT neurons, turns FROM daily_totals WHERE day = ?").get(DAY);
  assert.equal(totals.neurons, 5 * 60);
  assert.equal(totals.turns, 5);
});

test("stale reservation swept on next reserve; turn returned exactly once", async () => {
  const db = makeDb();
  const id = rid();
  await reserveTurn(db, { uid: "u1", day: DAY, requestId: id, nowMs: T0 }, config);
  assert.equal((await getCap(db, "u1", DAY, config)).used, 1);
  // 61s later (model max 30s): stranded reservation refunded by sweep.
  const next = await reserveTurn(
    db, { uid: "u1", day: DAY, requestId: rid(), nowMs: T0 + 61_000 }, config);
  assert.equal(next.ok, true);
  assert.equal((await getCap(db, "u1", DAY, config)).used, 1);
  const row = db._sqlite.prepare(
    "SELECT state FROM processed_requests WHERE request_id = ?").get(id);
  assert.equal(row.state, "refunded");
  // Sweep again: no double refund.
  assert.equal(await sweepStaleReservations(db, T0 + 3_600_000, { uid: "u1" }), 1);
  assert.equal((await getCap(db, "u1", DAY, config)).used, 0);
});

test("refund recovery: crashed mid-refund finishes exactly once", async () => {
  const db = makeDb();
  const id = rid();
  const r = await reserveTurn(db, { uid: "u1", day: DAY, requestId: id, nowMs: T0 }, config);
  // Simulate crash after claiming refunding, before decrement.
  db._sqlite.prepare(
    "UPDATE processed_requests SET state = 'refunding' WHERE request_id = ?").run(id);
  assert.equal(await refundTurn(db, id, r.reservationToken), true);
  assert.equal((await getCap(db, "u1", DAY, config)).used, 0);
  // Simulate crash after decrement batch, before final state.
  const id2 = rid();
  const r2 = await reserveTurn(db, { uid: "u1", day: DAY, requestId: id2, nowMs: T0 }, config);
  assert.equal((await getCap(db, "u1", DAY, config)).used, 1);
  db._sqlite.prepare(
    "UPDATE processed_requests SET state = 'refunding', refund_applied = 1 " +
    "WHERE request_id = ?").run(id2);
  db._sqlite.prepare(
    "UPDATE daily_usage SET turns_used = 0 WHERE uid = 'u1' AND day = ?").run(DAY);
  assert.equal(await refundTurn(db, id2, r2.reservationToken), true);
  assert.equal((await getCap(db, "u1", DAY, config)).used, 0); // not -1/double
});
