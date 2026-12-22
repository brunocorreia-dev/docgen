package io.github.brunocorreiadev.docgen.api.knowledge;

import io.github.brunocorreiadev.docgen.api.TestServer;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.AnalysisComponent;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.AnalysisNarrative;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.CodeAnalysisResult;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.Dependency;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.LanguageStat;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ManifestFacts;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ProjectFacts;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.Technology;
import io.github.brunocorreiadev.docgen.backend.files.ContextPackage;
import io.github.brunocorreiadev.docgen.backend.files.ContextPackage.IncludedFile;
import io.github.brunocorreiadev.docgen.backend.files.ExcludedEntry;
import io.github.brunocorreiadev.docgen.backend.files.ExclusionReason;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * An analysis in the history of a project, written straight to the database: these tests have no
 * engine to make one. The Core's own tests store real ones.
 */
public final class StoredAnalysis {

  private StoredAnalysis() {}

  /** Stores an analysis with this summary and returns its id. */
  public static UUID insert(TestServer server, UUID projectId, String summary) {
    CodeAnalysisResult result =
        new CodeAnalysisResult(
            new ProjectFacts(
                List.of(new LanguageStat("Java", 2, 40)),
                List.of(
                    new ManifestFacts(
                        "pom.xml",
                        "MAVEN",
                        "org.example:shop",
                        "1.0.0",
                        List.of(new Dependency("org.example:core", null, "compile")),
                        null),
                    new ManifestFacts("broken.json", "NPM", null, null, null, "not JSON")),
                List.of(new Technology("Maven", List.of("pom.xml")))),
            new AnalysisNarrative(
                summary,
                "Two layers.",
                List.of(new AnalysisComponent("Core", "The rules.", List.of("core"))),
                List.of("No tests.")),
            List.of("README.md"),
            1);
    ContextPackage.Report context =
        new ContextPackage.Report(
            List.of(new IncludedFile("README.md", 20, 1)),
            List.of(new ExcludedEntry(".env", ExclusionReason.SENSITIVE_FILE)),
            20,
            false);
    JdbcTemplate jdbc = server.bean(JdbcTemplate.class);
    UUID operation = UUID.randomUUID();
    Timestamp now = Timestamp.from(Instant.now());
    jdbc.update(
        "INSERT INTO operation (id, project_id, operation_type, state, model, created_at, finished_at, version)"
            + " VALUES (?, ?, 'CODE_ANALYSIS', 'SUCCEEDED', 'fake-model', ?, ?, 0)",
        operation,
        projectId,
        now,
        now);
    UUID report = UUID.randomUUID();
    jdbc.update(
        "INSERT INTO analysis_report (id, project_id, operation_id, created_at, model,"
            + " prompt_version, result, context_report) VALUES (?, ?, ?, ?, 'fake-model', 'v1', ?, ?)",
        report,
        projectId,
        operation,
        now,
        EngineContract.JSON.writeValueAsString(result),
        EngineContract.JSON.writeValueAsString(context));
    return report;
  }
}
