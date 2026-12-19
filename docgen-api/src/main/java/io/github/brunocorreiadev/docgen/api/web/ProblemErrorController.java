package io.github.brunocorreiadev.docgen.api.web;

import io.github.brunocorreiadev.docgen.api.error.ErrorCode;
import io.github.brunocorreiadev.docgen.api.error.Problem;
import io.github.brunocorreiadev.docgen.api.error.TraceIds;
import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.webmvc.error.ErrorController;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Answers errors that never reach a controller (a filter that failed, a {@code sendError} from the
 * container) in the same Problem Details format as the rest of the API.
 *
 * <p>Replaces Boot's {@code BasicErrorController}, whose JSON has another shape and would make the
 * client handle two error formats.
 */
@RestController
class ProblemErrorController implements ErrorController {

  private static final Logger log = LoggerFactory.getLogger(ProblemErrorController.class);

  @RequestMapping("/error")
  ResponseEntity<Problem> error(HttpServletRequest request) {
    Object status = request.getAttribute(RequestDispatcher.ERROR_STATUS_CODE);
    ErrorCode code = status instanceof Integer value ? codeFor(value) : ErrorCode.NOT_FOUND;
    if (code == ErrorCode.INTERNAL_ERROR
        && request.getAttribute(RequestDispatcher.ERROR_EXCEPTION) instanceof Throwable cause) {
      log.error(
          "Unexpected error before the controllers (traceId {})", TraceIds.of(request), cause);
    }
    return ProblemExceptionHandler.problem(code, detailFor(code), List.of(), request);
  }

  /**
   * The code for a status set by the container. A status with no code of its own falls back to the
   * generic code of its class, so the body always carries a code the contract knows.
   */
  static ErrorCode codeFor(int status) {
    return switch (status) {
      case 401 -> ErrorCode.UNAUTHENTICATED;
      case 403 -> ErrorCode.FORBIDDEN_ORIGIN;
      case 404 -> ErrorCode.NOT_FOUND;
      case 405 -> ErrorCode.METHOD_NOT_ALLOWED;
      case 406 -> ErrorCode.NOT_ACCEPTABLE;
      case 413 -> ErrorCode.PAYLOAD_TOO_LARGE;
      case 415 -> ErrorCode.UNSUPPORTED_MEDIA_TYPE;
      case 429 -> ErrorCode.RATE_LIMITED;
      case 503 -> ErrorCode.DEPENDENCY_UNAVAILABLE;
      default ->
          status >= 400 && status < 500 ? ErrorCode.VALIDATION_FAILED : ErrorCode.INTERNAL_ERROR;
    };
  }

  private static String detailFor(ErrorCode code) {
    return switch (code) {
      case NOT_FOUND -> "No such route.";
      case INTERNAL_ERROR -> "Unexpected error. Report the trace id; the log has the details.";
      default -> null;
    };
  }
}
