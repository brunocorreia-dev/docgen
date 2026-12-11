package io.github.brunocorreiadev.docgen.backend.ai;

/**
 * An action that changes something outside DocGen was asked for without the user's confirmation.
 */
public class ConfirmationRequiredException extends RuntimeException {

  public ConfirmationRequiredException(String action) {
    super(action + " needs the user's confirmation");
  }
}
