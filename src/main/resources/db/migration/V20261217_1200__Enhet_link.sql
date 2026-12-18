-- Links an Enhet (child) to an Enhet it belongs to (parent), outside the parent hierarchy. Used by
-- intermunicipal companies (IKS) and their owner municipalities. Each side approves the link; once
-- both have, a search filtered on the parent also returns documents from the child.
CREATE TABLE IF NOT EXISTS enhet_link(
  _id TEXT COLLATE "C" PRIMARY KEY DEFAULT einnsyn_id('enhlnk'),
  _external_id TEXT,
  _created TIMESTAMPTZ NOT NULL DEFAULT now(),
  _updated TIMESTAMPTZ NOT NULL DEFAULT now(),
  _accessible_after TIMESTAMPTZ DEFAULT now(),
  lock_version BIGINT NOT NULL DEFAULT 1,
  child__id TEXT COLLATE "C" NOT NULL REFERENCES enhet (_id) ON DELETE CASCADE,
  parent__id TEXT COLLATE "C" NOT NULL REFERENCES enhet (_id) ON DELETE CASCADE,
  child_approved TIMESTAMPTZ,
  parent_approved TIMESTAMPTZ,
  UNIQUE (child__id, parent__id),
  CHECK (child__id <> parent__id)
);
CREATE UNIQUE INDEX IF NOT EXISTS enhet_link_external_id_idx ON enhet_link (_external_id);
CREATE INDEX IF NOT EXISTS enhet_link_parent__id_idx ON enhet_link (parent__id);
