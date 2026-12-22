package io.github.brunocorreiadev.docgen.cli.command;

import io.github.brunocorreiadev.docgen.api.model.ReviewView;
import io.github.brunocorreiadev.docgen.api.model.TaskView;
import io.github.brunocorreiadev.docgen.backend.reviews.ReviewState;
import io.github.brunocorreiadev.docgen.cli.CliContext;
import io.github.brunocorreiadev.docgen.cli.CliException;
import io.github.brunocorreiadev.docgen.cli.ExitCodes;
import io.github.brunocorreiadev.docgen.cli.core.Gateway;
import io.github.brunocorreiadev.docgen.cli.output.Output;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

/**
 * {@code docgen review <task>}: what the Reviewer found in what a task changed (D-49).
 *
 * <p>Every execution is reviewed at its end, so usually there is something to show already. Asking
 * for another one takes a model's time, which is why it takes an option.
 */
@Command(
    name = "review",
    description = {
      "Show the latest review of what a task changed: its findings, the most serious first.",
      "When there is none, or with --again, a finished task is reviewed now, on the files as they"
          + " are. Neither the task nor any file changes.",
      "The exit code says whether there is a review, not what it found: read 'verdict' with"
          + " --output json."
    })
public final class ReviewCommand implements Callable<Integer> {

  @Parameters(paramLabel = "<task>", description = TaskCommand.TASK_DESCRIPTION)
  String reference;

  @Option(names = "--again", description = "Review it now, even if there is a review already.")
  boolean again;

  private final CliContext context;

  ReviewCommand(CliContext context) {
    this.context = context;
  }

  @Override
  public Integer call() {
    Gateway gateway = context.gateway();
    TaskView task = new TaskResolver(gateway).resolve(reference);
    List<ReviewView> reviews = gateway.reviews(UUID.fromString(task.id()));
    ReviewView review = reviews.isEmpty() ? null : reviews.getLast();
    boolean running = review != null && review.state().equals(ReviewState.RUNNING.name());
    if (!running && (review == null || again)) {
      TaskFollower follower = TaskFollower.fromNow(context, task);
      review = follower.reviewed(gateway.requestReview(UUID.fromString(task.id())));
    } else if (running) {
      review = TaskFollower.fromNow(context, task).reviewed(review);
    }
    return show(task, review);
  }

  private int show(TaskView task, ReviewView review) {
    Output output = context.output();
    if (output.json()) {
      output.json(review);
    } else if (review.failure() == null || !review.findings().isEmpty()) {
      ReviewFormats.print(output, review);
    }
    if (review.failure() == null) {
      return ExitCodes.OK;
    }
    String id = Formats.shortId(task.id());
    throw new CliException(
        TaskFollower.exitCode(review.failure().code()),
        review.failure().code(),
        "Task " + id + " was not reviewed: " + review.failure().message(),
        "Ask for another review with 'docgen review " + id + " --again'.");
  }
}
