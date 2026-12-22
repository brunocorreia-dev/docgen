package io.github.brunocorreiadev.docgen.backend.executions;

/**
 * A proposal DocGen does not take to the user. The message is written for the model, which gets it
 * back and may try again.
 */
public final class ProposalRefusedException extends RuntimeException {

  ProposalRefusedException(String message) {
    super(message);
  }
}
