package io.github.brunocorreiadev.docgen.backend.engine;

import com.fasterxml.jackson.annotation.JsonEnumDefaultValue;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import java.util.List;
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

  public static final JsonMapper JSON =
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

  /**
   * First stdin line.
   *
   * @param ollamaUrl loopback address of Ollama (1.2); {@code null} keeps the engine's default
   */
  public record HandshakeInput(String token, String ollamaUrl) {

    public HandshakeInput(String token) {
      this(token, null);
    }
  }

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

  // ---------- Models (1.2) ----------

  public record ModelInfo(
      String name,
      long sizeBytes,
      String modifiedAt,
      String digest,
      String family,
      String parameterSize,
      String quantization) {}

  public record ModelListResponse(String provider, List<ModelInfo> models) {}

  public record ModelRequest(String name) {}

  public record ModelDetails(
      String name,
      String family,
      String parameterSize,
      String quantization,
      Integer contextLength,
      List<String> capabilities,
      String licenseExcerpt) {}

  public record ModelDeleteResponse(String name, String status) {}

  public record ModelPullRequest(UUID operationId, String name) {}

  public record ModelPullResult(String name, String status) {}

  // ---------- Inference (1.2) ----------

  /** Inference parameters; {@code null} fields use the provider's default. */
  public record InferenceParameters(Double temperature, Integer numCtx, Integer seed) {}

  public record InferenceTestRequest(
      UUID operationId, String model, String prompt, InferenceParameters parameters) {}

  public record InferenceMetrics(
      double totalDurationMs,
      Double loadDurationMs,
      Integer promptTokens,
      Integer completionTokens,
      Double tokensPerSecond) {}

  public record InferenceTestResult(String text, InferenceMetrics metrics) {}

  // ---------- Context and analysis (1.2) ----------

  public record ContextFile(String path, String content, Integer redactions) {}

  public record ContextPackage(List<ContextFile> files) {}

  public record LanguageStat(String name, int files, int lines) {}

  public record Dependency(String name, String version, String scope) {}

  public record ManifestFacts(
      String path,
      String ecosystem,
      String name,
      String version,
      List<Dependency> dependencies,
      String error) {}

  public record Technology(String name, List<String> evidence) {}

  public record ProjectFacts(
      List<LanguageStat> languages, List<ManifestFacts> manifests, List<Technology> technologies) {}

  public record AnalysisComponent(String name, String description, List<String> paths) {}

  public record AnalysisNarrative(
      String summary,
      String architecture,
      List<AnalysisComponent> components,
      List<String> observations) {}

  public record CodeAnalysisRequest(
      UUID operationId,
      String model,
      String projectName,
      ContextPackage context,
      Integer contextWindow,
      InferenceParameters parameters) {}

  public record CodeAnalysisResult(
      ProjectFacts facts, AnalysisNarrative narrative, List<String> analyzedFiles, int chunks) {}

  // ---------- Documents and chat (1.2) ----------

  public enum DocumentKind {
    @JsonProperty("readme")
    README,
    @JsonProperty("architecture")
    ARCHITECTURE
  }

  public record DocumentRequest(
      UUID operationId,
      String model,
      DocumentKind kind,
      String projectName,
      ContextPackage context,
      Integer contextWindow,
      InferenceParameters parameters) {}

  public record DocumentResult(
      DocumentKind kind, String title, String markdown, List<String> contextFiles) {}

  public enum ChatRole {
    @JsonProperty("user")
    USER,
    @JsonProperty("assistant")
    ASSISTANT
  }

  public record ChatMessage(ChatRole role, String content) {}

  public record ChatRequest(
      UUID operationId,
      String model,
      List<ChatMessage> messages,
      ContextPackage context,
      Integer contextWindow,
      InferenceParameters parameters) {}

  public record ChatResult(ChatMessage message, List<String> contextFiles) {}

  // ---------- Requirements review (1.3) ----------

  /** A requirement as sent to the engine; enum values are the contract's lowercase names. */
  public record RequirementItem(
      String code,
      String title,
      String description,
      String category,
      String priority,
      String status) {}

  public record RequirementsReviewRequest(
      UUID operationId,
      String model,
      String projectName,
      List<RequirementItem> requirements,
      Integer contextWindow,
      InferenceParameters parameters) {}

  public record SuggestedRequirement(
      String title, String description, String category, String priority) {}

  public record ReviewFinding(
      String kind,
      List<String> requirements,
      String description,
      SuggestedRequirement suggestedRequirement) {}

  public record RequirementsReviewResult(String summary, List<ReviewFinding> findings) {}

  // ---------- Agents (1.5 to 1.7) ----------

  public record AgentTool(String name, String description) {}

  /** What a context item is; every kind is untrusted data for the model. */
  public enum AgentContextKind {
    @JsonProperty("project")
    PROJECT,
    @JsonProperty("snippet")
    SNIPPET,
    @JsonProperty("note")
    NOTE,
    @JsonProperty("plan")
    PLAN,
    @JsonProperty("tool_result")
    TOOL_RESULT,
    @JsonProperty("notice")
    NOTICE,
    @JsonProperty("change")
    CHANGE,
    @JsonProperty("check")
    CHECK
  }

  public record AgentContextItem(AgentContextKind kind, String title, String content) {}

  /**
   * @param request what the user asked for
   * @param feedback the user's comment on the plan they rejected, or null
   * @param stepsLeft steps the agent still has, this one included; with 1 only a plan comes back
   */
  public record PlannerStepRequest(
      UUID operationId,
      String model,
      String projectName,
      String request,
      String feedback,
      List<AgentTool> tools,
      List<AgentContextItem> context,
      int stepsLeft,
      Integer contextWindow,
      InferenceParameters parameters) {}

  public record ToolCall(String tool, String argument) {}

  public record ProposedStep(String title, String description, List<String> files) {}

  public record ProposedPlan(
      String summary,
      List<ProposedStep> steps,
      List<String> risks,
      List<String> acceptanceCriteria) {}

  /** One step of the planner: tool calls or a plan, exactly one of them. */
  public record PlannerStepResult(List<ToolCall> toolCalls, ProposedPlan plan) {}

  /**
   * @param request what the user asked for when they created the task
   * @param step the step of the approved plan to carry out
   * @param stepNumber its position in the execution, from 1
   * @param feedback the user's comment on the change set they rejected, or null
   * @param stepsLeft calls to the model the agent still has for this step, this one included
   */
  public record ExecutorStepRequest(
      UUID operationId,
      String model,
      String projectName,
      String request,
      ProposedStep step,
      int stepNumber,
      int totalSteps,
      String feedback,
      List<AgentTool> tools,
      List<AgentContextItem> context,
      int stepsLeft,
      Integer contextWindow,
      InferenceParameters parameters) {}

  public enum ChangeAction {
    @JsonProperty("create")
    CREATE,
    @JsonProperty("modify")
    MODIFY,
    @JsonProperty("delete")
    DELETE
  }

  /**
   * @param find text copied from the file, meant to appear only once in it
   */
  public record TextEdit(String find, String replace) {}

  /**
   * One file of a change set, as the model wrote it.
   *
   * @param content the whole text of a created file; null for the other actions
   * @param edits the edits of a modified file; empty for the other actions
   */
  public record FileChange(
      ChangeAction action, String path, String content, List<TextEdit> edits) {}

  public record ProposedChangeSet(String summary, List<FileChange> changes) {}

  /** One step of the executor: tool calls or a change set, exactly one of them. */
  public record ExecutorStepResult(List<ToolCall> toolCalls, ProposedChangeSet changeSet) {}

  /**
   * What a step of the reviewer, the debugger or the documenter is given.
   *
   * @param request what the user asked for when they created the task
   * @param feedback the user's comment on the change set they rejected, or null; only for the
   *     documenter
   * @param stepsLeft calls to the model the agent still has, this one included
   */
  public record AgentStepRequest(
      UUID operationId,
      String model,
      String projectName,
      String request,
      String feedback,
      List<AgentTool> tools,
      List<AgentContextItem> context,
      int stepsLeft,
      Integer contextWindow,
      InferenceParameters parameters) {}

  /** What a finding of the reviewer is about. */
  public enum FindingCategory {
    @JsonProperty("security")
    SECURITY,
    @JsonProperty("quality")
    QUALITY,
    @JsonProperty("architecture")
    ARCHITECTURE,
    @JsonProperty("tests")
    TESTS
  }

  /** How much a finding matters; only a high one has to be solved. */
  public enum FindingSeverity {
    @JsonProperty("high")
    HIGH,
    @JsonProperty("medium")
    MEDIUM,
    @JsonProperty("low")
    LOW
  }

  /**
   * @param path the file as the model wrote it, or null
   */
  public record CodeFinding(
      FindingCategory category,
      FindingSeverity severity,
      String path,
      String message,
      String suggestion) {}

  /** A review as the model wrote it. It has no verdict: the Core computes it. */
  public record ProposedReview(String summary, List<CodeFinding> findings) {}

  /** One step of the reviewer: tool calls or a review, exactly one of them. */
  public record ReviewerStepResult(List<ToolCall> toolCalls, ProposedReview review) {}

  /**
   * @param correction what to change, or null when changing files does not solve the failure
   */
  public record Diagnosis(String cause, ProposedStep correction) {}

  /** One step of the debugger: tool calls or a diagnosis, exactly one of them. */
  public record DebuggerStepResult(List<ToolCall> toolCalls, Diagnosis diagnosis) {}

  /** One step of the documenter: tool calls or a change set, exactly one of them. */
  public record DocumenterStepResult(List<ToolCall> toolCalls, ProposedChangeSet changeSet) {}

  public record MemoryNotesRequest(
      UUID operationId,
      String model,
      String projectName,
      String request,
      List<AgentContextItem> context,
      Integer contextWindow,
      InferenceParameters parameters) {}

  /** The categories the memory agent may propose a note in. */
  public enum NoteCategory {
    @JsonProperty("decision")
    DECISION,
    @JsonProperty("architecture")
    ARCHITECTURE,
    @JsonProperty("context")
    CONTEXT,
    @JsonProperty("problem")
    PROBLEM
  }

  public record ProposedNote(NoteCategory category, String title, String body) {}

  public record MemoryNotesResult(List<ProposedNote> notes) {}

  // ---------- Streaming events ----------

  public record Provenance(
      String provider,
      String model,
      Map<String, Object> parameters,
      String promptVersion,
      String resultSchemaVersion,
      InferenceMetrics metrics) {

    public Provenance(
        String provider,
        String model,
        Map<String, Object> parameters,
        String promptVersion,
        String resultSchemaVersion) {
      this(provider, model, parameters, promptVersion, resultSchemaVersion, null);
    }
  }

  /** Reads a result payload as the typed result of its pipeline. */
  public static <T> T payload(ResultEvent result, Class<T> type) {
    try {
      return JSON.convertValue(result.payload(), type);
    } catch (IllegalArgumentException | tools.jackson.core.JacksonException e) {
      throw new EngineException(ErrorCode.OUTPUT_INVALID, "result payload breaks the contract", e);
    }
  }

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
