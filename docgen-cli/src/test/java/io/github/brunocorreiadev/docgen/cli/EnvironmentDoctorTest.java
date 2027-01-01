package io.github.brunocorreiadev.docgen.cli;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.brunocorreiadev.docgen.backend.ai.HardwareInfo;
import io.github.brunocorreiadev.docgen.backend.platform.OperatingSystem;
import io.github.brunocorreiadev.docgen.cli.doctor.Check;
import io.github.brunocorreiadev.docgen.cli.doctor.Check.State;
import io.github.brunocorreiadev.docgen.cli.doctor.EnvironmentDoctor;
import io.github.brunocorreiadev.docgen.cli.doctor.EnvironmentReport;
import io.github.brunocorreiadev.docgen.cli.doctor.Surroundings;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

/** What the diagnosis says about machines and packages that this one is not. */
class EnvironmentDoctorTest {

  private static final long MIB = 1024L * 1024;
  private static final long GIB = 1024 * MIB;

  @TempDir Path temp;

  private static HardwareInfo machine(OptionalLong freeDisk, HardwareInfo.Gpu... graphics) {
    return new HardwareInfo("Test Processor", 4, 8, 16 * GIB, 9 * GIB, List.of(graphics), freeDisk);
  }

  private EnvironmentReport examine(Surroundings surroundings, Map<String, String> environment) {
    CliRunner cli =
        new CliRunner(temp).env(CliContext.DATA_DIR_ENV, temp.resolve("data").toString());
    environment.forEach(cli::env);
    CliContext context =
        cli.context(new PrintWriter(new StringWriter()), new PrintWriter(new StringWriter()));
    return new EnvironmentDoctor(
            context,
            unexpected -> {
              throw new AssertionError("Without data there is no engine to start");
            },
            surroundings)
        .examine()
        .report();
  }

  private static Surroundings surroundings(
      OperatingSystem system, String architecture, Function<Path, HardwareInfo> hardware) {
    return new Surroundings(system, "Test System 1", architecture, name -> null, hardware);
  }

  private EnvironmentReport examine(Function<Path, HardwareInfo> hardware) {
    return examine(surroundings(OperatingSystem.LINUX, "amd64", hardware), Map.of());
  }

  @Test
  void whatTheSystemDoesNotSayIsUnknownAndNeverAGuess() {
    EnvironmentReport report =
        examine(folder -> {
          throw new IllegalStateException("no native library");
        });

    for (String id : List.of("processor", "ram", "graphics", "diskSpace")) {
      assertThat(report.check(id).state()).as(id).isEqualTo(State.UNKNOWN);
    }
    assertThat(report.machine().processor()).isNull();
    assertThat(report.machine().memoryBytes()).isNull();
    assertThat(report.machine().graphics()).isNull();
    assertThat(report.machine().architecture()).isEqualTo("amd64");
  }

  @Test
  void aGraphicsCardIsReportedOnlyWithTheMemoryTheSystemGives() {
    EnvironmentReport report =
        examine(folder ->
            machine(
                OptionalLong.of(50 * GIB),
                new HardwareInfo.Gpu("Card A", "Vendor", OptionalLong.of(8 * GIB)),
                new HardwareInfo.Gpu("Card B", "Vendor", OptionalLong.empty())));

    assertThat(report.check("graphics").detail())
        .isEqualTo("Card A (8.0 GiB, as the system reports it); Card B (memory unknown)");
    assertThat(report.machine().graphics().get(1).memoryBytes()).isNull();
    assertThat(examine(folder -> machine(OptionalLong.empty())).check("graphics").state())
        .isEqualTo(State.UNKNOWN);
  }

  @Test
  void aFullDiskIsNoticedBeforeItStopsDocGen() {
    assertThat(diskSpace(50 * GIB)).isEqualTo(State.OK);
    assertThat(diskSpace(500 * MIB)).isEqualTo(State.WARNING);
    assertThat(diskSpace(50 * MIB)).isEqualTo(State.ERROR);
  }

  private State diskSpace(long free) {
    return examine(folder -> machine(OptionalLong.of(free))).check("diskSpace").state();
  }

  /** The free space is that of the disk with the data, although its folder does not exist yet. */
  @Test
  void theDiskMeasuredIsTheOneOfTheData() {
    examine(folder -> {
      assertThat(folder).isEqualTo(temp);
      return machine(OptionalLong.of(GIB));
    });
  }

  @Test
  void saysWhenThereIsNoPackageForTheMachine() {
    assertThat(platform(OperatingSystem.WINDOWS, "amd64")).isEqualTo(State.OK);
    assertThat(platform(OperatingSystem.LINUX, "amd64")).isEqualTo(State.OK);
    assertThat(platform(OperatingSystem.MACOS, "aarch64")).isEqualTo(State.OK);
    assertThat(platform(OperatingSystem.MACOS, "x86_64")).isEqualTo(State.WARNING);
    assertThat(platform(OperatingSystem.LINUX, "aarch64")).isEqualTo(State.WARNING);
  }

  private State platform(OperatingSystem system, String architecture) {
    return examine(
            surroundings(system, architecture, folder -> machine(OptionalLong.of(50 * GIB))),
            Map.of())
        .check("platform")
        .state();
  }

  @Test
  void aFileThatWentMissingFromThePackageIsAnError() throws Exception {
    Path root = temp.resolve("DocGen App");
    Path application = Files.createDirectories(root.resolve("app"));
    Files.writeString(
        application.resolve("docgen-files.sha256"),
        "0".repeat(64) + "  engine/docgen-engine.exe\n");
    Files.writeString(
        application.resolve("docgen-build.properties"),
        "commit=0123456789abcdef0123456789abcdef01234567\nbuilt-at=2026-12-29T12:00:00Z\n");
    Surroundings installed =
        new Surroundings(
            OperatingSystem.WINDOWS,
            "Windows Test",
            "amd64",
            Map.of("jpackage.app-path", root.resolve("docgen-cli.exe").toString())::get,
            folder -> machine(OptionalLong.of(50 * GIB)));

    EnvironmentReport report = examine(installed, Map.of());

    Check installation = report.check("installation");
    assertThat(installation.state()).isEqualTo(State.ERROR);
    assertThat(installation.detail()).contains("engine/docgen-engine.exe");
    assertThat(report.overall()).isEqualTo(State.ERROR);
    assertThat(report.nextAction()).startsWith("Install DocGen again; your data stays.");
    assertThat(report.check("docgen").detail()).contains("build 0123456");
    assertThat(report.versions().builtAt()).isEqualTo("2026-12-29T12:00:00Z");
    assertThat(report.check("command").detail())
        .contains("\"" + root.resolve("docgen-cli.exe") + "\"");
  }

  @Test
  @EnabledOnOs(OS.WINDOWS)
  void warnsWhenTheCommandOpensTheDesktopApplication() throws Exception {
    Path root = Files.createDirectories(temp.resolve("DocGen-App"));
    Files.writeString(root.resolve("DocGen.exe"), "");
    Files.writeString(root.resolve("docgen-cli.exe"), "");

    Check command =
        examine(
                surroundings(
                    OperatingSystem.WINDOWS, "amd64", folder -> machine(OptionalLong.of(50 * GIB))),
                Map.of("Path", root.toString()))
            .check("command");

    assertThat(command.state()).isEqualTo(State.WARNING);
    assertThat(command.action()).contains("'bin' folder");
  }

  @Test
  void theActionsComeWithTheMostUrgentFirstAndOnlyOnce() {
    Check late = new Check("c", Check.Group.AI, "C", State.ERROR, "", "fix this");
    Check early = new Check("a", Check.Group.AI, "A", State.WARNING, "", "look at that");
    Check again = new Check("b", Check.Group.AI, "B", State.WARNING, "", "fix this");
    Check fine = new Check("d", Check.Group.AI, "D", State.OK, "", null);

    assertThat(EnvironmentDoctor.actions(List.of(early, again, fine, late)))
        .containsExactly("fix this", "look at that");
  }
}
