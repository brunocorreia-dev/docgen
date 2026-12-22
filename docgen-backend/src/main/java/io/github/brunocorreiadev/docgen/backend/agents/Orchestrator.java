package io.github.brunocorreiadev.docgen.backend.agents;

import io.github.brunocorreiadev.docgen.backend.ai.ProjectContext;
import io.github.brunocorreiadev.docgen.backend.audit.Actor;
import io.github.brunocorreiadev.docgen.backend.executions.ExecutionInfo;
import io.github.brunocorreiadev.docgen.backend.executions.ExecutionService;
import io.github.brunocorreiadev.docgen.backend.executions.OperationInfo;
import io.github.brunocorreiadev.docgen.backend.executions.OperationStatus;
import io.github.brunocorreiadev.docgen.backend.executions.StepInfo;
import io.github.brunocorreiadev.docgen.backend.knowledge.KnowledgeException;
import io.github.brunocorreiadev.docgen.backend.reviews.ReviewInfo;
import io.github.brunocorreiadev.docgen.backend.reviews.ReviewRequested;
import io.github.brunocorreiadev.docgen.backend.reviews.ReviewService;
import io.github.brunocorreiadev.docgen.backend.reviews.ReviewWorkflow;
import io.github.brunocorreiadev.docgen.backend.tasks.CheckpointDraft;
import io.github.brunocorreiadev.docgen.backend.tasks.PlanDraft;
import io.github.brunocorreiadev.docgen.backend.tasks.PlanInfo;
import io.github.brunocorreiadev.docgen.backend.tasks.PlanRejection;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskException;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskInfo;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskService;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskState;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskTransitioned;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskWorkflow;
import io.github.brunocorreiadev.docgen.backend.workspace.OpenedProject;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectInfo;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectService;
import io.github.brunocorreiadev.docgen.backend.workspace.RepositoryStatus;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Decides who works on a task next. Plain Java, no model (D-38).
 *
 * <p>It reacts to what the user decided, once that is committed (D-47): a task created, a plan
 * rejected, an execution started, an operation decided or a task resumed is queued, a task
 * cancelled is stopped. The API, the CLI and the GUI therefore behave the same and none of them has
 * to remember to call it. Tasks run one at a time, in order, on one thread: there is one inference
 * at a time anyway (D-24).
 */
@Service
public class Orchestrator implements AutoCloseable {

  static final String MODEL_NOT_CHOSEN = "MODEL_NOT_CHOSEN";
  static final String REPOSITORY_UNAVAILABLE = "REPOSITORY_UNAVAILABLE";

  private static final Duration CLOSE_WAIT = Duration.ofSeconds(10);
  private static final Logger log = LoggerFactory.getLogger(Orchestrator.class);

  private final TaskService tasks;
  private final TaskWorkflow workflow;
  private final ProjectService projects;
  private final ProjectContext settings;
  private final ContextBuilder contexts;
  private final PlannerAgent planning;
  private final Toolbox toolbox;
  private final AgentRegistry registry;
  private final AgentDesk desk;
  private final ExecutionFlow execution;
  private final ExecutionService executions;
  private final ReviewFlow reviewing;
  private final ReviewService reviews;
  private final ReviewWorkflow reviewRecords;
  private final AgentProperties properties;
  private final AgentDefinition self;
  private final AgentDefinition planner;

  // The queue, guarded by "queue".
  private final Deque<UUID> queue = new ArrayDeque<>();
  private AgentRun running;
  private Thread worker;
  private boolean closed;

  Orchestrator(
      TaskService tasks,
      TaskWorkflow workflow,
      ProjectService projects,
      ProjectContext settings,
      ContextBuilder contexts,
      PlannerAgent planning,
      Toolbox toolbox,
      AgentRegistry registry,
      AgentDesk desk,
      ExecutionFlow execution,
      ExecutionService executions,
      ReviewFlow reviewing,
      ReviewService reviews,
      ReviewWorkflow reviewRecords,
      AgentProperties properties,
      AgentDefinition orchestratorDefinition,
      AgentDefinition plannerDefinition) {
    this.tasks = tasks;
    this.workflow = workflow;
    this.projects = projects;
    this.settings = settings;
    this.contexts = contexts;
    this.planning = planning;
    this.toolbox = toolbox;
    this.registry = registry;
    this.desk = desk;
    this.execution = execution;
    this.executions = executions;
    this.reviewing = reviewing;
    this.reviews = reviews;
    this.reviewRecords = reviewRecords;
    this.properties = properties;
    this.self = orchestratorDefinition;
    this.planner = plannerDefinition;
  }

  /**
   * Creates a task and starts working on it. The model is settled now, so that a missing one is an
   * answer to the user and not a task that fails a moment later.
   *
   * @param model the model to use, or null for the one in the settings
   * @throws AgentException when there is no model to use
   */
  public TaskInfo submit(UUID projectId, String request, String model) {
    return tasks.create(projectId, request, chosen(model));
  }

  /**
   * Asks for a review of what a finished task changed, by the task's model or, for a task that
   * names none, the one in the settings.
   *
   * @throws AgentException when there is no model to use
   */
  public ReviewInfo requestReview(UUID taskId) {
    return reviews.request(taskId, chosen(tasks.get(taskId).model()));
  }

  private String chosen(String model) {
    try {
      return settings.model(model);
    } catch (IllegalStateException e) {
      throw new AgentException(AgentException.Reason.MODEL_NOT_CHOSEN, "no model was chosen");
    } catch (IllegalArgumentException e) {
      throw new AgentException(AgentException.Reason.INVALID_MODEL, "the model name is not valid");
    }
  }

  /** Every agent and the task it works on. */
  public List<AgentInfo> agents() {
    return registry.agents().stream()
        .map(agent -> new AgentInfo(agent, desk.taskOf(agent)))
        .toList();
  }

  /**
   * Stops working on a task without cancelling it: it fails as {@link TaskWorkflow#INTERRUPTED} and
   * can be resumed. Returns at once; the task changes when the agent has stopped.
   */
  public void interrupt(UUID taskId) {
    AgentRun run;
    synchronized (queue) {
      if (queue.remove(taskId)) {
        run = null;
      } else if (running != null && running.taskId().equals(taskId)) {
        run = running;
      } else {
        return;
      }
    }
    if (run == null) {
      interrupted(taskId);
    } else {
      run.stop();
    }
  }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  void onTransition(TaskTransitioned event) {
    if (event.actor() != Actor.USER || !properties.autostart()) {
      return;
    }
    switch (event.to()) {
      case CREATED, ANALYZING, PLANNING, EXECUTING -> enqueue(event.taskId());
      case CANCELLED -> stop(event.taskId());
      default -> {
        // An approved plan waits until the user starts its execution (D-48).
      }
    }
  }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  void onReviewRequested(ReviewRequested event) {
    if (properties.autostart()) {
      enqueue(event.taskId());
    }
  }

  private void enqueue(UUID taskId) {
    synchronized (queue) {
      if (closed) {
        return; // Recovered as interrupted by the next start.
      }
      if (!queue.contains(taskId)) {
        queue.add(taskId);
      }
      if (worker == null) {
        // Not a virtual thread: it must outlive the caller and is joined on close.
        worker = Thread.ofPlatform().daemon().name("docgen-orchestrator").start(this::work);
      }
      queue.notifyAll();
    }
  }

  private void stop(UUID taskId) {
    AgentRun run;
    synchronized (queue) {
      queue.remove(taskId);
      run = running != null && running.taskId().equals(taskId) ? running : null;
    }
    if (run != null) {
      run.stop();
    }
  }

  private void work() {
    while (true) {
      AgentRun run;
      synchronized (queue) {
        running = null;
        while (queue.isEmpty() && !closed) {
          try {
            queue.wait();
          } catch (InterruptedException e) {
            return;
          }
        }
        if (closed) {
          return;
        }
        run = new AgentRun(queue.remove());
        running = run;
      }
      try {
        handle(run);
      } catch (Throwable e) {
        // One task must never end the thread the next ones need.
        log.error("The Orchestrator could not finish task {}", run.taskId(), e);
      } finally {
        desk.clear();
      }
    }
  }

  private void handle(AgentRun run) {
    UUID id = run.taskId();
    try {
      advance(run);
    } catch (AgentRun.Stopped e) {
      interrupted(id);
    } catch (AgentFailure e) {
      fail(id, e.code(), e.getMessage());
    } catch (TaskException e) {
      // Cancelled between two checks: the task is final and refuses everything else.
      if (!over(id)) {
        log.error("Task {} refused a step of its own workflow", id, e);
        fail(id, AgentFailure.INTERNAL_ERROR, "DocGen could not go on with the task; see the log");
      }
    } catch (KnowledgeException e) {
      fail(id, REPOSITORY_UNAVAILABLE, "the project's repository cannot be read");
    } catch (RuntimeException e) {
      endReviews(id);
      if (!over(id)) {
        log.error("Task {} failed unexpectedly", id, e);
        fail(id, AgentFailure.INTERNAL_ERROR, "unexpected error; see the log");
      }
    }
  }

  /** From wherever the task is to the next thing the user decides, or to its end. */
  private void advance(AgentRun run) {
    UUID id = run.taskId();
    TaskInfo task = tasks.get(id);
    Optional<ReviewInfo> asked = reviewRecords.requested(id);
    if (asked.isPresent()) {
      desk.sit(self, id);
      TaskInfo finished = task;
      reviewing.answer(run, finished, asked.get(), () -> project(finished));
      task = tasks.get(id); // The user may have resumed it meanwhile.
    }
    if (task.state() == TaskState.CREATED) {
      task = workflow.advance(id, TaskState.ANALYZING, "the Orchestrator started");
    }
    if (task.state() == TaskState.EXECUTING) {
      desk.sit(self, id);
      TaskInfo approved = task;
      execution.run(run, task, project(task), () -> model(approved));
      return;
    }
    if (task.state() != TaskState.ANALYZING && task.state() != TaskState.PLANNING) {
      return; // Decided again while it waited its turn.
    }
    desk.sit(self, id);
    ProjectInfo project = project(task);
    String model = model(task);
    Optional<PlanRejection> rejection = tasks.rejection(id);

    TaskInfo gathering = task;
    TaskContext context =
        desk.doing(
            id,
            self,
            "Gathering what the task needs",
            () ->
                contexts.build(
                    gathering, rejection.orElse(null), done(id), registry.toolsOf(planner)));
    run.check();
    if (task.state() == TaskState.ANALYZING) {
      task = workflow.advance(id, TaskState.PLANNING, "context gathered");
    }
    // Only references: a resume gathers the context again from what is on disk then.
    workflow.checkpoint(id, new CheckpointDraft("context", 0, context.references(), Map.of()));

    TaskInfo planned = task;
    desk.doing(
        id,
        planner,
        rejection.isPresent() ? "Planning again" : "Planning",
        () -> {
          PlanDraft draft =
              planning.plan(
                  planner,
                  planned,
                  project,
                  model,
                  rejection.map(PlanRejection::comment).orElse(null),
                  context,
                  toolbox.open(planner, run, project),
                  run);
          run.check();
          PlanInfo plan = workflow.submitPlan(id, draft);
          log.info("Task {}: plan version {} waits for approval", id, plan.version());
          return plan;
        });
  }

  /** What earlier executions of the task left on disk, for a new plan; null when nothing. */
  private String done(UUID id) {
    StringBuilder text = new StringBuilder();
    Map<UUID, ExecutionInfo> byId = new LinkedHashMap<>();
    executions.list(id).forEach(execution -> byId.put(execution.id(), execution));
    for (OperationInfo operation : executions.operations(id)) {
      if (operation.status() != OperationStatus.DONE || operation.files().isEmpty()) {
        continue;
      }
      String step =
          byId.get(operation.executionId()).steps().stream()
              .filter(candidate -> Objects.equals(candidate.index(), operation.stepIndex()))
              .map(StepInfo::title)
              .findFirst()
              .orElse("");
      text.append("- ").append(step).append(": ");
      text.append(
          operation.files().stream()
              .map(file -> file.action().name().toLowerCase(Locale.ROOT) + " " + file.path())
              .collect(Collectors.joining(", ")));
      text.append('\n');
    }
    return text.isEmpty() ? null : text.toString();
  }

  private ProjectInfo project(TaskInfo task) {
    OpenedProject opened = projects.open(task.projectId());
    if (opened.repositoryStatus() != RepositoryStatus.AVAILABLE) {
      throw new AgentFailure(
          REPOSITORY_UNAVAILABLE,
          "the project's repository is "
              + opened.repositoryStatus().name().toLowerCase(Locale.ROOT));
    }
    return opened.project();
  }

  /** The task's model; for a task that names none, the one in the settings now. */
  private String model(TaskInfo task) {
    try {
      return settings.model(task.model());
    } catch (IllegalStateException e) {
      throw new AgentFailure(MODEL_NOT_CHOSEN, "no model was chosen for this task");
    }
  }

  private void interrupted(UUID id) {
    endReviews(id);
    end(id, TaskWorkflow.INTERRUPTED, "DocGen stopped working on the task before it was over");
  }

  /** Leaves no review that looks as if somebody still worked on it. */
  private void endReviews(UUID id) {
    try {
      reviewRecords.interrupted(id);
    } catch (RuntimeException e) {
      log.debug("Could not end the reviews of task {}", id, e);
    }
  }

  private void fail(UUID id, String code, String message) {
    end(id, code, message);
  }

  /**
   * Every failure here is recoverable: planning only reads, and an execution records each write
   * before and after it.
   */
  private void end(UUID id, String code, String message) {
    try {
      workflow.fail(id, code, message, true, Actor.SYSTEM);
    } catch (TaskException e) {
      log.debug("Task {} was already over when it failed with {}", id, code);
    }
  }

  private boolean over(UUID id) {
    try {
      return tasks.get(id).state().isFinal();
    } catch (TaskException e) {
      return true; // Removed with its project.
    }
  }

  /**
   * Stops the running task, which fails as interrupted, and does the same to the ones that were
   * waiting. The thread is joined, never interrupted: an interrupt in the middle of a write would
   * make H2 close its file.
   */
  @Override
  public void close() {
    List<UUID> waiting;
    AgentRun run;
    Thread thread;
    synchronized (queue) {
      if (closed) {
        return;
      }
      closed = true;
      waiting = List.copyOf(queue);
      queue.clear();
      run = running;
      thread = worker;
      queue.notifyAll();
    }
    waiting.forEach(this::interrupted);
    if (run != null) {
      run.stop();
    }
    if (thread != null) {
      try {
        if (!thread.join(CLOSE_WAIT)) {
          log.warn("The Orchestrator is still busy; its task will be recovered at the next start");
        }
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      }
    }
  }
}
