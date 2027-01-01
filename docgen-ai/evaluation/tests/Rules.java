import io.github.brunocorreiadev.docgen.backend.executions.ChangeDraft;
import io.github.brunocorreiadev.docgen.backend.executions.ChangePreparer;
import io.github.brunocorreiadev.docgen.backend.executions.ProposalRefusedException;
import io.github.brunocorreiadev.docgen.backend.executions.UnifiedDiff;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;

/**
 * Answers with the code of DocGen, for {@code test_rules.py} to compare with the rules that the
 * evaluator repeats. Each line is a question, with its parts in Base64. The answer is in Base64
 * too, or {@code -} if DocGen refuses what was asked.
 */
public final class Rules {

  public static void main(String[] args) throws Exception {
    BufferedReader questions = new BufferedReader(new InputStreamReader(System.in));
    for (String line = questions.readLine(); line != null; line = questions.readLine()) {
      List<String> parts = Arrays.stream(line.split(" ", -1)).map(Rules::decoded).toList();
      String answer = answer(parts.getFirst(), parts.subList(1, parts.size()));
      System.out.println(answer == null ? "-" : encoded(answer));
    }
  }

  private static String answer(String kind, List<String> parts) throws Exception {
    return switch (kind) {
      case "diff" -> UnifiedDiff.of(parts.get(0), parts.get(1)).text();
      case "path" -> asked("path", parts.get(0));
      case "create" ->
          asked("requireHonest", "file", "", parts.get(0)) == null ? null : parts.get(0);
      case "modify" -> {
        List<ChangeDraft.Edit> edits = new ArrayList<>();
        for (int at = 1; at < parts.size(); at += 2) {
          edits.add(new ChangeDraft.Edit(parts.get(at), parts.get(at + 1)));
        }
        yield asked("edited", "file", parts.get(0), edits);
      }
      default -> throw new IllegalArgumentException(kind);
    };
  }

  /** Nobody else needs these rules in DocGen, so they are private there. Null if it refuses. */
  private static String asked(String name, Object... given) throws Exception {
    for (Method method : ChangePreparer.class.getDeclaredMethods()) {
      if (method.getName().equals(name) && method.getParameterCount() == given.length) {
        method.setAccessible(true);
        try {
          return String.valueOf(method.invoke(null, given));
        } catch (InvocationTargetException refused) {
          if (refused.getCause() instanceof ProposalRefusedException) {
            return null;
          }
          throw refused;
        }
      }
    }
    throw new NoSuchMethodException(name);
  }

  private static String decoded(String text) {
    return new String(Base64.getDecoder().decode(text), StandardCharsets.UTF_8);
  }

  private static String encoded(String text) {
    return Base64.getEncoder().encodeToString(text.getBytes(StandardCharsets.UTF_8));
  }
}
