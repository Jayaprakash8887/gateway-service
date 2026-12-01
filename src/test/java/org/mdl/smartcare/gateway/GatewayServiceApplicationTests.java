package org.mdl.smartcare.gateway;

import org.junit.jupiter.api.Test;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.test.context.SpringBootTest;

// The gateway needs a database to start; the test uses an in-memory one.
@AutoConfigureTestDatabase
@SpringBootTest(properties = {"spring.sql.init.mode=always", "spring.sql.init.schema-locations=classpath:test-permissions.sql"})
class GatewayServiceApplicationTests {

  @Test
  void contextLoads() {}
}
