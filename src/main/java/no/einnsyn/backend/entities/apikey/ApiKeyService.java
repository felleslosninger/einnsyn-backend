package no.einnsyn.backend.entities.apikey;

import java.util.Set;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import no.einnsyn.backend.common.exceptions.models.AuthorizationException;
import no.einnsyn.backend.common.exceptions.models.BadRequestException;
import no.einnsyn.backend.common.exceptions.models.EInnsynException;
import no.einnsyn.backend.common.exceptions.models.NotFoundException;
import no.einnsyn.backend.common.paginators.Paginators;
import no.einnsyn.backend.common.queryparameters.models.ListParameters;
import no.einnsyn.backend.entities.apikey.models.ApiKey;
import no.einnsyn.backend.entities.apikey.models.ApiKeyDTO;
import no.einnsyn.backend.entities.base.BaseService;
import no.einnsyn.backend.entities.enhet.models.ListByEnhetParameters;
import no.einnsyn.backend.utils.HashUtils;
import no.einnsyn.backend.utils.TimeConverter;
import no.einnsyn.backend.utils.id.IdGenerator;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Slf4j
public class ApiKeyService extends BaseService<ApiKey, ApiKeyDTO> {

  public static final String SECRET_PREFIX = "secret";

  // High volume keys can be handled differently by reverse proxies
  public static final String HIGH_VOLUME_SECRET_PREFIX = SECRET_PREFIX + "_hv";

  @Getter(onMethod_ = @Override)
  private final ApiKeyRepository repository;

  @SuppressWarnings("java:S6813")
  @Getter(onMethod_ = @Override)
  @Lazy
  @Autowired
  private ApiKeyService proxy;

  public ApiKeyService(ApiKeyRepository repository) {
    this.repository = repository;
  }

  @Override
  public ApiKey newObject() {
    return new ApiKey();
  }

  @Override
  public ApiKeyDTO newDTO() {
    return new ApiKeyDTO();
  }

  @Override
  protected Paginators<ApiKey> getPaginators(ListParameters params) throws EInnsynException {
    if (params instanceof ListByEnhetParameters p && p.getEnhetId() != null) {
      var enhet = enhetService.findOrThrow(p.getEnhetId());
      return new Paginators<>(
          (pivot, pageRequest) -> repository.paginateAsc(enhet, pivot, pageRequest),
          (pivot, pageRequest) -> repository.paginateDesc(enhet, pivot, pageRequest));
    }
    return super.getPaginators(params);
  }

  @Override
  protected ApiKey fromDTO(ApiKeyDTO dto, ApiKey apiKey) throws EInnsynException {
    super.fromDTO(dto, apiKey);

    // Generate the secret on creation. Only the hash is stored. The plaintext is kept on the entity
    // for the create response, and is deliberately never put on the DTO, since the request DTO is
    // logged.
    if (apiKey.getId() == null) {
      if (dto.getAccess() != null) {
        apiKey.setAccess(dto.getAccess());
        log.trace("apiKey.setAccess({})", apiKey.getAccess());
      }

      // The access level is in the key so people can see it. It is never read back from the key;
      // the stored column decides, and both are fixed at creation.
      var prefix =
          Boolean.TRUE.equals(dto.getHighVolume()) ? HIGH_VOLUME_SECRET_PREFIX : SECRET_PREFIX;
      var secretKey = IdGenerator.generateSecret(prefix + "_" + apiKey.getAccess());
      apiKey.setSecretKey(secretKey);
      apiKey.setSecret(HashUtils.sha256Hex(secretKey));
      log.trace("apiKey secret hash generated");
    } else if (dto.getHighVolume() != null) {
      throw new BadRequestException("highVolume can only be set on creation");
    } else if (dto.getAccess() != null) {
      throw new BadRequestException("access can only be set on creation");
    }

    if (dto.getName() != null) {
      apiKey.setName(dto.getName());
      log.trace("apiKey.setName(" + apiKey.getName() + ")");
    }

    if (dto.getEnhet() != null) {
      var enhetId = dto.getEnhet().getId();
      var enhet = enhetService.findOrThrow(enhetId);
      apiKey.setEnhet(enhet);
      log.trace("apiKey.setEnhet(" + enhet.getId() + ")");
    }

    if (dto.getBruker() != null) {
      var brukerId = dto.getBruker().getId();
      var bruker = brukerService.findOrThrow(brukerId);
      apiKey.setBruker(bruker);
      log.trace("apiKey.setBruker({})", apiKey.getBruker().getEmail());
    }

    if (dto.getExpiresAt() != null) {
      apiKey.setExpiresAt(TimeConverter.timestampToInstant(dto.getExpiresAt()));
      log.trace("apiKey.setExpiresAt(" + apiKey.getExpiresAt() + ")");
    }

    return apiKey;
  }

  @Override
  protected ApiKeyDTO toDTO(
      ApiKey object, ApiKeyDTO dto, Set<String> expandPaths, String currentPath) {
    super.toDTO(object, dto, expandPaths, currentPath);

    // Only present on the instance that was just created
    if (object.getSecretKey() != null) {
      dto.setSecretKey(object.getSecretKey());
    }

    dto.setName(object.getName());
    dto.setEnhet(enhetService.maybeExpand(object.getEnhet(), "enhet", expandPaths, currentPath));
    dto.setBruker(
        brukerService.maybeExpand(object.getBruker(), "bruker", expandPaths, currentPath));

    if (object.getExpiresAt() != null) {
      dto.setExpiresAt(TimeConverter.instantToTimestamp(object.getExpiresAt()));
    }

    dto.setAccess(object.getAccess());

    return dto;
  }

  @Transactional(readOnly = true)
  public ApiKey findBySecretKey(String secretKey) {
    var hashedSecretKey = HashUtils.sha256Hex(secretKey);
    return repository.findBySecret(hashedSecretKey);
  }

  /**
   * Authorize the list operation. Admins and users with access to the given enhet can list ApiKeys.
   *
   * @param params The list query
   * @throws AuthorizationException If the user is not authorized
   */
  @Override
  protected void authorizeList(ListParameters params) throws EInnsynException {
    if (authenticationService.isAdmin()) {
      return;
    }

    var loggedInAs = authenticationService.getEnhetId();
    if (params instanceof ListByEnhetParameters p
        && p.getEnhetId() != null
        && enhetService.isAncestorOf(loggedInAs, p.getEnhetId())) {
      return;
    }

    throw new AuthorizationException("Not authorized to list ApiKeys");
  }

  /**
   * Check if the authenticated caller owns the given ApiKey. An ApiKey is either bound to an Enhet,
   * in which case it is owned by that Enhet and its ancestors, or to a Bruker, in which case it is
   * owned by that Bruker. This mirrors the precedence in ApiKeyAuthenticationProvider, where an
   * Enhet binding takes precedence over a Bruker binding.
   *
   * @param apiKey The ApiKey to check
   * @return true if the authenticated caller owns the ApiKey
   */
  private boolean isOwnerOf(ApiKey apiKey) {
    var apiKeyEnhet = apiKey.getEnhet();
    if (apiKeyEnhet != null) {
      return enhetService.isAncestorOf(authenticationService.getEnhetId(), apiKeyEnhet.getId());
    }

    var apiKeyBruker = apiKey.getBruker();
    if (apiKeyBruker != null) {
      return authenticationService.isSelf(apiKeyBruker.getId());
    }

    return false;
  }

  /**
   * Make sure we're not binding an ApiKey to a Bruker we're not authorized to. A Bruker-bound
   * ApiKey authenticates as that Bruker, so binding one to somebody else would hand the caller that
   * Bruker's access.
   *
   * @param dto The DTO to add or update
   * @throws AuthorizationException If the user is not authorized
   */
  private void authorizeBrukerBinding(ApiKeyDTO dto) throws EInnsynException {
    var dtoBrukerField = dto == null ? null : dto.getBruker();
    if (dtoBrukerField == null || authenticationService.isAdmin()) {
      return;
    }

    if (!authenticationService.isSelf(dtoBrukerField.getId())) {
      throw new AuthorizationException("Not authorized to set Bruker to " + dtoBrukerField.getId());
    }
  }

  /**
   * Authorize the get operation. Admins, users with access to the given enhet, and the Bruker a
   * Bruker-bound ApiKey belongs to can get ApiKeys.
   *
   * @param id The id of the object to get
   * @throws AuthorizationException If the user is not authorized
   */
  @Override
  protected void authorizeGet(String id) throws EInnsynException {
    if (authenticationService.isAdmin()) {
      return;
    }

    var apiKey = apiKeyService.findOrThrow(id, NotFoundException.class);
    if (!isOwnerOf(apiKey)) {
      throw new AuthorizationException("Not authorized to get " + id);
    }
  }

  /**
   * Authorize the add operation. Only users with a journalenhet can add ApiKeys, and only bound to
   * an Enhet they have access to.
   *
   * @param dto The DTO to add
   * @throws AuthorizationException If the user is not authorized
   */
  @Override
  protected void authorizeAdd(ApiKeyDTO dto) throws EInnsynException {
    var loggedInAs = authenticationService.getEnhetId();
    if (loggedInAs == null) {
      throw new AuthorizationException("Not authenticated to add ApiKey.");
    }

    var dtoEnhetField = dto == null ? null : dto.getEnhet();
    var apiKeyEnhetId = dtoEnhetField == null ? null : dtoEnhetField.getId();
    if (apiKeyEnhetId == null) {
      throw new AuthorizationException("EnhetId is required");
    }

    if (!enhetService.isAncestorOf(loggedInAs, apiKeyEnhetId)) {
      throw new AuthorizationException("Not authorized to add ApiKey");
    }

    if (dto != null
        && Boolean.TRUE.equals(dto.getHighVolume())
        && !authenticationService.isAdmin()) {
      throw new AuthorizationException("Only admins can add high-volume ApiKeys");
    }

    authorizeBrukerBinding(dto);
  }

  /**
   * Authorize the update operation. Only admins, users representing a journalenhet that owns the
   * object, and the Bruker a Bruker-bound ApiKey belongs to can update.
   *
   * @param id The id of the object to update
   * @param dto The DTO to update
   * @throws AuthorizationException If the user is not authorized
   */
  @Override
  protected void authorizeUpdate(String id, ApiKeyDTO dto) throws EInnsynException {
    if (authenticationService.isAdmin()) {
      return;
    }

    var loggedInAs = authenticationService.getEnhetId();

    // Make sure we're not changing the Enhet to one we're not authorized to
    if (dto != null
        && dto.getEnhet() != null
        && !enhetService.isAncestorOf(loggedInAs, dto.getEnhet().getId())) {
      throw new AuthorizationException("Not authorized to set Enhet to " + dto.getEnhet().getId());
    }

    authorizeBrukerBinding(dto);

    var wantsToUpdate = apiKeyService.findOrThrow(id);
    if (!isOwnerOf(wantsToUpdate)) {
      throw new AuthorizationException("Not authorized to update " + id);
    }
  }

  /**
   * Authorize the delete operation. Only admins, users representing a journalenhet that owns the
   * object, and the Bruker a Bruker-bound ApiKey belongs to can delete.
   *
   * @param id The id of the object to delete
   * @throws AuthorizationException If the user is not authorized
   */
  @Override
  protected void authorizeDelete(String id) throws EInnsynException {
    if (authenticationService.isAdmin()) {
      return;
    }

    var wantsToDelete = apiKeyService.findOrThrow(id);
    if (!isOwnerOf(wantsToDelete)) {
      throw new AuthorizationException("Not authorized to delete " + id);
    }
  }
}
