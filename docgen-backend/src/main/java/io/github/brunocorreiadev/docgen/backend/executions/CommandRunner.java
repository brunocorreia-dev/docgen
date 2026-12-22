package io.github.brunocorreiadev.docgen.backend.executions;

import io.github.brunocorreiadev.docgen.backend.commands.CommandProcess;
import io.github.brunocorreiadev.docgen.backend.commands.CommandResult;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectInfo;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import org.springframework.stereotype.Component;

/** Carries out an approved command operation, between the records of its start and its end. */
@Component
public class CommandRunner {

  private final ExecutionWorkflow workflow;

  CommandRunner(ExecutionWorkflow workflow) {
    this.workflow = workflow;
  }

  /**
   * Runs the command and records its result, which is a result also when the command fails.
   *
   * @param stoppable receives, before the command starts, what stops it
   * @return empty when it did not run: an earlier run of it was interrupted, or the user changed or
   *     turned off the command since; the operation says which
   */
  public Optional<CommandResult> run(
      ProjectInfo project, UUID taskId, int number, Consumer<Runnable> stoppable) {
    return workflow
        .beginCommand(taskId, number)
        .map(command -> {
          CommandProcess process =
              new CommandProcess(project.repositoryPath(), command.line(), command.timeout());
          stoppable.accept(process::stop);
          CommandResult result = process.run();
          workflow.commandFinished(taskId, number, result);
          return result;
        });
  }
}
