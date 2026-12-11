-- Top node for units that are neither state, county nor municipality, such as intermunicipal
-- companies (IKS). Sits beside Stat, Fylke and Kommune under the root Enhet. Created here, not
-- through the API, since the other top nodes have no orgnummer or contact addresses either.
INSERT INTO enhet (id, navn, _external_id, iri, type, parent_id, verified_at)
SELECT
  gen_random_uuid(),
  'Andre virksomheter',
  'andre-virksomheter',
  'http://data.einnsyn.no/virksomhet/andre-virksomheter',
  'DUMMYENHET',
  root.id,
  now()
FROM enhet root
WHERE root._external_id = 'root'
  AND NOT EXISTS (SELECT 1 FROM enhet WHERE _external_id = 'andre-virksomheter');
