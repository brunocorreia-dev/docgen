package io.github.brunocorreiadev.docgen.backend.bootstrap;

import io.github.brunocorreiadev.docgen.backend.metrics.MetricsService;
import io.github.brunocorreiadev.docgen.backend.metrics.UsageEventCategory;
import io.github.brunocorreiadev.docgen.backend.metrics.UsageEventType;
import io.github.brunocorreiadev.docgen.backend.persistence.DatabaseEncryption;
import io.github.brunocorreiadev.docgen.backend.persistence.DatabaseKeyStore;
import io.github.brunocorreiadev.docgen.backend.persistence.DatabaseSettings;
import io.github.brunocorreiadev.docgen.backend.platform.DataDirectory;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

/**
 * Starts the Spring context of the DocGen application.
 *
 * <p>Used by the desktop module after it has resolved the data directory and acquired the
 * single-instance lock (ADR 0002). Never starts a web server (D-01).
 */
public final class DocGenBootstrap {

  public static final String DATA_DIR_PROPERTY = "docgen.data-dir";

  private static final Logger log = LoggerFactory.getLogger(DocGenBootstrap.class);

  private DocGenBootstrap() {}

  /**
   * Starts the context.
   *
   * @param primarySource Spring configuration class (the desktop application or a test config)
   * @param dataDirectory application data directory; logs are written under it
   * @param args command-line arguments
   */
  public static RunningApplication start(
      Class<?> primarySource, DataDirectory dataDirectory, String... args) {
    Objects.requireNonNull(primarySource, "primarySource");
    Objects.requireNonNull(dataDirectory, "dataDirectory");
    long startNanos = System.nanoTime();

    DatabaseKeyStore.StoredKey databaseKey = DatabaseEncryption.prepare(dataDirectory);
    ConfigurableApplicationContext context =
        new SpringApplicationBuilder(primarySource)
            .web(WebApplicationType.NONE)
            .headless(false)
            .properties(defaultProperties(dataDirectory, databaseKey.hex()))
            // Services get the data directory as a bean instead of re-resolving it; the settings
            // screen shows how the database key is protected (ADR 0009).
            .initializers(starting -> {
              starting.getBeanFactory().registerSingleton("dataDirectory", dataDirectory);
              starting
                  .getBeanFactory()
                  .registerSingleton("keyProtection", databaseKey.protection());
            })
            .run(args);

    Duration startupTime = Duration.ofNanos(System.nanoTime() - startNanos);
    context
        .getBeanProvider(MetricsService.class)
        .ifAvailable(metrics ->
            metrics.recordEvent(
                UsageEventCategory.SYSTEM,
                UsageEventType.APP_STARTED,
                null,
                null,
                startupTime.toMillis(),
                null));
    log.info(
        "DocGen backend started in {} ms (data directory: {})",
        startupTime.toMillis(),
        dataDirectory);
    return new RunningApplication(context, dataDirectory, startupTime);
  }

  static Map<String, Object> defaultProperties(DataDirectory dataDirectory, String databaseKey) {
    Map<String, Object> properties = new HashMap<>();
    properties.put(DATA_DIR_PROPERTY, dataDirectory.root().toString());
    properties.put("logging.file.name", dataDirectory.logFile().toString());
    properties.putAll(DatabaseSettings.springProperties(dataDirectory, databaseKey));
    return Map.copyOf(properties);
  }
}
