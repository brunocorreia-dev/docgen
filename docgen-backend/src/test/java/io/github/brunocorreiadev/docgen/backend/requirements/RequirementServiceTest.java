package io.github.brunocorreiadev.docgen.backend.requirements;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.brunocorreiadev.docgen.backend.BackendContext;
import io.github.brunocorreiadev.docgen.backend.ai.AiTestBackend;
import io.github.brunocorreiadev.docgen.backend.documents.DocumentInfo;
import io.github.brunocorreiadev.docgen.backend.documents.DocumentKind;
import io.github.brunocorreiadev.docgen.backend.documents.DocumentService;
import io.github.brunocorreiadev.docgen.backend.documents.DocumentVersionInfo;
import io.github.brunocorreiadev.docgen.backend.documents.VersionSource;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ReviewFinding;
import io.github.brunocorreiadev.docgen.backend.operations.OperationService;
import io.github.brunocorreiadev.docgen.backend.operations.OperationState;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectInfo;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectService;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RequirementServiceTest {

  @TempDir Path temp;

  private static RequirementInput login() {
    return new RequirementInput(
        "Login",
        "Users sign in with e-mail and password.",
        RequirementCategory.FUNCTIONAL,
        RequirementPriority.MUST);
  }

  private ProjectInfo project(BackendContext backend) throws IOException {
    Path repo = Files.createDirectories(temp.resolve("repo")).toRealPath();
    return backend.bean(ProjectService.class).create("Sample", repo.toString());
  }

  @Test
  void requirementsGetSequentialCodesThatAreNeverReused() throws IOException {
    try (BackendContext backend = BackendContext.start(temp.resolve("data"))) {
      RequirementService service = backend.bean(RequirementService.class);
      ProjectInfo project = project(backend);

      RequirementInfo first = service.create(project.id(), login());
      RequirementInfo second = service.create(project.id(), login());
      service.delete(second.id());
      RequirementInfo third = service.create(project.id(), login());

      assertThat(first.code()).isEqualTo("REQ-001");
      assertThat(first.status()).isEqualTo(RequirementStatus.DRAFT);
      assertThat(third.code()).isEqualTo("REQ-003");
      assertThat(service.list(project.id()))
          .extracting(RequirementInfo::code)
          .containsExactly("REQ-001", "REQ-003");
    }
  }

  @Test
  void editsAndApprovalAreStored() throws IOException {
    try (BackendContext backend = BackendContext.start(temp.resolve("data"))) {
      RequirementService service = backend.bean(RequirementService.class);
      ProjectInfo project = project(backend);
      RequirementInfo created = service.create(project.id(), login());

      service.update(
          created.id(),
          new RequirementInput(
              " Login with SSO ", "", RequirementCategory.FUNCTIONAL, RequirementPriority.SHOULD));
      service.setStatus(created.id(), RequirementStatus.APPROVED);

      RequirementInfo stored = service.list(project.id()).getFirst();
      assertThat(stored.title()).isEqualTo("Login with SSO");
      assertThat(stored.priority()).isEqualTo(RequirementPriority.SHOULD);
      assertThat(stored.status()).isEqualTo(RequirementStatus.APPROVED);
    }
  }

  @Test
  void invalidInputIsRefusedBeforeAnythingIsStored() {
    assertThatThrownBy(() ->
            new RequirementInput(" ", "", RequirementCategory.FUNCTIONAL, RequirementPriority.MUST))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            new RequirementInput(
                "x".repeat(201), "", RequirementCategory.FUNCTIONAL, RequirementPriority.MUST))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void requirementsMarkdownIsADocumentVersionReviewedLikeTheOthers() throws IOException {
    try (BackendContext backend = BackendContext.start(temp.resolve("data"))) {
      RequirementService service = backend.bean(RequirementService.class);
      DocumentService documents = backend.bean(DocumentService.class);
      ProjectInfo project = project(backend);
      service.create(project.id(), login());

      DocumentVersionInfo version = service.renderDocument(project.id()).orElseThrow();

      assertThat(version.source()).isEqualTo(VersionSource.RENDERED);
      assertThat(documents.content(version.id()))
          .startsWith("# Requisitos — Sample")
          .contains("## Requisitos funcionais", "### REQ-001 — Login", "Obrigatório (Must)");
      assertThat(documents.documents(project.id()))
          .extracting(DocumentInfo::kind)
          .containsExactly(DocumentKind.REQUIREMENTS);
      // Nothing changed: no new version.
      assertThat(service.renderDocument(project.id())).isEmpty();
      // REQUIREMENTS.md is not something the model writes.
      assertThatThrownBy(
              () -> documents.generate(project.id(), DocumentKind.REQUIREMENTS, null, null))
          .isInstanceOf(IllegalArgumentException.class);
      // Nothing was written to the repository.
      assertThat(project.repositoryPath().resolve("REQUIREMENTS.md")).doesNotExist();
    }
  }

  @Test
  void theModelReviewsTheRequirementsAndASuggestionBecomesADraftOnlyWhenAccepted()
      throws IOException {
    try (BackendContext backend = AiTestBackend.start(temp.resolve("data"))) {
      RequirementService service = backend.bean(RequirementService.class);
      ProjectInfo project = project(backend);
      service.create(project.id(), login());

      RequirementReviewInfo review =
          service.review(project.id(), null, null).result().orTimeout(30, TimeUnit.SECONDS).join();

      assertThat(review.promptVersion()).isEqualTo("requirements-review-v1");
      assertThat(review.model()).isEqualTo(AiTestBackend.MODEL);
      ReviewFinding finding = review.result().findings().getFirst();
      assertThat(finding.kind()).isEqualTo("gap");
      assertThat(finding.requirements()).containsExactly("REQ-001");
      assertThat(service.list(project.id())).hasSize(1);
      assertThat(service.latestReview(project.id())).contains(review);
      assertThat(backend.bean(OperationService.class).get(review.operationId()).state())
          .isEqualTo(OperationState.SUCCEEDED);

      RequirementInfo accepted = service.accept(project.id(), finding.suggestedRequirement());

      assertThat(accepted.code()).isEqualTo("REQ-002");
      assertThat(accepted.title()).isEqualTo("Password recovery");
      assertThat(accepted.status()).isEqualTo(RequirementStatus.DRAFT);
    }
  }

  @Test
  void aReviewNeedsAtLeastOneRequirement() throws IOException {
    try (BackendContext backend = AiTestBackend.start(temp.resolve("data"))) {
      ProjectInfo project = project(backend);
      assertThatThrownBy(
              () -> backend.bean(RequirementService.class).review(project.id(), null, null))
          .isInstanceOf(IllegalStateException.class);
    }
  }

  @Test
  void removingTheProjectRemovesItsRequirementsAndReviews() throws IOException {
    try (BackendContext backend = AiTestBackend.start(temp.resolve("data"))) {
      RequirementService service = backend.bean(RequirementService.class);
      ProjectInfo project = project(backend);
      service.create(project.id(), login());
      service.review(project.id(), null, null).result().orTimeout(30, TimeUnit.SECONDS).join();

      backend.bean(ProjectService.class).remove(project.id());

      assertThat(service.list(project.id())).isEmpty();
      assertThat(service.reviews(project.id())).isEmpty();
    }
  }
}
