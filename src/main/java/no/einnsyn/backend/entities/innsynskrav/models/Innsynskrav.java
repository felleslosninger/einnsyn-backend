package no.einnsyn.backend.entities.innsynskrav.models;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import lombok.Getter;
import lombok.Setter;
import no.einnsyn.backend.common.indexable.Indexable;
import no.einnsyn.backend.entities.base.models.Base;
import no.einnsyn.backend.entities.enhet.models.Enhet;
import no.einnsyn.backend.entities.innsynskravbestilling.models.InnsynskravBestilling;
import no.einnsyn.backend.entities.journalpost.models.Journalpost;
import org.hibernate.Hibernate;

@Getter
@Setter
@Table(name = "innsynskrav_del")
@Entity
public class Innsynskrav extends Base implements Indexable {

  @Column(name = "id", unique = true)
  private UUID legacyId;

  @NotNull private boolean skjult = false;

  // Inserts / updates are handled manually, to avoid optimistic locking exceptions
  @Column(insertable = false, updatable = false)
  private int retryCount = 0;

  // Inserts / updates are handled manually, to avoid optimistic locking exceptions
  @Column(insertable = false, updatable = false)
  private Instant retryTimestamp;

  // Inserts / updates are handled manually, to avoid optimistic locking exceptions
  @Column(insertable = false, updatable = false)
  private Instant sent;

  // Keep the verification time even after the Bestilling is deleted.
  @Column(name = "submitted_at")
  private Instant submittedAt;

  @ManyToOne
  @JoinColumn(name = "innsynskrav_id", referencedColumnName = "id")
  private InnsynskravBestilling innsynskravBestilling;

  // Lazy, since loading a Journalpost hidden from the caller throws instead of returning null
  @ManyToOne(fetch = FetchType.LAZY, optional = true)
  @JoinColumn
  private Journalpost journalpost;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn
  private Enhet enhet;

  // lastIndexed should not be updated through JPA
  @Column(insertable = false, updatable = false)
  private Instant lastIndexed;

  @ElementCollection
  @CollectionTable(
      name = "innsynskrav_del_status",
      indexes = {@Index(columnList = "innsynskrav_del_id, status")},
      joinColumns = @JoinColumn(name = "innsynskrav_del_id", referencedColumnName = "id"))
  private List<InnsynskravStatus> legacyStatus = new ArrayList<>();

  // Legacy (this is an IRI)
  @Column(name = "rettet_mot")
  @NotNull
  private String legacyRettetMot;

  // Legacy (this is an IRI)
  @Column(name = "virksomhet")
  @NotNull
  private String legacyVirksomhet;

  @PrePersist
  @Override
  protected void prePersist() {
    super.prePersist();

    if (legacyId == null) {
      setLegacyId(UUID.randomUUID());
    }

    // Set legacy rettetMot value
    setLegacyRettetMot(journalpost.getLegacyIri());

    // Set legacy virksomhet value
    if (enhet != null) {
      setLegacyVirksomhet(enhet.getIri());
    }
  }

  @PreUpdate
  @Override
  protected void preUpdate() {
    super.preUpdate();

    // A Journalpost hidden from the caller can't be loaded, and the value is already set
    if (journalpost != null && Hibernate.isInitialized(journalpost)) {
      setLegacyRettetMot(journalpost.getLegacyIri());
    }

    if (enhet != null) {
      setLegacyVirksomhet(enhet.getIri());
    }
  }
}
