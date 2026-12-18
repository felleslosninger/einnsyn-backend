package no.einnsyn.backend.entities.enhetlink.models;

import lombok.Getter;
import lombok.Setter;
import no.einnsyn.backend.entities.enhet.models.ListByEnhetParameters;

@Getter
@Setter
public class ListByEnhetLinkParameters extends ListByEnhetParameters {

  // Whether to list the links where the Enhet is the parent, not the child
  private boolean parentSide;
}
