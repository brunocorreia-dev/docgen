package io.github.brunocorreiadev.docgen.backend.chat;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface ChatMessageRepository extends JpaRepository<ChatMessageEntity, UUID> {

  List<ChatMessageEntity> findByConversationIdOrderBySeqAsc(UUID conversationId);

  Optional<ChatMessageEntity> findFirstByConversationIdOrderBySeqDesc(UUID conversationId);
}
