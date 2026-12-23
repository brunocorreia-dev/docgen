package io.github.brunocorreiadev.docgen.backend.bootstrap;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.brunocorreiadev.docgen.backend.TestBackendApplication;
import io.github.brunocorreiadev.docgen.backend.concurrency.BackgroundTaskExecutor;
import io.github.brunocorreiadev.docgen.backend.engine.EngineProperties;
import io.github.brunocorreiadev.docgen.backend.logging.LogFiles;
import io.github.brunocorreiadev.docgen.backend.platform.DataDirectory;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.LoggerFactory;
import org.springframework.util.ClassUtils;

class DocGenBootstrapTest {

  private static final String HEX_TOKEN =
      "3f9a1c0e7b6d5a4f3e2d1c0b9a8f7e6d5c4b3a2f1e0d9c8b7a6f5e4d3c2b1a09";

  @TempDir Path temp;

  @Test
  void startsAndStopsBackendWithoutJavaFx() throws IOException {
    DataDirectory dataDirectory = DataDirectory.ensureCreated(temp.resolve("data"));

    RunningApplication app = DocGenBootstrap.start(TestBackendApplication.class, dataDirectory);
    BackgroundTaskExecutor executor = app.context().getBean(BackgroundTaskExecutor.class);
    assertThat(app.isRunning()).isTrue();
    assertThat(app.context().getEnvironment().getProperty(DocGenBootstrap.DATA_DIR_PROPERTY))
        .isEqualTo(dataDirectory.root().toString());
    assertThat(ClassUtils.isPresent("javafx.application.Platform", null)).isFalse();

    app.close();

    assertThat(app.isRunning()).isFalse();
    assertThat(executor.isShutdown()).isTrue();
  }

  @Test
  void noWebServerOrSecurityOnTheClasspath() {
    // The Core never carries a web server (D-32): only docgen-api does, for the server mode.
    assertThat(
            Stream.of(
                "org.springframework.web.servlet.DispatcherServlet",
                "org.springframework.web.reactive.DispatcherHandler",
                "org.apache.catalina.startup.Tomcat",
                "org.eclipse.jetty.server.Server",
                "org.springframework.security.core.Authentication"))
        .noneMatch(className -> ClassUtils.isPresent(className, null));
  }

  @Test
  @EnabledOnOs(OS.LINUX)
  void startingTheBackendOpensNoListeningSocket() throws IOException {
    DataDirectory dataDirectory = DataDirectory.ensureCreated(temp.resolve("data"));
    Set<String> before = listeningSocketInodesOfThisProcess();

    try (RunningApplication app =
        DocGenBootstrap.start(TestBackendApplication.class, dataDirectory)) {
      Set<String> during = listeningSocketInodesOfThisProcess();
      during.removeAll(before);

      assertThat(app.isRunning()).isTrue();
      assertThat(during).as("listening sockets opened by the backend").isEmpty();
    }
  }

  @Test
  @EnabledOnOs(OS.LINUX)
  void socketCheckDetectsAListeningSocket() throws IOException {
    // Control test: proves the check above would catch a server socket.
    Set<String> before = listeningSocketInodesOfThisProcess();
    try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
      Set<String> during = listeningSocketInodesOfThisProcess();
      during.removeAll(before);

      assertThat(server.isBound()).isTrue();
      assertThat(during).hasSize(1);
    }
  }

  @Test
  void writesLogFileInDataDirectoryWithSecretsMasked() throws IOException {
    DataDirectory dataDirectory = DataDirectory.ensureCreated(temp.resolve("data"));

    try (RunningApplication ignored =
        DocGenBootstrap.start(TestBackendApplication.class, dataDirectory)) {
      LoggerFactory.getLogger("docgen.test")
          .info("engine replied to Bearer {} with token {}", "abc.def-ghi", HEX_TOKEN);
      assertThat(LogFiles.isOpen(dataDirectory.logFile())).isTrue();
    }

    // Closing must release the file; on Windows an open file keeps the data directory busy.
    assertThat(LogFiles.isOpen(dataDirectory.logFile())).isFalse();

    String log = Files.readString(dataDirectory.logFile(), StandardCharsets.UTF_8);
    assertThat(log).contains("engine replied to Bearer ****");
    assertThat(log).doesNotContain("abc.def-ghi").doesNotContain(HEX_TOKEN);
  }

  @Test
  void cliModeIsHeadlessAndLeavesTheEngineStopped() throws IOException {
    DataDirectory dataDirectory = DataDirectory.ensureCreated(temp.resolve("data"));
    // Spring only sets java.awt.headless when it is unset, as it is in a fresh CLI JVM; earlier
    // tests in this JVM may have set it.
    String previousHeadless = System.clearProperty("java.awt.headless");

    try (RunningApplication app =
        DocGenBootstrap.start(TestBackendApplication.class, dataDirectory, RuntimeMode.CLI)) {
      assertThat(app.context().getEnvironment().getProperty(RuntimeMode.PROPERTY)).isEqualTo("CLI");
      assertThat(System.getProperty("java.awt.headless")).isEqualTo("true");
      // The engine starts on demand in the CLI; nothing may launch it in the background.
      assertThat(app.context().getBean(EngineProperties.class).autostart()).isFalse();
      // The CLI owns the shutdown on Ctrl+C: Spring must not close the context on its own.
      assertThat(
              app.context()
                  .getEnvironment()
                  .getProperty("spring.main.register-shutdown-hook", Boolean.class))
          .isFalse();
      assertThat(
              app.context()
                  .getEnvironment()
                  .getProperty("logging.register-shutdown-hook", Boolean.class))
          .isFalse();
    } finally {
      if (previousHeadless == null) {
        System.clearProperty("java.awt.headless");
      } else {
        System.setProperty("java.awt.headless", previousHeadless);
      }
    }
  }

  @Test
  void desktopModeStillStartsTheEngineOnItsOwn() throws IOException {
    DataDirectory dataDirectory = DataDirectory.ensureCreated(temp.resolve("data"));

    try (RunningApplication app =
        DocGenBootstrap.start(TestBackendApplication.class, dataDirectory)) {
      assertThat(app.context().getEnvironment().getProperty(RuntimeMode.PROPERTY))
          .isEqualTo("DESKTOP");
      assertThat(app.context().getBean(EngineProperties.class).autostart()).isTrue();
    }
  }

  @Test
  void cliModeKeepsStandardOutputForTheCommand() throws IOException {
    // Scripts parse what a command prints; a log line on stdout would corrupt --output json.
    DataDirectory dataDirectory = DataDirectory.ensureCreated(temp.resolve("data"));
    PrintStream original = System.out;
    ByteArrayOutputStream captured = new ByteArrayOutputStream();
    System.setOut(new PrintStream(captured, true, StandardCharsets.UTF_8));
    try (RunningApplication ignored =
        DocGenBootstrap.start(TestBackendApplication.class, dataDirectory, RuntimeMode.CLI)) {
      LoggerFactory.getLogger("docgen.test").warn("cli log line that belongs in the file");
    } finally {
      System.setOut(original);
    }

    assertThat(captured.toString(StandardCharsets.UTF_8))
        .doesNotContain("cli log line that belongs in the file")
        .doesNotContain("DocGen backend started");
    assertThat(Files.readString(dataDirectory.logFile(), StandardCharsets.UTF_8))
        .contains("cli log line that belongs in the file")
        .contains("mode: CLI");
  }

  /** Inodes of TCP sockets in LISTEN state (st = 0A) that belong to this process. */
  private static Set<String> listeningSocketInodesOfThisProcess() throws IOException {
    Set<String> ownSockets = new HashSet<>();
    try (Stream<Path> fds = Files.list(Path.of("/proc/self/fd"))) {
      for (Path fd : fds.toList()) {
        try {
          String target = Files.readSymbolicLink(fd).toString();
          if (target.startsWith("socket:[")) {
            ownSockets.add(target.substring(8, target.length() - 1));
          }
        } catch (IOException fdClosedMeanwhile) {
          // ignore
        }
      }
    }
    Set<String> listening = new HashSet<>();
    for (String table : List.of("/proc/net/tcp", "/proc/net/tcp6")) {
      Path path = Path.of(table);
      if (!Files.exists(path)) {
        continue;
      }
      // Read once: the table is of the whole machine, and grows while other programs connect.
      List<String> lines = Files.readAllLines(path);
      for (String line : lines.subList(1, lines.size())) {
        String[] cols = line.trim().split("\\s+");
        if (cols.length > 9 && "0A".equals(cols[3]) && ownSockets.contains(cols[9])) {
          listening.add(cols[9]);
        }
      }
    }
    return listening;
  }
}
