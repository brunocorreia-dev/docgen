package io.github.brunocorreiadev.docgen.desktop.ai;

import io.github.brunocorreiadev.docgen.backend.ai.AiTicket;
import io.github.brunocorreiadev.docgen.backend.ai.HardwareInfo;
import io.github.brunocorreiadev.docgen.backend.ai.ModelFit;
import io.github.brunocorreiadev.docgen.backend.ai.OllamaStatus;
import io.github.brunocorreiadev.docgen.backend.ai.QueuedOperation;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.InferenceMetrics;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.InferenceTestResult;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ModelDetails;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ModelInfo;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ModelPullResult;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ProgressEvent;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.StreamEvent;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.TokenEvent;
import io.github.brunocorreiadev.docgen.backend.settings.Settings;
import io.github.brunocorreiadev.docgen.desktop.i18n.Messages;
import io.github.brunocorreiadev.docgen.desktop.ui.AsyncViewModel;
import io.github.brunocorreiadev.docgen.desktop.ui.Formats;
import io.github.brunocorreiadev.docgen.desktop.ui.Latest;
import io.github.brunocorreiadev.docgen.desktop.ui.SafeText;
import io.github.brunocorreiadev.docgen.desktop.ui.UiTaskRunner;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import javafx.beans.property.DoubleProperty;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.ReadOnlyDoubleProperty;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.SimpleDoubleProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;

/**
 * The AI area: whether Ollama answers, installed models with a fit estimate for this machine,
 * download and removal (both confirmed), a short inference test, the default model and the queue of
 * AI operations with cancellation (D-17, D-15, D-24).
 */
public final class ModelsViewModel extends AsyncViewModel {

  /** What this area needs from the backend; {@code ModelService} and friends in the app. */
  public interface Backend {
    OllamaStatus status();

    List<ModelInfo> installed();

    ModelDetails details(String name);

    HardwareInfo hardware();

    AiTicket<ModelPullResult> pull(String name, boolean confirmed, Consumer<StreamEvent> onEvent);

    void delete(String name, boolean confirmed);

    AiTicket<InferenceTestResult> inferenceTest(String name, Consumer<StreamEvent> onEvent);

    boolean cancel(UUID operationId);

    List<QueuedOperation> queue();

    String defaultModel();

    void setDefaultModel(String name);
  }

  /** An installed model and whether it fits this machine. */
  public record ModelRow(ModelInfo model, ModelFit fit) {}

  private final Backend backend;
  private final Latest loads = new Latest();
  // A choice counts as well: a load that began before it may have read the default of before.
  private final Latest defaults = new Latest();

  private final ObjectProperty<OllamaStatus> ollama = new SimpleObjectProperty<>(this, "ollama");
  private final StringProperty ollamaText = new SimpleStringProperty(this, "ollamaText", "");
  private final StringProperty hardwareText = new SimpleStringProperty(this, "hardwareText", "");
  private final ObservableList<ModelRow> models = FXCollections.observableArrayList();
  private final ObservableList<QueuedOperation> queue = FXCollections.observableArrayList();
  private final StringProperty defaultModel = new SimpleStringProperty(this, "defaultModel", "");
  private final StringProperty detailsText = new SimpleStringProperty(this, "detailsText", "");
  static final String OLLAMA_REGISTRY = "registry.ollama.ai";

  private final StringProperty pullName = new SimpleStringProperty(this, "pullName", "");
  private final StringProperty pullText = new SimpleStringProperty(this, "pullText", "");
  private final DoubleProperty pullProgress = new SimpleDoubleProperty(this, "pullProgress", 0);
  private final ObjectProperty<UUID> pullOperation =
      new SimpleObjectProperty<>(this, "pullOperation");
  private final StringProperty testOutput = new SimpleStringProperty(this, "testOutput", "");
  private final StringProperty testMetrics = new SimpleStringProperty(this, "testMetrics", "");
  private final ObjectProperty<UUID> testOperation =
      new SimpleObjectProperty<>(this, "testOperation");
  private HardwareInfo hardware;

  public ModelsViewModel(Backend backend, UiTaskRunner runner, Messages messages) {
    super(runner, messages);
    this.backend = Objects.requireNonNull(backend, "backend");
  }

  /** Reads the Ollama status, the machine, the installed models and the default model. */
  public CompletableFuture<Void> refresh() {
    long load = loads.start();
    long defaultRead = defaults.start();
    return call(
        () -> {
          OllamaStatus status = backend.status();
          HardwareInfo machine = backend.hardware();
          List<ModelInfo> installed = status.available() ? backend.installed() : List.of();
          return new Snapshot(status, machine, installed, backend.defaultModel());
        },
        snapshot -> {
          if (loads.isLatest(load)) {
            show(snapshot);
            if (defaults.isLatest(defaultRead)) {
              defaultModel.set(snapshot.defaultModel());
            }
          }
        });
  }

  private record Snapshot(
      OllamaStatus status, HardwareInfo hardware, List<ModelInfo> installed, String defaultModel) {}

  private void show(Snapshot snapshot) {
    hardware = snapshot.hardware();
    ollama.set(snapshot.status());
    ollamaText.set(describe(snapshot.status()));
    hardwareText.set(describe(snapshot.hardware()));
    List<ModelRow> rows = new ArrayList<>();
    for (ModelInfo model : snapshot.installed()) {
      rows.add(new ModelRow(model, ModelFit.of(model.sizeBytes(), snapshot.hardware())));
    }
    models.setAll(rows);
  }

  private String describe(OllamaStatus status) {
    return switch (status.state()) {
      case AVAILABLE ->
          messages.format("ai.ollama.available", Objects.toString(status.version(), "?"));
      case UNAVAILABLE -> messages.get("ai.ollama.unavailable");
      case ENGINE_UNAVAILABLE -> messages.get("ai.ollama.engine-unavailable");
    };
  }

  private String describe(HardwareInfo machine) {
    var locale = messages.locale();
    List<String> lines = new ArrayList<>();
    lines.add(
        messages.format(
            "ai.hardware.processor",
            machine.processor().isBlank()
                ? messages.get("ai.hardware.unknown")
                : machine.processor(),
            machine.physicalCores(),
            machine.logicalCores()));
    lines.add(
        messages.format(
            "ai.hardware.memory",
            Formats.bytes(machine.totalMemoryBytes(), locale),
            Formats.bytes(machine.availableMemoryBytes(), locale)));
    if (machine.gpus().isEmpty()) {
      lines.add(messages.get("ai.hardware.no-gpu"));
    }
    for (HardwareInfo.Gpu gpu : machine.gpus()) {
      lines.add(
          gpu.vramBytes().isPresent()
              ? messages.format(
                  "ai.hardware.gpu", gpu.name(), Formats.bytes(gpu.vramBytes().getAsLong(), locale))
              : messages.format("ai.hardware.gpu.no-memory", gpu.name()));
    }
    machine
        .freeDiskBytes()
        .ifPresent(
            free -> lines.add(messages.format("ai.hardware.disk", Formats.bytes(free, locale))));
    return String.join("\n", lines);
  }

  /** Free disk space for the download confirmation; empty text when unknown. */
  public String freeDiskText() {
    return hardware == null || hardware.freeDiskBytes().isEmpty()
        ? messages.get("ai.hardware.unknown")
        : Formats.bytes(hardware.freeDiskBytes().getAsLong(), messages.locale());
  }

  /**
   * Where Ollama will download a model from, read from its name as Ollama reads it ({@code
   * [host/][namespace/]model[:tag]}): a name with three parts names its registry host, any other
   * comes from Ollama's own registry (T-25).
   */
  public static String origin(String name) {
    String[] parts = name == null ? new String[0] : name.strip().split("/", -1);
    return parts.length >= 3 && !parts[0].isEmpty() ? parts[0] : OLLAMA_REGISTRY;
  }

  /** The origin of the model named for download, as the confirmation shows it. */
  public String pullOriginText() {
    String origin = origin(pullName.get());
    return SafeText.name(
        origin.equals(OLLAMA_REGISTRY)
            ? messages.format("ai.pull.origin.ollama", origin)
            : messages.format("ai.pull.origin.other", origin));
  }

  public CompletableFuture<Void> showDetails(ModelRow row) {
    if (row == null) {
      detailsText.set("");
      return CompletableFuture.completedFuture(null);
    }
    String name = row.model().name();
    return call(() -> backend.details(name), details -> detailsText.set(describe(row, details)));
  }

  private String describe(ModelRow row, ModelDetails details) {
    List<String> lines = new ArrayList<>();
    lines.add(details.name());
    lines.add(
        messages.format(
            "ai.model.facts",
            Objects.toString(details.family(), "?"),
            Objects.toString(details.parameterSize(), "?"),
            Objects.toString(details.quantization(), "?"),
            Formats.bytes(row.model().sizeBytes(), messages.locale())));
    if (details.contextLength() != null) {
      lines.add(messages.format("ai.model.context", details.contextLength()));
    }
    if (details.capabilities() != null && !details.capabilities().isEmpty()) {
      lines.add(
          messages.format("ai.model.capabilities", String.join(", ", details.capabilities())));
    }
    lines.add(messages.get("ai.fit." + row.fit().name()));
    lines.add(
        details.licenseExcerpt() == null || details.licenseExcerpt().isBlank()
            ? messages.get("ai.model.no-license")
            : messages.format("ai.model.license", details.licenseExcerpt().strip()));
    return String.join("\n", lines);
  }

  /** Starts a download of the typed model name; the view asked the user first. */
  public CompletableFuture<Void> pull(boolean confirmed) {
    String name = pullName.get().strip();
    if (name.isEmpty() || !confirmed || pullOperation.get() != null) {
      return CompletableFuture.completedFuture(null);
    }
    if (!Settings.MODEL_NAME.matcher(name).matches()) {
      showInfo(messages.get("ai.pull.invalid-name"));
      return CompletableFuture.completedFuture(null);
    }
    pullProgress.set(-1);
    pullText.set(messages.format("ai.pull.queued", name));
    return call(
        () -> backend.pull(name, true, event -> runner.onUi(() -> pullEvent(event))),
        ticket -> {
          pullOperation.set(ticket.operationId());
          runner.await(
              ticket.result(),
              done -> {
                pullOperation.set(null);
                pullProgress.set(1);
                pullText.set(messages.format("ai.pull.done", done.name()));
                refresh();
              },
              error -> {
                pullOperation.set(null);
                pullProgress.set(0);
                pullText.set("");
                showError(error);
              });
        });
  }

  private void pullEvent(StreamEvent event) {
    if (event instanceof ProgressEvent progress) {
      pullProgress.set(progress.percent() == null ? -1 : progress.percent() / 100.0);
      pullText.set(
          progress.percent() == null
              ? messages.format("ai.pull.stage", progress.stage())
              : messages.format(
                  "ai.pull.percent",
                  progress.stage(),
                  Formats.number(progress.percent(), 1, messages.locale())));
    }
  }

  public CompletableFuture<Void> cancelPull() {
    return cancel(pullOperation.get());
  }

  public CompletableFuture<Void> delete(ModelRow row, boolean confirmed) {
    if (row == null || !confirmed) {
      return CompletableFuture.completedFuture(null);
    }
    String name = row.model().name();
    return call(
        () -> {
          backend.delete(name, true);
          return name;
        },
        removed -> {
          showInfo(messages.format("ai.model.removed", removed));
          detailsText.set("");
          refresh();
        });
  }

  /** Sends the fixed test prompt and shows the answer as it streams, then the speed. */
  public CompletableFuture<Void> inferenceTest(ModelRow row) {
    if (row == null || testOperation.get() != null) {
      return CompletableFuture.completedFuture(null);
    }
    testOutput.set("");
    testMetrics.set(messages.get("ai.test.waiting"));
    return call(
        () ->
            backend.inferenceTest(
                row.model().name(),
                event -> {
                  if (event instanceof TokenEvent token) {
                    runner.onUi(() -> testOutput.set(testOutput.get() + token.text()));
                  }
                }),
        ticket -> {
          testOperation.set(ticket.operationId());
          runner.await(
              ticket.result(),
              result -> {
                testOperation.set(null);
                testOutput.set(result.text());
                testMetrics.set(describe(result.metrics()));
              },
              error -> {
                testOperation.set(null);
                testMetrics.set("");
                showError(error);
              });
        });
  }

  private String describe(InferenceMetrics metrics) {
    var locale = messages.locale();
    String seconds = Formats.number(metrics.totalDurationMs() / 1000.0, 1, locale);
    return metrics.tokensPerSecond() == null
        ? messages.format("ai.test.metrics.time", seconds)
        : messages.format(
            "ai.test.metrics",
            seconds,
            Formats.number(metrics.tokensPerSecond(), 1, locale),
            metrics.completionTokens() == null ? "?" : metrics.completionTokens());
  }

  public CompletableFuture<Void> cancelTest() {
    return cancel(testOperation.get());
  }

  public CompletableFuture<Void> cancel(UUID operationId) {
    if (operationId == null) {
      return CompletableFuture.completedFuture(null);
    }
    return call(() -> backend.cancel(operationId), cancelled -> {});
  }

  public CompletableFuture<Void> useAsDefault(ModelRow row) {
    if (row == null) {
      return CompletableFuture.completedFuture(null);
    }
    String name = row.model().name();
    return call(
        () -> {
          backend.setDefaultModel(name);
          return name;
        },
        chosen -> {
          defaults.start();
          defaultModel.set(chosen);
          showInfo(messages.format("ai.model.default.set", chosen));
        });
  }

  /** Reads the queue again; the app calls it whenever the queue changes. */
  public CompletableFuture<Void> refreshQueue() {
    return runner.run(backend::queue, queue::setAll, error -> {});
  }

  public ReadOnlyObjectProperty<OllamaStatus> ollamaProperty() {
    return ollama;
  }

  public ReadOnlyStringProperty ollamaTextProperty() {
    return ollamaText;
  }

  public ReadOnlyStringProperty hardwareTextProperty() {
    return hardwareText;
  }

  public ObservableList<ModelRow> models() {
    return models;
  }

  public ObservableList<QueuedOperation> queue() {
    return queue;
  }

  public ReadOnlyStringProperty defaultModelProperty() {
    return defaultModel;
  }

  public ReadOnlyStringProperty detailsTextProperty() {
    return detailsText;
  }

  public StringProperty pullNameProperty() {
    return pullName;
  }

  public ReadOnlyStringProperty pullTextProperty() {
    return pullText;
  }

  public ReadOnlyDoubleProperty pullProgressProperty() {
    return pullProgress;
  }

  public ReadOnlyObjectProperty<UUID> pullOperationProperty() {
    return pullOperation;
  }

  public ReadOnlyStringProperty testOutputProperty() {
    return testOutput;
  }

  public ReadOnlyStringProperty testMetricsProperty() {
    return testMetrics;
  }

  public ReadOnlyObjectProperty<UUID> testOperationProperty() {
    return testOperation;
  }
}
