package io.github.brunocorreiadev.docgen.cli.doctor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.brunocorreiadev.docgen.backend.platform.OperatingSystem;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class InstallationTest {

  /** A space and an accent, as in a real user folder. */
  @TempDir(factory = AwkwardFolder.class)
  Path temp;

  private Installation installed(Path launcher, OperatingSystem system) {
    return Installation.find(
            Map.of(Installation.LAUNCHER_PROPERTY, launcher.toString())::get, system)
        .orElseThrow();
  }

  @Test
  void knowsWhereEachSystemPutsThePackage() {
    Path windows = temp.resolve("DocGen-App");
    assertThat(installed(windows.resolve("docgen-cli.exe"), OperatingSystem.WINDOWS))
        .isEqualTo(
            new Installation(windows.resolve("docgen-cli.exe"), windows, windows.resolve("app")));
    Path command = windows.resolve("bin").resolve("docgen.exe");
    assertThat(installed(command, OperatingSystem.WINDOWS))
        .isEqualTo(new Installation(command, windows, windows.resolve("app")));
    Path awkward = temp.resolve("bin");
    assertThat(installed(awkward.resolve("docgen-cli.exe"), OperatingSystem.WINDOWS).root())
        .isEqualTo(awkward);

    Path linux = temp.resolve("opt").resolve("docgen");
    Path linuxLauncher = linux.resolve("bin").resolve("docgen-cli");
    assertThat(installed(linuxLauncher, OperatingSystem.LINUX))
        .isEqualTo(new Installation(linuxLauncher, linux, linux.resolve("lib").resolve("app")));

    Path mac = temp.resolve("DocGen.app");
    Path contents = mac.resolve("Contents");
    Path macLauncher = contents.resolve("MacOS").resolve("docgen-cli");
    assertThat(installed(macLauncher, OperatingSystem.MACOS))
        .isEqualTo(new Installation(macLauncher, mac, contents.resolve("app")));
  }

  @Test
  void aBuildIsNotAnInstallation() {
    assertThat(Installation.find(name -> null, OperatingSystem.LINUX)).isEmpty();
    assertThat(Installation.find(name -> " ", OperatingSystem.WINDOWS)).isEmpty();
  }

  @Test
  void comparesEveryFileWithTheList() throws Exception {
    Installation installation = packaged();
    assertThat(installation.verify().orElseThrow())
        .satisfies(result -> assertThat(result.files()).isEqualTo(3))
        .satisfies(result -> assertThat(result.intact()).isTrue());

    Files.delete(installation.application().resolve("engine/docgen-engine.exe"));
    Files.writeString(installation.application().resolve("docgen.jar"), "something else");

    Installation.Integrity damaged = installation.verify().orElseThrow();
    assertThat(damaged.intact()).isFalse();
    assertThat(damaged.missing()).containsExactly("engine/docgen-engine.exe");
    assertThat(damaged.changed()).containsExactly("docgen.jar");
  }

  /** On macOS the programs and the libraries get a new signature after the list is written. */
  @Test
  void aFileListedWithoutAHashOnlyHasToExist() throws Exception {
    Installation installation = packaged();
    Path list = installation.application().resolve(Installation.FILES);
    Files.writeString(
        list,
        Files.readString(list)
            .replaceAll("(?m)^[0-9a-f]{64}(  engine/docgen-engine\\.exe)$", "-$1"));
    Path program = installation.application().resolve("engine/docgen-engine.exe");

    Files.writeString(program, "the same program with another signature");
    assertThat(installation.verify().orElseThrow())
        .satisfies(result -> assertThat(result.files()).isEqualTo(3))
        .satisfies(result -> assertThat(result.intact()).isTrue());

    Files.delete(program);
    assertThat(installation.verify().orElseThrow().missing())
        .containsExactly("engine/docgen-engine.exe");
  }

  @Test
  void withoutAListThereIsNothingToCompare() throws Exception {
    Installation installation = packaged();
    Files.delete(installation.application().resolve(Installation.FILES));

    assertThat(installation.verify()).isEmpty();
  }

  @Test
  void refusesAListThatPointsOutsideOrIsNotAList() throws Exception {
    Installation installation = packaged();
    Path list = installation.application().resolve(Installation.FILES);

    Files.writeString(list, "0".repeat(64) + "  ../../secret.txt\n");
    assertThatThrownBy(installation::verify).isInstanceOf(IOException.class);

    Files.writeString(list, "not a list\n");
    assertThatThrownBy(installation::verify).isInstanceOf(IOException.class);
  }

  @Test
  void readsWhichBuildItIsAndLivesWithoutIt() throws Exception {
    Installation installation = packaged();
    assertThat(installation.build()).isEmpty();

    Files.writeString(
        installation.application().resolve(Installation.BUILD),
        "version=0.1.0\ncommit=0123456789abcdef0123456789abcdef01234567\n");

    assertThat(installation.build())
        .containsEntry("version", "0.1.0")
        .containsEntry("commit", "0123456789abcdef0123456789abcdef01234567");
  }

  /** The layout of the Windows package, with a list as {@code package.sh} writes it. */
  private Installation packaged() throws Exception {
    Path root = temp.resolve("DocGen-App");
    Path application = Files.createDirectories(root.resolve("app"));
    StringBuilder list = new StringBuilder();
    for (String name :
        new String[] {"docgen.jar", "engine/docgen-engine.exe", "legal/Aviso é.txt"}) {
      Path file = application.resolve(name);
      Files.createDirectories(file.getParent());
      byte[] content = ("content of " + name).getBytes(StandardCharsets.UTF_8);
      Files.write(file, content);
      list.append(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content)))
          .append("  ")
          .append(name)
          .append('\n');
    }
    Files.writeString(application.resolve(Installation.FILES), list);
    return installed(root.resolve("docgen-cli.exe"), OperatingSystem.WINDOWS);
  }
}
