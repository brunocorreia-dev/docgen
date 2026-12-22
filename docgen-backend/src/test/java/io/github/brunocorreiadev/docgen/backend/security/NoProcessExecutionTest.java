package io.github.brunocorreiadev.docgen.backend.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * DocGen never runs a command a model wrote (T-17, ADR 0015). Two classes start processes: {@code
 * EngineProcessManager}, the local engine, with a command from its own configuration; and {@code
 * CommandProcess}, what the user declared for a project. Checked on the sources, so new code cannot
 * start another one by accident.
 */
class NoProcessExecutionTest {

  private static final List<String> FORBIDDEN =
      List.of(
          "ProcessBuilder",
          "Runtime.getRuntime",
          ".exec(",
          "javax.script",
          "ScriptEngine",
          "ProcessHandle.of");

  private static final Set<String> ALLOWED =
      Set.of(
          "io/github/brunocorreiadev/docgen/backend/engine/EngineProcessManager.java",
          "io/github/brunocorreiadev/docgen/backend/commands/CommandProcess.java");

  @Test
  void onlyTheEngineManagerAndADeclaredCommandStartAProcess() throws IOException {
    Path sources = Path.of("src/main/java");
    try (Stream<Path> files = Files.walk(sources)) {
      List<String> offenders =
          files
              .filter(file -> file.toString().endsWith(".java"))
              .filter(file -> !ALLOWED.contains(relative(sources, file)))
              .flatMap(file ->
                  FORBIDDEN.stream()
                      .filter(read(file)::contains)
                      .map(call -> relative(sources, file) + ": " + call))
              .toList();
      assertThat(offenders).isEmpty();
    }
  }

  @Test
  void neitherOfThemUsesAShell() {
    for (String file : ALLOWED) {
      String text = read(Path.of("src/main/java").resolve(file));
      assertThat(text).as(file).contains("new ProcessBuilder(command");
      assertThat(text)
          .as(file)
          .doesNotContain("\"sh\"", "\"/bin/sh\"", "\"bash\"", "cmd.exe", "\"-c\"");
    }
  }

  private static String relative(Path root, Path file) {
    return root.relativize(file).toString().replace('\\', '/');
  }

  private static String read(Path file) {
    try {
      return Files.readString(file);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
