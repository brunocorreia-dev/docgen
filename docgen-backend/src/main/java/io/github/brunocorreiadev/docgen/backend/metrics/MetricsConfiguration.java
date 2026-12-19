package io.github.brunocorreiadev.docgen.backend.metrics;

import io.github.brunocorreiadev.docgen.backend.concurrency.BackgroundTaskExecutor;
import io.github.brunocorreiadev.docgen.backend.engine.EngineProcessManager;
import io.github.brunocorreiadev.docgen.backend.engine.EngineStatus;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Hooks startup retention pruning and engine readiness/restart metrics without touching UI. */
@Configuration(proxyBeanMethods = false)
class MetricsConfiguration {

  private static final Logger log = LoggerFactory.getLogger(MetricsConfiguration.class);

  @Bean
  ApplicationRunner metricsLifecycleHooks(
      MetricsService metrics, EngineProcessManager engine, BackgroundTaskExecutor tasks) {
    long startupNanos = System.nanoTime();
    AtomicBoolean firstReadyRecorded = new AtomicBoolean();
    engine.addStatusListener(status -> {
      if (status.state() == EngineStatus.State.AVAILABLE
          && firstReadyRecorded.compareAndSet(false, true)) {
        long readyMs =
            TimeUnit.NANOSECONDS.toMillis(Math.max(0L, System.nanoTime() - startupNanos));
        tasks.submit(() -> {
          metrics.recordEvent(
              UsageEventCategory.SYSTEM, UsageEventType.ENGINE_READY, null, null, readyMs, null);
          return null;
        });
      } else if (status.state() == EngineStatus.State.RESTARTING) {
        tasks.submit(() -> {
          metrics.recordEvent(
              UsageEventCategory.SYSTEM,
              UsageEventType.ENGINE_RESTARTED,
              "RESTARTING",
              null,
              null,
              null);
          return null;
        });
      }
    });
    // The retention prune runs before the application is up, as InterruptedOperationsRecovery
    // does: two deletes on the indexed occurred_at column, on Spring's startup thread (never the
    // UI thread). Run in the background, it raced any prune() right after startup for the same
    // rows. Metrics are optional, so a failure here does not stop the application.
    return args -> {
      try {
        metrics.prune();
      } catch (RuntimeException e) {
        log.warn("Could not prune usage metrics at startup: {}", e.toString());
      }
    };
  }
}
