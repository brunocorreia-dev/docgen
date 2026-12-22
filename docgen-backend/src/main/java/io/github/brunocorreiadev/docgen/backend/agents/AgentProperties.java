package io.github.brunocorreiadev.docgen.backend.agents;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Agent settings ({@code docgen.agents.*}).
 *
 * @param autostart whether the Orchestrator takes a task as soon as the user creates it, rejects
 *     its plan or resumes it. Off only in tests that drive a task by hand
 * @param plannerSteps most calls to the model for one plan
 */
@ConfigurationProperties("docgen.agents")
public record AgentProperties(
    @DefaultValue("true") boolean autostart, @DefaultValue("8") int plannerSteps) {

  public AgentProperties {
    if (plannerSteps < 1 || plannerSteps > 50) {
      throw new IllegalArgumentException("docgen.agents.planner-steps must be between 1 and 50");
    }
  }
}
