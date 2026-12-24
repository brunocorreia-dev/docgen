package io.github.brunocorreiadev.docgen.backend.agents;

import java.util.Set;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;

/** The agents of DocGen. An agent is listed here only once it works (D-47). */
@Configuration
@EnableConfigurationProperties(AgentProperties.class)
class AgentConfiguration {

  @Bean
  @Order(1)
  AgentDefinition orchestratorDefinition() {
    return new AgentDefinition(
        "orchestrator",
        "Orchestrator",
        "Gathers what a task needs to know and decides who works on it next. Uses no model.",
        Set.of(AgentCapability.COORDINATE_TASKS),
        0);
  }

  @Bean
  @Order(2)
  AgentDefinition plannerDefinition(AgentProperties properties) {
    return new AgentDefinition(
        "planner",
        "Planner",
        "Turns a request into a plan with steps, risks and acceptance criteria. Only reads.",
        Set.of(
            AgentCapability.READ_FILES,
            AgentCapability.SEARCH_CODE,
            AgentCapability.SEARCH_MEMORY,
            AgentCapability.PROPOSE_PLAN),
        properties.plannerSteps());
  }

  @Bean
  @Order(3)
  AgentDefinition executorDefinition(AgentProperties properties) {
    return new AgentDefinition(
        "executor",
        "Executor",
        "Turns each step of an approved plan into changes, which you approve one set at a time.",
        Set.of(
            AgentCapability.READ_FILES,
            AgentCapability.SEARCH_CODE,
            AgentCapability.SEARCH_MEMORY,
            AgentCapability.PROPOSE_CHANGES,
            AgentCapability.RUN_COMMANDS),
        properties.executorSteps());
  }

  @Bean
  @Order(4)
  AgentDefinition reviewerDefinition(AgentProperties properties) {
    return new AgentDefinition(
        "reviewer",
        "Reviewer",
        "Looks for problems in what was changed: security, quality, architecture and tests.",
        Set.of(
            AgentCapability.READ_FILES,
            AgentCapability.SEARCH_CODE,
            AgentCapability.SEARCH_MEMORY,
            AgentCapability.REVIEW_CHANGES),
        properties.reviewerSteps());
  }

  @Bean
  @Order(5)
  AgentDefinition debuggerDefinition(AgentProperties properties) {
    return new AgentDefinition(
        "debugger",
        "Debugger",
        "Finds why a verification failed and proposes a correction, which you accept or refuse.",
        Set.of(
            AgentCapability.READ_FILES,
            AgentCapability.SEARCH_CODE,
            AgentCapability.SEARCH_MEMORY,
            AgentCapability.DIAGNOSE_FAILURES),
        properties.debuggerSteps());
  }

  @Bean
  @Order(6)
  AgentDefinition documenterDefinition(AgentProperties properties) {
    return new AgentDefinition(
        "documenter",
        "Documenter",
        "Proposes what the documentation needs after a change. Touches no other file.",
        Set.of(
            AgentCapability.READ_FILES,
            AgentCapability.SEARCH_CODE,
            AgentCapability.SEARCH_MEMORY,
            AgentCapability.PROPOSE_CHANGES),
        properties.documenterSteps());
  }

  @Bean
  @Order(7)
  AgentDefinition memoryDefinition() {
    return new AgentDefinition(
        "memory",
        "Memory Agent",
        "Proposes what a finished task leaves worth remembering. Sees no tool.",
        Set.of(AgentCapability.PROPOSE_NOTES),
        1);
  }
}
