package no.einnsyn.backend.entities.mappe.models;

import jakarta.persistence.Column;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.MappedSuperclass;
import jakarta.persistence.PrePersist;
import java.time.Instant;
import java.util.List;
import lombok.Getter;
import lombok.Setter;
import no.einnsyn.backend.common.hasslug.HasSlug;
import no.einnsyn.backend.entities.arkiv.models.Arkiv;
import no.einnsyn.backend.entities.arkivbase.models.ArkivBase;
import no.einnsyn.backend.entities.arkivdel.models.Arkivdel;
import no.einnsyn.backend.entities.klasse.models.Klasse;
import no.einnsyn.backend.entities.lagretsak.models.LagretSak;
import no.einnsyn.backend.entities.matrikkelnummer.models.Matrikkelnummer;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Getter
@Setter
@MappedSuperclass
public abstract class Mappe extends ArkivBase implements HasSlug {

  protected String slug;

  protected String offentligTittel;

  protected String offentligTittelSensitiv;

  protected String beskrivelse;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "klasse_id", referencedColumnName = "klasse_id")
  protected Klasse parentKlasse;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "arkiv_id", referencedColumnName = "arkiv_id")
  protected Arkiv parentArkiv;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "arkivdel_id", referencedColumnName = "arkivdel_id")
  protected Arkivdel parentArkivdel;

  protected Instant publisertDato;

  protected Instant oppdatertDato;

  // Legacy, IRI of administrativEnhet (or journalenhet as fallback)
  protected String arkivskaper; // Legacy

  // Organization numbers of the municipalities this object concerns.
  @JdbcTypeCode(SqlTypes.ARRAY)
  @Column(name = "gjelder_kommune", columnDefinition = "text[]")
  protected List<String> gjelderKommune;

  public abstract List<Matrikkelnummer> getMatrikkelnummer();

  public abstract void addMatrikkelnummer(Matrikkelnummer matrikkelnummer);

  public abstract List<LagretSak> getLagretSak();

  @PrePersist
  @Override
  protected void prePersist() {
    super.prePersist();

    if (getArkivskaper() == null) {
      setArkivskaper(journalenhet.getIri());
    }
  }
}
