package io.github.brunocorreiadev.docgen.api.agents;

import io.github.brunocorreiadev.docgen.api.model.AgentView;
import io.github.brunocorreiadev.docgen.backend.agents.Orchestrator;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The {@code Agents} resource: only the agents that work today, and the task each one is on. */
@RestController
@RequestMapping("/api/v1/agents")
class AgentsController {

  private final Orchestrator orchestrator;

  AgentsController(Orchestrator orchestrator) {
    this.orchestrator = orchestrator;
  }

  @GetMapping
  List<AgentView> list() {
    return orchestrator.agents().stream().map(AgentView::of).toList();
  }
}
