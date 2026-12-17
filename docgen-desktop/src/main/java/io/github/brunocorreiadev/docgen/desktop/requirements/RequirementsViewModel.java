package io.github.brunocorreiadev.docgen.desktop.requirements;

import io.github.brunocorreiadev.docgen.backend.ai.AiTicket;
import io.github.brunocorreiadev.docgen.backend.documents.DocumentVersionInfo;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ProgressEvent;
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
import io.github.brunocorreiadev.docgen.desktop.i18n.Messages;
import io.github.brunocorreiadev.docgen.desktop.shell.ShellViewModel;
import io.github.brunocorreiadev.docgen.desktop.ui.AsyncViewModel;
import io.github.brunocorreiadev.docgen.desktop.ui.Formats;
import io.github.brunocorreiadev.docgen.desktop.ui.Latest;
import io.github.brunocorreiadev.docgen.desktop.ui.UiTaskRunner;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;

/**
 * The requirements area (EP-13, v0.2): the project's requirements, the model's review of them, and
 * REQUIREMENTS.md. Suggestions of the model become requirements only when the user accepts them.
 */
public final class RequirementsViewModel extends AsyncViewModel {

  /** What this area needs from the backend; {@code RequirementService} in the app. */
  public interface Backend {
    List<RequirementInfo> list(UUID projectId);

    RequirementInfo create(UUID projectId, RequirementInput input);

    RequirementInfo update(UUID requirementId, RequirementInput input);

    RequirementInfo setStatus(UUID requirementId, RequirementStatus status);

    void delete(UUID requirementId);

    AiTicket<RequirementReviewInfo> review(UUID projectId, Consumer<StreamEvent> onEvent);

    Optional<RequirementReviewInfo> latestReview(UUID projectId);

    RequirementInfo accept(UUID projectId, SuggestedRequirement suggestion);

    Optional<DocumentVersionInfo> renderDocument(UUID projectId);

    boolean cancel(UUID operationId);
  }

  private static final java.util.Set<String> KINDS =
      java.util.Set.of("inconsistency", "gap", "ambiguity", "duplicate");

  private final Backend backend;
  private final ShellViewModel shell;
  private final Latest loads = new Latest();

  private final ObservableList<RequirementInfo> requirements = FXCollections.observableArrayList();
  private final ObservableList<ReviewFinding> suggestions = FXCollections.observableArrayList();
  private final ObjectProperty<RequirementInfo> selected =
      new SimpleObjectProperty<>(this, "selected");
  private final StringProperty title = new SimpleStringProperty(this, "title", "");
  private final StringProperty description = new SimpleStringProperty(this, "description", "");
  private final ObjectProperty<RequirementCategory> category =
      new SimpleObjectProperty<>(this, "category", RequirementCategory.FUNCTIONAL);
  private final ObjectProperty<RequirementPriority> priority =
      new SimpleObjectProperty<>(this, "priority", RequirementPriority.SHOULD);
  private final StringProperty reviewMarkdown =
      new SimpleStringProperty(this, "reviewMarkdown", "");
  private final StringProperty progress = new SimpleStringProperty(this, "progress", "");
  private final ObjectProperty<UUID> running = new SimpleObjectProperty<>(this, "running");

  public RequirementsViewModel(
      Backend backend, ShellViewModel shell, UiTaskRunner runner, Messages messages) {
    super(runner, messages);
    this.backend = Objects.requireNonNull(backend, "backend");
    this.shell = Objects.requireNonNull(shell, "shell");
    shell.currentProjectProperty().addListener((obs, old, now) -> load());
  }

  /** Shows the current project's requirements and its latest review. */
  public CompletableFuture<Void> load() {
    ProjectInfo project = shell.currentProject();
    clearMessage();
    long load = loads.start();
    if (project == null) {
      requirements.clear();
      showReview(null);
      newRequirement();
      return CompletableFuture.completedFuture(null);
    }
    return call(
        () -> new Loaded(backend.list(project.id()), backend.latestReview(project.id())),
        loaded -> {
          if (loads.isLatest(load) && project.equals(shell.currentProject())) {
            requirements.setAll(loaded.requirements());
            showReview(loaded.review().orElse(null));
            reselect();
          }
        });
  }

  private record Loaded(
      List<RequirementInfo> requirements, Optional<RequirementReviewInfo> review) {}

  /** Empties the form, so that saving adds a new requirement. */
  public void newRequirement() {
    selected.set(null);
    title.set("");
    description.set("");
    category.set(RequirementCategory.FUNCTIONAL);
    priority.set(RequirementPriority.SHOULD);
  }

  /** Loads a requirement into the form for editing. */
  public void select(RequirementInfo requirement) {
    if (requirement == null) {
      newRequirement();
      return;
    }
    selected.set(requirement);
    title.set(requirement.title());
    description.set(requirement.description());
    category.set(requirement.category());
    priority.set(requirement.priority());
  }

  private void reselect() {
    RequirementInfo current = selected.get();
    if (current == null) {
      return;
    }
    requirements.stream()
        .filter(r -> r.id().equals(current.id()))
        .findFirst()
        .ifPresentOrElse(this::select, this::newRequirement);
  }

  /** Adds the form as a new requirement, or saves the changes of the selected one. */
  public CompletableFuture<Void> save() {
    ProjectInfo project = shell.currentProject();
    if (project == null) {
      return CompletableFuture.completedFuture(null);
    }
    RequirementInput input;
    try {
      input = new RequirementInput(title.get(), description.get(), category.get(), priority.get());
    } catch (IllegalArgumentException e) {
      showError(e);
      return CompletableFuture.completedFuture(null);
    }
    RequirementInfo editing = selected.get();
    return call(
        () ->
            editing == null
                ? backend.create(project.id(), input)
                : backend.update(editing.id(), input),
        saved -> {
          selected.set(saved);
          load();
          showInfo(messages.format("requirements.saved", saved.code()));
        });
  }

  /** Approves the selected requirement, or takes an approved one back to draft. */
  public CompletableFuture<Void> toggleApproval() {
    RequirementInfo current = selected.get();
    if (current == null) {
      return CompletableFuture.completedFuture(null);
    }
    RequirementStatus next =
        current.status() == RequirementStatus.APPROVED
            ? RequirementStatus.DRAFT
            : RequirementStatus.APPROVED;
    return call(() -> backend.setStatus(current.id(), next), saved -> load());
  }

  /** Deletes the selected requirement; the view asks for confirmation first. */
  public CompletableFuture<Void> delete() {
    RequirementInfo current = selected.get();
    if (current == null) {
      return CompletableFuture.completedFuture(null);
    }
    return call(
        () -> {
          backend.delete(current.id());
          return current;
        },
        deleted -> {
          newRequirement();
          load();
          showInfo(messages.format("requirements.deleted", deleted.code()));
        });
  }

  /** Asks the local model to review the requirements; nothing is changed by the review. */
  public CompletableFuture<Void> review() {
    ProjectInfo project = shell.currentProject();
    if (project == null || running.get() != null) {
      return CompletableFuture.completedFuture(null);
    }
    progress.set(messages.get("requirements.review.preparing"));
    return call(
        () ->
            backend.review(
                project.id(),
                event -> {
                  if (event instanceof ProgressEvent step) {
                    runner.onUi(
                        () -> progress.set(messages.format("analysis.stage", step.stage())));
                  }
                }),
        ticket -> {
          running.set(ticket.operationId());
          progress.set(messages.get("analysis.queued"));
          runner.await(
              ticket.result(),
              done -> {
                running.set(null);
                progress.set("");
                showInfo(messages.get("requirements.review.done"));
                if (project.equals(shell.currentProject())) {
                  showReview(done);
                }
              },
              error -> {
                running.set(null);
                progress.set("");
                showError(error);
              });
        },
        error -> progress.set(""));
  }

  public CompletableFuture<Void> cancel() {
    UUID id = running.get();
    if (id == null) {
      return CompletableFuture.completedFuture(null);
    }
    return call(() -> backend.cancel(id), cancelled -> {});
  }

  /** The user accepted a suggestion: it is added as a draft requirement. */
  public CompletableFuture<Void> accept(ReviewFinding finding) {
    ProjectInfo project = shell.currentProject();
    if (project == null || finding == null || finding.suggestedRequirement() == null) {
      return CompletableFuture.completedFuture(null);
    }
    return call(
        () -> backend.accept(project.id(), finding.suggestedRequirement()),
        added -> {
          suggestions.remove(finding);
          showInfo(messages.format("requirements.suggestion.added", added.code()));
          load();
        });
  }

  /** Stores REQUIREMENTS.md as a new document version, to review in the documents area. */
  public CompletableFuture<Void> renderDocument() {
    ProjectInfo project = shell.currentProject();
    if (project == null) {
      return CompletableFuture.completedFuture(null);
    }
    return call(
        () -> backend.renderDocument(project.id()),
        version ->
            showInfo(
                version
                    .map(v -> messages.format("requirements.document.saved", v.number()))
                    .orElseGet(() -> messages.get("requirements.document.unchanged"))));
  }

  /**
   * Shows a review. A suggestion whose title is already the title of a requirement is not offered
   * again: the review is stored as the model wrote it, so without this a suggestion the user
   * accepted would come back with every reload of the area.
   */
  private void showReview(RequirementReviewInfo review) {
    Set<String> titles =
        requirements.stream().map(r -> titleKey(r.title())).collect(Collectors.toSet());
    suggestions.setAll(
        review == null || review.result().findings() == null
            ? List.of()
            : review.result().findings().stream()
                .filter(finding -> finding.suggestedRequirement() != null)
                .filter(
                    finding -> !titles.contains(titleKey(finding.suggestedRequirement().title())))
                .toList());
    reviewMarkdown.set(review == null ? "" : markdown(review));
  }

  private static String titleKey(String title) {
    return title == null ? "" : title.strip().toLowerCase(Locale.ROOT);
  }

  /** The review as Markdown, shown by the safe view; nothing in it is loaded or executed. */
  String markdown(RequirementReviewInfo review) {
    StringBuilder md = new StringBuilder();
    md.append("# ").append(messages.get("requirements.review.title")).append("\n\n");
    md.append(
            messages.format(
                "analysis.report.provenance",
                Formats.dateTime(review.createdAt(), messages.locale()),
                Objects.toString(review.model(), "?"),
                Objects.toString(review.promptVersion(), "?")))
        .append("\n\n");
    md.append(messages.get("requirements.review.ai-notice")).append("\n\n");
    md.append(Objects.toString(review.result().summary(), "")).append("\n\n");
    List<ReviewFinding> findings =
        review.result().findings() == null ? List.of() : review.result().findings();
    if (findings.isEmpty()) {
      md.append(messages.get("requirements.review.none")).append('\n');
      return md.toString();
    }
    for (ReviewFinding finding : findings) {
      md.append("- **").append(kind(finding.kind())).append("**");
      if (finding.requirements() != null && !finding.requirements().isEmpty()) {
        md.append(" (").append(String.join(", ", finding.requirements())).append(")");
      }
      md.append(": ").append(oneLine(finding.description()));
      SuggestedRequirement suggestion = finding.suggestedRequirement();
      if (suggestion != null) {
        md.append(" ")
            .append(messages.format("requirements.review.suggests", oneLine(suggestion.title())));
      }
      md.append('\n');
    }
    return md.toString();
  }

  /** Label of a finding kind; an unknown kind from a newer engine is shown as is. */
  public String kind(String kind) {
    return KINDS.contains(kind) ? messages.get("requirements.finding." + kind) : kind;
  }

  private static String oneLine(String text) {
    return text == null ? "" : String.join(" ", text.strip().split("\\s+"));
  }

  public ObservableList<RequirementInfo> requirements() {
    return requirements;
  }

  public ObservableList<ReviewFinding> suggestions() {
    return suggestions;
  }

  public ReadOnlyObjectProperty<RequirementInfo> selectedProperty() {
    return selected;
  }

  public StringProperty titleProperty() {
    return title;
  }

  public StringProperty descriptionProperty() {
    return description;
  }

  public ObjectProperty<RequirementCategory> categoryProperty() {
    return category;
  }

  public ObjectProperty<RequirementPriority> priorityProperty() {
    return priority;
  }

  public StringProperty reviewMarkdownProperty() {
    return reviewMarkdown;
  }

  public StringProperty progressProperty() {
    return progress;
  }

  public ReadOnlyObjectProperty<UUID> runningProperty() {
    return running;
  }

  public ReadOnlyObjectProperty<ProjectInfo> currentProjectProperty() {
    return shell.currentProjectProperty();
  }
}
