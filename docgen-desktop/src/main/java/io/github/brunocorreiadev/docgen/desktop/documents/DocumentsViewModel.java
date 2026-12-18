package io.github.brunocorreiadev.docgen.desktop.documents;

import io.github.brunocorreiadev.docgen.backend.ai.AiTicket;
import io.github.brunocorreiadev.docgen.backend.documents.ApplyPreview;
import io.github.brunocorreiadev.docgen.backend.documents.DocumentInfo;
import io.github.brunocorreiadev.docgen.backend.documents.DocumentKind;
import io.github.brunocorreiadev.docgen.backend.documents.DocumentVersionInfo;
import io.github.brunocorreiadev.docgen.backend.documents.LineDiff;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ProgressEvent;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.StreamEvent;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectInfo;
import io.github.brunocorreiadev.docgen.desktop.i18n.Messages;
import io.github.brunocorreiadev.docgen.desktop.shell.ShellViewModel;
import io.github.brunocorreiadev.docgen.desktop.ui.AsyncViewModel;
import io.github.brunocorreiadev.docgen.desktop.ui.Latest;
import io.github.brunocorreiadev.docgen.desktop.ui.UiTaskRunner;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.Predicate;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;

/**
 * The documents area (EP07): generate a README or ARCHITECTURE document, read it rendered safely,
 * edit it, compare versions, and write it into the repository or a folder, each write only after
 * the user saw the difference and confirmed.
 */
public final class DocumentsViewModel extends AsyncViewModel {

  /** What this area needs from the backend; {@code DocumentService} in the app. */
  public interface Backend {
    AiTicket<DocumentVersionInfo> generate(
        UUID projectId, DocumentKind kind, Consumer<StreamEvent> onEvent);

    List<DocumentInfo> documents(UUID projectId);

    List<DocumentVersionInfo> versions(UUID documentId);

    String content(UUID versionId);

    DocumentVersionInfo edit(UUID documentId, int basedOn, String content);

    List<LineDiff.Line> diff(UUID fromVersionId, UUID toVersionId);

    ApplyPreview previewApply(UUID versionId);

    /**
     * Writes the version into the repository.
     *
     * @return the version that now holds the file it replaced, if one was made (ADR 0010)
     */
    Optional<DocumentVersionInfo> apply(UUID versionId, String expectedSha256, boolean confirmed);

    Optional<String> existingExport(UUID versionId, Path directory);

    Path export(UUID versionId, Path directory, String expectedSha256, boolean confirmed);

    Optional<DocumentVersionInfo> importFromRepository(UUID documentId);

    boolean cancel(UUID operationId);
  }

  /** What the user is asked before an export: where, and whether a file is replaced. */
  public record ExportQuestion(Path directory, String fileName, boolean replaces) {}

  private final Backend backend;
  private final ShellViewModel shell;
  private final Latest loads = new Latest();

  private final ObjectProperty<DocumentKind> kind =
      new SimpleObjectProperty<>(this, "kind", DocumentKind.README);
  private final ObjectProperty<DocumentInfo> document =
      new SimpleObjectProperty<>(this, "document");
  private final ObservableList<DocumentVersionInfo> versions = FXCollections.observableArrayList();
  private final ObjectProperty<DocumentVersionInfo> selected =
      new SimpleObjectProperty<>(this, "selected");
  private final StringProperty content = new SimpleStringProperty(this, "content", "");
  private final StringProperty editor = new SimpleStringProperty(this, "editor", "");
  private final StringProperty diff = new SimpleStringProperty(this, "diff", "");
  private final StringProperty progress = new SimpleStringProperty(this, "progress", "");
  private final ObjectProperty<UUID> generating = new SimpleObjectProperty<>(this, "generating");

  public DocumentsViewModel(
      Backend backend, ShellViewModel shell, UiTaskRunner runner, Messages messages) {
    super(runner, messages);
    this.backend = Objects.requireNonNull(backend, "backend");
    this.shell = Objects.requireNonNull(shell, "shell");
    shell.currentProjectProperty().addListener((obs, old, now) -> load());
    kind.addListener((obs, old, now) -> load());
  }

  /** Reads the current project's document of the chosen kind and its versions. */
  public CompletableFuture<Void> load() {
    return load(null);
  }

  private CompletableFuture<Void> load(UUID selectVersion) {
    ProjectInfo project = shell.currentProject();
    DocumentKind wanted = kind.get();
    long load = loads.start();
    if (project == null) {
      showVersions(null, List.of(), null);
      return CompletableFuture.completedFuture(null);
    }
    return call(
        () -> {
          Optional<DocumentInfo> found =
              backend.documents(project.id()).stream()
                  .filter(info -> info.kind() == wanted)
                  .findFirst();
          List<DocumentVersionInfo> list =
              found.map(info -> backend.versions(info.id())).orElse(List.of());
          return new Loaded(found.orElse(null), list);
        },
        loaded -> {
          // Dropped when the user moved to another project or kind meanwhile.
          if (loads.isLatest(load)
              && project.equals(shell.currentProject())
              && wanted == kind.get()) {
            showVersions(loaded.document(), loaded.versions(), selectVersion);
          }
        });
  }

  private record Loaded(DocumentInfo document, List<DocumentVersionInfo> versions) {}

  private void showVersions(DocumentInfo info, List<DocumentVersionInfo> list, UUID selectVersion) {
    document.set(info);
    versions.setAll(list);
    DocumentVersionInfo choice =
        list.stream()
            .filter(version -> version.id().equals(selectVersion))
            .findFirst()
            .orElse(list.isEmpty() ? null : list.getFirst());
    select(choice);
  }

  /** Shows a version, and its difference from the version before it. */
  public CompletableFuture<Void> select(DocumentVersionInfo version) {
    selected.set(version);
    if (version == null) {
      content.set("");
      editor.set("");
      diff.set("");
      return CompletableFuture.completedFuture(null);
    }
    Optional<DocumentVersionInfo> previous =
        versions.stream().filter(other -> other.number() == version.number() - 1).findFirst();
    return call(
        () ->
            new Shown(
                backend.content(version.id()),
                previous.map(before -> backend.diff(before.id(), version.id()))),
        shown -> {
          if (!version.equals(selected.get())) {
            return;
          }
          content.set(shown.content());
          editor.set(shown.content());
          diff.set(
              shown
                  .diff()
                  .map(DocumentsViewModel::diffText)
                  .orElse(messages.get("documents.diff.first")));
        });
  }

  private record Shown(String content, Optional<List<LineDiff.Line>> diff) {}

  /** A unified-diff-like text: "+ " added, "- " removed, " " unchanged. */
  public static String diffText(List<LineDiff.Line> lines) {
    StringBuilder text = new StringBuilder();
    for (LineDiff.Line line : lines) {
      text.append(
              switch (line.kind()) {
                case ADDED -> "+ ";
                case REMOVED -> "- ";
                case SAME -> "  ";
              })
          .append(line.text())
          .append('\n');
    }
    return text.toString();
  }

  /** Generates a new version with the model; nothing is written to the repository. */
  public CompletableFuture<Void> generate() {
    ProjectInfo project = shell.currentProject();
    if (project == null || generating.get() != null) {
      return CompletableFuture.completedFuture(null);
    }
    DocumentKind wanted = kind.get();
    progress.set(messages.get("analysis.preparing"));
    return call(
        () ->
            backend.generate(
                project.id(),
                wanted,
                event -> {
                  if (event instanceof ProgressEvent step) {
                    runner.onUi(
                        () -> progress.set(messages.format("analysis.stage", step.stage())));
                  }
                }),
        ticket -> {
          generating.set(ticket.operationId());
          progress.set(messages.get("analysis.queued"));
          runner.await(
              ticket.result(),
              version -> {
                generating.set(null);
                progress.set("");
                showInfo(messages.format("documents.generated", version.number()));
                load(version.id());
              },
              error -> {
                generating.set(null);
                progress.set("");
                showError(error);
              });
        },
        error -> progress.set(""));
  }

  public CompletableFuture<Void> cancel() {
    UUID id = generating.get();
    return id == null
        ? CompletableFuture.completedFuture(null)
        : call(() -> backend.cancel(id), cancelled -> {});
  }

  /** Saves the editor's text as a new version, based on the newest one. */
  public CompletableFuture<Void> saveEdit() {
    DocumentInfo info = document.get();
    if (info == null || versions.isEmpty()) {
      return CompletableFuture.completedFuture(null);
    }
    String text = editor.get();
    if (text.equals(content.get())) {
      showInfo(messages.get("documents.edit.unchanged"));
      return CompletableFuture.completedFuture(null);
    }
    int basedOn = versions.getFirst().number();
    return call(
        () -> backend.edit(info.id(), basedOn, text),
        saved -> {
          showInfo(messages.format("documents.edit.saved", saved.number()));
          load(saved.id());
        });
  }

  /**
   * Shows the user what applying the selected version changes, and writes it only if {@code
   * confirm} answers yes. The file must still be what the preview showed.
   */
  public CompletableFuture<Void> apply(Predicate<ApplyPreview> confirm) {
    DocumentVersionInfo version = selected.get();
    if (version == null) {
      return CompletableFuture.completedFuture(null);
    }
    return call(
        () -> backend.previewApply(version.id()),
        preview -> {
          if (!preview.writeAllowed()) {
            showInfo(messages.get("documents.apply.not-allowed"));
            return;
          }
          if (preview.unchanged()) {
            showInfo(messages.get("documents.apply.unchanged"));
            return;
          }
          if (!confirm.test(preview)) {
            showInfo(messages.get("documents.apply.declined"));
            return;
          }
          String expected = preview.currentSha256().orElse(null);
          call(
              () -> backend.apply(version.id(), expected, true),
              kept -> {
                showInfo(
                    kept.map(previous ->
                            messages.format(
                                "documents.apply.done.kept",
                                preview.targetPath(),
                                previous.number()))
                        .orElseGet(
                            () -> messages.format("documents.apply.done", preview.targetPath())));
                load(version.id());
              });
        });
  }

  /** Writes the selected version into {@code directory}, after {@code confirm} answers yes. */
  public CompletableFuture<Void> export(Path directory, Predicate<ExportQuestion> confirm) {
    DocumentVersionInfo version = selected.get();
    if (version == null || directory == null) {
      return CompletableFuture.completedFuture(null);
    }
    String fileName = kind.get().fileName();
    return call(
        () -> backend.existingExport(version.id(), directory),
        existing -> {
          if (!confirm.test(new ExportQuestion(directory, fileName, existing.isPresent()))) {
            return;
          }
          call(
              () -> backend.export(version.id(), directory, existing.orElse(null), true),
              written -> showInfo(messages.format("documents.export.done", written)));
        });
  }

  /** Reads the document's file back from the repository as a new version, if it changed (D-19). */
  public CompletableFuture<Void> importFromRepository() {
    DocumentInfo info = document.get();
    if (info == null) {
      return CompletableFuture.completedFuture(null);
    }
    return call(
        () -> backend.importFromRepository(info.id()),
        imported -> {
          if (imported.isEmpty()) {
            showInfo(messages.get("documents.import.nothing"));
          } else {
            showInfo(messages.format("documents.import.done", imported.get().number()));
            load(imported.get().id());
          }
        });
  }

  public ObjectProperty<DocumentKind> kindProperty() {
    return kind;
  }

  public ReadOnlyObjectProperty<DocumentInfo> documentProperty() {
    return document;
  }

  public ObservableList<DocumentVersionInfo> versions() {
    return versions;
  }

  public ReadOnlyObjectProperty<DocumentVersionInfo> selectedProperty() {
    return selected;
  }

  public ReadOnlyStringProperty contentProperty() {
    return content;
  }

  public StringProperty editorProperty() {
    return editor;
  }

  public ReadOnlyStringProperty diffProperty() {
    return diff;
  }

  public ReadOnlyStringProperty progressProperty() {
    return progress;
  }

  public ReadOnlyObjectProperty<UUID> generatingProperty() {
    return generating;
  }

  public ReadOnlyObjectProperty<ProjectInfo> currentProjectProperty() {
    return shell.currentProjectProperty();
  }
}
