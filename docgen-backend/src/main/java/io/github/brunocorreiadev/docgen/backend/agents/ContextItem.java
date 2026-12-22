package io.github.brunocorreiadev.docgen.backend.agents;

import io.github.brunocorreiadev.docgen.backend.tasks.TaskText;
import java.util.Objects;

/**
 * One thing an agent is shown. Untrusted data whatever its kind: the engine puts each item between
 * boundaries the text cannot forge.
 */
record ContextItem(Kind kind, String title, String content) {

  /** Tokens the boundaries of an item take: a number of the engine contract (1.5). */
  static final int BOUNDARY_TOKENS = 24;

  private static final int MAX_TITLE_LENGTH = 400;

  enum Kind {
    /** What the project is made of. */
    PROJECT,
    /** Part of a file. */
    SNIPPET,
    /** A note of the memory. */
    NOTE,
    /** The plan the user rejected. */
    PLAN,
    /** What a tool answered. */
    TOOL_RESULT,
    /** Something DocGen says about a call or a plan it refused. */
    NOTICE,
    /** What was changed in a file, as a diff. */
    CHANGE,
    /** A verification and the end of its output. */
    CHECK
  }

  ContextItem {
    Objects.requireNonNull(kind, "kind");
    Objects.requireNonNull(content, "content");
    title = TaskText.truncate(title, MAX_TITLE_LENGTH);
  }

  int tokens() {
    return ToolText.tokens(title) + ToolText.tokens(content) + BOUNDARY_TOKENS;
  }
}
