package io.github.brunocorreiadev.docgen.cli.doctor;

import io.github.brunocorreiadev.docgen.backend.platform.OperatingSystem;
import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.Properties;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The installed package this program runs from: the folder made by {@code package.sh}, with both
 * launchers, the Java runtime and the engine.
 *
 * @param launcher the program that was started
 * @param root the folder of the installation ({@code DocGen.app} on macOS)
 * @param application the folder with the jars, the engine and the lists written by the packaging
 */
public record Installation(Path launcher, Path root, Path application) {

  /** Set by the launchers that jpackage makes. */
  static final String LAUNCHER_PROPERTY = "jpackage.app-path";

  /**
   * SHA-256 of every jar and of every file of the engine and the legal notices. On macOS a dash
   * takes its place for the programs and the libraries: they get a new signature when the disk
   * image is made, after the list, and the system checks it each time it loads one.
   */
  static final String FILES = "docgen-files.sha256";

  private static final String SIGNED_LATER = "-";

  /** The version, the commit and the time of the build. */
  static final String BUILD = "docgen-build.properties";

  private static final Pattern FILE = Pattern.compile("(?<hash>[0-9a-f]{64}|-) [ *](?<path>.+)");

  /** Empty when DocGen runs from a build, as {@code java -jar} does. */
  public static Optional<Installation> find(
      UnaryOperator<String> properties, OperatingSystem system) {
    String started = properties.apply(LAUNCHER_PROPERTY);
    if (started == null || started.isBlank()) {
      return Optional.empty();
    }
    Path launcher = Path.of(started).toAbsolutePath().normalize();
    Path folder = launcher.getParent();
    if (folder == null) {
      return Optional.empty();
    }
    if (system == OperatingSystem.WINDOWS) {
      // docgen-cli.exe is beside DocGen.exe, and the command for the PATH is bin\docgen.exe: in
      // the folder of DocGen.exe, that name is the desktop's.
      boolean command = launcher.getFileName().toString().equalsIgnoreCase("docgen.exe");
      Path root = command && folder.getParent() != null ? folder.getParent() : folder;
      return Optional.of(new Installation(launcher, root, root.resolve("app")));
    }
    // Linux: bin/docgen-cli and lib/app. macOS: DocGen.app/Contents/MacOS/docgen-cli and app.
    Path above = folder.getParent();
    if (above == null || system == OperatingSystem.MACOS && above.getParent() == null) {
      return Optional.empty();
    }
    return Optional.of(
        system == OperatingSystem.MACOS
            ? new Installation(launcher, above.getParent(), above.resolve("app"))
            : new Installation(launcher, above, above.resolve("lib").resolve("app")));
  }

  /** The build the package says it is; empty properties when it does not say. */
  Properties build() {
    Properties build = new Properties();
    Path file = application.resolve(BUILD);
    if (Files.isRegularFile(file)) {
      try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
        build.load(reader);
      } catch (IOException | IllegalArgumentException e) {
        return new Properties();
      }
    }
    return build;
  }

  /**
   * How the installed files compare with the list written when the package was built.
   *
   * @param files how many files the list has
   * @param missing files that are gone, such as one an antivirus moved away
   * @param changed files whose content is not the packaged one
   */
  public record Integrity(int files, List<String> missing, List<String> changed) {

    public Integrity {
      missing = List.copyOf(missing);
      changed = List.copyOf(changed);
    }

    boolean intact() {
      return missing.isEmpty() && changed.isEmpty();
    }
  }

  /** Reads every file of the list; empty when the package has no list. */
  Optional<Integrity> verify() throws IOException {
    Path list = application.resolve(FILES);
    if (!Files.isRegularFile(list)) {
      return Optional.empty();
    }
    int files = 0;
    List<String> missing = new ArrayList<>();
    List<String> changed = new ArrayList<>();
    for (String line : Files.readAllLines(list, StandardCharsets.UTF_8)) {
      Matcher file = FILE.matcher(line);
      if (!file.matches()) {
        throw new IOException("not a line of a SHA-256 list");
      }
      files++;
      String name = file.group("path");
      Path path = application.resolve(name).normalize();
      if (!path.startsWith(application)) {
        throw new IOException("a path outside the application");
      }
      if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
        missing.add(name);
      } else if (!file.group("hash").equals(SIGNED_LATER)
          && !file.group("hash").equals(sha256(path))) {
        changed.add(name);
      }
    }
    return Optional.of(new Integrity(files, missing, changed));
  }

  private static String sha256(Path file) throws IOException {
    MessageDigest digest;
    try {
      digest = MessageDigest.getInstance("SHA-256");
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("Every Java runtime has SHA-256", e);
    }
    byte[] buffer = new byte[1 << 16];
    try (InputStream in = Files.newInputStream(file)) {
      for (int read = in.read(buffer); read >= 0; read = in.read(buffer)) {
        digest.update(buffer, 0, read);
      }
    }
    return HexFormat.of().formatHex(digest.digest());
  }
}
