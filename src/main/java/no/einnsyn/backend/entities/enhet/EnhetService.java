package no.einnsyn.backend.entities.enhet;

import jakarta.annotation.Nullable;
import jakarta.mail.MessagingException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import no.einnsyn.backend.common.exceptions.models.AuthorizationException;
import no.einnsyn.backend.common.exceptions.models.BadRequestException;
import no.einnsyn.backend.common.exceptions.models.EInnsynException;
import no.einnsyn.backend.common.exceptions.models.InternalServerErrorException;
import no.einnsyn.backend.common.exceptions.models.NotFoundException;
import no.einnsyn.backend.common.expandablefield.ExpandableField;
import no.einnsyn.backend.common.hasslug.HasSlugService;
import no.einnsyn.backend.common.paginators.Paginators;
import no.einnsyn.backend.common.queryparameters.models.ListParameters;
import no.einnsyn.backend.common.responses.models.PaginatedList;
import no.einnsyn.backend.entities.apikey.ApiKeyRepository;
import no.einnsyn.backend.entities.apikey.models.ApiKeyDTO;
import no.einnsyn.backend.entities.arkiv.models.ArkivDTO;
import no.einnsyn.backend.entities.base.BaseService;
import no.einnsyn.backend.entities.base.UniqueFieldMatch;
import no.einnsyn.backend.entities.base.models.BaseDTO;
import no.einnsyn.backend.entities.enhet.models.Enhet;
import no.einnsyn.backend.entities.enhet.models.EnhetDTO;
import no.einnsyn.backend.entities.enhet.models.EnhetFilterParameters;
import no.einnsyn.backend.entities.enhet.models.ListByEnhetParameters;
import no.einnsyn.backend.entities.enhetlink.EnhetLinkRepository;
import no.einnsyn.backend.entities.enhetlink.models.EnhetLinkDTO;
import no.einnsyn.backend.entities.enhetlink.models.ListByEnhetLinkParameters;
import no.einnsyn.backend.entities.innsynskrav.InnsynskravRepository;
import no.einnsyn.backend.entities.innsynskrav.models.InnsynskravDTO;
import no.einnsyn.backend.entities.moetemappe.MoetemappeRepository;
import no.einnsyn.backend.entities.moetesak.MoetesakRepository;
import no.einnsyn.backend.entities.saksmappe.SaksmappeRepository;
import no.einnsyn.backend.utils.IRIMatcher;
import no.einnsyn.backend.utils.id.IdValidator;
import no.einnsyn.backend.utils.mail.MailSenderService;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

@Service
@Slf4j
public class EnhetService extends BaseService<Enhet, EnhetDTO>
    implements HasSlugService<Enhet, EnhetService> {

  @Getter(onMethod_ = @Override)
  private final EnhetRepository repository;

  @SuppressWarnings("java:S6813")
  @Getter(onMethod_ = @Override)
  @Lazy
  @Autowired
  private EnhetService proxy;

  private final InnsynskravRepository innsynskravRepository;
  private final SaksmappeRepository saksmappeRepository;
  private final MoetemappeRepository moetemappeRepository;
  private final MoetesakRepository moetesakRepository;
  private final ApiKeyRepository apiKeyRepository;
  private final EnhetLinkRepository enhetLinkRepository;
  private final MailSenderService mailSender;
  // Not final so tests can flip them on the live bean instead of paying for a context per value
  private boolean ansattportenAllowSelfRegistration;
  private boolean ansattportenAutoVerifySelfRegistration;
  private final String emailFrom;
  private final String verificationNotificationEmail;

  EnhetService(
      EnhetRepository repository,
      InnsynskravRepository innsynskravRepository,
      SaksmappeRepository saksmappeRepository,
      MoetemappeRepository moetemappeRepository,
      MoetesakRepository moetesakRepository,
      ApiKeyRepository apiKeyRepository,
      EnhetLinkRepository enhetLinkRepository,
      MailSenderService mailSender,
      @Value("${application.ansattporten.allowSelfRegistration:true}")
          boolean ansattportenAllowSelfRegistration,
      @Value("${application.ansattporten.autoVerifySelfRegistration:false}")
          boolean ansattportenAutoVerifySelfRegistration,
      @Value("${application.email.from}") String emailFrom,
      @Value("${application.enhet.verificationNotificationEmail:}")
          String verificationNotificationEmail) {
    this.repository = repository;
    this.innsynskravRepository = innsynskravRepository;
    this.saksmappeRepository = saksmappeRepository;
    this.moetemappeRepository = moetemappeRepository;
    this.moetesakRepository = moetesakRepository;
    this.apiKeyRepository = apiKeyRepository;
    this.enhetLinkRepository = enhetLinkRepository;
    this.mailSender = mailSender;
    this.ansattportenAllowSelfRegistration = ansattportenAllowSelfRegistration;
    this.ansattportenAutoVerifySelfRegistration = ansattportenAutoVerifySelfRegistration;
    this.emailFrom = emailFrom;
    this.verificationNotificationEmail = verificationNotificationEmail;
  }

  @Override
  public Enhet newObject() {
    return new Enhet();
  }

  @Override
  public EnhetDTO newDTO() {
    return new EnhetDTO();
  }

  /**
   * Extend find to also look up by orgnummer.
   *
   * @param id the id to lookup
   * @return the object
   */
  @Override
  @Transactional(readOnly = true)
  public Enhet find(String id) {
    // Try to lookup by orgnummer if it's a valid orgnummer
    if (id != null && id.matches("\\d{9}")) {
      var enhet = repository.findByOrgnummer(id);
      if (enhet != null) {
        return enhet;
      }
    }

    if (id != null && !id.startsWith(idPrefix)) {
      var enhet = repository.findBySlug(id);
      if (enhet != null) {
        return enhet;
      }
    }

    // Allow lookup by legacy IRI (e.g. for converted legacy saved searches)
    if (id != null && IRIMatcher.matches(id)) {
      var enhet = repository.findByIri(id);
      if (enhet != null) {
        return enhet;
      }
    }

    return super.find(id);
  }

  /**
   * Extend unique-field lookup to also look up by orgnummer.
   *
   * @param baseDTO the DTO to find
   * @return the object with the given orgnummer, or null if not found
   */
  @Override
  @Transactional(readOnly = true)
  public UniqueFieldMatch<Enhet> findUniqueFieldMatch(BaseDTO baseDTO) {
    if (baseDTO instanceof EnhetDTO dto && dto.getOrgnummer() != null) {
      var enhet = repository.findByOrgnummer(dto.getOrgnummer());
      if (enhet != null) {
        return new UniqueFieldMatch<>("orgnummer", enhet);
      }
    }

    return super.findUniqueFieldMatch(baseDTO);
  }

  @Override
  @SuppressWarnings({"java:S3776", "java:S6541"}) // Method is "complex" due to many fields
  protected Enhet fromDTO(EnhetDTO dto, Enhet enhet) throws EInnsynException {
    super.fromDTO(dto, enhet);

    var isAdmin = authenticationService.isAdmin();
    var wasTopNode = enhet.getId() != null && isTopNode(enhet.getId());

    if (dto.getSlug() != null) {
      enhet.setSlug(dto.getSlug());
    }

    if (dto.getNavn() != null) {
      enhet.setNavn(dto.getNavn());
    }

    if (dto.getNavnNynorsk() != null) {
      enhet.setNavnNynorsk(dto.getNavnNynorsk());
    }

    if (dto.getNavnEngelsk() != null) {
      enhet.setNavnEngelsk(dto.getNavnEngelsk());
    }

    if (dto.getNavnSami() != null) {
      enhet.setNavnSami(dto.getNavnSami());
    }

    if (dto.getAvsluttetDato() != null) {
      enhet.setAvsluttetDato(LocalDate.parse(dto.getAvsluttetDato()));
    }

    if (dto.getInnsynskravEpost() != null) {
      enhet.setInnsynskravEpost(dto.getInnsynskravEpost());
    }

    if (dto.getKontaktpunktAdresse() != null) {
      enhet.setKontaktpunktAdresse(dto.getKontaktpunktAdresse());
    }

    if (dto.getKontaktpunktEpost() != null) {
      enhet.setKontaktpunktEpost(dto.getKontaktpunktEpost());
    }

    if (dto.getKontaktpunktTelefon() != null) {
      enhet.setKontaktpunktTelefon(dto.getKontaktpunktTelefon());
    }

    if (dto.getOrgnummer() != null) {
      if (enhet.getId() != null && !isAdmin && !dto.getOrgnummer().equals(enhet.getOrgnummer())) {
        throw new AuthorizationException("orgnummer can only be changed by admins");
      }
      enhet.setOrgnummer(dto.getOrgnummer());
    }

    if (dto.getEnhetskode() != null) {
      enhet.setEnhetskode(dto.getEnhetskode());
    }

    if (dto.getEnhetstype() != null) {
      enhet.setEnhetstype(EnhetDTO.EnhetstypeEnum.fromValue(dto.getEnhetstype()));
    }

    if (dto.getSkjult() != null) {
      enhet.setSkjult(dto.getSkjult());
    }

    if (dto.getEFormidling() != null) {
      enhet.setEFormidling(dto.getEFormidling());
    }

    if (dto.getVisToppnode() != null) {
      enhet.setVisToppnode(dto.getVisToppnode());
    }

    if (dto.getTeknisk() != null) {
      enhet.setErTeknisk(dto.getTeknisk());
    }

    if (dto.getSkalKonvertereId() != null) {
      enhet.setSkalKonvertereId(dto.getSkalKonvertereId());
    }

    if (dto.getSkalMottaKvittering() != null) {
      enhet.setSkalMottaKvittering(dto.getSkalMottaKvittering());
    }

    if (dto.getOrderXmlVersjon() != null) {
      enhet.setOrderXmlVersjon(dto.getOrderXmlVersjon());
    }

    if (dto.getParent() != null) {
      var parentId = dto.getParent().getId();
      var parent = enhetService.findOrThrow(parentId);
      if (!isTopNode(parentId)) {
        authorizeUpdate(parentId, null);
      }
      if (enhet.getId() != null && proxy.isAncestorOf(enhet.getId(), parentId)) {
        throw new BadRequestException("Enhet cannot be reparented to itself or its own descendant");
      }
      enhet.setParent(parent);
    }

    if (dto.getHandteresAv() != null) {
      var handteresAv = findOrThrow(dto.getHandteresAv());
      enhet.setHandteresAv(handteresAv);
    }

    if (dto.getVerified() != null) {
      if (!isAdmin) {
        throw new AuthorizationException("verified can only be set by admins");
      }
      if (dto.getVerified()) {
        if (!enhet.isVerified()) {
          enhet.setVerifiedAt(Instant.now());
        }
      } else {
        // Admin keys belong to the parentless root, so un-verifying it would lock every admin out.
        // Runs after the parent is applied above, so a new child is not mistaken for a root.
        if (enhet.getParent() == null) {
          throw new BadRequestException("Root Enhets cannot be unverified");
        }
        enhet.setVerifiedAt(null);
      }
    } else if (enhet.getId() == null) {
      // Only orgnummer-authenticated principals (self-registration) start out unverified, and
      // even those are verified at once when auto-verification is enabled.
      var isVerified =
          authenticationService.getEnhetId() != null
              || isAdmin
              || ansattportenAutoVerifySelfRegistration;
      enhet.setVerifiedAt(isVerified ? Instant.now() : null);
    }

    // Self-registration hangs off top nodes, so only admins may create one
    if (!isAdmin && !wasTopNode && isTopNode(enhet)) {
      throw new AuthorizationException("Only admins can create top nodes");
    }

    // Persist before adding relations
    if (enhet.getId() == null) {
      enhet = repository.saveAndFlush(enhet);
    }

    // Add underenhets
    var underenhetFieldList = dto.getUnderenhet();
    if (underenhetFieldList != null) {
      for (var underenhetField : underenhetFieldList) {
        if (underenhetField.getId() != null) {
          // TODO: THIS IS A MOVE OPERATION
          // - Check that we're allowed to update old parent and new
          // - Reindex old parent and new (with children)
          throw new BadRequestException("Move not implemented");
        } else {
          var underenhetDTO = underenhetField.getExpandedObject();
          underenhetDTO.setParent(new ExpandableField<>(enhet.getId()));
          // Same rule as POST, so an unverified Enhet cannot attach children this way
          authorizeAdd(underenhetDTO);
          var underenhet = enhetService.addEntity(underenhetDTO);
          enhet.addUnderenhet(underenhet);
        }
      }
    }

    var slugBase = getSlugBase(enhet);
    enhet = proxy.setSlug(enhet, slugBase);

    return enhet;
  }

  @Override
  public String getSlugBase(Enhet enhet) {
    var parent = enhet.getParent();
    while (parent != null && parent.getEnhetstype() == EnhetDTO.EnhetstypeEnum.DUMMYENHET) {
      parent = parent.getParent();
    }
    if (parent != null) {
      return getSlugBase(parent) + "/" + enhet.getNavn();
    }
    return enhet.getNavn();
  }

  @Override
  protected EnhetDTO toDTO(Enhet enhet, EnhetDTO dto, Set<String> expandPaths, String currentPath) {
    super.toDTO(enhet, dto, expandPaths, currentPath);

    dto.setSlug(enhet.getSlug());
    dto.setNavn(enhet.getNavn());
    dto.setNavnNynorsk(enhet.getNavnNynorsk());
    dto.setNavnEngelsk(enhet.getNavnEngelsk());
    dto.setNavnSami(enhet.getNavnSami());
    if (enhet.getAvsluttetDato() != null) {
      dto.setAvsluttetDato(enhet.getAvsluttetDato().toString());
    }
    dto.setInnsynskravEpost(enhet.getInnsynskravEpost());
    dto.setKontaktpunktAdresse(enhet.getKontaktpunktAdresse());
    dto.setKontaktpunktEpost(enhet.getKontaktpunktEpost());
    dto.setKontaktpunktTelefon(enhet.getKontaktpunktTelefon());
    dto.setOrgnummer(enhet.getOrgnummer());
    dto.setEnhetskode(enhet.getEnhetskode());
    dto.setEnhetstype(enhet.getEnhetstype().toString());
    dto.setSkjult(enhet.isSkjult());
    dto.setEFormidling(enhet.isEFormidling());
    dto.setVisToppnode(enhet.isVisToppnode());
    dto.setTeknisk(enhet.isErTeknisk());
    dto.setSkalKonvertereId(enhet.isSkalKonvertereId());
    dto.setSkalMottaKvittering(enhet.isSkalMottaKvittering());
    dto.setOrderXmlVersjon(enhet.getOrderXmlVersjon());

    var isAdmin = authenticationService.isAdmin();
    if (isAdmin || isOwnEnhet(enhet)) {
      dto.setVerified(enhet.isVerified());
    }

    // Unverified underenhets exist only for admins
    var underenhet = enhet.getUnderenhet();
    if (underenhet != null && !isAdmin) {
      underenhet = underenhet.stream().filter(Enhet::isVerified).toList();
    }

    dto.setParent(maybeExpand(enhet.getParent(), "parent", expandPaths, currentPath));
    dto.setUnderenhet(maybeExpand(underenhet, "underenhet", expandPaths, currentPath));
    dto.setHandteresAv(
        maybeExpand(enhet.getHandteresAv(), "handteresAv", expandPaths, currentPath));

    if (enhet.getId() != null) {
      dto.setLinkedChild(
          enhetLinkService.maybeExpand(
              enhetLinkService.findVisibleByParent(enhet),
              "linkedChild",
              expandPaths,
              currentPath));
      dto.setLinkedParent(
          enhetLinkService.maybeExpand(
              enhetLinkService.findVisibleByChild(enhet),
              "linkedParent",
              expandPaths,
              currentPath));
    }

    return dto;
  }

  /** Whether the current principal is this Enhet, by id once verified or by orgnummer before. */
  private boolean isOwnEnhet(Enhet enhet) {
    var enhetId = authenticationService.getEnhetId();
    var orgnummer = authenticationService.getEnhetOrgnummer();
    return (enhetId != null && enhetId.equals(enhet.getId()))
        || (orgnummer != null && orgnummer.equals(enhet.getOrgnummer()));
  }

  /**
   * Unverified Enhets do not exist for anyone but admins and the principal that registered them.
   */
  private void requireVisible(String identifier) throws NotFoundException {
    var enhet = proxy.find(identifier);
    if (enhet != null
        && !enhet.isVerified()
        && !authenticationService.isAdmin()
        && !isOwnEnhet(enhet)) {
      throw new NotFoundException("No Enhet found with identifier " + identifier);
    }
  }

  @Override
  protected Enhet addEntity(EnhetDTO dto) throws EInnsynException {
    var enhet = super.addEntity(dto);
    if (!enhet.isVerified()) {
      sendVerificationNotification(enhet);
    }
    return enhet;
  }

  private void sendVerificationNotification(Enhet enhet) throws EInnsynException {
    if (!StringUtils.hasText(verificationNotificationEmail)) {
      log.warn(
          "No verification notification recipient configured, Enhet {} awaits verification",
          enhet.getId());
      return;
    }

    var context = new HashMap<String, Object>();
    context.put("navn", Objects.toString(enhet.getNavn(), ""));
    context.put("orgnummer", Objects.toString(enhet.getOrgnummer(), ""));
    context.put("enhetId", enhet.getId());
    context.put("kontaktpunktEpost", Objects.toString(enhet.getKontaktpunktEpost(), ""));
    context.put("innsynskravEpost", Objects.toString(enhet.getInnsynskravEpost(), ""));

    try {
      log.debug("Sending verification notification for Enhet {}", enhet.getId());
      mailSender.send(
          emailFrom, verificationNotificationEmail, "enhetVerificationRequest", "nn", context);
    } catch (MessagingException e) {
      throw new InternalServerErrorException("Unable to send verification notification", e);
    }
  }

  /**
   * Recursively check if an Enhet, or any of its ancestors, are hidden.
   *
   * @param enhetId The enhetId to check
   * @return True if hidden, false if not
   */
  @Transactional(readOnly = true)
  public boolean isSkjult(String enhetId) {
    return repository.isSkjult(enhetId);
  }

  /** Find hidden Enhet objects. */
  @Transactional(readOnly = true)
  public List<Enhet> findHidden() throws EInnsynException {
    return repository.findHidden();
  }

  /**
   * Search the subtree under `root` for an enhet with matching enhetskode.
   *
   * @param enhetskode The enhetskode to search for
   * @param root The root of the subtree to search
   * @return The Enhet object with matching enhetskode, or null if not found
   */
  @Transactional(readOnly = true, propagation = Propagation.MANDATORY)
  public Enhet findByEnhetskode(String enhetskode, Enhet root) {

    if (!StringUtils.hasText(enhetskode) || root == null) {
      return null;
    }

    return repository.findByEnhetskode(enhetskode, root.getId());
  }

  @Transactional(readOnly = true)
  public List<Enhet> getTransitiveEnhets(String enhetId) throws EInnsynException {
    var enhet = enhetService.findOrThrow(enhetId);
    return getProxy().getTransitiveEnhets(enhet);
  }

  /**
   * Get a "transitive" list of ancestors for an Enhet object.
   *
   * @param enhet The Enhet object to get ancestors for
   * @return A list of Enhet objects, starting with the root and ending with the given Enhet
   */
  @Transactional(readOnly = true, propagation = Propagation.MANDATORY)
  public List<Enhet> getTransitiveEnhets(Enhet enhet) {
    var transitiveList = new ArrayList<Enhet>();
    var visited = new HashSet<Enhet>();
    var parent = enhet;
    while (parent != null && !visited.contains(parent)) {
      transitiveList.add(parent);
      visited.add(parent);
      parent = parent.getParent();
    }
    return transitiveList;
  }

  /**
   * Check if an enhetId is authorized to handle a given enhet.
   *
   * @param parentId The enhetId to check
   * @param potentialChildId The enhetId to check
   */
  @Transactional(readOnly = true)
  public boolean isAncestorOf(@Nullable String parentId, @Nullable String potentialChildId) {
    if (parentId == null || potentialChildId == null) {
      return false;
    }

    // If we have another identifier (e.g. orgnummer), look up the actual id
    if (!IdValidator.isValid(potentialChildId)) {
      var potentialChild = proxy.find(potentialChildId);
      if (potentialChild == null) {
        return false;
      }
      potentialChildId = potentialChild.getId();
    }

    if (!IdValidator.isValid(parentId)) {
      return false;
    }

    return repository.isAncestorOf(parentId, potentialChildId);
  }

  /**
   * Check if an authenticated user is authorized to handle a given enhet.
   *
   * @param authenticatedId the ID of the authenticated user
   * @param enhetId the ID of the enhet to check
   * @return true if the authenticated user is authorized to handle the enhet
   */
  @Transactional(readOnly = true)
  public boolean isHandledBy(String authenticatedId, String enhetId) {
    var enhet = getProxy().find(enhetId);
    if (enhet == null) {
      return false;
    }
    var handteresAv = enhet.getHandteresAv();
    return handteresAv != null && handteresAv.getId().equals(authenticatedId);
  }

  /**
   * Delete an Enhet and all its descendants
   *
   * @param enhet The Enhet object to delete
   */
  @Override
  protected void deleteEntity(Enhet enhet) throws EInnsynException {

    // Delete links to and from this Enhet
    try (var enhetLinkIdStream = enhetLinkRepository.streamIdByEnhet(enhet)) {
      for (var enhetLinkId : enhetLinkIdStream.toList()) {
        enhetLinkService.delete(enhetLinkId);
      }
    }

    // Delete all underenhets
    var underenhetList = enhet.getUnderenhet();
    if (underenhetList != null) {
      enhet.setUnderenhet(null);
      for (var underenhet : underenhetList) {
        enhetService.delete(underenhet.getId());
      }
    }

    // Delete all Innsynskrav
    try (var innsynskravIdStream = innsynskravRepository.streamIdByEnhet(enhet)) {
      var innsynskravIdIterator = innsynskravIdStream.iterator();
      while (innsynskravIdIterator.hasNext()) {
        innsynskravService.delete(innsynskravIdIterator.next());
      }
    }

    // Delete all Saksmappe by this enhet
    try (var saksmappeIdSteram = saksmappeRepository.streamIdByAdministrativEnhetObjekt(enhet)) {
      var saksmappeIdIterator = saksmappeIdSteram.iterator();
      while (saksmappeIdIterator.hasNext()) {
        saksmappeService.delete(saksmappeIdIterator.next());
      }
    }

    // Delete all Moetemappe by this enhet
    try (var moetemappeIdStream = moetemappeRepository.streamIdByUtvalgObjekt(enhet)) {
      var moetemappeIdIterator = moetemappeIdStream.iterator();
      while (moetemappeIdIterator.hasNext()) {
        moetemappeService.delete(moetemappeIdIterator.next());
      }
    }

    // Delete all Moetesak by this enhet
    try (var moetesakIdStream = moetesakRepository.streamIdByUtvalgObjekt(enhet)) {
      var moetesakIdIterator = moetesakIdStream.iterator();
      while (moetesakIdIterator.hasNext()) {
        moetesakService.delete(moetesakIdIterator.next());
      }
    }

    // Delete all ApiKeys for this enhet
    try (var apiKeyStream = apiKeyRepository.streamIdByEnhet(enhet)) {
      var apiKeyIdIterator = apiKeyStream.iterator();
      while (apiKeyIdIterator.hasNext()) {
        apiKeyService.delete(apiKeyIdIterator.next());
      }
    }

    super.deleteEntity(enhet);
  }

  /**
   * Get a list of all enhetIds in the subtree under a given enhetId, including the given enhetId.
   *
   * @param enhetId The enhetId to get subtree for
   * @return A list of enhetIds
   */
  public List<String> getSubtreeIdList(String enhetId) {
    if (enhetId == null) {
      return List.of();
    }
    var idList = repository.getSubtreeIdList(enhetId);
    return idList;
  }

  /**
   * @param enhetId The enhetId to get underenhets for
   * @param query The query object
   * @return A list of Enhet objects
   */
  public PaginatedList<EnhetDTO> listUnderenhet(String enhetId, ListByEnhetParameters query)
      throws EInnsynException {
    query.setEnhetId(enhetId);
    return enhetService.list(query);
  }

  /**
   * @param enhetId The enhetId to add underenhets to
   * @param enhetField The EnhetDTO object to add, wrapped in an ExpandableField
   */
  public EnhetDTO addUnderenhet(String enhetId, ExpandableField<EnhetDTO> enhetField)
      throws EInnsynException {

    // If an ID is given, we're moving an existing Enhet. If not, we're creating a
    // new child.
    var dto =
        enhetField.getId() != null
            ? enhetService.get(enhetField.getId())
            : enhetField.getExpandedObject();

    dto.setParent(new ExpandableField<>(enhetId));
    return enhetService.add(dto);
  }

  public PaginatedList<ApiKeyDTO> listApiKey(String enhetId, ListByEnhetParameters query)
      throws EInnsynException {
    requireVisible(enhetId);
    query.setEnhetId(enhetId);
    return apiKeyService.list(query);
  }

  public ApiKeyDTO addApiKey(String enhetId, ApiKeyDTO dto) throws EInnsynException {
    dto.setEnhet(new ExpandableField<>(enhetId));
    return apiKeyService.add(dto);
  }

  public PaginatedList<EnhetLinkDTO> listLinkedChild(String enhetId, ListByEnhetParameters query)
      throws EInnsynException {
    requireVisible(enhetId);
    return enhetLinkService.list(toLinkParameters(enhetId, query, true));
  }

  public EnhetLinkDTO addLinkedChild(String enhetId, EnhetLinkDTO dto) throws EInnsynException {
    if (dto.getParent() != null) {
      throw new BadRequestException("parent is given by the path");
    }
    dto.setParent(new ExpandableField<>(enhetId));
    return enhetLinkService.addOrApprove(dto);
  }

  public PaginatedList<EnhetLinkDTO> listLinkedParent(String enhetId, ListByEnhetParameters query)
      throws EInnsynException {
    requireVisible(enhetId);
    return enhetLinkService.list(toLinkParameters(enhetId, query, false));
  }

  public EnhetLinkDTO addLinkedParent(String enhetId, EnhetLinkDTO dto) throws EInnsynException {
    if (dto.getChild() != null) {
      throw new BadRequestException("child is given by the path");
    }
    dto.setChild(new ExpandableField<>(enhetId));
    return enhetLinkService.addOrApprove(dto);
  }

  private static ListByEnhetLinkParameters toLinkParameters(
      String enhetId, ListByEnhetParameters query, boolean parentSide) {
    var params = new ListByEnhetLinkParameters();
    BeanUtils.copyProperties(query, params);
    params.setEnhetId(enhetId);
    params.setParentSide(parentSide);
    return params;
  }

  public PaginatedList<ArkivDTO> listArkiv(String enhetId, ListByEnhetParameters query)
      throws EInnsynException {
    requireVisible(enhetId);
    query.setEnhetId(enhetId);
    return arkivService.list(query);
  }

  public PaginatedList<InnsynskravDTO> listInnsynskrav(String enhetId, ListByEnhetParameters query)
      throws EInnsynException {
    requireVisible(enhetId);
    query.setEnhetId(enhetId);
    return innsynskravService.list(query);
  }

  @Override
  protected Paginators<Enhet> getPaginators(ListParameters params) throws EInnsynException {
    var verifiedOnly = !authenticationService.isAdmin();
    if (params instanceof ListByEnhetParameters p && p.getEnhetId() != null) {
      requireVisible(p.getEnhetId());
      var parent = enhetService.findOrThrow(p.getEnhetId());
      return new Paginators<>(
          (pivot, pageRequest) -> repository.paginateAsc(parent, verifiedOnly, pivot, pageRequest),
          (pivot, pageRequest) ->
              repository.paginateDesc(parent, verifiedOnly, pivot, pageRequest));
    }
    if (params instanceof EnhetFilterParameters p) {
      var query = StringUtils.hasText(p.getQuery()) ? p.getQuery().trim() : null;
      var orgnummerList =
          p.getOrgnummer() == null
              ? List.<String>of()
              : p.getOrgnummer().stream()
                  .filter(Objects::nonNull)
                  .map(String::trim)
                  .filter(StringUtils::hasText)
                  .toList();
      var orgnummer = orgnummerList.isEmpty() ? null : orgnummerList;
      if (query != null || orgnummer != null) {
        return new Paginators<>(
            (pivot, pageRequest) ->
                repository.paginateFilteredAsc(query, orgnummer, verifiedOnly, pivot, pageRequest),
            (pivot, pageRequest) ->
                repository.paginateFilteredDesc(
                    query, orgnummer, verifiedOnly, pivot, pageRequest));
      }
    }
    return new Paginators<>(
        (pivot, pageRequest) -> repository.paginateAllAsc(verifiedOnly, pivot, pageRequest),
        (pivot, pageRequest) -> repository.paginateAllDesc(verifiedOnly, pivot, pageRequest));
  }

  /**
   * Authorize listing of Enhet.
   *
   * @param params The query object
   */
  @Override
  protected void authorizeList(ListParameters params) {
    // Anybody can list Enhet objects
  }

  /**
   * Anybody can get verified Enhet objects, unverified ones only exist for admins and themselves.
   */
  @Override
  protected void authorizeGet(String idToGet) throws EInnsynException {
    requireVisible(idToGet);
  }

  /**
   * Authorize the add operation.
   *
   * <p>Users with an authenticated enhetId can add below their subtree. Users authenticated only
   * with an orgnummer (for example from Ansattporten before the Enhet exists) can add when
   * dto.orgnummer matches the authenticated orgnummer.
   *
   * @param dto The EnhetDTO object to add
   * @throws AuthorizationException If not authorized
   */
  @Override
  protected void authorizeAdd(EnhetDTO dto) throws EInnsynException {
    var parent = dto.getParent();
    if (parent == null) {
      throw new AuthorizationException("Parent is required");
    }

    if (hasAccessThroughAncestors(enhetService.find(parent.getId()))) {
      return;
    }

    // If enabled, users authenticated only with orgnummer can self-add matching
    // orgnummer under
    // explicitly allowed parent nodes.
    if (ansattportenAllowSelfRegistration && authenticationService.getEnhetId() == null) {
      var authenticatedOrgnummer = authenticationService.getEnhetOrgnummer();
      if (authenticatedOrgnummer != null
          && authenticatedOrgnummer.equals(dto.getOrgnummer())
          && isTopNode(parent.getId())) {
        if (dto.getUnderenhet() != null && !dto.getUnderenhet().isEmpty()) {
          throw new AuthorizationException("Underenhet cannot be added before verification");
        }
        return;
      }
    }

    throw new AuthorizationException(
        "Not authorized to add Enhet with orgnummer " + dto.getOrgnummer());
  }

  /**
   * The authorities are fixed at login, so an Enhet added earlier in this request (the parent of a
   * nested underenhet) is only covered through its ancestors.
   */
  private boolean hasAccessThroughAncestors(Enhet enhet) {
    var visited = new HashSet<Enhet>();
    while (enhet != null && visited.add(enhet)) {
      if (authenticationService.hasEnhetAccess(enhet.getId())) {
        return true;
      }
      enhet = enhet.getParent();
    }
    return false;
  }

  /**
   * Check if a given identifier is a top node.
   *
   * <p>A top node is defined as an Enhet where itself and all ancestors are DUMMYENHET.
   *
   * @param identifier The identifier to check (can be id or orgnummer)
   * @return True if the identifier is a top node, false if not
   */
  private boolean isTopNode(String identifier) {
    if (!StringUtils.hasText(identifier)) {
      return false;
    }
    return isTopNode(enhetService.find(identifier));
  }

  /** Walks the in-memory chain, so it also works for an Enhet that is not persisted yet. */
  private boolean isTopNode(Enhet enhet) {
    var visited = new HashSet<Enhet>();
    while (enhet != null) {
      if (!visited.add(enhet) || enhet.getEnhetstype() != EnhetDTO.EnhetstypeEnum.DUMMYENHET) {
        return false;
      }
      enhet = enhet.getParent();
    }
    return !visited.isEmpty();
  }

  /**
   * Authorize the update operation. Only users representing a journalenhet that owns the object can
   * update.
   *
   * @param idToUpdate The enhetId to update
   * @param dto The EnhetDTO object to update
   * @throws AuthorizationException If not authorized
   */
  @Override
  protected void authorizeUpdate(String idToUpdate, EnhetDTO dto) throws EInnsynException {
    requireVisible(idToUpdate);

    if (hasAccessThroughAncestors(enhetService.find(idToUpdate))) {
      return;
    }

    // An unverified Enhet may maintain its own info while waiting for verification
    if (isOwnEnhet(proxy.find(idToUpdate))) {
      return;
    }

    throw new AuthorizationException("Not authorized to update " + idToUpdate);
  }

  /**
   * Authorize the delete operation. Only users representing a journalenhet that owns the object can
   * delete.
   *
   * @param idToDelete The enhetId to delete
   * @throws AuthorizationException If not authorized
   */
  @Override
  protected void authorizeDelete(String idToDelete) throws EInnsynException {
    requireVisible(idToDelete);

    if (hasAccessThroughAncestors(enhetService.find(idToDelete))) {
      var enhet = proxy.find(idToDelete);
      if (enhetHasData(enhet)) {
        throw new AuthorizationException(
            "Not authorized to delete " + idToDelete + ". Enhet or underenhet still has data.");
      }
      return;
    }

    throw new AuthorizationException("Not authorized to delete " + idToDelete);
  }

  protected boolean enhetHasData(Enhet enhet) {
    if (saksmappeRepository.existsByAdministrativEnhetObjekt(enhet)
        || moetemappeRepository.existsByUtvalgObjekt(enhet)
        || moetesakRepository.existsByUtvalgObjekt(enhet)) {
      return true;
    }
    // Check underenhets
    if (enhet.getUnderenhet() != null) {
      for (Enhet underenhet : enhet.getUnderenhet()) {
        if (enhetHasData(underenhet)) {
          return true;
        }
      }
    }
    return false;
  }
}
