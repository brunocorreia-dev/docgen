package io.github.brunocorreiadev.docgen.backend.chat;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "chat_message")
class ChatMessageEntity {

  @Id private UUID id;

  @Column(name = "conversation_id", nullable = false)
  private UUID conversationId;

  @Column(nullable = false)
  private int seq;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 20)
  private ChatRole role;

  @Lob
  @Column(nullable = false)
  private String content;

  @Column(length = 200)
  private String model;

  @Column(name = "operation_id")
  private UUID operationId;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  protected ChatMessageEntity() {}

  ChatMessageEntity(
      UUID id,
      UUID conversationId,
      int seq,
      ChatRole role,
      String content,
      String model,
      UUID operationId,
      Instant createdAt) {
    this.id = id;
    this.conversationId = conversationId;
    this.seq = seq;
    this.role = role;
    this.content = content;
    this.model = model;
    this.operationId = operationId;
    this.createdAt = createdAt;
  }

  int seq() {
    return seq;
  }

  ChatMessageInfo toInfo() {
    return new ChatMessageInfo(
        id, conversationId, seq, role, content, model, operationId, createdAt);
  }
}
