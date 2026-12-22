package io.github.brunocorreiadev.docgen.backend.knowledge;

/** A manifest that cannot be understood; the message is shown next to the module. */
final class ManifestException extends Exception {

  ManifestException(String message) {
    super(message, null, false, false);
  }
}
