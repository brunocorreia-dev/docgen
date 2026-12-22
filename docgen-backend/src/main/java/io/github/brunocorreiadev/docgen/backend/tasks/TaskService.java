package io.github.brunocorreiadev.docgen.backend.tasks;

import io.github.brunocorreiadev.docgen.backend.audit.Actor;
import io.github.brunocorreiadev.docgen.backend.audit.AuditService;
import io.github.brunocorreiadev.docgen.backend.files.AuthorizedWriter;
import io.github.brunocorreiadev.docgen.backend.files.WriteRefusedException;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskException.Reason;
import io.github.brunocorreiadev.docgen.backend.workspace.OpenedProject;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectService;
import io.github.brunocorreiadev.docgen.backend.workspace.RepositoryStatus;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * What a user can do with tasks: create, list, read, approve, reject, cancel and resume. The CLI
 * and, from B4, the REST API call this class; the agents use {@link TaskWorkflow}. Every change is
 * one transaction holding the new state, its {@code task_transition} row and its audit record.
 */
@Service
public class TaskService {

  /** Longest request, as in the contract's {@code TaskCreate.request}. */
  public static final int MAX_REQUEST_LENGTH = 8000;

  /** Longest rejection comment, as in the contract's {@code RejectionDecision.comment}. */
  public static final int MAX_COMMENT_LENGTH = 4000;

  /** Longest model name, the engine contract's limit. */
  public static final int MAX_MODEL_LENGTH = 200;

  private final TaskRepository tasks;
  private final TaskTransitionRepository history;
  private final TaskCheckpointRepository checkpoints;
  private final PlanRepository plans;
  private final ApprovalRepository approvals;
  private final TaskSearch search;
  private final TaskTransitions transitions;
  private final TaskViews views;
  private final ProjectService projects;
  private final AuthorizedWriter files;
  private final AuditService audit;
  private final UnfinishedChanges unfinished;

  TaskService(
      TaskRepository tasks,
      TaskTransitionRepository history,
      TaskCheckpointRepository checkpoints,
      PlanRepository plans,
      ApprovalRepository approvals,
      TaskSearch search,
      TaskTransitions transitions,
      TaskViews views,
      ProjectService projects,
      AuthorizedWriter files,
      AuditService audit,
      UnfinishedChanges unfinished) {
    this.tasks = tasks;
    this.history = history;
    this.checkpoints = checkpoints;
    this.plans = plans;
    this.approvals = approvals;
    this.search = search;
    this.transitions = transitions;
    this.views = views;
    this.projects = projects;
    this.files = files;
    this.audit = audit;
    this.unfinished = unfinished;
  }

  /** {@link #create(UUID, String, String)} for a task that names no model. */
  @Transactional
  public TaskInfo create(UUID projectId, String request) {
    return create(projectId, request, null);
  }

  /**
   * Records a new task in {@code CREATED}. The Orchestrator of the {@code agents} package takes it
   * from there once this transaction commits. The interfaces create tasks through it, because it
   * also checks that a model was chosen.
   *
   * @param model the model the agents use, already checked, or null
   * @throws io.github.brunocorreiadev.docgen.backend.workspace.WorkspaceException {@code
   *     PROJECT_NOT_FOUND} for an unknown project
   */
  @Transactional
  public TaskInfo create(UUID projectId, String request, String model) {
    Objects.requireNonNull(projectId, "projectId");
    TaskText.multiline(request, MAX_REQUEST_LENGTH, "request");
    projects.open(projectId);
    Task task =
        tasks.save(new Task(UUID.randomUUID(), projectId, request, model, transitions.now()));
    transitions.created(task, Actor.USER);
    // The request itself stays in the task row; the audit keeps only its size, so the trail
    // does not hold a second copy of what the user wrote.
    audit.record(
        Actor.USER,
        "TASK_CREATED",
        projectId,
        task.id(),
        Map.of("requestLength", request.length()));
    return views.info(task);
  }

  @Transactional(readOnly = true)
  public TaskPage list(TaskQuery query) {
    TaskCursor.Position after =
        query.cursor() == null ? null : TaskCursor.decode(query, query.cursor());
    List<Task> rows = search.page(query, after);
    boolean more = rows.size() > query.limit();
    List<Task> page = more ? rows.subList(0, query.limit()) : rows;
    String next = null;
    if (more) {
      Task last = page.get(page.size() - 1);
      Instant key = query.sort() == TaskQuery.Sort.CREATED_AT ? last.createdAt() : last.updatedAt();
      next = TaskCursor.encode(query, key, last.id());
    }
    return new TaskPage(views.infos(page), next);
  }

  /** Tasks that are not over: what {@code docgen status} and the API report as active. */
  @Transactional(readOnly = true)
  public long countActive() {
    return tasks.countByStateNotIn(TaskState.finalStates());
  }

  @Transactional(readOnly = true)
  public TaskInfo get(UUID id) {
    return views.info(load(id));
  }

  /**
   * Tasks whose id starts with {@code prefix}, for the short ids the CLI prints (B3-T6).
   *
   * <p>The same filter as {@code GET /tasks?idPrefix=}, so the CLI resolves a short id the same way
   * in process and against the server. The prefix is case-insensitive and may hold only hex digits
   * and dashes ({@link TaskQuery} refuses anything else, the empty text included). At most {@code
   * max} tasks come back: the caller only needs to tell "one" from "several".
   */
  @Transactional(readOnly = true)
  public List<TaskInfo> findByIdPrefix(String prefix, int max) {
    if (max < 1 || max > TaskQuery.MAX_LIMIT) {
      throw new IllegalArgumentException("max must be between 1 and " + TaskQuery.MAX_LIMIT);
    }
    // null would mean "every id"; here it is a prefix nobody typed, so it is refused like "".
    String text = prefix == null ? "" : prefix;
    return list(TaskQuery.firstPage().withIdPrefix(text).withLimit(max)).items();
  }

  /** The state history of a task, oldest first. */
  @Transactional(readOnly = true)
  public List<TaskTransitionInfo> transitions(UUID id) {
    load(id);
    return history.findByTaskIdOrderBySequenceAsc(id).stream().map(TaskTransition::toInfo).toList();
  }

  /** The latest plan of a task, or {@code PLAN_NOT_FOUND} before the first plan. */
  @Transactional(readOnly = true)
  public PlanInfo plan(UUID id) {
    load(id);
    return plans
        .findTopByTaskIdOrderByVersionDesc(id)
        .map(views::plan)
        .orElseThrow(() -> new TaskException(Reason.PLAN_NOT_FOUND, "task " + id + " has no plan"));
  }

  /** One version of the plan of a task, or {@code PLAN_NOT_FOUND}. */
  @Transactional(readOnly = true)
  public PlanInfo plan(UUID id, int version) {
    load(id);
    return plans
        .findByTaskIdAndVersion(id, version)
        .map(views::plan)
        .orElseThrow(() ->
            new TaskException(
                Reason.PLAN_NOT_FOUND, "task " + id + " has no version " + version + " of a plan"));
  }

  /**
   * The user's answer to the latest plan, when they rejected it: what the next version must take
   * into account. Empty when there is no plan, or its latest version was not rejected.
   */
  @Transactional(readOnly = true)
  public Optional<PlanRejection> rejection(UUID id) {
    load(id);
    return plans
        .findTopByTaskIdOrderByVersionDesc(id)
        .flatMap(plan ->
            approvals
                .findByTaskIdAndKindAndSubjectVersionAndState(
                    id, ApprovalKind.PLAN, plan.version(), ApprovalState.REJECTED)
                .map(approval -> new PlanRejection(views.plan(plan), approval.comment())));
  }

  /**
   * Approves the pending plan or operation. The user names the kind and version they saw: if the
   * pending approval is another one (a newer plan arrived meanwhile), the call fails with {@code
   * APPROVAL_OUTDATED} instead of approving something the user did not read.
   */
  @Transactional
  public TaskInfo approve(UUID id, ApprovalKind kind, int version) {
    Task task = loadForUpdate(id);
    Approval pending = pending(task, kind, version);
    transitions.decide(pending, ApprovalState.APPROVED, Actor.USER, null);
    TaskState next = kind == ApprovalKind.PLAN ? TaskState.APPROVED : TaskState.EXECUTING;
    transitions.move(task, next, Actor.USER, "approved " + kind + " v" + version);
    audit.record(
        Actor.USER,
        "APPROVAL_GRANTED",
        task.projectId(),
        id,
        Map.of("kind", kind.name(), "version", version));
    return views.info(task);
  }

  /**
   * Rejects the pending plan or operation. A rejected plan sends the task back to {@code PLANNING}
   * with the comment as input; a rejected operation sends it back to {@code EXECUTING}, where the
   * Executor goes on without that operation.
   */
  @Transactional
  public TaskInfo reject(UUID id, ApprovalKind kind, int version, String comment) {
    TaskText.multiline(comment, MAX_COMMENT_LENGTH, "comment");
    Task task = loadForUpdate(id);
    Approval pending = pending(task, kind, version);
    transitions.decide(pending, ApprovalState.REJECTED, Actor.USER, comment);
    TaskState next = kind == ApprovalKind.PLAN ? TaskState.PLANNING : TaskState.EXECUTING;
    transitions.move(task, next, Actor.USER, comment);
    audit.record(
        Actor.USER,
        "APPROVAL_REJECTED",
        task.projectId(),
        id,
        Map.of("kind", kind.name(), "version", version));
    return views.info(task);
  }

  /**
   * Starts executing the approved plan, a decision of its own (D-48). The interfaces call {@code
   * ExecutionService.start}, which also checks that the project allows writes and keeps the record
   * of the execution.
   */
  @Transactional
  public TaskInfo startExecution(UUID id) {
    Task task = loadForUpdate(id);
    if (task.state() != TaskState.APPROVED) {
      throw TaskException.invalidState(id, task.state(), "only an approved plan is executed");
    }
    transitions.move(task, TaskState.EXECUTING, Actor.USER, "execution started");
    audit.record(Actor.USER, "EXECUTION_STARTED", task.projectId(), id, Map.of());
    return views.info(task);
  }

  /**
   * Cancels a task that is not final. The task is {@code CANCELLED} when this returns. An agent
   * still working on it is told to stop once this commits; whatever it tries to record until then
   * is refused, because the state is final.
   */
  @Transactional
  public TaskInfo cancel(UUID id) {
    Task task = loadForUpdate(id);
    if (task.state().isFinal()) {
      throw TaskException.invalidState(id, task.state(), "already final");
    }
    TaskState from = task.state();
    transitions.withdrawPending(task, Actor.USER);
    transitions.move(task, TaskState.CANCELLED, Actor.USER, "cancelled by the user");
    audit.record(Actor.USER, "TASK_CANCELLED", task.projectId(), id, Map.of("from", from.name()));
    return views.info(task);
  }

  /**
   * Resumes a task that failed with {@code recoverable = true} (D-42): back to the state and step
   * count of its last checkpoint, or to {@code CREATED} if it has none. Every file the task touched
   * must still have the hash its checkpoints recorded; otherwise someone changed the repository
   * meanwhile and the call fails with {@code RESUME_CONFLICT}, listing the files, without changing
   * the task. {@link #replan} is the way out.
   *
   * <p>With every step done there is nothing left to write, only the verifications to run again:
   * the user is expected to have changed files, to make them pass (D-48).
   */
  @Transactional
  public TaskInfo resume(UUID id) {
    Task task = loadForUpdate(id);
    if (task.state() != TaskState.FAILED || !Boolean.TRUE.equals(task.failureRecoverable())) {
      throw TaskException.invalidState(id, task.state(), "only a recoverable failure resumes");
    }
    List<TaskCheckpoint> all = checkpoints.findByTaskIdOrderBySequenceAsc(id);
    TaskState target = TaskState.CREATED;
    int completed = 0;
    int sequence = 0;
    // The last hash of each file wins: a later step may have changed a file an earlier one wrote.
    Map<String, String> touched = new LinkedHashMap<>();
    for (TaskCheckpoint checkpoint : all) {
      touched.putAll(TaskJson.files(checkpoint.touchedFiles()));
      target = checkpoint.state();
      completed = checkpoint.completedSteps();
      sequence = checkpoint.sequence();
    }
    boolean stepsLeft = task.totalSteps() == null || completed < task.totalSteps();
    List<String> conflicts = stepsLeft ? changedFiles(task, touched) : List.of();
    if (!conflicts.isEmpty()) {
      throw new TaskException(
          Reason.RESUME_CONFLICT,
          conflicts.size() + " file(s) changed since the last checkpoint",
          conflicts);
    }
    String failure = task.failureCode();
    task.resumeTo(target, completed, transitions.now());
    transitions.resumed(task, Actor.USER, "resumed after " + failure);
    audit.record(
        Actor.USER,
        "TASK_RESUMED",
        task.projectId(),
        id,
        Map.of("failure", failure, "to", target.name(), "checkpoint", sequence));
    return views.info(task);
  }

  /**
   * Resumes a task that stopped because its result did not pass the project's verifications, with
   * all its correction rounds back (D-49). The verifications run again, on the files as they are
   * now, and what still fails is investigated. A plain {@link #resume} does the same with the
   * rounds that are left: a limit that any resume lifted would be no limit.
   */
  @Transactional
  public TaskInfo debug(UUID id) {
    Task task = loadForUpdate(id);
    boolean stopped =
        task.state() == TaskState.FAILED
            && (TaskWorkflow.VALIDATION_FAILED.equals(task.failureCode())
                || TaskWorkflow.ITERATION_LIMIT.equals(task.failureCode()));
    if (!stopped) {
      throw TaskException.invalidState(id, task.state(), "no verification failed");
    }
    task.forgetCorrections();
    audit.record(
        Actor.USER, "TASK_DEBUGGED", task.projectId(), id, Map.of("failure", task.failureCode()));
    return resume(id);
  }

  /**
   * Takes a task that failed back to {@code PLANNING}, whatever happened to its files (D-48): what
   * is on disk now is the new starting point, and the next plan is made from there. What the
   * earlier steps wrote stays written.
   */
  @Transactional
  public TaskInfo replan(UUID id) {
    Task task = loadForUpdate(id);
    if (task.state() != TaskState.FAILED || !Boolean.TRUE.equals(task.failureRecoverable())) {
      throw TaskException.invalidState(id, task.state(), "only a recoverable failure is replanned");
    }
    if (plans.findTopByTaskIdOrderByVersionDesc(id).isEmpty()) {
      throw new TaskException(Reason.PLAN_NOT_FOUND, "task " + id + " has no plan to replace");
    }
    List<TaskCheckpoint> all = checkpoints.findByTaskIdOrderBySequenceAsc(id);
    TouchedFiles now = touchedFilesNow(task);
    if (!now.unreadable().isEmpty()) {
      throw new TaskException(
          Reason.RESUME_CONFLICT,
          now.unreadable().size() + " file(s) cannot be read",
          now.unreadable());
    }
    String failure = task.failureCode();
    Instant at = transitions.now();
    task.resumeTo(TaskState.PLANNING, 0, at);
    checkpoints.save(
        new TaskCheckpoint(
            id,
            all.isEmpty() ? 1 : all.getLast().sequence() + 1,
            TaskState.PLANNING,
            "replan",
            0,
            "{}",
            TaskJson.write(now.hashes()),
            at));
    transitions.resumed(task, Actor.USER, "planning again after " + failure);
    audit.record(Actor.USER, "TASK_REPLANNED", task.projectId(), id, Map.of("failure", failure));
    return views.info(task);
  }

  /**
   * @param hashes of the files the task touched, as they are now; null for one that is not there
   * @param unreadable the ones that are not files DocGen may read any more
   */
  record TouchedFiles(Map<String, String> hashes, List<String> unreadable) {}

  TouchedFiles touchedFilesNow(Task task) {
    Set<String> paths = new LinkedHashSet<>();
    for (TaskCheckpoint checkpoint : checkpoints.findByTaskIdOrderBySequenceAsc(task.id())) {
      paths.addAll(TaskJson.files(checkpoint.touchedFiles()).keySet());
    }
    Map<String, String> hashes = new LinkedHashMap<>();
    List<String> unreadable = new ArrayList<>();
    if (!paths.isEmpty()) {
      Path root = repository(task);
      for (String path : paths) {
        try {
          hashes.put(path, files.currentHash(root, path).orElse(null));
        } catch (WriteRefusedException | UncheckedIOException e) {
          unreadable.add(path);
        }
      }
    }
    return new TouchedFiles(hashes, unreadable);
  }

  Task load(UUID id) {
    Objects.requireNonNull(id, "id");
    return tasks.findById(id).orElseThrow(() -> TaskException.notFound(id));
  }

  /** The task, locked for a change: see {@link TaskRepository#findForUpdate}. */
  Task loadForUpdate(UUID id) {
    Objects.requireNonNull(id, "id");
    return tasks.findForUpdate(id).orElseThrow(() -> TaskException.notFound(id));
  }

  private Approval pending(Task task, ApprovalKind kind, int version) {
    Objects.requireNonNull(kind, "kind");
    if (task.state() != TaskState.WAITING_APPROVAL) {
      throw TaskException.invalidState(task.id(), task.state(), "nothing to decide");
    }
    Approval pending =
        approvals
            .findByTaskIdAndState(task.id(), ApprovalState.PENDING)
            .orElseThrow(() ->
                TaskException.invalidState(task.id(), task.state(), "but no approval is pending"));
    if (!pending.matches(kind, version)) {
      throw new TaskException(
          Reason.APPROVAL_OUTDATED,
          "pending is "
              + pending.kind()
              + " v"
              + pending.subjectVersion()
              + ", not "
              + kind
              + " v"
              + version);
    }
    return pending;
  }

  /** Files whose current hash differs from the one recorded, or that can no longer be read. */
  private List<String> changedFiles(Task task, Map<String, String> touched) {
    if (touched.isEmpty()) {
      return List.of();
    }
    Path root = repository(task);
    Map<String, String> beingWritten = unfinished.of(task.id());
    List<String> conflicts = new ArrayList<>();
    for (Map.Entry<String, String> file : touched.entrySet()) {
      try {
        String now = files.currentHash(root, file.getKey()).orElse(null);
        boolean own =
            beingWritten.containsKey(file.getKey())
                && Objects.equals(now, beingWritten.get(file.getKey()));
        if (!own && !Objects.equals(now, file.getValue())) {
          conflicts.add(file.getKey());
        }
      } catch (WriteRefusedException | UncheckedIOException e) {
        // Replaced by a link, or unreadable: either way not the file the task left behind.
        conflicts.add(file.getKey());
      }
    }
    return conflicts;
  }

  private Path repository(Task task) {
    OpenedProject opened = projects.open(task.projectId());
    if (opened.repositoryStatus() != RepositoryStatus.AVAILABLE) {
      throw new TaskException(
          Reason.REPOSITORY_UNAVAILABLE, "repository is " + opened.repositoryStatus());
    }
    return opened.project().repositoryPath();
  }
}
