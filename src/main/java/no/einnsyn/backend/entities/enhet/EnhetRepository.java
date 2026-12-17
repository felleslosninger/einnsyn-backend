package no.einnsyn.backend.entities.enhet;

import java.util.Collection;
import java.util.List;
import no.einnsyn.backend.common.hasslug.HasSlugRepository;
import no.einnsyn.backend.entities.enhet.models.Enhet;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.jpa.repository.Query;

public interface EnhetRepository extends HasSlugRepository<Enhet> {

  Enhet findByOrgnummer(String orgnummer);

  Enhet findByIri(String iri);

  @Query("SELECT e FROM Enhet e WHERE skjult = true")
  List<Enhet> findHidden();

  /**
   * Search the subtree under `rootId` for the enhetskode `enhetskode`.
   *
   * @param enhetskode the enhetskode to search for
   * @param rootId the root ID of the subtree to search
   * @return the Enhet matching the enhetskode
   */
  @Query(
      value =
          """
          WITH RECURSIVE descendants AS (
            SELECT e1.*, 1 AS depth
            FROM enhet e1
            WHERE e1._id = :rootId
            UNION ALL
            SELECT e2.*, d.depth + 1
            FROM enhet e2
            INNER JOIN descendants d ON e2.parent_id = d.id
            WHERE d.depth < 20
          )
          SELECT * FROM descendants
          WHERE enhets_kode ~ CONCAT('(^\\s*|\\s*;\\s*)',
            regexp_replace(:enhetskode, '([\\^\\$\\.\\+\\|\\?\\*\\(\\)\\{\\}\\[\\]\\\\])', '\\\\\\1', 'g'),
            '(\\s*;\\s*|\\s*$)')
          LIMIT 1;
          """,
      nativeQuery = true)
  Enhet findByEnhetskode(String enhetskode, String rootId);

  /**
   * Check if `childId` is a descendant of `rootId`.
   *
   * @param rootId the root ID to check ancestry against
   * @param childId the child ID to check
   * @return true if childId is a descendant of rootId
   */
  @Query(
      value =
          """
          WITH RECURSIVE ancestors AS (
            SELECT e1._id, e1.id, e1.parent_id, 1 AS depth
            FROM enhet e1
            WHERE e1._id = :childId
            UNION ALL
            SELECT e2._id, e2.id, e2.parent_id, a.depth + 1
            FROM enhet e2
            INNER JOIN ancestors a ON e2.id = a.parent_id
            WHERE a.depth < 20
          )
          SELECT EXISTS (
            SELECT 1
            FROM ancestors
            WHERE _id = :rootId
          );
          """,
      nativeQuery = true)
  boolean isAncestorOf(String rootId, String childId);

  /**
   * Find all descendants of `rootId`.
   *
   * @param rootId the root ID to find descendants for
   * @return list of descendant IDs
   */
  @Query(
      value =
          """
          WITH RECURSIVE descendants AS (
            SELECT e1.*, 1 AS depth
            FROM enhet e1
            WHERE e1._id = :rootId
            UNION ALL
            SELECT e2.*, d.depth + 1
            FROM enhet e2
            INNER JOIN descendants d ON e2.parent_id = d.id
            WHERE d.depth < 20
          )
          SELECT _id FROM descendants;
          """,
      nativeQuery = true)
  List<String> getSubtreeIdList(String rootId);

  /**
   * Recursively check if `enhet`, or any of its ancestors, is hidden.
   *
   * @param enhetId the ID of the Enhet to check
   * @return true if the Enhet or any of its ancestors is hidden
   */
  @Query(
      value =
          """
          WITH RECURSIVE ancestors AS (
            SELECT e1._id, e1.id, e1.parent_id, e1.skjult, 1 AS depth
            FROM enhet e1
            WHERE e1._id = :enhetId
            UNION ALL
            SELECT e2._id, e2.id, e2.parent_id, e2.skjult, a.depth + 1
            FROM enhet e2
            INNER JOIN ancestors a ON e2.id = a.parent_id
            WHERE a.depth < 20
          )
          SELECT EXISTS (
            SELECT 1
            FROM ancestors
            WHERE skjult = true
          );
          """,
      nativeQuery = true)
  boolean isSkjult(String enhetId);

  /**
   * Find all Enhets in a hidden subtree, i.e. hidden Enhets and their descendants.
   *
   * @return IDs of all Enhets in a hidden subtree
   */
  @Query(
      value =
          """
          WITH RECURSIVE hidden AS (
            SELECT e1._id, e1.id, 1 AS depth
            FROM enhet e1
            WHERE e1.skjult = true
            UNION ALL
            SELECT e2._id, e2.id, h.depth + 1
            FROM enhet e2
            INNER JOIN hidden h ON e2.parent_id = h.id
            WHERE h.depth < 20
          )
          SELECT DISTINCT _id FROM hidden;
          """,
      nativeQuery = true)
  List<String> getHiddenSubtreeIdList();

  @Query(
      """
      SELECT o FROM Enhet o
      WHERE (:verifiedOnly = false OR o.verifiedAt IS NOT NULL)
      AND o.id >= COALESCE(:pivot, o.id)
      ORDER BY o.id ASC
      """)
  Slice<Enhet> paginateAllAsc(boolean verifiedOnly, String pivot, Pageable pageable);

  @Query(
      """
      SELECT o FROM Enhet o
      WHERE (:verifiedOnly = false OR o.verifiedAt IS NOT NULL)
      AND o.id <= COALESCE(:pivot, o.id)
      ORDER BY o.id DESC
      """)
  Slice<Enhet> paginateAllDesc(boolean verifiedOnly, String pivot, Pageable pageable);

  @Query(
      """
      SELECT o FROM Enhet o
      WHERE parent = :parent
      AND (:verifiedOnly = false OR o.verifiedAt IS NOT NULL)
      AND id >= COALESCE(:pivot, id)
      ORDER BY id ASC
      """)
  Slice<Enhet> paginateAsc(Enhet parent, boolean verifiedOnly, String pivot, Pageable pageable);

  @Query(
      """
      SELECT o FROM Enhet o
      WHERE parent = :parent
      AND (:verifiedOnly = false OR o.verifiedAt IS NOT NULL)
      AND id <= COALESCE(:pivot, id)
      ORDER BY id DESC
      """)
  Slice<Enhet> paginateDesc(Enhet parent, boolean verifiedOnly, String pivot, Pageable pageable);

  @Query(
      """
      SELECT o FROM Enhet o
      WHERE (CAST(:query AS string) IS NULL OR (
        LOWER(o.navn) LIKE LOWER(CONCAT('%', CAST(:query AS string), '%'))
        OR LOWER(o.navnNynorsk) LIKE LOWER(CONCAT('%', CAST(:query AS string), '%'))
        OR LOWER(o.navnEngelsk) LIKE LOWER(CONCAT('%', CAST(:query AS string), '%'))
        OR LOWER(o.navnSami) LIKE LOWER(CONCAT('%', CAST(:query AS string), '%'))
        OR LOWER(o.orgnummer) LIKE LOWER(CONCAT('%', CAST(:query AS string), '%'))
        OR LOWER(o.enhetskode) LIKE LOWER(CONCAT('%', CAST(:query AS string), '%'))
      ))
      AND (:orgnummer IS NULL OR o.orgnummer IN :orgnummer)
      AND (:verifiedOnly = false OR o.verifiedAt IS NOT NULL)
      AND o.id >= COALESCE(:pivot, o.id)
      ORDER BY o.id ASC
      """)
  Slice<Enhet> paginateFilteredAsc(
      String query,
      Collection<String> orgnummer,
      boolean verifiedOnly,
      String pivot,
      Pageable pageable);

  @Query(
      """
      SELECT o FROM Enhet o
      WHERE (CAST(:query AS string) IS NULL OR (
        LOWER(o.navn) LIKE LOWER(CONCAT('%', CAST(:query AS string), '%'))
        OR LOWER(o.navnNynorsk) LIKE LOWER(CONCAT('%', CAST(:query AS string), '%'))
        OR LOWER(o.navnEngelsk) LIKE LOWER(CONCAT('%', CAST(:query AS string), '%'))
        OR LOWER(o.navnSami) LIKE LOWER(CONCAT('%', CAST(:query AS string), '%'))
        OR LOWER(o.orgnummer) LIKE LOWER(CONCAT('%', CAST(:query AS string), '%'))
        OR LOWER(o.enhetskode) LIKE LOWER(CONCAT('%', CAST(:query AS string), '%'))
      ))
      AND (:orgnummer IS NULL OR o.orgnummer IN :orgnummer)
      AND (:verifiedOnly = false OR o.verifiedAt IS NOT NULL)
      AND o.id <= COALESCE(:pivot, o.id)
      ORDER BY o.id DESC
      """)
  Slice<Enhet> paginateFilteredDesc(
      String query,
      Collection<String> orgnummer,
      boolean verifiedOnly,
      String pivot,
      Pageable pageable);

  @Query(
      value =
          "SELECT DISTINCT enhet__id FROM enhet_linked_to_enhet WHERE linked_enhet__id IN :enhetIds",
      nativeQuery = true)
  List<String> findIdsLinkingTo(Collection<String> enhetIds);

  @Query("SELECT e FROM Enhet e JOIN e.linkedToEnhet l WHERE l = :enhet")
  List<Enhet> findLinkingTo(Enhet enhet);

  @Query("SELECT DISTINCT l FROM Enhet e JOIN e.linkedToEnhet l WHERE e.id IN :enhetIds")
  List<Enhet> findLinkedFrom(Collection<String> enhetIds);
}
