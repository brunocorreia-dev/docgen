package io.github.brunocorreiadev.docgen.backend.platform;

import java.util.Locale;

/** Operating system families that DocGen distinguishes for platform-specific paths. */
public enum OperatingSystem {
  WINDOWS,
  MACOS,
  LINUX;

  /**
   * Maps the {@code os.name} system property to a family. Unknown Unix-like systems are treated as
   * Linux, which follows the XDG conventions.
   */
  public static OperatingSystem fromOsName(String osName) {
    String name = osName == null ? "" : osName.toLowerCase(Locale.ROOT);
    if (name.startsWith("windows")) {
      return WINDOWS;
    }
    if (name.startsWith("mac") || name.startsWith("darwin")) {
      return MACOS;
    }
    return LINUX;
  }

  public static OperatingSystem current() {
    return fromOsName(System.getProperty("os.name"));
  }
}
