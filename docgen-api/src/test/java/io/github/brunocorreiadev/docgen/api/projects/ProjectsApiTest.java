package io.github.brunocorreiadev.docgen.api.projects;

import static io.github.brunocorreiadev.docgen.api.TestServer.invalidField;
import static io.github.brunocorreiadev.docgen.api.TestServer.ok;
import static io.github.brunocorreiadev.docgen.api.TestServer.problem;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.brunocorreiadev.docgen.api.RawHttp.Response;
import io.github.brunocorreiadev.docgen.api.TestServer;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskService;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * The {@code Projects} resources against a real server: shapes, codes and the Core's refusals as
 * the contract names them. A fresh data directory per test keeps the lists predictable.
 */
class ProjectsApiTest {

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
  void registersAProjectWithItsLocationAndTheDirectoryNameByDefault() throws IOException {
    Path repository = directory("my-service");

    Response created = register(repository, null);

    JsonNode project = ok(created, 201);
    String id = project.get("id").asString();
    assertThat(UUID.fromString(id).toString()).isEqualTo(id);
    assertThat(created.header("Location")).hasValue("/api/v1/projects/" + id);
    assertThat(project.get("name").asString()).isEqualTo("my-service");
    assertThat(project.get("repositoryPath").asString())
        .isEqualTo(repository.toRealPath().toString());
    assertThat(project.get("repositoryWriteAllowed").asBoolean()).isFalse();
    assertThat(Instant.parse(project.get("createdAt").asString()))
        .isEqualTo(Instant.parse(project.get("updatedAt").asString()));
    assertThat(ok(server.call("GET", "/api/v1/projects/" + id).send(), 200)).isEqualTo(project);
  }

  @Test
  void registeringTheSameRepositoryTwiceIsAConflict() throws IOException {
    Path repository = directory("app");
    register(repository, "first");

    problem(register(repository, "second"), 409, "PROJECT_EXISTS");
  }

  @Test
  void aBadPathOrNameNamesTheField() throws IOException {
    assertThat(invalidField(register(temp.resolve("missing"), null))).isEqualTo("path");
    assertThat(invalidField(send("POST", "/api/v1/projects", "{\"path\":\"relative/dir\"}")))
        .isEqualTo("path");
    assertThat(invalidField(send("POST", "/api/v1/projects", "{}"))).isEqualTo("path");
    assertThat(invalidField(register(directory("a"), ""))).isEqualTo("name");
    assertThat(invalidField(register(directory("b"), "x".repeat(101)))).isEqualTo("name");
    // Within the contract's length but refused by the Core: still reported on the field.
    assertThat(invalidField(register(directory("c"), "bad\nname"))).isEqualTo("name");
  }

  @Test
  void anUnknownFieldOrAWrongTypeIsRefused() throws IOException {
    String path = json(directory("app").toString());

    problem(
        send("POST", "/api/v1/projects", "{\"path\":" + path + ",\"owner\":\"x\"}"),
        400,
        "VALIDATION_FAILED");
    problem(send("POST", "/api/v1/projects", "{\"path\":42}"), 400, "VALIDATION_FAILED");
    problem(send("POST", "/api/v1/projects", "[]"), 400, "VALIDATION_FAILED");
  }

  @Test
  void listsByNameWithCursorsAndFilters() throws IOException {
    for (String name : List.of("beta", "Alpha", "delta", "alpha", "Gamma")) {
      register(directory(name.toLowerCase() + "-" + UUID.randomUUID()), name);
    }

    assertThat(names("/api/v1/projects?limit=2"))
        .containsExactly("Alpha", "alpha", "beta", "delta", "Gamma");
    assertThat(names("/api/v1/projects?limit=2&order=desc"))
        .containsExactly("Gamma", "delta", "beta", "alpha", "Alpha");
    assertThat(names("/api/v1/projects?q=ALPH")).containsExactly("Alpha", "alpha");
    assertThat(names("/api/v1/projects?sort=createdAt&limit=1"))
        .containsExactly("beta", "Alpha", "delta", "alpha", "Gamma");

    JsonNode firstPage = ok(server.call("GET", "/api/v1/projects?limit=2").send(), 200);
    assertThat(firstPage.get("items")).hasSize(2);
    assertThat(firstPage.get("nextCursor").isString()).isTrue();
    JsonNode everything = ok(server.call("GET", "/api/v1/projects").send(), 200);
    assertThat(everything.get("nextCursor").isNull()).as("null on the last page").isTrue();
  }

  @Test
  void refusesBadListParametersByName() throws IOException {
    assertThat(invalidField(get("/api/v1/projects?limit=0"))).isEqualTo("limit");
    assertThat(invalidField(get("/api/v1/projects?limit=101"))).isEqualTo("limit");
    assertThat(invalidField(get("/api/v1/projects?limit=ten"))).isEqualTo("limit");
    assertThat(invalidField(get("/api/v1/projects?sort=owner"))).isEqualTo("sort");
    assertThat(invalidField(get("/api/v1/projects?order=up"))).isEqualTo("order");
    assertThat(invalidField(get("/api/v1/projects?q=" + "x".repeat(101)))).isEqualTo("q");
    assertThat(invalidField(get("/api/v1/projects?cursor=" + "x".repeat(1025))))
        .isEqualTo("cursor");
    // A cursor of another order is the Core's refusal: 400, not a wrong page.
    register(directory("one"), "one");
    register(directory("two"), "two");
    String byName = ok(get("/api/v1/projects?limit=1"), 200).get("nextCursor").asString();
    problem(get("/api/v1/projects?sort=createdAt&cursor=" + byName), 400, "VALIDATION_FAILED");
  }

  @Test
  void patchChangesOnlyTheFieldsSent() throws IOException {
    String id = id(register(directory("app"), "app"));

    JsonNode writable =
        ok(send("PATCH", "/api/v1/projects/" + id, "{\"repositoryWriteAllowed\":true}"), 200);
    JsonNode renamed =
        ok(send("PATCH", "/api/v1/projects/" + id, "{\"name\":\"Application\"}"), 200);

    assertThat(writable.get("name").asString()).isEqualTo("app");
    assertThat(writable.get("repositoryWriteAllowed").asBoolean()).isTrue();
    assertThat(renamed.get("name").asString()).isEqualTo("Application");
    assertThat(renamed.get("repositoryWriteAllowed").asBoolean()).isTrue();
    assertThat(Instant.parse(renamed.get("updatedAt").asString()))
        .isAfter(Instant.parse(renamed.get("createdAt").asString()));
  }

  @Test
  void patchNeedsAtLeastOneKnownFieldAndAValidName() throws IOException {
    String id = id(register(directory("app"), "app"));
    String target = "/api/v1/projects/" + id;

    JsonNode empty = problem(send("PATCH", target, "{}"), 400, "VALIDATION_FAILED");
    assertThat(empty.get("detail").asString()).contains("at least one field");
    problem(send("PATCH", target, "{\"name\":null}"), 400, "VALIDATION_FAILED");
    problem(send("PATCH", target, "{\"repositoryPath\":\"/tmp\"}"), 400, "VALIDATION_FAILED");
    assertThat(invalidField(send("PATCH", target, "{\"name\":\"\"}"))).isEqualTo("name");
    problem(
        send("PATCH", target, "{\"repositoryWriteAllowed\":\"yes\"}"), 400, "VALIDATION_FAILED");
    problem(
        send("PATCH", "/api/v1/projects/" + UUID.randomUUID(), "{\"name\":\"x\"}"),
        404,
        "NOT_FOUND");
  }

  @Test
  void removingAProjectWithATaskInProgressIsAConflictUntilTheTaskIsCancelled() throws IOException {
    String id = id(register(directory("app"), "app"));
    TaskService tasks = server.bean(TaskService.class);
    UUID task = tasks.create(UUID.fromString(id), "Add a health check").id();

    problem(server.call("DELETE", "/api/v1/projects/" + id).send(), 409, "TASK_ACTIVE");
    tasks.cancel(task);
    Response removed = server.call("DELETE", "/api/v1/projects/" + id).send();

    assertThat(removed.status()).isEqualTo(204);
    assertThat(removed.body()).isEmpty();
    problem(get("/api/v1/projects/" + id), 404, "NOT_FOUND");
    problem(server.call("DELETE", "/api/v1/projects/" + id).send(), 404, "NOT_FOUND");
  }

  @Test
  void anUnknownOrMalformedProjectIdIsRefused() throws IOException {
    problem(get("/api/v1/projects/" + UUID.randomUUID()), 404, "NOT_FOUND");
    assertThat(invalidField(get("/api/v1/projects/not-a-uuid"))).isEqualTo("projectId");
    problem(get("/api/v1/projects/" + UUID.randomUUID() + "/inspection"), 404, "NOT_FOUND");
  }

  @Test
  void inspectionSummarisesTheRepositoryAndReportsOneThatIsGone() throws IOException {
    Path repository = directory("app");
    Files.writeString(repository.resolve("App.java"), "class App {}\n");
    Files.writeString(repository.resolve("README.md"), "# app\n");
    Files.writeString(repository.resolve(".env"), "SECRET=1\n");
    String id = id(register(repository, "app"));

    JsonNode inspection = ok(get("/api/v1/projects/" + id + "/inspection"), 200);

    assertThat(inspection.get("projectId").asString()).isEqualTo(id);
    assertThat(inspection.get("repositoryStatus").asString()).isEqualTo("AVAILABLE");
    assertThat(inspection.get("includedFiles").asInt()).isEqualTo(2);
    assertThat(inspection.get("excluded").get("byReason").get("SENSITIVE_FILE").asInt())
        .isEqualTo(1);
    assertThat(inspection.get("extensions")).hasSize(2);

    for (Path file :
        List.of("App.java", "README.md", ".env").stream().map(repository::resolve).toList()) {
      Files.delete(file);
    }
    Files.delete(repository);
    JsonNode gone = ok(get("/api/v1/projects/" + id + "/inspection"), 200);
    assertThat(gone.get("repositoryStatus").asString()).isEqualTo("MISSING");
    assertThat(gone.get("includedFiles").asInt()).isZero();
  }

  // ---- Helpers ----

  private Path directory(String name) throws IOException {
    return Files.createDirectories(temp.resolve("repos").resolve(name));
  }

  private Response register(Path path, String name) throws IOException {
    ObjectNode body = JsonNodeFactory.instance.objectNode().put("path", path.toString());
    if (name != null) {
      body.put("name", name);
    }
    return send("POST", "/api/v1/projects", body.toString());
  }

  private Response send(String method, String target, String json) throws IOException {
    return server.call(method, target).json(json).send();
  }

  private Response get(String target) throws IOException {
    return server.call("GET", target).send();
  }

  private static String id(Response created) {
    return ok(created, 201).get("id").asString();
  }

  private static String json(String text) {
    return JsonNodeFactory.instance.stringNode(text).toString();
  }

  /** Names of every project the first request reaches, following {@code nextCursor}. */
  private List<String> names(String firstPage) throws IOException {
    List<String> names = new ArrayList<>();
    String target = firstPage;
    while (true) {
      JsonNode page = ok(get(target), 200);
      page.get("items").forEach(p -> names.add(p.get("name").asString()));
      if (page.get("nextCursor").isNull()) {
        return names;
      }
      target =
          firstPage
              + (firstPage.contains("?") ? "&" : "?")
              + "cursor="
              + page.get("nextCursor").asString();
    }
  }
}
