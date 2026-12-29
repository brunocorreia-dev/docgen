package io.github.brunocorreiadev.docgen.cli.command;

import io.github.brunocorreiadev.docgen.api.model.ProjectView;
import io.github.brunocorreiadev.docgen.backend.settings.Settings;
import io.github.brunocorreiadev.docgen.backend.settings.SettingsService;
import io.github.brunocorreiadev.docgen.cli.CliContext;
import io.github.brunocorreiadev.docgen.cli.CliException;
import io.github.brunocorreiadev.docgen.cli.ExitCodes;
import io.github.brunocorreiadev.docgen.cli.doctor.Capability.Availability;
import io.github.brunocorreiadev.docgen.cli.doctor.Check;
import io.github.brunocorreiadev.docgen.cli.doctor.EnvironmentReport;
import io.github.brunocorreiadev.docgen.cli.doctor.EnvironmentReport.Model;
import io.github.brunocorreiadev.docgen.cli.output.Output;
import io.github.brunocorreiadev.docgen.cli.output.Output.Style;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * The conversation of {@code docgen init --guided}: it offers to choose the default model and to
 * register the first project, and says which commands come next.
 *
 * <p>It only asks about what is still missing, so on a DocGen that is already in use it asks
 * nothing. It replaces no choice, lets nothing write in a project and downloads no model.
 */
final class GuidedSetup {

  /** After this many answers that do not fit, the question is left for later. */
  private static final int ATTEMPTS = 3;

  /** A command the user can run now, and what for. */
  record NextStep(String command, String purpose) {}

  private final CliContext context;
  private final EnvironmentReport environment;
  private boolean hasProject;

  GuidedSetup(CliContext context, EnvironmentReport environment) {
    this.context = context;
    this.environment = environment;
    this.hasProject = environment.projects() != null && environment.projects() > 0;
  }

  /** Asks what is missing. Does nothing when there is no one to ask. */
  void ask() {
    if (!context.canAsk()) {
      return;
    }
    askForTheModel();
    askForTheProject();
  }

  private void askForTheModel() {
    List<Model> models = environment.models();
    Check chosen = environment.check("defaultModel");
    boolean missing =
        chosen.state() == Check.State.WARNING
            || context.core().service(SettingsService.class).get(Settings.AI_MODEL).isBlank();
    if (models == null || models.isEmpty() || !missing) {
      return;
    }
    Output output = context.output();
    output.line();
    output.line(Style.BOLD, "Which model should DocGen use when a command does not name one?");
    for (int i = 0; i < models.size(); i++) {
      Model model = models.get(i);
      output.line("  " + (i + 1) + "  " + model.name() + "  " + Formats.bytes(model.sizeBytes()));
    }
    for (int attempt = 0; attempt < ATTEMPTS; attempt++) {
      String answer = context.askText("Number or name (Enter to decide later):");
      if (answer.isBlank()) {
        return;
      }
      Optional<String> name = model(models, answer.strip());
      if (name.isPresent()) {
        context.core().service(SettingsService.class).set(Settings.AI_MODEL, name.get());
        output.line(Style.GREEN, "Default model: " + name.get());
        return;
      }
      output.warn("'" + answer.strip() + "' is not in the list.");
    }
  }

  private static Optional<String> model(List<Model> models, String answer) {
    if (answer.matches("[0-9]{1,4}")) {
      int number = Integer.parseInt(answer);
      return number >= 1 && number <= models.size()
          ? Optional.of(models.get(number - 1).name())
          : Optional.empty();
    }
    return models.stream().map(Model::name).filter(answer::equals).findFirst();
  }

  private void askForTheProject() {
    if (hasProject) {
      return;
    }
    Output output = context.output();
    output.line();
    output.line(Style.BOLD, "Which project do you want to register first?");
    output.line("DocGen reads it and writes nothing in it unless you allow that later.");
    for (int attempt = 0; attempt < ATTEMPTS; attempt++) {
      String answer = unquoted(context.askText("Its folder (Enter to do it later):").strip());
      if (answer.isEmpty()) {
        return;
      }
      try {
        ProjectView project =
            context.gateway().addProject(null, context.resolve(Path.of(answer)).toString());
        output.line(Style.GREEN, "Registered project " + project.name());
        output.field("Repository", project.repositoryPath());
        hasProject = true;
        return;
      } catch (InvalidPathException e) {
        output.warn("Not a valid path: " + answer);
      } catch (RuntimeException e) {
        CliException refusal = context.explain(e);
        if (refusal.exitCode() == ExitCodes.INTERRUPTED
            || refusal.exitCode() == ExitCodes.FAILURE) {
          throw e;
        }
        output.warn(refusal.getMessage());
      }
    }
  }

  /** Windows copies a path with quotes around it. */
  private static String unquoted(String path) {
    return path.length() > 1 && path.startsWith("\"") && path.endsWith("\"")
        ? path.substring(1, path.length() - 1)
        : path;
  }

  /** What to run next, the recommended command first. */
  List<NextStep> nextSteps() {
    List<NextStep> steps = new ArrayList<>();
    if (!hasProject) {
      steps.add(new NextStep("docgen project add <folder>", "register your first project"));
    }
    steps.add(new NextStep("docgen project inspect", "see what DocGen may read in it"));
    steps.add(new NextStep("docgen architecture", "map its modules and technologies, without AI"));
    if (aiIsAvailable()) {
      steps.add(new NextStep("docgen analyze", "have the model describe it"));
    }
    steps.add(new NextStep("docgen doctor", "check this machine again"));
    return List.copyOf(steps);
  }

  private boolean aiIsAvailable() {
    return environment.capabilities().stream()
        .anyMatch(can -> can.id().equals("analysis") && can.state() == Availability.AVAILABLE);
  }
}
