package io.github.brunocorreiadev.docgen.backend.agents;

import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * An agent, declared as a bean: the registry finds it, and neither the Orchestrator's queue nor the
 * database changes when one is added (target architecture §6.3).
 *
 * @param id stable lowercase id, part of the API
 * @param description one sentence, for the user
 * @param maxSteps most calls to the model in one run; 0 for an agent without a model
 */
public record AgentDefinition(
    String id, String name, String description, Set<AgentCapability> capabilities, int maxSteps) {

  private static final Pattern ID = Pattern.compile("[a-z][a-z-]{0,39}");

  public AgentDefinition {
    if (id == null || !ID.matcher(id).matches()) {
      throw new IllegalArgumentException("Invalid agent id: " + id);
    }
    Objects.requireNonNull(name, "name");
    Objects.requireNonNull(description, "description");
    capabilities = Set.copyOf(capabilities);
    if (maxSteps < 0 || maxSteps > 50) {
      throw new IllegalArgumentException("maxSteps must be between 0 and 50");
    }
  }

  boolean can(AgentCapability capability) {
    return capabilities.contains(capability);
  }
}
