package io.github.brunocorreiadev.docgen.backend.ai;

import io.github.brunocorreiadev.docgen.backend.engine.EngineClient;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.StreamEvent;
import java.util.UUID;
import java.util.function.Consumer;

/** The work of one AI operation, run by its lane once its turn comes. */
@FunctionalInterface
public interface EngineCall<T> {

  /**
   * @param operationId id to send to the engine, so that the operation can be cancelled
   * @param onEvent receives the stream events, on the lane's thread
   */
  T run(EngineClient client, UUID operationId, Consumer<StreamEvent> onEvent);
}
