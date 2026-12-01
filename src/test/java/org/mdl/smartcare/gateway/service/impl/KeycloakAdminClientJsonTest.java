package org.mdl.smartcare.gateway.service.impl;

import static org.junit.jupiter.api.Assertions.*;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mdl.smartcare.gateway.config.KeycloakConfig;
import org.mdl.smartcare.gateway.service.KeycloakAdminService.RoleInfo;
import org.mdl.smartcare.gateway.service.KeycloakAdminService.SyncResult;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * Runs the real Keycloak admin client (the Jackson 3 build) against a small local server that
 * answers like Keycloak. It checks that the client reads and writes JSON with Jackson 3 and ignores
 * fields it does not know.
 */
class KeycloakAdminClientJsonTest {

  private HttpServer keycloak;
  private final List<String> requests = new CopyOnWriteArrayList<>();
  private final List<String> sentRoles = new CopyOnWriteArrayList<>();
  private KeycloakAdminServiceImpl service;

  @BeforeEach
  void setUp() throws IOException {
    keycloak = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    keycloak.createContext(
        "/realms/master/protocol/openid-connect/token",
        exchange ->
            answer(
                exchange,
                200,
                "{\"access_token\":\"t\",\"expires_in\":60,\"refresh_expires_in\":1800,"
                    + "\"refresh_token\":\"r\",\"token_type\":\"Bearer\",\"not-before-policy\":0}"));
    keycloak.createContext("/admin/realms/test-realm/roles", this::roles);
    keycloak.start();

    KeycloakConfig config = new KeycloakConfig();
    config.setServerUrl("http://127.0.0.1:" + keycloak.getAddress().getPort());
    config.setRealm("master");
    config.setTargetRealm("test-realm");
    config.setClientId("gateway-admin");
    config.setClientSecret("a-secret");

    service = new KeycloakAdminServiceImpl();
    ReflectionTestUtils.setField(service, "keycloakConfig", config);
  }

  @AfterEach
  void tearDown() {
    keycloak.stop(0);
  }

  @Test
  void readsTheRealmRoles() {
    assertEquals(List.of("USER_READ", "OLD_ROLE", "offline_access"), service.getAllRealmRoles());
  }

  @Test
  void syncCreatesTheMissingRoleAndDeletesTheOldOne() {
    SyncResult result =
        service.syncRolesToKeycloak(
            List.of(new RoleInfo("USER_READ", "Read users"), new RoleInfo("NEW_ROLE", "New")));

    assertEquals(2, result.getSuccessCount());
    assertEquals(0, result.getFailureCount());
    assertEquals(1, result.getDeletedCount());
    assertEquals(1, sentRoles.size());
    assertTrue(sentRoles.get(0).contains("\"name\":\"NEW_ROLE\""), sentRoles.get(0));
    assertTrue(sentRoles.get(0).contains("\"description\":\"New\""), sentRoles.get(0));
    assertTrue(requests.contains("DELETE /admin/realms/test-realm/roles/OLD_ROLE"), requests.toString());
    assertFalse(requests.contains("DELETE /admin/realms/test-realm/roles/offline_access"));
  }

  private void roles(HttpExchange exchange) throws IOException {
    String method = exchange.getRequestMethod();
    String path = exchange.getRequestURI().getPath();
    requests.add(method + " " + path);
    String role = path.substring("/admin/realms/test-realm/roles".length());

    if (method.equals("GET") && role.isEmpty()) {
      // "attributes" and "somethingNew" check that fields the gateway does not use are accepted.
      answer(
          exchange,
          200,
          "[{\"id\":\"1\",\"name\":\"USER_READ\",\"description\":\"Read users\",\"composite\":false,"
              + "\"clientRole\":false,\"containerId\":\"c\",\"attributes\":{\"k\":[\"v\"]},"
              + "\"somethingNew\":true},"
              + "{\"id\":\"2\",\"name\":\"OLD_ROLE\"},{\"id\":\"3\",\"name\":\"offline_access\"}]");
    } else if (method.equals("GET") && role.equals("/USER_READ")) {
      answer(exchange, 200, "{\"id\":\"1\",\"name\":\"USER_READ\",\"description\":\"Read users\"}");
    } else if (method.equals("GET")) {
      answer(exchange, 404, "{\"error\":\"Could not find role\"}");
    } else if (method.equals("POST")) {
      sentRoles.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
      exchange.getResponseHeaders().add("Location", "http://keycloak/roles/NEW_ROLE");
      answer(exchange, 201, "");
    } else {
      answer(exchange, 204, "");
    }
  }

  private static void answer(HttpExchange exchange, int status, String body) throws IOException {
    byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
    exchange.getResponseHeaders().add("Content-Type", "application/json");
    exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
    if (bytes.length > 0) {
      exchange.getResponseBody().write(bytes);
    }
    exchange.close();
  }
}
