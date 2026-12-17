package io.github.brunocorreiadev.docgen.backend.metrics;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface UsageEventRepository extends JpaRepository<UsageEvent, UUID> {

  boolean existsByEventTypeAndCode(UsageEventType eventType, String code);

  Optional<UsageEvent> findFirstByEventTypeOrderByOccurredAtAsc(UsageEventType eventType);

  List<UsageEvent> findAllByOrderByOccurredAtAsc();

  long deleteByOccurredAtBefore(Instant cutoff);
}
