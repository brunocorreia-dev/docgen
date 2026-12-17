package io.github.brunocorreiadev.docgen.desktop.requirements;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.brunocorreiadev.docgen.backend.ai.AiTicket;
import io.github.brunocorreiadev.docgen.backend.documents.DocumentVersionInfo;
import io.github.brunocorreiadev.docgen.backend.documents.VersionSource;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.RequirementsReviewResult;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ReviewFinding;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.StreamEvent;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.SuggestedRequirement;
import io.github.brunocorreiadev.docgen.backend.requirements.RequirementCategory;
import io.github.brunocorreiadev.docgen.backend.requirements.RequirementInfo;
import io.github.brunocorreiadev.docgen.backend.requirements.RequirementInput;
import io.github.brunocorreiadev.docgen.backend.requirements.RequirementPriority;
import io.github.brunocorreiadev.docgen.backend.requirements.RequirementReviewInfo;
import io.github.brunocorreiadev.docgen.backend.requirements.RequirementStatus;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectInfo;
import io.github.brunocorreiadev.docgen.desktop.support.ViewModelTestSupport;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

class RequirementsViewModelTest extends ViewModelTestSupport {

  private static final Instant NOW = Instant.parse("2026-12-16T12:00:00Z");

  private final ProjectInfo app = project("app");
  private final List<RequirementInfo> stored = new CopyOnWriteArrayList<>();
  private final List<SuggestedRequirement> accepted = new CopyOnWriteArrayList<>();
  private final UUID operation = UUID.randomUUID();
  private final CompletableFuture<RequirementReviewInfo> reviewResult = new CompletableFuture<>();
  private volatile Optional<DocumentVersionInfo> rendered = Optional.empty();

  private final RequirementsViewModel vm =
      new RequirementsViewModel(
          new RequirementsViewModel.Backend() {
            @Override
            public List<RequirementInfo> list(UUID projectId) {
              return List.copyOf(stored);
            }

            @Override
            public RequirementInfo create(UUID projectId, RequirementInput input) {
              RequirementInfo created =
                  info(
                      UUID.randomUUID(),
                      "REQ-00" + (stored.size() + 1),
                      input,
                      RequirementStatus.DRAFT);
              stored.add(created);
              return created;
            }

            @Override
            public RequirementInfo update(UUID requirementId, RequirementInput input) {
              RequirementInfo old = find(requirementId);
              RequirementInfo updated = info(old.id(), old.code(), input, old.status());
              stored.set(stored.indexOf(old), updated);
              return updated;
            }

            @Override
            public RequirementInfo setStatus(UUID requirementId, RequirementStatus status) {
              RequirementInfo old = find(requirementId);
              RequirementInfo updated =
                  info(
                      old.id(),
                      old.code(),
                      new RequirementInput(
                          old.title(), old.description(), old.category(), old.priority()),
                      status);
              stored.set(stored.indexOf(old), updated);
              return updated;
            }

            @Override
            public void delete(UUID requirementId) {
              stored.remove(find(requirementId));
            }

            @Override
            public AiTicket<RequirementReviewInfo> review(
                UUID projectId, Consumer<StreamEvent> onEvent) {
              return new AiTicket<>(operation, reviewResult);
            }

            @Override
            public Optional<RequirementReviewInfo> latestReview(UUID projectId) {
              // As the backend: the stored review, as the model wrote it.
              return Optional.ofNullable(reviewResult.getNow(null));
            }

            @Override
            public RequirementInfo accept(UUID projectId, SuggestedRequirement suggestion) {
              accepted.add(suggestion);
              return create(
                  projectId,
                  new RequirementInput(
                      suggestion.title(),
                      suggestion.description(),
                      RequirementCategory.FUNCTIONAL,
                      RequirementPriority.SHOULD));
            }

            @Override
            public Optional<DocumentVersionInfo> renderDocument(UUID projectId) {
              return rendered;
            }

            @Override
            public boolean cancel(UUID operationId) {
              return true;
            }
          },
          shell,
          runner,
          messages);

  private RequirementInfo find(UUID id) {
    return stored.stream().filter(r -> r.id().equals(id)).findFirst().orElseThrow();
  }

  private RequirementInfo info(
      UUID id, String code, RequirementInput input, RequirementStatus status) {
    return new RequirementInfo(
        id,
        app.id(),
        code,
        input.title(),
        input.description(),
        input.category(),
        input.priority(),
        status,
        NOW,
        NOW);
  }

  private void openProject() {
    shell.setCurrentProject(app);
    eventually(() -> !vm.busyProperty().get());
  }

  @Test
  void savingTheFormAddsARequirementAndEditingKeepsItsCode() throws Exception {
    openProject();
    vm.titleProperty().set("Login");
    vm.descriptionProperty().set("Users sign in.");

    vm.save().get(5, TimeUnit.SECONDS);
    eventually(() -> vm.requirements().size() == 1);
    assertThat(vm.selectedProperty().get().code()).isEqualTo("REQ-001");
    assertThat(vm.messageProperty().get()).isEqualTo("REQ-001 saved.");

    vm.titleProperty().set("Login with SSO");
    vm.save().get(5, TimeUnit.SECONDS);
    eventually(() -> vm.requirements().getFirst().title().equals("Login with SSO"));
    assertThat(vm.requirements()).hasSize(1);
  }

  @Test
  void anEmptyTitleIsRefusedWithoutCallingTheBackend() throws Exception {
    openProject();
    vm.titleProperty().set("   ");

    vm.save().get(5, TimeUnit.SECONDS);

    assertThat(stored).isEmpty();
    assertThat(vm.messageIsErrorProperty().get()).isTrue();
  }

  @Test
  void approvalTogglesBetweenApprovedAndDraft() throws Exception {
    openProject();
    vm.titleProperty().set("Login");
    vm.save().get(5, TimeUnit.SECONDS);
    eventually(() -> vm.requirements().size() == 1);

    vm.toggleApproval().get(5, TimeUnit.SECONDS);
    eventually(() -> vm.requirements().getFirst().status() == RequirementStatus.APPROVED);
    eventually(() -> vm.selectedProperty().get().status() == RequirementStatus.APPROVED);

    vm.toggleApproval().get(5, TimeUnit.SECONDS);
    eventually(() -> vm.requirements().getFirst().status() == RequirementStatus.DRAFT);
  }

  @Test
  void theReviewIsShownAndASuggestionIsAddedOnlyWhenAccepted() throws Exception {
    openProject();
    vm.titleProperty().set("Login");
    vm.save().get(5, TimeUnit.SECONDS);
    eventually(() -> vm.requirements().size() == 1);

    vm.review().get(5, TimeUnit.SECONDS);
    assertThat(vm.runningProperty().get()).isEqualTo(operation);
    SuggestedRequirement suggestion =
        new SuggestedRequirement("Password recovery", "Reset by e-mail.", "functional", "should");
    ReviewFinding gap =
        new ReviewFinding("gap", List.of("REQ-001"), "No password recovery.", suggestion);
    ReviewFinding vague =
        new ReviewFinding("ambiguity", List.of("REQ-001"), "\"Sign in\" is vague.", null);
    RequirementsReviewResult result = new RequirementsReviewResult("One gap.", List.of(gap, vague));
    reviewResult.complete(
        new RequirementReviewInfo(
            UUID.randomUUID(),
            app.id(),
            operation,
            NOW,
            "fake-model",
            "requirements-review-v1",
            result));
    eventually(() -> vm.runningProperty().get() == null);

    assertThat(vm.reviewMarkdownProperty().get())
        .contains("# Requirements review")
        .contains("with model fake-model (prompt requirements-review-v1)")
        .contains("- **Gap** (REQ-001): No password recovery. Suggestion: _Password recovery_.")
        .contains("- **Ambiguity** (REQ-001)");
    assertThat(vm.suggestions()).containsExactly(gap);
    assertThat(stored).hasSize(1);

    vm.accept(gap).get(5, TimeUnit.SECONDS);
    eventually(() -> vm.requirements().size() == 2);
    assertThat(accepted).containsExactly(suggestion);
    assertThat(vm.suggestions()).isEmpty();

    // The stored review still holds the suggestion; reloading the area does not offer it again.
    vm.load().get(5, TimeUnit.SECONDS);
    assertThat(vm.suggestions()).isEmpty();
    assertThat(vm.reviewMarkdownProperty().get()).contains("_Password recovery_");
  }

  @Test
  void renderingSaysWhetherANewVersionWasStored() throws Exception {
    openProject();
    vm.renderDocument().get(5, TimeUnit.SECONDS);
    assertThat(vm.messageProperty().get()).contains("has not changed");

    rendered =
        Optional.of(
            new DocumentVersionInfo(
                UUID.randomUUID(),
                UUID.randomUUID(),
                3,
                VersionSource.RENDERED,
                "0".repeat(64),
                10,
                null,
                null,
                null,
                NOW,
                null));
    vm.renderDocument().get(5, TimeUnit.SECONDS);
    assertThat(vm.messageProperty().get()).contains("version 3");
  }

  @Test
  void anUnknownFindingKindIsShownAsIs() {
    assertThat(vm.kind("contradiction")).isEqualTo("contradiction");
    assertThat(vm.kind("gap")).isEqualTo("Gap");
  }
}
