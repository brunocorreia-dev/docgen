package io.github.brunocorreiadev.docgen.api.analyses;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.brunocorreiadev.docgen.api.RawHttp.Response;
import io.github.brunocorreiadev.docgen.api.TestServer;
import io.github.brunocorreiadev.docgen.api.knowledge.StoredAnalysis;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectService;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;

/** Analyses over HTTP. There is no engine here: the Core and the CLI tests run real ones. */
@Timeout(60)
class AnalysesApiTest {

  private static final String MODEL = "{\"model\":\"qwen3:8b\"}";

  @TempDir static Path data;
  @TempDir Path workspace;
  private static TestServer server;

  @BeforeAll
  static void start() throws IOException {
    server = TestServer.start(data);
  }

  @AfterAll
  static void stop() {
    server.close();
  }

  private String analyses() throws IOException {
    Path repository = Files.createDirectories(workspace.resolve("shop"));
    Files.writeString(repository.resolve("README.md"), "# Shop\n");
    UUID project =
        server
            .bean(ProjectService.class)
            .create("Shop " + UUID.randomUUID(), repository.toString())
            .id();
    return "/api/v1/projects/" + project + "/analyses";
  }

  private static Response post(String path, String body) throws IOException {
    return server.call("POST", path).json(body).send();
  }

  /** An analysis just asked for: its URL. */
  private static String asked(String analyses) throws IOException {
    Response response = post(analyses, MODEL);
    JsonNode analysis = TestServer.ok(response, 201);
    assertThat(response.header("Location"))
        .contains(analyses + "/" + analysis.get("id").asString());
    return response.header("Location").orElseThrow();
  }

  private static JsonNode read(String path) throws IOException {
    return TestServer.ok(server.call("GET", path).send(), 200);
  }

  private static JsonNode ended(String path) throws Exception {
    while (true) {
      JsonNode now = read(path);
      if (!now.get("finishedAt").isNull()) {
        return now;
      }
      Thread.sleep(50);
    }
  }

  @Test
  void whatTheEngineCannotDoIsInTheAnalysisAndNotInTheAnswer() throws Exception {
    String analyses = analyses();

    JsonNode over = ended(asked(analyses));
    assertThat(over.get("state").asString()).isEqualTo("FAILED");
    assertThat(over.at("/failure/code").asString()).isEqualTo("ENGINE_UNAVAILABLE");
    assertThat(over.get("report").isNull()).isTrue();
  }

  @Test
  void aSecondAnalysisIsRefusedUntilTheFirstIsCancelled() throws Exception {
    String analyses = analyses();
    String first;
    try (BusyLane busy = new BusyLane(server)) {
      first = asked(analyses);
      TestServer.problem(post(analyses, MODEL), 409, "INVALID_STATE");
      TestServer.ok(server.call("POST", first + "/cancel").send(), 202);
    }
    assertThat(ended(first).get("state").asString()).isEqualTo("CANCELLED");
    TestServer.problem(server.call("POST", first + "/cancel").send(), 409, "INVALID_STATE");
  }

  @Test
  void theReportIsReadByIdAndLeftOutOfTheList() throws Exception {
    String analyses = analyses();
    UUID project = UUID.fromString(analyses.split("/")[4]);
    StoredAnalysis.insert(server, project, "An online shop.");

    JsonNode listed = read(analyses).get(0);
    JsonNode one = read(analyses + "/" + listed.get("id").asString());

    assertThat(listed.get("report").isNull()).isTrue();
    assertThat(one.at("/report/narrative/summary").asString()).isEqualTo("An online shop.");
    assertThat(one.at("/report/context/excluded/0/reason").asString()).isEqualTo("SENSITIVE_FILE");
  }

  @Test
  void withoutAModelThereIsNothingToAsk() throws Exception {
    String analyses = analyses();
    TestServer.problem(post(analyses, "{}"), 409, "MODEL_NOT_CHOSEN");
    assertThat(TestServer.invalidField(post(analyses, "{\"model\":\"bad name;rm\"}")))
        .isEqualTo("model");
  }
}
