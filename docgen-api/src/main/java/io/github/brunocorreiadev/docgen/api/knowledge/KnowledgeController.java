package io.github.brunocorreiadev.docgen.api.knowledge;

import io.github.brunocorreiadev.docgen.api.model.ArchitectureView;
import io.github.brunocorreiadev.docgen.api.model.DependencyListView;
import io.github.brunocorreiadev.docgen.api.model.SnippetResultView;
import io.github.brunocorreiadev.docgen.backend.knowledge.ArchitectureService;
import io.github.brunocorreiadev.docgen.backend.knowledge.SnippetQuery;
import io.github.brunocorreiadev.docgen.backend.knowledge.SnippetService;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The {@code Architecture} resources, on the same services as {@code docgen architecture} and
 * {@code docgen project search}.
 *
 * <p>Nothing here calls a model: the map and the search are deterministic. Everything read from the
 * repository goes through the file guardian, so no answer holds an ignored or sensitive file, and
 * secrets are already replaced.
 */
@RestController
@RequestMapping("/api/v1/projects/{projectId}")
class KnowledgeController {

  private final ArchitectureService architectures;
  private final SnippetService snippets;

  KnowledgeController(ArchitectureService architectures, SnippetService snippets) {
    this.architectures = architectures;
    this.snippets = snippets;
  }

  /**
   * The map, brought up to date first. It stays a GET with {@code refresh=true}: that only computes
   * again something the client could not tell apart from a cache.
   */
  @GetMapping("/architecture")
  ArchitectureView architecture(
      @PathVariable UUID projectId, @RequestParam(defaultValue = "false") boolean refresh) {
    return ArchitectureView.of(architectures.get(projectId, refresh));
  }

  /** One document, not pages: the map keeps at most 20 000 dependencies. */
  @GetMapping("/architecture/dependencies")
  DependencyListView dependencies(
      @PathVariable UUID projectId,
      @RequestParam(required = false) @Size(min = 1, max = 4096) String module) {
    return DependencyListView.of(architectures.dependencies(projectId, module));
  }

  @GetMapping("/snippets")
  SnippetResultView snippets(
      @PathVariable UUID projectId,
      @RequestParam @NotBlank @Size(max = SnippetQuery.MAX_TEXT_LENGTH) String q,
      @RequestParam(defaultValue = "" + SnippetQuery.DEFAULT_LIMIT)
          @Min(1)
          @Max(SnippetQuery.MAX_LIMIT)
          int limit,
      @RequestParam(defaultValue = "" + SnippetQuery.DEFAULT_TOKENS)
          @Min(SnippetQuery.MIN_TOKENS)
          @Max(SnippetQuery.MAX_TOKENS)
          int maxTokens) {
    return SnippetResultView.of(snippets.search(new SnippetQuery(projectId, q, limit, maxTokens)));
  }
}
