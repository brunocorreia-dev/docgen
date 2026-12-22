package io.github.brunocorreiadev.docgen.cli.command;

import io.github.brunocorreiadev.docgen.api.model.TaskView;
import io.github.brunocorreiadev.docgen.cli.CliContext;
import io.github.brunocorreiadev.docgen.cli.core.Gateway;
import java.util.UUID;
import java.util.concurrent.Callable;
import picocli.CommandLine.Command;
import picocli.CommandLine.Parameters;

/**
 * {@code docgen debug <task>}: look again for why the verifications of a task fail (D-49). The same
 * as resuming it, with every round of corrections back.
 */
@Command(
    name = "debug",
    description = {
      "Look for why the verifications of a task failed, and propose how to correct it.",
      "Runs them again on the files as they are now. A correction is asked before it becomes a"
          + " step, and each change of that step is asked too."
    })
public final class DebugCommand implements Callable<Integer> {

  @Parameters(paramLabel = "<task>", description = TaskCommand.TASK_DESCRIPTION)
  String reference;

  private final CliContext context;

  DebugCommand(CliContext context) {
    this.context = context;
  }

  @Override
  public Integer call() {
    Gateway gateway = context.gateway();
    TaskView task = new TaskResolver(gateway).resolve(reference);
    TaskFollower follower = TaskFollower.fromNow(context, task);
    gateway.debug(UUID.fromString(task.id()));
    return follower.run();
  }
}
