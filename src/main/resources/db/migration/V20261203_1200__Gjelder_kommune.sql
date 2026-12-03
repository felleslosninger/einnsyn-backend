-- Organization numbers of the municipalities a Mappe or Registrering concerns. Used by publishers
-- that are not part of a municipality, such as intermunicipal companies. On a Registrering, NULL
-- means the value of the parent Mappe applies.
-- Nullable columns without a default only change the catalog, so the lock is released right away.
ALTER TABLE saksmappe ADD COLUMN IF NOT EXISTS gjelder_kommune text[];
ALTER TABLE møtemappe ADD COLUMN IF NOT EXISTS gjelder_kommune text[];
ALTER TABLE journalpost ADD COLUMN IF NOT EXISTS gjelder_kommune text[];
ALTER TABLE møtesaksregistrering ADD COLUMN IF NOT EXISTS gjelder_kommune text[];
ALTER TABLE møtedokumentregistrering ADD COLUMN IF NOT EXISTS gjelder_kommune text[];
