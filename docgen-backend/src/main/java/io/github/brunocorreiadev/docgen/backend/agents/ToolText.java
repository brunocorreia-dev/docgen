package io.github.brunocorreiadev.docgen.backend.agents;

import io.github.brunocorreiadev.docgen.backend.knowledge.Tokens;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskText;
import java.util.List;

/** Fits text into a number of tokens, and reads the paths models write. */
final class ToolText {

  private static final String CUT = "\n[cut here to fit]";

  private ToolText() {}

  static int tokens(String text) {
    return Tokens.of(text);
  }

  /**
   * @param lines how many whole lines are in the text
   */
  record Cut(String text, int lines) {}

  /** As many whole lines as fit; the first one is cut if it alone does not. */
  static Cut lines(List<String> lines, int maxTokens) {
    int room = Math.max(maxTokens, 1) * 4 - CUT.length();
    StringBuilder text = new StringBuilder();
    int count = 0;
    for (String line : lines) {
      if (text.length() + line.length() + 1 > room) {
        if (count == 0) {
          return new Cut(TaskText.truncate(line, Math.max(room, 1)) + CUT, 1);
        }
        return new Cut(text + CUT.substring(1), count);
      }
      text.append(line).append('\n');
      count++;
    }
    return new Cut(text.toString(), count);
  }

  /** The start of {@code text}, marked when something was left out. */
  static String cut(String text, int maxTokens) {
    if (tokens(text) <= maxTokens) {
      return text;
    }
    return TaskText.truncate(text, Math.max(maxTokens * 4 - CUT.length(), 1)) + CUT;
  }

  /**
   * The end of {@code text}, marked when something was left out: where a build says what failed.
   */
  static String tail(String text, int maxTokens) {
    if (tokens(text) <= maxTokens) {
      return text;
    }
    String start = text.substring(text.length() - Math.max(maxTokens * 4 - CUT.length(), 1));
    if (Character.isLowSurrogate(start.charAt(0))) {
      start = start.substring(1);
    }
    return CUT.substring(1) + "\n" + start;
  }

  /**
   * A path as the inventory writes it. Models write {@code ./src/}, {@code /src} or {@code src\a};
   * this only changes the spelling. Whether the path may be read is the inventory's decision, and
   * {@code ..} matches nothing in it.
   */
  static String path(String argument) {
    String path = argument.strip().replace('\\', '/');
    while (path.startsWith("./")) {
      path = path.substring(2);
    }
    while (path.startsWith("/")) {
      path = path.substring(1);
    }
    while (path.endsWith("/")) {
      path = path.substring(0, path.length() - 1);
    }
    return path.equals(".") ? "" : path;
  }
}
