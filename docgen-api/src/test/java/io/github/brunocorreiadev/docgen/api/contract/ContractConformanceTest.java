package io.github.brunocorreiadev.docgen.api.contract;

import static org.assertj.core.api.Assertions.assertThat;

import com.networknt.schema.Schema;
import io.github.brunocorreiadev.docgen.api.RawHttp;
import io.github.brunocorreiadev.docgen.api.RawHttp.Response;
import io.github.brunocorreiadev.docgen.api.SseClient;
import io.github.brunocorreiadev.docgen.api.TestServer;
import io.github.brunocorreiadev.docgen.api.analyses.BusyLane;
import io.github.brunocorreiadev.docgen.api.knowledge.StoredAnalysis;
import io.github.brunocorreiadev.docgen.api.model.AgentActivityView;
import io.github.brunocorreiadev.docgen.api.model.AgentView;
import io.github.brunocorreiadev.docgen.api.model.AnalysisCreate;
import io.github.brunocorreiadev.docgen.api.model.AnalysisReportView;
import io.github.brunocorreiadev.docgen.api.model.AnalysisView;
import io.github.brunocorreiadev.docgen.api.model.ApprovalDecision;
import io.github.brunocorreiadev.docgen.api.model.ArchitectureView;
import io.github.brunocorreiadev.docgen.api.model.CommandDeclaration;
import io.github.brunocorreiadev.docgen.api.model.CommandPolicyUpdate;
import io.github.brunocorreiadev.docgen.api.model.CommandPolicyView;
import io.github.brunocorreiadev.docgen.api.model.DependencyListView;
import io.github.brunocorreiadev.docgen.api.model.EventView;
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
import io.github.brunocorreiadev.docgen.api.model.ProjectCreate;
import io.github.brunocorreiadev.docgen.api.model.ProjectPageView;
import io.github.brunocorreiadev.docgen.api.model.ProjectUpdate;
import io.github.brunocorreiadev.docgen.api.model.ProjectView;
import io.github.brunocorreiadev.docgen.api.model.RejectionDecision;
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
import io.github.brunocorreiadev.docgen.api.model.VersionInfo;
import io.github.brunocorreiadev.docgen.api.security.ApiCredentials;
import io.github.brunocorreiadev.docgen.api.system.ApiVersion;
import io.github.brunocorreiadev.docgen.api.system.Health;
import io.github.brunocorreiadev.docgen.backend.agents.AgentActivityLog;
import io.github.brunocorreiadev.docgen.backend.agents.AgentDefinition;
import io.github.brunocorreiadev.docgen.backend.agents.AgentRegistry;
import io.github.brunocorreiadev.docgen.backend.agents.ToolOutcome;
import io.github.brunocorreiadev.docgen.backend.analysis.AnalysisRuns;
import io.github.brunocorreiadev.docgen.backend.audit.Actor;
import io.github.brunocorreiadev.docgen.backend.commands.CommandInfo;
import io.github.brunocorreiadev.docgen.backend.commands.CommandService;
import io.github.brunocorreiadev.docgen.backend.events.EventLog;
import io.github.brunocorreiadev.docgen.backend.executions.ChangeAction;
import io.github.brunocorreiadev.docgen.backend.executions.ChangeDraft;
import io.github.brunocorreiadev.docgen.backend.executions.ChangePreparer;
import io.github.brunocorreiadev.docgen.backend.executions.ChangeSetRunner;
import io.github.brunocorreiadev.docgen.backend.executions.CommandRunner;
import io.github.brunocorreiadev.docgen.backend.executions.CorrectionInfo;
import io.github.brunocorreiadev.docgen.backend.executions.CorrectionSource;
import io.github.brunocorreiadev.docgen.backend.executions.ExecutionWorkflow;
import io.github.brunocorreiadev.docgen.backend.executions.ExecutionWorkflow.CorrectionAnswer;
import io.github.brunocorreiadev.docgen.backend.memory.MemoryCategory;
import io.github.brunocorreiadev.docgen.backend.memory.MemoryService;
import io.github.brunocorreiadev.docgen.backend.memory.NoteContent;
import io.github.brunocorreiadev.docgen.backend.memory.NoteDetail;
import io.github.brunocorreiadev.docgen.backend.reviews.Finding;
import io.github.brunocorreiadev.docgen.backend.reviews.FindingCategory;
import io.github.brunocorreiadev.docgen.backend.reviews.FindingSeverity;
import io.github.brunocorreiadev.docgen.backend.reviews.FindingSource;
import io.github.brunocorreiadev.docgen.backend.reviews.ReviewInfo;
import io.github.brunocorreiadev.docgen.backend.reviews.ReviewWorkflow;
import io.github.brunocorreiadev.docgen.backend.settings.Settings;
import io.github.brunocorreiadev.docgen.backend.settings.SettingsService;
import io.github.brunocorreiadev.docgen.backend.tasks.ApprovalKind;
import io.github.brunocorreiadev.docgen.backend.tasks.CheckpointDraft;
import io.github.brunocorreiadev.docgen.backend.tasks.PlanDraft;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskService;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskState;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskWorkflow;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectInfo;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectService;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The contract and the server agree (D-33): {@code docs/api/openapi.yaml} is written by hand, so
 * these tests are what keeps it true.
 *
 * <ul>
 *   <li>the routes the controllers map are exactly the contract's operations that are not {@code
 *       x-status: planned};
 *   <li>every example of the contract matches its own schema, and reads into the DTO the server
 *       uses for it;
 *   <li>a real server, driven through every operation, answers only statuses the contract lists,
 *       with bodies that match their schemas, events included.
 * </ul>
 */
class ContractConformanceTest {

  private static final Contract CONTRACT = Contract.load();

  /** Statuses any operation may answer (the contract's description, api-conventions §3). */
  private static final Set<Integer> ANY_OPERATION = Set.of(400, 403, 413, 429, 500);

  // The DTO each schema reads into. Problem is Spring's ProblemDetail.
  private static final Map<String, Class<?>> DTOS =
      Map.ofEntries(
          Map.entry("Health", Health.class),
          Map.entry("VersionInfo", VersionInfo.class),
          Map.entry("SystemStatus", StatusView.class),
          Map.entry("SessionRequest", sessionRequest()),
          Map.entry("Project", ProjectView.class),
          Map.entry("ProjectCreate", ProjectCreate.class),
          Map.entry("ProjectUpdate", ProjectUpdate.class),
          Map.entry("ProjectPage", ProjectPageView.class),
          Map.entry("ProjectInspection", InspectionView.class),
          Map.entry("Task", TaskView.class),
          Map.entry("TaskCreate", TaskCreate.class),
          Map.entry("Agent", AgentView.class),
          Map.entry("AgentActivity", AgentActivityView.class),
          Map.entry("TaskPage", TaskPageView.class),
          Map.entry("TaskTransition", TaskTransitionView.class),
          Map.entry("Plan", PlanView.class),
          Map.entry("ApprovalDecision", ApprovalDecision.class),
          Map.entry("RejectionDecision", RejectionDecision.class),
          Map.entry("Note", NoteView.class),
          Map.entry("NoteDetail", NoteDetailView.class),
          Map.entry("NotePage", NotePageView.class),
          Map.entry("NoteCreate", NoteCreate.class),
          Map.entry("NoteUpdate", NoteUpdate.class),
          Map.entry("SearchResult", SearchResultView.class),
          Map.entry("SearchHit", SearchResultView.SearchHitView.class),
          Map.entry("MemoryStatus", MemoryStatusView.class),
          Map.entry("Vault", MemoryStatusView.VaultView.class),
          Map.entry("NoteCounts", MemoryStatusView.NoteCountsView.class),
          Map.entry("VaultConnect", VaultConnect.class),
          Map.entry("VaultConnected", VaultConnectedView.class),
          Map.entry("SyncReport", SyncReportView.class),
          Map.entry("Architecture", ArchitectureView.class),
          Map.entry("Module", ArchitectureView.ModuleView.class),
          Map.entry("EntryPoint", ArchitectureView.EntryPointView.class),
          Map.entry("Document", ArchitectureView.DocumentView.class),
          Map.entry("AnalysisSummary", ArchitectureView.AnalysisSummaryView.class),
          Map.entry("DependencyList", DependencyListView.class),
          Map.entry("Dependency", DependencyListView.DependencyView.class),
          Map.entry("SnippetResult", SnippetResultView.class),
          Map.entry("Snippet", SnippetResultView.SnippetView.class),
          Map.entry("Execution", ExecutionView.class),
          Map.entry("ExecutionStep", ExecutionView.StepView.class),
          Map.entry("ExecutionLogLine", ExecutionLogLineView.class),
          Map.entry("Operation", OperationView.class),
          Map.entry("OperationDetail", OperationDetailView.class),
          Map.entry("OperationCorrection", OperationView.CorrectionView.class),
          Map.entry("AnalysisCreate", AnalysisCreate.class),
          Map.entry("Analysis", AnalysisView.class),
          Map.entry("AnalysisProgress", AnalysisView.ProgressView.class),
          Map.entry("AnalysisFailure", AnalysisView.FailureView.class),
          Map.entry("AnalysisReport", AnalysisReportView.class),
          Map.entry("Review", ReviewView.class),
          Map.entry("ReviewFinding", ReviewView.FindingView.class),
          Map.entry("ReviewFailure", ReviewView.FailureView.class),
          Map.entry("CommandPolicy", CommandPolicyView.class),
          Map.entry("CommandPolicyUpdate", CommandPolicyUpdate.class),
          Map.entry("Command", CommandPolicyView.CommandView.class),
          Map.entry("CommandDeclaration", CommandDeclaration.class),
          Map.entry("Event", EventView.class));

  private static final Pattern REF = Pattern.compile("#/components/schemas/(\\w+)");
  private static final JsonMapper JSON = JsonMapper.builder().build();
  // Fails on a property the DTO does not have: the contract and the DTO name the same fields.
  private static final JsonMapper STRICT =
      JsonMapper.builder().enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();

  @TempDir Path temp;

  @Test
  void theServerImplementsTheContractsVersion() {
    assertThat(ApiVersion.CONTRACT).isEqualTo(CONTRACT.version());
  }

  @Test
  void theControllersMapExactlyTheOperationsThatAreNotPlanned() throws IOException {
    Set<String> mapped = new TreeSet<>();
    try (TestServer server = TestServer.start(temp.resolve("data"))) {
      Map<RequestMappingInfo, HandlerMethod> handlers =
          server.bean(RequestMappingHandlerMapping.class).getHandlerMethods();
      handlers.forEach((info, handler) -> {
        for (String pattern : info.getPatternValues()) {
          if (!pattern.startsWith(Contract.PREFIX)) {
            continue; // the error controller
          }
          assertThat(info.getMethodsCondition().getMethods())
              .as("%s maps every method", handler)
              .isNotEmpty();
          info.getMethodsCondition()
              .getMethods()
              .forEach(method -> mapped.add(method.name() + " " + pattern));
        }
      });
    }

    assertThat(mapped).isEqualTo(CONTRACT.operations(false));
    assertThat(mapped).noneMatch(CONTRACT.operations(true)::contains);
  }

  @Test
  void everyExampleMatchesItsSchemaAndReadsIntoItsDto() {
    List<Example> examples = examples();
    assertThat(examples).hasSizeGreaterThan(15);
    List<String> failures = new ArrayList<>();
    for (Example example : examples) {
      if (example.mediaType().equals("text/event-stream")) {
        // An SSE example is text: each data line is one Event.
        for (String line : example.value().asString().split("\n")) {
          if (line.startsWith("data: ")) {
            check(example.where(), CONTRACT.component("Event"), JSON.readTree(line.substring(6)))
                .forEach(failures::add);
          }
        }
        continue;
      }
      if (example.schema() == null) {
        failures.add(example.where() + ": an example without a schema");
        continue;
      }
      check(example.where(), CONTRACT.schema(example.schema()), example.value())
          .forEach(failures::add);
      dto(example).ifPresent(type -> readsInto(example, type).forEach(failures::add));
    }
    assertThat(failures).isEmpty();
  }

  @Test
  void theServerAnswersOnlyWhatTheContractDescribes() throws Exception {
    try (TestServer server = TestServer.start(temp.resolve("data"))) {
      Walk walk = new Walk(server);
      walk.everyOperation();
      assertThat(walk.problems).isEmpty();
      // Each operation the server serves was seen succeeding at least once.
      assertThat(walk.succeeded).isEqualTo(CONTRACT.operations(false));
    }
  }

  /** Drives a real server through every served operation and checks each answer. */
  private final class Walk {

    private final TestServer server;
    private final TaskService tasks;
    private final TaskWorkflow workflow;
    private final Set<String> succeeded = new TreeSet<>();
    private final List<String> problems = new ArrayList<>();
    private int repositories;

    Walk(TestServer server) {
      this.server = server;
      this.tasks = server.bean(TaskService.class);
      this.workflow = server.bean(TaskWorkflow.class);
    }

    void everyOperation() throws Exception {
      system();
      UUID project = projects();
      tasks(project);
      executions(project);
      memory(project);
      knowledge(project);
      events();
    }

    private void system() throws IOException {
      call("GET", "/system/health", 200, null);
      call("GET", "/system/version", 200, null);
      call("GET", "/system/status", 200, null);
      answer(
          "GET",
          "/system/version",
          401,
          RawHttp.to(server.port()).request("GET", Contract.PREFIX + "/system/version").send());

      ApiCredentials credentials = server.bean(ApiCredentials.class);
      call("POST", "/session", 204, "{\"code\":\"" + credentials.issueLaunchCode() + "\"}");
      call("POST", "/session", 401, "{\"code\":\"" + "0".repeat(32) + "\"}");
      call("POST", "/session", 400, "{}");
      call("DELETE", "/session", 204, null);
    }

    private UUID projects() throws IOException {
      Path repository = newRepository();
      String body = "{\"path\":" + JSON.writeValueAsString(repository.toString()) + "}";
      UUID project = id(call("POST", "/projects", 201, body));
      call("POST", "/projects", 409, body);
      call("POST", "/projects", 400, "{\"path\":\"relative/path\"}");
      call("GET", "/projects", 200, null);
      call("GET", "/projects?limit=0", 400, null);
      call("GET", "/projects/{projectId}", 200, null, project);
      call("GET", "/projects/{projectId}", 404, null, UUID.randomUUID());
      call("GET", "/projects/{projectId}", 400, null, "not-a-uuid");
      call("PATCH", "/projects/{projectId}", 200, "{\"name\":\"Renamed\"}", project);
      call("PATCH", "/projects/{projectId}", 400, "{\"name\":\"\"}", project);
      call("GET", "/projects/{projectId}/inspection", 200, null, project);

      UUID removable = id(call("POST", "/projects", 201, newProjectBody()));
      UUID busy = tasks.create(removable, "keeps the project").id();
      call("DELETE", "/projects/{projectId}", 409, null, removable);
      tasks.cancel(busy);
      call("DELETE", "/projects/{projectId}", 204, null, removable);
      call("DELETE", "/projects/{projectId}", 404, null, removable);
      return project;
    }

    private void tasks(UUID project) throws IOException {
      call("GET", "/agents", 200, null);
      String create = "{\"projectId\":\"" + project + "\",\"request\":\"Add a test\"";
      call("POST", "/tasks", 409, create + "}"); // no model chosen
      UUID created = id(call("POST", "/tasks", 201, create + ",\"model\":\"qwen3:8b\"}"));
      call("POST", "/tasks", 400, create + ",\"model\":\"no spaces allowed\"}");
      call("POST", "/tasks", 400, "{\"projectId\":\"" + project + "\"}");
      call(
          "POST",
          "/tasks",
          404,
          "{\"projectId\":\"" + UUID.randomUUID() + "\",\"request\":\"x\",\"model\":\"m\"}");
      AgentActivityLog activity = server.bean(AgentActivityLog.class);
      AgentDefinition planner = server.bean(AgentRegistry.class).agents().getLast();
      activity.started(created, planner, "Planning");
      activity.tool(created, planner, "read_file", ToolOutcome.SUCCEEDED, "README.md");
      activity.finished(created, planner, "Planning: done");
      call("GET", "/tasks/{taskId}/activity", 200, null, created);
      call("GET", "/tasks/{taskId}/activity?after=2&limit=1", 200, null, created);
      call("GET", "/tasks/{taskId}/activity?after=-1", 400, null, created);
      call("GET", "/tasks/{taskId}/activity", 404, null, UUID.randomUUID());

      UUID task = tasks.create(project, "Expose the health of the service").id();
      workflow.advance(task, TaskState.ANALYZING, "analysing");
      workflow.advance(task, TaskState.PLANNING, "planning");
      workflow.submitPlan(task, plan());

      call("GET", "/tasks", 200, null);
      call("GET", "/tasks?projectId=" + project + "&state=WAITING_APPROVAL", 200, null);
      call("GET", "/tasks?limit=500", 400, null);
      call("GET", "/tasks/{taskId}", 200, null, task);
      call("GET", "/tasks/{taskId}", 404, null, UUID.randomUUID());
      call("GET", "/tasks/{taskId}/plan", 200, null, task);
      call("POST", "/tasks/{taskId}/reject", 400, "{\"kind\":\"PLAN\",\"version\":1}", task);
      call(
          "POST",
          "/tasks/{taskId}/reject",
          200,
          "{\"kind\":\"PLAN\",\"version\":1,\"comment\":\"Keep the old endpoint\"}",
          task);
      workflow.submitPlan(task, plan());
      call("POST", "/tasks/{taskId}/approve", 409, "{\"kind\":\"PLAN\",\"version\":1}", task);
      call("POST", "/tasks/{taskId}/approve", 400, "{\"kind\":\"PLAN\",\"version\":1.5}", task);
      call("POST", "/tasks/{taskId}/approve", 200, "{\"kind\":\"PLAN\",\"version\":2}", task);

      tasks.startExecution(task);
      workflow.checkpoint(task, new CheckpointDraft("step-1", 1, null, Map.of()));
      workflow.fail(task, TaskWorkflow.INTERRUPTED, "the server stopped", true, Actor.SYSTEM);
      call("GET", "/tasks/{taskId}", 200, null, task); // with its failure
      call("POST", "/tasks/{taskId}/resume", 200, null, task);
      call("POST", "/tasks/{taskId}/resume", 409, null, task);
      call("GET", "/tasks/{taskId}/transitions", 200, null, task);
      call("POST", "/tasks/{taskId}/cancel", 202, null, task);
      call("POST", "/tasks/{taskId}/cancel", 409, null, task);
      call("GET", "/tasks/{taskId}/plan", 200, null, task);

      UUID fresh = tasks.create(project, "no plan yet").id();
      call("GET", "/tasks/{taskId}/plan", 404, null, fresh);
    }

    private void executions(UUID project) throws IOException {
      String commands = "/projects/{projectId}/commands";
      String declaration = "{\"line\":[\"no-such-program\",\"test\"],\"verification\":true}";
      call("GET", commands, 200, null, project);
      call("GET", commands, 404, null, UUID.randomUUID());
      call("PUT", commands + "/{name}", 200, declaration, project, "test");
      call("PUT", commands + "/{name}", 400, "{\"line\":[]}", project, "test");
      call("PUT", commands + "/{name}", 400, declaration, project, "Not-Valid");
      call("PUT", commands + "/{name}", 404, declaration, UUID.randomUUID(), "test");
      call("PATCH", commands, 200, "{\"enabled\":true}", project);
      call("PATCH", commands, 400, "{}", project);
      asSession("PUT", commands + "/{name}", declaration, project, "test");
      asSession("PATCH", commands, "{\"enabled\":true}", project);
      asSession("DELETE", commands + "/{name}", null, project, "test");

      UUID task = tasks.create(project, "Change a file").id();
      call("POST", "/tasks/{taskId}/replan", 409, null, task);
      workflow.advance(task, TaskState.ANALYZING, "analysing");
      workflow.advance(task, TaskState.PLANNING, "planning");
      workflow.submitPlan(task, plan());
      call("POST", "/tasks/{taskId}/execute", 409, null, task); // the plan is not approved
      tasks.approve(task, ApprovalKind.PLAN, 1);
      call("POST", "/tasks/{taskId}/execute", 409, null, task); // the project allows no writes
      server.bean(ProjectService.class).setRepositoryWriteAllowed(project, true);
      call("POST", "/tasks/{taskId}/execute", 404, null, UUID.randomUUID());
      UUID execution = id(call("POST", "/tasks/{taskId}/execute", 201, null, task));

      // What the agents would do, with a real change set and a real (missing) program.
      ExecutionWorkflow agents = server.bean(ExecutionWorkflow.class);
      ProjectInfo info = server.bean(ProjectService.class).open(project).project();
      agents.startStep(task, 1);
      agents.propose(
          task,
          1,
          server
              .bean(ChangePreparer.class)
              .prepare(
                  info,
                  List.of(),
                  new ChangeDraft(
                      "Adds a file",
                      List.of(
                          new ChangeDraft.File(
                              ChangeAction.CREATE, "src/New.java", "class New {}\n", List.of())))));
      agents.ask(task, 1);
      call("GET", "/tasks/{taskId}", 200, null, task);
      call("GET", "/tasks/{taskId}/operations/{number}", 200, null, task, 1);
      call("POST", "/tasks/{taskId}/approve", 200, "{\"kind\":\"OPERATION\",\"version\":1}", task);
      server.bean(ChangeSetRunner.class).run(info, task, 1);
      CommandInfo command =
          server.bean(CommandService.class).policy(project).allowed("test").orElseThrow();
      int number = agents.proposeCommand(task, 1, command);
      agents.ask(task, number);
      tasks.approve(task, ApprovalKind.OPERATION, number);
      server.bean(CommandRunner.class).run(info, task, number, stop -> {});
      agents.finishStep(task, 1);
      call("GET", "/tasks/{taskId}/operations", 200, null, task);
      call("GET", "/tasks/{taskId}/operations", 404, null, UUID.randomUUID());
      call("GET", "/tasks/{taskId}/operations/{number}", 200, null, task, number);
      call("GET", "/tasks/{taskId}/operations/{number}", 404, null, task, 99);
      call("GET", "/tasks/{taskId}/operations/{number}", 400, null, task, "one");
      call("GET", "/tasks/{taskId}/executions", 200, null, task);
      call("GET", "/tasks/{taskId}/executions", 404, null, UUID.randomUUID());
      call("GET", "/executions/{executionId}", 200, null, execution);
      call("GET", "/executions/{executionId}", 404, null, UUID.randomUUID());
      call("GET", "/executions/{executionId}/log", 200, null, execution);
      call("GET", "/executions/{executionId}/log?limit=501", 400, null, execution);
      call("GET", "/executions/{executionId}/log", 404, null, UUID.randomUUID());

      reviews(task, execution, agents);
      workflow.fail(task, TaskWorkflow.INTERRUPTED, "the server stopped", true, Actor.SYSTEM);
      call("POST", "/tasks/{taskId}/debug", 409, null, task); // no verification failed
      call("POST", "/tasks/{taskId}/replan", 200, null, task);
      call("POST", "/tasks/{taskId}/replan", 404, null, UUID.randomUUID());
      tasks.cancel(task);
      server.bean(SettingsService.class).set(Settings.AI_MODEL, "qwen3:8b");
      call("POST", "/tasks/{taskId}/reviews", 201, null, task);
      call("POST", "/tasks/{taskId}/reviews", 409, null, task); // the first is not over
      call("GET", "/tasks/{taskId}/reviews", 200, null, task);
      call("DELETE", commands + "/{name}", 204, null, project, "test");
      call("DELETE", commands + "/{name}", 404, null, project, "test");
    }

    /** What follows the last step: a failed verification, its correction and a review. */
    private void reviews(UUID task, UUID execution, ExecutionWorkflow agents) throws IOException {
      call("POST", "/tasks/{taskId}/reviews", 409, null, task); // the task is not over
      ReviewWorkflow reviews = server.bean(ReviewWorkflow.class);
      ReviewInfo done = reviews.begin(task, execution, "qwen3:8b", false);
      call("GET", "/tasks/{taskId}/reviews", 200, null, task);
      reviews.finish(
          done.id(),
          "One problem",
          List.of(
              new Finding(
                  FindingSource.MODEL,
                  FindingCategory.SECURITY,
                  FindingSeverity.HIGH,
                  "src/New.java",
                  "It is open to anyone",
                  "Close it")),
          null);
      ReviewInfo failed = reviews.begin(task, execution, "qwen3:8b", false);
      reviews.fail(failed.id(), "ENGINE_UNAVAILABLE", "no engine", List.of());
      call("GET", "/tasks/{taskId}/reviews", 200, null, task);
      call("GET", "/tasks/{taskId}/reviews", 404, null, UUID.randomUUID());
      call("GET", "/tasks/{taskId}/reviews/{number}", 200, null, task, 2);
      call("GET", "/tasks/{taskId}/reviews/{number}", 404, null, task, 9);
      call("GET", "/tasks/{taskId}/reviews/{number}", 400, null, task, "last");

      agents.startStep(task, 2);
      agents.finishStep(task, 2);
      agents.nextVerification(task, List.of());
      workflow.advance(task, TaskState.VALIDATING, "every step is done");
      agents.proposeCorrection(
          task,
          "a verification failed",
          new CorrectionInfo(
              CorrectionSource.VERIFICATION,
              "No test",
              "Add one",
              "Test the new class",
              List.of("src/NewTest.java")));
      int number = tasks.get(task).pendingApproval().version();
      call("GET", "/tasks/{taskId}/operations/{number}", 200, null, task, number);
      String accepted = "{\"kind\":\"OPERATION\",\"version\":" + number + "}";
      call("POST", "/tasks/{taskId}/approve", 200, accepted, task);
      assertThat(agents.settleCorrection(task)).isEqualTo(CorrectionAnswer.ACCEPTED);
      call("GET", "/executions/{executionId}", 200, null, execution);
      workflow.advance(task, TaskState.VALIDATING, "checking again");
      workflow.fail(task, TaskWorkflow.VALIDATION_FAILED, "test failed", true, Actor.SYSTEM);
      call("POST", "/tasks/{taskId}/debug", 200, null, task);
    }

    /** A browser session may not choose what runs on the computer (T-51). */
    private void asSession(String method, String path, String body, Object... ids)
        throws IOException {
      String target = path;
      for (Object id : ids) {
        target = target.replaceFirst("\\{\\w+}", id.toString());
      }
      RawHttp request =
          RawHttp.to(server.port())
              .header("Cookie", "docgen_session=" + session())
              .header("Origin", "http://127.0.0.1:" + server.port())
              .request(method, Contract.PREFIX + target);
      if (body != null) {
        request.json(body);
      }
      Response response = request.send();
      assertThat(response.status()).as("%s %s: %s", method, target, response.body()).isEqualTo(403);
      assertThat(JSON.readTree(response.body()).get("code").asString()).isEqualTo("TOKEN_REQUIRED");
      answer(method, path, 403, response);
    }

    private String session() {
      ApiCredentials credentials = server.bean(ApiCredentials.class);
      return credentials.redeemLaunchCode(credentials.issueLaunchCode()).orElseThrow();
    }

    private void events() throws Exception {
      Schema event = CONTRACT.component("Event");
      // From just below the oldest event kept: removing a project pruned the events of its tasks,
      // and an id before a pruned one would (rightly) get a stream.reset instead of the replay.
      long oldest = server.bean(EventLog.class).oldest().orElseThrow();
      Map<String, String> headers =
          Map.of(
              "Authorization",
              "Bearer " + server.token(),
              "Last-Event-ID",
              EventView.id(oldest - 1));
      try (SseClient stream = SseClient.open(server.port(), Contract.PREFIX + "/events", headers)) {
        assertThat(stream.status()).isEqualTo(200);
        assertThat(stream.header("Content-Type"))
            .hasValueSatisfying(type -> assertThat(type).startsWith("text/event-stream"));
        List<SseClient.Message> events = stream.drain(Duration.ofMillis(700));
        assertThat(events).hasSizeGreaterThan(10);
        for (SseClient.Message message : events) {
          check("GET /events " + message.event(), event, JSON.readTree(message.data()))
              .forEach(problems::add);
        }
      }
      try (SseClient stream =
          SseClient.open(
              server.port(),
              Contract.PREFIX + "/events",
              Map.of("Authorization", "Bearer " + server.token(), "Last-Event-ID", "x"))) {
        SseClient.Message reset = stream.nextEvent(Duration.ofSeconds(5));
        assertThat(reset.event()).isEqualTo(EventView.STREAM_RESET);
        check("GET /events stream.reset", event, JSON.readTree(reset.data()))
            .forEach(problems::add);
      }
      succeeded.add("GET " + Contract.PREFIX + "/events");
      call("GET", "/events?taskId=" + UUID.randomUUID(), 404, null);
      answer(
          "GET",
          "/events",
          406,
          server
              .call("GET", Contract.PREFIX + "/events")
              .header("Accept", "application/json")
              .send());
    }

    /**
     * Calls {@code path} (the contract's, with an optional query) with the ids in place of its
     * parameters, checks the status and the answer, and returns the body.
     */
    private JsonNode call(String method, String path, int status, String body, Object... ids)
        throws IOException {
      String target = path;
      for (Object id : ids) {
        target = target.replaceFirst("\\{\\w+}", id.toString());
      }
      RawHttp request = server.call(method, Contract.PREFIX + target);
      if (body != null) {
        request.json(body);
      }
      Response response = request.send();
      assertThat(response.status())
          .as("%s %s: %s", method, target, response.body())
          .isEqualTo(status);
      answer(method, path.replaceFirst("\\?.*", ""), status, response);
      return response.body().isEmpty() ? null : JSON.readTree(response.body());
    }

    /** Checks one answer against what the contract declares for its operation and status. */
    private void answer(String method, String path, int status, Response response) {
      String operation = method + " " + Contract.PREFIX + path;
      // Each client may send 20 requests a second (a burst of 40): stay under it.
      pause();
      Optional<JsonNode> declared = CONTRACT.response(method, path, status);
      if (declared.isEmpty() && !ANY_OPERATION.contains(status)) {
        problems.add(operation + " answered " + status + ", which the contract does not list");
        return;
      }
      if (status < 300) {
        succeeded.add(operation);
      }
      JsonNode content =
          declared.map(found -> found.path("content")).orElseGet(JSON::createObjectNode);
      String mediaType =
          response
              .header("Content-Type")
              .map(type -> type.replaceFirst(";.*", "").strip())
              .orElse(null);
      if (declared.isPresent() && content.isEmpty()) {
        if (!response.body().isEmpty()) {
          problems.add(operation + " " + status + " has a body the contract does not declare");
        }
        return;
      }
      if (declared.isEmpty()) {
        // A status any operation may answer: always a Problem Details.
        if (!"application/problem+json".equals(mediaType)) {
          problems.add(operation + " " + status + " is " + mediaType + ", not a problem");
          return;
        }
        check(
                operation + " " + status,
                CONTRACT.component("Problem"),
                JSON.readTree(response.body()))
            .forEach(problems::add);
        return;
      }
      JsonNode media = mediaType == null ? null : content.get(mediaType);
      if (media == null) {
        problems.add(
            operation
                + " "
                + status
                + " is "
                + mediaType
                + ", not one of "
                + content.propertyNames());
        return;
      }
      check(
              operation + " " + status,
              CONTRACT.schema(media.get("schema")),
              JSON.readTree(response.body()))
          .forEach(problems::add);
    }

    private void knowledge(UUID project) throws IOException {
      Path repository = server.bean(ProjectService.class).open(project).project().repositoryPath();
      Files.writeString(
          repository.resolve("package.json"),
          "{\"name\":\"shop\",\"bin\":\"cli.js\",\"dependencies\":{\"react\":\"19\"}}");
      Files.writeString(repository.resolve("README.md"), "# Shop\n");
      Files.writeString(repository.resolve("main.py"), "def pay():\n    return 1\n");
      // A manifest DocGen cannot read is part of the answer too, with its error.
      Files.createDirectories(repository.resolve("broken"));
      Files.writeString(repository.resolve("broken/package.json"), "{");

      call("GET", "/projects/{projectId}/architecture", 200, null, project);
      StoredAnalysis.insert(server, project, "An online shop.");
      call("GET", "/projects/{projectId}/architecture?refresh=true", 200, null, project);
      call("GET", "/projects/{projectId}/architecture?refresh=2x", 400, null, project);
      call("GET", "/projects/{projectId}/architecture", 404, null, UUID.randomUUID());
      call("GET", "/projects/{projectId}/architecture/dependencies", 200, null, project);
      call(
          "GET", "/projects/{projectId}/architecture/dependencies?module=nope", 404, null, project);
      call("GET", "/projects/{projectId}/snippets?q=pay%20shop", 200, null, project);
      call("GET", "/projects/{projectId}/snippets", 400, null, project);
      call("GET", "/projects/{projectId}/snippets?q=pay&maxTokens=1", 400, null, project);

      analyses(project);

      UUID gone = id(call("POST", "/projects", 201, newProjectBody()));
      Files.delete(server.bean(ProjectService.class).open(gone).project().repositoryPath());
      call("POST", "/projects/{projectId}/analyses", 409, "{\"model\":\"qwen3:8b\"}", gone);
      call("GET", "/projects/{projectId}/architecture", 409, null, gone);
      call("GET", "/projects/{projectId}/architecture/dependencies", 409, null, gone);
      call("GET", "/projects/{projectId}/snippets?q=pay", 409, null, gone);
    }

    private void analyses(UUID project) throws IOException {
      String path = "/projects/{projectId}/analyses";
      String body = "{\"model\":\"qwen3:8b\"}";
      call("GET", path, 200, null, project);
      call("GET", path, 404, null, UUID.randomUUID());
      UUID stored =
          server.bean(AnalysisRuns.class).list(project).getFirst().id(); // StoredAnalysis's
      call("GET", path + "/{analysisId}", 200, null, project, stored);
      call("GET", path + "/{analysisId}", 404, null, project, UUID.randomUUID());
      call("POST", path, 400, "{\"model\":\"\"}", project);
      SettingsService settings = server.bean(SettingsService.class);
      String chosen = settings.get(Settings.AI_MODEL);
      settings.set(Settings.AI_MODEL, "");
      call("POST", path, 409, "{}", project); // no model chosen
      settings.set(Settings.AI_MODEL, chosen);

      try (BusyLane busy = new BusyLane(server)) {
        UUID waiting = id(call("POST", path, 201, body, project));
        call("POST", path, 409, body, project); // one at a time
        call("POST", path + "/{analysisId}/cancel", 202, null, project, waiting);
        call("POST", path + "/{analysisId}/cancel", 404, null, project, UUID.randomUUID());
      }
      call("POST", path + "/{analysisId}/cancel", 409, null, project, stored); // over already
    }

    private void memory(UUID project) throws IOException {
      // Without a vault: the notes are kept in the database, and there is nothing to sync or drop.
      call("GET", "/memory", 200, null);
      call("POST", "/memory/vault/sync", 409, null);
      call("DELETE", "/memory/vault", 409, null);

      Path vault = Files.createDirectories(temp.resolve("vault"));
      Path other = Files.createDirectories(temp.resolve("other-vault"));
      call("PUT", "/memory/vault", 400, "{\"path\":\"relative/vault\"}");
      call("PUT", "/memory/vault", 400, vaultBody(vault, "\"../outside\""));
      call("PUT", "/memory/vault", 200, vaultBody(vault, null));
      call("PUT", "/memory/vault", 409, vaultBody(other, null)); // another vault is connected

      String decision = noteBody("DECISION", project, "Keep H2", "Embedded, no server to run.");
      JsonNode created = call("POST", "/memory/notes", 201, decision);
      UUID note = id(created);
      call("POST", "/memory/notes", 409, decision);
      call("POST", "/memory/notes", 400, noteBody("NOPE", project, "Bad category", "x"));
      call("POST", "/memory/notes", 400, noteBody("DECISION", null, "No project", "x"));
      call("POST", "/memory/notes", 404, noteBody("DECISION", UUID.randomUUID(), "Lost", "x"));

      call("GET", "/memory/notes", 200, null);
      call(
          "GET",
          "/memory/notes?projectId=" + project + "&category=DECISION&state=ACTIVE",
          200,
          null);
      call("GET", "/memory/notes?idPrefix=" + note.toString().substring(0, 8), 200, null);
      call("GET", "/memory/notes?limit=0", 400, null);
      call("GET", "/memory/notes?idPrefix=zz", 400, null);
      call("GET", "/memory/notes/{noteId}", 200, null, note);
      call("GET", "/memory/notes/{noteId}", 404, null, UUID.randomUUID());

      String read = created.get("contentHash").asString();
      String change = "{\"body\":\"Embedded and encrypted.\",\"baseHash\":\"" + read + "\"}";
      call("PATCH", "/memory/notes/{noteId}", 200, change, note);
      call("PATCH", "/memory/notes/{noteId}", 409, change, note); // read before the change
      call("PATCH", "/memory/notes/{noteId}", 400, "{\"baseHash\":\"" + read + "\"}", note);
      call("PATCH", "/memory/notes/{noteId}", 404, change, UUID.randomUUID());

      call("GET", "/memory/search?q=encrypted&projectId=" + project, 200, null);
      call("GET", "/memory/search", 400, null);
      call("GET", "/memory/search?q=h2&limit=51", 400, null);

      // Proposals come from agents (B7 drives them through tasks); the user decides on them here.
      MemoryService memory = server.bean(MemoryService.class);
      UUID approved = proposal(memory, project, "Cache the inspection").info().id();
      UUID rejected = proposal(memory, project, "Drop the audit log").info().id();
      call("POST", "/memory/notes/{noteId}/approve", 200, null, approved);
      call("POST", "/memory/notes/{noteId}/approve", 409, null, approved); // now a note
      call("POST", "/memory/notes/{noteId}/approve", 404, null, UUID.randomUUID());
      call("POST", "/memory/notes/{noteId}/reject", 204, null, rejected);
      call("POST", "/memory/notes/{noteId}/reject", 404, null, rejected); // a rejection deletes it
      call("POST", "/memory/notes/{noteId}/reject", 409, null, note);

      call("POST", "/memory/vault/sync", 200, null);
      call("GET", "/memory", 200, null);
      call("DELETE", "/memory/vault", 200, null);
    }

    private String newProjectBody() throws IOException {
      return "{\"path\":" + JSON.writeValueAsString(newRepository().toString()) + "}";
    }

    private Path newRepository() throws IOException {
      return Files.createDirectories(temp.resolve("repos").resolve("r" + repositories++));
    }
  }

  private static String vaultBody(Path vault, String includedFolder) {
    String folders = includedFolder == null ? "" : ",\"includedFolders\":[" + includedFolder + "]";
    return "{\"path\":" + JSON.writeValueAsString(vault.toString()) + folders + "}";
  }

  private static String noteBody(String category, UUID project, String title, String body) {
    String projectId = project == null ? "" : ",\"projectId\":\"" + project + "\"";
    return "{\"category\":\""
        + category
        + "\""
        + projectId
        + ",\"title\":"
        + JSON.writeValueAsString(title)
        + ",\"body\":"
        + JSON.writeValueAsString(body)
        + "}";
  }

  private static NoteDetail proposal(MemoryService memory, UUID project, String title) {
    return memory.agentWrite(
        new NoteContent(MemoryCategory.DECISION, project, title, "Proposed by an agent."), null);
  }

  private static PlanDraft plan() {
    return new PlanDraft(
        "Expose the health of the service",
        List.of(
            new PlanDraft.Step(
                "Add the endpoint", "Return 200 with the version", List.of("src/Health.java")),
            new PlanDraft.Step("Document it", "Describe the endpoint in the README", null)),
        List.of("Clients may cache the answer"),
        List.of("GET /health answers 200"));
  }

  /** One example of the contract and the schema it is declared with. */
  private record Example(String where, String mediaType, JsonNode schema, JsonNode value) {}

  /** The examples of the request bodies and responses, shared responses included. */
  private static List<Example> examples() {
    List<Example> examples = new ArrayList<>();
    CONTRACT
        .document()
        .get("paths")
        .properties()
        .forEach(path ->
            path.getValue()
                .properties()
                .forEach(operation -> {
                  String where = operation.getKey().toUpperCase(Locale.ROOT) + " " + path.getKey();
                  JsonNode request = operation.getValue().path("requestBody");
                  collect(where + " request", request.path("content"), examples);
                  operation
                      .getValue()
                      .path("responses")
                      .properties()
                      .forEach(response ->
                          collect(
                              where + " " + response.getKey(),
                              CONTRACT.resolve(response.getValue()).path("content"),
                              examples));
                }));
    CONTRACT
        .document()
        .at("/components/responses")
        .properties()
        .forEach(response ->
            collect(
                "components/responses/" + response.getKey(),
                response.getValue().path("content"),
                examples));
    return examples;
  }

  private static void collect(String where, JsonNode content, List<Example> examples) {
    content
        .properties()
        .forEach(media -> {
          JsonNode schema = media.getValue().get("schema");
          JsonNode single = media.getValue().get("example");
          if (single != null) {
            examples.add(new Example(where, media.getKey(), schema, single));
          }
          media
              .getValue()
              .path("examples")
              .properties()
              .forEach(named ->
                  examples.add(
                      new Example(
                          where + " (" + named.getKey() + ")",
                          media.getKey(),
                          schema,
                          CONTRACT.resolve(named.getValue()).get("value"))));
        });
  }

  /** The DTO of an example whose schema is a {@code $ref} to a schema with one. */
  private static Optional<Class<?>> dto(Example example) {
    JsonNode ref = example.schema().get("$ref");
    if (ref == null) {
      ref = example.schema().path("items").get("$ref");
    }
    if (ref == null) {
      return Optional.empty();
    }
    Matcher name = REF.matcher(ref.asString());
    return name.matches() ? Optional.ofNullable(DTOS.get(name.group(1))) : Optional.empty();
  }

  /**
   * Reads an example into its DTO, failing on any field the DTO lacks, then writes it back and
   * checks that against the schema. A response DTO is what the server sends; a request DTO is what
   * the CLI sends in client mode, and the server refuses a field the schema does not name (a getter
   * such as {@code isEmpty()} would otherwise reach the wire as {@code "empty"}).
   */
  private static List<String> readsInto(Example example, Class<?> type) {
    List<String> failures = new ArrayList<>();
    List<JsonNode> values = new ArrayList<>();
    if (example.value().isArray() && example.schema().has("items")) {
      example.value().forEach(values::add);
    } else {
      values.add(example.value());
    }
    for (JsonNode value : values) {
      Object read;
      try {
        read = STRICT.treeToValue(value, type);
      } catch (RuntimeException e) {
        failures.add(
            example.where()
                + ": does not read into "
                + type.getSimpleName()
                + ": "
                + e.getMessage());
        continue;
      }
      JsonNode written = JSON.valueToTree(read);
      Schema schema =
          example.schema().has("$ref")
              ? CONTRACT.schema(example.schema())
              : CONTRACT.schema(example.schema().get("items"));
      check(example.where() + " written back by " + type.getSimpleName(), schema, written)
          .forEach(failures::add);
    }
    return failures;
  }

  private static List<String> check(String where, Schema schema, JsonNode instance) {
    return Contract.errors(schema, instance).stream().map(error -> where + ": " + error).toList();
  }

  private static Class<?> sessionRequest() {
    try {
      return Class.forName(
          "io.github.brunocorreiadev.docgen.api.security.SessionController$SessionRequest");
    } catch (ClassNotFoundException e) {
      throw new IllegalStateException(e);
    }
  }

  private static UUID id(JsonNode body) {
    return UUID.fromString(body.get("id").asString());
  }

  private static void pause() {
    try {
      Thread.sleep(55);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(e);
    }
  }
}
