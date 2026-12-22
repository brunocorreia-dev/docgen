package io.github.brunocorreiadev.docgen.backend.agents;

import java.util.UUID;

/**
 * One piece of work on a task, and the way to stop it from another thread. Stopping is cooperative:
 * the call to the model in progress is cancelled, and the agent ends at its next {@link #check}.
 */
final class AgentRun {

  private final UUID taskId;
  private boolean stopped;
  private Runnable cancel;

  AgentRun(UUID taskId) {
    this.taskId = taskId;
  }

  UUID taskId() {
    return taskId;
  }

  /**
   * Says how to cancel what the agent is about to wait for; null when the wait is over. If the stop
   * came first, {@code cancel} runs now: a stop between two calls must not be lost.
   */
  void waitingFor(Runnable cancel) {
    boolean late;
    synchronized (this) {
      this.cancel = cancel;
      late = stopped && cancel != null;
    }
    if (late) {
      cancel.run();
    }
  }

  void stop() {
    Runnable action;
    synchronized (this) {
      stopped = true;
      action = cancel;
    }
    if (action != null) {
      action.run();
    }
  }

  synchronized boolean stopped() {
    return stopped;
  }

  /**
   * @throws Stopped once {@link #stop} was called
   */
  void check() {
    if (stopped()) {
      throw new Stopped();
    }
  }

  /** The run was stopped. Not a failure of the agent, so it carries no code. */
  static final class Stopped extends RuntimeException {
    Stopped() {
      super("stopped", null, false, false);
    }
  }
}
