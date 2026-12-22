package io.github.brunocorreiadev.docgen.backend.agents;

/**
 * The agent asked for something only the user can allow. Its run ends here and the thread is free
 * for other tasks; after the user's answer the step starts again with what is known by then.
 */
final class AgentPause extends RuntimeException {

  AgentPause() {
    super("waiting for the user", null, false, false);
  }
}
