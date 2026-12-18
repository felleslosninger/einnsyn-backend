// Auto-generated from our API specification
// https://github.com/felleslosninger/einnsyn-api-spec

package no.einnsyn.backend.entities.enhetlink;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import no.einnsyn.backend.common.exceptions.models.EInnsynException;
import no.einnsyn.backend.common.expandablefield.ExpandableField;
import no.einnsyn.backend.common.queryparameters.models.GetParameters;
import no.einnsyn.backend.common.queryparameters.models.ListParameters;
import no.einnsyn.backend.common.responses.models.PaginatedList;
import no.einnsyn.backend.entities.enhetlink.models.EnhetLinkDTO;
import no.einnsyn.backend.validation.expandableobject.ExpandableObject;
import no.einnsyn.backend.validation.validationgroups.Update;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class EnhetLinkController {
  private final EnhetLinkService service;

  public EnhetLinkController(EnhetLinkService service) {
    this.service = service;
  }

  /** List all objects. */
  @GetMapping("/enhetLink")
  public ResponseEntity<PaginatedList<EnhetLinkDTO>> list(@Valid ListParameters query)
      throws EInnsynException {
    var responseBody = service.list(query);
    return ResponseEntity.ok().body(responseBody);
  }

  /** Delete an object. */
  @DeleteMapping("/enhetLink/{id}")
  public ResponseEntity<EnhetLinkDTO> delete(
      @Valid
          @PathVariable
          @NotNull
          @ExpandableObject(service = EnhetLinkService.class, mustExist = true)
          ExpandableField<EnhetLinkDTO> id)
      throws EInnsynException {
    var responseBody = service.delete(id.getId());
    return ResponseEntity.ok().body(responseBody);
  }

  /** Get an object. */
  @GetMapping("/enhetLink/{id}")
  public ResponseEntity<EnhetLinkDTO> get(
      @Valid
          @PathVariable
          @NotNull
          @ExpandableObject(service = EnhetLinkService.class, mustExist = true)
          ExpandableField<EnhetLinkDTO> id,
      @Valid GetParameters query)
      throws EInnsynException {
    var responseBody = service.get(id.getId(), query);
    return ResponseEntity.ok().body(responseBody);
  }

  /** Update an object. */
  @PatchMapping("/enhetLink/{id}")
  public ResponseEntity<EnhetLinkDTO> update(
      @Valid
          @PathVariable
          @NotNull
          @ExpandableObject(service = EnhetLinkService.class, mustExist = true)
          ExpandableField<EnhetLinkDTO> id,
      @RequestBody
          @Validated(Update.class)
          @ExpandableObject(service = EnhetLinkService.class)
          @NotNull
          EnhetLinkDTO body)
      throws EInnsynException {
    var responseBody = service.update(id.getId(), body);
    return ResponseEntity.ok().body(responseBody);
  }
}
