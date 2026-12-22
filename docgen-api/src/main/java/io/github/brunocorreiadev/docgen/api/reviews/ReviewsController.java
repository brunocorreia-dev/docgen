package io.github.brunocorreiadev.docgen.api.reviews;

import io.github.brunocorreiadev.docgen.api.model.ReviewView;
import io.github.brunocorreiadev.docgen.backend.agents.Orchestrator;
import io.github.brunocorreiadev.docgen.backend.reviews.ReviewInfo;
import io.github.brunocorreiadev.docgen.backend.reviews.ReviewService;
import java.net.URI;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The {@code Reviews} resources: the reviews of what a task changed. The one at the end of an
 * execution happens by itself; asking for another never changes the task.
 */
@RestController
@RequestMapping("/api/v1/tasks/{taskId}/reviews")
class ReviewsController {

  private final ReviewService reviews;
  private final Orchestrator orchestrator;

  ReviewsController(ReviewService reviews, Orchestrator orchestrator) {
    this.reviews = reviews;
    this.orchestrator = orchestrator;
  }

  @GetMapping
  List<ReviewView> list(@PathVariable UUID taskId) {
    return reviews.list(taskId).stream().map(ReviewView::of).toList();
  }

  @GetMapping("/{number}")
  ReviewView get(@PathVariable UUID taskId, @PathVariable int number) {
    return ReviewView.of(reviews.get(taskId, number));
  }

  /** 201 with the review in {@code RUNNING}; {@code review.finished} says when it is over. */
  @PostMapping
  ResponseEntity<ReviewView> request(@PathVariable UUID taskId) {
    ReviewInfo asked = orchestrator.requestReview(taskId);
    return ResponseEntity.created(
            URI.create("/api/v1/tasks/" + taskId + "/reviews/" + asked.number()))
        .body(ReviewView.of(asked));
  }
}
