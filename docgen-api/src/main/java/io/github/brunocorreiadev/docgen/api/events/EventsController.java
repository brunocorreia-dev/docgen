package io.github.brunocorreiadev.docgen.api.events;

import io.github.brunocorreiadev.docgen.api.security.ApiPrincipal;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * {@code GET /api/v1/events}: the domain events as Server-Sent Events (D-34). The stream itself is
 * {@link EventStreams}; this checks what must be refused before the first byte is sent, while an
 * error can still be a Problem Details response.
 */
@RestController
@RequestMapping("/api/v1/events")
class EventsController {

  private final EventStreams streams;
  private final TaskService tasks;

  EventsController(EventStreams streams, TaskService tasks) {
    this.streams = streams;
    this.tasks = tasks;
  }

  @GetMapping(produces = MediaType.TEXT_EVENT_STREAM_VALUE)
  void stream(
      @RequestParam(required = false) UUID taskId,
      @RequestHeader(name = "Last-Event-ID", required = false) String lastEventId,
      HttpServletRequest request,
      HttpServletResponse response) {
    if (taskId != null) {
      tasks.get(taskId); // an unknown task answers 404, not an empty stream forever
    }
    ApiPrincipal principal = (ApiPrincipal) request.getAttribute(ApiPrincipal.ATTRIBUTE);
    if (principal == null) {
      // The security filter authenticates every route but two, and this is not one of them.
      throw new IllegalStateException("Event stream without a principal");
    }
    streams.serve(principal, taskId, lastEventId, response);
  }
}
