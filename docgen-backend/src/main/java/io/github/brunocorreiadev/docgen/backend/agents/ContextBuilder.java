package io.github.brunocorreiadev.docgen.backend.agents;

import io.github.brunocorreiadev.docgen.backend.ai.ProjectContext;
import io.github.brunocorreiadev.docgen.backend.files.SecretRedactor;
import io.github.brunocorreiadev.docgen.backend.knowledge.ArchitectureService;
import io.github.brunocorreiadev.docgen.backend.knowledge.KnowledgeException;
import io.github.brunocorreiadev.docgen.backend.knowledge.ProjectMap;
import io.github.brunocorreiadev.docgen.backend.knowledge.SnippetQuery;
import io.github.brunocorreiadev.docgen.backend.knowledge.SnippetResult;
import io.github.brunocorreiadev.docgen.backend.knowledge.SnippetService;
import io.github.brunocorreiadev.docgen.backend.tasks.PlanInfo;
import io.github.brunocorreiadev.docgen.backend.tasks.PlanRejection;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskInfo;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskText;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/**
 * Gathers what a task needs to know before a model is asked anything (D-38): the plan the user
 * rejected, what the project is made of, the notes and the snippets that match the request. All of
 * it is deterministic, and each part has a share of the window, so that a long note cannot push the
 * code out. What is left is for the tools.
 */
@Component
class ContextBuilder {

  private static final double PLAN_SHARE = 0.20;
  private static final double MAP_SHARE = 0.15;
  private static final double NOTES_SHARE = 0.12;
  private static final double SNIPPETS_SHARE = 0.25;
  private static final int MAX_SNIPPETS = 8;
  private static final int MAX_LISTED = 30;

  private final ArchitectureService architecture;
  private final SnippetService snippets;
  private final ProjectNotes notes;
  private final ProjectContext settings;

  ContextBuilder(
      ArchitectureService architecture,
      SnippetService snippets,
      ProjectNotes notes,
      ProjectContext settings) {
    this.architecture = architecture;
    this.snippets = snippets;
    this.notes = notes;
    this.settings = settings;
  }

  /**
   * @param rejection the plan the user sent back, or null
   * @param tools the tools the agent is offered: their descriptions take room too
   */
  TaskContext build(TaskInfo task, PlanRejection rejection, List<AgentTool> tools) {
    String feedback = rejection == null ? null : rejection.comment();
    int budget =
        ContextBudget.input(settings.contextWindow())
            - ContextBudget.fixed(task.request(), feedback, tools);
    List<ContextItem> items = new ArrayList<>();
    if (rejection != null) {
      items.add(
          new ContextItem(
              ContextItem.Kind.PLAN,
              "Plan version " + rejection.plan().version() + ", rejected by the user",
              ToolText.cut(describe(rejection.plan()), share(budget, PLAN_SHARE))));
    }
    ProjectMap map = architecture.get(task.projectId(), false).map();
    items.add(
        new ContextItem(
            ContextItem.Kind.PROJECT,
            "What the project is made of",
            ToolText.cut(describe(map), share(budget, MAP_SHARE))));
    // What the user said last is the best description of what is missing.
    String query = feedback == null ? task.request() : feedback + "\n" + task.request();
    List<ProjectNotes.Note> found = notes.find(task.projectId(), query, share(budget, NOTES_SHARE));
    for (ProjectNotes.Note note : found) {
      items.add(new ContextItem(ContextItem.Kind.NOTE, note.title(), note.body()));
    }
    List<SnippetResult.Snippet> code =
        search(task.projectId(), query, share(budget, SNIPPETS_SHARE));
    for (SnippetResult.Snippet snippet : code) {
      items.add(new ContextItem(ContextItem.Kind.SNIPPET, reference(snippet), snippet.text()));
    }
    Map<String, Object> references = new LinkedHashMap<>();
    references.put(
        "notes",
        found.stream()
            .map(note -> Map.of("id", note.id().toString(), "hash", note.contentHash()))
            .toList());
    references.put("snippets", code.stream().map(ContextBuilder::reference).toList());
    return new TaskContext(budget, items, references);
  }

  private List<SnippetResult.Snippet> search(UUID projectId, String text, int maxTokens) {
    try {
      return snippets
          .search(
              new SnippetQuery(
                  projectId,
                  TaskText.truncate(text, SnippetQuery.MAX_TEXT_LENGTH),
                  MAX_SNIPPETS,
                  Math.clamp(maxTokens, SnippetQuery.MIN_TOKENS, SnippetQuery.MAX_TOKENS)))
          .snippets();
    } catch (KnowledgeException e) {
      if (e.reason() == KnowledgeException.Reason.INVALID_QUERY) {
        return List.of(); // a request without a searchable word
      }
      throw e;
    }
  }

  private static int share(int budget, double share) {
    return Math.max((int) (budget * share), 1);
  }

  private static String reference(SnippetResult.Snippet snippet) {
    return snippet.path() + ":" + snippet.startLine() + "-" + snippet.endLine();
  }

  /** The map as a few lines: names and places, which is what a plan needs to refer to. */
  private static String describe(ProjectMap map) {
    StringBuilder text = new StringBuilder();
    text.append("Files: ").append(map.files()).append('\n');
    line(text, "Languages", map.languages(), l -> l.name() + " (" + l.files() + ")");
    line(text, "Technologies", map.technologies(), ProjectMap.Technology::name);
    line(text, "Modules", map.modules(), m -> m.name() + " in " + m.directory());
    line(text, "Entry points", map.entryPoints(), e -> e.name() + " in " + e.path());
    line(text, "Documentation", map.documentation(), ProjectMap.Document::path);
    return SecretRedactor.redact(text.toString()).text();
  }

  private static <T> void line(
      StringBuilder text, String title, List<T> values, Function<T, String> name) {
    if (values.isEmpty()) {
      return;
    }
    text.append(title).append(": ");
    text.append(values.stream().limit(MAX_LISTED).map(name).collect(Collectors.joining(", ")));
    if (values.size() > MAX_LISTED) {
      text.append(" and ").append(values.size() - MAX_LISTED).append(" more");
    }
    text.append('\n');
  }

  private static String describe(PlanInfo plan) {
    StringBuilder text = new StringBuilder(plan.summary()).append('\n');
    for (PlanInfo.Step step : plan.steps()) {
      text.append(step.index()).append(". ").append(step.title()).append(": ");
      text.append(step.description());
      if (!step.files().isEmpty()) {
        text.append(" Files: ").append(String.join(", ", step.files()));
      }
      text.append('\n');
    }
    return text.toString();
  }
}
