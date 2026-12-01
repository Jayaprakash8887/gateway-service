package org.mdl.smartcare.gateway.config;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class DataSourceConfigTest {

  @Test
  void anR2dbcUrlFromTheDeployScriptsBecomesAJdbcUrl() {
    assertEquals("jdbc:postgresql://db:5432/admin_service",
        DataSourceConfig.jdbcUrl("r2dbc:postgresql://db:5432/admin_service"));
  }

  @Test
  void aJdbcUrlIsKept() {
    assertEquals("jdbc:postgresql://db:5432/admin_service",
        DataSourceConfig.jdbcUrl("jdbc:postgresql://db:5432/admin_service"));
  }
}
