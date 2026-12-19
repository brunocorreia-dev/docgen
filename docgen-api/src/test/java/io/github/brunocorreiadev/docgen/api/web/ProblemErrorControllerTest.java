package io.github.brunocorreiadev.docgen.api.web;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.brunocorreiadev.docgen.api.error.ErrorCode;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class ProblemErrorControllerTest {

  @ParameterizedTest
  @CsvSource({
    "400, VALIDATION_FAILED",
    "401, UNAUTHENTICATED",
    "403, FORBIDDEN_ORIGIN",
    "404, NOT_FOUND",
    "405, METHOD_NOT_ALLOWED",
    "406, NOT_ACCEPTABLE",
    "408, VALIDATION_FAILED",
    "413, PAYLOAD_TOO_LARGE",
    "415, UNSUPPORTED_MEDIA_TYPE",
    "429, RATE_LIMITED",
    "500, INTERNAL_ERROR",
    "502, INTERNAL_ERROR",
    "503, DEPENDENCY_UNAVAILABLE"
  })
  void aContainerStatusBecomesACodeOfTheContract(int status, ErrorCode code) {
    assertThat(ProblemErrorController.codeFor(status)).isEqualTo(code);
  }
}
