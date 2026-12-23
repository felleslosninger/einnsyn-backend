package no.einnsyn.backend.utils;

import java.util.regex.Pattern;

/**
 * The {@code IRIMatcher} class provides a utility method to check if a given string is a valid IRI.
 */
public class IRIMatcher {

  // RFC 3987 character classes. ucschar excludes the noncharacters at the end of each plane.
  private static final String UCSCHAR =
      "\\x{A0}-\\x{D7FF}\\x{F900}-\\x{FDCF}\\x{FDF0}-\\x{FFEF}"
          + "\\x{10000}-\\x{1FFFD}\\x{20000}-\\x{2FFFD}\\x{30000}-\\x{3FFFD}\\x{40000}-\\x{4FFFD}"
          + "\\x{50000}-\\x{5FFFD}\\x{60000}-\\x{6FFFD}\\x{70000}-\\x{7FFFD}\\x{80000}-\\x{8FFFD}"
          + "\\x{90000}-\\x{9FFFD}\\x{A0000}-\\x{AFFFD}\\x{B0000}-\\x{BFFFD}\\x{C0000}-\\x{CFFFD}"
          + "\\x{D0000}-\\x{DFFFD}\\x{E1000}-\\x{EFFFD}";
  private static final String IPRIVATE =
      "\\x{E000}-\\x{F8FF}\\x{F0000}-\\x{FFFFD}\\x{100000}-\\x{10FFFD}";
  private static final String UNRESERVED = "a-zA-Z0-9\\-._~" + UCSCHAR;
  private static final String SUB_DELIMS = "!$&'()*+,;=";
  private static final String IPCHAR = UNRESERVED + SUB_DELIMS + ":@";

  private static final String SCHEME = "[a-zA-Z][a-zA-Z0-9+.-]*+";
  private static final String USERINFO = chars(UNRESERVED + SUB_DELIMS + ":") + "@";
  private static final String DEC_OCTET = "0*(?:25[0-5]|2[0-4][0-9]|1[0-9]{2}|[1-9]?[0-9])";
  private static final String IPV4 = DEC_OCTET + "(?:\\." + DEC_OCTET + "){3}(?![^:/])";
  // rdf4j reads a host starting with a digit as IPv4, else requires its last label to be letters
  private static final String DIGIT_HOST_BAD_TLD =
      "[0-9][^:/?#]*\\.[^:/?#.]*[^a-zA-Z:/?#.][^:/?#.]*(?:[:/?#]|$)";
  private static final String HOST =
      "(?:"
          + IPV4
          + "|(?!(?:[0-9]+\\.){4})(?!"
          + DIGIT_HOST_BAD_TLD
          + ")"
          + chars(UNRESERVED + SUB_DELIMS)
          + ")";
  // rdf4j parses the port as an int
  private static final String PORT = ":0*+[0-9]{0,9}";
  private static final String PATH = "(?:/" + chars(IPCHAR) + ")*+";
  private static final String QUERY = "\\?" + chars(IPCHAR + IPRIVATE + "/?");
  private static final String FRAGMENT = "#" + chars(IPCHAR + "/?");

  // Legacy IRIs are parsed by rdf4j's ParsedIRI in ein-core, so this must not accept anything it
  // rejects.
  private static final Pattern IRI_PATTERN =
      Pattern.compile(
          "^"
              + SCHEME
              + "://(?=[a-zA-Z0-9])(?:"
              + USERINFO
              + ")?"
              + HOST
              + "(?:"
              + PORT
              + ")?"
              + PATH
              + "(?:"
              + QUERY
              + ")?(?:"
              + FRAGMENT
              + ")?$");

  /** Any number of the given characters or percent-encoded octets. */
  private static String chars(String characterClass) {
    return "(?:[" + characterClass + "]|%[0-9A-Fa-f]{2})*+";
  }

  /**
   * Checks if the provided string is an IRI.
   *
   * @param iri the string to be checked against the IRI pattern
   * @return {@code true} if the string matches the IRI pattern, {@code false} otherwise
   */
  public static final boolean matches(String iri) {
    return IRI_PATTERN.matcher(iri).matches();
  }
}
