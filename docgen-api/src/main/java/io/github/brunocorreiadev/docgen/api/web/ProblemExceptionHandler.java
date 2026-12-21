package io.github.brunocorreiadev.docgen.api.web;

import io.github.brunocorreiadev.docgen.api.error.ApiException;
import io.github.brunocorreiadev.docgen.api.error.ErrorCode;
import io.github.brunocorreiadev.docgen.api.error.LogValues;
import io.github.brunocorreiadev.docgen.api.error.Problem;
import io.github.brunocorreiadev.docgen.api.error.Problem.FieldError;
import io.github.brunocorreiadev.docgen.api.error.ProblemWriter;
import io.github.brunocorreiadev.docgen.api.error.TraceIds;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Comparator;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BindException;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.async.AsyncRequestNotUsableException;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * Turns every error of a controller into a Problem Details response with a stable {@code code}
 * (api-conventions, section 4).
 *
 * <p>Nothing internal leaks: Jackson and Spring messages are replaced by fixed texts, and an
 * unexpected exception answers 500 {@code INTERNAL_ERROR} with only the trace id, while the stack
 * trace goes to the log under that id.
 *
 * <p>Runs last, after {@link CoreProblemHandler}: its catch-all must not take the Core's refusals.
 */
@RestControllerAdvice
@Order(Ordered.LOWEST_PRECEDENCE)
class ProblemExceptionHandler {

  private static final Logger log = LoggerFactory.getLogger(ProblemExceptionHandler.class);

  @ExceptionHandler(ApiException.class)
  ResponseEntity<Problem> api(ApiException e, HttpServletRequest request) {
    return problem(e.code(), e.getMessage(), List.of(), request);
  }

  /** {@code @Valid} on a request body. */
  @ExceptionHandler(BindException.class)
  ResponseEntity<Problem> invalidBody(BindException e, HttpServletRequest request) {
    List<FieldError> errors =
        e.getFieldErrors().stream()
            .map(error -> new FieldError(error.getField(), message(error.getDefaultMessage())))
            .sorted(Comparator.comparing(FieldError::field))
            .toList();
    return validationFailed(errors, request);
  }

  /** Constraints on parameters ({@code @Min}, {@code @Size} on query or path values). */
  @ExceptionHandler(HandlerMethodValidationException.class)
  ResponseEntity<Problem> invalidParameters(
      HandlerMethodValidationException e, HttpServletRequest request) {
    List<FieldError> errors =
        e.getParameterValidationResults().stream()
            .flatMap(result ->
                result.getResolvableErrors().stream()
                    .map(error ->
                        new FieldError(
                            parameterName(result.getMethodParameter().getParameterName()),
                            message(error.getDefaultMessage()))))
            .sorted(Comparator.comparing(FieldError::field))
            .toList();
    return validationFailed(errors, request);
  }

  @ExceptionHandler(MethodArgumentTypeMismatchException.class)
  ResponseEntity<Problem> wrongType(
      MethodArgumentTypeMismatchException e, HttpServletRequest request) {
    return validationFailed(List.of(new FieldError(e.getName(), "has an invalid format")), request);
  }

  @ExceptionHandler(MissingServletRequestParameterException.class)
  ResponseEntity<Problem> missingParameter(
      MissingServletRequestParameterException e, HttpServletRequest request) {
    return validationFailed(List.of(new FieldError(e.getParameterName(), "is required")), request);
  }

  @ExceptionHandler(MissingRequestHeaderException.class)
  ResponseEntity<Problem> missingHeader(
      MissingRequestHeaderException e, HttpServletRequest request) {
    return validationFailed(List.of(new FieldError(e.getHeaderName(), "is required")), request);
  }

  /** Malformed JSON, unknown fields, wrong types or a missing body. */
  @ExceptionHandler(HttpMessageNotReadableException.class)
  ResponseEntity<Problem> unreadable(
      HttpMessageNotReadableException e, HttpServletRequest request) {
    // Jackson's message quotes the input and names internal classes: never echo it.
    log.debug("Unreadable request body (traceId {})", TraceIds.of(request), e);
    return problem(
        ErrorCode.VALIDATION_FAILED,
        "The body is not valid JSON for this operation (unknown field, wrong type or missing"
            + " body).",
        List.of(),
        request);
  }

  @ExceptionHandler(NoResourceFoundException.class)
  ResponseEntity<Problem> noRoute(NoResourceFoundException e, HttpServletRequest request) {
    return problem(ErrorCode.NOT_FOUND, "No such route.", List.of(), request);
  }

  @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
  ResponseEntity<Problem> wrongMethod(
      HttpRequestMethodNotSupportedException e, HttpServletRequest request) {
    ResponseEntity<Problem> response =
        problem(ErrorCode.METHOD_NOT_ALLOWED, "Method not allowed here.", List.of(), request);
    // RFC 9110 asks a 405 to list the methods the route does accept.
    return ResponseEntity.status(response.getStatusCode())
        .headers(response.getHeaders())
        .headers(e.getHeaders())
        .body(response.getBody());
  }

  @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
  ResponseEntity<Problem> wrongContentType(
      HttpMediaTypeNotSupportedException e, HttpServletRequest request) {
    return problem(
        ErrorCode.UNSUPPORTED_MEDIA_TYPE, "Send the body as application/json.", List.of(), request);
  }

  @ExceptionHandler(HttpMediaTypeNotAcceptableException.class)
  ResponseEntity<Problem> notAcceptable(
      HttpMediaTypeNotAcceptableException e, HttpServletRequest request) {
    return problem(
        ErrorCode.NOT_ACCEPTABLE,
        "The API answers with application/json (and text/event-stream for events).",
        List.of(),
        request);
  }

  /** The client went away (closed tab, cancelled SSE); there is nobody to answer. */
  @ExceptionHandler(AsyncRequestNotUsableException.class)
  void clientGone() {}

  @ExceptionHandler(Exception.class)
  ResponseEntity<Problem> unexpected(Exception e, HttpServletRequest request) {
    String traceId = TraceIds.of(request);
    log.error("Unexpected error in {} (traceId {})", LogValues.requestLine(request), traceId, e);
    return problem(
        ErrorCode.INTERNAL_ERROR,
        "Unexpected error. Report the trace id; the log has the details.",
        List.of(),
        request);
  }

  private static ResponseEntity<Problem> validationFailed(
      List<FieldError> errors, HttpServletRequest request) {
    return problem(ErrorCode.VALIDATION_FAILED, "One or more fields are invalid.", errors, request);
  }

  static ResponseEntity<Problem> problem(
      ErrorCode code, String detail, List<FieldError> errors, HttpServletRequest request) {
    return ResponseEntity.status(HttpStatus.valueOf(code.status()))
        .contentType(ProblemWriter.PROBLEM_JSON)
        .body(Problem.of(code, detail, TraceIds.of(request), errors));
  }

  private static String parameterName(String name) {
    return name == null ? "parameter" : name;
  }

  private static String message(String message) {
    return message == null ? "is invalid" : message;
  }
}
