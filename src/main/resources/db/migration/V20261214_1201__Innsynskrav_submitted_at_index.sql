-- Serves the Enhet innsynskrav list: one (enhet__id = ? AND (submitted_at, _id) <= (?, ?)
-- ORDER BY submitted_at, _id) range per Enhet. It also serves every lookup
-- innsynskrav_del_enhet_idx served, so that index is dropped.
-- In prod, create this index manually with CREATE INDEX CONCURRENTLY before deploying, so the
-- table isn't locked for writes while it is built. This migration then only drops the old index.
CREATE INDEX IF NOT EXISTS innsynskrav_del_enhet__id_submitted_at__id_idx
  ON innsynskrav_del (enhet__id, submitted_at, _id);
DROP INDEX IF EXISTS innsynskrav_del_enhet_idx;
