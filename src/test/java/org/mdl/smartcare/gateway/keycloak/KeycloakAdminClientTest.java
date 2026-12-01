package org.mdl.smartcare.gateway.keycloak;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withCreatedEntity;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withResourceNotFound;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mdl.smartcare.gateway.config.KeycloakConfig;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.RestClient;

class KeycloakAdminClientTest {

  private static final String SERVER = "https://keycloak.test";
  private static final String TOKEN_URL = SERVER + "/realms/master/protocol/openid-connect/token";
  private static final String ROLES_URL = SERVER + "/admin/realms/test-realm/roles";

  private final KeycloakConfig config = new KeycloakConfig();
  private final MutableClock clock = new MutableClock();
  private MockRestServiceServer keycloak;
  private KeycloakAdminClient client;

  @BeforeEach
  void setUp() {
    config.setServerUrl(SERVER + "/");
    config.setRealm("master");
    config.setTargetRealm("test-realm");
    config.setClientId("gateway-admin");
    config.setClientSecret("a-secret");
    config.setUsername("admin");
    config.setPassword("password");

    RestClient.Builder builder = RestClient.builder();
    keycloak = MockRestServiceServer.bindTo(builder).build();
    client = new KeycloakAdminClient(config, builder, clock);
  }

  @Test
  void usesServiceAccount_whenAClientSecretIsSet() {
    assertTrue(client.usesServiceAccount());
  }

  @Test
  void usesUsernameAndPassword_whenNoClientSecretIsSet() {
    config.setClientSecret("  ");

    assertFalse(client.usesServiceAccount());
  }

  @Test
  void logsInAsTheServiceAccountAndSendsTheTokenWithEachCall() {
    expectLogin(
        "client_id=gateway-admin&grant_type=client_credentials&client_secret=a-secret", "token-1");
    keycloak
        .expect(requestTo(ROLES_URL + "/USER_READ"))
        .andExpect(method(HttpMethod.GET))
        .andExpect(header("Authorization", "Bearer token-1"))
        .andRespond(
            withSuccess(
                "{\"id\":\"r1\",\"name\":\"USER_READ\",\"description\":\"Read users\","
                    + "\"composite\":false,\"attributes\":{\"k\":[\"v\"]}}",
                MediaType.APPLICATION_JSON));

    Optional<KeycloakRole> role = client.findRealmRole("USER_READ");

    assertEquals(
        Optional.of(new KeycloakRole("USER_READ", "Read users", Map.of("k", List.of("v")))), role);
    keycloak.verify();
  }

  @Test
  void logsInWithUsernameAndPassword_whenNoClientSecretIsSet() {
    config.setClientSecret(null);
    expectLogin(
        "client_id=gateway-admin&grant_type=password&username=admin&password=password", "token-1");
    keycloak
        .expect(requestTo(SERVER + "/admin/realms/master"))
        .andExpect(header("Authorization", "Bearer token-1"))
        .andRespond(withSuccess("{\"realm\":\"master\"}", MediaType.APPLICATION_JSON));

    client.checkConnection();

    keycloak.verify();
  }

  @Test
  void findRealmRole_isEmptyWhenKeycloakHasNoSuchRole() {
    expectLogin(null, "token-1");
    keycloak.expect(requestTo(ROLES_URL + "/NEW_ROLE")).andRespond(withResourceNotFound());

    assertEquals(Optional.empty(), client.findRealmRole("NEW_ROLE"));
  }

  @Test
  void findRealmRole_throwsWhenKeycloakFails() {
    expectLogin(null, "token-1");
    keycloak
        .expect(requestTo(ROLES_URL + "/USER_READ"))
        .andRespond(withServerError());

    assertThrows(HttpServerErrorException.class, () -> client.findRealmRole("USER_READ"));
  }

  @Test
  void roleNamesAreEncodedInThePath() {
    expectLogin(null, "token-1");
    keycloak
        .expect(requestTo(URI.create(ROLES_URL + "/USER%20READ%2FALL")))
        .andExpect(method(HttpMethod.DELETE))
        .andRespond(withSuccess());

    client.deleteRealmRole("USER READ/ALL");

    keycloak.verify();
  }

  @Test
  void createAndUpdateSendTheRoleAsJson() {
    expectLogin(null, "token-1");
    keycloak
        .expect(requestTo(ROLES_URL))
        .andExpect(method(HttpMethod.POST))
        .andExpect(content().json("{\"name\":\"NEW_ROLE\",\"description\":\"New\"}", JsonCompareMode.STRICT))
        .andRespond(withCreatedEntity(URI.create(ROLES_URL + "/NEW_ROLE")));
    keycloak
        .expect(requestTo(ROLES_URL + "/USER_READ"))
        .andExpect(method(HttpMethod.PUT))
        .andExpect(
            content()
                .json(
                    "{\"name\":\"USER_READ\",\"description\":\"Changed\","
                        + "\"attributes\":{\"k\":[\"v\"]}}",
                    JsonCompareMode.STRICT))
        .andRespond(withSuccess());

    client.createRealmRole(KeycloakRole.of("NEW_ROLE", "New"));
    client.updateRealmRole(
        "USER_READ", new KeycloakRole("USER_READ", "Changed", Map.of("k", List.of("v"))));

    keycloak.verify();
  }

  @Test
  void listRealmRoles_readsEveryRole() {
    expectLogin(null, "token-1");
    keycloak
        .expect(requestTo(ROLES_URL))
        .andExpect(method(HttpMethod.GET))
        .andRespond(
            withSuccess(
                "[{\"name\":\"A\",\"composite\":false},{\"name\":\"B\",\"description\":\"b\"}]",
                MediaType.APPLICATION_JSON));

    assertEquals(
        List.of(KeycloakRole.of("A", null), KeycloakRole.of("B", "b")), client.listRealmRoles());
  }

  @Test
  void keepsTheTokenUntilShortlyBeforeItRunsOut() {
    expectLogin(null, "token-1"); // lives 60 s, so it is used for 50 s
    expectRoleList("Bearer token-1");
    expectRoleList("Bearer token-1");
    expectLogin(null, "token-2");
    expectRoleList("Bearer token-2");

    client.listRealmRoles();
    clock.advanceSeconds(49);
    client.listRealmRoles();
    clock.advanceSeconds(1);
    client.listRealmRoles();

    keycloak.verify();
  }

  private void expectLogin(String form, String accessToken) {
    var login =
        keycloak
            .expect(requestTo(TOKEN_URL))
            .andExpect(method(HttpMethod.POST))
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_FORM_URLENCODED));
    if (form != null) {
      login = login.andExpect(content().string(form));
    }
    login.andRespond(
        withSuccess(
            "{\"access_token\":\"" + accessToken + "\",\"expires_in\":60,\"token_type\":\"Bearer\"}",
            MediaType.APPLICATION_JSON));
  }

  private void expectRoleList(String authorization) {
    keycloak
        .expect(requestTo(ROLES_URL))
        .andExpect(header("Authorization", authorization))
        .andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));
  }

  /** A clock the test can move forward. */
  private static final class MutableClock extends Clock {
    private Instant now = Instant.parse("2026-12-01T10:00:00Z");

    void advanceSeconds(long seconds) {
      now = now.plusSeconds(seconds);
    }

    @Override
    public Instant instant() {
      return now;
    }

    @Override
    public ZoneId getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
      return this;
    }
  }
}
