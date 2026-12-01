package org.mdl.smartcare.gateway.service;

import java.util.List;
import java.util.Map;
import org.mdl.smartcare.gateway.model.ApiPermission;
import org.mdl.smartcare.gateway.security.PermissionConfig;

/** Loads the gateway's permissions from the database. */
public interface DatabasePermissionLoaderService {

  /** Load the permissions from the database. Runs once, when the gateway has started. */
  void loadPermissionsFromDatabase();

  /**
   * Convert database ApiPermission entities to PermissionConfig format
   *
   * @param apiPermissions List of ApiPermission from database
   * @return Map of permission name to list of PermissionRule
   */
  Map<String, List<PermissionConfig.PermissionRule>> convertToPermissionMappings(
      List<ApiPermission> apiPermissions);
}
