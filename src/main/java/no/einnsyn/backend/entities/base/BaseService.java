package no.einnsyn.backend.entities.base;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch._types.ElasticsearchException;
import com.google.gson.Gson;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PostConstruct;
import jakarta.persistence.EntityManager;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import lombok.Getter;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;
import no.einnsyn.backend.authentication.AuthenticationService;
import no.einnsyn.backend.common.exceptions.models.AuthorizationException;
import no.einnsyn.backend.common.exceptions.models.BadRequestException;
import no.einnsyn.backend.common.exceptions.models.ConflictException;
import no.einnsyn.backend.common.exceptions.models.EInnsynException;
import no.einnsyn.backend.common.exceptions.models.InternalServerErrorException;
import no.einnsyn.backend.common.exceptions.models.NotFoundException;
import no.einnsyn.backend.common.expandablefield.ExpandableField;
import no.einnsyn.backend.common.indexable.Indexable;
import no.einnsyn.backend.common.indexable.IndexableRepository;
import no.einnsyn.backend.common.paginators.Paginators;
import no.einnsyn.backend.common.queryparameters.models.GetParameters;
import no.einnsyn.backend.common.queryparameters.models.ListParameters;
import no.einnsyn.backend.common.responses.models.PaginatedList;
import no.einnsyn.backend.common.retry.RetryOnWriteConflict;
import no.einnsyn.backend.configuration.AccessibleFilterAspect;
import no.einnsyn.backend.entities.apikey.ApiKeyService;
import no.einnsyn.backend.entities.arkiv.ArkivService;
import no.einnsyn.backend.entities.arkivdel.ArkivdelService;
import no.einnsyn.backend.entities.base.models.Base;
import no.einnsyn.backend.entities.base.models.BaseDTO;
import no.einnsyn.backend.entities.base.models.BaseES;
import no.einnsyn.backend.entities.behandlingsprotokoll.BehandlingsprotokollService;
import no.einnsyn.backend.entities.bruker.BrukerService;
import no.einnsyn.backend.entities.dokumentbeskrivelse.DokumentbeskrivelseService;
import no.einnsyn.backend.entities.dokumentobjekt.DokumentobjektService;
import no.einnsyn.backend.entities.enhet.EnhetService;
import no.einnsyn.backend.entities.enhetlink.EnhetLinkService;
import no.einnsyn.backend.entities.identifikator.IdentifikatorService;
import no.einnsyn.backend.entities.innsynskrav.InnsynskravService;
import no.einnsyn.backend.entities.innsynskravbestilling.InnsynskravBestillingService;
import no.einnsyn.backend.entities.journalpost.JournalpostService;
import no.einnsyn.backend.entities.klasse.KlasseService;
import no.einnsyn.backend.entities.klassifikasjonssystem.KlassifikasjonssystemService;
import no.einnsyn.backend.entities.korrespondansepart.KorrespondansepartService;
import no.einnsyn.backend.entities.lagretsak.LagretSakService;
import no.einnsyn.backend.entities.lagretsoek.LagretSoekService;
import no.einnsyn.backend.entities.matrikkelnummer.MatrikkelnummerService;
import no.einnsyn.backend.entities.moetedeltaker.MoetedeltakerService;
import no.einnsyn.backend.entities.moetedokument.MoetedokumentService;
import no.einnsyn.backend.entities.moetemappe.MoetemappeService;
import no.einnsyn.backend.entities.moetesak.MoetesakService;
import no.einnsyn.backend.entities.moetesaksbeskrivelse.MoetesaksbeskrivelseService;
import no.einnsyn.backend.entities.saksmappe.SaksmappeService;
import no.einnsyn.backend.entities.skjerming.SkjermingService;
import no.einnsyn.backend.entities.tilbakemelding.TilbakemeldingService;
import no.einnsyn.backend.entities.utredning.UtredningService;
import no.einnsyn.backend.entities.vedtak.VedtakService;
import no.einnsyn.backend.entities.votering.VoteringService;
import no.einnsyn.backend.tasks.events.IndexEvent;
import no.einnsyn.backend.tasks.handlers.index.ElasticsearchIndexQueue;
import no.einnsyn.backend.utils.ExpandPathResolver;
import no.einnsyn.backend.utils.TimeConverter;
import no.einnsyn.backend.utils.id.IdUtils;
import org.hibernate.Hibernate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.domain.PageRequest;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * Abstract base service class providing generic functionalities for entity services. This class is
 * designed to be extended by entity service implementations, providing a common framework for
 * handling entities and their data transfer objects (DTOs).
 *
 * @param <O> the type of the entity object
 * @param <D> the type of the data transfer object (DTO)
 */
@SuppressWarnings({"java:S6813", "java:S1192", "LoggingPlaceholderCountMatchesArgumentCount"})
@Slf4j
public abstract class BaseService<O extends Base, D extends BaseDTO> {

  // This service is the base of all entity-services. Since we have a nested data model,
  // we're bound to get circular dependencies, and we need to lazy-load them. We load all entity
  // services here, so that all entities can handle each other, and we avoid having lazy-loaded
  // beans elsewhere.
  @Lazy @Autowired protected ApiKeyService apiKeyService;
  @Lazy @Autowired protected ArkivService arkivService;
  @Lazy @Autowired protected ArkivdelService arkivdelService;
  @Lazy @Autowired protected BehandlingsprotokollService behandlingsprotokollService;
  @Lazy @Autowired protected BrukerService brukerService;
  @Lazy @Autowired protected DokumentbeskrivelseService dokumentbeskrivelseService;
  @Lazy @Autowired protected DokumentobjektService dokumentobjektService;
  @Lazy @Autowired protected EnhetService enhetService;
  @Lazy @Autowired protected EnhetLinkService enhetLinkService;
  @Lazy @Autowired protected IdentifikatorService identifikatorService;
  @Lazy @Autowired protected InnsynskravBestillingService innsynskravBestillingService;
  @Lazy @Autowired protected InnsynskravService innsynskravService;
  @Lazy @Autowired protected JournalpostService journalpostService;
  @Lazy @Autowired protected KlasseService klasseService;
  @Lazy @Autowired protected KlassifikasjonssystemService klassifikasjonssystemService;
  @Lazy @Autowired protected KorrespondansepartService korrespondansepartService;
  @Lazy @Autowired protected LagretSakService lagretSakService;
  @Lazy @Autowired protected LagretSoekService lagretSoekService;
  @Lazy @Autowired protected MatrikkelnummerService matrikkelnummerService;
  @Lazy @Autowired protected MoetedeltakerService moetedeltakerService;
  @Lazy @Autowired protected MoetedokumentService moetedokumentService;
  @Lazy @Autowired protected MoetemappeService moetemappeService;
  @Lazy @Autowired protected MoetesakService moetesakService;
  @Lazy @Autowired protected MoetesaksbeskrivelseService moetesaksbeskrivelseService;
  @Lazy @Autowired protected SaksmappeService saksmappeService;
  @Lazy @Autowired protected SkjermingService skjermingService;
  @Lazy @Autowired protected TilbakemeldingService tilbakemeldingService;
  @Lazy @Autowired protected UtredningService utredningService;
  @Lazy @Autowired protected VedtakService vedtakService;
  @Lazy @Autowired protected VoteringService voteringService;
  @Lazy @Autowired protected AuthenticationService authenticationService;
  @Lazy @Autowired protected AccessibleFilterAspect accessibleFilterAspect;

  /**
   * Returns the repository used to persist and query this entity type.
   *
   * @return the repository backing this service
   */
  protected abstract BaseRepository<O> getRepository();

  /**
   * Returns the proxied service instance. Internal calls use the proxy so transaction and retry
   * annotations still apply on self-invocation.
   *
   * @return the proxied service instance
   */
  protected abstract BaseService<O, D> getProxy();

  // These beans are autowired instead of injected in the constructor, so that we don't need to
  // handle them in all subclasses' constructors.
  @Autowired protected HttpServletRequest request;
  @Autowired protected EntityManager entityManager;
  @Autowired protected ApplicationEventPublisher eventPublisher;

  @Autowired
  @Qualifier("compact")
  protected Gson gson;

  @Autowired
  @Qualifier("pretty")
  protected Gson gsonPretty;

  @Autowired private MeterRegistry meterRegistry;
  private Counter insertCounter;
  private Counter updateCounter;
  private Counter getCounter;
  private Counter deleteCounter;

  protected final Class<? extends Base> objectClass = newObject().getClass();
  protected final String objectClassName = objectClass.getSimpleName();
  protected final String idPrefix = IdUtils.getPrefix(objectClass.getSimpleName()) + "_";

  // Elasticsearch indexing
  @Getter
  @Setter
  @Value("${application.elasticsearch.index}")
  protected String elasticsearchIndex;

  @Autowired protected ElasticsearchClient esClient;
  @Autowired private ElasticsearchIndexQueue esQueue;

  /**
   * Initialize the counters in PostConstruct. We won't use a constructor in the superclass, since
   * this complicates the subclass constructors.
   */
  @PostConstruct
  void initCounters() {
    var name = objectClassName.toLowerCase();
    insertCounter = meterRegistry.counter("ein_action", "entity", name, "type", "insert");
    updateCounter = meterRegistry.counter("ein_action", "entity", name, "type", "update");
    getCounter = meterRegistry.counter("ein_action", "entity", name, "type", "get");
    deleteCounter = meterRegistry.counter("ein_action", "entity", name, "type", "delete");
  }

  /**
   * Creates a new instance of the Data Transfer Object (DTO) associated with this service. This
   * method is typically used to instantiate a DTO for data conversion or initial population.
   *
   * @return a new instance of the DTO type associated with this service
   */
  public abstract D newDTO();

  /**
   * Creates a new instance of the entity object associated with this service. This method is
   * commonly used to instantiate an entity before persisting it to the database, or before
   * populating it with data for further processing.
   *
   * @return a new instance of the entity type associated with this service
   */
  public abstract O newObject();

  /**
   * Given an unique identifier (systemId, orgnummer, id, ...), resolve the entity ID.
   *
   * @param identifier the unique identifier to resolve
   * @return the entity ID
   */
  public String resolveId(String identifier) {
    if (objectClassName.equals(IdUtils.resolveEntity(identifier))) {
      return identifier;
    }
    var object = getProxy().find(identifier);
    if (object != null) {
      return object.getId();
    }
    return null;
  }

  /**
   * Resolve a list of unique identifiers (systemId, slug, orgnummer, email, externalId, ...) to
   * entity IDs, preserving the order of the input list.
   *
   * <p>Identifiers that already are IDs of this entity type are passed through without a lookup, so
   * a list of plain IDs costs no queries. Identifiers that cannot be resolved are also passed
   * through unchanged, and will simply not match anything. Resolution never fails: callers such as
   * {@link #listEntity(ListParameters, int)} are expected to silently skip identifiers with no
   * match, the same way they skip IDs of objects the caller cannot access.
   *
   * @param identifiers the unique identifiers to resolve
   * @return the resolved entity IDs, in the order of the input list
   */
  @Transactional(readOnly = true)
  public List<String> resolveIds(List<String> identifiers) {
    var resolvedIds = new ArrayList<String>(identifiers.size());
    for (var identifier : identifiers) {
      var resolvedId = getProxy().resolveId(identifier);
      resolvedIds.add(resolvedId != null ? resolvedId : identifier);
    }
    return resolvedIds;
  }

  /**
   * Finds an entity by its unique identifier. If the ID does not start with the current entity's ID
   * prefix, it is treated as an external ID or a system ID. Subclasses may extend this method to
   * provide additional lookup logic, for instance lookup by email address.
   *
   * @param id The unique identifier of the entity
   * @return the entity object if found, or null
   */
  @Transactional(readOnly = true)
  public O find(String id) {
    if (id == null) {
      return null;
    }

    var repository = getRepository();
    // If the ID doesn't start with our prefix, it is an external ID or a system ID
    if (!id.startsWith(idPrefix)) {
      var object = repository.findByExternalId(id);
      log.trace("findByExternalId {}:{}, {}", objectClassName, id, object);
      if (object != null) {
        return object;
      }
    }

    var object = repository.findById(id).orElse(null);
    log.trace("findById {}:{}, {}", objectClassName, id, object);
    return object;
  }

  /**
   * Waits until no other transaction holds the lock for the key, and holds it until the current
   * transaction ends. Keys are shared by all services, so prefix them with what they lock.
   *
   * @param lockKey The key to lock on
   */
  public void lock(String lockKey) {
    // Without a transaction the lock is released as soon as the statement completes
    if (!TransactionSynchronizationManager.isActualTransactionActive()) {
      throw new IllegalStateException("lock() requires an active transaction");
    }
    getRepository().acquireAdvisoryLock(lockKey);
  }

  /**
   * Whether find() resolves the identifier to another object. Objects hidden from the caller count
   * too, since they are found once they become visible.
   *
   * @param object The object the identifier is for
   * @param identifier The identifier to check, ignored if null
   * @return true if the identifier belongs to another object
   */
  public boolean isIdentifierTaken(O object, String identifier) {
    return isIdentifierTaken(object, identifier, null);
  }

  /**
   * Like {@link #isIdentifierTaken(Base, String)}, except that another object with the identifier
   * in the same field is left to the unique index. Its violation is retried, and the retry finds
   * the other object, so concurrent upserts of the same object converge instead of conflicting.
   *
   * @param object The object the identifier is for
   * @param identifier The identifier to check, ignored if null
   * @param findInField Looks up the identifier in the field it is written to, or null if a match in
   *     any field counts
   * @return true if the identifier belongs to another object
   */
  public boolean isIdentifierTaken(O object, String identifier, Function<String, O> findInField) {
    if (identifier == null) {
      return false;
    }
    return accessibleFilterAspect.withoutFilters(() -> {
      // Same lock as the slug generator, so concurrent writes of a value see each other
      lock(identifier);
      var existing = getProxy().find(identifier);
      if (existing == null || existing.getId().equals(object.getId())) {
        return false;
      }
      // Compare IDs, since entities loaded earlier in the transaction can hold stale fields
      var inField = findInField == null ? null : findInField.apply(identifier);
      return inField == null || !inField.getId().equals(existing.getId());
    });
  }

  /**
   * Finds an entity based on known unique fields in a DTO.
   *
   * @param dto The DTO to look up
   * @return The matching object if found, or null if not found
   */
  @Transactional(readOnly = true)
  public O find(BaseDTO dto) {
    if (dto == null) {
      return null;
    }
    var match = getProxy().findUniqueFieldMatch(dto);
    if (match == null) {
      return null;
    }
    return match.object();
  }

  /**
   * Finds an entity based on an expandable reference. If an ID is present, it is used first. If
   * not, the expanded object is looked up by unique fields.
   *
   * @param dtoField Expandable DTO field
   * @return The matching object if found, or null if not found
   */
  @Transactional(readOnly = true)
  public O find(ExpandableField<D> dtoField) {
    if (dtoField == null) {
      return null;
    }
    return dtoField.getId() == null
        ? getProxy().find(dtoField.getExpandedObject())
        : getProxy().find(dtoField.getId());
  }

  /**
   * Wrapper for find() that throws a BadRequestException if the object is not found.
   *
   * @param identifier The identifier of the object to find
   * @return The object with the given identifier
   * @throws BadRequestException if the object is not found
   */
  @Transactional(readOnly = true)
  public O findOrThrow(String identifier) throws BadRequestException {
    return getProxy().findOrThrow(identifier, BadRequestException.class);
  }

  /**
   * Wrapper for find() that throws the given exception type if the object is not found.
   *
   * @param identifier The identifier of the object to find
   * @param exceptionClass The class of the exception to throw
   * @return The object with the given identifier
   * @throws E if the object is not found
   */
  @Transactional(readOnly = true)
  public <E extends Exception> O findOrThrow(String identifier, Class<E> exceptionClass) throws E {
    return getProxy()
        .findOrThrow(
            identifier, exceptionClass, "No " + objectClassName + " found with id " + identifier);
  }

  /**
   * Wrapper for find() that throws the given exception type, with the given message, if the object
   * is not found. Use this where the default message says too much: it names the object type and
   * echoes the identifier back to the caller.
   *
   * @param identifier The identifier of the object to find
   * @param exceptionClass The class of the exception to throw
   * @param message The message of the thrown exception
   * @return The object with the given identifier
   * @throws E if the object is not found
   */
  @Transactional(readOnly = true)
  public <E extends Exception> O findOrThrow(
      String identifier, Class<E> exceptionClass, String message) throws E {
    var obj = getProxy().find(identifier);
    if (obj == null) {
      try {
        throw exceptionClass.getDeclaredConstructor(String.class).newInstance(message);
      } catch (ReflectiveOperationException e) {
        throw new RuntimeException(
            "Failed to instantiate exception of type " + exceptionClass.getName(), e);
      }
    }
    return obj;
  }

  /**
   * Wrapper for find() that throws a BadRequestException if the object is not found.
   *
   * @param dto The DTO to look up
   * @return The matching object
   * @throws BadRequestException if the object is not found
   */
  @Transactional(readOnly = true)
  public O findOrThrow(BaseDTO dto) throws BadRequestException {
    return getProxy().findOrThrow(dto, BadRequestException.class);
  }

  /**
   * Wrapper for find() that throws the given exception type if the DTO does not match an existing
   * object.
   *
   * @param dto The DTO to look up
   * @param exceptionClass The class of the exception to throw
   * @return The matching object
   * @throws E if the object is not found
   */
  @Transactional(readOnly = true)
  public <E extends Exception> O findOrThrow(BaseDTO dto, Class<E> exceptionClass) throws E {
    var obj = getProxy().find(dto);
    if (obj == null) {
      try {
        throw exceptionClass
            .getDeclaredConstructor(String.class)
            .newInstance("No " + objectClassName + " found matching the given fields.");
      } catch (ReflectiveOperationException e) {
        throw new RuntimeException(
            "Failed to instantiate exception of type " + exceptionClass.getName(), e);
      }
    }
    return obj;
  }

  /**
   * Wrapper for find() that throws a BadRequestException if the expandable field does not point to
   * an existing object.
   *
   * @param dtoField Expandable DTO field
   * @return The matching object
   * @throws BadRequestException if the object is not found
   */
  @Transactional(readOnly = true)
  public O findOrThrow(ExpandableField<D> dtoField) throws BadRequestException {
    return getProxy().findOrThrow(dtoField, BadRequestException.class);
  }

  /**
   * Wrapper for find() that throws the given exception type if the expandable field does not point
   * to an existing object.
   *
   * @param dtoField Expandable DTO field
   * @param exceptionClass The class of the exception to throw
   * @return The matching object
   * @throws E if the object is not found
   */
  @Transactional(readOnly = true)
  public <E extends Exception> O findOrThrow(ExpandableField<D> dtoField, Class<E> exceptionClass)
      throws E {
    if (dtoField == null) {
      return getProxy().findOrThrow((String) null, exceptionClass);
    }
    return dtoField.getId() == null
        ? getProxy().findOrThrow(dtoField.getExpandedObject(), exceptionClass)
        : getProxy().findOrThrow(dtoField.getId(), exceptionClass);
  }

  /**
   * Finds an entity, authorizes updating it, then returns it.
   *
   * @param identifier The identifier of the object to update
   * @return The object with the given identifier
   * @throws EInnsynException if the caller is not authorized or the object is not found
   */
  @Transactional
  public O findForUpdateOrThrow(String identifier) throws EInnsynException {
    return getProxy().findForUpdateOrThrow(identifier, null);
  }

  /**
   * Finds an entity, authorizes updating it, then returns it.
   *
   * @param identifier The identifier of the object to update
   * @param dto Optional DTO context for authorization logic
   * @return The object with the given identifier
   * @throws EInnsynException if the caller is not authorized or the object is not found
   */
  @Transactional
  public O findForUpdateOrThrow(String identifier, D dto) throws EInnsynException {
    var obj = getProxy().findOrThrow(identifier);
    authorizeUpdate(identifier, dto);
    return obj;
  }

  /**
   * Finds an entity from a DTO, authorizes updating it, then returns it.
   *
   * @param dto The DTO used to identify the object to update
   * @return The matching object
   * @throws EInnsynException if the caller is not authorized or the object is not found
   */
  @Transactional
  public O findForUpdateOrThrow(D dto) throws EInnsynException {
    var obj = getProxy().findOrThrow(dto);
    authorizeUpdate(obj.getId(), dto);
    return obj;
  }

  /**
   * Finds an entity from an expandable reference, authorizes updating it, then returns it.
   *
   * @param dtoField Expandable DTO field
   * @return The matching object
   * @throws EInnsynException if the caller is not authorized or the object is not found
   */
  @Transactional
  public O findForUpdateOrThrow(ExpandableField<D> dtoField) throws EInnsynException {
    if (dtoField == null) {
      throw new BadRequestException("Cannot lookup a null value");
    }
    return dtoField.getId() == null
        ? getProxy().findForUpdateOrThrow(dtoField.getExpandedObject())
        : getProxy().findForUpdateOrThrow(dtoField.getId());
  }

  /**
   * Takes an expandable field, inserts the object if it's a new object, or returns the existing
   * object if it's an existing object. This is a helper method for the fromDTO method, to handle
   * nested objects.
   *
   * @param dtoField Expandable DTO field
   * @return the created or existing entity
   */
  @Transactional(propagation = Propagation.MANDATORY)
  public O findOrCreate(ExpandableField<D> dtoField) throws EInnsynException {
    var id = dtoField.getId();
    var dto = dtoField.getExpandedObject();

    if (log.isTraceEnabled()) {
      log.atTrace()
          .setMessage("findOrCreate {}")
          .addArgument(id == null ? objectClassName : objectClassName + ":" + id)
          .addKeyValue("payload", gson.toJson(dtoField))
          .log();
    }

    var obj = getProxy().find(dtoField);

    if (obj != null) {
      authorizeUpdate(obj.getId(), dto);

      // Update the object with the new DTO
      if (dto != null) {
        obj = updateEntity(obj, dto);
      }

      return obj;
    }

    return addEntity(dto);
  }

  /**
   * Takes an expandable field, inserts the object if it's a new object, throws if not. This is a
   * helper method for the fromDTO method, to handle nested objects.
   *
   * @param dtoField Expandable DTO field
   * @return the created entity
   * @throws EInnsynException if creation fails or the field refers to an existing object
   */
  @Transactional(propagation = Propagation.MANDATORY)
  public O createOrThrow(ExpandableField<D> dtoField) throws EInnsynException {
    if (dtoField.getId() != null) {
      throw new BadRequestException("Cannot create an object with an ID set: " + dtoField.getId());
    }

    return getProxy().createOrThrow(dtoField.getExpandedObject());
  }

  /**
   * Creates a new entity from the given DTO and throws if it would conflict with an existing
   * object.
   *
   * @param dto The DTO to create from
   * @return the created entity
   * @throws EInnsynException if creation fails or a conflicting object already exists
   */
  @Transactional(propagation = Propagation.MANDATORY)
  public O createOrThrow(D dto) throws EInnsynException {
    if (dto.getId() != null) {
      throw new BadRequestException("Cannot create an object with an ID set: " + dto.getId());
    }

    // Make sure the object doesn't already exist
    var existingObjectMatch = getProxy().findUniqueFieldMatch(dto);
    if (existingObjectMatch != null) {
      var property = existingObjectMatch.field();
      var existingObject = existingObjectMatch.object();
      var cause = new Exception(gsonPretty.toJson(dto));
      throw new ConflictException(
          "A conflicting object ("
              + existingObject.getId()
              + ") already exists. Duplicate value in the field `"
              + property
              + "`.",
          cause);
    }

    return addEntity(dto);
  }

  /**
   * Look up an entity based on known unique fields in a DTO. This method is intended to be extended
   * by subclasses.
   *
   * @param dto The DTO to look up.
   * @return A record containing the matching field and object if found, or null if not found.
   */
  @Transactional(readOnly = true)
  public UniqueFieldMatch<O> findUniqueFieldMatch(BaseDTO dto) {
    var repository = getRepository();
    if (dto.getId() != null) {
      var obj = repository.findById(dto.getId()).orElse(null);
      if (obj != null) {
        return new UniqueFieldMatch<>("id", obj);
      }
    }

    if (dto.getExternalId() != null) {
      var obj = repository.findByExternalId(dto.getExternalId());
      if (obj != null) {
        return new UniqueFieldMatch<>("externalId", obj);
      }
    }

    return null;
  }

  /**
   * Retrieves a DTO representation of an object based on a unique identifier.
   *
   * @param id The unique identifier of the entity
   * @return DTO object
   * @throws EInnsynException if the entity is not found
   */
  public D get(String id) throws EInnsynException {
    return getProxy().get(id, new GetParameters());
  }

  /**
   * Retrieves a DTO representation of an object based on a unique identifier.
   *
   * @param id The unique identifier of the entity
   * @param query Query parameters controlling expansion
   * @return the DTO of the entity if found
   * @throws EInnsynException if the entity is not found
   */
  @Transactional(readOnly = true)
  public D get(String id, GetParameters query) throws EInnsynException {
    log.debug("get {}:{}", objectClassName, id);
    authorizeGet(id);

    var proxy = getProxy();
    var obj = proxy.findOrThrow(id, NotFoundException.class);

    var expandSet = expandListToSet(query.getExpand());
    var dto = proxy.toDTO(obj, expandSet);
    if (log.isDebugEnabled()) {
      log.atDebug()
          .setMessage("got {}:{}")
          .addArgument(objectClassName)
          .addArgument(id)
          .addKeyValue("payload", gson.toJson(dto))
          .log();
    }
    getCounter.increment();

    return dto;
  }

  /**
   * Adds a new entity, schedules reindexing, and returns its DTO representation.
   *
   * @param dto The DTO to add
   * @return the created entity as a DTO
   * @throws EInnsynException if authorization, validation, or persistence fails
   */
  @Transactional(rollbackFor = Exception.class)
  @RetryOnWriteConflict
  public D add(D dto) throws EInnsynException {
    authorizeAdd(dto);

    // Make sure the object doesn't already exist
    var existingObjectMatch = getProxy().findUniqueFieldMatch(dto);
    if (existingObjectMatch != null) {
      var property = existingObjectMatch.field();
      var existingObject = existingObjectMatch.object();
      var cause = new Exception(gsonPretty.toJson(dto));
      throw new ConflictException(
          "A conflicting object ("
              + existingObject.getId()
              + ") already exists. Duplicate value in the field `"
              + property
              + "`.",
          cause);
    }

    var paths = ExpandPathResolver.resolve(dto);
    var addedObj = addEntity(dto);

    scheduleIndex(addedObj.getId());
    return getProxy().toDTO(addedObj, paths);
  }

  /**
   * Updates an existing entity, schedules reindexing, and returns its DTO representation.
   *
   * @param id ID of the object to update
   * @param dto The DTO containing the updated values
   * @return the updated entity as a DTO
   * @throws EInnsynException if authorization, validation, lookup, or persistence fails
   */
  @Transactional(rollbackFor = Exception.class)
  @RetryOnWriteConflict
  public D update(String id, D dto) throws EInnsynException {
    var paths = ExpandPathResolver.resolve(dto);
    var obj = getProxy().findForUpdateOrThrow(id, dto);
    var updatedObj = updateEntity(obj, dto);

    scheduleIndex(obj.getId());
    return getProxy().toDTO(updatedObj, paths);
  }

  /**
   * Deletes an entity by ID and returns a DTO snapshot marked as deleted.
   *
   * @param id The unique identifier of the entity to delete
   * @return the DTO of the deleted entity
   * @throws EInnsynException if authorization, lookup, or deletion fails
   */
  @Transactional(rollbackFor = Exception.class)
  @RetryOnWriteConflict
  public D delete(String id) throws EInnsynException {
    authorizeDelete(id);

    var obj = getProxy().findOrThrow(id);

    // Schedule reindex before deleting, when we still have access to relations
    getProxy().scheduleIndex(obj.getId());

    // Create a DTO before it is deleted, so we can return it
    var dto = toDTO(obj);
    dto.setDeleted(true);

    deleteEntity(obj);

    return dto;
  }

  /**
   * Deletes an entity in a separate transaction.
   *
   * @param id The unique identifier of the entity to delete
   * @return the DTO of the deleted entity
   * @throws EInnsynException if authorization, lookup, or deletion fails
   */
  @Transactional(propagation = Propagation.REQUIRES_NEW)
  public D deleteInNewTransaction(String id) throws EInnsynException {
    return getProxy().delete(id);
  }

  /**
   * Creates and persists a new entity object.
   *
   * @param dto The DTO representation of the entity to create
   * @return the created entity object
   * @throws EInnsynException if DTO conversion or persistence fails
   */
  protected O addEntity(D dto) throws EInnsynException {
    var repository = getRepository();
    var jsonPayload = gson.toJson(dto);
    var startTime = System.currentTimeMillis();
    if (log.isDebugEnabled()) {
      log.atDebug()
          .setMessage("add {}")
          .addArgument(objectClassName)
          .addKeyValue("payload", jsonPayload)
          .log();
    }

    // Generate database object from JSON
    var obj = fromDTO(dto, newObject());
    if (log.isTraceEnabled()) {
      log.atTrace()
          .setMessage("addEntity saveAndFlush {}")
          .addArgument(objectClassName)
          .addKeyValue("payload", jsonPayload)
          .log();
    }
    repository.saveAndFlush(obj);

    var duration = System.currentTimeMillis() - startTime;
    log.atInfo()
        .setMessage("added {}:{}")
        .addArgument(objectClassName)
        .addArgument(obj.getId())
        .addKeyValue("payload", jsonPayload)
        .addKeyValue("duration", duration)
        .log();
    insertCounter.increment();

    return obj;
  }

  /**
   * Updates and persists an existing entity object.
   *
   * @param obj The entity object to update
   * @param dto The DTO representation of the updated values
   * @return the updated entity object
   * @throws EInnsynException if DTO conversion or persistence fails
   */
  protected O updateEntity(O obj, D dto) throws EInnsynException {
    var repository = getRepository();
    var jsonPayload = gson.toJson(dto);
    var startTime = System.currentTimeMillis();
    if (log.isDebugEnabled()) {
      log.atDebug()
          .setMessage("update {}:{}")
          .addArgument(objectClassName)
          .addArgument(obj.getId())
          .addKeyValue("payload", jsonPayload)
          .log();
    }

    // Generate database object from JSON
    obj = fromDTO(dto, obj);
    if (log.isTraceEnabled()) {
      log.atTrace()
          .setMessage("updateEntity saveAndFlush {}:{}")
          .addArgument(objectClassName)
          .addArgument(obj.getId())
          .addKeyValue("payload", jsonPayload)
          .log();
    }
    repository.saveAndFlush(obj);

    var duration = System.currentTimeMillis() - startTime;
    log.atInfo()
        .setMessage("updated {}:{}")
        .addArgument(objectClassName)
        .addArgument(obj.getId())
        .addKeyValue("payload", jsonPayload)
        .addKeyValue("duration", duration)
        .log();
    updateCounter.increment();

    return obj;
  }

  /**
   * Delete an entity object from the database.
   *
   * @param obj The entity object to be deleted
   * @throws EInnsynException if the deletion fails
   */
  protected void deleteEntity(O obj) throws EInnsynException {
    var repository = getRepository();
    var startTime = System.currentTimeMillis();
    log.debug("delete {}:{}", objectClassName, obj.getId());

    try {
      repository.delete(obj);
    } catch (Exception e) {
      throw new InternalServerErrorException(
          "Could not delete " + objectClassName + " object with id " + obj.getId(), e);
    }

    var duration = System.currentTimeMillis() - startTime;
    log.atInfo()
        .setMessage("deleted {}:{}")
        .addArgument(objectClassName)
        .addArgument(obj.getId())
        .addKeyValue("duration", duration)
        .log();
    deleteCounter.increment();
  }

  /**
   * Schedule a (re)index of a given object. The object will be indexed at the end of the current
   * request.
   *
   * @param id ID of the entity object to index
   */
  public void scheduleIndex(String id) {
    scheduleIndex(id, 0);
  }

  /**
   * Schedule a (re)index of a given object. The object will be indexed at the end of the current
   * request.
   *
   * @param id ID of the entity object to index
   * @param recurseDirection -1 for parents, 1 for children, 0 for both
   * @return true if indexing was already scheduled for this object and recurse direction, otherwise
   *     false
   */
  public boolean scheduleIndex(String id, int recurseDirection) {

    // Only access esQueue when we're in a request scope. This guard applies to any execution
    // outside of a request context, including scheduled tasks and service tests.
    if (RequestContextHolder.getRequestAttributes() == null) {
      return false;
    }

    if (esQueue.isScheduled(id, recurseDirection)) {
      return true;
    }

    if (Indexable.class.isAssignableFrom(objectClass)) {
      esQueue.add(id, recurseDirection);
    }

    return false;
  }

  /**
   * Execute a scheduled reindex of an object. This method is called by the ElasticSearchIndexQueue
   * after the object has been added to the queue.
   *
   * <p>Not transactional: the object is read in {@link #getIndexSource}, so the Elasticsearch
   * requests and the IndexEvent listeners run without holding that connection.
   *
   * @param id the ID of the object to index
   * @param timestamp the timestamp when the indexing was scheduled
   */
  public void index(String id, Instant timestamp) {
    var indexSource = getProxy().getIndexSource(id, timestamp);
    if (indexSource == null) {
      return;
    }
    var esParent = indexSource.esParent();

    // Insert / update document if the object exists
    if (indexSource.exists()) {
      // Set lastIndexed to the most recent of:
      //  - the row version we actually indexed (`_updated`), and
      //  - the scheduled timestamp for this indexing cycle.
      // This keeps stale detection race-safe while also preventing endless reindex loops when
      // accessibleAfter is greater than the last updated timestamp.
      var objectUpdated = indexSource.updated();
      var lastIndexed = indexSource.lastIndexed();
      var updatedSinceLastIndex =
          objectUpdated != null && (lastIndexed == null || objectUpdated.isAfter(lastIndexed));
      var lastIndexedTimestamp =
          objectUpdated != null && objectUpdated.isAfter(timestamp) ? objectUpdated : timestamp;
      var esDocument = indexSource.esDocument();

      // If esDocument is null, remove any existing ES document and update lastIndexed
      if (esDocument == null) {
        log.debug("Not indexing {} : {} , ES document is null", objectClassName, id);
        try {
          esClient.delete(d -> d.index(elasticsearchIndex).id(id).routing(esParent));
        } catch (Exception e) {
          // Leave lastIndexed untouched, so the next reindex run retries the removal
          log.error(
              "Could not delete {} : {} from ElasticSearch: {}",
              objectClassName,
              id,
              e.getMessage(),
              e);
          return;
        }
        var repository = getRepository();
        if (repository instanceof IndexableRepository<?> indexableRepository) {
          indexableRepository.updateLastIndexed(id, lastIndexedTimestamp);
        }
        return;
      }

      // An insert is a new document, or one that turned accessible since the last index. Judge that
      // at lastIndexedTimestamp, which the reindexer compares with, so it is only matched once.
      var mayBeInsert = lastIndexed == null;
      var accessibleAfter =
          esDocument.getAccessibleAfter() != null
              ? Instant.parse(esDocument.getAccessibleAfter())
              : null;
      if (accessibleAfter != null) {
        mayBeInsert =
            (lastIndexed == null || lastIndexed.isBefore(accessibleAfter))
                && !accessibleAfter.isAfter(lastIndexedTimestamp);
      }
      log.debug(
          "index {} : {} routing: {} lastIndexed: {}", objectClassName, id, esParent, lastIndexed);
      try {
        esClient.index(
            i -> i.index(elasticsearchIndex).id(id).document(esDocument).routing(esParent));
      } catch (Exception e) {
        // Don't throw in Async
        log.error("Could not index {} : {} to ElasticSearch", objectClassName, id, e);
        if (e instanceof ElasticsearchException elasticsearchException) {
          log.error(elasticsearchException.response().toString());
        }
        return;
      }

      // Update lastIndexed timestamp in the database
      try {
        var isInsert = false;
        var repository = getRepository();
        if (repository instanceof IndexableRepository<?> indexableRepository) {
          if (mayBeInsert) {
            // A concurrent index of the same document may have read the same lastIndexed
            var updated =
                indexableRepository.updateLastIndexedIfNewlyAccessible(
                    id, accessibleAfter, lastIndexedTimestamp);
            isInsert = updated > 0;
          }
          if (!isInsert) {
            indexableRepository.updateLastIndexed(id, lastIndexedTimestamp);
          }
        }
        eventPublisher.publishEvent(
            new IndexEvent(this, esDocument, isInsert, updatedSinceLastIndex));
        log.info(
            "indexed {} : {} routing: {} lastIndexed: {}",
            objectClassName,
            id,
            esParent,
            lastIndexedTimestamp);
      } catch (Exception e) {
        // Don't throw in Async
        log.error(
            "Could not update lastIndexed for {} : {} : {}",
            objectClassName,
            id,
            e.getMessage(),
            e);
      }
    }

    // Delete ES document if the object doesn't exist
    else {
      log.debug("delete from index {} : {}", objectClassName, id);
      try {
        esClient.delete(d -> d.index(elasticsearchIndex).id(id).routing(esParent));
        log.info("deleted {} : {} routing: {}", objectClassName, id, esParent);
      } catch (Exception e) {
        // Don't throw in Async
        log.error(
            "Could not delete "
                + objectClassName
                + ":"
                + id
                + " from ElasticSearch: "
                + e.getMessage(),
            e);
      }
    }
  }

  /** What {@link #index} reads from the database. A null esDocument removes the document. */
  public record IndexSource(
      boolean exists, BaseES esDocument, String esParent, Instant lastIndexed, Instant updated) {}

  /**
   * Read what {@link #index} needs from the database.
   *
   * @param id the ID of the object to index
   * @param timestamp the timestamp when the indexing was scheduled
   * @return null if the object has been indexed after `timestamp`
   */
  @Transactional(propagation = Propagation.REQUIRES_NEW, readOnly = true)
  public IndexSource getIndexSource(String id, Instant timestamp) {
    var proxy = getProxy();
    var object = proxy.find(id);
    var esParent = proxy.getESParent(object, id);
    if (!(object instanceof Indexable indexable)) {
      return new IndexSource(false, null, esParent, null, null);
    }

    // Do nothing if the object has been indexed after `scheduledTimestamp`
    if (indexable.getLastIndexed() != null && indexable.getLastIndexed().isAfter(timestamp)) {
      log.debug(
          "Not indexing {} : {} , it has already been indexed after {}",
          objectClassName,
          id,
          timestamp);
      return null;
    }

    return new IndexSource(
        true,
        proxy.toLegacyES(object, esParent),
        esParent,
        indexable.getLastIndexed(),
        object.getUpdated());
  }

  /**
   * Get the "parent" of an ES document, in case it is a child. By default, the document is not a
   * child and we return null.
   *
   * @param object the entity object being indexed
   * @param id object ID
   * @return ID of the parent, or null
   */
  @Transactional(readOnly = true)
  public String getESParent(O object, String id) {
    return null;
  }

  /**
   * Converts a Data Transfer Object (DTO) to its corresponding entity object (O). This method is
   * intended for reconstructing an entity from its DTO, typically used when persisting data
   * received in the form of a DTO to the database.
   *
   * @param dto the DTO to be converted to an entity
   * @param object the entity object to be populated
   * @return an entity object corresponding to the DTO
   * @throws EInnsynException if subclass conversion logic fails
   */
  @SuppressWarnings({"java:S1130"}) // Subclasses might throw EInnsynException
  protected O fromDTO(D dto, O object) throws EInnsynException {

    if (dto.getExternalId() != null) {
      object.setExternalId(dto.getExternalId());
    }
    if (dto.getAccessibleAfter() != null) {
      object.setAccessibleAfter(TimeConverter.timestampToInstant(dto.getAccessibleAfter()));
    }

    return object;
  }

  /**
   * Wrapper for toDTO with defaults for dto, paths, and currentPath.
   *
   * @param object Entity object to convert
   * @return DTO object
   */
  protected D toDTO(O object) {
    return getProxy().toDTO(object, newDTO(), new HashSet<>(), "");
  }

  /**
   * Wrapper for toDTO with defaults for dto and paths.
   *
   * @param object Entity object to convert
   * @param expandPaths Paths to expand
   * @return DTO object
   */
  protected D toDTO(O object, Set<String> expandPaths) {
    return getProxy().toDTO(object, newDTO(), expandPaths, "");
  }

  /**
   * Converts an entity object (O) to its corresponding Data Transfer Object (DTO).
   *
   * @param object the entity object to be converted
   * @param dto the target DTO object
   * @param expandPaths a set of paths indicating properties to expand
   * @param currentPath the current path in the object tree, used for nested expansions
   * @return a DTO representation of the entity
   */
  protected D toDTO(O object, D dto, Set<String> expandPaths, String currentPath) {
    log.trace(
        "toDTO {}:{}, expandPaths: {}, currentPath: '{}'",
        objectClassName,
        object.getId(),
        expandPaths,
        currentPath);

    dto.setId(object.getId());
    dto.setExternalId(object.getExternalId());

    // Only expose accessibleAfter if it's in the future
    if (object.getAccessibleAfter() != null && object.getAccessibleAfter().isAfter(Instant.now())) {
      dto.setAccessibleAfter(TimeConverter.instantToTimestamp(object.getAccessibleAfter()));
    }

    return dto;
  }

  /**
   * Wrapper that creates a BaseES object for toLegacyES()
   *
   * @param object the entity object to convert
   * @return the legacy ElasticSearch document
   */
  protected BaseES toLegacyES(O object) {
    return toLegacyES(object, new BaseES());
  }

  /**
   * Wrapper that creates a BaseES object for toLegacyES(), reusing an already resolved ES parent.
   *
   * <p>Most entities are not join children and ignore the parent, so the default implementation
   * delegates to {@link #toLegacyES(Object)}. Services whose documents are join children should
   * override this instead of resolving the parent again, since {@link #index} has already resolved
   * it and resolving can be expensive.
   *
   * @param object the entity object to convert
   * @param esParent the ES parent resolved by {@link #getESParent}, may be null
   * @return the legacy ElasticSearch document
   */
  protected BaseES toLegacyES(O object, String esParent) {
    return toLegacyES(object);
  }

  /**
   * Converts an entity object to a legacy ElasticSearch document. This format is used by the old
   * API and front-end, and should likely be replaced by an extended version of the DTO model in the
   * future.
   *
   * @param object the entity object to convert
   * @param es the BaseES object to populate
   * @return the populated legacy ElasticSearch document
   */
  protected BaseES toLegacyES(O object, BaseES es) {
    es.setId(object.getId());
    es.setExternalId(object.getExternalId());
    es.setType(List.of(object.getClass().getSimpleName()));
    es.setCreated(TimeConverter.instantToTimestamp(object.getCreated()));
    es.setUpdated(TimeConverter.instantToTimestamp(object.getUpdated()));
    if (object.getAccessibleAfter() != null) {
      es.setAccessibleAfter(TimeConverter.instantToTimestamp(object.getAccessibleAfter()));
    }
    return es;
  }

  /**
   * Retrieves a paginated list of DTOs based on the provided query parameters.
   *
   * <p>When using {@code endingBefore}, the result list is reversed after fetching because the
   * database query must run in the opposite direction from the pivot.
   *
   * @param params The query parameters for filtering and pagination
   * @return a paginated list containing DTOs that match the query criteria
   * @throws EInnsynException if authorization or query preparation fails
   */
  @Transactional(readOnly = true)
  @SuppressWarnings("java:S3776") // Allow complexity of 19
  public PaginatedList<D> list(ListParameters params) throws EInnsynException {
    if (log.isDebugEnabled()) {
      log.atDebug()
          .setMessage("list {}")
          .addArgument(objectClassName)
          .addKeyValue("payload", gson.toJson(params))
          .log();
    }

    authorizeList(params);

    var response = new PaginatedList<D>();
    var startingAfter = params.getStartingAfter();
    var endingBefore = params.getEndingBefore();
    var limit = params.getLimit();
    var hasNext = false;
    var hasPrevious = false;
    var uri = request.getRequestURI();
    var queryString = request.getQueryString();
    var uriBuilder = UriComponentsBuilder.fromUriString(uri).query(queryString);

    // Ask for 2 more, so we can check if there is a next / previous page
    var responseList = listEntity(params, limit + 2);
    if (responseList.isEmpty()) {
      return response;
    }

    if (params.getIds() != null || params.getExternalIds() != null) {
      // If we have a list of IDs, we don't need to check for next / previous
      hasNext = false;
      hasPrevious = false;
      startingAfter = null;
      endingBefore = null;
      limit = 0;
      if (params.getIds() != null) {
        limit += params.getIds().size();
      }
      if (params.getExternalIds() != null) {
        limit += params.getExternalIds().size();
      }
    }

    // If starting after, remove the first item if it's the same as the startingAfter value
    if (startingAfter != null) {
      var firstItem = responseList.getFirst();
      if (firstItem.getId().equals(startingAfter)) {
        hasPrevious = true;
        responseList = responseList.subList(1, responseList.size());
      }

      // If there are more items, remove remaining items and set "nextId"
      if (responseList.size() > limit) {
        hasNext = true;
        responseList = responseList.subList(0, limit);
      }
    }

    // If ending before, remove the first item if it's the same as the endingBefore value
    else if (endingBefore != null) {
      var lastItem = responseList.getLast();
      if (lastItem.getId().equals(endingBefore)) {
        hasNext = true;
        responseList = responseList.subList(0, responseList.size() - 1);
      }

      if (responseList.size() > limit) {
        hasPrevious = true;
        responseList = responseList.subList(responseList.size() - limit, responseList.size());
      }
    }

    // If we don't have startingAfter or endingBefore, we're at the beginning of the list, but we
    // might have more items
    else if (responseList.size() > limit) {
      hasNext = true;
      responseList = responseList.subList(0, limit);
    }

    if (hasNext) {
      var nextId = responseList.isEmpty() ? "" : responseList.getLast().getId();
      uriBuilder.replaceQueryParam("endingBefore");
      uriBuilder.replaceQueryParam("startingAfter", nextId);
      response.setNext(uriBuilder.build().toString());
    }
    if (hasPrevious) {
      var prevId = responseList.isEmpty() ? "" : responseList.getFirst().getId();
      uriBuilder.replaceQueryParam("startingAfter");
      uriBuilder.replaceQueryParam("endingBefore", prevId);
      response.setPrevious(uriBuilder.build().toString());
    }

    // Convert to DTO
    var expandPaths = expandListToSet(params.getExpand());
    var responseDtoList = new ArrayList<D>();
    for (var responseObject : responseList) {
      responseDtoList.add(toDTO(responseObject, expandPaths));
    }

    response.setItems(responseDtoList);

    return response;
  }

  /**
   * This method can be overridden by subclasses, to add custom logic for pagination, i.e. filtering
   * by parent. The {@link Paginators} object keeps one function for getting a page in ascending
   * order, and one for descending order.
   *
   * @param params The query parameters for pagination
   * @return a Paginators object
   * @throws EInnsynException if subclass pagination setup fails
   */
  protected Paginators<O> getPaginators(ListParameters params) throws EInnsynException {
    var repository = getRepository();
    var startingAfter = params.getStartingAfter();
    var endingBefore = params.getEndingBefore();

    if ((startingAfter != null && !startingAfter.isEmpty())
        || (endingBefore != null) && !endingBefore.isEmpty()) {
      return new Paginators<>(
          repository::findByIdGreaterThanEqualOrderByIdAsc,
          repository::findByIdLessThanEqualOrderByIdDesc);
    }
    return new Paginators<>(
        (pivot, pageRequest) -> repository.findAllByOrderByIdAsc(pageRequest),
        (pivot, pageRequest) -> repository.findAllByOrderByIdDesc(pageRequest));
  }

  /**
   * Retrieves entity objects for a paginated request.
   *
   * <p>The method fetches enough rows for {@link #list(ListParameters)} to determine whether there
   * are more pages available.
   *
   * <p>The {@code ids} parameter accepts any unique identifier accepted by {@link #find(String)},
   * not only entity IDs, see {@link #resolveIds(List)}.
   *
   * @param params The query parameters for pagination
   * @param limit The maximum number of entities to fetch
   * @return a list of matching entities
   * @throws EInnsynException if pagination setup fails
   */
  protected List<O> listEntity(ListParameters params, int limit) throws EInnsynException {
    var pageRequest = PageRequest.of(0, limit);
    var startingAfter = params.getStartingAfter();
    var endingBefore = params.getEndingBefore();
    var sortOrder = params.getSortOrder();
    var hasStartingAfter = startingAfter != null;
    var hasEndingBefore = endingBefore != null;
    var ascending = "asc".equals(sortOrder);
    var pivot = hasStartingAfter ? startingAfter : endingBefore;
    var paginators = getPaginators(params);

    var ids = params.getIds();
    if (ids != null) {
      var resolvedIds = getProxy().resolveIds(ids);
      var entityList = getRepository().findByIdIn(resolvedIds);
      entityList.removeIf(entity -> !isAuthorizedToGet(entity.getId()));
      Collections.sort(
          entityList, Comparator.comparingInt(entity -> resolvedIds.indexOf(entity.getId())));
      return entityList;
    }

    var externalIds = params.getExternalIds();
    if (externalIds != null) {
      var entityList = getRepository().findByExternalIdIn(externalIds);
      entityList.removeIf(entity -> !isAuthorizedToGet(entity.getId()));
      Collections.sort(
          entityList,
          Comparator.comparingInt(entity -> externalIds.indexOf(entity.getExternalId())));
      return entityList;
    }

    // If startingAfter / endingBefore is given but an empty string, it should match anything from
    // the beginning / the end of the list
    if (pivot != null && pivot.isEmpty()) {
      pivot = null;
    }

    // The DB will always return the earliest possible matches, so when using endingBefore we need
    // to reverse the query, get the results immediately after the pivot, and then reverse the list.
    if (hasEndingBefore) {
      var page =
          ascending
              ? paginators.getDesc(pivot, pageRequest)
              : paginators.getAsc(pivot, pageRequest);
      return page.getContent().reversed();
    }

    var page =
        ascending ? paginators.getAsc(pivot, pageRequest) : paginators.getDesc(pivot, pageRequest);
    return page.getContent();
  }

  /**
   * Optionally expands an entity with the given property name and expand paths. If the property is
   * within the expand paths, a full DTO is provided; otherwise, only the ID is returned.
   *
   * @param obj The entity object to expand
   * @param propertyName The property name to check for expansion
   * @param expandPaths A set of paths indicating properties to expand
   * @param currentPath The current path in the object tree, used for nested expansions
   * @return an ExpandableField containing either a full DTO or just the ID
   */
  public ExpandableField<D> maybeExpand(
      O obj, String propertyName, Set<String> expandPaths, String currentPath) {
    if (obj == null) {
      return null;
    }
    var updatedPath = ExpandPathResolver.getPath(currentPath, propertyName);
    var shouldExpand = expandPaths != null && expandPaths.contains(updatedPath);
    log.trace("maybeExpand {}:{}, {}", objectClassName, obj.getId(), shouldExpand);
    // A lazy reference may point to an object hidden from the caller, which can't be loaded
    if (shouldExpand
        && !Hibernate.isInitialized(obj)
        && getRepository().findById(obj.getId()).isEmpty()) {
      return new ExpandableField<>(obj.getId());
    }
    var expandedObject = shouldExpand ? toDTO(obj, newDTO(), expandPaths, updatedPath) : null;
    return new ExpandableField<>(obj.getId(), expandedObject);
  }

  /**
   * Variant of {@link #maybeExpand(Base, String, Set, String)} for relations to private objects.
   * Being allowed to get the object under conversion does not imply being allowed to get the
   * related object, so it is only expanded if the current caller could also get it directly.
   * Otherwise only the ID is returned.
   *
   * @param obj The entity object to expand
   * @param propertyName The property name to check for expansion
   * @param expandPaths A set of paths indicating properties to expand
   * @param currentPath The current path in the object tree, used for nested expansions
   * @return an ExpandableField containing either a full DTO or just the ID
   */
  public ExpandableField<D> maybeExpandAuthorized(
      O obj, String propertyName, Set<String> expandPaths, String currentPath) {
    if (obj != null
        && expandPaths != null
        && expandPaths.contains(ExpandPathResolver.getPath(currentPath, propertyName))
        && !isAuthorizedToGet(obj.getId())) {
      return new ExpandableField<>(obj.getId());
    }
    return maybeExpand(obj, propertyName, expandPaths, currentPath);
  }

  /**
   * Wrapper around maybeExpand for collections. This method will expand all objects in the
   * collection, and return a list of ExpandableFields.
   *
   * @param objList The collection of entity objects to expand
   * @param propertyName The property name to check for expansion
   * @param expandPaths A set of paths indicating properties to expand
   * @param currentPath The current path in the object tree, used for nested expansions
   * @return a list of ExpandableFields containing either full DTOs or just the IDs
   */
  public List<ExpandableField<D>> maybeExpand(
      Collection<O> objList, String propertyName, Set<String> expandPaths, String currentPath) {
    if (objList == null) {
      return List.of();
    }
    return objList.stream()
        .map(obj -> maybeExpand(obj, propertyName, expandPaths, currentPath))
        .toList();
  }

  /**
   * Converts a list of expand strings to a set. For entries that contain a dot, the method will
   * also add the parent path to the set, so you don't need to add all levels of expansion.
   *
   * <p>Example:
   *
   * <p>Input: ["journalpost.journalenhet"]
   *
   * <p>Output: ["journalpost", "journalpost.journalenhet"]
   *
   * @param list The list of expand strings
   * @return a set of expand paths
   */
  public Set<String> expandListToSet(List<String> list) {
    if (list == null || list.isEmpty()) {
      return new HashSet<>();
    }
    var set = new HashSet<>(list);
    for (var item : list) {
      var dotIndex = item.indexOf('.');
      while (dotIndex >= 0) {
        set.add(item.substring(0, dotIndex));
        dotIndex = item.indexOf('.', dotIndex + 1);
      }
    }
    return set;
  }

  /**
   * Authorization hook for list operations. Subclasses override this to allow or deny listing.
   *
   * @param params The list parameters for the request
   * @throws EInnsynException if the caller is not authorized
   */
  protected void authorizeList(ListParameters params) throws EInnsynException {
    throw new AuthorizationException("Not authorized to list " + objectClassName);
  }

  /**
   * Authorization hook for get operations.
   *
   * @param id The ID of the object to retrieve
   * @throws EInnsynException if the caller is not authorized
   */
  protected void authorizeGet(String id) throws EInnsynException {
    throw new AuthorizationException("Not authorized to get " + objectClassName + " with id " + id);
  }

  /**
   * Checks whether the current caller may get the given object, using the same rules as {@link
   * #authorizeGet(String)}. Use this where objects are reached without going through the scoped
   * paginators, so that callers only ever see what they could fetch directly.
   *
   * <p>A denied authorization or a hidden object is the expected "no". Any other checked failure
   * from the authorization hook is a bug in that hook, so it is logged and treated as a denial:
   * failing closed keeps the response valid while keeping the fault visible.
   *
   * @param id The ID of the object to check
   * @return true if the caller is authorized to get the object
   */
  public boolean isAuthorizedToGet(String id) {
    try {
      authorizeGet(id);
      return true;
    } catch (AuthorizationException | NotFoundException e) {
      return false;
    } catch (EInnsynException e) {
      log.error(
          "Unexpected {} authorizing get of {}:{}, denying access",
          e.getClass().getSimpleName(),
          objectClassName,
          id,
          e);
      return false;
    }
  }

  /**
   * Authorization hook for add operations.
   *
   * @param dto The DTO to add
   * @throws EInnsynException if the caller is not authorized
   */
  protected void authorizeAdd(D dto) throws EInnsynException {
    throw new AuthorizationException("Not authorized to add " + objectClassName);
  }

  /**
   * Authorization hook for update operations.
   *
   * @param id The ID of the object to update
   * @param dto The incoming DTO with updated values
   * @throws EInnsynException if the caller is not authorized
   */
  protected void authorizeUpdate(String id, D dto) throws EInnsynException {
    throw new AuthorizationException(
        "Not authorized to update " + objectClassName + " with id " + id);
  }

  /**
   * Authorization hook for delete operations.
   *
   * @param id The ID of the object to delete
   * @throws EInnsynException if the caller is not authorized
   */
  protected void authorizeDelete(String id) throws EInnsynException {
    throw new AuthorizationException(
        "Not authorized to delete " + objectClassName + " with id " + id);
  }
}
