-- møtesaksregistrering.journalpost__id carries the link, so the reference no longer follows IRI changes
DROP TRIGGER IF EXISTS sync_external_id_journalpost_trigger ON journalpost;
DROP FUNCTION IF EXISTS sync_external_id_journalpost;
