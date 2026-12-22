package io.github.brunocorreiadev.docgen.backend.reviews;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface ReviewRepository extends JpaRepository<Review, UUID> {

  List<Review> findByTaskIdOrderByNumberAsc(UUID taskId);

  Optional<Review> findTopByTaskIdOrderByNumberDesc(UUID taskId);

  Optional<Review> findByTaskIdAndNumber(UUID taskId, int number);

  List<Review> findByState(ReviewState state);

  Optional<Review> findTopByTaskIdAndStateAndRequestedTrueOrderByNumberAsc(
      UUID taskId, ReviewState state);
}
