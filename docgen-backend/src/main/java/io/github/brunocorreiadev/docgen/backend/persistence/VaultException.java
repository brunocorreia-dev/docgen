package io.github.brunocorreiadev.docgen.backend.persistence;

/**
 * The secret vault of the system cannot be used now: it is missing, locked without a way to ask the
 * user, or the user refused access (ADR 0009).
 */
class VaultException extends RuntimeException {

  VaultException(String message) {
    super(message);
  }

  VaultException(String message, Throwable cause) {
    super(message, cause);
  }

  /**
   * Runs a call into a native vault library; any failure of the library or of JNA (a missing
   * function, a crash reported as an exception) becomes a {@code VaultException}, so the caller
   * deals with one kind of failure.
   */
  static <T> T guard(String vault, java.util.function.Supplier<T> call) {
    try {
      return call.get();
    } catch (VaultException e) {
      throw e;
    } catch (RuntimeException | LinkageError e) {
      throw new VaultException(vault + " could not be used: " + e, e);
    }
  }
}
