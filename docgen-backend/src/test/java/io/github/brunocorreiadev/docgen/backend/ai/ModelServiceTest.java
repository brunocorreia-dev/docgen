package io.github.brunocorreiadev.docgen.backend.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.brunocorreiadev.docgen.backend.BackendContext;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ErrorCode;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.InferenceTestResult;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ModelInfo;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.StreamEvent;
import io.github.brunocorreiadev.docgen.backend.engine.EngineException;
import io.github.brunocorreiadev.docgen.backend.operations.OperationInfo;
import io.github.brunocorreiadev.docgen.backend.operations.OperationService;
import io.github.brunocorreiadev.docgen.backend.operations.OperationState;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Model management through the backend services (EP04). */
class ModelServiceTest {

  @TempDir Path temp;

  @Test
  void managesModelsWithConfirmationAndRecordsOperations() throws IOException {
    try (BackendContext backend = AiTestBackend.start(temp.resolve("data"))) {
      ModelService models = backend.bean(ModelService.class);

      assertThat(models.status().state()).isEqualTo(OllamaStatus.State.AVAILABLE);
      assertThat(models.installed()).extracting(ModelInfo::name).contains(AiTestBackend.MODEL);
      assertThat(models.details(AiTestBackend.MODEL).name()).isEqualTo(AiTestBackend.MODEL);
      assertThatThrownBy(() -> models.pull("new:1b", false, null))
          .isInstanceOf(ConfirmationRequiredException.class);
      assertThatThrownBy(() -> models.delete(AiTestBackend.MODEL, false))
          .isInstanceOf(ConfirmationRequiredException.class);
      assertThatThrownBy(() -> models.pull("bad name", true, null))
          .isInstanceOf(IllegalArgumentException.class);

      List<StreamEvent> progress = new CopyOnWriteArrayList<>();
      AiTicket<?> pull = models.pull("new:1b", true, progress::add);
      pull.result().orTimeout(30, TimeUnit.SECONDS).join();

      assertThat(progress).isNotEmpty();
      assertThat(models.installed()).extracting(ModelInfo::name).contains("new:1b");
      assertThat(models.delete("new:1b", true).status()).isEqualTo("deleted");
      assertThatThrownBy(() -> models.delete("new:1b", true))
          .isInstanceOfSatisfying(
              EngineException.class,
              e -> assertThat(e.code()).isEqualTo(ErrorCode.MODEL_NOT_FOUND));

      List<OperationInfo> history = backend.bean(OperationService.class).history(null);
      assertThat(history)
          .extracting(OperationInfo::type, OperationInfo::state)
          .contains(
              org.assertj.core.groups.Tuple.tuple(ModelService.PULL, OperationState.SUCCEEDED),
              org.assertj.core.groups.Tuple.tuple(ModelService.DELETE, OperationState.SUCCEEDED),
              org.assertj.core.groups.Tuple.tuple(ModelService.DELETE, OperationState.FAILED));
    }
  }

  @Test
  void inferenceTestAnswersWithMetrics() throws IOException {
    try (BackendContext backend = AiTestBackend.start(temp.resolve("data"))) {
      InferenceTestResult result =
          backend
              .bean(ModelService.class)
              .inferenceTest(AiTestBackend.MODEL, null)
              .result()
              .orTimeout(30, TimeUnit.SECONDS)
              .join();

      assertThat(result.text()).isNotBlank();
      assertThat(result.metrics().totalDurationMs()).isNotNegative();
    }
  }

  @Test
  void withTheEngineDownTheStatusSaysSo() throws IOException {
    try (BackendContext backend =
        BackendContext.start(
            temp.resolve("data"),
            "--docgen.engine.command=" + temp.resolve("missing"),
            "--docgen.engine.autostart=false")) {
      assertThat(backend.bean(ModelService.class).status().state())
          .isEqualTo(OllamaStatus.State.ENGINE_UNAVAILABLE);
    }
  }
}
