package io.github.brunocorreiadev.docgen.cli.core;

import io.github.brunocorreiadev.docgen.api.model.AgentActivityView;
import io.github.brunocorreiadev.docgen.api.model.AgentView;
import io.github.brunocorreiadev.docgen.api.model.AnalysisView;
import io.github.brunocorreiadev.docgen.api.model.ArchitectureView;
import io.github.brunocorreiadev.docgen.api.model.CommandDeclaration;
import io.github.brunocorreiadev.docgen.api.model.CommandPolicyView;
import io.github.brunocorreiadev.docgen.api.model.DependencyListView;
import io.github.brunocorreiadev.docgen.api.model.ExecutionLogLineView;
import io.github.brunocorreiadev.docgen.api.model.ExecutionView;
import io.github.brunocorreiadev.docgen.api.model.InspectionView;
import io.github.brunocorreiadev.docgen.api.model.MemoryStatusView;
import io.github.brunocorreiadev.docgen.api.model.NoteCreate;
import io.github.brunocorreiadev.docgen.api.model.NoteDetailView;
import io.github.brunocorreiadev.docgen.api.model.NotePageView;
import io.github.brunocorreiadev.docgen.api.model.NoteUpdate;
import io.github.brunocorreiadev.docgen.api.model.NoteView;
import io.github.brunocorreiadev.docgen.api.model.OperationDetailView;
import io.github.brunocorreiadev.docgen.api.model.OperationView;
import io.github.brunocorreiadev.docgen.api.model.PlanView;
import io.github.brunocorreiadev.docgen.api.model.ProjectView;
import io.github.brunocorreiadev.docgen.api.model.ReviewView;
import io.github.brunocorreiadev.docgen.api.model.SearchResultView;
import io.github.brunocorreiadev.docgen.api.model.SnippetResultView;
import io.github.brunocorreiadev.docgen.api.model.StatusView;
import io.github.brunocorreiadev.docgen.api.model.SyncReportView;
import io.github.brunocorreiadev.docgen.api.model.TaskCreate;
import io.github.brunocorreiadev.docgen.api.model.TaskPageView;
import io.github.brunocorreiadev.docgen.api.model.TaskTransitionView;
import io.github.brunocorreiadev.docgen.api.model.TaskView;
import io.github.brunocorreiadev.docgen.api.model.VaultConnect;
import io.github.brunocorreiadev.docgen.api.model.VaultConnectedView;
import io.github.brunocorreiadev.docgen.backend.memory.MemoryCategory;
import io.github.brunocorreiadev.docgen.backend.memory.NoteState;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskState;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * What the commands ask of DocGen, answered with the documents of the API contract (D-30, ADR
 * 0013).
 *
 * <p>Two implementations sit behind it. {@link LocalGateway} calls the Core's services in this
 * process and maps their answers with the same {@code View.of} methods the API uses; {@link
 * RemoteGateway} sends the request to a running {@code docgen serve} and reads its JSON. Because
 * both answer in the API's schemas, a command prints the same text and the same JSON whichever side
 * did the work, and a refusal carries the same error code and exit code.
 *
 * <p>Commands that only make sense in this process ({@code init}, {@code analyze}, {@code serve})
 * use {@link io.github.brunocorreiadev.docgen.cli.CliContext#core()} instead.
 */
public interface Gateway extends AutoCloseable {

  /** Registers a repository; {@code name} may be null for the directory's name. */
  ProjectView addProject(String name, String path);

  /** Every project, ordered by name ignoring case, as {@code GET /projects} pages them. */
  List<ProjectView> projects();

  ProjectView project(UUID id);

  /** Lets DocGen write into the project's repository, or stops it; every write is still asked. */
  ProjectView allowWrites(UUID projectId, boolean allowed);

  /** The commands the project lets DocGen run, and whether they are on. */
  CommandPolicyView commands(UUID projectId);

  CommandPolicyView enableCommands(UUID projectId, boolean enabled);

  /** Declares a command, or replaces the one with this name. */
  CommandPolicyView.CommandView declareCommand(
      UUID projectId, String name, CommandDeclaration declaration);

  void removeCommand(UUID projectId, String name);

  InspectionView inspect(UUID projectId);

  /**
   * What the project is made of, up to date with its files.
   *
   * @param refresh compute it again even if no file seems to have changed
   */
  ArchitectureView architecture(UUID projectId, boolean refresh);

  /** Every dependency the project's manifests declare. */
  DependencyListView dependencies(UUID projectId);

  /** The parts of the project's files that best match, within {@code maxTokens} together. */
  SnippetResultView searchSnippets(UUID projectId, String text, int limit, int maxTokens);

  /** Creates a task; the agents start on it in the background. */
  TaskView createTask(TaskCreate request);

  /** What the agents did on a task after the line {@code after}, oldest first. */
  List<AgentActivityView> activity(UUID taskId, int after, int limit);

  /** The agents, and the task each one is on. */
  List<AgentView> agents();

  /** One page of tasks. */
  TaskPageView tasks(TaskFilter filter);

  /** Up to {@code limit} tasks whose id starts with {@code prefix}, for short ids. */
  List<TaskView> tasksByIdPrefix(String prefix, int limit);

  TaskView task(UUID id);

  /** The task's state changes, oldest first. */
  List<TaskTransitionView> transitions(UUID taskId);

  /** The latest version of the task's plan. */
  PlanView plan(UUID taskId);

  TaskView approvePlan(UUID taskId, int version);

  TaskView rejectPlan(UUID taskId, int version, String comment);

  TaskView cancel(UUID taskId);

  TaskView resume(UUID taskId);

  /** A new plan, over the files as they are now, for a task that failed. */
  TaskView replan(UUID taskId);

  /** Goes back to a task whose verifications failed, with every round of corrections back. */
  TaskView debug(UUID taskId);

  /**
   * Queues the AI analysis of a project, which goes on in the background.
   *
   * @param model null for the model of the settings
   */
  AnalysisView analyze(UUID projectId, String model);

  AnalysisView analysis(UUID projectId, UUID analysisId);

  /** The reviews of what a task changed, oldest first. */
  List<ReviewView> reviews(UUID taskId);

  ReviewView review(UUID taskId, int number);

  /** Asks for another review of a finished task; the Reviewer works in the background. */
  ReviewView requestReview(UUID taskId);

  /** Starts the approved plan of a task; the agents go on in the background. */
  ExecutionView execute(UUID taskId);

  /** The executions of a task, oldest first. */
  List<ExecutionView> executions(UUID taskId);

  /** What an execution did after the line {@code after}, oldest first. */
  List<ExecutionLogLineView> executionLog(UUID executionId, int after, int limit);

  /** What the agents changed, ran or want to do on a task, oldest first; without the diffs. */
  List<OperationView> operations(UUID taskId);

  /** One operation with what the user reads before deciding: its diffs, or its command. */
  OperationDetailView operation(UUID taskId, int number);

  TaskView approveOperation(UUID taskId, int number);

  TaskView rejectOperation(UUID taskId, int number, String comment);

  /** The vault and the note counts; a vault not scanned for a while is scanned first. */
  MemoryStatusView memoryStatus();

  /** Connects a vault, or changes the included folders of the connected one. */
  VaultConnectedView connectVault(VaultConnect request);

  /** DocGen forgets the vault; its files stay. */
  MemoryStatusView disconnectVault();

  /** Scans the vault now. */
  SyncReportView syncVault();

  /** Active notes by their words, best first; {@code projectId} adds the global notes. */
  SearchResultView searchMemory(String text, UUID projectId, MemoryCategory category, int limit);

  /** One page of notes, newest change first. */
  NotePageView notes(NoteFilter filter);

  /** Up to {@code limit} notes, proposals included, whose id starts with {@code prefix}. */
  List<NoteView> notesByIdPrefix(String prefix, int limit);

  NoteDetailView note(UUID id);

  /** A note written by the user. */
  NoteDetailView createNote(NoteCreate request);

  /** A change by the user, against the version named by the request's {@code baseHash}. */
  NoteDetailView updateNote(UUID id, NoteUpdate request);

  /** Approves a proposal; the answer is the note that is now active. */
  NoteDetailView approveNote(UUID id);

  /** Rejects a proposal, which is deleted. */
  void rejectNote(UUID id);

  /** The status report, as it stands: the gateway starts nothing to check it. */
  StatusView status();

  /** Address of the server that does the work, or empty when the Core runs in this process. */
  Optional<String> server();

  /** Releases what the gateway holds of its own; the Core of this process is not its to close. */
  @Override
  void close();

  /**
   * The filter and the page of {@code docgen task list}, as the query parameters of {@code GET
   * /tasks}.
   *
   * @param projectId only this project's tasks, or null
   * @param states only these states; empty for all
   * @param byUpdated sort by update time instead of creation time
   * @param cursor the {@code nextCursor} of the previous page, or null for the first
   */
  record TaskFilter(
      UUID projectId,
      Set<TaskState> states,
      boolean byUpdated,
      boolean descending,
      int limit,
      String cursor) {

    public TaskFilter {
      states = states == null ? Set.of() : Set.copyOf(states);
    }
  }

  /**
   * The filter and the page of {@code docgen memory list}, as the query parameters of {@code GET
   * /memory/notes}. Every filter is exact, and null means "any".
   *
   * @param cursor the {@code nextCursor} of the previous page, or null for the first
   */
  record NoteFilter(
      UUID projectId, MemoryCategory category, NoteState state, int limit, String cursor) {}
}
