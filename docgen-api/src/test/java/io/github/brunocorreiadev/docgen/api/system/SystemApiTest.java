package io.github.brunocorreiadev.docgen.api.system;

import static io.github.brunocorreiadev.docgen.api.TestServer.ok;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.brunocorreiadev.docgen.api.TestServer;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskService;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectService;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;

class SystemApiTest {

  @TempDir static Path temp;

  private static TestServer server;

  @BeforeAll
  static void start() throws IOException {
    server = TestServer.start(temp.resolve("data"));
  }

  @AfterAll
  static void stop() {
    server.close();
  }

  @Test
  void versionNamesTheBuildTheContractAndTheEngineContract() throws IOException {
    JsonNode version = ok(server.call("GET", "/api/v1/system/version").send(), 200);

    // The build's version is filtered in by Maven; "unknown" would mean the resource is missing.
    assertThat(version.get("application").asString()).matches("\\d+\\.\\d+\\.\\d+.*");
    assertThat(version.get("apiContract").asString()).isEqualTo(ApiVersion.CONTRACT);
    assertThat(version.get("engineContract").asString()).isEqualTo("1");
  }

  @Test
  void statusReportsEveryComponentAndTheCounters() throws IOException {
    Path repository = Files.createDirectories(temp.resolve("repo"));
    var project = server.bean(ProjectService.class).create("app", repository.toString());
    server.bean(TaskService.class).create(project.id(), "Add a health check");

    JsonNode status = ok(server.call("GET", "/api/v1/system/status").send(), 200);

    List<String> names = new ArrayList<>();
    status.get("components").forEach(c -> names.add(c.get("name").asString()));
    assertThat(names)
        .containsExactlyInAnyOrder("database", "keyVault", "engine", "modelProvider", "memory");
    status
        .get("components")
        .forEach(c -> {
          assertThat(c.get("state").asString()).isIn("UP", "DOWN", "DEGRADED", "DISABLED");
          assertThat(c.has("detail")).as("detail is always written, null when empty").isTrue();
        });
    assertThat(status.get("overall").asString()).isIn("UP", "DEGRADED", "DOWN");
    assertThat(status.get("projects").asLong()).isEqualTo(1);
    assertThat(status.get("activeTasks").asLong()).isEqualTo(1);
    assertThat(Instant.parse(status.get("checkedAt").asString())).isNotNull();
  }
}
