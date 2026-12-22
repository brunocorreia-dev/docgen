package io.github.brunocorreiadev.docgen.backend.agents;

/**
 * Something deterministic an agent may ask for, run by Java: a tool, not an agent (target
 * architecture §6.1). A tool takes one text argument (D-47) that a model wrote, so it checks the
 * argument as it would check any input from outside.
 */
interface AgentTool {

  /** Name the model calls it by: lowercase letters and underscores. */
  String name();

  /** What it does and what its argument is, for the model. */
  String description();

  /** What an agent must be able to do to use it. */
  AgentCapability capability();

  /**
   * @param argument may be empty, never null
   * @throws ToolFailure when there is no result; its message goes back to the model
   */
  ToolResult run(ToolContext context, String argument);

  /**
   * @param text what the model reads, already without secrets and within the token limit
   * @param summary one line for the user, without file contents
   */
  record ToolResult(String text, String summary) {}

  /** The tool has nothing to answer with: a file it may not read, a search without words. */
  final class ToolFailure extends RuntimeException {
    ToolFailure(String message) {
      super(message, null, false, false);
    }
  }
}
