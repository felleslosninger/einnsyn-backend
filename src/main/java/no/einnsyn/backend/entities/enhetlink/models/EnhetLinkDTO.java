// Auto-generated from our API specification
// https://github.com/felleslosninger/einnsyn-api-spec

package no.einnsyn.backend.entities.enhetlink.models;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Null;
import lombok.Getter;
import lombok.Setter;
import no.einnsyn.backend.common.expandablefield.ExpandableField;
import no.einnsyn.backend.entities.base.models.BaseDTO;
import no.einnsyn.backend.entities.enhet.EnhetService;
import no.einnsyn.backend.entities.enhet.models.EnhetDTO;
import no.einnsyn.backend.validation.expandableobject.ExpandableObject;
import no.einnsyn.backend.validation.isodatetime.IsoDateTime;
import no.einnsyn.backend.validation.validationgroups.Insert;
import no.einnsyn.backend.validation.validationgroups.Update;

/**
 * A link between two units outside the organizational hierarchy, such as an IKS (the child) and one
 * of the municipalities that own it (the parent). The link takes effect once both units have
 * approved it: a search on the parent then also returns documents from the child. A link does not
 * give either unit access to the other.
 *
 * <p>The unit that creates the link approves its own side. Each side approves when the link is
 * created by someone with access to it, or later by updating the link.
 */
@Getter
@Setter
public class EnhetLinkDTO extends BaseDTO {
  protected final String entity = "EnhetLink";

  /** The unit that belongs to the parent, such as an IKS. Cannot be changed after creation. */
  @ExpandableObject(
      service = EnhetService.class,
      groups = {Insert.class, Update.class})
  @Valid
  protected ExpandableField<EnhetDTO> child;

  /**
   * The unit the child belongs to, such as an owner municipality. Cannot be changed after creation.
   */
  @ExpandableObject(
      service = EnhetService.class,
      groups = {Insert.class, Update.class})
  @Valid
  protected ExpandableField<EnhetDTO> parent;

  /**
   * When the child approved the link. Set it on update to approve on behalf of the child; this
   * needs access to the child, and the time of the request is stored.
   */
  @IsoDateTime(format = IsoDateTime.Format.ISO_DATE_TIME)
  @Null(groups = {Insert.class})
  protected String childApproved;

  /**
   * When the parent approved the link. Set it on update to approve on behalf of the parent; this
   * needs access to the parent, and the time of the request is stored.
   */
  @IsoDateTime(format = IsoDateTime.Format.ISO_DATE_TIME)
  @Null(groups = {Insert.class})
  protected String parentApproved;
}
