package org.mdl.smartcare.gateway.repository;

import java.util.List;
import org.mdl.smartcare.gateway.model.ApiPermission;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Reads the {@code api_permissions} table with plain JDBC.
 *
 * <p>The gateway reads it only at startup and on the admin permission sync, so a blocking query is
 * enough. Callers run it off the WebFlux event loop (on Reactor's {@code boundedElastic} threads).
 */
@Repository
public class ApiPermissionRepository {

  private final JdbcClient jdbcClient;

  public ApiPermissionRepository(JdbcClient jdbcClient) {
    this.jdbcClient = jdbcClient;
  }

  /** All permissions, ordered by permission name and HTTP method. Blocks while it reads. */
  public List<ApiPermission> findAllOrdered() {
    return jdbcClient
        .sql("SELECT * FROM api_permissions ORDER BY permission_name, http_method")
        .query(ApiPermission.class)
        .list();
  }
}
