package io.github.brunocorreiadev.docgen.desktop.ai;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.brunocorreiadev.docgen.backend.ai.AiTicket;
import io.github.brunocorreiadev.docgen.backend.ai.HardwareInfo;
import io.github.brunocorreiadev.docgen.backend.ai.ModelFit;
import io.github.brunocorreiadev.docgen.backend.ai.OllamaStatus;
import io.github.brunocorreiadev.docgen.backend.ai.QueuedOperation;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ErrorCode;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.InferenceMetrics;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.InferenceTestResult;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ModelDetails;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ModelInfo;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ModelPullResult;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ProgressEvent;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.StreamEvent;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.TokenEvent;
import io.github.brunocorreiadev.docgen.backend.engine.EngineException;
import io.github.brunocorreiadev.docgen.desktop.support.ViewModelTestSupport;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class ModelsViewModelTest extends ViewModelTestSupport {

  private static final long GB = 1_000_000_000L;

  private final FakeModels backend = new FakeModels();
  private final ModelsViewModel vm = new ModelsViewModel(backend, runner, messages);

  @Test
  void showsOllamaTheMachineAndModelsWithTheirFit() throws Exception {
    vm.refresh().get(5, TimeUnit.SECONDS);

    assertThat(vm.ollamaTextProperty().get()).isEqualTo("Ollama available (version 0.13.0).");
    assertThat(vm.hardwareTextProperty().get())
        .contains("Memory: 16.0 GB in total, 8.0 GB free now")
        .contains("No graphics card");
    assertThat(vm.models())
        .extracting(row -> row.model().name() + ":" + row.fit())
        .containsExactly("small:latest:" + ModelFit.MEMORY, "huge:latest:" + ModelFit.TOO_LARGE);
    assertThat(vm.freeDiskText()).isEqualTo("50.0 GB");
  }

  @Test
  void anUnavailableOllamaListsNoModels() throws Exception {
    backend.status = new OllamaStatus(OllamaStatus.State.UNAVAILABLE, "ollama", null, "refused");

    vm.refresh().get(5, TimeUnit.SECONDS);

    assertThat(vm.ollamaTextProperty().get()).contains("did not answer");
    assertThat(vm.models()).isEmpty();
    assertThat(backend.installedCalls).isZero();
  }

  @Test
  void downloadsOnlyAfterConfirmationAndShowsProgress() throws Exception {
    vm.pullNameProperty().set("llama3.2:3b");

    vm.pull(false).get(5, TimeUnit.SECONDS);
    assertThat(backend.pulled).isEmpty();

    vm.pull(true).get(5, TimeUnit.SECONDS);
    assertThat(backend.pulled).containsExactly("llama3.2:3b");
    assertThat(vm.pullOperationProperty().get()).isEqualTo(backend.pullId);

    backend.pullEvents.accept(new ProgressEvent(backend.pullId, 1, "downloading", 42.0));
    assertThat(vm.pullProgressProperty().get()).isEqualTo(0.42);
    assertThat(vm.pullTextProperty().get()).isEqualTo("Downloading: downloading (42%)");

    backend.pullResult.complete(new ModelPullResult("llama3.2:3b", "success"));
    eventually(() -> vm.pullOperationProperty().get() == null);
    assertThat(vm.pullTextProperty().get()).isEqualTo("Model \"llama3.2:3b\" downloaded.");
  }

  @Test
  void theConfirmationNamesWhereTheModelComesFrom() {
    assertThat(ModelsViewModel.origin("llama3.2:3b")).isEqualTo("registry.ollama.ai");
    assertThat(ModelsViewModel.origin("someone/model:1b")).isEqualTo("registry.ollama.ai");
    assertThat(ModelsViewModel.origin("hf.co/org/model-GGUF:Q4_K_M")).isEqualTo("hf.co");
    assertThat(ModelsViewModel.origin("models.example.com/team/model"))
        .isEqualTo("models.example.com");

    vm.pullNameProperty().set("hf.co/org/model");
    assertThat(vm.pullOriginText()).contains("hf.co").contains("third-party");
    vm.pullNameProperty().set("llama3.2:3b");
    assertThat(vm.pullOriginText()).contains("registry.ollama.ai").contains("official");
  }

  @Test
  void refusesAnInvalidModelName() throws Exception {
    vm.pullNameProperty().set("bad name;rm");

    vm.pull(true).get(5, TimeUnit.SECONDS);

    assertThat(backend.pulled).isEmpty();
    assertThat(vm.messageProperty().get()).isEqualTo("Invalid model name.");
  }

  @Test
  void streamsTheInferenceTestAndCanBeCancelled() throws Exception {
    vm.refresh().get(5, TimeUnit.SECONDS);
    ModelsViewModel.ModelRow small = vm.models().getFirst();

    vm.inferenceTest(small).get(5, TimeUnit.SECONDS);
    backend.testEvents.accept(new TokenEvent(backend.testId, 1, "Hel"));
    backend.testEvents.accept(new TokenEvent(backend.testId, 2, "lo"));
    assertThat(vm.testOutputProperty().get()).isEqualTo("Hello");

    vm.cancelTest().get(5, TimeUnit.SECONDS);
    assertThat(backend.cancelled).containsExactly(backend.testId);
    backend.testResult.completeExceptionally(new EngineException(ErrorCode.CANCELLED, "cancelled"));
    eventually(() -> vm.testOperationProperty().get() == null);
    assertThat(vm.messageProperty().get()).isEqualTo("Operation cancelled.");
    assertThat(vm.messageIsErrorProperty().get()).isFalse();
  }

  @Test
  void reportsTheSpeedOfTheTest() throws Exception {
    vm.refresh().get(5, TimeUnit.SECONDS);
    vm.inferenceTest(vm.models().getFirst()).get(5, TimeUnit.SECONDS);

    backend.testResult.complete(
        new InferenceTestResult("Hello", new InferenceMetrics(2500, 100.0, 10, 20, 12.5)));

    eventually(() -> vm.testOperationProperty().get() == null);
    assertThat(vm.testMetricsProperty().get())
        .isEqualTo("Answered in 2.5 s, 12.5 tokens/s, 20 tokens generated.");
  }

  @Test
  void removesOnlyWhenConfirmedAndSetsTheDefault() throws Exception {
    vm.refresh().get(5, TimeUnit.SECONDS);
    ModelsViewModel.ModelRow huge = vm.models().get(1);

    vm.delete(huge, false).get(5, TimeUnit.SECONDS);
    assertThat(backend.deleted).isEmpty();
    vm.delete(huge, true).get(5, TimeUnit.SECONDS);
    assertThat(backend.deleted).containsExactly("huge:latest");
    // The list loads again in the background, and it is empty for a moment while it changes.
    eventually(() -> vm.models().size() == 1);

    vm.useAsDefault(vm.models().getFirst()).get(5, TimeUnit.SECONDS);
    assertThat(backend.defaultModel).isEqualTo("small:latest");
    assertThat(vm.defaultModelProperty().get()).isEqualTo("small:latest");
  }

  @Test
  void theDefaultChosenWhileTheListLoadsIsTheOneShown() throws Exception {
    vm.refresh().get(5, TimeUnit.SECONDS);
    ModelsViewModel.ModelRow small = vm.models().getFirst();
    CompletableFuture<Void> release = new CompletableFuture<>();
    backend.gate = release;
    vm.refresh();
    eventually(() -> backend.held);

    vm.useAsDefault(small).get(5, TimeUnit.SECONDS);
    release.complete(null);

    eventually(() -> !vm.busyProperty().get());
    assertThat(vm.defaultModelProperty().get()).isEqualTo("small:latest");
  }

  @Test
  void detailsShowTheLicenseOrSayThereIsNone() throws Exception {
    vm.refresh().get(5, TimeUnit.SECONDS);

    vm.showDetails(vm.models().getFirst()).get(5, TimeUnit.SECONDS);

    assertThat(vm.detailsTextProperty().get())
        .contains("Family llama, 3B parameters, Q4_K_M quantization, 2.0 GB on disk")
        .contains("Maximum context: 131,072 tokens")
        .contains("License (excerpt reported by the model):\nLLAMA 3.2 COMMUNITY LICENSE");
  }

  private static final class FakeModels implements ModelsViewModel.Backend {
    OllamaStatus status = new OllamaStatus(OllamaStatus.State.AVAILABLE, "ollama", "0.13.0", null);
    int installedCalls;
    final List<String> pulled = new ArrayList<>();
    final List<String> deleted = new ArrayList<>();
    final List<UUID> cancelled = new ArrayList<>();
    String defaultModel = "";
    final UUID pullId = UUID.randomUUID();
    final UUID testId = UUID.randomUUID();
    final CompletableFuture<ModelPullResult> pullResult = new CompletableFuture<>();
    final CompletableFuture<InferenceTestResult> testResult = new CompletableFuture<>();
    volatile Consumer<StreamEvent> pullEvents;
    volatile Consumer<StreamEvent> testEvents;
    // When set, a load waits for it with the default it has already read, and says so in held.
    volatile CompletableFuture<Void> gate;
    volatile boolean held;

    @Override
    public OllamaStatus status() {
      return status;
    }

    @Override
    public List<ModelInfo> installed() {
      installedCalls++;
      return Stream.of(
              new ModelInfo("small:latest", 2 * GB, null, "sha256:a", "llama", "3B", "Q4_K_M"),
              new ModelInfo("huge:latest", 40 * GB, null, "sha256:b", "llama", "70B", "Q4_K_M"))
          .filter(model -> !deleted.contains(model.name()))
          .toList();
    }

    @Override
    public ModelDetails details(String name) {
      return new ModelDetails(
          name,
          "llama",
          "3B",
          "Q4_K_M",
          131072,
          List.of("completion"),
          "LLAMA 3.2 COMMUNITY LICENSE");
    }

    @Override
    public HardwareInfo hardware() {
      return new HardwareInfo(
          "Test CPU", 4, 8, 16 * GB, 8 * GB, List.of(), OptionalLong.of(50 * GB));
    }

    @Override
    public AiTicket<ModelPullResult> pull(
        String name, boolean confirmed, Consumer<StreamEvent> onEvent) {
      pulled.add(name);
      pullEvents = onEvent;
      return new AiTicket<>(pullId, pullResult);
    }

    @Override
    public void delete(String name, boolean confirmed) {
      deleted.add(name);
    }

    @Override
    public AiTicket<InferenceTestResult> inferenceTest(String name, Consumer<StreamEvent> onEvent) {
      testEvents = onEvent;
      return new AiTicket<>(testId, testResult);
    }

    @Override
    public boolean cancel(UUID operationId) {
      cancelled.add(operationId);
      return true;
    }

    @Override
    public List<QueuedOperation> queue() {
      return List.of();
    }

    @Override
    public String defaultModel() {
      String read = defaultModel;
      if (gate != null) {
        held = true;
        gate.join();
      }
      return read;
    }

    @Override
    public void setDefaultModel(String name) {
      defaultModel = name;
    }
  }
}
