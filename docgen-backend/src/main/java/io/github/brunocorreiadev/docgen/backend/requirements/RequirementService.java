package io.github.brunocorreiadev.docgen.backend.requirements;

import io.github.brunocorreiadev.docgen.backend.ai.AiOperations;
import io.github.brunocorreiadev.docgen.backend.ai.AiTicket;
import io.github.brunocorreiadev.docgen.backend.ai.Lane;
import io.github.brunocorreiadev.docgen.backend.ai.ProjectContext;
import io.github.brunocorreiadev.docgen.backend.concurrency.ThreadGuard;
import io.github.brunocorreiadev.docgen.backend.documents.DocumentKind;
import io.github.brunocorreiadev.docgen.backend.documents.DocumentService;
import io.github.brunocorreiadev.docgen.backend.documents.DocumentVersionInfo;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.RequirementItem;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.RequirementsReviewRequest;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.RequirementsReviewResult;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ResultEvent;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.StreamEvent;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.SuggestedRequirement;
import io.github.brunocorreiadev.docgen.backend.engine.RequestSize;
import io.github.brunocorreiadev.docgen.backend.metrics.MetricsService;
import io.github.brunocorreiadev.docgen.backend.metrics.UsageEventCategory;
import io.github.brunocorreiadev.docgen.backend.metrics.UsageEventType;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectInfo;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectService;
import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Requirements engineering (EP-13, v0.2): the user's requirements, the model's review of them, and
 * REQUIREMENTS.md rendered from them.
 *
 * <p>The model only suggests. A suggestion becomes a requirement when the user accepts it, and it
 * starts as a draft; REQUIREMENTS.md goes to the repository only through the documents' reviewed
 * write (P7).
 */
@Service
public class RequirementService {

  public static final String OPERATION_TYPE = "REQUIREMENTS_REVIEW";

  private final RequirementRepository requirements;
  private final RequirementReviewRepository reviews;
  private final ProjectService projects;
  private final ProjectContext context;
  private final DocumentService documents;
  private final AiOperations ai;
  private final TransactionTemplate transactions;
  private final JdbcTemplate jdbc;
  private final MetricsService metrics;
  private final Clock clock;

  RequirementService(
      RequirementRepository requirements,
      RequirementReviewRepository reviews,
      ProjectService projects,
      ProjectContext context,
      DocumentService documents,
      AiOperations ai,
      TransactionTemplate transactions,
      JdbcTemplate jdbc,
      MetricsService metrics,
      Clock clock) {
    this.requirements = requirements;
    this.reviews = reviews;
    this.projects = projects;
    this.context = context;
    this.documents = documents;
    this.ai = ai;
    this.transactions = transactions;
    this.jdbc = jdbc;
    this.metrics = metrics;
    this.clock = clock;
  }

  /** The project's requirements, in the order they were created. */
  public List<RequirementInfo> list(UUID projectId) {
    ThreadGuard.requireNotUiThread("read requirements");
    return transactions.execute(status ->
        requirements.findByProjectIdOrderByNumberAsc(projectId).stream()
            .map(Requirement::toInfo)
            .toList());
  }

  /** Adds a requirement as a draft, with the next free code (REQ-001, REQ-002, ...). */
  public RequirementInfo create(UUID projectId, RequirementInput input) {
    ThreadGuard.requireNotUiThread("create requirement");
    projects.open(projectId);
    return transactions.execute(status -> {
      int number = nextNumber(projectId);
      return requirements
          .saveAndFlush(new Requirement(projectId, number, input, clock.instant()))
          .toInfo();
    });
  }

  public RequirementInfo update(UUID requirementId, RequirementInput input) {
    ThreadGuard.requireNotUiThread("update requirement");
    return transactions.execute(status -> {
      Requirement requirement = find(requirementId);
      requirement.apply(input, clock.instant());
      return requirements.saveAndFlush(requirement).toInfo();
    });
  }

  public RequirementInfo setStatus(UUID requirementId, RequirementStatus newStatus) {
    ThreadGuard.requireNotUiThread("change requirement status");
    return transactions.execute(status -> {
      Requirement requirement = find(requirementId);
      requirement.status(newStatus, clock.instant());
      return requirements.saveAndFlush(requirement).toInfo();
    });
  }

  public void delete(UUID requirementId) {
    ThreadGuard.requireNotUiThread("delete requirement");
    transactions.executeWithoutResult(status -> requirements.delete(find(requirementId)));
  }

  /** The user accepted a suggestion of a review: it becomes a draft requirement. */
  public RequirementInfo accept(UUID projectId, SuggestedRequirement suggestion) {
    RequirementInfo created =
        create(
            projectId,
            new RequirementInput(
                suggestion.title(),
                suggestion.description(),
                RequirementCategory.fromContract(suggestion.category()),
                RequirementPriority.fromContract(suggestion.priority())));
    metrics.recordEvent(
        UsageEventCategory.QUALITY,
        UsageEventType.REQ_SUGGESTION_ACCEPTED,
        suggestion.category(),
        null,
        null,
        null);
    return created;
  }

  /**
   * Queues the model's review of the project's current requirements.
   *
   * @param model model to use, or null for the one in the settings
   */
  public AiTicket<RequirementReviewInfo> review(
      UUID projectId, String model, Consumer<StreamEvent> onEvent) {
    ThreadGuard.requireNotUiThread("review requirements");
    ProjectInfo project = projects.open(projectId).project();
    List<RequirementItem> items =
        list(projectId).stream()
            .map(r ->
                new RequirementItem(
                    r.code(),
                    r.title(),
                    r.description(),
                    r.category().contract(),
                    r.priority().contract(),
                    r.status().name().toLowerCase(java.util.Locale.ROOT)))
            .toList();
    if (items.isEmpty()) {
      metrics.recordFriction("EMPTY_REQUIREMENTS");
      throw new IllegalStateException("Add at least one requirement before asking for a review");
    }
    long size = RequestSize.json(project.name()) + items.stream().mapToLong(RequestSize::of).sum();
    if (size > RequestSize.BUDGET) {
      throw new IllegalStateException(
          "The requirements are too long to review at once ("
              + size / 1024
              + " KiB of "
              + RequestSize.BUDGET / 1024
              + " KiB): mark obsolete or delete some first");
    }
    String chosen = context.model(model);
    int contextWindow = context.contextWindow();
    return ai.submit(
        Lane.INFERENCE,
        projectId,
        OPERATION_TYPE,
        chosen,
        null,
        (client, operationId, events) -> {
          ResultEvent result =
              client.requirementsReview(
                  new RequirementsReviewRequest(
                      operationId, chosen, project.name(), items, contextWindow, null),
                  events);
          RequirementsReviewResult review =
              EngineContract.payload(result, RequirementsReviewResult.class);
          RequirementReviewInfo saved = store(projectId, operationId, result, review);
          long findings = review.findings() == null ? 0L : review.findings().size();
          long suggestions =
              review.findings() == null
                  ? 0L
                  : review.findings().stream()
                      .filter(f -> f.suggestedRequirement() != null)
                      .count();
          metrics.recordEvent(
              UsageEventCategory.QUALITY,
              UsageEventType.REQ_REVIEW_DONE,
              null,
              result.provenance().model(),
              findings,
              suggestions);
          return saved;
        },
        onEvent);
  }

  /** The project's reviews, newest first. */
  public List<RequirementReviewInfo> reviews(UUID projectId) {
    ThreadGuard.requireNotUiThread("read requirement reviews");
    return transactions.execute(status ->
        reviews.findByProjectIdOrderByCreatedAtDesc(projectId).stream()
            .map(RequirementService::toInfo)
            .toList());
  }

  /** The project's newest review; reads only that one. */
  public Optional<RequirementReviewInfo> latestReview(UUID projectId) {
    ThreadGuard.requireNotUiThread("read requirement review");
    return transactions.execute(status ->
        reviews
            .findFirstByProjectIdOrderByCreatedAtDesc(projectId)
            .map(RequirementService::toInfo));
  }

  /** REQUIREMENTS.md as it would be rendered now. */
  public String markdown(UUID projectId) {
    ThreadGuard.requireNotUiThread("render requirements");
    ProjectInfo project = projects.open(projectId).project();
    return RequirementsMarkdown.render(project.name(), list(projectId));
  }

  /**
   * Stores REQUIREMENTS.md as a new version in the documents area, where the user reviews the
   * difference before applying it to the repository.
   *
   * @return the new version, or empty when nothing changed since the latest one
   */
  public Optional<DocumentVersionInfo> renderDocument(UUID projectId) {
    ThreadGuard.requireNotUiThread("render requirements");
    ProjectInfo project = projects.open(projectId).project();
    List<RequirementInfo> all = list(projectId);
    Optional<DocumentVersionInfo> version =
        documents.saveRendered(
            projectId, DocumentKind.REQUIREMENTS, RequirementsMarkdown.render(project.name(), all));
    if (version.isPresent()) {
      metrics.recordEvent(
          UsageEventCategory.QUALITY,
          UsageEventType.REQ_DOC_RENDERED,
          null,
          null,
          (long) all.size(),
          null);
    }
    return version;
  }

  private RequirementReviewInfo store(
      UUID projectId, UUID operationId, ResultEvent result, RequirementsReviewResult review) {
    RequirementReview saved =
        transactions.execute(status ->
            reviews.saveAndFlush(
                new RequirementReview(
                    projectId,
                    operationId,
                    clock.instant(),
                    result.provenance().model(),
                    result.provenance().promptVersion(),
                    EngineContract.JSON.writeValueAsString(review))));
    return toInfo(saved);
  }

  private static RequirementReviewInfo toInfo(RequirementReview review) {
    return new RequirementReviewInfo(
        review.id(),
        review.projectId(),
        review.operationId(),
        review.createdAt(),
        review.model(),
        review.promptVersion(),
        EngineContract.JSON.readValue(review.result(), RequirementsReviewResult.class));
  }

  /** Inside a transaction: takes the project's next requirement number. */
  private int nextNumber(UUID projectId) {
    String increment =
        "UPDATE requirement_sequence SET last_number = last_number + 1 WHERE project_id = ?";
    if (jdbc.update(increment, projectId) == 0) {
      try {
        jdbc.update(
            "INSERT INTO requirement_sequence (project_id, last_number) VALUES (?, 1)", projectId);
      } catch (DuplicateKeyException e) {
        // Another transaction took the project's first number at the same time and committed.
        jdbc.update(increment, projectId);
      }
    }
    return jdbc.queryForObject(
        "SELECT last_number FROM requirement_sequence WHERE project_id = ?",
        Integer.class,
        projectId);
  }

  private Requirement find(UUID id) {
    return requirements
        .findById(id)
        .orElseThrow(() -> new IllegalArgumentException("No requirement " + id));
  }
}
