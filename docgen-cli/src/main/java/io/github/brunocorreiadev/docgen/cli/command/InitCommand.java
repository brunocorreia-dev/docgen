package io.github.brunocorreiadev.docgen.cli.command;

import io.github.brunocorreiadev.docgen.api.model.StatusView;
import io.github.brunocorreiadev.docgen.backend.persistence.KeyProtection;
import io.github.brunocorreiadev.docgen.backend.system.SystemStatus;
import io.github.brunocorreiadev.docgen.cli.CliContext;
import io.github.brunocorreiadev.docgen.cli.core.CoreAccess;
import io.github.brunocorreiadev.docgen.cli.output.Output;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.Callable;
import java.util.stream.Stream;
import picocli.CommandLine.Command;

/**
 * {@code docgen init}: prepares DocGen on this machine and says what works.
 *
 * <p>Opening the Core already does the preparation: it creates the data directory, generates the
 * database key and protects it with the system keychain when there is one, and migrates the
 * encrypted database. So this command opens the Core, runs the same check as {@code docgen status},
 * and reports both. Running it again changes nothing; it only reports {@code created: false}.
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
    SystemStatus status = SystemCheck.run(context);
    Path root = core.dataDirectory().root();

    Output output = context.output();
    if (output.json()) {
      output.json(new InitView(root.toString(), created, protection.id(), StatusView.of(status)));
      return SystemCheck.exitCode(status);
    }
    output.line(created ? "DocGen is ready in " + root : "DocGen was already set up in " + root);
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
