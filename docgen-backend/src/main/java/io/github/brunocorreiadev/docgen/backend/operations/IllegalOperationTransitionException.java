package io.github.brunocorreiadev.docgen.backend.operations;

import java.util.UUID;

/**
 * A state change the operation life cycle does not allow (for example, restarting a finished one).
 */
public final class IllegalOperationTransitionException extends IllegalStateException {

  IllegalOperationTransitionException(UUID id, OperationState from, OperationState to) {
    super("Operation " + id + " cannot move from " + from + " to " + to);
  }
}
