package io.github.brunocorreiadev.docgen.api.analyses;

import io.github.brunocorreiadev.docgen.api.model.AnalysisCreate;
import io.github.brunocorreiadev.docgen.api.model.AnalysisView;
import io.github.brunocorreiadev.docgen.backend.analysis.AnalysisInfo;
import io.github.brunocorreiadev.docgen.backend.analysis.AnalysisRuns;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The {@code Analyses} resources: the AI analysis of a project, the same one as {@code docgen
 * analyze}. A model takes minutes, so asking for one answers at once and the client follows it.
 */
@RestController
@RequestMapping("/api/v1/projects/{projectId}/analyses")
class AnalysesController {

  private final AnalysisRuns analyses;

  AnalysesController(AnalysisRuns analyses) {
    this.analyses = analyses;
  }

  @GetMapping
  List<AnalysisView> list(@PathVariable UUID projectId) {
    return analyses.list(projectId).stream().map(AnalysisView::of).toList();
  }

  /** 201 with the analysis in the queue; {@code analysis.state_changed} tells the rest. */
  @PostMapping
  ResponseEntity<AnalysisView> start(
      @PathVariable UUID projectId, @Valid @RequestBody AnalysisCreate body) {
    AnalysisInfo asked = analyses.start(projectId, body.model());
    return ResponseEntity.created(
            URI.create("/api/v1/projects/" + projectId + "/analyses/" + asked.id()))
        .body(AnalysisView.of(asked));
  }

  @GetMapping("/{analysisId}")
  AnalysisView get(@PathVariable UUID projectId, @PathVariable UUID analysisId) {
    return AnalysisView.of(analyses.get(projectId, analysisId));
  }

  /** 202: an analysis the engine is working on takes a moment to stop. */
  @PostMapping("/{analysisId}/cancel")
  ResponseEntity<AnalysisView> cancel(@PathVariable UUID projectId, @PathVariable UUID analysisId) {
    return ResponseEntity.accepted().body(AnalysisView.of(analyses.cancel(projectId, analysisId)));
  }
}
