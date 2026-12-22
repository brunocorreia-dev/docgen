package io.github.brunocorreiadev.docgen.backend.agents;

import io.github.brunocorreiadev.docgen.backend.files.FileGuardian;
import io.github.brunocorreiadev.docgen.backend.files.Inventory;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectInfo;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Runs the tool calls of an agent. The one place a tool runs, so the rule is checked once: a call
 * to a tool the agent was not given does not run, whatever the model was told by the text it read.
 */
@Component
class Toolbox {

  private final AgentRegistry registry;
  private final AgentActivityLog activity;
  private final FileGuardian guardian;

  Toolbox(AgentRegistry registry, AgentActivityLog activity, FileGuardian guardian) {
    this.registry = registry;
    this.activity = activity;
    this.guardian = guardian;
  }

  /** The tools of {@code agent} for one run on one project. */
  Session open(AgentDefinition agent, AgentRun run, ProjectInfo project) {
    return new Session(agent, run, project);
  }

  final class Session {

    private final AgentDefinition agent;
    private final AgentRun run;
    private final ProjectInfo project;
    private final Map<String, AgentTool> allowed = new LinkedHashMap<>();

    /** Taken once per run: the files an agent sees do not change under it. */
    private final Inventory inventory;

    private final FileGuardian.Reader reader;

    private Session(AgentDefinition agent, AgentRun run, ProjectInfo project) {
      this.agent = agent;
      this.run = run;
      this.project = project;
      this.inventory = guardian.inventory(project);
      this.reader = guardian.reader(project, inventory);
      registry.toolsOf(agent).forEach(tool -> allowed.put(tool.name(), tool));
    }

    Inventory inventory() {
      return inventory;
    }

    /**
     * Runs one call and records it.
     *
     * @return what the model is shown: the result, or a notice that says why there is none
     */
    ContextItem run(AgentStep.ToolRequest request, int maxTokens) {
      AgentTool tool = allowed.get(request.tool());
      String title = request.tool() + " \"" + request.argument() + "\"";
      if (tool == null) {
        activity.tool(
            run.taskId(), agent, request.tool(), ToolOutcome.REFUSED, "not a tool of this agent");
        return notice(title, "Refused. Your tools are: " + String.join(", ", allowed.keySet()));
      }
      try {
        AgentTool.ToolResult result =
            tool.run(new ToolContext(project, inventory, reader, maxTokens), request.argument());
        activity.tool(run.taskId(), agent, tool.name(), ToolOutcome.SUCCEEDED, result.summary());
        return new ContextItem(ContextItem.Kind.TOOL_RESULT, title, result.text());
      } catch (AgentTool.ToolFailure e) {
        activity.tool(run.taskId(), agent, tool.name(), ToolOutcome.FAILED, e.getMessage());
        return notice(title, "No result: " + e.getMessage());
      }
    }

    private ContextItem notice(String title, String text) {
      return new ContextItem(ContextItem.Kind.NOTICE, title, ToolText.cut(text, 200));
    }
  }
}
