package io.github.brunocorreiadev.docgen.api.knowledge;

import static io.github.brunocorreiadev.docgen.api.TestServer.invalidField;
import static io.github.brunocorreiadev.docgen.api.TestServer.ok;
import static io.github.brunocorreiadev.docgen.api.TestServer.problem;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.brunocorreiadev.docgen.api.RawHttp.Response;
import io.github.brunocorreiadev.docgen.api.TestServer;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectService;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;

/** The {@code Architecture} resources against a real server and a real repository (B6). */
class KnowledgeApiTest {

  @TempDir Path temp;

  private TestServer server;
  private Path repo;
  private UUID project;

  @BeforeEach
  void start() throws IOException {
    server = TestServer.start(temp.resolve("data"));
    repo = Files.createDirectories(temp.resolve("shop"));
    write("pom.xml", pom("shop", "<modules><module>core</module><module>api</module></modules>"));
    write("core/pom.xml", pom("core", dependency("com.fasterxml", "jackson", "2.0")));
    write("api/pom.xml", pom("api", dependency("com.example", "core", "1.0")));
    write("api/src/PathPolicy.java", "class PathPolicy {\n  void refuse() {}\n}\n");
    write("README.md", "# Shop\n");
    write(".env", "API_TOKEN=zebracorn");
    project = server.bean(ProjectService.class).create("shop", repo.toString()).id();
  }

  @AfterEach
  void stop() {
    server.close();
  }

  private void write(String path, String content) throws IOException {
    Path file = repo.resolve(path);
    Files.createDirectories(file.getParent());
    Files.writeString(file, content);
  }

  private static String pom(String artifact, String content) {
    return "<project><groupId>com.example</groupId><artifactId>"
        + artifact
        + "</artifactId><version>1.0</version>"
        + content
        + "</project>";
  }

  private static String dependency(String group, String artifact, String version) {
    return "<dependencies><dependency><groupId>"
        + group
        + "</groupId><artifactId>"
        + artifact
        + "</artifactId><version>"
        + version
        + "</version></dependency></dependencies>";
  }

  private Response get(String path) throws IOException {
    return server.call("GET", "/api/v1/projects/" + project + path).send();
  }

  @Test
  void theArchitectureLinksTheModules() throws IOException {
    JsonNode architecture = ok(get("/architecture"), 200);

    assertThat(architecture.get("projectId").asString()).isEqualTo(project.toString());
    assertThat(architecture.get("stale").asBoolean()).isFalse();
    assertThat(architecture.get("files").asInt()).as("without .env").isEqualTo(5);
    assertThat(architecture.get("analysis").isNull()).isTrue();
    JsonNode api = architecture.get("modules").get(0);
    assertThat(api.get("manifest").asString()).isEqualTo("api/pom.xml");
    assertThat(api.get("name").asString()).isEqualTo("com.example:api");
    assertThat(api.get("parent").asString()).isEqualTo("pom.xml");
    assertThat(api.get("internalDependencies").get(0).asString()).isEqualTo("core/pom.xml");
    assertThat(api.get("externalDependencies").asInt()).isZero();
    assertThat(architecture.at("/documentation/0/title").asString()).isEqualTo("Shop");

    // Nothing changed: the same map, with the date it was computed.
    assertThat(ok(get("/architecture"), 200)).isEqualTo(architecture);
    assertThat(ok(get("/architecture?refresh=true"), 200).get("generatedAt"))
        .isNotEqualTo(architecture.get("generatedAt"));
    assertThat(invalidField(get("/architecture?refresh=maybe"))).isEqualTo("refresh");
  }

  @Test
  void theLatestAnalysisExplainsTheMap() throws IOException {
    UUID analysis = StoredAnalysis.insert(server, project, "An online shop.");

    JsonNode summary = ok(get("/architecture"), 200).get("analysis");

    assertThat(summary.get("id").asString()).isEqualTo(analysis.toString());
    assertThat(summary.get("model").asString()).isEqualTo("fake-model");
    assertThat(summary.get("summary").asString()).isEqualTo("An online shop.");
    assertThat(summary.at("/components/0/paths/0").asString()).isEqualTo("core");
  }

  @Test
  void theDependenciesAreListedByModule() throws IOException {
    JsonNode all = ok(get("/architecture/dependencies"), 200).get("dependencies");
    assertThat(all).hasSize(2);
    assertThat(all.get(0).get("target").asString()).isEqualTo("core/pom.xml");
    assertThat(all.get(1).get("name").asString()).isEqualTo("com.fasterxml:jackson");
    assertThat(all.get(1).get("target").isNull()).isTrue();

    JsonNode core = ok(get("/architecture/dependencies?module=core/pom.xml"), 200);
    assertThat(core.get("dependencies")).hasSize(1);
    assertThat(ok(get("/architecture/dependencies?module=pom.xml"), 200).get("dependencies"))
        .isEmpty();
    JsonNode missing = problem(get("/architecture/dependencies?module=nope.xml"), 404, "NOT_FOUND");
    assertThat(missing.get("detail").asString()).isEqualTo("No such module.");
    assertThat(invalidField(get("/architecture/dependencies?module="))).isEqualTo("module");
  }

  @Test
  void aRepositoryThatIsAwayGivesTheLastMapOrAConflict() throws IOException {
    Path away = temp.resolve("away");
    Files.move(repo, away);
    problem(get("/architecture"), 409, "REPOSITORY_UNAVAILABLE");
    problem(get("/snippets?q=policy"), 409, "REPOSITORY_UNAVAILABLE");

    Files.move(away, repo);
    ok(get("/architecture"), 200);
    Files.move(repo, away);
    JsonNode stale = ok(get("/architecture"), 200);
    assertThat(stale.get("stale").asBoolean()).isTrue();
    assertThat(stale.get("modules")).hasSize(3);
    assertThat(ok(get("/architecture/dependencies"), 200).get("stale").asBoolean()).isTrue();
  }

  @Test
  void snippetsAnswerASearch() throws IOException {
    JsonNode found = ok(get("/snippets?q=path%20policy"), 200);

    assertThat(found.get("terms")).hasSize(2);
    JsonNode snippet = found.get("snippets").get(0);
    assertThat(snippet.get("path").asString()).isEqualTo("api/src/PathPolicy.java");
    assertThat(snippet.get("startLine").asInt()).isOne();
    assertThat(snippet.get("label").asString()).isEqualTo("class PathPolicy");
    assertThat(snippet.get("text").asString()).contains("void refuse()");
    assertThat(found.get("tokens").asInt()).isGreaterThanOrEqualTo(snippet.get("tokens").asInt());
    assertThat(ok(get("/snippets?q=zebracorn"), 200).get("snippets")).as(".env").isEmpty();
  }

  @Test
  void badSearchesNameTheParameter() throws IOException {
    assertThat(invalidField(get("/snippets"))).isEqualTo("q");
    assertThat(invalidField(get("/snippets?q=%20"))).isEqualTo("q");
    assertThat(invalidField(get("/snippets?q=" + "x".repeat(1001)))).isEqualTo("q");
    assertThat(invalidField(get("/snippets?q=a&limit=51"))).isEqualTo("limit");
    assertThat(invalidField(get("/snippets?q=a&maxTokens=99"))).isEqualTo("maxTokens");
    assertThat(problem(get("/snippets?q=..."), 400, "VALIDATION_FAILED").get("detail").asString())
        .isEqualTo("Invalid input: the text has no word to look for.");
  }

  @Test
  void anUnknownProjectIsNotFound() throws IOException {
    String unknown = "/api/v1/projects/" + UUID.randomUUID();
    problem(server.call("GET", unknown + "/architecture").send(), 404, "NOT_FOUND");
    problem(server.call("GET", unknown + "/architecture/dependencies").send(), 404, "NOT_FOUND");
    problem(server.call("GET", unknown + "/snippets?q=a").send(), 404, "NOT_FOUND");
  }
}
