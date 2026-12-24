package io.github.brunocorreiadev.docgen.backend.agents;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Agent settings ({@code docgen.agents.*}).
 *
 * @param autostart whether the Orchestrator takes a task as soon as the user creates it, decides on
 *     its plan or an operation, or resumes it. Off only in tests that drive a task by hand
 * @param plannerSteps most calls to the model for one plan
 * @param executorSteps most calls to the model for the changes of one step of a plan
 * @param reviewerSteps most calls to the model for one review
 * @param debuggerSteps most calls to the model to explain one round of failed verifications
 * @param documenterSteps most calls to the model for the changes to the documentation
 */
@ConfigurationProperties("docgen.agents")
public record AgentProperties(
    @DefaultValue("true") boolean autostart,
    @DefaultValue("8") int plannerSteps,
    @DefaultValue("10") int executorSteps,
    @DefaultValue("8") int reviewerSteps,
    @DefaultValue("8") int debuggerSteps,
    @DefaultValue("8") int documenterSteps) {

  public AgentProperties {
    requireSteps(plannerSteps, "planner");
    requireSteps(executorSteps, "executor");
    requireSteps(reviewerSteps, "reviewer");
    requireSteps(debuggerSteps, "debugger");
    requireSteps(documenterSteps, "documenter");
  }

  private static void requireSteps(int steps, String agent) {
    if (steps < 1 || steps > 50) {
      throw new IllegalArgumentException(
          "docgen.agents." + agent + "-steps must be between 1 and 50");
    }
  }
}
