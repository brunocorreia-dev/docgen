package io.github.brunocorreiadev.docgen.backend.engine;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ErrorCode;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.Handshake;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.HealthResponse;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.StreamEvent;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tools.jackson.databind.JsonNode;

/** Every example of contracts/engine-api/v1 reads and writes back without loss (EP03-T09). */
class EngineContractTest {

  private static final Path EXAMPLES =
      TestEngines.repositoryRoot().resolve("contracts/engine-api/v1/examples");

  private static final Map<String, Class<?>> JSON_EXAMPLES =
      Map.ofEntries(
          Map.entry("cancel-response.json", EngineContract.CancelResponse.class),
          Map.entry("echo-request.json", EngineContract.EchoRequest.class),
          Map.entry("error-operation-already-running.json", EngineContract.ErrorResponse.class),
          Map.entry("error-operation-not-found.json", EngineContract.ErrorResponse.class),
          Map.entry("error-unauthorized.json", EngineContract.ErrorResponse.class),
          Map.entry("error-validation.json", EngineContract.ErrorResponse.class),
          Map.entry("handshake-failed.json", Handshake.class),
          Map.entry("handshake-input.json", EngineContract.HandshakeInput.class),
          Map.entry("handshake-ready.json", Handshake.class),
          Map.entry("health-response.json", HealthResponse.class),
          Map.entry("shutdown-response.json", EngineContract.ShutdownResponse.class),
          Map.entry("handshake-input-ollama.json", EngineContract.HandshakeInput.class),
          Map.entry("error-provider-unavailable.json", EngineContract.ErrorResponse.class),
          Map.entry("model-list-response.json", EngineContract.ModelListResponse.class),
          Map.entry("model-request.json", EngineContract.ModelRequest.class),
          Map.entry("model-details.json", EngineContract.ModelDetails.class),
          Map.entry("model-delete-response.json", EngineContract.ModelDeleteResponse.class),
          Map.entry("model-pull-request.json", EngineContract.ModelPullRequest.class),
          Map.entry("inference-test-request.json", EngineContract.InferenceTestRequest.class),
          Map.entry("code-analysis-request.json", EngineContract.CodeAnalysisRequest.class),
          Map.entry("document-request.json", EngineContract.DocumentRequest.class),
          Map.entry("chat-request.json", EngineContract.ChatRequest.class),
          Map.entry(
              "requirements-review-request.json", EngineContract.RequirementsReviewRequest.class),
          Map.entry("planner-step-request.json", EngineContract.PlannerStepRequest.class),
          Map.entry("executor-step-request.json", EngineContract.ExecutorStepRequest.class),
          Map.entry("reviewer-step-request.json", EngineContract.AgentStepRequest.class),
          Map.entry("debugger-step-request.json", EngineContract.AgentStepRequest.class),
          Map.entry("documenter-step-request.json", EngineContract.AgentStepRequest.class),
          Map.entry("memory-notes-request.json", EngineContract.MemoryNotesRequest.class));

  /** Typed payload of the result event of each pipeline stream. */
  private static final Map<String, Class<?>> RESULT_PAYLOADS =
      Map.ofEntries(
          Map.entry("stream-events-planner-tools.ndjson", EngineContract.PlannerStepResult.class),
          Map.entry("stream-events-planner-plan.ndjson", EngineContract.PlannerStepResult.class),
          Map.entry(
              "stream-events-executor-changes.ndjson", EngineContract.ExecutorStepResult.class),
          Map.entry(
              "stream-events-reviewer-review.ndjson", EngineContract.ReviewerStepResult.class),
          Map.entry(
              "stream-events-debugger-diagnosis.ndjson", EngineContract.DebuggerStepResult.class),
          Map.entry(
              "stream-events-documenter-changes.ndjson", EngineContract.DocumenterStepResult.class),
          Map.entry("stream-events-memory-notes.ndjson", EngineContract.MemoryNotesResult.class),
          Map.entry("stream-events-pull.ndjson", EngineContract.ModelPullResult.class),
          Map.entry(
              "stream-events-inference-test.ndjson", EngineContract.InferenceTestResult.class),
          Map.entry("stream-events-code-analysis.ndjson", EngineContract.CodeAnalysisResult.class),
          Map.entry("stream-events-document.ndjson", EngineContract.DocumentResult.class),
          Map.entry("stream-events-chat.ndjson", EngineContract.ChatResult.class),
          Map.entry(
              "stream-events-requirements-review.ndjson",
              EngineContract.RequirementsReviewResult.class),
          Map.entry("stream-events-echo.ndjson", EngineContract.EchoResult.class));

  private static final List<String> STREAM_EXAMPLES =
      List.of(
          "stream-events.ndjson",
          "stream-events-cancelled.ndjson",
          "stream-events-echo.ndjson",
          "stream-events-pull.ndjson",
          "stream-events-inference-test.ndjson",
          "stream-events-code-analysis.ndjson",
          "stream-events-document.ndjson",
          "stream-events-chat.ndjson",
          "stream-events-requirements-review.ndjson",
          "stream-events-planner-tools.ndjson",
          "stream-events-planner-plan.ndjson",
          "stream-events-executor-changes.ndjson",
          "stream-events-reviewer-review.ndjson",
          "stream-events-debugger-diagnosis.ndjson",
          "stream-events-documenter-changes.ndjson",
          "stream-events-memory-notes.ndjson");

  @Test
  void everyExampleIsCovered() throws IOException {
    try (Stream<Path> files = Files.list(EXAMPLES)) {
      Set<String> names = files.map(p -> p.getFileName().toString()).collect(Collectors.toSet());
      assertThat(names)
          .containsExactlyInAnyOrderElementsOf(
              Stream.concat(JSON_EXAMPLES.keySet().stream(), STREAM_EXAMPLES.stream()).toList());
    }
  }

  @Test
  void jsonExamplesRoundTrip() throws IOException {
    for (Map.Entry<String, Class<?>> example : JSON_EXAMPLES.entrySet()) {
      String text = Files.readString(EXAMPLES.resolve(example.getKey()), StandardCharsets.UTF_8);
      Object parsed = EngineContract.JSON.readValue(text, example.getValue());
      String written = EngineContract.JSON.writerFor(example.getValue()).writeValueAsString(parsed);

      assertThat(sameJson(tree(written), tree(text)))
          .as(example.getKey() + ": " + written)
          .isTrue();
    }
  }

  @Test
  void streamExamplesRoundTrip() throws IOException {
    for (String name : STREAM_EXAMPLES) {
      for (String line : Files.readAllLines(EXAMPLES.resolve(name), StandardCharsets.UTF_8)) {
        StreamEvent event = EngineContract.JSON.readValue(line, StreamEvent.class);
        String written = EngineContract.JSON.writerFor(StreamEvent.class).writeValueAsString(event);

        assertThat(sameJson(tree(written), tree(line))).as(name + ": " + written).isTrue();
      }
    }
  }

  @Test
  void resultPayloadsReadAsTypedResultsWithoutLoss() throws IOException {
    for (Map.Entry<String, Class<?>> example : RESULT_PAYLOADS.entrySet()) {
      List<String> lines =
          Files.readAllLines(EXAMPLES.resolve(example.getKey()), StandardCharsets.UTF_8);
      EngineContract.ResultEvent result =
          (EngineContract.ResultEvent)
              EngineContract.JSON.readValue(lines.getLast(), StreamEvent.class);

      Object typed = EngineContract.payload(result, example.getValue());
      String written = EngineContract.JSON.writeValueAsString(typed);

      assertThat(sameJson(tree(written), EngineContract.JSON.valueToTree(result.payload())))
          .as(example.getKey() + ": " + written)
          .isTrue();
    }
  }

  @Test
  void fieldsAndCodesFromANewerMinorVersionAreTolerated() {
    HealthResponse health =
        EngineContract.JSON.readValue(
            "{\"status\":\"ok\",\"engine_version\":\"1\",\"contract_version\":\"1.9\","
                + "\"providers\":{},\"new_field\":true}",
            HealthResponse.class);
    EngineContract.ErrorResponse error =
        EngineContract.JSON.readValue(
            "{\"error\":{\"code\":\"SOMETHING_NEW\",\"message\":\"x\"}}",
            EngineContract.ErrorResponse.class);

    assertThat(health.contractVersion()).isEqualTo("1.9");
    assertThat(error.error().code()).isEqualTo(ErrorCode.UNKNOWN);
  }

  @ParameterizedTest
  @CsvSource({"1.0,true", "1.1,true", "1.42,true", "2.0,false", "0.9,false", "1,false", "x,false"})
  void onlyContractMajorOneIsSupported(String version, boolean supported) {
    assertThat(EngineProcessManager.supported(version)).isEqualTo(supported);
  }

  /** Equal trees, where 0 and 0.0 count as the same number. */
  private static boolean sameJson(JsonNode actual, JsonNode expected) {
    return actual.equals(
        (a, b) -> {
          if (a.isNumber() && b.isNumber()) {
            return a.decimalValue().compareTo(b.decimalValue());
          }
          return a.equals(b) ? 0 : 1;
        },
        expected);
  }

  private static JsonNode tree(String json) {
    return EngineContract.JSON.readTree(json);
  }
}
