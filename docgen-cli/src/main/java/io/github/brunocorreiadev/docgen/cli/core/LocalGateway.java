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
import io.github.brunocorreiadev.docgen.backend.agents.AgentActivityLog;
import io.github.brunocorreiadev.docgen.backend.agents.Orchestrator;
import io.github.brunocorreiadev.docgen.backend.analysis.AnalysisRuns;
import io.github.brunocorreiadev.docgen.backend.commands.CommandService;
import io.github.brunocorreiadev.docgen.backend.executions.ExecutionService;
import io.github.brunocorreiadev.docgen.backend.knowledge.ArchitectureService;
import io.github.brunocorreiadev.docgen.backend.knowledge.SnippetQuery;
import io.github.brunocorreiadev.docgen.backend.knowledge.SnippetService;
import io.github.brunocorreiadev.docgen.backend.memory.MemoryCategory;
import io.github.brunocorreiadev.docgen.backend.memory.MemorySearch;
import io.github.brunocorreiadev.docgen.backend.memory.MemoryService;
import io.github.brunocorreiadev.docgen.backend.memory.NoteQuery;
import io.github.brunocorreiadev.docgen.backend.reviews.ReviewService;
import io.github.brunocorreiadev.docgen.backend.system.SystemStatusService;
import io.github.brunocorreiadev.docgen.backend.tasks.ApprovalKind;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskQuery;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskService;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectInspectionService;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectPage;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectQuery;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectService;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * The gateway over the Core of this process: each call is the service call the API controller
 * makes, mapped with the same view, so the result is the document the server would send.
 *
 * <p>Refusals stay the Core's exceptions ({@code TaskException}, {@code WorkspaceException}, ...);
 * the CLI's error reporter turns them into the same codes the API uses.
 */
public final class LocalGateway implements Gateway {

  private final CoreAccess core;

  public LocalGateway(CoreAccess core) {
    this.core = Objects.requireNonNull(core, "core");
  }

  @Override
  public ProjectView addProject(String name, String path) {
    return ProjectView.of(core.service(ProjectService.class).create(name, path));
  }

  /**
   * Pages through {@code ProjectService.page} like {@code GET /projects} does, rather than calling
   * {@code list()}: the API orders names ignoring case, the database's order does not, and the CLI
   * must list projects in the same order in both modes.
   */
  @Override
  public List<ProjectView> projects() {
    ProjectService projects = core.service(ProjectService.class);
    List<ProjectView> all = new ArrayList<>();
    ProjectQuery query = ProjectQuery.firstPage().withLimit(ProjectQuery.MAX_LIMIT);
    while (true) {
      ProjectPage page = projects.page(query);
      page.items().forEach(p -> all.add(ProjectView.of(p)));
      if (page.nextCursor() == null) {
        return List.copyOf(all);
      }
      query = query.after(page.nextCursor());
    }
  }

  @Override
  public ProjectView project(UUID id) {
    return ProjectView.of(core.service(ProjectService.class).open(id).project());
  }

  @Override
  public ProjectView allowWrites(UUID projectId, boolean allowed) {
    return ProjectView.of(
        core.service(ProjectService.class).setRepositoryWriteAllowed(projectId, allowed));
  }

  @Override
  public CommandPolicyView commands(UUID projectId) {
    return CommandPolicyView.of(commands().policy(projectId));
  }

  @Override
  public CommandPolicyView enableCommands(UUID projectId, boolean enabled) {
    return CommandPolicyView.of(commands().setEnabled(projectId, enabled));
  }

  @Override
  public CommandPolicyView.CommandView declareCommand(
      UUID projectId, String name, CommandDeclaration declaration) {
    return CommandPolicyView.CommandView.of(commands().declare(projectId, declaration.draft(name)));
  }

  @Override
  public void removeCommand(UUID projectId, String name) {
    commands().remove(projectId, name);
  }

  @Override
  public InspectionView inspect(UUID projectId) {
    return InspectionView.of(core.service(ProjectInspectionService.class).inspect(projectId));
  }

  @Override
  public ArchitectureView architecture(UUID projectId, boolean refresh) {
    return ArchitectureView.of(core.service(ArchitectureService.class).get(projectId, refresh));
  }

  @Override
  public DependencyListView dependencies(UUID projectId) {
    return DependencyListView.of(
        core.service(ArchitectureService.class).dependencies(projectId, null));
  }

  @Override
  public SnippetResultView searchSnippets(UUID projectId, String text, int limit, int maxTokens) {
    return SnippetResultView.of(
        core.service(SnippetService.class)
            .search(new SnippetQuery(projectId, text, limit, maxTokens)));
  }

  @Override
  public TaskView createTask(TaskCreate request) {
    return TaskView.of(
        core.service(Orchestrator.class)
            .submit(request.projectId(), request.request(), request.model()));
  }

  @Override
  public List<AgentActivityView> activity(UUID taskId, int after, int limit) {
    return core.service(AgentActivityLog.class).list(taskId, after, limit).stream()
        .map(AgentActivityView::of)
        .toList();
  }

  @Override
  public List<AgentView> agents() {
    return core.service(Orchestrator.class).agents().stream().map(AgentView::of).toList();
  }

  @Override
  public TaskPageView tasks(TaskFilter filter) {
    TaskQuery query =
        TaskQuery.firstPage()
            .withLimit(filter.limit())
            .withOrder(
                filter.byUpdated() ? TaskQuery.Sort.UPDATED_AT : TaskQuery.Sort.CREATED_AT,
                filter.descending())
            .after(filter.cursor());
    if (!filter.states().isEmpty()) {
      query = query.withStates(EnumSet.copyOf(filter.states()));
    }
    if (filter.projectId() != null) {
      query = query.withProject(filter.projectId());
    }
    return TaskPageView.of(tasks().list(query));
  }

  @Override
  public List<TaskView> tasksByIdPrefix(String prefix, int limit) {
    return tasks().findByIdPrefix(prefix, limit).stream().map(TaskView::of).toList();
  }

  @Override
  public TaskView task(UUID id) {
    return TaskView.of(tasks().get(id));
  }

  @Override
  public List<TaskTransitionView> transitions(UUID taskId) {
    return tasks().transitions(taskId).stream().map(TaskTransitionView::of).toList();
  }

  @Override
  public PlanView plan(UUID taskId) {
    return PlanView.of(tasks().plan(taskId));
  }

  @Override
  public TaskView approvePlan(UUID taskId, int version) {
    return TaskView.of(tasks().approve(taskId, ApprovalKind.PLAN, version));
  }

  @Override
  public TaskView rejectPlan(UUID taskId, int version, String comment) {
    return TaskView.of(tasks().reject(taskId, ApprovalKind.PLAN, version, comment));
  }

  @Override
  public TaskView cancel(UUID taskId) {
    return TaskView.of(tasks().cancel(taskId));
  }

  @Override
  public TaskView resume(UUID taskId) {
    return TaskView.of(tasks().resume(taskId));
  }

  @Override
  public TaskView replan(UUID taskId) {
    return TaskView.of(tasks().replan(taskId));
  }

  @Override
  public TaskView debug(UUID taskId) {
    return TaskView.of(tasks().debug(taskId));
  }

  @Override
  public AnalysisView analyze(UUID projectId, String model) {
    return AnalysisView.of(core.service(AnalysisRuns.class).start(projectId, model));
  }

  @Override
  public AnalysisView analysis(UUID projectId, UUID analysisId) {
    return AnalysisView.of(core.service(AnalysisRuns.class).get(projectId, analysisId));
  }

  @Override
  public List<ReviewView> reviews(UUID taskId) {
    return core.service(ReviewService.class).list(taskId).stream().map(ReviewView::of).toList();
  }

  @Override
  public ReviewView review(UUID taskId, int number) {
    return ReviewView.of(core.service(ReviewService.class).get(taskId, number));
  }

  @Override
  public ReviewView requestReview(UUID taskId) {
    return ReviewView.of(core.service(Orchestrator.class).requestReview(taskId));
  }

  @Override
  public ExecutionView execute(UUID taskId) {
    return ExecutionView.of(executions().start(taskId));
  }

  @Override
  public List<ExecutionView> executions(UUID taskId) {
    return executions().list(taskId).stream().map(ExecutionView::of).toList();
  }

  @Override
  public List<ExecutionLogLineView> executionLog(UUID executionId, int after, int limit) {
    return executions().log(executionId, after, limit).stream()
        .map(ExecutionLogLineView::of)
        .toList();
  }

  @Override
  public List<OperationView> operations(UUID taskId) {
    return executions().operations(taskId).stream().map(OperationView::of).toList();
  }

  @Override
  public OperationDetailView operation(UUID taskId, int number) {
    return OperationDetailView.of(
        executions().operation(taskId, number), executions().changes(taskId, number));
  }

  @Override
  public TaskView approveOperation(UUID taskId, int number) {
    return TaskView.of(tasks().approve(taskId, ApprovalKind.OPERATION, number));
  }

  @Override
  public TaskView rejectOperation(UUID taskId, int number, String comment) {
    return TaskView.of(tasks().reject(taskId, ApprovalKind.OPERATION, number, comment));
  }

  @Override
  public MemoryStatusView memoryStatus() {
    return MemoryStatusView.of(memory().status());
  }

  @Override
  public VaultConnectedView connectVault(VaultConnect request) {
    return VaultConnectedView.of(memory().connect(request.connection()));
  }

  @Override
  public MemoryStatusView disconnectVault() {
    return MemoryStatusView.of(memory().disconnect());
  }

  @Override
  public SyncReportView syncVault() {
    return SyncReportView.of(memory().sync());
  }

  @Override
  public SearchResultView searchMemory(
      String text, UUID projectId, MemoryCategory category, int limit) {
    return SearchResultView.of(memory().search(new MemorySearch(text, projectId, category, limit)));
  }

  @Override
  public NotePageView notes(NoteFilter filter) {
    return NotePageView.of(
        memory()
            .list(
                new NoteQuery(
                    filter.projectId(),
                    filter.category(),
                    filter.state(),
                    null,
                    filter.limit(),
                    filter.cursor())));
  }

  @Override
  public List<NoteView> notesByIdPrefix(String prefix, int limit) {
    return memory().findByIdPrefix(prefix, limit).stream().map(NoteView::of).toList();
  }

  @Override
  public NoteDetailView note(UUID id) {
    return NoteDetailView.of(memory().get(id));
  }

  /**
   * The request DTOs carry the API's Bean Validation, which does not run here; the Core checks the
   * same limits (and the commands check the formats the Core cannot tell apart, such as a hash).
   */
  @Override
  public NoteDetailView createNote(NoteCreate request) {
    return NoteDetailView.of(memory().create(request.content()));
  }

  @Override
  public NoteDetailView updateNote(UUID id, NoteUpdate request) {
    return NoteDetailView.of(memory().update(id, request.change()));
  }

  @Override
  public NoteDetailView approveNote(UUID id) {
    return NoteDetailView.of(memory().approve(id));
  }

  @Override
  public void rejectNote(UUID id) {
    memory().reject(id);
  }

  @Override
  public StatusView status() {
    return StatusView.of(core.service(SystemStatusService.class).status());
  }

  @Override
  public Optional<String> server() {
    return Optional.empty();
  }

  /** Nothing of its own: the invocation closes the Core. */
  @Override
  public void close() {}

  private TaskService tasks() {
    return core.service(TaskService.class);
  }

  private ExecutionService executions() {
    return core.service(ExecutionService.class);
  }

  private CommandService commands() {
    return core.service(CommandService.class);
  }

  private MemoryService memory() {
    return core.service(MemoryService.class);
  }
}
