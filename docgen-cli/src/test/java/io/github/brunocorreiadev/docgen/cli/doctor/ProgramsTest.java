package io.github.brunocorreiadev.docgen.cli.doctor;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.brunocorreiadev.docgen.backend.platform.OperatingSystem;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

class ProgramsTest {

  @TempDir(factory = AwkwardFolder.class)
  Path temp;

  private Programs programs(OperatingSystem system, Map<String, String> environment) {
    return new Programs(system, Programs.variables(environment, system), temp);
  }

  private Path program(String name) throws IOException {
    Path file = temp.resolve(name);
    Files.createDirectories(file.getParent());
    Files.writeString(file, "");
    file.toFile().setExecutable(true);
    return file;
  }

  /** Only where a path has no colon of its own. */
  @Test
  @DisabledOnOs(OS.WINDOWS)
  void followsThePathInItsOrderAndSkipsWhatIsNotAFolderOfItsOwn() throws IOException {
    Path first = program("one/docgen");
    program("two/docgen");
    Files.createDirectories(temp.resolve("zero/docgen"));
    String path =
        String.join(
            File.pathSeparator,
            "",
            "relative",
            temp.resolve("zero").toString(),
            temp.resolve("one").toString(),
            temp.resolve("two").toString());

    assertThat(programs(OperatingSystem.LINUX, Map.of("PATH", path)).onPath("docgen"))
        .contains(first);
    assertThat(programs(OperatingSystem.LINUX, Map.of()).onPath("docgen")).isEmpty();
  }

  @Test
  void readsTheWindowsPathWhateverItsCase() throws IOException {
    Path command = program("bin/docgen.cmd");
    Map<String, String> environment =
        Map.of("Path", command.getParent().toString(), "PathExt", ".exe;.cmd");

    assertThat(programs(OperatingSystem.WINDOWS, environment).onPath("docgen")).contains(command);
  }

  /** In one folder, {@code docgen} is {@code DocGen.exe}: the desktop application. */
  @Test
  @EnabledOnOs(OS.WINDOWS)
  void windowsDoesNotTellTheTwoProgramsApart() throws IOException {
    Path desktop = program("DocGen-App/DocGen.exe");
    program("DocGen-App/docgen-cli.exe");
    Map<String, String> environment = Map.of("Path", desktop.getParent().toString());

    assertThat(programs(OperatingSystem.WINDOWS, environment).onPath("docgen"))
        .hasValueSatisfying(found -> assertThat(found).isEqualTo(desktop));
  }

  @Test
  void findsOllamaWhereItsWindowsInstallerPutsIt() throws IOException {
    Path ollama = program("Local/Programs/Ollama/ollama.exe");
    Map<String, String> environment = Map.of("LOCALAPPDATA", temp.resolve("Local").toString());

    assertThat(programs(OperatingSystem.WINDOWS, environment).ollama()).contains(ollama);
    assertThat(programs(OperatingSystem.WINDOWS, Map.of()).ollama()).isEmpty();
  }

  @Test
  void findsTheOllamaApplicationOfTheUserOnMacOs() throws IOException {
    Path application = Files.createDirectories(temp.resolve("Applications/Ollama.app"));
    if (!Files.exists(Path.of("/Applications/Ollama.app"))) {
      assertThat(programs(OperatingSystem.MACOS, Map.of()).ollama()).contains(application);
    }
  }
}
