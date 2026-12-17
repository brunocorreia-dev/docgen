package io.github.brunocorreiadev.docgen.desktop.settings;

import io.github.brunocorreiadev.docgen.backend.metrics.UsabilitySnapshot;
import io.github.brunocorreiadev.docgen.backend.metrics.UsabilitySnapshot.ModelStats;
import io.github.brunocorreiadev.docgen.desktop.i18n.Messages;
import io.github.brunocorreiadev.docgen.desktop.ui.AsyncViewModel;
import io.github.brunocorreiadev.docgen.desktop.ui.UiTaskRunner;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;

/**
 * Local usability and AI reliability summary shown in Settings (P1/P2/P6/P7).
 *
 * <p>Nothing leaves the machine automatically. The user can inspect the anonymized diagnostic JSON
 * in full before copying or exporting it, and can clear all stored metrics at any time.
 */
public final class DiagnosticsViewModel extends AsyncViewModel {

  public static final String EXPORT_FILE_NAME = "docgen-diagnostics.json";

  /** What this panel needs from the backend; {@code MetricsService} + {@code AuthorizedWriter}. */
  public interface Backend {
    UsabilitySnapshot snapshot();

    String exportJson();

    Optional<String> existingExport(Path directory);

    Path export(Path directory, String json, String expectedSha256, boolean confirmed);

    void clearAll();
  }

  private final Backend backend;
  private final ObjectProperty<UsabilitySnapshot> snapshot =
      new SimpleObjectProperty<>(this, "snapshot");
  private final ObservableList<ModelStats> models = FXCollections.observableArrayList();
  private final StringProperty summary = new SimpleStringProperty(this, "summary", "");
  private final StringProperty exportPreview = new SimpleStringProperty(this, "exportPreview", "");

  public DiagnosticsViewModel(Backend backend, UiTaskRunner runner, Messages messages) {
    super(runner, messages);
    this.backend = Objects.requireNonNull(backend, "backend");
  }

  public CompletableFuture<Void> refresh() {
    return call(backend::snapshot, this::show);
  }

  /** Builds the exact anonymized JSON report so the user can inspect it before exporting. */
  public CompletableFuture<Void> prepareExport() {
    clearMessage();
    return call(
        backend::exportJson,
        json -> {
          exportPreview.set(json);
          showInfo(messages.get("diagnostics.export.ready"));
        });
  }

  public CompletableFuture<Void> existingExport(
      Path directory, Consumer<Optional<String>> onResult) {
    return call(() -> backend.existingExport(directory), onResult);
  }

  /** Writes the reviewed anonymized JSON report into a user-chosen folder after confirmation. */
  public CompletableFuture<Void> export(Path directory, String expectedSha256, boolean confirmed) {
    String json = exportPreview.get();
    if (!confirmed || directory == null || json == null || json.isBlank()) {
      return CompletableFuture.completedFuture(null);
    }
    return call(
        () -> backend.export(directory, json, expectedSha256, true),
        written -> showInfo(messages.format("diagnostics.export.done", written)));
  }

  public CompletableFuture<Void> clear(boolean confirmed) {
    if (!confirmed) {
      return CompletableFuture.completedFuture(null);
    }
    return call(
        () -> {
          backend.clearAll();
          return backend.snapshot();
        },
        fresh -> {
          exportPreview.set("");
          show(fresh);
          showInfo(messages.get("diagnostics.cleared"));
        });
  }

  private void show(UsabilitySnapshot data) {
    snapshot.set(data);
    models.setAll(data.operations().byModel());
    summary.set(formatSummary(data));
  }

  String formatSummary(UsabilitySnapshot data) {
    StringBuilder out = new StringBuilder();
    UsabilitySnapshot.OnboardingSummary onboarding = data.onboarding();
    String startup =
        onboarding.medianStartupMs() == null
            ? messages.get("diagnostics.na")
            : onboarding.medianStartupMs() + " ms";
    out.append(
            messages.format(
                "diagnostics.summary.starts",
                onboarding.appStarts(),
                startup,
                onboarding.milestones().size()))
        .append('\n');

    UsabilitySnapshot.OperationsSummary ops = data.operations();
    out.append(
            messages.format(
                "diagnostics.summary.operations",
                ops.total(),
                ops.succeeded(),
                ops.cancelled(),
                ops.failed()))
        .append('\n');

    UsabilitySnapshot.QualitySummary q = data.quality();
    String adoption =
        q.docAdoptionRate() == null
            ? messages.get("diagnostics.na")
            : String.format(messages.locale(), "%.0f%%", q.docAdoptionRate());
    String editRatio =
        q.averageEditRatio() == null
            ? messages.get("diagnostics.na")
            : String.format(messages.locale(), "%.0f%%", q.averageEditRatio());
    out.append(
            messages.format(
                "diagnostics.summary.quality",
                q.docsGenerated(),
                q.docsApplied() + q.docsExported(),
                adoption,
                editRatio))
        .append('\n');

    if (!data.topFrictions().isEmpty()) {
      String top =
          data.topFrictions().stream()
              .limit(5)
              .map(f -> f.code() + " (" + f.count() + ")")
              .collect(Collectors.joining(", "));
      out.append(messages.format("diagnostics.summary.frictions", top));
    } else {
      out.append(messages.get("diagnostics.summary.frictions.none"));
    }
    return out.toString();
  }

  public ReadOnlyObjectProperty<UsabilitySnapshot> snapshotProperty() {
    return snapshot;
  }

  public ObservableList<ModelStats> models() {
    return models;
  }

  public ReadOnlyStringProperty summaryProperty() {
    return summary;
  }

  public ReadOnlyStringProperty exportPreviewProperty() {
    return exportPreview;
  }
}
