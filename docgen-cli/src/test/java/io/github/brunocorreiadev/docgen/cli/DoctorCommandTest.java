package io.github.brunocorreiadev.docgen.cli;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import io.github.brunocorreiadev.docgen.backend.settings.Settings;
import io.github.brunocorreiadev.docgen.backend.settings.SettingsService;
import io.github.brunocorreiadev.docgen.cli.CliRunner.Result;
import io.github.brunocorreiadev.docgen.cli.core.InProcessCore;
import io.github.brunocorreiadev.docgen.cli.core.ServerCore;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Timeout(120)
class DoctorCommandTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();

  @TempDir Path workingDirectory;

  @AfterEach
  void forgetTheEngine() {
    TestEngine.forget();
  }

  private Path data() {
    return workingDirectory.resolve("data");
  }

  private CliRunner cli() {
    return new CliRunner(workingDirectory)
        .core(InProcessCore::open)
        .env(CliContext.DATA_DIR_ENV, data().toString());
  }

  /** Runs {@code docgen init}, so that there is something to examine. */
  private void setUp() {
    assertThat(cli().run("init", "-o", "json").exitCode()).isZero();
  }

  private Result doctor(String... options) {
    return cli()
        .run(Stream.concat(Stream.of("doctor"), Arrays.stream(options)).toArray(String[]::new));
  }

  private static JsonNode check(JsonNode report, String id) {
    for (JsonNode check : report.get("checks")) {
      if (check.get("id").asString().equals(id)) {
        return check;
      }
    }
    throw new AssertionError("no check " + id + " in " + report);
  }

  private static String state(JsonNode report, String id) {
    return check(report, id).get("state").asString();
  }

  private static JsonNode capability(JsonNode report, String id) {
    for (JsonNode capability : report.get("capabilities")) {
      if (capability.get("id").asString().equals(id)) {
        return capability;
      }
    }
    throw new AssertionError("no capability " + id + " in " + report);
  }

  @Test
  void beforeInitItSaysWhatToRunAndSetsNothingUp() {
    // The default runner fails the test if the Core is opened.
    CliRunner cli = new CliRunner(workingDirectory).env(CliContext.DATA_DIR_ENV, data().toString());

    Result result = cli.run("doctor", "-o", "json");

    assertThat(result.exitCode()).isZero();
    JsonNode report = JSON.readTree(result.out());
    assertThat(report.get("overall").asString()).isEqualTo("WARNING");
    assertThat(state(report, "dataDirectory")).isEqualTo("WARNING");
    assertThat(state(report, "core")).isEqualTo("UNKNOWN");
    assertThat(state(report, "database")).isEqualTo("UNKNOWN");
    assertThat(capability(report, "projects").get("state").asString()).isEqualTo("UNKNOWN");
    assertThat(report.get("nextAction").asString()).contains("docgen init --guided");
    assertThat(data()).doesNotExist();
  }

  @Test
  void aFolderWithoutDocGenDataIsLeftAsItIs() throws Exception {
    Files.createDirectories(data());

    JsonNode report = JSON.readTree(doctor("-o", "json").out());

    assertThat(state(report, "dataDirectory")).isEqualTo("WARNING");
    assertThat(report.get("nextAction").asString()).contains("docgen init --guided");
    assertThat(data()).isEmptyDirectory();
  }

  @Test
  void whatCannotBeADataDirectoryIsAnError() throws Exception {
    Files.writeString(data(), "a file");

    Result result = doctor("-o", "json");

    assertThat(result.exitCode()).isEqualTo(ExitCodes.UNAVAILABLE);
    JsonNode report = JSON.readTree(result.out());
    assertThat(report.get("overall").asString()).isEqualTo("ERROR");
    assertThat(report.get("nextAction").asString()).contains("--data-dir");
    assertThat(capability(report, "projects").get("state").asString()).isEqualTo("UNAVAILABLE");
    assertThat(data()).hasContent("a file");

    Result below =
        cli().run("doctor", "-o", "json", "--data-dir", data().resolve("below").toString());
    assertThat(below.exitCode()).isEqualTo(ExitCodes.UNAVAILABLE);
  }

  @Test
  void withoutAnEngineWhatNeedsNoAiIsAvailable() {
    setUp();

    Result result = doctor("-o", "json");

    assertThat(result.exitCode()).isZero();
    JsonNode report = JSON.readTree(result.out());
    assertThat(report.propertyNames())
        .containsExactly(
            "generatedAt",
            "overall",
            "versions",
            "machine",
            "checks",
            "capabilities",
            "models",
            "projects",
            "nextAction");
    assertThat(report.get("overall").asString()).isEqualTo("WARNING");
    assertThat(state(report, "dataDirectory")).isEqualTo("OK");
    assertThat(state(report, "core")).isEqualTo("OK");
    assertThat(state(report, "instance")).isEqualTo("OK");
    assertThat(state(report, "database")).isEqualTo("OK");
    assertThat(state(report, "memory")).isEqualTo("OK");
    assertThat(state(report, "engine")).isEqualTo("WARNING");
    assertThat(state(report, "ollama")).isEqualTo("UNKNOWN");
    assertThat(report.get("models").isNull()).isTrue();
    assertThat(report.get("projects").asLong()).isZero();
    for (String local : new String[] {"projects", "architecture", "memory", "server"}) {
      assertThat(capability(report, local).get("state").asString()).isEqualTo("AVAILABLE");
    }
    assertThat(capability(report, "analysis").get("state").asString()).isEqualTo("UNAVAILABLE");
    assertThat(capability(report, "analysis").get("reason").asString())
        .isEqualTo("Needs the Python engine.");
  }

  @Test
  void withAModelTheAiIsAvailableAndNoModelWasRun() throws Exception {
    setUp();
    try (FakeOllama ollama = FakeOllama.with("llama3.1:8b", "qwen3:4b")) {
      TestEngine.use(ollama.url());

      JsonNode report = JSON.readTree(doctor("-o", "json").out());

      assertThat(state(report, "engine")).isEqualTo("OK");
      assertThat(state(report, "ollama")).isEqualTo("OK");
      assertThat(check(report, "ollama").get("detail").asString()).contains(FakeOllama.VERSION);
      assertThat(state(report, "models")).isEqualTo("OK");
      assertThat(report.get("models").findValuesAsString("name"))
          .containsExactly("llama3.1:8b", "qwen3:4b");
      assertThat(state(report, "defaultModel")).isEqualTo("OK");
      assertThat(report.at("/versions/engine").asString())
          .isEqualTo(report.at("/versions/docgen").asString());
      assertThat(capability(report, "analysis").get("state").asString()).isEqualTo("AVAILABLE");
      assertThat(capability(report, "agents").get("reason").asString())
          .contains("Experimental", "copy of your project");
      assertThat(ollama.requests()).isNotEmpty().containsOnly("GET /api/version", "GET /api/tags");
    }
  }

  @Test
  void withOllamaOffItSaysHowToGoOn() throws Exception {
    setUp();
    TestEngine.use(FakeOllama.off());

    Result result = doctor("-o", "json");

    assertThat(result.exitCode()).isZero();
    JsonNode report = JSON.readTree(result.out());
    assertThat(state(report, "engine")).isEqualTo("OK");
    assertThat(state(report, "ollama")).isEqualTo("WARNING");
    assertThat(check(report, "ollama").get("action").asString()).contains("Ollama");
    assertThat(state(report, "models")).isEqualTo("UNKNOWN");
    assertThat(capability(report, "projects").get("state").asString()).isEqualTo("AVAILABLE");
    assertThat(capability(report, "agents").get("state").asString()).isEqualTo("UNAVAILABLE");
    assertThat(capability(report, "agents").get("reason").asString())
        .isEqualTo("Needs Ollama running.");
  }

  @Test
  void withoutAnyModelItSaysWhoDownloadsOne() throws Exception {
    setUp();
    try (FakeOllama ollama = FakeOllama.with()) {
      TestEngine.use(ollama.url());

      JsonNode report = JSON.readTree(doctor("-o", "json").out());

      assertThat(state(report, "ollama")).isEqualTo("OK");
      assertThat(state(report, "models")).isEqualTo("WARNING");
      assertThat(check(report, "models").get("action").asString())
          .contains("ollama pull", "downloads none by itself");
      assertThat(report.get("models").isEmpty()).isTrue();
      assertThat(capability(report, "analysis").get("state").asString()).isEqualTo("UNAVAILABLE");
      assertThat(ollama.requests()).containsOnly("GET /api/version", "GET /api/tags");
    }
  }

  @Test
  void aDefaultModelThatIsGoneIsNoticed() throws Exception {
    try (InProcessCore core = InProcessCore.open(data())) {
      core.service(SettingsService.class).set(Settings.AI_MODEL, "mistral");
    }
    try (FakeOllama without = FakeOllama.with("llama3.1:8b")) {
      TestEngine.use(without.url());
      JsonNode report = JSON.readTree(doctor("-o", "json").out());
      assertThat(state(report, "defaultModel")).isEqualTo("WARNING");
      assertThat(check(report, "defaultModel").get("detail").asString()).contains("mistral");
    }
    // Ollama lists a model without a tag as 'latest'.
    try (FakeOllama with = FakeOllama.with("mistral:latest")) {
      TestEngine.use(with.url());
      JsonNode report = JSON.readTree(doctor("-o", "json").out());
      assertThat(state(report, "defaultModel")).isEqualTo("OK");
    }
  }

  @Test
  void whileTheDesktopApplicationIsOpenItReportsWhatItCan() {
    try (InProcessCore desktop = InProcessCore.open(data())) {
      Result result = doctor("-o", "json");

      assertThat(result.exitCode()).as(result.err()).isZero();
      JsonNode report = JSON.readTree(result.out());
      assertThat(state(report, "instance")).isEqualTo("WARNING");
      assertThat(state(report, "database")).isEqualTo("UNKNOWN");
      assertThat(state(report, "processor")).isEqualTo("OK");
      assertThat(report.get("nextAction").asString()).contains("Close the DocGen desktop app");
      assertThat(capability(report, "projects").get("state").asString()).isEqualTo("UNKNOWN");
    }
  }

  @Test
  void aRunningServerAnswersForItsOwnCore() {
    try (ServerCore server = ServerCore.start(data(), 0)) {
      Result result = doctor("-o", "json");

      assertThat(result.exitCode()).as(result.err()).isZero();
      JsonNode report = JSON.readTree(result.out());
      assertThat(state(report, "server")).isEqualTo("OK");
      assertThat(check(report, "server").get("detail").asString())
          .contains("http://127.0.0.1:", "contract");
      assertThat(state(report, "instance")).isEqualTo("OK");
      assertThat(state(report, "database")).isEqualTo("OK");
      assertThat(state(report, "models")).isEqualTo("UNKNOWN");
      assertThat(result.out()).doesNotContain(server.toString());
    }
  }

  @Test
  void aDatabaseThatDoesNotOpenIsAnErrorAndStays() throws Exception {
    setUp();
    Path database = data().resolve("database").resolve("docgen.mv.db");
    byte[] damaged = "this is not a database".repeat(1000).getBytes();
    Files.write(database, damaged);

    Result result = doctor("-o", "json");

    assertThat(result.exitCode()).isEqualTo(ExitCodes.UNAVAILABLE);
    JsonNode report = JSON.readTree(result.out());
    assertThat(report.get("overall").asString()).isEqualTo("ERROR");
    assertThat(state(report, "core")).isEqualTo("ERROR");
    // Without a copy to go back to, no command that needs one is suggested.
    assertThat(check(report, "core").get("action").asString())
        .isNotBlank()
        .doesNotContain("backup");
    assertThat(state(report, "processor")).isEqualTo("OK");
    assertThat(capability(report, "projects").get("state").asString()).isEqualTo("UNAVAILABLE");
    assertThat(database).hasBinaryContent(damaged);
  }

  /** A folder that is there and refuses, and one that cannot even be made. */
  @Test
  @DisabledOnOs(OS.WINDOWS)
  void aFolderThatCannotBeWrittenIsAnErrorAndNothingIsOpened() throws Exception {
    Path closed = Files.createDirectory(workingDirectory.resolve("closed"));
    Files.setPosixFilePermissions(closed, PosixFilePermissions.fromString("r-x------"));
    assumeFalse(Files.isWritable(closed), "root writes everywhere");

    for (Path data : List.of(closed, closed.resolve("data"))) {
      // Without a Core: opening one fails the test.
      Result result =
          new CliRunner(workingDirectory)
              .env(CliContext.DATA_DIR_ENV, data.toString())
              .run("doctor", "-o", "json");

      assertThat(result.exitCode()).as(result.err()).isEqualTo(ExitCodes.UNAVAILABLE);
      JsonNode found = check(JSON.readTree(result.out()), "dataDirectory");
      assertThat(found.get("state").asString()).isEqualTo("ERROR");
      assertThat(found.get("action").asString()).contains("--data-dir");
    }
  }

  /** One cause, one line: a new user is told what to run, not the same thing twelve times. */
  @Test
  void beforeInitTheTextIsShort() {
    CliRunner cli = new CliRunner(workingDirectory).env(CliContext.DATA_DIR_ENV, data().toString());

    Result result = cli.run("doctor");

    assertThat(result.exitCode()).isZero();
    assertThat(result.out())
        .contains("Core, Instance, Local server, Database, Key vault")
        .contains("Result: WARNING. DocGen was not set up here yet.")
        .contains("Next action: Run 'docgen init --guided' to set DocGen up.");
    assertThat(result.out().lines().filter(line -> line.startsWith("Not checked:"))).hasSize(1);
  }

  @Test
  void inTextItEndsWithTheNextAction() {
    setUp();

    Result brief = doctor("--no-color");
    Result verbose = doctor("--no-color", "--verbose");

    assertThat(brief.exitCode()).isZero();
    assertThat(brief.out())
        .contains("CHECK", "Data directory", "Python engine", "WHAT YOU CAN DO", "AVAILABLE")
        .contains("Result: WARNING. DocGen works, but a part of it does not.", "Next action: ")
        .doesNotContain("Contracts:")
        .doesNotContain("\u001B[");
    assertThat(verbose.out()).contains("Contracts:", "engine v1, API ", "Java:");
  }

  @Test
  void theHelpSaysItChangesNothing() {
    Result result = new CliRunner(workingDirectory).run("doctor", "--help");

    assertThat(result.exitCode()).isZero();
    assertThat(result.out()).contains("Usage: docgen doctor", "--verbose", "Sets nothing up");
    assertThat(new CliRunner(workingDirectory).run("--help").out()).contains("doctor");
  }
}
