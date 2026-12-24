package io.github.brunocorreiadev.docgen.backend.agents;

import io.github.brunocorreiadev.docgen.backend.ai.ProjectContext;
import io.github.brunocorreiadev.docgen.backend.executions.CommandRun;
import io.github.brunocorreiadev.docgen.backend.executions.FileChange;
import io.github.brunocorreiadev.docgen.backend.executions.OperationInfo;
import io.github.brunocorreiadev.docgen.backend.executions.OperationKind;
import io.github.brunocorreiadev.docgen.backend.executions.OperationStatus;
import io.github.brunocorreiadev.docgen.backend.executions.UnifiedDiff;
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
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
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

  // For a step of the plan: its own files matter most.
  private static final double STEP_FILES_SHARE = 0.40;
  private static final double STEP_REJECTED_SHARE = 0.12;
  private static final double STEP_COMMANDS_SHARE = 0.10;
  private static final double STEP_CHECKS_SHARE = 0.15;
  private static final double STEP_PLAN_SHARE = 0.06;
  private static final double STEP_NOTES_SHARE = 0.06;
  private static final double STEP_SNIPPETS_SHARE = 0.08;

  private static final int MAX_SNIPPETS = 8;
  private static final int MAX_LISTED = 30;

  private final ArchitectureService architecture;
  private final SnippetService snippets;
  private final ProjectNotes notes;
  private final ReadFileTool files;
  private final ProjectContext settings;

  ContextBuilder(
      ArchitectureService architecture,
      SnippetService snippets,
      ProjectNotes notes,
      ReadFileTool files,
      ProjectContext settings) {
    this.architecture = architecture;
    this.snippets = snippets;
    this.notes = notes;
    this.files = files;
    this.settings = settings;
  }

  /**
   * @param rejection the plan the user sent back, or null
   * @param done what earlier executions of the task already did, or null
   * @param tools the tools the agent is offered: their descriptions take room too
   */
  TaskContext build(TaskInfo task, PlanRejection rejection, String done, List<AgentTool> tools) {
    String feedback = rejection == null ? null : rejection.comment();
    int budget =
        ContextBudget.input(settings.contextWindow())
            - ContextBudget.fixed(task.request(), feedback, tools);
    List<ContextItem> items = new ArrayList<>();
    if (done != null) {
      items.add(
          new ContextItem(
              ContextItem.Kind.NOTICE,
              "Already on disk from an earlier plan of this task; plan only what is missing",
              ToolText.cut(done, share(budget, PLAN_SHARE))));
    }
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
    List<ProjectNotes.Note> found =
        notes.find(task.projectId(), task.id(), query, share(budget, NOTES_SHARE));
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

  /**
   * What the Executor needs for one step: the files the step names, as they are now, and what
   * already happened in the step.
   *
   * @param operations what was proposed or run in this step so far
   * @param failed the verifications a correction has to make pass; empty for the other steps
   * @param changes reads the files of a change set
   */
  TaskContext forStep(
      StepWork work,
      List<OperationInfo> operations,
      List<OperationInfo> failed,
      Function<OperationInfo, List<FileChange>> changes,
      Toolbox.Session tools) {
    PlanInfo.Step step = work.step();
    List<String> texts = new ArrayList<>(List.of(step.title(), step.description()));
    texts.addAll(step.files());
    int budget =
        ContextBudget.input(settings.contextWindow())
            - ContextBudget.fixed(work.task().request(), work.feedback(), texts, tools.offered());
    List<ContextItem> items = new ArrayList<>();
    lastProposal(operations, changes, share(budget, STEP_REJECTED_SHARE)).ifPresent(items::add);
    items.addAll(filesOf(step, share(budget, STEP_FILES_SHARE), tools));
    items.addAll(ChangeContexts.checks(failed, share(budget, STEP_CHECKS_SHARE)));
    for (OperationInfo operation : operations) {
      if (operation.command() != null) {
        commandItem(operation, share(budget, STEP_COMMANDS_SHARE)).ifPresent(items::add);
      }
    }
    items.add(
        new ContextItem(
            ContextItem.Kind.PLAN,
            step.index() == 1
                ? "The approved plan. Nothing of it is done yet"
                : "The approved plan. The steps before yours are done",
            ToolText.cut(describe(work.plan()), share(budget, STEP_PLAN_SHARE))));
    String query = step.title() + "\n" + step.description() + "\n" + work.task().request();
    UUID projectId = work.project().id();
    for (ProjectNotes.Note note :
        notes.find(projectId, work.task().id(), query, share(budget, STEP_NOTES_SHARE))) {
      items.add(new ContextItem(ContextItem.Kind.NOTE, note.title(), note.body()));
    }
    for (SnippetResult.Snippet snippet :
        search(projectId, query, share(budget, STEP_SNIPPETS_SHARE))) {
      if (!step.files().contains(snippet.path())) {
        items.add(new ContextItem(ContextItem.Kind.SNIPPET, reference(snippet), snippet.text()));
      }
    }
    return new TaskContext(budget, items, Map.of());
  }

  /** Why the last change set of a step was not written, when it was not. */
  static Optional<ContextItem> lastProposal(
      List<OperationInfo> operations,
      Function<OperationInfo, List<FileChange>> changes,
      int maxTokens) {
    OperationInfo last =
        operations.stream()
            .filter(operation -> operation.kind() == OperationKind.CHANGE_SET)
            .reduce((first, next) -> next)
            .orElse(null);
    if (last != null && last.status() == OperationStatus.REJECTED) {
      return Optional.of(
          new ContextItem(
              ContextItem.Kind.PLAN,
              "Your change set, rejected by the user. Nothing of it was written",
              ToolText.cut(diff(changes.apply(last)), maxTokens)));
    }
    if (last != null && last.status() == OperationStatus.OUTDATED) {
      return Optional.of(
          new ContextItem(
              ContextItem.Kind.NOTICE,
              "Your last change set was not written",
              ToolText.cut(last.comment() + ". Propose it again on the files as they are.", 200)));
    }
    return Optional.empty();
  }

  /** The files of the step, read as the read_file tool does; room a short one leaves is shared. */
  private List<ContextItem> filesOf(PlanInfo.Step step, int budget, Toolbox.Session tools) {
    List<ContextItem> items = new ArrayList<>();
    int room = budget;
    int left = step.files().size();
    for (String path : step.files()) {
      int part = Math.max(room / left--, 60);
      ContextItem item;
      try {
        item =
            new ContextItem(
                ContextItem.Kind.SNIPPET, path, files.run(tools.context(part), path).text());
      } catch (AgentTool.ToolFailure e) {
        item =
            new ContextItem(
                ContextItem.Kind.NOTICE,
                path,
                "It does not exist yet, or it is not text DocGen may read.");
      }
      room = Math.max(room - item.tokens(), 0);
      items.add(item);
    }
    return items;
  }

  private static Optional<ContextItem> commandItem(OperationInfo operation, int maxTokens) {
    CommandRun command = operation.command();
    String title = RunCommandTool.NAME + " \"" + command.name() + "\"";
    if (operation.status() == OperationStatus.REJECTED) {
      String comment = operation.comment();
      return Optional.of(
          new ContextItem(
              ContextItem.Kind.NOTICE,
              title,
              ToolText.cut(
                  "The user did not allow it."
                      + (comment == null || comment.isBlank() ? "" : " They said: " + comment),
                  200)));
    }
    return ExecutionFlow.hasResult(command)
        ? Optional.of(
            new ContextItem(ContextItem.Kind.TOOL_RESULT, title, describe(command, maxTokens)))
        : Optional.empty();
  }

  /** How a command ended and the end of its output, already without secrets. */
  static String describe(CommandRun command, int maxTokens) {
    String how = "It ended with " + ExecutionFlow.ending(command) + ". Its last output:\n";
    return how + ToolText.tail(command.output(), maxTokens - ToolText.tokens(how));
  }

  /**
   * The rejected changes as the model may see them. Each side is redacted whole, before comparing:
   * in the lines of a diff, a key that spans several lines would no longer look like one.
   */
  private static String diff(List<FileChange> changes) {
    StringBuilder text = new StringBuilder();
    for (FileChange change : changes) {
      text.append(change.action().name().toLowerCase(Locale.ROOT)).append(' ');
      text.append(change.path()).append('\n');
      text.append(UnifiedDiff.of(redacted(change.before()), redacted(change.after())).text());
      text.append('\n');
    }
    return text.toString();
  }

  private static String redacted(String text) {
    return text == null ? null : SecretRedactor.redact(text).text();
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

  static String describe(PlanInfo plan) {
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
