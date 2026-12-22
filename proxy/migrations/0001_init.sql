-- Nudgy chat proxy D1 schema (Batch 2 PR-2).
-- Spec: chat-batch2-proxy-cap-spec.md §3.1. Counts only: no message,
-- no task title, nothing personal beyond uid.
-- Deviation from spec §3.1: daily_usage.last_rewarded_claim_at added so
-- the 60s gap between rewarded claims (§3.3 path A) is enforceable.

CREATE TABLE daily_usage (
  uid TEXT NOT NULL,
  day TEXT NOT NULL,              -- 'YYYY-MM-DD', UTC day (F2)
  turns_used INTEGER NOT NULL DEFAULT 0,
  rewarded_granted INTEGER NOT NULL DEFAULT 0,
  last_rewarded_claim_at INTEGER, -- epoch ms, NULL = no claim yet today
  PRIMARY KEY (uid, day)
);

CREATE TABLE processed_requests (
  request_id TEXT PRIMARY KEY,    -- idempotency + refund accounting
  uid TEXT NOT NULL,
  day TEXT NOT NULL,
  state TEXT NOT NULL,            -- 'reserved' | 'done' | 'refunded'
  created_at INTEGER NOT NULL     -- epoch ms
);

CREATE TABLE daily_totals (
  day TEXT PRIMARY KEY,
  turns INTEGER NOT NULL DEFAULT 0,
  unique_users INTEGER NOT NULL DEFAULT 0,
  neurons INTEGER NOT NULL DEFAULT 0
);
