package io.github.brunocorreiadev.docgen.backend.chat;

import java.time.Instant;
import java.util.UUID;

public record ConversationInfo(
    UUID id, UUID projectId, String title, Instant createdAt, Instant updatedAt) {}
