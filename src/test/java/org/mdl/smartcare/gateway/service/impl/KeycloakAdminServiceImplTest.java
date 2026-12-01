package org.mdl.smartcare.gateway.service.impl;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mdl.smartcare.gateway.config.KeycloakConfig;
import org.mdl.smartcare.gateway.keycloak.KeycloakAdminClient;
import org.mdl.smartcare.gateway.keycloak.KeycloakRole;
import org.mdl.smartcare.gateway.service.KeycloakAdminService.RoleInfo;
import org.mdl.smartcare.gateway.service.KeycloakAdminService.SyncResult;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class KeycloakAdminServiceImplTest {

  @Mock private KeycloakConfig keycloakConfig;

  @Mock private KeycloakAdminClient keycloakAdminClient;

  @InjectMocks private KeycloakAdminServiceImpl keycloakAdminService;

  @BeforeEach
  void setUp() {
    lenient().when(keycloakConfig.getTargetRealm()).thenReturn("test-realm");
  }

  @Test
  void testCreateOrUpdateRealmRole_WhenRoleExists_ShouldUpdateDescription() {
    // Arrange
    String roleName = "USER_READ";
    KeycloakRole existingRole =
        new KeycloakRole(roleName, "Old description", Map.of("k", List.of("v")));
    when(keycloakAdminClient.findRealmRole(roleName)).thenReturn(Optional.of(existingRole));

    // Act
    boolean result = keycloakAdminService.createOrUpdateRealmRole(roleName, "Updated description");

    // Assert: only the description changes, the role's other fields are sent back as they were
    assertTrue(result);
    verify(keycloakAdminClient)
        .updateRealmRole(roleName, existingRole.withDescription("Updated description"));
    verify(keycloakAdminClient, never()).createRealmRole(any());
  }

  @Test
  void testCreateOrUpdateRealmRole_WhenRoleExistsWithSameDescription_ShouldNotUpdate() {
    // Arrange
    String roleName = "USER_READ";
    String description = "Same description";
    when(keycloakAdminClient.findRealmRole(roleName))
        .thenReturn(Optional.of(KeycloakRole.of(roleName, description)));

    // Act
    boolean result = keycloakAdminService.createOrUpdateRealmRole(roleName, description);

    // Assert
    assertTrue(result);
    verify(keycloakAdminClient, never()).updateRealmRole(anyString(), any());
  }

  @Test
  void testCreateOrUpdateRealmRole_WhenRoleNotExists_ShouldCreate() {
    // Arrange
    String roleName = "NEW_ROLE";
    String description = "New role description";
    when(keycloakAdminClient.findRealmRole(roleName)).thenReturn(Optional.empty());

    // Act
    boolean result = keycloakAdminService.createOrUpdateRealmRole(roleName, description);

    // Assert
    assertTrue(result);
    verify(keycloakAdminClient).createRealmRole(KeycloakRole.of(roleName, description));
  }

  @Test
  void testCreateOrUpdateRealmRole_WhenCreateFails_ShouldReturnFalse() {
    // Arrange
    String roleName = "NEW_ROLE";
    when(keycloakAdminClient.findRealmRole(roleName)).thenReturn(Optional.empty());
    doThrow(new RuntimeException("Create failed")).when(keycloakAdminClient).createRealmRole(any());

    // Act
    boolean result = keycloakAdminService.createOrUpdateRealmRole(roleName, "New role description");

    // Assert
    assertFalse(result);
  }

  @Test
  void syncRolesToKeycloak_deletesOnlyRolesThatAreNotInTheDatabaseAndAreNotSystemRoles() {
    when(keycloakAdminClient.findRealmRole(anyString())).thenReturn(Optional.empty());
    when(keycloakAdminClient.listRealmRoles())
        .thenReturn(
            List.of(
                KeycloakRole.of("USER_READ", null),
                KeycloakRole.of("OLD_ROLE", null),
                KeycloakRole.of("default-roles-test-realm", null),
                KeycloakRole.of("offline_access", null),
                KeycloakRole.of("uma_authorization", null)));

    SyncResult result =
        keycloakAdminService.syncRolesToKeycloak(List.of(new RoleInfo("USER_READ", "Allows: x")));

    assertEquals(1, result.getSuccessCount());
    assertEquals(0, result.getFailureCount());
    assertEquals(1, result.getDeletedCount());
    verify(keycloakAdminClient).deleteRealmRole("OLD_ROLE");
    verify(keycloakAdminClient, times(1)).deleteRealmRole(anyString());
  }

  @Test
  void syncRolesToKeycloak_failsWhenKeycloakCannotBeRead() {
    when(keycloakAdminClient.findRealmRole(anyString()))
        .thenThrow(new IllegalStateException("Keycloak is down"));

    List<RoleInfo> roles = List.of(new RoleInfo("USER_READ", "Allows: x"));
    RuntimeException e =
        assertThrows(RuntimeException.class, () -> keycloakAdminService.syncRolesToKeycloak(roles));
    assertTrue(e.getMessage().contains("Keycloak is down"));
  }

  @Test
  void getAllRealmRoles_returnsTheRoleNames() {
    when(keycloakAdminClient.listRealmRoles())
        .thenReturn(List.of(KeycloakRole.of("A", null), KeycloakRole.of("B", null)));

    assertEquals(List.of("A", "B"), keycloakAdminService.getAllRealmRoles());
  }

  @Test
  void getAllRealmRoles_returnsNoRolesWhenKeycloakFails() {
    when(keycloakAdminClient.listRealmRoles()).thenThrow(new IllegalStateException("down"));

    assertEquals(List.of(), keycloakAdminService.getAllRealmRoles());
  }

  @Test
  void testConnection_isTrueWhenKeycloakAnswers() {
    assertTrue(keycloakAdminService.testConnection());
  }

  @Test
  void testConnection_isFalseWhenKeycloakFails() {
    doThrow(new IllegalStateException("down")).when(keycloakAdminClient).checkConnection();

    assertFalse(keycloakAdminService.testConnection());
  }
}
