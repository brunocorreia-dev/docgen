package io.github.brunocorreiadev.docgen.backend.reviews;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * At startup, ends the reviews a previous run left without an answer. Like an interrupted task,
 * none starts again by itself (D-42): the user asks for another one.
 */
@Component
class InterruptedReviewsRecovery implements ApplicationRunner {

  private static final Logger log = LoggerFactory.getLogger(InterruptedReviewsRecovery.class);

  private final ReviewWorkflow workflow;

  InterruptedReviewsRecovery(ReviewWorkflow workflow) {
    this.workflow = workflow;
  }

  @Override
  public void run(ApplicationArguments args) {
    int interrupted = workflow.failInterrupted();
    if (interrupted > 0) {
      log.warn("{} review(s) interrupted by the previous run marked as failed", interrupted);
    }
  }
}
