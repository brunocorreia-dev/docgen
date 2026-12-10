package io.github.brunocorreiadev.docgen.backend.platform;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class OperatingSystemTest {

  @ParameterizedTest
  @CsvSource({
    "Windows 11, WINDOWS",
    "Windows Server 2022, WINDOWS",
    "Mac OS X, MACOS",
    "Darwin, MACOS",
    "Linux, LINUX",
    "FreeBSD, LINUX",
    "'', LINUX"
  })
  void mapsOsNameToFamily(String osName, OperatingSystem expected) {
    assertThat(OperatingSystem.fromOsName(osName)).isEqualTo(expected);
  }

  @org.junit.jupiter.api.Test
  void nullOsNameFallsBackToLinux() {
    assertThat(OperatingSystem.fromOsName(null)).isEqualTo(OperatingSystem.LINUX);
  }
}
