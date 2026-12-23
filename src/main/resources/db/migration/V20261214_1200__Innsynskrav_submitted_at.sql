-- Only adds the column, so the exclusive lock on the table is released right away. Existing rows
-- are backfilled manually around the rollout: updating them here would outlast the startup probe.
ALTER TABLE innsynskrav_del ADD COLUMN IF NOT EXISTS submitted_at TIMESTAMPTZ;
