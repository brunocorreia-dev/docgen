package io.github.brunocorreiadev.docgen.desktop.ui;

import io.github.brunocorreiadev.docgen.backend.ai.ConfirmationRequiredException;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ErrorCode;
import io.github.brunocorreiadev.docgen.backend.engine.EngineException;
import io.github.brunocorreiadev.docgen.backend.engine.EngineUnavailableException;
import io.github.brunocorreiadev.docgen.backend.files.RepositoryPathException;
import io.github.brunocorreiadev.docgen.backend.files.WriteRefusedException;
import io.github.brunocorreiadev.docgen.backend.workspace.WorkspaceException;
import io.github.brunocorreiadev.docgen.desktop.i18n.Messages;
import java.util.Objects;
import java.util.Set;

/**
 * Turns a failure into a sentence for the user. Known failures have their own text; anything else
 * names its type only, never its message, which may hold paths or content (details stay in the
 * log).
 */
public final class ErrorMessages {

  private static final Set<ErrorCode> DESCRIBED =
      Set.of(
          ErrorCode.PROVIDER_UNAVAILABLE,
          ErrorCode.MODEL_NOT_FOUND,
          ErrorCode.OUTPUT_INVALID,
          ErrorCode.CANCELLED,
          ErrorCode.TIMEOUT);

  private final Messages messages;

  public ErrorMessages(Messages messages) {
    this.messages = Objects.requireNonNull(messages, "messages");
  }

  public String describe(Throwable error) {
    return switch (error) {
      case EngineUnavailableException unavailable -> messages.get("error.engine-unavailable");
      case EngineException engine when DESCRIBED.contains(engine.code()) ->
          messages.get("error.engine." + engine.code().name());
      case EngineException engine -> messages.format("error.engine", engine.code().name());
      case RepositoryPathException path -> messages.get("error.path." + path.problem().name());
      case WorkspaceException workspace ->
          messages.get("error.workspace." + workspace.reason().name());
      case WriteRefusedException write -> messages.get("error.write." + write.problem().name());
      case ConfirmationRequiredException confirmation -> messages.get("error.confirmation");
      case IllegalArgumentException invalid ->
          messages.format("error.invalid", Objects.toString(invalid.getMessage(), ""));
      default -> messages.format("error.unexpected", error.getClass().getSimpleName());
    };
  }

  /** Whether the failure is a cancellation the user asked for. */
  public static boolean isCancellation(Throwable error) {
    return error instanceof EngineException engine && engine.code() == ErrorCode.CANCELLED;
  }
}
