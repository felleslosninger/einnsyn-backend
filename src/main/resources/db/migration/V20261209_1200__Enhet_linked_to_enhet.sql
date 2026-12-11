-- Links an Enhet to other Enhets it belongs to, outside the parent hierarchy. Used by
-- intermunicipal companies to list their owner municipalities. A search filtered on a linked
-- Enhet also returns documents from the Enhet that links to it.
CREATE TABLE IF NOT EXISTS enhet_linked_to_enhet(
  enhet__id text COLLATE "C" NOT NULL REFERENCES enhet (_id) ON DELETE CASCADE,
  linked_enhet__id text COLLATE "C" NOT NULL REFERENCES enhet (_id) ON DELETE CASCADE,
  PRIMARY KEY (enhet__id, linked_enhet__id),
  CHECK (enhet__id <> linked_enhet__id)
);
CREATE INDEX IF NOT EXISTS enhet_linked_to_enhet_linked_enhet__id_idx
  ON enhet_linked_to_enhet (linked_enhet__id);
