package io.github.brunocorreiadev.docgen.cli.core;

/** Hints given both in process and through the server, so the two sides print the same advice. */
public final class AgentHints {

  public static final String MODEL_NOT_CHOSEN =
      "Pass one with --model <name>; 'ollama list' shows the models you have.";

  private AgentHints() {}
}
