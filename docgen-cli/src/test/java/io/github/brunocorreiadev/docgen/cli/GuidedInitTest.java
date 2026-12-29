package io.github.brunocorreiadev.docgen.cli;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.brunocorreiadev.docgen.backend.settings.Settings;
import io.github.brunocorreiadev.docgen.backend.settings.SettingsService;
import io.github.brunocorreiadev.docgen.cli.CliRunner.Result;
import io.github.brunocorreiadev.docgen.cli.core.InProcessCore;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** {@code docgen init --guided}, the first command a new user runs. */
@Timeout(120)
class GuidedInitTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();

  @TempDir Path workingDirectory;
  private Path repository;

  /** A person who gives these answers in order, and an empty one after the last. */
  private static final class Person implements Prompter {

    private final Deque<String> answers;
    private final List<String> questions = new ArrayList<>();

    Person(String... answers) {
      this.answers = new ArrayDeque<>(List.of(answers));
    }

    @Override
    public boolean confirm(String question) {
      throw new AssertionError("The guide does not ask for confirmations: " + question);
    }

    @Override
    public String read(String question) {
      questions.add(question);
      return answers.isEmpty() ? "" : answers.removeFirst();
    }
  }

  @BeforeEach
  void createRepository() throws Exception {
    repository = Files.createDirectories(workingDirectory.resolve("my shop"));
    Files.writeString(repository.resolve("README.md"), "# Shop\n");
  }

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
        .env(CliContext.DATA_DIR_ENV, data().toString())
        .env("NO_COLOR", "1");
  }

  private String defaultModel() {
    try (InProcessCore core = InProcessCore.open(data())) {
      return core.service(SettingsService.class).get(Settings.AI_MODEL);
    }
  }

  @Test
  void choosesAModelAndRegistersAProject() throws Exception {
    try (FakeOllama ollama = FakeOllama.with("llama3.1:8b", "qwen3:4b")) {
      TestEngine.use(ollama.url());
      Person person = new Person("2", "\"" + repository + "\"");

      Result result = cli().terminal(person).run("init", "--guided");

      assertThat(result.exitCode()).as(result.err()).isZero();
      assertThat(result.out())
          .contains("DocGen is ready in " + data(), "CHECK", "WHAT YOU CAN DO")
          .contains("1  llama3.1:8b", "2  qwen3:4b", "Default model: qwen3:4b")
          .contains("Registered project my shop")
          .contains("Next steps:", "docgen project inspect", "docgen analyze")
          .doesNotContain("docgen project add");
      assertThat(person.questions).hasSize(2);
      assertThat(ollama.requests()).containsOnly("GET /api/version", "GET /api/tags");

      // The same command later: nothing is missing, so nothing is asked and nothing changes.
      Person later = new Person("1", "somewhere else");
      Result again = cli().terminal(later).run("init", "--guided");

      assertThat(again.exitCode()).isZero();
      assertThat(again.out()).contains("DocGen was already set up in " + data());
      assertThat(later.questions).isEmpty();
    }
    assertThat(defaultModel()).isEqualTo("qwen3:4b");
    JsonNode project =
        JSON.readTree(cli().run("project", "list", "-o", "json").out()).get("items").get(0);
    assertThat(project.get("repositoryWriteAllowed").asBoolean()).isFalse();
    try (var files = Files.list(repository)) {
      assertThat(files).containsExactly(repository.resolve("README.md"));
    }
  }

  @Test
  void everythingCanBeLeftForLater() throws Exception {
    try (FakeOllama ollama = FakeOllama.with("llama3.1:8b")) {
      TestEngine.use(ollama.url());
      Person person = new Person();

      Result result = cli().terminal(person).run("init", "--guided");

      assertThat(result.exitCode()).isZero();
      assertThat(person.questions).hasSize(2);
      assertThat(result.out()).contains("docgen project add <folder>");
    }
    assertThat(defaultModel()).isEmpty();
  }

  @Test
  void anAnswerThatDoesNotFitChangesNothingAndIsAskedAgain() throws Exception {
    try (FakeOllama ollama = FakeOllama.with("llama3.1:8b")) {
      TestEngine.use(ollama.url());
      Person person =
          new Person("7", "llama", "llama3.1:8b", "missing folder", repository.toString());

      Result result = cli().terminal(person).run("init", "--guided");

      assertThat(result.exitCode()).isZero();
      assertThat(result.err()).contains("'7' is not in the list", "'llama' is not in the list");
      assertThat(result.out()).contains("Default model: llama3.1:8b", "Registered project");
      assertThat(person.questions).hasSize(5);
    }
    assertThat(defaultModel()).isEqualTo("llama3.1:8b");
  }

  @Test
  void withoutAnEngineItAsksOnlyForTheProject() {
    Person person = new Person(repository.toString());

    Result result = cli().terminal(person).run("init", "--guided");

    assertThat(result.exitCode()).isZero();
    assertThat(person.questions).hasSize(1);
    assertThat(result.out())
        .contains("Python engine", "WARNING", "Registered project my shop")
        .contains("docgen architecture")
        .doesNotContain("docgen analyze");
  }

  @Test
  void aChosenModelIsNeverReplacedInSilence() throws Exception {
    try (InProcessCore core = InProcessCore.open(data())) {
      core.service(SettingsService.class).set(Settings.AI_MODEL, "gone:7b");
    }
    try (FakeOllama ollama = FakeOllama.with("llama3.1:8b")) {
      TestEngine.use(ollama.url());

      Result result = cli().terminal(new Person("", "")).run("init", "--guided");

      assertThat(result.out()).contains("gone:7b is chosen, but Ollama does not have it");
    }
    assertThat(defaultModel()).isEqualTo("gone:7b");
  }

  /** In a script, a pipe or CI it reports and says what to run; it never waits for an answer. */
  @Test
  void withNobodyToAskItOnlyReports() {
    Result noTerminal = cli().run("init", "--guided");
    assertThat(noTerminal.exitCode()).isZero();
    assertThat(noTerminal.out()).contains("DocGen is ready in", "docgen project add <folder>");

    Person person = new Person("anything");
    Result nonInteractive = cli().terminal(person).run("init", "--guided", "--non-interactive");
    assertThat(nonInteractive.exitCode()).isZero();
    assertThat(person.questions).isEmpty();

    Result json = cli().terminal(person).run("init", "--guided", "-o", "json");
    assertThat(json.exitCode()).isZero();
    assertThat(person.questions).isEmpty();
    JsonNode view = JSON.readTree(json.out());
    assertThat(view.propertyNames())
        .containsExactly("dataDirectory", "created", "keyProtection", "environment", "nextSteps");
    assertThat(view.get("created").asBoolean()).isFalse();
    assertThat(view.at("/environment/checks").isEmpty()).isFalse();
    assertThat(view.at("/nextSteps/0/command").asString()).isEqualTo("docgen project add <folder>");
  }
}
