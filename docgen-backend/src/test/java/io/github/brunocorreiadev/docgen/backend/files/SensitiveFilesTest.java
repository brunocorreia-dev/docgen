package io.github.brunocorreiadev.docgen.backend.files;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** The built-in list of files that are never read (EP05-T03). */
class SensitiveFilesTest {

  @ParameterizedTest
  @ValueSource(
      strings = {
        ".env",
        "config/.env.production",
        "certs/server.pem",
        "keys/private.key",
        "store.p12",
        "app.jks",
        "deploy/id_rsa",
        "id_ed25519.pub",
        ".npmrc",
        ".pypirc",
        "home/.aws/credentials",
        "credentials.json",
        "infra/prod.tfvars",
        "terraform.tfstate",
        "app.secrets.yaml",
        ".ssh/config",
        "vault.kdbx"
      })
  void areSensitive(String path) {
    assertThat(SensitiveFiles.isSensitive(path)).as(path).isTrue();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        ".env.example",
        "README.md",
        "src/main/java/KeyStoreLoader.java",
        "docs/environment.md",
        "src/keys.ts",
        "pom.xml"
      })
  void areNotSensitive(String path) {
    assertThat(SensitiveFiles.isSensitive(path)).as(path).isFalse();
  }
}
