package io.github.brunocorreiadev.docgen.backend.tasks;

import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * At startup, fails the tasks a previous run left unfinished or not started (D-42, D-47). They
 * become {@code FAILED(INTERRUPTED)}, recoverable: nothing resumes them automatically, the user
 * decides with {@code docgen task resume}. Automatic resumption would repeat model calls and file
 * writes the user may no longer want.
 */
@Component
class InterruptedTasksRecovery implements ApplicationRunner {

  private static final Logger log = LoggerFactory.getLogger(InterruptedTasksRecovery.class);

  private final TaskWorkflow workflow;

  InterruptedTasksRecovery(TaskWorkflow workflow) {
    this.workflow = workflow;
  }

  @Override
  public void run(ApplicationArguments args) {
    List<UUID> interrupted = workflow.failInterrupted();
    if (!interrupted.isEmpty()) {
      log.warn(
          "{} task(s) interrupted by the previous run marked as failed; resume them with"
              + " 'docgen task resume <id>': {}",
          interrupted.size(),
          interrupted);
    }
  }
}
