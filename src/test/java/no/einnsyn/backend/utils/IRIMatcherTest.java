package no.einnsyn.backend.utils;

import org.junit.jupiter.api.Test;

class IRIMatcherTest {

  @Test
  void testMatches() {
    assert (IRIMatcher.matches("http://example.com"));
    assert (IRIMatcher.matches("https://example.com"));
    assert (IRIMatcher.matches("ftp://example.com"));
    assert (IRIMatcher.matches("http://example.com/foo"));
    assert (IRIMatcher.matches("http://example.com/foo/bar"));
    assert (IRIMatcher.matches("my-app://path/to/resource"));
    assert (IRIMatcher.matches("ssh+git://git@github.com/username/repository.git"));
    assert (IRIMatcher.matches("http://example.com/Tekniske%20tjenester"));
    assert (IRIMatcher.matches("http://example.com/Tekniske_tjenester_Bærum"));
    assert (IRIMatcher.matches("http://user:pass@example.com:8080/a/b?q=1&r=2#frag/x?y"));
    assert (IRIMatcher.matches("http://974760223/administrativEnhet/A"));
    assert (IRIMatcher.matches("http://192.0.2.1/record"));
    assert (IRIMatcher.matches("http://3example.com/record"));
    assert (IRIMatcher.matches("http://example.com:000080/record"));
    assert (IRIMatcher.matches("http://example.com/\uD83D\uDE00"));
  }

  @Test
  void testNonMatches() {
    assert (!IRIMatcher.matches("example.com"));
    assert (!IRIMatcher.matches("http:/example.com"));
    assert (!IRIMatcher.matches("jp_01jd98akjwfdfawftx8cb05g42"));
    assert (!IRIMatcher.matches("http://enh_01m22a0kcxe5es78dp02seavyf/administrativEnhet/A B"));
    assert (!IRIMatcher.matches("http://example.com/a\tb"));
    assert (!IRIMatcher.matches("http://example.com/a\nb"));
    assert (!IRIMatcher.matches("http://example.com/<a>"));
    assert (!IRIMatcher.matches("http://example.com/{a}"));
    assert (!IRIMatcher.matches("http://example.com/a\"b"));
    assert (!IRIMatcher.matches("http://example.com/a|b"));
    assert (!IRIMatcher.matches("http://example.com/a\\b"));
    assert (!IRIMatcher.matches("http://example.com/100%"));
    assert (!IRIMatcher.matches("http://example.com/%zz"));
    assert (!IRIMatcher.matches("http://example.com/a\uFDD0b"));
    assert (!IRIMatcher.matches("http://example.com/a\uFFFEb"));
    assert (!IRIMatcher.matches("http://example.com/a[b]"));
    assert (!IRIMatcher.matches("http://example.com/a?b[c]"));
    assert (!IRIMatcher.matches("http://example.com/a#b#c"));
    assert (!IRIMatcher.matches("http://example.com:port/a"));
    assert (!IRIMatcher.matches("http://9.0/a"));
    assert (!IRIMatcher.matches("http://1.2.3.4.5/a"));
    assert (!IRIMatcher.matches("http://example.com:2147483648/a"));
  }
}
