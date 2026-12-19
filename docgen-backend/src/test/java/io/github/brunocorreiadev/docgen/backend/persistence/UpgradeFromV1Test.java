package io.github.brunocorreiadev.docgen.backend.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.brunocorreiadev.docgen.backend.BackendContext;
import io.github.brunocorreiadev.docgen.backend.operations.OperationInfo;
import io.github.brunocorreiadev.docgen.backend.operations.OperationService;
import io.github.brunocorreiadev.docgen.backend.platform.DataDirectory;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectInfo;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectService;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * A database left by the previous release (schema V1, with data) is upgraded when the new release
 * starts: backed up first, data kept, new tables usable (Phase 03, acceptance criterion 2).
 */
class UpgradeFromV1Test {

  @TempDir Path temp;

  @Test
  void aV1DatabaseIsBackedUpAndUpgradedWithItsData() throws IOException {
    Path data = temp.resolve("data");
    Path repo = Files.createDirectories(temp.resolve("repo")).toRealPath();
    UUID projectId = UUID.randomUUID();
    UUID operationId = UUID.randomUUID();
    JdbcDataSource previous = new JdbcDataSource();
    previous.setURL(DatabaseSettings.unencryptedJdbcUrl(DataDirectory.ensureCreated(data)));
    previous.setUser("sa");
    Flyway.configure()
        .dataSource(previous)
        .locations("classpath:db/migration")
        .target("1")
        .load()
        .migrate();
    JdbcTemplate jdbc = new JdbcTemplate(previous);
    jdbc.update(
        "INSERT INTO project (id, name, repository_path, repository_write_allowed, created_at,"
            + " updated_at, version) VALUES (?, 'Old project', ?, FALSE, CURRENT_TIMESTAMP,"
            + " CURRENT_TIMESTAMP, 0)",
        projectId,
        repo.toString());
    jdbc.update(
        "INSERT INTO operation (id, project_id, operation_type, state, created_at, version)"
            + " VALUES (?, ?, 'ENGINE_ECHO', 'SUCCEEDED', CURRENT_TIMESTAMP, 0)",
        operationId,
        projectId);
    jdbc.execute("SHUTDOWN");

    try (BackendContext backend = BackendContext.start(data)) {
      assertThat(backend.bean(ProjectService.class).list())
          .extracting(ProjectInfo::id, ProjectInfo::name)
          .containsExactly(org.assertj.core.groups.Tuple.tuple(projectId, "Old project"));
      assertThat(backend.bean(OperationService.class).history(projectId))
          .extracting(OperationInfo::id)
          .containsExactly(operationId);
      JdbcTemplate upgraded = backend.bean(JdbcTemplate.class);
      assertThat(
              upgraded.queryForObject(
                  "SELECT COUNT(*) FROM document WHERE project_id = ?", Integer.class, projectId))
          .isZero();
      // V5 (tasks) applies over the old data: the old project can own a task.
      upgraded.update(
          "INSERT INTO task (id, project_id, request, state, completed_steps, correction_count,"
              + " created_at, updated_at, version) VALUES (?, ?, 'Add a README', 'CREATED', 0, 0,"
              + " CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0)",
          UUID.randomUUID(),
          projectId);
      assertThat(
              upgraded.queryForObject(
                  "SELECT COUNT(*) FROM task WHERE project_id = ?", Integer.class, projectId))
          .isOne();
    }
    try (var backups = Files.list(data.resolve("backups"))) {
      assertThat(backups.map(p -> p.getFileName().toString()))
          .singleElement()
          .satisfies(name -> assertThat(name).startsWith("docgen-").endsWith("-v1.zip"));
    }
  }
}
