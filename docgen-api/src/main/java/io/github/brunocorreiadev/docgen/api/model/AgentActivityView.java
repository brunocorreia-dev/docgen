package io.github.brunocorreiadev.docgen.api.model;

import io.github.brunocorreiadev.docgen.backend.agents.AgentActivityInfo;

/** The {@code AgentActivity} schema: one line of what the agents did on a task. */
public record AgentActivityView(
    int sequence,
    String agentId,
    String kind,
    String tool,
    String outcome,
    String summary,
    String at) {

  public static AgentActivityView of(AgentActivityInfo line) {
    return new AgentActivityView(
        line.sequence(),
        line.agentId(),
        line.kind().name(),
        line.tool(),
        line.outcome() == null ? null : line.outcome().name(),
        line.summary(),
        line.at().toString());
  }
}
