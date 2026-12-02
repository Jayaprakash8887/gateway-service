package org.mdl.smartcare.gateway.service;

import static java.util.stream.Collectors.groupingBy;
import static java.util.stream.Collectors.mapping;
import static java.util.stream.Collectors.toList;

import jakarta.annotation.PostConstruct;
import java.util.List;
import java.util.Map;
import org.mdl.smartcare.gateway.model.ApiPermission;
import org.mdl.smartcare.gateway.repository.ApiPermissionRepository;
import org.mdl.smartcare.gateway.security.PermissionConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * Keeps the gateway's permissions (the {@code api_permissions} table) in memory.
 *
 * <ul>
 *   <li>At startup it loads them before the gateway serves requests. If they cannot be read, or the
 *       table is empty, the gateway does not start: without permissions it would deny every request.
 *   <li>Right after startup, and then every {@code authorization.refresh-interval} (default 5
 *       minutes), it loads them again. A failed or empty read keeps the permissions it already has.
 *   <li>After each refresh it hands the permissions to the {@link KeycloakRoleSync}, when that is on
 *       ({@code keycloak.role-sync.enabled}), so each permission is a role in Keycloak.
 * </ul>
 *
 * <p>When authorization is off ({@code authorization.enabled=false}) nothing is loaded.
 */
@Service
public class DatabasePermissionLoaderService {

  private static final Logger logger = LoggerFactory.getLogger(DatabasePermissionLoaderService.class);

  private final ApiPermissionRepository permissionRepository;
  private final PermissionConfig permissionConfig;
  private final ObjectProvider<KeycloakRoleSync> keycloakRoleSync;

  public DatabasePermissionLoaderService(
      ApiPermissionRepository permissionRepository,
      PermissionConfig permissionConfig,
      ObjectProvider<KeycloakRoleSync> keycloakRoleSync) {
    this.permissionRepository = permissionRepository;
    this.permissionConfig = permissionConfig;
    this.keycloakRoleSync = keycloakRoleSync;
  }

  @PostConstruct
  void loadAtStartup() {
    if (!permissionConfig.isEnabled()) {
      logger.info("Authorization is off, so permissions are not loaded.");
      return;
    }
    Map<String, List<PermissionConfig.PermissionRule>> mappings = readPermissions();
    if (mappings.isEmpty()) {
      throw new IllegalStateException(
          "No permissions in api_permissions: the gateway would deny every request, so it does not start.");
    }
    permissionConfig.setPermissionMappings(mappings);
    logger.info("Loaded {} permission names from the database", mappings.size());
  }

  // No initial delay: the first refresh runs right after startup, so the Keycloak roles are synced
  // without holding up the startup.
  @Scheduled(fixedDelayString = "${authorization.refresh-interval:5m}")
  void refresh() {
    if (!permissionConfig.isEnabled()) {
      return;
    }
    try {
      Map<String, List<PermissionConfig.PermissionRule>> mappings = readPermissions();
      if (mappings.isEmpty()) {
        logger.warn("api_permissions is empty; keeping the permissions already loaded");
        return;
      }
      permissionConfig.setPermissionMappings(mappings);
      logger.debug("Refreshed {} permission names from the database", mappings.size());
      keycloakRoleSync.ifAvailable(sync -> sync.sync(mappings));
    } catch (RuntimeException e) {
      logger.error("Failed to refresh permissions; keeping the permissions already loaded", e);
    }
  }

  private Map<String, List<PermissionConfig.PermissionRule>> readPermissions() {
    return convertToPermissionMappings(permissionRepository.findAllOrdered());
  }

  /** Groups the rows by permission name; each row becomes one rule (HTTP method + URI pattern). */
  Map<String, List<PermissionConfig.PermissionRule>> convertToPermissionMappings(
      List<ApiPermission> apiPermissions) {
    return apiPermissions.stream()
        .collect(groupingBy(ApiPermission::getPermissionName, mapping(this::toRule, toList())));
  }

  private PermissionConfig.PermissionRule toRule(ApiPermission apiPermission) {
    PermissionConfig.PermissionRule rule = new PermissionConfig.PermissionRule();
    rule.setMethod(apiPermission.getHttpMethod());
    rule.setUri(apiPermission.getUriPattern());
    return rule;
  }
}
