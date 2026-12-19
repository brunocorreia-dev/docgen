package io.github.brunocorreiadev.docgen.backend.engine;

import io.github.brunocorreiadev.docgen.backend.concurrency.ThreadGuard;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.EchoRequest;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ErrorCode;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ResultEvent;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.TokenEvent;
import io.github.brunocorreiadev.docgen.backend.operations.OperationInfo;
import io.github.brunocorreiadev.docgen.backend.operations.OperationService;
import java.util.UUID;
import java.util.function.Consumer;
import org.springframework.stereotype.Service;

/**
 * Communication test with the engine: the end-to-end skeleton of Phase 04 (D-04).
 *
 * <p>The text goes through the whole path an AI operation will take: a persisted operation, the
 * engine's echo pipeline over the fake provider, the NDJSON stream, and the result back.
 */
@Service
public class EngineDiagnostics {

  public static final String OPERATION_TYPE = "ENGINE_ECHO";
  static final int MAX_TEXT_LENGTH = 10_000;

  private final EngineProcessManager engine;
  private final OperationService operations;

  EngineDiagnostics(EngineProcessManager engine, OperationService operations) {
    this.engine = engine;
    this.operations = operations;
  }

  public EngineStatus status() {
    return engine.status();
  }

  /** Result of a communication test, with the operation that recorded it. */
  public record EchoOutcome(UUID operationId, String text, String provider) {}

  /**
   * Sends {@code text} through the engine and returns what came back. The operation ends as {@code
   * SUCCEEDED}, {@code CANCELLED} or {@code FAILED} with the error code.
   *
   * @param onToken receives each streamed token, on the calling thread
   */
  public EchoOutcome echo(String text, Consumer<String> onToken) {
    ThreadGuard.requireNotUiThread("engine echo");
    if (text == null || text.isEmpty() || text.length() > MAX_TEXT_LENGTH) {
      throw new IllegalArgumentException("Text must have 1 to " + MAX_TEXT_LENGTH + " characters");
    }
    OperationInfo operation = operations.create(null, OPERATION_TYPE, null, null);
    UUID id = operation.id();
    operations.start(id);
    try {
      ResultEvent result =
          engine
              .client()
              .echo(
                  new EchoRequest(id, text, null),
                  event -> {
                    if (event instanceof TokenEvent token) {
                      onToken.accept(token.text());
                    }
                  });
      Object echoed = result.payload().get("text");
      if (!(echoed instanceof String echoedText)) {
        throw new EngineException(ErrorCode.OUTPUT_INVALID, "echo result has no text");
      }
      operations.succeed(id);
      return new EchoOutcome(id, echoedText, result.provenance().provider());
    } catch (EngineUnavailableException e) {
      operations.fail(id, "ENGINE_UNAVAILABLE", e.getMessage());
      throw e;
    } catch (EngineException e) {
      if (e.code() == ErrorCode.CANCELLED) {
        operations.cancel(id);
      } else {
        operations.fail(id, e.code().name(), e.getMessage());
      }
      throw e;
    }
  }
}
