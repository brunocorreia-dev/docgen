package io.github.brunocorreiadev.docgen.backend.platform;

import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

/**
 * Finds the program that a bare name, such as {@code python}, stands for on Windows: the one in the
 * folders of the {@code PATH}, and nowhere else.
 *
 * <p>Windows itself looks in the folder of the running program and in the current one first, so the
 * name would mean another program depending on where DocGen was started. Linux and macOS look only
 * in the {@code PATH} and need none of this.
 */
public final class WindowsPrograms {

  private static final String DEFAULT_PATHEXT = ".com;.exe;.bat;.cmd";

  private WindowsPrograms() {}

  /**
   * The absolute path of the first match, in the order of the {@code PATH} and, inside a folder, in
   * the order of {@code PATHEXT}.
   *
   * @param name a name without a folder; its extension may be left out
   * @param environment the variables by name: {@code System::getenv}, which on Windows also finds
   *     the {@code PATH} when it is written {@code Path}
   */
  public static Optional<Path> find(String name, UnaryOperator<String> environment) {
    return first(fileNames(name, environment.apply("PATHEXT")), environment);
  }

  /** The same, for a name that has its extension: {@code PATHEXT} does not count. */
  public static Optional<Path> findFile(String name, UnaryOperator<String> environment) {
    return first(List.of(name), environment);
  }

  private static Optional<Path> first(List<String> files, UnaryOperator<String> environment) {
    List<String> names = files.stream().filter(WindowsPrograms::isBare).toList();
    return folders(environment.apply("PATH"))
        .flatMap(folder -> names.stream().map(folder::resolve))
        .filter(WindowsPrograms::isProgram)
        .findFirst();
  }

  /**
   * {@code C:python} is not: it leads out of the {@code PATH}, to the current folder of a drive.
   */
  private static boolean isBare(String name) {
    try {
      Path path = Path.of(name);
      return path.getRoot() == null && path.getNameCount() == 1;
    } catch (InvalidPathException e) {
      return false; // No file has this name.
    }
  }

  /** The name as it is counts only with an extension of a program: {@code python3.12} has none. */
  private static List<String> fileNames(String name, String pathExt) {
    String value = pathExt == null || pathExt.isBlank() ? DEFAULT_PATHEXT : pathExt;
    List<String> extensions =
        Stream.of(value.toLowerCase(Locale.ROOT).split(";"))
            .map(String::strip)
            .filter(extension -> !extension.isEmpty())
            .toList();
    boolean complete = extensions.stream().anyMatch(name.toLowerCase(Locale.ROOT)::endsWith);
    return Stream.concat(
            complete ? Stream.of(name) : Stream.empty(),
            extensions.stream().map(extension -> name + extension))
        .toList();
  }

  private static Stream<Path> folders(String path) {
    return Stream.of((path == null ? "" : path).split(";"))
        .map(entry -> entry.replace("\"", "")) // The command prompt accepts quotes around an entry.
        .flatMap(WindowsPrograms::folder);
  }

  /** Nothing for an empty or relative entry: it is another folder each time DocGen is started. */
  private static Stream<Path> folder(String entry) {
    try {
      Path folder = Path.of(entry);
      return folder.isAbsolute() ? Stream.of(folder) : Stream.empty();
    } catch (InvalidPathException e) {
      return Stream.empty(); // Not a folder; the other entries still count.
    }
  }

  /**
   * Not {@code isRegularFile}: the Python of the Microsoft Store is an alias, which Windows starts
   * but Java cannot open.
   */
  private static boolean isProgram(Path file) {
    return Files.exists(file, LinkOption.NOFOLLOW_LINKS) && !Files.isDirectory(file);
  }
}
