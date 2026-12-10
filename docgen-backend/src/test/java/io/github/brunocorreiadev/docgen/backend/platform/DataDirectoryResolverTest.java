package io.github.brunocorreiadev.docgen.backend.platform;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DataDirectoryResolverTest {

  @TempDir Path home;

  @Test
  void linuxDefaultsToLocalShare() {
    Path resolved = resolver(OperatingSystem.LINUX, Map.of(), null).resolve();

    assertThat(resolved).isEqualTo(home.resolve(".local/share/docgen"));
  }

  @Test
  void linuxUsesAbsoluteXdgDataHome() {
    Path xdg = home.resolve("xdg-data");

    Path resolved =
        resolver(OperatingSystem.LINUX, Map.of("XDG_DATA_HOME", xdg.toString()), null).resolve();

    assertThat(resolved).isEqualTo(xdg.resolve("docgen"));
  }

  @Test
  void linuxIgnoresRelativeXdgDataHome() {
    Path resolved =
        resolver(OperatingSystem.LINUX, Map.of("XDG_DATA_HOME", "relative/dir"), null).resolve();

    assertThat(resolved).isEqualTo(home.resolve(".local/share/docgen"));
  }

  @Test
  void windowsUsesLocalAppData() {
    Path localAppData = home.resolve("AppDataLocal");

    Path resolved =
        resolver(OperatingSystem.WINDOWS, Map.of("LOCALAPPDATA", localAppData.toString()), null)
            .resolve();

    assertThat(resolved).isEqualTo(localAppData.resolve("DocGen"));
  }

  @Test
  void windowsFallsBackWhenLocalAppDataIsMissing() {
    Path resolved = resolver(OperatingSystem.WINDOWS, Map.of(), null).resolve();

    assertThat(resolved).isEqualTo(home.resolve("AppData/Local/DocGen"));
  }

  @Test
  void macosUsesApplicationSupport() {
    Path resolved = resolver(OperatingSystem.MACOS, Map.of(), null).resolve();

    assertThat(resolved).isEqualTo(home.resolve("Library/Application Support/DocGen"));
  }

  @Test
  void overrideWinsAndIsNormalized() {
    Path override = home.resolve("custom/../custom-data");

    Path resolved =
        resolver(OperatingSystem.LINUX, Map.of("XDG_DATA_HOME", "/ignored"), override.toString())
            .resolve();

    assertThat(resolved).isEqualTo(home.resolve("custom-data"));
  }

  @Test
  void blankOverrideIsIgnored() {
    Path resolved = resolver(OperatingSystem.MACOS, Map.of(), "   ").resolve();

    assertThat(resolved).isEqualTo(home.resolve("Library/Application Support/DocGen"));
  }

  private DataDirectoryResolver resolver(
      OperatingSystem os, Map<String, String> env, String override) {
    return new DataDirectoryResolver(os, env, home, override);
  }
}
