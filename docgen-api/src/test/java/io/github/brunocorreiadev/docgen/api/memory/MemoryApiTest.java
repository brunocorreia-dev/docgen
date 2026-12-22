package io.github.brunocorreiadev.docgen.api.memory;

import static io.github.brunocorreiadev.docgen.api.TestServer.invalidField;
import static io.github.brunocorreiadev.docgen.api.TestServer.ok;
import static io.github.brunocorreiadev.docgen.api.TestServer.problem;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.brunocorreiadev.docgen.api.RawHttp;
import io.github.brunocorreiadev.docgen.api.RawHttp.Response;
import io.github.brunocorreiadev.docgen.api.SseClient;
import io.github.brunocorreiadev.docgen.api.TestServer;
import io.github.brunocorreiadev.docgen.backend.memory.MemoryCategory;
import io.github.brunocorreiadev.docgen.backend.memory.MemoryService;
import io.github.brunocorreiadev.docgen.backend.memory.NoteContent;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The {@code Memory} resources against a real server: what a client sees of the Core's rules (D-45)
 * and the codes and fields of its refusals. The contract's shapes are checked by the conformance
 * test; these check the meaning.
 */
class MemoryApiTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();

  @TempDir Path temp;

  private TestServer server;

  @BeforeEach
  void start() throws IOException {
    server = TestServer.start(temp.resolve("data"));
  }

  @AfterEach
  void stop() {
    server.close();
  }

  @Test
  void aNoteWrittenHereIsTheUsersAndIsKeptInTheDatabaseWithoutAVault() throws IOException {
    Response created = send("POST", "/api/v1/memory/notes", note("PRINCIPLE", null, "Tests first"));

    JsonNode note = ok(created, 201);
    String id = note.get("id").asString();
    assertThat(created.header("Location")).hasValue("/api/v1/memory/notes/" + id);
    assertThat(note.get("origin").asString()).isEqualTo("USER");
    assertThat(note.get("store").asString()).isEqualTo("INTERNAL");
    assertThat(note.get("state").asString()).isEqualTo("ACTIVE");
    assertThat(note.get("path").isNull()).isTrue();
    assertThat(note.get("contentHash").asString()).matches("[0-9a-f]{64}");
    assertThat(ok(server.call("GET", "/api/v1/memory/notes/" + id).send(), 200)).isEqualTo(note);

    JsonNode status = ok(server.call("GET", "/api/v1/memory").send(), 200);
    assertThat(status.get("vault").isNull()).isTrue();
    assertThat(status.at("/notes/internal").asLong()).isEqualTo(1);
  }

  @Test
  void aDuplicateNamesTheNoteThatExists() throws IOException {
    String body = note("CONVENTION", null, "Commit messages");
    String id = ok(send("POST", "/api/v1/memory/notes", body), 201).get("id").asString();

    JsonNode duplicate = problem(send("POST", "/api/v1/memory/notes", body), 409, "NOTE_EXISTS");

    assertThat(duplicate.get("detail").asString()).contains(id);
  }

  @Test
  void theCategoryDecidesWhetherAProjectIsNeeded() throws IOException {
    UUID project = project();
    // Global categories take no project, project categories need one, and it must exist.
    problem(
        send("POST", "/api/v1/memory/notes", note("PREFERENCE", project, "x")),
        400,
        "VALIDATION_FAILED");
    problem(
        send("POST", "/api/v1/memory/notes", note("STACK", null, "x")), 400, "VALIDATION_FAILED");
    problem(
        send("POST", "/api/v1/memory/notes", note("STACK", UUID.randomUUID(), "x")),
        404,
        "NOT_FOUND");
    assertThat(invalidField(send("POST", "/api/v1/memory/notes", note("NOPE", null, "x"))))
        .isEqualTo("category");
    ok(send("POST", "/api/v1/memory/notes", note("STACK", project, "Java 21")), 201);
  }

  @Test
  void aChangeMadeOnAnOldVersionIsRefused() throws IOException {
    JsonNode note =
        ok(send("POST", "/api/v1/memory/notes", note("PRINCIPLE", null, "Small PRs")), 201);
    String path = "/api/v1/memory/notes/" + note.get("id").asString();
    String read = note.get("contentHash").asString();

    JsonNode changed = ok(send("PATCH", path, change("Under 400 lines.", read)), 200);
    assertThat(changed.get("body").asString()).isEqualTo("Under 400 lines.");
    assertThat(changed.get("contentHash").asString()).isNotEqualTo(read);

    // A second client still holding the first version must read the note again.
    JsonNode conflict =
        problem(send("PATCH", path, change("Under 200 lines.", read)), 409, "NOTE_CONFLICT");
    assertThat(conflict.get("detail").asString()).contains("Read the note again");

    assertThat(invalidField(send("PATCH", path, change("x", "not-a-hash")))).isEqualTo("baseHash");
    JsonNode empty =
        problem(send("PATCH", path, "{\"baseHash\":\"" + read + "\"}"), 400, "VALIDATION_FAILED");
    assertThat(empty.get("detail").asString()).contains("title or body");
  }

  @Test
  void aRefusedVaultPathNamesItsField() throws IOException {
    Path vault = Files.createDirectories(temp.resolve("vault"));

    assertThat(invalidField(send("PUT", "/api/v1/memory/vault", "{\"path\":\"relative\"}")))
        .isEqualTo("path");
    assertThat(
            invalidField(send("PUT", "/api/v1/memory/vault", vault(temp.resolve("missing"), ""))))
        .isEqualTo("path");
    assertThat(invalidField(send("PUT", "/api/v1/memory/vault", vault(vault, "\"../outside\""))))
        .isEqualTo("includedFolders");
    assertThat(invalidField(send("PUT", "/api/v1/memory/vault", "{}"))).isEqualTo("path");
  }

  @Test
  void aConnectedVaultHoldsTheNewNotesAndDisconnectingLeavesTheFiles() throws IOException {
    problem(send("POST", "/api/v1/memory/vault/sync", null), 409, "VAULT_NOT_CONNECTED");
    problem(send("DELETE", "/api/v1/memory/vault", null), 409, "VAULT_NOT_CONNECTED");
    Path vault = Files.createDirectories(temp.resolve("vault"));

    JsonNode connected = ok(send("PUT", "/api/v1/memory/vault", vault(vault, "")), 200);
    assertThat(connected.at("/status/vault/path").asString())
        .isEqualTo(vault.toRealPath().toString());
    assertThat(connected.at("/status/vault/available").asBoolean()).isTrue();
    assertThat(connected.get("exported").asInt()).isZero();
    Path other = Files.createDirectories(temp.resolve("other"));
    problem(send("PUT", "/api/v1/memory/vault", vault(other, "")), 409, "INVALID_STATE");

    JsonNode note =
        ok(send("POST", "/api/v1/memory/notes", note("PRINCIPLE", null, "Local first")), 201);
    assertThat(note.get("store").asString()).isEqualTo("VAULT");
    Path file = vault.resolve(note.get("path").asString());
    assertThat(file).startsWith(vault.resolve("DocGen")).isRegularFile();

    ok(send("POST", "/api/v1/memory/vault/sync", null), 200);
    JsonNode status = ok(send("DELETE", "/api/v1/memory/vault", null), 200);
    assertThat(status.get("vault").isNull()).isTrue();
    assertThat(file).isRegularFile();
  }

  @Test
  void searchFindsActiveNotesAndLeavesProposalsOut() throws IOException {
    UUID project = project();
    String id =
        ok(send("POST", "/api/v1/memory/notes", note("DECISION", project, "Keep H2")), 201)
            .get("id")
            .asString();
    server
        .bean(MemoryService.class)
        .agentWrite(
            new NoteContent(MemoryCategory.DECISION, project, "Move off H2", "Body of the note."),
            null);

    JsonNode result = ok(server.call("GET", "/api/v1/memory/search?q=h2+note").send(), 200);

    assertThat(result.get("terms")).isNotEmpty();
    assertThat(result.get("hits")).hasSize(1);
    assertThat(result.at("/hits/0/note/id").asString()).isEqualTo(id);
    assertThat(result.at("/hits/0/score").asDouble()).isPositive();
    problem(server.call("GET", "/api/v1/memory/search?q=").send(), 400, "VALIDATION_FAILED");
  }

  @Test
  void theUserApprovesOrRejectsWhatAnAgentProposed() throws IOException {
    UUID project = project();
    MemoryService memory = server.bean(MemoryService.class);
    UUID approved = proposal(memory, project, "Use records for DTOs");
    UUID rejected = proposal(memory, project, "Drop the audit log");

    JsonNode pending =
        ok(server.call("GET", "/api/v1/memory/notes?state=PROPOSED").send(), 200).get("items");
    assertThat(pending).hasSize(2);

    JsonNode note = ok(send("POST", "/api/v1/memory/notes/" + approved + "/approve", null), 200);
    assertThat(note.get("state").asString()).isEqualTo("ACTIVE");
    assertThat(note.get("origin").asString()).isEqualTo("AGENT");
    problem(
        send("POST", "/api/v1/memory/notes/" + approved + "/approve", null), 409, "INVALID_STATE");

    Response gone = send("POST", "/api/v1/memory/notes/" + rejected + "/reject", null);
    assertThat(gone.status()).isEqualTo(204);
    assertThat(gone.body()).isEmpty();
    problem(server.call("GET", "/api/v1/memory/notes/" + rejected).send(), 404, "NOT_FOUND");
  }

  /** The GUI learns that a note changed, and reads it: the event has none of its text. */
  @Test
  void aChangedNoteIsAnEventWithoutItsText() throws Exception {
    UUID project = project();
    MemoryService memory = server.bean(MemoryService.class);
    try (SseClient events =
        SseClient.open(
            server.port(), "/api/v1/events", Map.of("Authorization", "Bearer " + server.token()))) {
      UUID proposed = proposal(memory, project, "Use records for DTOs");
      ok(send("POST", "/api/v1/memory/notes/" + proposed + "/approve", null), 200);

      List<JsonNode> seen =
          events.drain(Duration.ofMillis(700)).stream()
              .map(message -> JSON.readTree(message.data()))
              .filter(event -> event.get("type").asString().equals("memory.note_changed"))
              .toList();
      assertThat(seen)
          .extracting(event -> event.at("/payload/change").asString())
          .containsExactly("PROPOSED", "APPROVED");
      assertThat(seen)
          .allSatisfy(event -> {
            assertThat(event.at("/payload/noteId").asString()).isEqualTo(proposed.toString());
            assertThat(event.toString()).doesNotContain("records", "Proposed.");
          });
    }
  }

  private UUID project() throws IOException {
    Path repository = Files.createDirectories(temp.resolve("repo-" + UUID.randomUUID()));
    String body = "{\"path\":" + JSON.writeValueAsString(repository.toString()) + "}";
    return UUID.fromString(ok(send("POST", "/api/v1/projects", body), 201).get("id").asString());
  }

  private static UUID proposal(MemoryService memory, UUID project, String title) {
    return memory
        .agentWrite(new NoteContent(MemoryCategory.DECISION, project, title, "Proposed."), null)
        .info()
        .id();
  }

  private Response send(String method, String path, String body) throws IOException {
    RawHttp request = server.call(method, path);
    if (body != null) {
      request.json(body);
    }
    return request.send();
  }

  private static String note(String category, UUID project, String title) {
    String projectId = project == null ? "" : ",\"projectId\":\"" + project + "\"";
    return "{\"category\":\"%s\"%s,\"title\":%s,\"body\":\"Body of the note.\"}"
        .formatted(category, projectId, JSON.writeValueAsString(title));
  }

  private static String change(String body, String baseHash) {
    return "{\"body\":%s,\"baseHash\":\"%s\"}".formatted(JSON.writeValueAsString(body), baseHash);
  }

  private static String vault(Path path, String includedFolders) {
    String folders =
        includedFolders.isEmpty() ? "" : ",\"includedFolders\":[" + includedFolders + "]";
    return "{\"path\":" + JSON.writeValueAsString(path.toString()) + folders + "}";
  }
}
