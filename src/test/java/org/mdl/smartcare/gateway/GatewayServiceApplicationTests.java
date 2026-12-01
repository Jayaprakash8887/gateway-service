package org.mdl.smartcare.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.health.registry.HealthContributorRegistry;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.test.context.SpringBootTest;

// The gateway needs a database to start; the test uses an in-memory one.
@AutoConfigureTestDatabase
@SpringBootTest(properties = {"spring.sql.init.mode=always", "spring.sql.init.schema-locations=classpath:test-permissions.sql"})
class GatewayServiceApplicationTests {

  @Autowired HealthContributorRegistry healthContributors;

  @Test
  void contextLoads() {}

  // A database outage must not make the health DOWN: Kubernetes would restart a gateway that is
  // still serving, and the new pod would not start without the database.
  @Test
  void databaseIsNotPartOfHealth() {
    assertThat(healthContributors.getContributor("db")).isNull();
  }
}
