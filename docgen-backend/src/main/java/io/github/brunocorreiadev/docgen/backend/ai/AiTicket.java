package io.github.brunocorreiadev.docgen.backend.ai;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * A queued AI operation. {@code result} completes with the value, or exceptionally with an {@link
 * io.github.brunocorreiadev.docgen.backend.engine.EngineException} (code {@code CANCELLED} when it
 * was cancelled, queued or running) or {@link
 * io.github.brunocorreiadev.docgen.backend.engine.EngineUnavailableException}.
 */
public record AiTicket<T>(UUID operationId, CompletableFuture<T> result) {}
