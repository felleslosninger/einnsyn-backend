package no.einnsyn.backend.entities.enhet.models;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.JoinTable;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import lombok.Getter;
import lombok.Setter;
import no.einnsyn.backend.common.hasslug.HasSlug;
import no.einnsyn.backend.entities.base.models.Base;
import no.einnsyn.backend.utils.IRIMatcher;

@Getter
@Setter
@Entity
public class Enhet extends Base implements HasSlug {

  @Column(name = "id", unique = true)
  private UUID enhetId;

  private String slug;

  // Legacy
  @NotNull private String iri;

  private String navn;

  private String navnNynorsk;

  private String navnEngelsk;

  private String navnSami;

  private LocalDate avsluttetDato;

  // Legacy
  @NotNull private Date opprettetDato;

  // Legacy
  @NotNull private Date oppdatertDato;

  @ManyToOne
  @JoinColumn(name = "parent_id", referencedColumnName = "id")
  private Enhet parent;

  @OneToMany(fetch = FetchType.LAZY, mappedBy = "parent")
  @OrderBy("id ASC")
  private List<Enhet> underenhet;

  private boolean skjult;

  @Email private String innsynskravEpost;

  private String kontaktpunktAdresse;

  @Email private String kontaktpunktEpost;

  private String kontaktpunktTelefon;

  @Column(unique = true)
  private String orgnummer;

  @ManyToOne
  @JoinColumn(name = "handteres_av_id", referencedColumnName = "id")
  private Enhet handteresAv;

  // Enhets this Enhet belongs to outside the parent hierarchy, e.g. the owners of an IKS
  @ManyToMany(fetch = FetchType.LAZY)
  @JoinTable(
      name = "enhet_linked_to_enhet",
      joinColumns = @JoinColumn(name = "enhet__id"),
      inverseJoinColumns = @JoinColumn(name = "linked_enhet__id"))
  private List<Enhet> linkedToEnhet;

  private boolean eFormidling;

  @Column(name = "enhets_kode")
  private String enhetskode;

  @Enumerated(EnumType.STRING)
  @NotNull
  @Column(name = "type") // Avoid conflict with ES indexed field in EinnsynObject by calling this
  // `enhetstype`
  private EnhetDTO.EnhetstypeEnum enhetstype;

  private boolean visToppnode;

  private boolean erTeknisk;

  private boolean skalKonvertereId;

  private boolean skalMottaKvittering;

  private Integer orderXmlVersjon;

  // Null until an admin verifies the Enhet. Self-registered Enhets start out unverified.
  @Column(name = "verified_at")
  private Instant verifiedAt;

  public boolean isVerified() {
    return verifiedAt != null;
  }

  /**
   * Helper that adds a underenhet to the list of underenhets and sets the parent on the underenhet.
   *
   * @param ue the underenhet to add
   */
  public void addUnderenhet(Enhet ue) {
    if (underenhet == null) {
      underenhet = new ArrayList<>();
    }
    if (!underenhet.contains(ue)) {
      underenhet.add(ue);
      ue.setParent(this);
    }
  }

  @PrePersist
  @Override
  protected void prePersist() {
    super.prePersist();

    if (enhetId == null) {
      setEnhetId(UUID.randomUUID());
    }

    // Set legacy field IRI
    if (iri == null) {
      var fallbackIri = externalId;
      // A prefix on an externalId that has a scheme would turn its authority into a path
      if (fallbackIri != null && !fallbackIri.contains("://") && !IRIMatcher.matches(fallbackIri)) {
        fallbackIri = "http://" + fallbackIri;
      }
      // externalId is client input, and may not form a valid IRI even with a scheme
      if (fallbackIri == null || !IRIMatcher.matches(fallbackIri)) {
        fallbackIri = "http://" + id;
      }
      setIri(fallbackIri);
    }

    setOpprettetDato(new Date());
    setOppdatertDato(new Date());
  }

  @PreUpdate
  public void updateDates() {
    setOppdatertDato(new Date());
  }
}
