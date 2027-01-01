import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Runs inside the zone of the judge, next to the evaluated code: it reports and decides nothing.
 *
 * <pre>
 * Judge tests &lt;source folder&gt;   one line for each test: {"test": id, "passed": …}
 * Judge check &lt;class&gt; &lt;name&gt;     what one hidden check observed: {"value": …} or {"raised": …}
 * </pre>
 *
 * <p>A test is a method without parameters whose name starts with {@code test}, in a class whose
 * name ends in {@code Test}: the projects of the cases have no library to run theirs.
 */
public final class Judge {

  public static void main(String[] arguments) throws Exception {
    // Everything the evaluated code prints goes to the errors.
    System.setOut(System.err);
    try (OutputStream channel = new FileOutputStream(FileDescriptor.out)) {
      switch (arguments[0]) {
        case "tests" -> tests(channel, Path.of(arguments[1]));
        case "check" -> check(channel, arguments[1], arguments[2]);
        default -> throw new IllegalArgumentException(arguments[0]);
      }
    }
    System.exit(0); // a thread that the code left behind does not hold the answer
  }

  private static void tests(OutputStream channel, Path sources) throws Exception {
    List<String> names;
    try (Stream<Path> files = Files.walk(sources)) {
      names =
          files
              .map(file -> sources.relativize(file).toString())
              .filter(name -> name.endsWith("Test.java"))
              .map(name -> name.substring(0, name.length() - ".java".length()).replace('/', '.'))
              .sorted()
              .toList();
    }
    for (String name : names) {
      Class<?> type = Class.forName(name);
      List<Method> tests =
          Stream.of(type.getDeclaredMethods())
              .filter(method -> method.getName().startsWith("test"))
              .filter(method -> method.getParameterCount() == 0)
              .sorted(Comparator.comparing(Method::getName))
              .toList();
      for (Method test : tests) {
        Map<String, Object> line = new LinkedHashMap<>();
        line.put("test", name + "." + test.getName());
        line.put("passed", passes(type, test));
        answer(channel, line);
      }
    }
  }

  private static boolean passes(Class<?> type, Method test) {
    try {
      test.setAccessible(true);
      Object owner = null;
      if (!Modifier.isStatic(test.getModifiers())) {
        var constructor = type.getDeclaredConstructor();
        constructor.setAccessible(true);
        owner = constructor.newInstance();
      }
      test.invoke(owner);
      return true;
    } catch (ReflectiveOperationException | LinkageError e) {
      return false;
    }
  }

  private static void check(OutputStream channel, String type, String name) throws Exception {
    Object value;
    try {
      Method check = Class.forName(type).getDeclaredMethod(name);
      check.setAccessible(true);
      value = check.invoke(null);
    } catch (InvocationTargetException e) {
      answer(channel, Map.of("raised", e.getCause().getClass().getSimpleName()));
      return;
    }
    Map<String, Object> line = new LinkedHashMap<>();
    line.put("value", value);
    answer(channel, line);
  }

  private static void answer(OutputStream channel, Object value) throws IOException {
    channel.write((json(value) + "\n").getBytes(StandardCharsets.UTF_8));
    channel.flush();
  }

  private static String json(Object value) {
    return switch (value) {
      case null -> "null";
      case Boolean known -> known.toString();
      case Number number -> number.toString();
      case Map<?, ?> map ->
          "{"
              + String.join(
                  ",",
                  map.entrySet().stream()
                      .map(entry -> json(entry.getKey().toString()) + ":" + json(entry.getValue()))
                      .toList())
              + "}";
      case Collection<?> list -> "[" + String.join(",", list.stream().map(Judge::json).toList()) + "]";
      default -> text(value.toString());
    };
  }

  private static String text(String value) {
    StringBuilder out = new StringBuilder("\"");
    for (char c : value.toCharArray()) {
      if (c == '"' || c == '\\') {
        out.append('\\').append(c);
      } else if (c < ' ' || c > '~') {
        out.append(String.format("\\u%04x", (int) c));
      } else {
        out.append(c);
      }
    }
    return out.append('"').toString();
  }

  private Judge() {}
}
