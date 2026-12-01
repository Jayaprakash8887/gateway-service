package org.mdl.smartcare.gateway.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mdl.smartcare.gateway.model.ApiPermission;
import org.mdl.smartcare.gateway.repository.ApiPermissionRepository;
import org.mdl.smartcare.gateway.security.PermissionConfig;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class DatabasePermissionLoaderServiceTest {

  @Mock private ApiPermissionRepository repository;

  private PermissionConfig permissionConfig;
  private DatabasePermissionLoaderService loader;

  @BeforeEach
  void setUp() {
    permissionConfig = new PermissionConfig();
    permissionConfig.setEnabled(true);
    loader = new DatabasePermissionLoaderService(repository, permissionConfig);
  }

  @Test
  void startupLoadsThePermissions() {
    when(repository.findAllOrdered()).thenReturn(rows());

    loader.loadAtStartup();

    assertEquals(3, permissionConfig.getPermissionMappings().size());
  }

  @Test
  void startupFailsWhenTheTableIsEmpty() {
    when(repository.findAllOrdered()).thenReturn(List.of());

    assertThrows(IllegalStateException.class, loader::loadAtStartup);
  }

  @Test
  void startupFailsWhenTheTableCannotBeRead() {
    when(repository.findAllOrdered()).thenThrow(new RuntimeException("database down"));

    assertThrows(RuntimeException.class, loader::loadAtStartup);
  }

  @Test
  void nothingIsLoadedWhenAuthorizationIsOff() {
    permissionConfig.setEnabled(false);

    loader.loadAtStartup();
    loader.refresh();

    verifyNoInteractions(repository);
  }

  @Test
  void refreshReplacesThePermissions() {
    when(repository.findAllOrdered()).thenReturn(rows(), List.of(row("NEW_PERMISSION", "GET", "/x")));
    loader.loadAtStartup();

    loader.refresh();

    assertEquals(Map.of("NEW_PERMISSION", 1),
        Map.of("NEW_PERMISSION", permissionConfig.getPermissionMappings().get("NEW_PERMISSION").size()));
    assertEquals(1, permissionConfig.getPermissionMappings().size());
  }

  @Test
  void refreshKeepsThePermissionsWhenTheReadFails() {
    when(repository.findAllOrdered()).thenReturn(rows()).thenThrow(new RuntimeException("database down"));
    loader.loadAtStartup();
    Map<String, List<PermissionConfig.PermissionRule>> loaded = permissionConfig.getPermissionMappings();

    loader.refresh();

    assertSame(loaded, permissionConfig.getPermissionMappings());
  }

  @Test
  void refreshKeepsThePermissionsWhenTheTableIsEmpty() {
    when(repository.findAllOrdered()).thenReturn(rows(), List.of());
    loader.loadAtStartup();
    Map<String, List<PermissionConfig.PermissionRule>> loaded = permissionConfig.getPermissionMappings();

    loader.refresh();

    assertSame(loaded, permissionConfig.getPermissionMappings());
  }

  @Test
  void rowsAreGroupedByPermissionNameWithMethodAndUriKept() {
    Map<String, List<PermissionConfig.PermissionRule>> mappings = loader.convertToPermissionMappings(rows());

    assertEquals(3, mappings.size());
    List<PermissionConfig.PermissionRule> userRead = mappings.get("USER_READ");
    assertEquals(2, userRead.size());
    assertEquals("GET", userRead.get(0).getMethod());
    assertEquals("/admin/users/*", userRead.get(0).getUri());
    assertEquals("/admin/users", userRead.get(1).getUri());
    assertEquals("POST", mappings.get("USER_WRITE").get(0).getMethod());
    assertEquals(Map.of(), loader.convertToPermissionMappings(List.of()));
  }

  private static List<ApiPermission> rows() {
    return List.of(
        row("USER_READ", "GET", "/admin/users/*"),
        row("USER_READ", "GET", "/admin/users"),
        row("USER_WRITE", "POST", "/admin/users"),
        row("USER_DELETE", "DELETE", "/admin/users/*"));
  }

  private static ApiPermission row(String name, String method, String uri) {
    return new ApiPermission(name, method, uri);
  }
}
