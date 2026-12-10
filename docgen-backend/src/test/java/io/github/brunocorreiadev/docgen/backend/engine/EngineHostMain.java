package io.github.brunocorreiadev.docgen.backend.engine;

import java.util.List;

/**
 * A separate JVM that starts the engine and then waits, so that a test can kill this JVM and check
 * that the engine exits on its own.
 */
public final class EngineHostMain {

  private EngineHostMain() {}

  public static void main(String[] args) throws InterruptedException {
    EngineProcessManager engine = new EngineProcessManager(TestEngines.properties(List.of(args)));
    EngineStatus status = engine.start();
    System.out.println("engine-status " + status.state());
    System.out.println("engine-pid " + engine.pid().orElse(-1L));
    System.out.flush();
    Thread.sleep(Long.MAX_VALUE);
  }
}
