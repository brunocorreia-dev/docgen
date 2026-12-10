package io.github.brunocorreiadev.docgen.backend.engine;

import com.fasterxml.jackson.annotation.JsonEnumDefaultValue;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import java.util.Map;
import java.util.UUID;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.cfg.EnumFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * Messages of contract engine-api v1 ({@code contracts/engine-api/v1/openapi.yaml}), the source of
 * truth (D-06). Field names are snake_case on the wire. Fields added by a later MINOR version are
 * ignored, and an unknown error code reads as {@link ErrorCode#UNKNOWN}.
 */
public final class EngineContract {

  /** MAJOR version of the contract this application speaks. */
  public static final int SUPPORTED_MAJOR = 1;

  static final JsonMapper JSON =
      JsonMapper.builder()
          .propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE)
          .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
          .enable(EnumFeature.READ_UNKNOWN_ENUM_VALUES_USING_DEFAULT_VALUE)
          .changeDefaultPropertyInclusion(
              inclusion -> inclusion.withValueInclusion(JsonInclude.Include.NON_NULL))
          .build();

  private EngineContract() {}

  public enum ErrorCode {
    UNAUTHORIZED,
    INVALID_HOST,
    VALIDATION_ERROR,
    CONTRACT_MISMATCH,
    OPERATION_NOT_FOUND,
    OPERATION_ALREADY_RUNNING,
    PROVIDER_UNAVAILABLE,
    MODEL_NOT_FOUND,
    OUTPUT_INVALID,
    CANCELLED,
    TIMEOUT,
    INTERNAL_ERROR,
    /** A code from a newer contract version. */
    @JsonEnumDefaultValue
    UNKNOWN
  }

  // ---------- Handshake ----------

  public record HandshakeInput(String token) {}

  /** First stdout line: {@code ready} or {@code failed}. */
  @JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "event")
  @JsonSubTypes({
    @JsonSubTypes.Type(value = HandshakeReady.class, name = "ready"),
    @JsonSubTypes.Type(value = HandshakeFailed.class, name = "failed")
  })
  public sealed interface Handshake permits HandshakeReady, HandshakeFailed {}

  public record HandshakeReady(int port, String engineVersion, String contractVersion)
      implements Handshake {}

  public record HandshakeFailed(ErrorCode code, String message) implements Handshake {}

  // ---------- Lifecycle ----------

  public record ProviderStatus(String status, String version, String detail) {}

  public record HealthResponse(
      String status,
      String engineVersion,
      String contractVersion,
      Map<String, ProviderStatus> providers) {}

  public record ShutdownResponse(String status) {}

  public record CancelResponse(UUID operationId, String status) {}

  // ---------- Errors ----------

  public record ErrorBody(ErrorCode code, String message, UUID operationId) {}

  public record ErrorResponse(ErrorBody error) {}

  // ---------- Pipelines ----------

  public record EchoRequest(UUID operationId, String text, Integer delayMs) {}

  public record EchoResult(String text) {}

  // ---------- Streaming events ----------

  public record Provenance(
      String provider,
      String model,
      Map<String, Object> parameters,
      String promptVersion,
      String resultSchemaVersion) {}

  /** One NDJSON line of an operation stream. */
  @JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
  @JsonSubTypes({
    @JsonSubTypes.Type(value = ProgressEvent.class, name = "progress"),
    @JsonSubTypes.Type(value = TokenEvent.class, name = "token"),
    @JsonSubTypes.Type(value = ResultEvent.class, name = "result"),
    @JsonSubTypes.Type(value = ErrorEvent.class, name = "error")
  })
  public sealed interface StreamEvent permits ProgressEvent, TokenEvent, ResultEvent, ErrorEvent {
    UUID operationId();

    int seq();
  }

  public record ProgressEvent(UUID operationId, int seq, String stage, Double percent)
      implements StreamEvent {}

  public record TokenEvent(UUID operationId, int seq, String text) implements StreamEvent {}

  public record ResultEvent(
      UUID operationId, int seq, Map<String, Object> payload, Provenance provenance)
      implements StreamEvent {}

  public record ErrorEvent(UUID operationId, int seq, ErrorBody error) implements StreamEvent {}
}
