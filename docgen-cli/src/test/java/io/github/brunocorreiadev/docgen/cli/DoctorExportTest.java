package io.github.brunocorreiadev.docgen.cli;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.brunocorreiadev.docgen.cli.CliRunner.Result;
import io.github.brunocorreiadev.docgen.cli.core.InProcessCore;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * {@code docgen doctor --export}: the file may be sent to someone, so nothing the user would not
 * tell a stranger may be in it. Everything private here is made up.
 */
class DoctorExportTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();

  /** In every private thing of this test, so that one search finds any of them. */
  private static final String PRIVATE = "sigilo";

  @TempDir Path temp;
  private Path workingDirectory;

  @BeforeEach
  void aPersonWithPrivateThings() throws IOException {
    workingDirectory = Files.createDirectory(temp.resolve("pasta do " + PRIVATE));
  }

  @AfterEach
  void forget() {
    TestEngine.forget();
  }

  private CliRunner cli() {
    return new CliRunner(workingDirectory)
        .core(InProcessCore::open)
        .env(CliContext.DATA_DIR_ENV, "dados do " + PRIVATE)
        .env("DOCGEN_API_TOKEN", "token-" + PRIVATE);
  }

  private void run(String... args) {
    Result result = cli().run(args);
    assertThat(result.exitCode()).as(result.err()).isZero();
  }

  private String exported(String file) throws IOException {
    return Files.readString(workingDirectory.resolve(file));
  }

  private void hasNothingPrivate(String content) {
    assertThat(content)
        .isNotBlank()
        .doesNotContainIgnoringCase(PRIVATE)
        .doesNotContain(temp.toString())
        .doesNotContain(temp.toString().replace("\\", "\\\\"));
  }

  @Test
  void theFileSaysWhatWorksAndNothingPrivate() throws IOException {
    String account = System.getProperty("user.name");
    try (FakeOllama ollama = FakeOllama.with("llama3.2:3b", account + "/meu:latest")) {
      TestEngine.use(ollama.url());
      Path project = Files.createDirectories(workingDirectory.resolve("cliente " + PRIVATE));
      Files.writeString(project.resolve("contrato.md"), "conteúdo em " + PRIVATE);
      run("project", "add", project.toString(), "--name=projeto-" + PRIVATE);
      run(
          "memory",
          "add",
          "--project=projeto-" + PRIVATE,
          "--category=decision",
          "--title=nota em " + PRIVATE,
          "--body=texto em " + PRIVATE);

      Result json = cli().run("doctor", "--export", "relatorio.json", "-o", "json");
      Result text = cli().run("doctor", "--export", "relatorio.md");

      assertThat(json.exitCode()).as(json.err()).isZero();
      assertThat(json.err()).isEmpty();
      assertThat(text.exitCode()).as(text.err()).isZero();
      assertThat(text.err()).contains("relatorio.md", "DocGen sends it nowhere");
      // The screen is of the user, and still says where things are.
      assertThat(json.out()).contains("dados do " + PRIVATE);
      assertThat(text.out()).contains("dados do " + PRIVATE);

      hasNothingPrivate(exported("relatorio.json"));
      JsonNode report = JSON.readTree(exported("relatorio.json"));
      JsonNode screen = JSON.readTree(json.out());
      assertThat(report.propertyNames()).containsExactlyElementsOf(screen.propertyNames());
      assertThat(report.get("overall")).isEqualTo(screen.get("overall"));
      assertThat(report.get("versions")).isEqualTo(screen.get("versions"));
      assertThat(report.get("machine")).isEqualTo(screen.get("machine"));
      assertThat(report.get("projects").asInt()).isEqualTo(1);
      assertThat(report.get("models").get(0).get("name").asString()).isEqualTo("llama3.2:3b");
      // 'root' is no name of a person: ShareableTest has the rule.
      assertThat(report.get("models").get(1).get("name").asString())
          .isEqualTo((account.equals("root") ? account : "<user>") + "/meu:latest");
      for (int i = 0; i < screen.get("checks").size(); i++) {
        for (String field : List.of("id", "group", "label", "state")) {
          assertThat(report.get("checks").get(i).get(field))
              .isEqualTo(screen.get("checks").get(i).get(field));
        }
      }

      String markdown = exported("relatorio.md");
      hasNothingPrivate(markdown);
      assertThat(markdown)
          .startsWith("# DocGen diagnosis\n")
          .contains("| Database | OK | Encrypted, with every migration applied")
          .contains("| Ollama | OK | Answers: ollama ")
          .contains("| Memory | AVAILABLE |")
          .contains("| llama3.2:3b |");
    }
  }

  @Test
  void whyDocGenDoesNotStartIsToldWithoutTheFolder() throws IOException {
    Path data = workingDirectory.resolve("dados do " + PRIVATE);
    Files.createDirectories(data.resolve("database"));
    Files.write(
        data.resolve("database").resolve("docgen.mv.db"), "H2encrypt\nnot a database".getBytes());

    Result result = cli().run("doctor", "--export", "erro.json");

    assertThat(result.exitCode()).isEqualTo(ExitCodes.UNAVAILABLE);
    hasNothingPrivate(exported("erro.json"));
    JsonNode report = JSON.readTree(exported("erro.json"));
    assertThat(report.get("overall").asString()).isEqualTo("ERROR");
    assertThat(exported("erro.json")).contains("The database could not be opened with its key.");
  }

  @Test
  void whoHasTheDataDirectoryIsToldWithACodeOnly() throws IOException {
    try (InProcessCore desktop =
        InProcessCore.open(workingDirectory.resolve("dados do " + PRIVATE))) {
      Result result = cli().run("doctor", "--export", "ocupado.md");

      assertThat(result.exitCode()).as(result.err()).isZero();
    }

    hasNothingPrivate(exported("ocupado.md"));
    assertThat(exported("ocupado.md")).contains("(INSTANCE_BUSY)");
  }

  @Test
  void aFileThatExistsIsLeftAsItIs() throws IOException {
    Files.writeString(workingDirectory.resolve("meu.md"), "do usuário");

    // Without a Core: the refusal comes before the examination.
    Result result = new CliRunner(workingDirectory).run("doctor", "--export", "meu.md");

    assertThat(result.exitCode()).isEqualTo(ExitCodes.CONFLICT);
    assertThat(result.err()).contains("already exists", "Choose another name");
    assertThat(exported("meu.md")).isEqualTo("do usuário");
  }

  @ParameterizedTest
  @ValueSource(strings = {"report", "report.txt", "report.md.exe", "."})
  void aNameWithoutAKnownFormatIsRefusedBeforeAnything(String name) {
    Result result = new CliRunner(workingDirectory).run("doctor", "--export", name);

    assertThat(result.exitCode()).isEqualTo(ExitCodes.USAGE);
    assertThat(result.err()).contains(".md", ".json");
    assertThat(workingDirectory).isEmptyDirectory();
  }

  @Test
  void aFolderThatDoesNotExistIsNotCreated() {
    Result result = new CliRunner(workingDirectory).run("doctor", "--export", "nova/report.md");

    assertThat(result.exitCode()).isEqualTo(ExitCodes.NOT_FOUND);
    assertThat(workingDirectory).isEmptyDirectory();
  }
}
