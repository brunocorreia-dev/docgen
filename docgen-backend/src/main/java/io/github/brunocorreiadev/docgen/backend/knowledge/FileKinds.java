package io.github.brunocorreiadev.docgen.backend.knowledge;

import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/** What a file is for, told by its path alone: the rules the project map uses, for the agents. */
public final class FileKinds {

  private static final Set<String> TEST_FOLDERS =
      Set.of("test", "tests", "testfixtures", "__tests__", "spec", "e2e");

  /** LoginTest.java, LoginTests.cs, test_login.py, login_test.go, login.test.ts, login.spec.ts. */
  private static final Pattern TEST_NAME =
      Pattern.compile("test_.*|[^.]*_test|[^.]*[a-z0-9]Tests?|[^.]*[a-z0-9]IT|.*[.](test|spec)");

  /** Languages of {@link Languages} that only describe, configure or lay out. */
  private static final Set<String> NOT_CODE =
      Set.of("HTML", "CSS", "SCSS", "XML", "YAML", "JSON", "TOML", "Markdown", "Properties");

  private FileKinds() {}

  /** Documentation an agent may keep up to date. A licence is a legal text, so it is not. */
  public static boolean isDocumentation(String path) {
    ProjectMap.DocumentKind kind = Documentation.kindOf(path);
    return kind != null && kind != ProjectMap.DocumentKind.LICENSE;
  }

  public static boolean isCode(String path) {
    String language = Languages.of(path);
    return language != null && !NOT_CODE.contains(language);
  }

  public static boolean isTest(String path) {
    String name = RepositoryPaths.name(path);
    int dot = name.lastIndexOf('.');
    return inTestFolder(path)
        || TEST_NAME.matcher(dot <= 0 ? name : name.substring(0, dot)).matches();
  }

  static boolean inTestFolder(String path) {
    for (String folder : RepositoryPaths.parent(path).toLowerCase(Locale.ROOT).split("/")) {
      if (TEST_FOLDERS.contains(folder)) {
        return true;
      }
    }
    return false;
  }
}
