package io.github.brunocorreiadev.docgen.backend.agents;

import java.util.List;

/**
 * What a model answered in one step: tools to run before the next one, or the outcome the agent
 * works towards. Exactly one of them.
 *
 * @param outcome null while the agent still asks for tools
 */
record AgentStep<T>(List<ToolRequest> toolRequests, T outcome) {

  /** A tool call as the model wrote it. Nothing in it is checked yet. */
  record ToolRequest(String tool, String argument) {}

  AgentStep {
    toolRequests = List.copyOf(toolRequests);
    if (toolRequests.isEmpty() == (outcome == null)) {
      throw new IllegalArgumentException("a step has tool requests or an outcome, not both");
    }
  }
}
