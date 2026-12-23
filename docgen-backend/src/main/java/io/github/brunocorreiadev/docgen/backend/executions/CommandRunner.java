package io.github.brunocorreiadev.docgen.backend.executions;

import io.github.brunocorreiadev.docgen.backend.commands.CommandProcess;
import io.github.brunocorreiadev.docgen.backend.commands.CommandResult;
import io.github.brunocorreiadev.docgen.backend.files.ContentSnapshot;
import io.github.brunocorreiadev.docgen.backend.files.FileGuardian;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectInfo;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/** Carries out an approved command operation, between the records of its start and its end. */
@Component
public class CommandRunner {

  private static final int MAX_NAMED = 8;

  private final ExecutionWorkflow workflow;
  private final FileGuardian guardian;

  CommandRunner(ExecutionWorkflow workflow, FileGuardian guardian) {
    this.workflow = workflow;
    this.guardian = guardian;
  }

  /**
   * Runs the command and records its result, which is a result also when the command fails.
   *
   * <p>The result of a verification is about the files it ran on, so their content is recorded with
   * it (D-49). When it is not the same before and after, the result is about neither.
   *
   * @param stoppable receives, before the command starts, what stops it
   * @return empty when it did not run: an earlier run of it was interrupted, or the user changed or
   *     turned off the command since; the operation says which
   */
  public Optional<CommandResult> run(
      ProjectInfo project, UUID taskId, int number, Consumer<Runnable> stoppable) {
    return workflow
        .beginCommand(taskId, number)
        .map(started -> {
          CommandRun command = started.command();
          Optional<ContentSnapshot> before =
              started.verification() ? guardian.snapshot(project) : Optional.empty();
          CommandProcess process =
              new CommandProcess(project.repositoryPath(), command.line(), command.timeout());
          stoppable.accept(process::stop);
          CommandResult result = process.run();
          Optional<ContentSnapshot> after = before.flatMap(b -> guardian.snapshot(project));
          List<String> changed =
              after.isPresent() ? after.get().changedSince(before.orElseThrow()) : List.of();
          boolean known = after.isPresent() && changed.isEmpty();
          workflow.commandFinished(taskId, number, result, known ? after.get().sha256() : null);
          if (started.verification()
              && !known
              && result.outcome() != CommandResult.Outcome.STOPPED) {
            workflow.note(taskId, LogLevel.WARN, doubt(command.name(), changed));
          }
          return result;
        });
  }

  /** Why nobody can tell which files a result is about, for the user to do something about it. */
  private static String doubt(String name, List<String> changed) {
    if (changed.isEmpty()) {
      return "The files of the project could not all be read, so the result of "
          + name
          + " is not taken as being about them";
    }
    int more = changed.size() - MAX_NAMED;
    return "Files changed while "
        + name
        + " ran, so its result is not taken as being about them: "
        + changed.stream().limit(MAX_NAMED).collect(Collectors.joining(", "))
        + (more > 0 ? " and " + more + " more" : "")
        + ". If the command writes them, have Git ignore them";
  }
}
