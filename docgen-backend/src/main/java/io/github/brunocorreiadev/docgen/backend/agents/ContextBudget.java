package io.github.brunocorreiadev.docgen.backend.agents;

import java.util.List;

/**
 * How much a step may show the model. The formula is the engine contract's (1.5): both sides count
 * the same way, so a context that fits here is never refused there.
 */
final class ContextBudget {

  private static final int MIN_RESERVED = 1024;
  private static final double RESERVED_SHARE = 0.35;
  private static final int MIN_INPUT = 256;

  private ContextBudget() {}

  /** Tokens one step may carry; the rest of the window is for the instructions and the answer. */
  static int input(int contextWindow) {
    int reserved = Math.max(MIN_RESERVED, (int) (contextWindow * RESERVED_SHARE));
    return Math.max(contextWindow - reserved, MIN_INPUT);
  }

  /** What every step carries whatever was gathered: the user's words and the tools. */
  static int fixed(String request, String feedback, List<AgentTool> tools) {
    return fixed(request, feedback, List.of(), tools);
  }

  /**
   * @param work the other texts that say what to do: for the Executor, its step of the plan
   */
  static int fixed(String request, String feedback, List<String> work, List<AgentTool> tools) {
    int tokens = ToolText.tokens(request) + (feedback == null ? 0 : ToolText.tokens(feedback));
    for (String text : work) {
      tokens += ToolText.tokens(text);
    }
    for (AgentTool tool : tools) {
      tokens += ToolText.tokens(tool.name() + tool.description());
    }
    return tokens;
  }
}
