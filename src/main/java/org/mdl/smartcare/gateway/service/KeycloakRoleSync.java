package org.mdl.smartcare.gateway.service;

import static java.util.stream.Collectors.joining;
import static java.util.stream.Collectors.toMap;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import org.keycloak.admin.client.Keycloak;
import org.keycloak.admin.client.resource.RolesResource;
import org.keycloak.representations.idm.ClientRepresentation;
import org.keycloak.representations.idm.RoleRepresentation;
import org.mdl.smartcare.gateway.security.PermissionConfig.PermissionRule;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Makes each permission name a client role in Keycloak, so it can be given to users.
 *
 * <p>The gateway checks a caller's client roles of {@code rolesClient} against the permissions in
 * {@code api_permissions}. A permission only works once Keycloak has a role with the same name.
 *
 * <ul>
 *   <li>It calls Keycloak only when the permissions changed since the last successful sync (and once
 *       after startup). Otherwise it does nothing.
 *   <li>It then reads the client's roles, creates the missing ones, and updates a description that
 *       changed (the description lists the permission's HTTP methods and paths).
 *   <li>It never deletes a role: deleting one would take it away from every user who has it.
 *   <li>If Keycloak cannot be reached or refuses, it logs the error and tries again on the next
 *       refresh.
 * </ul>
 *
 * <p>Called only from the permission refresh, which runs on one thread.
 */
public class KeycloakRoleSync implements AutoCloseable {

  private static final Logger logger = LoggerFactory.getLogger(KeycloakRoleSync.class);

  // Keycloak's limit for a role description.
  static final int MAX_DESCRIPTION_LENGTH = 255;

  private final Keycloak keycloak;
  private final String realm;
  private final String rolesClient;

  /** Role name to description, as last written to (or found in) Keycloak. */
  private Map<String, String> synced = Map.of();

  public KeycloakRoleSync(Keycloak keycloak, String realm, String rolesClient) {
    this.keycloak = keycloak;
    this.realm = realm;
    this.rolesClient = rolesClient;
  }

  /** A role sync that does nothing: used when the sync is on but has no client secret. */
  public static KeycloakRoleSync off() {
    return new KeycloakRoleSync(null, null, null);
  }

  /** Brings Keycloak's roles in line with {@code permissions} (permission name to its rules). */
  public void sync(Map<String, List<PermissionRule>> permissions) {
    if (keycloak == null) {
      return;
    }
    Map<String, String> wanted = rolesFor(permissions);
    if (wanted.equals(synced)) {
      return;
    }
    try {
      RolesResource roles = rolesResource();
      Map<String, String> existing =
          roles.list(false).stream()
              .collect(toMap(RoleRepresentation::getName, r -> Objects.toString(r.getDescription(), "")));
      int created = 0;
      int updated = 0;
      for (Map.Entry<String, String> role : wanted.entrySet()) {
        String name = role.getKey();
        String description = role.getValue();
        if (!existing.containsKey(name)) {
          roles.create(new RoleRepresentation(name, description, false));
          logger.info("Created Keycloak role {}:{}", rolesClient, name);
          created++;
        } else if (!description.equals(existing.get(name))) {
          RoleRepresentation changed = roles.get(name).toRepresentation();
          changed.setDescription(description);
          roles.get(name).update(changed);
          logger.info("Updated the description of Keycloak role {}:{}", rolesClient, name);
          updated++;
        }
      }
      synced = wanted;
      logger.info(
          "Keycloak roles of {} checked against {} permissions: {} created, {} updated",
          rolesClient,
          wanted.size(),
          created,
          updated);
    } catch (RuntimeException e) {
      logger.error(
          "Could not update the Keycloak roles of {}; trying again on the next refresh", rolesClient, e);
    }
  }

  @Override
  public void close() {
    if (keycloak != null) {
      keycloak.close();
    }
  }

  private RolesResource rolesResource() {
    List<ClientRepresentation> clients = keycloak.realm(realm).clients().findByClientId(rolesClient);
    if (clients.isEmpty()) {
      throw new IllegalStateException("No client " + rolesClient + " in Keycloak realm " + realm);
    }
    return keycloak.realm(realm).clients().get(clients.get(0).getId()).roles();
  }

  /** Role name to description, e.g. {@code COLLECTOR_EVENTS_WRITE -> "POST /v1/events/**"}. */
  static Map<String, String> rolesFor(Map<String, List<PermissionRule>> permissions) {
    Map<String, String> roles = new TreeMap<>();
    permissions.forEach((name, rules) -> roles.put(name, describe(rules)));
    return roles;
  }

  private static String describe(List<PermissionRule> rules) {
    String description =
        rules.stream().map(r -> r.getMethod() + " " + r.getUri()).sorted().distinct().collect(joining(", "));
    return description.length() <= MAX_DESCRIPTION_LENGTH
        ? description
        : description.substring(0, MAX_DESCRIPTION_LENGTH - 3) + "...";
  }
}
