package io.github.brunocorreiadev.docgen.backend.chat;

import java.time.Instant;
import java.util.UUID;

/**
 * A stored chat message.
 *
 * @param model operationId set for assistant messages
 */
public record ChatMessageInfo(
    UUID id,
    UUID conversationId,
    int seq,
    ChatRole role,
    String content,
    String model,
    UUID operationId,
    Instant createdAt) {}
