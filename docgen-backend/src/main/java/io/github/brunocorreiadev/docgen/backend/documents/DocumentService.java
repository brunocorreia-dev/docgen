package io.github.brunocorreiadev.docgen.backend.documents;

import io.github.brunocorreiadev.docgen.backend.ai.AiOperations;
import io.github.brunocorreiadev.docgen.backend.ai.AiTicket;
import io.github.brunocorreiadev.docgen.backend.ai.Lane;
import io.github.brunocorreiadev.docgen.backend.ai.ProjectContext;
import io.github.brunocorreiadev.docgen.backend.concurrency.ThreadGuard;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.DocumentRequest;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.DocumentResult;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ResultEvent;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.StreamEvent;
import io.github.brunocorreiadev.docgen.backend.files.AuthorizedWriter;
import io.github.brunocorreiadev.docgen.backend.files.AuthorizedWriter.ExistingFile;
import io.github.brunocorreiadev.docgen.backend.files.AuthorizedWriter.WriteResult;
import io.github.brunocorreiadev.docgen.backend.files.WriteRefusedException;
import io.github.brunocorreiadev.docgen.backend.metrics.MetricsService;
import io.github.brunocorreiadev.docgen.backend.metrics.UsageEventCategory;
import io.github.brunocorreiadev.docgen.backend.metrics.UsageEventType;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectInfo;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectService;
import java.nio.file.Path;
import java.time.Clock;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Documents and their versions (EP07): generation by the model, editing, history, differences, and
 * the only ways out to the user's disk — applying into the repository or exporting to a chosen
 * folder, both through {@link AuthorizedWriter} after the user saw the difference and confirmed.
 *
 * <p>Versions live in DocGen's database (D-19); the repository file is never the source of truth,
 * but a change made there can be imported back as a new version.
 */
@Service
public class DocumentService {

  public static final String OPERATION_TYPE = "DOCUMENT_GENERATION";
  public static final int MAX_CONTENT_LENGTH = 1_000_000;

  private final AiOperations ai;
  private final ProjectContext context;
  private final ProjectService projects;
  private final AuthorizedWriter writer;
  private final DocumentRepository documents;
  private final DocumentVersionRepository versions;
  private final TransactionTemplate transactions;
  private final MetricsService metrics;
  private final Clock clock;

  DocumentService(
      AiOperations ai,
      ProjectContext context,
      ProjectService projects,
      AuthorizedWriter writer,
      DocumentRepository documents,
      DocumentVersionRepository versions,
      TransactionTemplate transactions,
      MetricsService metrics,
      Clock clock) {
    this.ai = ai;
    this.context = context;
    this.projects = projects;
    this.writer = writer;
    this.documents = documents;
    this.versions = versions;
    this.transactions = transactions;
    this.metrics = metrics;
    this.clock = clock;
  }

  /**
   * Reads the project's files now and queues the generation; the result is a new version of the
   * project's document of this kind, nothing is written to the repository.
   */
  public AiTicket<DocumentVersionInfo> generate(
      UUID projectId, DocumentKind kind, String model, Consumer<StreamEvent> onEvent) {
    ThreadGuard.requireNotUiThread("generate document");
    if (!kind.generatedByModel()) {
      throw new IllegalArgumentException(kind.fileName() + " is rendered by DocGen, not generated");
    }
    ProjectContext.Prepared prepared = context.prepare(projectId, model);
    return ai.submit(
        Lane.INFERENCE,
        projectId,
        OPERATION_TYPE,
        prepared.model(),
        "{\"kind\":\"" + kind.name() + "\"}",
        (client, operationId, events) -> {
          metrics.recordOperationContext(operationId, prepared.report());
          ResultEvent result =
              client.document(
                  new DocumentRequest(
                      operationId,
                      prepared.model(),
                      kind.contract(),
                      prepared.project().name(),
                      prepared.context(),
                      prepared.contextWindow(),
                      null),
                  events);
          DocumentResult document = EngineContract.payload(result, DocumentResult.class);
          DocumentVersionInfo saved =
              addVersion(
                  projectId,
                  kind,
                  VersionSource.GENERATED,
                  document.markdown(),
                  operationId,
                  result.provenance().model(),
                  result.provenance().promptVersion());
          metrics.recordEvent(
              UsageEventCategory.QUALITY,
              UsageEventType.DOC_GENERATED,
              kind.name(),
              result.provenance().model(),
              (long) document.markdown().length(),
              null);
          metrics.recordMilestoneOnce(MetricsService.MILESTONE_FIRST_DOC);
          return saved;
        },
        onEvent);
  }

  /**
   * Stores content DocGen rendered from its own data (no model) as a new version of the project's
   * document of this kind; nothing is written to the repository.
   *
   * @return the new version, or empty when the content equals the latest version
   */
  public Optional<DocumentVersionInfo> saveRendered(
      UUID projectId, DocumentKind kind, String content) {
    ThreadGuard.requireNotUiThread("save rendered document");
    if (kind.generatedByModel()) {
      throw new IllegalArgumentException(kind.fileName() + " is generated by the model");
    }
    requireContent(content);
    boolean unchanged =
        Boolean.TRUE.equals(
            transactions.execute(status ->
                documents
                    .findByProjectIdAndTargetPath(projectId, kind.fileName())
                    .flatMap(
                        document -> versions.findFirstByDocumentIdOrderByNumberDesc(document.id()))
                    .map(latest -> latest.content().equals(content))
                    .orElse(false)));
    if (unchanged) {
      return Optional.empty();
    }
    return Optional.of(
        addVersion(projectId, kind, VersionSource.RENDERED, content, null, null, null));
  }

  /**
   * Saves the user's edit as a new version.
   *
   * @param basedOn number of the version the user edited; refused if a newer one exists since
   */
  public DocumentVersionInfo edit(UUID documentId, int basedOn, String content) {
    ThreadGuard.requireNotUiThread("edit document");
    requireContent(content);
    record EditOutcome(DocumentVersionInfo saved, DocumentKind kind, String previousContent) {}
    EditOutcome outcome =
        transactions.execute(status -> {
          Document document = find(documentId);
          Optional<DocumentVersion> latestVersion =
              versions.findFirstByDocumentIdOrderByNumberDesc(documentId);
          int latest = latestVersion.map(DocumentVersion::number).orElse(0);
          if (latest != basedOn) {
            throw new IllegalStateException(
                "Version " + latest + " was saved after version " + basedOn + "; reload it first");
          }
          DocumentVersionInfo saved =
              save(document, VersionSource.EDITED, content, null, null, null);
          return new EditOutcome(
              saved, document.kind(), latestVersion.map(DocumentVersion::content).orElse(""));
        });
    List<LineDiff.Line> diff = LineDiff.of(outcome.previousContent(), content);
    long changedLines = diff.stream().filter(line -> line.kind() != LineDiff.Kind.SAME).count();
    long totalLines = Math.max(1L, diff.size());
    metrics.recordEvent(
        UsageEventCategory.QUALITY,
        UsageEventType.DOC_EDITED,
        outcome.kind().name(),
        null,
        changedLines,
        totalLines);
    return outcome.saved();
  }

  /** The project's documents, by target path. */
  public List<DocumentInfo> documents(UUID projectId) {
    ThreadGuard.requireNotUiThread("read documents");
    return transactions.execute(status -> {
      // One query for the latest numbers of all documents, and no content read.
      Map<UUID, Integer> latest = new HashMap<>();
      for (DocumentVersionRepository.LatestNumber row : versions.findLatestNumbers(projectId)) {
        latest.put(row.getDocumentId(), row.getLatest());
      }
      return documents.findByProjectIdOrderByTargetPathAsc(projectId).stream()
          .map(document -> document.toInfo(latest.getOrDefault(document.id(), 0)))
          .toList();
    });
  }

  /** Versions of a document, newest first. */
  public List<DocumentVersionInfo> versions(UUID documentId) {
    ThreadGuard.requireNotUiThread("read document versions");
    return transactions.execute(status -> versions.findInfoByDocumentId(documentId));
  }

  public String content(UUID versionId) {
    ThreadGuard.requireNotUiThread("read document version");
    return transactions.execute(status -> findVersion(versionId).content());
  }

  /** Difference from one version to another of the same document. */
  public List<LineDiff.Line> diff(UUID fromVersionId, UUID toVersionId) {
    ThreadGuard.requireNotUiThread("compare document versions");
    return transactions.execute(status -> {
      DocumentVersion from = findVersion(fromVersionId);
      DocumentVersion to = findVersion(toVersionId);
      if (!from.documentId().equals(to.documentId())) {
        throw new IllegalArgumentException("Versions of different documents");
      }
      return LineDiff.of(from.content(), to.content());
    });
  }

  /** What applying the version would change in the repository. */
  public ApplyPreview previewApply(UUID versionId) {
    ThreadGuard.requireNotUiThread("preview document");
    Target target = target(versionId);
    Optional<ExistingFile> current =
        writer.current(target.project().repositoryPath(), target.document().targetPath());
    String before = current.flatMap(ExistingFile::text).orElse("");
    return new ApplyPreview(
        target.version().toInfo(),
        target.document().targetPath(),
        current.map(ExistingFile::sha256),
        current.flatMap(ExistingFile::text),
        LineDiff.of(before, target.version().content()),
        target.project().repositoryWriteAllowed());
  }

  /**
   * Writes the version into the repository, at the document's target path. The file it replaces is
   * first kept as a version of the document, when no version has its content yet, so that the user
   * can go back to it the same way, with the difference shown first (ADR 0010).
   *
   * @param expectedSha256 {@link ApplyPreview#currentSha256()} of the preview the user confirmed,
   *     or null if the file did not exist
   * @param confirmed the user confirmed after seeing the difference
   * @throws WriteRefusedException with {@link WriteRefusedException.Problem#PREVIOUS_NOT_KEPT} when
   *     the file to replace cannot be kept as a version; nothing is written then
   */
  public ApplyResult apply(UUID versionId, String expectedSha256, boolean confirmed) {
    Target target = target(versionId);
    WriteResult result;
    Optional<DocumentVersionInfo> kept;
    try {
      kept =
          confirmed && target.project().repositoryWriteAllowed() && expectedSha256 != null
              ? keepCurrentFile(target, expectedSha256)
              : Optional.empty();
      result =
          writer.writeToRepository(
              target.project(),
              target.document().targetPath(),
              target.version().content(),
              expectedSha256,
              confirmed);
    } catch (WriteRefusedException e) {
      metrics.recordFriction(e.problem().name());
      throw e;
    }
    transactions.executeWithoutResult(
        status -> findVersion(versionId).markApplied(clock.instant()));
    metrics.recordEvent(
        UsageEventCategory.QUALITY,
        UsageEventType.DOC_APPLIED,
        target.document().kind().name(),
        target.version().model(),
        (long) target.version().number(),
        null);
    metrics.recordMilestoneOnce(MetricsService.MILESTONE_FIRST_APPLY);
    return new ApplyResult(result.path(), kept);
  }

  /**
   * Keeps the repository file the user reviewed as a new version of the document, unless a version
   * already has its content. A file that changed since the review is not kept: the write that
   * follows refuses it as a conflict.
   */
  private Optional<DocumentVersionInfo> keepCurrentFile(Target target, String expectedSha256) {
    String path = target.document().targetPath();
    Optional<ExistingFile> current = writer.current(target.project().repositoryPath(), path);
    if (current.isEmpty() || !current.get().sha256().equals(expectedSha256)) {
      return Optional.empty();
    }
    UUID documentId = target.document().id();
    if (versions.existsByDocumentIdAndSha256(documentId, expectedSha256)) {
      return Optional.empty();
    }
    String text =
        current
            .get()
            .text()
            .filter(content -> content.length() <= MAX_CONTENT_LENGTH)
            .orElseThrow(() ->
                new WriteRefusedException(WriteRefusedException.Problem.PREVIOUS_NOT_KEPT, path));
    if (text.isBlank()) {
      return Optional.empty(); // nothing to lose
    }
    return Optional.of(
        transactions.execute(
            status -> save(find(documentId), VersionSource.IMPORTED, text, null, null, null)));
  }

  /**
   * Writes the version into a folder the user chose, under the document's file name.
   *
   * @param expectedSha256 hash of a file of that name already there that the user agreed to
   *     replace, or null if there is none
   */
  public WriteResult export(
      UUID versionId, Path directory, String expectedSha256, boolean confirmed) {
    Target target = target(versionId);
    WriteResult result =
        writer.export(
            directory,
            target.document().kind().fileName(),
            target.version().content(),
            expectedSha256,
            confirmed);
    metrics.recordEvent(
        UsageEventCategory.QUALITY,
        UsageEventType.DOC_EXPORTED,
        target.document().kind().name(),
        target.version().model(),
        (long) target.version().number(),
        null);
    return result;
  }

  /**
   * Hash of the file an export into {@code directory} would replace, so the user can be told and
   * the hash passed back to {@link #export}; empty when there is none.
   */
  public Optional<String> existingExport(UUID versionId, Path directory) {
    ThreadGuard.requireNotUiThread("check export target");
    Target target = target(versionId);
    return writer.current(directory, target.document().kind().fileName()).map(ExistingFile::sha256);
  }

  /**
   * Reads the document's file in the repository back as a new version, when the user changed it
   * there (D-19).
   *
   * @return the new version, or empty when the file is missing, not text, or equal to a version
   *     already saved
   */
  public Optional<DocumentVersionInfo> importFromRepository(UUID documentId) {
    ThreadGuard.requireNotUiThread("import document");
    Document document = transactions.execute(status -> find(documentId));
    ProjectInfo project = projects.open(document.projectId()).project();
    Optional<String> text =
        writer
            .current(project.repositoryPath(), document.targetPath())
            .flatMap(ExistingFile::text)
            .filter(content -> content.length() <= MAX_CONTENT_LENGTH);
    if (text.isEmpty()) {
      return Optional.empty();
    }
    String sha256 = AuthorizedWriter.sha256(text.get());
    return transactions.execute(status -> {
      // Any version, not only the latest: after an apply, the newest version can be the file the
      // apply replaced (ADR 0010), while the repository holds an older one.
      if (versions.existsByDocumentIdAndSha256(documentId, sha256)) {
        return Optional.<DocumentVersionInfo>empty();
      }
      return Optional.of(
          save(find(documentId), VersionSource.IMPORTED, text.get(), null, null, null));
    });
  }

  private DocumentVersionInfo addVersion(
      UUID projectId,
      DocumentKind kind,
      VersionSource source,
      String content,
      UUID operationId,
      String model,
      String promptVersion) {
    requireContent(content);
    return transactions.execute(status -> {
      Document document =
          documents
              .findByProjectIdAndTargetPath(projectId, kind.fileName())
              .orElseGet(() ->
                  documents.saveAndFlush(
                      new Document(
                          UUID.randomUUID(), projectId, kind, kind.fileName(), clock.instant())));
      return save(document, source, content, operationId, model, promptVersion);
    });
  }

  /** Inside a transaction: the document's version is bumped, so concurrent saves conflict. */
  private DocumentVersionInfo save(
      Document document,
      VersionSource source,
      String content,
      UUID operationId,
      String model,
      String promptVersion) {
    int number = latestNumber(document.id()) + 1;
    document.touch(clock.instant());
    documents.saveAndFlush(document);
    DocumentVersion version =
        versions.saveAndFlush(
            new DocumentVersion(
                UUID.randomUUID(),
                document.id(),
                number,
                source,
                content,
                AuthorizedWriter.sha256(content),
                operationId,
                model,
                promptVersion,
                clock.instant()));
    return version.toInfo();
  }

  private record Target(ProjectInfo project, Document document, DocumentVersion version) {}

  private Target target(UUID versionId) {
    ThreadGuard.requireNotUiThread("read document version");
    Target partial =
        transactions.execute(status -> {
          DocumentVersion version = findVersion(versionId);
          return new Target(null, find(version.documentId()), version);
        });
    ProjectInfo project = projects.open(partial.document().projectId()).project();
    return new Target(project, partial.document(), partial.version());
  }

  private int latestNumber(UUID documentId) {
    return versions.findLatestNumber(documentId).orElse(0);
  }

  private Document find(UUID id) {
    return documents
        .findById(id)
        .orElseThrow(() -> new IllegalArgumentException("No document " + id));
  }

  private DocumentVersion findVersion(UUID id) {
    return versions
        .findById(id)
        .orElseThrow(() -> new IllegalArgumentException("No document version " + id));
  }

  private static void requireContent(String content) {
    if (content == null || content.length() > MAX_CONTENT_LENGTH) {
      throw new IllegalArgumentException(
          "Content must have at most " + MAX_CONTENT_LENGTH + " characters");
    }
  }
}
