package io.github.brunocorreiadev.docgen.cli.command;

import io.github.brunocorreiadev.docgen.api.model.StatusView;
import io.github.brunocorreiadev.docgen.backend.persistence.KeyProtection;
import io.github.brunocorreiadev.docgen.cli.CliContext;
import io.github.brunocorreiadev.docgen.cli.core.CoreAccess;
import io.github.brunocorreiadev.docgen.cli.doctor.EnvironmentDoctor;
import io.github.brunocorreiadev.docgen.cli.doctor.EnvironmentReport;
import io.github.brunocorreiadev.docgen.cli.doctor.Surroundings;
import io.github.brunocorreiadev.docgen.cli.output.Output;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.stream.Stream;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

/**
 * {@code docgen init}: prepares DocGen on this machine and says what works.
 *
 * <p>Opening the Core already does the preparation: it creates the data directory, generates the
 * database key and protects it with the system keychain when there is one, and migrates the
 * encrypted database. So this command opens the Core, runs the same check as {@code docgen status},
 * and reports both. Running it again changes nothing; it only reports {@code created: false}.
 *
 * <p>{@code --guided} is for the first use: it examines the whole environment as {@code docgen
 * doctor} does and then asks for what is missing ({@link GuidedSetup}).
 */
@Command(
    name = "init",
    description = {
      "Prepare DocGen on this machine: data directory, encrypted database and its key.",
      "Then check the engine and the model provider. Safe to run again."
    })
public final class InitCommand implements Callable<Integer> {

  /** The JSON document of {@code docgen init}; CLI only, the API has no such operation. */
  public record InitView(
      String dataDirectory, boolean created, String keyProtection, StatusView status) {}

  /**
   * The JSON document of {@code docgen init --guided}.
   *
   * @param environment what {@code docgen doctor} reports, once DocGen is prepared
   * @param nextSteps the commands to run now, the recommended one first
   */
  public record GuidedInitView(
      String dataDirectory,
      boolean created,
      String keyProtection,
      EnvironmentReport environment,
      List<GuidedSetup.NextStep> nextSteps) {}

  @Option(
      names = "--guided",
      description = {
        "For the first use: check everything DocGen depends on, as 'docgen doctor' does, and offer"
            + " to choose a model and to register a project.",
        "Asks only what is still missing, and nothing without a terminal."
      })
  private boolean guided;

  private final CliContext context;

  InitCommand(CliContext context) {
    this.context = context;
  }

  @Override
  public Integer call() {
    // Look before opening the Core, which creates the directory and its first files.
    boolean created = isNew(context.dataDirectory());
    CoreAccess core = context.core();
    KeyProtection protection = core.service(KeyProtection.class);
    Path root = core.dataDirectory().root();
    if (guided) {
      return guide(root, created, protection);
    }
    StatusView status = SystemCheck.run(context);

    Output output = context.output();
    if (output.json()) {
      output.json(new InitView(root.toString(), created, protection.id(), status));
      return SystemCheck.exitCode(status);
    }
    output.line(headline(root, created));
    output.line();
    output.field("Database", core.dataDirectory().databaseDirectory().toString());
    output.field("Key", keyDescription(protection));
    output.field("Log", core.dataDirectory().logFile().toString());
    output.line();
    SystemCheck.printOverall(output, "Status", status);
    SystemCheck.printComponents(output, status);
    output.line();
    output.line("Next steps:");
    output.line("  docgen project add <path>   register a repository");
    output.line("  docgen project inspect      see what DocGen may read in it");
    output.line("  docgen status               check DocGen again");
    return SystemCheck.exitCode(status);
  }

  private int guide(Path root, boolean created, KeyProtection protection) {
    EnvironmentReport environment =
        new EnvironmentDoctor(context, SystemCheck::startEngine, Surroundings.current())
            .examine()
            .report();
    GuidedSetup setup = new GuidedSetup(context, environment);
    Output output = context.output();
    if (output.json()) {
      output.json(
          new GuidedInitView(
              root.toString(), created, protection.id(), environment, setup.nextSteps()));
      return DoctorCommand.exitCode(environment);
    }
    output.line(headline(root, created));
    output.line();
    EnvironmentText text = new EnvironmentText(output);
    text.checks(environment);
    text.capabilities(environment);
    text.versions(environment.versions());
    output.line();
    text.overall(environment);
    List<String> actions = EnvironmentDoctor.actions(environment.checks());
    if (!actions.isEmpty()) {
      output.line("What needs you:");
      actions.forEach(action -> output.line("  - " + action));
    }
    setup.ask();
    List<GuidedSetup.NextStep> steps = setup.nextSteps();
    int width = steps.stream().mapToInt(step -> step.command().length()).max().orElse(0);
    output.line();
    output.line("Next steps:");
    steps.forEach(step ->
        output.line(String.format("  %-" + width + "s   %s", step.command(), step.purpose())));
    return DoctorCommand.exitCode(environment);
  }

  private static String headline(Path root, boolean created) {
    return created ? "DocGen is ready in " + root : "DocGen was already set up in " + root;
  }

  private static String keyDescription(KeyProtection protection) {
    return protection.bySystem()
        ? "protected by the system keychain (" + protection.id() + ")"
        : "protected only by file permissions (no system keychain found)";
  }

  /** Missing or empty: nothing of an earlier DocGen is there. */
  private static boolean isNew(Path dataDirectory) {
    if (!Files.exists(dataDirectory)) {
      return true;
    }
    try (Stream<Path> entries = Files.list(dataDirectory)) {
      return entries.findAny().isEmpty();
    } catch (IOException notADirectory) {
      // Opening the Core reports the real problem; this only decides a word in the report.
      return false;
    }
  }
}
