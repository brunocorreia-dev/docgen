package io.github.brunocorreiadev.docgen.backend.agents;

import io.github.brunocorreiadev.docgen.backend.files.FileGuardian;
import io.github.brunocorreiadev.docgen.backend.files.Inventory;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectInfo;
import java.util.LinkedHashMap;
import java.util.List;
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
    return open(agent, run, project, List.of());
  }

  /**
   * @param extra tools made for this run only; like the others, offered only if the agent has their
   *     capability
   */
  Session open(AgentDefinition agent, AgentRun run, ProjectInfo project, List<AgentTool> extra) {
    return new Session(agent, run, project, extra);
  }

  final class Session {

    private final AgentDefinition agent;
    private final AgentRun run;
    private final ProjectInfo project;
    private final Map<String, AgentTool> allowed = new LinkedHashMap<>();

    /** Taken once per run: the files an agent sees do not change under it. */
    private final Inventory inventory;

    private final FileGuardian.Reader reader;

    private Session(
        AgentDefinition agent, AgentRun run, ProjectInfo project, List<AgentTool> extra) {
      this.agent = agent;
      this.run = run;
      this.project = project;
      this.inventory = guardian.inventory(project);
      this.reader = guardian.reader(project, inventory);
      registry.toolsOf(agent).forEach(tool -> allowed.put(tool.name(), tool));
      extra.stream()
          .filter(tool -> agent.can(tool.capability()))
          .forEach(tool -> allowed.put(tool.name(), tool));
    }

    List<AgentTool> offered() {
      return List.copyOf(allowed.values());
    }

    ToolContext context(int maxTokens) {
      return new ToolContext(project, run.taskId(), inventory, reader, maxTokens);
    }

    Inventory inventory() {
      return inventory;
    }

    FileGuardian.Reader reader() {
      return reader;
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
        AgentTool.ToolResult result = tool.run(context(maxTokens), request.argument());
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
