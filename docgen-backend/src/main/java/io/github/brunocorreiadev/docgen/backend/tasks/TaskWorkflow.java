package io.github.brunocorreiadev.docgen.backend.tasks;

import io.github.brunocorreiadev.docgen.backend.audit.Actor;
import io.github.brunocorreiadev.docgen.backend.audit.AuditService;
import io.github.brunocorreiadev.docgen.backend.files.AuthorizedWriter;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskException.Reason;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * The operations the Orchestrator ({@code agents} package) uses to drive a task: advance it, submit
 * a plan, ask for an operation approval, record progress and checkpoints, fail it. Users never
 * reach this class; they use {@link TaskService}.
 *
 * <p>What reaches this class comes from models and is not trusted (target architecture §8): every
 * text is checked for size and control characters, every path for traversal, before it is stored.
 * Nothing here moves a task out of {@code WAITING_APPROVAL}: only the user's decision does.
 */
@Service
public class TaskWorkflow {

  public static final int MAX_STEP_TITLE_LENGTH = 200;
  public static final int MAX_STEP_KEY_LENGTH = 200;
  public static final int MAX_TEXT_LENGTH = 4000;
  public static final int MAX_FAILURE_MESSAGE_LENGTH = 2000;
  public static final int MAX_STEPS = 50;
  public static final int MAX_LIST_ITEMS = 50;
  public static final int MAX_FILES_PER_STEP = 100;
  public static final int MAX_TOUCHED_FILES = 1000;
  public static final int MAX_RESULT_LENGTH = 100_000;

  /** Failure code of a task that was running when DocGen stopped. Recoverable. */
  public static final String INTERRUPTED = "INTERRUPTED";

  /** Failure code of a task whose result did not pass one of the project's verifications. */
  public static final String VALIDATION_FAILED = "VALIDATION_FAILED";

  /**
   * Failure code of a task that needed more correction rounds than allowed. Recoverable (D-49): the
   * user can correct by hand what is missing, and what they approved so far is not lost.
   */
  public static final String ITERATION_LIMIT = "ITERATION_LIMIT";

  private static final Pattern SHA256 = Pattern.compile("[0-9a-f]{64}");

  /** States reached only through a dedicated method, never through {@link #advance}. */
  private static final Set<TaskState> NOT_BY_ADVANCE =
      EnumSet.of(
          TaskState.WAITING_APPROVAL, TaskState.APPROVED, TaskState.CANCELLED, TaskState.FAILED);

  private final TaskService service;
  private final TaskRepository tasks;
  private final TaskCheckpointRepository checkpoints;
  private final PlanRepository plans;
  private final PlanStepRepository steps;
  private final ApprovalRepository approvals;
  private final TaskTransitions transitions;
  private final TaskViews views;
  private final AuditService audit;
  private final TaskProperties properties;

  TaskWorkflow(
      TaskService service,
      TaskRepository tasks,
      TaskCheckpointRepository checkpoints,
      PlanRepository plans,
      PlanStepRepository steps,
      ApprovalRepository approvals,
      TaskTransitions transitions,
      TaskViews views,
      AuditService audit,
      TaskProperties properties) {
    this.service = service;
    this.tasks = tasks;
    this.checkpoints = checkpoints;
    this.plans = plans;
    this.steps = steps;
    this.approvals = approvals;
    this.transitions = transitions;
    this.views = views;
    this.audit = audit;
    this.properties = properties;
  }

  /**
   * Moves the task along the machine. A move back to {@code EXECUTING} from validation or review is
   * a correction round; past {@code docgen.tasks.max-corrections} rounds the task fails with {@link
   * #ITERATION_LIMIT} instead, and the returned task shows it.
   *
   * @throws TaskException {@code INVALID_STATE} if the machine has no such edge, for example
   *     because the user cancelled the task meanwhile
   */
  @Transactional
  public TaskInfo advance(UUID id, TaskState next, String reason) {
    if (NOT_BY_ADVANCE.contains(next)) {
      throw new IllegalArgumentException(next + " is reached through its own method");
    }
    Task task = service.loadForUpdate(id);
    if (task.state() == TaskState.WAITING_APPROVAL) {
      throw TaskException.invalidState(id, task.state(), "only the user's decision moves it");
    }
    if (task.state() == TaskState.APPROVED) {
      throw TaskException.invalidState(id, task.state(), "only the user starts the execution");
    }
    if (!task.state().canMoveTo(next)) {
      throw TaskException.invalidState(id, task.state(), "cannot move to " + next);
    }
    String why = TaskText.clean(reason, TaskService.MAX_COMMENT_LENGTH);
    if (task.state().isCorrection(next)) {
      task.countCorrection();
      if (task.correctionCount() > properties.maxCorrections()) {
        fail(
            task,
            ITERATION_LIMIT,
            "more than " + properties.maxCorrections() + " correction rounds",
            true,
            Actor.SYSTEM);
        return views.info(task);
      }
    }
    transitions.move(task, next, Actor.AGENT, why);
    return views.info(task);
  }

  /**
   * Stores a new plan version and asks the user to approve it: the task goes from {@code PLANNING}
   * to {@code WAITING_APPROVAL} with a pending {@code PLAN} approval for this version.
   */
  @Transactional
  public PlanInfo submitPlan(UUID id, PlanDraft draft) {
    Task task = service.loadForUpdate(id);
    if (task.state() != TaskState.PLANNING) {
      throw TaskException.invalidState(id, task.state(), "a plan is submitted while PLANNING");
    }
    requireValid(draft);
    int version = plans.findTopByTaskIdOrderByVersionDesc(id).map(Plan::version).orElse(0) + 1;

    var now = transitions.now();
    Plan plan =
        plans.save(
            new Plan(
                id,
                version,
                draft.summary(),
                TaskJson.write(draft.risks()),
                TaskJson.write(draft.acceptanceCriteria()),
                now));
    int index = 0;
    for (PlanDraft.Step step : draft.steps()) {
      index++;
      steps.save(
          new PlanStep(
              plan.id(),
              index,
              step.title(),
              step.description(),
              TaskJson.write(paths(step.files(), "step " + index))));
    }
    task.planned(draft.steps().size(), now);
    approvals.save(new Approval(id, ApprovalKind.PLAN, version, now));
    transitions.move(task, TaskState.WAITING_APPROVAL, Actor.AGENT, "plan v" + version);
    audit.record(
        Actor.AGENT,
        "PLAN_SUBMITTED",
        task.projectId(),
        id,
        Map.of("version", version, "steps", draft.steps().size()));
    return views.plan(plan);
  }

  /**
   * Checks a plan as untrusted input: its size, its control characters and its paths. The Planner
   * calls it before submitting, so that a refused plan goes back to the model with the reason.
   *
   * @throws TaskException {@code INVALID_INPUT}
   */
  public static void requireValid(PlanDraft draft) {
    TaskText.multiline(draft.summary(), MAX_TEXT_LENGTH, "summary");
    if (draft.steps().isEmpty() || draft.steps().size() > MAX_STEPS) {
      throw new TaskException(
          Reason.INVALID_INPUT, "a plan has between 1 and " + MAX_STEPS + " steps");
    }
    items(draft.risks(), "risk");
    items(draft.acceptanceCriteria(), "acceptance criterion");
    int index = 0;
    for (PlanDraft.Step step : draft.steps()) {
      index++;
      String where = "step " + index;
      TaskText.line(step.title(), MAX_STEP_TITLE_LENGTH, where + " title");
      TaskText.multiline(step.description(), MAX_TEXT_LENGTH, where + " description");
      paths(step.files(), where);
    }
  }

  /**
   * Stops an {@code EXECUTING} task until the user approves one operation, such as deleting a file
   * or running a command (D-35, D-36).
   *
   * @param number the operation's number within the task, which the decision must name; higher than
   *     that of every approval before it
   * @param description what the user is asked about; it goes into the transition's reason
   */
  @Transactional
  public void requestOperationApproval(UUID id, int number, String description) {
    Task task = service.loadForUpdate(id);
    if (task.state() != TaskState.EXECUTING) {
      throw TaskException.invalidState(id, task.state(), "operations are approved while EXECUTING");
    }
    String what = TaskText.multiline(description, TaskService.MAX_COMMENT_LENGTH, "description");
    if (approvals.existsByTaskIdAndKindAndSubjectVersionGreaterThanEqual(
        id, ApprovalKind.OPERATION, number)) {
      throw new TaskException(
          Reason.INVALID_INPUT, "operation " + number + " or a later one was already asked about");
    }
    approvals.save(new Approval(id, ApprovalKind.OPERATION, number, transitions.now()));
    transitions.move(task, TaskState.WAITING_APPROVAL, Actor.AGENT, what);
    audit.record(
        Actor.AGENT,
        "APPROVAL_REQUESTED",
        task.projectId(),
        id,
        Map.of("kind", ApprovalKind.OPERATION.name(), "version", number));
  }

  /**
   * Locks the task's row until the end of the caller's transaction and returns its state. Whoever
   * keeps records of its own about a task takes this lock first, so that a cancellation in the
   * middle comes before or after them, never in between.
   */
  @Transactional(propagation = Propagation.MANDATORY)
  public TaskState lock(UUID id) {
    return service.loadForUpdate(id).state();
  }

  /**
   * {@link #lock} for work that only makes sense in one state.
   *
   * @throws TaskException {@code INVALID_STATE} in any other, for example after a cancellation
   */
  @Transactional(propagation = Propagation.MANDATORY)
  public void requireLocked(UUID id, TaskState expected) {
    TaskState state = lock(id);
    if (state != expected) {
      throw TaskException.invalidState(id, state, "not " + expected);
    }
  }

  /** How many correction rounds the task still has. */
  @Transactional(readOnly = true)
  public int correctionsLeft(UUID id) {
    return Math.max(properties.maxCorrections() - service.load(id).correctionCount(), 0);
  }

  /**
   * Gives an {@code EXECUTING} task whose steps are all done one more (D-49).
   *
   * <p>With a step left to do, a resume compares the files again with what the earlier steps wrote.
   * The user may have corrected some by hand since: they are recorded as they are now, or that
   * resume would refuse to go on because of them.
   *
   * @param stepKey names the checkpoint this takes
   */
  @Transactional
  public void addStep(UUID id, String stepKey) {
    Task task = service.loadForUpdate(id);
    if (task.state() != TaskState.EXECUTING) {
      throw TaskException.invalidState(id, task.state(), "steps are added while EXECUTING");
    }
    if (task.totalSteps() == null || task.completedSteps() < task.totalSteps()) {
      throw TaskException.invalidState(id, task.state(), "a step is not done yet");
    }
    task.stepAdded(transitions.now());
    checkpoint(
        id,
        new CheckpointDraft(
            stepKey, task.completedSteps(), Map.of(), service.touchedFilesNow(task).hashes()));
  }

  /** Shows which step runs now ({@code progress.currentStep}). */
  @Transactional
  public TaskInfo startStep(UUID id, String title) {
    Task task = working(id);
    task.stepStarted(TaskText.line(title, MAX_STEP_TITLE_LENGTH, "step title"), transitions.now());
    return views.info(task);
  }

  /**
   * Records what a finished step left behind: its result and the hash of each file it wrote (null
   * for a file it deleted). A resume starts from the last checkpoint and checks those hashes first
   * (D-42). Returns the checkpoint's sequence number.
   */
  @Transactional
  public int checkpoint(UUID id, CheckpointDraft draft) {
    Task task = working(id);
    String key = TaskText.line(draft.stepKey(), MAX_STEP_KEY_LENGTH, "step key");
    Integer total = task.totalSteps();
    if (draft.completedSteps() < 0 || (total != null && draft.completedSteps() > total)) {
      throw new TaskException(Reason.INVALID_INPUT, "completed steps out of range");
    }
    if (draft.touchedFiles().size() > MAX_TOUCHED_FILES) {
      throw new TaskException(Reason.INVALID_INPUT, "more than " + MAX_TOUCHED_FILES + " files");
    }
    Map<String, String> touched = new LinkedHashMap<>();
    draft
        .touchedFiles()
        .forEach((path, hash) -> {
          if (hash != null && !SHA256.matcher(hash).matches()) {
            throw new TaskException(Reason.INVALID_INPUT, "invalid SHA-256 for " + path);
          }
          touched.put(path(path, "touched file"), hash);
        });
    String result = TaskJson.write(draft.result());
    if (result.length() > MAX_RESULT_LENGTH) {
      throw new TaskException(Reason.INVALID_INPUT, "result is longer than " + MAX_RESULT_LENGTH);
    }
    int sequence =
        checkpoints.findTopByTaskIdOrderBySequenceDesc(id).map(TaskCheckpoint::sequence).orElse(0)
            + 1;
    var now = transitions.now();
    checkpoints.save(
        new TaskCheckpoint(
            id,
            sequence,
            task.state(),
            key,
            draft.completedSteps(),
            result,
            TaskJson.write(touched),
            now));
    task.stepsCompleted(draft.completedSteps(), now);
    return sequence;
  }

  /**
   * Fails the task with a stable code. {@code recoverable} says whether {@link TaskService#resume}
   * may pick it up again; a pending approval is withdrawn.
   */
  @Transactional
  public TaskInfo fail(UUID id, String code, String message, boolean recoverable, Actor actor) {
    Task task = service.loadForUpdate(id);
    fail(task, TaskText.code(code, "failure code"), message, recoverable, actor);
    return views.info(task);
  }

  /**
   * At startup, fails every task a previous run left for an agent when it stopped (crash, power
   * loss, Ctrl+C) with {@link #INTERRUPTED}, recoverable: the working states, and {@code CREATED},
   * whose turn had not come. Only one process opens the database at a time (D-30), so nobody else
   * is working on them or is going to.
   *
   * @return the ids of the tasks it failed
   */
  @Transactional
  public List<UUID> failInterrupted() {
    List<UUID> failed = new ArrayList<>();
    Set<TaskState> left = EnumSet.copyOf(TaskState.workingStates());
    left.add(TaskState.CREATED);
    for (Task task : tasks.findByStateIn(left)) {
      fail(
          task,
          INTERRUPTED,
          "DocGen stopped while the task was " + task.state(),
          true,
          Actor.SYSTEM);
      failed.add(task.id());
    }
    return failed;
  }

  private void fail(Task task, String code, String message, boolean recoverable, Actor actor) {
    if (task.state().isFinal()) {
      throw TaskException.invalidState(task.id(), task.state(), "already final");
    }
    TaskState from = task.state();
    String text = TaskText.clean(message, MAX_FAILURE_MESSAGE_LENGTH);
    transitions.withdrawPending(task, actor);
    transitions.fail(task, code, text == null ? "" : text, recoverable, actor);
    audit.record(
        actor,
        "TASK_FAILED",
        task.projectId(),
        task.id(),
        Map.of("code", code, "recoverable", recoverable, "from", from.name()));
  }

  private Task working(UUID id) {
    Task task = service.loadForUpdate(id);
    if (!task.state().isWorking()) {
      throw TaskException.invalidState(id, task.state(), "no step runs");
    }
    return task;
  }

  private static void items(List<String> values, String what) {
    if (values.size() > MAX_LIST_ITEMS) {
      throw new TaskException(Reason.INVALID_INPUT, "more than " + MAX_LIST_ITEMS + " " + what);
    }
    values.forEach(value -> TaskText.multiline(value, MAX_TEXT_LENGTH, what));
  }

  private static List<String> paths(List<String> values, String where) {
    if (values.size() > MAX_FILES_PER_STEP) {
      throw new TaskException(
          Reason.INVALID_INPUT, where + " lists more than " + MAX_FILES_PER_STEP + " files");
    }
    return values.stream().map(value -> path(value, where + " file")).distinct().toList();
  }

  /** A path relative to the repository, with {@code /} as separator, or {@code INVALID_INPUT}. */
  private static String path(String value, String what) {
    if (!AuthorizedWriter.isValidRelativePath(value)) {
      throw new TaskException(Reason.INVALID_INPUT, what + " is not a safe relative path");
    }
    return value.replace('\\', '/');
  }
}
