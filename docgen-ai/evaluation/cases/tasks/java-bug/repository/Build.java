import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import javax.tools.ToolProvider;

/** Compiles the project and runs its tests, without any library: java Build.java */
public class Build {

  private static final Path MAIN = Path.of("src/main/java");
  private static final Path TESTS = Path.of("src/test/java");
  private static final Path CLASSES = Path.of("build/classes");

  public static void main(String[] arguments) throws Exception {
    Files.createDirectories(CLASSES);
    List<String> options = new ArrayList<>(List.of("-encoding", "UTF-8", "-d", CLASSES.toString()));
    options.addAll(sources(MAIN));
    options.addAll(sources(TESTS));
    var compiler = ToolProvider.getSystemJavaCompiler();
    if (compiler.run(null, System.out, System.out, options.toArray(String[]::new)) != 0) {
      System.exit(1);
    }
    int failures = 0;
    try (var loader = new URLClassLoader(new URL[] {CLASSES.toUri().toURL()})) {
      for (String source : sources(TESTS)) {
        if (source.endsWith("Test.java")) {
          String file = TESTS.relativize(Path.of(source)).toString();
          String name = file.substring(0, file.length() - ".java".length()).replace('/', '.');
          failures += run(loader.loadClass(name));
        }
      }
    }
    System.exit(failures == 0 ? 0 : 1);
  }

  private static List<String> sources(Path folder) throws Exception {
    try (Stream<Path> files = Files.walk(folder)) {
      return files.map(Path::toString).filter(name -> name.endsWith(".java")).sorted().toList();
    }
  }

  private static int run(Class<?> type) throws ReflectiveOperationException {
    int failures = 0;
    for (Method test : type.getDeclaredMethods()) {
      if (!test.getName().startsWith("test")) {
        continue;
      }
      String name = type.getName() + "." + test.getName();
      test.setAccessible(true);
      var constructor = type.getDeclaredConstructor();
      constructor.setAccessible(true);
      try {
        test.invoke(constructor.newInstance());
        System.out.println("ok " + name);
      } catch (InvocationTargetException e) {
        failures++;
        System.out.println("FAILED " + name + ": " + e.getCause());
      }
    }
    return failures;
  }
}
