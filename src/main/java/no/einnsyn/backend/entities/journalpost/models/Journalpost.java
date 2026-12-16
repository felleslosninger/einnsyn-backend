package no.einnsyn.backend.entities.journalpost.models;

import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.JoinTable;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;
import no.einnsyn.backend.common.indexable.Indexable;
import no.einnsyn.backend.entities.dokumentbeskrivelse.models.Dokumentbeskrivelse;
import no.einnsyn.backend.entities.enhet.models.Enhet;
import no.einnsyn.backend.entities.innsynskrav.models.Innsynskrav;
import no.einnsyn.backend.entities.korrespondansepart.models.Korrespondansepart;
import no.einnsyn.backend.entities.matrikkelnummer.models.Matrikkelnummer;
import no.einnsyn.backend.entities.moetesak.models.Moetesak;
import no.einnsyn.backend.entities.registrering.models.Registrering;
import no.einnsyn.backend.entities.saksmappe.models.Saksmappe;
import no.einnsyn.backend.entities.skjerming.models.Skjerming;
import no.einnsyn.backend.utils.IRIMatcher;
import org.hibernate.annotations.Filter;
import org.hibernate.annotations.Generated;

@Getter
@Setter
@Filter(
    name = "accessibleFilter",
    condition =
        """
        (
          $FILTER_PLACEHOLDER$.saksmappe_id IS NULL OR
          EXISTS (
            SELECT 1
            FROM saksmappe parent_saksmappe
            WHERE parent_saksmappe.saksmappe_id = $FILTER_PLACEHOLDER$.saksmappe_id
              AND parent_saksmappe._accessible_after <= NOW()
              AND parent_saksmappe.journalenhet__id NOT IN (:hiddenEnhet)
          )
        )
        """)
@Filter(
    name = "accessibleOrAdminFilter",
    condition =
        """
        (
          $FILTER_PLACEHOLDER$.saksmappe_id IS NULL OR
          EXISTS (
            SELECT 1
            FROM saksmappe parent_saksmappe
            WHERE parent_saksmappe.saksmappe_id = $FILTER_PLACEHOLDER$.saksmappe_id
              AND (
                (
                  parent_saksmappe._accessible_after <= NOW() AND
                  parent_saksmappe.journalenhet__id NOT IN (:hiddenEnhet)
                ) OR
                parent_saksmappe.journalenhet__id in (:journalenhet)
              )
          )
        )
        """)
@Entity
public class Journalpost extends Registrering implements Indexable {

  @Generated
  @Column(name = "journalpost_id", unique = true)
  private Long journalpostId;

  private Integer journalaar;

  private Integer journalsekvensnummer;

  private Integer journalpostnummer;

  // TODO: When the old API is no longer in use, rename this PG column
  @Column(name = "sorteringstype")
  private String journalposttype;

  // TODO: When the old API is no longer in use, rename this PG column
  @Column(name = "journalposttype")
  private String legacyJournalposttype;

  protected String administrativEnhet;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "administrativ_enhet__id")
  protected Enhet administrativEnhetObjekt;

  private LocalDate journaldato;

  // TODO: Rename when the old API is no longer in use
  @Column(name = "dokumentdato")
  private LocalDate dokumentetsDato;

  // lastIndexed should not be updated through JPA
  @Column(insertable = false, updatable = false)
  private Instant lastIndexed;

  @OneToMany(fetch = FetchType.LAZY, mappedBy = "journalpost")
  @OrderBy("id ASC")
  @Getter(AccessLevel.NONE)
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
      matrikkelnummer.setJournalpost(this);
      this.matrikkelnummer.add(matrikkelnummer);
    }
  }

  // TODO: The concept følgsakenReferanse should be revised
  @ElementCollection(fetch = FetchType.EAGER)
  @JoinTable(
      name = "journalpost_følgsakenreferanse",
      joinColumns =
          @JoinColumn(name = "journalpost_fra_id", referencedColumnName = "journalpost_id"))
  @Column(name = "journalpost_til_iri")
  private List<String> foelgsakenReferanse;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "skjerming_id", referencedColumnName = "skjerming_id")
  private Skjerming skjerming;

  @OneToMany(fetch = FetchType.LAZY, mappedBy = "parentJournalpost")
  @OrderBy("id ASC")
  private List<Korrespondansepart> korrespondansepart;

  // The logged-in Bruker's own innsynskrav. The Bruker is on the bestilling.
  @OneToMany(fetch = FetchType.LAZY, mappedBy = "journalpost")
  @Filter(
      name = "brukerFilter",
      condition =
          """
          $FILTER_PLACEHOLDER$.innsynskrav_id IN (
            SELECT bestilling.id
            FROM innsynskrav bestilling
            WHERE bestilling.bruker__id = :brukerId
          )
          """)
  @OrderBy("id ASC")
  private List<Innsynskrav> innsynskrav;

  // Read-only, the link is set on Moetesak.journalpost. Entity filters don't apply to collections.
  @OneToMany(fetch = FetchType.LAZY, mappedBy = "journalpost")
  @Filter(name = "accessibleOrAdminFilter")
  @Filter(
      name = "accessibleOrAdminFilter",
      condition = Moetesak.MOETEMAPPE_ACCESSIBLE_OR_ADMIN_CONDITION)
  @Filter(
      name = "accessibleFilter",
      condition =
          """
          (
            $FILTER_PLACEHOLDER$._accessible_after <= NOW() AND
            $FILTER_PLACEHOLDER$.journalenhet__id NOT IN (:hiddenEnhet)
          )
          """)
  @Filter(name = "accessibleFilter", condition = Moetesak.MOETEMAPPE_ACCESSIBLE_CONDITION)
  @OrderBy("id ASC")
  private List<Moetesak> moetesak;

  @JoinTable(
      name = "journalpost_dokumentbeskrivelse",
      joinColumns = {@JoinColumn(name = "journalpost_id", referencedColumnName = "journalpost_id")},
      inverseJoinColumns = {
        @JoinColumn(
            name = "dokumentbeskrivelse_id",
            referencedColumnName = "dokumentbeskrivelse_id")
      })
  @ManyToMany(fetch = FetchType.LAZY)
  @OrderBy("id ASC")
  private Set<Dokumentbeskrivelse> dokumentbeskrivelse;

  @ManyToOne
  @JoinColumn(name = "saksmappe_id", referencedColumnName = "saksmappe_id")
  private Saksmappe saksmappe;

  // Legacy
  @Column(name = "journalpost_iri")
  private String legacyIri;

  // Legacy
  @Column(name = "saksmappe_iri")
  private String legacySaksmappeIri;

  /**
   * Helper that adds a korrespondansepart to the list of korrespondanseparts and sets the
   * journalpost on the korrespondansepart
   *
   * @param kp the korrespondansepart to add
   */
  public void addKorrespondansepart(Korrespondansepart kp) {
    if (korrespondansepart == null) {
      korrespondansepart = new ArrayList<>();
    }
    if (!korrespondansepart.contains(kp)) {
      korrespondansepart.add(kp);
      kp.setParentJournalpost(this);
    }
  }

  /**
   * Helper that adds a dokumentbeskrivelse to the list of dokumentbeskrivelses and sets the
   * journalpost on the dokumentbeskrivelse
   *
   * @param db the dokumentbeskrivelse to add
   */
  public void addDokumentbeskrivelse(Dokumentbeskrivelse db) {
    if (dokumentbeskrivelse == null) {
      dokumentbeskrivelse = new LinkedHashSet<>();
    }
    if (!dokumentbeskrivelse.contains(db)) {
      dokumentbeskrivelse.add(db);
    }
  }

  /** Populate legacy (and other) required fields before saving to database. */
  @PrePersist
  @Override
  protected void prePersist() {
    super.prePersist();

    if (saksmappe != null && saksmappe.getLegacyIri() != null) {
      legacySaksmappeIri = saksmappe.getLegacyIri();
    }

    if (legacyIri == null) {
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

    // Keep journalpostIri in sync with externalId as long as the latter is an IRI
    if (externalId != null && !externalId.equals(legacyIri) && IRIMatcher.matches(externalId)) {
      legacyIri = externalId;
    }

    // Keep saksmappeIri in sync with parent saksmappe
    if (saksmappe != null
        && saksmappe.getLegacyIri() != null
        && !saksmappe.getLegacyIri().equals(legacySaksmappeIri)) {
      legacySaksmappeIri = saksmappe.getLegacyIri();
    }
  }
}
