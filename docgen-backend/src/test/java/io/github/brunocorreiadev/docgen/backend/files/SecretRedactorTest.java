package io.github.brunocorreiadev.docgen.backend.files;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Planted secrets are replaced; ordinary code is left alone (EP05-T04). */
class SecretRedactorTest {

  @ParameterizedTest
  @ValueSource(
      strings = {
        "aws_key = AKIAIOSFODNN7EXAMPLE",
        "token: ghp_0123456789abcdefghijABCDEFGHIJ0123456789",
        "GITHUB=github_pat_11ABCDEFG0123456789_abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMN",
        "SLACK=xoxb-1234567890-abcdefghij",
        "maps: AIzaSyA1234567890abcdefghijklmnopqrstuv",
        "stripe sk_live_0123456789abcdefghij",
        "OPENAI_KEY=sk-proj-abcdefghijklmnopqrstuvwxyz",
        "Authorization: Bearer abcdefghijklmnopqrstuvwxyz012345",
        "url = postgres://admin:hunter22@db.local:5432/app",
        "password = s3cr3t-value",
        "\"client_secret\": \"9f8e7d6c5b4a\"",
        "password_hash = $2b$12$R9h/cIPz0gi.URNNX3kh2OPST9/PgBkqquzi.Ss7KIUgO2t0jWMUW",
        "password = $ecretValue",
        "password: %s3cr3t-value",
        "jwt eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjM0NTY3ODkwIn0.dozjgNryP4J3jVmNHl0w5N_XgL0n3I9PlFUP0THsR8U"
      })
  void replacesPlantedSecrets(String line) {
    SecretRedactor.Redaction redaction = SecretRedactor.redact(line);

    assertThat(redaction.count()).as(line).isPositive();
    assertThat(redaction.text()).contains(SecretRedactor.PLACEHOLDER);
  }

  @Test
  void replacesAWholePrivateKeyBlock() {
    String key =
        "before\n-----BEGIN OPENSSH PRIVATE KEY-----\nb3BlbnNzaC1rZXktdjEAAAAA\nAAAA\n"
            + "-----END OPENSSH PRIVATE KEY-----\nafter";

    SecretRedactor.Redaction redaction = SecretRedactor.redact(key);

    assertThat(redaction.text()).isEqualTo("before\n[REDACTED]\n\n\n\nafter");
    assertThat(redaction.count()).isEqualTo(1);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "String token = request.getHeader(\"Authorization\");",
        "password: ${DB_PASSWORD}",
        "api_key = os.environ[\"API_KEY\"]",
        "secret: {{ .Values.secret }}",
        "public class TokenService {}",
        "if (password.isEmpty()) return;",
        "password = ****",
        "password = $DB_PASSWORD",
        "set password=%DB_PASSWORD%",
        "Bearer token handling is documented below."
      })
  void leavesReferencesAndCodeAlone(String line) {
    SecretRedactor.Redaction redaction = SecretRedactor.redact(line);

    assertThat(redaction.count()).as(line).isZero();
    assertThat(redaction.text()).isEqualTo(line);
  }

  @Test
  void keepsTheTextAroundAndCountsEachValue() {
    String text = "user=app\npassword=first-secret\nmore\ntoken=second-secret\n";

    SecretRedactor.Redaction redaction = SecretRedactor.redact(text);

    assertThat(redaction.text())
        .isEqualTo("user=app\npassword=[REDACTED]\nmore\ntoken=[REDACTED]\n");
    assertThat(redaction.count()).isEqualTo(2);
  }

  @Test
  void replacesEveryBlockAndLeavesAHeaderWithoutFooter() {
    String text =
        "-----BEGIN RSA PRIVATE KEY-----\nAAAA\n-----END RSA PRIVATE KEY-----\n"
            + "-----BEGIN PGP PRIVATE KEY BLOCK-----\nBBBB\n-----END PGP PRIVATE KEY BLOCK-----\n"
            + "-----BEGIN EC PRIVATE KEY----- is how the file starts";

    SecretRedactor.Redaction redaction = SecretRedactor.redact(text);

    assertThat(redaction.text())
        .isEqualTo(
            "[REDACTED]\n\n\n[REDACTED]\n\n\n-----BEGIN EC PRIVATE KEY----- is how the file starts");
    assertThat(redaction.count()).isEqualTo(2);
  }

  @Test
  void manyHeadersWithoutFootersTakeLinearTime() {
    String text =
        "-----BEGIN PRIVATE KEY-----\n".repeat(9_000)
            + "-----END RSA PRIVATE KEY-----\n".repeat(100);

    SecretRedactor.Redaction redaction =
        assertTimeoutPreemptively(Duration.ofSeconds(2), () -> SecretRedactor.redact(text));

    assertThat(redaction.count()).isZero();
    assertThat(redaction.text()).isEqualTo(text);
  }
}
