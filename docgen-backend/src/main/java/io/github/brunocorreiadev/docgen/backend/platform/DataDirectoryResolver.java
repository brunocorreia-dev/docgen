package io.github.brunocorreiadev.docgen.backend.platform;

import java.nio.file.Path;
import java.util.Map;
import java.util.Objects;

/**
 * Resolves where DocGen stores its database, documents and logs.
 *
 * <table>
 *   <caption>Default locations</caption>
 *   <tr><th>OS</th><th>Location</th></tr>
 *   <tr><td>Linux</td><td>{@code $XDG_DATA_HOME/docgen}, default {@code ~/.local/share/docgen}</td></tr>
 *   <tr><td>Windows</td><td>{@code %LOCALAPPDATA%\DocGen}</td></tr>
 *   <tr><td>macOS</td><td>{@code ~/Library/Application Support/DocGen}</td></tr>
 * </table>
 *
 * <p>The system property {@value #OVERRIDE_PROPERTY} replaces the default, which is used by tests
 * and development runs.
 */
public final class DataDirectoryResolver {

  public static final String OVERRIDE_PROPERTY = "docgen.data-dir";

  private final OperatingSystem operatingSystem;
  private final Map<String, String> environment;
  private final Path userHome;
  private final String override;

  public DataDirectoryResolver(
      OperatingSystem operatingSystem,
      Map<String, String> environment,
      Path userHome,
      String override) {
    this.operatingSystem = Objects.requireNonNull(operatingSystem, "operatingSystem");
    this.environment = Map.copyOf(Objects.requireNonNull(environment, "environment"));
    this.userHome = Objects.requireNonNull(userHome, "userHome");
    this.override = override;
  }

  /** Resolver for the running JVM: current OS, environment, user home and override property. */
  public static DataDirectoryResolver forCurrentPlatform() {
    return new DataDirectoryResolver(
        OperatingSystem.current(),
        System.getenv(),
        Path.of(System.getProperty("user.home")),
        System.getProperty(OVERRIDE_PROPERTY));
  }

  /** Returns the absolute, normalized data directory path. Does not touch the file system. */
  public Path resolve() {
    if (isPresent(override)) {
      return Path.of(override).toAbsolutePath().normalize();
    }
    Path path =
        switch (operatingSystem) {
          case WINDOWS ->
              absoluteEnv("LOCALAPPDATA", userHome.resolve("AppData").resolve("Local"))
                  .resolve("DocGen");
          case MACOS ->
              userHome.resolve("Library").resolve("Application Support").resolve("DocGen");
          case LINUX ->
              absoluteEnv("XDG_DATA_HOME", userHome.resolve(".local").resolve("share"))
                  .resolve("docgen");
        };
    return path.toAbsolutePath().normalize();
  }

  /** Uses the environment variable only when it holds an absolute path, as XDG requires. */
  private Path absoluteEnv(String name, Path fallback) {
    String value = environment.get(name);
    if (isPresent(value)) {
      Path candidate = Path.of(value);
      if (candidate.isAbsolute()) {
        return candidate;
      }
    }
    return fallback;
  }

  private static boolean isPresent(String value) {
    return value != null && !value.isBlank();
  }
}
