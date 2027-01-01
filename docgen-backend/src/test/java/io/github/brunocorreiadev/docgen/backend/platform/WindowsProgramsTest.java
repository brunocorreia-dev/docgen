package io.github.brunocorreiadev.docgen.backend.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

/** The rules of Windows, tested on every system: the variables are a parameter. */
class WindowsProgramsTest {

  private static final String PATHEXT = ".COM;.EXE;.BAT;.CMD";

  @TempDir Path temp;

  private Path first;
  private Path second;

  @BeforeEach
  void folders() throws IOException {
    first = Files.createDirectory(temp.resolve("first"));
    second = Files.createDirectory(temp.resolve("second tools"));
  }

  @Test
  void theFirstFolderOfThePathThatHasTheProgramWins() throws IOException {
    Path other = program(second, "python.exe");
    assertThat(find("python", first, second)).contains(other);

    Path python = program(first, "python.exe");
    assertThat(find("python", first, second)).contains(python).get().matches(Path::isAbsolute);
    assertThat(find("python", second, first)).contains(other);

    // The order of the folders counts before the one of the extensions.
    Path script = program(first, "tool.bat");
    program(second, "tool.exe");
    assertThat(find("tool", first, second)).contains(script);
  }

  @Test
  void pathextSaysWhichExtensionsCountAndInWhichOrder() throws IOException {
    Path script = program(first, "tool.bat");
    Path binary = program(first, "tool.exe");

    assertThat(find("tool", first.toString(), PATHEXT)).contains(binary);
    assertThat(find("tool", first.toString(), " .bat; ;.exe")).contains(script);
    assertThat(find("tool", first.toString(), ".COM")).isEmpty();
    // Not set, or empty: what Windows runs by default.
    assertThat(find("tool", first.toString(), null)).contains(binary);
    assertThat(find("tool", first.toString(), "")).contains(binary);
  }

  @Test
  void anExtensionCanBePartOfTheName() throws IOException {
    Path python = program(first, "python.exe");
    Path capitals = program(first, "SETUP.EXE");
    Path versioned = program(first, "python3.12.exe");

    assertThat(find("python.exe", first)).contains(python);
    assertThat(find("SETUP.EXE", first)).contains(capitals);
    assertThat(find("python3.12", first)).contains(versioned);
  }

  /** Tools installed for Git Bash too leave a script without an extension beside the program. */
  @Test
  void aScriptForAnotherShellAndAFolderAreNotPrograms() throws IOException {
    program(first, "python");
    program(first, "python3.12");
    Files.createDirectory(first.resolve("python.exe"));
    Path python = program(second, "python.exe");

    assertThat(find("python", first, second)).contains(python);
    assertThat(find("python3.12", first, second)).isEmpty();
  }

  /** The folder the tests run in has a pom.xml, which here is a program called pom. */
  @Test
  void emptyAndRelativeEntriesAreSkipped() {
    Path here = Path.of("").toAbsolutePath();
    assertThat(find("pom", here.toString(), ".XML")).contains(here.resolve("pom.xml"));

    String parent = ".." + here.getFileSystem().getSeparator() + here.getFileName();
    for (String path : List.of("", ";", ".", ";.;;", parent, "\"\";\".\"")) {
      assertThat(find("pom", path, ".XML")).as("PATH=%s", path).isEmpty();
    }
  }

  @Test
  void anEntryThatIsNotAFolderDoesNotHideTheOnesAfterIt() throws IOException {
    Path python = program(second, "python.exe");
    String path = String.join(";", "\0", temp.resolve("missing").toString(), "", second.toString());

    assertThat(find("python", path, PATHEXT)).contains(python);
  }

  @Test
  void anEntryCanBeInQuotes() throws IOException {
    Path python = program(second, "python.exe");
    assertThat(find("python", "\"" + second + "\"", PATHEXT)).contains(python);
  }

  @Test
  void theNameOfAFileIsTakenAsItIs() throws IOException {
    Path script = program(first, "npm.cmd");
    UnaryOperator<String> environment = Map.of("PATH", first.toString())::get;

    assertThat(WindowsPrograms.findFile("npm.cmd", environment)).contains(script);
    assertThat(WindowsPrograms.findFile("npm", environment)).isEmpty();
  }

  @Test
  void aNameThatLeadsOutOfThePathIsNotFound() throws IOException {
    Path python = program(second, "python.exe");
    // The last one is not the name of any file.
    for (String name : List.of(python.toString(), "../second tools/python", "\0")) {
      assertThat(find(name, first)).as(name).isEmpty();
    }
  }

  /** {@code D:pom} is relative to the current folder of that drive. */
  @Test
  @EnabledOnOs(OS.WINDOWS)
  void aNameWithADriveIsNotFound() {
    String here = Path.of("").toAbsolutePath().toString();
    assertThat(find(here.substring(0, 2) + "pom", here, ".XML")).isEmpty();
  }

  @Test
  void aProgramThatIsNotInThePathIsNotFound() {
    assertThat(find("python", first, second)).isEmpty();
    assertThat(WindowsPrograms.find("python", Map.<String, String>of()::get)).isEmpty();
  }

  /** Stands for an alias of the Microsoft Store, which Java cannot open either. */
  @Test
  @DisabledOnOs(OS.WINDOWS)
  void aProgramThatJavaCannotOpenIsStillFound() throws IOException {
    Path alias = Files.createSymbolicLink(first.resolve("python.exe"), temp.resolve("missing"));
    assertThat(find("python", first)).contains(alias);
  }

  @Test
  @EnabledOnOs(OS.WINDOWS)
  void anAliasOfTheMicrosoftStoreIsFound() throws IOException {
    Path folder = Path.of(System.getenv("LOCALAPPDATA"), "Microsoft", "WindowsApps");
    assumeTrue(Files.isDirectory(folder), "no folder of aliases");
    try (Stream<Path> files = Files.list(folder)) {
      Optional<Path> alias = files.filter(file -> file.toString().endsWith(".exe")).findFirst();
      assumeTrue(alias.isPresent(), "no alias on this machine");
      assertThat(find(alias.get().getFileName().toString(), folder)).isEqualTo(alias);
    }
  }

  private static Path program(Path folder, String name) throws IOException {
    return Files.createFile(folder.resolve(name));
  }

  private static Optional<Path> find(String name, Path... folders) {
    String path = String.join(";", Stream.of(folders).map(Path::toString).toList());
    return find(name, path, PATHEXT);
  }

  private static Optional<Path> find(String name, String path, String pathExt) {
    Map<String, String> environment =
        pathExt == null ? Map.of("PATH", path) : Map.of("PATH", path, "PATHEXT", pathExt);
    return WindowsPrograms.find(name, environment::get);
  }
}
