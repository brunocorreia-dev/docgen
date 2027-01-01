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
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.context.event.ApplicationEnvironmentPreparedEvent;
import org.springframework.context.ApplicationListener;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.MapPropertySource;

/**
 * Starts the Spring context of the DocGen application.
 *
 * <p>Used by the desktop and CLI modules after they have resolved the data directory and acquired
 * the single-instance lock (ADR 0013). The {@link RuntimeMode} decides process-level behaviour; the
 * services are the same in every mode. Only {@link RuntimeMode#SERVER} starts a web server (ADR
 * 0012).
 */
public final class DocGenBootstrap {

  public static final String DATA_DIR_PROPERTY = "docgen.data-dir";

  /** Name of the property source that holds what no configuration may override. */
  static final String PINNED_PROPERTY_SOURCE = "docgenRuntimeModePinned";

  private static final String WEB_APPLICATION_TYPE_PROPERTY = "spring.main.web-application-type";

  /**
   * Where the configuration files are: only inside DocGen. By default Spring Boot also reads {@code
   * application.yml} and {@code application.properties} from the folder the program is started in,
   * and DocGen is started inside the user's repositories, where those files belong to the project.
   */
  private static final String CONFIGURATION_LOCATION = "classpath:/";

  private static final Logger log = LoggerFactory.getLogger(DocGenBootstrap.class);

  private DocGenBootstrap() {}

  /** Starts the context for the desktop application, as before the runtime modes existed. */
  public static RunningApplication start(
      Class<?> primarySource, DataDirectory dataDirectory, String... args) {
    return start(primarySource, dataDirectory, RuntimeMode.DESKTOP, args);
  }

  /**
   * Starts the context.
   *
   * @param primarySource Spring configuration class (the desktop application, the CLI or a test
   *     config)
   * @param dataDirectory application data directory; logs are written under it
   * @param mode the interface that drives this instance
   * @param args command-line arguments
   */
  public static RunningApplication start(
      Class<?> primarySource, DataDirectory dataDirectory, RuntimeMode mode, String... args) {
    Objects.requireNonNull(primarySource, "primarySource");
    Objects.requireNonNull(dataDirectory, "dataDirectory");
    Objects.requireNonNull(mode, "mode");
    long startNanos = System.nanoTime();

    DatabaseKeyStore.StoredKey databaseKey = DatabaseEncryption.prepare(dataDirectory);
    ConfigurableApplicationContext context =
        new SpringApplicationBuilder(primarySource)
            .web(mode.webApplicationType())
            .headless(mode.headless())
            .properties(defaultProperties(dataDirectory, databaseKey.hex(), mode))
            .listeners(pinWebApplicationType(mode))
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
        "DocGen backend started in {} ms (mode: {}, data directory: {})",
        startupTime.toMillis(),
        mode,
        dataDirectory);
    return new RunningApplication(context, dataDirectory, startupTime);
  }

  /**
   * Puts the mode's web application type above every other property source.
   *
   * <p>Spring binds {@code spring.main.*} onto the application after the environment is prepared,
   * so a system property, an environment variable or a stray {@code application.yml} entry would
   * otherwise win over {@link SpringApplicationBuilder#web}. The CLI carries Spring Web for {@code
   * docgen serve}; without this pin, {@code SPRING_MAIN_WEBAPPLICATIONTYPE=servlet} would make a
   * plain {@code docgen project list} open a port. The listener runs after the configuration files
   * are loaded (it has the lowest order), and {@code addFirst} makes the source the strongest.
   */
  private static ApplicationListener<ApplicationEnvironmentPreparedEvent> pinWebApplicationType(
      RuntimeMode mode) {
    Map<String, Object> pinned =
        Map.of(
            WEB_APPLICATION_TYPE_PROPERTY,
            mode.webApplicationType().name().toLowerCase(Locale.ROOT));
    return event ->
        event
            .getEnvironment()
            .getPropertySources()
            .addFirst(new MapPropertySource(PINNED_PROPERTY_SOURCE, pinned));
  }

  static Map<String, Object> defaultProperties(
      DataDirectory dataDirectory, String databaseKey, RuntimeMode mode) {
    Map<String, Object> properties = new HashMap<>();
    // A default too: whoever runs DocGen can still name a file of their own, with a system property
    // or an environment variable. A file cannot, since none is read before this is known.
    properties.put("spring.config.location", CONFIGURATION_LOCATION);
    properties.put(DATA_DIR_PROPERTY, dataDirectory.root().toString());
    properties.put(RuntimeMode.PROPERTY, mode.name());
    properties.put("logging.file.name", dataDirectory.logFile().toString());
    properties.putAll(DatabaseSettings.springProperties(dataDirectory, databaseKey));
    // Default properties lose to application.yml, system properties and the environment, so a
    // developer can still turn the console log back on with -Dlogging.threshold.console=INFO.
    properties.putAll(mode.properties());
    return Map.copyOf(properties);
  }
}
