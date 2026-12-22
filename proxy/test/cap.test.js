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
  recordNeurons,
  refundTurn,
  reserveTurn,
  utcDay,
} from "../src/cap.js";

const MIGRATION = readFileSync(
  new URL("../migrations/0001_init.sql", import.meta.url),
  "utf8",
);

function makeDb() {
  const sqlite = new DatabaseSync(":memory:");
  sqlite.exec(MIGRATION);
  const wrap = (sql, params = []) => ({
    bind: (...values) => wrap(sql, values),
    first: async () => sqlite.prepare(sql).get(...params) ?? null,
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
    await reserveTurn(db, { uid: "u1", day: DAY, requestId: rid(), nowMs: T0 }, config);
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
  await recordNeurons(db, DAY, 9499);
  assert.equal(await killSwitch(db, DAY, config), null);
  await recordNeurons(db, DAY, 1); // reaches 9,500 ceiling (F9)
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
