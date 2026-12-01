package org.mdl.smartcare.gateway.repository;

import static org.junit.jupiter.api.Assertions.*;

import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mdl.smartcare.gateway.model.ApiPermission;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;

/** The entity mapping and the ordered query, on H2 with a table made from the entity. */
@DataJpaTest(
    properties = {
      "spring.jpa.hibernate.ddl-auto=create-drop",
      "spring.jpa.properties.jakarta.persistence.database-product-name=H2",
      "spring.jpa.properties.hibernate.boot.allow_jdbc_metadata_access=true"
    })
class ApiPermissionRepositoryTest {

  @Autowired private ApiPermissionRepository repository;

  @Test
  void readsEveryRowOrderedByNameAndMethodAndFillsEveryField() {
    save("USER_WRITE", "POST", "/api/users/**");
    save("USER_READ", "GET", "/api/users/**");
    ApiPermission delete = save("USER_READ", "DELETE", "/api/users/{id}");

    List<ApiPermission> permissions = repository.findAllOrdered();

    assertEquals(List.of("USER_READ:DELETE", "USER_READ:GET", "USER_WRITE:POST"),
        permissions.stream().map(p -> p.getPermissionName() + ":" + p.getHttpMethod()).toList());
    ApiPermission first = permissions.get(0);
    assertEquals(delete.getId(), first.getId());
    assertEquals("/api/users/{id}", first.getUriPattern());
    assertEquals("Users", first.getResourceCategory());
    assertEquals("Delete a user", first.getDescription());
    assertNotNull(first.getCreatedAt());
    assertNotNull(first.getUpdatedAt());
  }

  @Test
  void anEmptyTableGivesNoPermissions() {
    assertEquals(List.of(), repository.findAllOrdered());
  }

  private ApiPermission save(String name, String method, String uri) {
    ApiPermission permission = new ApiPermission(name, method, uri);
    permission.setDescription("DELETE".equals(method) ? "Delete a user" : "Other");
    permission.setResourceCategory("Users");
    permission.setCreatedAt(LocalDateTime.now());
    permission.setUpdatedAt(LocalDateTime.now());
    return repository.saveAndFlush(permission);
  }
}
