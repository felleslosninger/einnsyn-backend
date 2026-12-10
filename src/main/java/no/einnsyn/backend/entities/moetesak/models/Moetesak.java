package no.einnsyn.backend.entities.moetesak.models;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.JoinTable;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OneToOne;
import jakarta.persistence.OrderBy;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;
import no.einnsyn.backend.common.indexable.Indexable;
import no.einnsyn.backend.entities.dokumentbeskrivelse.models.Dokumentbeskrivelse;
import no.einnsyn.backend.entities.enhet.models.Enhet;
import no.einnsyn.backend.entities.journalpost.models.Journalpost;
import no.einnsyn.backend.entities.matrikkelnummer.models.Matrikkelnummer;
import no.einnsyn.backend.entities.moetemappe.models.Moetemappe;
import no.einnsyn.backend.entities.moetesaksbeskrivelse.models.Moetesaksbeskrivelse;
import no.einnsyn.backend.entities.registrering.models.Registrering;
import no.einnsyn.backend.entities.utredning.models.Utredning;
import no.einnsyn.backend.entities.vedtak.models.Vedtak;
import no.einnsyn.backend.utils.IRIMatcher;
import org.hibernate.annotations.Filter;
import org.hibernate.annotations.Generated;

@Getter
@Setter
@Filter(name = "accessibleFilter", condition = Moetesak.MOETEMAPPE_ACCESSIBLE_CONDITION)
@Filter(
    name = "accessibleOrAdminFilter",
    condition = Moetesak.MOETEMAPPE_ACCESSIBLE_OR_ADMIN_CONDITION)
@Entity
@Table(name = "møtesaksregistrering")
public class Moetesak extends Registrering implements Indexable {
  // Hide møtesaker in a hidden møtemappe. Also used on collections of Moetesak.
  public static final String MOETEMAPPE_ACCESSIBLE_CONDITION =
      """
      (
        $FILTER_PLACEHOLDER$.møtemappe_id IS NULL OR
        EXISTS (
          SELECT 1
          FROM møtemappe parent_moetemappe
          WHERE parent_moetemappe.møtemappe_id = $FILTER_PLACEHOLDER$.møtemappe_id
            AND parent_moetemappe._accessible_after <= NOW()
            AND parent_moetemappe.journalenhet__id NOT IN (:hiddenEnhet)
        )
      )
      """;

  public static final String MOETEMAPPE_ACCESSIBLE_OR_ADMIN_CONDITION =
      """
      (
        $FILTER_PLACEHOLDER$.møtemappe_id IS NULL OR
        EXISTS (
          SELECT 1
          FROM møtemappe parent_moetemappe
          WHERE parent_moetemappe.møtemappe_id = $FILTER_PLACEHOLDER$.møtemappe_id
            AND (
              (
                parent_moetemappe._accessible_after <= NOW() AND
                parent_moetemappe.journalenhet__id NOT IN (:hiddenEnhet)
              ) OR
              parent_moetemappe.journalenhet__id in (:journalenhet)
            )
        )
      )
      """;

  // Legacy
  @Generated
  @Column(name = "møtesaksregistrering_id", unique = true)
  private Integer legacyId;

  @Column(name = "møtesaksregistrering_iri")
  private String legacyIri;

  // TODO: When the old API is no longer in use, rename this PG column
  @Column(name = "sorteringstype")
  private String moetesakstype;

  // TODO: When the old API is no longer in use, rename this PG column
  @Column(name = "møtesakstype")
  private String legacyMoetesakstype;

  @Column(name = "administrativ_enhet")
  private String utvalg;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "administrativ_enhet__id")
  private Enhet utvalgObjekt;

  @Column(name = "møtesakssekvensnummer")
  private Integer moetesakssekvensnummer;

  @Column(name = "møtesaksår")
  private Integer moetesaksaar;

  @Column(name = "videolink")
  private String videoLink;

  private String saksbehandler;

  private String saksbehandlerSensitiv;

  // lastIndexed should not be updated through JPA
  @Column(insertable = false, updatable = false)
  private Instant lastIndexed;

  @Getter(AccessLevel.NONE)
  @OneToMany(fetch = FetchType.LAZY, mappedBy = "moetesak")
  @OrderBy("id ASC")
  private List<Matrikkelnummer> matrikkelnummer;

  @Override
  public List<Matrikkelnummer> getMatrikkelnummer() {
    return matrikkelnummer;
  }

  @Override
  public void addMatrikkelnummer(Matrikkelnummer matrikkelnummer) {
    if (this.matrikkelnummer == null) {
      this.matrikkelnummer = new ArrayList<>();
    }
    if (!this.matrikkelnummer.contains(matrikkelnummer)) {
      matrikkelnummer.setMoetesak(this);
      this.matrikkelnummer.add(matrikkelnummer);
    }
  }

  @OneToOne
  @JoinColumn(name = "utredning__id")
  private Utredning utredning;

  @OneToOne
  @JoinColumn(name = "innstilling__id")
  private Moetesaksbeskrivelse innstilling;

  @OneToOne
  @JoinColumn(name = "vedtak__id")
  private Vedtak vedtak;

  @ManyToOne
  @JoinColumn(name = "møtemappe_id", referencedColumnName = "møtemappe_id")
  private Moetemappe moetemappe;

  // The journalpost referenced by legacyReferanseTilMoetesak. Several møtesaker can share one.
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "journalpost__id")
  private Journalpost journalpost;

  // legacyReferanseTilMoetesak. Kept when the journalpost isn't found, so it can be linked later.
  @Column(name = "journalpost_iri")
  private String legacyJournalpostIri;

  @JoinTable(
      name = "møtesaksregistrering_dokumentbeskrivelse",
      joinColumns = {
        @JoinColumn(
            name = "møtesaksregistrering_id",
            referencedColumnName = "møtesaksregistrering_id")
      },
      inverseJoinColumns = {
        @JoinColumn(
            name = "dokumentbeskrivelse_id",
            referencedColumnName = "dokumentbeskrivelse_id")
      })
  @ManyToMany
  @OrderBy("id ASC")
  private Set<Dokumentbeskrivelse> dokumentbeskrivelse;

  public void addDokumentbeskrivelse(Dokumentbeskrivelse dokumentbeskrivelse) {
    if (this.dokumentbeskrivelse == null) {
      this.dokumentbeskrivelse = new LinkedHashSet<>();
    }
    if (!this.dokumentbeskrivelse.contains(dokumentbeskrivelse)) {
      this.dokumentbeskrivelse.add(dokumentbeskrivelse);
    }
  }

  @PrePersist
  @Override
  protected void prePersist() {
    // Try to update arkivskaper before super.prePersist()
    if (getUtvalgObjekt() != null
        && !Objects.equals(getUtvalgObjekt().getIri(), getArkivskaper())) {
      setArkivskaper(getUtvalgObjekt().getIri());
    }

    super.prePersist();

    // Populate required legacy fields. Use id as a replacement for IRIs
    if (getLegacyIri() == null) {
      if (externalId != null && IRIMatcher.matches(externalId)) {
        legacyIri = externalId;
      } else {
        legacyIri = "http://" + id;
        // The legacy API requires an externalId
        if (externalId == null) {
          externalId = legacyIri;
        }
      }
    }
  }

  @PreUpdate
  @Override
  protected void preUpdate() {
    super.preUpdate();

    // Keep moetesakIri in sync with externalId as long as the latter is an IRI
    if (externalId != null && !externalId.equals(legacyIri) && IRIMatcher.matches(externalId)) {
      legacyIri = externalId;
    }

    // Keep arkivskaper in sync with utvalgObjekt
    if (getUtvalgObjekt() != null
        && !Objects.equals(getUtvalgObjekt().getIri(), getArkivskaper())) {
      setArkivskaper(getUtvalgObjekt().getIri());
    }
  }
}
