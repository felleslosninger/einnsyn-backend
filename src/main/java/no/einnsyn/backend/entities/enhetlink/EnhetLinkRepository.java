package no.einnsyn.backend.entities.enhetlink;

import java.util.Collection;
import java.util.List;
import java.util.stream.Stream;
import no.einnsyn.backend.entities.base.BaseRepository;
import no.einnsyn.backend.entities.enhet.models.Enhet;
import no.einnsyn.backend.entities.enhetlink.models.EnhetLink;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.jpa.repository.Query;

public interface EnhetLinkRepository extends BaseRepository<EnhetLink> {

  EnhetLink findByChildAndParent(Enhet child, Enhet parent);

  @Query(
      """
      SELECT l FROM EnhetLink l
      WHERE ((:parentSide = true AND l.parent = :enhet)
        OR (:parentSide = false AND l.child = :enhet))
      AND (:includePending = true
        OR (l.childApproved IS NOT NULL AND l.parentApproved IS NOT NULL))
      AND l.id >= COALESCE(:pivot, l.id)
      ORDER BY l.id ASC
      """)
  Slice<EnhetLink> paginateAsc(
      Enhet enhet, boolean parentSide, boolean includePending, String pivot, Pageable pageable);

  @Query(
      """
      SELECT l FROM EnhetLink l
      WHERE ((:parentSide = true AND l.parent = :enhet)
        OR (:parentSide = false AND l.child = :enhet))
      AND (:includePending = true
        OR (l.childApproved IS NOT NULL AND l.parentApproved IS NOT NULL))
      AND l.id <= COALESCE(:pivot, l.id)
      ORDER BY l.id DESC
      """)
  Slice<EnhetLink> paginateDesc(
      Enhet enhet, boolean parentSide, boolean includePending, String pivot, Pageable pageable);

  @Query("SELECT l FROM EnhetLink l WHERE l.parent = :enhet ORDER BY l.id")
  List<EnhetLink> findByParent(Enhet enhet);

  @Query("SELECT l FROM EnhetLink l WHERE l.child = :enhet ORDER BY l.id")
  List<EnhetLink> findByChild(Enhet enhet);

  @Query("SELECT l.id FROM EnhetLink l WHERE l.child = :enhet OR l.parent = :enhet")
  Stream<String> streamIdByEnhet(Enhet enhet);

  @Query(
      """
      SELECT DISTINCT l.child.id FROM EnhetLink l
      WHERE l.parent.id IN :parentIds
      AND l.childApproved IS NOT NULL AND l.parentApproved IS NOT NULL
      """)
  List<String> findApprovedChildIds(Collection<String> parentIds);

  @Query(
      """
      SELECT DISTINCT l.parent FROM EnhetLink l
      WHERE l.child.id IN :childIds
      AND l.childApproved IS NOT NULL AND l.parentApproved IS NOT NULL
      """)
  List<Enhet> findApprovedParents(Collection<String> childIds);
}
