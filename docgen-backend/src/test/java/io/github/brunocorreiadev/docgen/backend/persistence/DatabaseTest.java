package io.github.brunocorreiadev.docgen.backend.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.brunocorreiadev.docgen.backend.BackendContext;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;

class DatabaseTest {

  @TempDir Path temp;

  @Test
  void createsTheDatabaseFromScratchInTheDataDirectory() throws Exception {
    Path data = temp.resolve("data");
    try (BackendContext backend = BackendContext.start(data)) {
      JdbcTemplate jdbc = backend.bean(JdbcTemplate.class);

      assertThat(data.resolve("database").resolve("docgen.mv.db")).isRegularFile();
      assertThat(
              jdbc.queryForList(
                  "SELECT \"version\" FROM \"flyway_schema_history\" WHERE \"success\" AND \"version\" IS NOT NULL",
                  String.class))
          .containsExactly(
              "1", "2", "3", "4", "5", "6", "7", "8", "9", "10", "11", "12", "13", "14");
      assertThat(
              jdbc.queryForList(
                  "SELECT LOWER(TABLE_NAME) FROM INFORMATION_SCHEMA.TABLES"
                      + " WHERE TABLE_SCHEMA = 'PUBLIC'",
                  String.class))
          .contains(
              "project",
              "project_setting",
              "app_setting",
              "operation",
              "analysis_report",
              "document",
              "document_version",
              "conversation",
              "chat_message",
              "requirement",
              "requirement_review",
              "requirement_sequence",
              "operation_metric",
              "usage_event",
              "task",
              "task_transition",
              "task_checkpoint",
              "plan",
              "plan_step",
              "approval",
              "audit_event",
              "domain_event",
              "memory_source",
              "memory_note",
              "memory_index_term");
      // A fresh database needs no backup.
      assertThat(data.resolve("backups")).doesNotExist();
    }
  }

  @Test
  void jpaOnlyValidatesTheSchema() throws Exception {
    try (BackendContext backend = BackendContext.start(temp.resolve("data"))) {
      Environment environment = backend.bean(Environment.class);
      assertThat(environment.getProperty("spring.jpa.hibernate.ddl-auto")).isEqualTo("validate");
      assertThat(environment.getProperty("spring.datasource.url"))
          .startsWith("jdbc:h2:file:")
          .doesNotContainIgnoringCase("AUTO_SERVER")
          .doesNotContain("tcp:");
    }
  }

  @Test
  void dataSurvivesARestart() throws Exception {
    Path data = temp.resolve("data");
    try (BackendContext backend = BackendContext.start(data)) {
      backend
          .bean(JdbcTemplate.class)
          .update("INSERT INTO app_setting (setting_key, setting_value) VALUES ('x.y', 'kept')");
    }
    try (BackendContext backend = BackendContext.start(data)) {
      List<String> values =
          backend
              .bean(JdbcTemplate.class)
              .queryForList("SELECT setting_value FROM app_setting", String.class);
      assertThat(values).containsExactly("kept");
    }
  }
}
