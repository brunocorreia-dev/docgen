package io.github.brunocorreiadev.docgen.cli.core;

import io.github.brunocorreiadev.docgen.api.error.ErrorCode;
import io.github.brunocorreiadev.docgen.api.error.Problem;
import io.github.brunocorreiadev.docgen.api.model.AgentActivityView;
import io.github.brunocorreiadev.docgen.api.model.AgentView;
import io.github.brunocorreiadev.docgen.api.model.AnalysisCreate;
import io.github.brunocorreiadev.docgen.api.model.AnalysisView;
import io.github.brunocorreiadev.docgen.api.model.ApprovalDecision;
import io.github.brunocorreiadev.docgen.api.model.ArchitectureView;
import io.github.brunocorreiadev.docgen.api.model.CommandDeclaration;
import io.github.brunocorreiadev.docgen.api.model.CommandPolicyUpdate;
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
import io.github.brunocorreiadev.docgen.api.server.ServerDiscovery;
import io.github.brunocorreiadev.docgen.backend.commands.CommandService;
import io.github.brunocorreiadev.docgen.backend.memory.MemoryCategory;
import io.github.brunocorreiadev.docgen.backend.tasks.ApprovalKind;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskState;
import io.github.brunocorreiadev.docgen.cli.CliException;
import io.github.brunocorreiadev.docgen.cli.ExitCodes;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.StringJoiner;
import java.util.UUID;
import java.util.stream.Collectors;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JavaType;
import tools.jackson.databind.json.JsonMapper;

/**
 * The gateway of a CLI that found a running {@code docgen serve}: every call is a request to the
 * local API, authenticated with the token of the discovery file (D-30, ADR 0013).
 *
 * <p>The answers are the API's own documents, read into the same records the server wrote, so the
 * commands print exactly what they print in process. A refusal comes back as Problem Details; it
 * becomes a {@link CliException} with the same {@code code} the API sent and the exit code the CLI
 * gives that code in process, so a script cannot tell which side did the work.
 *
 * <p>Three choices are about the token, which grants everything the server can do:
 *
 * <ul>
 *   <li>no proxy, whatever the environment says: the server is on the loopback, and a corporate
 *       proxy must never see the {@code Authorization} header;
 *   <li>no redirects followed, so the token is only ever sent to the address of the discovery file;
 *   <li>the token is never put in a message, a log line or an exception.
 * </ul>
 */
public final class RemoteGateway implements Gateway {

  /** The server is on this machine: if it does not accept a connection quickly, it is not up. */
  static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(2);

  /**
   * Longest wait for one answer. The first search in a large repository is the slowest call; the
   * long work of the agents runs in the server's background; the CLI asks about it in short calls.
   */
  static final Duration REQUEST_TIMEOUT = Duration.ofMinutes(2);

  /**
   * Wait for the answer to {@link #version()}, the check made before every command. A process that
   * accepts connections but does not answer (a server stuck at a breakpoint, or another program on
   * a reused port) must not hold the command for {@link #REQUEST_TIMEOUT}.
   */
  static final Duration PING_TIMEOUT = Duration.ofSeconds(5);

  /** {@code GET /projects} returns at most this many per page. */
  static final int PAGE_LIMIT = 100;

  /** Guard against a server that keeps answering with a cursor: 1000 pages are 100 000 projects. */
  static final int MAX_PAGES = 1000;

  /** Longest wait the CLI accepts from {@code Retry-After} before its single retry. */
  static final long MAX_RETRY_AFTER_SECONDS = 5;

  private static final String API = "/api/v1";

  private static final JsonMapper JSON =
      JsonMapper.builder().disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();

  private final String baseUrl;
  private final String token;
  private final String userAgent;
  private final HttpClient http;

  /**
   * @param server the discovery file of the running server
   * @param cliVersion the version of this CLI, sent as the {@code User-Agent}
   */
  public RemoteGateway(ServerDiscovery server, String cliVersion) {
    Objects.requireNonNull(server, "server");
    this.baseUrl = server.baseUrl();
    this.token = server.token();
    this.userAgent = "docgen-cli/" + Objects.requireNonNull(cliVersion, "cliVersion");
    this.http =
        HttpClient.newBuilder()
            .proxy(HttpClient.Builder.NO_PROXY)
            .followRedirects(HttpClient.Redirect.NEVER)
            .connectTimeout(CONNECT_TIMEOUT)
            .build();
  }

  /**
   * The server's versions. The CLI asks for it before it trusts a discovery file, to be sure the
   * address answers as a DocGen server with the same contract.
   */
  public VersionInfo version() {
    HttpRequest request = request("/system/version").timeout(PING_TIMEOUT).GET().build();
    return send(request, JSON.getTypeFactory().constructType(VersionInfo.class));
  }

  @Override
  public ProjectView addProject(String name, String path) {
    return post("/projects", new ProjectCreate(path, name), ProjectView.class);
  }

  @Override
  public List<ProjectView> projects() {
    List<ProjectView> all = new ArrayList<>();
    String cursor = null;
    for (int page = 0; page < MAX_PAGES; page++) {
      Query query = new Query().add("limit", PAGE_LIMIT).add("cursor", cursor);
      ProjectPageView answer = get("/projects" + query, ProjectPageView.class);
      all.addAll(answer.items());
      cursor = answer.nextCursor();
      if (cursor == null) {
        return List.copyOf(all);
      }
    }
    throw new CliException(
        ExitCodes.FAILURE,
        "INTERNAL_ERROR",
        "The DocGen server kept returning pages of projects after " + MAX_PAGES + " pages.",
        "Restart the server ('docgen serve') and run the command again.");
  }

  @Override
  public ProjectView project(UUID id) {
    return get("/projects/" + id, ProjectView.class);
  }

  @Override
  public ProjectView allowWrites(UUID projectId, boolean allowed) {
    return write(
        "PATCH", "/projects/" + projectId, new ProjectUpdate(null, allowed), ProjectView.class);
  }

  @Override
  public CommandPolicyView commands(UUID projectId) {
    return get("/projects/" + projectId + "/commands", CommandPolicyView.class);
  }

  @Override
  public CommandPolicyView enableCommands(UUID projectId, boolean enabled) {
    return write(
        "PATCH",
        "/projects/" + projectId + "/commands",
        new CommandPolicyUpdate(enabled),
        CommandPolicyView.class);
  }

  @Override
  public CommandPolicyView.CommandView declareCommand(
      UUID projectId, String name, CommandDeclaration declaration) {
    return write("PUT", command(projectId, name), declaration, CommandPolicyView.CommandView.class);
  }

  /** 204 No Content: there is nothing to read. */
  @Override
  public void removeCommand(UUID projectId, String name) {
    write("DELETE", command(projectId, name), null, null);
  }

  /** The name becomes part of the path, so nothing but a valid name may get there. */
  private static String command(UUID projectId, String name) {
    if (!CommandService.isValidName(name)) {
      throw new IllegalArgumentException("Not a command name");
    }
    return "/projects/" + projectId + "/commands/" + name;
  }

  @Override
  public InspectionView inspect(UUID projectId) {
    return get("/projects/" + projectId + "/inspection", InspectionView.class);
  }

  @Override
  public ArchitectureView architecture(UUID projectId, boolean refresh) {
    Query query = new Query().add("refresh", refresh ? true : null);
    return get("/projects/" + projectId + "/architecture" + query, ArchitectureView.class);
  }

  @Override
  public DependencyListView dependencies(UUID projectId) {
    return get("/projects/" + projectId + "/architecture/dependencies", DependencyListView.class);
  }

  @Override
  public SnippetResultView searchSnippets(UUID projectId, String text, int limit, int maxTokens) {
    Query query = new Query().add("q", text).add("limit", limit).add("maxTokens", maxTokens);
    return get("/projects/" + projectId + "/snippets" + query, SnippetResultView.class);
  }

  @Override
  public TaskView createTask(TaskCreate request) {
    return post("/tasks", request, TaskView.class);
  }

  @Override
  public List<AgentActivityView> activity(UUID taskId, int after, int limit) {
    Query query = new Query().add("after", after).add("limit", limit);
    return send(
        request("/tasks/" + taskId + "/activity" + query).GET().build(),
        new TypeReference<List<AgentActivityView>>() {});
  }

  @Override
  public List<AgentView> agents() {
    return send(request("/agents").GET().build(), new TypeReference<List<AgentView>>() {});
  }

  @Override
  public TaskPageView tasks(TaskFilter filter) {
    Query query =
        new Query()
            .add("limit", filter.limit())
            .add("sort", filter.byUpdated() ? "updatedAt" : "createdAt")
            .add("order", filter.descending() ? "desc" : "asc")
            .add("projectId", filter.projectId())
            .add("cursor", filter.cursor());
    // Sorted so the same filter is always the same URL, which keeps the server's log readable.
    filter.states().stream().map(TaskState::name).sorted().forEach(s -> query.add("state", s));
    return get("/tasks" + query, TaskPageView.class);
  }

  @Override
  public List<TaskView> tasksByIdPrefix(String prefix, int limit) {
    Query query = new Query().add("idPrefix", prefix).add("limit", limit);
    return get("/tasks" + query, TaskPageView.class).items();
  }

  @Override
  public TaskView task(UUID id) {
    return get("/tasks/" + id, TaskView.class);
  }

  @Override
  public List<TaskTransitionView> transitions(UUID taskId) {
    return send(
        request("/tasks/" + taskId + "/transitions").GET().build(),
        new TypeReference<List<TaskTransitionView>>() {});
  }

  @Override
  public PlanView plan(UUID taskId) {
    return get("/tasks/" + taskId + "/plan", PlanView.class);
  }

  @Override
  public TaskView approvePlan(UUID taskId, int version) {
    return approve(taskId, ApprovalKind.PLAN, version);
  }

  @Override
  public TaskView rejectPlan(UUID taskId, int version, String comment) {
    return reject(taskId, ApprovalKind.PLAN, version, comment);
  }

  @Override
  public TaskView approveOperation(UUID taskId, int number) {
    return approve(taskId, ApprovalKind.OPERATION, number);
  }

  @Override
  public TaskView rejectOperation(UUID taskId, int number, String comment) {
    return reject(taskId, ApprovalKind.OPERATION, number, comment);
  }

  private TaskView approve(UUID taskId, ApprovalKind kind, int version) {
    return post(
        "/tasks/" + taskId + "/approve",
        new ApprovalDecision(kind.name(), version),
        TaskView.class);
  }

  private TaskView reject(UUID taskId, ApprovalKind kind, int version, String comment) {
    return post(
        "/tasks/" + taskId + "/reject",
        new RejectionDecision(kind.name(), version, comment),
        TaskView.class);
  }

  /** 202 Accepted: the body is the cancelled task; its agent may take a moment to stop. */
  @Override
  public TaskView cancel(UUID taskId) {
    return post("/tasks/" + taskId + "/cancel", null, TaskView.class);
  }

  @Override
  public TaskView resume(UUID taskId) {
    return post("/tasks/" + taskId + "/resume", null, TaskView.class);
  }

  @Override
  public TaskView replan(UUID taskId) {
    return post("/tasks/" + taskId + "/replan", null, TaskView.class);
  }

  @Override
  public TaskView debug(UUID taskId) {
    return post("/tasks/" + taskId + "/debug", null, TaskView.class);
  }

  @Override
  public AnalysisView analyze(UUID projectId, String model) {
    return post(
        "/projects/" + projectId + "/analyses", new AnalysisCreate(model), AnalysisView.class);
  }

  @Override
  public AnalysisView analysis(UUID projectId, UUID analysisId) {
    return get("/projects/" + projectId + "/analyses/" + analysisId, AnalysisView.class);
  }

  @Override
  public List<ReviewView> reviews(UUID taskId) {
    return send(
        request("/tasks/" + taskId + "/reviews").GET().build(),
        new TypeReference<List<ReviewView>>() {});
  }

  @Override
  public ReviewView review(UUID taskId, int number) {
    return get("/tasks/" + taskId + "/reviews/" + number, ReviewView.class);
  }

  @Override
  public ReviewView requestReview(UUID taskId) {
    return post("/tasks/" + taskId + "/reviews", null, ReviewView.class);
  }

  @Override
  public ExecutionView execute(UUID taskId) {
    return post("/tasks/" + taskId + "/execute", null, ExecutionView.class);
  }

  @Override
  public List<ExecutionView> executions(UUID taskId) {
    return send(
        request("/tasks/" + taskId + "/executions").GET().build(),
        new TypeReference<List<ExecutionView>>() {});
  }

  @Override
  public List<ExecutionLogLineView> executionLog(UUID executionId, int after, int limit) {
    Query query = new Query().add("after", after).add("limit", limit);
    return send(
        request("/executions/" + executionId + "/log" + query).GET().build(),
        new TypeReference<List<ExecutionLogLineView>>() {});
  }

  @Override
  public List<OperationView> operations(UUID taskId) {
    return send(
        request("/tasks/" + taskId + "/operations").GET().build(),
        new TypeReference<List<OperationView>>() {});
  }

  @Override
  public OperationDetailView operation(UUID taskId, int number) {
    return get("/tasks/" + taskId + "/operations/" + number, OperationDetailView.class);
  }

  @Override
  public MemoryStatusView memoryStatus() {
    return get("/memory", MemoryStatusView.class);
  }

  @Override
  public VaultConnectedView connectVault(VaultConnect request) {
    return write("PUT", "/memory/vault", request, VaultConnectedView.class);
  }

  @Override
  public MemoryStatusView disconnectVault() {
    return write("DELETE", "/memory/vault", null, MemoryStatusView.class);
  }

  @Override
  public SyncReportView syncVault() {
    return post("/memory/vault/sync", null, SyncReportView.class);
  }

  @Override
  public SearchResultView searchMemory(
      String text, UUID projectId, MemoryCategory category, int limit) {
    Query query =
        new Query()
            .add("q", text)
            .add("projectId", projectId)
            .add("category", category)
            .add("limit", limit);
    return get("/memory/search" + query, SearchResultView.class);
  }

  @Override
  public NotePageView notes(NoteFilter filter) {
    Query query =
        new Query()
            .add("limit", filter.limit())
            .add("projectId", filter.projectId())
            .add("category", filter.category())
            .add("state", filter.state())
            .add("cursor", filter.cursor());
    return get("/memory/notes" + query, NotePageView.class);
  }

  @Override
  public List<NoteView> notesByIdPrefix(String prefix, int limit) {
    Query query = new Query().add("idPrefix", prefix).add("limit", limit);
    return get("/memory/notes" + query, NotePageView.class).items();
  }

  @Override
  public NoteDetailView note(UUID id) {
    return get("/memory/notes/" + id, NoteDetailView.class);
  }

  @Override
  public NoteDetailView createNote(NoteCreate request) {
    return post("/memory/notes", request, NoteDetailView.class);
  }

  @Override
  public NoteDetailView updateNote(UUID id, NoteUpdate request) {
    return write("PATCH", "/memory/notes/" + id, request, NoteDetailView.class);
  }

  @Override
  public NoteDetailView approveNote(UUID id) {
    return post("/memory/notes/" + id + "/approve", null, NoteDetailView.class);
  }

  /** 204 No Content: there is nothing to read. */
  @Override
  public void rejectNote(UUID id) {
    write("POST", "/memory/notes/" + id + "/reject", null, null);
  }

  @Override
  public StatusView status() {
    return get("/system/status", StatusView.class);
  }

  @Override
  public Optional<String> server() {
    return Optional.of(baseUrl);
  }

  /**
   * Stops the request in flight at once, for Ctrl+C. The server finishes what it was doing on its
   * own: a refusal or an answer that nobody reads is harmless, and every change is a transaction.
   */
  public void abort() {
    http.shutdownNow();
  }

  @Override
  public void close() {
    http.close();
  }

  private <T> T get(String path, Class<T> type) {
    return send(request(path).GET().build(), JSON.getTypeFactory().constructType(type));
  }

  private <T> T post(String path, Object body, Class<T> type) {
    return write("POST", path, body, type);
  }

  /**
   * A request that changes something. A null {@code body} sends none; a null {@code type} expects
   * none (204) and returns null.
   */
  private <T> T write(String method, String path, Object body, Class<T> type) {
    HttpRequest.BodyPublisher publisher;
    HttpRequest.Builder builder = request(path);
    if (body == null) {
      publisher = HttpRequest.BodyPublishers.noBody();
    } else {
      builder.header("Content-Type", "application/json");
      publisher = HttpRequest.BodyPublishers.ofByteArray(JSON.writeValueAsBytes(body));
    }
    JavaType answer = type == null ? null : JSON.getTypeFactory().constructType(type);
    return send(builder.method(method, publisher).build(), answer);
  }

  private HttpRequest.Builder request(String path) {
    return HttpRequest.newBuilder(URI.create(baseUrl + API + path))
        .timeout(REQUEST_TIMEOUT)
        .header("Authorization", "Bearer " + token)
        .header("Accept", "application/json")
        .header("User-Agent", userAgent);
  }

  private <T> T send(HttpRequest request, TypeReference<T> type) {
    return send(request, JSON.getTypeFactory().constructType(type));
  }

  private <T> T send(HttpRequest request, JavaType type) {
    HttpResponse<byte[]> response = exchange(request);
    if (response.statusCode() == 429) {
      // The server allows a burst of 40 requests per token, then 20 a second. Only a long listing
      // or a script in a tight loop gets here: waiting as told once is better than failing.
      pause(retryAfter(response));
      response = exchange(request);
    }
    int status = response.statusCode();
    if (status >= 200 && status < 300) {
      if (type == null) {
        return null;
      }
      try {
        return JSON.readValue(response.body(), type);
      } catch (JacksonException e) {
        throw new CliException(
            ExitCodes.FAILURE,
            "INTERNAL_ERROR",
            "The DocGen server at " + baseUrl + " sent an answer this CLI cannot read.",
            "Use the 'docgen' of the same installation as the server.");
      }
    }
    throw refusal(request.uri().getPath(), status, response.body());
  }

  private HttpResponse<byte[]> exchange(HttpRequest request) {
    try {
      return http.send(request, HttpResponse.BodyHandlers.ofByteArray());
    } catch (HttpTimeoutException e) {
      long seconds = request.timeout().orElse(REQUEST_TIMEOUT).toSeconds();
      throw unavailable("did not answer in " + seconds + " seconds");
    } catch (IOException e) {
      throw unavailable("stopped answering");
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw cancelled();
    }
  }

  /** Seconds of {@code Retry-After}, between 1 and {@value #MAX_RETRY_AFTER_SECONDS}. */
  static long retryAfter(HttpResponse<?> response) {
    long seconds;
    try {
      seconds = Long.parseLong(response.headers().firstValue("Retry-After").orElse("1").strip());
    } catch (NumberFormatException httpDate) {
      seconds = 1;
    }
    return Math.clamp(seconds, 1, MAX_RETRY_AFTER_SECONDS);
  }

  private static void pause(long seconds) {
    try {
      Thread.sleep(Duration.ofSeconds(seconds));
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw cancelled();
    }
  }

  private static CliException cancelled() {
    return new CliException(ExitCodes.INTERRUPTED, "CANCELLED", "The command was cancelled.", null);
  }

  /**
   * A Problem becomes the failure the CLI reports in process for the same code. A body that is not
   * a Problem (a proxy, another program on the port) is reported by its HTTP status.
   */
  private CliException refusal(String path, int status, byte[] body) {
    Problem problem;
    try {
      problem = JSON.readValue(body, Problem.class);
    } catch (JacksonException e) {
      problem = null;
    }
    if (problem == null || problem.code() == null) {
      return new CliException(
          ExitCodes.FAILURE,
          "INTERNAL_ERROR",
          "The DocGen server at " + baseUrl + " answered HTTP " + status + ".",
          "Check that the address belongs to 'docgen serve'.");
    }
    String code = problem.code();
    String message = message(problem, status);
    return new CliException(exitCode(code), code, message, hint(code, path, problem));
  }

  /** The exit code the CLI gives each code of the contract, as {@code ErrorReporter} does. */
  static int exitCode(String code) {
    ErrorCode known;
    try {
      known = ErrorCode.valueOf(code);
    } catch (IllegalArgumentException unknownCode) {
      return ExitCodes.FAILURE;
    }
    return switch (known) {
      case VALIDATION_FAILED, PAYLOAD_TOO_LARGE, MODEL_NOT_CHOSEN -> ExitCodes.USAGE;
      case NOT_FOUND -> ExitCodes.NOT_FOUND;
      case INVALID_STATE,
          APPROVAL_OUTDATED,
          RESUME_CONFLICT,
          PROJECT_EXISTS,
          REPOSITORY_UNAVAILABLE,
          TASK_ACTIVE,
          WRITE_NOT_ALLOWED,
          NOTE_EXISTS,
          NOTE_CONFLICT,
          NOTE_READ_ONLY,
          VAULT_NOT_CONNECTED,
          VAULT_UNAVAILABLE ->
          ExitCodes.CONFLICT;
      // The CLI always sends the token and never looks like a browser, so TOKEN_REQUIRED means
      // that it reached something else, or that a proxy in between changed the request.
      case DEPENDENCY_UNAVAILABLE,
          RATE_LIMITED,
          UNAUTHENTICATED,
          TOKEN_REQUIRED,
          FORBIDDEN_ORIGIN ->
          ExitCodes.UNAVAILABLE;
      case METHOD_NOT_ALLOWED, NOT_ACCEPTABLE, UNSUPPORTED_MEDIA_TYPE, INTERNAL_ERROR ->
          ExitCodes.FAILURE;
    };
  }

  /**
   * The detail, followed by the fields it is about when the request was invalid. The contract
   * always sends a detail; a server of another version may not, and the user still gets a sentence.
   */
  private static String message(Problem problem, int status) {
    String detail =
        problem.detail() != null
            ? problem.detail()
            : problem.title() != null
                ? problem.title()
                : "The DocGen server refused the request (HTTP " + status + ").";
    if (problem.errors().isEmpty()) {
      return detail;
    }
    String fields =
        problem.errors().stream()
            .map(e -> e.field() + " " + e.message())
            .collect(Collectors.joining("; "));
    return detail.endsWith(".")
        ? detail.substring(0, detail.length() - 1) + ": " + fields + "."
        : detail + ": " + fields;
  }

  /** The same advice the CLI gives in process; the resource comes from the path asked for. */
  private static String hint(String code, String path, Problem problem) {
    if (path.startsWith(API + "/memory")) {
      return memoryHint(code, path, problem);
    }
    boolean task = path.startsWith(API + "/tasks");
    return switch (code) {
      case "NOT_FOUND" ->
          path.endsWith("/plan")
              ? "Run 'docgen task show <task>' to see its state."
              : path.contains("/operations/")
                  ? AgentHints.OPERATION_NOT_FOUND
                  : path.contains("/commands/")
                      ? AgentHints.COMMAND_NOT_FOUND
                      : task
                          ? "Run 'docgen task list' to see the tasks."
                          : "Run 'docgen project list' to see the registered projects.";
      case "INVALID_STATE" ->
          path.endsWith("/analyses")
              ? AgentHints.ANALYSIS_RUNNING
              : "Run 'docgen task show <task>' to see its state.";
      case "APPROVAL_OUTDATED" -> AgentHints.APPROVAL_OUTDATED;
      case "RESUME_CONFLICT" -> AgentHints.RESUME_CONFLICT;
      case "WRITE_NOT_ALLOWED" -> AgentHints.WRITE_NOT_ALLOWED;
      case "REPOSITORY_UNAVAILABLE" ->
          "Put the repository back where it was registered and run the command again.";
      case "PROJECT_EXISTS" -> "Run 'docgen project list' to find it.";
      case "MODEL_NOT_CHOSEN" -> AgentHints.MODEL_NOT_CHOSEN;
      case "TASK_ACTIVE" -> "Cancel it with 'docgen task cancel <task>' first.";
      default -> serverHint(code, problem);
    };
  }

  /** Hints about the server itself, whatever the resource. */
  private static String serverHint(String code, Problem problem) {
    return switch (code) {
      case "RATE_LIMITED" -> "Wait a few seconds and run the command again.";
      case "DEPENDENCY_UNAVAILABLE" -> AgentHints.DOCTOR;
      case "VALIDATION_FAILED" -> AgentHints.INVALID_INPUT;
      case "UNAUTHENTICATED" ->
          "The server's discovery file is out of date: restart 'docgen serve'.";
      case "INTERNAL_ERROR" ->
          problem.traceId() != null
              ? "The server's log has the details under trace id " + problem.traceId() + "."
              : "The server's log has the details.";
      default -> null;
    };
  }

  /**
   * The hints of {@code ErrorReporter} for a {@code MemoryException}. A 404 on a note's path is
   * about the note; on {@code /memory/notes} or {@code /memory/search} it can only be about the
   * project the request named. {@code INVALID_STATE} gets no hint: its detail already says what to
   * do ("disconnect it first", "this note is not a proposal").
   */
  private static String memoryHint(String code, String path, Problem problem) {
    return switch (code) {
      case "NOT_FOUND" ->
          path.startsWith(API + "/memory/notes/")
              ? MemoryHints.NOTE_NOT_FOUND
              : "Run 'docgen project list' to see the registered projects.";
      case "VALIDATION_FAILED" ->
          path.equals(API + "/memory/vault")
              ? MemoryHints.INVALID_VAULT_PATH
              : AgentHints.INVALID_INPUT;
      case "NOTE_EXISTS" -> MemoryHints.NOTE_EXISTS;
      case "NOTE_CONFLICT" -> MemoryHints.NOTE_CONFLICT;
      case "NOTE_READ_ONLY" -> MemoryHints.NOTE_READ_ONLY;
      case "VAULT_NOT_CONNECTED" -> MemoryHints.VAULT_NOT_CONNECTED;
      case "VAULT_UNAVAILABLE" -> MemoryHints.VAULT_UNAVAILABLE;
      case "INVALID_STATE" -> null;
      default -> serverHint(code, problem);
    };
  }

  private CliException unavailable(String what) {
    return new CliException(
        ExitCodes.UNAVAILABLE,
        "DEPENDENCY_UNAVAILABLE",
        "The DocGen server at " + baseUrl + " " + what + ".",
        "Check the terminal running 'docgen serve', or stop it to work without a server.");
  }

  /** Query parameters, encoded; a null value is left out, so optional filters read naturally. */
  private static final class Query {

    private final StringJoiner joiner = new StringJoiner("&", "?", "").setEmptyValue("");

    Query add(String name, Object value) {
      if (value != null) {
        joiner.add(name + "=" + URLEncoder.encode(value.toString(), StandardCharsets.UTF_8));
      }
      return this;
    }

    @Override
    public String toString() {
      return joiner.toString();
    }
  }
}
