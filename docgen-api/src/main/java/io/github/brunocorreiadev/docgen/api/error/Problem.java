package io.github.brunocorreiadev.docgen.api.error;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;

/**
 * Error body of every API response (RFC 9457 Problem Details), schema {@code Problem} of
 * docs/api/openapi.yaml.
 *
 * <p>{@code detail} is written for people and never carries a stack trace, an internal path of the
 * server or file content (api-conventions, section 4). {@code traceId} matches the server log.
 *
 * @param errors field errors of a {@code VALIDATION_FAILED}; left out of the JSON when empty
 */
public record Problem(
    String type,
    String title,
    int status,
    String detail,
    String instance,
    String code,
    String traceId,
    @JsonInclude(JsonInclude.Include.NON_EMPTY) List<FieldError> errors) {

  public Problem {
    errors = errors == null ? List.of() : List.copyOf(errors);
  }

  /** A problem for {@code code} with the code's own title and status. */
  public static Problem of(ErrorCode code, String detail, String traceId) {
    return of(code, detail, traceId, List.of());
  }

  public static Problem of(
      ErrorCode code, String detail, String traceId, List<FieldError> fieldErrors) {
    return new Problem(
        code.type(), code.title(), code.status(), detail, null, code.name(), traceId, fieldErrors);
  }

  /** One invalid field: the JSON name of the field or parameter, and what is wrong with it. */
  public record FieldError(String field, String message) {}
}
