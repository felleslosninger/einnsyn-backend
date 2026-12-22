package no.einnsyn.backend.authentication;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Optional;
import no.einnsyn.backend.authentication.ansattporten.AnsattportenAuthenticationProvider;
import no.einnsyn.backend.authentication.bruker.BrukerAuthenticationProvider;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
public class JwtFilter extends OncePerRequestFilter {
  private final AuthenticationManager authenticationManager;

  public JwtFilter(
      BrukerAuthenticationProvider brukerProvider,
      AnsattportenAuthenticationProvider ansattportenProvider) {
    this.authenticationManager = new ProviderManager(brukerProvider, ansattportenProvider);
  }

  /** The token from an "Authorization: Bearer" header, or null. */
  public static String getBearerToken(HttpServletRequest request) {
    return Optional.ofNullable(request.getHeader(HttpHeaders.AUTHORIZATION))
        .filter(header -> header.toUpperCase().startsWith("BEARER "))
        .map(header -> header.substring(7))
        .orElse(null);
  }

  public Authentication authenticate(String token) throws AuthenticationException {
    return authenticationManager.authenticate(new EInnsynAuthentication(null, token, null));
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
      throws ServletException, IOException {

    var token = getBearerToken(request);
    if (token != null) {
      try {
        SecurityContextHolder.getContext().setAuthentication(authenticate(token));
      } catch (AuthenticationException e) {
        SecurityContextHolder.clearContext();
        logger.debug("Authentication request for token failed: " + e.getMessage());
      }
    } else {
      logger.trace("No bearer token found in request.");
    }

    filterChain.doFilter(request, response);
  }
}
