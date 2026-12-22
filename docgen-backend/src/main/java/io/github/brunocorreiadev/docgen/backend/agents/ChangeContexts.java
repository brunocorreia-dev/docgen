package io.github.brunocorreiadev.docgen.backend.agents;

import io.github.brunocorreiadev.docgen.backend.agents.ChangedFiles.Changed;
import io.github.brunocorreiadev.docgen.backend.agents.ChangedFiles.Changes;
import io.github.brunocorreiadev.docgen.backend.ai.ProjectContext;
import io.github.brunocorreiadev.docgen.backend.executions.FileChange;
import io.github.brunocorreiadev.docgen.backend.executions.OperationInfo;
import io.github.brunocorreiadev.docgen.backend.knowledge.ArchitectureService;
import io.github.brunocorreiadev.docgen.backend.knowledge.FileKinds;
import io.github.brunocorreiadev.docgen.backend.knowledge.ProjectMap;
import io.github.brunocorreiadev.docgen.backend.tasks.PlanInfo;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskInfo;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/**
 * Gathers what the agents that work after the plan need: what was changed and how it was verified.
 * Like {@link ContextBuilder}, deterministic and with a share of the window for each part.
 */
@Component
class ChangeContexts {

  private static final double REVIEW_CHANGES_SHARE = 0.52;
  private static final double REVIEW_CHECKS_SHARE = 0.05;
  private static final double REVIEW_PLAN_SHARE = 0.10;

  private static final double DEBUG_CHECKS_SHARE = 0.35;
  private static final double DEBUG_CHANGES_SHARE = 0.25;
  private static final double DEBUG_PLAN_SHARE = 0.06;

  private static final double DOCUMENT_REJECTED_SHARE = 0.12;
  private static final double DOCUMENT_CHANGES_SHARE = 0.35;
  private static final double DOCUMENT_LIST_SHARE = 0.08;
  private static final double DOCUMENT_README_SHARE = 0.15;

  private static final double KEEP_REPORT_SHARE = 0.25;
  private static final double KEEP_NOTES_SHARE = 0.15;
  private static final double KEEP_CHANGES_SHARE = 0.45;

  private static final double NOTES_SHARE = 0.06;

  /** Below this a diff says nothing, and the file is named as not shown instead. */
  private static final int MIN_CHANGE_TOKENS = 60;

  private static final int MAX_DOCUMENTS = 60;

  private final ArchitectureService architecture;
  private final ProjectNotes notes;
  private final ReadFileTool files;
  private final ProjectContext settings;

  ChangeContexts(
      ArchitectureService architecture,
      ProjectNotes notes,
      ReadFileTool files,
      ProjectContext settings) {
    this.architecture = architecture;
    this.notes = notes;
    this.files = files;
    this.settings = settings;
  }

  /**
   * @param notShown the files whose changes were cut or left out, which the review must admit
   */
  record ForReview(TaskContext context, List<String> notShown) {}

  ForReview forReview(
      TaskInfo task,
      PlanInfo plan,
      Changes changes,
      List<OperationInfo> checks,
      Toolbox.Session tools) {
    int budget = budget(task, null, tools);
    List<String> notShown = new ArrayList<>(changes.unreadable());
    List<ContextItem> items =
        new ArrayList<>(changes(changes, share(budget, REVIEW_CHANGES_SHARE), notShown));
    items.addAll(checks(checks, share(budget, REVIEW_CHECKS_SHARE)));
    items.add(plan(plan, share(budget, REVIEW_PLAN_SHARE)));
    items.addAll(notes(task, share(budget, NOTES_SHARE)));
    return new ForReview(new TaskContext(budget, items, Map.of()), notShown);
  }

  /**
   * @param failed the verifications that failed
   */
  TaskContext forDebug(
      TaskInfo task,
      PlanInfo plan,
      Changes changes,
      List<OperationInfo> failed,
      Toolbox.Session tools) {
    int budget = budget(task, null, tools);
    List<ContextItem> items = new ArrayList<>(checks(failed, share(budget, DEBUG_CHECKS_SHARE)));
    items.addAll(changes(changes, share(budget, DEBUG_CHANGES_SHARE), new ArrayList<>()));
    items.add(plan(plan, share(budget, DEBUG_PLAN_SHARE)));
    items.addAll(notes(task, share(budget, NOTES_SHARE)));
    return new TaskContext(budget, items, Map.of());
  }

  /**
   * @param earlier what was proposed in this step so far
   * @param read reads the files of a change set
   */
  TaskContext forDocumentation(
      StepWork work,
      Changes changes,
      List<OperationInfo> earlier,
      Function<OperationInfo, List<FileChange>> read,
      Toolbox.Session tools) {
    TaskInfo task = work.task();
    int budget = budget(task, work.feedback(), tools);
    List<ContextItem> items = new ArrayList<>();
    ContextBuilder.lastProposal(earlier, read, share(budget, DOCUMENT_REJECTED_SHARE))
        .ifPresent(items::add);
    items.addAll(changes(changes, share(budget, DOCUMENT_CHANGES_SHARE), new ArrayList<>()));
    List<ProjectMap.Document> documents =
        architecture.get(work.project().id(), false).map().documentation().stream()
            .filter(document -> FileKinds.isDocumentation(document.path()))
            .toList();
    items.add(
        new ContextItem(
            ContextItem.Kind.PROJECT,
            "The documentation of the project",
            ToolText.cut(listed(documents), share(budget, DOCUMENT_LIST_SHARE))));
    documents.stream()
        .filter(document -> document.kind() == ProjectMap.DocumentKind.README)
        .map(ProjectMap.Document::path)
        .min((a, b) -> Integer.compare(a.length(), b.length())) // The one at the root.
        .ifPresent(path -> {
          try {
            int room = share(budget, DOCUMENT_README_SHARE);
            items.add(
                new ContextItem(
                    ContextItem.Kind.SNIPPET, path, files.run(tools.context(room), path).text()));
          } catch (AgentTool.ToolFailure e) {
            // It cannot be read; its name is in the list.
          }
        });
    items.addAll(notes(task, share(budget, NOTES_SHARE)));
    return new TaskContext(budget, items, Map.of());
  }

  /**
   * @param report what the task did, as the memory keeps it
   */
  TaskContext forNotes(TaskInfo task, String report, Changes changes, Toolbox.Session tools) {
    int budget = budget(task, null, tools);
    List<ContextItem> items = new ArrayList<>();
    items.add(
        new ContextItem(
            ContextItem.Kind.NOTE,
            "SESSION: the report of this task",
            ToolText.cut(report, share(budget, KEEP_REPORT_SHARE))));
    // The report itself would be the best match for the request: it is above already.
    notes.find(task.projectId(), task.request(), share(budget, KEEP_NOTES_SHARE)).stream()
        .filter(note -> !note.title().endsWith(TaskReport.title(task)))
        .forEach(
            note -> items.add(new ContextItem(ContextItem.Kind.NOTE, note.title(), note.body())));
    items.addAll(changes(changes, share(budget, KEEP_CHANGES_SHARE), new ArrayList<>()));
    return new TaskContext(budget, items, Map.of());
  }

  private int budget(TaskInfo task, String feedback, Toolbox.Session tools) {
    return ContextBudget.input(settings.contextWindow())
        - ContextBudget.fixed(task.request(), feedback, tools.offered());
  }

  /** A diff for each file; room a short one leaves goes to the next ones. */
  private static List<ContextItem> changes(Changes changes, int budget, List<String> notShown) {
    List<ContextItem> items = new ArrayList<>();
    int room = budget;
    int left = changes.files().size();
    for (Changed change : changes.files()) {
      String title = change.action().name().toLowerCase(Locale.ROOT) + " " + change.path();
      int overhead = ToolText.tokens(title) + ContextItem.BOUNDARY_TOKENS;
      int part = Math.max(room / left--, MIN_CHANGE_TOKENS + overhead);
      if (part > room) {
        notShown.add(change.path());
        continue;
      }
      String diff = change.diff();
      if (ToolText.tokens(diff) > part - overhead) {
        notShown.add(change.path());
      }
      ContextItem item =
          new ContextItem(ContextItem.Kind.CHANGE, title, ToolText.cut(diff, part - overhead));
      room -= item.tokens();
      items.add(item);
    }
    return items;
  }

  /** Each verification with the end of what it printed, where a build says what failed. */
  static List<ContextItem> checks(List<OperationInfo> checks, int budget) {
    int part = Math.max(budget / Math.max(checks.size(), 1), 40);
    return checks.stream()
        .map(check ->
            new ContextItem(
                ContextItem.Kind.CHECK,
                "The verification " + check.command().name(),
                ContextBuilder.describe(check.command(), part)))
        .toList();
  }

  private static ContextItem plan(PlanInfo plan, int budget) {
    StringBuilder text = new StringBuilder(ContextBuilder.describe(plan));
    if (!plan.acceptanceCriteria().isEmpty()) {
      text.append("Acceptance criteria:\n");
      plan.acceptanceCriteria()
          .forEach(criterion -> text.append("- ").append(criterion).append('\n'));
    }
    return new ContextItem(
        ContextItem.Kind.PLAN, "The approved plan", ToolText.cut(text.toString(), budget));
  }

  private List<ContextItem> notes(TaskInfo task, int budget) {
    return notes.find(task.projectId(), task.request(), budget).stream()
        .map(note -> new ContextItem(ContextItem.Kind.NOTE, note.title(), note.body()))
        .toList();
  }

  private static String listed(List<ProjectMap.Document> documents) {
    return documents.stream()
        .limit(MAX_DOCUMENTS)
        .map(
            document -> document.path() + (document.title() == null ? "" : ": " + document.title()))
        .collect(Collectors.joining("\n"));
  }

  private static int share(int budget, double share) {
    return Math.max((int) (budget * share), 1);
  }
}
