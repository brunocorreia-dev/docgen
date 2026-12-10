package io.github.brunocorreiadev.docgen.backend.operations;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/** At startup, fails the operations a previous run left unfinished (EP02-T07). */
@Component
class InterruptedOperationsRecovery implements ApplicationRunner {

  private static final Logger log = LoggerFactory.getLogger(InterruptedOperationsRecovery.class);

  private final OperationService operations;

  InterruptedOperationsRecovery(OperationService operations) {
    this.operations = operations;
  }

  @Override
  public void run(ApplicationArguments args) {
    int interrupted = operations.failInterrupted();
    if (interrupted > 0) {
      log.warn("{} operation(s) left unfinished by the previous run marked as failed", interrupted);
    }
  }
}
