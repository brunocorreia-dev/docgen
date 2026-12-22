package io.github.brunocorreiadev.docgen.backend.reviews;

import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface ReviewFindingRepository extends JpaRepository<ReviewFinding, UUID> {

  List<ReviewFinding> findByReviewIdInOrderByPositionAsc(Collection<UUID> reviewIds);
}
