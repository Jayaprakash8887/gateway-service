package org.mdl.smartcare.gateway.service.impl;

import static java.util.stream.Collectors.groupingBy;
import static java.util.stream.Collectors.mapping;
import static java.util.stream.Collectors.toList;

import java.util.List;
import java.util.Map;
import org.mdl.smartcare.gateway.model.ApiPermission;
import org.mdl.smartcare.gateway.repository.ApiPermissionRepository;
import org.mdl.smartcare.gateway.security.PermissionConfig;
import org.mdl.smartcare.gateway.service.DatabasePermissionLoaderService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

@Service
public class DatabasePermissionLoaderServiceImpl implements DatabasePermissionLoaderService {

  private static final Logger logger =
      LoggerFactory.getLogger(DatabasePermissionLoaderServiceImpl.class);

  private final ApiPermissionRepository permissionRepository;
  private final PermissionConfig permissionConfig;

  public DatabasePermissionLoaderServiceImpl(
      ApiPermissionRepository permissionRepository, PermissionConfig permissionConfig) {
    this.permissionRepository = permissionRepository;
    this.permissionConfig = permissionConfig;
  }

  /**
   * Loads the permissions from the database once the gateway has started. When the table is empty,
   * or the read fails, the permissions from the YAML configuration stay in use.
   */
  @Override
  @EventListener(ApplicationReadyEvent.class)
  public void loadPermissionsFromDatabase() {
    logger.info("Loading permissions from database...");
    List<ApiPermission> permissions;
    try {
      permissions = permissionRepository.findAllOrdered();
    } catch (RuntimeException e) {
      logger.error("Failed to load permissions from database. Using YAML configuration as fallback.", e);
      return;
    }
    if (permissions.isEmpty()) {
      logger.warn("No permissions found in database. Using YAML configuration as fallback.");
      return;
    }

    Map<String, List<PermissionConfig.PermissionRule>> permissionMappings =
        convertToPermissionMappings(permissions);
    permissionConfig.setPermissionMappings(permissionMappings);
    logger.info(
        "Successfully loaded {} permissions from database covering {} unique permission names",
        permissions.size(),
        permissionMappings.size());
  }

  /** Groups the rows by permission name; each row becomes one rule (HTTP method + URI pattern). */
  @Override
  public Map<String, List<PermissionConfig.PermissionRule>> convertToPermissionMappings(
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
