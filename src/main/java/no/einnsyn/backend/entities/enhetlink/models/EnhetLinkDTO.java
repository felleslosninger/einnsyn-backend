// Auto-generated from our API specification
// https://github.com/felleslosninger/einnsyn-api-spec

package no.einnsyn.backend.entities.enhetlink.models;

import jakarta.validation.Valid;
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
 * A link between two units outside the hierarchy. A search on the parent also returns documents
 * from the child, once both sides have approved.
 */
@Getter
@Setter
public class EnhetLinkDTO extends BaseDTO {
  protected final String entity = "EnhetLink";

  /** The unit that belongs to the parent, such as an IKS. */
  @ExpandableObject(
      service = EnhetService.class,
      groups = {Insert.class, Update.class})
  @Valid
  protected ExpandableField<EnhetDTO> child;

  /** The unit the child belongs to, such as a municipality. */
  @ExpandableObject(
      service = EnhetService.class,
      groups = {Insert.class, Update.class})
  @Valid
  protected ExpandableField<EnhetDTO> parent;

  /** When the child approved the link. */
  @IsoDateTime(format = IsoDateTime.Format.ISO_DATE_TIME)
  protected String childApproved;

  /** When the parent approved the link. */
  @IsoDateTime(format = IsoDateTime.Format.ISO_DATE_TIME)
  protected String parentApproved;
}
