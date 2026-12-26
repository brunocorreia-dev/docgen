package io.github.brunocorreiadev.docgen.backend.engine;

import static org.junit.jupiter.api.Assertions.fail;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.stream.Stream;

/** Engine commands for tests: the real Python engine of docgen-ai, or the Java stub. */
public final class TestEngines {

  /** CI sets this so that a missing engine environment fails the build instead of skipping. */
  static final String REQUIRE_ENGINE = "DOCGEN_REQUIRE_ENGINE";

  private TestEngines() {}

  public static Path repositoryRoot() {
    Path module = Path.of("").toAbsolutePath();
    Path root = module.getParent();
    if (root == null || !Files.isDirectory(root.resolve("contracts"))) {
      throw new IllegalStateException("tests must run from the docgen-backend module");
    }
    return root;
  }

  /** {@code python -m docgen_ai} from {@code docgen-ai/.venv} (created by {@code uv sync}). */
  public static List<String> pythonEngine() {
    Path venv = repositoryRoot().resolve("docgen-ai").resolve(".venv");
    Path python =
        Files.isDirectory(venv.resolve("Scripts"))
            ? venv.resolve("Scripts").resolve("python.exe")
            : venv.resolve("bin").resolve("python");
    if (!Files.isRegularFile(python)) {
      String reason = "no engine environment at " + venv + " (run: cd docgen-ai && uv sync)";
      if ("true".equals(System.getenv(REQUIRE_ENGINE))) {
        fail(reason);
      }
      assumeTrue(false, reason);
    }
    return List.of(python.toString(), "-m", "docgen_ai");
  }

  /** The real engine with its fake model provider: no Ollama needed. */
  public static List<String> fakeProviderEngine() {
    return Stream.concat(pythonEngine().stream(), Stream.of("--fake-provider")).toList();
  }

  static List<String> stub(String mode) {
    Path java = Path.of(System.getProperty("java.home"), "bin", "java");
    return List.of(
        java.toString(),
        "-cp",
        System.getProperty("java.class.path"),
        StubEngine.class.getName(),
        mode);
  }

  static EngineProperties properties(List<String> command) {
    return properties(command, 2, Duration.ofMillis(100), Duration.ofSeconds(30));
  }

  /** A manager whose engine runs in the folder for temporary files, never in the module's. */
  static EngineProcessManager manager(EngineProperties properties) {
    return new EngineProcessManager(properties, Path.of(System.getProperty("java.io.tmpdir")));
  }

  static EngineProperties properties(
      List<String> command, int maxRestarts, Duration backoff, Duration handshakeTimeout) {
    return new EngineProperties(
        command,
        null,
        false,
        handshakeTimeout,
        Duration.ofSeconds(2),
        Duration.ofSeconds(10),
        Duration.ofSeconds(30),
        Duration.ofSeconds(5),
        maxRestarts,
        backoff,
        null);
  }
}
