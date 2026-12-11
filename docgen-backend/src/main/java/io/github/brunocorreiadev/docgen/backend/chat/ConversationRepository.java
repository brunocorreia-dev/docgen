package io.github.brunocorreiadev.docgen.backend.chat;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface ConversationRepository extends JpaRepository<Conversation, UUID> {

  List<Conversation> findByProjectIdOrderByUpdatedAtDesc(UUID projectId);
}
