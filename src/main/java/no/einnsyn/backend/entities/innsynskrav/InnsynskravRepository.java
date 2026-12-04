package no.einnsyn.backend.entities.innsynskrav;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import no.einnsyn.backend.common.indexable.IndexableRepository;
import no.einnsyn.backend.entities.base.BaseRepository;
import no.einnsyn.backend.entities.bruker.models.Bruker;
import no.einnsyn.backend.entities.enhet.models.Enhet;
import no.einnsyn.backend.entities.innsynskrav.models.Innsynskrav;
import no.einnsyn.backend.entities.innsynskravbestilling.models.InnsynskravBestilling;
import no.einnsyn.backend.entities.journalpost.models.Journalpost;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

public interface InnsynskravRepository
    extends BaseRepository<Innsynskrav>, IndexableRepository<Innsynskrav> {

  @Query("SELECT id FROM Innsynskrav WHERE enhet = :enhet")
  Stream<String> streamIdByEnhet(Enhet enhet);

  Stream<Innsynskrav> streamByJournalpost(Journalpost journalpost);

  @Transactional(propagation = Propagation.REQUIRES_NEW)
  @Modifying
  @Query(
      """
      UPDATE Innsynskrav i
      SET
        sent = CURRENT_TIMESTAMP,
        updated = CURRENT_TIMESTAMP
      WHERE id = :id
      """)
  void setSent(String id);

  @Transactional(propagation = Propagation.REQUIRES_NEW)
  @Modifying
  @Query(
      """
      UPDATE Innsynskrav i
      SET
        retryCount = retryCount + 1,
        retryTimestamp = CURRENT_TIMESTAMP
      WHERE id = :id
      """)
  void updateRetries(String id);

  @Modifying
  @Transactional(propagation = Propagation.REQUIRES_NEW)
  @Query(
      value =
          """
          INSERT INTO innsynskrav_del_status
            (innsynskrav_del_id, opprettet_dato, status, systemgenerert)
          VALUES
            (:legacyId, CURRENT_TIMESTAMP, :status, :systemgenerert)
          """,
      nativeQuery = true)
  void insertLegacyStatusAtomic(UUID legacyId, String status, boolean systemgenerert);

  @Query(
      """
      SELECT o FROM Innsynskrav o
      WHERE innsynskravBestilling = :innsynskravBestilling
      AND id >= COALESCE(:pivot, id)
      ORDER BY id ASC
      """)
  Slice<Innsynskrav> paginateAsc(
      InnsynskravBestilling innsynskravBestilling, String pivot, Pageable pageable);

  @Query(
      """
      SELECT o FROM Innsynskrav o
      WHERE innsynskravBestilling = :innsynskravBestilling
      AND id <= COALESCE(:pivot, id)
      ORDER BY id DESC
      """)
  Slice<Innsynskrav> paginateDesc(
      InnsynskravBestilling innsynskravBestilling, String pivot, Pageable pageable);

  @Query(
      """
      SELECT o FROM Innsynskrav o
      JOIN o.innsynskravBestilling ib
      WHERE ib.bruker = :bruker
      AND o.id >= COALESCE(:pivot, o.id)
      ORDER BY o.id ASC
      """)
  Slice<Innsynskrav> paginateAsc(Bruker bruker, String pivot, Pageable pageable);

  @Query(
      """
      SELECT o FROM Innsynskrav o
      JOIN o.innsynskravBestilling ib
      WHERE ib.bruker = :bruker
      AND o.id <= COALESCE(:pivot, o.id)
      ORDER BY o.id DESC
      """)
  Slice<Innsynskrav> paginateDesc(Bruker bruker, String pivot, Pageable pageable);

  /**
   * Sent or verified Innsynskrav to any Enhet in `enhetIds`, ordered by (accessibleAfter, id).
   * Verification moves accessibleAfter, so a late order lands after the rows a client has already
   * paged past. Each Enhet gets its own top-N range scan on (enhet__id, _accessible_after, _id),
   * and only those candidates are merged and sorted. The pivot is left out of the first page so
   * that it is always an index condition.
   */
  @Query(
      """
      SELECT o FROM Innsynskrav o
      WHERE o.id IN (
        SELECT t.id FROM Enhet e
        JOIN LATERAL (
          SELECT i.id AS id FROM Innsynskrav i
          JOIN i.journalpost j
          LEFT JOIN i.innsynskravBestilling ib
          WHERE i.enhet = e
          AND (i.sent IS NOT NULL OR ib.verifiedAt IS NOT NULL)
          ORDER BY i.accessibleAfter ASC, i.id ASC
          LIMIT :#{#pageable.pageSize + 1}
        ) t
        WHERE e.id IN :enhetIds
      )
      ORDER BY o.accessibleAfter ASC, o.id ASC
      """)
  Slice<Innsynskrav> paginateAsc(List<String> enhetIds, Pageable pageable);

  @Query(
      """
      SELECT o FROM Innsynskrav o
      WHERE o.id IN (
        SELECT t.id FROM Enhet e
        JOIN LATERAL (
          SELECT i.id AS id FROM Innsynskrav i
          JOIN i.journalpost j
          LEFT JOIN i.innsynskravBestilling ib
          WHERE i.enhet = e
          AND (i.sent IS NOT NULL OR ib.verifiedAt IS NOT NULL)
          AND (i.accessibleAfter, i.id) >= (:pivotAccessibleAfter, :pivot)
          ORDER BY i.accessibleAfter ASC, i.id ASC
          LIMIT :#{#pageable.pageSize + 1}
        ) t
        WHERE e.id IN :enhetIds
      )
      ORDER BY o.accessibleAfter ASC, o.id ASC
      """)
  Slice<Innsynskrav> paginateAsc(
      List<String> enhetIds, Instant pivotAccessibleAfter, String pivot, Pageable pageable);

  @Query(
      """
      SELECT o FROM Innsynskrav o
      WHERE o.id IN (
        SELECT t.id FROM Enhet e
        JOIN LATERAL (
          SELECT i.id AS id FROM Innsynskrav i
          JOIN i.journalpost j
          LEFT JOIN i.innsynskravBestilling ib
          WHERE i.enhet = e
          AND (i.sent IS NOT NULL OR ib.verifiedAt IS NOT NULL)
          ORDER BY i.accessibleAfter DESC, i.id DESC
          LIMIT :#{#pageable.pageSize + 1}
        ) t
        WHERE e.id IN :enhetIds
      )
      ORDER BY o.accessibleAfter DESC, o.id DESC
      """)
  Slice<Innsynskrav> paginateDesc(List<String> enhetIds, Pageable pageable);

  @Query(
      """
      SELECT o FROM Innsynskrav o
      WHERE o.id IN (
        SELECT t.id FROM Enhet e
        JOIN LATERAL (
          SELECT i.id AS id FROM Innsynskrav i
          JOIN i.journalpost j
          LEFT JOIN i.innsynskravBestilling ib
          WHERE i.enhet = e
          AND (i.sent IS NOT NULL OR ib.verifiedAt IS NOT NULL)
          AND (i.accessibleAfter, i.id) <= (:pivotAccessibleAfter, :pivot)
          ORDER BY i.accessibleAfter DESC, i.id DESC
          LIMIT :#{#pageable.pageSize + 1}
        ) t
        WHERE e.id IN :enhetIds
      )
      ORDER BY o.accessibleAfter DESC, o.id DESC
      """)
  Slice<Innsynskrav> paginateDesc(
      List<String> enhetIds, Instant pivotAccessibleAfter, String pivot, Pageable pageable);

  @Query(
      value =
          """
          SELECT _id FROM innsynskrav_del WHERE last_indexed IS NULL
          UNION ALL
          SELECT _id FROM innsynskrav_del WHERE last_indexed < _updated
          UNION ALL
          SELECT _id FROM innsynskrav_del WHERE last_indexed < :schemaVersion
          """,
      nativeQuery = true)
  @Transactional(readOnly = true)
  @Override
  Stream<String> streamUnIndexed(Instant schemaVersion);

  @Query(
      value =
          """
          WITH ids AS (SELECT unnest(cast(:ids AS text[])) AS _id)
          SELECT ids._id
          FROM ids
          LEFT JOIN innsynskrav_del AS t ON t._id = ids._id
          WHERE t._id IS NULL
          """,
      nativeQuery = true)
  @Transactional(readOnly = true)
  @Override
  List<String> findNonExistingIds(String[] ids);

  @Query(
      """
      SELECT i.id FROM Innsynskrav i
      JOIN i.innsynskravBestilling ib
      WHERE ib.id = :innsynskravBestillingId
      ORDER BY i.id DESC
      """)
  Stream<String> streamIdByInnsynskravBestillingId(String innsynskravBestillingId);
}
