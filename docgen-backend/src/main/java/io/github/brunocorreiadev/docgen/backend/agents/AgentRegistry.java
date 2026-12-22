package io.github.brunocorreiadev.docgen.backend.agents;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** The agents and tools the application declares, checked once when it starts. */
@Component
public class AgentRegistry {

  private final List<AgentDefinition> agents;
  private final Map<String, AgentTool> tools;

  AgentRegistry(List<AgentDefinition> agents, List<AgentTool> tools) {
    Map<String, AgentDefinition> byId = new LinkedHashMap<>();
    for (AgentDefinition agent : agents) {
      if (byId.put(agent.id(), agent) != null) {
        throw new IllegalStateException("Two agents are called " + agent.id());
      }
    }
    Map<String, AgentTool> byName = new LinkedHashMap<>();
    for (AgentTool tool : tools) {
      if (byName.put(tool.name(), tool) != null) {
        throw new IllegalStateException("Two tools are called " + tool.name());
      }
    }
    this.agents = List.copyOf(byId.values());
    this.tools = byName;
  }

  /** Every agent, the one that coordinates the others first. */
  public List<AgentDefinition> agents() {
    return agents;
  }

  /** The tools {@code agent} is offered: those its capabilities cover. */
  List<AgentTool> toolsOf(AgentDefinition agent) {
    return tools.values().stream().filter(tool -> agent.can(tool.capability())).toList();
  }
}
