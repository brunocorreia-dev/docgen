package io.github.brunocorreiadev.docgen.cli.core;

/** Hints given both in process and through the server, so the two sides print the same advice. */
public final class AgentHints {

  public static final String DOCTOR =
      "Run 'docgen doctor': it says what is wrong and what to do, and changes nothing.";

  public static final String INVALID_INPUT = "Add --help to the command to see what it accepts.";

  public static final String MODEL_NOT_CHOSEN =
      "Pass one with --model <name>; 'ollama list' shows the models you have.";

  public static final String ANALYSIS_RUNNING =
      "Wait for it to end; 'docgen architecture' shows the latest analysis.";

  public static final String WRITE_NOT_ALLOWED =
      "Allow it with 'docgen project allow-writes <project>'. Every change is still shown and asked"
          + " before it is written.";

  public static final String APPROVAL_OUTDATED =
      "See what waits now with 'docgen task show <task>', read it and use its number.";

  public static final String RESUME_CONFLICT =
      "Restore those files and resume again, or plan again over them with"
          + " 'docgen task resume <task> --replan'.";

  public static final String OPERATION_NOT_FOUND =
      "Run 'docgen operation list <task>' to see them.";

  public static final String COMMAND_NOT_FOUND =
      "Run 'docgen project command list' to see the commands.";

  private AgentHints() {}
}
