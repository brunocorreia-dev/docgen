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
          Map.entry("shutdown-response.json", EngineContract.ShutdownResponse.class));

  private static final List<String> STREAM_EXAMPLES =
      List.of(
          "stream-events.ndjson", "stream-events-cancelled.ndjson", "stream-events-echo.ndjson");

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

      assertThat(tree(written)).as(example.getKey()).isEqualTo(tree(text));
    }
  }

  @Test
  void streamExamplesRoundTrip() throws IOException {
    for (String name : STREAM_EXAMPLES) {
      for (String line : Files.readAllLines(EXAMPLES.resolve(name), StandardCharsets.UTF_8)) {
        StreamEvent event = EngineContract.JSON.readValue(line, StreamEvent.class);
        String written = EngineContract.JSON.writerFor(StreamEvent.class).writeValueAsString(event);

        assertThat(tree(written)).as(name).isEqualTo(tree(line));
      }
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

  private static JsonNode tree(String json) {
    return EngineContract.JSON.readTree(json);
  }
}
