package io.github.brunocorreiadev.docgen.backend.bootstrap;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * DocGen is started inside the user's repositories, and a Spring project keeps its own {@code
 * application.yml} right there. Those files configure that project, never DocGen.
 *
 * <p>A separate JVM, because the folder a process is started in cannot be changed from inside it.
 */
class StartFolderTest {

  @TempDir Path temp;

  @Test
  void configurationFilesOfTheFolderDocGenIsStartedInAreNotRead() throws Exception {
    Path project = temp.resolve("project");
    // Every place where Spring Boot looks by default, each with a setting of its own.
    Map<String, String> files =
        new TreeMap<>(
            Map.of(
                "application.properties", "probe.properties=read",
                "application.yml", "probe.yml: read",
                "application-default.properties", "probe.profile=read",
                "config/application.properties", "probe.config=read",
                "config/team/application.yml", "probe.config-child: read"));
    for (Map.Entry<String, String> file : files.entrySet()) {
      Path path = project.resolve(file.getKey());
      Files.createDirectories(path.getParent());
      Files.writeString(path, file.getValue() + "\n");
    }

    List<String> settings =
        settings(
            project,
            List.of(),
            "probe.properties",
            "probe.yml",
            "probe.profile",
            "probe.config",
            "probe.config-child",
            "spring.application.name");

    assertThat(settings)
        .containsExactly(
            "probe.properties=null",
            "probe.yml=null",
            "probe.profile=null",
            "probe.config=null",
            "probe.config-child=null",
            // The configuration packaged with DocGen is still the one in use.
            "spring.application.name=docgen");
  }

  @Test
  void aFileTheUserNamesIsStillRead() throws Exception {
    Path project = Files.createDirectories(temp.resolve("project"));
    Path own = Files.writeString(temp.resolve("mine.properties"), "probe.own=read\n");

    List<String> settings =
        settings(
            project,
            List.of("-Dspring.config.additional-location=" + own.toUri()),
            "probe.own",
            "spring.application.name");

    assertThat(settings).containsExactly("probe.own=read", "spring.application.name=docgen");
  }

  /** Starts the Core in {@code folder} and returns the lines with the settings asked for. */
  private List<String> settings(Path folder, List<String> jvmOptions, String... names)
      throws IOException, InterruptedException {
    List<String> command = new ArrayList<>();
    command.add(Path.of(System.getProperty("java.home"), "bin", "java").toString());
    command.addAll(jvmOptions);
    command.add("-Ddocgen.key-vault=none");
    command.add("-cp");
    command.add(System.getProperty("java.class.path"));
    command.add(StartFolderProbe.class.getName());
    command.add(temp.resolve("data").toString());
    command.addAll(List.of(names));
    Path output = temp.resolve("output.txt");
    Process process =
        new ProcessBuilder(command)
            .directory(folder.toFile())
            .redirectErrorStream(true)
            .redirectOutput(output.toFile())
            .start();
    assertThat(process.waitFor(120, TimeUnit.SECONDS)).isTrue();
    List<String> lines = Files.readAllLines(output, StandardCharsets.UTF_8);
    assertThat(process.exitValue()).as(String.join("\n", lines)).isZero();
    return lines.stream()
        .filter(line -> List.of(names).stream().anyMatch(name -> line.startsWith(name + "=")))
        .toList();
  }
}
