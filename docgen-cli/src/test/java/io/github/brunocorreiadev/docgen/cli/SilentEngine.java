package io.github.brunocorreiadev.docgen.cli;

import java.nio.file.Path;
import java.util.List;

/** A process started as the engine that never answers: a start that hangs. */
final class SilentEngine {

  private SilentEngine() {}

  static List<String> command() {
    return List.of(
        Path.of(System.getProperty("java.home"), "bin", "java").toString(),
        "-cp",
        System.getProperty("java.class.path"),
        SilentEngine.class.getName());
  }

  public static void main(String[] args) throws InterruptedException {
    // Bounded, so that a test that fails to stop it leaves no process behind for long.
    Thread.sleep(60_000);
  }
}
