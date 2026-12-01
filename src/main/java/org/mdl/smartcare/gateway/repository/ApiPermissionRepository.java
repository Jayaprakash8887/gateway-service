package org.mdl.smartcare.gateway.repository;

import java.util.List;
import org.mdl.smartcare.gateway.model.ApiPermission;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

/**
 * The {@code api_permissions} table (Spring Data JPA).
 *
 * <p>The gateway reads it only at startup and on the admin permission sync. The reads block, so the
 * callers run them off the WebFlux event loop (on Reactor's {@code boundedElastic} threads).
 */
@Repository
public interface ApiPermissionRepository extends JpaRepository<ApiPermission, Long> {

  /** All permissions, ordered by permission name and HTTP method. */
  @Query("SELECT p FROM ApiPermission p ORDER BY p.permissionName, p.httpMethod")
  List<ApiPermission> findAllOrdered();
}
