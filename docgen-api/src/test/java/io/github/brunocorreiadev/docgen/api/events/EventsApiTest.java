package io.github.brunocorreiadev.docgen.api.events;

import static io.github.brunocorreiadev.docgen.api.TestServer.invalidField;
import static io.github.brunocorreiadev.docgen.api.TestServer.problem;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.brunocorreiadev.docgen.api.RawHttp;
import io.github.brunocorreiadev.docgen.api.SseClient;
import io.github.brunocorreiadev.docgen.api.SseClient.Message;
import io.github.brunocorreiadev.docgen.api.TestServer;
import io.github.brunocorreiadev.docgen.api.model.EventView;
import io.github.brunocorreiadev.docgen.api.security.ApiCredentials;
import io.github.brunocorreiadev.docgen.backend.events.EventLog;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskService;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectService;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * {@code GET /api/v1/events} against a real server, read the way a browser's EventSource reads it:
 * line by line while the stream stays open. No endpoint creates a task yet (B7), so the tests make
 * events through the Core's {@link TaskService}, which logs them in the same transaction.
 */
class EventsApiTest {

  private static final Duration WAIT = Duration.ofSeconds(5);
  private static final Duration QUIET = Duration.ofMillis(700);
  private static final JsonMapper JSON = JsonMapper.builder().build();

  @TempDir Path temp;

  private TestServer server;
  private TaskService tasks;
  private final List<SseClient> clients = new ArrayList<>();
  private int repositories;

  @AfterEach
  void stop() {
    clients.forEach(SseClient::close);
    if (server != null) {
      server.close();
    }
  }

  @Test
  void sendsWhatHappensAfterTheStreamOpens() throws Exception {
    start("300ms");
    UUID project = newProject();
    UUID before = tasks.create(project, "made before the stream").id();
    SseClient stream = open("/api/v1/events");

    assertThat(stream.status()).isEqualTo(200);
    assertThat(stream.header("Content-Type"))
        .hasValueSatisfying(type -> assertThat(type).startsWith("text/event-stream"));
    assertThat(stream.header("Cache-Control")).contains("no-store");

    UUID task = tasks.create(project, "Expose the health of the service").id();
    Message created = stream.nextEvent(WAIT);
    assertThat(created.event()).isEqualTo("task.created");
    assertThat(created.id()).matches("[0-9]{16}");
    JsonNode data = JSON.readTree(created.data());
    // The envelope (D-34): every field is present, null when it does not apply.
    assertThat(names(data))
        .containsExactly("id", "type", "timestamp", "taskId", "executionId", "payload");
    assertThat(data.get("id").asString()).isEqualTo(created.id());
    assertThat(data.get("type").asString()).isEqualTo("task.created");
    assertThat(Instant.parse(data.get("timestamp").asString())).isNotNull();
    assertThat(data.get("taskId").asString()).isEqualTo(task.toString());
    assertThat(data.get("executionId").isNull()).isTrue();
    assertThat(data.get("payload").get("projectId").asString()).isEqualTo(project.toString());
    assertThat(data.get("payload").get("request").asString())
        .isEqualTo("Expose the health of the service");

    tasks.cancel(task);
    Message cancelled = stream.nextEvent(WAIT);
    assertThat(cancelled.event()).isEqualTo("task.state_changed");
    assertThat(Long.parseLong(cancelled.id())).isGreaterThan(Long.parseLong(created.id()));
    JsonNode change = JSON.readTree(cancelled.data()).get("payload");
    assertThat(change.get("from").asString()).isEqualTo("CREATED");
    assertThat(change.get("to").asString()).isEqualTo("CANCELLED");
    assertThat(change.get("actor").asString()).isEqualTo("USER");

    // Nothing from before the stream opened, and nothing more.
    assertThat(stream.drain(QUIET)).isEmpty();
    assertThat(List.of(created.data(), cancelled.data()))
        .noneMatch(text -> text.contains(before.toString()));
  }

  @Test
  void replaysWhatCameAfterTheLastEventIdInBatches() throws Exception {
    start("300ms");
    UUID project = newProject();
    long mark = events().newest();
    // 130 creations and 130 cancellations: more than one batch of 200.
    List<String> expected = new ArrayList<>();
    for (int i = 0; i < 130; i++) {
      UUID task = tasks.create(project, "task " + i).id();
      tasks.cancel(task);
      expected.add("task.created " + task);
      expected.add("task.state_changed " + task);
    }

    SseClient stream = open("/api/v1/events", "Last-Event-ID", EventView.id(mark));
    List<Message> replayed = stream.drain(QUIET);

    assertThat(replayed)
        .extracting(m -> m.event() + " " + JSON.readTree(m.data()).get("taskId").asString())
        .containsExactlyElementsOf(expected);
    assertThat(replayed).extracting(m -> Long.parseLong(m.id())).isSorted().doesNotHaveDuplicates();
    assertThat(Long.parseLong(replayed.getFirst().id())).isGreaterThan(mark);

    // The stream goes on live after the replay.
    UUID next = tasks.create(project, "after the replay").id();
    assertThat(JSON.readTree(stream.nextEvent(WAIT).data()).get("taskId").asString())
        .isEqualTo(next.toString());
  }

  @Test
  void resetsWhenTheLastEventIdCannotBeReplayed() throws Exception {
    start("300ms");
    UUID removed = newProject();
    tasks.cancel(tasks.create(removed, "logged, then removed with its project").id());
    long gone = events().newest();
    UUID kept = newProject();
    tasks.create(kept, "stays").id();
    long newest = events().newest();
    // Removing a project removes its tasks' events: the oldest event left is newer than gone.
    server.bean(ProjectService.class).remove(removed);

    for (String lastEventId :
        List.of("not-a-number", "-1", EventView.id(newest + 100), EventView.id(gone - 1))) {
      SseClient stream = open("/api/v1/events", "Last-Event-ID", lastEventId);
      Message reset = stream.nextEvent(WAIT);
      assertThat(reset.event()).as(lastEventId).isEqualTo(EventView.STREAM_RESET);
      // The reset carries the newest id: a client that reconnects after it resumes from there.
      assertThat(reset.id()).isEqualTo(EventView.id(newest));
      JsonNode data = JSON.readTree(reset.data());
      assertThat(data.get("payload").isObject()).isTrue();
      assertThat(data.get("payload").isEmpty()).isTrue();
      assertThat(data.get("taskId").isNull()).isTrue();
      assertThat(stream.drain(QUIET)).as(lastEventId).isEmpty();
      stream.close();
    }

    // An id the log still covers is replayed without a reset, even across a removed project.
    SseClient covered = open("/api/v1/events", "Last-Event-ID", EventView.id(gone));
    assertThat(covered.drain(QUIET)).extracting(Message::event).containsExactly("task.created");
  }

  @Test
  void followsOneTaskWhenAsked() throws Exception {
    start("300ms");
    UUID project = newProject();
    UUID mine = tasks.create(project, "mine").id();
    long mark = events().newest();
    UUID other = tasks.create(project, "other").id();
    tasks.cancel(other);
    tasks.cancel(mine);

    SseClient stream =
        open("/api/v1/events?taskId=" + mine, "Last-Event-ID", EventView.id(mark - 1));
    List<Message> replayed = stream.drain(QUIET);
    assertThat(replayed)
        .extracting(Message::event)
        .containsExactly("task.created", "task.state_changed");
    assertThat(replayed)
        .allSatisfy(
            m -> assertThat(m.data()).contains(mine.toString()).doesNotContain(other.toString()));

    // A task the server does not know is refused before the stream starts.
    problem(get("/api/v1/events?taskId=" + UUID.randomUUID()), 404, "NOT_FOUND");
    assertThat(invalidField(get("/api/v1/events?taskId=12"))).isEqualTo("taskId");
  }

  @Test
  void holdsAtMostFourStreamsPerClient() throws Exception {
    start("300ms");
    EventStreams streams = server.bean(EventStreams.class);
    List<SseClient> open = new ArrayList<>();
    for (int i = 0; i < EventStreams.MAX_STREAMS_PER_CLIENT; i++) {
      open.add(open("/api/v1/events"));
    }
    assertThat(open).allSatisfy(stream -> assertThat(stream.status()).isEqualTo(200));

    problem(get("/api/v1/events"), 429, "RATE_LIMITED");

    // A stream the client closes frees its place once the server notices, at the next keep-alive.
    open.getFirst().close();
    await(() -> streams.openStreams() == EventStreams.MAX_STREAMS_PER_CLIENT - 1);
    assertThat(open("/api/v1/events").status()).isEqualTo(200);
  }

  @Test
  void keepsAQuietStreamAlive() throws Exception {
    start("300ms");
    SseClient stream = open("/api/v1/events");
    Message comment = stream.next(WAIT).orElseThrow();
    assertThat(comment.event()).isEqualTo(SseClient.COMMENT);
    assertThat(comment.data()).isEqualTo("keep-alive");
  }

  @Test
  void refusesWhatItCannotServeAsProblemDetails() throws Exception {
    start("300ms");
    problem(
        RawHttp.to(server.port())
            .header("Accept", "text/event-stream")
            .request("GET", "/api/v1/events")
            .send(),
        401,
        "UNAUTHENTICATED");
    problem(
        server.call("GET", "/api/v1/events").header("Accept", "application/json").send(),
        406,
        "NOT_ACCEPTABLE");
  }

  @Test
  void endsWithTheSessionThatOpenedIt() throws Exception {
    // A long keep-alive: the stream must end because of the logout, not at its next wake-up.
    start("1m");
    ApiCredentials credentials = server.bean(ApiCredentials.class);
    String session = credentials.redeemLaunchCode(credentials.issueLaunchCode()).orElseThrow();
    String cookie = ApiCredentials.SESSION_COOKIE + "=" + session;
    SseClient stream =
        track(SseClient.open(server.port(), "/api/v1/events", Map.of("Cookie", cookie)));
    assertThat(stream.status()).isEqualTo(200);

    var logout =
        RawHttp.to(server.port())
            .header("Cookie", cookie)
            .header("Origin", "http://127.0.0.1:" + server.port())
            .request("DELETE", "/api/v1/session")
            .send();
    assertThat(logout.status()).isEqualTo(204);

    assertThat(stream.awaitEnd(WAIT)).isTrue();
  }

  @Test
  void endsEveryStreamWhenTheServerStops() throws Exception {
    start("1m");
    SseClient stream = open("/api/v1/events");
    assertThat(stream.status()).isEqualTo(200);

    long started = System.nanoTime();
    server.close();
    server = null;

    // Graceful shutdown waits for open requests; the streams must not hold it up.
    assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(10));
    assertThat(stream.awaitEnd(WAIT)).isTrue();
  }

  private void start(String keepAlive) throws IOException {
    server = TestServer.start(temp.resolve("data"), "--docgen.events.keep-alive=" + keepAlive);
    tasks = server.bean(TaskService.class);
  }

  private EventLog events() {
    return server.bean(EventLog.class);
  }

  private SseClient open(String target, String... headers)
      throws IOException, InterruptedException {
    Map<String, String> all = new java.util.LinkedHashMap<>();
    all.put("Authorization", "Bearer " + server.token());
    for (int i = 0; i < headers.length; i += 2) {
      all.put(headers[i], headers[i + 1]);
    }
    return track(SseClient.open(server.port(), target, all));
  }

  private SseClient track(SseClient client) {
    clients.add(client);
    return client;
  }

  private RawHttp.Response get(String target) throws IOException {
    return server.call("GET", target).header("Accept", "text/event-stream").send();
  }

  private UUID newProject() throws IOException {
    Path repository = Files.createDirectories(temp.resolve("repos").resolve("r" + repositories++));
    return server.bean(ProjectService.class).create(null, repository.toString()).id();
  }

  private static List<String> names(JsonNode node) {
    List<String> names = new ArrayList<>();
    node.propertyNames().forEach(names::add);
    return names;
  }

  private static void await(BooleanSupplier condition) throws InterruptedException {
    long deadline = System.nanoTime() + WAIT.toNanos();
    while (!condition.getAsBoolean()) {
      assertThat(System.nanoTime()).as("condition not met in time").isLessThan(deadline);
      Thread.sleep(50);
    }
  }
}
