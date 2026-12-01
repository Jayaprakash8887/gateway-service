package org.mdl.smartcare.gateway.config;

import com.zaxxer.hikari.HikariDataSource;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.jdbc.autoconfigure.DataSourceProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The JDBC connection to the permissions database.
 *
 * <p>{@code DATABASE_URL} may be a JDBC URL ({@code jdbc:postgresql://...}) or the R2DBC URL the
 * gateway used before ({@code r2dbc:postgresql://...}). The deploy scripts still set the R2DBC form,
 * so it is turned into the JDBC form here.
 */
@Configuration
public class DataSourceConfig {

  private static final String R2DBC_PREFIX = "r2dbc:";

  @Bean
  @ConfigurationProperties("spring.datasource.hikari")
  public HikariDataSource dataSource(DataSourceProperties properties) {
    properties.setUrl(jdbcUrl(properties.getUrl()));
    return properties.initializeDataSourceBuilder().type(HikariDataSource.class).build();
  }

  /** The JDBC form of the URL: {@code r2dbc:postgresql://h/db} becomes {@code jdbc:postgresql://h/db}. */
  static String jdbcUrl(String url) {
    if (url != null && url.startsWith(R2DBC_PREFIX)) {
      return "jdbc:" + url.substring(R2DBC_PREFIX.length());
    }
    return url;
  }
}
