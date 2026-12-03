package no.einnsyn.backend.entities.mappe;

import java.time.Instant;
import java.util.Set;
import no.einnsyn.backend.common.exceptions.models.AuthorizationException;
import no.einnsyn.backend.common.exceptions.models.BadRequestException;
import no.einnsyn.backend.common.exceptions.models.ConflictException;
import no.einnsyn.backend.common.exceptions.models.EInnsynException;
import no.einnsyn.backend.common.expandablefield.ExpandableField;
import no.einnsyn.backend.common.hasslug.HasSlugService;
import no.einnsyn.backend.entities.arkivbase.ArkivBaseService;
import no.einnsyn.backend.entities.base.models.BaseES;
import no.einnsyn.backend.entities.mappe.models.Mappe;
import no.einnsyn.backend.entities.mappe.models.MappeDTO;
import no.einnsyn.backend.entities.mappe.models.MappeES;
import no.einnsyn.backend.entities.matrikkelnummer.models.MatrikkelnummerES;
import no.einnsyn.backend.entities.moetemappe.models.Moetemappe;
import no.einnsyn.backend.entities.saksmappe.models.Saksmappe;
import no.einnsyn.backend.utils.GjelderKommuneUtils;
import no.einnsyn.backend.utils.TimeConverter;
import org.springframework.transaction.annotation.Transactional;

public abstract class MappeService<O extends Mappe, D extends MappeDTO>
    extends ArkivBaseService<O, D> implements HasSlugService<O, MappeService<O, D>> {

  @Override
  public abstract MappeRepository<O> getRepository();

  /**
   * @param id The ID of the object to find
   * @return The object with the given ID, or null if not found
   */
  @Override
  @Transactional(readOnly = true)
  public O find(String id) {
    if (id == null) {
      return null;
    }

    if (!id.startsWith(idPrefix)) {
      var repository = getRepository();
      // TODO: This should be in ArkivBase when Arkiv / Arkivdel is fixed.
      var object = repository.findBySystemId(id);
      if (object != null) {
        return object;
      }
      object = repository.findBySlug(id);
      if (object != null) {
        return object;
      }
    }

    return super.find(id);
  }

  /**
   * Convert a DTO object to a Mappe
   *
   * @param dto The DTO object
   * @param mappe The Mappe object
   * @return The Mappe object
   */
  @Override
  protected O fromDTO(D dto, O mappe) throws EInnsynException {
    var repository = getRepository();
    if (isIdentifierTaken(mappe, dto.getSystemId(), repository::findBySystemId)
        || isIdentifierTaken(mappe, dto.getSlug(), repository::findBySlug)
        || isIdentifierTaken(mappe, dto.getExternalId(), repository::findByExternalId)) {
      throw new ConflictException(
          "The systemId, slug or externalId is already used by another " + objectClassName);
    }

    super.fromDTO(dto, mappe);

    if (dto.getSlug() != null) {
      mappe.setSlug(dto.getSlug());
    }

    if (dto.getOffentligTittel() != null) {
      mappe.setOffentligTittel(dto.getOffentligTittel());
    }

    if (dto.getOffentligTittelSensitiv() != null) {
      mappe.setOffentligTittelSensitiv(dto.getOffentligTittelSensitiv());
    }

    if (dto.getBeskrivelse() != null) {
      mappe.setBeskrivelse(dto.getBeskrivelse());
    }

    if (dto.getGjelderKommune() != null) {
      mappe.setGjelderKommune(GjelderKommuneUtils.validate(dto.getGjelderKommune()));
    }

    if (dto.getArkivdel() != null) {
      var arkivdel = arkivdelService.findOrThrow(dto.getArkivdel().getId());
      mappe.setParentArkivdel(arkivdel);
    }

    if (dto.getKlasse() != null) {
      var klasse = klasseService.findOrThrow(dto.getKlasse().getId());
      mappe.setParentKlasse(klasse);
    }

    // TODO: Add support for parent Moetemappe
    if (dto.getMoetemappe() != null) {}

    // TODO: Add support for parent Saksmappe
    if (dto.getSaksmappe() != null) {}

    // Set publisertDato to now if not set for new objects
    if (dto.getPublisertDato() != null) {
      if (!authenticationService.isAdmin()) {
        throw new AuthorizationException("publisertDato will be set automatically");
      }
      mappe.setPublisertDato(TimeConverter.timestampToInstant(dto.getPublisertDato()));
    } else if (mappe.getId() == null) {
      mappe.setPublisertDato(Instant.now());
    }

    // Set oppdatertDato to now if not set for new objects
    if (dto.getOppdatertDato() != null) {
      if (!authenticationService.isAdmin()) {
        throw new AuthorizationException("oppdatertDato will be set automatically");
      }
      mappe.setOppdatertDato(TimeConverter.timestampToInstant(dto.getOppdatertDato()));
    } else {
      mappe.setOppdatertDato(Instant.now());
    }

    return mappe;
  }

  protected O addMatrikkelnummerFromDTO(D dto, O mappe) throws EInnsynException {
    var matrikkelnummerFieldList = dto.getMatrikkelnummer();
    if (matrikkelnummerFieldList != null) {
      for (var matrikkelnummerField : matrikkelnummerFieldList) {
        if (matrikkelnummerField.getId() != null) {
          throw new BadRequestException(
              "Cannot create a Matrikkelnummer with an ID set: " + matrikkelnummerField.getId());
        }
        var mnDTO = matrikkelnummerField.getExpandedObject();
        if (mnDTO == null) continue;
        if (mappe instanceof Saksmappe) {
          mnDTO.setSaksmappe(new ExpandableField<>(mappe.getId()));
        } else if (mappe instanceof Moetemappe) {
          mnDTO.setMoetemappe(new ExpandableField<>(mappe.getId()));
        }
        matrikkelnummerService.findOrCreate(new ExpandableField<>(mnDTO));
      }
    }
    return mappe;
  }

  /**
   * Convert a Mappe to a DTO object
   *
   * @param mappe The Mappe object
   * @param dto The DTO object
   * @param expandPaths A list of "paths" to expand. Un-expanded objects will be shown as IDs
   * @param currentPath The current "path" in the object tree
   * @return The DTO object
   */
  @Override
  @SuppressWarnings("java:S1192") // Allow multiple "parent" strings
  protected D toDTO(O mappe, D dto, Set<String> expandPaths, String currentPath) {
    super.toDTO(mappe, dto, expandPaths, currentPath);

    dto.setSlug(mappe.getSlug());
    dto.setOffentligTittel(mappe.getOffentligTittel());
    dto.setOffentligTittelSensitiv(mappe.getOffentligTittelSensitiv());
    dto.setBeskrivelse(mappe.getBeskrivelse());
    dto.setGjelderKommune(mappe.getGjelderKommune());
    dto.setMatrikkelnummer(
        matrikkelnummerService.maybeExpand(
            mappe.getMatrikkelnummer(), "matrikkelnummer", expandPaths, currentPath));

    if (mappe.getPublisertDato() != null) {
      dto.setPublisertDato(TimeConverter.instantToTimestamp(mappe.getPublisertDato()));
    }

    if (mappe.getOppdatertDato() != null) {
      dto.setOppdatertDato(TimeConverter.instantToTimestamp(mappe.getOppdatertDato()));
    }

    if (mappe.getParentArkivdel() != null) {
      dto.setArkivdel(
          arkivdelService.maybeExpand(
              mappe.getParentArkivdel(), "arkivdel", expandPaths, currentPath));
    }

    if (mappe.getParentKlasse() != null) {
      dto.setKlasse(
          klasseService.maybeExpand(mappe.getParentKlasse(), "klasse", expandPaths, currentPath));
    }

    // brukerFilter limits the collection to the Bruker's own. Uniqueness is only enforced on add,
    // so the first of any duplicates is shown. Null on new objects.
    var lagretSak = mappe.getLagretSak();
    if (authenticationService.getBrukerId() != null && lagretSak != null && !lagretSak.isEmpty()) {
      dto.setLagretSak(
          lagretSakService.maybeExpand(
              lagretSak.getFirst(), "lagretSak", expandPaths, currentPath));
    }

    return dto;
  }

  // Build a legacy ElasticSearch document, used by the old API / frontend
  @Override
  protected BaseES toLegacyES(O mappe, BaseES es) {
    super.toLegacyES(mappe, es);
    if (es instanceof MappeES mappeES) {
      mappeES.setOffentligTittel(mappe.getOffentligTittel());
      mappeES.setOffentligTittel_SENSITIV(mappe.getOffentligTittelSensitiv());
      if (mappe.getPublisertDato() != null) {
        mappeES.setPublisertDato(mappe.getPublisertDato().toString());
      }
      if (mappe.getOppdatertDato() != null) {
        mappeES.setOppdatertDato(mappe.getOppdatertDato().toString());
      }
      var matrikkelnummerList = mappe.getMatrikkelnummer();
      if (matrikkelnummerList != null && !matrikkelnummerList.isEmpty()) {
        mappeES.setMatrikkelnummer(
            matrikkelnummerList.stream()
                .map(m ->
                    (MatrikkelnummerES)
                        matrikkelnummerService.toLegacyES(m, new MatrikkelnummerES()))
                .toList());
      }
    }
    return es;
  }

  @Override
  public abstract String getSlugBase(O mappe);
}
