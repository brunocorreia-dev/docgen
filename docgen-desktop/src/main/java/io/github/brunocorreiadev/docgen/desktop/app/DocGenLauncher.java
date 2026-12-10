package io.github.brunocorreiadev.docgen.desktop.app;

import javafx.application.Application;

/**
 * Process entry point.
 *
 * <p>Deliberately does not extend {@link Application}: when the main class is an {@code
 * Application} subclass and JavaFX is on the class path, the JDK launcher refuses to start it
 * ("JavaFX runtime components are missing"). Delegating keeps the plain {@code java -jar} and
 * jpackage launches working.
 */
public final class DocGenLauncher {

  private DocGenLauncher() {}

  public static void main(String[] args) {
    Application.launch(DocGenFxApplication.class, args);
    int status = DocGenFxApplication.exitStatus();
    if (status != 0) {
      System.exit(status);
    }
  }
}
