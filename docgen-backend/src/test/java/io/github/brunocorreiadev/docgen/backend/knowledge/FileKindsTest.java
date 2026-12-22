package io.github.brunocorreiadev.docgen.backend.knowledge;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class FileKindsTest {

  @ParameterizedTest
  @ValueSource(
      strings = {
        "src/test/java/Login.java",
        "app/LoginTest.java",
        "app/LoginTests.cs",
        "app/LoginIT.java",
        "test_login.py",
        "login_test.go",
        "web/login.test.ts",
        "web/login.spec.tsx",
        "web/__tests__/login.js"
      })
  void testsAreToldByTheirPlaceOrName(String path) {
    assertThat(FileKinds.isTest(path)).isTrue();
  }

  @ParameterizedTest
  @ValueSource(strings = {"app/Contest.java", "app/latest.py", "Login.java", "app/AUDIT.sql"})
  void aNameThatOnlyLooksLikeOneIsNoTest(String path) {
    assertThat(FileKinds.isTest(path)).isFalse();
  }

  @Test
  void documentationIsWhatTheMapSaysExceptTheLicence() {
    assertThat(FileKinds.isDocumentation("README.md")).isTrue();
    assertThat(FileKinds.isDocumentation("docs/api/openapi.yaml")).isTrue();
    assertThat(FileKinds.isDocumentation("LICENSE")).isFalse();
    assertThat(FileKinds.isDocumentation("src/App.java")).isFalse();
    assertThat(FileKinds.isDocumentation("docs/deploy.sh")).isFalse();
  }

  @Test
  void configurationIsNoCode() {
    assertThat(FileKinds.isCode("src/App.java")).isTrue();
    assertThat(FileKinds.isCode("db/V1__init.sql")).isTrue();
    assertThat(FileKinds.isCode("pom.xml")).isFalse();
    assertThat(FileKinds.isCode("notes.txt")).isFalse();
  }
}
