package io.github.brunocorreiadev.docgen.desktop.documents;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.brunocorreiadev.docgen.backend.ai.AiTicket;
import io.github.brunocorreiadev.docgen.backend.documents.ApplyPreview;
import io.github.brunocorreiadev.docgen.backend.documents.DocumentInfo;
import io.github.brunocorreiadev.docgen.backend.documents.DocumentKind;
import io.github.brunocorreiadev.docgen.backend.documents.DocumentVersionInfo;
import io.github.brunocorreiadev.docgen.backend.documents.LineDiff;
import io.github.brunocorreiadev.docgen.backend.documents.VersionSource;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.StreamEvent;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectInfo;
import io.github.brunocorreiadev.docgen.desktop.documents.DocumentsViewModel.ExportQuestion;
import io.github.brunocorreiadev.docgen.desktop.support.ViewModelTestSupport;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

class DocumentsViewModelTest extends ViewModelTestSupport {

  private final ProjectInfo app = project("app");
  private final FakeDocuments backend = new FakeDocuments();
  private final DocumentsViewModel vm = new DocumentsViewModel(backend, shell, runner, messages);

  @Test
  void generatesAVersionAndShowsIt() throws Exception {
    openProject();

    vm.generate().get(5, TimeUnit.SECONDS);
    assertThat(vm.generatingProperty().get()).isNotNull();
    backend.complete("# App\n\nFirst.\n");

    eventually(() -> vm.contentProperty().get().equals("# App\n\nFirst.\n"));
    assertThat(vm.versions()).hasSize(1);
    assertThat(vm.diffProperty().get()).startsWith("This is the first version");
    assertThat(vm.generatingProperty().get()).isNull();
  }

  @Test
  void savesAnEditAsANewVersionAndShowsTheDifference() throws Exception {
    openProject();
    backend.add(VersionSource.GENERATED, "# App\n\nFirst.\n");
    vm.load().get(5, TimeUnit.SECONDS);
    eventually(() -> !vm.contentProperty().get().isEmpty());

    vm.editorProperty().set("# App\n\nSecond.\n");
    vm.saveEdit();

    eventually(() -> vm.versions().size() == 2 && vm.diffProperty().get().contains("+ Second."));
    assertThat(vm.diffProperty().get()).isEqualTo("  # App\n  \n- First.\n+ Second.\n");
    assertThat(vm.selectedProperty().get().number()).isEqualTo(2);
  }

  @Test
  void appliesOnlyAfterTheUserSawTheDifference() throws Exception {
    openProject();
    backend.add(VersionSource.GENERATED, "# App\n");
    backend.writeAllowed = true;
    vm.load().get(5, TimeUnit.SECONDS);
    eventually(() -> vm.selectedProperty().get() != null);
    AtomicReference<ApplyPreview> shown = new AtomicReference<>();

    vm.apply(
            preview -> {
              shown.set(preview);
              return false;
            })
        .get(5, TimeUnit.SECONDS);
    assertThat(shown.get().targetPath()).isEqualTo("README.md");
    assertThat(backend.applied).isEmpty();
    assertThat(vm.messageProperty().get()).isEqualTo("Nothing was written.");

    vm.apply(preview -> true).get(5, TimeUnit.SECONDS);
    eventually(() -> !backend.applied.isEmpty());
    assertThat(backend.applied).containsExactly("sha-old");
    // ADR 0010: the user is told where the replaced file went, and can apply it back.
    eventually(() -> vm.messageProperty().get().contains("version 2"));
    assertThat(vm.messageProperty().get())
        .isEqualTo(
            "README.md written to the repository. The previous content is kept as version 2.");
  }

  @Test
  void aProjectWithoutWritePermissionIsToldToExportInstead() throws Exception {
    openProject();
    backend.add(VersionSource.GENERATED, "# App\n");
    vm.load().get(5, TimeUnit.SECONDS);
    eventually(() -> vm.selectedProperty().get() != null);

    vm.apply(preview -> true).get(5, TimeUnit.SECONDS);

    assertThat(backend.applied).isEmpty();
    assertThat(vm.messageProperty().get()).contains("use Export");
  }

  @Test
  void exportTellsWhenAFileIsReplaced() throws Exception {
    openProject();
    backend.add(VersionSource.GENERATED, "# App\n");
    backend.existingExport = Optional.of("sha-there");
    vm.load().get(5, TimeUnit.SECONDS);
    eventually(() -> vm.selectedProperty().get() != null);
    AtomicReference<ExportQuestion> asked = new AtomicReference<>();

    vm.export(
            Path.of("/exports"),
            question -> {
              asked.set(question);
              return true;
            })
        .get(5, TimeUnit.SECONDS);

    eventually(() -> backend.exported != null);
    assertThat(asked.get()).isEqualTo(new ExportQuestion(Path.of("/exports"), "README.md", true));
    assertThat(backend.exported).isEqualTo("sha-there");
  }

  @Test
  void diffTextMarksAddedAndRemovedLines() {
    assertThat(
            DocumentsViewModel.diffText(
                List.of(
                    new LineDiff.Line(LineDiff.Kind.SAME, "a", 1, 1),
                    new LineDiff.Line(LineDiff.Kind.REMOVED, "b", 2, 0),
                    new LineDiff.Line(LineDiff.Kind.ADDED, "c", 0, 2))))
        .isEqualTo("  a\n- b\n+ c\n");
  }

  private void openProject() {
    shell.setCurrentProject(app);
    eventually(() -> !vm.busyProperty().get());
  }

  private final class FakeDocuments implements DocumentsViewModel.Backend {
    final UUID documentId = UUID.randomUUID();
    final Map<UUID, DocumentVersionInfo> versions = new LinkedHashMap<>();
    final Map<UUID, String> contents = new LinkedHashMap<>();
    final List<String> applied = new ArrayList<>();
    boolean writeAllowed;
    Optional<String> existingExport = Optional.empty();
    volatile String exported;
    final CompletableFuture<DocumentVersionInfo> generation = new CompletableFuture<>();

    synchronized DocumentVersionInfo add(VersionSource source, String content) {
      DocumentVersionInfo version =
          new DocumentVersionInfo(
              UUID.randomUUID(),
              documentId,
              versions.size() + 1,
              source,
              "sha-" + versions.size(),
              content.length(),
              null,
              null,
              null,
              Instant.now(),
              null);
      versions.put(version.id(), version);
      contents.put(version.id(), content);
      return version;
    }

    void complete(String content) {
      generation.complete(add(VersionSource.GENERATED, content));
    }

    @Override
    public AiTicket<DocumentVersionInfo> generate(
        UUID projectId, DocumentKind kind, Consumer<StreamEvent> onEvent) {
      return new AiTicket<>(UUID.randomUUID(), generation);
    }

    @Override
    public synchronized List<DocumentInfo> documents(UUID projectId) {
      return versions.isEmpty()
          ? List.of()
          : List.of(
              new DocumentInfo(
                  documentId,
                  projectId,
                  DocumentKind.README,
                  "README.md",
                  Instant.now(),
                  Instant.now(),
                  versions.size()));
    }

    @Override
    public synchronized List<DocumentVersionInfo> versions(UUID id) {
      return new ArrayList<>(versions.values()).reversed();
    }

    @Override
    public synchronized String content(UUID versionId) {
      return contents.get(versionId);
    }

    @Override
    public DocumentVersionInfo edit(UUID id, int basedOn, String content) {
      return add(VersionSource.EDITED, content);
    }

    @Override
    public synchronized List<LineDiff.Line> diff(UUID from, UUID to) {
      return LineDiff.of(contents.get(from), contents.get(to));
    }

    @Override
    public synchronized ApplyPreview previewApply(UUID versionId) {
      return new ApplyPreview(
          versions.get(versionId),
          "README.md",
          Optional.of("sha-old"),
          Optional.of("old\n"),
          List.of(),
          writeAllowed);
    }

    @Override
    public synchronized Optional<DocumentVersionInfo> apply(
        UUID versionId, String expectedSha256, boolean confirmed) {
      applied.add(expectedSha256);
      return Optional.of(add(VersionSource.IMPORTED, "old\n"));
    }

    @Override
    public Optional<String> existingExport(UUID versionId, Path directory) {
      return existingExport;
    }

    @Override
    public Path export(UUID versionId, Path directory, String expectedSha256, boolean confirmed) {
      exported = expectedSha256;
      return directory.resolve("README.md");
    }

    @Override
    public Optional<DocumentVersionInfo> importFromRepository(UUID id) {
      return Optional.empty();
    }

    @Override
    public boolean cancel(UUID operationId) {
      return true;
    }
  }
}
