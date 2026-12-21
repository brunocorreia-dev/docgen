package io.github.brunocorreiadev.docgen.backend.system;

import io.github.brunocorreiadev.docgen.backend.ai.ModelService;
import io.github.brunocorreiadev.docgen.backend.ai.OllamaStatus;
import io.github.brunocorreiadev.docgen.backend.concurrency.ThreadGuard;
import io.github.brunocorreiadev.docgen.backend.engine.EngineProcessManager;
import io.github.brunocorreiadev.docgen.backend.engine.EngineStatus;
import io.github.brunocorreiadev.docgen.backend.memory.MemoryService;
import io.github.brunocorreiadev.docgen.backend.memory.MemoryStatus;
import io.github.brunocorreiadev.docgen.backend.persistence.KeyProtection;
import io.github.brunocorreiadev.docgen.backend.system.ComponentStatus.Component;
import io.github.brunocorreiadev.docgen.backend.system.ComponentStatus.State;
import io.github.brunocorreiadev.docgen.backend.system.SystemStatus.Overall;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskService;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectService;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import java.util.List;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Reports the health of the Core and its dependencies (B2-T8), for {@code docgen status} and the
 * API's status endpoint.
 *
 * <p>Passive on purpose: it reports what each component is doing and never starts anything. The CLI
 * starts the engine first when it wants Ollama checked; the server keeps the engine running.
 */
@Service
public class SystemStatusService {

  private static final Logger log = LoggerFactory.getLogger(SystemStatusService.class);

  /** Seconds the database may take to confirm a connection. */
  private static final int DATABASE_CHECK_SECONDS = 2;

  private final DataSource dataSource;
  private final KeyProtection keyProtection;
  private final EngineProcessManager engine;
  private final ModelService models;
  private final ProjectService projects;
  private final TaskService tasks;
  private final MemoryService memory;
  private final Clock clock;

  SystemStatusService(
      DataSource dataSource,
      KeyProtection keyProtection,
      EngineProcessManager engine,
      ModelService models,
      ProjectService projects,
      TaskService tasks,
      MemoryService memory,
      Clock clock) {
    this.dataSource = dataSource;
    this.keyProtection = keyProtection;
    this.engine = engine;
    this.models = models;
    this.projects = projects;
    this.tasks = tasks;
    this.memory = memory;
    this.clock = clock;
  }

  public SystemStatus status() {
    ThreadGuard.requireNotUiThread("system status");
    ComponentStatus database = database();
    boolean databaseUp = database.state() == State.UP;
    long projectCount = databaseUp ? projects.count() : 0;
    long activeTasks = databaseUp ? tasks.countActive() : 0;
    EngineStatus engineStatus = engine.status();
    List<ComponentStatus> components =
        List.of(
            database,
            keyVault(),
            engine(engineStatus),
            modelProvider(engineStatus),
            memory(databaseUp));
    return new SystemStatus(
        overall(components), components, projectCount, activeTasks, clock.instant());
  }

  static Overall overall(List<ComponentStatus> components) {
    boolean coreDown =
        components.stream()
            .anyMatch(c ->
                (c.component() == Component.DATABASE || c.component() == Component.KEY_VAULT)
                    && c.state() == State.DOWN);
    if (coreDown) {
      return Overall.DOWN;
    }
    boolean degraded =
        components.stream().anyMatch(c -> c.state() == State.DOWN || c.state() == State.DEGRADED);
    return degraded ? Overall.DEGRADED : Overall.UP;
  }

  private ComponentStatus database() {
    try (Connection connection = dataSource.getConnection()) {
      return connection.isValid(DATABASE_CHECK_SECONDS)
          ? new ComponentStatus(Component.DATABASE, State.UP, null)
          : new ComponentStatus(Component.DATABASE, State.DOWN, "The connection is not valid.");
    } catch (SQLException e) {
      // The SQL message may name files of the data directory; it goes to the masked log only.
      log.warn("Database check failed", e);
      return new ComponentStatus(Component.DATABASE, State.DOWN, "The database does not answer.");
    }
  }

  /**
   * The database key is protected by a secret of the operating system, or only by the permissions
   * of its file: the second still works but a copy of the data directory opens the database.
   */
  private ComponentStatus keyVault() {
    return keyProtection.bySystem()
        ? new ComponentStatus(Component.KEY_VAULT, State.UP, keyProtection.id())
        : new ComponentStatus(
            Component.KEY_VAULT,
            State.DEGRADED,
            "No system keychain: the database key is protected only by file permissions.");
  }

  private static ComponentStatus engine(EngineStatus status) {
    return switch (status.state()) {
      case NOT_CONFIGURED -> new ComponentStatus(Component.ENGINE, State.DISABLED, status.detail());
      case STOPPED -> new ComponentStatus(Component.ENGINE, State.DOWN, "Not running.");
      case STARTING -> new ComponentStatus(Component.ENGINE, State.DEGRADED, "Starting.");
      case RESTARTING -> new ComponentStatus(Component.ENGINE, State.DEGRADED, status.detail());
      case AVAILABLE ->
          new ComponentStatus(
              Component.ENGINE,
              State.UP,
              status.engineVersion() == null ? null : "version " + status.engineVersion());
      case FAILED -> new ComponentStatus(Component.ENGINE, State.DOWN, status.detail());
    };
  }

  /**
   * The memory works without a vault (D-39): its notes are kept in the database. So no vault is
   * {@code DISABLED}, not a failure. A connected vault that cannot be reached (an unplugged disk)
   * is {@code DEGRADED}: the catalog still answers searches, writes are refused.
   */
  private ComponentStatus memory(boolean databaseUp) {
    if (!databaseUp) {
      return new ComponentStatus(Component.MEMORY, State.DOWN, "Needs the database.");
    }
    MemoryStatus.Vault vault = memory.snapshot().vault();
    if (vault == null) {
      return new ComponentStatus(
          Component.MEMORY,
          State.DISABLED,
          "No vault connected; notes are stored in the local database.");
    }
    return vault.available()
        ? new ComponentStatus(Component.MEMORY, State.UP, null)
        : new ComponentStatus(
            Component.MEMORY,
            State.DEGRADED,
            "The vault cannot be reached; searches use the last scan and writes are refused.");
  }

  /** Ollama is reached through the engine, so it can only be checked while the engine runs. */
  private ComponentStatus modelProvider(EngineStatus engineStatus) {
    if (engineStatus.state() == EngineStatus.State.NOT_CONFIGURED) {
      return new ComponentStatus(
          Component.MODEL_PROVIDER, State.DISABLED, "Needs the engine, which is not configured.");
    }
    if (!engineStatus.available()) {
      return new ComponentStatus(
          Component.MODEL_PROVIDER, State.DOWN, "Not checked: the engine is not running.");
    }
    OllamaStatus ollama = models.status();
    return switch (ollama.state()) {
      case AVAILABLE ->
          new ComponentStatus(
              Component.MODEL_PROVIDER,
              State.UP,
              ollama.provider() + (ollama.version() == null ? "" : " " + ollama.version()));
      case UNAVAILABLE ->
          new ComponentStatus(Component.MODEL_PROVIDER, State.DOWN, ollama.detail());
      case ENGINE_UNAVAILABLE ->
          new ComponentStatus(
              Component.MODEL_PROVIDER, State.DOWN, "Not checked: the engine is not running.");
    };
  }
}
