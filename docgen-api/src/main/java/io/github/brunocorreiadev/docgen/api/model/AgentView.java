package io.github.brunocorreiadev.docgen.api.model;

import io.github.brunocorreiadev.docgen.backend.agents.AgentInfo;
import java.util.List;

/** The {@code Agent} schema. */
public record AgentView(
    String id,
    String name,
    String description,
    List<String> capabilities,
    String status,
    String currentTaskId) {

  public static AgentView of(AgentInfo agent) {
    boolean busy = agent.currentTaskId() != null;
    return new AgentView(
        agent.definition().id(),
        agent.definition().name(),
        agent.definition().description(),
        agent.definition().capabilities().stream().map(Enum::name).sorted().toList(),
        busy ? "BUSY" : "IDLE",
        busy ? agent.currentTaskId().toString() : null);
  }
}
