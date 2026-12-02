package org.mdl.smartcare.gateway.config;

import jakarta.ws.rs.client.ClientBuilder;
import java.util.concurrent.TimeUnit;
import org.keycloak.OAuth2Constants;
import org.keycloak.admin.client.Keycloak;
import org.keycloak.admin.client.KeycloakBuilder;
import org.keycloak.admin.client.jackson3.JacksonProvider3;
import org.mdl.smartcare.gateway.service.KeycloakRoleSync;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.StringUtils;

/** The Keycloak role sync. Only set up when {@code keycloak.role-sync.enabled} is true. */
@Configuration(proxyBeanMethods = false)
@ConditionalOnBooleanProperty("keycloak.role-sync.enabled")
@EnableConfigurationProperties(KeycloakRoleSyncProperties.class)
public class KeycloakRoleSyncConfig {

  // The sync runs on the same thread as the permission refresh, so a Keycloak that does not answer
  // must not hold that thread.
  private static final int CONNECT_TIMEOUT_SECONDS = 5;
  private static final int READ_TIMEOUT_SECONDS = 30;

  @Bean(destroyMethod = "close")
  Keycloak keycloakRoleSyncClient(KeycloakRoleSyncProperties properties) {
    return newClient(properties);
  }

  @Bean
  KeycloakRoleSync keycloakRoleSync(Keycloak keycloakRoleSyncClient, KeycloakRoleSyncProperties properties) {
    return new KeycloakRoleSync(keycloakRoleSyncClient, properties.realm(), properties.rolesClient());
  }

  /** A Keycloak admin client that logs in as the service account of {@code client-id}. */
  public static Keycloak newClient(KeycloakRoleSyncProperties properties) {
    if (!StringUtils.hasText(properties.clientSecret())) {
      throw new IllegalStateException(
          "keycloak.role-sync is on but keycloak.role-sync.client-secret (KEYCLOAK_ADMIN_CLIENT_SECRET) is empty.");
    }
    return KeycloakBuilder.builder()
        .serverUrl(properties.serverUrl())
        .realm(properties.realm())
        .clientId(properties.clientId())
        .clientSecret(properties.clientSecret())
        .grantType(OAuth2Constants.CLIENT_CREDENTIALS)
        .resteasyClient(
            ClientBuilder.newBuilder()
                .connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .readTimeout(READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .register(new JacksonProvider3(), 100)
                .build())
        .build();
  }
}
