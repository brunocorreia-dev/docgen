package io.github.brunocorreiadev.docgen.backend.requirements;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface RequirementReviewRepository extends JpaRepository<RequirementReview, UUID> {

  List<RequirementReview> findByProjectIdOrderByCreatedAtDesc(UUID projectId);

  Optional<RequirementReview> findFirstByProjectIdOrderByCreatedAtDesc(UUID projectId);
}
