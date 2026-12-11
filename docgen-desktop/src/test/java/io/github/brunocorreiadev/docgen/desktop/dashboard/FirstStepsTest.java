package io.github.brunocorreiadev.docgen.desktop.dashboard;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.brunocorreiadev.docgen.backend.ai.OllamaStatus;
import io.github.brunocorreiadev.docgen.backend.ai.OllamaStatus.State;
import io.github.brunocorreiadev.docgen.backend.operations.OperationInfo;
import io.github.brunocorreiadev.docgen.backend.operations.OperationState;
import io.github.brunocorreiadev.docgen.desktop.dashboard.FirstSteps.Step;
import io.github.brunocorreiadev.docgen.desktop.i18n.Messages;
import io.github.brunocorreiadev.docgen.desktop.shell.NavigationSection;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** The first-run path on the dashboard (Phase 08). */
class FirstStepsTest {

  private static final OllamaStatus UP = new OllamaStatus(State.AVAILABLE, "ollama", "0.9", null);
  private static final OllamaStatus DOWN =
      new OllamaStatus(State.UNAVAILABLE, "ollama", null, "not running");

  private static OperationInfo operation(String type, OperationState state) {
    return new OperationInfo(
        UUID.randomUUID(),
        UUID.randomUUID(),
        type,
        state,
        Instant.EPOCH,
        null,
        null,
        null,
        null,
        null,
        null);
  }

  @Test
  void aNewInstallationStartsWithOllama() {
    List<Step> steps = FirstSteps.of(null, 0, "", false, List.of());

    assertThat(steps).noneMatch(Step::done);
    assertThat(FirstSteps.next(steps))
        .get()
        .extracting(Step::key, Step::section)
        .containsExactly("ollama", NavigationSection.AI);
  }

  @Test
  void theNextStepFollowsWhatIsDone() {
    List<Step> steps = FirstSteps.of(UP, 2, "llama3.2:3b", true, List.of());

    assertThat(FirstSteps.next(steps))
        .get()
        .extracting(Step::key, Step::section)
        .containsExactly("analysis", NavigationSection.ANALYSIS);
  }

  @Test
  void onlySucceededOperationsCount() {
    List<OperationInfo> operations =
        List.of(
            operation("CODE_ANALYSIS", OperationState.FAILED),
            operation("DOCUMENT_GENERATION", OperationState.CANCELLED));

    List<Step> steps = FirstSteps.of(UP, 1, "m", true, operations);

    assertThat(FirstSteps.next(steps)).get().extracting(Step::key).isEqualTo("analysis");
  }

  @Test
  void thePathEndsWithAGeneratedDocument() {
    List<OperationInfo> operations =
        List.of(
            operation("CODE_ANALYSIS", OperationState.SUCCEEDED),
            operation("DOCUMENT_GENERATION", OperationState.SUCCEEDED));

    assertThat(FirstSteps.next(FirstSteps.of(UP, 1, "m", true, operations))).isEmpty();
    assertThat(FirstSteps.next(FirstSteps.of(DOWN, 1, "m", true, operations)))
        .get()
        .extracting(Step::key)
        .isEqualTo("ollama");
  }

  @Test
  void everyStepHasATextInEveryLocale() {
    for (Locale locale : Messages.SUPPORTED_LOCALES) {
      Messages messages = Messages.forLocale(locale);
      for (Step step : FirstSteps.of(null, 0, "", false, List.of())) {
        assertThat(messages.get("dashboard.step." + step.key())).isNotBlank();
      }
    }
  }
}
