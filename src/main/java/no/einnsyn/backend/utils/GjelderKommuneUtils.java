package no.einnsyn.backend.utils;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.regex.Pattern;
import no.einnsyn.backend.common.exceptions.models.BadRequestException;

/** Validates the gjelderKommune field on Mappe and Registrering. */
public final class GjelderKommuneUtils {

  private static final Pattern ORGNUMMER = Pattern.compile("^[0-9]{9}$");

  private GjelderKommuneUtils() {}

  /**
   * Checks that every value is a 9-digit organization number, and removes duplicates while keeping
   * the order. An empty list stays empty, so a Registrering can say that it concerns no
   * municipality, instead of inheriting from its Mappe.
   *
   * @param gjelderKommune the values from the DTO
   * @return the values to store
   * @throws BadRequestException if a value is not a 9-digit organization number
   */
  public static List<String> validate(List<String> gjelderKommune) throws BadRequestException {
    var unique = new LinkedHashSet<String>();
    for (var orgnummer : gjelderKommune) {
      if (orgnummer == null || !ORGNUMMER.matcher(orgnummer).matches()) {
        throw new BadRequestException(
            "gjelderKommune must only contain 9-digit organization numbers: " + orgnummer);
      }
      unique.add(orgnummer);
    }
    return new ArrayList<>(unique);
  }
}
