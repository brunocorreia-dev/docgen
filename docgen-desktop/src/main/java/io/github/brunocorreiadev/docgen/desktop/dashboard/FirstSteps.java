package io.github.brunocorreiadev.docgen.desktop.dashboard;

import io.github.brunocorreiadev.docgen.backend.ai.OllamaStatus;
import io.github.brunocorreiadev.docgen.backend.analysis.AnalysisService;
import io.github.brunocorreiadev.docgen.backend.documents.DocumentService;
import io.github.brunocorreiadev.docgen.backend.operations.OperationInfo;
import io.github.brunocorreiadev.docgen.backend.operations.OperationState;
import io.github.brunocorreiadev.docgen.desktop.shell.NavigationSection;
import java.util.List;
import java.util.Optional;

/**
 * The first-run path (Phase 08): from Ollama to a first generated document, read from the state the
 * other areas already hold. Nothing here acts: each step only points to the area where the user
 * does it, and every download or write still asks there.
 */
public final class FirstSteps {

  /**
   * @param key message key suffix, {@code dashboard.step.<key>}
   * @param section the area where the user takes this step
   */
  public record Step(String key, boolean done, NavigationSection section) {}

  private FirstSteps() {}

  public static List<Step> of(
      OllamaStatus ollama,
      int installedModels,
      String defaultModel,
      boolean projectOpen,
      List<OperationInfo> operations) {
    return List.of(
        new Step("ollama", ollama != null && ollama.available(), NavigationSection.AI),
        new Step("model", installedModels > 0, NavigationSection.AI),
        new Step("default", defaultModel != null && !defaultModel.isBlank(), NavigationSection.AI),
        new Step("project", projectOpen, NavigationSection.PROJECTS),
        new Step(
            "analysis",
            succeeded(operations, AnalysisService.OPERATION_TYPE),
            NavigationSection.ANALYSIS),
        new Step(
            "document",
            succeeded(operations, DocumentService.OPERATION_TYPE),
            NavigationSection.DOCUMENTS));
  }

  /** The first step not done yet; empty when the path is complete. */
  public static Optional<Step> next(List<Step> steps) {
    return steps.stream().filter(step -> !step.done()).findFirst();
  }

  private static boolean succeeded(List<OperationInfo> operations, String type) {
    return operations != null
        && operations.stream()
            .anyMatch(operation ->
                type.equals(operation.type()) && operation.state() == OperationState.SUCCEEDED);
  }
}
