package org.mdl.smartcare.gateway.service.impl;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.mdl.smartcare.gateway.config.KeycloakConfig;
import org.mdl.smartcare.gateway.constants.GatewayConstants;
import org.mdl.smartcare.gateway.keycloak.KeycloakAdminClient;
import org.mdl.smartcare.gateway.keycloak.KeycloakRole;
import org.mdl.smartcare.gateway.service.KeycloakAdminService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service
public class KeycloakAdminServiceImpl implements KeycloakAdminService {

  private static final Logger logger = LoggerFactory.getLogger(KeycloakAdminServiceImpl.class);

  @Autowired private KeycloakConfig keycloakConfig;

  @Autowired private KeycloakAdminClient keycloakAdminClient;

  @Override
  public boolean createOrUpdateRealmRole(String roleName, String description) {
    // Idempotency check: update the role when it exists, create it when it does not.
    Optional<KeycloakRole> existingRole = keycloakAdminClient.findRealmRole(roleName);

    if (existingRole.isPresent()) {
      if (!description.equals(existingRole.get().description())) {
        keycloakAdminClient.updateRealmRole(
            roleName, existingRole.get().withDescription(description));
        logger.info(GatewayConstants.LogMessages.KEYCLOAK_ROLE_UPDATED, roleName);
      } else {
        logger.info(GatewayConstants.LogMessages.KEYCLOAK_ROLE_EXISTS, roleName);
      }
      return true;
    }

    try {
      keycloakAdminClient.createRealmRole(KeycloakRole.of(roleName, description));
      logger.info(GatewayConstants.LogMessages.KEYCLOAK_ROLE_CREATED, roleName);
      return true;
    } catch (Exception createEx) {
      logger.error("Failed to create Keycloak role: {}", roleName, createEx);
      return false;
    }
  }

  @Override
  public SyncResult syncRolesToKeycloak(List<RoleInfo> roles) {
    int successCount = 0;
    int failureCount = 0;
    int deletedCount = 0;
    List<String> failedRoles = new ArrayList<>();

    try {
      // Step 1: Create or update roles from database
      logger.info("Step 1: Creating/updating {} roles in Keycloak...", roles.size());
      for (RoleInfo roleInfo : roles) {
        boolean success = createOrUpdateRealmRole(roleInfo.getName(), roleInfo.getDescription());
        if (success) {
          successCount++;
        } else {
          failureCount++;
          failedRoles.add(roleInfo.getName());
        }
      }

      // Step 2: Delete roles that exist in Keycloak but not in database
      logger.info("Step 2: Checking for roles to delete in Keycloak...");
      deletedCount = deleteRolesNotInDatabase(roles);

      logger.info(GatewayConstants.LogMessages.KEYCLOAK_SYNC_COMPLETED, successCount, failureCount);
      return new SyncResult(successCount, failureCount, deletedCount, failedRoles);

    } catch (Exception e) {
      logger.error("Failed to sync roles to Keycloak. Error: {}", e.getMessage(), e);
      throw new RuntimeException("Keycloak sync failed: " + e.getMessage(), e);
    }
  }

  /**
   * Delete realm roles that exist in Keycloak but not in database
   *
   * @param databaseRoles List of roles from database
   * @return Number of roles deleted
   */
  private int deleteRolesNotInDatabase(List<RoleInfo> databaseRoles) {
    int deletedCount = 0;

    try {
      // Get all current roles from Keycloak
      List<KeycloakRole> keycloakRoles = keycloakAdminClient.listRealmRoles();

      // Build set of database role names for quick lookup
      Set<String> databaseRoleNames = new HashSet<>();
      for (RoleInfo roleInfo : databaseRoles) {
        databaseRoleNames.add(roleInfo.getName());
      }

      // Define system roles that should never be deleted
      Set<String> systemRoles =
          Set.of(
              GatewayConstants.Keycloak.ROLE_PREFIX_DEFAULT
                  + keycloakConfig.getTargetRealm().toLowerCase(),
              GatewayConstants.Keycloak.ROLE_OFFLINE_ACCESS,
              GatewayConstants.Keycloak.ROLE_UMA_AUTHORIZATION);

      // Delete roles that are in Keycloak but not in database (and not system roles)
      for (KeycloakRole keycloakRole : keycloakRoles) {
        String roleName = keycloakRole.name();

        // Skip system roles
        if (systemRoles.contains(roleName)) {
          continue;
        }

        // Skip roles that start with system prefixes
        if (roleName.startsWith(GatewayConstants.Keycloak.ROLE_PREFIX_DEFAULT)
            || roleName.startsWith(GatewayConstants.Keycloak.ROLE_PREFIX_OFFLINE)
            || roleName.startsWith(GatewayConstants.Keycloak.ROLE_PREFIX_UMA)) {
          continue;
        }

        // If role exists in Keycloak but not in database, delete it
        if (!databaseRoleNames.contains(roleName)) {
          try {
            keycloakAdminClient.deleteRealmRole(roleName);
            logger.info(GatewayConstants.LogMessages.KEYCLOAK_ROLE_DELETED, roleName);
            deletedCount++;
          } catch (Exception deleteEx) {
            logger.warn(
                GatewayConstants.LogMessages.KEYCLOAK_ROLE_DELETE_FAILED,
                roleName,
                deleteEx.getMessage());
          }
        }
      }

      if (deletedCount > 0) {
        logger.info("Deleted {} roles from Keycloak that are not in database", deletedCount);
      } else {
        logger.info("No roles to delete from Keycloak");
      }

    } catch (Exception e) {
      logger.error("Error while checking for roles to delete", e);
    }

    return deletedCount;
  }

  @Override
  public List<String> getAllRealmRoles() {
    try {
      List<String> roleNames = new ArrayList<>();
      for (KeycloakRole role : keycloakAdminClient.listRealmRoles()) {
        roleNames.add(role.name());
      }

      logger.info("Retrieved {} realm roles from Keycloak", roleNames.size());
      return roleNames;
    } catch (Exception e) {
      logger.error("Error retrieving realm roles from Keycloak", e);
      return new ArrayList<>();
    }
  }

  @Override
  public boolean testConnection() {
    try {
      keycloakAdminClient.checkConnection(); // This will throw if connection fails
      logger.info("Keycloak connection test successful");
      return true;
    } catch (Exception e) {
      logger.error("Keycloak connection test failed", e);
      return false;
    }
  }
}
