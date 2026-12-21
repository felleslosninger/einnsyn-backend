package no.einnsyn.backend.entities.enhetlink;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import no.einnsyn.backend.common.exceptions.models.AuthorizationException;
import no.einnsyn.backend.common.exceptions.models.BadRequestException;
import no.einnsyn.backend.common.exceptions.models.EInnsynException;
import no.einnsyn.backend.common.paginators.Paginators;
import no.einnsyn.backend.common.queryparameters.models.ListParameters;
import no.einnsyn.backend.entities.base.BaseService;
import no.einnsyn.backend.entities.enhet.models.Enhet;
import no.einnsyn.backend.entities.enhetlink.models.EnhetLink;
import no.einnsyn.backend.entities.enhetlink.models.EnhetLinkDTO;
import no.einnsyn.backend.entities.enhetlink.models.ListByEnhetLinkParameters;
import no.einnsyn.backend.utils.TimeConverter;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Slf4j
public class EnhetLinkService extends BaseService<EnhetLink, EnhetLinkDTO> {

  @Getter(onMethod_ = @Override)
  private final EnhetLinkRepository repository;

  @SuppressWarnings("java:S6813")
  @Getter(onMethod_ = @Override)
  @Lazy
  @Autowired
  private EnhetLinkService proxy;

  public EnhetLinkService(EnhetLinkRepository repository) {
    this.repository = repository;
  }

  @Override
  public EnhetLink newObject() {
    return new EnhetLink();
  }

  @Override
  public EnhetLinkDTO newDTO() {
    return new EnhetLinkDTO();
  }

  private boolean canActFor(Enhet enhet) {
    return enhet != null
        && (authenticationService.isAdmin() || authenticationService.hasEnhetAccess(enhet.getId()));
  }

  /** Adds the link, or approves it if it exists. */
  @Transactional(rollbackFor = Exception.class)
  public EnhetLinkDTO addOrApprove(EnhetLinkDTO dto) throws EInnsynException {
    var child = enhetService.find(dto.getChild());
    var parent = enhetService.find(dto.getParent());
    var existing =
        child != null && parent != null ? repository.findByChildAndParent(child, parent) : null;
    if (existing == null) {
      return proxy.add(dto);
    }

    var approval = new EnhetLinkDTO();
    var now = TimeConverter.instantToTimestamp(Instant.now());
    if (canActFor(child)) {
      approval.setChildApproved(now);
    }
    if (canActFor(parent)) {
      approval.setParentApproved(now);
    }
    return proxy.update(existing.getId(), approval);
  }

  @Override
  protected EnhetLink fromDTO(EnhetLinkDTO dto, EnhetLink link) throws EInnsynException {
    super.fromDTO(dto, link);
    var now = Instant.now();

    if (link.getId() == null) {
      var child = enhetService.findOrThrow(dto.getChild().getId());
      var parent = enhetService.findOrThrow(dto.getParent().getId());
      if (child.getId().equals(parent.getId())) {
        throw new BadRequestException("An Enhet cannot be linked to itself");
      }
      if (enhetService.isAncestorOf(parent.getId(), child.getId())
          || enhetService.isAncestorOf(child.getId(), parent.getId())) {
        throw new BadRequestException("An Enhet cannot be linked within its own hierarchy");
      }
      link.setChild(child);
      link.setParent(parent);

      if (canActFor(child)) {
        link.setChildApproved(now);
      }
      if (canActFor(parent)) {
        link.setParentApproved(now);
      }
      log.trace("enhetLink {} -> {}", child.getId(), parent.getId());
      return link;
    }

    if (dto.getChild() != null || dto.getParent() != null) {
      throw new BadRequestException("child and parent cannot be changed");
    }

    // An approval stores the time of the request, not the given value
    if (dto.getChildApproved() != null && link.getChildApproved() == null) {
      link.setChildApproved(now);
    }
    if (dto.getParentApproved() != null && link.getParentApproved() == null) {
      link.setParentApproved(now);
    }

    return link;
  }

  @Override
  protected EnhetLinkDTO toDTO(
      EnhetLink link, EnhetLinkDTO dto, Set<String> expandPaths, String currentPath) {
    super.toDTO(link, dto, expandPaths, currentPath);
    dto.setChild(enhetService.maybeExpand(link.getChild(), "child", expandPaths, currentPath));
    dto.setParent(enhetService.maybeExpand(link.getParent(), "parent", expandPaths, currentPath));
    if (link.getChildApproved() != null) {
      dto.setChildApproved(TimeConverter.instantToTimestamp(link.getChildApproved()));
    }
    if (link.getParentApproved() != null) {
      dto.setParentApproved(TimeConverter.instantToTimestamp(link.getParentApproved()));
    }
    return dto;
  }

  @Override
  protected Paginators<EnhetLink> getPaginators(ListParameters params) throws EInnsynException {
    if (params instanceof ListByEnhetLinkParameters p && p.getEnhetId() != null) {
      var enhet = enhetService.findOrThrow(p.getEnhetId());
      var includePending = canActFor(enhet);
      var parentSide = p.isParentSide();
      return new Paginators<>(
          (pivot, page) -> repository.paginateAsc(enhet, parentSide, includePending, pivot, page),
          (pivot, page) -> repository.paginateDesc(enhet, parentSide, includePending, pivot, page));
    }
    return super.getPaginators(params);
  }

  @Transactional(readOnly = true)
  public List<EnhetLink> findVisibleByParent(Enhet enhet) {
    return repository.findByParent(enhet).stream().filter(this::isVisible).toList();
  }

  @Transactional(readOnly = true)
  public List<EnhetLink> findVisibleByChild(Enhet enhet) {
    return repository.findByChild(enhet).stream().filter(this::isVisible).toList();
  }

  // Pending links are only visible to the two sides
  private boolean isVisible(EnhetLink link) {
    return link.isApproved() || canActFor(link.getChild()) || canActFor(link.getParent());
  }

  @Transactional(readOnly = true)
  public List<String> findApprovedChildIds(Collection<String> parentIds) {
    if (parentIds == null || parentIds.isEmpty()) {
      return List.of();
    }
    return repository.findApprovedChildIds(parentIds);
  }

  @Transactional(readOnly = true)
  public List<Enhet> findApprovedParents(Collection<String> childIds) {
    if (childIds == null || childIds.isEmpty()) {
      return List.of();
    }
    return repository.findApprovedParents(childIds);
  }

  /** Anyone can list the links of an Enhet. Only admins can list all links. */
  @Override
  protected void authorizeList(ListParameters params) throws EInnsynException {
    if (params instanceof ListByEnhetLinkParameters p && p.getEnhetId() != null) {
      return;
    }
    if (authenticationService.isAdmin()) {
      return;
    }
    throw new AuthorizationException("Not authorized to list EnhetLink");
  }

  /** Approved links are public. Pending links are visible to those who can act for a side. */
  @Override
  protected void authorizeGet(String id) throws EInnsynException {
    var link = proxy.findOrThrow(id);
    if (!isVisible(link)) {
      throw new AuthorizationException("Not authorized to get " + id);
    }
  }

  /** Adding a link needs access to at least one of the two sides. */
  @Override
  protected void authorizeAdd(EnhetLinkDTO dto) throws EInnsynException {
    if (dto.getChild() == null || dto.getParent() == null) {
      throw new BadRequestException("Both child and parent must be given");
    }
    var child = enhetService.findOrThrow(dto.getChild().getId());
    var parent = enhetService.findOrThrow(dto.getParent().getId());
    if (!canActFor(child) && !canActFor(parent)) {
      throw new AuthorizationException("Not authorized to link " + child.getId());
    }
  }

  /** Updating needs access to a side, and each side can only approve for itself. */
  @Override
  protected void authorizeUpdate(String id, EnhetLinkDTO dto) throws EInnsynException {
    var link = proxy.findOrThrow(id);
    var child = canActFor(link.getChild());
    var parent = canActFor(link.getParent());
    if ((!child && !parent)
        || (dto.getChildApproved() != null && !child)
        || (dto.getParentApproved() != null && !parent)) {
      throw new AuthorizationException("Not authorized to update " + id);
    }
  }

  /** Either side can delete a link. */
  @Override
  protected void authorizeDelete(String id) throws EInnsynException {
    var link = proxy.findOrThrow(id);
    if (!canActFor(link.getChild()) && !canActFor(link.getParent())) {
      throw new AuthorizationException("Not authorized to delete " + id);
    }
  }
}
