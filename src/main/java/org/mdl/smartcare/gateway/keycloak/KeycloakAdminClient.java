package org.mdl.smartcare.gateway.keycloak;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.mdl.smartcare.gateway.config.KeycloakConfig;
import org.mdl.smartcare.gateway.constants.GatewayConstants;
import org.mdl.smartcare.gateway.security.TokenResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

/**
 * Calls the Keycloak Admin REST API to read and change realm roles.
 *
 * <p>It uses Spring's {@link RestClient} and Jackson 3, like the rest of the gateway. It replaces
 * the Keycloak admin client library, which needs Jackson 2 and RESTEasy.
 *
 * <p>It logs in with the settings under {@code keycloak.admin}. It keeps the access token and logs
 * in again shortly before the token runs out.
 */
@Component
public class KeycloakAdminClient {

  private static final Logger logger = LoggerFactory.getLogger(KeycloakAdminClient.class);

  /** Log in again this long before the token runs out, so a call never uses an old token. */
  private static final Duration TOKEN_MARGIN = Duration.ofSeconds(10);

  private final KeycloakConfig config;
  private final RestClient restClient;
  private final Clock clock;

  private String accessToken;
  private Instant tokenExpiresAt = Instant.MIN;

  // The parameter is named keycloakConfig because two beans have this type (the @Component and the
  // one @EnableConfigurationProperties adds). Spring picks the bean whose name matches.
  @Autowired
  public KeycloakAdminClient(KeycloakConfig keycloakConfig) {
    this(keycloakConfig, RestClient.builder(), Clock.systemUTC());
  }

  KeycloakAdminClient(KeycloakConfig config, RestClient.Builder restClientBuilder, Clock clock) {
    this.config = config;
    this.restClient = restClientBuilder.build();
    this.clock = clock;
  }

  /** The role with this name in the target realm, or empty when the realm has no such role. */
  public Optional<KeycloakRole> findRealmRole(String roleName) {
    try {
      return Optional.ofNullable(
          restClient
              .get()
              .uri(url(GatewayConstants.Keycloak.ENDPOINT_ADMIN_ROLE), targetRealm(), roleName)
              .headers(this::authorize)
              .retrieve()
              .body(KeycloakRole.class));
    } catch (HttpClientErrorException.NotFound e) {
      return Optional.empty();
    }
  }

  /** All realm roles of the target realm. */
  public List<KeycloakRole> listRealmRoles() {
    KeycloakRole[] roles =
        restClient
            .get()
            .uri(url(GatewayConstants.Keycloak.ENDPOINT_ADMIN_ROLES), targetRealm())
            .headers(this::authorize)
            .retrieve()
            .body(KeycloakRole[].class);
    return roles == null ? List.of() : List.of(roles);
  }

  /** Add a realm role to the target realm. */
  public void createRealmRole(KeycloakRole role) {
    restClient
        .post()
        .uri(url(GatewayConstants.Keycloak.ENDPOINT_ADMIN_ROLES), targetRealm())
        .headers(this::authorize)
        .contentType(MediaType.APPLICATION_JSON)
        .body(role)
        .retrieve()
        .toBodilessEntity();
  }

  /** Change the realm role that has this name. */
  public void updateRealmRole(String roleName, KeycloakRole role) {
    restClient
        .put()
        .uri(url(GatewayConstants.Keycloak.ENDPOINT_ADMIN_ROLE), targetRealm(), roleName)
        .headers(this::authorize)
        .contentType(MediaType.APPLICATION_JSON)
        .body(role)
        .retrieve()
        .toBodilessEntity();
  }

  /** Remove the realm role that has this name. */
  public void deleteRealmRole(String roleName) {
    restClient
        .delete()
        .uri(url(GatewayConstants.Keycloak.ENDPOINT_ADMIN_ROLE), targetRealm(), roleName)
        .headers(this::authorize)
        .retrieve()
        .toBodilessEntity();
  }

  /**
   * Log in and read the login realm. Throws when Keycloak cannot be reached or does not accept the
   * login.
   */
  public void checkConnection() {
    restClient
        .get()
        .uri(url(GatewayConstants.Keycloak.ENDPOINT_ADMIN_REALM), config.getRealm())
        .headers(this::authorize)
        .retrieve()
        .toBodilessEntity();
  }

  /**
   * Choose how the gateway logs in to Keycloak.
   *
   * <ul>
   *   <li>A client secret is set: log in as the service account of that client (client
   *       credentials). This is the preferred way. The account lives in the target realm and has
   *       only the rights it was given there.
   *   <li>No client secret: log in as a Keycloak user with username and password. This is the old
   *       way. It is usually the admin of the master realm, who can change every realm.
   * </ul>
   */
  boolean usesServiceAccount() {
    return config.getClientSecret() != null && !config.getClientSecret().isBlank();
  }

  MultiValueMap<String, String> loginForm() {
    MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
    form.add(GatewayConstants.Keycloak.PARAM_CLIENT_ID, config.getClientId());
    if (usesServiceAccount()) {
      form.add(
          GatewayConstants.Keycloak.PARAM_GRANT_TYPE,
          GatewayConstants.Keycloak.GRANT_TYPE_CLIENT_CREDENTIALS);
      form.add(GatewayConstants.Keycloak.PARAM_CLIENT_SECRET, config.getClientSecret());
      return form;
    }
    logger.warn(
        "Keycloak login uses a username and password. Set keycloak.admin.client-secret to use a"
            + " service account of the target realm instead.");
    form.add(
        GatewayConstants.Keycloak.PARAM_GRANT_TYPE, GatewayConstants.Keycloak.GRANT_TYPE_PASSWORD);
    form.add(GatewayConstants.Keycloak.PARAM_USERNAME, config.getUsername());
    form.add(GatewayConstants.Keycloak.PARAM_PASSWORD, config.getPassword());
    return form;
  }

  private void authorize(HttpHeaders headers) {
    headers.setBearerAuth(accessToken());
  }

  /** The current access token. Logs in first when there is none or it is about to run out. */
  private synchronized String accessToken() {
    if (accessToken == null || !clock.instant().isBefore(tokenExpiresAt)) {
      TokenResponse token =
          restClient
              .post()
              .uri(url(GatewayConstants.Keycloak.ENDPOINT_REALM_TOKEN), config.getRealm())
              .contentType(MediaType.APPLICATION_FORM_URLENCODED)
              .body(loginForm())
              .retrieve()
              .body(TokenResponse.class);
      if (token == null || token.accessToken() == null) {
        throw new IllegalStateException("Keycloak sent no access token");
      }
      accessToken = token.accessToken();
      tokenExpiresAt = clock.instant().plusSeconds(token.expiresIn()).minus(TOKEN_MARGIN);
    }
    return accessToken;
  }

  private String targetRealm() {
    return config.getTargetRealm();
  }

  /** The server URL followed by a path template. The template's variables are encoded. */
  private String url(String pathTemplate) {
    String serverUrl = config.getServerUrl();
    return (serverUrl.endsWith("/") ? serverUrl.substring(0, serverUrl.length() - 1) : serverUrl)
        + pathTemplate;
  }
}
