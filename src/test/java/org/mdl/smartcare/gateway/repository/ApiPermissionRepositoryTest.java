package org.mdl.smartcare.gateway.repository;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mdl.smartcare.gateway.model.ApiPermission;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/** Runs the real query against an in-memory H2 table shaped like {@code api_permissions}. */
class ApiPermissionRepositoryTest {

  private JdbcClient jdbcClient;
  private ApiPermissionRepository repository;

  @BeforeEach
  void setUp() {
    DriverManagerDataSource dataSource = new DriverManagerDataSource(
        "jdbc:h2:mem:perm" + System.nanoTime() + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1");
    jdbcClient = JdbcClient.create(dataSource);
    jdbcClient.sql(
            "CREATE TABLE api_permissions (id BIGINT PRIMARY KEY, permission_name VARCHAR(100),"
                + " http_method VARCHAR(10), uri_pattern VARCHAR(255), description VARCHAR(255),"
                + " resource_category VARCHAR(100), created_at TIMESTAMP, updated_at TIMESTAMP)")
        .update();
    repository = new ApiPermissionRepository(jdbcClient);
  }

  @Test
  void readsEveryRowOrderedByNameAndMethodAndFillsEveryField() {
    insert(1, "USER_WRITE", "POST", "/api/users/**");
    insert(2, "USER_READ", "GET", "/api/users/**");
    insert(3, "USER_READ", "DELETE", "/api/users/{id}");

    List<ApiPermission> permissions = repository.findAllOrdered();

    assertEquals(3, permissions.size());
    assertEquals(List.of("USER_READ:DELETE", "USER_READ:GET", "USER_WRITE:POST"),
        permissions.stream().map(p -> p.getPermissionName() + ":" + p.getHttpMethod()).toList());
    ApiPermission first = permissions.get(0);
    assertEquals(3L, first.getId());
    assertEquals("/api/users/{id}", first.getUriPattern());
    assertEquals("Users", first.getResourceCategory());
    assertEquals("desc 3", first.getDescription());
    assertNotNull(first.getCreatedAt());
    assertNotNull(first.getUpdatedAt());
  }

  @Test
  void anEmptyTableGivesNoPermissions() {
    assertEquals(List.of(), repository.findAllOrdered());
  }

  private void insert(long id, String name, String method, String uri) {
    jdbcClient.sql(
            "INSERT INTO api_permissions VALUES (?, ?, ?, ?, ?, 'Users', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)")
        .params(id, name, method, uri, "desc " + id)
        .update();
  }
}
