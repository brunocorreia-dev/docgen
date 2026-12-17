package io.github.brunocorreiadev.docgen.backend.documents;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.brunocorreiadev.docgen.backend.BackendContext;
import io.github.brunocorreiadev.docgen.backend.ai.AiTestBackend;
import io.github.brunocorreiadev.docgen.backend.files.WriteRefusedException;
import io.github.brunocorreiadev.docgen.backend.files.WriteRefusedException.Problem;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectInfo;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectService;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Generation, versions, difference and the authorized ways out to the disk (EP07, D-21). */
class DocumentServiceTest {

  @TempDir Path temp;

  private static Problem problemOf(Runnable action) {
    try {
      action.run();
    } catch (WriteRefusedException e) {
      return e.problem();
    }
    throw new AssertionError("write was not refused");
  }

  @Test
  void generatesEditsAppliesImportsAndExports() throws IOException {
    Path repo = Files.createDirectories(temp.resolve("repo"));
    Files.writeString(
        repo.resolve("pom.xml"), "<project><artifactId>sample</artifactId></project>");
    Files.writeString(repo.resolve("README.md"), "# Old readme\n");
    Path exports = Files.createDirectories(temp.resolve("exports"));
    try (BackendContext backend = AiTestBackend.start(temp.resolve("data"))) {
      ProjectService projects = backend.bean(ProjectService.class);
      ProjectInfo project = projects.create("Sample", repo.toString());
      DocumentService documents = backend.bean(DocumentService.class);

      DocumentVersionInfo generated =
          documents
              .generate(project.id(), DocumentKind.README, null, null)
              .result()
              .orTimeout(30, TimeUnit.SECONDS)
              .join();

      assertThat(generated.number()).isEqualTo(1);
      assertThat(generated.source()).isEqualTo(VersionSource.GENERATED);
      assertThat(generated.promptVersion()).isEqualTo("readme-v1");
      assertThat(documents.content(generated.id())).startsWith("# ");
      assertThat(Files.readString(repo.resolve("README.md"))).isEqualTo("# Old readme\n");
      DocumentInfo document = documents.documents(project.id()).getFirst();
      assertThat(document.targetPath()).isEqualTo("README.md");
      assertThat(document.latestVersion()).isEqualTo(1);

      DocumentVersionInfo edited = documents.edit(document.id(), 1, "# Sample\n\nEdited.\n");
      assertThat(edited.number()).isEqualTo(2);
      assertThatThrownBy(() -> documents.edit(document.id(), 1, "stale"))
          .isInstanceOf(IllegalStateException.class);
      assertThat(documents.versions(document.id()))
          .extracting(DocumentVersionInfo::number)
          .containsExactly(2, 1);
      // Listed without reading the content: the length still matches the saved text.
      assertThat(documents.versions(document.id()))
          .extracting(DocumentVersionInfo::length)
          .containsExactly(edited.length(), generated.length());
      assertThat(edited.length()).isEqualTo("# Sample\n\nEdited.\n".length());
      assertThat(documents.documents(project.id()).getFirst().latestVersion()).isEqualTo(2);
      assertThat(LineDiff.changed(documents.diff(generated.id(), edited.id()))).isTrue();

      ApplyPreview preview = documents.previewApply(edited.id());
      assertThat(preview.writeAllowed()).isFalse();
      assertThat(preview.currentText()).contains("# Old readme\n");
      assertThat(preview.diff())
          .extracting(LineDiff.Line::kind)
          .contains(LineDiff.Kind.REMOVED, LineDiff.Kind.ADDED);
      String reviewed = preview.currentSha256().orElseThrow();
      assertThat(problemOf(() -> documents.apply(edited.id(), reviewed, true)))
          .isEqualTo(Problem.WRITE_NOT_ALLOWED);

      projects.setRepositoryWriteAllowed(project.id(), true);
      assertThat(problemOf(() -> documents.apply(edited.id(), reviewed, false)))
          .isEqualTo(Problem.NOT_CONFIRMED);
      Files.writeString(repo.resolve("README.md"), "# Changed meanwhile\n");
      assertThat(problemOf(() -> documents.apply(edited.id(), reviewed, true)))
          .isEqualTo(Problem.CONFLICT);

      ApplyPreview fresh = documents.previewApply(edited.id());
      documents.apply(edited.id(), fresh.currentSha256().orElseThrow(), true);
      assertThat(Files.readString(repo.resolve("README.md"))).isEqualTo("# Sample\n\nEdited.\n");
      assertThat(documents.previewApply(edited.id()).unchanged()).isTrue();
      assertThat(documents.versions(document.id()).getFirst().appliedAt()).isNotNull();

      assertThat(documents.importFromRepository(document.id())).isEmpty();
      Files.writeString(repo.resolve("README.md"), "# Sample\n\nEdited in the repository.\n");
      DocumentVersionInfo imported = documents.importFromRepository(document.id()).orElseThrow();
      assertThat(imported.source()).isEqualTo(VersionSource.IMPORTED);
      assertThat(imported.number()).isEqualTo(3);

      assertThat(documents.existingExport(imported.id(), exports)).isEmpty();
      documents.export(imported.id(), exports, null, true);
      assertThat(Files.readString(exports.resolve("README.md")))
          .isEqualTo("# Sample\n\nEdited in the repository.\n");
      assertThat(problemOf(() -> documents.export(imported.id(), exports, null, true)))
          .isEqualTo(Problem.CONFLICT);
      String existing = documents.existingExport(imported.id(), exports).orElseThrow();
      documents.export(edited.id(), exports, existing, true);
      assertThat(Files.readString(exports.resolve("README.md"))).isEqualTo("# Sample\n\nEdited.\n");
    }
  }
}
