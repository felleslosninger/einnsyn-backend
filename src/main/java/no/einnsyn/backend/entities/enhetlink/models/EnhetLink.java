package no.einnsyn.backend.entities.enhetlink.models;

import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;
import no.einnsyn.backend.entities.base.models.Base;
import no.einnsyn.backend.entities.enhet.models.Enhet;

/** Links an Enhet (child) to an Enhet it belongs to (parent), outside the hierarchy. */
@Getter
@Setter
@Entity
public class EnhetLink extends Base {

  @NotNull
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "child__id")
  private Enhet child;

  @NotNull
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "parent__id")
  private Enhet parent;

  private Instant childApproved;

  private Instant parentApproved;

  public boolean isApproved() {
    return childApproved != null && parentApproved != null;
  }
}
