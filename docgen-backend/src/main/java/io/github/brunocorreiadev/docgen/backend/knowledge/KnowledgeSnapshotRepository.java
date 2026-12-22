package io.github.brunocorreiadev.docgen.backend.knowledge;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface KnowledgeSnapshotRepository extends JpaRepository<KnowledgeSnapshot, UUID> {}
