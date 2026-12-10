package io.github.brunocorreiadev.docgen.backend.persistence;

import io.github.brunocorreiadev.docgen.backend.platform.DataDirectory;
import java.time.Clock;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

/**
 * Persistence wiring. Entities and repositories live in the backend packages, while the Spring
 * entry point of the application is in the desktop module, so both are declared explicitly.
 */
@Configuration(proxyBeanMethods = false)
@EntityScan(basePackages = PersistenceConfiguration.BACKEND_PACKAGE)
@EnableJpaRepositories(basePackages = PersistenceConfiguration.BACKEND_PACKAGE)
public class PersistenceConfiguration {

  static final String BACKEND_PACKAGE = "io.github.brunocorreiadev.docgen.backend";

  @Bean
  MigrationBackup migrationBackup(DataDirectory dataDirectory, Clock clock) {
    return new MigrationBackup(dataDirectory, clock);
  }
}
