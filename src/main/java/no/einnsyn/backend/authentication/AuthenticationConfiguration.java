package no.einnsyn.backend.authentication;

import jakarta.servlet.http.HttpServletRequest;
import no.einnsyn.backend.authentication.apikey.ApiKeyFilter;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.www.BasicAuthenticationFilter;
import org.springframework.security.web.util.matcher.RequestHeaderRequestMatcher;

@Configuration
public class AuthenticationConfiguration {

  public static final String API_KEY_HEADER = "API-KEY";
  public static final String ACTING_AS_HEADER = "ACTING-AS";

  private final ApiKeyFilter apiKeyFilter;
  private final EInnsynAuthenticationEntryPoint eInnsynAuthenticationEntryPoint;
  private final JwtFilter jwtFilter;

  public AuthenticationConfiguration(
      ApiKeyFilter apiKeyFilter,
      EInnsynAuthenticationEntryPoint eInnsynAuthenticationEntryPoint,
      JwtFilter jwtFilter) {
    this.apiKeyFilter = apiKeyFilter;
    this.eInnsynAuthenticationEntryPoint = eInnsynAuthenticationEntryPoint;
    this.jwtFilter = jwtFilter;
  }

  /**
   * Handles requests with an {@code API-KEY} header. If a bearer token is also present, the key
   * identifies the application for rate limiting and the token authenticates the caller.
   */
  @Bean
  @Order(1)
  public SecurityFilterChain apiKeyFilterChain(HttpSecurity http) throws Exception {

    var apiKeyRequestMatcher = new RequestHeaderRequestMatcher(API_KEY_HEADER);

    http.securityMatcher(apiKeyRequestMatcher)
        .csrf(AbstractHttpConfigurer::disable)
        .sessionManagement(
            session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .addFilterBefore(apiKeyFilter, BasicAuthenticationFilter.class)
        .authorizeHttpRequests(authz -> authz.anyRequest().authenticated())
        .anonymous(AbstractHttpConfigurer::disable)
        .exceptionHandling(
            exceptions -> exceptions.authenticationEntryPoint(eInnsynAuthenticationEntryPoint));

    return http.build();
  }

  /** Authenticates requests with a bearer token and no {@code API-KEY} header. */
  @Bean
  @Order(2)
  public SecurityFilterChain jwtAuthentication(HttpSecurity http) throws Exception {

    http.securityMatcher((HttpServletRequest request) -> JwtFilter.getBearerToken(request) != null)
        .csrf(AbstractHttpConfigurer::disable)
        .sessionManagement(
            management -> management.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .addFilterBefore(jwtFilter, BasicAuthenticationFilter.class)
        .authorizeHttpRequests(authz -> authz.anyRequest().authenticated())
        .anonymous(AbstractHttpConfigurer::disable)
        .exceptionHandling(
            exceptions -> exceptions.authenticationEntryPoint(eInnsynAuthenticationEntryPoint));

    return http.build();
  }

  // Disable servlet registration so each filter runs only in its security chain.
  @Bean
  FilterRegistrationBean<ApiKeyFilter> apiKeyFilterRegistration(ApiKeyFilter filter) {
    var registration = new FilterRegistrationBean<>(filter);
    registration.setEnabled(false);
    return registration;
  }

  @Bean
  FilterRegistrationBean<JwtFilter> jwtFilterRegistration(JwtFilter filter) {
    var registration = new FilterRegistrationBean<>(filter);
    registration.setEnabled(false);
    return registration;
  }

  /** Passes remaining requests to controllers for authorization. */
  @Bean
  @Order(Ordered.LOWEST_PRECEDENCE)
  SecurityFilterChain allowAll(HttpSecurity http) throws Exception {
    http.csrf(AbstractHttpConfigurer::disable)
        .sessionManagement(
            management -> management.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .authorizeHttpRequests(authorize -> authorize.anyRequest().permitAll())
        .exceptionHandling(
            exceptions -> exceptions.authenticationEntryPoint(eInnsynAuthenticationEntryPoint));

    return http.build();
  }
}
