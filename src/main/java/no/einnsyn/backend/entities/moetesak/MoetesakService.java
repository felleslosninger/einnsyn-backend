package no.einnsyn.backend.entities.moetesak;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import no.einnsyn.backend.common.exceptions.models.EInnsynException;
import no.einnsyn.backend.common.expandablefield.ExpandableField;
import no.einnsyn.backend.common.paginators.Paginators;
import no.einnsyn.backend.common.queryparameters.models.GetParameters;
import no.einnsyn.backend.common.queryparameters.models.ListParameters;
import no.einnsyn.backend.common.responses.models.PaginatedList;
import no.einnsyn.backend.common.retry.RetryOnWriteConflict;
import no.einnsyn.backend.entities.base.models.BaseES;
import no.einnsyn.backend.entities.dokumentbeskrivelse.models.DokumentbeskrivelseDTO;
import no.einnsyn.backend.entities.dokumentbeskrivelse.models.DokumentbeskrivelseES;
import no.einnsyn.backend.entities.journalpost.models.Journalpost;
import no.einnsyn.backend.entities.matrikkelnummer.models.MatrikkelnummerDTO;
import no.einnsyn.backend.entities.moetemappe.MoetemappeRepository;
import no.einnsyn.backend.entities.moetemappe.models.ListByMoetemappeParameters;
import no.einnsyn.backend.entities.moetemappe.models.MoetemappeES.MoetemappeWithoutChildrenES;
import no.einnsyn.backend.entities.moetesak.models.GetByMoetesakParameters;
import no.einnsyn.backend.entities.moetesak.models.ListByMoetesakParameters;
import no.einnsyn.backend.entities.moetesak.models.Moetesak;
import no.einnsyn.backend.entities.moetesak.models.MoetesakDTO;
import no.einnsyn.backend.entities.moetesak.models.MoetesakES;
import no.einnsyn.backend.entities.moetesak.models.MoetesakstypeResolver;
import no.einnsyn.backend.entities.registrering.RegistreringService;
import no.einnsyn.backend.entities.utredning.UtredningRepository;
import no.einnsyn.backend.entities.utredning.models.UtredningDTO;
import no.einnsyn.backend.entities.vedtak.VedtakRepository;
import no.einnsyn.backend.entities.vedtak.models.VedtakDTO;
import no.einnsyn.backend.utils.ExpandPathResolver;
import no.einnsyn.backend.utils.TimeConverter;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestContextHolder;

@Service
@Slf4j
public class MoetesakService extends RegistreringService<Moetesak, MoetesakDTO> {

  @Getter(onMethod_ = @Override)
  private final MoetesakRepository repository;

  private final MoetemappeRepository moetemappeRepository;
  private final UtredningRepository utredningRepository;
  private final VedtakRepository vedtakRepository;

  @SuppressWarnings("java:S6813")
  @Getter(onMethod_ = @Override)
  @Lazy
  @Autowired
  private MoetesakService proxy;

  public MoetesakService(
      MoetesakRepository repository,
      MoetemappeRepository moetemappeRepository,
      UtredningRepository utredningRepository,
      VedtakRepository vedtakRepository) {
    this.repository = repository;
    this.moetemappeRepository = moetemappeRepository;
    this.utredningRepository = utredningRepository;
    this.vedtakRepository = vedtakRepository;
  }

  @Override
  public Moetesak newObject() {
    return new Moetesak();
  }

  @Override
  public MoetesakDTO newDTO() {
    return new MoetesakDTO();
  }

  /**
   * Override scheduleIndex to reindex the parent Moetemappe.
   *
   * @param moetesakId the ID of the moetesak
   * @param recurseDirection -1 for parents, 1 for children, 0 for both
   */
  @Override
  public boolean scheduleIndex(String moetesakId, int recurseDirection) {
    var wasAlreadyScheduled = super.scheduleIndex(moetesakId, recurseDirection);

    // Index moetemappe
    // Check that we're in a request scope.
    if (recurseDirection <= 0 && RequestContextHolder.getRequestAttributes() != null) {
      var moetemappeId = moetemappeRepository.findIdByMoetesakId(moetesakId);
      if (moetemappeId != null) {
        var parentWasAlreadyScheduled = moetemappeService.scheduleIndex(moetemappeId, -1);
        if (!parentWasAlreadyScheduled) {
          moetemappeRepository.touchUpdated(moetemappeId, Instant.now());
        }
      }
    }

    return wasAlreadyScheduled;
  }

  @Override
  protected Moetesak fromDTO(MoetesakDTO dto, Moetesak moetesak) throws EInnsynException {
    super.fromDTO(dto, moetesak);

    if (dto.getMoetesakstype() != null) {
      moetesak.setMoetesakstype(dto.getMoetesakstype());
    }

    if (dto.getLegacyMoetesakstype() != null) {
      moetesak.setLegacyMoetesakstype(dto.getLegacyMoetesakstype());
      moetesak.setMoetesakstype(
          MoetesakstypeResolver.resolve(dto.getLegacyMoetesakstype()).toString());
    }

    if (dto.getJournalpost() != null) {
      var journalpost = journalpostService.findOrThrow(dto.getJournalpost());
      moetesak.setJournalpost(journalpost);
      // The legacy reference must not point at another journalpost
      moetesak.setLegacyJournalpostIri(journalpost.getLegacyIri());
    } else if (dto.getLegacyReferanseTilMoetesak() != null) {
      var legacyReference = StringUtils.trimToNull(dto.getLegacyReferanseTilMoetesak());
      // Keep the link while the reference is unchanged, the journalpost's IRI may have changed.
      // A journalpost that doesn't exist yet is linked when it is added, by linkJournalpost()
      if (moetesak.getJournalpost() == null
          || !Objects.equals(legacyReference, moetesak.getLegacyJournalpostIri())) {
        lockLegacyJournalpostIri(legacyReference);
        moetesak.setJournalpost(journalpostService.find(legacyReference));
      }
      moetesak.setLegacyJournalpostIri(legacyReference);
    }

    // TODO: Remove this when the old API isn't used anymore
    if (moetesak.getLegacyMoetesakstype() == null) {
      moetesak.setLegacyMoetesakstype(moetesak.getMoetesakstype());
    }

    if (dto.getMoetesaksaar() != null) {
      moetesak.setMoetesaksaar(dto.getMoetesaksaar());
    }

    if (dto.getMoetesakssekvensnummer() != null) {
      moetesak.setMoetesakssekvensnummer(dto.getMoetesakssekvensnummer());
    }

    if (dto.getVideoLink() != null) {
      moetesak.setVideoLink(dto.getVideoLink());
    }

    if (dto.getMoetemappe() != null) {
      var moetemappe = moetemappeService.findForUpdateOrThrow(dto.getMoetemappe());
      moetesak.setMoetemappe(moetemappe);
    }

    var moetemappe = moetesak.getMoetemappe();
    var utvalgKode = dto.getUtvalg();
    if (utvalgKode == null
        && moetesak.getUtvalg() == null
        && moetemappe != null
        && moetemappe.getUtvalg() != null) {
      utvalgKode = moetesak.getMoetemappe().getUtvalg();
    }
    if (utvalgKode != null) {
      moetesak.setUtvalg(utvalgKode);
      var journalenhet = moetesak.getJournalenhet();
      var utvalg = enhetService.findByEnhetskode(utvalgKode, journalenhet);
      if (utvalg != null) {
        moetesak.setUtvalgObjekt(utvalg);
      }
    }

    if (moetesak.getUtvalgObjekt() == null) {
      if (moetemappe != null) {
        moetesak.setUtvalgObjekt(moetemappe.getUtvalgObjekt());
      } else {
        moetesak.setUtvalgObjekt(moetesak.getJournalenhet());
      }
    }

    // Get Moetesaksaar from moetemappe if it's not set
    if (moetesak.getMoetesaksaar() == null && moetesak.getMoetemappe() != null) {
      var date = TimeConverter.instantToZonedDateTime(moetesak.getMoetemappe().getMoetedato());
      moetesak.setMoetesaksaar(date.getYear());
    }

    // Workaround since legacy IDs are used for relations. OneToMany relations fails if the ID is
    // not set.
    if (moetesak.getId() == null) {
      moetesak = repository.saveAndFlush(moetesak);
    }

    moetesak = addMatrikkelnummerFromDTO(dto, moetesak);

    // Utredning
    var utredningField = dto.getUtredning();
    if (utredningField != null) {
      // Replace
      var replacedObject = moetesak.getUtredning();
      if (replacedObject != null) {
        // JPA won't delete Utredning if it's still referenced
        moetesak.setUtredning(null);
        utredningService.delete(replacedObject.getId());
      }
      moetesak.setUtredning(utredningService.findOrCreate(utredningField));
    }

    // Innstilling
    var innstillingField = dto.getInnstilling();
    if (innstillingField != null) {
      // Replace
      var replacedObject = moetesak.getInnstilling();
      if (replacedObject != null) {
        // JPA won't delete Innstilling if it's still referenced
        moetesak.setInnstilling(null);
        moetesaksbeskrivelseService.delete(replacedObject.getId());
      }
      moetesak.setInnstilling(moetesaksbeskrivelseService.findOrCreate(innstillingField));
    }

    // Vedtak
    var vedtakField = dto.getVedtak();
    if (vedtakField != null) {
      // Replace?
      var replacedObject = moetesak.getVedtak();
      if (replacedObject != null) {
        // JPA won't delete Vedtak if it's still referenced
        moetesak.setVedtak(null);
        vedtakService.delete(replacedObject.getId());
      }
      moetesak.setVedtak(vedtakService.findOrCreate(vedtakField));
    }

    // Dokumentbeskrivelse
    var dokumentbeskrivelseFieldList = dto.getDokumentbeskrivelse();
    if (dokumentbeskrivelseFieldList != null) {
      for (var dokumentbeskrivelseField : dokumentbeskrivelseFieldList) {
        moetesak.addDokumentbeskrivelse(
            dokumentbeskrivelseService.findOrCreate(dokumentbeskrivelseField));
      }
    }

    var slugBase = getSlugBase(moetesak);
    moetesak = setSlug(moetesak, slugBase);

    return moetesak;
  }

  /**
   * Link møtesaker that referenced the journalpost (legacyReferanseTilMoetesak) before it existed.
   *
   * @param journalpost the journalpost that was added, or got a new externalId
   */
  public void linkJournalpost(Journalpost journalpost) {
    var externalId = journalpost.getExternalId();
    if (externalId == null) {
      return;
    }
    lockLegacyJournalpostIri(externalId);
    var moetesakList = repository.findByLegacyJournalpostIriAndJournalpostIsNull(externalId);
    if (moetesakList.isEmpty()) {
      return;
    }
    for (var moetesak : moetesakList) {
      moetesak.setJournalpost(journalpost);
    }
    // The response is built from this entity, so keep the inverse side in sync
    if (journalpost.getMoetesak() == null) {
      journalpost.setMoetesak(new ArrayList<>());
    }
    journalpost.getMoetesak().addAll(moetesakList);
  }

  // A Journalpost and a Møtesak referring to it, imported concurrently, would miss each other
  private void lockLegacyJournalpostIri(String legacyJournalpostIri) {
    if (legacyJournalpostIri != null) {
      lock("legacyJournalpostIri:" + legacyJournalpostIri);
    }
  }

  @Override
  public String getSlugBase(Moetesak moetesak) {
    if (moetesak.getMoetesaksaar() != null && moetesak.getMoetesakssekvensnummer() != null) {
      var saksaar = moetesak.getMoetesaksaar();
      var sakssekvensnummer = moetesak.getMoetesakssekvensnummer();
      return saksaar + "-" + sakssekvensnummer + "-" + moetesak.getOffentligTittel();
    } else if (moetesak.getMoetesaksaar() != null) {
      var saksaar = moetesak.getMoetesaksaar();
      return saksaar + "-" + moetesak.getOffentligTittel();
    } else {
      return moetesak.getOffentligTittel();
    }
  }

  @Override
  protected MoetesakDTO toDTO(
      Moetesak moetesak, MoetesakDTO dto, Set<String> paths, String currentPath) {
    super.toDTO(moetesak, dto, paths, currentPath);

    dto.setMoetesakstype(moetesak.getMoetesakstype());
    dto.setLegacyMoetesakstype(moetesak.getLegacyMoetesakstype());
    dto.setMoetesaksaar(moetesak.getMoetesaksaar());
    dto.setMoetesakssekvensnummer(moetesak.getMoetesakssekvensnummer());
    dto.setVideoLink(moetesak.getVideoLink());
    dto.setLegacyReferanseTilMoetesak(moetesak.getLegacyJournalpostIri());
    dto.setJournalpost(
        journalpostService.maybeExpand(
            moetesak.getJournalpost(), "journalpost", paths, currentPath));

    // Get utvalg and administrativEnhet from parent Moetemappe if it exists
    // We only set it on moetesak when the moetesak doesn't have a moetemappe (yet)
    var moetemappe = moetesak.getMoetemappe();
    if (moetemappe != null) {
      dto.setUtvalg(moetemappe.getUtvalg());
      dto.setUtvalgObjekt(
          enhetService.maybeExpand(
              moetemappe.getUtvalgObjekt(), "utvalgObjekt", paths, currentPath));
    } else {
      dto.setUtvalg(moetesak.getUtvalg());
      dto.setUtvalgObjekt(
          enhetService.maybeExpand(moetesak.getUtvalgObjekt(), "utvalgObjekt", paths, currentPath));
    }

    // Utredning
    dto.setUtredning(
        utredningService.maybeExpand(moetesak.getUtredning(), "utredning", paths, currentPath));

    // Innstilling
    dto.setInnstilling(
        moetesaksbeskrivelseService.maybeExpand(
            moetesak.getInnstilling(), "innstilling", paths, currentPath));

    // Vedtak
    dto.setVedtak(vedtakService.maybeExpand(moetesak.getVedtak(), "vedtak", paths, currentPath));

    // Dokumentbeskrivelse
    dto.setDokumentbeskrivelse(
        dokumentbeskrivelseService.maybeExpand(
            moetesak.getDokumentbeskrivelse(), "dokumentbeskrivelse", paths, currentPath));

    // Moetemappe
    dto.setMoetemappe(
        moetemappeService.maybeExpand(moetesak.getMoetemappe(), "moetemappe", paths, currentPath));

    return dto;
  }

  @Override
  public BaseES toLegacyES(Moetesak moetesak) {
    return toLegacyES(moetesak, new MoetesakES());
  }

  @Override
  public BaseES toLegacyES(Moetesak moetesak, BaseES es) {
    super.toLegacyES(moetesak, es);

    if (es instanceof MoetesakES moetesakES) {
      moetesakES.setSorteringstype("politisk sak");

      if (moetesak.getMoetesakssekvensnummer() != null) {
        moetesakES.setMøtesakssekvensnummer(moetesak.getMoetesakssekvensnummer().toString());
      }

      // accessibleAfter should be max(moetesak, moetemappe)
      var moetemappe = moetesak.getMoetemappe();
      if (moetemappe != null && moetemappe.getAccessibleAfter() != null) {
        var moetemappeAccessibleAfter = moetemappe.getAccessibleAfter();
        var moetesakAccessibleAfter = moetesak.getAccessibleAfter();
        if (moetesakAccessibleAfter == null
            || moetemappeAccessibleAfter.isAfter(moetesakAccessibleAfter)) {
          es.setAccessibleAfter(TimeConverter.instantToTimestamp(moetemappeAccessibleAfter));
        }
      }

      // KommerTilBehandling
      if (moetemappe == null || moetemappe.getMoetedato() == null) {
        // KommerTilBehandlingMøtesaksregistrering for legacy support
        moetesakES.setType(List.of("KommerTilBehandlingMøtesaksregistrering", "Moetesak"));
        moetesakES.setStandardDato(TimeConverter.generateStandardDato(moetesak.getPublisertDato()));
        moetesakES.setUtvalg(moetesak.getUtvalg());

        // Regular møtesak
      } else {
        moetesakES.setUtvalg(moetemappe.getUtvalg());
        // Møtesaksregistrering for legacy support
        moetesakES.setType(List.of("Møtesaksregistrering", "Moetesak"));
        moetesakES.setMoetedato(moetemappe.getMoetedato().toString());

        var parentES =
            (MoetemappeWithoutChildrenES)
                moetemappeService.toLegacyES(moetemappe, new MoetemappeWithoutChildrenES());
        moetesakES.setParent(parentES);

        moetesakES.setStandardDato(
            TimeConverter.generateStandardDato(
                moetemappe.getMoetedato(), moetesak.getPublisertDato()));
      }

      var sakssekvensnummer =
          moetesak.getMoetesakssekvensnummer() != null
              ? String.valueOf(moetesak.getMoetesakssekvensnummer())
              : "";

      if (moetesak.getMoetesaksaar() == null) {
        moetesakES.setSaksnummer(sakssekvensnummer);
        moetesakES.setSaksnummerGenerert(List.of(sakssekvensnummer));
      } else {
        var saksaar = "" + moetesak.getMoetesaksaar();
        var saksaarShort = "" + (moetesak.getMoetesaksaar() % 100);
        moetesakES.setMøtesaksår(moetesak.getMoetesaksaar().toString());
        moetesakES.setSaksnummer(saksaar + "/" + sakssekvensnummer);
        moetesakES.setSaksnummerGenerert(
            List.of(
                saksaar + "/" + sakssekvensnummer,
                saksaarShort + "/" + sakssekvensnummer,
                sakssekvensnummer + "/" + saksaar,
                sakssekvensnummer + "/" + saksaarShort));
      }

      // ReferanseTilMoetesak TODO? Is this set in the old import?

      // Dokumentbeskrivelses
      moetesakES.setFulltext(false);
      var dokumentbeskrivelse = moetesak.getDokumentbeskrivelse();
      if (dokumentbeskrivelse != null) {
        var dokumentbeskrivelseES =
            dokumentbeskrivelse.stream()
                .map(d ->
                    (DokumentbeskrivelseES)
                        dokumentbeskrivelseService.toLegacyES(d, new DokumentbeskrivelseES()))
                .toList();
        moetesakES.setDokumentbeskrivelse(dokumentbeskrivelseES);
        for (var dokument : dokumentbeskrivelseES) {
          // A dokumentobjekt must have a link to a fulltext file, so we can safely mark the
          // moetesak if at least one dokumentobjekt is present.
          if (dokument.getDokumentobjekt() != null && !dokument.getDokumentobjekt().isEmpty()) {
            moetesakES.setFulltext(true);
          }
        }
      } else {
        moetesakES.setDokumentbeskrivelse(List.of());
      }
    }

    return es;
  }

  // Dokumentbeskrivelse
  public PaginatedList<DokumentbeskrivelseDTO> listDokumentbeskrivelse(
      String moetesakId, ListByMoetesakParameters query) throws EInnsynException {
    query.setMoetesakId(moetesakId);
    return dokumentbeskrivelseService.list(query);
  }

  /**
   * Add a new dokumentbeskrivelse, or relate an existing one.
   *
   * @param moetesakId the ID of the moetesak
   * @param dokumentbeskrivelseField the dokumentbeskrivelse to add
   * @return the added dokumentbeskrivelse DTO
   * @throws EInnsynException if an error occurs
   */
  @Transactional(rollbackFor = Exception.class)
  @RetryOnWriteConflict
  public DokumentbeskrivelseDTO addDokumentbeskrivelse(
      String moetesakId, ExpandableField<DokumentbeskrivelseDTO> dokumentbeskrivelseField)
      throws EInnsynException {

    var moetesak = moetesakService.findForUpdateOrThrow(moetesakId);
    var dokumentbeskrivelse = dokumentbeskrivelseService.findOrCreate(dokumentbeskrivelseField);
    moetesak.addDokumentbeskrivelse(dokumentbeskrivelse);
    moetesakService.scheduleIndex(moetesakId, -1);

    var expandPaths =
        ExpandPathResolver.resolve(dokumentbeskrivelseField.getExpandedObject()).stream().toList();
    var query = new GetParameters();
    query.setExpand(expandPaths);

    return dokumentbeskrivelseService.get(dokumentbeskrivelse.getId(), query);
  }

  /**
   * Unrelates a Dokumentbeskrivelse from a Moetesak. The Dokumentbeskrivelse is deleted if it is
   * orphaned after the unrelate.
   *
   * @param moetesakId The moetesak ID
   * @param dokumentbeskrivelseId The dokumentbeskrivelse ID
   * @return The DokumentbeskrivelseDTO object
   */
  @Transactional(rollbackFor = Exception.class)
  @RetryOnWriteConflict
  public DokumentbeskrivelseDTO deleteDokumentbeskrivelse(
      String moetesakId, String dokumentbeskrivelseId) throws EInnsynException {
    var moetesak = moetesakService.findForUpdateOrThrow(moetesakId);
    var dokumentbeskrivelse =
        dokumentbeskrivelseService.findForUpdateOrThrow(dokumentbeskrivelseId);
    var dokumentbeskrivelseList = moetesak.getDokumentbeskrivelse();
    if (dokumentbeskrivelseList != null) {
      dokumentbeskrivelseList.removeIf(dokbesk -> dokbesk.getId().equals(dokumentbeskrivelseId));
    }
    return dokumentbeskrivelseService.deleteIfOrphan(dokumentbeskrivelse);
  }

  /** Get utredning */
  public UtredningDTO getUtredning(String moetesakId, GetByMoetesakParameters query)
      throws EInnsynException {
    var moetesak = proxy.findOrThrow(moetesakId);
    var utredning = utredningRepository.findByMoetesak(moetesak);
    if (utredning == null) {
      return null;
    }
    return utredningService.get(utredning.getId());
  }

  @Transactional(rollbackFor = Exception.class)
  @RetryOnWriteConflict
  public UtredningDTO addUtredning(String moetesakId, UtredningDTO utredningDTO)
      throws EInnsynException {
    var moetesak = proxy.findForUpdateOrThrow(moetesakId);
    var utredning = utredningService.createOrThrow(utredningDTO);
    moetesak.setUtredning(utredning);
    proxy.scheduleIndex(moetesakId, -1);
    return utredningService.get(utredning.getId());
  }

  @Transactional
  public VedtakDTO getVedtak(String moetesakId, GetByMoetesakParameters query)
      throws EInnsynException {
    var moetesak = proxy.findOrThrow(moetesakId);
    var vedtak = vedtakRepository.findByMoetesak(moetesak);
    if (vedtak == null) {
      return null;
    }
    return vedtakService.get(vedtak.getId());
  }

  @Transactional(rollbackFor = Exception.class)
  @RetryOnWriteConflict
  public VedtakDTO addVedtak(String moetesakId, VedtakDTO vedtakDTO) throws EInnsynException {
    var moetesak = proxy.findForUpdateOrThrow(moetesakId);
    var vedtak = vedtakService.createOrThrow(vedtakDTO);
    moetesak.setVedtak(vedtak);
    proxy.scheduleIndex(moetesakId, -1);
    return vedtakService.get(vedtak.getId());
  }

  @Override
  protected Paginators<Moetesak> getPaginators(ListParameters params) throws EInnsynException {
    if (params instanceof ListByMoetemappeParameters p && p.getMoetemappeId() != null) {
      var moetemappe = moetemappeService.findOrThrow(p.getMoetemappeId());
      return new Paginators<>(
          (pivot, pageRequest) -> repository.paginateAsc(moetemappe, pivot, pageRequest),
          (pivot, pageRequest) -> repository.paginateDesc(moetemappe, pivot, pageRequest));
    }
    return super.getPaginators(params);
  }

  @Override
  protected void deleteEntity(Moetesak moetesak) throws EInnsynException {
    // Delete utredning
    var utredning = moetesak.getUtredning();
    if (utredning != null) {
      moetesak.setUtredning(null);
      utredningService.delete(utredning.getId());
    }

    // Delete innstilling
    var innstilling = moetesak.getInnstilling();
    if (innstilling != null) {
      moetesak.setInnstilling(null);
      moetesaksbeskrivelseService.delete(innstilling.getId());
    }

    // Delete vedtak
    var vedtak = moetesak.getVedtak();
    if (vedtak != null) {
      moetesak.setVedtak(null);
      vedtakService.delete(vedtak.getId());
    }

    // Delete all dokumentbeskrivelses
    var dokumentbeskrivelseList = moetesak.getDokumentbeskrivelse();
    if (dokumentbeskrivelseList != null) {
      moetesak.setDokumentbeskrivelse(null);
      for (var dokumentbeskrivelse : dokumentbeskrivelseList) {
        dokumentbeskrivelseService.deleteIfOrphan(dokumentbeskrivelse);
      }
    }

    // Delete all Matrikkelnummer
    var matrikkelnummerList = moetesak.getMatrikkelnummer();
    if (matrikkelnummerList != null) {
      moetesak.setMatrikkelnummer(null);
      for (var matrikkelnummer : matrikkelnummerList) {
        matrikkelnummerService.delete(matrikkelnummer.getId());
      }
    }

    super.deleteEntity(moetesak);
  }

  public PaginatedList<MatrikkelnummerDTO> listMatrikkelnummer(
      String moetesakId, ListByMoetesakParameters query) throws EInnsynException {
    query.setMoetesakId(moetesakId);
    return matrikkelnummerService.list(query);
  }

  @Transactional(rollbackFor = Exception.class)
  @RetryOnWriteConflict
  public MatrikkelnummerDTO addMatrikkelnummer(String moetesakId, MatrikkelnummerDTO dto)
      throws EInnsynException {
    proxy.authorizeDelete(moetesakId);
    dto.setMoetesak(new ExpandableField<>(moetesakId));
    var entity = matrikkelnummerService.findOrCreate(new ExpandableField<>(dto));
    proxy.scheduleIndex(moetesakId, -1);
    return matrikkelnummerService.get(entity.getId());
  }
}
