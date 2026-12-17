package io.github.brunocorreiadev.docgen.backend.metrics;

import io.github.brunocorreiadev.docgen.backend.engine.EngineProcessManager;
import io.github.brunocorreiadev.docgen.backend.engine.EngineStatus;
import io.github.brunocorreiadev.docgen.backend.tasks.BackgroundTaskExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Hooks startup retention pruning and engine readiness/restart metrics without touching UI. */
@Configuration(proxyBeanMethods = false)
class MetricsConfiguration {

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
    return args ->
        tasks.submit(() -> {
          metrics.prune();
          return null;
        });
  }
}
