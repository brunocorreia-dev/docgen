package io.github.brunocorreiadev.docgen.backend.engine;

import io.github.brunocorreiadev.docgen.backend.concurrency.BackgroundTaskExecutor;
import io.github.brunocorreiadev.docgen.backend.platform.DataDirectory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(EngineProperties.class)
public class EngineConfiguration {

  private static final Logger log = LoggerFactory.getLogger(EngineConfiguration.class);

  /** Stopped with the Spring context: shutdown request, grace period, then kill. */
  @Bean(destroyMethod = "close")
  public EngineProcessManager engineProcessManager(
      EngineProperties properties, DataDirectory dataDirectory) {
    // The data directory is DocGen's own and only the user can write to it.
    return new EngineProcessManager(properties, dataDirectory.root());
  }

  /**
   * Starts the engine in the background once the application is up: the window and every feature
   * that does not need AI are usable while it starts, and also if it never does.
   */
  @Bean
  ApplicationRunner engineStarter(
      EngineProperties properties, EngineProcessManager engine, BackgroundTaskExecutor tasks) {
    return arguments -> {
      if (!properties.autostart()) {
        return;
      }
      if (engine.status().state() == EngineStatus.State.NOT_CONFIGURED) {
        log.info("Engine not configured: AI features are off ({})", engine.status().detail());
        return;
      }
      tasks.submit(engine::start);
    };
  }
}
