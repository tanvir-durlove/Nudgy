-- CodeRabbit PR #261 fixes: reservation ownership + neuron accounting.
-- reservation_token binds admission to settlement (one winning retry);
-- neurons stores the per-request settled usage (estimate pre-charged at
-- reserve time lives in daily_totals until settled);
-- refund_applied makes refund recovery idempotent after a crash.

ALTER TABLE processed_requests ADD COLUMN reservation_token TEXT;
ALTER TABLE processed_requests ADD COLUMN neurons INTEGER NOT NULL DEFAULT 0;
ALTER TABLE processed_requests ADD COLUMN refund_applied INTEGER NOT NULL DEFAULT 0;

CREATE INDEX idx_processed_state_created
  ON processed_requests (state, created_at);
