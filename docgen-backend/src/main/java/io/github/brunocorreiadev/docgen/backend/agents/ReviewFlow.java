package io.github.brunocorreiadev.docgen.backend.agents;

import io.github.brunocorreiadev.docgen.backend.agents.ChangedFiles.Changes;
import io.github.brunocorreiadev.docgen.backend.executions.CorrectionInfo;
import io.github.brunocorreiadev.docgen.backend.executions.CorrectionSource;
import io.github.brunocorreiadev.docgen.backend.executions.ExecutionInfo;
import io.github.brunocorreiadev.docgen.backend.executions.ExecutionService;
import io.github.brunocorreiadev.docgen.backend.files.AuthorizedWriter;
import io.github.brunocorreiadev.docgen.backend.reviews.Finding;
import io.github.brunocorreiadev.docgen.backend.reviews.ReviewInfo;
import io.github.brunocorreiadev.docgen.backend.reviews.ReviewWorkflow;
import io.github.brunocorreiadev.docgen.backend.tasks.PlanInfo;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskInfo;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskService;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskText;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskWorkflow;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectInfo;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.stereotype.Component;

/**
 * The Orchestrator's part of a review: at the end of an execution, or because the user asked for
 * one later. A review only helps, so whatever goes wrong with it is recorded in the review and
 * nowhere else (D-49).
 */
@Component
class ReviewFlow {

  static final String NOTHING_TO_REVIEW = "NOTHING_TO_REVIEW";

  private final TaskService tasks;
  private final ExecutionService executions;
  private final ReviewWorkflow records;
  private final ChangedFiles changed;
  private final ChangeContexts contexts;
  private final ResultEvidence evidence;
  private final ReviewerAgent reviewing;
  private final Toolbox toolbox;
  private final AgentDesk desk;
  private final AgentDefinition reviewer;

  ReviewFlow(
      TaskService tasks,
      ExecutionService executions,
      ReviewWorkflow records,
      ChangedFiles changed,
      ChangeContexts contexts,
      ResultEvidence evidence,
      ReviewerAgent reviewing,
      Toolbox toolbox,
      AgentDesk desk,
      AgentDefinition reviewerDefinition) {
    this.tasks = tasks;
    this.executions = executions;
    this.records = records;
    this.changed = changed;
    this.contexts = contexts;
    this.evidence = evidence;
    this.reviewing = reviewing;
    this.toolbox = toolbox;
    this.desk = desk;
    this.reviewer = reviewerDefinition;
  }

  /**
   * What came of the review of an execution.
   *
   * @param review null when there was nothing to review or nobody to do it
   * @param missing why there is no finished review; null when there is one
   */
  record Outcome(ReviewInfo review, String missing) {}

  /** Reviews what the task's last execution changed. */
  Outcome review(AgentRun run, TaskInfo task, ProjectInfo project, Supplier<String> model) {
    ExecutionInfo execution = executions.list(task.id()).getLast();
    // Before any file is read: an edit in between then makes the review older, never newer.
    ResultEvidence.Known known = evidence.about(project, execution);
    Toolbox.Session tools = toolbox.open(reviewer, run, project);
    Changes changes = changed.of(execution, tools.reader());
    if (changes.isEmpty()) {
      return new Outcome(null, "nothing changed");
    }
    String name;
    try {
      name = model.get();
    } catch (AgentFailure e) {
      return new Outcome(null, e.getMessage());
    }
    ReviewInfo begun = records.begin(task.id(), execution.id(), name, false);
    ReviewInfo review = carryOut(run, task, project, execution, begun, known, changes, tools);
    return new Outcome(review, review.verdict() == null ? review.failureMessage() : null);
  }

  /**
   * Answers the user's request to review a finished task.
   *
   * @param project may fail, when the repository is not there any more
   */
  void answer(AgentRun run, TaskInfo task, ReviewInfo asked, Supplier<ProjectInfo> project) {
    ExecutionInfo execution =
        executions.list(task.id()).stream()
            .filter(candidate -> candidate.id().equals(asked.executionId()))
            .findFirst()
            .orElseThrow();
    ProjectInfo opened;
    ResultEvidence.Known known;
    Toolbox.Session tools;
    Changes changes;
    try {
      opened = project.get();
      known = evidence.about(opened, execution);
      tools = toolbox.open(reviewer, run, opened);
      changes = changed.of(execution, tools.reader());
      if (changes.isEmpty()) {
        throw new AgentFailure(
            NOTHING_TO_REVIEW, "nothing the task changed is still on disk as it left it");
      }
    } catch (RuntimeException e) {
      fail(asked, AgentFailure.of(e), List.of());
      return;
    }
    carryOut(run, task, opened, execution, asked, known, changes, tools);
  }

  private ReviewInfo carryOut(
      AgentRun run,
      TaskInfo task,
      ProjectInfo project,
      ExecutionInfo execution,
      ReviewInfo begun,
      ResultEvidence.Known known,
      Changes changes,
      Toolbox.Session tools) {
    UUID id = task.id();
    PlanInfo plan = tasks.plan(id, execution.planVersion());
    List<Finding> findings = ReviewRules.of(plan, changes, known.verifications());
    try {
      return desk.doing(
          id,
          reviewer,
          "Reviewing what was changed",
          () -> {
            ChangeContexts.ForReview gathered =
                contexts.forReview(task, plan, changes, known.verifications().current(), tools);
            ReviewDraft draft =
                reviewing.review(
                    reviewer, task, project, begun.model(), gathered.context(), tools, run);
            run.check();
            List<Finding> all = new ArrayList<>(findings);
            if (!gathered.notShown().isEmpty()) {
              all.add(ReviewRules.notShown(gathered.notShown()));
            }
            // A model may take minutes, and the user goes on working.
            boolean same = Objects.equals(known.content(), evidence.content(project));
            if (!same) {
              all.add(ReviewRules.changedMeanwhile());
            }
            all.addAll(draft.findings());
            return records.finish(begun.id(), draft.summary(), all, same ? known.content() : null);
          });
    } catch (RuntimeException e) {
      return fail(begun, AgentFailure.of(e), findings);
    }
  }

  private ReviewInfo fail(ReviewInfo review, AgentFailure failure, List<Finding> findings) {
    return records.fail(review.id(), failure.code(), failure.getMessage(), findings);
  }

  /**
   * The step that solves what a review asks for. Written by DocGen from the findings: they already
   * say what is wrong and where, so nobody has to investigate.
   */
  static CorrectionInfo correction(ReviewInfo review) {
    List<Finding> serious = review.findings().stream().filter(Finding::mustBeSolved).toList();
    StringBuilder text = new StringBuilder("Solve these findings of the review:\n");
    for (Finding finding : serious) {
      text.append("- ");
      if (finding.path() != null) {
        text.append(finding.path()).append(": ");
      }
      text.append(finding.message());
      if (finding.suggestion() != null) {
        text.append(" Suggestion: ").append(finding.suggestion());
      }
      text.append('\n');
    }
    return new CorrectionInfo(
        CorrectionSource.REVIEW,
        TaskText.truncate(review.summary(), TaskWorkflow.MAX_TEXT_LENGTH),
        serious.size() == 1
            ? "Solve the serious finding of the review"
            : "Solve the " + serious.size() + " serious findings of the review",
        TaskText.truncate(text.toString(), TaskWorkflow.MAX_TEXT_LENGTH),
        serious.stream()
            .map(Finding::path)
            .filter(Objects::nonNull)
            .filter(AuthorizedWriter::isValidRelativePath)
            .distinct()
            .toList());
  }
}
